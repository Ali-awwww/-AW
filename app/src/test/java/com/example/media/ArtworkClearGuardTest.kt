package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.0.20 (F3-clear) — حارس إعادة دخول مسح ذاكرة
 * الغلاف: نقرتان متتاليتان على «مسح ذاكرة الغلاف» لا
 * تشغّلان المسح مرتين. على خلاف `OneShotGuard` (مرة
 * واحدة نهائياً)، هذا الحارس يُطلَق عند انتهاء المسح
 * فيُتاح المسح مجدداً — دورة حياته دورة المهمة، لا
 * دورة الحوار.
 */
class ArtworkClearGuardTest {

    @Test
    fun `first acquire succeeds`() {
        val guard = ArtworkClearGuard()
        assertTrue(guard.tryAcquire())
        assertTrue(guard.isRunning)
    }

    @Test
    fun `second acquire while running fails`() {
        val guard = ArtworkClearGuard()
        assertTrue(guard.tryAcquire())
        assertFalse(guard.tryAcquire())
        assertTrue(guard.isRunning)
    }

    @Test
    fun `release allows acquiring again`() {
        val guard = ArtworkClearGuard()
        assertTrue(guard.tryAcquire())
        assertFalse(guard.tryAcquire())
        guard.release()
        assertFalse(guard.isRunning)
        assertTrue(guard.tryAcquire())
    }

    @Test
    fun `fresh guard is not running`() {
        val guard = ArtworkClearGuard()
        assertFalse(guard.isRunning)
        assertEquals(false, guard.isRunning)
    }
}
