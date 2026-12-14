package com.example.media

import com.example.ui.components.queueInitialScrollIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 15 (حزمة C) — مكتبة/بحث/واجهة، بنود تدقيق
 * المكتبة P2/P3: 20 (عنقود ينسى أسماءه/قنواته)، 23
 * (طابور لا يتمرر للجاري)، 36 (بحث بلا توحيد عربي ولا
 * ألبوم/فنان/قناة/مجلد)، 38/39 (تشغيل الكل مع نقطة
 * توقف، قصّ مسافات الإنشاء)، 46 (بلا «بدون ألبوم»،
 * ألبوما فنانين بالاسم نفسه يندمجان).
 */
class ContinuousRound15cTest {

    private fun item(
        id: String,
        title: String = "مقطع $id",
        artist: String = "",
        album: String = "",
        trackNumber: Int = 0,
        discNumber: Int = 0,
        channel: String = "",
        folderPath: String = "",
        artistOrDesc: String = "",
        mediaType: MediaType = MediaType.AUDIO
    ) = MediaItemData(
        id = id,
        title = title,
        artistOrDesc = artistOrDesc,
        mediaUri = "content://media/external/audio/media/$id",
        artworkUri = "",
        mediaType = mediaType,
        artist = artist,
        album = album,
        trackNumber = trackNumber,
        discNumber = discNumber,
        sourceChannel = channel,
        folderPath = folderPath
    )

    // ---- 36: بحث بتوحيد عربي ----

    @Test
    fun `search normalization unifies hamza taa marbuta and alef maksura`() {
        assertEquals("الايمان", normalizeSearchText("الإيمان"))
        assertEquals("احمد", normalizeSearchText("أحمد"))
        assertEquals("محاضره", normalizeSearchText("محاضرة"))
        assertEquals("مصطفي", normalizeSearchText("مصطفى"))
        assertEquals("سوال", normalizeSearchText("سؤال"))
        assertEquals("قاري", normalizeSearchText("قارئ"))
    }

    @Test
    fun `search normalization strips diacritics tatweel and punctuation`() {
        assertEquals("الصبر", normalizeSearchText("الصَّبْر"))
        assertEquals("الصبر", normalizeSearchText("الصـــبر"))
        assertEquals(
            "download سمير مصطفي",
            normalizeSearchText("Download/سمير_مصطفى/")
        )
    }

    @Test
    fun `search finds title despite hamza and taa spelling differences`() {
        val track = item("1", title = "محاضرة في الإيمان")
        assertTrue(matchesLibrarySearch(track, "محاضره الايمان"))
        assertTrue(matchesLibrarySearch(track, "محاضرة الإيمان"))
        assertFalse(matchesLibrarySearch(track, "محاضرة الصبر"))
    }

    @Test
    fun `search covers album artist channel and folder fields`() {
        val track = item(
            "1",
            title = "الدرس الأول",
            artist = "سمير مصطفى",
            album = "شرح التوحيد",
            channel = "قناة الدروس العلمية",
            folderPath = "Download/محاضرات الشيخ/"
        )
        assertTrue(matchesLibrarySearch(track, "التوحيد"))
        assertTrue(matchesLibrarySearch(track, "مصطفي"))
        assertTrue(matchesLibrarySearch(track, "الدروس العلميه"))
        assertTrue(matchesLibrarySearch(track, "محاضرات"))
        assertTrue(matchesLibrarySearch(track, "download"))
        // كلمات عبر حقول مختلفة: عنوان + قناة.
        assertTrue(matchesLibrarySearch(track, "الدرس العلمية"))
        assertFalse(matchesLibrarySearch(track, "التفسير"))
    }

    @Test
    fun `blank or punctuation only search matches everything`() {
        val track = item("1")
        assertTrue(matchesLibrarySearch(track, ""))
        assertTrue(matchesLibrarySearch(track, "   "))
        assertTrue(matchesLibrarySearch(track, "— / _"))
        assertEquals(emptyList<String>(), librarySearchTokens("  "))
    }

    // ---- 46: ألبومات ----

    @Test
    fun `albums include unknown last so untagged tracks do not vanish`() {
        val items = listOf(
            item("a", album = "شرح التوحيد", trackNumber = 1),
            item("b", title = "بلا وسم 1"),
            item("c", title = "بلا وسم 2")
        )
        val groups = groupAlbums(items, includeUnknown = true)
        assertEquals(listOf("شرح التوحيد", ""), groups.map { it.album })
        assertEquals(listOf("b", "c"), groups[1].tracks.map { it.id })
        assertEquals("unknown-album", groups[1].groupKey)
        // لا مقطع يضيع من العرض كله.
        assertEquals(3, groups.sumOf { it.tracks.size })
    }

