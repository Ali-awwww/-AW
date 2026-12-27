package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * دفعة بصمة الصوت (مهام 103/104/768/1452):
 * 103 و104 وُجدا مُصلحين في جولات سابقة (تجميع
 * تدريجي بسقف ومعايرة بعينة — ContinuousRound18d،
 * وقصّ ما قبل النافذة — ContinuousRound23c) فهنا
 * حرّاس انحدار ببيانات كبيرة مكررة صوت+فيديو
 * ونافذة فيديو بمزامنة متباعدة. 768 و1452 كانا
 * ثابتين فأُصلحا مع اختباري قبول المهمتين.
 */
class Batch3VoiceTest {

    // ---- 1452: وسيط حقيقي يستبعد الضيف ----

    @Test
    fun `guest window with true median below threshold is excluded`() {
        // أرقام المهمة حرفياً: مضيفان تشابههما 0.5،
        // وضيف تشابهه 0.2 و0.0 معهما — وسيطه الحقيقي
        // 0.1 دون 0.15 فيُستبعَد، وكان sorted()[1]
        // يأخذ 0.2 فيبقيه في مركز البصمة.
        fun vec(vararg entries: Pair<Int, Float>): FloatArray {
            val vector = FloatArray(192)
            for ((index, value) in entries) vector[index] = value
            return l2Normalize(vector)
        }
        val host1 = vec(0 to 1f)
        val host2 = vec(0 to 0.5f, 1 to sqrt(0.75f))
        // guest·host1 = 0.2 وguest·host2 = 0.1 − 0.1 = 0.
        val guest = vec(
            0 to 0.2f,
            1 to (-0.1f / sqrt(0.75f)),
            2 to sqrt(1f - 0.04f - 0.01f / 0.75f)
        )
        assertEquals(0.5f, cosineSimilarity(host1, host2), 0.001f)
        assertEquals(0.2f, cosineSimilarity(guest, host1), 0.001f)
        assertEquals(0f, cosineSimilarity(guest, host2), 0.001f)

        val combined = combineWindowEmbeddings(listOf(host1, guest, host2))
        assertNotNull(combined)
        val (embedding, quality) = combined!!
        // الجودة اتفاق المضيفين وحدهما 0.5 — بقاء
        // الضيف كان يجعلها (0.5+0.2+0)/3 ≈ 0.233.
        assertEquals(0.5f, quality, 0.001f)
        assertTrue(cosineSimilarity(embedding, host1) > 0.8f)
        assertTrue(cosineSimilarity(embedding, guest) < 0.2f)
    }

    // ---- 768: غير منتهي لا ينتشر ولا يضخّم القص ----

    /** ستيريو 48kHz بنغمة سليمة وقناة يسرى تالفة كل [every] إطاراً. */
    private fun stereoWithCorruptLeft(
        frames: Int,
        every: Int,
        corrupt: Float = Float.NaN
    ): FloatArray {
        val interleaved = FloatArray(frames * 2)
        for (frame in 0 until frames) {
            val tone = (sin(2 * PI * 440.0 * frame / 48_000) * 0.3).toFloat()
            interleaved[frame * 2] = if (frame % every == 0) corrupt else tone
            interleaved[frame * 2 + 1] = tone
        }
        return interleaved
    }

    @Test
    fun `point two percent NaN in one channel is not heavily clipped`() {
        // نافذة 6 ثوانٍ ستيريو 48kHz، 0.2% من
        // الإطارات NaN في قناة واحدة (معيار القبول).
        val frames = 48_000 * 6
        val interleaved = stereoWithCorruptLeft(frames, every = 500)
        val corruptRatio = rawCorruptRatio(interleaved, channels = 2)
        assertEquals(0.002f, corruptRatio, 0.0005f)

        val mono = mixToMono(interleaved, channels = 2)
        assertTrue(mono.all { it.isFinite() })
        // إطار تالف القناة = قيمة أخته السليمة، لا صفراً.
        assertEquals(interleaved[1], mono[0], 0.0001f)

        val resampled = resampleMono(mono, 48_000)
        assertTrue(resampled.all { it.isFinite() })
        val energy = windowEnergy(resampled, corruptRatio)
        assertFalse(energy.isSilent)
        assertFalse(
            "0.2% تالف صُنّف مقصوصاً بشدة: ${energy.clippingRatio}",
            energy.isHeavilyClipped
        )
        // لا تصفير 32 عيّنة حول كل تالفة: طاقة الخرج
        // تقارب طاقة النغمة السليمة (RMS ‏0.3/√2).
        assertEquals(0.3f / sqrt(2f), energy.rms, 0.02f)
        var longestZeroRun = 0
        var zeroRun = 0
        for (sample in resampled) {
            zeroRun = if (sample == 0f) zeroRun + 1 else 0
            longestZeroRun = maxOf(longestZeroRun, zeroRun)
        }
        assertTrue("سلسلة أصفار $longestZeroRun", longestZeroRun < 8)
    }

