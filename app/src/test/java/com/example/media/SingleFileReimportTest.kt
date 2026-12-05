package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * v1.0.19 (F1) — إعادة استيراد ملف واحد لا تصنع نسخة
 * مكررة: المطابقة برابط الوسائط نفسه أو بمسار الملف
 * المستخرَج منه (دلالة `dedupeKeys` نفسها المستعملة في
 * دمج المسح) — فيُعاد استخدام العنصر الموجود بمعرّفه
 * (فيبقى غلافه اليدوي ومراجع سجله وقوائمه)، وتُحدَّث
 * بياناته الوصفية من الاستيراد الجديد.
 */
class SingleFileReimportTest {

    private fun item(
        id: String,
        mediaUri: String,
        title: String = "t$id",
        artist: String = "",
        addedAtMs: Long = 0L,
        artworkUri: String = "",
        isFavorite: Boolean = false,
        category: String = "ملفات الجهاز"
    ) = MediaItemData(
        id = id, title = title, artistOrDesc = "d",
        mediaUri = mediaUri, artworkUri = artworkUri,
        durationMs = 1000L, mediaType = MediaType.AUDIO,
        category = category, isFavorite = isFavorite,
        isLocal = true, artist = artist, addedAtMs = addedAtMs
    )

    @Test
    fun `exact media uri matches the existing entry`() {
        val existing = item("old", "content://com.android.externalstorage.documents/document/primary%3AMusic%2Fsong.mp3")
        val found = findSingleFileReimportTarget(
            listOf(existing),
            "content://com.android.externalstorage.documents/document/primary%3AMusic%2Fsong.mp3"
        )
        assertEquals(existing, found)
    }

    @Test
    fun `same file under a different uri form matches by path`() {
        // الملف نفسه استُورد مرة برابط مستند SAF ومرة
        // برابط file:// — المطابقة بمسار الملف المستخرَج.
        val existing = item(
            "old",
            "content://com.android.externalstorage.documents/tree/primary%3AMusic/document/primary%3AMusic%2Fsong.mp3"
        )
        val found = findSingleFileReimportTarget(
            listOf(existing),
            "file:///storage/emulated/0/Music/song.mp3"
        )
        assertEquals(existing, found)
    }

    @Test
    fun `different file does not match`() {
        val existing = item("old", "file:///storage/emulated/0/Music/song.mp3")
        assertNull(
            findSingleFileReimportTarget(
                listOf(existing),
                "file:///storage/emulated/0/Music/other.mp3"
            )
        )
    }

    @Test
    fun `blank uri never matches`() {
        val existing = item("old", "file:///storage/emulated/0/Music/song.mp3")
        assertNull(findSingleFileReimportTarget(listOf(existing), ""))
        assertNull(findSingleFileReimportTarget(listOf(existing), "   "))
    }

    @Test
    fun `empty library never matches`() {
        assertNull(
            findSingleFileReimportTarget(
                emptyList(),
                "file:///storage/emulated/0/Music/song.mp3"
            )
        )
    }

    @Test
    fun `reimport keeps id and addedAtMs and favourite`() {
        val existing = item(
            "old", "file:///x/song.mp3", title = "Old",
            artist = "Old Artist", addedAtMs = 111L,
            artworkUri = "file:///cache/artwork/manual_old.jpg",
            isFavorite = true
        )
        val incoming = item(
            "new", "file:///x/song.mp3", title = "New",
            artist = "New Artist", addedAtMs = 999L,
            artworkUri = "file:///cache/artwork/art_new.jpg"
        )
        val resolved = reimportedItem(
            existing, incoming,
            artworkUri = "file:///cache/artwork/manual_old.jpg"
        )
        assertEquals("old", resolved.id)
        assertEquals(111L, resolved.addedAtMs)
        assertEquals(true, resolved.isFavorite)
        assertEquals("New", resolved.title)
        assertEquals("New Artist", resolved.artist)
        assertEquals("file:///x/song.mp3", resolved.mediaUri)
        assertEquals("file:///cache/artwork/manual_old.jpg", resolved.artworkUri)
    }

    @Test
    fun `reimport with unknown old addedAtMs takes the new stamp`() {
        val existing = item("old", "file:///x/song.mp3", addedAtMs = 0L)
        val incoming = item("new", "file:///x/song.mp3", addedAtMs = 999L)
        val resolved = reimportedItem(existing, incoming, artworkUri = "")
        assertEquals(999L, resolved.addedAtMs)
    }

