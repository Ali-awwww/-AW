package com.example.media

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * v1.0.13 (206) — مشاركة مقطع من قائمته: الآلية الواحدة
 * المشتركة بين شاشتي الموسيقى والفيديوهات (بلا تكرار).
 *
 * - ملف محلي (`content://` من MediaStore أو من مجلد مستورَد):
 *   يُشارَك الملف نفسه عبر `ACTION_SEND` مع `EXTRA_STREAM`
 *   ومنح قراءة مؤقت (`FLAG_GRANT_READ_URI_PERMISSION` +
 *   `ClipData`، فبعض المستقبِلات لا ترى المنح بلا ClipData).
 *   نوع MIME من امتداد العنوان/الرابط، وإلا `audio/*` أو
 *   `video/*` حسب نوع المقطع. لا FileProvider هنا: الروابط
 *   كلها `content://` أصلاً، فالمنح المباشر يكفي.
 * - رابط بث (`http(s)://`): لا ملف محلي يُرفَق — يُشارَك
 *   الرابط نفسه نصاً (`text/plain`).
 * - `file://` (نظرياً فقط — لا مسار في التطبيق ينتجها):
 *   تُشارَك نصاً كمسار لا كمرفق، فتمرير `file://` كمرفق
 *   يرمي `FileUriExposedException` على أندرويد 7+.
 */
fun shareMediaItem(context: Context, item: MediaItemData) {
    val uriString = item.mediaUri
    if (uriString.startsWith("http://", true) || uriString.startsWith("https://", true)) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, uriString)
            putExtra(Intent.EXTRA_SUBJECT, item.title)
        }
        context.startActivity(Intent.createChooser(send, "مشاركة «${item.title}»"))
        return
    }
    if (uriString.startsWith("file://", true)) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "${item.title}\n$uriString")
            putExtra(Intent.EXTRA_SUBJECT, item.title)
        }
        context.startActivity(Intent.createChooser(send, "مشاركة «${item.title}»"))
        return
    }
    val uri = Uri.parse(uriString)
    val mime = mimeTypeForExtension(mediaExtensionOf(item.title))
        ?: mimeTypeForExtension(mediaExtensionOf(uriString))
        ?: if (item.mediaType == MediaType.AUDIO) "audio/*" else "video/*"
    val send = Intent(Intent.ACTION_SEND).apply {
        type = mime
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newUri(context.contentResolver, item.title, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, "مشاركة «${item.title}»"))
}
