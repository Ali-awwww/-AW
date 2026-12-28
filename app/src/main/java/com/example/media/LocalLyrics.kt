package com.example.media

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * الجولة 22 (حزمة B — بند خطة التفوق 3): كلمات/نص
 * محلي متزامن، بلا أي تنزيل خارجي إطلاقاً. مصدران
 * فقط، وكلاهما على الجهاز:
 *
 * 1. ملف `.lrc` بجانب الملف الصوتي بنفس الاسم
 *    (`lecture.mp3` ← `lecture.lrc`).
 * 2. النص المضمّن في وسوم الملف نفسه إن وجد:
 *    ID3 ‏USLT/SYLT، تعليق Vorbis ‏(FLAC/Ogg/Opus)
 *    ‏`LYRICS`، وذرة MP4 ‏`©lyr`.
 *
 * لا إنترنت لهذه الميزة أبداً: رابط http/https لا
 * يُجلب منه شيء، وغياب الكلمات يُقال بصدق (يُخفى
 * الزر) ولا يُختلق نص. النص المضمّن إن حمل طوابع
 * LRC عومل متزامناً، وإن خلا منها فهو نص عادي.
 */
enum class LyricsSource {
    SIBLING_LRC,
    EMBEDDED
}

/**
 * سطر كلمات واحد. [timeMs] موضعه في المقطع؛ سطر
 * بلا طابع داخل ملف متزامن يرث وقت السطر الموقوت
 * قبله (أو 0 إن سبق الجميع) حتى تبقى الأوقات
 * غير متناقصة لبحث المزامنة، لكن [isTimed] تبقى
 * false فلا يُنقَر للقفز ولا يُدّعى له وقت لم
 * يكتبه الملف. في النص العادي كل الأوقات 0.
 */
data class LyricLine(
    val timeMs: Long,
    val text: String,
    val isTimed: Boolean
)

data class LocalLyrics(
    val lines: List<LyricLine>,
    val isSynced: Boolean,
    val source: LyricsSource
)

/** سقف قراءة ملف كلمات مجاور — نص حقيقي أصغر بكثير. */
const val MAX_LYRICS_FILE_BYTES: Long = 4L * 1024 * 1024

/** سقف حمولة وسم كلمات مضمّن واحد يُقرأ للذاكرة. */
const val MAX_EMBEDDED_LYRICS_BYTES: Long = 4L * 1024 * 1024

/** سقف أسطر معروضة — حماية من ملف شاذ لا من نص حقيقي. */
const val MAX_LYRIC_LINES: Int = 5000

/**
 * حدّ وسم `[offset:]` بالميللي ثانية (±60 ثانية):
 * إزاحة حقيقية لضبط المزامنة لا تتجاوز ثوانٍ، وقيمة
 * ضخمة في ملف شاذ (مثل ‎-999999999999‎) كانت تزيح كل
 * الأسطر سنوات فلا يُظلَّل سطر أبداً ويقفز النقر
 * بالمشغّل خارج المقطع، أو تصفّر كل الأوقات فيُظلَّل
 * آخر سطر من أول ثانية. تُقصّ عند الحد لا تُرفض،
 * فيبقى اتجاه الإزاحة المقصود ضمن زمن المقطع.
 */
const val MAX_LYRICS_OFFSET_MS: Long = 60_000L

private val WINDOWS_1256: Charset = Charset.forName("windows-1256")

// ---------------------------------------------------------------------------
// فكّ الترميز
// ---------------------------------------------------------------------------

/**
 * يفكّ بايتات ملف كلمات نصاً: BOM صريح أولاً
 * (UTF-8/UTF-16LE/BE)، ثم UTF-16 بلا BOM يُكشف من
 * نمط بايتاته العالية، ثم UTF-8 صارم، وإن فشل
 * فالعربية Windows-1256 — ترميزة ملفات `.lrc`
 * العربية القديمة الشائعة، وبايتاتها ليست UTF-8
 * سليماً فلا تتنازع الترميزتين على ملف واحد عملياً.
 */
fun decodeLyricsBytes(bytes: ByteArray): String {
    if (bytes.size >= 3 &&
        bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() &&
        bytes[2] == 0xBF.toByte()
    ) {
        return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
    }
    if (bytes.size >= 2 &&
        bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()
    ) {
        return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
    }
    if (bytes.size >= 2 &&
        bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()
    ) {
        return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
    }
    detectUtf16WithoutBom(bytes)?.let { charset ->
        return String(bytes, charset)
    }
    decodeStrictUtf8(bytes)?.let { return it }
    return String(bytes, WINDOWS_1256)
}

private fun decodeStrictUtf8(bytes: ByteArray): String? = try {
    Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(bytes))
        .toString()
} catch (_: Exception) {
    null
}

/**
 * كشف UTF-16 بلا BOM: في نص عربي/ASCII البايت
 * العالي لكل حرف إما 0x00 (ASCII وطوابع الوقت)
 * أو 0x06 (الحروف العربية U+06xx). إن غلب ذلك
 * على مواضع فردية فهو LE، وإن غلب على زوجية
 * فهو BE. ملف Windows-1256 أحادي البايت لا
 * يطابق النمط لأن بايتاته العربية 0xC0+ متناثرة
 * المواضع، وUTF-8 العربي بايتاته 0xD8/0xD9.
 */
