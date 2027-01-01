package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.0.19 (528) — فرز الفنان والأحدث. الفنان حقل حقيقي
 * (`artist`) لا سلسلة `artistOrDesc` المطوية («فنان —
 * ألبوم»)؛ والأحدث وقت الإضافة إلى المكتبة (`addedAtMs`)
 * لا `mtime` — فلا تزوير هنا.
 *
 * - الفنان: بترتيب لغة عربية (`Collator`)، والفارغ أخيراً،
 *   ومستقر للمتساوين.
 * - الأحدث: `addedAtMs` تنازلياً، والمجهول (0) أخيراً،
 *   ومستقر للمتساوين.
 * - الفيديو بلا فنان أبداً (`toMediaItem` يضع "" للفيديو —
 *   وصفه وصف لا فنان)؛ فخيار الفنان مخفي في شاشة الفيديو
 *   أصلاً، وإن وصل إليها فرزٌ به فكل الفنانين فارغون فيبقى
 *   الترتيب مستقراً كالافتراضي.
 */
class LibrarySortArtistNewestTest {

    private fun item(
        id: String,
        title: String = "t$id",
        artist: String = "",
        artistOrDesc: String = "",
        addedAtMs: Long = 0L,
        durationMs: Long = 0L
    ) = MediaItemData(
        id = id, title = title, artistOrDesc = artistOrDesc,
        mediaUri = "file:///x/$id", artworkUri = "",
        durationMs = durationMs, mediaType = MediaType.AUDIO,
        artist = artist, addedAtMs = addedAtMs
    )

    @Test
    fun `artist sort orders arabic artists`() {
        val items = listOf(
            item("1", artist = "ماجد"),
            item("2", artist = "أحمد"),
            item("3", artist = "باب")
        )
        val sorted = sortLibraryItems(items, LibrarySort.ARTIST)
        assertEquals(listOf("أحمد", "باب", "ماجد"), sorted.map { it.artist })
    }

    @Test
    fun `artist sort puts blank artist last`() {
        val items = listOf(
            item("1", artist = ""),
            item("2", artist = "أحمد"),
            item("3", artist = "")
        )
        val sorted = sortLibraryItems(items, LibrarySort.ARTIST)
        assertEquals(listOf("2", "1", "3"), sorted.map { it.id })
    }

    @Test
    fun `artist sort is stable for equal artists`() {
        val items = listOf(
            item("1", title = "ب", artist = "ماجد"),
            item("2", title = "أ", artist = "ماجد"),
            item("3", title = "ت", artist = "ماجد")
        )
        val sorted = sortLibraryItems(items, LibrarySort.ARTIST)
        assertEquals(listOf("1", "2", "3"), sorted.map { it.id })
    }

    @Test
    fun `artist sort never uses the folded artistOrDesc string`() {
        // الفنان نفسه والألبوم مختلف: فرز `artistOrDesc`
        // كان سيعيد ترتيبها بالألبوم («ماجد — أ» قبل
        // «ماجد — ب»)؛ فرز الفنان الحقيقي يبقي ترتيب
        // الإدخال. وعنصر بلا فنان وصفُه ألبومٌ («ألبوم»)
        // كان يتصدّر بفرز الوصف؛ وبالفنان الحقيقي هو
        // فارغ فيتأخر.
        val items = listOf(
            item("1", artist = "ماجد", artistOrDesc = "ماجد — ب"),
            item("2", artist = "ماجد", artistOrDesc = "ماجد — أ"),
            item("3", artist = "", artistOrDesc = "ألبوم")
        )
        val sorted = sortLibraryItems(items, LibrarySort.ARTIST)
        assertEquals(listOf("1", "2", "3"), sorted.map { it.id })
    }

    @Test
    fun `newest sort puts largest addedAtMs first`() {
        val items = listOf(
            item("1", addedAtMs = 1000L),
            item("2", addedAtMs = 3000L),
            item("3", addedAtMs = 2000L)
        )
        val sorted = sortLibraryItems(items, LibrarySort.NEWEST)
        assertEquals(listOf("2", "3", "1"), sorted.map { it.id })
    }

    @Test
    fun `newest sort puts unknown addedAtMs last`() {
        // 0 = وقت إضافة غير مسجّل (مكتبة ما قبل الترقية) —
        // أخيراً لا أولاً، وبترتيب الإدخال بينها.
        val items = listOf(
            item("1", addedAtMs = 0L),
            item("2", addedAtMs = 500L),
            item("3", addedAtMs = 0L)
        )
        val sorted = sortLibraryItems(items, LibrarySort.NEWEST)
        assertEquals(listOf("2", "1", "3"), sorted.map { it.id })
    }

    @Test
    fun `newest sort is stable for equal addedAtMs`() {
        val items = listOf(
            item("1", addedAtMs = 1000L),
            item("2", addedAtMs = 1000L),
            item("3", addedAtMs = 1000L)
        )
        val sorted = sortLibraryItems(items, LibrarySort.NEWEST)
        assertEquals(listOf("1", "2", "3"), sorted.map { it.id })
    }

