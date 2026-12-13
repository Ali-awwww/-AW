package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * الجولة 24 (حزمة D) — المكتبة والأداء وحالات واتساب:
 * مسح مجلدات بلا تكرار/دوران، بحث بفهرس كلمات مكافئ
 * للمسح القديم، فرز/شجرة/ألبومات، استبعادات محضّرة،
 * وحفظ حالات واتساب (حجم نما، عدّاد مفاتيح، رسالة إذن).
 */
class ContinuousRound24dTest {

    private fun item(
        id: String,
        title: String = "عنوان $id",
        folderPath: String = "",
        mediaUri: String = "content://media/external/audio/media/$id",
        durationMs: Long = 0L,
        addedAtMs: Long = 0L,
        album: String = "",
        artist: String = "",
        trackNumber: Int = 0,
        discNumber: Int = 0
    ) = MediaItemData(
        id = id,
        title = title,
        artistOrDesc = artist,
        mediaUri = mediaUri,
        artworkUri = "",
        durationMs = durationMs,
        mediaType = MediaType.AUDIO,
        artist = artist,
        addedAtMs = addedAtMs,
        album = album,
        trackNumber = trackNumber,
        discNumber = discNumber,
        folderPath = folderPath
    )

    // ---- مسح المجلدات ----

    @Test
    fun `folder scan dedupes repeated dirs and files and survives cycles`() {
        val tree = mapOf(
            "root" to listOf(
                FolderDocEntry("a", "أ", "vnd.android.document/directory", true),
                FolderDocEntry("a", "أ", "vnd.android.document/directory", true),
                FolderDocEntry("f1", "واحد.mp3", "audio/mpeg", false)
            ),
            // ابن يشير إلى سلفه (دورة) وملف مكرر بمعرّفه.
            "a" to listOf(
                FolderDocEntry("root", "الجذر", "vnd.android.document/directory", true),
                FolderDocEntry("f1", "واحد.mp3", "audio/mpeg", false),
                FolderDocEntry("f2", "اثنان.mp3", "audio/mpeg", false)
            )
        )
        val found = collectFolderMediaDocs("root") { tree[it].orEmpty() }
        assertEquals(listOf("f1", "f2"), found.map { it.docId }.sorted())
    }

    @Test
    fun `folder scan reports progress and stops on cancellation`() {
        val children = (1..5).map {
            FolderDocEntry("f$it", "ملف$it.mp3", "audio/mpeg", false)
        }
        val progress = mutableListOf<Int>()
        var stop = false
        try {
            collectFolderMediaDocs(
                "root",
                onProgress = { found ->
                    progress.add(found)
                    if (found >= 2) stop = true
                },
                shouldStop = { stop }
            ) { children }
            fail("expected CancellationException")
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            // متوقع: الإلغاء يوقف المسح فوراً لا بعد اكتماله.
        }
        assertEquals(listOf(1, 2), progress)
    }

    @Test
    fun `stable id from key is deterministic and distinct`() {
        assertEquals(
            stableIdFromKey("tree", "content://x/1"),
            stableIdFromKey("tree", "content://x/1")
        )
        assertTrue(
            stableIdFromKey("tree", "content://x/1") !=
                stableIdFromKey("tree", "content://x/2")
        )
        assertTrue(stableIdFromKey("tree", "k").startsWith("tree_"))
    }

    @Test
    fun `natural title compare orders numbered series by value`() {
        val titles = listOf(
            "الدرس 10", "الدرس 2", "الدرس ١", "الدرس 20", "الدرس 3"
        )
        assertEquals(
            listOf("الدرس ١", "الدرس 2", "الدرس 3", "الدرس 10", "الدرس 20"),
            titles.sortedWith { a, b -> naturalTitleCompare(a, b) }
        )
        assertTrue(naturalTitleCompare("a2b", "a10b") < 0)
        assertEquals(0, naturalTitleCompare("نفس", "نفس"))
    }

    // ---- البحث ----