private fun detectUtf16WithoutBom(bytes: ByteArray): Charset? {
    val probe = minOf(bytes.size, 1024)
    if (probe < 32) return null
    var oddHigh = 0
    var evenHigh = 0
    var pairs = 0
    var i = 0
    while (i + 1 < probe) {
        if (bytes[i] == 0.toByte() || bytes[i] == 0x06.toByte()) evenHigh++
        if (bytes[i + 1] == 0.toByte() || bytes[i + 1] == 0x06.toByte()) {
            oddHigh++
        }
        pairs++
        i += 2
    }
    val threshold = pairs * 17 / 20
    if (oddHigh >= threshold && evenHigh < pairs / 4) {
        return Charsets.UTF_16LE
    }
    if (evenHigh >= threshold && oddHigh < pairs / 4) {
        return Charsets.UTF_16BE
    }
    return null
}

// ---------------------------------------------------------------------------
// محلّل LRC / النص العادي
// ---------------------------------------------------------------------------

/**
 * طابع وقت في أول السطر: `[mm:ss.xx]` وأخواتها —
 * كسر 1–3 أرقام (عُشر/جزء من مئة/مللي) بنقطة أو
 * فاصلة، أو بلا كسر، أو `[hh:mm:ss.xx]` للمحاضرات
 * الطويلة. ثوانٍ ≥ 60 ليست طابعاً.
 */
private val LRC_TIME_TAG = Regex(
    """^\[(\d{1,3}):(\d{1,2})(?::(\d{1,2}))?(?:[.:](\d{1,3}))?\]"""
)

/** وسم وصف `[ti:...]` ‏`[ar:...]` ‏`[offset:+500]` إلخ. */
private val LRC_META_TAG = Regex("""^\[([A-Za-z#][A-Za-z0-9#]*):([^\]]*)\]""")

/** طابع كلمة داخل السطر (Enhanced LRC) — يُحذف ويبقى النص. */
private val LRC_WORD_TAG = Regex("""<\d{1,3}:\d{1,2}(?::\d{1,2})?(?:[.:]\d{1,3})?>""")

private data class RawLyricEntry(
    val rawTimeMs: Long?,
    val text: String,
    val order: Int
)

/**
 * يحلّل نص كلمات (محتوى `.lrc` أو نصاً مضمّناً)
 * إلى أسطر، أو null إن لا نص فعلي فيه (فارغ، أو
 * أوسمة وصف فقط، أو طوابع بلا كلمات).
 *
 * - طوابع متعددة للسطر الواحد تتوسع أسطراً
 *   مكررة بأوقاتها (لازمة تتكرر).
 * - `[offset:]` أخير قيمة في الملف تحكم الكل
 *   أينما وقعت: الوقت الفعّال = الطابع − offset
 *   (الموجب يقدّم الكلمات، اتفاق صيغة LRC)،
 *   مقصوصاً عند الصفر، وoffset نفسه مقصوص عند
 *   ±[MAX_LYRICS_OFFSET_MS] فلا يخرج سطر عن زمن
 *   المقطع بقيمة شاذة.
 * - أوسمة الوصف لا تظهر أسطراً.
 * - سطر بلا طابع = نص عادي: إن خلا الملف كله من
 *   الطوابع فالنتيجة نص عادي بفقراته، وإن اختلط
 *   بقي السطر في موضعه مورّثاً وقت ما قبله دون
 *   ادعاء طابع له.
 * - سطر موقوت فارغ النص فاصل صمت يبقى (يُطفئ
 *   تظليل ما قبله)، إلا في ذيل الملف فيُحذف.
 */
fun parseLyricsText(text: String, source: LyricsSource): LocalLyrics? {
    val normalized = text
        .removePrefix("﻿")
        .replace("\r\n", "\n")
        .replace('\r', '\n')
    var offsetMs = 0L
    val entries = ArrayList<RawLyricEntry>()
    var order = 0
    for (rawLine in normalized.split('\n')) {
        var rest = rawLine.trim()
        val times = ArrayList<Long>()
        var consumedTag = true
        while (consumedTag) {
            consumedTag = false
            val timeMatch = LRC_TIME_TAG.find(rest)
            if (timeMatch != null) {
                val parsed = parseLrcTimeTag(timeMatch)
                if (parsed != null) {
                    times.add(parsed)
                    rest = rest.substring(timeMatch.value.length).trimStart()
                    consumedTag = true
                    continue
                }
            }
            val metaMatch = LRC_META_TAG.find(rest)
            if (metaMatch != null) {
                if (metaMatch.groupValues[1].equals("offset", ignoreCase = true)) {
                    metaMatch.groupValues[2].trim().toLongOrNull()
                        ?.let {
                            offsetMs = it.coerceIn(
                                -MAX_LYRICS_OFFSET_MS,
                                MAX_LYRICS_OFFSET_MS
                            )
                        }
                }
                rest = rest.substring(metaMatch.value.length).trimStart()
                consumedTag = true
            }
        }
        val cleanText = rest.replace(LRC_WORD_TAG, "").trim()
        if (times.isEmpty()) {
            entries.add(RawLyricEntry(null, cleanText, order++))
        } else {
            for (time in times) {
                entries.add(RawLyricEntry(time, cleanText, order++))
            }
        }
        if (entries.size > MAX_LYRIC_LINES * 2) break
    }

    val hasTimed = entries.any { it.rawTimeMs != null }
    if (!hasTimed) {
        return plainLyrics(entries.map { it.text }, source)
    }

    // سطر بلا طابع يرث وقت آخر موقوت قبله في ترتيب
    // الملف (قبل الفرز)، أو -1 إن سبق الجميع فيتصدر.
    var lastTimedMs = -1L
    val anchored = entries.map { entry ->
        val raw = entry.rawTimeMs
        if (raw != null) {
            val effective = (raw - offsetMs).coerceAtLeast(0L)
            lastTimedMs = effective
            Triple(effective, entry, true)
        } else {
            Triple(lastTimedMs, entry, false)
        }
    }
    val sorted = anchored
        // فارغ بلا طابع داخل ملف متزامن: ضجيج يُحذف.
        .filter { (_, entry, timed) -> timed || entry.text.isNotEmpty() }
        .sortedWith(compareBy({ it.first }, { it.second.order }))
    val lines = ArrayList<LyricLine>()
    var previousMs = 0L
    for ((sortMs, entry, timed) in sorted) {
        val timeMs = if (timed) sortMs else maxOf(sortMs, 0L)
        val monotonic = maxOf(timeMs, previousMs)
        previousMs = monotonic
        lines.add(LyricLine(monotonic, entry.text, timed))
        if (lines.size >= MAX_LYRIC_LINES) break
    }
    while (lines.isNotEmpty() && lines.last().text.isEmpty()) {
        lines.removeAt(lines.lastIndex)
    }
    if (lines.none { it.text.isNotEmpty() }) return null
    return LocalLyrics(lines, isSynced = true, source = source)
}

