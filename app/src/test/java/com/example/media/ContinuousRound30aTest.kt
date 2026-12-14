package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

/**
 * الجولة 30 (حزمة A) — فرز بصمة الصوت ومجلد الشخص
 * والمهام الخلفية فوق v1.0.62: معايرة لا يهزمها
 * تقارب الأصوات، بصمات تالفة لا تسمّم ألبوماً ولا
 * تحجز خانات، سؤال اسم جزئي لا يخمن باسم أول شائع،
 * نوافذ مقاطع قصيرة لا تلامس المقدمة والخاتمة،
 * وبحث كلام يتجه للمنتصف، وعامل مسح لا يوقظ
 * المحرك بلا عمل، وعلامة استئناف لا تتسرب لطلب
 * يدوي. عتبات الصوت لم تُخفَّض: لا سؤال إلا بثقة
 * عالية.
 */
class ContinuousRound30aTest {

    private fun vec(vararg entries: Pair<Int, Float>): FloatArray {
        val vector = FloatArray(192)
        for ((index, value) in entries) vector[index] = value
        return l2Normalize(vector)
    }

    private fun atAngle(axis: Int, toward: Int, cosine: Float): FloatArray {
        val sine = sin(kotlin.math.acos(cosine.toDouble())).toFloat()
        return vec(axis to cosine, toward to sine)
    }

    private fun item(
        id: String,
        artist: String = "",
        mediaType: MediaType = MediaType.AUDIO,
        durationMs: Long = 600_000
    ) = MediaItemData(
        id = id,
        title = "محاضرة $id",
        artistOrDesc = artist,
        artist = artist,
        mediaUri = "content://media/$id",
        artworkUri = "",
        durationMs = durationMs,
        mediaType = mediaType
    )

    // ---- معايرة: تقارب الأصوات لا يهزمها ----

    @Test
    fun `calibration stays above stranger tail when voices overlap`() {
        // قبل الجولة 30: تلقائي 0.525 وسؤال 0.495 —
        // سؤال تحت ذيل الغرباء (0.50) نفسه.
        val overlapping = calibrateVoiceThresholds(
            List(50) { 0.55f }, List(50) { 0.50f }
        )
        assertTrue(overlapping.calibrated)
        assertEquals(0.61f, overlapping.auto, 0.001f)
        assertEquals(0.58f, overlapping.suggest, 0.001f)
        assertTrue(overlapping.suggest > 0.50f)
        assertTrue(overlapping.suggest < overlapping.auto)
    }

    @Test
    fun `calibration is not capped below a shifted distribution`() {
        // قبل الجولة 30: خُنق عند 0.62/0.59 فغريب
        // درجته 0.80 يُسند صامتاً.
        val shifted = calibrateVoiceThresholds(
            List(50) { 0.90f }, List(50) { 0.80f }
        )
        assertEquals(0.91f, shifted.auto, 0.001f)
        assertEquals(0.88f, shifted.suggest, 0.001f)
    }

    @Test
    fun `calibration leaves a normal library at the defaults`() {
        val normal = calibrateVoiceThresholds(
            List(50) { 0.55f }, List(50) { 0.05f }
        )
        assertEquals(VOICE_AUTO_THRESHOLD, normal.auto, 0.001f)
        assertEquals(VOICE_SUGGEST_THRESHOLD, normal.suggest, 0.001f)
    }

    // ---- بصمات تالفة لا تسمّم ولا تحجز ----

    @Test
    fun `nan quality print does not seed a cold start album`() {
        // جودة NaN كانت تمرّ مرشح البذور لأن مقارنة
        // «أصغر من» بها كاذبة دائماً.
        val prints = (0 until 3).map { i ->
            TrackVoiceprint(
                "content://media/n$i", atAngle(0, 10 + i, 0.9f),
                quality = Float.NaN
            )
        }
        val albums = proposeSpeakerAlbumsByType(
            prints,
            typeOfKey = { MediaType.AUDIO },
            dominantNameOf = { "اسم" }
        )
        assertTrue(albums.isEmpty())
    }

    @Test
    fun `corrupt exemplar does not poison the album profile`() {
        val seeds = (0 until 3).map { item("s$it") }
        val probe = item("probe")
        val corrupt = FloatArray(192) { Float.NaN }
        val prints = seeds.associate { seed ->
            personTrackKey(seed) to TrackVoiceprint(
                personTrackKey(seed), atAngle(0, 10, 0.95f),
                quality = 0.9f
            )
        } + (personTrackKey(probe) to TrackVoiceprint(
            personTrackKey(probe), atAngle(0, 11, 0.95f),
            quality = 0.9f
        )) + ("content://media/bad" to TrackVoiceprint(
            "content://media/bad", corrupt, quality = 0.9f
        ))
        val state = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(
                    id = "album_audio_1",
                    name = "سمير مصطفى",
                    seedTrackKeys = seeds.map { personTrackKey(it) } +
                        "content://media/bad",
                    mediaType = MediaType.AUDIO
                )
            ),
            seeded = true
        )
        val result = assignSpeakerAlbums(
            seeds + probe, prints, state, mediaType = MediaType.AUDIO
        )
        val probeAssignment = result.albums.single().assignments
            .firstOrNull { it.track.id == "probe" }
        assertTrue(
            "المسبار يجب أن يُسند بصوته رغم المثال التالف",
            probeAssignment?.reason == AlbumAssignReason.VOICE
        )
    }

    @Test
    fun `corrupt prints stay out of clustering`() {
        val prints = (0 until 3).map { i ->
            TrackVoiceprint("a$i", atAngle(0, 10 + i, 0.9f), quality = 0.9f)
        } + TrackVoiceprint(
            "bad", FloatArray(192) { Float.NaN }, quality = 0.9f
        ) + TrackVoiceprint("zero", FloatArray(192), quality = 0.9f)
        val clusters = clusterVoiceprints(prints)
        assertTrue(clusters.none { "bad" in it || "zero" in it })
        assertEquals(1, clusters.size)
        assertEquals(3, clusters.single().size)
    }

    // ---- سؤال الاسم الجزئي لا يخمن ----

    @Test
    fun `common first name alone does not suggest a merge`() {
        val items = listOf(
            item("1", artist = "محمد أيوب"),
            item("2", artist = "محمد")
        )
        val result = groupPersonFolders(items)
        assertEquals(2, result.groups.size)
        assertTrue(result.suggestions.isEmpty())
    }

    @Test
    fun `distinctive surname alone still suggests a merge`() {
        val items = listOf(
            item("1", artist = "مشاري العفاسي"),
            item("2", artist = "العفاسي")
        )
        val result = groupPersonFolders(items)
        assertEquals(1, result.suggestions.size)
        assertEquals("مشاري العفاسي", result.suggestions.single().intoName)
    }
}
