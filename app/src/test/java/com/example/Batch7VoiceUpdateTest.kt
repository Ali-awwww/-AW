package com.example

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ExistingWorkPolicy
import com.example.media.BackgroundTasks
import com.example.media.IncrementalScanFate
import com.example.media.PendingBackgroundTask
import com.example.media.TrackVoiceprint
import com.example.media.VOICEPRINT_DIM
import com.example.media.backgroundTaskFailureNotificationTag
import com.example.media.isolatedItemFailureFate
import com.example.media.toEntity
import com.example.ui.screens.NewPersonNameVerdict
import com.example.ui.screens.newPersonNameVerdict
import com.example.util.UpdateDownloadWorker
import com.example.util.UpdateDownloader
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * دفعة 7 (بنود كونان 1561، 1562، 1564، 1611، 1673،
 * 1674، 1986): بصمة ببُعد خاطئ، عزل استثناء التزايدي،
 * «شخص جديد» باسم المصدر، إيقاف تنزيل التحديث ثم
 * بدؤه فوراً، إيقاف خدمة المهام عن مهمة جديدة،
 * وتصادم إشعارات فشل المهام الخلفية.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Batch7VoiceUpdateTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext<Application>()

    // ---- 1561: بصمة ببُعد خاطئ لا تُخزَّن ناجحة ----

    @Test
    fun `wrong dimension voiceprint is stored as honest failure`() {
        val wrong = TrackVoiceprint(
            trackKey = "k1",
            embedding = FloatArray(64) { 0.5f },
            quality = 0.9f
        ).toEntity("fp", "model", 1L)
        assertNull(wrong.embedding)
        assertEquals(0f, wrong.quality, 0f)
        assertNotNull(wrong.failureReason)

        val valid = TrackVoiceprint(
            trackKey = "k2",
            embedding = FloatArray(VOICEPRINT_DIM) { 0.5f },
            quality = 0.9f
        ).toEntity("fp", "model", 1L)
        assertNotNull(valid.embedding)
        assertEquals(VOICEPRINT_DIM * 2, valid.embedding!!.size)
        assertEquals(0.9f, valid.quality, 0.001f)
        assertNull(valid.failureReason)
    }

    // ---- 1562: عزل استثناء التزايدي لا نجاح صامت ----

    @Test
    fun `isolated incremental failure retries then falls back`() {
        assertEquals(
            IncrementalScanFate.RETRY,
            isolatedItemFailureFate(
                isIncremental = true,
                isolatedItemFailures = 1,
                runAttemptCount = 0
            )
        )
        assertEquals(
            IncrementalScanFate.FULL_SCAN_FALLBACK,
            isolatedItemFailureFate(
                isIncremental = true,
                isolatedItemFailures = 1,
                runAttemptCount = 7
            )
        )
        // المسح الكامل: العزل يكفي وخطة التالي تعيد
        // المقطع، فلا مصير إضافي.
        assertNull(
            isolatedItemFailureFate(
                isIncremental = false,
                isolatedItemFailures = 2,
                runAttemptCount = 0
            )
        )
        assertNull(
            isolatedItemFailureFate(
                isIncremental = true,
                isolatedItemFailures = 0,
                runAttemptCount = 0
            )
        )
    }

    // ---- 1564: «شخص جديد» باسم المصدر مرفوض ----

    @Test
    fun `new person name matching source or existing is rejected`() {
        // دمج: اسم المجلد نفسه، ولو بلقب يزيله التوحيد.
        assertEquals(
            NewPersonNameVerdict.SAME_AS_SOURCE,
            newPersonNameVerdict(
                name = "الشيخ سمير مصطفى",
                sourceName = "سمير مصطفى",
                persons = listOf("مشاري العفاسي")
            )
        )
        // نقل: اسم الشخص الحالي نفسه.
        assertEquals(
            NewPersonNameVerdict.SAME_AS_SOURCE,
            newPersonNameVerdict(
                name = " سمير مصطفى ",
                sourceName = "سمير مصطفى",
                persons = emptyList()
            )
        )
        assertEquals(
            NewPersonNameVerdict.EXISTING,
            newPersonNameVerdict(
                name = "مشاري العفاسي",
                sourceName = "سمير مصطفى",
                persons = listOf("مشاري العفاسي")
            )
        )
        assertEquals(
            NewPersonNameVerdict.OK,
            newPersonNameVerdict(
                name = "اسم جديد فعلاً",
                sourceName = "سمير مصطفى",
                persons = listOf("مشاري العفاسي")
            )
        )
        assertEquals(
            NewPersonNameVerdict.BLANK,
            newPersonNameVerdict(
                name = "  ",
                sourceName = "سمير مصطفى",
                persons = emptyList()
            )
        )
        // المنتقيان في الإنتاج يمرران اسم المصدر فعلاً.
        val source = File(
            "src/main/java/com/example/ui/screens/" +
                "PersonFolderScreen.kt"
        ).readText()
        assertTrue(source.contains("sourceName = group.name"))
        assertTrue(source.contains("sourceName = moveFromName"))
    }

    // ---- 1611: إيقاف ثم بدء فوري لا يُسقَط بـKEEP ----

    @Test
    fun `update download enqueue replaces cancelled work`() {
        assertEquals(
            ExistingWorkPolicy.REPLACE,
            UpdateDownloadWorker.ENQUEUE_POLICY
        )
        val source = File(
            "src/main/java/com/example/util/" +
                "UpdateDownloadWorker.kt"
        ).readText()
        assertTrue(
            source.contains("UNIQUE_WORK, ENQUEUE_POLICY, request")
        )
        assertFalse(source.contains("ExistingWorkPolicy.KEEP"))
    }

    // ---- 1986: إيقاف تنزيل التحديث لا يتحول فشلاً/إشعاراً ----

    @Test
    fun `cancel during update progress is not failure`() =
        runBlocking {
            val version = "9.9.9"
            val progressStarted = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            UpdateDownloader.setStateForTest(
                UpdateDownloader.State.Downloading(0L, -1L, version)
            )
            // تركيب مسار الإنتاج نفسه: غلاف download حول
            // تصنيف كتلة IO، والتقدم جارٍ حين يلغي المستخدم.
            val job = async {
                UpdateDownloader
                    .runDownloadCatchingCancellation(version) {
                        val result =
                            UpdateDownloader.downloadIoResult {
                                UpdateDownloader.setStateForTest(
                                    UpdateDownloader.State
                                        .Downloading(
                                            1024L, 4096L, version
                                        )
                                )
                                progressStarted.complete(Unit)
                                gate.await()
                                UpdateDownloader.State
                                    .ReadyToInstall(
                                        File("unused.apk"), version
                                    )
                            }
                        // downloadInternal يكتب النتيجة فوق
                        // الحالة — الإلغاء لا يجب أن يصل هنا
                        // بنتيجة Failed تدهس Idle.
                        UpdateDownloader.setStateForTest(result)
                    }
            }
            progressStarted.await()
            job.cancel()
            var cancelled = false
            try {
                job.await()
            } catch (_: CancellationException) {
                cancelled = true
            }
            assertTrue(cancelled)
            // لا Failed: الحالة عادت خمولاً كما تركها
            // cancelDownload، وشرط إشعار notifyFailed في
            // العامل (Failed مطابقة للإصدار) غير متحقق.
            val state = UpdateDownloader.state.value
            assertEquals(UpdateDownloader.State.Idle, state)
            assertFalse(
                state is UpdateDownloader.State.Failed &&
                    UpdateDownloader.isStateForVersion(
                        state, version
                    )
            )
            UpdateDownloader.reset()
        }

    @Test
    fun `real download error still fails honestly`() =
        runBlocking {
            val result = UpdateDownloader.downloadIoResult {
                throw IOException("connection reset")
            }
            assertTrue(
                result is UpdateDownloader.State.Failed
            )
            assertTrue(
                (result as UpdateDownloader.State.Failed)
                    .message.contains("تعذّر تنزيل التحديث")
            )
        }

    @Test
    fun `cancel of old version keeps newer download state`() =
        runBlocking {
            val newer = UpdateDownloader.State.Downloading(
                2048L, 4096L, "10.0.0"
            )
            UpdateDownloader.setStateForTest(newer)
            var cancelled = false
            try {
                UpdateDownloader
                    .runDownloadCatchingCancellation("9.9.9") {
                        throw CancellationException("stopped")
                    }
            } catch (_: CancellationException) {
                cancelled = true
            }
            assertTrue(cancelled)
            assertEquals(newer, UpdateDownloader.state.value)
            UpdateDownloader.reset()
        }

    @Test
    fun `cancellation rethrown in checker and verify paths`() {
        // حارس مصدر: المساران ذوا الصلة المتبقيان —
        // fetchLatestUpdate (suspend حول withContext)
        // وverifyApk (داخل كتلة IO) — إعادة رمي CE قبل
        // الالتقاط العام، والعامل يلتقط CE قبل قراءة
        // الحالة وإشعار الفشل.
        val checker = File(
            "src/main/java/com/example/util/UpdateChecker.kt"
        ).readText()
        val fetchAt = checker.indexOf(
            "suspend fun fetchLatestUpdate"
        )
        val checkerCancel = checker.indexOf(
            "} catch (e: CancellationException) {", fetchAt
        )
        val checkerGeneric = checker.indexOf(
            "} catch (e: Exception) {", checkerCancel
        )
        assertTrue(checkerCancel > fetchAt)
        assertTrue(checkerGeneric > checkerCancel)
        assertTrue(
            checker.substring(checkerCancel, checkerGeneric)
                .contains("throw e")
        )

        val downloader = File(
            "src/main/java/com/example/util/UpdateDownloader.kt"
        ).readText()
        val verifyAt = downloader.indexOf("fun verifyApk")
        val verifyCancel = downloader.indexOf(
            "} catch (e: CancellationException) {", verifyAt
        )
        val verifyGeneric = downloader.indexOf(
            "} catch (_: Exception) {", verifyCancel
        )
        assertTrue(verifyCancel > verifyAt)
        assertTrue(verifyGeneric > verifyCancel)
        assertTrue(
            downloader.substring(verifyCancel, verifyGeneric)
                .contains("throw e")
        )

        val worker = File(
            "src/main/java/com/example/util/" +
                "UpdateDownloadWorker.kt"
        ).readText()
        val workerCancel = worker.indexOf(
            "} catch (e: CancellationException) {"
        )
        val notifyFailedAt = worker.indexOf("notifyFailed(")
        assertTrue(workerCancel in 0 until notifyFailedAt)
    }

    // ---- 1673: خدمة المهام لا توقف نفسها عن مهمة جارية ----

    @Test
    fun `idle stop does not run while a task is running`() {
        val gate = CompletableDeferred<Unit>()
        val job = BackgroundTasks.launch(
            context = context,
            id = "batch7_idle_stop",
            title = "مهمة اختبار"
        ) { gate.await() }
        try {
            assertTrue(
                BackgroundTasks.tasks.value.any {
                    it.id == "batch7_idle_stop"
                }
            )
            var stopRan = false
            assertFalse(
                BackgroundTasks.stopServiceIfTasksIdle {
                    stopRan = true
                }
            )
            assertFalse(stopRan)
        } finally {
            gate.complete(Unit)
            runBlocking { withTimeout(10_000) { job.join() } }
        }
        assertTrue(BackgroundTasks.tasks.value.isEmpty())
        var stopRanWhenIdle = false
        assertTrue(
            BackgroundTasks.stopServiceIfTasksIdle {
                stopRanWhenIdle = true
            }
        )
        assertTrue(stopRanWhenIdle)
    }

    // ---- 1674: إشعارا فشل لا يتصادمان في 8 بتات ----

    @Test
    fun `failure notifications of colliding tasks stay distinct`() {
        val first = PendingBackgroundTask(
            "sync_folder", listOf("/folder5")
        )
        val second = PendingBackgroundTask(
            "sync_folder", listOf("/folder70")
        )
        // شرط التصادم القديم: البتات الثمانية نفسها.
        assertEquals(
            first.encode().hashCode() and 0xFF,
            second.encode().hashCode() and 0xFF
        )
        assertNotEquals(
            backgroundTaskFailureNotificationTag(first.encode()),
            backgroundTaskFailureNotificationTag(second.encode())
        )
        // الهوية ثابتة للمهمة نفسها فتُحدَّث لا تُكرَّر.
        assertEquals(
            backgroundTaskFailureNotificationTag(first.encode()),
            backgroundTaskFailureNotificationTag(first.encode())
        )
        val source = File(
            "src/main/java/com/example/media/BackgroundTasks.kt"
        ).readText()
        assertFalse(source.contains("hashCode() and 0xFF"))
    }
}
