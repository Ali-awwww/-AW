package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اختبارات منطق ذاكرة الغلاف النقي (v1.0.16، عيب الأيقونة/
 * الصورة — P2 الشريحة 2). `ArtworkCacheLogic.kt` بلا Android:
 * تسمية ملفات الذاكرة + منتقي الإخلاء LRU. الحدود مثبتة
 * (200 ملف / 50MB) وتُمرَّر كمعاملات هنا لاختبار الحدود
 * الصغيرة بدل انتظار 200 ملف.
 */
class ArtworkCacheLogicTest {

    @Test
    fun `embedded art file name uses the art prefix and keeps a uuid`() {
        assertEquals(
            "art_550e8400-e29b-41d4-a716-446655440000.jpg",
            artworkCacheFileName(
                ArtworkKind.EMBEDDED,
                "550e8400-e29b-41d4-a716-446655440000"
            )
        )
    }

    @Test
    fun `video thumbnail file name uses the vthumb prefix`() {
        assertEquals(
            "vthumb_mediastore_video_42.jpg",
            artworkCacheFileName(ArtworkKind.VIDEO_THUMB, "mediastore_video_42")
        )
    }

    @Test
    fun `hostile item id cannot escape the artwork dir`() {
        // «/» تُستبدل بـ «_» فلا يبقى فاصل مسار؛ الاسم الكامل
        // يبقى «art_…jpg» فيُستعمل كاسم مفرد داخل مجلد artwork/
        // فقط. «..» كجزء من الوسط بلا فاصل لا تجتاز مساراً —
        // الخطر هو الفاصل وحده، لا النقطتان.
        val name = artworkCacheFileName(ArtworkKind.EMBEDDED, "../x")
        assertEquals("art_.._x.jpg", name)
        assertFalse(name.contains("/"))
        assertFalse(name.contains("\\"))
        assertTrue(name.startsWith("art_"))
        assertTrue(name.endsWith(".jpg"))
    }

    @Test
    fun `safe ids pass through the sanitizer unchanged`() {
        assertEquals(
            "art_tree_-123456789.jpg",
            artworkCacheFileName(ArtworkKind.EMBEDDED, "tree_-123456789")
        )
        assertEquals(
            "art_dl_9f2c.jpg",
            artworkCacheFileName(ArtworkKind.EMBEDDED, "dl_9f2c")
        )
    }

    private fun file(name: String, size: Long, lastModified: Long) =
        ArtworkCacheFile(name = name, sizeBytes = size, lastModifiedMs = lastModified)

    @Test
    fun `under both caps nothing is evicted`() {
        val files = listOf(
            file("art_a.jpg", 100L, 1000L),
            file("art_b.jpg", 100L, 2000L)
        )
        assertTrue(selectArtworkEvictions(files, maxFiles = 200, maxBytes = 50L * 1024 * 1024).isEmpty())
    }

    @Test
    fun `empty dir evicts nothing`() {
        assertTrue(selectArtworkEvictions(emptyList(), maxFiles = 3, maxBytes = 1000L).isEmpty())
    }

    @Test
    fun `exactly at the caps nothing is evicted`() {
        val files = listOf(
            file("art_a.jpg", 500L, 1000L),
            file("art_b.jpg", 500L, 2000L)
        )
        assertTrue(selectArtworkEvictions(files, maxFiles = 2, maxBytes = 1000L).isEmpty())
    }

    @Test
    fun `over the file count the oldest files go first`() {
        val files = listOf(
            file("art_old.jpg", 100L, 1000L),
            file("art_mid.jpg", 100L, 2000L),
            file("art_new.jpg", 100L, 3000L),
            file("art_newest.jpg", 100L, 4000L),
            file("art_latest.jpg", 100L, 5000L)
        )
        val evicted = selectArtworkEvictions(files, maxFiles = 3, maxBytes = 100_000L)
        assertEquals(listOf("art_old.jpg", "art_mid.jpg"), evicted.map { it.name })
    }

    @Test
    fun `over the byte cap the oldest files go first until under`() {
        val files = listOf(
            file("art_old.jpg", 600L, 1000L),
            file("art_mid.jpg", 600L, 2000L),
            file("art_new.jpg", 600L, 3000L)
        )
        val evicted = selectArtworkEvictions(files, maxFiles = 200, maxBytes = 1000L)
        assertEquals(listOf("art_old.jpg", "art_mid.jpg"), evicted.map { it.name })
    }

    @Test
    fun `both caps together evict until both hold`() {
        val files = listOf(
            file("art_old.jpg", 900L, 1000L),
            file("art_mid.jpg", 900L, 2000L),
            file("art_new.jpg", 100L, 3000L),
            file("art_newest.jpg", 100L, 4000L)
        )
        // 4 ملفات (>3) و2000 بايت (>1000): الأقدم أولاً حتى
        // يبقى 3 ملفات و200 بايت فقط.
        val evicted = selectArtworkEvictions(files, maxFiles = 3, maxBytes = 1000L)
        assertEquals(listOf("art_old.jpg", "art_mid.jpg"), evicted.map { it.name })
    }
}
