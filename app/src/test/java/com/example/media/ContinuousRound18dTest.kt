package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/**
 * الجولة 18د (حزمة D) — إصلاح عيب كونان: تجميع
 * البصمات ومعايرتها بلا سقف على مكتبة كبيرة (مصفوفة
 * n×n وكل الأزواج). مكتبات مصطنعة بآلاف البصمات
 * 192 بُعداً تثبت: زمناً ضمن حد معلن، تجميعاً صحيحاً
 * (نقاء/استدعاء)، معايرة بعينة ممثلة بسقفها، وبقاء
 * كل مفتاح في عنقود واحد بالضبط. الحد الزمني سخي
 * عمداً لبيئات بطيئة؛ القياس الفعلي يُطبع في السجل.
 */
class ContinuousRound18dTest {

    private fun unit(random: Random): FloatArray =
        l2Normalize(FloatArray(192) { random.nextGaussian().toFloat() })

    /**
     * بصمات [speakers] متحدثاً بكتل متجاورة (كما تتراكم
     * المكتبة فعلاً: مقاطع الشخص الواحد متتالية) زائد
     * [noise] شاذاً عشوائياً. تشابه المقطع بمركز شخصه
     * ~0.75 وأزواج الشخص نفسه ~0.56، وبين الأشخاص ~0.
     * المفتاح `s<شخص>_<رقم>` أو `noise_<رقم>`.
     */
    private fun synthetic(
        perSpeaker: Int,
        speakers: Int,
        noise: Int = 0,
        seed: Long = 42
    ): List<TrackVoiceprint> {
        val random = Random(seed)
        val centers = List(speakers) { unit(random) }
        val prints = mutableListOf<TrackVoiceprint>()
        for (speaker in 0 until speakers) {
            repeat(perSpeaker) { i ->
                val jitter = unit(random)
                val mixed = FloatArray(192) {
                    0.75f * centers[speaker][it] + 0.66f * jitter[it]
                }
                prints.add(
                    TrackVoiceprint(
                        "s${speaker}_$i", l2Normalize(mixed), quality = 0.9f
                    )
                )
            }
        }
        repeat(noise) { i ->
            prints.add(TrackVoiceprint("noise_$i", unit(random), quality = 0.9f))
        }
        return prints
    }

    @Test
    fun `large library clusters correctly within time bound`() {
        // 12 متحدثاً × 450 + 600 شاذ = 6000 بصمة، فوق
        // سقف المسار الدقيق بأضعاف: لا مصفوفة 6000×6000.
        val prints = synthetic(perSpeaker = 450, speakers = 12, noise = 600)
        val start = System.nanoTime()
        val clusters = clusterVoiceprints(prints)
        val elapsedMs = (System.nanoTime() - start) / 1_000_000
        println("ROUND18D cluster n=6000 elapsedMs=$elapsedMs")
        assertTrue("تجميع 6000 بصمة تجاوز الحد: ${elapsedMs}ms", elapsedMs < 10_000)

        // كل مفتاح مرة واحدة بالضبط.
        val allKeys = clusters.flatten()
        assertEquals(prints.size, allKeys.size)
        assertEquals(prints.size, allKeys.toSet().size)

        // 12 عنقوداً كبيراً، كلها نقية تقريباً، وكل
        // متحدث مستدعى في عنقوده الغالب شبه كاملاً.
        val big = clusters.filter { it.size >= MIN_ALBUM_CLUSTER_SIZE }
            .sortedByDescending { it.size }
        assertEquals(12, big.size)
        for (cluster in big) {
            val dominant = cluster
                .map { it.substringBefore('_') }
                .groupingBy { it }.eachCount()
                .maxByOrNull { it.value }!!
            val purity = dominant.value.toFloat() / cluster.size
            assertTrue("نقاء عنقود ${dominant.key}: $purity", purity >= 0.98f)
            val recall = dominant.value.toFloat() / 450
            assertTrue("استدعاء ${dominant.key}: $recall", recall >= 0.95f)
        }
        // الشواذ لم تصنع عنقوداً كبيراً ولا ابتلعت ألبوماً.
        assertTrue(big.all { cluster -> cluster.none { it.startsWith("noise") } })

        // الاقتراح من التجميع الكبير: سقف العشرة كالعادة.
        val albums = proposeSpeakerAlbums(clusters, dominantNameOf = { "اسم" })
        assertEquals(MAX_AUTO_ALBUMS, albums.size)
    }

