package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 22 (حزمة D) — تصفح مجلد هرمي داخل الاستماع:
 * شجرة حقيقية من RELATIVE_PATH/مسار الملف، عدّادات
 * شاملة ومستوى، طابور تشغيل/خلط بنطاق صريح، و«بلا
 * مسار معروف» صادقة لمن لا مسار لهم.
 */
class ContinuousRound22dTest {

    private fun item(
        id: String,
        title: String = "t$id",
        folderPath: String = "",
        mediaUri: String = "content://media/external/audio/media/$id",
        durationMs: Long = 60_000L,
        mediaType: MediaType = MediaType.AUDIO
    ) = MediaItemData(
        id = id, title = title, artistOrDesc = "",
        mediaUri = mediaUri, artworkUri = "",
        durationMs = durationMs, mediaType = mediaType,
        folderPath = folderPath
    )

    // --- أجزاء المسار ---

    @Test
    fun `relative path segments from folderPath`() {
        assertEquals(
            listOf("Download", "الشيخ سمير مصطفى", "شرح التوحيد"),
            folderSegmentsForItem(
                item("1", folderPath = "Download/الشيخ سمير مصطفى/شرح التوحيد/")
            )
        )
    }

    @Test
    fun `folderPath wins over media uri path`() {
        assertEquals(
            listOf("Music", "أ"),
            folderSegmentsForItem(
                item(
                    "1", folderPath = "Music/أ/",
                    mediaUri = "file:///storage/emulated/0/Download/x.mp3"
                )
            )
        )
    }

    @Test
    fun `saf document uri aligns with relative path tree`() {
        val saf = "content://com.android.externalstorage.documents/tree/" +
            "primary%3AMusic/document/primary%3AMusic%2F%D8%A7%D9%84%D8%B4%D9%8A%D8%AE%2Fa.mp3"
        assertEquals(
            listOf("Music", "الشيخ"),
            folderSegmentsForItem(item("1", mediaUri = saf))
        )
    }

    @Test
    fun `file uri percent decoded and storage root stripped`() {
        assertEquals(
            listOf("Download", "Media Player"),
            folderSegmentsForItem(
                item(
                    "1",
                    mediaUri = "file:///storage/emulated/0/Download/Media%20Player/a+b.mp3"
                )
            )
        )
    }

    @Test
    fun `sd card volume stays explicit first segment`() {
        assertEquals(
            listOf("1234-5678", "Music"),
            folderSegmentsForItem(
                item("1", mediaUri = "file:///storage/1234-5678/Music/a.mp3")
            )
        )
    }

    @Test
    fun `content uri without folderPath is unknown not invented`() {
        assertNull(folderSegmentsForItem(item("1")))
        assertNull(
            folderSegmentsForItem(
                item("2", mediaUri = "https://example.com/a.mp3")
            )
        )
    }

    @Test
    fun `root file is known empty path`() {
        assertEquals(
            emptyList<String>(),
            folderSegmentsForItem(item("1", folderPath = "/"))
        )
        assertEquals(
            emptyList<String>(),
            folderSegmentsForItem(
                item("2", mediaUri = "file:///storage/emulated/0/a.mp3")
            )
        )
    }

    // --- بناء الشجرة والعدّ ---

    private fun sampleTree() = buildFolderTree(
        listOf(
            item("1", "ب", folderPath = "Music/الشيخ/", durationMs = 100),
            item("2", "أ", folderPath = "Music/الشيخ/", durationMs = 200),
            item(
                "3", "ج", folderPath = "Music/الشيخ/سلسلة/",
                durationMs = 300
            ),
            item("4", "د", folderPath = "Music/", durationMs = 400),
            item("5", "هـ", folderPath = "Download/MediaPlayer/", durationMs = 500),
            item("6", "و"), // بلا مسار
            item("7", "ز", folderPath = "/", durationMs = 700)
        )
    )

    @Test
    fun `tree counts include descendants and unknown stays out`() {
        val tree = sampleTree()
        assertEquals(6, tree.knownCount)
        assertEquals(listOf("6"), tree.unknownItems.map { it.id })
        assertEquals(6, tree.root.totalCount)
        assertEquals(listOf("7"), tree.root.directItems.map { it.id })

        val music = folderNodeAt(tree.root, listOf("Music"))!!
        assertEquals(4, music.totalCount)
        assertEquals(1, music.directCount)
        assertEquals(1000L, music.totalDurationMs)
        assertEquals(400L, music.directDurationMs)

        val sheikh = folderNodeAt(tree.root, listOf("Music", "الشيخ"))!!
        assertEquals(3, sheikh.totalCount)
        assertEquals(2, sheikh.directCount)
        // مقاطع المستوى بترتيب العنوان المعروض.
        assertEquals(listOf("2", "1"), sheikh.directItems.map { it.id })
        assertEquals(
            listOf("سلسلة"), sheikh.children.map { it.name }
        )
        assertEquals(
            listOf("Music", "الشيخ", "سلسلة"),
            sheikh.children.single().path
        )
    }

