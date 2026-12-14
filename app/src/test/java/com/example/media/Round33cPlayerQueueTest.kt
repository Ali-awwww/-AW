package com.example.media

import androidx.media3.common.MimeTypes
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 33 (حزمة C) — بقايا مشغّل/طابور/ترجمة/
 * جلسة/مؤقّت نوم: بحث خارجي كان آخر باب للمشغّل
 * الخام (خطوتا 15+/5- وبلا مزامنة موضع/طابور)،
 * TTML كانت تُرفض رغم مفكّك Media3، ومؤقّت جديد
 * لحظة انتهاء سابقه كان يُدهس وضعه فيبقى شبحاً.
 * التوجيه يُختبَر على SessionPlayer بمعالجات
 * محقونة ومشغّل وكيل يسجّل ما وصله.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35])
class Round33cPlayerQueueTest {

    private val testScope =
        TestScope(StandardTestDispatcher())

    @After
    fun tearDown() {
        SleepTimerManager.detach()
        testScope.cancel()
    }

    // --- جلسة خارجية: البحث ---

    /** مشغّل وكيل يسجّل الطرق بوسائطها. */
    private fun recordingPlayer(
        calls: MutableList<String>
    ): Player = Proxy.newProxyInstance(
        Player::class.java.classLoader,
        arrayOf(Player::class.java)
    ) { _, method, args ->
        calls.add(
            method.name +
                (args?.joinToString(",", "(", ")") ?: "")
        )
        when (method.name) {
            "getPlaybackParameters" ->
                PlaybackParameters(1.0f)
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
    fun `external seek back forward route ten seconds`() {
        val calls = mutableListOf<String>()
        val seeks = mutableListOf<Long>()
        val sessionPlayer = SessionPlayer(
            recordingPlayer(calls),
            externalSeekBySeconds = { seeks.add(it) }
        )
        sessionPlayer.seekForward()
        sessionPlayer.seekBack()
        // ±10 التطبيق لا خطوتا الخام الافتراضيتان،
        // ولم يصل الخام بحث متجاوز.
        assertEquals(listOf(10L, -10L), seeks)
        assertTrue(calls.isEmpty())
        // الخطوة المعلنة للمتحكمات هي نفسها.
        assertEquals(
            10_000L, sessionPlayer.seekForwardIncrement
        )
        assertEquals(
            10_000L, sessionPlayer.seekBackIncrement
        )
    }

    @Test
    fun `external seek to position routes through app`() {
        val calls = mutableListOf<String>()
        val seeks = mutableListOf<Long>()
        val sessionPlayer = SessionPlayer(
            recordingPlayer(calls),
            externalSeekTo = { seeks.add(it) }
        )
        sessionPlayer.seekTo(90_000L)
        assertEquals(listOf(90_000L), seeks)
        assertTrue(calls.isEmpty())
    }

    @Test
    fun `external seek to index handled or delegated`() {
        val calls = mutableListOf<String>()
        val handled = SessionPlayer(
            recordingPlayer(calls),
            externalSeekToIndex = { _, _ -> true }
        )
        handled.seekTo(2, 5_000L)
        // عولج في التطبيق: لا قفز خام لعنصر غريب.
        assertTrue(calls.isEmpty())

        // طابور فارغ: يُفوَّض للخام كما كان حرفياً.
        val delegated = SessionPlayer(
            recordingPlayer(calls),
            externalSeekToIndex = { _, _ -> false }
        )
        delegated.seekTo(2, 5_000L)
        assertEquals(listOf("seekTo(2,5000)"), calls)
    }

    // --- درز نقي: مزامنة الموضع بالهوية ---

    @Test
    fun `synced position only for displayed item`() {
        assertEquals(
            90_000L,
            resolveSyncedPositionMs("a", "a", 90_000L)
        )
        // سالب يُقصّ لصفر.
        assertEquals(
            0L, resolveSyncedPositionMs("a", "a", -5L)
        )
        // عنصر غريب أو خط فارغ أو بلا جارٍ: لا دهس
        // لموضع استئناف المعروض.
        assertNull(resolveSyncedPositionMs("a", "b", 0L))
        assertNull(resolveSyncedPositionMs("a", null, 0L))
        assertNull(resolveSyncedPositionMs(null, "a", 0L))
    }

    // --- ترجمة TTML ---

    @Test
    fun `ttml sniffed by content not extension`() {
        val youtube = (
            "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
                "<tt xml:lang=\"ar\" " +
                "xmlns=\"http://www.w3.org/ns/ttml\" " +
                "xmlns:p=\"http://www.w3.org/ns/ttml#parameter\">" +
                "<body><div>" +
                "<p begin=\"00:00:01.000\" " +
                "end=\"00:00:02.000\">مرحباً</p>" +
                "</div></body></tt>"
            ).toByteArray(Charsets.UTF_8)
        assertEquals(
            ExternalSubtitleFormat.TTML,
            sniffExternalSubtitleFormat(youtube)
        )
        // DFXP القديم بفضاء ttaf1.
        val dfxp = (
            "<tt xmlns=\"http://www.w3.org/2006/10/ttaf1\">" +
                "<body><div><p begin=\"0s\">x</p>" +
                "</div></body></tt>"
            ).toByteArray(Charsets.UTF_8)
        assertEquals(
            ExternalSubtitleFormat.TTML,
            sniffExternalSubtitleFormat(dfxp)
        )
        // جذر ببادئة فضاء اسم.
        val prefixed = (
            "<tt:tt xmlns:tt=\"http://www.w3.org/ns/ttml\">" +
                "<tt:body><tt:div>" +
                "<tt:p begin=\"0s\">x</tt:p>" +
                "</tt:div></tt:body></tt:tt>"
            ).toByteArray(Charsets.UTF_8)
        assertEquals(
            ExternalSubtitleFormat.TTML,
            sniffExternalSubtitleFormat(prefixed)
        )
    }

    @Test
    fun `html teletype and generic xml are not ttml`() {
        // وسم <tt> في HTML بلا فضاء TTML: ليس ترجمة.
        val html = (
            "<html><body><tt>begin=now</tt></body></html>"
            ).toByteArray(Charsets.UTF_8)
        assertNull(sniffExternalSubtitleFormat(html))
        // فضاء TTML مذكور في نص بلا جذر/توقيت: لا يكفي.
        val mention = (
            "see http://www.w3.org/ns/ttml for details"
            ).toByteArray(Charsets.UTF_8)
        assertNull(sniffExternalSubtitleFormat(mention))
        // جذر وفضاء بلا أي توقيت: لا جمل تُعرض.
        val empty = (
            "<tt xmlns=\"http://www.w3.org/ns/ttml\">" +
                "<body><div/></body></tt>"
            ).toByteArray(Charsets.UTF_8)
        assertNull(sniffExternalSubtitleFormat(empty))
    }

    @Test
    fun `ttml name mime and stored file name`() {
        assertEquals(
            ExternalSubtitleFormat.TTML,
            externalSubtitleFormatOfName("lec.ttml")
        )
        assertEquals(
            ExternalSubtitleFormat.TTML,
            externalSubtitleFormatOfName("lec.dfxp?x=1")
        )
        assertEquals(
            MimeTypes.APPLICATION_TTML,
            externalSubtitleMimeType(
                ExternalSubtitleFormat.TTML
            )
        )
        assertEquals(
            MimeTypes.APPLICATION_SUBRIP,
            externalSubtitleMimeType(
                ExternalSubtitleFormat.SRT
            )
        )
        assertEquals(
            MimeTypes.APPLICATION_SUBRIP,
            externalSubtitleMimeType(null)
        )
        // الاسم المحفوظ قانوني ويدخل النسخ الاحتياطي
        // كبقية الصيغ، و.dfxp لا يُحفظ باسمه أصلاً.
        val stored = externalSubtitleFileName(
            "video1", ExternalSubtitleFormat.TTML
        )
        assertEquals("sub_video1.ttml", stored)
        assertTrue(isExternalSubtitleFileName(stored))
        assertFalse(
            isExternalSubtitleFileName("sub_video1.dfxp")
        )
    }

    // --- مؤقّت النوم: جيل الانتهاء ---

    @Test
    fun `timer started at expiry is not overwritten`() {
        var expireCount = 0
        var restarted = false
        SleepTimerManager.detach()
        SleepTimerManager.attach(
            scope = testScope,
            onExpire = {
                expireCount++
                // بدء جديد لحظة الانتهاء نفسه (نقرة
                // متزامنة مع كتلة انتهاء السابق).
                if (!restarted) {
                    restarted = true
                    SleepTimerManager.start(
                        5, fadeOut = false
                    )
                }
            },
            onFadeVolume = {},
            getCurrentVolume = { 1.0f },
            nowMs = { testScope.currentTime }
        )
        SleepTimerManager.start(1, fadeOut = false)
        // عند لحظة الانتهاء نفسها يبدأ الجديد،
        // فمتبقيه كامل لم تنقضِ منه ثانية بعد.
        testScope.advanceTimeBy(60_000)
        testScope.runCurrent()
        assertEquals(1, expireCount)
        // الجديد حيّ بوضعه ومتبقيه لا شبح بلا وضع.
        assertEquals(
            SleepTimerMode.DURATION,
            SleepTimerManager.mode.value
        )
        assertEquals(
            5 * 60,
            SleepTimerManager.remainingSeconds.value
        )
        // وينتهي في موعده هو فيوقف كما وُعد.
        testScope.advanceTimeBy(301_000)
        testScope.runCurrent()
        assertEquals(2, expireCount)
        assertEquals(
            SleepTimerMode.OFF,
            SleepTimerManager.mode.value
        )
    }

    @Test
    fun `cancel at expiry leaves no ghost timer`() {
        var expireCount = 0
        SleepTimerManager.detach()
        SleepTimerManager.attach(
            scope = testScope,
            onExpire = {
                expireCount++
                SleepTimerManager.start(5, fadeOut = false)
                SleepTimerManager.cancel()
            },
            onFadeVolume = {},
            getCurrentVolume = { 1.0f },
            nowMs = { testScope.currentTime }
        )
        SleepTimerManager.start(1, fadeOut = false)
        testScope.advanceTimeBy(61_000)
        testScope.runCurrent()
        assertEquals(1, expireCount)
        assertEquals(
            SleepTimerMode.OFF,
            SleepTimerManager.mode.value
        )
        assertEquals(
            0, SleepTimerManager.remainingSeconds.value
        )
        // لا عدّاد شبح ينتهي لاحقاً.
        testScope.advanceTimeBy(301_000)
        testScope.runCurrent()
        assertEquals(1, expireCount)
    }
}
