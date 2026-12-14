package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 32 (حزمة A) — فرز مجلد الشخص وبصمة الصوت:
 * لقب/كلمة قناة وحدها ليست اسم شخص يجمع الغرباء،
 * اسم ألبوم غالب متعادل لا يُختار بترتيب البذور،
 * ومقطع مكرر في القائمة لا يتضاعف في المجلدات
 * والعناقيد والمعايرة وخطة المسح. عتبات الصوت لم
 * تُخفَّض: لا سؤال إلا بثقة عالية.
 */
class ContinuousRound32aTest {

    private fun item(
        id: String,
        artist: String = "",
        channel: String = "",
        mediaType: MediaType = MediaType.AUDIO
    ) = MediaItemData(
        id = id,
        title = "محاضرة $id",
        artistOrDesc = artist,
        artist = artist,
        mediaUri = "content://media/$id",
        artworkUri = "",
        durationMs = 600_000,
        mediaType = mediaType,
        sourceChannel = channel
    )

    // ---- لقب وحده ليس شخصاً ----

    @Test
    fun `bare title or channel word is no person signal`() {
        assertEquals("", personChannelKey("الشيخ"))
        assertEquals("", personChannelKey("شيخ"))
        assertEquals("", personChannelKey("قناة"))
        assertEquals("", personChannelKey("قناة رسمية"))
        assertEquals("", personChannelKey("Official Channel"))
        assertEquals("", personChannelKey("محاضرات"))
        // قناة شخص حقيقية كما كانت حرفياً.
        assertEquals(
            normalizePersonName("سمير مصطفى"),
            personChannelKey("قناة الشيخ سمير مصطفى الرسمية")
        )
    }

    @Test
    fun `bare title artist does not gather strangers`() {
        val items = listOf(
            item("1", artist = "الشيخ"),
            item("2", artist = "الشيخ"),
            item("3", artist = "الدكتور"),
            item("4", artist = "محاضرات"),
            item("5", artist = "محاضرات")
        )
        val result = groupPersonFolders(items)
        assertTrue(
            "لا مجلد باسم لقب/محتوى وحده",
            result.groups.none {
                it.name in setOf("الشيخ", "الدكتور", "محاضرات")
            }
        )
        assertTrue(
            result.groups.none {
                PersonSignal.NAME in it.signals &&
                    it.confidence == PersonFolderConfidence.HIGH
            }
        )
    }

    @Test
    fun `manual merge into a bare title is still respected`() {
        // قرار المستخدم اليدوي فوق حارس الإشارة:
        // دمج صريح في «الشيخ» يبقى كما قرره.
        val overrides = PersonOverrides(
            merges = mapOf(
                normalizePersonName("سمير مصطفى") to "الشيخ"
            )
        )
        val result = groupPersonFolders(
            listOf(item("1", artist = "سمير مصطفى")), overrides
        )
        val group = result.groups.single()
        assertEquals("الشيخ", group.name)
        assertTrue(PersonSignal.MANUAL in group.signals)
    }

    // ---- غالب متعادل لا يُختار بالترتيب ----

