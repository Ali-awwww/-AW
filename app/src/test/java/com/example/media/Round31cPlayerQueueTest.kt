package com.example.media

import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 31 (حزمة C) — أوامر المتحكم الخارجي
 * (إشعار/بلوتوث عبر MediaSession): التالي/السابق
 * مع تكرار الواحد يوجَّه لقفز التطبيق الصريح بدل
 * إعادة الجاري (حدّ الجولة 30)، والتشغيل بعد
 * الانتهاء/الخمول، وضبط التكرار/الخلط/السرعة
 * لا يتجاوز حالة التطبيق. التوجيه/التفويض
 * يُختبَر على SessionPlayer بمعالجات محقونة
 * ومشغّل وكيل يسجّل ما وصله.
 */
class Round31cPlayerQueueTest {

    // --- درزات نقية ---

    @Test
    fun `external skip uses manager in every repeat mode with queue`() {
        // إصلاح أزرار التقليب 2026-12-15: الزرّان
        // معلنان دائماً في الإشعار، فيعملان كأزرار
        // التطبيق (التفاف عند الطرفين) في كل وضع
        // تكرار، لا مع تكرار الواحد وحده كما كان.
        assertTrue(
            externalSkipUsesManager(RepeatState.ONE, 3)
        )
        assertTrue(
            externalSkipUsesManager(RepeatState.ONE, 1)
        )
        assertTrue(
            externalSkipUsesManager(RepeatState.OFF, 3)
        )
        assertTrue(
            externalSkipUsesManager(RepeatState.ALL, 3)
        )
        // طابور فارغ: تفويض للمشغّل فلا زر ميت.
        assertFalse(
            externalSkipUsesManager(RepeatState.ONE, 0)
        )
        assertFalse(
            externalSkipUsesManager(RepeatState.OFF, 0)
        )
    }

    @Test
    fun `player repeat mode maps to repeat state`() {
        assertEquals(
            RepeatState.OFF,
            repeatStateFromPlayerRepeatMode(
                Player.REPEAT_MODE_OFF
            )
        )
        assertEquals(
            RepeatState.ONE,
            repeatStateFromPlayerRepeatMode(
                Player.REPEAT_MODE_ONE
            )
        )
        assertEquals(
            RepeatState.ALL,
            repeatStateFromPlayerRepeatMode(
                Player.REPEAT_MODE_ALL
            )
        )
        assertNull(repeatStateFromPlayerRepeatMode(99))
        assertNull(repeatStateFromPlayerRepeatMode(-1))
    }

    @Test
    fun `external play restarts ended and prepares idle`() {
        assertEquals(
            ExternalPlayAction.RESTART_ENDED,
            resolveExternalPlayAction(
                Player.STATE_ENDED, hasQueue = true
            )
        )
        assertEquals(
            ExternalPlayAction.RESTART_ENDED,
            resolveExternalPlayAction(
                Player.STATE_ENDED, hasQueue = false
            )
        )
        assertEquals(
            ExternalPlayAction.PREPARE_AND_PLAY,
            resolveExternalPlayAction(
                Player.STATE_IDLE, hasQueue = true
            )
        )
        assertEquals(
            ExternalPlayAction.PLAY,
            resolveExternalPlayAction(
                Player.STATE_IDLE, hasQueue = false
            )
        )
        assertEquals(
            ExternalPlayAction.PLAY,
            resolveExternalPlayAction(
                Player.STATE_READY, hasQueue = true
            )
        )
        assertEquals(
            ExternalPlayAction.PLAY,
            resolveExternalPlayAction(
                Player.STATE_BUFFERING, hasQueue = true
            )
        )
    }

    @Test
    fun `external pitch corrupt falls back to one`() {
        assertEquals(1.0f, resolveExternalPitch(Float.NaN))
        assertEquals(
            1.0f,
            resolveExternalPitch(Float.POSITIVE_INFINITY)
        )
        assertEquals(1.0f, resolveExternalPitch(0f))
        assertEquals(1.0f, resolveExternalPitch(-1.5f))
        assertEquals(1.25f, resolveExternalPitch(1.25f))
    }

    // --- توجيه SessionPlayer وتفويضه ---

