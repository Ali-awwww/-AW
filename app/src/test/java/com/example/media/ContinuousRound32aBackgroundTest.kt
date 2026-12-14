package com.example.media

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * الجولة 32 (حزمة A) — مهام الخلفية: عمل منفصل
 * يرمي لا يُسقط العملية، وإبلاغ تقدم يتجاوز إجماليه
 * (إجمالي تقلّص أثناء العمل) لا يعرض «150 من 100».
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ContinuousRound32aBackgroundTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun `detached failure does not crash the process`() {
        val job = BackgroundTasks.launchDetached {
            throw IllegalStateException("عطل مصغّر")
        }
        runBlocking { withTimeout(10_000) { job.join() } }
        // إكمال طبيعي بعد احتواء الفشل، لا إكمال
        // استثنائي يصل معالج الأعطال غير الملتقطة.
        assertFalse(job.isCancelled)
    }

    @Test
    fun `progress beyond total is shown clamped`() {
        val gate = CompletableDeferred<Unit>()
        val job = BackgroundTasks.launch(
            context = context,
            id = "test32a_progress_clamp",
            title = "مهمة تقدم"
        ) { report ->
            report(150, 100)
            gate.await()
        }
        runBlocking {
            withTimeout(10_000) {
                while (BackgroundTasks.tasks.value
                        .firstOrNull {
                            it.id == "test32a_progress_clamp"
                        }?.total != 100
                ) {
                    kotlinx.coroutines.delay(10)
                }
            }
        }
        val shown = BackgroundTasks.tasks.value
            .firstOrNull { it.id == "test32a_progress_clamp" }
        assertEquals(100, shown?.done)
        assertEquals(100, shown?.percent)
        gate.complete(Unit)
        runBlocking { withTimeout(10_000) { job.join() } }
    }
}