    // --- حفظ وقت الإضافة عند إعادة استيراد مجلد ---

    @Test
    fun `preserveAddedAtMs keeps the old stamp for the same id`() {
        val old = listOf(item("a", "file:///x/a.mp3", addedAtMs = 111L))
        val new = listOf(item("a", "file:///x/a.mp3", addedAtMs = 999L))
        val result = preserveAddedAtMs(old, new)
        assertEquals(listOf(111L), result.map { it.addedAtMs })
    }

    @Test
    fun `preserveAddedAtMs keeps the new stamp when the old is unknown`() {
        val old = listOf(item("a", "file:///x/a.mp3", addedAtMs = 0L))
        val new = listOf(item("a", "file:///x/a.mp3", addedAtMs = 999L))
        val result = preserveAddedAtMs(old, new)
        assertEquals(listOf(999L), result.map { it.addedAtMs })
    }

    @Test
    fun `preserveAddedAtMs leaves unmatched items alone and inputs unmutated`() {
        val old = listOf(item("a", "file:///x/a.mp3", addedAtMs = 111L))
        val new = listOf(
            item("a", "file:///x/a.mp3", addedAtMs = 999L),
            item("b", "file:///x/b.mp3", addedAtMs = 555L)
        )
        val oldSnapshot = old.toList()
        val newSnapshot = new.toList()
        val result = preserveAddedAtMs(old, new)
        assertEquals(listOf(111L, 555L), result.map { it.addedAtMs })
        assertEquals(oldSnapshot, old)
        assertEquals(newSnapshot, new)
    }

    @Test
    fun `preserveAddedAtMs without old items returns the new list itself`() {
        val new = listOf(item("b", "file:///x/b.mp3", addedAtMs = 555L))
        assertEquals(new, preserveAddedAtMs(emptyList(), new))
    }

    // --- v1.0.20 (L1): رابط MediaStore المحلول عند
    // الاستيراد — ملف ممسوح أصلاً (رابط content://media)
    // يعاد استيراده عبر منتقي الملفات (رابط SAF) فلا
    // يصنع نسخة مكررة. ---

    @Test
    fun `resolved mediastore uri matches a scanned entry`() {
        // عنصر ممسوح برابط MediaStore؛ الاستيراد الجديد
        // برابط SAF للملف نفسه؛ والرابط المحلول (استعلام
        // DATA بالمسار) يطابق العنصر الممسوح.
        val existing = item("old", "content://media/external/audio/media/42")
        val found = findSingleFileReimportTarget(
            listOf(existing),
            "content://com.android.externalstorage.documents/document/primary%3AMusic%2Fsong.mp3",
            resolvedMediaStoreUri = "content://media/external/audio/media/42"
        )
        assertEquals(existing, found)
    }

    @Test
    fun `resolved video uri matches a scanned video entry`() {
        val existing = item("old", "content://media/external/video/media/7")
        val found = findSingleFileReimportTarget(
            listOf(existing),
            "content://com.android.externalstorage.documents/document/primary%3AMovies%2Fclip.mp4",
            resolvedMediaStoreUri = "content://media/external/video/media/7"
        )
        assertEquals(existing, found)
    }

    @Test
    fun `null resolved uri leaves the old behaviour`() {
        val existing = item("old", "file:///storage/emulated/0/Music/song.mp3")
        assertNull(
            findSingleFileReimportTarget(
                listOf(existing),
                "file:///storage/emulated/0/Music/other.mp3",
                resolvedMediaStoreUri = null
            )
        )
    }

    @Test
    fun `blank resolved uri never matches`() {
        val existing = item("old", "content://media/external/audio/media/42")
        assertNull(
            findSingleFileReimportTarget(
                listOf(existing),
                "content://com.android.externalstorage.documents/document/primary%3AMusic%2Fsong.mp3",
                resolvedMediaStoreUri = ""
            )
        )
        assertNull(
            findSingleFileReimportTarget(
                listOf(existing),
                "content://com.android.externalstorage.documents/document/primary%3AMusic%2Fsong.mp3",
                resolvedMediaStoreUri = "   "
            )
        )
    }

    @Test
    fun `resolved uri for a different file does not match`() {
        val existing = item("old", "content://media/external/audio/media/42")
        assertNull(
            findSingleFileReimportTarget(
                listOf(existing),
                "content://com.android.externalstorage.documents/document/primary%3AMusic%2Fsong.mp3",
                resolvedMediaStoreUri = "content://media/external/audio/media/99"
            )
        )
    }
}
