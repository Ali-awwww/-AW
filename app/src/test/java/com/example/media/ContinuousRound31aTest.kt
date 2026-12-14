package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

/**
 * الجولة 31 (حزمة A) — فرز بصمة الصوت ومجلد الشخص:
 * قيم غير منتهية لا تسمّم بصمة ولا درجة، معايرة
 * فوق ذيل الغرباء ولو انزاح التوزيع كله عالياً،
 * أمثلة ألبوم لا تحجز خاناتها بصمات فاشلة، قناة
 * عامة لا تتسلل بصيغة مزيّنة، وغلاف شخص واحد
 * بأسماء مستعارة عدة ليس غلافاً عاماً. عتبات
 * الصوت لم تُخفَّض: لا سؤال إلا بثقة عالية.
 */
class ContinuousRound31aTest {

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

    // ---- قيم غير منتهية لا تسمّم ----

    @Test
    fun `non finite embedding math yields honest zero`() {
        val good = vec(0 to 1f)
        val nan = FloatArray(192) { Float.NaN }
        val inf = FloatArray(192) { Float.POSITIVE_INFINITY }
        assertEquals(0f, cosineSimilarity(good, nan), 0.001f)
        assertEquals(0f, cosineSimilarity(good, inf), 0.001f)
        assertTrue(l2Normalize(nan).all { it == 0f })
        // مركز يبدأ بتالف لا يسمّم السليم بعده.
        val centroid = embeddingCentroid(listOf(nan, good, good))
        assertTrue(centroid != null && centroid.all { it.isFinite() })
        assertEquals(1f, cosineSimilarity(centroid!!, good), 0.001f)
        // متعاكسان تماماً: لا مركز، لا متجه صفري متنكر.
        assertNull(
            embeddingCentroid(listOf(good, vec(0 to -1f)))
        )
    }

    @Test
    fun `combine windows drops non finite and zero embeddings`() {
        val good = atAngle(0, 10, 0.95f)
        val other = atAngle(0, 11, 0.95f)
        val combined = combineWindowEmbeddings(
            listOf(
                FloatArray(192) { Float.NaN },
                good,
                FloatArray(192),
                other
            )
        )
        assertTrue(combined != null)
        assertTrue(combined!!.first.all { it.isFinite() })
        assertTrue(combined.second.isFinite())
        assertTrue(combined.second > 0.8f)
        // كلها تالفة: فشل صادق لا بصمة NaN تُخزَّن
        // وتُعاد مسحاً للأبد.
        assertNull(
            combineWindowEmbeddings(
                listOf(FloatArray(192) { Float.NaN })
            )
        )
    }

    @Test
    fun `non finite samples are not speech`() {
        val nanWindow = windowEnergy(
            FloatArray(16_000) { Float.NaN }
        )
        assertTrue(nanWindow.isSilent)
        // نصف العيّنات تالفة: قصّ شديد يُبحث عن
        // أنظف منه، لا كلام نظيف.
        val half = FloatArray(16_000) { index ->
            if (index % 2 == 0) Float.NaN else 0.2f
        }
        assertTrue(windowEnergy(half).isHeavilyClipped)
    }

    @Test
    fun `absurd decode format is rejected before resampling`() {
        assertTrue(voiceDecodeFormatUsable(48_000, 2))
        assertTrue(voiceDecodeFormatUsable(8_000, 1))
        // معدل عبثي كان يبني مرشح إعادة عيّنة
        // بملايين الأوزان فيسقط المسح بذاكرة.
        assertTrue(!voiceDecodeFormatUsable(Int.MAX_VALUE, 2))
        assertTrue(!voiceDecodeFormatUsable(0, 2))
        assertTrue(!voiceDecodeFormatUsable(48_000, 0))
        assertTrue(!voiceDecodeFormatUsable(48_000, 64))
        assertEquals(
            0,
            resampleMono(FloatArray(1_000) { 0.1f }, Int.MAX_VALUE).size
        )
    }

    // ---- معايرة فوق الذيل دائماً ----

    @Test
    fun `calibration stays above tail in a shifted library`() {
        // قبل الجولة 31: سقف 0.95 يخنق التلقائي
        // فيقترب من ذيل غرباء 0.90، وعند ذيل 0.93
        // يهبط السؤال 0.92 تحت الذيل نفسه.
        val shifted = calibrateVoiceThresholds(
            List(50) { 0.97f }, List(50) { 0.90f }
        )
        assertEquals(1.01f, shifted.auto, 0.001f)
        assertEquals(0.98f, shifted.suggest, 0.001f)
        val extreme = calibrateVoiceThresholds(
            List(50) { 0.99f }, List(50) { 0.93f }
        )
        assertTrue(extreme.suggest > 0.93f)
        assertTrue(extreme.suggest < extreme.auto)
        // توزيع الجولة 30 المنزاح كما كان حرفياً.
        val round30 = calibrateVoiceThresholds(
            List(50) { 0.90f }, List(50) { 0.80f }
        )
        assertEquals(0.91f, round30.auto, 0.001f)
        assertEquals(0.88f, round30.suggest, 0.001f)
    }

