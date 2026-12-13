package com.example.media

import com.example.ui.screens.audioSliderSeekTargetMs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** عيب كونان: سلايدر الصوت عند durationMs=0 كان يبحث إلى 0. */
class AudioSliderSeekTest {

    @Test
    fun `zero duration never seeks`() {
        assertNull(audioSliderSeekTargetMs(0.5f, 0L))
        assertNull(audioSliderSeekTargetMs(0f, 0L))
        assertNull(audioSliderSeekTargetMs(1f, 0L))
    }

    @Test
    fun `negative duration never seeks`() {
        assertNull(audioSliderSeekTargetMs(0.5f, -1L))
    }

    @Test
    fun `positive duration seeks proportionally`() {
        assertEquals(0L, audioSliderSeekTargetMs(0f, 60_000L))
        assertEquals(30_000L, audioSliderSeekTargetMs(0.5f, 60_000L))
        assertEquals(60_000L, audioSliderSeekTargetMs(1f, 60_000L))
    }

    @Test
    fun `drag value is clamped`() {
        assertEquals(60_000L, audioSliderSeekTargetMs(1.5f, 60_000L))
        assertEquals(0L, audioSliderSeekTargetMs(-0.5f, 60_000L))
    }
}
