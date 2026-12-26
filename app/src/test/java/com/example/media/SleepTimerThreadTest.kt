package com.example.media

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/**
 * انحدار كراش مؤقّت النوم 2026-12-26 (مهمة 2970):
 * عدّاد المؤقّت كان يعمل على نطاق الخدمة الخلفي
 * (Dispatchers.Default) وخطوة التلاشي الأولى تلمس
 * exoPlayer.volume من خيط خلفي، فيرمي Media3 استثناء
 * «accessed on the wrong thread» وينهي العملية صامتاً —
 * مؤكد بسجل FATAL في ثلاث دورات كاملة على جهاز حقيقي.
 *
 * هنا نطاق خلفي حقيقي كما في الخدمة، وموزّع مشغّل
 * بخيط واحد مسمّى يحاكي خيط التطبيق الرئيسي: كل لمس
 * للمشغّل (قراءة صوت، خطوة تلاشٍ، إيقاف انتهاء) يجب
 * أن يقع على خيط المشغّل وحده في ثلاث دورات كاملة،
 * وأي استثناء في العدّاد يظهر فشلاً لا خروجاً صامتاً.
 * الساعة مزيفة تتقدم قفزاً حتى لا تنتظر الدورة دقيقة
 * حقيقية؛ نبضة delay الحقيقية ثانية واحدة كل دورة.
 */
class SleepTimerThreadTest {

    private val playerExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "player-main")
    }
    private val playerDispatcher =
        playerExecutor.asCoroutineDispatcher()
    private val backgroundScope =
        CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After
    fun tearDown() {
        SleepTimerManager.detach()
        backgroundScope.cancel()
        playerDispatcher.close()
    }

    private fun await(description: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!condition()) {
            assertTrue(
                "timeout waiting for $description",
                System.currentTimeMillis() < deadline
            )
            Thread.sleep(25)
        }
    }

    @Test
    fun `fade and expire touch player only on player thread in three cycles`() {
        val touchThreads = CopyOnWriteArrayList<String>()
        val volumes = CopyOnWriteArrayList<Float>()
        var fakeNow = 0L
        var expireCount = 0

        SleepTimerManager.detach()
        SleepTimerManager.attach(
            scope = backgroundScope,
            onExpire = {
                touchThreads.add(Thread.currentThread().name)
                expireCount++
            },
            onFadeVolume = { volume ->
                touchThreads.add(Thread.currentThread().name)
                volumes.add(volume)
            },
            getCurrentVolume = {
                touchThreads.add(Thread.currentThread().name)
                0.5f
            },
            nowMs = { fakeNow },
            playerDispatcher = playerDispatcher
        )

        repeat(3) { cycle ->
            fakeNow = cycle * 120_000L
            val volumesBefore = volumes.size
            SleepTimerManager.start(1, fadeOut = true)
            // قفزة داخل نافذة التلاشي (متبقٍّ 15 ثانية):
            // الخطوة التالية بعد نبضة ثانية تقرأ الصوت
            // وتخفضه — هنا كان الكراش على الخيط الخلفي.
            fakeNow += 45_000L
            await("fade step cycle $cycle") {
                volumes.size > volumesBefore
            }
            assertTrue(
                "fade volume cycle $cycle: ${volumes.last()}",
                volumes.last() < 0.5f
            )
            // تجاوز الموعد: إيقاف الانتهاء واستعادة
            // الصوت على خيط المشغّل أيضاً.
            fakeNow += 20_000L
            await("expire cycle $cycle") {
                expireCount == cycle + 1
            }
            assertEquals(
                SleepTimerMode.OFF, SleepTimerManager.mode.value
            )
        }

        assertTrue(
            "player touched from wrong threads: $touchThreads",
            touchThreads.isNotEmpty() &&
                touchThreads.all { it.startsWith("player-main") }
        )
    }

    @Test
    fun `cancel during fade restores saved volume and stops countdown`() {
        val volumes = CopyOnWriteArrayList<Float>()
        var fakeNow = 0L
        var expireCount = 0

        SleepTimerManager.detach()
        SleepTimerManager.attach(
            scope = backgroundScope,
            onExpire = { expireCount++ },
            onFadeVolume = { volumes.add(it) },
            getCurrentVolume = { 0.5f },
            nowMs = { fakeNow },
            playerDispatcher = playerDispatcher
        )

        SleepTimerManager.start(1, fadeOut = true)
        fakeNow = 50_000L
        await("fade step") { volumes.isNotEmpty() }
        assertTrue(volumes.last() < 0.5f)

        // إلغاء وسط الخفوت يعيد مستوى ما قبل التلاشي
        // نفسه (0.5 لا 1.0) ولا انتهاء بعده.
        SleepTimerManager.cancel()
        assertEquals(0.5f, volumes.last(), 0.001f)
        fakeNow = 120_000L
        Thread.sleep(1_200)
        assertEquals(0, expireCount)
        assertEquals(
            SleepTimerMode.OFF, SleepTimerManager.mode.value
        )
    }

    @Test
    fun `production wiring pins countdown to main thread`() {
        // حارس مصدر: ربط الخدمة يمرّر الرئيسي صراحة،
        // والافتراضي في المدير هو الرئيسي لا نطاق
        // الخدمة الخلفي — عودة أيٍّ منهما للخلفي تعيد
        // الكراش نفسه.
        val service = File(
            "src/main/java/com/example/media/PlaybackService.kt"
        ).readText()
        assertTrue(
            service.contains(
                "playerDispatcher = Dispatchers.Main.immediate"
            )
        )
        val manager = File(
            "src/main/java/com/example/media/SleepTimerManager.kt"
        ).readText()
        assertTrue(
            manager.contains("?: Dispatchers.Main.immediate")
        )
        assertTrue(
            manager.contains("scope.launch(dispatcher)")
        )
    }
}