private fun parseLrcTimeTag(match: MatchResult): Long? {
    val first = match.groupValues[1].toLongOrNull() ?: return null
    val second = match.groupValues[2].toLongOrNull() ?: return null
    val third = match.groupValues[3].toLongOrNull()
    val fraction = match.groupValues[4]
    val fractionMs = when (fraction.length) {
        0 -> 0L
        1 -> fraction.toLong() * 100
        2 -> fraction.toLong() * 10
        else -> fraction.toLong()
    }
    return if (third != null) {
        // [hh:mm:ss.xx]
        if (second >= 60 || third >= 60) return null
        ((first * 60 + second) * 60 + third) * 1000 + fractionMs
    } else {
        // [mm:ss.xx] — الدقائق قد تتجاوز 59 في محاضرة.
        if (second >= 60) return null
        (first * 60 + second) * 1000 + fractionMs
    }
}

/** نص عادي: فقرات كما هي، فراغات متتالية تنكمش لواحد. */
private fun plainLyrics(texts: List<String>, source: LyricsSource): LocalLyrics? {
    val lines = ArrayList<LyricLine>()
    for (text in texts) {
        if (text.isEmpty()) {
            if (lines.isNotEmpty() && lines.last().text.isNotEmpty()) {
                lines.add(LyricLine(0L, "", isTimed = false))
            }
        } else {
            lines.add(LyricLine(0L, text, isTimed = false))
        }
        if (lines.size >= MAX_LYRIC_LINES) break
    }
    while (lines.isNotEmpty() && lines.last().text.isEmpty()) {
        lines.removeAt(lines.lastIndex)
    }
    if (lines.none { it.text.isNotEmpty() }) return null
    return LocalLyrics(lines, isSynced = false, source = source)
}

/**
 * مؤشر السطر الجاري عند [positionMs]: آخر سطر
 * وقته ≤ الموضع، أو -1 قبل أول سطر/في نص عادي.
 * بحث ثنائي — أوقات الأسطر غير متناقصة بضمان
 * المحلّل. يُستدعى مع كل نبضة موضع (250ms).
 */
fun activeLyricIndex(lyrics: LocalLyrics, positionMs: Long): Int {
    if (!lyrics.isSynced || lyrics.lines.isEmpty()) return -1
    var low = 0
    var high = lyrics.lines.lastIndex
    var result = -1
    while (low <= high) {
        val mid = (low + high) ushr 1
        if (lyrics.lines[mid].timeMs <= positionMs) {
            result = mid
            low = mid + 1
        } else {
            high = mid - 1
        }
    }
    return result
}

// ---------------------------------------------------------------------------
// ملف .lrc المجاور
// ---------------------------------------------------------------------------

/**
 * درز نقي: اسم ملف الكلمات المجاور في قائمة مجلد —
 * نفس اسم الملف الصوتي بامتداد `.lrc`، بلا حساسية
 * لحالة الأحرف، ويعيد الاسم الفعلي كما في القائمة.
 * لا شيء → null. أسماء أخرى (`song.en.lrc`،
 * `lyrics.lrc`) ليست «نفس الاسم» فتُتجاهل.
 */
fun siblingLyricsFileName(
    audioFileName: String,
    dirFileNames: List<String>
): String? {
    val dot = audioFileName.lastIndexOf('.')
    val base = if (dot > 0) audioFileName.substring(0, dot) else audioFileName
    if (base.isBlank()) return null
    val wanted = "$base.lrc"
    return dirFileNames.firstOrNull { it.equals(wanted, ignoreCase = true) }
}

// ---------------------------------------------------------------------------
// النص المضمّن في الوسوم
// ---------------------------------------------------------------------------

/**
 * قارئ بايتات قابل للقفز: محلّلات الوسوم تقفز فوق
 * الحمولات الكبيرة (غلاف مضمّن، بيانات صوت) ولا
 * تقرأ إلا وسم الكلمات نفسه، فلا يُحمَّل ملف
 * محاضرة كامل في الذاكرة بحثاً عن نص.
 */
