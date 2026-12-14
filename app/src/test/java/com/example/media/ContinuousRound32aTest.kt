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
