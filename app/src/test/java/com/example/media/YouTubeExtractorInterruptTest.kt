package com.example.media

import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * انحدار كراش InterruptedException المثبت من قسم الكراشات
 * (3 مرات على 1.0.78/1.0.79، آخرها 2026-12-27 20:53 دمشق):
 * ReentrantLock.lockInterruptibly ← LinkedBlockingQueue.put
 * ← extractYouTubeVideo$lambda (YouTubeExtractor.kt:427)
 * ← Thread.run. عند فوز عميل تُقاطع بقية الخيوط، وخيط يضع
 * نتيجته أثناء المقاطعة كان يرمي استثناء غير ملتقط فينهي
 * العملية. المقاطعة إلغاء مقصود: خروج صامت بلا نتيجة،
 * بلا انهيار، مع إعادة علم المقاطعة.
 */
class YouTubeExtractorInterruptTest {

    private fun resolved() = PlatformMediaOutcome.Resolved(emptyList(), "عنوان")

    /** يشغّل عاملاً في خيط ويلتقط نتيجته وعلمه وأي انهيار غير ملتقط. */
    private class WorkerRun(
        val thread: Thread,
        val putResult: AtomicReference<Boolean?>,
        val interruptFlagAfter: AtomicBoolean,
        val uncaught: AtomicReference<Throwable?>
    )

    private fun startWorker(
        index: Int,
        staggerMs: Long,
        results: java.util.concurrent.BlockingQueue<PlatformMediaOutcome>,
        tryClient: () -> PlatformMediaOutcome
    ): WorkerRun {
        val putResult = AtomicReference<Boolean?>(null)
        val flagAfter = AtomicBoolean(false)
        val uncaught = AtomicReference<Throwable?>(null)
        val thread = Thread {
            putResult.set(runYouTubeClientWorker(index, staggerMs, results, tryClient))
            flagAfter.set(Thread.currentThread().isInterrupted)
        }
        thread.isDaemon = true
        thread.setUncaughtExceptionHandler { _, e -> uncaught.set(e) }
        thread.start()
        return WorkerRun(thread, putResult, flagAfter, uncaught)
    }

    @Test
    fun `interrupt during put on a full queue exits silently with no result`() {
        val sentinel = PlatformMediaOutcome.Failed(PlatformFailureKind.NETWORK_FAILURE)
        val queue = ArrayBlockingQueue<PlatformMediaOutcome>(1)
        queue.put(sentinel)
        val run = startWorker(0, 0L, queue) { resolved() }
        // انتظر حتى يحجب العامل فعلاً داخل put على الطابور الممتلئ.
        val deadline = System.currentTimeMillis() + 5_000
        while (run.thread.state != Thread.State.WAITING &&
            System.currentTimeMillis() < deadline
        ) {
            Thread.sleep(5)
        }
        assertEquals(Thread.State.WAITING, run.thread.state)
        run.thread.interrupt()
        run.thread.join(5_000)
        assertFalse("العامل لم يخرج بعد المقاطعة", run.thread.isAlive)
        assertNull("انهيار غير ملتقط: ${run.uncaught.get()}", run.uncaught.get())
        assertEquals(false, run.putResult.get())
        assertTrue("علم المقاطعة يجب أن يُعاد", run.interruptFlagAfter.get())
        assertEquals(1, queue.size)
        assertEquals(sentinel, queue.peek())
    }

    @Test
    fun `interrupt flag set while client works means no result is put`() {
        // مسار الكراش الأصلي بالضبط: العميل أنهى عمله والعلم
        // مضبوط (فاز عميل آخر فقاطعه)، ثم كان يضع نتيجته.
        val queue = LinkedBlockingQueue<PlatformMediaOutcome>()
        val run = startWorker(0, 0L, queue) {
            Thread.currentThread().interrupt()
            resolved()
        }
        run.thread.join(5_000)
        assertFalse(run.thread.isAlive)
        assertNull("انهيار غير ملتقط: ${run.uncaught.get()}", run.uncaught.get())
        assertEquals(false, run.putResult.get())
        assertTrue(run.interruptFlagAfter.get())
        assertTrue("لا نتيجة بعد الإلغاء", queue.isEmpty())
    }

    @Test
    fun `interrupted exception from client work exits silently`() {
        val queue = LinkedBlockingQueue<PlatformMediaOutcome>()
        val run = startWorker(0, 0L, queue) { throw InterruptedException() }
        run.thread.join(5_000)
        assertFalse(run.thread.isAlive)
        assertNull(run.uncaught.get())
        assertEquals(false, run.putResult.get())
        assertTrue(run.interruptFlagAfter.get())
        assertTrue(queue.isEmpty())
    }

    @Test
    fun `interrupt during staggered sleep never starts the client`() {
        val queue = LinkedBlockingQueue<PlatformMediaOutcome>()
        val clientStarted = AtomicBoolean(false)
        val run = startWorker(1, 60_000L, queue) {
            clientStarted.set(true)
            resolved()
        }
        Thread.sleep(100)
        run.thread.interrupt()
        run.thread.join(5_000)
        assertFalse(run.thread.isAlive)
        assertNull(run.uncaught.get())
        assertFalse(clientStarted.get())
        assertEquals(false, run.putResult.get())
        assertTrue(run.interruptFlagAfter.get())
        assertTrue(queue.isEmpty())
    }

