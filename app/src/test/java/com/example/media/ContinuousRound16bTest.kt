package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 16 (حزمة B) — فرز باتجاهين وبألبوم/مجلد
 * (تدقيق 49)، وإعلان حدّ مسح MediaStore (تدقيق 15).
 *
 * - الاتجاه الطبيعي لكل خيار هو سلوكه قبل الجولة حرفياً.
 * - القلب يعكس المعروف فقط: الفارغ/المجهول أخيراً في
 *   الاتجاهين، والمتساوون بترتيب الإدخال.
 * - الألبوم: داخل الألبوم برقم القرص والمقطع لا يُقلَب
 *   بقلب ترتيب الألبومات؛ المجلد: داخل المجلد بالعنوان.
 * - نص نتيجة المسح: الاقتطاع يُعلَن بالنوع والعدد،
 *   و«كل ما في الجهاز موجود» لا تُقال عند الاقتطاع.
 */
class ContinuousRound16bTest {

    private fun item(
        id: String,
        title: String = "t$id",
        artist: String = "",
        album: String = "",
        folderPath: String = "",
        durationMs: Long = 0L,
        addedAtMs: Long = 0L,
        trackNumber: Int = 0,
        discNumber: Int = 0
    ) = MediaItemData(
        id = id, title = title, artistOrDesc = artist,
        mediaUri = "file:///x/$id", artworkUri = "",
        durationMs = durationMs, mediaType = MediaType.AUDIO,
        artist = artist, album = album, folderPath = folderPath,
        addedAtMs = addedAtMs, trackNumber = trackNumber,
        discNumber = discNumber
    )

    private fun ids(items: List<MediaItemData>) = items.map { it.id }

    // --- الاتجاه الطبيعي = السلوك القديم ---

    @Test
    fun `natural direction matches pre-round behavior`() {
        assertTrue(librarySortNaturalAscending(LibrarySort.DEFAULT))
        assertTrue(librarySortNaturalAscending(LibrarySort.TITLE))
        assertTrue(librarySortNaturalAscending(LibrarySort.ARTIST))
        assertTrue(librarySortNaturalAscending(LibrarySort.ALBUM))
        assertTrue(librarySortNaturalAscending(LibrarySort.FOLDER))
        assertFalse(librarySortNaturalAscending(LibrarySort.DURATION))
        assertFalse(librarySortNaturalAscending(LibrarySort.NEWEST))
        val items = listOf(
            item("1", durationMs = 100, addedAtMs = 100),
            item("2", durationMs = 300, addedAtMs = 300),
            item("3", durationMs = 200, addedAtMs = 200)
        )
        // بلا اتجاه صريح: المدة والأحدث تنازلياً كما كانا.
        assertEquals(
            listOf("2", "3", "1"),
            ids(sortLibraryItems(items, LibrarySort.DURATION))
        )
        assertEquals(
            listOf("2", "3", "1"),
            ids(sortLibraryItems(items, LibrarySort.NEWEST))
        )
    }

    @Test
    fun `title sort both directions`() {
        val items = listOf(
            item("1", title = "باب"),
            item("2", title = "أحمد"),
            item("3", title = "ماجد")
        )
        assertEquals(
            listOf("2", "1", "3"),
            ids(sortLibraryItems(items, LibrarySort.TITLE, true))
        )
        assertEquals(
            listOf("3", "1", "2"),
            ids(sortLibraryItems(items, LibrarySort.TITLE, false))
        )
    }

    @Test
    fun `duration ascending keeps unknown last`() {
        val items = listOf(
            item("1", durationMs = 0),
            item("2", durationMs = 300),
            item("3", durationMs = 100),
            item("4", durationMs = 0)
        )
        assertEquals(
            listOf("3", "2", "1", "4"),
            ids(sortLibraryItems(items, LibrarySort.DURATION, true))
        )
        assertEquals(
            listOf("2", "3", "1", "4"),
            ids(sortLibraryItems(items, LibrarySort.DURATION, false))
        )
    }

