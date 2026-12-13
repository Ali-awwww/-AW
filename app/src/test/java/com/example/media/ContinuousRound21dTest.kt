package com.example.media

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.Collator
import java.util.Locale
import kotlin.random.Random

/**
 * الجولة 21 (حزمة D) — وسوم يدوية لعنصر المسح تصمد
 * بعد إعادة المسح (باقي الجولة 20)، ودخولها النسخ
 * الاحتياطي، وتكافؤ تحسينات أداء الفرز/التجميع/البحث
 * مع السلوك السابق حرفياً.
 */
class ContinuousRound21dTest {

    private fun scannedAudio(
        title: String = "عنوان المسح",
        artist: String = "فنان المسح",
        album: String = "ألبوم المسح"
    ) = MediaItemData(
        id = "mediastore_audio_7",
        title = title,
        artistOrDesc = formatArtistAlbumDesc(artist, album, false),
        mediaUri = "content://media/external/audio/media/7",
        artworkUri = "",
        durationMs = 60_000L,
        mediaType = MediaType.AUDIO,
        category = MEDIASTORE_CATEGORY,
        isLocal = true,
        artist = artist,
        album = album,
        folderPath = "Download/دروس/"
    )

    @Test
    fun `scan item tag edit stamps manual tags`() {
        val edited = editedLibraryItem(
            scannedAudio(),
            LibraryTagEdit(
                title = " محاضرة الصبر ",
                artist = "سمير مصطفى",
                album = "العقيدة"
            )
        )!!
        assertEquals("محاضرة الصبر", edited.title)
        assertEquals("محاضرة الصبر", edited.manualTitle)
        assertEquals("سمير مصطفى", edited.manualArtist)
        assertEquals("العقيدة", edited.manualAlbum)
        assertNull(edited.manualDescription)
        assertTrue(hasManualTags(edited))
    }

    @Test
    fun `unchanged save does not freeze scan tags`() {
        // فتح الحوار والحفظ كما هو: لا ختم يدوي،
        // فالمسح اللاحق ما زال يحدّث الوسوم.
        val item = scannedAudio()
        val saved = editedLibraryItem(
            item,
            LibraryTagEdit(item.title, item.artist, item.album)
        )!!
        assertFalse(hasManualTags(saved))
        // وتحرير العنوان وحده لا يجمّد الفنان/الألبوم.
        val retitled = editedLibraryItem(
            item,
            LibraryTagEdit("عنواني", item.artist, item.album)
        )!!
        assertEquals("عنواني", retitled.manualTitle)
        assertNull(retitled.manualArtist)
        assertNull(retitled.manualAlbum)
        val merged = reconcileScannedLibrary(
            listOf(retitled),
            listOf(scannedAudio(artist = "فنان جديد")),
            authoritative = true
        ).items.single()
        assertEquals("عنواني", merged.title)
        assertEquals("فنان جديد", merged.artist)
    }

    @Test
    fun `manual tags survive rescan reconciliation`() {
        val edited = editedLibraryItem(
            scannedAudio(),
            LibraryTagEdit("محاضرة الصبر", "سمير مصطفى", "العقيدة")
        )!!.copy(isFavorite = true, addedAtMs = 42L)
        // مسح جديد بوسوم ملف مختلفة ومدة ومجلد جديدين.
        val fresh = scannedAudio(
            title = "track07",
            artist = "Unknown",
            album = "Unknown album"
        ).copy(durationMs = 61_000L, folderPath = "Music/")
        val result = reconcileScannedLibrary(
            listOf(edited), listOf(fresh), authoritative = true
        )
        val merged = result.items.single()
        assertEquals("محاضرة الصبر", merged.title)
        assertEquals("سمير مصطفى", merged.artist)
        assertEquals("العقيدة", merged.album)
        assertEquals("سمير مصطفى — العقيدة", merged.artistOrDesc)
        // ما ليس وسماً يتبع المسح الجديد كما كان.
        assertEquals(61_000L, merged.durationMs)
        assertEquals("Music/", merged.folderPath)
        assertTrue(merged.isFavorite)
        assertEquals(42L, merged.addedAtMs)
    }

