package com.example.media

import android.content.Context
import android.net.Uri
import java.io.File
import java.nio.charset.Charset

/**
 * الجولة 21 (حزمة C) — ترجمة خارجية بلا امتداد معروف:
 * كانت تُرفض بالامتداد وحده (حدّ موثق في الجولة 20)
 * رغم أن محتواها ترجمة سليمة، وملف مسمّى .srt ومحتواه
 * VTT كان يُرفق بنوع SRT فيفشل عرضه صامتاً. الآن
 * الصيغة تُفحص من المحتوى نفسه (SRT/VTT/ASS) والمحتوى
 * يغلب الاسم، وغير الترجمة يُرفض صراحة مهما كان اسمه.
 *
 * والملف المقبول يُنسخ إلى تخزين التطبيق الدائم
 * (`filesDir/subtitles/sub_<videoId>.<ext>`) بدل ربطه
 * برابط SAF: منحته لا تنتقل لهاتف آخر (باقي P0-9)
 * وامتداده المحفوظ يجعل نوعه صحيحاً عند كل إعادة
 * تشغيل، ويدخل النسخ الاحتياطي بايتاته. حدّ صادق:
 * تعديل الملف الأصلي بعد الإرفاق لا ينعكس — النسخة
 * المرفقة هي المرجع حتى إعادة الإرفاق.
 */
enum class ExternalSubtitleFormat(val extension: String) {
    SRT("srt"),
    VTT("vtt"),
    ASS("ass")
}

/** سقف حجم ملف ترجمة خارجية — ترجمة حقيقية أصغر بكثير. */
const val MAX_EXTERNAL_SUBTITLE_BYTES: Long = 10L * 1024 * 1024

/** كم بايتاً من رأس الملف يكفي لفحص الصيغة. */
const val SUBTITLE_SNIFF_HEAD_BYTES: Int = 64 * 1024

private val SRT_TIMING = Regex(
    """(?m)^[ \t]*\d{1,2}:\d{2}:\d{2}[,.]\d{1,3}[ \t]*-->[ \t]*\d{1,2}:\d{2}:\d{2}[,.]\d{1,3}"""
)
private val ASS_DIALOGUE = Regex(
    """(?m)^Dialogue:[ \t]*\d+,[ \t]*\d+:\d{2}:\d{2}\.\d{2},"""
)

/**
 * يفكّ رأس الملف نصاً لفحص الأنماط: BOM صريح أولاً،
 * ثم UTF-16 بلا BOM يُكشف من أصفاله المنتظمة، وإلا
 * ISO-8859-1 — أنماط التوقيت ASCII فتبقى سليمة مهما
 * كانت ترميزة النص العربي (UTF-8/Windows-1256).
 */
internal fun decodeSubtitleHead(head: ByteArray): String {
    if (head.size >= 3 &&
        head[0] == 0xEF.toByte() && head[1] == 0xBB.toByte() &&
        head[2] == 0xBF.toByte()
    ) {
        return String(head, 3, head.size - 3, Charsets.UTF_8)
    }
    if (head.size >= 2 &&
        head[0] == 0xFF.toByte() && head[1] == 0xFE.toByte()
    ) {
        return String(head, 2, head.size - 2, Charsets.UTF_16LE)
    }
    if (head.size >= 2 &&
        head[0] == 0xFE.toByte() && head[1] == 0xFF.toByte()
    ) {
        return String(head, 2, head.size - 2, Charsets.UTF_16BE)
    }
    // UTF-16 بلا BOM: أصفال في المواضع الفردية (LE)
    // أو الزوجية (BE) لغالبية البايتات الأولى.
    val probe = minOf(head.size, 512)
    if (probe >= 16) {
        var oddZeros = 0
        var evenZeros = 0
        var pairs = 0
        var i = 0
        while (i + 1 < probe) {
            if (head[i] == 0.toByte()) evenZeros++
            if (head[i + 1] == 0.toByte()) oddZeros++
            pairs++
            i += 2
        }
        if (oddZeros > pairs * 3 / 4 && evenZeros < pairs / 4) {
            return String(head, Charsets.UTF_16LE)
        }
        if (evenZeros > pairs * 3 / 4 && oddZeros < pairs / 4) {
            return String(head, Charsets.UTF_16BE)
        }
    }
    return String(head, Charset.forName("ISO-8859-1"))
}

