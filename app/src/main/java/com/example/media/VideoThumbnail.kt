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
 */

/** حجم المصغّر المثبّت — مثال توثيق Android لـ loadThumbnail. */
val VIDEO_THUMBNAIL_SIZE = Size(640, 480)

/** موضع الإطار للمسار الاحتياطي (API 24–28): الثانية الأولى بالميكروثانية. */
const val VIDEO_THUMBNAIL_FRAME_TIME_US = 1_000_000L

suspend fun generateVideoThumbnail(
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
 */
private fun scaleBitmapToFit(bitmap: Bitmap, maxWidth: Int, maxHeight: Int): Bitmap {
    val widthScale = maxWidth.toFloat() / bitmap.width.toFloat()
    val heightScale = maxHeight.toFloat() / bitmap.height.toFloat()
    val scale = minOf(widthScale, heightScale)
    if (scale >= 1f) return bitmap
    return Bitmap.createScaledBitmap(
        bitmap,
        (bitmap.width * scale).toInt().coerceAtLeast(1),
        (bitmap.height * scale).toInt().coerceAtLeast(1),
        true
    )
}

/**
 * درز نقي قابل للاختبار: هل يبدأ توليد مصغّر لهذا العنصر؟
 * فيديو بلا غلاف وليس قيد توليد → نعم؛ أي شيء آخر → لا.
 * الفحص-ثم-الإضافة الذري في `ensureVideoThumbnail` (متزامن
 * على مجموعة الطيران) يستعمل هذا الدرز.
 */
fun shouldStartThumbnailGeneration(
    inFlightIds: Set<String>,
    itemId: String,
    mediaType: MediaType,
    artworkUri: String
): Boolean =
    mediaType == MediaType.VIDEO &&
        artworkUri.isBlank() &&
        itemId !in inFlightIds
