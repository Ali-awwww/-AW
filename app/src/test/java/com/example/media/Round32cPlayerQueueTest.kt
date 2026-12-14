package com.example.media

import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import java.lang.reflect.Proxy
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 32 (حزمة C) — بقايا مشغّل/طابور/جلسة/
 * مؤقّت نوم: سرعة خارجية وحيدة كانت تتجاوز حالة
 * التطبيق، تعديل طابور خارجي كان يفصل المشغّل
 * عن المعروض، قفز داخلي على خامل كان زراً ميتاً،
 * وفك ربط مؤقّت النوم وسط تلاشي كان يترك الصوت
 * منخفضاً. التوجيه يُختبَر على SessionPlayer
 * بمعالجات محقونة ومشغّل وكيل يسجّل ما وصله.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35])
class Round32cPlayerQueueTest {

    private val testScope =
        TestScope(StandardTestDispatcher())

    @After
    fun tearDown() {
        SleepTimerManager.detach()
        testScope.cancel()
    }

    // --- درز نقي: تجهيز الخامل قبل قفز/تشغيل ---

    @Test
    fun `only idle needs prepare before play`() {
        assertTrue(
            needsPrepareBeforePlay(Player.STATE_IDLE)
        )
        // المنتهي يكفيه القفز، والجاهز/المخزِّن
        // لا يُعاد تجهيزهما بلا سبب.
        assertFalse(
            needsPrepareBeforePlay(Player.STATE_ENDED)
        )
        assertFalse(
            needsPrepareBeforePlay(Player.STATE_READY)
        )
        assertFalse(
            needsPrepareBeforePlay(Player.STATE_BUFFERING)
        )
    }

    @Test
    fun `stale track option of another language rejected`() {
        val tapped = TrackOption(
            groupIndex = 1, trackIndex = 0,
            label = "English", language = "en",
            isSelected = false
        )
        // الموضع نفسه صار لمسار آخر بعد تقدّم
        // الطابور: لا يُطبَّق غير المنقور.
        assertFalse(
            isTrackOptionCurrent(
                tapped,
                tapped.copy(
                    label = "العربية", language = "ar"
                )
            )
        )
        assertFalse(isTrackOptionCurrent(tapped, null))
        assertFalse(
            isTrackOptionCurrent(
                tapped, tapped.copy(trackIndex = 1)
            )
        )
        // المطابق يمرّ ولو تغيّرت علامة اختياره.
        assertTrue(
            isTrackOptionCurrent(
                tapped, tapped.copy(isSelected = true)
            )
        )
    }

    // --- جلسة خارجية ---

    /** مشغّل وكيل يسجّل الطرق ويعيد حدّة صوت جارية. */
    private fun recordingPlayer(
        calls: MutableList<String>
    ): Player = Proxy.newProxyInstance(
        Player::class.java.classLoader,
        arrayOf(Player::class.java)
    ) { _, method, _ ->
        calls.add(method.name)
        when (method.name) {
            "getPlaybackParameters" ->
                PlaybackParameters(1.0f, 1.1f)
            "getAvailableCommands" ->
                Player.Commands.Builder()
                    .addAllCommands()
                    .build()
            else -> when (method.returnType) {
                java.lang.Boolean.TYPE -> false
                Integer.TYPE -> 0
                java.lang.Long.TYPE -> 0L
                java.lang.Float.TYPE -> 0f
                else -> null
            }
        }
    } as Player

    @Test
    fun `external speed alone routes through app state`() {
        val calls = mutableListOf<String>()
        val speeds = mutableListOf<Pair<Float, Float>>()
        val sessionPlayer = SessionPlayer(
            recordingPlayer(calls),
            externalPlaybackParameters = { speed, pitch ->
                speeds.add(speed to pitch)
            }
        )
        sessionPlayer.setPlaybackSpeed(1.75f)
        // السرعة للمعالج وحدة الصوت الجارية محفوظة،
        // ولم يصل الخام أي ضبط سرعة متجاوز.
        assertEquals(listOf(1.75f to 1.1f), speeds)
        assertFalse(calls.contains("setPlaybackSpeed"))
        assertFalse(
            calls.contains("setPlaybackParameters")
        )
    }