internal interface LyricsByteReader {
    val length: Long
    fun readAt(offset: Long, count: Int): ByteArray
}

internal class ByteArrayLyricsReader(
    private val bytes: ByteArray
) : LyricsByteReader {
    override val length: Long get() = bytes.size.toLong()
    override fun readAt(offset: Long, count: Int): ByteArray {
        if (offset < 0 || offset >= bytes.size || count <= 0) {
            return ByteArray(0)
        }
        val end = minOf(bytes.size.toLong(), offset + count).toInt()
        return bytes.copyOfRange(offset.toInt(), end)
    }
}

internal class FileLyricsReader(
    private val file: RandomAccessFile
) : LyricsByteReader {
    override val length: Long get() = file.length()
    override fun readAt(offset: Long, count: Int): ByteArray {
        if (offset < 0 || count <= 0) return ByteArray(0)
        val available = file.length() - offset
        if (available <= 0) return ByteArray(0)
        val toRead = minOf(count.toLong(), available).toInt()
        val buffer = ByteArray(toRead)
        file.seek(offset)
        file.readFully(buffer)
        return buffer
    }
}

/** كلمات مضمّنة من بايتات ملف (أو رأس ملف) — للاختبار والرابط المحتوى. */
fun embeddedLyricsFromBytes(bytes: ByteArray): LocalLyrics? =
    embeddedLyrics(ByteArrayLyricsReader(bytes))

/**
 * يفحص توقيع الملف ويوجّه لمحلّل وسمه: ID3
 * (MP3 وأخواته)، FLAC، Ogg (Vorbis/Opus)، أو
 * حاوية MP4. صيغة لا وسم كلمات معروف لها عندنا
 * (WAV مثلاً) → null بصدق. لا يرمي أبداً: ملف
 * تالف/مبتور يعيد null لا انهياراً.
 */
internal fun embeddedLyrics(reader: LyricsByteReader): LocalLyrics? {
    return try {
        val head = reader.readAt(0, 12)
        when {
            head.startsWithAscii("ID3") -> parseId3Lyrics(reader)
            head.startsWithAscii("fLaC") -> parseFlacLyrics(reader)
            head.startsWithAscii("OggS") -> parseOggLyrics(reader)
            head.size >= 8 && head.asciiAt(4, 4) == "ftyp" ->
                parseMp4Lyrics(reader)
            else -> null
        }
    } catch (_: Exception) {
        null
    }
}

private fun ByteArray.startsWithAscii(prefix: String): Boolean {
    if (size < prefix.length) return false
    for (i in prefix.indices) {
        if (this[i] != prefix[i].code.toByte()) return false
    }
    return true
}

private fun ByteArray.asciiAt(offset: Int, count: Int): String {
    if (offset + count > size) return ""
    return String(this, offset, count, Charsets.ISO_8859_1)
}

private fun ByteArray.u32beAt(offset: Int): Long {
    if (offset + 4 > size) return -1
    return ((this[offset].toLong() and 0xFF) shl 24) or
        ((this[offset + 1].toLong() and 0xFF) shl 16) or
        ((this[offset + 2].toLong() and 0xFF) shl 8) or
        (this[offset + 3].toLong() and 0xFF)
}

private fun ByteArray.u32leAt(offset: Int): Long {
    if (offset + 4 > size) return -1
    return (this[offset].toLong() and 0xFF) or
        ((this[offset + 1].toLong() and 0xFF) shl 8) or
        ((this[offset + 2].toLong() and 0xFF) shl 16) or
        ((this[offset + 3].toLong() and 0xFF) shl 24)
}

// --- ID3v2 ---------------------------------------------------------------

