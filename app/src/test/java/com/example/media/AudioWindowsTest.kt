package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * الجولة 13 (حزمة A) — نوافذ عيّنات المنتصف الثلاث
 * (قرار علي)، بوابة الطاقة، إعادة العيّنة، التجميع
 * المتين واستبعاد الشاذة، وترميز fp16 للتخزين.
 */
class AudioWindowsTest {

    @Test
    fun `three windows around the middle for a lecture`() {
        // محاضرة ساعة: مراكز 27/30/33 دقيقة
        val windows = planVoiceWindows(60 * 60_000L)
        assertEquals(3, windows.size)
        assertEquals(27 * 60_000L, windows[0].centerMs)
        assertEquals(30 * 60_000L, windows[1].centerMs)
        assertEquals(33 * 60_000L, windows[2].centerMs)
        assertTrue(windows.all { it.durationMs == VOICE_WINDOW_MS })
    }

    @Test
    fun `three windows for three minutes stay near middle`() {
        // 3 دقائق: إزاحة 20ث (الحد الأدنى) حول 90ث
        val windows = planVoiceWindows(180_000L)
        assertEquals(3, windows.size)
        assertEquals(listOf(70_000L, 90_000L, 110_000L), windows.map { it.centerMs })
    }

    @Test
    fun `short clips get one central or whole window`() {
        val twenty = planVoiceWindows(20_000L)
        assertEquals(1, twenty.size)
        assertEquals(10_000L, twenty[0].centerMs)

        val ten = planVoiceWindows(10_000L)
        assertEquals(1, ten.size)
        assertEquals(0L, ten[0].startMs)
        assertEquals(10_000L, ten[0].endMs)

        assertTrue(planVoiceWindows(0L).isEmpty())
        assertTrue(planVoiceWindows(-5L).isEmpty())
    }

    @Test
    fun `windows never leave the clip`() {
        for (duration in listOf(12_000L, 29_999L, 30_000L, 45_000L, 7_200_000L)) {
            for (window in planVoiceWindows(duration)) {
                assertTrue(window.startMs >= 0)
                assertTrue(window.endMs <= duration)
                assertTrue(window.durationMs > 0)
            }
        }
    }

    @Test
    fun `shifted window stays inside duration`() {
        val window = VoiceWindow(80_000L, 86_000L)
        assertEquals(
            90_000L, shiftedVoiceWindow(window, 10_000L, 180_000L).startMs
        )
        assertEquals(
            0L, shiftedVoiceWindow(window, -200_000L, 180_000L).startMs
        )
        assertEquals(
            174_000L, shiftedVoiceWindow(window, 200_000L, 180_000L).startMs
        )
    }

    @Test
    fun `energy gate detects silence and clipping`() {
        val silent = windowEnergy(FloatArray(16_000) { 0.0001f })
        assertTrue(silent.isSilent)
        val speech = windowEnergy(
            FloatArray(16_000) { sin(it * 0.1).toFloat() * 0.3f }
        )
        assertTrue(!speech.isSilent)
        val clipped = windowEnergy(FloatArray(16_000) { 1f })
        assertTrue(clipped.isHeavilyClipped)
        assertEquals(0f, windowEnergy(FloatArray(0)).rms, 0.001f)
    }

    @Test
    fun `mix to mono averages channels`() {
        val stereo = floatArrayOf(1f, -1f, 0.5f, 0.5f, 0.2f, 0.4f)
        val mono = mixToMono(stereo, 2)
        assertEquals(3, mono.size)
        assertEquals(0f, mono[0], 0.001f)
        assertEquals(0.5f, mono[1], 0.001f)
        assertEquals(0.3f, mono[2], 0.001f)
        assertEquals(3, mixToMono(mono, 1).size)
    }

    @Test
    fun `resample 48k to 16k keeps length and tone`() {
        val seconds = 2
        val source = FloatArray(48_000 * seconds) {
            sin(2 * PI * 440.0 * it / 48_000).toFloat() * 0.5f
        }
        val resampled = resampleMono(source, 48_000)
        assertTrue(abs(resampled.size - 32_000) <= 2)
        // عدّ عبور الصفر يقارب 440Hz × 2ث × 2
        var crossings = 0
        for (i in 1 until resampled.size) {
            if ((resampled[i - 1] < 0) != (resampled[i] < 0)) crossings++
        }
        assertTrue(crossings in 1_700..1_820)
        // معدل مساوٍ نسخة، ومدخل فارغ فارغ
        assertEquals(4, resampleMono(FloatArray(4), 16_000).size)
        assertEquals(0, resampleMono(FloatArray(0), 48_000).size)
    }

    @Test
    fun `robust combine drops the guest outlier window`() {
        fun vec(vararg entries: Pair<Int, Float>): FloatArray {
            val vector = FloatArray(192)
            for ((index, value) in entries) vector[index] = value
            return l2Normalize(vector)
        }
        val host1 = vec(0 to 0.9f, 5 to 0.2f)
        val host2 = vec(0 to 0.88f, 6 to 0.25f)
        val guest = vec(1 to 0.95f, 7 to 0.1f)
        val combined = combineWindowEmbeddings(listOf(host1, guest, host2))
        assertNotNull(combined)
        val (embedding, quality) = combined!!
        // البصمة للمضيف لا للضيف، والجودة اتفاق المضيفين
        assertTrue(cosineSimilarity(embedding, host1) > 0.9f)
        assertTrue(cosineSimilarity(embedding, guest) < 0.2f)
        assertTrue(quality > 0.8f)
    }

    @Test
    fun `combine single and empty`() {
        val single = combineWindowEmbeddings(
            listOf(FloatArray(192) { if (it == 0) 2f else 0f })
        )
        assertNotNull(single)
        assertEquals(0.5f, single!!.second, 0.001f)
        assertEquals(1f, single.first[0], 0.001f)
        assertNull(combineWindowEmbeddings(emptyList()))
    }

    @Test
    fun `fp16 embedding storage roundtrip`() {
        val embedding = l2Normalize(
            FloatArray(192) { sin(it * 1.7).toFloat() }
        )
        val bytes = embeddingToFp16Bytes(embedding)
        assertEquals(384, bytes.size)
        val restored = fp16BytesToEmbedding(bytes)!!
        assertTrue(cosineSimilarity(embedding, restored) > 0.999f)
        assertNull(fp16BytesToEmbedding(ByteArray(0)))
        assertNull(fp16BytesToEmbedding(ByteArray(3)))
        // قيم حدّية
        assertEquals(0f, halfBitsToFloat(floatToHalfBits(0f)), 0.001f)
        assertEquals(1f, halfBitsToFloat(floatToHalfBits(1f)), 0.001f)
        assertEquals(-0.5f, halfBitsToFloat(floatToHalfBits(-0.5f)), 0.001f)
    }
}