    @Test
    fun `external queue mutation never reaches raw player`() {
        val calls = mutableListOf<String>()
        val sessionPlayer =
            SessionPlayer(recordingPlayer(calls))
        val item = MediaItem.fromUri("file:///x.mp3")
        sessionPlayer.setMediaItem(item)
        sessionPlayer.setMediaItem(item, 0L)
        sessionPlayer.setMediaItem(item, true)
        sessionPlayer.setMediaItems(mutableListOf(item))
        sessionPlayer.setMediaItems(
            mutableListOf(item), 0, 0L
        )
        sessionPlayer.setMediaItems(
            mutableListOf(item), true
        )
        sessionPlayer.addMediaItem(item)
        sessionPlayer.addMediaItem(0, item)
        sessionPlayer.addMediaItems(mutableListOf(item))
        sessionPlayer.addMediaItems(
            0, mutableListOf(item)
        )
        sessionPlayer.removeMediaItem(0)
        sessionPlayer.removeMediaItems(0, 1)
        sessionPlayer.clearMediaItems()
        sessionPlayer.moveMediaItem(0, 1)
        sessionPlayer.moveMediaItems(0, 1, 1)
        sessionPlayer.replaceMediaItem(0, item)
        sessionPlayer.replaceMediaItems(
            0, 1, mutableListOf(item)
        )
        assertTrue(calls.isEmpty())
    }

    @Test
    fun `session player does not advertise queue mutation`() {
        val calls = mutableListOf<String>()
        val sessionPlayer =
            SessionPlayer(recordingPlayer(calls))
        val commands = sessionPlayer.availableCommands
        assertFalse(
            commands.contains(
                Player.COMMAND_SET_MEDIA_ITEM
            )
        )
        assertFalse(
            commands.contains(
                Player.COMMAND_CHANGE_MEDIA_ITEMS
            )
        )
        // التشغيل/القفز يبقيان معلنين كما كانا.
        assertTrue(
            commands.contains(
                Player.COMMAND_PLAY_PAUSE
            )
        )
        assertTrue(
            commands.contains(
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM
            )
        )
    }

    // --- مؤقّت النوم: فك الربط وسط تلاشي ---

    @Test
    fun `detach during fade restores saved volume`() {
        val volumes = mutableListOf<Float>()
        SleepTimerManager.detach()
        SleepTimerManager.attach(
            scope = testScope,
            onExpire = {},
            onFadeVolume = { volumes.add(it) },
            getCurrentVolume = { 0.5f },
            nowMs = { testScope.currentTime }
        )
        SleepTimerManager.start(1, fadeOut = true)
        // داخل نافذة التلاشي: الصوت خُفض فعلاً.
        testScope.advanceTimeBy(50_000)
        testScope.runCurrent()
        assertTrue(volumes.isNotEmpty())
        assertTrue(volumes.last() < 0.5f)
        // موت الخدمة وسط التلاشي يعيد مستوى ما قبل
        // التلاشي لا يتركه منخفضاً للتشغيل التالي.
        SleepTimerManager.detach()
        assertEquals(0.5f, volumes.last())
        assertEquals(
            SleepTimerMode.OFF,
            SleepTimerManager.mode.value
        )
    }

    @Test
    fun `detach without fade does not touch volume`() {
        val volumes = mutableListOf<Float>()
        SleepTimerManager.detach()
        SleepTimerManager.attach(
            scope = testScope,
            onExpire = {},
            onFadeVolume = { volumes.add(it) },
            getCurrentVolume = { 0.5f },
            nowMs = { testScope.currentTime }
        )
        SleepTimerManager.start(5, fadeOut = true)
        testScope.advanceTimeBy(10_000)
        testScope.runCurrent()
        SleepTimerManager.detach()
        // بلا تلاشي لم يُمسّ الصوت فلا قفزة استعادة.
        assertTrue(volumes.isEmpty())
    }
}
