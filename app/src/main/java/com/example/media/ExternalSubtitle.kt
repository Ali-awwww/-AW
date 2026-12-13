package com.example.media

import android.content.Context
import android.net.Uri
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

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
    // UTF-16 بلا BOM: بايتات عليا صغيرة منتظمة
    // (انظر utf16NoBomCharset — العربي بايته العليا
    // 0x06 لا صفر، فكشف الأصفال وحده كان يرفضه).
    utf16NoBomCharset(head)?.let { return String(head, it) }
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

/**
 * الجولة 24 (حزمة C) — تطبيع ترميز الترجمة إلى
 * UTF-8 عند الحفظ: ترجمة عربية قديمة بترميز
 * Windows-1256 (شائعة جداً) كانت تُحفظ بايتاتها كما
 * هي، وExoPlayer يفترض UTF-8 فيعرضها مشوّهة
 * (VLC/MX يكشفان الترميز). الآن:
 * - UTF-8 سليم يُحفظ كما هو حرفياً (لا عبث).
 * - BOM صريح (UTF-8/UTF-16) يُفكّ ويُعاد ترميزه.
 * - UTF-16 بلا BOM يُكشف من أصفاله كفحص الرأس.
 * - غير UTF-8 صالح: ترميز قديم أحادي البايت —
 *   كثافة بايتات عالية (أغلب الحروف) تعني عربياً
 *   Windows-1256، وكثافة ضئيلة (حروف معلّمة
 *   متفرقة) تعني Windows-1252، فلا يتحول نص
 *   فرنسي إلى عربي ولا العكس.
 * حدّ صادق: نص قديم مختلط بكثافة وسطى قد يُخمَّن
 * خطأً — لكنه كان مشوّهاً يقيناً قبل هذا.
 */
fun normalizeExternalSubtitleBytes(bytes: ByteArray): ByteArray {
    if (bytes.isEmpty()) return bytes
    if (bytes.size >= 3 &&
        bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() &&
        bytes[2] == 0xBF.toByte()
    ) {
        val rest = bytes.copyOfRange(3, bytes.size)
        return if (isValidUtf8(rest)) rest
        else decodeLegacySubtitle(rest).toByteArray(Charsets.UTF_8)
    }
    if (bytes.size >= 2 &&
        bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()
    ) {
        return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            .toByteArray(Charsets.UTF_8)
    }
    if (bytes.size >= 2 &&
        bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()
    ) {
        return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
            .toByteArray(Charsets.UTF_8)
    }
    utf16NoBomCharset(bytes)?.let { charset ->
        return String(bytes, charset).toByteArray(Charsets.UTF_8)
    }
    if (isValidUtf8(bytes)) return bytes
    return decodeLegacySubtitle(bytes).toByteArray(Charsets.UTF_8)
}

/** UTF-8 صالح بصرامة؟ فكّ بأخطاء مرفوضة لا مستبدلة. */
private fun isValidUtf8(bytes: ByteArray): Boolean = try {
    Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(bytes))
    true
} catch (_: CharacterCodingException) {
    false
}

/** كشف UTF-16 بلا BOM من أصفال الرأس المنتظمة. */
private fun utf16NoBomCharset(bytes: ByteArray): Charset? {
    val probe = minOf(bytes.size, 512)
    if (probe < 16) return null
    var oddSmall = 0
    var evenSmall = 0
    var pairs = 0
    var i = 0
    while (i + 1 < probe) {
        // بايت عليا صغيرة: لاتيني 0x00، عربي 0x06،
        // عبري 0x05، سيريلي 0x04 — كلها تحت 0x20،
        // بينما بايتات UTF-8/القديم أحادي البايت
        // فوقها إلا أسطر جديدة متفرقة.
        if ((bytes[i].toInt() and 0xFF) <= 0x1F) evenSmall++
        if ((bytes[i + 1].toInt() and 0xFF) <= 0x1F) oddSmall++
        pairs++
        i += 2
    }
    return when {
        oddSmall > pairs * 3 / 4 && evenSmall < pairs / 4 ->
            Charsets.UTF_16LE
        evenSmall > pairs * 3 / 4 && oddSmall < pairs / 4 ->
            Charsets.UTF_16BE
        else -> null
    }
}

/**
 * ترميز قديم أحادي البايت: نسبة البايتات العالية
 * إلى الحروف كلها. عربي 1256 أغلب حروفه عالية
 * (النسبة فوق الخُمس حتى مع توقيتات وأسماء
 * لاتينية)، وغربي 1252 حروفه المعلّمة متفرقة.
 */
private fun decodeLegacySubtitle(bytes: ByteArray): String {
    var high = 0
    var asciiLetters = 0
    for (b in bytes) {
        val v = b.toInt() and 0xFF
        when {
            v >= 0x80 -> high++
            v in 0x41..0x5A || v in 0x61..0x7A -> asciiLetters++
        }
    }
    val letters = high + asciiLetters
    val arabic = letters > 0 && high * 5 >= letters
    return String(
        bytes,
        Charset.forName(if (arabic) "windows-1256" else "windows-1252")
    )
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
        // الجولة 24: تُحفظ UTF-8 دائماً — عربي
        // Windows-1256/UTF-16 يُحوَّل هنا مرة واحدة
        // فلا يعرضه المشغّل مشوّهاً كل تشغيل.
        tmp.writeBytes(normalizeExternalSubtitleBytes(bytes))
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
