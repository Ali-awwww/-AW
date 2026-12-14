package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * الجولة المستمرة 4: الباقي الموثق من الجولة 3 — حلقات
 * الأزواج التربيعية بعدد الأشخاص (مطابقة تقريبية مرتين
 * وأزواج بصمات الغلاف) في تجميع مجلد الشخص. قياس بسقف
 * يصيد التربيعي لا فروق أجهزة، مع صحة النتيجة.
 */
class ContinuousRound4Test {

    private fun item(
        id: String,
        title: String,
        artist: String = "",
        album: String = ""
    ) = MediaItemData(
        id = id, title = title, artistOrDesc = artist,
        mediaUri = "content://media/external/audio/media/$id",
        artworkUri = "", durationMs = 1_800_000L,
        mediaType = MediaType.AUDIO, artist = artist, album = album
    )

    @Test
    fun `person grouping stays fast with thousands of distinct persons`() {
        // 4000 شخص مسمّى مختلف تماماً: المطابقة التقريبية
        // (دمجاً واقتراحاً) كانت تمسح كل الأزواج مرتين
        // (~16 مليون زوج) رغم أن التقريبي لا يكون إلا
        // باسمين بنفس عدد الكلمات وكلمة واحدة مختلفة.
        val items = (1..4000).map { i ->
            item("p$i", "محاضرة $i", artist = "اسم$i لقب$i")
        }
        val start = System.nanoTime()
        val result = groupPersonFolders(items)
        val elapsedMs = (System.nanoTime() - start) / 1_000_000
        println("groupPersonFolders 4000 persons: ${elapsedMs}ms")
        assertEquals(4000, result.groups.sumOf { it.tracks.size })
        assertEquals(4000, result.groups.size)
        assertTrue(
            "grouping 4000 persons took ${elapsedMs}ms",
            elapsedMs < 2000
        )
    }

    @Test
    fun `person grouping stays fast with thousands of cover hashes`() {
        // 2500 شخص لكل منهم بصمة غلاف مختلفة: أزواج
        // الصورة كانت تمسح كل الأزواج (~3 ملايين) رغم أن
        // مسافة ≤6 من 64 بتاً تعني كتلة متطابقة حتماً عند
        // تقسيم البصمة سبع كتل.
        val random = Random(42)
        val items = (1..2500).map { i ->
            item("c$i", "محاضرة $i", artist = "اسم$i لقب$i")
        }
        val hashes = items.associate { track ->
            var hash = random.nextLong()
            while (isGenericCoverHash(hash)) hash = random.nextLong()
            personTrackKey(track) to hash
        }
        val start = System.nanoTime()
        val result = groupPersonFolders(items, coverHashes = hashes)
        val elapsedMs = (System.nanoTime() - start) / 1_000_000
        println("groupPersonFolders 2500 covers: ${elapsedMs}ms")
        assertEquals(2500, result.groups.sumOf { it.tracks.size })
        assertTrue(
            "grouping 2500 covers took ${elapsedMs}ms",
            elapsedMs < 2000
        )
    }

    @Test
    fun `fuzzy merge and suggestion semantics survive candidate indexing`() {
        // زوج تقريبي وحيد يندمج، وتقريبي متعدد المرشحين
        // لا يندمج ولا يُقترح (الجولة 29: سؤال غامض
        // بتعريفه خلاف قاعدة علي — لا اقتراح إلا بثقة
        // عالية) — الدلالة بعد الفهرسة.
        val items = listOf(
            item("1", "درس", artist = "مشاري العفاسي"),
            item("2", "درس", artist = "مشاري العفاسى"),
            item("3", "درس", artist = "عبدالرحمن السديس"),
            item("4", "درس", artist = "عبدالرحمن السديسي"),
            item("5", "درس", artist = "عبدالرحمن السديسا")
        )
        val result = groupPersonFolders(items)
        assertEquals(5, result.groups.sumOf { it.tracks.size })
        // العفاسي/العفاسى زوج وحيد → مجموعة واحدة بمقطعين.
        assertTrue(result.groups.any { it.tracks.size == 2 })
        // ثلاثي السديس متعدد المرشحين → منفصل صامت:
        // لا دمج كامل ولا سؤال تخمين.
        assertEquals(4, result.groups.size)
        assertTrue(result.suggestions.isEmpty())
    }

    @Test
    fun `add from library search filters title and person`() {
        val items = listOf(
            item("1", "محاضرة الصبر", artist = "سمير مصطفى"),
            item("2", "درس التفسير", artist = "شخص آخر"),
            item("3", "شرح التوحيد", artist = "سمير مصطفى")
        )
        assertEquals(
            3,
            com.example.ui.screens.filterAddFromLibraryItems(items, "  ").size
        )
        assertEquals(
            listOf("1"),
            com.example.ui.screens.filterAddFromLibraryItems(items, "الصبر")
                .map { it.id }
        )
        assertEquals(
            listOf("1", "3"),
            com.example.ui.screens.filterAddFromLibraryItems(items, "سمير")
                .map { it.id }
        )
        assertTrue(
            com.example.ui.screens.filterAddFromLibraryItems(items, "غير موجود")
                .isEmpty()
        )
    }

    @Test
    fun `download card status isolates latin sizes in arabic line`() {
        val downloading = DownloadItem(
            id = "d1", url = "https://example.com/v.mp4",
            fileName = "درس.mp4", progress = 0.42f,
            bytesDownloaded = 18_000_000L, totalBytes = 43_000_000L,
            speedBytesPerSec = 1_200_000L,
            status = DownloadStatus.DOWNLOADING,
            mediaType = MediaType.VIDEO
        )
        val text = com.example.ui.screens.downloadCardStatusText(
            downloading, isWaitingForNetwork = false
        )
        // الكتل اللاتينية معزولة، والنص بلا عزل كما كان.
        assertTrue(text.contains('\u2066'))
        assertEquals(
            "جاري التحميل • 17.17 MB / 41.01 MB • 1.14 MB/ث",
            text.replace("\u2066", "").replace("\u2069", "")
        )
        val completed = downloading.copy(
            status = DownloadStatus.COMPLETED,
            bytesDownloaded = 24_000_000L
        )
        assertEquals(
            "تم الحفظ (22.89 MB)",
            com.example.ui.screens.downloadCardStatusText(completed, false)
                .replace("\u2066", "").replace("\u2069", "")
        )
    }

    @Test
    fun `download file name isolates trailing number and extension`() {
        assertEquals(
            "محاضرة — الجزء \u20661.mp3\u2069",
            com.example.ui.screens.displayDownloadFileName(
                "محاضرة — الجزء 1.mp3"
            )
        )
        assertEquals(
            "محاضرة\u2066.mp3\u2069",
            com.example.ui.screens.displayDownloadFileName("محاضرة.mp3")
        )
        assertEquals(
            "بلا امتداد",
            com.example.ui.screens.displayDownloadFileName("بلا امتداد")
        )
    }

    @Test
    fun `album grouping alone measured for main thread decision`() {
        val items = (1..10_000).map { i ->
            item(
                "a$i", "مقطع رقم ${10_000 - i}",
                artist = "فنان ${i % 200}", album = "ألبوم ${i % 500}"
            )
        }
        val start = System.nanoTime()
        val albums = groupAlbums(items)
        val elapsedMs = (System.nanoTime() - start) / 1_000_000
        println("groupAlbums 10000 tracks alone: ${elapsedMs}ms")
        assertEquals(500, albums.size)
        assertTrue("groupAlbums took ${elapsedMs}ms", elapsedMs < 3000)
    }
}
