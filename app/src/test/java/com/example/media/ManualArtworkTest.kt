package com.example.media

import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.0.18 (521) — غلاف يدوي لمقطع (نموذج VLC/BlackPlayer):
 * «اختيار غلاف» من الجهاز يُكتب `manual_<id>.jpg` في
 * `<cacheDir>/artwork/` ويُضبط `artworkUri` — بلا أي طريق
 * يدوي قبله حين تغيب المصادر الثلاثة (مضمّن/معرّف
 * ألبوم/folder.jpg).
 *
 * القرار الحاسم (521 مقابل 514): الغلاف اليدوي ملف ذاكرة،
 * والمُخلي يحذف الأقدم أولاً بلا فحص «حيّ» — فاليدوي
 * معفيّ من الإخلاء صراحةً (لا يُحذف أبداً بإخلاء)،
 * والكنس اليتيم يبقى يغطيه (بلا عنصر حي يشير إليه يُكنس)،
 * والمسح الكلي اليدوي («مسح ذاكرة الغلاف») يمسحه مع روابطه
 * قصداً. الأولوية: يدوي > مضمّن > مجاور > معرّف ألبوم >
 * أيقونة — بالبناء (الجلب لا يمسّ رابطاً غير فارغ وملفه
 * موجود).
 */
class ManualArtworkTest {

    private fun item(id: String, uri: String, type: MediaType = MediaType.AUDIO) =
        MediaItemData(
            id = id,
            title = "t",
            artistOrDesc = "",
            mediaUri = "file:///x/$id.mp3",
            artworkUri = uri,
            durationMs = 1000L,
            mediaType = type,
            category = "x",
            isLocal = true
        )

    @Test
    fun `manual kind names files manual_id jpg`() {
        assertEquals("manual_abc-1.jpg", artworkCacheFileName(ArtworkKind.MANUAL, "abc-1"))
        assertEquals("art_abc-1.jpg", artworkCacheFileName(ArtworkKind.EMBEDDED, "abc-1"))
        assertEquals("vthumb_abc-1.jpg", artworkCacheFileName(ArtworkKind.VIDEO_THUMB, "abc-1"))
    }

    @Test
    fun `isManualArtworkUri matches only manual files`() {
        assertTrue(isManualArtworkUri("file:///cache/artwork/manual_abc.jpg"))
        assertFalse(isManualArtworkUri("file:///cache/artwork/art_abc.jpg"))
        assertFalse(isManualArtworkUri("file:///cache/artwork/vthumb_abc.jpg"))
        assertFalse(isManualArtworkUri("content://media/external/audio/albumart/7"))
        assertFalse(isManualArtworkUri(""))
    }

    @Test
    fun `isArtworkCacheFileUri includes manual files`() {
        // المسح الكلي («مسح ذاكرة الغلاف») يمسح روابط اليدوي
        // مع ملفاتها — بلا روابط معلّقة بعد المسح.
        assertTrue(isArtworkCacheFileUri("file:///cache/artwork/manual_abc.jpg"))
        assertTrue(isArtworkCacheFileUri("file:///cache/artwork/art_abc.jpg"))
        assertFalse(isArtworkCacheFileUri("content://media/external/audio/albumart/7"))
    }

    @Test
    fun `manual files are never evictable`() {
        assertTrue(isEvictableArtworkFile("art_abc.jpg"))
        assertTrue(isEvictableArtworkFile("vthumb_abc.jpg"))
        assertFalse(isEvictableArtworkFile("manual_abc.jpg"))
        assertFalse(isEvictableArtworkFile("other.jpg"))
        assertFalse(isEvictableArtworkFile("manual_abc.png"))
    }

    @Test
    fun `eviction never selects manual files even over the caps`() {
        val files = listOf(
            ArtworkCacheFile("manual_old.jpg", 10_000_000L, 1L),
            ArtworkCacheFile("art_a.jpg", 100L, 2L),
            ArtworkCacheFile("art_b.jpg", 100L, 3L),
            ArtworkCacheFile("art_c.jpg", 100L, 4L)
        )
        // 3 ملفات تلقائية والحدّ 2 — بلا الإعفاء لأُخلي الأقدم
        // (اليدوي، t=1)؛ وبه يُخلى الأقدم التلقائي وحده.
        val evicted = selectArtworkEvictions(files, maxFiles = 2, maxBytes = 50L * 1024 * 1024)
        assertEquals(listOf("art_a.jpg"), evicted.map { it.name })
    }

    @Test
    fun `eviction caps count only evictable files`() {
        val files = listOf(
            ArtworkCacheFile("manual_old.jpg", 10_000_000L, 1L),
            ArtworkCacheFile("art_a.jpg", 100L, 2L),
            ArtworkCacheFile("art_b.jpg", 100L, 3L)
        )
        // حدّ الملفات 2 والملفان التلقائيان 2 — لا إخلاء أبداً،
        // فاليدوي خارج الميزانية لا داخلها.
        assertTrue(selectArtworkEvictions(files, maxFiles = 2, maxBytes = 50L * 1024 * 1024).isEmpty())
    }

    @Test
    fun `artworkCacheFileId extracts the item id for all kinds`() {
        assertEquals("abc", artworkCacheFileId("manual_abc.jpg"))
        assertEquals("abc", artworkCacheFileId("art_abc.jpg"))
        assertEquals("abc", artworkCacheFileId("vthumb_abc.jpg"))
        assertNull(artworkCacheFileId("other.jpg"))
        assertNull(artworkCacheFileId("manual_.jpg"))
        assertNull(artworkCacheFileId("manual_abc.png"))
    }

    @Test
    fun `readCappedBytes returns bytes within the cap and null above it`() {
        val small = "hello".toByteArray()
        assertEquals(
            "hello",
            readCappedBytes(ByteArrayInputStream(small), 20L)?.decodeToString()
        )
        // بالضبط عند الحدّ يُقبَل.
        val exact = ByteArray(20) { 1 }
        assertEquals(20, readCappedBytes(ByteArrayInputStream(exact), 20L)?.size)
        // بايت واحد فوق الحدّ يُرفَض.
        val over = ByteArray(21) { 1 }
        assertNull(readCappedBytes(ByteArrayInputStream(over), 20L))
    }

    @Test
    fun `preserveManualArtwork keeps manual covers across re-import`() {
        val old = listOf(
            item("a", "file:///cache/artwork/manual_a.jpg"),
            item("b", "file:///cache/artwork/art_b.jpg"),
            item("c", "")
        )
        val fresh = listOf(
            item("a", ""),
            item("b", ""),
            item("c", "file:///cache/artwork/art_c.jpg"),
            item("d", "")
        )
        val kept = preserveManualArtwork(old, fresh)
        assertEquals("file:///cache/artwork/manual_a.jpg", kept[0].artworkUri)
        // b كان مضمّناً لا يدوياً — لا يُحفَظ.
        assertEquals("", kept[1].artworkUri)
        assertEquals("file:///cache/artwork/art_c.jpg", kept[2].artworkUri)
        assertEquals("", kept[3].artworkUri)
        // المدخلات لم تُعدَّل.
        assertEquals("", fresh[0].artworkUri)
    }

    @Test
    fun `preserveManualArtwork is a no-op without manual covers`() {
        val old = listOf(item("a", "file:///cache/artwork/art_a.jpg"))
        val fresh = listOf(item("a", ""))
        assertEquals(fresh, preserveManualArtwork(old, fresh))
        assertEquals(fresh, preserveManualArtwork(emptyList(), fresh))
    }
}
