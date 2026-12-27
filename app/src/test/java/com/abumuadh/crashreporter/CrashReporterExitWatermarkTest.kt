package com.abumuadh.crashreporter

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * مهمة 2347 — حارس أول مرة لأسباب الخروج.
 *
 * قبل الإصلاح: غياب ملف `exit-checked-at` كان يعني
 * `readLong` يعيد 0، فتُرسَل كل أسباب الخروج التاريخية
 * التي يحتفظ بها النظام منسوبة للإصدار الحالي ولو سبقت
 * التثبيت/التحديث. الآن أول مرة تُسجَّل العلامة بوقت
 * «الآن» دون إرسال القديم، وما بعدها يُرسَل كالمعتاد.
 */
class CrashReporterExitWatermarkTest {

    @Test
    fun `first run without marker reports no history`() {
        assertEquals(
            CrashReporter.EXIT_FIRST_RUN,
            CrashReporter.resolveExitWatermark(
                false, 0L
            )
        )
    }

    @Test
    fun `unreadable marker is treated as first run`() {
        // ملف موجود لكن فاسد/فارغ: readLong يعيد 0،
        // فلا مقارنة ضد الصفر وإرسال للتاريخ كله.
        assertEquals(
            CrashReporter.EXIT_FIRST_RUN,
            CrashReporter.resolveExitWatermark(
                true, 0L
            )
        )
        assertEquals(
            CrashReporter.EXIT_FIRST_RUN,
            CrashReporter.resolveExitWatermark(
                true, -5L
            )
        )
    }

    @Test
    fun `stored watermark is used from second run on`() {
        val stamped = 1_700_000_000_000L
        assertEquals(
            stamped,
            CrashReporter.resolveExitWatermark(
                true, stamped
            )
        )
    }
}
