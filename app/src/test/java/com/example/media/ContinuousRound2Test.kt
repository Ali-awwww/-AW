package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** الجولة المستمرة 2: تعدد الاتصالات والاستئناف الجزئي. */
class ContinuousRound2Test {

    @Test
    fun `chunks cover file exactly without gaps`() {
        val total = 100L * 1024 * 1024 + 7
        val chunks = planDownloadChunks(total, connections = 4)
        assertEquals(4, chunks.size)
        assertEquals(0L, chunks.first().start)
        assertEquals(total - 1, chunks.last().endInclusive)
        for (i in 1 until chunks.size) {
            assertEquals(chunks[i - 1].endInclusive + 1, chunks[i].start)
        }
        assertEquals(total, chunks.sumOf { it.length })
    }

    @Test
    fun `small or unknown file stays single chunk`() {
        assertEquals(1, planDownloadChunks(1024).size)
        assertEquals(1, planDownloadChunks(-1).size)
        assertEquals(1, planDownloadChunks(50L * 1024 * 1024, connections = 1).size)
    }

    @Test
    fun `segmented state round trips and rejects garbage`() {
        val state = SegmentedState(1000L, listOf(10L, 20L, 0L))
        assertEquals(state, SegmentedState.decode(state.encode()))
        assertNull(SegmentedState.decode(null))
        assertNull(SegmentedState.decode(""))
        assertNull(SegmentedState.decode("v2|1000|1,2"))
        assertNull(SegmentedState.decode("v1|-5|1,2"))
        assertNull(SegmentedState.decode("v1|1000|1,x"))
        assertNull(SegmentedState.decode("v1|1000|-1,2"))
    }

    @Test
    fun `resume only when total and chunk plan match`() {
        val total = 40L * 1024 * 1024
        val chunks = planDownloadChunks(total, connections = 4)
        val saved = SegmentedState(total, listOf(chunks[0].length, 100L, 0L, 0L))
        assertEquals(saved, resumableSegmentedState(saved, total, chunks))
        assertNull(resumableSegmentedState(saved, total + 1, chunks))
        assertNull(resumableSegmentedState(null, total, chunks))
        val over = SegmentedState(total, listOf(chunks[0].length + 1, 0L, 0L, 0L))
        assertNull(resumableSegmentedState(over, total, chunks))
        val wrongCount = SegmentedState(total, listOf(1L, 2L))
        assertNull(resumableSegmentedState(wrongCount, total, chunks))
    }

    @Test
    fun `hls resume requires same playlist size and part bytes`() {
        val saved = HlsResumeState(segmentCount = 50, completedSegments = 20, partBytes = 123456L)
        assertEquals(saved, HlsResumeState.decode(saved.encode()))
        assertEquals(20, hlsResumeFromSegment(saved, 50, 123456L))
        assertEquals(0, hlsResumeFromSegment(saved, 51, 123456L))
        assertEquals(0, hlsResumeFromSegment(saved, 50, 999L))
        assertEquals(0, hlsResumeFromSegment(null, 50, 0L))
        assertNull(HlsResumeState.decode("hls1|50|60|10"))
        assertNull(HlsResumeState.decode("junk"))
    }
}