private fun parseId3Lyrics(reader: LyricsByteReader): LocalLyrics? {
    val header = reader.readAt(0, 10)
    if (header.size < 10 || !header.startsWithAscii("ID3")) return null
    val major = header[3].toInt() and 0xFF
    if (major !in 2..4) return null
    val flags = header[5].toInt() and 0xFF
    val tagSize = synchsafe(header, 6) ?: return null
    val tagEnd = minOf(reader.length, 10L + tagSize)
    var pos = 10L
    // ترويسة ممتدة: v2.3 حجمها لا يشمل بايتات الحجم
    // الأربعة، v2.4 حجم synchsafe يشمل نفسه.
    if (flags and 0x40 != 0 && major >= 3) {
        val ext = reader.readAt(pos, 4)
        if (ext.size < 4) return null
        pos += if (major == 4) {
            synchsafe(ext, 0) ?: return null
        } else {
            4 + ext.u32beAt(0)
        }
    }
    val tagUnsync = flags and 0x80 != 0
    var unsyncedText: String? = null
    var syncedLines: List<LyricLine>? = null
    var framesWalked = 0
    while (pos < tagEnd && framesWalked < 512) {
        framesWalked++
        val frameId: String
        val frameSize: Long
        val headerSize: Int
        var frameUnsync = tagUnsync
        if (major == 2) {
            val fh = reader.readAt(pos, 6)
            if (fh.size < 6) break
            frameId = fh.asciiAt(0, 3)
            frameSize = ((fh[3].toLong() and 0xFF) shl 16) or
                ((fh[4].toLong() and 0xFF) shl 8) or
                (fh[5].toLong() and 0xFF)
            headerSize = 6
        } else {
            val fh = reader.readAt(pos, 10)
            if (fh.size < 10) break
            frameId = fh.asciiAt(0, 4)
            frameSize = if (major == 4) {
                synchsafe(fh, 4) ?: break
            } else {
                fh.u32beAt(4)
            }
            if (major == 4 && (fh[9].toInt() and 0x02) != 0) {
                frameUnsync = true
            }
            headerSize = 10
        }
        // حشو أو إطار فاسد: انتهى الوسم فعلياً.
        if (frameId.isEmpty() || frameId[0] == '\u0000' ||
            !frameId.all { it.isLetterOrDigit() }
        ) {
            break
        }
        if (frameSize < 0 || pos + headerSize + frameSize > tagEnd) break
        val isLyricsFrame = frameId == "USLT" || frameId == "ULT" ||
            frameId == "SYLT" || frameId == "SLT"
        if (isLyricsFrame && frameSize in 1..MAX_EMBEDDED_LYRICS_BYTES) {
            var payload = reader.readAt(pos + headerSize, frameSize.toInt())
            if (frameUnsync) payload = deUnsynchronise(payload)
            if (frameId == "SYLT" || frameId == "SLT") {
                if (syncedLines == null) {
                    syncedLines = parseSyltPayload(payload)
                }
            } else if (unsyncedText == null) {
                unsyncedText = parseUsltPayload(payload)
            }
            if (syncedLines != null && unsyncedText != null) break
        }
        pos += headerSize + frameSize
    }
    // SYLT متزامن بطبيعته فيتقدّم؛ USLT قد يحمل
    // طوابع LRC فيُحلَّل كذلك، وإلا فهو نص عادي.
    syncedLines?.takeIf { lines -> lines.any { it.text.isNotEmpty() } }
        ?.let { lines ->
            return LocalLyrics(
                lines.take(MAX_LYRIC_LINES),
                isSynced = true,
                source = LyricsSource.EMBEDDED
            )
        }
    return unsyncedText?.let { parseLyricsText(it, LyricsSource.EMBEDDED) }
}

private fun synchsafe(bytes: ByteArray, offset: Int): Long? {
    if (offset + 4 > bytes.size) return null
    var value = 0L
    for (i in 0 until 4) {
        val b = bytes[offset + i].toInt() and 0xFF
        if (b and 0x80 != 0) return null
        value = (value shl 7) or b.toLong()
    }
    return value
}

/** فكّ unsynchronisation: ‏FF 00 ← FF. */
private fun deUnsynchronise(bytes: ByteArray): ByteArray {
    if (bytes.none { it == 0xFF.toByte() }) return bytes
    val out = ArrayList<Byte>(bytes.size)
    var i = 0
    while (i < bytes.size) {
        out.add(bytes[i])
        if (bytes[i] == 0xFF.toByte() && i + 1 < bytes.size &&
            bytes[i + 1] == 0.toByte()
        ) {
            i++
        }
        i++
    }
    return ByteArray(out.size) { out[it] }
}

/**
 * موضع ما بعد واصف USLT/SYLT المنتهي بصفر (أو
 * صفرين بمحاذاة UTF-16)، أو -1 إن لم ينتهِ.
 * الحمولة: ترميز(1) + لغة(3) + واصف + نص.
 */
private fun id3DescriptorEnd(payload: ByteArray, encoding: Int): Int {
    var i = 4
    if (encoding == 1 || encoding == 2) {
        while (i + 1 < payload.size) {
            if (payload[i] == 0.toByte() && payload[i + 1] == 0.toByte()) {
                return i + 2
            }
            i += 2
        }
        return -1
    }
    while (i < payload.size) {
        if (payload[i] == 0.toByte()) return i + 1
        i++
    }
    return -1
}

private fun parseUsltPayload(payload: ByteArray): String? {
    if (payload.size < 5) return null
    val encoding = payload[0].toInt() and 0xFF
    val textStart = id3DescriptorEnd(payload, encoding)
    if (textStart < 0 || textStart >= payload.size) return null
    val text = decodeId3Text(
        payload.copyOfRange(textStart, payload.size), encoding
    ).trim('\u0000', ' ', '\t', '\r', '\n')
    return text.takeIf { it.isNotBlank() }
}

private fun parseSyltPayload(payload: ByteArray): List<LyricLine>? {
    // ترميز(1) + لغة(3) + صيغة طابع(1) + نوع محتوى(1)
    // + واصف + [نص منتهٍ بصفر + طابع 4 بايتات]*
    if (payload.size < 7) return null
    val encoding = payload[0].toInt() and 0xFF
    val timestampFormat = payload[4].toInt() and 0xFF
    // 2 = مللي ثانية؛ 1 = إطارات MPEG لا تُحوَّل بصدق
    // بلا معدل إطارات، فلا نختلق توقيتاً.
    if (timestampFormat != 2) return null
    var pos = id3DescriptorEndFrom(payload, encoding, from = 6)
    if (pos < 0) return null
    val lines = ArrayList<LyricLine>()
    while (pos < payload.size && lines.size < MAX_LYRIC_LINES) {
        val textEnd = id3TextEnd(payload, encoding, pos)
        if (textEnd < 0) break
        val terminator = if (encoding == 1 || encoding == 2) 2 else 1
        val stampAt = textEnd + terminator
        if (stampAt + 4 > payload.size) break
        val timeMs = payload.u32beAt(stampAt)
        val text = decodeId3Text(
            payload.copyOfRange(pos, textEnd), encoding
        ).replace('\n', ' ').trim()
        lines.add(LyricLine(timeMs, text, isTimed = true))
        pos = stampAt + 4
    }
    if (lines.none { it.text.isNotEmpty() }) return null
    val sorted = lines.sortedBy { it.timeMs }.toMutableList()
    while (sorted.isNotEmpty() && sorted.last().text.isEmpty()) {
        sorted.removeAt(sorted.lastIndex)
    }
    return sorted.takeIf { it.isNotEmpty() }
}

