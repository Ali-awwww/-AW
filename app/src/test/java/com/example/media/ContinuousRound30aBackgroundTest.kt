package com.example.media

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

/**
 * الجولة 30 (حزمة A) — مهام الخلفية: علامة
 * «مستأنفة» الموضوعة عند قراءة سجل الإقلاع كانت
 * تتسرب لأول طلب يدوي لاحق إن مُحي السجل تالفاً
 * أو كانت المهمة جارية أصلاً، فيرث الطلب اليدوي
 * عدّاد محاولات لم يبدأه صاحبه ويخسر محاولة.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ContinuousRound30aBackgroundTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext<Application>()

    private fun launchFailing(
        id: String,
        pending: PendingBackgroundTask,
        runs: AtomicInteger
    ) = BackgroundTasks.launch(
        context = context,
        id = id,
        title = "مهمة اختبار",
        pending = pending
    ) {
        runs.incrementAndGet()
        throw IllegalStateException("فشل مقصود")
    }

    private fun joinFailing(
        id: String,
        pending: PendingBackgroundTask,
        runs: AtomicInteger
    ) {
        runBlocking {
            withTimeout(10_000) { launchFailing(id, pending, runs).join() }
        }
    }

    @Test
    fun `cleared resume mark does not tax the next manual start`() {
        val pending = PendingBackgroundTask(
            "import_folder", listOf("content://tree/test30a_cleared")
        )
        val runs = AtomicInteger(0)
        // فشل أول يترك سجلاً، وقراءة الإقلاع تعلّمه
        // مستأنفاً ثم يُمحى تالفاً قبل أي إطلاق.
        joinFailing("test30a_cleared", pending, runs)
        assertTrue(BackgroundTasks.takePendingForResume(context)
            .contains(pending))
        BackgroundTasks.clearPendingTask(context, pending)
        assertFalse(BackgroundTasks.pendingTasks(context)
            .contains(pending))
        // طلب يدوي: محاولة أولى بعدّ جديد، فبعد فشله
        // وفشل استئناف واحد يبقى السجل (محاولتان)،
        // ولا يُمحى إلا بعد الاستئناف الثاني (ثلاث).
        // بتسرب العلامة كان اليدوي محاولة ثانية
        // فيُمحى السجل بعد استئناف واحد.
        joinFailing("test30a_cleared", pending, runs)
        BackgroundTasks.takePendingForResume(context)
        joinFailing("test30a_cleared", pending, runs)
        assertTrue(BackgroundTasks.pendingTasks(context)
            .contains(pending))
        BackgroundTasks.takePendingForResume(context)
        joinFailing("test30a_cleared", pending, runs)
        assertFalse(BackgroundTasks.pendingTasks(context)
            .contains(pending))
        assertEquals(4, runs.get())
    }

    @Test
    fun `resume of an already running task consumes its mark`() {
        val pending = PendingBackgroundTask(
            "import_folder", listOf("content://tree/test30a_running")
        )
        val runs = AtomicInteger(0)
        val gate = CompletableDeferred<Unit>()
        val running = BackgroundTasks.launch(
            context = context,
            id = "test30a_running",
            title = "مهمة اختبار",
            pending = pending
        ) {
            runs.incrementAndGet()
            gate.await()
        }
        // قراءة إقلاع أثناء جريانها تعلّمها، وإطلاق
        // الاستئناف يعيد العمل الجاري نفسه ويستهلك
        // العلامة.
        assertTrue(BackgroundTasks.takePendingForResume(context)
            .contains(pending))
        val again = BackgroundTasks.launch(
            context = context,
            id = "test30a_running",
            title = "مهمة اختبار",
            pending = pending
        ) {
            runs.incrementAndGet()
        }
        assertSame(running, again)
        gate.complete(Unit)
        runBlocking { withTimeout(10_000) { running.join() } }
        assertEquals(1, runs.get())
        assertFalse(BackgroundTasks.pendingTasks(context)
            .contains(pending))
        // طلب يدوي لاحق بعدّ جديد: فشله واستئناف
        // واحد لا يمحوان السجل.
        joinFailing("test30a_running", pending, runs)
        BackgroundTasks.takePendingForResume(context)
        joinFailing("test30a_running", pending, runs)
        assertTrue(BackgroundTasks.pendingTasks(context)
            .contains(pending))
        BackgroundTasks.clearPendingTask(context, pending)
    }
}
