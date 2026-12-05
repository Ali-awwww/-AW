package com.example.media

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.0.20 (557) — الألبومات والفنانون مع ترتيب رقم المقطع
 * داخل الألبوم (بوعي رقم القرص).
 *
 * - الترحيل v2→v3 يضيف `album` / `trackNumber` /
 *   `discNumber` (انظر `LibraryMigrationV3SqlTest` لنص
 *   SQL نفسه)؛ هنا الحقول عبر المسارات كلها: المسح
 *   (عمود TRACK)، والاستيراد (وسوم الملف)، والدمج،
 *   والتعبئة الرجعية (backfill)، وJSON، وإعادة الاستيراد.
 * - ترتيب المقطع داخل الألبوم: (قرص، رقم، عنوان)؛
 *   رقم مجهول (0) أخيراً لا أولاً، والقرص المجهول (0)
 *   يُعامَل قرصاً أول في الفرز. هذا هو بالضبط شكوى
 *   Retro («organized alphabetically… by track listing»
 *   و«doesn't care about disk number»).
 * - الغلاف لكل مقطع لا لكل ألبوم: صفوف الألبوم تعرض
 *   `artworkUri` الخاص بكل مقطع — لا تسريب لغلاف أول
 *   مقطع إلى باقي الألبوم (شكوى BlackPlayer).
 */
class LibraryAlbumArtistTest {

    private fun item(
        id: String,
        title: String = "t$id",
        artist: String = "",
        album: String = "",
        trackNumber: Int = 0,
        discNumber: Int = 0,
        mediaType: MediaType = MediaType.AUDIO,
        durationMs: Long = 0L,
        addedAtMs: Long = 0L,
        mediaUri: String = "file:///x/$id"
    ) = MediaItemData(
        id = id, title = title, artistOrDesc = "",
        mediaUri = mediaUri, artworkUri = "",
        durationMs = durationMs, mediaType = mediaType,
        artist = artist, addedAtMs = addedAtMs,
        album = album, trackNumber = trackNumber, discNumber = discNumber
    )

    private fun audioRow(
        mediaId: Long,
        album: String? = null,
        track: Int = 0,
        artist: String? = null,
        title: String? = null
    ) = MediaStoreRow(
        mediaId = mediaId, displayName = "song$mediaId.mp3", title = title,
        artist = artist, album = album, durationMs = 1000L, sizeBytes = 10L,
        dateAddedSecs = 0L, dataPath = null, mimeType = "audio/mpeg",
        mediaType = MediaType.AUDIO, track = track
    )

    // --- فك ترميز عمود TRACK ---

    @Test
    fun `decode track 5 is disc 0 track 5`() {
        assertEquals(0 to 5, decodeMediaStoreTrack(5))
    }

    @Test
    fun `decode track 2003 is disc 2 track 3`() {
        assertEquals(2 to 3, decodeMediaStoreTrack(2003))
    }

    @Test
    fun `decode track 1001 is disc 1 track 1`() {
        assertEquals(1 to 1, decodeMediaStoreTrack(1001))
    }

    @Test
    fun `decode track 0 is unknown disc 0 track 0`() {
        assertEquals(0 to 0, decodeMediaStoreTrack(0))
    }

    @Test
    fun `decode negative track is unknown`() {
        assertEquals(0 to 0, decodeMediaStoreTrack(-7))
    }

    // --- تحويل صف MediaStore ---

    @Test
    fun `toMediaItem carries album and decoded track and disc for audio`() {
        val mapped = audioRow(1, album = "  Abbey Road ", track = 2003, artist = "Beatles").toMediaItem()
        assertEquals("Abbey Road", mapped.album)
        assertEquals(2, mapped.discNumber)
        assertEquals(3, mapped.trackNumber)
        assertEquals("Beatles", mapped.artist)
    }

    @Test
    fun `toMediaItem leaves album and track unknown for video`() {
        val row = MediaStoreRow(
            mediaId = 9, displayName = "clip.mp4", title = "Clip",
            artist = "Someone", album = "Some Album", durationMs = 1000L,
            sizeBytes = 10L, dateAddedSecs = 0L, dataPath = null,
            mimeType = "video/mp4", mediaType = MediaType.VIDEO, track = 2003
        )
        val mapped = row.toMediaItem()
        assertEquals("", mapped.album)
        assertEquals(0, mapped.discNumber)
        assertEquals(0, mapped.trackNumber)
        assertEquals("", mapped.artist)
    }

    // --- تحليل أرقام الوسوم "3/12" ---

    @Test
    fun `parse track number handles plain and slashed forms`() {
        assertEquals(3, parseTrackNumber("3"))
        assertEquals(3, parseTrackNumber("3/12"))
        assertEquals(3, parseTrackNumber("  3 / 12 "))
    }

    @Test
    fun `parse track number falls back to 0`() {
        assertEquals(0, parseTrackNumber(null))
        assertEquals(0, parseTrackNumber(""))
        assertEquals(0, parseTrackNumber("x"))
        assertEquals(0, parseTrackNumber("0"))
        assertEquals(0, parseTrackNumber("-2"))
    }

    @Test
    fun `parse disc number handles plain and slashed forms`() {
        assertEquals(2, parseDiscNumber("2"))
        assertEquals(2, parseDiscNumber("2/3"))
        assertEquals(0, parseDiscNumber(null))
        assertEquals(0, parseDiscNumber("x"))
    }

    @Test
    fun `import metadata carries track and disc and counts as something`() {
        val metadata = ImportMetadata(
            title = null, artist = null, album = null, durationMs = null,
            embeddedPicture = null, trackNumber = 3, discNumber = 2
        )
        // رقم مقطع وحده معلومة — لا يُسقَط كـ "لا شيء إطلاقاً".
        assertEquals(metadata, importMetadataOrNull(metadata))
        assertEquals(3, metadata.trackNumber)
        assertEquals(2, metadata.discNumber)
    }

    // --- ترتيب المقاطع داخل الألبوم ---

    @Test
    fun `album tracks order by disc then track then title`() {
        val items = listOf(
            item("a", title = "Song B", trackNumber = 2, discNumber = 1),
            item("b", title = "Song A", trackNumber = 1, discNumber = 2),
            item("c", title = "Song C", trackNumber = 1, discNumber = 1),
            item("d", title = "Song D", trackNumber = 3, discNumber = 1)
        )
        assertEquals(
            listOf("c", "a", "d", "b"),
            sortAlbumTracks(items).map { it.id }
        )
    }

    @Test
    fun `unknown track number sorts last inside its disc`() {
        val items = listOf(
            item("a", title = "No Number", trackNumber = 0, discNumber = 1),
            item("b", title = "First", trackNumber = 1, discNumber = 1),
            item("c", title = "Second", trackNumber = 2, discNumber = 1)
        )
        assertEquals(listOf("b", "c", "a"), sortAlbumTracks(items).map { it.id })
    }

    @Test
    fun `unknown disc sorts as disc 1`() {
        // قرص 0 = مجهول: مقطع برقم 1 بلا قرص يأتي مع قرص 1
        // وقبل قرص 2 — لا يُرمى أولاً ولا أخيراً.
        val items = listOf(
            item("a", title = "Disc Two", trackNumber = 1, discNumber = 2),
            item("b", title = "No Disc", trackNumber = 1, discNumber = 0),
            item("c", title = "Disc One", trackNumber = 2, discNumber = 1)
        )
        assertEquals(listOf("b", "c", "a"), sortAlbumTracks(items).map { it.id })
    }

    @Test
    fun `album track sort ties break by title and stay stable`() {
        val items = listOf(
            item("a", title = "ب", trackNumber = 1, discNumber = 1),
            item("b", title = "أ", trackNumber = 1, discNumber = 1),
            item("c", title = "ت", trackNumber = 1, discNumber = 1)
        )
        assertEquals(listOf("b", "a", "c"), sortAlbumTracks(items).map { it.id })
    }

    @Test
    fun `album track sort never mutates its input`() {
        val items = listOf(
            item("a", trackNumber = 2, discNumber = 1),
            item("b", trackNumber = 1, discNumber = 1)
        )
        val sorted = sortAlbumTracks(items)
        assertNotSame(items, sorted)
        assertEquals(listOf("a", "b"), items.map { it.id })
    }

    // --- تجميع الألبومات ---

    @Test
    fun `groupAlbums groups by trimmed album name case-insensitively`() {
        val items = listOf(
            item("a", album = "Abbey Road", trackNumber = 2),
            item("b", album = "  abbey road ", trackNumber = 1),
            item("c", album = "Revolver", trackNumber = 1)
        )
        val groups = groupAlbums(items)
        assertEquals(listOf("Abbey Road", "Revolver"), groups.map { it.album })
        assertEquals(listOf("b", "a"), groups[0].tracks.map { it.id })
        // الإملاء المعروض من أول ظهور.
        assertEquals("Abbey Road", groups[0].album)
    }

    @Test
    fun `groupAlbums orders groups by arabic collator`() {
        val items = listOf(
            item("a", album = "ماجد"),
            item("b", album = "أحمد"),
            item("c", album = "باب")
        )
        assertEquals(
            listOf("أحمد", "باب", "ماجد"),
            groupAlbums(items).map { it.album }
        )
    }

    @Test
    fun `groupAlbums excludes blank album by default`() {
        val items = listOf(
            item("a", album = ""),
            item("b", album = "  "),
            item("c", album = "Known", trackNumber = 1)
        )
        val groups = groupAlbums(items)
        assertEquals(listOf("Known"), groups.map { it.album })
        assertEquals(listOf("c"), groups[0].tracks.map { it.id })
    }

    @Test
    fun `groupAlbums with includeUnknown puts blank album last`() {
        val items = listOf(
            item("a", album = "", trackNumber = 2),
            item("b", album = "Known", trackNumber = 1),
            item("c", album = "", trackNumber = 1)
        )
        val groups = groupAlbums(items, includeUnknown = true)
        assertEquals(listOf("Known", ""), groups.map { it.album })
        assertEquals(listOf("c", "a"), groups[1].tracks.map { it.id })
    }

    @Test
    fun `album group artists join distinct artists`() {
        val items = listOf(
            item("a", album = "Mix", artist = "ماجد", trackNumber = 1),
            item("b", album = "Mix", artist = "أحمد", trackNumber = 2),
            item("c", album = "Mix", artist = "ماجد", trackNumber = 3)
        )
        val group = groupAlbums(items).single()
        assertEquals(listOf("ماجد", "أحمد"), group.artists)
        assertEquals("ماجد، أحمد", group.artistDisplay)
    }

    @Test
    fun `album group with no artist shows blank artist`() {
        val group = groupAlbums(listOf(item("a", album = "Solo", trackNumber = 1))).single()
        assertEquals(emptyList<String>(), group.artists)
        assertEquals("", group.artistDisplay)
    }

    @Test
    fun `groupAlbums excludes video items`() {
        val items = listOf(
            item("a", album = "Clip Album", mediaType = MediaType.VIDEO),
            item("b", album = "Real Album", trackNumber = 1)
        )
        assertEquals(listOf("Real Album"), groupAlbums(items).map { it.album })
    }

    @Test
    fun `groupAlbums never mutates its input`() {
        val items = listOf(
            item("a", album = "B", trackNumber = 2),
            item("b", album = "A", trackNumber = 1)
        )
        groupAlbums(items)
        assertEquals(listOf("a", "b"), items.map { it.id })
    }

    // --- تجميع الفنانين ---

    @Test
    fun `groupArtists groups by artist and nests albums in track order`() {
        val items = listOf(
            item("a", artist = "ماجد", album = "Second", trackNumber = 1),
            item("b", artist = "ماجد", album = "First", trackNumber = 2),
            item("c", artist = "ماجد", album = "First", trackNumber = 1),
            item("d", artist = "أحمد", album = "Solo", trackNumber = 1)
        )
        val groups = groupArtists(items)
        assertEquals(listOf("أحمد", "ماجد"), groups.map { it.artist })
        val majid = groups[1]
        assertEquals(listOf("First", "Second"), majid.albums.map { it.album })
        assertEquals(listOf("c", "b"), majid.albums[0].tracks.map { it.id })
        // القائمة المسطحة للتشغيل: ألبومات بالترتيب، مقاطع بالترتيب.
        assertEquals(listOf("c", "b", "a"), majid.tracks.map { it.id })
    }

    @Test
    fun `groupArtists excludes blank artist`() {
        val items = listOf(
            item("a", artist = ""),
            item("b", artist = "ماجد", album = "X", trackNumber = 1)
        )
        assertEquals(listOf("ماجد"), groupArtists(items).map { it.artist })
    }

    @Test
    fun `groupArtists keeps blank-album tracks under trailing unknown album`() {
        val items = listOf(
            item("a", artist = "ماجد", album = "", trackNumber = 2),
            item("b", artist = "ماجد", album = "Known", trackNumber = 1),
            item("c", artist = "ماجد", album = "", trackNumber = 1)
        )
        val artist = groupArtists(items).single()
        assertEquals(listOf("Known", ""), artist.albums.map { it.album })
        assertEquals(listOf("b", "c", "a"), artist.tracks.map { it.id })
    }

    @Test
    fun `groupArtists excludes video items`() {
        val items = listOf(
            item("a", artist = "ماجد", album = "X", mediaType = MediaType.VIDEO),
            item("b", artist = "ماجد", album = "X", trackNumber = 1)
        )
        assertEquals(listOf("b"), groupArtists(items).single().tracks.map { it.id })
    }

    // --- الدمج يحمل الحقول الجديدة ---

    @Test
    fun `merge carries album track and disc onto new items`() {
        val scanned = listOf(
            audioRow(1, album = "Abbey Road", track = 2003, artist = "Beatles").toMediaItem()
        )
        val result = mergeScannedTracks(emptyList(), scanned)
        val added = result.newItems.single()
        assertEquals("Abbey Road", added.album)
        assertEquals(2, added.discNumber)
        assertEquals(3, added.trackNumber)
        assertEquals("Beatles", added.artist)
    }

    @Test
    fun `merge never updates an existing item`() {
        val existing = item(
            "mediastore_audio_1", album = "Old", trackNumber = 9, discNumber = 9,
            mediaUri = "content://media/external/audio/media/1"
        )
        val scanned = listOf(
            audioRow(1, album = "New", track = 1001, artist = "New").toMediaItem()
        )
        val result = mergeScannedTracks(listOf(existing), scanned)
        assertEquals(0, result.newItems.size)
        assertEquals(1, result.alreadyPresentCount)
    }

    // --- التعبئة الرجعية (backfill) ---

    @Test
    fun `backfill fills unknown album track disc and artist by id`() {
        val existing = listOf(
            item("mediastore_audio_1", album = "", trackNumber = 0, discNumber = 0, artist = "")
        )
        val scanned = listOf(
            item("mediastore_audio_1", album = "Abbey Road", trackNumber = 3, discNumber = 2, artist = "Beatles")
        )
        val filled = backfillScannedFields(existing, scanned)
        val got = filled.single()
        assertEquals("Abbey Road", got.album)
        assertEquals(3, got.trackNumber)
        assertEquals(2, got.discNumber)
        assertEquals("Beatles", got.artist)
    }

    @Test
    fun `backfill never overwrites a known value`() {
        val existing = listOf(
            item("mediastore_audio_1", album = "Old Album", trackNumber = 9, discNumber = 1, artist = "Old")
        )
        val scanned = listOf(
            item("mediastore_audio_1", album = "New Album", trackNumber = 1, discNumber = 2, artist = "New")
        )
        val filled = backfillScannedFields(existing, scanned)
        assertEquals(existing, filled)
    }

    @Test
    fun `backfill fills only unknown slots`() {
        val existing = listOf(
            item("mediastore_audio_1", album = "Kept", trackNumber = 0, discNumber = 0, artist = "")
        )
        val scanned = listOf(
            item("mediastore_audio_1", album = "New", trackNumber = 5, discNumber = 2, artist = "New Artist")
        )
        val got = backfillScannedFields(existing, scanned).single()
        assertEquals("Kept", got.album)
        assertEquals(5, got.trackNumber)
        assertEquals(2, got.discNumber)
        assertEquals("New Artist", got.artist)
    }

    @Test
    fun `backfill leaves unmatched items alone and inputs unmutated`() {
        val existing = listOf(item("a", album = ""), item("b", album = ""))
        val scanned = listOf(item("c", album = "Elsewhere", trackNumber = 1))
        val filled = backfillScannedFields(existing, scanned)
        assertEquals(existing, filled)
        assertNotSame(existing, filled)
        assertEquals(listOf("a", "b"), existing.map { it.id })
    }

    @Test
    fun `backfill with no scanned items is a no-op`() {
        val existing = listOf(item("a", album = ""))
        assertEquals(existing, backfillScannedFields(existing, emptyList()))
    }

    // --- JSON يحمل الحقول الجديدة ---

    @Test
    fun `json round-trip carries album track and disc`() {
        // مباشر على الكائن نفسه (بلا تحليل نصي — محلل
        // JSONArray النصي في الـ stub غير منفَّذ، ونص
        // JSON الحقيقي يغطيه اختبار الترحيل Robolectric
        // في CI). المفتاح هنا تماثل المفتاحين في
        // toJsonObject / toMediaItemData.
        val original = item("x", album = "Abbey Road", trackNumber = 3, discNumber = 2, artist = "Beatles")
        val got = original.toJsonObject().toMediaItemData()
        assertEquals("Abbey Road", got.album)
        assertEquals(3, got.trackNumber)
        assertEquals(2, got.discNumber)
        assertEquals("Beatles", got.artist)
        assertEquals("x", got.id)
    }

    @Test
    fun `old json without the new keys reads defaults`() {
        // JSON قديم (بمفاتيح v1.0.19 بلا مفاتيح v1.0.20)
        // يُبنى بالـ puts مباشرة — بلا تحليل نصي.
        val old = JSONObject().apply {
            put("id", "x")
            put("title", "T")
            put("artistOrDesc", "A")
            put("mediaUri", "u")
            put("artworkUri", "")
            put("durationMs", 1000L)
            put("mediaType", "AUDIO")
            put("category", "General")
            put("isFavorite", false)
            put("isLocal", true)
            put("subtitleUri", "")
            put("artist", "Beatles")
            put("addedAtMs", 777L)
        }
        val got = old.toMediaItemData()
        assertEquals("", got.album)
        assertEquals(0, got.trackNumber)
        assertEquals(0, got.discNumber)
        assertEquals("Beatles", got.artist)
        assertEquals(777L, got.addedAtMs)
    }

    @Test
    fun `json object carries the new keys`() {
        val json = item("x", album = "A", trackNumber = 3, discNumber = 2).toJsonObject()
        assertEquals("A", json.optString("album", ""))
        assertEquals(3L, json.optLong("trackNumber", -1L))
        assertEquals(2L, json.optLong("discNumber", -1L))
    }

    // --- إعادة الاستيراد تأخذ الحقول الجديدة ---

    @Test
    fun `reimported item takes new album track and disc`() {
        val existing = item("id1", album = "Old", trackNumber = 9, discNumber = 9, artist = "Old")
        val incoming = item("id1", album = "New", trackNumber = 1, discNumber = 2, artist = "New")
        val merged = reimportedItem(existing, incoming, "")
        assertEquals("New", merged.album)
        assertEquals(1, merged.trackNumber)
        assertEquals(2, merged.discNumber)
        assertEquals("New", merged.artist)
        assertEquals("id1", merged.id)
    }

    // --- الغلاف لكل مقطع (القاعدة البنيوية) ---

    @Test
    fun `album grouping never rewrites any track artwork uri`() {
        // التجميع عرضٌ فقط: كل مقطع يحتفظ برابط غلافه.
        val items = listOf(
            item("a", album = "Mix", trackNumber = 1),
            item("b", album = "Mix", trackNumber = 2)
        ).map { it.copy(artworkUri = "art_${it.id}.jpg") }
        val group = groupAlbums(items).single()
        assertEquals(listOf("art_a.jpg", "art_b.jpg"), group.tracks.map { it.artworkUri })
        assertTrue(group.tracks[1].artworkUri != group.tracks[0].artworkUri)
    }
}