    @Test
    fun `newest ascending is oldest first unknown last`() {
        val items = listOf(
            item("1", addedAtMs = 0),
            item("2", addedAtMs = 300),
            item("3", addedAtMs = 100)
        )
        assertEquals(
            listOf("3", "2", "1"),
            ids(sortLibraryItems(items, LibrarySort.NEWEST, true))
        )
        assertEquals(
            listOf("2", "3", "1"),
            ids(sortLibraryItems(items, LibrarySort.NEWEST, false))
        )
    }

    @Test
    fun `artist descending keeps blank last and stable`() {
        val items = listOf(
            item("1", artist = ""),
            item("2", artist = "أحمد"),
            item("3", artist = "ماجد"),
            item("4", artist = "ماجد"),
            item("5", artist = "")
        )
        assertEquals(
            listOf("3", "4", "2", "1", "5"),
            ids(sortLibraryItems(items, LibrarySort.ARTIST, false))
        )
    }

    @Test
    fun `default descending reverses insertion`() {
        val items = listOf(item("1"), item("2"), item("3"))
        assertEquals(
            listOf("1", "2", "3"),
            ids(sortLibraryItems(items, LibrarySort.DEFAULT, true))
        )
        assertEquals(
            listOf("3", "2", "1"),
            ids(sortLibraryItems(items, LibrarySort.DEFAULT, false))
        )
    }

    // --- الألبوم ---

    @Test
    fun `album sort orders albums and tracks by number`() {
        val items = listOf(
            item("1", title = "الثاني", album = "شرح التوحيد", trackNumber = 2),
            item("2", title = "الأول", album = "شرح التوحيد", trackNumber = 1),
            item("3", title = "مقدمة", album = "الأصول"),
            item("4", title = "بلا وسم"),
            item("5", title = "خاتمة", album = "شرح التوحيد")
        )
        // الأصول قبل شرح التوحيد، وداخله برقم المقطع
        // والمجهول الرقم أخيراً، وبلا ألبوم أخيراً كلياً.
        assertEquals(
            listOf("3", "2", "1", "5", "4"),
            ids(sortLibraryItems(items, LibrarySort.ALBUM, true))
        )
    }

    @Test
    fun `album descending flips albums not track order`() {
        val items = listOf(
            item("1", title = "الثاني", album = "شرح التوحيد", trackNumber = 2),
            item("2", title = "الأول", album = "شرح التوحيد", trackNumber = 1),
            item("3", title = "مقدمة", album = "الأصول"),
            item("4", title = "بلا وسم")
        )
        // شرح التوحيد أولاً تنازلياً، ومقاطعه 1 ثم 2 كما
        // هي، وبلا ألبوم أخيراً رغم القلب.
        assertEquals(
            listOf("2", "1", "3", "4"),
            ids(sortLibraryItems(items, LibrarySort.ALBUM, false))
        )
    }

    @Test
    fun `album sort respects disc before track`() {
        val items = listOf(
            item(
                "1", album = "ألبوم", trackNumber = 1, discNumber = 2
            ),
            item(
                "2", album = "ألبوم", trackNumber = 9, discNumber = 1
            ),
            item("3", album = "ألبوم", trackNumber = 1)
        )
        // قرص 0 يُعامل 1: مقطعا القرص الأول (1 ثم 9) قبل
        // مقطع القرص الثاني.
        assertEquals(
            listOf("3", "2", "1"),
            ids(sortLibraryItems(items, LibrarySort.ALBUM, true))
        )
    }

    // --- المجلد ---

    @Test
    fun `folder sort orders folders then title inside`() {
        val items = listOf(
            item("1", title = "باب", folderPath = "Download/سمير/"),
            item("2", title = "أحمد", folderPath = "Download/سمير"),
            item("3", title = "درس", folderPath = "Music/دروس/"),
            item("4", title = "رابط بلا مجلد")
        )
        assertEquals(
            listOf("2", "1", "3", "4"),
            ids(sortLibraryItems(items, LibrarySort.FOLDER, true))
        )
        // تنازلياً: المجلدات معكوسة، وداخل المجلد
        // بالعنوان كما هو، وبلا مجلد أخيراً.
        assertEquals(
            listOf("3", "2", "1", "4"),
            ids(sortLibraryItems(items, LibrarySort.FOLDER, false))
        )
    }