    @Test
    fun `large clustering is deterministic`() {
        val prints = synthetic(perSpeaker = 200, speakers = 6, noise = 100)
        assertEquals(clusterVoiceprints(prints), clusterVoiceprints(prints))
    }

    @Test
    fun `pure noise library stays bounded and unmerged`() {
        // أسوأ حالة لسقف المراكز: لا متحدث حقيقي، كل
        // بصمة بذرة محتملة وإخلاء متكرر — الزمن يبقى
        // خطياً بسقف المقارنات ولا عنقود ضجيج كبير.
        val random = Random(7)
        val prints = (0 until 4000).map { i ->
            TrackVoiceprint("noise_$i", unit(random), quality = 0.9f)
        }
        val start = System.nanoTime()
        val clusters = clusterVoiceprints(prints)
        val elapsedMs = (System.nanoTime() - start) / 1_000_000
        println("ROUND18D noise n=4000 elapsedMs=$elapsedMs")
        assertTrue("ضجيج 4000 تجاوز الحد: ${elapsedMs}ms", elapsedMs < 10_000)
        assertEquals(4000, clusters.sumOf { it.size })
        assertTrue(
            "عنقود ضجيج كبير: ${clusters.maxOf { it.size }}",
            clusters.maxOf { it.size } <= 6
        )
    }

    @Test
    fun `just above exact limit still separates speakers`() {
        // 702 بصمة: أول حجم يمر بالمسار التدريجي.
        val prints = synthetic(perSpeaker = 351, speakers = 2)
        assertTrue(prints.size > EXACT_CLUSTER_LIMIT)
        val big = clusterVoiceprints(prints)
            .filter { it.size >= MIN_ALBUM_CLUSTER_SIZE }
        assertEquals(2, big.size)
        assertTrue(big.all { cluster ->
            cluster.map { it.substringBefore('_') }.toSet().size == 1
        })
    }

    @Test
    fun `large calibration uses capped representative sample`() {
        val prints = synthetic(perSpeaker = 500, speakers = 12)
        val start = System.nanoTime()
        val (same, different) = calibrationPairScores(
            prints,
            nameKeyOf = { it.substringBefore('_') },
            channelKeyOf = { "قناة" }
        )
        val elapsedMs = (System.nanoTime() - start) / 1_000_000
        println("ROUND18D calibration n=6000 elapsedMs=$elapsedMs")
        assertTrue("معايرة 6000 تجاوزت الحد: ${elapsedMs}ms", elapsedMs < 5_000)
        // سقف الدرجات لكل طرف محترم وممتلئ من العينة.
        assertEquals(400, same.size)
        assertEquals(400, different.size)
        assertTrue(same.average() > different.average() + 0.3)
        assertTrue(calibrateVoiceThresholds(same, different).calibrated)
    }

    @Test
    fun `calibration sample does not drown minority speaker`() {
        // 5900 لمتحدث و100 لآخر: عينة أزواج عشوائية
        // النسبة كانت ستعطي أزواج «مختلف» شحيحة؛ العينة
        // الطبقية بالاسم تعطي السقف كاملاً.
        val random = Random(3)
        val centerA = unit(random)
        val centerB = unit(random)
        fun around(center: FloatArray): FloatArray {
            val jitter = unit(random)
            return l2Normalize(
                FloatArray(192) { 0.75f * center[it] + 0.66f * jitter[it] }
            )
        }
        val prints = (0 until 5900).map { i ->
            TrackVoiceprint("a_$i", around(centerA), quality = 0.9f)
        } + (0 until 100).map { i ->
            TrackVoiceprint("b_$i", around(centerB), quality = 0.9f)
        }
        val (same, different) = calibrationPairScores(
            prints,
            nameKeyOf = { it.substringBefore('_') },
            channelKeyOf = { "قناة" }
        )
        assertEquals(400, same.size)
        assertEquals(400, different.size)
        assertTrue(same.average() > different.average() + 0.3)
    }

    @Test
    fun `large calibration with no names returns empty fast`() {
        // بلا أسماء لا زوج معايرة ممكناً: لا مرور أزواج
        // أصلاً مهما كبرت المكتبة.
        val prints = synthetic(perSpeaker = 1000, speakers = 5)
        val start = System.nanoTime()
        val (same, different) = calibrationPairScores(
            prints,
            nameKeyOf = { "" },
            channelKeyOf = { "" }
        )
        val elapsedMs = (System.nanoTime() - start) / 1_000_000
        assertTrue(same.isEmpty() && different.isEmpty())
        assertTrue("معايرة بلا أسماء بطيئة: ${elapsedMs}ms", elapsedMs < 5_000)
    }
}
