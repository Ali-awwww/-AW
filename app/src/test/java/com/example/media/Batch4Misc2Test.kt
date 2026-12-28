package com.example.media

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import java.io.ByteArrayInputStream
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * حزمة batch4-misc2 — مهام 547 و615 و826 و831 و835:
 * كلمات رابط محتوى بمسار محلول مفقود، حجم DASH مع
 * صوته المنفصل، بوابة استعادة بصمات الأغلفة، طلب
 * إعادة قراءة حالات واتساب عند نهاية القراءة، واسم
 * فريد لإدخال ما قبل أندرويد 10.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Batch4Misc2Test {

    // ---- 547: مسار محلول مفقود ورابط محتوى قابل للفتح ----

    private fun id3WithLyrics(text: String): ByteArray {
        val payload = byteArrayOf(3) +
            "ara".toByteArray(Charsets.ISO_8859_1) +
            byteArrayOf(0) + text.toByteArray(Charsets.UTF_8)
        val frame = "USLT".toByteArray(Charsets.ISO_8859_1) +
            byteArrayOf(
                (payload.size ushr 24).toByte(),
                (payload.size ushr 16).toByte(),
                (payload.size ushr 8).toByte(),
                payload.size.toByte(), 0, 0
            ) + payload
        val tagSize = frame.size
        return "ID3".toByteArray(Charsets.ISO_8859_1) +
            byteArrayOf(3, 0, 0) +
            byteArrayOf(
                ((tagSize ushr 21) and 0x7F).toByte(),
                ((tagSize ushr 14) and 0x7F).toByte(),
                ((tagSize ushr 7) and 0x7F).toByte(),
                (tagSize and 0x7F).toByte()
            ) + frame + ByteArray(64) { 0x55 }
    }

    @Test
    fun `547 content uri with missing resolved path falls back to stream`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        // مسار SAF يحلّ إلى /storage/emulated/0/Music/…
        // غير الموجود، بينما الرابط نفسه قابل للفتح.
        val uri = "content://com.android.externalstorage.documents" +
            "/document/primary%3AMusic%2Fmissing-547.mp3"
        assertFalse(
            File("/storage/emulated/0/Music/missing-547.mp3").exists()
        )
        Shadows.shadowOf(context.contentResolver).registerInputStream(
            Uri.parse(uri),
            ByteArrayInputStream(id3WithLyrics("[00:04.00]من الرابط"))
        )
        val item = MediaItemData(
            id = "test-547",
            title = "محاضرة",
            artistOrDesc = "",
            mediaUri = uri,
            artworkUri = "",
            mediaType = MediaType.AUDIO,
            isLocal = true
        )
        val lyrics = loadLocalLyrics(context, item)
        assertNotNull(lyrics)
        assertEquals(LyricsSource.EMBEDDED, lyrics!!.source)
        assertEquals("من الرابط", lyrics.lines[0].text)
    }

    // ---- 615: حجم DASH يشمل الصوت المنفصل ----

    @Test
    fun `615 dash option size is video plus separate audio probed once`() {
        val audioUrl = "https://cdn.example/audio.m4a"
        val options = listOf(
            ResolvedMediaOption(
                quality = FacebookVideoQuality.P720,
                url = "https://cdn.example/v720.mp4",
                audioUrl = audioUrl,
                needsAudioMux = true
            ),
            ResolvedMediaOption(
                quality = FacebookVideoQuality.P360,
                url = "https://cdn.example/v360.mp4",
                audioUrl = audioUrl,
                needsAudioMux = true
            ),
            ResolvedMediaOption(
                quality = FacebookVideoQuality.SD,
                url = "https://cdn.example/progressive.mp4"
            )
        )
        var audioProbes = 0
        val sizes = mapOf(
            "https://cdn.example/v720.mp4" to 7_000L,
            "https://cdn.example/v360.mp4" to 3_000L,
            "https://cdn.example/progressive.mp4" to 5_000L,
            audioUrl to 900L
        )
        val probed = probeFacebookOptionSizes(
            options,
            System.currentTimeMillis() + 60_000L
        ) { url, _ ->
            if (url == audioUrl) audioProbes++
            sizes[url] ?: -1L
        }
        assertEquals(7_900L, probed[0].sizeBytes)
        assertEquals(3_900L, probed[1].sizeBytes)
        assertEquals(5_000L, probed[2].sizeBytes)
        assertEquals(1, audioProbes)
    }

    @Test
    fun `615 failed audio probe leaves dash size unknown not partial`() {
        val options = listOf(
            ResolvedMediaOption(
                quality = FacebookVideoQuality.P720,
                url = "https://cdn.example/v720.mp4",
                audioUrl = "https://cdn.example/audio.m4a",
                needsAudioMux = true
            )
        )
        val probed = probeFacebookOptionSizes(
            options,
            System.currentTimeMillis() + 60_000L
        ) { url, _ -> if (url.endsWith("v720.mp4")) 7_000L else -1L }
        assertEquals(-1L, probed[0].sizeBytes)
    }

    // ---- 826: حفظ البصمات عبر بوابة الاستعادة ----

    @Test
    fun `826 cover hash flush during restore does not overwrite restored`() =
        runBlocking {
            val gate = RestoreGate()
            // مهمة بصمات بدأت قبل الاستعادة.
            val generation = gate.captureGeneration()
            val written = mutableListOf<Map<String, Long>>()
            assertTrue(gate.beginRestore())
            // حفظها أثناء الاستعادة يُرفض بلا أي كتابة.
            val refused = flushCoverHashBatch(
                gate, generation,
                current = mapOf("restored" to 11L),
                batch = mapOf("pre-restore" to 22L)
            ) { written.add(it) }
            assertNull(refused)
            assertTrue(written.isEmpty())
            gate.endRestore()
            // بعدها إعادة الحساب بجيل جديد تدمج فوق
            // المستعاد وحده، بلا بصمات ما قبل الاستعادة.
            val fresh = gate.captureGeneration()
            val merged = flushCoverHashBatch(
                gate, fresh,
                current = mapOf("restored" to 11L),
                batch = mapOf("recomputed" to 33L)
            ) { written.add(it) }
            assertEquals(
                mapOf("restored" to 11L, "recomputed" to 33L),
                merged
            )
            assertEquals(listOf(merged), written)
        }

    // ---- 831: طلب إعادة قراءة عند نهاية القراءة ----

    @Test
    fun `831 rescan request during scan causes a second scan`() {
        val coordinator = WhatsAppRescanCoordinator()
        assertTrue(coordinator.request())
        // طلب أثناء القراءة (منح جديد) لا يبدأ قراءة
        // موازية بل يُعلَّم.
        assertFalse(coordinator.request())
        // انتهاء الأولى يستهلكه: قراءة ثانية فوراً.
        assertTrue(coordinator.finishScan())
        assertTrue(coordinator.isActive())
        // الثانية بلا طلب جديد تنتهي وتحرّر النشاط.
        assertFalse(coordinator.finishScan())
        assertFalse(coordinator.isActive())
    }

    @Test
    fun `831 request after finish check starts a new scan`() {
        val coordinator = WhatsAppRescanCoordinator()
        assertTrue(coordinator.request())
        // فحص الانتهاء قبل وصول الطلب: النشاط يُصفَّر
        // ذرياً فالطلب التالي يبدأ بنفسه لا يضيع معلّماً.
        assertFalse(coordinator.finishScan())
        assertTrue(coordinator.request())
        assertFalse(coordinator.finishScan())
    }

    @Test
    fun `831 abort clears pending request`() {
        val coordinator = WhatsAppRescanCoordinator()
        assertTrue(coordinator.request())
        assertFalse(coordinator.request())
        coordinator.abort()
        assertFalse(coordinator.isActive())
        assertTrue(coordinator.request())
        assertFalse(coordinator.finishScan())
    }

    // ---- 835: اسم فريد قبل أندرويد 10 ----

    @Test
    fun `835 copy does not overwrite existing file with same name`() {
        val dir = java.nio.file.Files
            .createTempDirectory("unique-downloads").toFile()
        try {
            val existing = File(dir, "video.mp4")
            existing.writeText("old")
            val source = File(dir, "source.tmp")
            source.writeText("new-content")
            val dest = copyToUniqueDownloadsFile(
                dir, "video.mp4", source
            )
            assertNotNull(dest)
            assertEquals("video (2).mp4", dest!!.name)
            assertEquals("new-content", dest.readText())
            assertEquals("old", existing.readText())
            // تصادم ثانٍ يأخذ اللاحقة التالية.
            val dest2 = copyToUniqueDownloadsFile(
                dir, "video.mp4", source
            )
            assertEquals("video (3).mp4", dest2!!.name)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `835 failed copy deletes partial and keeps existing`() {
        val dir = java.nio.file.Files
            .createTempDirectory("unique-downloads").toFile()
        try {
            val existing = File(dir, "audio.m4a")
            existing.writeText("old")
            val missingSource = File(dir, "gone.tmp")
            val dest = copyToUniqueDownloadsFile(
                dir, "audio.m4a", missingSource
            )
            assertNull(dest)
            assertEquals("old", existing.readText())
            assertFalse(File(dir, "audio (2).m4a").exists())
        } finally {
            dir.deleteRecursively()
        }
    }
}
