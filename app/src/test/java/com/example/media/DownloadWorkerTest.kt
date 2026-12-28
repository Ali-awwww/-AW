package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اختبارات معرّفات إشعارات التنزيل (البند 141 + 177،
 * دفعة 5): إشعار التقدم معرّف جديد لكل تشغيل، وإشعار
 * النتيجة (فشل/اكتمال) هوية ثابتة بهوية التحميل —
 * وسم لكل تحميل مع معرّف ثابت — فتكرار فشل التحميل
 * نفسه يحدّث إشعاره بدل إشعار مكرر.
 */
class DownloadWorkerTest {

    @Test
    fun `distinct runs get distinct even progress ids`() {
        val progress1 = allocateDownloadProgressNotificationId()
        val progress2 = allocateDownloadProgressNotificationId()

        assertNotEquals(progress1, progress2)
        assertEquals(0, progress1 % 2)
        assertEquals(0, progress2 % 2)
    }

    @Test
    fun `progress ids stay distinct across many allocations`() {
        val allocated = (1..100).map {
            allocateDownloadProgressNotificationId()
        }
        assertEquals(100, allocated.toSet().size)
        // معرّف النتيجة الثابت لا يصادم أي معرّف تقدم
        // (التقدم زوجي دائماً وهو فردي، والوسم يفرّق أصلاً).
        assertTrue(
            DOWNLOAD_TERMINAL_NOTIFICATION_ID !in allocated
        )
        assertTrue(DOWNLOAD_TERMINAL_NOTIFICATION_ID % 2 != 0)
    }

    @Test
    fun `terminal identity is stable for the same download`() {
        // فشلان للتحميل نفسه = هوية إشعار واحدة.
        assertEquals(
            downloadTerminalNotificationTag("dl-403"),
            downloadTerminalNotificationTag("dl-403")
        )
    }

    @Test
    fun `terminal identity differs between downloads`() {
        // تحميلان مختلفان = وسمان مختلفان = إشعاران،
        // ولو تصادم هاش معرّفيهما في أي بتات.
        assertNotEquals(
            downloadTerminalNotificationTag("dl-a"),
            downloadTerminalNotificationTag("dl-b")
        )
    }
}