    @Test
    fun `cleared artist and album stay cleared after rescan`() {
        val edited = editedLibraryItem(
            scannedAudio(),
            LibraryTagEdit(title = "بلا فنان", artist = "", album = "")
        )!!
        assertEquals("", edited.manualArtist)
        assertEquals("", edited.manualAlbum)
        val merged = reconcileScannedLibrary(
            listOf(edited), listOf(scannedAudio()),
            authoritative = true
        ).items.single()
        assertEquals("بلا فنان", merged.title)
        assertEquals("", merged.artist)
        assertEquals("", merged.album)
        assertEquals("صوت من الجهاز", merged.artistOrDesc)
    }

    @Test
    fun `unedited scan item still follows rescan tags`() {
        val merged = reconcileScannedLibrary(
            listOf(scannedAudio()),
            listOf(scannedAudio(title = "جديد", artist = "آخر")),
            authoritative = true
        ).items.single()
        assertEquals("جديد", merged.title)
        assertEquals("آخر", merged.artist)
        assertFalse(hasManualTags(merged))
    }

    @Test
    fun `partial manual tags override only their fields`() {
        // تحرير قديم/مستعاد بعنوان يدوي فقط: الفنان
        // والألبوم يبقيان تابعين للمسح.
        val old = scannedAudio().copy(
            title = "عنواني", manualTitle = "عنواني"
        )
        val merged = reconcileScannedLibrary(
            listOf(old),
            listOf(scannedAudio(artist = "فنان جديد", album = "جديد")),
            authoritative = true
        ).items.single()
        assertEquals("عنواني", merged.title)
        assertEquals("فنان جديد", merged.artist)
        assertEquals("جديد", merged.album)
        assertEquals("فنان جديد — جديد", merged.artistOrDesc)
    }

    @Test
    fun `scanned video manual description survives rescan`() {
        val video = MediaItemData(
            id = "mediastore_video_9",
            title = "VID_9",
            artistOrDesc = "فيديو من الجهاز",
            mediaUri = "content://media/external/video/media/9",
            artworkUri = "",
            durationMs = 10_000L,
            mediaType = MediaType.VIDEO,
            category = MEDIASTORE_CATEGORY,
            isLocal = true
        )
        val edited = editedLibraryItem(
            video,
            LibraryTagEdit(title = "درس مصور", description = "شرح")
        )!!
        val merged = reconcileScannedLibrary(
            listOf(edited), listOf(video), authoritative = true
        ).items.single()
        assertEquals("درس مصور", merged.title)
        assertEquals("شرح", merged.artistOrDesc)
    }

    @Test
    fun `backfill does not refill cleared manual artist`() {
        val edited = editedLibraryItem(
            scannedAudio(),
            LibraryTagEdit(title = "س", artist = "", album = "")
        )!!
        val filled = backfillScannedFields(
            listOf(edited), listOf(scannedAudio())
        ).single()
        assertEquals("", filled.artist)
        assertEquals("", filled.album)
        // وبلا تحرير يدوي التعبئة تعمل كما كانت.
        val plain = scannedAudio(artist = "", album = "")
        val filledPlain = backfillScannedFields(
            listOf(plain), listOf(scannedAudio())
        ).single()
        assertEquals("فنان المسح", filledPlain.artist)
    }

    @Test
    fun `manual tags survive folder resync preserve`() {
        val edited = editedLibraryItem(
            scannedAudio(),
            LibraryTagEdit("محاضرة", "سمير", "سلسلة")
        )!!
        val fresh = scannedAudio(title = "raw", artist = "x")
        val kept = preserveManualTags(
            listOf(edited), listOf(fresh)
        ).single()
        assertEquals("محاضرة", kept.title)
        assertEquals("سمير", kept.artist)
        // بلا محرَّر: القائمة الجديدة نفسها.
        val plain = listOf(fresh)
        assertTrue(preserveManualTags(listOf(fresh), plain) === plain)
    }

    @Test
    fun `reimport resolve keeps manual tags of library match`() {
        val edited = editedLibraryItem(
            scannedAudio(),
            LibraryTagEdit("محاضرة", "سمير", "")
        )!!
        // استيراد الملف نفسه من جديد بوسوم ملفه الخام.
        val imported = scannedAudio().copy(id = "tree_123")
        val resolved = resolveImportedItems(
            listOf(edited), listOf(imported)
        ).single()
        assertEquals("mediastore_audio_7", resolved.id)
        assertEquals("محاضرة", resolved.title)
        assertEquals("سمير", resolved.artist)
        assertEquals("", resolved.album)
        assertEquals("", resolved.manualAlbum)
    }

