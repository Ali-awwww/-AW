package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * اختبارات حارس الاستئناف عند نهاية المقطع (البند 154).
 * اختبار JVM عادٍ: `resolveResumePosition` درز نقي بلا Android.
 */
class ResumePositionTest {

    @Test
    fun `position equal to duration restarts from zero`() {
        assertEquals(0L, resolveResumePosition(180_000L, 180_000L))
    }

    @Test
    fun `position one second before duration restarts from zero`() {
        assertEquals(0L, resolveResumePosition(179_000L, 180_000L))
    }

    @Test
    fun `position just outside the last two seconds is unchanged`() {
        assertEquals(177_999L, resolveResumePosition(177_999L, 180_000L))
    }

    @Test
    fun `mid-duration position is unchanged`() {
        assertEquals(90_000L, resolveResumePosition(90_000L, 180_000L))
    }

    @Test
    fun `zero position stays zero`() {
        assertEquals(0L, resolveResumePosition(0L, 180_000L))
    }

    @Test
    fun `unknown duration leaves the position unchanged`() {
        assertEquals(150_000L, resolveResumePosition(150_000L, 0L))
    }

    @Test
    fun `negative position clamps to zero`() {
        assertEquals(0L, resolveResumePosition(-500L, 180_000L))
    }
}
