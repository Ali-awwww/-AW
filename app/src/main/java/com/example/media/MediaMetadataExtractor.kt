package com.example.media

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri

/**
 * بيانات وصفية مقروءة من ملف وسائط عند الاستيراد (البند 83) — كلها
 * قابلة للغياب: ملف بلا وسوم يعيد nulls، فيقع الاستيراد على اسم
 * الملف والاحتياطات القديمة.
 */
data class ImportMetadata(
    val title: String?,
    val artist: String?,
    val album: String?,
    val durationMs: Long?
)

/**
 * يقرأ البيانات الوصفية (العنوان، الفنّان، الألبوم، المدة) من ملف
 * عبر [MediaMetadataRetriever]. أي استثناء — رابط غير صالح، ملف
 * تالف، صيغة لا يفهمها النظام — يعيد null، فيستخدم المتصل
 * الاحتياطات (اسم الملف، «صوت/فيديو من الجهاز»، مدة 0).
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
                ?.toLongOrNull()
        )
        // لا شيء إطلاقاً (رابط غير صالح، أو ملف بلا أي بيانات) → null،
        // فيستخدم المتصل الاحتياطات نفسها كما في حالة الاستثناء.
        if (metadata.title == null && metadata.artist == null &&
            metadata.album == null && metadata.durationMs == null
        ) {
            null
        } else {
            metadata
        }
    } catch (_: Exception) {
        null
    } finally {
        runCatching { retriever.release() }
    }
}

/**
 * يطبّق البيانات الوصفية على عنصر مستورد: العنوان من الوسوم إن وُجد
 * وإلا اسم الملف، والوصف بالقاعدة المشتركة [formatArtistAlbumDesc]،
 * والمدة من الوسوم إن وُجدت وإلا 0. الغلاف يبقى "" (خارج نطاق
 * البند 83 — مسح MediaStore يتركه فارغاً أيضاً).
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
