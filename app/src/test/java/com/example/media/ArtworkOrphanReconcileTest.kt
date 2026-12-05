package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.0.19 (F2 / البند 514) — ملف غلاف مفقود يُعامَل
 * كفارغ: الإخلاء (200 ملف / 50MB) أو مسح النظام
 * `cacheDir` يحذف الملف دون إخبار ViewModel، فيبقى
 * `artworkUri` معلّقاً في التخزين. درز المصالحة
 * `danglingArtworkUpdates` يبني خريطة مسح للعناصر التي
 * رابطها ملف ذاكرة مفقود فعلاً — فيُصفَّر الرابط عند
 * المسح التالي (لا ردّ نداء من المُخلي؛ انظر BUILD §7).
 *
 * العرض نفسه يعود للأيقونة أصلاً (Coil `error =
 * fallbackPainter`)، والجلب يعدّ المفقود مرشحاً أصلاً —
 * فهذا الدرز يصلح الحالة المخزّنة الكاذبة، لا العرض.
 */
class ArtworkOrphanReconcileTest {

    private fun item(id: String, artworkUri: String) = MediaItemData(
        id = id, title = "t$id", artistOrDesc = "d",
        mediaUri = "file:///x/$id", artworkUri = artworkUri,
        durationMs = 0L, mediaType = MediaType.AUDIO
    )

    private fun tempArtworkFile(name: String): File {
        val dir = java.nio.file.Files.createTempDirectory("artwork-orphan").toFile()
        return File(dir, name).apply { writeBytes(byteArrayOf(1, 2, 3)) }
    }

    @Test
    fun `missing embedded file is cleared`() {
        val uri = "file:///no/such/dir/art_gone.jpg"
        assertEquals(mapOf("a" to ""), danglingArtworkUpdates(listOf(item("a", uri))))
    }

    @Test
    fun `missing video thumb is cleared`() {
        val uri = "file:///no/such/dir/vthumb_gone.jpg"
        assertEquals(mapOf("a" to ""), danglingArtworkUpdates(listOf(item("a", uri))))
    }

    @Test
    fun `missing manual file is cleared too`() {
        // اليدوي معفيّ من الإخلاء لا من المسح: إن مسحه
        // النظام من cacheDir فلا رابط معلّق يبقى له.
        val uri = "file:///no/such/dir/manual_gone.jpg"
        assertEquals(mapOf("a" to ""), danglingArtworkUpdates(listOf(item("a", uri))))
    }

    @Test
    fun `existing cache file is kept`() {
        val file = tempArtworkFile("art_kept.jpg")
        try {
            val uri = "file://${file.absolutePath}"
            assertTrue(danglingArtworkUpdates(listOf(item("a", uri))).isEmpty())
        } finally {
            file.parentFile.deleteRecursively()
        }
    }

    @Test
    fun `non cache uri is never cleared`() {
        val items = listOf(
            item("a", "content://media/external/audio/albumart/7"),
            item("b", ""),
            item("c", "file:///storage/emulated/0/Music/cover.jpg")
        )
        assertTrue(danglingArtworkUpdates(items).isEmpty())
    }

    @Test
    fun `duplicate ids collapse to one entry`() {
        val uri = "file:///no/such/dir/art_dup.jpg"
        val updates = danglingArtworkUpdates(listOf(item("a", uri), item("a", uri)))
        assertEquals(mapOf("a" to ""), updates)
    }

    @Test
    fun `empty list maps to empty updates`() {
        assertTrue(danglingArtworkUpdates(emptyList()).isEmpty())
    }
}