    @Test
    fun `case variants stay separate folders`() {
        val tree = buildFolderTree(
            listOf(
                item("1", folderPath = "Music/"),
                item("2", folderPath = "music/")
            )
        )
        assertEquals(2, tree.root.children.size)
        assertEquals(
            setOf("Music", "music"),
            tree.root.children.map { it.name }.toSet()
        )
    }

    @Test
    fun `empty library and all unknown are honest`() {
        val empty = buildFolderTree(emptyList())
        assertEquals(0, empty.knownCount)
        assertTrue(empty.root.children.isEmpty())
        assertTrue(empty.unknownItems.isEmpty())

        val unknownOnly = buildFolderTree(listOf(item("1"), item("2")))
        assertEquals(0, unknownOnly.knownCount)
        assertEquals(2, unknownOnly.unknownItems.size)
    }

    @Test
    fun `node at missing path is null and nearest ancestor survives`() {
        val tree = sampleTree()
        assertNull(folderNodeAt(tree.root, listOf("Music", "غير موجود")))
        assertEquals(
            listOf("Music"),
            nearestExistingFolderPath(
                tree.root, listOf("Music", "غير موجود", "أعمق")
            )
        )
        assertEquals(
            emptyList<String>(),
            nearestExistingFolderPath(tree.root, listOf("اختفى"))
        )
    }

    // --- طابور التشغيل بالنطاق ---

    @Test
    fun `play queue scope level only vs including subfolders`() {
        val tree = sampleTree()
        val sheikh = folderNodeAt(tree.root, listOf("Music", "الشيخ"))!!
        assertEquals(
            listOf("2", "1"),
            folderPlayQueue(sheikh, includeSubfolders = false)
                .map { it.id }
        )
        // المستوى أولاً بترتيبه المعروض ثم الفروع عمقاً أولاً.
        assertEquals(
            listOf("2", "1", "3"),
            folderPlayQueue(sheikh, includeSubfolders = true)
                .map { it.id }
        )
        assertEquals(2, folderQueueCount(sheikh, false))
        assertEquals(3, folderQueueCount(sheikh, true))
        // العدد الموعود في الزر = حجم الطابور الفعلي.
        assertEquals(
            folderPlayQueue(sheikh, true).size,
            folderQueueCount(sheikh, true)
        )
    }

    @Test
    fun `folder with only subfolders has empty level queue`() {
        val tree = buildFolderTree(
            listOf(item("1", folderPath = "أ/ب/"))
        )
        val a = folderNodeAt(tree.root, listOf("أ"))!!
        assertEquals(0, a.directCount)
        assertEquals(1, a.totalCount)
        assertTrue(folderPlayQueue(a, false).isEmpty())
        assertEquals(
            listOf("1"),
            folderPlayQueue(a, true).map { it.id }
        )
    }

    @Test
    fun `duplicates keep both occurrences in queue`() {
        val tree = buildFolderTree(
            listOf(
                item("1", "نفس العنوان", folderPath = "Music/"),
                item("1", "نفس العنوان", folderPath = "Music/فرع/")
            )
        )
        val music = folderNodeAt(tree.root, listOf("Music"))!!
        assertEquals(2, music.totalCount)
        assertEquals(2, folderPlayQueue(music, true).size)
    }

    // --- أداء مكتبة كبيرة ---

    @Test
    fun `large library builds indexed with exact counts`() {
        val items = (0 until 20_000).map { i ->
            item(
                id = "$i",
                title = "مقطع $i",
                folderPath = "Music/شيخ ${i % 50}/سلسلة ${i % 7}/"
            )
        }
        val tree = buildFolderTree(items)
        assertEquals(20_000, tree.knownCount)
        assertEquals(0, tree.unknownItems.size)
        val music = folderNodeAt(tree.root, listOf("Music"))!!
        assertEquals(50, music.children.size)
        assertEquals(
            20_000,
            music.children.sumOf { it.totalCount }
        )
        assertEquals(
            20_000,
            folderPlayQueue(music, true).size
        )
    }
}