    @Test
    fun `over five percent raw corrupt stays heavily clipped`() {
        // 10% من الخام Infinity في قناة: الخرج نظيف
        // بعد الاستبعاد لكن بوابة الطاقة تبقى صادقة.
        val interleaved = stereoWithCorruptLeft(
            frames = 48_000 * 2,
            every = 10,
            corrupt = Float.POSITIVE_INFINITY
        )
        val corruptRatio = rawCorruptRatio(interleaved, channels = 2)
        assertEquals(0.1f, corruptRatio, 0.001f)
        val resampled = resampleMono(mixToMono(interleaved, 2), 48_000)
        assertTrue(resampled.all { it.isFinite() })
        assertFalse(windowEnergy(resampled).isHeavilyClipped)
        assertTrue(windowEnergy(resampled, corruptRatio).isHeavilyClipped)
    }

    @Test
    fun `mono non-finite zeroed in mix and counted on raw`() {
        val mono = floatArrayOf(0.5f, Float.NaN, -0.5f, Float.NEGATIVE_INFINITY)
        assertEquals(0.5f, rawCorruptRatio(mono, channels = 1), 0.001f)
        val mixed = mixToMono(mono, channels = 1)
        assertEquals(0.5f, mixed[0], 0.001f)
        assertEquals(0f, mixed[1], 0.001f)
        assertEquals(-0.5f, mixed[2], 0.001f)
        assertEquals(0f, mixed[3], 0.001f)
        // كل القنوات تالفة = صفر، لا NaN.
        val allCorrupt = mixToMono(
            floatArrayOf(Float.NaN, Float.POSITIVE_INFINITY), channels = 2
        )
        assertEquals(0f, allCorrupt[0], 0.001f)
    }

    // ---- 103: حارس انحدار — كبير مكرر صوت+فيديو ----

    @Test
    fun `large duplicated audio and video library proposes separated albums`() {
        // متحدثان × 800 مقطع، كل بصمة مكررة في
        // القائمة، وكل مفتاح بنسختي صوت وفيديو:
        // التجميع بسقفه التدريجي لكل نوع وحده بلا
        // مصفوفة n×n ولا خلط نوعين في ألبوم.
        fun around(basis: Int, seed: Int): FloatArray {
            val vector = FloatArray(192)
            vector[basis] = 1f
            vector[2 + seed % 50] = 0.15f
            return l2Normalize(vector)
        }
        val prints = mutableListOf<TrackVoiceprint>()
        for (speaker in 0..1) {
            repeat(800) { i ->
                val print = TrackVoiceprint(
                    "s${speaker}_$i", around(speaker, i), quality = 0.9f
                )
                prints.add(print)
                prints.add(print) // مكررة بالمفتاح نفسه
            }
        }
        val start = System.nanoTime()
        val albums = proposeSpeakerAlbumsByType(
            voiceprints = prints,
            dominantNameOf = { "اسم" },
            typesOfKey = { setOf(MediaType.AUDIO, MediaType.VIDEO) }
        )
        val elapsedMs = (System.nanoTime() - start) / 1_000_000
        assertTrue("اقتراح مكتبة كبيرة بطيء: ${elapsedMs}ms", elapsedMs < 10_000)
        val audio = albums.filter { it.mediaType == MediaType.AUDIO }
        val video = albums.filter { it.mediaType == MediaType.VIDEO }
        assertEquals(2, audio.size)
        assertEquals(2, video.size)
        for (album in albums) {
            // بذور بلا تكرار مفتاح، وكلها لمتحدث واحد.
            assertEquals(
                album.seedTrackKeys.size,
                album.seedTrackKeys.toSet().size
            )
            assertEquals(
                1,
                album.seedTrackKeys.map { it.substringBefore('_') }.toSet().size
            )
        }
    }

    // ---- 104: حارس انحدار — مزامنة فيديو متباعدة ----

    @Test
    fun `sparse sync buffer seconds before window is trimmed exactly`() {
        // مخزن صوت فيديو 48kHz يبدأ 4 ثوانٍ قبل
        // نافذة 60–66ث ويمتد ثانيتين داخلها: يُحفَظ
        // داخل النافذة فقط، فلا يملأ الصوت السابق
        // سقف الإطارات ولا تدخل المقدمة البصمة.
        val trim = windowFrameTrim(
            presentationUs = 56_000_000,
            frameCount = 48_000 * 6,
            sampleRate = 48_000,
            windowStartUs = 60_000_000,
            windowEndUs = 66_000_000
        )
        assertEquals(48_000 * 4 until 48_000 * 6, trim)
        // مخزن ضخم كله قبل النافذة: لا شيء يُجمع.
        assertNull(
            windowFrameTrim(
                presentationUs = 0 + 1,
                frameCount = 48_000 * 30,
                sampleRate = 48_000,
                windowStartUs = 60_000_000,
                windowEndUs = 66_000_000
            )
        )
        assertTrue(abs((trim!!.last - trim.first + 1) - 96_000) == 0)
    }
}