    @Test
    fun `same album name for two artists splits on duplicated track positions`() {
        val items = listOf(
            item("a1", artist = "سمير مصطفى", album = "شرح التوحيد", trackNumber = 1),
            item("a2", artist = "سمير مصطفى", album = "شرح التوحيد", trackNumber = 2),
            item("b1", artist = "صالح الفوزان", album = "شرح التوحيد", trackNumber = 1),
            item("b2", artist = "صالح الفوزان", album = "شرح التوحيد", trackNumber = 2)
        )
        val groups = groupAlbums(items, includeUnknown = true)
        assertEquals(2, groups.size)
        assertEquals(
            setOf("سمير مصطفى", "صالح الفوزان"),
            groups.map { it.artistDisplay }.toSet()
        )
        assertEquals(
            setOf(listOf("a1", "a2"), listOf("b1", "b2")),
            groups.map { group -> group.tracks.map { it.id } }.toSet()
        )
        // مفاتيح بطاقات فريدة رغم تشابه الاسم.
        assertEquals(2, groups.map { it.groupKey }.distinct().size)
    }

    @Test
    fun `compilation album with complementary positions stays one group`() {
        val items = listOf(
            item("a", artist = "ماجد", album = "Mix", trackNumber = 1),
            item("b", artist = "أحمد", album = "Mix", trackNumber = 2),
            item("c", artist = "ماجد", album = "Mix", trackNumber = 3)
        )
        val group = groupAlbums(items).single()
        assertEquals(listOf("ماجد", "أحمد"), group.artists)
        assertEquals(3, group.tracks.size)
    }

    @Test
    fun `same album name in separate artist folders splits without track numbers`() {
        val items = listOf(
            item(
                "a", artist = "سمير مصطفى", album = "شرح التوحيد",
                folderPath = "Music/سمير مصطفى/شرح التوحيد/"
            ),
            item(
                "b", artist = "صالح الفوزان", album = "شرح التوحيد",
                folderPath = "Music/صالح الفوزان/شرح التوحيد/"
            )
        )
        val groups = groupAlbums(items)
        assertEquals(2, groups.size)
        assertEquals(
            setOf("سمير مصطفى", "صالح الفوزان"),
            groups.map { it.artistDisplay }.toSet()
        )
    }

    @Test
    fun `same album name without evidence stays merged honestly`() {
        // بلا أرقام وفي مجلد واحد لا دليل يفرّق ألبومين من
        // تجميعي — الدمج حدّ موثق لا تخمين فصل.
        val items = listOf(
            item(
                "a", artist = "سمير مصطفى", album = "شرح التوحيد",
                folderPath = "Download/"
            ),
            item(
                "b", artist = "صالح الفوزان", album = "شرح التوحيد",
                folderPath = "Download/"
            )
        )
        assertEquals(1, groupAlbums(items).size)
    }

    @Test
    fun `untagged artist tracks form their own group when album splits`() {
        val items = listOf(
            item("a1", artist = "سمير مصطفى", album = "شرح", trackNumber = 1),
            item("b1", artist = "صالح الفوزان", album = "شرح", trackNumber = 1),
            item("u1", artist = "", album = "شرح", trackNumber = 1)
        )
        val groups = groupAlbums(items)
        assertEquals(3, groups.size)
        val untagged = groups.single { it.artistDisplay.isBlank() }
        assertEquals(listOf("u1"), untagged.tracks.map { it.id })
    }

    @Test
    fun `artist spelling variants do not split one album`() {
        val items = listOf(
            item("a1", artist = "الشيخ سمير مصطفى", album = "شرح", trackNumber = 1),
            item("a2", artist = "سمير مصطفي", album = "شرح", trackNumber = 2)
        )
        assertEquals(1, groupAlbums(items).size)
    }

    // ---- 20: عنقود مجلد الشخص يتذكر أسماءه وقنواته ----

    private val coverHash = 0x55AA55AA55AA55AAL

    @Test
    fun `merged cluster second name blocks cover merge with conflicting third`() {
        // دمج يدوي: صالح الفوزان في سمير مصطفى. ثالث اسمه
        // يقارب سمير تقريبياً لكنه يتعارض مع صالح — قبل
        // الجولة 15 كان العنقود ينسى «صالح» فتدمجه الصورة.
        val items = listOf(
            item("1", artist = "سمير مصطفى"),
            item("2", artist = "صالح الفوزان"),
            item("3", artist = "سمير مصطفا")
        )
        val overrides = PersonOverrides(
            merges = mapOf(
                normalizePersonName("صالح الفوزان") to "سمير مصطفى"
            )
        )
        val hashes = items.associate { personTrackKey(it) to coverHash }
        val result = groupPersonFolders(items, overrides, hashes)
        assertEquals(2, result.groups.size)
        val third = result.groups.first { group ->
            group.tracks.any { it.id == "3" }
        }
        assertEquals(listOf("3"), third.tracks.map { it.id })
        // الجولة 29: تعارض غلاف وحده بلا قناة مؤكدة
        // لا سؤال — المنع من الدمج هو الإصلاح، والسؤال
        // الغريب أسوأ من غيابه.
        assertTrue(result.suggestions.isEmpty())
    }