    /** مشغّل وكيل يسجّل أسماء الطرق التي وصلته. */
    private fun recordingPlayer(
        calls: MutableList<String>
    ): Player = Proxy.newProxyInstance(
        Player::class.java.classLoader,
        arrayOf(Player::class.java)
    ) { _, method, _ ->
        calls.add(method.name)
        when (method.returnType) {
            java.lang.Boolean.TYPE -> false
            Integer.TYPE -> 0
            java.lang.Long.TYPE -> 0L
            java.lang.Float.TYPE -> 0f
            else -> null
        }
    } as Player

    @Test
    fun `session player routes skip to manager when handled`() {
        val calls = mutableListOf<String>()
        val directions = mutableListOf<Boolean>()
        val sessionPlayer = SessionPlayer(
            recordingPlayer(calls),
            externalSkip = { forward ->
                directions.add(forward)
                true
            }
        )
        sessionPlayer.seekToNextMediaItem()
        sessionPlayer.seekToPreviousMediaItem()
        sessionPlayer.seekToNext()
        sessionPlayer.seekToPrevious()
        assertEquals(
            listOf(true, false, true, false), directions
        )
        // لم يصل المشغّل الخام أي قفز يعيد الجاري.
        assertTrue(calls.isEmpty())
    }

    @Test
    fun `session player delegates skip when not handled`() {
        val calls = mutableListOf<String>()
        val sessionPlayer = SessionPlayer(
            recordingPlayer(calls),
            externalSkip = { false }
        )
        sessionPlayer.seekToNextMediaItem()
        sessionPlayer.seekToPreviousMediaItem()
        sessionPlayer.seekToNext()
        sessionPlayer.seekToPrevious()
        assertEquals(
            listOf(
                "seekToNextMediaItem",
                "seekToPreviousMediaItem",
                "seekToNext",
                "seekToPrevious"
            ),
            calls
        )
    }

    @Test
    fun `session player routes play and play when ready`() {
        val calls = mutableListOf<String>()
        var handled = true
        val sessionPlayer = SessionPlayer(
            recordingPlayer(calls),
            externalPlay = { handled }
        )
        sessionPlayer.play()
        sessionPlayer.setPlayWhenReady(true)
        assertTrue(calls.isEmpty())
        // إيقاف خارجي يُفوَّض دائماً.
        sessionPlayer.setPlayWhenReady(false)
        assertEquals(listOf("setPlayWhenReady"), calls)
        // بلا معالجة (لا مشغّل) يُفوَّض التشغيل.
        handled = false
        sessionPlayer.play()
        assertEquals(
            listOf("setPlayWhenReady", "play"), calls
        )
    }

    @Test
    fun `session player syncs repeat shuffle and speed`() {
        val calls = mutableListOf<String>()
        val repeatModes = mutableListOf<Int>()
        val shuffles = mutableListOf<Boolean>()
        val speeds = mutableListOf<Pair<Float, Float>>()
        val sessionPlayer = SessionPlayer(
            recordingPlayer(calls),
            externalSetRepeatMode = { mode ->
                repeatModes.add(mode)
                mode in 0..2
            },
            externalSetShuffle = { shuffles.add(it) },
            shuffleEnabled = { true },
            externalPlaybackParameters = { speed, pitch ->
                speeds.add(speed to pitch)
            }
        )
        sessionPlayer.setRepeatMode(Player.REPEAT_MODE_ONE)
        sessionPlayer.setShuffleModeEnabled(true)
        // الحالة المعلنة من التطبيق لا من علم الخام.
        assertTrue(sessionPlayer.shuffleModeEnabled)
        sessionPlayer.setPlaybackParameters(
            PlaybackParameters(1.5f, 1.1f)
        )
        assertEquals(
            listOf(Player.REPEAT_MODE_ONE), repeatModes
        )
        assertEquals(listOf(true), shuffles)
        assertEquals(listOf(1.5f to 1.1f), speeds)
        assertTrue(calls.isEmpty())
        // وضع تكرار غريب يُفوَّض للخام كما كان.
        sessionPlayer.setRepeatMode(99)
        assertEquals(listOf("setRepeatMode"), calls)
    }
}