private fun id3DescriptorEndFrom(
    payload: ByteArray,
    encoding: Int,
    from: Int
): Int {
    // نفس منطق الواصف لكن البدء من موضع معيّن؛
    // محاذاة UTF-16 تُحسب من بداية الواصف نفسه.
    var i = from
    if (encoding == 1 || encoding == 2) {
        while (i + 1 < payload.size) {
            if (payload[i] == 0.toByte() && payload[i + 1] == 0.toByte()) {
                return i + 2
            }
            i += 2
        }
        return -1
    }
    while (i < payload.size) {
        if (payload[i] == 0.toByte()) return i + 1
        i++
    }
    return -1
}

/** نهاية نص منتهٍ بصفر يبدأ عند [from] (دون الصفر). */
private fun id3TextEnd(payload: ByteArray, encoding: Int, from: Int): Int {
    var i = from
    if (encoding == 1 || encoding == 2) {
        while (i + 1 < payload.size) {
            if (payload[i] == 0.toByte() && payload[i + 1] == 0.toByte()) {
                return i
            }
            i += 2
        }
        return -1
    }
    while (i < payload.size) {
        if (payload[i] == 0.toByte()) return i
        i++
    }
    return -1
}

/**
 * فكّ نص ID3 بترميزه المعلن: 0 = ISO-8859-1،
 * 1 = UTF-16 بـBOM، 2 = UTF-16BE، 3 = UTF-8.
 * حدّ صادق باجتهاد: ترميز 0 في ملفات عربية كثيراً
 * ما يكون Windows-1256 فعلياً رغم الإعلان؛ إن
 * وُجدت سلسلة بايتات عالية متصلة (كلمة عربية)
 * فُكّت 1256، وبايت عالٍ منعزل بين ASCII يبقى
 * Latin-1 (é وأخواتها). وUTF-8 سليم متعدد
 * البايتات في ترميز 0 يُحترم كما هو.
 */
internal fun decodeId3Text(bytes: ByteArray, encoding: Int): String {
    val trimmed = bytes.dropLastWhile { it == 0.toByte() }.toByteArray()
    return when (encoding) {
        1 -> String(trimmed, Charsets.UTF_16)
        2 -> String(trimmed, Charsets.UTF_16BE)
        3 -> decodeStrictUtf8(trimmed) ?: String(trimmed, WINDOWS_1256)
        else -> {
            val utf8 = decodeStrictUtf8(trimmed)
            if (utf8 != null && trimmed.any { (it.toInt() and 0x80) != 0 }) {
                utf8
            } else if (longestHighByteRun(trimmed) >= 3) {
                String(trimmed, WINDOWS_1256)
            } else {
                String(trimmed, Charsets.ISO_8859_1)
            }
        }
    }
}

private fun longestHighByteRun(bytes: ByteArray): Int {
    var best = 0
    var current = 0
    for (b in bytes) {
        if ((b.toInt() and 0x80) != 0) {
            current++
            if (current > best) best = current
        } else {
            current = 0
        }
    }
    return best
}

// --- FLAC / Vorbis comment ----------------------------------------------

private fun parseFlacLyrics(reader: LyricsByteReader): LocalLyrics? {
    var pos = 4L
    var blocks = 0
    while (pos + 4 <= reader.length && blocks < 64) {
        blocks++
        val blockHeader = reader.readAt(pos, 4)
        if (blockHeader.size < 4) return null
        val isLast = blockHeader[0].toInt() and 0x80 != 0
        val blockType = blockHeader[0].toInt() and 0x7F
        val blockLength = ((blockHeader[1].toLong() and 0xFF) shl 16) or
            ((blockHeader[2].toLong() and 0xFF) shl 8) or
            (blockHeader[3].toLong() and 0xFF)
        if (blockType == 4 && blockLength in 1..MAX_EMBEDDED_LYRICS_BYTES) {
            val payload = reader.readAt(pos + 4, blockLength.toInt())
            return vorbisCommentLyrics(payload, offset = 0)
        }
        if (isLast) return null
        pos += 4 + blockLength
    }
    return null
}

/**
 * تعليق Vorbis: طول بائع LE + بائع + عدد + حقول
 * `KEY=value` بأطوال LE. مفاتيح الكلمات المعروفة:
 * LYRICS وUNSYNCEDLYRICS (وSYNCEDLYRICS عند بعض
 * الموسّمات). قيمة تحمل طوابع LRC تتقدّم على
 * نص عادي إن وُجد الاثنان.
 */
