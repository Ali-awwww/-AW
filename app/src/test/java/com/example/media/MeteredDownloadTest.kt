package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اختبارات تحذير التنزيل الكبير على اتصال مقيد (v1.0.12، البند 192).
 * اختبار JVM عادٍ: `shouldWarnMeteredDownload` درز نقي بلا Android.
 * كشف «مقيد» نفسه عبر ConnectivityManager.isActiveNetworkMetered
 * (نظام Android، لا تخمين) ولا يعمل في JVM — يُتتبَّع يدوياً.
 */
class MeteredDownloadTest {

    private val large = METERED_DOWNLOAD_WARN_BYTES
    private val small = METERED_DOWNLOAD_WARN_BYTES - 1

    @Test
    fun `large download on a metered connection warns`() {
        assertTrue(shouldWarnMeteredDownload(isMetered = true, totalBytes = large, alreadyWarnedForUrl = false))
    }

    @Test
    fun `small download on a metered connection does not warn`() {
        assertFalse(shouldWarnMeteredDownload(isMetered = true, totalBytes = small, alreadyWarnedForUrl = false))
        assertFalse(shouldWarnMeteredDownload(isMetered = true, totalBytes = 1024L, alreadyWarnedForUrl = false))
    }

    @Test
    fun `large download on an unmetered connection does not warn`() {
        assertFalse(shouldWarnMeteredDownload(isMetered = false, totalBytes = large, alreadyWarnedForUrl = false))
        assertFalse(shouldWarnMeteredDownload(isMetered = false, totalBytes = 10L * large, alreadyWarnedForUrl = false))
    }

    @Test
    fun `unknown size never warns even when metered`() {
        assertFalse(shouldWarnMeteredDownload(isMetered = true, totalBytes = -1L, alreadyWarnedForUrl = false))
        assertFalse(shouldWarnMeteredDownload(isMetered = true, totalBytes = 0L, alreadyWarnedForUrl = false))
    }

    @Test
    fun `already warned url does not warn again in the session`() {
        assertFalse(shouldWarnMeteredDownload(isMetered = true, totalBytes = large, alreadyWarnedForUrl = true))
    }

    @Test
    fun `the large threshold is 50 megabytes`() {
        assertEquals(50L * 1024L * 1024L, METERED_DOWNLOAD_WARN_BYTES)
    }
}
