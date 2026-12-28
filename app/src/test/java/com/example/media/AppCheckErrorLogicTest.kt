package com.example.media

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * إصلاح App Check (لقطة علي v1.0.82): تصنيف «token is
 * invalid»، التجديد القسري وإعادة المحاولة مرة واحدة فقط،
 * والرسالة العربية محددة السبب بدل الإنجليزية الخام.
 */
class AppCheckErrorLogicTest {

    @Test
    fun `invalid token message from screenshot is classified`() {
        assertTrue(
            isAppCheckInvalidTokenError(
                RuntimeException("Firebase App Check token is invalid.")
            )
        )
        assertTrue(
            isAppCheckInvalidTokenError(
                RuntimeException("request failed", IllegalStateException("Invalid AppCheck token"))
            )
        )
    }

    @Test
    fun `other errors are not invalid token`() {
        assertFalse(isAppCheckInvalidTokenError(RuntimeException("403 PERMISSION_DENIED")))
        assertFalse(
            isAppCheckInvalidTokenError(
                RuntimeException("App Check is not configured for this app")
            )
        )
        assertTrue(
            isAppCheckError(RuntimeException("App Check is not configured for this app"))
        )
        assertFalse(isAppCheckError(RuntimeException("quota exceeded")))
    }

    @Test
    fun `refresh once then retry succeeds`() = runTest {
        var attempts = 0
        var refreshes = 0
        val result = runWithAppCheckTokenRefreshOnce(
            forceRefresh = { refreshes++ }
        ) {
            attempts++
            if (attempts == 1) {
                throw RuntimeException("Firebase App Check token is invalid.")
            }
            "ok"
        }
        assertEquals("ok", result)
        assertEquals(2, attempts)
        assertEquals(1, refreshes)
    }

    @Test
    fun `second invalid token failure propagates without another refresh`() = runTest {
        var attempts = 0
        var refreshes = 0
        try {
            runWithAppCheckTokenRefreshOnce(forceRefresh = { refreshes++ }) {
                attempts++
                throw RuntimeException("Firebase App Check token is invalid.")
            }
            fail("expected failure")
        } catch (e: RuntimeException) {
            assertTrue(e.message!!.contains("invalid"))
        }
        assertEquals(2, attempts)
        assertEquals(1, refreshes)
    }

    @Test
    fun `non appcheck failure is not retried`() = runTest {
        var attempts = 0
        var refreshes = 0
        try {
            runWithAppCheckTokenRefreshOnce(forceRefresh = { refreshes++ }) {
                attempts++
                throw RuntimeException("503 unavailable")
            }
            fail("expected failure")
        } catch (e: RuntimeException) {
            assertEquals("503 unavailable", e.message)
        }
        assertEquals(1, attempts)
        assertEquals(0, refreshes)
    }

    @Test
    fun `refresh failure surfaces original invalid token error`() = runTest {
        var attempts = 0
        try {
            runWithAppCheckTokenRefreshOnce(
                forceRefresh = { throw IllegalStateException("refresh failed") }
            ) {
                attempts++
                throw RuntimeException("Firebase App Check token is invalid.")
            }
            fail("expected failure")
        } catch (e: RuntimeException) {
            assertTrue(e.message!!.contains("App Check token is invalid"))
            assertEquals(1, e.suppressed.size)
        }
        assertEquals(1, attempts)
    }

    @Test
    fun `cancellation is never retried or swallowed`() = runTest {
        var attempts = 0
        var refreshes = 0
        try {
            runWithAppCheckTokenRefreshOnce(forceRefresh = { refreshes++ }) {
                attempts++
                throw CancellationException("cancelled")
            }
            fail("expected cancellation")
        } catch (e: CancellationException) {
            assertEquals("cancelled", e.message)
        }
        assertEquals(1, attempts)
        assertEquals(0, refreshes)
    }

    @Test
    fun `organizer error info gives specific arabic cause not raw english`() {
        val info = organizerErrorInfo(
            RuntimeException("Firebase App Check token is invalid. 403")
        )
        assertEquals("app_check_invalid_token", info.code)
        assertFalse(info.retryable)
        assertTrue(info.arabicMessage.contains("Play Integrity"))
        assertTrue(info.arabicMessage.contains("Firebase Console"))
        assertTrue(info.arabicMessage.contains("تجديده قسرياً"))
        assertFalse(info.arabicMessage.contains("token is invalid"))
    }
}
