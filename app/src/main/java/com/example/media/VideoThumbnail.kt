package com.example.media

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.Size

/**
 * v1.0.16 (عيب الأيقونة/الصورة — P2 الشريحة 2) — توليد مصغّر
 * فيديو حقيقي (إطار من الفيديو) بدل أيقونة Videocam.
 *
 * - `content://` على API 29+: `ContentResolver.loadThumbnail`
 *   — الطريق الرسمي الموصى به لرابط محتوى، مع تخزين مؤقت
 *   على مستوى النظام؛ وفشله (مزوّد بلا مصغّرات) يسقط إلى
 *   المستخرج لا إلى أيقونة.
 * - `file://` على كل API، و`content://` قبل 29:
 *   `MediaMetadataRetriever` بإطار مصغّر أثناء الفكّ
 *   (`getScaledFrameAtTime` من API 27) عند الثانية الأولى.
 *   سبب الفصل (لقطة علي 2026-12-27، حالات واتساب 15):
 *   الوصول التلقائي يقرأ `.Statuses` مباشرة فيبني
 *   `Uri.fromFile`، و`loadThumbnail` يطلب المصغّرة من
 *   مزوّد محتوى (`openTypedAssetFile`) فلا مزوّد لـ
 *   `file://` ويرمي فوراً؛ كان الاستثناء يُبتلع إلى null
 *   بلا احتياط فكل فيديو حالة بلا مصغّرة على هاتف حديث،
 *   بينما الصور (Coil) والمدة (المستخرج نفسه) تعملان.
 *   فيديوهات المكتبة `content://` من MediaStore فأخفت
 *   العيب. الإطار المصغّر أثناء الفكّ يبقي التخصيص
 *   العابر ≤ صندوق المصغّرة (360×400×4=576,000 بايت
 *   لحالات واتساب) بدل إطار كامل 1080×1920×4≈8.3MB
 *   لكل توليد متزامن — سقفا الكاش 8MiB والتزامن 2 في
 *   MemoryBudget كما هما بلا رفع.
 * - الحجم المثبّت `Size(640, 480)` — مثال توثيق Android
 *   نفسه؛ بطاقة الفيديو 166dp ارتفاعاً وبعرض الشاشة، فـ 640
 *   بكسل عرضاً كافية وتبقي الملفات صغيرة.
 * - أي فشل (ملف محذوف، صلاحية مسحوبة، فيديو تالف، إطار
 *   غير موجود) → null، بلا استثناء — فيبقى احتياط الأيقونة.
 *
 * يجب أن تُستدعى على `Dispatchers.IO` حصراً (المتصل يفرض
 * ذلك — `ensureVideoThumbnail` في MediaPlayerViewModel).
 * لا تُستدعى أبداً وقت مسح MediaStore: المسح قد يحوي حتى
 * 10,000 فيديو فيتوقف بناء المكتبة دقائق؛ التوليد كسول عند
 * أول عرض للبطاقة + حماسي لملف فيديو واحد عند الاستيراد/
 * اكتمال التنزيل فقط.
 *
 * v1.0.17 (NB-3): `suspend` أُزيل — الدالة بلا نقطة تعليق
 * أصلاً (IO حاجب فقط) فكان المعدِّل مضلِّلاً؛ قاعدة «على
 * `Dispatchers.IO` حصراً» باقية.
 */

/** حجم المصغّر المثبّت — مثال توثيق Android لـ loadThumbnail. */
val VIDEO_THUMBNAIL_SIZE = Size(640, 480)

/** موضع الإطار للمسار الاحتياطي (API 24–28): الثانية الأولى بالميكروثانية. */
const val VIDEO_THUMBNAIL_FRAME_TIME_US = 1_000_000L

/** طريق توليد مصغّرة الفيديو حسب مخطط الرابط وإصدار النظام. */
internal enum class VideoThumbnailRoute {
    /** رابط بث/غير محلي: لا توليد ولا شبكة. */
    REJECT,

    /** مزوّد المحتوى أولاً، والمستخرج احتياط عند فشله. */
    PROVIDER_THEN_RETRIEVER,

    /** المستخرج مباشرة — `file://` لا مزوّد له أصلاً. */
    RETRIEVER
}

/**
 * درز نقي لحسم الطريق: `loadThumbnail` خدمة مزوّد محتوى
 * فلا يعمل إلا لـ`content://` من API 29؛ إرسال `file://`
 * إليه (حالات الوصول التلقائي) فشل صامت مضمون.
 */
internal fun videoThumbnailRoute(
    scheme: String?,
    sdkInt: Int
): VideoThumbnailRoute = when (scheme) {
    "file" -> VideoThumbnailRoute.RETRIEVER
    "content" -> if (sdkInt >= 29) {
        VideoThumbnailRoute.PROVIDER_THEN_RETRIEVER
    } else {
        VideoThumbnailRoute.RETRIEVER
    }
    else -> VideoThumbnailRoute.REJECT
}

