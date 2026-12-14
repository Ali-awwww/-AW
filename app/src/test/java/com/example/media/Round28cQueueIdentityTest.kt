package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 28 (حزمة C) — انفصال طابور/مشغّل بالهوية:
 * حدّ الجولة 27 كان أن فحص العدد لا يكشف انفصالاً
 * بعدد متساوٍ وعناصر مختلفة. الآن المعرّفات
 * بالترتيب، وموضع/نية إعادة المزامنة من الجاري
 * المعروض لا من عنصر غريب ولا إيقاف مفاجئ.
 */
class Round28cQueueIdentityTest {

    @Test
    fun `equal count different items resyncs`() {
        // الحدّ نفسه: 3 مقابل 3 وعناصر مختلفة.
        assertTrue(
            shouldResyncQueueToPlayer(
                listOf("a", "b", "c"),
                listOf("a", "b", "x")
            )
        )
        assertTrue(
            shouldResyncQueueToPlayer(
                listOf("a", "b", "c"),
                listOf("x", "y", "z")
            )
        )
    }

    @Test
    fun `equal count different order resyncs`() {
        assertTrue(
            shouldResyncQueueToPlayer(
                listOf("a", "b", "c"),
                listOf("b", "a", "c")
            )
        )
        // نسخ مكررة: الترتيب موضعاً بموضع.
        assertTrue(
            shouldResyncQueueToPlayer(
                listOf("a", "b", "a"),
                listOf("a", "a", "b")
            )
        )
        assertFalse(
            shouldResyncQueueToPlayer(
                listOf("a", "b", "a"),
                listOf("a", "b", "a")
            )
        )
    }

    @Test
    fun `identical queue does not resync`() {
        assertFalse(
            shouldResyncQueueToPlayer(
                listOf("a", "b"), listOf("a", "b")
            )
        )
        // طابور فارغ لا يمسح ما في المشغّل.
        assertFalse(
            shouldResyncQueueToPlayer(
                emptyList(), listOf("a")
            )
        )
    }

    @Test
    fun `same queue seek requires player identity`() {
        val ids = listOf("a", "b", "c")
        assertTrue(shouldSeekSameQueue(ids, ids, ids, true))
        // عدد متساوٍ وعنصر غريب: قفز كان يقع عليه.
        assertFalse(
            shouldSeekSameQueue(
                ids, ids, listOf("a", "b", "x"), true
            )
        )
        assertFalse(
            shouldSeekSameQueue(
                ids, ids, listOf("c", "b", "a"), true
            )
        )
    }

    @Test
    fun `resync position from displayed current only`() {
        // عنصر المشغّل الجاري هو المعروض: موضعه الحي.
        assertEquals(
            90_000L,
            resolveResyncPositionMs("a", "a", 90_000L, 89_800L)
        )
        // منفصل: المحفوظ لا موضع العنصر الغريب.
        assertEquals(
            1_800_000L,
            resolveResyncPositionMs("x", "a", 10_000L, 1_800_000L)
        )
        // مشغّل فارغ: المحفوظ (لا 0).
        assertEquals(
            1_800_000L,
            resolveResyncPositionMs(null, "a", 0L, 1_800_000L)
        )
        assertEquals(
            0L,
            resolveResyncPositionMs("x", "a", -5L, -1L)
        )
    }

    @Test
    fun `resync keeps intent without surprise play`() {
        // كان مشغِّلاً: يكمل المعروض لا يوقفه إصلاح.
        assertTrue(shouldKeepPlayingAfterResync(true, false))
        // موقوف/فارغ: يبقى موقوفاً.
        assertFalse(shouldKeepPlayingAfterResync(false, false))
        // منتهٍ لا يُبعث وحده ولو نيته باقية.
        assertFalse(shouldKeepPlayingAfterResync(true, true))
        assertFalse(shouldKeepPlayingAfterResync(false, true))
    }
}
