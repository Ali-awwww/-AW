package com.example.media

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.nio.charset.Charset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * الجولة 22 (حزمة B — بند خطة التفوق 3): كلمات
 * محلية متزامنة بلا إنترنت. اختبارات محلّل LRC
 * والمزامنة والترميزات والوسوم المضمّنة
 * (ID3/FLAC/Ogg/MP4) والتحميل من ملف مجاور.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ContinuousRound22bTest {

    private fun parse(text: String) =
        parseLyricsText(text, LyricsSource.SIBLING_LRC)

    // --- محلّل LRC -------------------------------------------------------

    @Test
    fun `basic synced lines parse with times`() {
        val lyrics = parse(
            "[00:05.00]السطر الأول\n[00:10.50]السطر الثاني\n"
        )!!
        assertTrue(lyrics.isSynced)
        assertEquals(2, lyrics.lines.size)
        assertEquals(5000L, lyrics.lines[0].timeMs)
        assertEquals("السطر الأول", lyrics.lines[0].text)
        assertEquals(10500L, lyrics.lines[1].timeMs)
        assertTrue(lyrics.lines.all { it.isTimed })
    }

    @Test
    fun `multiple timestamps expand one line`() {
        val lyrics = parse(
            "[00:05.00][01:05.00][02:05.00]لازمة تتكرر\n" +
                "[00:30.00]بينهما\n"
        )!!
        assertEquals(4, lyrics.lines.size)
        assertEquals(
            listOf(5000L, 30000L, 65000L, 125000L),
            lyrics.lines.map { it.timeMs }
        )
        assertEquals("لازمة تتكرر", lyrics.lines[2].text)
    }

    @Test
    fun `positive offset makes lyrics appear sooner`() {
        val lyrics = parse(
            "[offset:+1500]\n[00:10.00]سطر\n[00:01.00]مبكر\n"
        )!!
        // 10000-1500=8500، و1000-1500 يُقصّ عند الصفر.
        assertEquals(0L, lyrics.lines[0].timeMs)
        assertEquals(8500L, lyrics.lines[1].timeMs)
    }

    @Test
    fun `negative offset delays and last offset wins anywhere`() {
        val lyrics = parse(
            "[offset:+9000]\n[00:10.00]سطر\n[offset:-2000]\n"
        )!!
        assertEquals(12000L, lyrics.lines[0].timeMs)
    }

    @Test
    fun `huge offset is clamped so lines stay within track time`() {
        // offset سالب ضخم: كان يزيح الأسطر ~31 سنة
        // فلا يُظلَّل سطر ويقفز النقر خارج المقطع؛
        // يُقصّ عند -60000 فيبقى السطر عند طابعه+60s.
        val delayed = parse(
            "[offset:-999999999999]\n[00:10.00]سطر\n[01:00.00]آخر\n"
        )!!
        assertEquals(70000L, delayed.lines[0].timeMs)
        assertEquals(120000L, delayed.lines[1].timeMs)
        // offset موجب ضخم: كان يصفّر كل الأوقات
        // فيُظلَّل آخر سطر من أول ثانية؛ يُقصّ عند
        // +60000 فلا ينهار ترتيب الأسطر كلها للصفر.
        val advanced = parse(
            "[offset:+999999999999]\n[00:10.00]سطر\n[02:00.00]آخر\n"
        )!!
        assertEquals(0L, advanced.lines[0].timeMs)
        assertEquals(60000L, advanced.lines[1].timeMs)
    }

    @Test
    fun `fraction variants and hours and long minutes`() {
        val lyrics = parse(
            "[00:05.5]عُشر\n[00:06.25]مئة\n[00:07.125]مللي\n" +
                "[00:08]بلا كسر\n[01:02:03.00]ساعات\n[75:30.00]دقائق طويلة\n"
        )!!
        val byText = lyrics.lines.associate { it.text to it.timeMs }
        assertEquals(5500L, byText["عُشر"])
        assertEquals(6250L, byText["مئة"])
        assertEquals(7125L, byText["مللي"])
        assertEquals(8000L, byText["بلا كسر"])
        assertEquals(3723000L, byText["ساعات"])
        assertEquals(4530000L, byText["دقائق طويلة"])
    }

    @Test
    fun `invalid seconds are not a timestamp`() {
        val lyrics = parse("[00:75.00]ليس طابعاً\n")!!
        assertFalse(lyrics.isSynced)
        assertEquals("[00:75.00]ليس طابعاً", lyrics.lines[0].text)
    }

    @Test
    fun `metadata tags never become lines`() {
        val lyrics = parse(
            "[ti:العنوان]\n[ar:المنشد]\n[al:الألبوم]\n[by:أحدهم]\n" +
                "[length:03:30]\n[00:05.00]النص\n"
        )!!
        assertEquals(1, lyrics.lines.size)
        assertEquals("النص", lyrics.lines[0].text)
    }

    @Test
    fun `metadata only file has no lyrics`() {
        assertNull(parse("[ti:العنوان]\n[ar:المنشد]\n"))
        assertNull(parse(""))
        assertNull(parse("   \n\n  \n"))
        assertNull(parse("[00:05.00]\n[00:10.00]\n"))
    }

    @Test
    fun `word tags are stripped keeping text`() {
        val lyrics = parse(
            "[00:05.00]<00:05.00>كلمة <00:05.50>كلمة\n"
        )!!
        assertEquals("كلمة كلمة", lyrics.lines[0].text)
    }

    @Test
    fun `plain text keeps paragraphs without sync`() {
        val lyrics = parse("سطر أول\nسطر ثانٍ\n\n\nفقرة جديدة\n")!!
        assertFalse(lyrics.isSynced)
        assertEquals(
            listOf("سطر أول", "سطر ثانٍ", "", "فقرة جديدة"),
            lyrics.lines.map { it.text }
        )
        assertTrue(lyrics.lines.none { it.isTimed })
    }

    @Test
    fun `untimed line inside synced file keeps place untimed`() {
        val lyrics = parse(
            "مقدمة بلا طابع\n[00:10.00]أول موقوت\n" +
                "تعليق بينهما\n[00:20.00]ثانٍ\n"
        )!!
        assertTrue(lyrics.isSynced)
        assertEquals(4, lyrics.lines.size)
        assertEquals("مقدمة بلا طابع", lyrics.lines[0].text)
        assertFalse(lyrics.lines[0].isTimed)
        assertEquals("تعليق بينهما", lyrics.lines[2].text)
        assertFalse(lyrics.lines[2].isTimed)
        assertEquals(10000L, lyrics.lines[2].timeMs)
        // الأوقات غير متناقصة لبحث المزامنة.
        val times = lyrics.lines.map { it.timeMs }
        assertEquals(times.sorted(), times)
    }

    @Test
    fun `empty timed line is a gap but trailing gaps drop`() {
        val lyrics = parse(
            "[00:05.00]قبل الصمت\n[00:10.00]\n" +
                "[00:20.00]بعد الصمت\n[00:30.00]\n"
        )!!
        assertEquals(3, lyrics.lines.size)
        assertEquals("", lyrics.lines[1].text)
        assertEquals(10000L, lyrics.lines[1].timeMs)
    }

    @Test
    fun `out of order timestamps sort by time`() {
        val lyrics = parse(
            "[00:30.00]ثالث\n[00:10.00]أول\n[00:20.00]ثانٍ\n"
        )!!
        assertEquals(
            listOf("أول", "ثانٍ", "ثالث"),
            lyrics.lines.map { it.text }
        )
    }

    @Test
    fun `crlf and cr line endings parse`() {
        val lyrics = parse("[00:05.00]أول\r\n[00:10.00]ثانٍ\r[00:15.00]ثالث")!!
        assertEquals(3, lyrics.lines.size)
    }

    // --- المزامنة --------------------------------------------------------

    @Test
    fun `active index follows position boundaries`() {
        val lyrics = parse(
            "[00:10.00]أول\n[00:20.00]ثانٍ\n[00:30.00]ثالث\n"
        )!!
        assertEquals(-1, activeLyricIndex(lyrics, 0))
        assertEquals(-1, activeLyricIndex(lyrics, 9999))
        assertEquals(0, activeLyricIndex(lyrics, 10000))
        assertEquals(0, activeLyricIndex(lyrics, 19999))
        assertEquals(1, activeLyricIndex(lyrics, 20000))
        assertEquals(2, activeLyricIndex(lyrics, 999999))
    }

    @Test
    fun `active index is none for plain text`() {
        val lyrics = parse("نص عادي\nسطر آخر\n")!!
        assertEquals(-1, activeLyricIndex(lyrics, 60000))
    }

    // --- الترميز ---------------------------------------------------------

    @Test
    fun `utf8 arabic decodes`() {
        val bytes = "[00:05.00]بسم الله\n".toByteArray(Charsets.UTF_8)
        assertEquals("[00:05.00]بسم الله\n", decodeLyricsBytes(bytes))
    }

    @Test
    fun `utf8 bom decodes`() {
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) +
            "[00:05.00]نص\n".toByteArray(Charsets.UTF_8)
        assertEquals("[00:05.00]نص\n", decodeLyricsBytes(bytes))
    }

    @Test
    fun `windows 1256 arabic decodes`() {
        val text = "[00:05.00]الحمد لله رب العالمين\n[00:10.00]الرحمن الرحيم\n"
        val bytes = text.toByteArray(Charset.forName("windows-1256"))
        assertEquals(text, decodeLyricsBytes(bytes))
        val lyrics = parse(decodeLyricsBytes(bytes))!!
        assertEquals("الحمد لله رب العالمين", lyrics.lines[0].text)
    }

    @Test
    fun `utf16le with bom decodes`() {
        val text = "[00:05.00]نص عربي\n"
        val bytes = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) +
            text.toByteArray(Charsets.UTF_16LE)
        assertEquals(text, decodeLyricsBytes(bytes))
    }

    @Test
    fun `utf16be with bom decodes`() {
        val text = "[00:05.00]نص عربي\n"
        val bytes = byteArrayOf(0xFE.toByte(), 0xFF.toByte()) +
            text.toByteArray(Charsets.UTF_16BE)
        assertEquals(text, decodeLyricsBytes(bytes))
    }

    @Test
    fun `utf16le without bom is detected`() {
        val text = "[00:05.00]الحمد لله رب العالمين\n" +
            "[00:10.00]الرحمن الرحيم مالك يوم الدين\n"
        val bytes = text.toByteArray(Charsets.UTF_16LE)
        assertEquals(text, decodeLyricsBytes(bytes))
    }

    @Test
    fun `utf16be without bom is detected`() {
        val text = "[00:05.00]الحمد لله رب العالمين\n" +
            "[00:10.00]الرحمن الرحيم مالك يوم الدين\n"
        val bytes = text.toByteArray(Charsets.UTF_16BE)
        assertEquals(text, decodeLyricsBytes(bytes))
    }

    // --- الملف المجاور ---------------------------------------------------

    @Test
    fun `sibling lrc name matches same base case insensitively`() {
        assertEquals(
            "lecture.lrc",
            siblingLyricsFileName(
                "lecture.mp3", listOf("lecture.mp3", "lecture.lrc")
            )
        )
        assertEquals(
            "Lecture.LRC",
            siblingLyricsFileName(
                "lecture.mp3", listOf("Lecture.LRC")
            )
        )
        assertEquals(
            "محاضرة.lrc",
            siblingLyricsFileName(
                "محاضرة.m4a", listOf("محاضرة.lrc")
            )
        )
        assertNull(
            siblingLyricsFileName(
                "lecture.mp3", listOf("lecture.en.lrc", "lyrics.lrc")
            )
        )
        assertNull(siblingLyricsFileName("lecture.mp3", emptyList()))
    }

    // --- ID3 -------------------------------------------------------------

    private fun synchsafeBytes(value: Int): ByteArray = byteArrayOf(
        ((value shr 21) and 0x7F).toByte(),
        ((value shr 14) and 0x7F).toByte(),
        ((value shr 7) and 0x7F).toByte(),
        (value and 0x7F).toByte()
    )

    private fun u32be(value: Int): ByteArray = byteArrayOf(
        (value shr 24).toByte(), (value shr 16).toByte(),
        (value shr 8).toByte(), value.toByte()
    )

    private fun id3Tag(major: Int, frames: ByteArray): ByteArray =
        "ID3".toByteArray(Charsets.ISO_8859_1) +
            byteArrayOf(major.toByte(), 0, 0) +
            synchsafeBytes(frames.size) + frames +
            ByteArray(64) { 0x55 }

    private fun id3Frame(
        major: Int,
        id: String,
        payload: ByteArray
    ): ByteArray {
        return if (major == 2) {
            id.toByteArray(Charsets.ISO_8859_1) + byteArrayOf(
                (payload.size shr 16).toByte(),
                (payload.size shr 8).toByte(),
                payload.size.toByte()
            ) + payload
        } else {
            val sizeBytes = if (major == 4) {
                synchsafeBytes(payload.size)
            } else {
                u32be(payload.size)
            }
            id.toByteArray(Charsets.ISO_8859_1) + sizeBytes +
                byteArrayOf(0, 0) + payload
        }
    }

    private fun usltPayload(
        text: String,
        encoding: Int = 3,
        descriptor: String = ""
    ): ByteArray {
        val lang = "ara".toByteArray(Charsets.ISO_8859_1)
        return when (encoding) {
            1 -> byteArrayOf(1) + lang +
                descriptor.toByteArray(Charsets.UTF_16LE) +
                byteArrayOf(0, 0) +
                byteArrayOf(0xFF.toByte(), 0xFE.toByte()) +
                text.toByteArray(Charsets.UTF_16LE)
            0 -> byteArrayOf(0) + lang +
                descriptor.toByteArray(Charsets.ISO_8859_1) +
                byteArrayOf(0) +
                text.toByteArray(Charset.forName("windows-1256"))
            else -> byteArrayOf(3) + lang +
                descriptor.toByteArray(Charsets.UTF_8) +
                byteArrayOf(0) + text.toByteArray(Charsets.UTF_8)
        }
    }

    @Test
    fun `id3 v23 uslt plain text embedded`() {
        val tag = id3Tag(
            3,
            id3Frame(3, "TIT2", byteArrayOf(3) + "عنوان".toByteArray()) +
                id3Frame(3, "USLT", usltPayload("سطر أول\nسطر ثانٍ"))
        )
        val lyrics = embeddedLyricsFromBytes(tag)!!
        assertEquals(LyricsSource.EMBEDDED, lyrics.source)
        assertFalse(lyrics.isSynced)
        assertEquals("سطر أول", lyrics.lines[0].text)
    }

    @Test
    fun `id3 uslt carrying lrc timestamps is synced`() {
        val tag = id3Tag(
            3,
            id3Frame(
                3, "USLT",
                usltPayload("[00:05.00]أول\n[00:10.00]ثانٍ")
            )
        )
        val lyrics = embeddedLyricsFromBytes(tag)!!
        assertTrue(lyrics.isSynced)
        assertEquals(10000L, lyrics.lines[1].timeMs)
    }

    @Test
    fun `id3 v24 synchsafe frame size and utf16 uslt`() {
        val tag = id3Tag(
            4,
            id3Frame(
                4, "USLT",
                usltPayload("نص عربي مضمّن", encoding = 1, descriptor = "وصف")
            )
        )
        val lyrics = embeddedLyricsFromBytes(tag)!!
        assertEquals("نص عربي مضمّن", lyrics.lines[0].text)
    }

    @Test
    fun `id3 v22 ult frame`() {
        val tag = id3Tag(
            2,
            id3Frame(2, "ULT", usltPayload("نص قديم"))
        )
        val lyrics = embeddedLyricsFromBytes(tag)!!
        assertEquals("نص قديم", lyrics.lines[0].text)
    }

    @Test
    fun `id3 encoding zero arabic is read as windows 1256`() {
        val tag = id3Tag(
            3,
            id3Frame(
                3, "USLT",
                usltPayload("الحمد لله رب العالمين", encoding = 0)
            )
        )
        val lyrics = embeddedLyricsFromBytes(tag)!!
        assertEquals("الحمد لله رب العالمين", lyrics.lines[0].text)
    }

    @Test
    fun `id3 sylt millisecond lines are synced and win over uslt`() {
        fun syltEntry(text: String, timeMs: Int): ByteArray =
            text.toByteArray(Charsets.UTF_8) + byteArrayOf(0) +
                u32be(timeMs)
        val syltPayload = byteArrayOf(3) +
            "ara".toByteArray(Charsets.ISO_8859_1) +
            byteArrayOf(2, 1) + byteArrayOf(0) +
            syltEntry("أول", 5000) + syltEntry("ثانٍ", 10000)
        val tag = id3Tag(
            3,
            id3Frame(3, "USLT", usltPayload("نص عادي")) +
                id3Frame(3, "SYLT", syltPayload)
        )
        val lyrics = embeddedLyricsFromBytes(tag)!!
        assertTrue(lyrics.isSynced)
        assertEquals(2, lyrics.lines.size)
        assertEquals(5000L, lyrics.lines[0].timeMs)
    }

    @Test
    fun `id3 sylt frame timestamps are not invented`() {
        val syltPayload = byteArrayOf(3) +
            "ara".toByteArray(Charsets.ISO_8859_1) +
            byteArrayOf(1, 1) + byteArrayOf(0) +
            "أول".toByteArray(Charsets.UTF_8) + byteArrayOf(0) +
            u32be(120)
        val tag = id3Tag(3, id3Frame(3, "SYLT", syltPayload))
        assertNull(embeddedLyricsFromBytes(tag))
    }

    // --- FLAC / Ogg ------------------------------------------------------

    private fun u32le(value: Int): ByteArray = byteArrayOf(
        value.toByte(), (value shr 8).toByte(),
        (value shr 16).toByte(), (value shr 24).toByte()
    )

    private fun vorbisComment(fields: List<String>): ByteArray {
        var out = u32le(4) + "test".toByteArray() + u32le(fields.size)
        for (field in fields) {
            val bytes = field.toByteArray(Charsets.UTF_8)
            out += u32le(bytes.size) + bytes
        }
        return out
    }

    @Test
    fun `flac vorbis lyrics comment`() {
        val comment = vorbisComment(
            listOf("TITLE=محاضرة", "LYRICS=[00:05.00]أول\n[00:09.00]ثانٍ")
        )
        val streamInfo = ByteArray(34)
        val flac = "fLaC".toByteArray() +
            byteArrayOf(0, 0, 0, 34) + streamInfo +
            byteArrayOf(0x84.toByte()) +
            byteArrayOf(
                (comment.size shr 16).toByte(),
                (comment.size shr 8).toByte(),
                comment.size.toByte()
            ) + comment
        val lyrics = embeddedLyricsFromBytes(flac)!!
        assertTrue(lyrics.isSynced)
        assertEquals(9000L, lyrics.lines[1].timeMs)
    }

    private fun oggPage(
        sequence: Int,
        packets: List<ByteArray>
    ): ByteArray {
        val segments = ArrayList<Int>()
        var data = ByteArray(0)
        for (packet in packets) {
            var remaining = packet.size
            while (remaining >= 255) {
                segments.add(255)
                remaining -= 255
            }
            segments.add(remaining)
            data += packet
        }
        val header = "OggS".toByteArray() + byteArrayOf(0, 0) +
            ByteArray(8) + u32le(1) + u32le(sequence) + u32le(0) +
            byteArrayOf(segments.size.toByte()) +
            ByteArray(segments.size) { segments[it].toByte() }
        return header + data
    }

    @Test
    fun `ogg opus tags lyrics`() {
        val idPacket = "OpusHead".toByteArray() + ByteArray(11)
        val tagsPacket = "OpusTags".toByteArray() + vorbisComment(
            listOf("LYRICS=نص مضمّن في أوبوس")
        )
        val ogg = oggPage(0, listOf(idPacket)) +
            oggPage(1, listOf(tagsPacket))
        val lyrics = embeddedLyricsFromBytes(ogg)!!
        assertEquals("نص مضمّن في أوبوس", lyrics.lines[0].text)
    }

    @Test
    fun `ogg vorbis comment packet lyrics`() {
        val idPacket = byteArrayOf(1) + "vorbis".toByteArray() +
            ByteArray(23)
        val commentPacket = byteArrayOf(3) + "vorbis".toByteArray() +
            vorbisComment(listOf("UNSYNCEDLYRICS=سطر\nسطر آخر")) +
            byteArrayOf(1)
        val ogg = oggPage(0, listOf(idPacket)) +
            oggPage(1, listOf(commentPacket))
        val lyrics = embeddedLyricsFromBytes(ogg)!!
        assertEquals(2, lyrics.lines.size)
    }

    // --- MP4 -------------------------------------------------------------

    private fun mp4Atom(type: String, payload: ByteArray): ByteArray {
        val typeBytes = if (type == "©lyr") {
            byteArrayOf(0xA9.toByte(), 'l'.code.toByte(),
                'y'.code.toByte(), 'r'.code.toByte())
        } else {
            type.toByteArray(Charsets.ISO_8859_1)
        }
        return u32be(payload.size + 8) + typeBytes + payload
    }

    @Test
    fun `mp4 lyr atom after mdat`() {
        val dataAtom = mp4Atom(
            "data",
            u32be(1) + u32be(0) +
                "[00:07.00]نص في إم فور أيه".toByteArray(Charsets.UTF_8)
        )
        val ilst = mp4Atom("ilst", mp4Atom("©lyr", dataAtom))
        val meta = mp4Atom("meta", ByteArray(4) + ilst)
        val moov = mp4Atom("moov", mp4Atom("udta", meta))
        val mp4 = mp4Atom(
            "ftyp", "M4A ".toByteArray() + u32be(0)
        ) + mp4Atom("mdat", ByteArray(4096) { 0x55 }) + moov
        val lyrics = embeddedLyricsFromBytes(mp4)!!
        assertTrue(lyrics.isSynced)
        assertEquals(7000L, lyrics.lines[0].timeMs)
        assertEquals("نص في إم فور أيه", lyrics.lines[0].text)
    }

    // --- تلف وغياب -------------------------------------------------------

    @Test
    fun `malformed and unknown files yield null not crash`() {
        assertNull(embeddedLyricsFromBytes(ByteArray(0)))
        assertNull(embeddedLyricsFromBytes("RIFF".toByteArray()))
        assertNull(
            embeddedLyricsFromBytes(
                "ID3".toByteArray() + byteArrayOf(3, 0, 0, 0x7F, 0x7F)
            )
        )
        assertNull(
            embeddedLyricsFromBytes(
                id3Tag(3, id3Frame(3, "TIT2", byteArrayOf(3) + "x".toByteArray()))
            )
        )
        val truncatedMp4 = mp4Atom("ftyp", "M4A ".toByteArray()) +
            u32be(999999) + "moov".toByteArray()
        assertNull(embeddedLyricsFromBytes(truncatedMp4))
    }

    // --- التحميل من عنصر -------------------------------------------------

    private fun audioItem(uri: String, type: MediaType = MediaType.AUDIO) =
        MediaItemData(
            id = "test-id",
            title = "محاضرة",
            artistOrDesc = "",
            mediaUri = uri,
            artworkUri = "",
            mediaType = type,
            isLocal = true
        )

    @Test
    fun `load prefers sibling lrc over embedded`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dir = java.nio.file.Files.createTempDirectory("lyrics-test").toFile()
        try {
            val audio = File(dir, "lecture.mp3")
            audio.writeBytes(
                id3Tag(3, id3Frame(3, "USLT", usltPayload("مضمّن")))
            )
            File(dir, "lecture.lrc").writeText(
                "[00:05.00]من الملف المجاور",
                Charsets.UTF_8
            )
            val lyrics = loadLocalLyrics(
                context, audioItem("file://${audio.absolutePath}")
            )!!
            assertEquals(LyricsSource.SIBLING_LRC, lyrics.source)
            assertEquals("من الملف المجاور", lyrics.lines[0].text)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `load falls back to embedded and reads windows 1256 sibling`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dir = java.nio.file.Files.createTempDirectory("lyrics-test").toFile()
        try {
            val audio = File(dir, "lecture.mp3")
            audio.writeBytes(
                id3Tag(3, id3Frame(3, "USLT", usltPayload("مضمّن فقط")))
            )
            val embedded = loadLocalLyrics(
                context, audioItem(audio.absolutePath)
            )!!
            assertEquals(LyricsSource.EMBEDDED, embedded.source)

            File(dir, "lecture.lrc").writeBytes(
                "[00:03.00]الحمد لله".toByteArray(
                    Charset.forName("windows-1256")
                )
            )
            val sibling = loadLocalLyrics(
                context, audioItem(audio.absolutePath)
            )!!
            assertEquals("الحمد لله", sibling.lines[0].text)
            assertEquals(3000L, sibling.lines[0].timeMs)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `load returns null honestly for http video and missing`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertNull(
            loadLocalLyrics(
                context,
                audioItem("https://example.com/lecture.mp3")
            )
        )
        val dir = java.nio.file.Files.createTempDirectory("lyrics-test").toFile()
        try {
            val audio = File(dir, "lecture.mp3")
            audio.writeBytes(ByteArray(128) { 0x55 })
            assertNull(
                loadLocalLyrics(
                    context, audioItem(audio.absolutePath)
                )
            )
            File(dir, "lecture.lrc").writeText("[00:01.00]نص")
            assertNull(
                loadLocalLyrics(
                    context,
                    audioItem(audio.absolutePath, MediaType.VIDEO)
                )
            )
            assertNotNull(
                loadLocalLyrics(
                    context, audioItem(audio.absolutePath)
                )
            )
        } finally {
            dir.deleteRecursively()
        }
    }
}