    @Test
    fun `merged cluster remembers all its channels for cover checks`() {
        // نفس الشخص بقناتين؛ مقطع بلا اسم من القناة الثانية
        // وبنفس الغلاف يلتحق — قبل الجولة 15 كانت القناة
        // الثانية منسية فيُحسَب تعارضاً.
        val items = listOf(
            item("1", artist = "سمير مصطفى", channel = "قناة يوتيوب"),
            item("2", artist = "سمير مصطفى", channel = "صفحة فيسبوك"),
            item("3", title = "AUD-3", channel = "صفحة فيسبوك"),
            // فيديو بالقناة والغلاف نفسيهما: مجلد فيديو
            // منفصل لا يندمج بالصوت (الجولة 19، عيب علي).
            item(
                "4", title = "VID-4", channel = "صفحة فيسبوك",
                mediaType = MediaType.VIDEO
            )
        )
        val hashes = items.associate { personTrackKey(it) to coverHash }
        val result = groupPersonFolders(items, coverHashes = hashes)
        assertEquals(2, result.groups.size)
        val audioGroup = result.groups.single {
            it.mediaType == MediaType.AUDIO
        }
        assertEquals(3, audioGroup.tracks.size)
        val videoGroup = result.groups.single {
            it.mediaType == MediaType.VIDEO
        }
        assertEquals(listOf("4"), videoGroup.tracks.map { it.id })
    }

    @Test
    fun `unnamed title carrying merged cluster second name joins it`() {
        val items = listOf(
            item("1", artist = "سمير مصطفى"),
            item("2", artist = "صالح الفوزان"),
            item("3", title = "محاضرة الصبر صالح الفوزان")
        )
        val overrides = PersonOverrides(
            merges = mapOf(
                normalizePersonName("صالح الفوزان") to "سمير مصطفى"
            )
        )
        val result = groupPersonFolders(items, overrides)
        assertEquals(1, result.groups.size)
        assertEquals(3, result.groups.single().tracks.size)
    }

    @Test
    fun `fuzzy name variants still cover merge with unnamed track`() {
        val items = listOf(
            item("1", artist = "سمير مصطفى"),
            item("2", artist = "سمير مصطفا"),
            item("3", title = "AUD-3"),
            // فيديو بالغلاف نفسه: منفصل عن مجلد الصوت
            // (الجولة 19، عيب علي).
            item("4", title = "VID-4", mediaType = MediaType.VIDEO)
        )
        val hashes = items.associate { personTrackKey(it) to coverHash }
        val result = groupPersonFolders(items, coverHashes = hashes)
        assertEquals(2, result.groups.size)
        val audioGroup = result.groups.single {
            it.mediaType == MediaType.AUDIO
        }
        assertEquals(3, audioGroup.tracks.size)
        val videoGroup = result.groups.single {
            it.mediaType == MediaType.VIDEO
        }
        assertEquals(listOf("4"), videoGroup.tracks.map { it.id })
    }

    // ---- 39: قصّ مسافات أسماء القوائم ----

    @Test
    fun `playlist name normalization trims like rename`() {
        assertEquals("دروس الصبر", normalizedPlaylistName("  دروس الصبر  "))
        assertEquals("دروس", normalizedPlaylistName("\tدروس\n"))
        assertNull(normalizedPlaylistName("   "))
        assertNull(normalizedPlaylistName(""))
    }

    @Test
    fun `folder playlist import trims folder name spaces`() {
        val created = resolveFolderPlaylistImport(
            playlists = emptyList(),
            treeUriString = "content://tree/1",
            folderName = "  الموسيقى  ",
            items = emptyList()
        ) as FolderPlaylistImport.Created
        assertEquals("مجلد: الموسيقى", created.playlist.name)

        val reused = resolveFolderPlaylistImport(
            playlists = listOf(created.playlist),
            treeUriString = "content://tree/1",
            folderName = " الموسيقى ",
            items = emptyList()
        ) as FolderPlaylistImport.Reused
        assertEquals("مجلد: الموسيقى", reused.playlist.name)
    }

    // ---- 23: موضع تمرير الطابور الابتدائي ----

    @Test
    fun `queue initial scroll index is current clamped to bounds`() {
        // الجولة 19: سياق مقطعين قبل الجاري.
        assertEquals(22, queueInitialScrollIndex(30, 24))
        assertEquals(0, queueInitialScrollIndex(30, 1))
        assertEquals(0, queueInitialScrollIndex(30, 0))
        assertEquals(0, queueInitialScrollIndex(30, -1))
        assertEquals(27, queueInitialScrollIndex(30, 99))
        assertEquals(0, queueInitialScrollIndex(0, 5))
        assertEquals(0, queueInitialScrollIndex(0, -1))
    }
}
