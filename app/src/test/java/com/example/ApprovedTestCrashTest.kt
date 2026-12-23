package com.example

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.0.74: زر «كراش تجريبي معتمد» في الإعدادات ← التطبيق.
 * الدرز النقي يثبت أن الضغط يرمي استثناءً حقيقياً غير ملتقط
 * برسالة واضحة يلتقطها CrashReporter كما هي في التقرير.
 */
class ApprovedTestCrashTest {

    @Test
    fun message_isClearAndVersioned() {
        assertEquals("كراش تجريبي معتمد 1.0.74", APPROVED_TEST_CRASH_MESSAGE)
    }

    @Test
    fun crash_isRealRuntimeExceptionWithThatMessage() {
        val error = approvedTestCrash()
        assertTrue(error is RuntimeException)
        assertEquals(APPROVED_TEST_CRASH_MESSAGE, error.message)
        // التقرير يحمل String.valueOf(error) — يجب أن تظهر الرسالة فيه.
        assertTrue(error.toString().contains(APPROVED_TEST_CRASH_MESSAGE))
    }

    @Test
    fun throwApprovedTestCrash_actuallyThrows() {
        var thrown: Throwable? = null
        try {
            throwApprovedTestCrash()
        } catch (t: Throwable) {
            thrown = t
        }
        assertTrue(thrown is RuntimeException)
        assertEquals(APPROVED_TEST_CRASH_MESSAGE, thrown?.message)
    }
}
