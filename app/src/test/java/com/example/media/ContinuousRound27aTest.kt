package com.example.media

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkInfo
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
 * الجولة 27 (حزمة A) — فرز بصمة الصوت + مهام الخلفية:
 * حدّ الجولة 26 الموثّق «مهمة بلا تقدم محدد النسبة
 * تبقى على عدّ البدءات» — عدّاد «أُنجز» المتنامي
 * صار علامة ماء تُعفى بها مهمة ماتت العملية أثناء
 * تقدمها، وفشل باستثناء يستهلكها كما النسبة. ومسح
 * بصمة كامل مستنفد البدءات أنجز بصمات جديدة يُبعث
 * بعدّ جديد بدل توقف معلن، والواجهة تعرض عمل
 * السلسلة الجاري لا أقدم منتهٍ فيها.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ContinuousRound27aTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext<Application>()

    // ---- علامة ماء العدّاد: درز نقي ----

    @Test
    fun `done watermark decodes legacy and round trips`() {
        // سجل الجولة 26 «نسبة:بدء» يُقرأ بعدّاد صفر.
        assertEquals(
            ProgressWatermark(bestPercent = 80, percentAtLastStart = 50),
            ProgressWatermark.decode("80:50")
        )
        val mark = ProgressWatermark(
            bestPercent = 0,
            percentAtLastStart = 0,
            bestDone = 320,
            doneAtLastStart = 128
        )
        assertEquals(mark, ProgressWatermark.decode(mark.encode()))
        // تالف/خارج المدى يُقصّ ولا يسمّم العفو.
        assertEquals(
            ProgressWatermark(),
            ProgressWatermark.decode("x:y:z:w")
        )
        assertEquals(
            100,
            ProgressWatermark.decode("150:0:0:0").bestPercent
        )
    }

    @Test
    fun `done progress pardons and stamping consumes it`() {
        val progressed = ProgressWatermark(
            bestDone = 320, doneAtLastStart = 128
        )
        assertTrue(progressed.progressedSinceLastStart())
        // ختم بدء جديد عند الأعلى: لا عفو ثانٍ بتقدم قديم.
        assertFalse(
            progressed.stampedAtStart().progressedSinceLastStart()
        )
        // موت عند النقطة نفسها: لا تقدم جديد.
        assertFalse(
            ProgressWatermark(bestDone = 320, doneAtLastStart = 320)
                .progressedSinceLastStart()
        )
    }

    @Test
    fun `done recording is throttled but never free`() {
        assertTrue(shouldRecordProgressDone(1, 0))
        assertFalse(shouldRecordProgressDone(0, 0))
        assertFalse(shouldRecordProgressDone(32, 32))
        // فارق صغير بعد أول كتابة لا يُكتب.
        assertFalse(shouldRecordProgressDone(40, 32))
        assertTrue(shouldRecordProgressDone(64, 32))
        // عند عدّاد كبير الفارق 1/32 من الأعلى
        // (الجولة 28: كان الثُمن فطلب العفو تجاوز
        // نقطة الموت بنحو الربع).
        assertFalse(shouldRecordProgressDone(8_200, 8_000))
        assertTrue(shouldRecordProgressDone(8_300, 8_000))
    }

    // ---- علامة ماء العدّاد: سلوك فعلي ----

    @Test
    fun `indeterminate task killed while counting is not exhausted`() {
        val pending = PendingBackgroundTask(
            "import_folder", listOf("content://tree/test27a_count")
        )
        val runs = AtomicInteger(0)
        fun launchFailing() = BackgroundTasks.launch(
            context = context,
            id = "test27a_count",
            title = "استيراد مجلد",
            pending = pending
        ) {
            runs.incrementAndGet()
            throw IllegalStateException("منحة مفقودة")
        }
        runBlocking {
            withTimeout(10_000) { launchFailing().join() }
        }
        BackgroundTasks.takePendingForResume(context)
        runBlocking {
            withTimeout(10_000) { launchFailing().join() }
        }
        assertEquals(2, runs.get())
        // محاولة ثالثة تعدّ 320 ملفاً بلا إجمالي ثم
        // «تموت العملية» أثناءها: عدّادها 3 وعلامتها
        // بالعدّاد لا بنسبة.
        val gate = CompletableDeferred<Unit>()
        BackgroundTasks.takePendingForResume(context)
        val third = BackgroundTasks.launch(
            context = context,
            id = "test27a_count",
            title = "استيراد مجلد",
            pending = pending
        ) { report ->
            runs.incrementAndGet()
            report(320, 0)
            gate.await()
        }
        val deadline = System.currentTimeMillis() + 10_000
        while (runs.get() < 3 &&
            System.currentTimeMillis() < deadline
        ) {
            Thread.sleep(10)
        }
        assertEquals(3, runs.get())
        // إقلاع تالٍ: بالعدّ القديم مستنفد، وبعفو
        // العدّاد يُشغَّل وينجح فيُمحى سجله.
        BackgroundTasks.takePendingForResume(context)
        val fourth = BackgroundTasks.launch(
            context = context,
            id = "test27a_count_resume",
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
    fun `failure after counting consumes the pardon`() {
        val pending = PendingBackgroundTask(
            "import_folder", listOf("content://tree/test27a_consume")
        )
        val runs = AtomicInteger(0)
        // كل محاولة تعدّ العدد نفسه ثم ترمي: لا عفو.
        fun launchCountThenFail() = BackgroundTasks.launch(
            context = context,
            id = "test27a_consume",
            title = "استيراد مجلد",
            pending = pending
        ) { report ->
            runs.incrementAndGet()
            report(320, 0)
            throw IllegalStateException("ملف سامّ عند 320")
        }
        runBlocking {
            withTimeout(10_000) { launchCountThenFail().join() }
        }
        repeat(2) {
            BackgroundTasks.takePendingForResume(context)
            runBlocking {
                withTimeout(10_000) { launchCountThenFail().join() }
            }
        }
        assertEquals(3, runs.get())
        assertFalse(
            BackgroundTasks.pendingTasks(context).contains(pending)
        )
    }

    // ---- مصير مسح كامل أوقفه النظام ----

    @Test
    fun `progressing full scan restarts fresh at cap`() {
        val cap = VoiceprintWorker.MAX_SCAN_ATTEMPTS - 1
        // قبل السقف إعادة بتراجع مهما أنجز.
        assertEquals(
            FullScanStopFate.RETRY,
            fullScanStopFate(0, embeddedThisRun = 0)
        )
        assertEquals(
            FullScanStopFate.RETRY,
            fullScanStopFate(cap - 1, embeddedThisRun = 50)
        )
        // عند السقف: بصمات جديدة = بعث بعدّ جديد.
        assertEquals(
            FullScanStopFate.RESTART_FRESH,
            fullScanStopFate(cap, embeddedThisRun = 1)
        )
        // عند السقف بلا بصمة جديدة (فشل وحده يُعاد في
        // كل خطة): استنفاد معلن لا حلقة أبدية.
        assertEquals(
            FullScanStopFate.EXHAUSTED,
            fullScanStopFate(cap, embeddedThisRun = 0)
        )
        assertEquals(
            FullScanStopFate.EXHAUSTED,
            fullScanStopFate(100, embeddedThisRun = 0)
        )
    }

    // ---- اختيار عمل سلسلة المسح للواجهة ----

    @Test
    fun `scan chain shows running or waiting work not oldest`() {
        assertEquals(
            -1,
            selectVoiceprintScanWorkIndex(emptyList())
        )
        assertEquals(
            0,
            selectVoiceprintScanWorkIndex(
                listOf(WorkInfo.State.RUNNING)
            )
        )
        // منتهٍ قديم + تكملة منتظرة: المنتظرة تُعرض.
        assertEquals(
            1,
            selectVoiceprintScanWorkIndex(
                listOf(
                    WorkInfo.State.SUCCEEDED,
                    WorkInfo.State.ENQUEUED
                )
            )
        )
        // جارٍ + تكملة خلفه: الجاري بتقدمه يُعرض.
        assertEquals(
            0,
            selectVoiceprintScanWorkIndex(
                listOf(
                    WorkInfo.State.RUNNING,
                    WorkInfo.State.BLOCKED
                )
            )
        )
        // كلها منتهية: أحدثها آخر القائمة.
        assertEquals(
            1,
            selectVoiceprintScanWorkIndex(
                listOf(
                    WorkInfo.State.SUCCEEDED,
                    WorkInfo.State.FAILED
                )
            )
        )
    }
}
