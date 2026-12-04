package com.example.media

import org.junit.Assert.assertEquals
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

    @Test
    fun `concurrent acquire has exactly one winner`() {
        // v1.0.17 (NB-1/O1): المزلاج كان `var` عادياً — سباق
        // خيوط كان يمكن أن ينجح فيه اثنان. AtomicBoolean
        // يجعل الفوز واحداً حتماً لا بالصدفة.
        val guard = OneShotGuard()
        val winners = java.util.concurrent.atomic.AtomicInteger(0)
        val threads = (1..8).map {
            Thread {
                repeat(200) {
                    if (guard.tryAcquire()) winners.incrementAndGet()
                }
            }
        }
        threads.forEach { it.start() }
        threads.forEach { it.join() }
        assertEquals(1, winners.get())
    }

    @Test
    fun `reset after acquire allows acquiring again`() {
        // v1.0.17 (518/A5): إعادة الضبط للفشل فقط — حوار
        // بقي مفتوحاً لأن `onConfirm` رمى استثناءً، فيُتاح
        // للمستخدم إعادة المحاولة.
        val guard = OneShotGuard()
        assertTrue(guard.tryAcquire())
        assertFalse(guard.tryAcquire())
        guard.reset()
        assertTrue(guard.tryAcquire())
        assertFalse(guard.tryAcquire())
    }
}