/**
 * مواضع الإطار المرشحة بالميكروثانية: الثانية الأولى
 * عادة (تتجاوز إطاراً افتتاحياً أسود)، وفيديو أقصر منها
 * منتصفه، والصفر أخيراً دائماً — فشل موضع لا يعني غياب
 * كل إطار.
 */
internal fun videoThumbnailFrameTimesUs(
    durationMs: Long?
): List<Long> {
    val first = if (durationMs != null &&
        durationMs in 1 until 1_000L
    ) {
        durationMs * 500L
    } else {
        VIDEO_THUMBNAIL_FRAME_TIME_US
    }
    return listOf(first, 0L).distinct()
}

/**
 * أبعاد الإطار المصغّر المطلوبة من المستخرج: داخل الصندوق
 * بنسبة الأبعاد الأصلية وبلا تكبير، مع مبادلة العرض/
 * الارتفاع لتدوير 90/270. null = أبعاد مصدر غير معروفة
 * فيُطلب إطار كامل ويُصغّر بعده (احتياط نادر).
 */
internal fun videoThumbnailTargetSize(
    videoWidth: Int,
    videoHeight: Int,
    rotationDegrees: Int,
    maxWidth: Int,
    maxHeight: Int
): Pair<Int, Int>? {
    if (videoWidth <= 0 || videoHeight <= 0 ||
        maxWidth <= 0 || maxHeight <= 0
    ) {
        return null
    }
    val rotated = rotationDegrees == 90 || rotationDegrees == 270
    val effectiveWidth = if (rotated) videoHeight else videoWidth
    val effectiveHeight = if (rotated) videoWidth else videoHeight
    return scaledSize(
        effectiveWidth, effectiveHeight, maxWidth, maxHeight
    ) ?: (effectiveWidth to effectiveHeight)
}

fun generateVideoThumbnail(
    context: Context,
    uri: Uri,
    size: Size = VIDEO_THUMBNAIL_SIZE
): Bitmap? = generateVideoThumbnail(
    uri = uri,
    size = size,
    sdkInt = Build.VERSION.SDK_INT,
    providerLoader = {
        val bitmap =
            context.contentResolver.loadThumbnail(uri, size, null)
        scaleBitmapToFit(bitmap, size.width, size.height)
    },
    retrieverLoader = {
        generateVideoThumbnailViaRetriever(context, uri, size)
    }
)

/**
 * قلب التوليد بحقن الطريقين ليُختبر الفشل والاحتياط بلا
 * جهاز: فشل المزوّد (استثناء أو null) لا ينهي المحاولة
 * ما دام المستخرج يستطيع فتح الملف نفسه — كما يفتحه
 * لاستخراج المدة أصلاً.
 */
internal fun generateVideoThumbnail(
    uri: Uri,
    size: Size,
    sdkInt: Int,
    providerLoader: () -> Bitmap?,
    retrieverLoader: () -> Bitmap?
): Bitmap? {
    // v1.0.16: روابط البث (http/https) بلا ملف محلي — توليد
    // إطار لها يعني جلباً شبكياً، والمواصفة تمنع أي اتصال
    // شبكي؛ تُرفض فوراً فيبقى احتياط الأيقونة.
    return when (videoThumbnailRoute(uri.scheme, sdkInt)) {
        VideoThumbnailRoute.REJECT -> null
        VideoThumbnailRoute.RETRIEVER ->
            runCatching { retrieverLoader() }.getOrNull()
        VideoThumbnailRoute.PROVIDER_THEN_RETRIEVER ->
            runCatching { providerLoader() }.getOrNull()
                ?: runCatching { retrieverLoader() }.getOrNull()
    }
}

/**
 * مسار المستخرج: إطار مصغّر أثناء الفكّ من API 27 فلا
 * يُخصَّص إطار كامل أصلاً؛ قبله إطار كامل ثم تصغير كما
 * كان. مواضع مرشحة متتابعة حتى ينجح إطار.
 */
private fun generateVideoThumbnailViaRetriever(
    context: Context,
    uri: Uri,
    size: Size
): Bitmap? {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, uri)
        val durationMs = retriever.extractMetadata(
            MediaMetadataRetriever.METADATA_KEY_DURATION
        )?.toLongOrNull()
        val target = if (Build.VERSION.SDK_INT >= 27) {
            videoThumbnailTargetSize(
                videoWidth = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH
                )?.toIntOrNull() ?: 0,
                videoHeight = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT
                )?.toIntOrNull() ?: 0,
                rotationDegrees = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION
                )?.toIntOrNull() ?: 0,
                maxWidth = size.width,
                maxHeight = size.height
            )
        } else {
            null
        }
        var frame: Bitmap? = null
        for (timeUs in videoThumbnailFrameTimesUs(durationMs)) {
            frame = if (target != null &&
                Build.VERSION.SDK_INT >= 27
            ) {
                retriever.getScaledFrameAtTime(
                    timeUs,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    target.first,
                    target.second
                )
            } else {
                retriever.getFrameAtTime(timeUs)
            }
            if (frame != null) break
        }
        frame?.let { scaleBitmapToFit(it, size.width, size.height) }
    } catch (_: Exception) {
        null
    } finally {
        runCatching { retriever.release() }
    }
}

