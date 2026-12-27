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
 * - API 29+: `ContentResolver.loadThumbnail` — الطريق الرسمي
 *   الموصى به لرابط محتوى، مع تخزين مؤقت على مستوى النظام.
 * - API 24–28: `MediaMetadataRetriever.getFrameAtTime` عند
 *   الثانية الأولى، مع تصغير يحافظ على نسبة الأبعاد (بلا
 *   تكبير أبداً).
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

fun generateVideoThumbnail(
    context: Context,
    uri: Uri,
    size: Size = VIDEO_THUMBNAIL_SIZE
): Bitmap? {
    // v1.0.16: روابط البث (http/https) بلا ملف محلي — توليد
    // إطار لها يعني جلباً شبكياً (خاصة في مسار الاحتياطي
    // `setDataSource` على API 24–28)، والمواصفة تمنع أي
    // اتصال شبكي؛ تُرفض فوراً فيبقى احتياط الأيقونة.
    if (uri.scheme != "content" && uri.scheme != "file") return null
    return try {
        if (Build.VERSION.SDK_INT >= 29) {
            val bitmap = context.contentResolver.loadThumbnail(uri, size, null)
            scaleBitmapToFit(bitmap, size.width, size.height)
        } else {
            generateVideoThumbnailLegacy(context, uri, size)
        }
    } catch (_: Exception) {
        null
    }
}

/** المسار الاحتياطي API 24–28: إطار عند الثانية الأولى ثم تصغير. */
private fun generateVideoThumbnailLegacy(
    context: Context,
    uri: Uri,
    size: Size
): Bitmap? {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, uri)
        val frame = retriever.getFrameAtTime(VIDEO_THUMBNAIL_FRAME_TIME_US)
            ?: return null
        scaleBitmapToFit(frame, size.width, size.height)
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
