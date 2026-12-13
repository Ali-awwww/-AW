package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.Collator
import java.util.Locale

/**
 * الجولة 20 (حزمة D) — مكتبة وبحث ومسح وأداء:
 * فهرس بحث مكافئ حرفياً، فرز بمفاتيح تجميع مكافئ،
 * منح بصري جزئي لا يحذف، نص نتيجة صادق، تحرير وسوم
 * (الجولة 21: الممسوح أيضاً بوسوم يدوية).
 */
class ContinuousRound20dTest {

    private fun item(
        id: String,
        title: String,
        artist: String = "",
        album: String = "",
        type: MediaType = MediaType.AUDIO,
        channel: String = "",
        folder: String = ""
    ) = MediaItemData(
        id = id,
        title = title,
        artistOrDesc = formatArtistAlbumDesc(
            artist, album, type == MediaType.VIDEO
        ),
        mediaUri = "content://media/external/audio/media/$id",
        artworkUri = "",
        durationMs = 60_000L,
        mediaType = type,
        category = "مكتبة الجهاز",
        artist = artist,
        album = album,
        sourceChannel = channel,
        folderPath = folder
    )

    @Test
    fun `search index matches per item search exactly`() {
        val items = listOf(
            item("1", "محاضرة الإيمان", "سمير مصطفى", "العقيدة"),
            item("2", "درس التفسير", "شخص آخر", "التفسير"),
            item(
                "3", "شرح التوحيد", "سمير مصطفى", "العقيدة",
                channel = "قناة الشيخ", folder = "Download/دروس/"
            ),
            item("4", "Lecture on Faith", "Someone", "Series")
        )
        val index = LibrarySearchIndex(items)
        for (query in listOf(
            "", "  ", "الايمان", "سمير العقيدة", "قناة",
            "دروس", "faith", "غير موجود", "التفسير سمير"
        )) {
            val tokens = librarySearchTokens(query)
            assertEquals(
                "query=$query",
                items.filter { matchesLibrarySearch(it, tokens) }
                    .map { it.id },
                index.filter(tokens).map { it.id }
            )
            assertEquals(
                index.filter(tokens).map { it.id },
                index.filter(query).map { it.id }
            )
        }
    }

    @Test
    fun `add from library search uses arabic normalization`() {
        val items = listOf(
            item("1", "محاضرة الإيمان", "سمير مصطفى", "العقيدة"),
            item("2", "درس التفسير", "شخص آخر", "التفسير")
        )
        // همزة مختلفة + ألبوم: كان الاحتواء الخام يفشلهما.
        assertEquals(
            listOf("1"),
            com.example.ui.screens
                .filterAddFromLibraryItems(items, "الايمان")
                .map { it.id }
        )
        assertEquals(
            listOf("1"),
            com.example.ui.screens
                .filterAddFromLibraryItems(items, "العقيده")
                .map { it.id }
        )
    }

    @Test
    fun `title sort with collation keys equals collator sort`() {
        val titles = listOf(
            "إيمان", "احمد", "Banana", "apple", "آية",
            "محاضرة", "محاضرة", "درس", "ألبوم", "البوم"
        )
        val items = titles.mapIndexed { i, t -> item("$i", t) }
        val collator = Collator.getInstance(
            Locale.forLanguageTag("ar")
        )
        for (ascending in listOf(true, false)) {
            val expected = items.sortedWith { a, b ->
                val c = collator.compare(a.title, b.title)
                if (ascending) c else -c
            }.map { it.id }
            assertEquals(
                expected,
                sortLibraryItems(
                    items, LibrarySort.TITLE, ascending
                ).map { it.id }
            )
        }
        // فرز فنان/ألبوم/مجلد: الفارغ أخيراً في الاتجاهين.
        val mixed = listOf(
            item("a", "١", artist = "زيد", album = "ب"),
            item("b", "٢", artist = "", album = ""),
            item("c", "٣", artist = "أحمد", album = "أ")
        )
        for (sort in listOf(
            LibrarySort.ARTIST, LibrarySort.ALBUM
        )) {
            for (ascending in listOf(true, false)) {
                assertEquals(
                    "b",
                    sortLibraryItems(mixed, sort, ascending)
                        .last().id
                )
            }
        }
    }

