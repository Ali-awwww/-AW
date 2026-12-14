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

/**
 * الجولة 31 (حزمة A) — مهام الخلفية: إبلاغ تقدم
 * متأخر من مهمة انتهت لا يلوّث مهمة أحدث بالمعرّف
 * نفسه، وسجل استئناف تالف لا يبقى يُفحص عند كل
 * إقلاع للأبد.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ContinuousRound31aBackgroundTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun `late progress report does not pollute the newer task`() {
        var lateReport: ((Int, Int) -> Unit)? = null
        val first = BackgroundTasks.launch(
            context = context,
            id = "test31a_late_report",
            title = "مهمة أولى"
        ) { report ->
            lateReport = report
            report(10, 100)
        }
        runBlocking { withTimeout(10_000) { first.join() } }

        val gate = CompletableDeferred<Unit>()
        val second = BackgroundTasks.launch(
            context = context,
            id = "test31a_late_report",
            title = "مهمة أحدث"
        ) { report ->
            report(5, 100)
            gate.await()
        }
        // انتظر إبلاغ الأحدث نفسه قبل الإبلاغ المتأخر.
        runBlocking {
            withTimeout(10_000) {
                while (BackgroundTasks.tasks.value
                        .firstOrNull {
                            it.id == "test31a_late_report"
                        }?.done != 5
                ) {
                    kotlinx.coroutines.delay(10)
                }
            }
        }
        // إبلاغ من طفل متأخر للمهمة المنتهية:
        // لا يمسّ تقدم الأحدث ولا علامة مائها.
        lateReport?.invoke(90, 100)
        val shown = BackgroundTasks.tasks.value
            .firstOrNull { it.id == "test31a_late_report" }
        assertEquals(5, shown?.done)
        gate.complete(Unit)
        runBlocking { withTimeout(10_000) { second.join() } }
    }

    @Test
    fun `corrupt pending entries are pruned not rescanned forever`() {
        val pending = PendingBackgroundTask(
            "import_folder", listOf("content://tree/test31a_valid")
        )
        val prefs = context.getSharedPreferences(
            "background_tasks_prefs", Context.MODE_PRIVATE
        )
        prefs.edit()
            .putStringSet(
                "pending_tasks",
                setOf("", "   ", pending.encode())
            )
            .commit()
        assertTrue(
            BackgroundTasks.pendingTasks(context).contains(pending)
        )
        val raw = prefs.getStringSet("pending_tasks", emptySet())
            .orEmpty()
        assertFalse("" in raw)
        assertFalse("   " in raw)
        assertTrue(pending.encode() in raw)
        BackgroundTasks.clearPendingTask(context, pending)
    }
}