    @Test
    fun `word index search matches old full scan exactly`() {
        val items = listOf(
            item("1", "محاضرة الإيمان والتوحيد", artist = "سمير مصطفى"),
            item("2", "شرح كتاب التوحيد الجزء ١", artist = "صالح الفوزان"),
            item("3", "سورة الكهف تلاوة", folderPath = "Download/القرآن/"),
            item("4", "درس الصبر على البلاء", album = "سلسلة الرقائق"),
            item("5", "محاضرة في الأخلاق", artist = "سمير مصطفى")
        )
        val index = LibrarySearchIndex(items)
        val queries = listOf(
            "الايمان", "التوحيد", "سمير", "الجزء 1", "الكهف",
            "الرقائق", "محاضرة سمير", "غيرموجود", "في", "ال"
        )
        for (query in queries) {
            val tokens = librarySearchTokens(query)
            val expected = items.filter { matchesLibrarySearch(it, tokens) }
            assertEquals("query=$query", expected, index.filter(tokens))
        }
        // كلمة فيها مسافة: رجوع للمسح الكامل لا نتيجة فارغة كاذبة.
        assertEquals(
            listOf(items[0]),
            index.filter(listOf("محاضره الايمان"))
        )
    }

    // ---- الفرز والشجرة والألبومات ----

    @Test
    fun `newest sort puts negative addedAt last in both directions`() {
        val items = listOf(
            item("neg", addedAtMs = -5L),
            item("new", addedAtMs = 200L),
            item("old", addedAtMs = 100L),
            item("zero", addedAtMs = 0L)
        )
        val desc = sortLibraryItems(items, LibrarySort.NEWEST, ascending = false)
        assertEquals(listOf("new", "old"), desc.take(2).map { it.id })
        assertEquals(setOf("neg", "zero"), desc.drop(2).map { it.id }.toSet())
        val asc = sortLibraryItems(items, LibrarySort.NEWEST, ascending = true)
        assertEquals(listOf("old", "new"), asc.take(2).map { it.id })
        assertEquals(setOf("neg", "zero"), asc.drop(2).map { it.id }.toSet())
    }

    @Test
    fun `folder sort collapses repeated slashes`() {
        val items = listOf(
            item("b", title = "ب", folderPath = "Download//الشيخ/"),
            item("a", title = "أ", folderPath = "Download/الشيخ/")
        )
        val sorted = sortLibraryItems(items, LibrarySort.FOLDER)
        // مجلد واحد فالترتيب بالعنوان داخله.
        assertEquals(listOf("a", "b"), sorted.map { it.id })
    }

    @Test
    fun `folder tree strips absolute storage prefix and ignores dotdot`() {
        val scanned = item("1", folderPath = "Music/سمير/")
        val absolute = item(
            "2",
            folderPath = "/storage/emulated/0/Music/سمير/"
        )
        val dotdot = item("3", folderPath = "Music/../Music/سمير/")
        val tree = buildFolderTree(listOf(scanned, absolute, dotdot))
        val music = tree.root.children.single { it.name == "Music" }
        val samir = music.children.single { it.name == "سمير" }
        // المطلق يلتقي بالممسوح، و.. لا تصنع عقدة.
        assertEquals(2, samir.totalCount)
        assertTrue(tree.root.children.none { it.name == "storage" })
        assertTrue(music.children.none { it.name == ".." })
    }

    @Test
    fun `folder tree negative duration does not shrink totals`() {
        val tree = buildFolderTree(
            listOf(
                item("1", folderPath = "Music/", durationMs = 1000L),
                item("2", folderPath = "Music/", durationMs = -500L)
            )
        )
        assertEquals(1000L, tree.root.totalDurationMs)
        val music = tree.root.children.single()
        assertEquals(1000L, music.directDurationMs)
    }

    @Test
    fun `album tracks order unchanged disc track title`() {
        val items = listOf(
            item("b2", title = "ب", trackNumber = 2, discNumber = 1),
            item("a2", title = "أ", trackNumber = 2, discNumber = 1),
            item("t1", title = "ج", trackNumber = 1, discNumber = 1),
            item("unknown", title = "أ", trackNumber = 0, discNumber = 1),
            item("disc2", title = "أ", trackNumber = 1, discNumber = 2)
        )
        assertEquals(
            listOf("t1", "a2", "b2", "unknown", "disc2"),
            sortAlbumTracks(items).map { it.id }
        )
    }

