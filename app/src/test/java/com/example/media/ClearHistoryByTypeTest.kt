package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * اختبارات المسح حسب النوع من سجل التشغيل (v1.0.15، البند 232).
 * `clearHistoryEntries` درز نقي بلا Android يعيش في
 * `MediaPlayerViewModel.kt` بجانب `prependHistoryEntry`:
 * مسح نوع واحد يبقي النوع الآخر كما هو؛ مسح بلا نوع
 * (null) يفرغ السجل كاملاً كما كان `clearHistory()` من قبل.
 */
class ClearHistoryByTypeTest {

    private fun historyEntry(id: String, type: MediaType) = PlaybackHistoryEntry(
        item = MediaItemData(
            id = id,
            title = "مقطع $id",
            artistOrDesc = "",
            mediaUri = "content://example/$id",
            artworkUri = "",
            mediaType = type
        ),
        lastPositionMs = 1000L,
        durationMs = 60_000L
    )

    private fun mixed() = listOf(
        historyEntry("v1", MediaType.VIDEO),
        historyEntry("a1", MediaType.AUDIO),
        historyEntry("v2", MediaType.VIDEO)
    )

    @Test
    fun `clearing video keeps audio entries in order`() {
        val result = clearHistoryEntries(mixed(), MediaType.VIDEO)
        assertEquals(listOf("a1"), result.map { it.item.id })
    }

    @Test
    fun `clearing audio keeps video entries in order`() {
        val result = clearHistoryEntries(mixed(), MediaType.AUDIO)
        assertEquals(listOf("v1", "v2"), result.map { it.item.id })
    }

    @Test
    fun `clearing with null type empties the whole history`() {
        assertEquals(emptyList<PlaybackHistoryEntry>(), clearHistoryEntries(mixed(), null))
    }

    @Test
    fun `clearing a type with no entries leaves the list unchanged`() {
        val audiosOnly = listOf(historyEntry("a1", MediaType.AUDIO))
        assertEquals(listOf("a1"), clearHistoryEntries(audiosOnly, MediaType.VIDEO).map { it.item.id })
    }

    @Test
    fun `clearing an empty history stays empty`() {
        assertEquals(
            emptyList<PlaybackHistoryEntry>(),
            clearHistoryEntries(emptyList(), MediaType.VIDEO)
        )
    }
}
