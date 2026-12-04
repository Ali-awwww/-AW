package com.example.media

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri

/**
 * بيانات وصفية مقروءة من ملف وسائط عند الاستيراد (البند 83) — كلها
 * قابلة للغياب: ملف بلا وسوم يعيد nulls، فيقع الاستيراد على اسم
 * الملف والاحتياطات القديمة.
 *
 * v1.0.16 (P2 الشريحة 2): `embeddedPicture` بايتات صورة الغلاف
 * المضمّنة في الملف نفسه (غلاف MP3 مثلاً). مصفوفة بايتات في
 * data class تكسر مساواة القيم افتراضياً (مقارنة مرجعية)،
 * فـ equals/hashCode أدناه يقارنان بالمحتوى لا بالمرجع.
 */
data class ImportMetadata(
    val title: String?,
    val artist: String?,
    val album: String?,
    val durationMs: Long?,
    val embeddedPicture: ByteArray? = null
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ImportMetadata) return false
        return title == other.title &&
            artist == other.artist &&
            album == other.album &&
            durationMs == other.durationMs &&
            (embeddedPicture contentEquals other.embeddedPicture)
    }

    override fun hashCode(): Int {
        var result = title.hashCode()
        result = 31 * result + artist.hashCode()
        result = 31 * result + album.hashCode()
        result = 31 * result + durationMs.hashCode()
        result = 31 * result + (embeddedPicture?.contentHashCode() ?: 0)
        return result
    }
}

/**
 * v1.0.16 (P2 الشريحة 2) — قاعدة «لا شيء إطلاقاً» كدرز نقي
 * قابل للاختبار: البيانات null فقط عندما تكون الوسوم الأربعة
 * والصورة المضمّنة كلها null؛ ملف بلا وسوم لكن بصورة مضمّنة
 * يحافظ على صورته بدل فقدانها.
 */
fun importMetadataOrNull(metadata: ImportMetadata): ImportMetadata? =
    if (metadata.title == null && metadata.artist == null &&
        metadata.album == null && metadata.durationMs == null &&
        metadata.embeddedPicture == null
    ) {
        null
    } else {
        metadata
    }

/**
 * يقرأ البيانات الوصفية (العنوان، الفنّان، الألبوم، المدة،
 * والصورة المضمّنة v1.0.16) من ملف عبر [MediaMetadataRetriever].
 * أي استثناء — رابط غير صالح، ملف تالف، صيغة لا يفهمها النظام —
 * يعيد null، فيستخدم المتصل الاحتياطات (اسم الملف،
 * «صوت/فيديو من الجهاز»، مدة 0).
 *
 * يجب أن يُستدعى خارج الخيط الرئيسي: الاستخراج يفتح الملف وقد
 * يقرأ رأسه من التخزين؛ مواقع الاستدعاء الثلاثة في
 * MediaPlayerViewModel تعمل على Dispatchers.IO (أو تنقل الاستخراج
 * إليه داخل importLocalMedia).
 */
fun extractImportMetadata(context: Context, uri: Uri): ImportMetadata? {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, uri)
        val metadata = ImportMetadata(
            title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE),
            artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST),
            album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM),
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull(),
            // v1.0.16 (P2 الشريحة 2): صورة الغلاف المضمّنة —
            // تُكتب في ذاكرة الغلاف عند الاستيراد (ArtworkCache).
            embeddedPicture = retriever.embeddedPicture
        )
        // لا شيء إطلاقاً (رابط غير صالح، أو ملف بلا أي بيانات
        // ولا صورة مضمّنة) → null، فيستخدم المتصل الاحتياطات
        // نفسها كما في حالة الاستثناء.
        importMetadataOrNull(metadata)
    } catch (_: Exception) {
        null
    } finally {
        runCatching { retriever.release() }
    }
}

/**
 * يطبّق البيانات الوصفية على عنصر مستورد: العنوان من الوسوم إن وُجد
 * وإلا اسم الملف، والوصف بالقاعدة المشتركة [formatArtistAlbumDesc]،
 * والمدة من الوسوم إن وُجدت وإلا 0. الغلاف لا يمرّ من هنا — الصورة
 * المضمّنة يكتبها المتصل في ذاكرة الغلاف (ArtworkCache) ويربط
 * رابطها بالعنصر (v1.0.16، P2 الشريحة 2).
 */
fun applyImportMetadata(
    fileName: String,
    metadata: ImportMetadata?,
    isVideo: Boolean
): Triple<String, String, Long> {
    val title = metadata?.title?.trim().takeIf { !it.isNullOrBlank() } ?: fileName
    val desc = formatArtistAlbumDesc(metadata?.artist, metadata?.album, isVideo)
    val durationMs = metadata?.durationMs?.coerceAtLeast(0L) ?: 0L
    return Triple(title, desc, durationMs)
}