    @Test
    fun `rejected decision pairs still calibrate as different`() {
        // ألبوم مؤكدات ورفض مقطع غريب له: أزواج
        // الرفض «مختلف» بلا تجسيد قائمة تربيعية.
        val confirmed = (0 until 5).associate { i ->
            "content://media/c$i" to TrackVoiceprint(
                "content://media/c$i", atAngle(0, 10 + i, 0.95f),
                quality = 0.9f
            )
        }
        val rejected = TrackVoiceprint(
            "content://media/r0", vec(1 to 1f), quality = 0.9f
        )
        val state = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(
                    id = "album_audio_1",
                    mediaType = MediaType.AUDIO
                )
            ),
            confirmed = confirmed.keys.associate {
                AlbumDecisionKey(it, MediaType.AUDIO) to "album_audio_1"
            },
            cannotLink = setOf(
                AlbumDecisionKey(
                    rejected.trackKey, MediaType.AUDIO
                ) to "album_audio_1"
            ),
            seeded = true
        )
        val (same, different) = decisionPairScores(
            confirmed + (rejected.trackKey to rejected), state
        )
        assertEquals(10, same.size)
        assertEquals(5, different.size)
        assertTrue(different.all { it < 0.2f })
    }

    // ---- أمثلة الألبوم لا تحجزها بصمات فاشلة ----

    @Test
    fun `failed seed prints do not crowd out the usable exemplar`() {
        // 50 بذرة فشلت بصمتها ثم بذرة سليمة واحدة:
        // انتشار الخمسين كان يختار الفاشلة كلها
        // فيبقى الألبوم بلا مركز ولا إسناد صوتي.
        val seeds = (0 until 51).map { item("seed$it") }
        val probe = item("probe")
        val prints = seeds.dropLast(1).associate { seed ->
            personTrackKey(seed) to TrackVoiceprint(
                personTrackKey(seed), null,
                quality = 0f, failureReason = "تعذّر الفك"
            )
        } + (personTrackKey(seeds.last()) to TrackVoiceprint(
            personTrackKey(seeds.last()), atAngle(0, 10, 0.95f),
            quality = 0.9f
        )) + (personTrackKey(probe) to TrackVoiceprint(
            personTrackKey(probe), atAngle(0, 11, 0.95f),
            quality = 0.9f
        ))
        val state = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(
                    id = "album_audio_1",
                    name = "سمير مصطفى",
                    seedTrackKeys = seeds.map { personTrackKey(it) },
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
            "المسبار يجب أن يُسند بصوته من المثال السليم الوحيد",
            probeAssignment?.reason == AlbumAssignReason.VOICE
        )
    }

    // ---- قناة عامة بصيغة مزيّنة ----

    @Test
    fun `generic channel variants carry no person signal`() {
        assertEquals("", personChannelKey("حالات واتساب"))
        assertEquals("", personChannelKey("قناة حالات واتساب"))
        assertEquals("", personChannelKey("حالات واتساب الرسمية"))
        assertEquals("", personChannelKey("YouTube"))
        assertEquals("", personChannelKey("YouTube Channel"))
        assertEquals("", personChannelKey("Unknown Artist Official"))
        // قناة شخص حقيقية كما كانت.
        assertEquals(
            normalizePersonName("سمير مصطفى"),
            personChannelKey("قناة سمير مصطفى الرسمية")
        )
        // مقاطع بلا اسم من منصة واحدة لا تجتمع
        // «شخصاً» بقناة المنصة.
        val items = listOf(
            item("1", channel = "YouTube"),
            item("2", channel = "YouTube")
        )
        val result = groupPersonFolders(items)
        assertTrue(
            result.groups.none {
                PersonSignal.CHANNEL in it.signals
            }
        )
    }

    // ---- غلاف شخص بأسماء مستعارة ليس عاماً ----

    @Test
    fun `cover of one person under four aliases is not generic`() {
        val hash = 0x123456789ABCDEFL
        val named = listOf(
            item("a1", artist = "أبو معاذ"),
            item("a2", artist = "علي أبو معاذ"),
            item("a3", artist = "علي الشامي"),
            item("a4", artist = "أبو معاذ الشامي")
        )
        val anonymous = item("anon")
        val overrides = PersonOverrides(
            merges = mapOf(
                normalizePersonName("أبو معاذ") to "علي أبو معاذ",
                normalizePersonName("علي الشامي") to "علي أبو معاذ",
                normalizePersonName("أبو معاذ الشامي") to "علي أبو معاذ"
            )
        )
        val coverHashes = (named + anonymous).associate {
            personTrackKey(it) to hash
        }
        val result = groupPersonFolders(
            named + anonymous, overrides, coverHashes
        )
        val group = result.groups.firstOrNull { group ->
            group.tracks.any { it.id == "anon" }
        }
        assertTrue(
            "المجهول بنفس غلاف الشخص يجب أن ينضم لمجلده",
            group != null &&
                group.tracks.any { it.id == "a1" }
        )
    }
}
