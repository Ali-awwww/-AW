package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * اختبارات حدّ سجل التشغيل (البند 145).
 * اختبار JVM عادٍ: `prependHistoryEntry` درز نقي بلا Android.
 */
class HistoryLimitTest {

    private fun historyEntry(id: String) = PlaybackHistoryEntry(
        item = MediaItemData(
            id = id,
            title = "مقطع $id",
            artistOrDesc = "",
            mediaUri = "content://example/$id",
            artworkUri = ""
        ),
        lastPositionMs = 1000L,
        durationMs = 60_000L
    )

    @Test
    fun `history limit is the single named constant thirty`() {
        assertEquals(30, LibraryPersistence.MAX_HISTORY)
    }

    @Test
    fun `prepending beyond the limit keeps the newest thirty`() {
        val current = (0 until 35).map { historyEntry("item_$it") }
        val result = prependHistoryEntry(current, historyEntry("newest"))

        assertEquals(30, result.size)
        assertEquals("newest", result[0].item.id)
        assertEquals("item_0", result[1].item.id)
        assertEquals("item_28", result[29].item.id)
    }

    @Test
    fun `replaying an existing item moves it to the front without duplicating`() {
        val current = listOf(historyEntry("a"), historyEntry("b"), historyEntry("c"))
        val result = prependHistoryEntry(current, historyEntry("b"))

        assertEquals(listOf("b", "a", "c"), result.map { it.item.id })
    }
}