    @Test
    fun `manual tags round trip item json incl cleared fields`() {
        val edited = editedLibraryItem(
            scannedAudio(),
            LibraryTagEdit(title = "س", artist = "", album = "أ")
        )!!
        val back = JSONObject(edited.toJsonObject().toString())
            .toMediaItemData()
        assertEquals("س", back.manualTitle)
        // الفارغ الصريح يبقى فارغاً صريحاً لا null.
        assertEquals("", back.manualArtist)
        assertEquals("أ", back.manualAlbum)
        assertNull(back.manualDescription)
        // JSON قديم بلا مفاتيح يدوية → لا تحرير.
        val oldJson = JSONObject(
            """{"id":"x","title":"t","mediaUri":"u"}"""
        ).toMediaItemData()
        assertFalse(hasManualTags(oldJson))
    }

    @Test
    fun `manual tags enter backup export and restore`() {
        val edited = editedLibraryItem(
            scannedAudio(),
            LibraryTagEdit("محاضرة الصبر", "سمير مصطفى", "")
        )!!
        val json = AppBackup.buildJson(
            audios = listOf(edited),
            videos = emptyList(),
            downloaded = emptyList(),
            playlists = listOf(
                Playlist("p1", "قائمة", items = listOf(edited))
            ),
            history = emptyList(),
            settings = emptyMap(),
            manualArtwork = emptyMap(),
            appVersion = "test",
            exportedAtMs = 1L
        )
        val parsed = AppBackup.parse(json)!!
        val restored = parsed.audios.single()
        assertEquals("محاضرة الصبر", restored.manualTitle)
        assertEquals("سمير مصطفى", restored.manualArtist)
        assertEquals("", restored.manualAlbum)
        assertEquals(
            "محاضرة الصبر",
            parsed.playlists.single().items.single().manualTitle
        )
        // وبعد الاستعادة تصمد أمام مسح الجهاز الجديد.
        val merged = reconcileScannedLibrary(
            listOf(restored), listOf(scannedAudio()),
            authoritative = true
        ).items.single()
        assertEquals("محاضرة الصبر", merged.title)
        assertEquals("سمير مصطفى", merged.artist)
        assertEquals("", merged.album)
    }

    // --- تكافؤ أداء الجولة 21 ---

    private fun randomLibrary(n: Int): List<MediaItemData> {
        val rnd = Random(21)
        val words = listOf(
            "محاضرة", "درس", "شرح", "إيمان", "احمد", "banana",
            "apple", "تلاوة", "", "  "
        )
        val names = listOf(
            "سمير مصطفى", "الشيخ سمير مصطفى", "ابن باز", "",
            "Someone", "سمير مصطفى"
        )
        return (0 until n).map { i ->
            val artist = names[rnd.nextInt(names.size)]
            val album = if (rnd.nextInt(4) == 0) ""
            else "سلسلة ${rnd.nextInt(30)}"
            MediaItemData(
                id = "id_$i",
                title = "${words[rnd.nextInt(words.size)]} $i",
                artistOrDesc = formatArtistAlbumDesc(
                    artist, album, false
                ),
                mediaUri = "content://x/$i",
                artworkUri = "",
                durationMs = rnd.nextLong(0, 100_000),
                mediaType = MediaType.AUDIO,
                artist = artist,
                album = album,
                trackNumber = rnd.nextInt(0, 12),
                discNumber = rnd.nextInt(0, 3),
                folderPath = when (rnd.nextInt(4)) {
                    0 -> ""
                    1 -> "Download/دروس/"
                    2 -> "\\Music\\سمير\\"
                    else -> "Download/مجلد ${rnd.nextInt(20)}/"
                },
                addedAtMs = rnd.nextLong(0, 1_000_000)
            )
        }
    }