internal fun vorbisCommentLyrics(
    bytes: ByteArray,
    offset: Int
): LocalLyrics? {
    var pos = offset
    val vendorLength = bytes.u32leAt(pos)
    if (vendorLength < 0) return null
    pos += 4 + vendorLength.toInt()
    if (pos < offset || pos + 4 > bytes.size) return null
    val count = bytes.u32leAt(pos)
    if (count < 0 || count > 4096) return null
    pos += 4
    var plain: LocalLyrics? = null
    var fields = 0L
    while (fields < count && pos + 4 <= bytes.size) {
        fields++
        val fieldLength = bytes.u32leAt(pos)
        pos += 4
        if (fieldLength < 0 || pos + fieldLength > bytes.size) return plain
        val field = String(
            bytes, pos, fieldLength.toInt(), Charsets.UTF_8
        )
        pos += fieldLength.toInt()
        val eq = field.indexOf('=')
        if (eq <= 0) continue
        val key = field.substring(0, eq).uppercase()
        if (key != "LYRICS" && key != "UNSYNCEDLYRICS" &&
            key != "SYNCEDLYRICS"
        ) {
            continue
        }
        val parsed = parseLyricsText(
            field.substring(eq + 1), LyricsSource.EMBEDDED
        ) ?: continue
        if (parsed.isSynced) return parsed
        if (plain == null) plain = parsed
    }
    return plain
}

// --- Ogg (Vorbis / Opus) --------------------------------------------------

/**
 * صفحات Ogg تُجمَّع حزماً حتى حزمة التعليق
 * (`\x03vorbis` أو `OpusTags`) — عادة ثاني حزمة.
 * سقف مسح 8MB وحزم محدودة؛ تعليق أبعد من ذلك
 * لا يُطارد. CRC لا يُفحص: نص يُعرض لا يُنفَّذ.
 */
private fun parseOggLyrics(reader: LyricsByteReader): LocalLyrics? {
    val scanLimit = minOf(reader.length, 8L * 1024 * 1024)
    var pos = 0L
    var packet = ArrayList<Byte>()
    var packetsDone = 0
    while (pos + 27 <= scanLimit && packetsDone < 64) {
        val header = reader.readAt(pos, 27)
        if (header.size < 27 || !header.startsWithAscii("OggS")) return null
        val segmentCount = header[26].toInt() and 0xFF
        val segmentTable = reader.readAt(pos + 27, segmentCount)
        if (segmentTable.size < segmentCount) return null
        var dataPos = pos + 27 + segmentCount
        for (segment in segmentTable) {
            val segmentLength = segment.toInt() and 0xFF
            if (segmentLength > 0) {
                if (packet.size + segmentLength >
                    MAX_EMBEDDED_LYRICS_BYTES
                ) {
                    return null
                }
                val chunk = reader.readAt(dataPos, segmentLength)
                if (chunk.size < segmentLength) return null
                for (b in chunk) packet.add(b)
                dataPos += segmentLength
            }
            if (segmentLength < 255) {
                packetsDone++
                val packetBytes = ByteArray(packet.size) { packet[it] }
                packet = ArrayList()
                vorbisCommentPacketLyrics(packetBytes)?.let { return it }
                if (packetsDone >= 64) return null
            }
        }
        pos = dataPos
    }
    return null
}

private fun vorbisCommentPacketLyrics(packet: ByteArray): LocalLyrics? {
    return when {
        packet.size > 7 && packet[0] == 3.toByte() &&
            packet.asciiAt(1, 6) == "vorbis" ->
            vorbisCommentLyrics(packet, offset = 7)
        packet.size > 8 && packet.asciiAt(0, 8) == "OpusTags" ->
            vorbisCommentLyrics(packet, offset = 8)
        else -> null
    }
}

// --- MP4 / M4A ------------------------------------------------------------

/**
 * ذرات MP4: `moov/udta/meta/ilst/©lyr/data`.
 * المشي يقفز فوق `mdat` العملاقة بلا قراءتها.
 * `meta` تسبق أبناءها 4 بايتات إصدار/أعلام.
 */
private fun parseMp4Lyrics(reader: LyricsByteReader): LocalLyrics? {
    val text = findMp4LyricsText(reader, 0, reader.length, depth = 0)
        ?: return null
    return parseLyricsText(text, LyricsSource.EMBEDDED)
}

private fun findMp4LyricsText(
    reader: LyricsByteReader,
    start: Long,
    end: Long,
    depth: Int
): String? {
    if (depth > 6) return null
    var pos = start
    var atoms = 0
    while (pos + 8 <= end && atoms < 256) {
        atoms++
        val header = reader.readAt(pos, 16)
        if (header.size < 8) return null
        var atomSize = header.u32beAt(0)
        val atomType = header.asciiAt(4, 4)
        var headerSize = 8L
        when (atomSize) {
            1L -> {
                if (header.size < 16) return null
                atomSize = (header.u32beAt(8) shl 32) or header.u32beAt(12)
                headerSize = 16
            }
            0L -> atomSize = end - pos
        }
        if (atomSize < headerSize || pos + atomSize > end) return null
        val payloadStart = pos + headerSize
        val payloadEnd = pos + atomSize
        when (atomType) {
            "moov", "udta", "ilst" -> {
                findMp4LyricsText(reader, payloadStart, payloadEnd, depth + 1)
                    ?.let { return it }
            }
            "meta" -> {
                if (payloadEnd - payloadStart > 4) {
                    findMp4LyricsText(
                        reader, payloadStart + 4, payloadEnd, depth + 1
                    )?.let { return it }
                }
            }
            "©lyr" -> {
                mp4DataAtomText(reader, payloadStart, payloadEnd)
                    ?.let { return it }
            }
        }
        pos += atomSize
    }
    return null
}