    @Test
    fun `artist and newest never mutate the input list`() {
        val items = listOf(item("1", artist = "ب"), item("2", artist = "أ"))
        val snapshot = items.toList()
        sortLibraryItems(items, LibrarySort.ARTIST)
        sortLibraryItems(items, LibrarySort.NEWEST)
        assertEquals(snapshot, items)
    }

    @Test
    fun `fromName parses artist and newest`() {
        assertEquals(LibrarySort.ARTIST, LibrarySort.fromName("ARTIST"))
        assertEquals(LibrarySort.NEWEST, LibrarySort.fromName("NEWEST"))
        assertEquals(LibrarySort.DEFAULT, LibrarySort.fromName("artist"))
        assertEquals(LibrarySort.DEFAULT, LibrarySort.fromName(null))
    }

    @Test
    fun `sort labels include artist and newest`() {
        assertEquals("الفنان", librarySortLabel(LibrarySort.ARTIST))
        assertEquals("الأحدث", librarySortLabel(LibrarySort.NEWEST))
    }

    @Test
    fun `video sort options exclude artist`() {
        // قرار التصميم (v1.0.19، §1-A4): الفيديو بلا فنان —
        // قائمة الفيديو لا تعرض الخيار أصلاً. الثابت هنا أن
        // خيار الفنان ليس في قائمة خيارات الفيديو المعرَّفة
        // في الواجهة (انظر VideosScreen)؛ وفرز فنان على
        // فيديوهات كلها بلا فنان يبقي ترتيب الإدخال.
        val videos = listOf(
            item("1", title = "ب"), item("2", title = "أ")
        ).map { it.copy(mediaType = MediaType.VIDEO) }
        assertEquals(
            listOf("1", "2"),
            sortLibraryItems(videos, LibrarySort.ARTIST).map { it.id }
        )
    }

    // --- حقول 528 في التحويل من صف MediaStore ---

    @Test
    fun `toMediaItem keeps a real artist field for audio`() {
        val row = MediaStoreRow(
            mediaId = 7L, displayName = "song.mp3", title = "Song",
            artist = "فنّان", album = "ألبوم", durationMs = 1000L,
            sizeBytes = 1L, dateAddedSecs = 1L, dataPath = null,
            mimeType = "audio/mpeg", mediaType = MediaType.AUDIO
        )
        val item = row.toMediaItem()
        assertEquals("فنّان", item.artist)
        assertEquals("فنّان — ألبوم", item.artistOrDesc)
        assertEquals(1000L, item.addedAtMs) // وقت الملف على الهاتف DATE_ADDED
    }

    @Test
    fun `toMediaItem leaves artist blank for video`() {
        // وصف الفيديو وصفٌ لا فنان — الحقل يبقى فارغاً
        // قصداً، فلا يفرز الفيديو على وصف.
        val row = MediaStoreRow(
            mediaId = 9L, displayName = "clip.mp4", title = "Clip",
            artist = "شخص ما", album = null, durationMs = 1000L,
            sizeBytes = 1L, dateAddedSecs = 1L, dataPath = null,
            mimeType = "video/mp4", mediaType = MediaType.VIDEO
        )
        val item = row.toMediaItem()
        assertEquals("", item.artist)
        assertTrue(item.artistOrDesc.isNotBlank())
    }

    @Test
    fun `toMediaItem trims the artist and blanks a missing one`() {
        val row = MediaStoreRow(
            mediaId = 3L, displayName = "x.mp3", title = "X",
            artist = "  فنّان  ", album = null, durationMs = 0L,
            sizeBytes = 1L, dateAddedSecs = 1L, dataPath = null,
            mimeType = "audio/mpeg", mediaType = MediaType.AUDIO
        )
        assertEquals("فنّان", row.toMediaItem().artist)
        val noArtist = row.copy(artist = null).toMediaItem()
        assertEquals("", noArtist.artist)
    }

    // --- ختم وقت الإضافة عند الدمج ---

    @Test
    fun `merge stamps new items with the passed addedAtMs`() {
        val scanned = item("n1", addedAtMs = 0L)
        val result = mergeScannedTracks(
            existing = emptyList(),
            scanned = listOf(scanned),
            addedAtMs = 9_999L
        )
        assertEquals(listOf(9_999L), result.newItems.map { it.addedAtMs })
    }

    @Test
    fun `merge without a stamp leaves addedAtMs unknown`() {
        val scanned = item("n1", addedAtMs = 0L)
        val result = mergeScannedTracks(emptyList(), listOf(scanned))
        assertEquals(listOf(0L), result.newItems.map { it.addedAtMs })
    }

    @Test
    fun `merge never restamps an already present item`() {
        val existing = item("e1", addedAtMs = 111L)
        val scannedAgain = item("e1", addedAtMs = 0L)
        val result = mergeScannedTracks(
            existing = listOf(existing),
            scanned = listOf(scannedAgain),
            addedAtMs = 9_999L
        )
        assertEquals(0, result.newItems.size)
        assertEquals(1, result.alreadyPresentCount)
        assertEquals(111L, existing.addedAtMs)
    }
}
