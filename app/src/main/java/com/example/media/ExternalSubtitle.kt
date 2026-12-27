package com.example.media

import android.content.Context
import android.net.Uri
import androidx.media3.common.MimeTypes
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
    ASS("ass"),

    // الجولة 33 (حزمة C): TTML/DFXP (ترجمة يوتيوب
    // ومنصات البث) كان يُرفض رغم أن مفكّك Media3
    // يقرأه أصلاً — صار صيغة رابعة كغيرها: فحص
    // محتوى وحفظ دائم ونسخ احتياطي.
    TTML("ttml")
}

/** نوع MIME الذي يُعلَن للمشغّل عن صيغة مفحوصة. */
internal fun externalSubtitleMimeType(
    format: ExternalSubtitleFormat?
): String = when (format) {
    ExternalSubtitleFormat.VTT -> MimeTypes.TEXT_VTT
    ExternalSubtitleFormat.ASS -> MimeTypes.TEXT_SSA
    ExternalSubtitleFormat.TTML -> MimeTypes.APPLICATION_TTML
    // SRT صراحة، وبلا صيغة معروفة (رابط قديم بلا
    // امتداد) يبقى الافتراض القديم كما كان.
    else -> MimeTypes.APPLICATION_SUBRIP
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

// جذر TTML (ببادئة فضاء اسم أو بلا): <tt أو <tt:tt
// يتبعه فراغ أو إغلاق — وسم <tt> في HTML وحده لا
// يكفي، فضاء اسم TTML/DFXP وبداية توقيت شرطاها.
private val TTML_ROOT = Regex(
    """<(?:[A-Za-z_][\w.-]*:)?tt(?=[\s>])"""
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
    if (TTML_ROOT.containsMatchIn(text) &&
        (text.contains("http://www.w3.org/ns/ttml") ||
            text.contains("http://www.w3.org/2006/10/ttaf1")) &&
        text.contains("begin=")
    ) {
        return ExternalSubtitleFormat.TTML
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
        "ttml", "dfxp" -> ExternalSubtitleFormat.TTML
        else -> null
    }
}

/** مجلد الترجمات الخارجية الدائم داخل تخزين التطبيق. */
fun externalSubtitleDir(context: Context): File =
    File(context.filesDir, "subtitles").apply { mkdirs() }

/** اسم ملف ترجمة محفوظة آمن حصراً — لا مسار ولا اجتياز. */
fun isExternalSubtitleFileName(name: String): Boolean =
    name.matches(Regex("""sub_[A-Za-z0-9._-]+\.(srt|vtt|ass|ttml)""")) &&
        !name.contains("..")

/** اسم ملف الترجمة المحفوظة لفيديو بصيغتها المفحوصة. */
fun externalSubtitleFileName(
    videoId: String,
    format: ExternalSubtitleFormat
): String = "sub_${sanitizeArtworkId(videoId)}.${format.extension}"

/**
 * الجولة 26 (حزمة C) — تنسيق ASS الذي يجرّده Media3:
 * مفكّكه يقرأ أنماط [V4+ Styles] (لون/عريض/مائل/تحته
 * خط/حجم/محاذاة) وتجاوزي \an و\pos، لكنه يحذف بقية
 * التجاوزات داخل السطر صامتاً ويرفض قسم [V4 Styles]
 * القديم كلياً («not supported»). المعالجة هنا عند
 * الحفظ، كتطبيع الترميز في الجولة 24:
 * - قسم V4 القديم يُسمّى V4+ ومحاذاة أنماطه تُترجم
 *   من ترقيم SSA القديم إلى ترقيم لوحة الأرقام،
 *   وتجاوز \a القديم في الحوار يصير \an.
 * - تجاوزات أول السطر التي تسري على السطر كله
 *   (\b \i \u \s \c/\1c \fs \alpha/\1a و\r<نمط>)
 *   تُرفع إلى نمط مولّد منسوخ من نمط السطر بتلك
 *   الصفات، فيقرأها Media3 كنمط عادي. نص السطر
 *   نفسه لا يُمسّ (Media3 يجرّد كتلة التجاوز أصلاً،
 *   و\an/\pos فيها يبقيان يعملان).
 * حدود صادقة: تغيير تنسيق منتصف السطر (كتلة لاحقة
 * تغيّر الصفات نفسها قبل نص مرئي) يبقى مجرّداً كما
 * كان — رفع أوله كان سيصبغ ذيله خطأً، فالسطر كله
 * يُترك؛ مفكّك Media3 (1.5.1) لا يعرف من التجاوزات
 * إلا \an و\pos/\move، فلا تمثيل لقطع ملوّنة داخل
 * سطر واحد، وتقسيمه أسطراً متزامنة يكدّس القطع
 * عمودياً خطأً. الجولة 27: كتلة ذيلية بعد آخر نص
 * مرئي ({\b0} الختامية الشائعة) وكتلة تكرّر صفات
 * الأول نفسها لم تعدا تمنعان الرفع، و\t(...) تُنزع
 * من الفحص فلا تحجب الصفات الثابتة حولها (حركتها
 * نفسها تبقى مجرّدة). وبلا قسم أنماط/Format لا رفع.
 * الجولة 29: صفات أول سطر إضافية يقرأها Media3 من
 * النمط (\fn و\2c/\3c/\4c و\2a/\3a/\4a و\bord
 * و\shad و\fsp) صارت تُرفع أيضاً؛ منتصف السطر
 * يبقى الحدّ نفسه للأسباب نفسها.
 * ملف بلا شيء من هذا يعود حرفياً كما دخل، والمعالجة
 * ثابتة عند التكرار: ملف عولج مرة لا يتغير ثانيةً
 * (شرط ترحيل الملفات المرفقة قبل الجولة 26).
 */
internal fun enhanceAssSubtitle(text: String): String {
    val lines = text.split('\n').map { it.trimEnd('\r') }
    var section = ""
    var legacyV4 = false
    var styleFormat: List<String>? = null
    var eventsFormat: List<String>? = null
    val styleValues = LinkedHashMap<String, List<String>>()
    val styleLineIndex = HashMap<String, Int>()
    var lastStyleLine = -1
    val dialogueLines = ArrayList<Int>()
    val out = lines.toMutableList()
    var changed = false

    for ((index, raw) in lines.withIndex()) {
        val line = raw.trim()
        if (line.startsWith("[") && line.endsWith("]")) {
            section = line.lowercase()
            if (section == "[v4 styles]") legacyV4 = true
            continue
        }
        when (section) {
            "[v4+ styles]", "[v4 styles]" -> when {
                line.startsWith("Format:", ignoreCase = true) ->
                    styleFormat = assFormatFields(line)
                line.startsWith("Style:", ignoreCase = true) -> {
                    val format = styleFormat
                    val values = assSplitFields(
                        line.substringAfter(':'), format?.size ?: 0
                    )
                    val nameIndex = format?.indexOf("name") ?: -1
                    if (format != null && nameIndex >= 0 &&
                        values.size == format.size
                    ) {
                        val name = values[nameIndex].trim()
                        styleValues[name] = values
                        styleLineIndex[name] = index
                        lastStyleLine = index
                    }
                }
            }
            "[events]" -> when {
                line.startsWith("Format:", ignoreCase = true) ->
                    eventsFormat = assFormatFields(line)
                line.startsWith("Dialogue:", ignoreCase = true) ->
                    dialogueLines += index
            }
        }
    }

    // قسم V4 القديم: إعادة تسمية + ترجمة محاذاة الأنماط.
    if (legacyV4 && styleFormat != null) {
        val alignmentIndex = styleFormat.indexOf("alignment")
        for ((index, raw) in lines.withIndex()) {
            if (raw.trim().equals("[V4 Styles]", ignoreCase = true)) {
                out[index] = "[V4+ Styles]"
                changed = true
            }
        }
        if (alignmentIndex >= 0) {
            for ((name, values) in styleValues) {
                val old = values[alignmentIndex].trim().toIntOrNull()
                val mapped = old?.let { SSA_LEGACY_ALIGNMENT[it] }
                if (mapped != null && mapped != old) {
                    val copy = values.toMutableList()
                    copy[alignmentIndex] = mapped.toString()
                    styleValues[name] = copy
                    out[styleLineIndex.getValue(name)] =
                        "Style: " + copy.joinToString(",")
                    changed = true
                }
            }
        }
    }

    val sFormat = styleFormat
    val eFormat = eventsFormat
    if (sFormat == null || eFormat == null || lastStyleLine < 0) {
        return if (changed) out.joinToString("\n") else text
    }
    val dialogueStyleIndex = eFormat.indexOf("style")
    val dialogueTextIndex = eFormat.indexOf("text")
    if (dialogueStyleIndex < 0 ||
        dialogueTextIndex != eFormat.lastIndex
    ) {
        return if (changed) out.joinToString("\n") else text
    }

    val generated = LinkedHashMap<String, List<String>>()
    val generatedByKey = HashMap<String, String>()
    var generatedCount = 0

    for (index in dialogueLines) {
        val raw = out[index]
        val body = raw.substringAfter(':', "")
        val fields = assSplitFields(body, eFormat.size)
        if (fields.size != eFormat.size) continue
        var dialogueText = fields[dialogueTextIndex]

        // تجاوز المحاذاة القديم \a يصير \an في ملف V4.
        if (legacyV4) {
            val converted = ASS_LEGACY_ALIGN_OVERRIDE.replace(
                dialogueText
            ) { match ->
                val mapped = SSA_LEGACY_ALIGNMENT[
                    match.groupValues[1].toInt()
                ]
                if (mapped != null) "\\an$mapped" else match.value
            }
            if (converted != dialogueText) {
                dialogueText = converted
                val copy = fields.toMutableList()
                copy[dialogueTextIndex] = converted
                out[index] = "Dialogue:" + copy.joinToString(",")
                changed = true
            }
        }

        val leading = ASS_LEADING_OVERRIDES.find(dialogueText)
            ?: continue
        val rest = dialogueText.substring(leading.value.length)
        val attrs = parseAssLeadingOverrides(leading.value)
        if (attrs.isEmpty()) continue
        // تغيير صفات منتصف السطر قبل نص مرئي: لا رفع
        // (انظر الحد أعلاه). كتلة ذيلية بعد آخر نص أو
        // مكرّرة لصفات الأول لا تغيّر شيئاً مرئياً فلا
        // تمنع — {\b1}نص{\b0} كان يُترك كله قبل الجولة 27.
        if (assMidlineBlocksBlockLift(rest, attrs)) {
            continue
        }

        val declaredStyle = fields[dialogueStyleIndex].trim()
        val baseName = attrs.resetStyle
            ?.takeIf { it in styleValues } ?: declaredStyle
        val base = styleValues[baseName] ?: continue

        val clone = base.toMutableList()
        var applied = false
        fun setField(field: String, value: String?) {
            if (value == null) return
            val fieldIndex = sFormat.indexOf(field)
            if (fieldIndex >= 0) {
                clone[fieldIndex] = value
                applied = true
            }
        }
        setField("bold", attrs.bold?.let { if (it) "-1" else "0" })
        setField("italic", attrs.italic?.let { if (it) "-1" else "0" })
        setField(
            "underline", attrs.underline?.let { if (it) "-1" else "0" }
        )
        setField(
            "strikeout", attrs.strikeout?.let { if (it) "-1" else "0" }
        )
        setField("fontsize", attrs.fontSize)
        // الجولة 29 (حزمة C): بقية صفات أول السطر
        // التي يقرأها Media3 من النمط — خط وألوان
        // ثانوية/حدّ/خلفية بشفافياتها وحدّ وظل
        // وتباعد — كانت تُجرَّد رغم أن النمط المولّد
        // يحملها. منتصف السطر يبقى حدّه الموثق.
        setField("fontname", attrs.fontName)
        setField("outline", attrs.outlineWidth)
        setField("shadow", attrs.shadowWidth)
        setField("spacing", attrs.spacing)
        fun setColorField(
            field: String,
            color: String?,
            alpha: String?
        ) {
            val fieldIndex = sFormat.indexOf(field)
            if (fieldIndex < 0 ||
                (color == null && alpha == null)
            ) {
                return
            }
            val colored = color
                ?: normalizeAssColor(clone[fieldIndex])
            if (colored != null) {
                // حقول لون النمط بلا & ختامية (تلك صيغة
                // التجاوز) — إبقاؤها يكسر قراءة بعض
                // المفكّكات للحقل.
                clone[fieldIndex] = (if (alpha != null) {
                    "&H" + alpha + colored.substring(4)
                } else {
                    colored
                }).removeSuffix("&")
                applied = true
            }
        }
        setColorField(
            "primarycolour", attrs.primaryColor, attrs.alpha
        )
        setColorField(
            "secondarycolour",
            attrs.secondaryColor, attrs.secondaryAlpha
        )
        setColorField(
            "outlinecolour",
            attrs.outlineColor, attrs.outlineAlpha
        )
        setColorField(
            "backcolour", attrs.backColor, attrs.backAlpha
        )

        val nameIndex = sFormat.indexOf("name")
        if (nameIndex < 0) continue
        // الجولة 27: صفات مطبّقة أصلاً في النمط الأساس
        // (ملف عولج في جولة سابقة فصار سطره يشير لنمط
        // مولّد بصفاته، أو تجاوز يكرّر نمطه) لا تولّد
        // نمطاً جديداً — بلا هذا كان كل ترحيل يضيف
        // AWGen آخر فوق سابقه بلا نهاية.
        if (!applied || clone == base) {
            // \r وحده: إشارة السطر إلى النمط المقصود تكفي.
            if (baseName != declaredStyle) {
                val copy = fields.toMutableList()
                copy[dialogueStyleIndex] =
                    fields[dialogueStyleIndex]
                        .takeWhile { it == ' ' || it == '\t' } +
                        baseName
                out[index] = "Dialogue:" + copy.joinToString(",")
                changed = true
            }
            continue
        }
        val key = baseName + "|" + clone.joinToString(",")
        val generatedName = generatedByKey.getOrPut(key) {
            generatedCount++
            var candidate = "AWGen$generatedCount"
            while (candidate in styleValues ||
                candidate in generated
            ) {
                generatedCount++
                candidate = "AWGen$generatedCount"
            }
            clone[nameIndex] = candidate
            generated[candidate] = clone.toList()
            candidate
        }
        val copy = fields.toMutableList()
        copy[dialogueStyleIndex] =
            fields[dialogueStyleIndex]
                .takeWhile { it == ' ' || it == '\t' } +
                generatedName
        out[index] = "Dialogue:" + copy.joinToString(",")
        changed = true
    }

    if (generated.isNotEmpty()) {
        val generatedLines = generated.values.map { values ->
            "Style: " + values.joinToString(",")
        }
        out.addAll(lastStyleLine + 1, generatedLines)
        changed = true
    }
    return if (changed) out.joinToString("\n") else text
}

/** ترقيم محاذاة SSA القديم ← ترقيم ASS (لوحة أرقام). */
private val SSA_LEGACY_ALIGNMENT: Map<Int, Int> = mapOf(
    1 to 1, 2 to 2, 3 to 3,
    5 to 7, 6 to 8, 7 to 9,
    9 to 4, 10 to 5, 11 to 6
)

// مسافات قبل أول كتلة لا نص مرئي قبلها، فالكتلة
// تسري على السطر كله كأنها في أوله تماماً.
private val ASS_LEADING_OVERRIDES = Regex("""^[ \t]*(\{[^}]*\})+""")
private val ASS_OVERRIDE_BLOCK = Regex("""\{[^}]*\}""")
private val ASS_LEGACY_ALIGN_OVERRIDE = Regex("""\\a(\d{1,2})(?!\d)""")

/** وسوم تجاوز تغيّر صفات الخط/اللون التي نرفعها لنمط. */
private val ASS_STYLE_TAGS = setOf(
    "b", "i", "u", "s", "c", "1c", "fs", "alpha", "1a", "r"
)

/**
 * وسوم ASS المعروفة بأطولها أولاً: قيمة الوسم ملتصقة
 * به بلا فاصل (\rDefault و\bord2)، فالمطابقة بأطول
 * وسم معروف وحدها تفرّق \b عن \bord و\r عن اسم النمط.
 */
private val ASS_KNOWN_TAGS = listOf(
    "alpha", "iclip", "xbord", "ybord", "xshad", "yshad",
    "blur", "bord", "clip", "move", "shad", "fscx", "fscy",
    "fad", "fax", "fay", "frx", "fry", "frz", "fsp", "org",
    "pbo", "pos", "an", "be", "fn", "fs", "kf", "ko",
    "1a", "2a", "3a", "4a", "1c", "2c", "3c", "4c",
    "a", "b", "c", "i", "k", "p", "q", "r", "s", "t", "u"
)

/** وسوم كتلة تجاوز واحدة مع قيمها، بترتيب ظهورها. */
private fun assOverrideTags(block: String): List<Pair<String, String>> {
    val tags = ArrayList<Pair<String, String>>()
    var i = 0
    while (i < block.length) {
        if (block[i] != '\\') {
            i++
            continue
        }
        val rest = block.substring(i + 1)
        val tag = ASS_KNOWN_TAGS.firstOrNull { known ->
            rest.startsWith(known, ignoreCase = true)
        }
        if (tag == null) {
            i++
            continue
        }
        val valueStart = i + 1 + tag.length
        var valueEnd = valueStart
        while (valueEnd < block.length &&
            block[valueEnd] != '\\' && block[valueEnd] != '}'
        ) {
            valueEnd++
        }
        tags += tag to block.substring(valueStart, valueEnd).trim()
        i = valueEnd
    }
    return tags
}

private data class AssLeadingOverrides(
    val bold: Boolean? = null,
    val italic: Boolean? = null,
    val underline: Boolean? = null,
    val strikeout: Boolean? = null,
    val primaryColor: String? = null,
    val alpha: String? = null,
    val fontSize: String? = null,
    val resetStyle: String? = null,
    // الجولة 29: خط/ألوان ثانوية/حدّ/ظل/تباعد.
    val fontName: String? = null,
    val secondaryColor: String? = null,
    val secondaryAlpha: String? = null,
    val outlineColor: String? = null,
    val outlineAlpha: String? = null,
    val backColor: String? = null,
    val backAlpha: String? = null,
    val outlineWidth: String? = null,
    val shadowWidth: String? = null,
    val spacing: String? = null
) {
    fun isEmpty(): Boolean =
        bold == null && italic == null && underline == null &&
            strikeout == null && primaryColor == null &&
            alpha == null && fontSize == null &&
            resetStyle == null && fontName == null &&
            secondaryColor == null && secondaryAlpha == null &&
            outlineColor == null && outlineAlpha == null &&
            backColor == null && backAlpha == null &&
            outlineWidth == null && shadowWidth == null &&
            spacing == null
}

/**
 * ينزع مقاطع التحويل المتحرك \t(...) بأقواس متوازنة
 * من كتلة تجاوز: وسومها الداخلية متحركة فلا تُرفع
 * لنمط ثابت (يكذب الحركة)، لكنها قبل الجولة 27 كانت
 * تحجب الصفات الثابتة حولها في الكتلة نفسها —
 * {\b1\t(0,500,\fscx120)} كان يفقد عريضه كله.
 */
private fun stripAssTransforms(block: String): String {
    if (!block.contains("\\t", ignoreCase = true)) return block
    val out = StringBuilder(block.length)
    var i = 0
    while (i < block.length) {
        if (block[i] == '\\' && i + 2 < block.length &&
            (block[i + 1] == 't' || block[i + 1] == 'T') &&
            block[i + 2] == '('
        ) {
            var depth = 0
            var j = i + 2
            while (j < block.length) {
                when (block[j]) {
                    '(' -> depth++
                    ')' -> {
                        depth--
                        if (depth == 0) {
                            j++
                            break
                        }
                    }
                }
                j++
            }
            i = j
        } else {
            out.append(block[i])
            i++
        }
    }
    return out.toString()
}

/**
 * هل في ذيل السطر كتلة تغيّر صفات مرفوعة قبل نص
 * مرئي؟ كتلة بعد آخر نص مرئي (إغلاق {\b0}/{\r}
 * ختامي) وكتلة تكرّر صفات الأول نفسها لا تغيّران
 * مرئياً فلا تمنعان الرفع؛ أي تغيير فعلي قبل نص
 * يمنع، لأن Media3 لا يمثّل قطعاً مختلفة داخل سطر.
 */
private fun assMidlineBlocksBlockLift(
    rest: String,
    leading: AssLeadingOverrides
): Boolean {
    for (block in ASS_OVERRIDE_BLOCK.findAll(rest)) {
        val attrs = parseAssLeadingOverrides(block.value)
        if (attrs.isEmpty()) continue
        val repeatsLeading =
            (attrs.bold == null || attrs.bold == leading.bold) &&
                (attrs.italic == null ||
                    attrs.italic == leading.italic) &&
                (attrs.underline == null ||
                    attrs.underline == leading.underline) &&
                (attrs.strikeout == null ||
                    attrs.strikeout == leading.strikeout) &&
                (attrs.primaryColor == null ||
                    attrs.primaryColor == leading.primaryColor) &&
                (attrs.alpha == null ||
                    attrs.alpha == leading.alpha) &&
                (attrs.fontSize == null ||
                    attrs.fontSize == leading.fontSize) &&
                (attrs.fontName == null ||
                    attrs.fontName == leading.fontName) &&
                (attrs.secondaryColor == null ||
                    attrs.secondaryColor ==
                    leading.secondaryColor) &&
                (attrs.secondaryAlpha == null ||
                    attrs.secondaryAlpha ==
                    leading.secondaryAlpha) &&
                (attrs.outlineColor == null ||
                    attrs.outlineColor == leading.outlineColor) &&
                (attrs.outlineAlpha == null ||
                    attrs.outlineAlpha == leading.outlineAlpha) &&
                (attrs.backColor == null ||
                    attrs.backColor == leading.backColor) &&
                (attrs.backAlpha == null ||
                    attrs.backAlpha == leading.backAlpha) &&
                (attrs.outlineWidth == null ||
                    attrs.outlineWidth == leading.outlineWidth) &&
                (attrs.shadowWidth == null ||
                    attrs.shadowWidth == leading.shadowWidth) &&
                (attrs.spacing == null ||
                    attrs.spacing == leading.spacing) &&
                attrs.resetStyle == null
        if (repeatsLeading) continue
        val after = rest.substring(block.range.last + 1)
        val visibleAfter = ASS_OVERRIDE_BLOCK.replace(after, "")
            .replace("\\N", "").replace("\\n", "")
            .any { it != ' ' && it != '\t' }
        if (visibleAfter) return true
    }
    return false
}

/** صفات كتل التجاوز الأولى في سطر حوار ASS. */
private fun parseAssLeadingOverrides(
    leadingBlocks: String
): AssLeadingOverrides {
    var result = AssLeadingOverrides()
    for ((tag, value) in assOverrideTags(
        stripAssTransforms(leadingBlocks)
    )) {
        result = when (tag) {
            // \b1 عريض، \b0 عادي، أو وزن خط 100–900.
            "b" -> value.toIntOrNull()?.let {
                result.copy(bold = it == 1 || it >= 600)
            } ?: result
            "i" -> value.toIntOrNull()?.let {
                result.copy(italic = it != 0)
            } ?: result
            "u" -> value.toIntOrNull()?.let {
                result.copy(underline = it != 0)
            } ?: result
            "s" -> value.toIntOrNull()?.let {
                result.copy(strikeout = it != 0)
            } ?: result
            "c", "1c" -> normalizeAssColor(value)?.let {
                result.copy(primaryColor = it)
            } ?: result
            "alpha", "1a" -> normalizeAssAlpha(value)?.let {
                result.copy(alpha = it)
            } ?: result
            // الجولة 34 (حزمة ج، عيب كونان): toFloatOrNull
            // يقبل «Infinity»/«NaN» فتجتاز >0 و>=0
            // وتُنسخ نصاً إلى نمط AWGen فيقرأ Media3
            // حجماً/حداً غير منتهٍ فتختفي الترجمة.
            // المنتهي فقط، وبسقف معقول لحجم الخط.
            "fs" -> value.toFloatOrNull()
                ?.takeIf { it.isFinite() && it > 0f && it <= 1000f }
                ?.let { result.copy(fontSize = value) } ?: result
            // الجولة 29: اسم خط بلا فاصلة (فاصل حقول
            // النمط) وبلا قوس، وألوان/شفافيات بقية
            // القنوات، وحدّ/ظل/تباعد أعداد غير سالبة.
            "fn" -> value.takeIf {
                it.isNotEmpty() && ',' !in it && '{' !in it
            }?.let { result.copy(fontName = it) } ?: result
            "2c" -> normalizeAssColor(value)?.let {
                result.copy(secondaryColor = it)
            } ?: result
            "3c" -> normalizeAssColor(value)?.let {
                result.copy(outlineColor = it)
            } ?: result
            "4c" -> normalizeAssColor(value)?.let {
                result.copy(backColor = it)
            } ?: result
            "2a" -> normalizeAssAlpha(value)?.let {
                result.copy(secondaryAlpha = it)
            } ?: result
            "3a" -> normalizeAssAlpha(value)?.let {
                result.copy(outlineAlpha = it)
            } ?: result
            "4a" -> normalizeAssAlpha(value)?.let {
                result.copy(backAlpha = it)
            } ?: result
            "bord" -> value.toFloatOrNull()
                ?.takeIf { it.isFinite() && it >= 0f && it <= 100f }
                ?.let { result.copy(outlineWidth = value) }
                ?: result
            "shad" -> value.toFloatOrNull()
                ?.takeIf { it.isFinite() && it >= 0f && it <= 100f }
                ?.let { result.copy(shadowWidth = value) }
                ?: result
            "fsp" -> value.toFloatOrNull()
                ?.takeIf { it.isFinite() && it in -1000f..1000f }
                ?.let { result.copy(spacing = value) }
                ?: result
            "r" -> if (value.isNotEmpty()) {
                result.copy(resetStyle = value)
            } else {
                result
            }
            else -> result
        }
    }
    return result
}

/** لون ASS بصيغة &HAABBGGRR& كاملة، أو null إن فسد. */
private fun normalizeAssColor(raw: String): String? {
    val hex = raw.trim()
        .removePrefix("&H").removePrefix("&h")
        .removeSuffix("&")
    if (hex.isEmpty() || hex.length > 8 ||
        hex.any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' }
    ) {
        return null
    }
    val padded = hex.uppercase().padStart(
        if (hex.length <= 6) 6 else 8, '0'
    )
    return "&H" + (if (padded.length == 6) "00$padded" else padded) + "&"
}

/** شفافية ASS بصيغة رقمين سداسيين، أو null إن فسدت. */
private fun normalizeAssAlpha(raw: String): String? {
    val hex = raw.trim()
        .removePrefix("&H").removePrefix("&h")
        .removeSuffix("&")
    if (hex.isEmpty() || hex.length > 2 ||
        hex.any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' }
    ) {
        return null
    }
    return hex.uppercase().padStart(2, '0')
}

/** أسماء حقول سطر Format بأحرف صغيرة. */
private fun assFormatFields(formatLine: String): List<String> =
    formatLine.substringAfter(':')
        .split(',')
        .map { it.trim().lowercase() }

/**
 * تقسيم حقول ASS بعدد حقول Format: الحقل الأخير
 * (نص الحوار عادة) قد يحمل فواصل فلا يُقسَّم.
 */
private fun assSplitFields(body: String, fieldCount: Int): List<String> {
    if (fieldCount <= 0) return emptyList()
    return body.split(',', limit = fieldCount)
}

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
        val stored = storedExternalSubtitleBytes(format, bytes)
        tmp.writeBytes(stored)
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

/**
 * بايتات ترجمة كما تُحفظ في التخزين الدائم، أياً كان
 * باب دخولها (إرفاق/استعادة نسخة/ترحيل ملف قديم):
 * الجولة 24 تطبيع الترميز إلى UTF-8، والجولة 26 رفع
 * تنسيق ASS إلى أنماط يقرأها Media3. فشل أي خطوة
 * يُبقي ما قبلها — ملف أصلي سليم خير من لا ملف.
 * ثابتة عند التكرار: بايتات محفوظة بهذه الدالة تعود
 * منها كما هي، فالترحيل المتكرر لا يعبث.
 */
internal fun storedExternalSubtitleBytes(
    format: ExternalSubtitleFormat,
    bytes: ByteArray
): ByteArray {
    val normalized = runCatching {
        normalizeExternalSubtitleBytes(bytes)
    }.getOrDefault(bytes)
    // مهمة 366: تطبيع TTML إلى UTF-8 يبقي إعلان XML
    // بترميزه القديم (utf-16/windows-1256) فيقرأ
    // مفكّك Media3 البايتات الجديدة بالترميز المعلن
    // القديم فتتشوّه الترجمة أو تفشل — يُعاد كتابة
    // الإعلان إلى UTF-8 بعد التطبيع.
    if (format == ExternalSubtitleFormat.TTML) {
        return rewriteTtmlEncodingDeclaration(normalized)
    }
    if (format != ExternalSubtitleFormat.ASS) return normalized
    return runCatching {
        enhanceAssSubtitle(
            String(normalized, Charsets.UTF_8)
        ).toByteArray(Charsets.UTF_8)
    }.getOrDefault(normalized)
}

/**
 * إعادة كتابة `encoding` في إعلان XML الافتتاحي إلى
 * UTF-8 (البايتات مطبَّعة إليه أصلاً). بلا إعلان أو
 * بلا سمة ترميز يبقى النص كما هو (الافتراض UTF-8)،
 * وبايتات ليست UTF-8 صالحاً (فشل التطبيع) تُترك
 * حرفياً فلا يُكذَّب إعلانها.
 */
internal fun rewriteTtmlEncodingDeclaration(
    utf8Bytes: ByteArray
): ByteArray {
    if (!isValidUtf8(utf8Bytes)) return utf8Bytes
    val text = String(utf8Bytes, Charsets.UTF_8)
    val declaration = TTML_XML_DECLARATION.find(text)
        ?: return utf8Bytes
    val rewritten = TTML_ENCODING_ATTRIBUTE.replace(
        declaration.value
    ) { match ->
        "${match.groupValues[1]}UTF-8${match.groupValues[2]}"
    }
    if (rewritten == declaration.value) return utf8Bytes
    return text.replaceRange(
        declaration.range, rewritten
    ).toByteArray(Charsets.UTF_8)
}

private val TTML_XML_DECLARATION = Regex(
    """\A\s*<\?xml\s[^?]*\?>"""
)
private val TTML_ENCODING_ATTRIBUTE = Regex(
    """(?i)(encoding\s*=\s*["'])[^"']*(["'])"""
)

/**
 * الجولة 27 — ترحيل ترجمات مخزّنة قبل معالجتها:
 * ملف أُرفق قبل الجولة 26 بقي بتنسيق ASS المجرّد
 * (وقبل 24 بترميزه القديم المشوّه) حتى يعيد المستخدم
 * إرفاقه بيده — حدّ الجولة 26 الموثق. الآن عند
 * الإقلاع في الخلفية: كل ملف مخزّن صالح الاسم
 * والحجم يمرّ بـ[storedExternalSubtitleBytes] ويُكتب
 * مكانه (مؤقت + إعادة تسمية) فقط إن تغيّر فعلاً،
 * فيعالج القديم مرة ويصمت بعدها لثبات المعالجة.
 * [shouldWrite] يُفحص قبل كتابة كل ملف: بوابة
 * الاستعادة تجعله false إن بدأت استعادة أثناء
 * الترحيل فلا يكتب فوق ملفاتها، والمستدعي يعيد
 * الترحيل بعدها. يعيد عدد الملفات المعالجة فعلاً.
 * حدّ صادق: ملف يُشغَّل لحظة ترحيله يُستبدل بمعالج
 * مكافئ المحتوى — المشغّل قرأ نسخته أو يقرأ الجديدة.
 */
internal fun migrateStoredExternalSubtitlesInDir(
    dir: File,
    shouldWrite: () -> Boolean = { true }
): Int {
    val files = dir.listFiles()?.filter {
        it.isFile && isExternalSubtitleFileName(it.name) &&
            it.length() in 1..MAX_EXTERNAL_SUBTITLE_BYTES
    } ?: return 0
    var migrated = 0
    for (file in files) {
        val format = externalSubtitleFormatOfName(file.name)
            ?: continue
        val done = runCatching {
            val bytes = file.readBytes()
            val stored = storedExternalSubtitleBytes(format, bytes)
            if (stored.contentEquals(bytes)) {
                false
            } else if (!shouldWrite()) {
                false
            } else {
                val tmp = File(dir, "${file.name}.migrate-tmp")
                tmp.writeBytes(stored)
                if (!tmp.renameTo(file)) {
                    tmp.copyTo(file, overwrite = true)
                    tmp.delete()
                }
                true
            }
        }.getOrDefault(false)
        if (done) migrated++
    }
    return migrated
}