    @Test
    fun `partial visual grant scans video without authority`() {
        val partial = resolveMediaStoreAccess(
            sdkInt = 34,
            audioGranted = true,
            videoGranted = false,
            visualSelectedGranted = true
        )
        assertTrue(partial.audio)
        assertTrue(partial.video)
        assertTrue(partial.videoPartial)

        val full = resolveMediaStoreAccess(
            sdkInt = 34,
            audioGranted = false,
            videoGranted = true,
            visualSelectedGranted = true
        )
        assertTrue(full.video)
        assertFalse(full.videoPartial)

        // قبل 34 لا منح جزئي بصري أصلاً.
        val old = resolveMediaStoreAccess(
            sdkInt = 33,
            audioGranted = true,
            videoGranted = false,
            visualSelectedGranted = true
        )
        assertFalse(old.video)
        assertFalse(old.videoPartial)

        val legacy = resolveMediaStoreAccess(
            sdkInt = 32,
            audioGranted = false,
            videoGranted = false,
            visualSelectedGranted = false,
            legacyGranted = true
        )
        assertTrue(legacy.audio && legacy.video)
    }

    @Test
    fun `permissions for sdk include visual selected on 34`() {
        assertTrue(
            mediaStorePermissionsForSdk(34).contains(
                "android.permission.READ_MEDIA_VISUAL_USER_SELECTED"
            )
        )
        assertFalse(
            mediaStorePermissionsForSdk(33).contains(
                "android.permission.READ_MEDIA_VISUAL_USER_SELECTED"
            )
        )
        assertEquals(
            listOf("android.permission.READ_EXTERNAL_STORAGE"),
            mediaStorePermissionsForSdk(32).toList()
        )
    }

    @Test
    fun `scan result text never claims whole device on partial`() {
        val partial = MediaStoreScanState.Done(
            addedAudios = 0, addedVideos = 0, scannedTotal = 5,
            alreadyPresent = 5, videoPartial = true
        )
        val text = mediaStoreScanResultText(partial)
        assertFalse(text.contains("كل ما في الجهاز"))
        assertTrue(text.contains("منح جزئي"))

        val unscanned = MediaStoreScanState.Done(
            addedAudios = 0, addedVideos = 0, scannedTotal = 5,
            alreadyPresent = 5, videoScanned = false
        )
        assertFalse(
            mediaStoreScanResultText(unscanned)
                .contains("كل ما في الجهاز")
        )

        val full = MediaStoreScanState.Done(
            addedAudios = 0, addedVideos = 0, scannedTotal = 5,
            alreadyPresent = 5
        )
        assertTrue(
            mediaStoreScanResultText(full)
                .contains("كل ما في الجهاز")
        )
    }

    @Test
    fun `tag edit applies to downloads and rebuilds desc`() {
        val downloaded = item(
            "dl_1", "عنوان خام", "قديم", "سلسلة قديمة"
        ).copy(isFavorite = true, addedAtMs = 42L)
        val edited = editedLibraryItem(
            downloaded,
            LibraryTagEdit(
                title = "  محاضرة الصبر  ",
                artist = "سمير مصطفى",
                album = "العقيدة"
            )
        )!!
        assertEquals("محاضرة الصبر", edited.title)
        assertEquals("سمير مصطفى", edited.artist)
        assertEquals("العقيدة", edited.album)
        assertEquals("سمير مصطفى — العقيدة", edited.artistOrDesc)
        assertTrue(edited.isFavorite)
        assertEquals(42L, edited.addedAtMs)
        assertEquals(downloaded.mediaUri, edited.mediaUri)
    }

    @Test
    fun `tag edit refuses blank title and allows scan owned`() {
        // الجولة 21 (حزمة D): الممسوح صار يُحرَّر بوسوم
        // يدوية تصمد بعد المسح — التفاصيل في
        // ContinuousRound21dTest.
        val scanned = item(
            "mediastore_audio_7", "ممسوح", "فنان", "ألبوم"
        )
        assertTrue(canEditLibraryTags(scanned))
        assertEquals(
            "جديد",
            editedLibraryItem(
                scanned, LibraryTagEdit(title = "جديد")
            )?.title
        )
        val downloaded = item("dl_2", "عنوان")
        assertTrue(canEditLibraryTags(downloaded))
        assertNull(
            editedLibraryItem(
                downloaded, LibraryTagEdit(title = "   ")
            )
        )
    }

    @Test
    fun `video tag edit edits title and description only`() {
        val video = item(
            "dl_3", "فيديو خام", type = MediaType.VIDEO
        ).copy(artistOrDesc = "وصف قديم", sourceChannel = "قناة")
        val edited = editedLibraryItem(
            video,
            LibraryTagEdit(
                title = "عنوان جديد",
                artist = "يُتجاهَل",
                album = "يُتجاهَل",
                description = "وصف جديد"
            )
        )!!
        assertEquals("عنوان جديد", edited.title)
        assertEquals("وصف جديد", edited.artistOrDesc)
        assertEquals("", edited.artist)
        assertEquals("", edited.album)
        assertEquals("قناة", edited.sourceChannel)
    }
}
