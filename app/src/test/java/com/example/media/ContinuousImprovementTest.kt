package com.example.media

import org.junit.Assert.assertTrue
import org.junit.Test

/** التحسين المستمر 2026-12-12: حجم تقديري بجانب كل جودة. */
class ContinuousImprovementTest {

    @Test
    fun estimatedSizeGrowsWithQuality() {
        val audio = estimatedBytesPerMinute(FacebookVideoQuality.AUDIO_ONLY)
        val p360 = estimatedBytesPerMinute(FacebookVideoQuality.P360)
        val p480 = estimatedBytesPerMinute(FacebookVideoQuality.P480)
        val p720 = estimatedBytesPerMinute(FacebookVideoQuality.P720)
        val p1080 = estimatedBytesPerMinute(FacebookVideoQuality.P1080)
        assertTrue(audio in 1 until p360)
        assertTrue(p360 < p480)
        assertTrue(p480 < p720)
        assertTrue(p720 < p1080)
    }

    @Test
    fun everyQualityHasPositiveEstimate() {
        FacebookVideoQuality.values().forEach { quality ->
            assertTrue(quality.name, estimatedBytesPerMinute(quality) > 0)
        }
    }
}
