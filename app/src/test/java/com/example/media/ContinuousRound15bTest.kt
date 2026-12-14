package com.example.media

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
 * الجولة 15 (حزمة B) — تدقيق P2 بنود 24-27 و40-42 و47:
 * خلط بلا إعادة بناء عبثية، إيقاف خلط بعد إضافة/حذف،
 * نسخة مكررة من ظهورها، سرعة/تكرار/خلط محفوظة، A-B
 * بلا بداية صامتة من 0 وفحص أدق، بحث قبل الجاهزية،
 * خطأ آخر مقطع مع تكرار الكل، مؤقّت نوم بساعة حائط.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ContinuousRound15bTest {

    private fun item(id: String, favorite: Boolean = false) =
        MediaItemData(
            id = id,
            title = "مقطع $id",
            artistOrDesc = "فنان",
            mediaUri = "content://media/$id",
            artworkUri = "",
            durationMs = 600_000,
            isFavorite = favorite
        )

    // ---- بند 24: تبديل خلط بلا تغيّر لا يعيد البناء ----

    @Test
    fun `shuffle toggle with unchanged order needs no resync`() {
        assertFalse(
            shuffleToggleNeedsResync(listOf("a"), listOf("a"))
        )
        assertFalse(
            shuffleToggleNeedsResync(
                listOf("a", "b"), listOf("a", "b")
            )
        )
        // الجاري آخر الطابور: الخلط يعيد الطابور نفسه.
        val q = listOf(item("a"), item("b"), item("c"))
        assertEquals(q, shuffledQueue(q, currentIndex = 2))
        assertFalse(
            shuffleToggleNeedsResync(
                q.map { it.id },
                shuffledQueue(q, 2).map { it.id }
            )
        )
    }

    @Test
    fun `shuffle toggle with changed order resyncs`() {
        assertTrue(
            shuffleToggleNeedsResync(
                listOf("a", "b", "c"), listOf("a", "c", "b")
            )
        )
        assertTrue(
            shuffleToggleNeedsResync(
                listOf("a", "b"), listOf("b", "a")
            )
        )
    }

    // ---- بند 25: إيقاف الخلط بعد إضافة/حذف ----

    @Test
    fun `unshuffle after add restores original and keeps added`() {
        val original = listOf(item("a"), item("b"), item("c"))
        // مخلوط + مضاف x أثناء الخلط.
        val current = listOf(item("c"), item("x"), item("a"), item("b"))
        val restored = restoreOriginalOrder(original, current) { it.id }
        assertEquals(listOf("a", "b", "c", "x"), restored.map { it.id })
    }

    @Test
    fun `unshuffle after remove restores remaining original order`() {
        val original = listOf(item("a"), item("b"), item("c"), item("d"))
        // b حُذف أثناء الخلط.
        val current = listOf(item("d"), item("a"), item("c"))
        val restored = restoreOriginalOrder(original, current) { it.id }
        assertEquals(listOf("a", "c", "d"), restored.map { it.id })
    }

    @Test
    fun `unshuffle matches duplicates by count not by set`() {
        val original = listOf(item("a"), item("b"), item("a"))
        // نسخة a واحدة حُذفت وأُضيفت نسخة b ثانية.
        val current = listOf(item("b"), item("a"), item("b"))
        val restored = restoreOriginalOrder(original, current) { it.id }
        assertEquals(listOf("a", "b", "b"), restored.map { it.id })
    }

    @Test
    fun `unshuffle keeps current item data not stale original`() {
        val original = listOf(item("a"), item("b"))
        val current = listOf(item("b"), item("a", favorite = true))
        val restored = restoreOriginalOrder(original, current) { it.id }
        assertEquals(listOf("a", "b"), restored.map { it.id })
        assertTrue(restored[0].isFavorite)
    }

    @Test
    fun `occurrence helpers locate the playing duplicate`() {
        val ids = listOf("a", "b", "a", "c", "a")
        assertEquals(0, occurrenceOrdinalAt(ids, 0))
        assertEquals(1, occurrenceOrdinalAt(ids, 2))
        assertEquals(2, occurrenceOrdinalAt(ids, 4))
        assertEquals(2, indexOfOccurrence(ids, "a", 1))
        assertEquals(4, indexOfOccurrence(ids, "a", 2))
        assertEquals(-1, indexOfOccurrence(ids, "a", 3))
        assertEquals(-1, indexOfOccurrence(ids, "z", 0))
    }

    // ---- بند 26: نسخة مكررة من ظهورها الصحيح ----

    @Test
    fun `play index honors explicit duplicate position`() {
        val dup = item("a")
        val queue = listOf(dup, item("b"), dup, item("c"), dup)
        assertEquals(4, resolvePlayIndex(queue, dup, startIndex = 4))
        assertEquals(2, resolvePlayIndex(queue, dup, startIndex = 2))
        assertEquals(0, resolvePlayIndex(queue, dup, startIndex = 0))
    }

    @Test
    fun `play index falls back safely without explicit position`() {
        val queue = listOf(item("a"), item("b"), item("a", favorite = true))
        // تطابق كامل يميّز النسخة الثانية ببياناتها.
        assertEquals(
            2,
            resolvePlayIndex(queue, item("a", favorite = true), null)
        )
        // موضع صريح لا يطابق المعرّف يُتجاهل لا يُطاع أعمى.
        assertEquals(1, resolvePlayIndex(queue, item("b"), startIndex = 0))
        assertEquals(1, resolvePlayIndex(queue, item("b"), startIndex = 99))
        // غائب كلياً: 0 لا مؤشر سالب يكسر المشغّل.
        assertEquals(0, resolvePlayIndex(queue, item("z"), null))
    }

    // ---- بند 27: سرعة/تكرار/خلط محفوظة و0.5 ----

    @Test
    fun `audio speed options include half speed`() {
        assertTrue(0.5f in PLAYBACK_SPEED_OPTIONS)
        // الجولة 26: المدى 0.25x–3.0x.
        assertEquals(0.25f, PLAYBACK_SPEED_OPTIONS.first())
        assertEquals(3.0f, PLAYBACK_SPEED_OPTIONS.last())
    }

    @Test
    fun `persisted playback settings restore valid values`() {
        val restored = resolvePersistedPlaybackSettings(
            speed = 1.5f, repeatName = "ALL", shuffle = true
        )
        assertEquals(1.5f, restored.speed)
        assertEquals(RepeatState.ALL, restored.repeat)
        assertTrue(restored.shuffle)
    }

    @Test
    fun `persisted playback settings sanitize corrupt values`() {
        val corrupt = resolvePersistedPlaybackSettings(
            speed = 9.0f, repeatName = "bogus", shuffle = false
        )
        assertEquals(3.0f, corrupt.speed)
        assertEquals(RepeatState.OFF, corrupt.repeat)
        assertFalse(corrupt.shuffle)

        val absent = resolvePersistedPlaybackSettings(
            speed = null, repeatName = null, shuffle = false
        )
        assertEquals(1.0f, absent.speed)
        assertEquals(RepeatState.OFF, absent.repeat)

        val tooSlow = resolvePersistedPlaybackSettings(
            speed = 0.1f, repeatName = "ONE", shuffle = true
        )
        assertEquals(0.25f, tooSlow.speed)
        assertEquals(RepeatState.ONE, tooSlow.repeat)
    }

    // ---- بند 40: A-B ----

    @Test
    fun `point B without A is rejected not looped from zero`() {
        assertNull(resolveABLoopOnB(ABLoopState(), positionMs = 60_000))
        assertEquals(
            "حدّد نقطة A أولاً ثم نقطة B",
            abLoopRejectionMessage(ABLoopState())
        )
    }

    @Test
    fun `point B at or before A is rejected`() {
        val withA = ABLoopState(pointAMs = 30_000)
        assertNull(resolveABLoopOnB(withA, positionMs = 30_000))
        assertNull(resolveABLoopOnB(withA, positionMs = 30_300))
        assertNull(resolveABLoopOnB(withA, positionMs = 10_000))
        assertEquals(
            "نقطة B يجب أن تكون بعد نقطة A",
            abLoopRejectionMessage(withA)
        )
    }

    @Test
    fun `point B after A activates loop from A`() {
        val loop = resolveABLoopOnB(
            ABLoopState(pointAMs = 30_000), positionMs = 45_000
        )
        assertEquals(30_000L, loop?.pointAMs)
        assertEquals(45_000L, loop?.pointBMs)
        assertTrue(loop?.isActive == true)
    }

    @Test
    fun `ab loop check sleeps until B not fixed 250ms`() {
        // بعيد عن B: سقف 250ms كالمعتاد.
        assertEquals(250L, abLoopCheckDelayMs(0L, 60_000L, 1.0f))
        // قريب: نوم حتى B نفسه فلا تجاوز.
        assertEquals(80L, abLoopCheckDelayMs(44_920L, 45_000L, 1.0f))
        // سرعة مضاعفة: نصف الزمن الحقيقي للوصول.
        assertEquals(40L, abLoopCheckDelayMs(44_920L, 45_000L, 2.0f))
        // أرضية 25ms: لا دوران بلا نوم عند B أو بعده.
        assertEquals(25L, abLoopCheckDelayMs(45_000L, 45_000L, 1.0f))
        assertEquals(25L, abLoopCheckDelayMs(46_000L, 45_000L, 1.0f))
    }

    // ---- بند 41: بحث قبل الجاهزية ----

    @Test
    fun `seek before ready is not clamped to one millisecond`() {
        assertEquals(120_000L, resolveSeekTarget(120_000L, durationMs = 0L))
        assertEquals(120_000L, resolveSeekTarget(120_000L, durationMs = -1L))
    }

    @Test
    fun `seek with known duration clamps to duration`() {
        assertEquals(60_000L, resolveSeekTarget(120_000L, durationMs = 60_000L))
        assertEquals(30_000L, resolveSeekTarget(30_000L, durationMs = 60_000L))
        assertEquals(0L, resolveSeekTarget(-5_000L, durationMs = 60_000L))
        assertEquals(0L, resolveSeekTarget(-5_000L, durationMs = 0L))
    }

    // ---- بند 42: خطأ عند آخر مقطع مع تكرار الكل ----

    @Test
    fun `error at last track with repeat all wraps to start`() {
        assertEquals(
            0,
            errorSkipTargetIndex(
                currentIndex = 4, queueSize = 5,
                repeat = RepeatState.ALL
            )
        )
    }

    @Test
    fun `error mid queue skips to next in every repeat mode`() {
        for (mode in RepeatState.entries) {
            assertEquals(
                3,
                errorSkipTargetIndex(
                    currentIndex = 2, queueSize = 5, repeat = mode
                )
            )
        }
    }

    @Test
    fun `error at last track without repeat all stops`() {
        assertNull(
            errorSkipTargetIndex(4, 5, RepeatState.OFF)
        )
        assertNull(
            errorSkipTargetIndex(4, 5, RepeatState.ONE)
        )
        // مقطع وحيد تالف لا يُعاد ولو مع تكرار الكل.
        assertNull(
            errorSkipTargetIndex(0, 1, RepeatState.ALL)
        )
        assertNull(
            errorSkipTargetIndex(0, 0, RepeatState.ALL)
        )
    }

    // ---- بند 47: مؤقّت نوم بساعة حائط ----

    @Test
    fun `sleep remaining derives from wall clock deadline`() {
        val deadline = 1_000_000L
        assertEquals(60, sleepTimerRemainingSeconds(deadline, deadline - 60_000))
        assertEquals(59, sleepTimerRemainingSeconds(deadline, deadline - 59_000))
        // سقف: نصف ثانية متبقية تعرض 1 لا 0.
        assertEquals(1, sleepTimerRemainingSeconds(deadline, deadline - 500))
        assertEquals(0, sleepTimerRemainingSeconds(deadline, deadline))
        assertEquals(0, sleepTimerRemainingSeconds(deadline, deadline + 5_000))
    }

    private var sleepScope: TestScope? = null

    @After
    fun tearDownSleep() {
        SleepTimerManager.detach()
        sleepScope?.cancel()
        sleepScope = null
    }

    @Test
    fun `sleep timer follows wall clock jump not delay ticks`() {
        val scope = TestScope(StandardTestDispatcher())
        sleepScope = scope
        var fakeNow = 0L
        var expired = 0
        SleepTimerManager.detach()
        SleepTimerManager.attach(
            scope = scope,
            onExpire = { expired++ },
            onFadeVolume = {},
            getCurrentVolume = { 1.0f },
            nowMs = { fakeNow }
        )
        SleepTimerManager.start(1, fadeOut = false)
        assertEquals(60, SleepTimerManager.remainingSeconds.value)

        // قفزة ساعة حائط 45 ثانية (نوم جهاز/تأخير جدولة)
        // مع نبضة delay واحدة فقط: المتبقي 15 لا 59.
        fakeNow = 45_000L
        scope.advanceTimeBy(1_000)
        scope.runCurrent()
        assertEquals(15, SleepTimerManager.remainingSeconds.value)
        assertEquals(0, expired)

        // تجاوز الموعد: ينتهي عند أول استيقاظ.
        fakeNow = 61_000L
        scope.advanceTimeBy(1_000)
        scope.runCurrent()
        assertEquals(1, expired)
        assertEquals(SleepTimerMode.OFF, SleepTimerManager.mode.value)
        assertEquals(0, SleepTimerManager.remainingSeconds.value)
    }

    @Test
    fun `sleep timer extension moves the deadline itself`() {
        val scope = TestScope(StandardTestDispatcher())
        sleepScope = scope
        var expired = 0
        SleepTimerManager.detach()
        SleepTimerManager.attach(
            scope = scope,
            onExpire = { expired++ },
            onFadeVolume = {},
            getCurrentVolume = { 1.0f },
            nowMs = { scope.currentTime }
        )
        SleepTimerManager.start(1, fadeOut = false)
        scope.advanceTimeBy(30_000)
        scope.runCurrent()
        assertEquals(30, SleepTimerManager.remainingSeconds.value)

        SleepTimerManager.addFiveMinutes()
        assertEquals(330, SleepTimerManager.remainingSeconds.value)

        // الموعد الأصلي (60s) يمرّ بلا انتهاء.
        scope.advanceTimeBy(31_000)
        scope.runCurrent()
        assertEquals(0, expired)
        assertEquals(299, SleepTimerManager.remainingSeconds.value)
    }
}
