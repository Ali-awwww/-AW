package com.example.media

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 34 (حزمة ج) — عيوب منطق من طابور كونان:
 * 1) هوية مقطع القائمة بالنوع+المعرّف.
 */
class Round34cTest {

    private fun item(
        id: String,
        type: MediaType,
        title: String = id
    ) = MediaItemData(
        id = id,
        title = title,
        artistOrDesc = "",
        mediaUri = "content://media/$id",
        artworkUri = "",
        mediaType = type
    )

    // ---- 1) هوية القائمة: صوت وفيديو بنفس المعرّف ----

    @Test
    fun `merge keeps audio and video sharing an id`() {
        val audio = item("42", MediaType.AUDIO, "صوت")
        val video = item("42", MediaType.VIDEO, "فيديو")
        val merged = mergeLibraryItems(listOf(audio), listOf(video))
        assertEquals(listOf(audio, video), merged)
    }

    @Test
    fun `library filter hides only the same type and id`() {
        val audio = item("42", MediaType.AUDIO, "صوت")
        val video = item("42", MediaType.VIDEO, "فيديو")
        val available = libraryItemsNotInPlaylist(
            listOf(audio, video),
            listOf(audio)
        )
        assertEquals(listOf(video), available)
    }

    @Test
    fun `add allows second type with same id but not a true duplicate`() {
        val audio = item("42", MediaType.AUDIO, "صوت")
        val video = item("42", MediaType.VIDEO, "فيديو")
        assertEquals(
            listOf(video),
            playlistItemsToAdd(listOf(audio), listOf(video, audio, video))
        )
    }

    // ---- 2) SAF: فشل فتح الإخراج لا يحذف السابق ----