    // ---- الاستبعادات المحضّرة ----

    @Test
    fun `prepared exclusions match old semantics and normalize entries`() {
        val exclusions = setOf(
            folderExclusionKey("Music/Ringtones/"),
            trackExclusionKey("content://media/external/audio/media/9"),
            // قيد مستعاد غير مطبَّع: كان لا يطابق أبداً.
            "folder:Download//خاص/"
        )
        val prepared = PreparedExclusions(exclusions)
        assertTrue(prepared.isExcluded("content://x/1", "Music/Ringtones"))
        assertTrue(prepared.isExcluded("content://x/1", "music/ringtones/sub"))
        assertFalse(prepared.isExcluded("content://x/1", "Music/Ringtones2"))
        assertTrue(
            prepared.isExcluded(
                "content://media/external/audio/media/9", "Music"
            )
        )
        assertTrue(prepared.isExcluded("content://x/2", "Download/خاص"))
        assertFalse(prepared.isExcluded("content://x/2", null))
        assertFalse(prepared.isExcluded("content://x/2", ""))
    }

    // ---- حالات واتساب ----

    @Test
    fun `whatsapp copy accepts grown file rejects truncated and empty`() {
        assertTrue(whatsAppCopySizeAcceptable(1200L, 1000L))
        assertTrue(whatsAppCopySizeAcceptable(1000L, 1000L))
        assertTrue(whatsAppCopySizeAcceptable(500L, -1L))
        assertFalse(whatsAppCopySizeAcceptable(999L, 1000L))
        assertFalse(whatsAppCopySizeAcceptable(0L, -1L))
        assertFalse(whatsAppCopySizeAcceptable(-1L, 1000L))
    }

    @Test
    fun `whatsapp saving keys refcount overlapping batches`() {
        val keys = WhatsAppSavingKeys()
        assertEquals(setOf("a", "b"), keys.acquire(setOf("a", "b")))
        assertEquals(setOf("a", "b"), keys.acquire(setOf("a")))
        // انتهاء الدفعة الأولى لا يمسح مفتاحاً تمسكه الثانية.
        assertEquals(setOf("a"), keys.release(setOf("a", "b")))
        assertEquals(emptySet<String>(), keys.release(setOf("a")))
        // تحرير زائد لا يكسر العدّاد.
        assertEquals(emptySet<String>(), keys.release(setOf("a")))
        assertEquals(setOf("a"), keys.acquire(setOf("a")))
    }

    @Test
    fun `whatsapp save notice names grant failure honestly`() {
        val notice = whatsAppStatusSaveNotice(
            saved = 0, savedToLibrary = 0, alreadySaved = 0,
            failedGone = 0, failedOther = 0, failedGrant = 2
        )
        assertTrue(notice.contains("إذن مجلد الحالات"))
        assertTrue(notice.contains("امنح المجلد من جديد"))
    }

    // ---- حفظ اليدوي عند تغيّر المعرّف ----

    @Test
    fun `preserve manual artwork and tags fall back to media uri`() {
        val oldItem = item(
            "tree_oldhash",
            mediaUri = "content://tree/doc/1"
        ).copy(
            artworkUri = "file:///manual/manual_tree_oldhash.jpg",
            manualTitle = "عنوان يدوي"
        )
        val newItem = item(
            stableIdFromKey("tree", "content://tree/doc/1"),
            title = "عنوان الملف",
            mediaUri = "content://tree/doc/1"
        )
        val withArt = preserveManualArtwork(listOf(oldItem), listOf(newItem))
        assertEquals(
            "file:///manual/manual_tree_oldhash.jpg",
            withArt.single().artworkUri
        )
        val withTags = preserveManualTags(listOf(oldItem), listOf(newItem))
        assertEquals("عنوان يدوي", withTags.single().title)
    }
}
