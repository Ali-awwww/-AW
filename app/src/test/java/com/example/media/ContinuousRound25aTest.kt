package com.example.media

import android.app.Application
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkInfo
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

/**
 * الجولة 25 (حزمة A) — فرز بصمة الصوت + مهام الخلفية:
 * عدّاد محاولات للمهمة الخلفية الفاشلة دائماً فلا
 * تُعاد كل إقلاع بلا نهاية مع إعلان صادق، سقف إعادة
 * محاولة مسح البصمة، وأرضيتا معايرة لا تنزلان تحت
 * افتراضيتي علي (لا اقتراح إلا بثقة عالية) مع
 * استبعاد البصمات منخفضة الجودة من أزواج المعايرة.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ContinuousRound25aTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext<Application>()

    // ---- عدّاد المحاولات: درز نقي ----

    @Test
    fun `attempt decision fresh resets resume counts cap stops`() {
        // طلب صريح جديد يبدأ من 1 مهما كان الفشل السابق.
        assertEquals(
            PendingAttemptDecision.Run(1),
            pendingAttemptDecision(attempts = 3, resumed = false)
        )
        // سجل قديم بلا عدّاد: أول استئناف محاولة ثانية.
        assertEquals(
            PendingAttemptDecision.Run(2),
            pendingAttemptDecision(attempts = 0, resumed = true)
        )
        assertEquals(
            PendingAttemptDecision.Run(3),
            pendingAttemptDecision(attempts = 2, resumed = true)
        )
        // بلوغ السقف بلا اكتمال: توقف معلن لا بدء رابع.
        assertEquals(
            PendingAttemptDecision.Exhausted,
            pendingAttemptDecision(attempts = 3, resumed = true)
        )
        assertEquals(
            PendingAttemptDecision.Exhausted,
            pendingAttemptDecision(attempts = 9, resumed = true)
        )
    }

    @Test
    fun `failure text announces retry then honest stop`() {
        assertTrue(
            backgroundTaskFailureText("تصدير النسخ", 1)
                .contains("محاولة 1 من 3")
        )
        assertTrue(
            backgroundTaskFailureText("تصدير النسخ", 1)
                .contains("ستُعاد")
        )
        val stopped = backgroundTaskFailureText("تصدير النسخ", 3)
        assertTrue(stopped.contains("توقفت إعادة محاولة"))
        assertTrue(stopped.contains("شغّلها يدوياً"))
    }

    // ---- عدّاد المحاولات: سلوك فعلي ----

    @Test
    fun `always failing task stops after cap and announces`() {
        val pending = PendingBackgroundTask(
            "backup_export", listOf("content://tree/test25a")
        )
        val runs = AtomicInteger(0)
        fun launchFailing() = BackgroundTasks.launch(
            context = context,
            id = "test25a_failing",
            title = "تصدير النسخ الاحتياطي",
            pending = pending
        ) {
            runs.incrementAndGet()
            throw IllegalStateException("قرص ممتلئ")
        }
        // بدء جديد يفشل: السجل يبقى للاستئناف،
        // والفشل لا يسقط العملية ولا يخرج استثناء.
        runBlocking { withTimeout(10_000) { launchFailing().join() } }
        assertEquals(1, runs.get())
        assertTrue(
            BackgroundTasks.pendingTasks(context).contains(pending)
        )
        // إشعار فشل صادق وصل.
        val manager = context.getSystemService(
            Context.NOTIFICATION_SERVICE
        ) as NotificationManager
        val shadow = Shadows.shadowOf(manager)
        assertTrue(shadow.allNotifications.isNotEmpty())

        // استئنافا إقلاع يفشلان: بعد الثالث يُمحى
        // السجل فلا يُبعث عند إقلاع رابع.
        repeat(2) {
            val resumed = BackgroundTasks.takePendingForResume(context)
            assertTrue(resumed.contains(pending))
            runBlocking {
                withTimeout(10_000) { launchFailing().join() }
            }
        }
        assertEquals(3, runs.get())
        assertFalse(
            BackgroundTasks.pendingTasks(context).contains(pending)
        )

        // طلب يدوي جديد بعد التوقف يعمل بعدّ جديد —
        // التوقف للاستئناف التلقائي لا حظر على المستخدم.
        runBlocking { withTimeout(10_000) { launchFailing().join() } }
        assertEquals(4, runs.get())
        assertTrue(
            BackgroundTasks.pendingTasks(context).contains(pending)
        )
        BackgroundTasks.clearPendingTask(context, pending)
    }

    @Test
    fun `exhausted resume is not run at all`() {
        // سجل بلغ سقفه وماتت العملية أثناء محاولته
        // الأخيرة: الاستئناف التالي لا يشغّله أصلاً
        // ويُمحى سجله مع إعلان التوقف.
        val pending = PendingBackgroundTask(
            "import_folder", listOf("content://tree/test25a_dead")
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
        runBlocking {
            withTimeout(10_000) { launchFailing("test25a_dead").join() }
        }
        BackgroundTasks.takePendingForResume(context)
        runBlocking {
            withTimeout(10_000) { launchFailing("test25a_dead").join() }
        }
        assertEquals(2, runs.get())
        // بدء ثالث يعلّق (موت عملية أثناءه): عدّاده 3
        // مسجل والسجل باقٍ.
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        BackgroundTasks.takePendingForResume(context)
        val third = BackgroundTasks.launch(
            context = context,
            id = "test25a_dead",
            title = "استيراد مجلد",
            pending = pending
        ) {
            runs.incrementAndGet()
            gate.await()
        }
        assertTrue(
            BackgroundTasks.pendingTasks(context).contains(pending)
        )
        // انتظر بدء المحاولة الثالثة فعلاً قبل محاكاة
        // الإقلاع التالي.
        val deadline = System.currentTimeMillis() + 10_000
        while (runs.get() < 3 &&
            System.currentTimeMillis() < deadline
        ) {
            Thread.sleep(10)
        }
        assertEquals(3, runs.get())
        // إقلاع تالٍ يستأنف السجل نفسه: مستنفد فلا
        // بدء رابعاً، ويُمحى السجل.
        BackgroundTasks.takePendingForResume(context)
        runBlocking {
            withTimeout(10_000) {
                launchFailing("test25a_dead_resume").join()
            }
        }
        assertEquals(3, runs.get())
        assertFalse(
            BackgroundTasks.pendingTasks(context).contains(pending)
        )
        gate.complete(Unit)
        runBlocking { withTimeout(10_000) { third.join() } }
    }

    // ---- سقف إعادة محاولة مسح البصمة ----

    @Test
    fun `voiceprint scan retry stops at cap`() {
        assertTrue(shouldRetryVoiceprintScan(WorkInfo.STOP_REASON_QUOTA))
        assertFalse(voiceprintScanRetriesExhausted(0))
        assertFalse(
            voiceprintScanRetriesExhausted(
                VoiceprintWorker.MAX_SCAN_ATTEMPTS - 2
            )
        )
        assertTrue(
            voiceprintScanRetriesExhausted(
                VoiceprintWorker.MAX_SCAN_ATTEMPTS - 1
            )
        )
        assertTrue(voiceprintScanRetriesExhausted(100))
    }

    // ---- معايرة لا تنزل تحت الافتراضيتين ----

    @Test
    fun `calibration never loosens below ali defaults`() {
        // مكتبة عادية: أزواج مقطع×مقطع أخفض بنيوياً من
        // درجة مقطع×ألبوم فكانت المعايرة تهبط للأرضيتين
        // القديمتين 0.48/0.41 وتضاعف الأسئلة الخاطئة
        // (محاكاة الجولة 25: 16 مقابل 3).
        val normal = calibrateVoiceThresholds(
            List(50) { 0.55f }, List(50) { 0.05f }
        )
        assertTrue(normal.calibrated)
        assertTrue(normal.auto >= VOICE_AUTO_THRESHOLD)
        assertTrue(normal.suggest >= VOICE_SUGGEST_THRESHOLD)
        assertTrue(normal.suggest < normal.auto)
        // أصوات متقاربة فعلاً: المعايرة ترفع فوق
        // الافتراضيتين كما صُممت.
        val confusable = calibrateVoiceThresholds(
            List(50) { 0.60f }, List(50) { 0.45f }
        )
        assertTrue(confusable.auto > VOICE_AUTO_THRESHOLD)
        assertTrue(confusable.suggest > VOICE_SUGGEST_THRESHOLD)
    }

    @Test
    fun `low quality prints stay out of calibration pairs`() {
        fun vec(axis: Int): FloatArray =
            FloatArray(192).also { it[axis] = 1f }
        val prints = (0 until 4).map { i ->
            TrackVoiceprint("good$i", vec(0), quality = 0.9f)
        } + (0 until 4).map { i ->
            // نوافذ مختلفة الأصوات: بصمتها لا تخص أحداً.
            TrackVoiceprint("bad$i", vec(1), quality = 0.10f)
        }
        val (same, different) = calibrationPairScores(
            prints,
            nameKeyOf = { "سمير" },
            channelKeyOf = { "قناة" }
        )
        // أزواج الجيدة وحدها: 4 اختر 2 = 6، وكلها
        // متطابقة الاتجاه؛ لو دخلت الرديئة لظهرت
        // درجات صفرية تخفض ذيل «نفس الشخص».
        assertEquals(6, same.size)
        assertTrue(same.all { it > 0.99f })
        assertTrue(different.isEmpty())
    }
}