    @Test
    fun `saf openOutput failure keeps oversized previous untouched`() {
        val previous = ByteArray(4096) { 7 }
        var content = previous.copyOf()
        var deleteCalled = false
        val dir = java.nio.file.Files
            .createTempDirectory("saf34c").toFile()
        try {
            val result = atomicSafWrite(
                newBytes = "new-backup".toByteArray(),
                stagingDir = dir,
                // السابق أكبر من سقف الحفظ: TOO_LARGE.
                maxPreserveBytes = 64L,
                openInput = {
                    java.io.ByteArrayInputStream(content)
                },
                openOutput = {
                    throw java.io.IOException("provider refused")
                },
                deleteTarget = {
                    deleteCalled = true
                    content = ByteArray(0)
                    true
                }
            )
            assertEquals(
                SafExportOutcome.FAILED_PREVIOUS_RESTORED,
                result.outcome
            )
            assertFalse(deleteCalled)
            assertArrayEquals(previous, content)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `saf null output keeps unreadable previous untouched`() {
        var deleteCalled = false
        val dir = java.nio.file.Files
            .createTempDirectory("saf34c").toFile()
        try {
            val result = atomicSafWrite(
                newBytes = "new-backup".toByteArray(),
                stagingDir = dir,
                maxPreserveBytes = 1024L,
                openInput = { null },
                openOutput = { null },
                deleteTarget = {
                    deleteCalled = true
                    true
                }
            )
            assertEquals(
                SafExportOutcome.FAILED_PREVIOUS_RESTORED,
                result.outcome
            )
            assertFalse(deleteCalled)
        } finally {
            dir.deleteRecursively()
        }
    }

    // ---- 6) الوسوم الجماعية: الألبوم وحده لا يمس الشخص ----

    @Test
    fun `bulk album only edit leaves artist untouched`() {
        val track = item("1", MediaType.AUDIO, "محاضرة").copy(
            artist = "سمير مصطفى",
            album = "قديم",
            manualArtist = "سمير مصطفى"
        )
        // حالة الحوار بعد تفعيل الألبوم وحده (الشخص
        // معطّل كما يفتح الحوار الآن).
        val edit = bulkEditFromFields(
            setArtist = false, artist = "",
            setAlbum = true, album = "جديد",
            mediaType = MediaType.AUDIO
        )
        assertEquals(null, edit.artist)
        val edited = bulkEditedLibraryItem(track, edit)
        assertEquals("سمير مصطفى", edited.artist)
        assertEquals("سمير مصطفى", edited.manualArtist)
        assertEquals("جديد", edited.album)
    }

    // ---- 8) وسوم ASS غير المنتهية تُتجاهل ----

    @Test
    fun `ass infinity and nan overrides are ignored`() {
        val header = """
            [Script Info]
            PlayResX: 1280
            PlayResY: 720

            [V4+ Styles]
            Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding
            Style: Default,Arial,48,&H00FFFFFF,&H000000FF,&H00000000,&H00000000,0,0,0,0,100,100,0,0,1,2,0,2,10,10,10,1

            [Events]
            Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
        """.trimIndent()
        val bad = header + "\n" +
            "Dialogue: 0,0:00:01.00,0:00:03.00,Default,,0,0,0,," +
            "{\\fsInfinity\\bordInfinity\\shadNaN\\fspNaN}سطر"
        val outBad = enhanceAssSubtitle(bad)
        // لا نمط مولّد بقيم فاسدة، ولا نصها في أي نمط.
        assertFalse(outBad.contains("Style: AWGen"))
        assertFalse(
            outBad.lines().any {
                it.startsWith("Style:") && it.contains("Infinity")
            }
        )
        assertFalse(
            outBad.lines().any {
                it.startsWith("Style:") && it.contains("NaN")
            }
        )
        // والقيم العادية تعمل كما كانت.
        val good = header + "\n" +
            "Dialogue: 0,0:00:01.00,0:00:03.00,Default,,0,0,0,," +
            "{\\fs60\\bord4\\fsp1.5}سطر"
        val outGood = enhanceAssSubtitle(good)
        assertTrue(outGood.contains("Style: AWGen1,Arial,60,"))
    }

    // ---- 9) HLS: نطاق الخريطة + تراجع الصوت المضمّن ----

    @Test
    fun `hls init map byte range is preserved`() {
        val media = """
            #EXTM3U
            #EXT-X-VERSION:7
            #EXT-X-MAP:URI="movie.mp4",BYTERANGE="720@0"
            #EXTINF:6.0,
            #EXT-X-BYTERANGE:100000@720
            movie.mp4
            #EXTINF:6.0,
            #EXT-X-BYTERANGE:90000@100720
            movie.mp4
            #EXT-X-ENDLIST
        """.trimIndent()
        val parsed = parseHlsPlaylist(
            "https://c/v/index.m3u8", media
        )
        assertFalse(parsed.initRangeMalformed)
        assertEquals(
            HlsSegment("https://c/v/movie.mp4", 720L, 0L),
            parsed.initSegment
        )
        assertEquals(2, parsed.segments.size)
        assertEquals(100000L, parsed.segments[0].byteRangeLength)
    }

    @Test
    fun `hls malformed init byte range is flagged`() {
        val media = """
            #EXTM3U
            #EXT-X-MAP:URI="movie.mp4",BYTERANGE="abc"
            #EXTINF:6.0,
            seg1.m4s
            #EXT-X-ENDLIST
        """.trimIndent()
        val parsed = parseHlsPlaylist(
            "https://c/v/index.m3u8", media
        )
        assertTrue(parsed.initRangeMalformed)
    }

    @Test
    fun `hls selection falls back to embedded audio variant`() {
        val master = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",URI="audio.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=2000000,RESOLUTION=1280x720,AUDIO="aud"
            v720.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=854x480
            v480.m3u8
        """.trimIndent()
        val parsed = parseHlsPlaylist(
            "https://c/master.m3u8", master
        )
        val chosen = selectHlsVariant(
            parsed.variants, 720, parsed.separateAudioGroups
        )
        assertEquals(480, chosen?.height)
        assertFalse(
            hlsVariantNeedsSeparateAudio(parsed, chosen!!)
        )
        // كلها منفصلة: تُختار الأفضل ليرفضها العامل بصدق.
        val onlySeparate = selectHlsVariant(
            parsed.variants.filter { it.height == 720 },
            720,
            parsed.separateAudioGroups
        )
        assertEquals(720, onlySeparate?.height)
        assertTrue(
            hlsVariantNeedsSeparateAudio(parsed, onlySeparate!!)
        )
    }

    // ---- 10) واتساب: لا تعدّي عبر قراءة ناقصة ----

    @Test
    fun `whatsapp dedupe is not transitive through partial reads`() {
        fun status(size: Long, modified: Long, uri: String) =
            WhatsAppStatusItem(
                uri = uri,
                name = "IMG-20261217-WA0001.jpg",
                kind = WhatsAppStatusKind.IMAGE,
                sizeBytes = size,
                modifiedMs = modified,
                sourceLabel = "واتساب"
            )
        val a = status(-1L, 1000L, "content://a")
        val b = status(100L, 0L, "content://b")
        val c = status(200L, 1000L, "content://c")
        // الحجمان 100 و200 معلومان متعارضان: حالتان
        // في أي ترتيب، لا واحدة بالتعدّي عبر الناقص.
        assertEquals(
            2,
            dedupeWhatsAppStatuses(listOf(a, b, c)).size
        )
        assertEquals(
            2,
            dedupeWhatsAppStatuses(listOf(c, b, a)).size
        )
        assertEquals(
            2,
            dedupeWhatsAppStatuses(listOf(b, a, c)).size
        )
        // وقراءات متفقة الحقول المعروفة تبقى واحدة.
        val d = status(100L, 1000L, "content://d")
        assertEquals(
            1,
            dedupeWhatsAppStatuses(listOf(a, b, d)).size
        )
    }

    @Test
    fun `removal removes only the named type`() {
        val audio = item("42", MediaType.AUDIO, "صوت")
        val video = item("42", MediaType.VIDEO, "فيديو")
        assertEquals(
            listOf(video),
            playlistItemsAfterRemoval(
                listOf(audio, video), MediaType.AUDIO, "42"
            )
        )
        assertEquals(
            listOf(audio),
            playlistItemsAfterRemoval(
                listOf(audio, video), MediaType.VIDEO, "42"
            )
        )
    }
}
