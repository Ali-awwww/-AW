package com.example.media

import java.io.ByteArrayInputStream
import java.io.InputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.0.86 — بلاغ علي: فحص رابط ريل فيسبوك يتأخر وخطواته
 * غير معروضة. قياس قبل/بعد: فحوص الأحجام كانت متسلسلة
 * (5 رحلات HEAD لسلّم DASH وصوته) وتحجب البطاقة، وقراءة
 * الصفحة تبلغ سقف 2 م.ب ولو اكتملت المفاتيح قبلها.
 */
class FbInspectSpeedTest {

    @Test
    fun `size probes run in parallel not sequentially`() {
        val options = (1..4).map { i ->
            ResolvedMediaOption(
                quality = FacebookVideoQuality.P720,
                url = "https://video.xx.fbcdn.net/v$i.mp4?oe=1",
                audioUrl = "https://video.xx.fbcdn.net/audio.mp4?oe=1",
                needsAudioMux = true
            )
        }
        val started = System.currentTimeMillis()
        val probed = probeFacebookOptionSizes(
            options,
            System.currentTimeMillis() + 60_000L
        ) { _, _ ->
            Thread.sleep(300)
            1_000L
        }
        val elapsed = System.currentTimeMillis() - started
        // متسلسلاً: 5 × 300 = 1500ms على الأقل.
        assertTrue("parallel probes took ${elapsed}ms", elapsed < 900)
        assertTrue(probed.all { it.sizeBytes == 2_000L })
    }

    @Test
    fun `page read stops early once quality options complete`() {
        val head = "<html><head><title>Facebook</title></head><body>" +
            "\"browser_native_sd_url\":\"https://video.xx.fbcdn.net/v/sd.mp4?oe=695A1234\"" +
            "\"browser_native_hd_url\":\"https://video.xx.fbcdn.net/v/hd.mp4?oe=695A1234\""
        val page = head + "x".repeat(1_500_000)
        var bytesRead = 0
        val counting = object : InputStream() {
            private val inner = ByteArrayInputStream(
                page.toByteArray(Charsets.UTF_8)
            )
            override fun read(): Int = inner.read().also {
                if (it >= 0) bytesRead++
            }
            override fun read(b: ByteArray, off: Int, len: Int): Int =
                inner.read(b, off, len).also {
                    if (it > 0) bytesRead += it
                }
        }
        val capped = readFacebookPageEarlyStop(
            counting, FACEBOOK_PAGE_BODY_CAP_BYTES, null
        )
        assertTrue(
            "read $bytesRead of ${page.length}",
            bytesRead < 600_000
        )
        val options = extractFacebookVideoOptions(
            String(capped, Charsets.UTF_8), null
        )
        assertEquals(2, options.size)
    }

    @Test
    fun `page without options is still read to the end for classification`() {
        val page = "<html><body>login_form " + "y".repeat(700_000)
        val capped = readFacebookPageEarlyStop(
            ByteArrayInputStream(page.toByteArray(Charsets.UTF_8)),
            FACEBOOK_PAGE_BODY_CAP_BYTES,
            null
        )
        assertEquals(page.length, capped.size)
    }

    @Test
    fun `size probe timeout is shorter than page fetch timeout`() {
        assertTrue(
            FACEBOOK_SIZE_PROBE_TIMEOUT_MS < FACEBOOK_PAGE_FETCH_TIMEOUT_MS
        )
    }
}