    @Test
    fun `decorated sort matches collator comparator order`() {
        val items = randomLibrary(600)
        val collator = Collator.getInstance(
            Locale.forLanguageTag("ar")
        )
        for (ascending in listOf(true, false)) {
            val dir = if (ascending) 1 else -1
            // عنوان: مقارنة Collator خام باتجاه.
            assertEquals(
                items.sortedWith { a, b ->
                    dir * collator.compare(a.title, b.title)
                }.map { it.id },
                sortLibraryItems(items, LibrarySort.TITLE, ascending)
                    .map { it.id }
            )
            // فنان: فارغ أخيراً في الاتجاهين.
            assertEquals(
                items.sortedWith { a, b ->
                    val ab = a.artist.isBlank()
                    val bb = b.artist.isBlank()
                    if (ab != bb) {
                        if (ab) 1 else -1
                    } else if (ab) 0 else {
                        dir * collator.compare(a.artist, b.artist)
                    }
                }.map { it.id },
                sortLibraryItems(items, LibrarySort.ARTIST, ascending)
                    .map { it.id }
            )
            // ألبوم: فارغ أخيراً، وداخله قرص ثم مقطع
            // (0 أخيراً) ثم عنوان بلا قلب مع الاتجاه.
            assertEquals(
                items.sortedWith { a, b ->
                    val ab = a.album.isBlank()
                    val bb = b.album.isBlank()
                    fun trackCmp(): Int {
                        val aDisc =
                            if (a.discNumber <= 0) 1 else a.discNumber
                        val bDisc =
                            if (b.discNumber <= 0) 1 else b.discNumber
                        if (aDisc != bDisc) {
                            return aDisc.compareTo(bDisc)
                        }
                        val aUnk = a.trackNumber <= 0
                        val bUnk = b.trackNumber <= 0
                        if (aUnk != bUnk) return if (aUnk) 1 else -1
                        if (!aUnk && a.trackNumber != b.trackNumber) {
                            return a.trackNumber
                                .compareTo(b.trackNumber)
                        }
                        return collator.compare(a.title, b.title)
                    }
                    if (ab != bb) {
                        if (ab) 1 else -1
                    } else if (!ab) {
                        val byAlbum = dir *
                            collator.compare(a.album, b.album)
                        if (byAlbum != 0) byAlbum else trackCmp()
                    } else {
                        trackCmp()
                    }
                }.map { it.id },
                sortLibraryItems(items, LibrarySort.ALBUM, ascending)
                    .map { it.id }
            )
            // مجلد: مطبَّع، فارغ أخيراً، وداخله بالعنوان.
            fun norm(it: MediaItemData) = it.folderPath.trim()
                .replace('\\', '/').trim('/')
            assertEquals(
                items.sortedWith { a, b ->
                    val fa = norm(a)
                    val fb = norm(b)
                    val ab = fa.isBlank()
                    val bb = fb.isBlank()
                    if (ab != bb) {
                        if (ab) 1 else -1
                    } else {
                        val byFolder = if (ab) 0 else {
                            dir * collator.compare(fa, fb)
                        }
                        if (byFolder != 0) byFolder else {
                            collator.compare(a.title, b.title)
                        }
                    }
                }.map { it.id },
                sortLibraryItems(items, LibrarySort.FOLDER, ascending)
                    .map { it.id }
            )
        }
    }

    @Test
    fun `group albums order and split unchanged on random library`() {
        val items = randomLibrary(600)
        val groups = groupAlbums(items, includeUnknown = true)
        // كل مقطع صوتي في مجموعة واحدة بالضبط.
        assertEquals(
            items.map { it.id }.sorted(),
            groups.flatMap { g -> g.tracks.map { it.id } }.sorted()
        )
        // المجهول أخيراً، والبقية بترتيب Collator للاسم
        // ثم عرض الفنانين.
        val collator = Collator.getInstance(
            Locale.forLanguageTag("ar")
        )
        val named = groups.filter { it.album.isNotBlank() }
        assertEquals(
            named.sortedWith { a, b ->
                val byAlbum = collator.compare(a.album, b.album)
                if (byAlbum != 0) byAlbum else {
                    collator.compare(
                        a.artistDisplay, b.artistDisplay
                    )
                }
            }.map { it.groupKey },
            named.map { it.groupKey }
        )
        if (groups.any { it.album.isBlank() }) {
            assertTrue(groups.last().album.isBlank())
        }
        // artists مخبّأة متسقة مع مقاطع المجموعة.
        for (g in groups) {
            assertEquals(
                g.tracks.map { it.artist.trim() }
                    .filter { it.isNotBlank() }.distinct(),
                g.artists
            )
        }
    }

    @Test
    fun `search index field cache matches per item haystack`() {
        val items = randomLibrary(400)
        val index = LibrarySearchIndex(items)
        for (query in listOf(
            "محاضره", "سمير", "سلسله 3", "دروس", "banana",
            "غير موجود", ""
        )) {
            val tokens = librarySearchTokens(query)
            assertEquals(
                "query=$query",
                items.filter { matchesLibrarySearch(it, tokens) }
                    .map { it.id },
                index.filter(tokens).map { it.id }
            )
        }
    }
}