    @Test
    fun `tied dominant album name assigns nobody by name`() {
        val seeds = listOf(
            item("s1", artist = "سمير مصطفى"),
            item("s2", artist = "سمير مصطفى"),
            item("s3", artist = "صالح الفوزان"),
            item("s4", artist = "صالح الفوزان")
        )
        val probe = item("probe", artist = "سمير مصطفى")
        val prints = (seeds + probe).associate { seed ->
            personTrackKey(seed) to TrackVoiceprint(
                personTrackKey(seed), null,
                quality = 0f, failureReason = "تعذّر الفك"
            )
        }
        val state = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(
                    id = "album_audio_1",
                    seedTrackKeys = seeds.map { personTrackKey(it) },
                    mediaType = MediaType.AUDIO
                )
            ),
            seeded = true
        )
        val result = assignSpeakerAlbums(
            seeds + probe, prints, state, mediaType = MediaType.AUDIO
        )
        assertTrue(
            "تعادل الاسم الغالب: لا إسناد بالاسم بعملة ترتيب",
            result.unclassified.any { it.track.id == "probe" }
        )
    }

    // ---- مكرر لا يتضاعف ----

    @Test
    fun `duplicate track does not multiply in person folder`() {
        val track = item("1", artist = "سمير مصطفى")
        val other = item("2", artist = "سمير مصطفى")
        val result = groupPersonFolders(listOf(track, track, other))
        assertEquals(2, result.groups.single().tracks.size)
        // نسخة الفيديو من الملف نفسه تبقى مجلدها المنفصل.
        val videoCopy = track.copy(mediaType = MediaType.VIDEO)
        val both = groupPersonFolders(listOf(track, track, videoCopy))
        assertEquals(2, both.groups.size)
        assertTrue(both.groups.all { it.tracks.size == 1 })
    }

    @Test
    fun `duplicate track does not multiply in album assignment`() {
        val track = item("1")
        val result = assignSpeakerAlbums(
            listOf(track, track), emptyMap(), SpeakerAlbumState()
        )
        assertEquals(1, result.diagnostics.totalTracks)
        assertEquals(1, result.unclassified.size)
    }

    @Test
    fun `duplicate print does not seed a cluster or calibrate`() {
        val embedding = l2Normalize(
            FloatArray(192).also { it[0] = 1f }
        )
        val print = TrackVoiceprint(
            "content://media/1", embedding, quality = 0.9f
        )
        val clusters = clusterVoiceprints(listOf(print, print, print))
        assertEquals(1, clusters.sumOf { it.size })
        // عنقود من مفتاح واحد مكرر لا يبلغ حد الألبوم.
        assertTrue(
            proposeSpeakerAlbums(
                listOf(
                    listOf(
                        "content://media/1",
                        "content://media/1",
                        "content://media/1"
                    )
                ),
                dominantNameOf = { "سمير مصطفى" }
            ).isEmpty()
        )
        // نسخة البصمة نفسها ليست زوج «نفس الشخص».
        val (same, _) = calibrationPairScores(
            listOf(print, print),
            nameKeyOf = { "سمير مصطفي" },
            channelKeyOf = { "سمير مصطفي" }
        )
        assertTrue(same.isEmpty())
    }

    @Test
    fun `person name key blanks generic only names`() {
        assertEquals("", personNameKey("الشيخ"))
        assertEquals("", personNameKey("قناة رسمية"))
        assertEquals("", personNameKey("محاضرات"))
        assertEquals("", personNameKey("قناة حالات واتساب"))
        // لقب داخل اسم حقيقي لا يمسّه الحارس.
        assertEquals(
            normalizePersonName("محمد الشيخ"),
            personNameKey("محمد الشيخ")
        )
        assertEquals(
            normalizePersonName("سمير مصطفى"),
            personNameKey("الشيخ سمير مصطفى")
        )
    }

    @Test
    fun `suggested album name is the unique non generic dominant`() {
        // أقلية أنظف إملاءً لا تغلب غالباً حقيقياً.
        assertEquals(
            "سمير مصطفي",
            dominantSuggestedName(
                names = listOf(
                    "سمير مصطفي", "سمير مصطفي", "صالح الفوزان"
                ),
                channels = emptyList()
            )
        )
        // عام وحده لا يُقترح، وقناة حقيقية غالبة تُقترح.
        assertEquals(
            "قناة سمير مصطفى",
            dominantSuggestedName(
                names = listOf("الشيخ", "محاضرات"),
                channels = listOf(
                    "قناة سمير مصطفى", "قناة سمير مصطفى",
                    "حالات واتساب"
                )
            )
        )
        // تعادل غالبين: صمت لا عملة ترتيب.
        assertEquals(
            "",
            dominantSuggestedName(
                names = listOf("سمير مصطفى", "صالح الفوزان"),
                channels = emptyList()
            )
        )
    }

    @Test
    fun `non finite samples are zeroed before the engine`() {
        val samples = floatArrayOf(
            0.2f, Float.NaN, -0.3f, Float.POSITIVE_INFINITY
        )
        val clean = sanitizeVoiceSamples(samples)
        assertTrue(clean.all { it.isFinite() })
        assertEquals(0.2f, clean[0], 0.001f)
        assertEquals(0f, clean[1], 0.001f)
        assertEquals(-0.3f, clean[2], 0.001f)
        assertEquals(0f, clean[3], 0.001f)
        // سليمة تعود كما هي بلا نسخ.
        val good = floatArrayOf(0.1f, 0.2f)
        assertTrue(sanitizeVoiceSamples(good) === good)
    }

    @Test
    fun `decode drain waits past the first try again`() {
        assertTrue(!decodeOutputDrained(inputDone = false, 5_000))
        assertTrue(!decodeOutputDrained(inputDone = true, 10))
        assertTrue(
            decodeOutputDrained(
                inputDone = true,
                DECODE_DRAIN_GRACE_MS + 1
            )
        )
    }

    @Test
    fun `background progress is clamped to honest bounds`() {
        assertEquals(100 to 100, sanitizeBackgroundProgress(150, 100))
        assertEquals(0 to 100, sanitizeBackgroundProgress(-5, 100))
        assertEquals(7 to 0, sanitizeBackgroundProgress(7, -1))
        assertEquals(0 to 0, sanitizeBackgroundProgress(-5, -1))
    }

    @Test
    fun `duplicate track is scanned once in the plan`() {
        val track = item("1")
        val plan = planVoiceprintScan(
            items = listOf(track, track),
            existing = emptyMap(),
            fingerprintOf = { "100:600000" },
            retryFailed = true
        )
        assertEquals(1, plan.total)
        assertEquals(1, plan.pending.size)
    }
}