    @Test
    fun `normal worker puts its result and client crash becomes classified failure`() {
        val queue = LinkedBlockingQueue<PlatformMediaOutcome>()
        val ok = startWorker(0, 0L, queue) { resolved() }
        ok.thread.join(5_000)
        assertEquals(true, ok.putResult.get())
        assertFalse(ok.interruptFlagAfter.get())
        assertTrue(queue.poll() is PlatformMediaOutcome.Resolved)

        // استثناء غير متوقع من عميل: فشل مصنَّف يوضع بدل
        // موت الخيط وعلوق المستقبِل منتظراً نتيجة لن تأتي.
        val crashed = startWorker(0, 0L, queue) { throw IllegalStateException("boom") }
        crashed.thread.join(5_000)
        assertNull(crashed.uncaught.get())
        assertEquals(true, crashed.putResult.get())
        val outcome = queue.poll()
        assertTrue(outcome is PlatformMediaOutcome.Failed)
        assertEquals(
            PlatformFailureKind.NETWORK_FAILURE,
            (outcome as PlatformMediaOutcome.Failed).kind
        )
    }

    @Test
    fun `caller interrupted during take returns best failure and stops workers`() {
        val uncaught = AtomicReference<Throwable?>(null)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> uncaught.set(e) }
        try {
            val entered = CountDownLatch(1)
            val workerExited = CountDownLatch(1)
            val result = AtomicReference<PlatformMediaOutcome?>(null)
            val flagAfter = AtomicBoolean(false)
            val caller = Thread {
                result.set(
                    raceYouTubeClients(
                        clientCount = 1,
                        staggerMs = 0L,
                        terminal = emptySet()
                    ) {
                        entered.countDown()
                        try {
                            CountDownLatch(1).await()
                            resolved()
                        } finally {
                            workerExited.countDown()
                        }
                    }
                )
                flagAfter.set(Thread.currentThread().isInterrupted)
            }
            caller.isDaemon = true
            caller.start()
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            Thread.sleep(100)
            caller.interrupt()
            caller.join(5_000)
            assertFalse("المستدعي لم يخرج بعد المقاطعة", caller.isAlive)
            val outcome = result.get()
            assertTrue(outcome is PlatformMediaOutcome.Failed)
            assertEquals(
                PlatformFailureKind.NETWORK_FAILURE,
                (outcome as PlatformMediaOutcome.Failed).kind
            )
            assertTrue("علم مقاطعة المستدعي يجب أن يُعاد", flagAfter.get())
            assertTrue(
                "العامل لم يتوقف بعد مقاطعته",
                workerExited.await(5, TimeUnit.SECONDS)
            )
            Thread.sleep(200)
            assertNull("انهيار غير ملتقط: ${uncaught.get()}", uncaught.get())
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(previous)
        }
    }

    @Test
    fun `winner interrupts loser which then returns without crashing`() {
        val uncaught = AtomicReference<Throwable?>(null)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> uncaught.set(e) }
        try {
            val loserEntered = CountDownLatch(1)
            val releaseLoser = CountDownLatch(1)
            val loserFinished = CountDownLatch(1)
            val loserSawInterrupt = AtomicBoolean(false)
            val outcome = raceYouTubeClients(
                clientCount = 2,
                staggerMs = 0L,
                terminal = emptySet()
            ) { index ->
                if (index == 0) {
                    loserEntered.await(5, TimeUnit.SECONDS)
                    resolved()
                } else {
                    loserEntered.countDown()
                    try {
                        releaseLoser.await()
                    } catch (_: InterruptedException) {
                        // مثل postPlatformJson بعد الإصلاح: العلم
                        // يُعاد، ثم يعود العميل بنتيجة متأخرة.
                        loserSawInterrupt.set(true)
                        Thread.currentThread().interrupt()
                        while (releaseLoser.count > 0) Thread.yield()
                    } finally {
                        loserFinished.countDown()
                    }
                    PlatformMediaOutcome.Failed(PlatformFailureKind.PLATFORM_BLOCKED)
                }
            }
            assertTrue(outcome is PlatformMediaOutcome.Resolved)
            // الفائز قاطع الخاسر؛ حرّره الآن ليعود بنتيجته
            // المتأخرة والعلم مضبوط — كان هذا هو الكراش.
            releaseLoser.countDown()
            assertTrue(loserFinished.await(5, TimeUnit.SECONDS))
            Thread.sleep(300)
            assertTrue(loserSawInterrupt.get())
            assertNull("انهيار غير ملتقط: ${uncaught.get()}", uncaught.get())
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(previous)
        }
    }

    @Test
    fun `race without winner returns the most precise failure`() {
        val outcome = raceYouTubeClients(
            clientCount = 2,
            staggerMs = 0L,
            terminal = setOf(PlatformFailureKind.NO_VIDEO_FOUND)
        ) { index ->
            if (index == 0) {
                PlatformMediaOutcome.Failed(PlatformFailureKind.NETWORK_FAILURE)
            } else {
                PlatformMediaOutcome.Failed(PlatformFailureKind.PLATFORM_BLOCKED)
            }
        }
        assertTrue(outcome is PlatformMediaOutcome.Failed)
        assertEquals(
            PlatformFailureKind.PLATFORM_BLOCKED,
            (outcome as PlatformMediaOutcome.Failed).kind
        )
    }
}
