package com.example.media

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ContextWrapper
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

/**
 * قرار مشاركة عنصر — درز نقي للاختبار (مهمة 1532).
 * المرفق `content://` وحده: هو وحده ما يقبل منح قراءة
 * مؤقتاً ويفتحه المستقبِل. كل ما عداه نص أو رفض واضح،
 * فلا يتحول معرّف غريب إلى مرفق لا يفتح.
 */
internal sealed class ShareMediaDecision {
    /** ملف محلي يُرفَق بمنح قراءة. */
    data class Attachment(val uri: String) : ShareMediaDecision()

    /** يُشارَك نصاً كما هو (بعد قصّ المسافات). */
    data class Text(val text: String) : ShareMediaDecision()

    /** لا شيء صالحاً يُشارَك — رفض واضح لا مرفق ميت. */
    object Rejected : ShareMediaDecision()
}

/**
 * مهمة 1532: التفرع القديم لم يعرف إلا http(s) وfile،
 * فكل معرّف آخر — فارغ، مسار صريح، https بمسافة بادئة،
 * نسبي — سقط إلى فرع المرفق وصار `EXTRA_STREAM` لا
 * يفتحه مستقبِل. الآن: قصّ مسافات أولاً، والمرفق
 * `content://` بسلطة غير فارغة فقط، وhttp(s) وfile
 * والمسار الصريح والنسبي وأي مخطط آخر نصاً، والفارغ
 * (أو `content://` بلا سلطة) رفضاً واضحاً.
 */
internal fun shareMediaDecision(
    mediaUri: String,
    title: String
): ShareMediaDecision {
    val uriString = mediaUri.trim()
    if (uriString.isEmpty()) return ShareMediaDecision.Rejected
    return when {
        uriString.startsWith("content://", true) -> {
            // سلطة فارغة (`content://` وحدها أو `content:///x`)
            // مرفق لا يفتح حتماً — رفض واضح بدل Chooser ميت.
            val authority = uriString.substring(10)
                .substringBefore('/').substringBefore('?')
                .substringBefore('#')
            if (authority.isBlank()) {
                ShareMediaDecision.Rejected
            } else {
                ShareMediaDecision.Attachment(uriString)
            }
        }
        uriString.startsWith("http://", true) ||
            uriString.startsWith("https://", true) ->
            ShareMediaDecision.Text(uriString)
        // file:// والمسار الصريح والنسبي وأي مخطط آخر:
        // نصاً مع العنوان، لا مرفقاً — تمرير file:// مرفقاً
        // يرمي FileUriExposedException على أندرويد 7+،
        // والمسار/النسبي بلا منح قراءة لا يفتحه مستقبِل.
        else -> ShareMediaDecision.Text("$title\n$uriString")
    }
}

/**
 * v1.0.13 (206) — مشاركة مقطع من قائمته: الآلية الواحدة
 * المشتركة بين شاشتي الموسيقى والفيديوهات (بلا تكرار).
 *
 * - ملف محلي (`content://` من MediaStore أو من مجلد مستورَد):
 *   يُشارَك الملف نفسه عبر `ACTION_SEND` مع `EXTRA_STREAM`
 *   ومنح قراءة مؤقت (`FLAG_GRANT_READ_URI_PERMISSION` +
 *   `ClipData`، فبعض المستقبِلات لا ترى المنح بلا ClipData).
 *   نوع MIME من امتداد العنوان/الرابط، وإلا نوع صوتي
 *   أو نوع مرئي حسب نوع المقطع. لا FileProvider هنا: الروابط
 *   كلها `content://` أصلاً، فالمنح المباشر يكفي.
 * - رابط بث (`http(s)://`): لا ملف محلي يُرفَق — يُشارَك
 *   الرابط نفسه نصاً (`text/plain`).
 * - `file://` ومسار صريح ونسبي (مهمة 1532): نصاً كمسار
 *   لا كمرفق. وفارغ: رفض واضح برسالة، بلا Chooser.
 */
fun shareMediaItem(context: Context, item: MediaItemData) {
    // علي 2026-12-31: زر المشاركة الحالي كان يخرجه من
    // التطبيق. السبب على المصدر: startActivity للمختار
    // بلا أي حماية — أي ActivityNotFound/Security من
    // المختار أو منح القراءة يصعد ويقتل الشاشة، ومنح
    // القراءة كان على نية الإرسال وحدها لا على نية
    // المختار التي تصل المستقبِل فعلياً. الآن: منح +
    // ClipData على المختار نفسه، وNEW_TASK إن لم يكن
    // السياق نشاطاً، وكل فشل رسالة عربية داخل التطبيق
    // بدل الخروج، وسقوط المرفق يجرّب نصاً قبل الرفض.
    fun launch(send: Intent, grantUri: Uri? = null): Boolean {
        return try {
            val chooser = Intent.createChooser(send, "مشاركة «${item.title}»")
            if (grantUri != null) {
                chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                // newRawUri لا يستعلم المزوّد: كراش
                // 95e83849 على 1.0.83 كان SecurityException
                // من ClipData.newUri على content://media/
                // external/downloads لعدم صلاحية الاستعلام.
                chooser.clipData = ClipData.newRawUri(item.title, grantUri)
            }
            var ctx: Context? = context
            var isActivity = false
            while (ctx != null) {
                if (ctx is Activity) { isActivity = true; break }
                ctx = (ctx as? ContextWrapper)?.baseContext
            }
            if (!isActivity) {
                chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        } catch (e: ActivityNotFoundException) {
            false
        } catch (e: SecurityException) {
            false
        } catch (e: RuntimeException) {
            false
        }
    }
    fun fail() {
        Toast.makeText(
            context,
            "تعذّرت مشاركة «${item.title}» — لا تطبيق يستقبلها أو رُفض منح القراءة، وبقيت داخل التطبيق",
            Toast.LENGTH_LONG
        ).show()
    }
    fun shareText(text: String): Boolean {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            putExtra(Intent.EXTRA_SUBJECT, item.title)
        }
        return launch(send)
    }
    when (val decision = shareMediaDecision(item.mediaUri, item.title)) {
        is ShareMediaDecision.Rejected -> {
            Toast.makeText(
                context,
                "لا يوجد رابط صالح لمشاركة «${item.title}»",
                Toast.LENGTH_SHORT
            ).show()
        }
        is ShareMediaDecision.Text -> {
            if (!shareText(decision.text)) fail()
        }
        is ShareMediaDecision.Attachment -> {
            val uri = Uri.parse(decision.uri)
            val mime = mimeTypeForExtension(mediaExtensionOf(item.title))
                ?: mimeTypeForExtension(mediaExtensionOf(decision.uri))
                ?: if (item.mediaType == MediaType.AUDIO) {
                    "audio/*"
                } else {
                    "video/*"
                }
            val send = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, item.title)
                clipData = ClipData.newRawUri(item.title, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            if (!launch(send, uri) && !shareText("${item.title}\n${decision.uri}")) {
                fail()
            }
        }
    }
}
