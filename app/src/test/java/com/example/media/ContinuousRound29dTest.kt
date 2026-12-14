package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.acos
import kotlin.math.sin

/**
 * الجولة 29 (حزمة D) — مجلد الشخص وبصمة الصوت
 * والمكتبة وحالات واتساب:
 * - «حالات واتساب» وسم تطبيق (مجلد + قناة) كان
 *   يُحسَب شخصاً فيخلط حالات أشخاص مختلفين.
 * - اقتراحات تعارض إشارة واحدة (قناة/غلاف مع اسم
 *   مختلف) وتقريبي غير وحيد ودمج ألبومين بالاسم
 *   وحده: أسئلة غريبة خلاف قاعدة علي (لا اقتراح
 *   إلا بثقة عالية) — قياس قبل/بعد بعدد الأسئلة.
 */
class ContinuousRound29dTest {

    private fun item(
        id: String,
        title: String = "مقطع $id",
        artist: String = "",
        mediaType: MediaType = MediaType.AUDIO,
        channel: String = "",
        folderPath: String = ""
    ) = MediaItemData(
        id = id, title = title, artistOrDesc = "",
        mediaUri = "content://media/$id", artworkUri = "",
        mediaType = mediaType, artist = artist,
        sourceChannel = channel, folderPath = folderPath
    )

    private fun vec(vararg entries: Pair<Int, Float>): FloatArray {
        val vector = FloatArray(192)
        for ((index, value) in entries) vector[index] = value
        return l2Normalize(vector)
    }

    private fun atAngle(
        axis: Int,
        toward: Int,
        cosine: Float
    ): FloatArray {
        val sine = sin(acos(cosine.toDouble())).toFloat()
        return vec(axis to cosine, toward to sine)
    }

    // ---- «حالات واتساب» ليست شخصاً ----

    @Test
    fun `saved whatsapp statuses do not form a fake person`() {
        // كما يبنيها addWhatsAppStatusToLibrary حرفياً:
        // مجلد وقناة وفئة «حالات واتساب» لكل حالة.
        val items = (1..3).map { index ->
            item(
                id = "wa_$index",
                title = "VID-20261214-WA000$index",
                mediaType = MediaType.VIDEO,
                channel = "حالات واتساب",
                folderPath = "Download/MediaPlayer/حالات واتساب/"
            )
        }
        for (status in items) {
            assertEquals("", resolveArtistName(status).first)
        }
        assertEquals("", personChannelKey("حالات واتساب"))
        // قناة حقيقية تعود موحَّدة كما كانت.
        assertEquals(
            normalizePersonName("قناة سمير مصطفى"),
            personChannelKey("قناة سمير مصطفى")
        )
        val result = groupPersonFolders(
            items, mediaType = MediaType.VIDEO
        )
        // مجموعة «غير معروف» واحدة بلا اسم ولا ثقة
        // مدّعاة، ولا مجلد «شخص» اسمه حالات واتساب.
        assertEquals(1, result.groups.size)
        assertEquals("", result.groups.single().name)
        assertEquals(
            PersonFolderConfidence.UNKNOWN,
            result.groups.single().confidence
        )
        assertTrue(result.suggestions.isEmpty())
    }

