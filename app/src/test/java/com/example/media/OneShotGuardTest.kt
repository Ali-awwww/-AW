package com.example.media

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اختبارات حارس المرة الواحدة (v1.0.16، البند 243). `OneShotGuard`
 * مزلاج نقي بلا Android: أول `tryAcquire()` ينجح، وكل لاحق
 * يفشل — فيحمي زر تأكيد الحوار من النقرة المزدوجة.
 */
class OneShotGuardTest {

    @Test
    fun `first acquire succeeds`() {
        val guard = OneShotGuard()
        assertTrue(guard.tryAcquire())
    }

    @Test
    fun `second and third acquire fail`() {
        val guard = OneShotGuard()
        assertTrue(guard.tryAcquire())
        assertFalse(guard.tryAcquire())
        assertFalse(guard.tryAcquire())
    }

    @Test
    fun `two independent guards do not interfere`() {
        val first = OneShotGuard()
        val second = OneShotGuard()
        assertTrue(first.tryAcquire())
        assertFalse(first.tryAcquire())
        assertTrue(second.tryAcquire())
        assertFalse(second.tryAcquire())
    }
}