/**
 * صيغة الترجمة من محتواها، أو null إن لم تكن ترجمة
 * مدعومة (صورة/أرشيف/نص عادي/ملف فارغ). VTT بترويسته
 * الإلزامية، ASS بأقسامه أو سطور Dialogue بتوقيتها،
 * SRT بسطر توقيت كامل — نص يذكر «-->» عابراً لا يكفي.
 */
fun sniffExternalSubtitleFormat(head: ByteArray): ExternalSubtitleFormat? {
    if (head.isEmpty()) return null
    val text = decodeSubtitleHead(head)
    val trimmed = text.trimStart('﻿', ' ', '\t', '\r', '\n')
    if (trimmed.startsWith("WEBVTT") &&
        (trimmed.length == 6 || trimmed[6] in " \t\r\n-")
    ) {
        return ExternalSubtitleFormat.VTT
    }
    if (text.contains("[Script Info]", ignoreCase = true) ||
        (text.contains("[Events]", ignoreCase = true) &&
            ASS_DIALOGUE.containsMatchIn(text)) ||
        ASS_DIALOGUE.containsMatchIn(text)
    ) {
        return ExternalSubtitleFormat.ASS
    }
    if (SRT_TIMING.containsMatchIn(text)) {
        return ExternalSubtitleFormat.SRT
    }
    return null
}

/** صيغة من امتداد اسم/رابط — للروابط القديمة المحفوظة. */
fun externalSubtitleFormatOfName(nameOrUri: String?): ExternalSubtitleFormat? {
    val ext = nameOrUri
        ?.substringBefore('?')
        ?.substringBefore('#')
        ?.substringAfterLast('.', "")
        ?.lowercase()
        .orEmpty()
    return when (ext) {
        "srt" -> ExternalSubtitleFormat.SRT
        "vtt" -> ExternalSubtitleFormat.VTT
        "ass", "ssa" -> ExternalSubtitleFormat.ASS
        else -> null
    }
}

/** مجلد الترجمات الخارجية الدائم داخل تخزين التطبيق. */
fun externalSubtitleDir(context: Context): File =
    File(context.filesDir, "subtitles").apply { mkdirs() }

/** اسم ملف ترجمة محفوظة آمن حصراً — لا مسار ولا اجتياز. */
fun isExternalSubtitleFileName(name: String): Boolean =
    name.matches(Regex("""sub_[A-Za-z0-9._-]+\.(srt|vtt|ass)""")) &&
        !name.contains("..")

/** اسم ملف الترجمة المحفوظة لفيديو بصيغتها المفحوصة. */
fun externalSubtitleFileName(
    videoId: String,
    format: ExternalSubtitleFormat
): String = "sub_${sanitizeArtworkId(videoId)}.${format.extension}"

/**
 * يكتب بايتات ترجمة مقبولة إلى التخزين الدائم (مؤقت +
 * إعادة تسمية، ويحذف نسخة بصيغة أخرى للفيديو نفسه فلا
 * تبقى ترجمة قديمة تُلتقط خطأً) ويعيد رابط `file://`.
 * فشل الكتابة → null ويقول المتصل ذلك صراحة.
 */
fun writeExternalSubtitle(
    context: Context,
    videoId: String,
    format: ExternalSubtitleFormat,
    bytes: ByteArray
): String? {
    if (bytes.isEmpty() || bytes.size > MAX_EXTERNAL_SUBTITLE_BYTES) {
        return null
    }
    return try {
        val dir = externalSubtitleDir(context)
        val target = File(dir, externalSubtitleFileName(videoId, format))
        val tmp = File(dir, "${target.name}.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
        // نسخة بصيغة سابقة للفيديو نفسه يتيمة الآن.
        for (other in ExternalSubtitleFormat.entries) {
            if (other != format) {
                runCatching {
                    File(
                        dir,
                        externalSubtitleFileName(videoId, other)
                    ).delete()
                }
            }
        }
        Uri.fromFile(target).toString()
    } catch (_: Exception) {
        null
    }
}
