package com.example.media

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.util.UpdateDownloader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * الجولة 25 (حزمة E) — نسخ احتياطي وإعدادات وواجهة
 * وتنزيل: بوابة إكمال التنزيل أثناء الاستعادة، تقدم
 * وكتابة دفعات، عدّ ما لا يدخل النسخ، وحالة تحديث
 * مربوطة بإصدارها.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Round25eBackupSettingsDownloadTest {

    private lateinit var app: Application

    @Before
    fun setup() {
        app = ApplicationProvider.getApplicationContext()
    }

    private fun pending(id: String) = PendingDownloadFinalization(
        downloadId = id,
        fileName = "$id.mp3",
        mediaType = MediaType.AUDIO,
        savedUri = "content://media/external/audio/media/$id",
        announce = true
    )

    @Test
    fun `download completion during restore is queued then drained in order`() {
        val gate = DownloadFinalizationGate()
        // بلا استعادة: الإكمال يمر فوراً.
        assertFalse(gate.offer(pending("a")))
        gate.beginRestore()
        assertTrue(gate.offer(pending("b")))
        assertTrue(gate.offer(pending("c")))
        val drained = gate.endRestore()
        assertEquals(listOf("b", "c"), drained.map { it.downloadId })
        // البوابة مفتوحة بعدها ولا بقايا.
        assertFalse(gate.offer(pending("d")))
        assertTrue(gate.endRestore().isEmpty())
    }

    @Test
    fun `chunked backup write reports monotonic progress and exact bytes`() {
        val bytes = ByteArray(200_000) { (it % 251).toByte() }
        val out = ByteArrayOutputStream()
        val progress = mutableListOf<Pair<Long, Long>>()
        val written = AppBackup.writeBytesChunked(
            out, bytes, chunkBytes = 64 * 1024
        ) { done, total -> progress += done to total }
        assertEquals(bytes.size.toLong(), written)
        assertTrue(bytes.contentEquals(out.toByteArray()))
        assertTrue(progress.size >= 3)
        assertEquals(bytes.size.toLong(), progress.last().first)
        assertTrue(
            progress.zipWithNext().all { (a, b) -> b.first > a.first }
        )
        assertTrue(progress.all { it.second == bytes.size.toLong() })
        // ملف فارغ: لا تقدم ولا كتابة.
        val emptyProgress = mutableListOf<Pair<Long, Long>>()
        assertEquals(
            0L,
            AppBackup.writeBytesChunked(
                ByteArrayOutputStream(), ByteArray(0)
            ) { d, t -> emptyProgress += d to t }
        )
        assertTrue(emptyProgress.isEmpty())
    }

    @Test
    fun `oversize and empty manual artwork are counted skipped not silent`() {
        val dir = manualArtworkDir(app)
        dir.mkdirs()
        File(dir, "manual_ok25.jpg").writeBytes(
            byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 1)
        )
        File(dir, "manual_empty25.jpg").writeBytes(ByteArray(0))
        File(dir, "manual_big25.jpg").writeBytes(
            ByteArray(5 * 1024 * 1024 + 1)
        )
        val collected =
            AppBackup.collectManualArtworkWithSkipped(app)
        assertTrue(collected.files.containsKey("manual_ok25.jpg"))
        assertFalse(collected.files.containsKey("manual_empty25.jpg"))
        assertFalse(collected.files.containsKey("manual_big25.jpg"))
        assertEquals(2, collected.skipped)
    }

    @Test
    fun `empty external subtitle is counted skipped`() {
        val dir = externalSubtitleDir(app)
        dir.mkdirs()
        File(dir, "sub_ok25.srt").writeBytes("1\n00:00:01,000 --> 00:00:02,000\nنص\n".toByteArray())
        File(dir, "sub_empty25.srt").writeBytes(ByteArray(0))
        val collected =
            AppBackup.collectExternalSubtitlesWithSkipped(app)
        assertTrue(collected.files.containsKey("sub_ok25.srt"))
        assertEquals(1, collected.skipped)
    }

    @Test
    fun `apply settings reports commit success`() {
        val ok = AppBackup.applySettings(
            app,
            mapOf(
                AppBackup.PLAYBACK_PREFS to mapOf(
                    "playback_speed" to 1.25f
                )
            )
        )
        assertTrue(ok)
        val prefs = app.getSharedPreferences(
            AppBackup.PLAYBACK_PREFS, Context.MODE_PRIVATE
        )
        assertEquals(1.25f, prefs.getFloat("playback_speed", 0f))
    }

    @Test
    fun `export round trip verification counts entries restore would skip`() {
        val json = AppBackup.buildJson(
            audios = listOf(
                MediaItemData(
                    id = "ok",
                    title = "سليم",
                    artistOrDesc = "",
                    mediaUri = "content://media/external/audio/media/1",
                    artworkUri = "",
                    durationMs = 1L,
                    mediaType = MediaType.AUDIO
                ),
                MediaItemData(
                    id = "evil",
                    title = "غريب",
                    artistOrDesc = "",
                    mediaUri = "intent://scan/#Intent;end",
                    artworkUri = "",
                    durationMs = 1L,
                    mediaType = MediaType.AUDIO
                )
            ),
            videos = emptyList(),
            downloaded = emptyList(),
            playlists = emptyList(),
            history = emptyList(),
            settings = emptyMap(),
            manualArtwork = emptyMap(),
            appVersion = "1.0.57",
            exportedAtMs = 1L
        )
        val verified = AppBackup.parse(json)!!
        assertEquals(1, verified.audios.size)
        assertEquals(1, verified.skippedEntries)
    }

    @Test
    fun `update state belongs to its version only`() {
        val ready = UpdateDownloader.State.ReadyToInstall(
            File("aw-player-1.0.58.apk"), version = "1.0.58"
        )
        assertTrue(
            UpdateDownloader.isStateForVersion(ready, "1.0.58")
        )
        // بطاقة 1.0.59 لا تثبّت ملف 1.0.58.
        assertFalse(
            UpdateDownloader.isStateForVersion(ready, "1.0.59")
        )
        assertFalse(
            UpdateDownloader.isStateForVersion(
                UpdateDownloader.State.Downloading(5, 10, "1.0.58"),
                "1.0.59"
            )
        )
        assertFalse(
            UpdateDownloader.isStateForVersion(
                UpdateDownloader.State.Failed("x", "1.0.58"),
                "1.0.59"
            )
        )
        assertFalse(
            UpdateDownloader.isStateForVersion(
                UpdateDownloader.State.Idle, "1.0.59"
            )
        )
    }
}
