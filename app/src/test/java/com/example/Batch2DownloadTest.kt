package com.example

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkInfo
import com.example.media.DownloadPartGuard
import com.example.media.FacebookVideoQuality
import com.example.media.GenericResumeChoice
import com.example.media.HlsResumeState
import com.example.media.MediaType
import com.example.media.ResolvedMediaOption
import com.example.media.SegmentedState
import com.example.media.cleanupDownloadStateTemp
import com.example.media.downloadStateTempFile
import com.example.media.genericResumeChoice
import com.example.media.resumeChoiceForMediaType
import com.example.media.writeDownloadStateAtomically
import com.example.util.UpdateDownloadWorker
import com.example.util.UpdateDownloader
import com.example.util.shouldRetryUpdateDownload
import java.io.File
import java.io.IOException
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * دفعة التنزيل الثانية (2026-12-27): البنود 200 و1273
 * و3004 و3022 — إلغاء عامل التحديث، التباس حجم
 * الاستئناف، ذرية كتابة الحالة، وإشعار الاكتمال
 * الأمني.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Batch2DownloadTest {

    // ---- 200: إيقاف مؤقت يعيد المحاولة، إلغاء صاحب لا ----

    @Test
    fun `update download retries only on temporary system stop`() {
        assertTrue(
            shouldRetryUpdateDownload(WorkInfo.STOP_REASON_QUOTA)
        )
        assertTrue(
            shouldRetryUpdateDownload(
                WorkInfo.STOP_REASON_FOREGROUND_SERVICE_TIMEOUT
            )
        )
        assertTrue(
            shouldRetryUpdateDownload(
                WorkInfo.STOP_REASON_CONSTRAINT_CONNECTIVITY
            )
        )
        assertFalse(
            shouldRetryUpdateDownload(
                WorkInfo.STOP_REASON_CANCELLED_BY_APP
            )
        )
        assertFalse(
            shouldRetryUpdateDownload(WorkInfo.STOP_REASON_USER)
        )
        assertFalse(
            shouldRetryUpdateDownload(WorkInfo.STOP_REASON_NOT_STOPPED)
        )
        assertFalse(
            shouldRetryUpdateDownload(WorkInfo.STOP_REASON_UNKNOWN)
        )
    }

    @Test
    fun `cancellation is rethrown before generic catch in downloader`() {
        // حارس مصدر: الالتقاط العام في downloadInternal
        // كان يبتلع CancellationException فيُحسب فشل
        // اتصال — إعادة الرمي يجب أن تسبقه.
        val source = File(
            "src/main/java/com/example/util/UpdateDownloader.kt"
        ).readText()
        // البند 1986: التصنيف صار درز downloadIoResult
        // وكتلة IO تمرّ به فعلاً.
        assertTrue(
            source.contains(
                "val result = withContext(Dispatchers.IO) {\n" +
                    "            downloadIoResult {"
            )
        )
        val cancelCatch = source.indexOf(
            "} catch (e: CancellationException) {",
            source.indexOf("internal suspend fun downloadIoResult")
        )
        val genericCatch = source.indexOf(
            "} catch (_: Exception) {", cancelCatch
        )
        assertTrue(cancelCatch > 0)
        assertTrue(genericCatch > cancelCatch)
        assertTrue(
            source.substring(cancelCatch, genericCatch)
                .contains("throw e")
        )
    }

    // ---- 1273: درجتان بالحجم نفسه = التباس لا SameFile ----

    @Test
    fun `same size two qualities restart instead of same file`() {
        val options = listOf(
            ResolvedMediaOption(
                FacebookVideoQuality.P360,
                "https://cdn.example/v360", 1_000_000L
            ),
            ResolvedMediaOption(
                FacebookVideoQuality.P720,
                "https://cdn.example/v720", 1_000_000L
            )
        )
        // المسار العام (ProbeSpeed).
        assertTrue(
            genericResumeChoice(options, 1_000_000L, 400_000L)
                is GenericResumeChoice.Restart
        )
        // المسار الواعي بالنوع (DownloadKindGate).
        assertTrue(
            resumeChoiceForMediaType(
                options, MediaType.VIDEO,
                totalBytes = 1_000_000L, bytesDownloaded = 400_000L
            ) is GenericResumeChoice.Restart
        )
    }

    @Test
    fun `unique same size candidate still resumes same file`() {
        val options = listOf(
            ResolvedMediaOption(
                FacebookVideoQuality.P360,
                "https://cdn.example/v360", 1_000_000L
            ),
            ResolvedMediaOption(
                FacebookVideoQuality.P720,
                "https://cdn.example/v720", 2_000_000L
            )
        )
        val generic = genericResumeChoice(
            options, 1_000_000L, 400_000L
        ) as GenericResumeChoice.SameFile
        assertEquals("https://cdn.example/v360", generic.option.url)
        val typed = resumeChoiceForMediaType(
            options, MediaType.VIDEO,
            totalBytes = 2_000_000L, bytesDownloaded = 400_000L
        ) as GenericResumeChoice.SameFile
        assertEquals("https://cdn.example/v720", typed.option.url)
        // تكرار الرابط نفسه بتسميتين: بايتات واحدة، لا التباس.
        val duplicated = listOf(
            ResolvedMediaOption(
                FacebookVideoQuality.P360,
                "https://cdn.example/v", 1_000_000L
            ),
            ResolvedMediaOption(
                FacebookVideoQuality.P720,
                "https://cdn.example/v", 1_000_000L
            )
        )
        assertTrue(
            genericResumeChoice(duplicated, 1_000_000L, 400_000L)
                is GenericResumeChoice.SameFile
        )
    }

    // ---- 3004: حالة مبتورة تبقي السابقة ----

    @Test
    fun `truncated state write keeps previous state`() {
        val dir = Files.createTempDirectory("batch2-state").toFile()
        try {
            val segFile = File(dir, "dl1.segstate")
            val previous = SegmentedState(
                8_000_000L, listOf(100L, 200L), "etag-1"
            )
            assertTrue(
                writeDownloadStateAtomically(segFile, previous.encode())
            )
            assertFalse(downloadStateTempFile(segFile).exists())

            // قتل عملية وسط كتابة الحالة الجديدة: بايتات
            // مبتورة في المؤقت ثم موت — السابقة تبقى.
            val died = writeDownloadStateAtomically(
                segFile,
                SegmentedState(
                    8_000_000L, listOf(300L, 400L), "etag-1"
                ).encode()
            ) { tmp ->
                tmp.writeText("v2|8000000|etag-1|30")
                throw IOException("process killed mid-write")
            }
            assertFalse(died)
            assertEquals(previous.encode(), segFile.readText())
            assertEquals(
                previous, SegmentedState.decode(segFile.readText())
            )
            assertFalse(downloadStateTempFile(segFile).exists())

            // بقية مؤقت مبتورة من قتل فعلي (بلا فرصة كنس):
            // كنس البدء يزيلها والسابقة لا تُمسّ.
            downloadStateTempFile(segFile).writeText("v2|8000")
            cleanupDownloadStateTemp(segFile)
            assertFalse(downloadStateTempFile(segFile).exists())
            assertEquals(previous.encode(), segFile.readText())

            // كتابة ناجحة تالية تستبدل كاملة بلا بقايا.
            val next = SegmentedState(
                8_000_000L, listOf(300L, 400L), "etag-1"
            )
            assertTrue(
                writeDownloadStateAtomically(segFile, next.encode())
            )
            assertEquals(next, SegmentedState.decode(segFile.readText()))
            assertFalse(downloadStateTempFile(segFile).exists())

            // مسار HLS بالآلية نفسها.
            val hlsFile = File(dir, "dl1.hlsstate")
            val hlsPrevious = HlsResumeState(10, 4, 12345L, "pl-1")
            assertTrue(
                writeDownloadStateAtomically(
                    hlsFile, hlsPrevious.encode()
                )
            )
            val hlsDied = writeDownloadStateAtomically(
                hlsFile, HlsResumeState(10, 5, 15000L, "pl-1").encode()
            ) { tmp ->
                tmp.writeText("hls2|10|5|15")
                throw IOException("process killed mid-write")
            }
            assertFalse(hlsDied)
            assertEquals(
                hlsPrevious, HlsResumeState.decode(hlsFile.readText())
            )
            assertFalse(downloadStateTempFile(hlsFile).exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `state temp is distinct per path and cleaned on delete`() {
        val dir = Files.createTempDirectory("batch2-temp").toFile()
        try {
            val seg = File(dir, "dl1.segstate")
            val hls = File(dir, "dl1.hlsstate")
            val other = File(dir, "dl2.segstate")
            assertNotEquals(
                downloadStateTempFile(seg).name,
                downloadStateTempFile(hls).name
            )
            assertNotEquals(
                downloadStateTempFile(seg).name,
                downloadStateTempFile(other).name
            )
            // حذف التنزيل يكنس المؤقتين مع الحالتين.
            listOf(seg, hls).forEach { state ->
                state.writeText("state")
                downloadStateTempFile(state).writeText("partial")
            }
            File(dir, "dl1.part").writeText("part")
            DownloadPartGuard.deletePartialFiles(dir, "dl1")
            assertFalse(seg.exists())
            assertFalse(hls.exists())
            assertFalse(downloadStateTempFile(seg).exists())
            assertFalse(downloadStateTempFile(hls).exists())
            assertFalse(File(dir, "dl1.part").exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    // ---- 3022: الإشعار يفتح التطبيق لا المثبّت ----

    @Test
    fun `ready notification intent opens app with version and file`() {
        val context = ApplicationProvider
            .getApplicationContext<Context>()
        val apk = File(context.cacheDir, "updates/aw-player-9.9.9.apk")
        val intent = UpdateDownloadWorker.readyToInstallIntent(
            context, apk, "9.9.9"
        )
        assertNotEquals(Intent.ACTION_VIEW, intent.action)
        assertNull(intent.data)
        assertNull(intent.type)
        assertEquals(
            MainActivity::class.java.name,
            intent.component?.className
        )
        assertEquals(
            "9.9.9",
            intent.getStringExtra(UpdateDownloader.EXTRA_INSTALL_VERSION)
        )
        assertEquals(
            apk.absolutePath,
            intent.getStringExtra(UpdateDownloader.EXTRA_INSTALL_FILE)
        )
    }

    @Test
    fun `swapped apk file is rejected before installer`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        UpdateDownloader.reset()
        val updatesDir = File(app.cacheDir, "updates")
            .apply { mkdirs() }
        // ملف بُدِّل بعد الاكتمال: الاسم والمكان صحيحان
        // والمحتوى ليس حزمة التطبيق — إعادة verifyApk
        // لحظة الضغط ترفضه ولا يُفتَح مثبّت.
        val swapped = File(
            updatesDir, UpdateDownloader.updateApkFileName("9.9.9")
        )
        swapped.writeBytes("not an apk".toByteArray())
        val accepted = UpdateDownloader.installFromNotification(
            app, swapped.absolutePath, "9.9.9"
        )
        assertFalse(accepted)
        val state = UpdateDownloader.state.value
        assertTrue(state is UpdateDownloader.State.Failed)
        assertEquals(
            "9.9.9",
            (state as UpdateDownloader.State.Failed).version
        )
        assertNull(Shadows.shadowOf(app).nextStartedActivity)

        // مسار من خارج مجلد التحديثات يُرفَض أصلاً.
        val outside = File(
            app.cacheDir, UpdateDownloader.updateApkFileName("9.9.9")
        )
        outside.writeBytes("not an apk".toByteArray())
        assertFalse(
            UpdateDownloader.installFromNotification(
                app, outside.absolutePath, "9.9.9"
            )
        )
        assertNull(Shadows.shadowOf(app).nextStartedActivity)
        UpdateDownloader.reset()
    }
}
