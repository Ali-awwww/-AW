package com.example.media

import androidx.media3.common.C
import com.example.ui.screens.audioSliderSeekTargetMs
import com.example.ui.screens.shouldAutoHideVideoControls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 30 (حزمة C) — مشغّل/طابور/ترجمة/إيماءات:
 * تخطٍّ يدوي مع تكرار الواحد، فشل مقطع مسلَّح له
 * مؤقّت نهاية مقطع، خيار مسار قديم، قيم فاسدة
 * (NaN) في حجم الترجمة والصوت ومنزلق البحث،
 * وإخفاء عناصر تحكم الفيديو أثناء التفاعل.
 */
class Round30cPlayerQueueTest {

    // --- تكرار المقطع الواحد والتخطي اليدوي ---

    @Test
    fun `repeat one manual skip does not use player item skip`() {
        // قفز المشغّل الداخلي مع تكرار الواحد يعيد
        // الجاري نفسه — التخطي اليدوي صريح المؤشر.
        assertFalse(
            manualSkipUsesPlayerItemSkip(
                RepeatState.ONE, playerHasItem = true
            )
        )
        assertTrue(
            manualSkipUsesPlayerItemSkip(
                RepeatState.OFF, playerHasItem = true
            )
        )
        assertTrue(
            manualSkipUsesPlayerItemSkip(
                RepeatState.ALL, playerHasItem = true
            )
        )
        assertFalse(
            manualSkipUsesPlayerItemSkip(
                RepeatState.OFF, playerHasItem = false
            )
        )
    }

    @Test
    fun `repeat one explicit skip target wraps both ways`() {
        assertEquals(
            2, manualSkipTargetIndex(1, 3, forward = true)
        )
        assertEquals(
            0, manualSkipTargetIndex(2, 3, forward = true)
        )
        assertEquals(
            2, manualSkipTargetIndex(0, 3, forward = false)
        )
        // مقطع وحيد: التالي يعيده من بدايته.
        assertEquals(
            0, manualSkipTargetIndex(0, 1, forward = true)
        )
    }

    // --- مؤقّت نهاية المقطع وفشل التشغيل ---

    @Test
    fun `error on end of track armed item does not skip`() {
        val plan = resolvePlaybackErrorSkip(
            queueIds = listOf("a", "b", "c"),
            playerIds = listOf("a", "b", "c"),
            playerIndex = 0,
            queueIndex = 0,
            repeat = RepeatState.ALL,
            endOfTrackArmedForFailed = true
        )
        assertEquals(0, plan.failedQueueIndex)
        assertNull(plan.playerTargetIndex)
    }

    @Test
    fun `error without sleep arming still skips to next`() {
        val plan = resolvePlaybackErrorSkip(
            queueIds = listOf("a", "b", "c"),
            playerIds = listOf("a", "b", "c"),
            playerIndex = 0,
            queueIndex = 0,
            repeat = RepeatState.OFF,
            endOfTrackArmedForFailed = false
        )
        assertEquals(1, plan.playerTargetIndex)
    }

    // --- خيار مسار قديم ---

    @Test
    fun `track option valid only for matching group and index`() {
        val option = TrackOption(
            groupIndex = 0, trackIndex = 1,
            label = "عربي", language = "ar",
            isSelected = false
        )
        assertTrue(
            isTrackOptionValid(
                option, C.TRACK_TYPE_TEXT, 2,
                C.TRACK_TYPE_TEXT
            )
        )
        // مجموعة صارت صوتاً بعد تقدّم الطابور.
        assertFalse(
            isTrackOptionValid(
                option, C.TRACK_TYPE_AUDIO, 2,
                C.TRACK_TYPE_TEXT
            )
        )
        // مؤشر خارج حدود المجموعة الحالية.
        assertFalse(
            isTrackOptionValid(
                option, C.TRACK_TYPE_TEXT, 1,
                C.TRACK_TYPE_TEXT
            )
        )
        assertFalse(
            isTrackOptionValid(
                option.copy(trackIndex = -1),
                C.TRACK_TYPE_TEXT, 2, C.TRACK_TYPE_TEXT
            )
        )
    }

    // --- قيم فاسدة ---

    @Test
    fun `subtitle text size nan falls back to default`() {
        assertEquals(
            1.0f, resolveSubtitleTextSizeScale(Float.NaN)
        )
        assertEquals(
            SUBTITLE_DEFAULT_TEXT_SIZE_FRACTION,
            subtitleFractionalTextSize(Float.NaN)
        )
        assertEquals(
            2.0f,
            resolveSubtitleTextSizeScale(
                Float.POSITIVE_INFINITY
            )
        )
        assertEquals(
            1.25f, resolveSubtitleTextSizeScale(1.25f)
        )
    }

    @Test
    fun `player volume nan is ignored not applied`() {
        assertNull(resolvePlayerVolume(Float.NaN))
        assertNull(
            resolvePlayerVolume(Float.POSITIVE_INFINITY)
        )
        assertEquals(0.5f, resolvePlayerVolume(0.5f))
        assertEquals(1.0f, resolvePlayerVolume(1.5f))
        assertEquals(0.0f, resolvePlayerVolume(-0.5f))
    }

    @Test
    fun `slider seek nan does not seek to start`() {
        assertNull(
            audioSliderSeekTargetMs(Float.NaN, 60_000L)
        )
        assertEquals(
            30_000L,
            audioSliderSeekTargetMs(0.5f, 60_000L)
        )
        assertNull(audioSliderSeekTargetMs(0.5f, 0L))
    }

    // --- إخفاء عناصر تحكم الفيديو ---

    @Test
    fun `video controls stay while interacting`() {
        assertTrue(
            shouldAutoHideVideoControls(
                showControls = true,
                isPlaying = true,
                interactionActive = false
            )
        )
        assertFalse(
            shouldAutoHideVideoControls(
                showControls = true,
                isPlaying = true,
                interactionActive = true
            )
        )
        assertFalse(
            shouldAutoHideVideoControls(
                showControls = true,
                isPlaying = false,
                interactionActive = false
            )
        )
        assertFalse(
            shouldAutoHideVideoControls(
                showControls = false,
                isPlaying = true,
                interactionActive = false
            )
        )
    }
}
