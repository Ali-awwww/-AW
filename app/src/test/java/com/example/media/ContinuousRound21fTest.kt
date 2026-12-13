package com.example.media

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.util.UpdateDownloader
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

/**
 * الجولة 21 (حزمة F) — قاعدة علي 2026-12-13: كل عملية
 * طويلة تعمل في الخلفية ولا تتوقف بالخروج من التطبيق
 * أو الشاشة. هنا درزاتها النقية وسلوك مشغّل المهام:
 * نسبة/نص إشعار التقدم، ترميز سجل الاستئناف، تخفيف
 * تحديث إشعار مسح البصمة، قرار استئناف تنزيل التحديث،
 * وتسجيل المهمة/تقدمها/منع تكرارها/محو سجلها.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ContinuousRound21fTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext<Application>()

    // ---- نسبة ونص إشعار التقدم ----

    @Test
    fun `percent is null for unknown total and clamped otherwise`() {
        assertNull(backgroundTaskPercent(1, 0))
        assertNull(backgroundTaskPercent(0, -1))
        assertEquals(0, backgroundTaskPercent(1, 1438))
        assertEquals(50, backgroundTaskPercent(719, 1438))
        assertEquals(100, backgroundTaskPercent(1438, 1438))
        assertEquals(100, backgroundTaskPercent(2000, 1438))
        assertEquals(0, backgroundTaskPercent(-5, 100))
    }

    @Test
    fun `notification text names task and progress honestly`() {
        assertEquals(
            "مسح بصمة الصوت… 0% (1 من 1438)",
            backgroundTasksNotificationText(
                listOf(
                    BackgroundTaskInfo("scan", "مسح بصمة الصوت", 1, 1438)
                )
            )
        )
        assertEquals(
            "استيراد مجلد…",
            backgroundTasksNotificationText(
                listOf(BackgroundTaskInfo("imp", "استيراد مجلد"))
            )
        )
        assertEquals(
            "مزامنة مجلد 25%، جلب الأغلفة المفقودة",
            backgroundTasksNotificationText(
                listOf(
                    BackgroundTaskInfo("sync", "مزامنة مجلد", 1, 4),
                    BackgroundTaskInfo("art", "جلب الأغلفة المفقودة")
                )
            )
        )
    }

    // ---- سجل الاستئناف بعد موت العملية ----

    @Test
    fun `pending task encode decode round trips uri params`() {
        val task = PendingBackgroundTask(
            "import_files",
            listOf(
                "قائمتي",
                "content://com.android.externalstorage.documents/tree/primary%3AMusic",
                "content://media/external/audio/media/42"
            )
        )
        assertEquals(task, PendingBackgroundTask.decode(task.encode()))
        assertEquals(
            PendingBackgroundTask("mediastore_scan"),
            PendingBackgroundTask.decode("mediastore_scan")
        )
        assertNull(PendingBackgroundTask.decode(""))
        assertNull(PendingBackgroundTask.decode("   "))
    }

    // ---- إشعار مسح البصمة لا يُخنق ----

    @Test
    fun `scan notification updates only when percent changes`() {
        // لقطة علي: 1 من 1438 — لا تحديث إشعار لكل مقطع.
        assertFalse(shouldUpdateScanNotification(1, 1438))
        assertFalse(shouldUpdateScanNotification(2, 1438))
        // أول مقطع يغيّر النسبة من 0 إلى 1 يحدّث.
        assertTrue(shouldUpdateScanNotification(15, 1438))
        // آخر مقطع يحدّث دائماً، وإجمالي مجهول أبداً.
        assertTrue(shouldUpdateScanNotification(1438, 1438))
        assertFalse(shouldUpdateScanNotification(1, 0))
        assertTrue(shouldUpdateScanNotification(1, 3))
        assertTrue(shouldUpdateScanNotification(2, 3))
        assertFalse(shouldUpdateScanNotification(2, 1000))
    }

    // ---- استئناف تنزيل التحديث من الجزئي ----

    @Test
    fun `update resume decision appends only on partial content`() {
        assertEquals(
            UpdateDownloader.ResumeDecision.APPEND,
            UpdateDownloader.resumeDecision(1_000_000L, 206)
        )
        assertEquals(
            UpdateDownloader.ResumeDecision.RESTART,
            UpdateDownloader.resumeDecision(1_000_000L, 200)
        )
        assertEquals(
            UpdateDownloader.ResumeDecision.FAIL,
            UpdateDownloader.resumeDecision(1_000_000L, 416)
        )
        assertEquals(
            UpdateDownloader.ResumeDecision.FAIL,
            UpdateDownloader.resumeDecision(1_000_000L, 500)
        )
        assertEquals(
            UpdateDownloader.ResumeDecision.RESTART,
            UpdateDownloader.resumeDecision(0L, 200)
        )
        assertEquals("bytes=1000000-", UpdateDownloader.rangeHeader(1_000_000L))
        assertNull(UpdateDownloader.rangeHeader(0L))
    }

    // ---- مشغّل المهام الخلفية ----

    @Test
    fun `long task registers progress pending and dedups by id`() {
        val gate = CompletableDeferred<Unit>()
        val runs = AtomicInteger(0)
        val pending = PendingBackgroundTask(
            "import_folder", listOf("content://tree/test21f")
        )
        val job = BackgroundTasks.launch(
            context = context,
            id = "test21f_task",
            title = "مهمة اختبار",
            pending = pending
        ) { report ->
            runs.incrementAndGet()
            report(3, 10)
            gate.await()
            report(10, 10)
        }
        // سجل الاستئناف مكتوب قبل اكتمال المهمة: موت
        // العملية الآن يعيد إطلاقها عند الإقلاع.
        assertTrue(
            BackgroundTasks.pendingTasks(context).contains(pending)
        )
        // إطلاق ثانٍ بالمعرّف نفسه يعيد الجاري لا يكرره.
        val again = BackgroundTasks.launch(
            context = context,
            id = "test21f_task",
            title = "مهمة اختبار"
        ) { runs.incrementAndGet() }
        assertSame(job, again)
        assertTrue(BackgroundTasks.isRunning("test21f_task"))

        gate.complete(Unit)
        runBlocking { withTimeout(10_000) { job.join() } }

        assertEquals(1, runs.get())
        assertFalse(BackgroundTasks.isRunning("test21f_task"))
        // انتهت: سجلها مُحي فلا تُعاد عند الإقلاع.
        assertFalse(
            BackgroundTasks.pendingTasks(context).contains(pending)
        )
        assertTrue(
            BackgroundTasks.tasks.value.none { it.id == "test21f_task" }
        )
    }

    @Test
    fun `detached work runs on app scope to completion`() {
        val done = AtomicInteger(0)
        val job = BackgroundTasks.launchDetached {
            done.incrementAndGet()
        }
        runBlocking { withTimeout(10_000) { job.join() } }
        assertEquals(1, done.get())
    }
}
