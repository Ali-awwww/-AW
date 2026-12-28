package com.example.media

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import kotlin.coroutines.CoroutineContext

/**
 * دفعة 5 (لقطة علي 2026-12-27): إشعار «مشغل AW يعمل
 * في الخلفية — قراءة حالات واتساب… 100% (100 من 100)»
 * بقي عالقاً بعد الاكتمال، وإشعارا فشل HTTP 403
 * مكرران للتحميل نفسه. هنا: اكتمال/فشل/إلغاء مهمة
 * خلفية يزيل إشعار تقدمها صراحة، وبدء خدمة بسجل
 * فارغ لا يترك إشعاراً، وفشلان للتحميل نفسه إشعار
 * واحد محدَّث بزر إعادة محاولة، وتحميلان مختلفان
 * إشعاران، والاكتمال يحلّ محل فشل سابق.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Batch5NotifTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext<Application>()

    private val manager: NotificationManager
        get() = context.getSystemService(
            Context.NOTIFICATION_SERVICE
        ) as NotificationManager

    private fun postedProgressNotifications() =
        manager.activeNotifications.filter {
            it.id == BackgroundTasks.NOTIFICATION_ID && it.tag == null
        }

    /** نشر إشعار تقدم كما تنشره الخدمة الأمامية. */
    private fun postProgressNotification() {
        manager.createNotificationChannel(
            NotificationChannel(
                BackgroundTasks.CHANNEL_ID,
                "العمليات في الخلفية",
                NotificationManager.IMPORTANCE_LOW
            )
        )
        manager.notify(
            BackgroundTasks.NOTIFICATION_ID,
            NotificationCompat.Builder(
                context, BackgroundTasks.CHANNEL_ID
            )
                .setContentTitle("مشغل AW يعمل في الخلفية")
                .setContentText(
                    "قراءة حالات واتساب… 100% (100 من 100)"
                )
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setOngoing(true)
                .setProgress(100, 100, false)
                .build()
        )
        assertEquals(1, postedProgressNotifications().size)
    }

    private fun join(job: kotlinx.coroutines.Job) {
        runBlocking { withTimeout(10_000) { job.join() } }
    }

    @Test
    fun `completion removes the progress notification`() {
        postProgressNotification()
        val job = BackgroundTasks.launch(
            context = context,
            id = "batch5_notif_complete",
            title = "قراءة حالات واتساب"
        ) { report -> report(100, 100) }
        join(job)
        assertTrue(
            BackgroundTasks.tasks.value.none {
                it.id == "batch5_notif_complete"
            }
        )
        assertTrue(postedProgressNotifications().isEmpty())
    }

    @Test
    fun `failure removes the progress notification`() {
        postProgressNotification()
        val job = BackgroundTasks.launch(
            context = context,
            id = "batch5_notif_failure",
            title = "قراءة حالات واتساب"
        ) { report ->
            report(100, 100)
            throw IllegalStateException("boom")
        }
        join(job)
        assertTrue(postedProgressNotifications().isEmpty())
    }

    @Test
    fun `cancellation removes the progress notification`() {
        val gate = CompletableDeferred<Unit>()
        val job = BackgroundTasks.launch(
            context = context,
            id = "batch5_notif_cancel",
            title = "قراءة حالات واتساب"
        ) { report ->
            report(100, 100)
            gate.await()
        }
        runBlocking {
            withTimeout(10_000) {
                while (BackgroundTasks.tasks.value.none {
                        it.id == "batch5_notif_cancel" &&
                            it.done == 100
                    }
                ) {
                    kotlinx.coroutines.delay(10)
                }
            }
        }
        postProgressNotification()
        job.cancel()
        join(job)
        assertTrue(
            BackgroundTasks.tasks.value.none {
                it.id == "batch5_notif_cancel"
            }
        )
        assertTrue(postedProgressNotifications().isEmpty())
    }

    @Test
    fun `cancel before body starts still removes entry and notification`() {
        // موزّع مشغول يضع العمل في طابور ولا ينفّذه
        // بعد: الجسم لا يبدأ، فـfinally الجسم لا
        // يُنفَّذ عند الإلغاء — الإنهاء يجب أن يأتي
        // من invokeOnCompletion حين يصل دوره في
        // الطابور. (موزّع يسقط العمل نهائياً لا يوجد
        // في الإنتاج، وعملُه لا يكتمل أبداً أصلاً.)
        val queued = mutableListOf<Runnable>()
        val neverRuns = object : CoroutineDispatcher() {
            override fun dispatch(
                context: CoroutineContext,
                block: Runnable
            ) {
                queued += block
            }
        }
        val job = BackgroundTasks.launch(
            context = context,
            id = "batch5_notif_cancel_early",
            title = "قراءة حالات واتساب",
            dispatcher = neverRuns
        ) { }
        assertTrue(
            BackgroundTasks.tasks.value.any {
                it.id == "batch5_notif_cancel_early"
            }
        )
        postProgressNotification()
        job.cancel()
        // دور الطابور وصل أخيراً: العمل الملغي يُستأنف
        // باستثناء الإلغاء دون أن يبدأ الجسم.
        queued.forEach { it.run() }
        join(job)
        assertTrue(
            BackgroundTasks.tasks.value.none {
                it.id == "batch5_notif_cancel_early"
            }
        )
        assertTrue(postedProgressNotifications().isEmpty())
    }

    @Test
    fun `service started with empty registry removes notification and stops`() {
        assertTrue(BackgroundTasks.tasks.value.isEmpty())
        postProgressNotification()
        val controller = Robolectric.buildService(
            BackgroundTaskService::class.java
        ).create()
        controller.startCommand(0, 7)
        assertTrue(postedProgressNotifications().isEmpty())
        assertTrue(
            Shadows.shadowOf(controller.get()).isStoppedBySelf
        )
        controller.destroy()
    }

    private fun terminalNotifications(downloadId: String) =
        manager.activeNotifications.filter {
            it.tag == downloadTerminalNotificationTag(downloadId) &&
                it.id == DOWNLOAD_TERMINAL_NOTIFICATION_ID
        }

    @Test
    fun `two failures of same download are one updated notification with retry`() {
        postDownloadFailureNotification(
            context, "batch5-dl-403", "النبأ العظيم.mp3",
            "خطأ من الخادم: HTTP 403"
        )
        postDownloadFailureNotification(
            context, "batch5-dl-403", "النبأ العظيم.mp3",
            "خطأ من الخادم: HTTP 403 (محاولة ثانية)"
        )
        val posted = terminalNotifications("batch5-dl-403")
        assertEquals(1, posted.size)
        val notification = posted.single().notification
        assertEquals(
            "خطأ من الخادم: HTTP 403 (محاولة ثانية)",
            notification.extras
                .getCharSequence(Notification.EXTRA_TEXT)
                ?.toString()
        )
        // زر إعادة محاولة من الإشعار نفسه، بمعرّف التحميل.
        assertEquals(1, notification.actions.size)
        assertEquals(
            "إعادة المحاولة",
            notification.actions[0].title.toString()
        )
        val retryIntent = Shadows.shadowOf(
            notification.actions[0].actionIntent
        ).savedIntent
        assertEquals(
            "batch5-dl-403",
            retryIntent.getStringExtra(
                DownloadWorker.EXTRA_RETRY_DOWNLOAD_ID
            )
        )
        // قابل للإزالة لا دائم.
        assertTrue(
            notification.flags and
                Notification.FLAG_AUTO_CANCEL != 0
        )
        assertTrue(
            notification.flags and
                Notification.FLAG_ONGOING_EVENT == 0
        )
    }

    @Test
    fun `failures of two different downloads are two notifications`() {
        postDownloadFailureNotification(
            context, "batch5-dl-a", "a.mp3", "HTTP 403"
        )
        postDownloadFailureNotification(
            context, "batch5-dl-b", "b.mp3", "HTTP 403"
        )
        assertEquals(1, terminalNotifications("batch5-dl-a").size)
        assertEquals(1, terminalNotifications("batch5-dl-b").size)
    }

    @Test
    fun `completion replaces earlier failure of same download`() {
        postDownloadFailureNotification(
            context, "batch5-dl-ok", "c.mp3", "HTTP 403"
        )
        postDownloadCompletionNotification(
            context, "batch5-dl-ok", "c.mp3",
            "content://media/external/audio/media/1"
        )
        val posted = terminalNotifications("batch5-dl-ok")
        assertEquals(1, posted.size)
        assertEquals(
            "اكتمل التحميل",
            posted.single().notification.extras
                .getCharSequence(Notification.EXTRA_TITLE)
                ?.toString()
        )
    }
}
