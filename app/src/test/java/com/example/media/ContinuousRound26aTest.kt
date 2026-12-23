package com.example.media

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

/**
 * الجولة 26 (حزمة A) — فرز بصمة الصوت + مهام الخلفية:
 * حدّا الجولة 25 الموثّقان: عدّاد الخلفية يعدّ البدءات
 * لا الأسباب (تقدم جديد ثم موت عملية يُعفى، وفشل
 * باستثناء يستهلك تقدمه)، ومسح مقطع تزايدي مستنفد
 * يبقى بلا بصمة حتى مسح كامل (الآن يبعثه تلقائياً).
 * ومعهما: درجات معايرة غير منتهية لا تسمّم العتبتين.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ContinuousRound26aTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext<Application>()

    // ---- عفو التقدم: درز نقي ----

    @Test
    fun `progress since last start forgives attempt count`() {
        // بلغ السقف لكن محاولته الأخيرة تقدمت ثم ماتت
        // العملية: عدّ جديد لا توقف معلن.
        assertEquals(
            PendingAttemptDecision.Run(1),
            pendingAttemptDecision(
                attempts = 3,
                resumed = true,
                progressedSinceLastStart = true
            )
        )
        // بلا تقدم جديد يبقى السقف كما كان.
        assertEquals(
            PendingAttemptDecision.Exhausted,
            pendingAttemptDecision(
                attempts = 3,
                resumed = true,
                progressedSinceLastStart = false
            )
        )
        // تقدم قديم لا يغيّر عدّ استئناف عادي دون السقف
        // إلا بالإعفاء الكامل — سبب خارجي مثبت.
        assertEquals(
            PendingAttemptDecision.Run(1),
            pendingAttemptDecision(
                attempts = 2,
                resumed = true,
                progressedSinceLastStart = true
            )
        )
    }

    // ---- عفو التقدم: سلوك فعلي ----

    @Test
    fun `task killed while progressing is not exhausted`() {
        val pending = PendingBackgroundTask(
            "import_folder", listOf("content://tree/test26a_progress")
        )
        val runs = AtomicInteger(0)
        fun launchFailing(id: String) = BackgroundTasks.launch(
            context = context,
            id = id,
            title = "استيراد مجلد",
            pending = pending
        ) {
            runs.incrementAndGet()
            throw IllegalStateException("منحة مفقودة")
        }
        // محاولتان فاشلتان: العدّاد 2.
        runBlocking {
            withTimeout(10_000) { launchFailing("test26a_prog").join() }
        }
        BackgroundTasks.takePendingForResume(context)
        runBlocking {
            withTimeout(10_000) { launchFailing("test26a_prog").join() }
        }
        assertEquals(2, runs.get())
        // محاولة ثالثة تتقدم 80% ثم «تموت العملية»
        // أثناءها (تعلّق): عدّادها 3 وعلامتها 80.
        val gate = CompletableDeferred<Unit>()
        BackgroundTasks.takePendingForResume(context)
        val third = BackgroundTasks.launch(
            context = context,
            id = "test26a_prog",
            title = "استيراد مجلد",
            pending = pending
        ) { report ->
            runs.incrementAndGet()
            report(80, 100)
            gate.await()
        }
        // انتظار حفظ علامة التقدم نفسها لا بدء البلوك
        // فقط: runs يزيد قبل report(80) على خيط IO،
        // والاستئناف قبل حفظ العلامة يقرأ تقدماً صفراً
        // فيستنفد المحاولة رغم تقدمها (سباق CI).
        // علامة الماء تُحفظ قبل نشر حالة المهمة، فظهور
        // 80% في الحالة يثبت حفظها.
        val deadline = System.currentTimeMillis() + 10_000
        while ((runs.get() < 3 ||
                BackgroundTasks.tasks.value
                    .firstOrNull { it.id == "test26a_prog" }
                    ?.percent != 80) &&
            System.currentTimeMillis() < deadline
        ) {
            Thread.sleep(10)
        }
        assertEquals(3, runs.get())
        assertEquals(
            80,
            BackgroundTasks.tasks.value
                .firstOrNull { it.id == "test26a_prog" }
                ?.percent
        )
        // إقلاع تالٍ: بالعدّ القديم مستنفد لا يُشغَّل،
        // وبالعفو يُشغَّل وينجح فيُمحى سجله.
        BackgroundTasks.takePendingForResume(context)
        val fourth = BackgroundTasks.launch(
            context = context,
            id = "test26a_prog_resume",
            title = "استيراد مجلد",
            pending = pending
        ) {
            runs.incrementAndGet()
        }
        runBlocking { withTimeout(10_000) { fourth.join() } }
        assertEquals(4, runs.get())
        assertFalse(
            BackgroundTasks.pendingTasks(context).contains(pending)
        )
        gate.complete(Unit)
        runBlocking { withTimeout(10_000) { third.join() } }
    }

    @Test
    fun `failure after progress consumes the pardon`() {
        val pending = PendingBackgroundTask(
            "backup_export", listOf("content://tree/test26a_consume")
        )
        val runs = AtomicInteger(0)
        // كل محاولة تتقدم ثم ترمي عند النقطة نفسها:
        // لا عفو — ثلاث محاولات ثم توقف معلن كقبل.
        fun launchProgressThenFail() = BackgroundTasks.launch(
            context = context,
            id = "test26a_consume",
            title = "تصدير النسخ الاحتياطي",
            pending = pending
        ) { report ->
            runs.incrementAndGet()
            report(50, 100)
            throw IllegalStateException("قرص ممتلئ عند المنتصف")
        }
        runBlocking {
            withTimeout(10_000) { launchProgressThenFail().join() }
        }
        repeat(2) {
            BackgroundTasks.takePendingForResume(context)
            runBlocking {
                withTimeout(10_000) { launchProgressThenFail().join() }
            }
        }
        assertEquals(3, runs.get())
        assertFalse(
            BackgroundTasks.pendingTasks(context).contains(pending)
        )
    }

    // ---- استنفاد لا ينفّذ البلوك: إشارة صريحة ----

    @Test
    fun `exhausted at cap does not run block but signals`() {
        val pending = PendingBackgroundTask(
            "artwork_fetch", listOf("test26a_cap")
        )
        val runs = AtomicInteger(0)
        val signals = AtomicInteger(0)
        var busy = false
        fun launchOnce(
            id: String,
            hang: CompletableDeferred<Unit>?
        ) = run {
            busy = true
            BackgroundTasks.launch(
                context = context,
                id = id,
                title = "جلب الأغلفة المفقودة",
                pending = pending,
                onExhausted = {
                    signals.incrementAndGet()
                    busy = false
                }
            ) {
                runs.incrementAndGet()
                try {
                    hang?.await()
                        ?: throw IllegalStateException("فشل دائم")
                } finally {
                    busy = false
                }
            }
        }
        fun awaitRuns(expected: Int) {
            val deadline = System.currentTimeMillis() + 10_000
            while (runs.get() < expected &&
                System.currentTimeMillis() < deadline
            ) {
                Thread.sleep(5)
            }
            assertEquals(expected, runs.get())
        }
        // محاولتان فاشلتان ثم ثالثة معلّقة (موت عملية
        // أثناءها): العدّاد 3 والسجل باقٍ. الجولة 27:
        // انتظار انتهاء العمل كاملاً لا بدء بلوكه فقط
        // — إعادة إطلاق بالمعرّف نفسه قبل تنظيف
        // الأول تُبتلع في dedup فلا تجري المحاولة
        // الثانية أصلاً (سباق كشفه حمل التوازي).
        runBlocking {
            withTimeout(10_000) {
                launchOnce("test26a_cap", null).join()
            }
        }
        awaitRuns(1)
        BackgroundTasks.takePendingForResume(context)
        runBlocking {
            withTimeout(10_000) {
                launchOnce("test26a_cap", null).join()
            }
        }
        awaitRuns(2)
        val gate = CompletableDeferred<Unit>()
        BackgroundTasks.takePendingForResume(context)
        launchOnce("test26a_cap", gate)
        awaitRuns(3)
        assertEquals(0, signals.get())
        // استئناف رابع مستنفد: البلوك لا يجري،
        // والإشارة تصفّر busy متزامنة قبل الإعادة.
        BackgroundTasks.takePendingForResume(context)
        busy = true
        val job = BackgroundTasks.launch(
            context = context,
            id = "test26a_cap_resume",
            title = "جلب الأغلفة المفقودة",
            pending = pending,
            onExhausted = {
                signals.incrementAndGet()
                busy = false
            }
        ) {
            runs.incrementAndGet()
            busy = false
        }
        assertTrue(job.isCompleted)
        assertEquals(3, runs.get())
        assertEquals(1, signals.get())
        assertFalse(busy)
        gate.complete(Unit)
    }

    // ---- مصير التزايدي المستنفد ----

    @Test
    fun `exhausted incremental falls back to full scan`() {
        assertEquals(
            IncrementalScanFate.RETRY,
            incrementalScanFate(0)
        )
        assertEquals(
            IncrementalScanFate.RETRY,
            incrementalScanFate(VoiceprintWorker.MAX_SCAN_ATTEMPTS - 2)
        )
        assertEquals(
            IncrementalScanFate.FULL_SCAN_FALLBACK,
            incrementalScanFate(VoiceprintWorker.MAX_SCAN_ATTEMPTS - 1)
        )
        assertEquals(
            IncrementalScanFate.FULL_SCAN_FALLBACK,
            incrementalScanFate(100)
        )
    }

    // ---- معايرة: درجات غير منتهية ----

    @Test
    fun `non finite calibration scores do not poison thresholds`() {
        val poisoned = calibrateVoiceThresholds(
            List(30) { 0.55f } + List(10) { Float.NaN },
            List(30) { 0.05f } + listOf(
                Float.POSITIVE_INFINITY,
                Float.NEGATIVE_INFINITY
            )
        )
        assertTrue(poisoned.calibrated)
        assertTrue(poisoned.auto.isFinite())
        assertTrue(poisoned.suggest.isFinite())
        assertTrue(poisoned.auto >= VOICE_AUTO_THRESHOLD)
        assertTrue(poisoned.suggest >= VOICE_SUGGEST_THRESHOLD)
        assertTrue(poisoned.suggest < poisoned.auto)
        // طرف نقص عن حدّه بعد الاستبعاد: الافتراضيتان.
        val starved = calibrateVoiceThresholds(
            List(19) { 0.55f } + List(30) { Float.NaN },
            List(50) { 0.05f }
        )
        assertFalse(starved.calibrated)
        assertEquals(VOICE_AUTO_THRESHOLD, starved.auto)
        assertEquals(VOICE_SUGGEST_THRESHOLD, starved.suggest)
    }
}
