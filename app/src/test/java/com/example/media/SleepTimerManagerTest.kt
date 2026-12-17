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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * اختبارات مؤقّت النوم في خدمة التشغيل (البند 80).
 * اختبار JVM عادٍ (لا Robolectric): ردّا الإيقاف وخفض الصوت يُحقَنان
 * عبر attach()‎ فيسجَّلان دون مشغّل حقيقي، والوقت افتراضي عبر TestScope.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SleepTimerManagerTest {

    private val testScope = TestScope(StandardTestDispatcher())
    private val volumes = mutableListOf<Float>()
    private var expireCount = 0
    private var pausedCount = 0
    // البند 155: مستوى الصوت «الحالي» المزيف — 1.0f افتراضياً حتى
    // تبقى اختبارات التلاشي القديمة كما هي، ويُضبط 0.5f في اختبارات
    // الاستعادة الجديدة.
    private var fakeVolume = 1.0f

    @Before
    fun setup() {
        // v1.0.12 (QA §7 obs 4): detach() أولاً يعيد كل الردود
        // (ومنها onExpirePause) إلى الافتراضي، فلا يعتمد أي
        // اختبار على ردّ مزيف تركه اختبار سابق — كان setup()
        // يعيد ضبط الحقول المحلية فقط، وattach() لا يستبدل
        // إلا الردود الممرَّرة، فبقي onExpirePause المزيف عالقاً.
        SleepTimerManager.detach()
        volumes.clear()
        expireCount = 0
        pausedCount = 0
        fakeVolume = 1.0f
        SleepTimerManager.attach(
            scope = testScope,
            onExpire = { expireCount++ },
            onFadeVolume = { volumes.add(it) },
            getCurrentVolume = { fakeVolume },
            // الجولة 15 (بند 47): العدّ بموعد ساعة حائط —
            // الساعة الافتراضية هي وقت نطاق الاختبار نفسه
            // حتى يحرّك advanceTimeBy الموعد والمتبقي معاً.
            nowMs = { testScope.currentTime }
        )
    }

    @After
    fun tearDown() {
        // فكّ الربط يوقف أي عدّاد جارٍ ويصفّر الحالة للاختبار التالي.
        SleepTimerManager.detach()
        testScope.cancel()
    }

    @Test
    fun `start sets duration mode and remaining seconds immediately`() {
        SleepTimerManager.start(15, fadeOut = true)
        assertEquals(SleepTimerMode.DURATION, SleepTimerManager.mode.value)
        assertEquals(15 * 60, SleepTimerManager.remainingSeconds.value)
        assertTrue(SleepTimerManager.fadeOutEnabled.value)
    }

    @Test
    fun `timer expires after the duration and stops playback`() {
        SleepTimerManager.start(1, fadeOut = false)
        testScope.advanceTimeBy(30_000)
        testScope.runCurrent()
        assertEquals(30, SleepTimerManager.remainingSeconds.value)
        assertEquals(0, expireCount)

        testScope.advanceTimeBy(31_000)
        testScope.runCurrent()
        assertEquals(1, expireCount)
        assertEquals(SleepTimerMode.OFF, SleepTimerManager.mode.value)
        assertEquals(0, SleepTimerManager.remainingSeconds.value)
    }

    @Test
    fun `timer fades volume in the last 20 seconds`() {
        SleepTimerManager.start(1, fadeOut = true)
        testScope.advanceTimeBy(60_000)
        testScope.runCurrent()
        assertEquals(1, expireCount)
        // خفض تدريجي في آخر 20 ثانية: 19/20 ثم 18/20 ... حتى 1/20.
        assertTrue(volumes.contains(19 / 20f))
        assertTrue(volumes.contains(1 / 20f))
        assertTrue(volumes.all { it in 0f..1f })
    }

    @Test
    fun `timer does not fade when fade out is disabled`() {
        SleepTimerManager.start(1, fadeOut = false)
        testScope.advanceTimeBy(60_000)
        testScope.runCurrent()
        assertEquals(1, expireCount)
        // البند 155: بلا تلاشي لم يُمسّ الصوت أبداً، فلا استدعاء
        // لإعادة الصوت أصلاً (ولا قفزة إلى 1.0f عند الإلغاء/البدء).
        assertTrue(volumes.isEmpty())
    }

    @Test
    fun `cancel stops the countdown and never expires`() {
        SleepTimerManager.start(5, fadeOut = false)
        testScope.advanceTimeBy(10_000)
        testScope.runCurrent()
        assertEquals(5 * 60 - 10, SleepTimerManager.remainingSeconds.value)

        SleepTimerManager.cancel()
        assertEquals(SleepTimerMode.OFF, SleepTimerManager.mode.value)
        assertEquals(0, SleepTimerManager.remainingSeconds.value)

        testScope.advanceTimeBy(600_000)
        testScope.runCurrent()
        assertEquals(0, expireCount)
    }

    @Test
    fun `add five minutes only extends a duration timer`() {
        SleepTimerManager.start(10, fadeOut = false)
        SleepTimerManager.addFiveMinutes()
        assertEquals(10 * 60 + 300, SleepTimerManager.remainingSeconds.value)

        SleepTimerManager.setEndOfTrack("track-1")
        SleepTimerManager.addFiveMinutes()
        assertEquals(SleepTimerMode.END_OF_TRACK, SleepTimerManager.mode.value)
        assertEquals(0, SleepTimerManager.remainingSeconds.value)
    }

    // الجولة 34 (حزمة ج): detach يرفع علم نهاية المقطع.
    @Test
    fun `detach clears pause at end of track`() {
        val pauseFlags = mutableListOf<Boolean>()
        SleepTimerManager.attach(
            scope = testScope,
            onSetPauseAtEndOfTrack = { pauseFlags.add(it) }
        )
        assertTrue(SleepTimerManager.setEndOfTrack("track-1"))
        // التسليح يلغي السابق أولاً (رفع) ثم يسلّح.
        assertEquals(listOf(false, true), pauseFlags)
        SleepTimerManager.detach()
        assertEquals(listOf(false, true, false), pauseFlags)
        assertEquals(SleepTimerMode.OFF, SleepTimerManager.mode.value)
    }

    // الجولة 34 (حزمة ج): +5 لحظة حسم الانتهاء لا يضيع.
    @Test
    fun `add five at expiry moment keeps timer alive`() {
        var extended = false
        SleepTimerManager.beforeExpireClaimForTest = {
            if (!extended) {
                extended = true
                SleepTimerManager.addFiveMinutes()
            }
        }
        try {
            SleepTimerManager.start(1, fadeOut = false)
            testScope.advanceTimeBy(61_000)
            testScope.runCurrent()
            // التمديد سبق الحسم: لا انتهاء ولا إيقاف.
            assertTrue(extended)
            assertEquals(0, expireCount)
            assertEquals(
                SleepTimerMode.DURATION,
                SleepTimerManager.mode.value
            )
            assertTrue(
                SleepTimerManager.remainingSeconds.value in 290..300
            )
            // وينتهي فعلاً بعد التمديد.
            testScope.advanceTimeBy(301_000)
            testScope.runCurrent()
            assertEquals(1, expireCount)
            assertEquals(
                SleepTimerMode.OFF,
                SleepTimerManager.mode.value
            )
        } finally {
            SleepTimerManager.beforeExpireClaimForTest = null
        }
    }

    @Test
    fun `end of track cancels a running duration timer`() {
        SleepTimerManager.start(10, fadeOut = false)
        SleepTimerManager.setEndOfTrack("track-1")
        assertEquals(SleepTimerMode.END_OF_TRACK, SleepTimerManager.mode.value)
        assertEquals(0, SleepTimerManager.remainingSeconds.value)

        testScope.advanceTimeBy(600_000)
        testScope.runCurrent()
        assertEquals(0, expireCount)
    }

    @Test
    fun `start with zero minutes does not start a timer`() {
        SleepTimerManager.start(0, fadeOut = false)
        assertEquals(SleepTimerMode.OFF, SleepTimerManager.mode.value)
        assertEquals(0, SleepTimerManager.remainingSeconds.value)
    }

    @Test
    fun `starting a new timer replaces the previous one`() {
        SleepTimerManager.start(10, fadeOut = false)
        SleepTimerManager.start(5, fadeOut = false)
        assertEquals(5 * 60, SleepTimerManager.remainingSeconds.value)

        testScope.advanceTimeBy(5 * 60_000L + 1_000)
        testScope.runCurrent()
        assertEquals(1, expireCount)
    }

    // --- البند 155: استعادة مستوى الصوت قبل التلاشي ---

    @Test
    fun `cancel during fade restores pre-fade volume not full volume`() {
        fakeVolume = 0.5f
        SleepTimerManager.start(1, fadeOut = true)
        // 45 ثانية: دخل التلاشي (المتبقي 15) وتدرّج من 0.5 نزولاً.
        testScope.advanceTimeBy(45_000)
        testScope.runCurrent()
        assertTrue(volumes.isNotEmpty())
        assertTrue(volumes.last() < 0.5f)

        SleepTimerManager.cancel()
        assertEquals(0.5f, volumes.last())
    }

    @Test
    fun `add five minutes during fade restores pre-fade volume`() {
        fakeVolume = 0.5f
        SleepTimerManager.start(1, fadeOut = true)
        testScope.advanceTimeBy(45_000)
        testScope.runCurrent()
        assertTrue(volumes.last() < 0.5f)

        SleepTimerManager.addFiveMinutes()
        assertEquals(0.5f, volumes.last())
        assertEquals(15 + 300, SleepTimerManager.remainingSeconds.value)
    }

    @Test
    fun `fade scales from pre-fade volume instead of jumping to full volume`() {
        fakeVolume = 0.5f
        SleepTimerManager.start(1, fadeOut = true)
        testScope.advanceTimeBy(60_000)
        testScope.runCurrent()
        assertEquals(1, expireCount)
        // أول خطوة تلاشي (المتبقي 20) عند 0.5 نفسها لا 1.0، وآخر
        // خطوة (المتبقي 1) عند 0.5/20، ولا خطوة تتجاوز 0.5 أبداً.
        assertTrue(volumes.contains(0.5f))
        assertTrue(volumes.contains(0.5f / 20f))
        assertTrue(volumes.all { it in 0f..0.5f })
    }

    @Test
    fun `cancel before any fade leaves volume untouched`() {
        fakeVolume = 0.5f
        SleepTimerManager.start(5, fadeOut = true)
        testScope.advanceTimeBy(10_000)
        testScope.runCurrent()
        assertEquals(5 * 60 - 10, SleepTimerManager.remainingSeconds.value)

        SleepTimerManager.cancel()
        assertTrue(volumes.isEmpty())
    }

    // --- v1.0.11 (N3): المسار الافتراضي لانتهاء المؤقّت ---

    /**
     * يربط المؤقّت بالردّ الافتراضي لـ `onExpire` (لا يُمرَّر ردّ
     * مزيف كامل) مع إيقاف مزيف قابل للعدّ: هكذا يُنفَّذ
     * `defaultOnExpire()` نفسه في JVM دون PlaybackManager حقيقي.
     * يلزم `detach()` أولاً لأن `setup()` ربط ردّ انتهاء مزيفاً،
     * و`attach()` لا يستبدل إلا الردود الممرَّرة غير الفارغة.
     */
    private fun attachWithDefaultOnExpire() {
        SleepTimerManager.detach()
        SleepTimerManager.attach(
            scope = testScope,
            onFadeVolume = { volumes.add(it) },
            getCurrentVolume = { fakeVolume },
            onExpirePause = { pausedCount++ },
            nowMs = { testScope.currentTime }
        )
    }

    @Test
    fun `default expire path pauses playback and restores pre-fade volume`() {
        fakeVolume = 0.5f
        attachWithDefaultOnExpire()
        SleepTimerManager.start(1, fadeOut = true)
        testScope.advanceTimeBy(60_000)
        testScope.runCurrent()
        // المسار الافتراضي نفسه: أوقف التشغيل مرة واحدة…
        assertEquals(1, pausedCount)
        // …وأعاد الصوت المحفوظ (0.5) بعد آخر خطوة تلاشي (0.5/20).
        assertEquals(0.5f, volumes.last())
        assertEquals(SleepTimerMode.OFF, SleepTimerManager.mode.value)
        assertEquals(0, SleepTimerManager.remainingSeconds.value)
    }

    @Test
    fun `default expire path pauses playback even without fading`() {
        fakeVolume = 0.5f
        attachWithDefaultOnExpire()
        SleepTimerManager.start(1, fadeOut = false)
        testScope.advanceTimeBy(60_000)
        testScope.runCurrent()
        assertEquals(1, pausedCount)
        // بلا تلاشي لم يُلتقط صوت محفوظ أصلاً فلا استدعاء لإعادته.
        assertTrue(volumes.isEmpty())
        assertEquals(SleepTimerMode.OFF, SleepTimerManager.mode.value)
    }

    // --- v1.0.12 (QA §7 obs 4): setup() يعيد ضبط onExpirePause ---

    @Test
    fun `detach clears a stale onExpirePause fake so the default pause runs`() {
        // يحاكي ما يفعله setup() الآن أولاً: ردّ مزيف عالق من
        // اختبار سابق، ثم detach()، ثم ربط بلا onExpire ولا
        // onExpirePause — عند الانتهاء يعمل المسار الافتراضي
        // (defaultOnExpire → onExpirePause الافتراضي: إيقاف
        // المشغّل الحقيقي، وهو null هنا فلا شيء يُستدعى ولا
        // ينهار)، وألا يُستدعى الردّ المزيف القديم أبداً.
        // لولا detach() لبقي الردّ المزيف عالقاً ولكان
        // pausedCount == 1.
        SleepTimerManager.attach(
            scope = testScope,
            onExpirePause = { pausedCount++ }
        )
        SleepTimerManager.detach()
        SleepTimerManager.attach(
            scope = testScope,
            onFadeVolume = { volumes.add(it) },
            getCurrentVolume = { fakeVolume },
            nowMs = { testScope.currentTime }
        )
        SleepTimerManager.start(1, fadeOut = false)
        testScope.advanceTimeBy(60_000)
        testScope.runCurrent()
        assertEquals(0, pausedCount)
        assertEquals(SleepTimerMode.OFF, SleepTimerManager.mode.value)
        assertEquals(0, SleepTimerManager.remainingSeconds.value)
    }
}