/**
 * يصغّر Bitmap ليبقى داخل الصندوق المطلوب مع الحفاظ على نسبة
 * الأبعاد — بلا تكبير أبداً (مصغّر أصغر من الصندوق يُبقى كما
 * هو). يعيد Bitmap جديداً عند التصغير، أو نفسه عند عدم
 * الحاجة إليه.
 *
 * v1.0.17 (NB-4): حارس أبعاد صفرية — صورة بعرض/ارتفاع 0
 * (أو صندوق بأبعاد 0) تُعاد كما هي بدل قسمة بلا معنى؛
 * المتصل يفشل في الضغط بعدها فيعود احتياط الأيقونة.
 * v1.0.17 (516/A3): عند إنشاء نسخة مصغّرة يُدوَّر المصدر —
 * المصدر هنا مولَّد محلياً (`loadThumbnail`/`getFrameAtTime`)
 * لغرض الكتابة وحده، فلا مستعمِل آخر له بعد التصغير.
 * `internal` ليُختبر JVM (نمط دروز هذا الملف).
 * v1.0.17 compile-fix round 2: الحساب مفوَّض إلى `scaledSize`
 * (نفس الشروط ونفس الحساب حرفياً) — بلا تغيير سلوكي.
 */
/**
 * درز نقي لحساب أبعاد التصغير — بلا Bitmap، بلا Android:
 * يعيد أبعاد الهدف (`العرض إلى الارتفاع`) أو null عندما يجب
 * إبقاء المصدر كما هو. null تعني أحد أمرين فقط: حارس NB-4
 * (عرض/ارتفاع المصدر أو الصندوق <= 0) أو بلا حاجة للتصغير
 * (المصدر أصغر من الصندوق — بلا تكبير أبداً).
 *
 * v1.0.17 compile-fix round 2: فُصل الحساب عن Bitmap لأن
 * Bitmap بأبعاد صفرية غير قابل للإنشاء أصلاً عبر API الحقيقي
 * (المُنشئ package-private، و`createBitmap` و`createScaledBitmap`
 * يرميان IllegalArgumentException لأبعاد <= 0) — فحارس
 * الأبعاد الصفرية لا يُختبر إلا عبر هذا الدرز. الحساب منقول
 * حرفياً من `scaleBitmapToFit` — نفس القسمة، نفس
 * `coerceAtLeast(1)` — بلا تغيير سلوكي.
 * `internal` ليُختبر JVM (نمط دروز هذا الملف).
 */
internal fun scaledSize(width: Int, height: Int, maxWidth: Int, maxHeight: Int): Pair<Int, Int>? {
    if (width <= 0 || height <= 0 || maxWidth <= 0 || maxHeight <= 0) return null
    val widthScale = maxWidth.toFloat() / width.toFloat()
    val heightScale = maxHeight.toFloat() / height.toFloat()
    val scale = minOf(widthScale, heightScale)
    if (scale >= 1f) return null
    return (width * scale).toInt().coerceAtLeast(1) to (height * scale).toInt().coerceAtLeast(1)
}

internal fun scaleBitmapToFit(bitmap: Bitmap, maxWidth: Int, maxHeight: Int): Bitmap {
    val target = scaledSize(bitmap.width, bitmap.height, maxWidth, maxHeight) ?: return bitmap
    val scaledBitmap = Bitmap.createScaledBitmap(bitmap, target.first, target.second, true)
    runCatching { bitmap.recycle() }
    return scaledBitmap
}

/**
 * درز نقي قابل للاختبار: هل يبدأ توليد مصغّر لهذا العنصر؟
 * فيديو بلا غلاف وليس قيد توليد → نعم؛ أي شيء آخر → لا.
 * الفحص-ثم-الإضافة الذري في `ensureVideoThumbnail` (متزامن
 * على مجموعة الطيران) يستعمل هذا الدرز.
 *
 * v1.0.17 (514/A1): `artworkFileMissing` — «رابط غير فارغ
 * لكن ملفه مفقود» (أُخلي، كُنس، مُسح، طهّره النظام) يُعامل
 * كفارغ فيُعاد التوليد كسولاً؛ القيمة الافتراضية false
 * تُبقي المتصلين القدامى كما هم.
 */
fun shouldStartThumbnailGeneration(
    inFlightIds: Set<String>,
    itemId: String,
    mediaType: MediaType,
    artworkUri: String,
    artworkFileMissing: Boolean = false,
    // كراش LMK: الطابور نفسه بسقف — طلب جماعي
    // (مجلد شخص/استيراد مجلد 857 فيديو) كان يطلق
    // كوروتين منتظرة لكل عنصر؛ الزائد لا يضيع،
    // بطاقته تطلبه كسولاً عند عرضها.
    maxQueued: Int = VIDEO_THUMBNAIL_MAX_QUEUED
): Boolean =
    mediaType == MediaType.VIDEO &&
        (artworkUri.isBlank() || artworkFileMissing) &&
        itemId !in inFlightIds &&
        inFlightIds.size < maxQueued
