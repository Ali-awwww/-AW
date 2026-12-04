package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اختبارات تخصيص معرّفات إشعارات التنزيل (البند 141 + 177).
 * اختبار JVM عادٍ: `allocateDownloadNotificationIds` درز نقي بلا
 * Android (عدّاد ذري في الملف نفسه، لا في صنف العامل).
 */
class DownloadWorkerTest {

    @Test
    fun `distinct allocations get distinct progress and terminal ids`() {
        val (progress1, terminal1) = allocateDownloadNotificationIds()
        val (progress2, terminal2) = allocateDownloadNotificationIds()

        assertNotEquals(progress1, progress2)
        assertNotEquals(terminal1, terminal2)
        assertNotEquals(progress1, terminal1)
        assertNotEquals(progress2, terminal2)
        assertNotEquals(progress1, terminal2)
        assertNotEquals(progress2, terminal1)
    }

    @Test
    fun `terminal ids never collide with any progress id across many allocations`() {
        val allocated = (1..100).map { allocateDownloadNotificationIds() }
        val progressIds = allocated.map { it.first }.toSet()
        val terminalIds = allocated.map { it.second }.toSet()

        assertEquals(100, progressIds.size)
        assertEquals(100, terminalIds.size)
        assertTrue(progressIds.intersect(terminalIds).isEmpty())
    }

    @Test
    fun `progress ids are even and terminal ids are odd`() {
        val (progress, terminal) = allocateDownloadNotificationIds()
        assertEquals(0, progress % 2)
        // v1.0.11 (N8): لا `assertEquals(1, terminal % 2)` — فباقي
        // القسمة في Kotlin مبتور (`%` يعيد -1 لا 1 لعدد فردي سالب)،
        // ومعرّف الإكمال يصير سالباً بعد نحو 2^30 تخصيصاً. الفردية
        // نفسها هي المطلوب، لا قيمة الباقي.
        assertTrue(terminal % 2 != 0)
        assertEquals(progress + 1, terminal)
    }

    @Test
    fun `a retry run allocates a fresh pair disjoint from the previous run`() {
        // v1.0.11 (N6): كل تشغيل لـ doWork — بما فيه إعادة المحاولة —
        // يأخذ زوجاً جديداً من العدّاد الأحادي، فلا يشارك التشغيل
        // الجديد أي معرّف مع التشغيل السابق ولا يكتب فوق إشعاره.
        val (progress1, terminal1) = allocateDownloadNotificationIds()
        val (progress2, terminal2) = allocateDownloadNotificationIds()
        assertNotEquals(progress1, progress2)
        assertNotEquals(terminal1, terminal2)
        assertNotEquals(progress1, terminal2)
        assertNotEquals(progress2, terminal1)
        assertEquals(0, progress2 % 2)
        assertTrue(terminal2 % 2 != 0)
        assertEquals(progress2 + 1, terminal2)
    }

    @Test
    fun `download ids whose hash codes collide in the low 12 bits still get distinct ids`() {
        // ابحث عن زوج يتصادم في الصيغة القديمة فعلاً.
        val seen = mutableMapOf<Int, String>()
        var first: String? = null
        var second: String? = null
        for (i in 0 until 100_000) {
            val id = "download-$i"
            val slot = id.hashCode() and 0x0FFF
            val previous = seen.putIfAbsent(slot, id)
            if (previous != null && previous != id) {
                first = previous
                second = id
                break
            }
        }
        assertNotNull(first)
        assertNotNull(second)
        // الصيغة القديمة كانت تعطيهما المعرف نفسه:
        assertEquals(first!!.hashCode() and 0x0FFF, second!!.hashCode() and 0x0FFF)
        // والصيغة الجديدة تعطيهما معرّفين مختلفين:
        val (progress1, _) = allocateDownloadNotificationIds()
        val (progress2, _) = allocateDownloadNotificationIds()
        assertNotEquals(progress1, progress2)
    }
}