    @Test
    fun `folder sort normalizes slashes`() {
        val items = listOf(
            item("1", title = "ب", folderPath = "Download\\سمير\\"),
            item("2", title = "أ", folderPath = "/Download/سمير/")
        )
        // المجلد نفسه بعد التطبيع: بالعنوان داخله.
        assertEquals(
            listOf("2", "1"),
            ids(sortLibraryItems(items, LibrarySort.FOLDER, true))
        )
    }

    @Test
    fun `album and folder labels and fromName`() {
        assertEquals("الألبوم", librarySortLabel(LibrarySort.ALBUM))
        assertEquals("المجلد", librarySortLabel(LibrarySort.FOLDER))
        assertEquals(LibrarySort.ALBUM, LibrarySort.fromName("ALBUM"))
        assertEquals(LibrarySort.FOLDER, LibrarySort.fromName("FOLDER"))
        assertEquals("تصاعدي", librarySortDirectionLabel(true))
        assertEquals("تنازلي", librarySortDirectionLabel(false))
    }

    @Test
    fun `sort never mutates input`() {
        val items = listOf(
            item("1", album = "ب", folderPath = "b/"),
            item("2", album = "أ", folderPath = "a/")
        )
        val snapshot = items.toList()
        sortLibraryItems(items, LibrarySort.ALBUM, false)
        sortLibraryItems(items, LibrarySort.FOLDER, false)
        sortLibraryItems(items, LibrarySort.DEFAULT, false)
        assertEquals(snapshot, items)
    }

    // --- إعلان حدّ المسح ---

    private fun done(
        addedAudios: Int = 0,
        addedVideos: Int = 0,
        raw: Int = 100,
        removedMissing: Int = 0,
        truncated: Boolean = false,
        audioOmitted: Int = 0,
        videoOmitted: Int = 0
    ) = MediaStoreScanState.Done(
        addedAudios = addedAudios,
        addedVideos = addedVideos,
        scannedTotal = raw,
        alreadyPresent = raw,
        rawScannedTotal = raw,
        removedMissing = removedMissing,
        scanTruncated = truncated,
        audioOmittedByLimit = audioOmitted,
        videoOmittedByLimit = videoOmitted
    )

    @Test
    fun `scan text without truncation unchanged`() {
        assertEquals(
            "لا جديد — كل ما في الجهاز موجود في مكتبتك " +
                "(100 ملفاً ممسوحاً)",
            mediaStoreScanResultText(done())
        )
        assertEquals(
            "أُضيف 3 جديداً (2 صوت، 1 فيديو) " +
                "من أصل 100 ملفاً ممسوحاً",
            mediaStoreScanResultText(
                done(addedAudios = 2, addedVideos = 1)
            )
        )
    }

    @Test
    fun `scan truncation announced by kind and count`() {
        val text = mediaStoreScanResultText(
            done(
                raw = 12503, truncated = true, audioOmitted = 2500
            )
        )
        assertTrue(text, text.contains("2500 صوت"))
        assertTrue(text, text.contains("10,000"))
        assertTrue(text, text.contains("خارج جمع هذا المسح"))
        // ما وراء الحدّ لم يُفحص: لا ادّعاء أن كل شيء موجود.
        assertFalse(text, text.contains("كل ما في الجهاز موجود"))
    }

    @Test
    fun `scan truncation both kinds and with additions`() {
        val text = mediaStoreScanResultText(
            done(
                addedAudios = 5, raw = 21000, truncated = true,
                audioOmitted = 800, videoOmitted = 200,
                removedMissing = 2
            )
        )
        assertTrue(text, text.contains("أُضيف 5"))
        assertTrue(text, text.contains("800 صوت و200 فيديو"))
        assertTrue(text, text.contains("حُذف 2"))
    }

    @Test
    fun `scan truncation flag without counts still announced`() {
        val text = mediaStoreScanResultText(
            done(raw = 10001, truncated = true)
        )
        assertTrue(text, text.contains("تنبيه"))
        assertTrue(text, text.contains("10,000"))
        assertFalse(text, text.contains("كل ما في الجهاز موجود"))
    }
}