private fun mp4DataAtomText(
    reader: LyricsByteReader,
    start: Long,
    end: Long
): String? {
    var pos = start
    var atoms = 0
    while (pos + 8 <= end && atoms < 16) {
        atoms++
        val header = reader.readAt(pos, 8)
        if (header.size < 8) return null
        val atomSize = header.u32beAt(0)
        val atomType = header.asciiAt(4, 4)
        if (atomSize < 8 || pos + atomSize > end) return null
        if (atomType == "data" && atomSize > 16) {
            val payloadLength = atomSize - 8
            if (payloadLength > MAX_EMBEDDED_LYRICS_BYTES) return null
            val payload = reader.readAt(pos + 8, payloadLength.toInt())
            if (payload.size < 8) return null
            // نوع البيانات(4) + لغة(4) + نص.
            val dataType = payload.u32beAt(0)
            val textBytes = payload.copyOfRange(8, payload.size)
            val text = when (dataType) {
                2L -> String(textBytes, Charsets.UTF_16)
                else -> decodeLyricsBytes(textBytes)
            }.trim('\u0000', ' ', '\t', '\r', '\n')
            return text.takeIf { it.isNotBlank() }
        }
        pos += atomSize
    }
    return null
}

// ---------------------------------------------------------------------------
// التحميل من عنصر المكتبة
// ---------------------------------------------------------------------------

/**
 * كلمات عنصر صوتي من مصدر محلي فقط، أو null إن
 * لا كلمات. الترتيب: `.lrc` مجاور أولاً (اختيار
 * صريح من المستخدم بجانب ملفه يغلب وسماً قديماً)،
 * ثم المضمّن في الوسوم.
 *
 * حدود صادقة: رابط http/https لا يُجلب (لا إنترنت
 * لهذه الميزة)؛ عنصر `content://` بلا مسار ملف
 * محلول لا مجاور له فيُقرأ رأسُه للمضمّن فقط
 * (ذرة MP4 في ذيل ملف بعيد عن الرأس قد تفوت).
 * لا يُستدعى إلا على `Dispatchers.IO`.
 */
fun loadLocalLyrics(context: Context, item: MediaItemData): LocalLyrics? {
    if (item.mediaType != MediaType.AUDIO) return null
    val uri = item.mediaUri.trim()
    if (uri.startsWith("http://", ignoreCase = true) ||
        uri.startsWith("https://", ignoreCase = true)
    ) {
        return null
    }
    var path = try {
        resolveAudioFilePath(context, uri)
    } catch (_: Exception) {
        null
    }
    // رابط file:// بمسار عربي مرمّز بالمئة: الحلّ
    // المشترك يعيده خاماً، فجرّب فكّ ترميز الرابط
    // نفسه إن لم يوجد الملف بالمسار الخام. ومسار
    // مطلق خام بلا مخطط يُقبل كما هو.
    if (path == null || !File(path).exists()) {
        val decoded = when {
            uri.startsWith("file://") ->
                try {
                    Uri.parse(uri).path
                } catch (_: Exception) {
                    null
                }
            uri.startsWith("/") -> uri
            else -> null
        }
        if (decoded != null && File(decoded).exists()) {
            path = decoded
        }
    }
    if (path != null) {
        siblingLyrics(path)?.let { return it }
        embeddedLyricsFromFile(path)?.let { return it }
        // مهمة 547: المسار المحلول من رابط محتوى قد
        // يكون مفقوداً/غير مقروء مباشرة (مسار SAF أو
        // عمود DATA قديم) بينما منح الرابط نفسه يفتحه
        // — لا رجوع قبل تجربة openInputStream أدناه.
        // ملف موجود مقروء بلا كلمات: لا كلمات فعلاً.
        if (!uri.startsWith("content://") ||
            File(path).let { it.isFile && it.canRead() }
        ) {
            return null
        }
    }
    if (uri.startsWith("content://")) {
        return try {
            context.contentResolver.openInputStream(Uri.parse(uri))
                ?.use { stream ->
                    val head = stream.readUpToBytes(8 * 1024 * 1024)
                    embeddedLyricsFromBytes(head)
                }
        } catch (_: Exception) {
            null
        }
    }
    return null
}

private fun siblingLyrics(audioFilePath: String): LocalLyrics? {
    return try {
        val audioFile = File(audioFilePath)
        val parent = audioFile.parentFile ?: return null
        val names = parent.list()?.toList() ?: return null
        val lyricsName = siblingLyricsFileName(audioFile.name, names)
            ?: return null
        val lyricsFile = File(parent, lyricsName)
        if (!lyricsFile.isFile) return null
        val bytes = lyricsFile.inputStream().use { stream ->
            stream.readUpToBytes(MAX_LYRICS_FILE_BYTES.toInt())
        }
        parseLyricsText(
            decodeLyricsBytes(bytes), LyricsSource.SIBLING_LRC
        )
    } catch (_: Exception) {
        null
    }
}

private fun embeddedLyricsFromFile(path: String): LocalLyrics? {
    return try {
        RandomAccessFile(File(path), "r").use { file ->
            embeddedLyrics(FileLyricsReader(file))
        }
    } catch (_: Exception) {
        null
    }
}

/** يقرأ حتى [maxBytes] — `readNBytes` غير متاح قبل API 33. */
private fun InputStream.readUpToBytes(maxBytes: Int): ByteArray {
    val buffer = ByteArray(maxBytes)
    var total = 0
    while (total < maxBytes) {
        val read = read(buffer, total, maxBytes - total)
        if (read < 0) break
        total += read
    }
    return buffer.copyOf(total)
}