    @Test
    fun `whatsapp channel gives no speaker album bonus`() {
        val seeds = (0 until 4).map {
            item(id = "seed$it", channel = "حالات واتساب")
        }
        val stranger = item(id = "stranger", channel = "حالات واتساب")
        val prints = seeds.associate {
            personTrackKey(it) to TrackVoiceprint(
                personTrackKey(it), vec(0 to 1f), 0.9f
            )
        } + mapOf(
            personTrackKey(stranger) to TrackVoiceprint(
                personTrackKey(stranger),
                // درجة صوت 0.435: دون عتبة السؤال 0.45،
                // ومكافأة قناة 0.035 كانت ترفعها سؤالاً.
                atAngle(0, 1, 0.435f), 0.9f
            )
        )
        val state = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(
                    id = "album_1", name = "شخص",
                    seedTrackKeys = seeds.map { personTrackKey(it) },
                    mediaType = MediaType.AUDIO
                )
            ),
            seeded = true
        )
        val result = assignSpeakerAlbums(
            seeds + stranger, prints, state,
            mediaType = MediaType.AUDIO
        )
        val assignment = result.unclassified
            .first { it.track.id == "stranger" }
        assertEquals(
            AlbumAssignReason.UNCLASSIFIED, assignment.reason
        )
        assertNull(assignment.suggestedAlbumId)
    }

    // ---- لا سؤال بثقة منخفضة ----

    @Test
    fun `one channel many named people asks nothing`() {
        val names = listOf(
            "سمير مصطفى", "صالح الفوزان", "مشاري العفاسي",
            "عبد الرحمن السديس", "محمد أيوب"
        )
        val items = names.mapIndexed { index, name ->
            item(
                id = "$index", artist = name,
                channel = "قناة الدروس"
            )
        }
        val result = groupPersonFolders(items)
        assertEquals(5, result.groups.size)
        // قبل الجولة 29: سؤال لكل زوج = 10 أسئلة.
        assertTrue(result.suggestions.isEmpty())
    }

    @Test
    fun `one cover many named people asks nothing`() {
        val hash = 0x123456789L
        val names = listOf(
            "سمير مصطفى", "صالح الفوزان", "مشاري العفاسي",
            "عبد الرحمن السديس", "محمد أيوب"
        )
        val items = names.mapIndexed { index, name ->
            item(id = "$index", artist = name)
        }
        val hashes = items.associate { personTrackKey(it) to hash }
        val result = groupPersonFolders(items, coverHashes = hashes)
        assertEquals(5, result.groups.size)
        assertTrue(result.suggestions.isEmpty())
    }

    @Test
    fun `same channel and same cover with alias name still asks`() {
        val hash = 0x123456789L
        val items = listOf(
            item(
                id = "1", artist = "سمير مصطفى",
                channel = "قناة الدروس"
            ),
            item(
                id = "2", artist = "أبو معاذ",
                channel = "قناة الدروس"
            )
        )
        val hashes = items.associate { personTrackKey(it) to hash }
        val result = groupPersonFolders(items, coverHashes = hashes)
        assertEquals(2, result.groups.size)
        // إشارتان متفقتان والاسم وحده مختلف: سؤال واحد.
        assertEquals(1, result.suggestions.size)
    }

    @Test
    fun `fuzzy name matching several people asks nothing`() {
        val items = listOf(
            item(id = "1", artist = "عبد الرحمن الحلبي"),
            item(id = "2", artist = "عبد الرحمن الحلابي"),
            item(id = "3", artist = "عبد الرحمن الحلبيي")
        )
        val result = groupPersonFolders(items)
        assertEquals(3, result.groups.size)
        assertTrue(result.suggestions.isEmpty())
    }

    @Test
    fun `same album name without voice evidence asks nothing`() {
        val seedsA = (0 until 3).map { item(id = "sa$it") }
        val seedsB = (0 until 3).map { item(id = "sb$it") }
        val state = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(
                    id = "album_1", name = "محمد أحمد",
                    seedTrackKeys = seedsA.map { personTrackKey(it) },
                    mediaType = MediaType.AUDIO
                ),
                SpeakerAlbumDef(
                    id = "album_2", name = "محمد أحمد",
                    seedTrackKeys = seedsB.map { personTrackKey(it) },
                    mediaType = MediaType.AUDIO
                )
            ),
            seeded = true
        )
        // بلا أي بصمة: كان الاسم وحده يولّد سؤال دمج.
        val noPrints = assignSpeakerAlbums(
            seedsA + seedsB, emptyMap(), state,
            mediaType = MediaType.AUDIO
        )
        assertTrue(noPrints.mergeSuggestions.isEmpty())
        // بصمات طرف واحد فقط: لا دليل مقارن أيضاً.
        val oneSide = seedsA.associate {
            personTrackKey(it) to TrackVoiceprint(
                personTrackKey(it), vec(0 to 1f), 0.9f
            )
        }
        val halfPrints = assignSpeakerAlbums(
            seedsA + seedsB, oneSide, state,
            mediaType = MediaType.AUDIO
        )
        assertTrue(halfPrints.mergeSuggestions.isEmpty())
    }
}
