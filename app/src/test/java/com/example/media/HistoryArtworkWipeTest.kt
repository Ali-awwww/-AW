package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.0.18 (O1 — QA-1.0.17 §4) — «مسح ذاكرة الغلاف» كان يمسح
 * `artworkUri` للمكتبة وقوائم التشغيل والتنزيلات فقط، فبقي
 * عنصر محذوف من المكتبة لكنه ما زال في سجل التشغيل برابط
 * غلاف بالٍ إلى الأبد (الشريط الأخير بلا محفّز كسول). الدرز
 * النقي [clearArtworkUpdates] يبني خريطة المسح من أي قائمة
 * عناصر — ومنها عناصر السجل — بنفس فلتر ملفات الذاكرة.
 */
class HistoryArtworkWipeTest {

    private fun item(id: String, artworkUri: String) = MediaItemData(
        id = id,
        title = "t-$id",
        artistOrDesc = "a",
        mediaUri = "file:///x/$id.mp4",
        artworkUri = artworkUri,
        mediaType = MediaType.VIDEO
    )

    @Test
    fun `history-only video with cache-file uri is wiped`() {
        // O1: عنصر في السجل وحده (حُذف من المكتبة) — رابطه ملف
        // ذاكرة، فيجب أن تدخل خريطة المسح.
        val updates = clearArtworkUpdates(
            listOf(item("h1", "file:///cache/artwork/vthumb_h1.jpg"))
        )
        assertEquals(mapOf("h1" to ""), updates)
    }

    @Test
    fun `library and history items wipe together`() {
        val updates = clearArtworkUpdates(
            listOf(
                item("v1", "file:///cache/artwork/vthumb_v1.jpg"),
                item("a1", "file:///cache/artwork/art_a1.jpg"),
                item("h1", "file:///cache/artwork/art_h1.jpg")
            )
        )
        assertEquals(
            mapOf("v1" to "", "a1" to "", "h1" to ""),
            updates
        )
    }

    @Test
    fun `mediaStore album-art uri is never wiped`() {
        val updates = clearArtworkUpdates(
            listOf(item("a1", "content://media/external/audio/albumart/7"))
        )
        assertTrue(updates.isEmpty())
    }

    @Test
    fun `blank artwork uri is never wiped`() {
        val updates = clearArtworkUpdates(
            listOf(item("v1", ""), item("v2", "   "))
        )
        assertTrue(updates.isEmpty())
    }

    @Test
    fun `duplicate ids collapse to one entry`() {
        val updates = clearArtworkUpdates(
            listOf(
                item("v1", "file:///cache/artwork/vthumb_v1.jpg"),
                item("v1", "file:///cache/artwork/vthumb_v1.jpg")
            )
        )
        assertEquals(mapOf("v1" to ""), updates)
    }

    @Test
    fun `non-cache file uri is never wiped`() {
        val updates = clearArtworkUpdates(
            listOf(item("v1", "file:///storage/emulated/0/Movies/cover.jpg"))
        )
        assertTrue(updates.isEmpty())
    }
}
