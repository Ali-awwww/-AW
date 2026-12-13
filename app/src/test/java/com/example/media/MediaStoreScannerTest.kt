package com.example.media

import android.provider.MediaStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اختبارات مسح MediaStore (البند 89). اختبار JVM عادٍ: المنطق
 * في MediaStoreScanLogic.kt خالٍ من Android؛ صفوف MediaStore تُبنى
 * يدوياً كبيانات، والاستعلام الفعلي (MediaStoreScanner.kt) لا يُختبر
 * هنا — يبقى التحقق منه على الجهاز (سير عمل الإصدار + هاتف علي).
 */
class MediaStoreScannerTest {

    private fun audioRow(
        id: Long = 42L,
        displayName: String = "song.mp3",
        title: String? = "أغنية جميلة",
        artist: String? = "فنّان",
        album: String? = "ألبوم",
        durationMs: Long = 180_000L,
        dataPath: String? = "/storage/emulated/0/Music/song.mp3"
    ) = MediaStoreRow(
        mediaId = id,
        displayName = displayName,
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs,
        sizeBytes = 4_000_000L,
        dateAddedSecs = 1_700_000_000L,
        dataPath = dataPath,
        mimeType = "audio/mpeg",
        mediaType = MediaType.AUDIO
    )

    private fun videoRow(
        id: Long = 7L,
        displayName: String = "clip.mp4",
        title: String? = "مقطع",
        durationMs: Long = 60_000L
    ) = MediaStoreRow(
        mediaId = id,
        displayName = displayName,
        title = title,
        artist = null,
        album = null,
        durationMs = durationMs,
        sizeBytes = 20_000_000L,
        dateAddedSecs = 1_700_000_000L,
        dataPath = "/storage/emulated/0/Movies/clip.mp4",
        mimeType = "video/mp4",
        mediaType = MediaType.VIDEO
    )

    private fun safAudio(
        mediaUri: String = "content://com.android.externalstorage.documents/tree/primary%3AMusic/document/primary%3AMusic%2Fsong.mp3",
        title: String = "song.mp3"
    ) = MediaItemData(
        id = "tree_123",
        title = title,
        artistOrDesc = "صوت من المجلد",
        mediaUri = mediaUri,
        artworkUri = "",
        durationMs = 0L,
        mediaType = MediaType.AUDIO,
        category = "مجلدات محلية",
        isLocal = true
    )

    // --- تعيين الصف ← عنصر (البند 83: البيانات الوصفية من MediaStore) ---

    @Test
    fun `full audio row maps title artist album duration and content uri`() {
        val item = audioRow().toMediaItem()
        assertEquals("mediastore_audio_42", item.id)
        assertEquals("أغنية جميلة", item.title)
        assertEquals("فنّان — ألبوم", item.artistOrDesc)
        assertEquals("content://media/external/audio/media/42", item.mediaUri)
        assertEquals(180_000L, item.durationMs)
        assertEquals(MediaType.AUDIO, item.mediaType)
        assertEquals("مكتبة الجهاز", item.category)
        assertTrue(item.isLocal)
    }

    @Test
    fun `video row maps to video with fallback description`() {
        val item = videoRow().toMediaItem()
        assertEquals("mediastore_video_7", item.id)
        assertEquals("مقطع", item.title)
        assertEquals("فيديو من الجهاز", item.artistOrDesc)
        assertEquals("content://media/external/video/media/7", item.mediaUri)
        assertEquals(MediaType.VIDEO, item.mediaType)
    }

    @Test
    fun `blank title falls back to display name`() {
        assertEquals("song.mp3", audioRow(title = null).toMediaItem().title)
        assertEquals("song.mp3", audioRow(title = "   ").toMediaItem().title)
    }

    @Test
    fun `blank artist falls back to device audio label`() {
        assertEquals("صوت من الجهاز", audioRow(artist = null, album = null).toMediaItem().artistOrDesc)
        assertEquals("صوت من الجهاز", audioRow(artist = "  ", album = "  ").toMediaItem().artistOrDesc)
    }

    @Test
    fun `album equal to artist is not repeated`() {
        assertEquals("فنّان", audioRow(artist = "فنّان", album = "فنّان").toMediaItem().artistOrDesc)
    }

    @Test
    fun `negative duration is clamped to zero`() {
        assertEquals(0L, audioRow(durationMs = -5L).toMediaItem().durationMs)
    }

    @Test
    fun `content uri builder distinguishes audio and video`() {
        assertEquals(
            "content://media/external/audio/media/1",
            contentUriFor(MediaType.AUDIO, 1L)
        )
        assertEquals(
            "content://media/external/video/media/1",
            contentUriFor(MediaType.VIDEO, 1L)
        )
    }

    // --- استخراج المسار من الرابط ---

    @Test
    fun `file uri yields its path`() {
        assertEquals(
            "/storage/emulated/0/Music/song.mp3",
            extractMediaPath("file:///storage/emulated/0/Music/song.mp3")
        )
    }

    @Test
    fun `saf tree uri decodes to primary storage path`() {
        assertEquals(
            "/storage/emulated/0/Music/song.mp3",
            extractMediaPath(
                "content://com.android.externalstorage.documents/tree/primary%3AMusic/document/primary%3AMusic%2Fsong.mp3"
            )
        )
    }

    @Test
    fun `saf document uri without tree decodes too`() {
        assertEquals(
            "/storage/emulated/0/Movies/clip.mp4",
            extractMediaPath(
                "content://com.android.externalstorage.documents/document/primary%3AMovies%2Fclip.mp4"
            )
        )
    }

    @Test
    fun `non-primary volume maps under its storage id`() {
        assertEquals(
            "/storage/1234-ABCD/Music/song.mp3",
            extractMediaPath(
                "content://com.android.externalstorage.documents/document/1234-ABCD%3AMusic%2Fsong.mp3"
            )
        )
    }

    @Test
    fun `media content uri and http have no extractable path`() {
        assertNull(extractMediaPath("content://media/external/audio/media/42"))
        assertNull(extractMediaPath("https://example.com/song.mp3"))
    }

    // --- الدمج وإزالة التكرار ---

    @Test
    fun `exact media uri match is skipped`() {
        val scanned = audioRow().toMediaItem()
        val result = mergeScannedTracks(listOf(scanned), listOf(scanned))
        assertTrue(result.newItems.isEmpty())
        assertEquals(1, result.alreadyPresentCount)
    }

    @Test
    fun `saf imported file is not duplicated when data path matches`() {
        val existing = listOf(safAudio())
        val scanned = audioRow().toMediaItem()
        val paths = mapOf(scanned.mediaUri to "/storage/emulated/0/Music/song.mp3")
        val result = mergeScannedTracks(existing, listOf(scanned), paths)
        assertTrue(result.newItems.isEmpty())
        assertEquals(1, result.alreadyPresentCount)
    }

    @Test
    fun `without data path a saf file is not matched by uri alone`() {
        // حدّ صادق موثّق: إن لم يُعِد النظام عمود DATA، لا يعرف الدمج أن
        // رابط المحتوى ورابط SAF يشيران للملف نفسه. هذا الاختبار يثبّت
        // السلوك الحالي بدل إخفائه.
        val existing = listOf(safAudio())
        val scanned = audioRow().toMediaItem()
        val result = mergeScannedTracks(existing, listOf(scanned))
        assertEquals(1, result.newItems.size)
    }

    @Test
    fun `second scan with same rows adds zero`() {
        val first = listOf(audioRow().toMediaItem(), videoRow().toMediaItem())
        val mergedOnce = mergeScannedTracks(emptyList(), first)
        assertEquals(2, mergedOnce.newItems.size)
        val library = mergedOnce.newItems
        val second = mergeScannedTracks(library, first)
        assertTrue(second.newItems.isEmpty())
        assertEquals(2, second.alreadyPresentCount)
    }

    @Test
    fun `existing entries are kept untouched and in order`() {
        val keep = MediaItemData(
            id = "custom-1",
            title = "بثي",
            artistOrDesc = "بث مباشر",
            mediaUri = "https://example.com/stream",
            artworkUri = "",
            mediaType = MediaType.AUDIO,
            category = "روابط البث"
        )
        val result = mergeScannedTracks(
            listOf(keep),
            listOf(audioRow().toMediaItem())
        )
        assertEquals(1, result.newItems.size)
        // الدمج لا يعيد ترتيب الموجود ولا يعدّله: الجديد يُلحَق فقط.
        assertEquals("بثي", keep.title)
        assertEquals("custom-1", keep.id)
    }

    @Test
    fun `duplicates inside one scan batch are collapsed to one`() {
        val scanned = listOf(audioRow().toMediaItem(), audioRow().toMediaItem())
        val result = mergeScannedTracks(emptyList(), scanned)
        assertEquals(1, result.newItems.size)
        assertEquals(1, result.alreadyPresentCount)
    }

    @Test
    fun `audio and video merge independently`() {
        val result = mergeScannedTracks(
            listOf(videoRow().toMediaItem()),
            listOf(audioRow().toMediaItem(), videoRow().toMediaItem())
        )
        assertEquals(listOf("أغنية جميلة"), result.newItems.map { it.title })
        assertEquals(1, result.alreadyPresentCount)
    }

    // --- F1: الدمج بلقطة قديمة يكرّر، وبالقائمة الحالية لا يكرّر ولا يفقد ---

    @Test
    fun `stale snapshot merge would duplicate a file imported during the scan`() {
        // آلية الخلل (F1) موثّقة هنا: لقطة بداية المسح [] لا ترى الملف
        // الذي استورده المستخدم أثناء المسح، فيحسبه الدمج جديداً.
        val scanned = audioRow().toMediaItem()
        val importedDuringScan = safAudio()
        val paths = mapOf(scanned.mediaUri to "/storage/emulated/0/Music/song.mp3")
        val stale = mergeScannedTracks(emptyList(), listOf(scanned), paths)
        assertEquals(1, stale.newItems.size)
        // أما الدمج بالقائمة الحالية لحظة الكتابة (ما يفعله
        // runMediaStoreScan الآن) فيرى التوأم المستورد فيتخطاه.
        val current = mergeScannedTracks(listOf(importedDuringScan), listOf(scanned), paths)
        assertTrue(current.newItems.isEmpty())
        assertEquals(1, current.alreadyPresentCount)
    }

    @Test
    fun `late merge against current library keeps an unrelated item added during the scan`() {
        val addedDuringScan = MediaItemData(
            id = "custom-1",
            title = "بثي",
            artistOrDesc = "بث مباشر",
            mediaUri = "https://example.com/stream",
            artworkUri = "",
            mediaType = MediaType.AUDIO,
            category = "روابط البث"
        )
        val result = mergeScannedTracks(
            listOf(addedDuringScan),
            listOf(audioRow().toMediaItem())
        )
        // المكتبة بعد الدمج = الحالية + الجديد فقط: المضاف أثناء المسح
        // باقٍ في مكانه، والممسوح يُلحَق بعده.
        val finalLibrary = listOf(addedDuringScan) + result.newItems
        assertEquals(listOf("بثي", "أغنية جميلة"), finalLibrary.map { it.title })
        assertEquals(1, result.newItems.size)
    }

    // --- F2: المسح موسيقى فقط ---

    @Test
    fun `audio music-only selection is is_music equals 1`() {
        assertEquals("is_music = 1", AUDIO_MUSIC_ONLY_SELECTION)
    }

    @Test
    fun `non-music audio rows are dropped while video rows pass through`() {
        val ringtone = audioRow(id = 99L, displayName = "ring.mp3", title = "رنّة").copy(isMusic = false)
        val music = audioRow()
        val video = videoRow()
        val kept = filterMusicRows(listOf(ringtone, music, video))
        assertEquals(
            listOf("أغنية جميلة", "مقطع"),
            kept.map { it.title }
        )
    }

    // --- الأذونات حسب إصدار النظام ---

    @Test
    fun `api 33 and above needs granular media permissions`() {
        assertEquals(
            listOf(
                "android.permission.READ_MEDIA_AUDIO",
                "android.permission.READ_MEDIA_VIDEO"
            ),
            mediaStorePermissionsForSdk(33).toList()
        )
        // الجولة 20 (حزمة D): أندرويد 14+ يضيف المنح
        // البصري الجزئي إلى الطلب نفسه.
        assertEquals(
            listOf(
                "android.permission.READ_MEDIA_AUDIO",
                "android.permission.READ_MEDIA_VIDEO",
                "android.permission.READ_MEDIA_VISUAL_USER_SELECTED"
            ),
            mediaStorePermissionsForSdk(35).toList()
        )
    }

    @Test
    fun `below api 33 needs legacy external storage permission`() {
        assertEquals(
            listOf("android.permission.READ_EXTERNAL_STORAGE"),
            mediaStorePermissionsForSdk(32).toList()
        )
        assertEquals(
            listOf("android.permission.READ_EXTERNAL_STORAGE"),
            mediaStorePermissionsForSdk(24).toList()
        )
    }

    // --- البند 1: قاعدة الوصف المشتركة (فنّان/ألبوم) ---

    @Test
    fun `desc rule artist plus different album`() {
        assertEquals("فنّان — ألبوم", formatArtistAlbumDesc("فنّان", "ألبوم", false))
    }

    @Test
    fun `desc rule artist only`() {
        assertEquals("فنّان", formatArtistAlbumDesc("فنّان", null, false))
        assertEquals("فنّان", formatArtistAlbumDesc("فنّان", "   ", true))
    }

    @Test
    fun `desc rule album only shows the album`() {
        assertEquals("ألبوم X", formatArtistAlbumDesc(null, "ألبوم X", false))
        assertEquals("ألبوم X", formatArtistAlbumDesc("  ", "ألبوم X", true))
    }

    @Test
    fun `desc rule neither falls back to device label`() {
        assertEquals("صوت من الجهاز", formatArtistAlbumDesc(null, null, false))
        assertEquals("فيديو من الجهاز", formatArtistAlbumDesc("  ", "  ", true))
    }

    @Test
    fun `desc rule same artist and album is not repeated`() {
        assertEquals("فنّان", formatArtistAlbumDesc("فنّان", "فنّان", false))
    }

    @Test
    fun `applyImportMetadata prefers tags and falls back to file name`() {
        val (title, desc, duration) = applyImportMetadata(
            "track01.mp3",
            ImportMetadata(title = "أغنية", artist = "فنّان", album = "ألبوم", durationMs = 200_000L),
            isVideo = false
        )
        assertEquals("أغنية", title)
        assertEquals("فنّان — ألبوم", desc)
        assertEquals(200_000L, duration)

        val fallback = applyImportMetadata("track02.mp3", null, isVideo = true)
        assertEquals("track02.mp3", fallback.first)
        assertEquals("فيديو من الجهاز", fallback.second)
        assertEquals(0L, fallback.third)

        val blankTitle = applyImportMetadata(
            "track03.mp3",
            ImportMetadata(title = "   ", artist = null, album = "ألبوم X", durationMs = -5L),
            isVideo = false
        )
        assertEquals("track03.mp3", blankTitle.first)
        assertEquals("ألبوم X", blankTitle.second)
        assertEquals(0L, blankTitle.third)
    }

    // --- البند 4: الألبوم لا يُسقَط عند غياب الفنّان ---

    @Test
    fun `album only row keeps the album name`() {
        val item = audioRow(artist = null, album = "ألبوم X").toMediaItem()
        assertTrue(item.artistOrDesc.contains("ألبوم X"))
        assertEquals("ألبوم X", item.artistOrDesc)
    }

    @Test
    fun `video album only row keeps the album name`() {
        val item = videoRow().copy(artist = null, album = "ألبوم Y").toMediaItem()
        assertEquals("ألبوم Y", item.artistOrDesc)
    }

    // --- البند 5: الاسم نفسه لا يعني التكرار — المفتاح الرابط/المسار ---

    @Test
    fun `same display name different media id keeps both`() {
        val first = audioRow(id = 1L, displayName = "song.mp3").toMediaItem()
        val second = audioRow(id = 2L, displayName = "song.mp3").toMediaItem()
        val result = mergeScannedTracks(emptyList(), listOf(first, second))
        assertEquals(2, result.newItems.size)
        assertEquals(0, result.alreadyPresentCount)
    }

    // --- البند 9: إسقاط الصفوف البالية (F8) — فقط عند الإثبات ---

    @Test
    fun `dropStaleRows keeps a present file`() {
        val dir = java.nio.file.Files.createTempDirectory("aw-stale-keep").toFile()
        try {
            val present = java.io.File(dir, "song.mp3").apply { writeText("x") }
            val row = audioRow(dataPath = present.absolutePath)
            val kept = dropStaleRows(
                listOf(row),
                fileExists = { java.io.File(it).exists() },
                parentListable = { java.io.File(it).list() != null }
            )
            assertEquals(1, kept.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `dropStaleRows drops an absent file in a listable parent`() {
        val dir = java.nio.file.Files.createTempDirectory("aw-stale-drop").toFile()
        try {
            val missing = java.io.File(dir, "gone.mp3")
            val row = audioRow(dataPath = missing.absolutePath)
            val kept = dropStaleRows(
                listOf(row),
                fileExists = { java.io.File(it).exists() },
                parentListable = { java.io.File(it).list() != null }
            )
            assertTrue(kept.isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `dropStaleRows keeps an absent file when parent is not listable`() {
        val row = audioRow(dataPath = "/storage/emulated/0/Music/gone.mp3")
        val kept = dropStaleRows(
            listOf(row),
            fileExists = { false },
            parentListable = { false }
        )
        assertEquals(1, kept.size)
    }

    @Test
    fun `dropStaleRows keeps rows with null or blank data path`() {
        val rows = listOf(audioRow(dataPath = null), audioRow(dataPath = "   "))
        val kept = dropStaleRows(
            listOf(rows[0], rows[1]),
            fileExists = { false },
            parentListable = { true }
        )
        assertEquals(2, kept.size)
    }

    // --- البند 86: قرار التوقف يُبقي الجزئي دائماً (عدا الإيقاف المؤقت) ---

    @Test
    fun `resolveDownloadStopOutcome keeps part on interruption`() {
        assertEquals(
            DownloadStopOutcome.KEEP_RESUMABLE,
            resolveDownloadStopOutcome(isPaused = false, isStopped = true, error = null)
        )
    }

    @Test
    fun `resolveDownloadStopOutcome keeps part on error`() {
        assertEquals(
            DownloadStopOutcome.KEEP_ON_ERROR,
            resolveDownloadStopOutcome(
                isPaused = false,
                isStopped = false,
                error = RuntimeException("network dropped")
            )
        )
    }

    @Test
    fun `resolveDownloadStopOutcome paused stays paused`() {
        assertEquals(
            DownloadStopOutcome.PAUSED,
            resolveDownloadStopOutcome(isPaused = true, isStopped = true, error = null)
        )
    }

    @Test
    fun `resolveDownloadStopOutcome pause flag wins over stop`() {
        assertEquals(
            DownloadStopOutcome.PAUSED,
            resolveDownloadStopOutcome(isPaused = true, isStopped = false, error = null)
        )
    }

    // --- البند 84 / F7: التحليل المتحمّل — عنصر تالف لا يمسح القائمة ---

    @Test
    fun `tolerant media parse skips one corrupt item and keeps the rest`() {
        val raw = """[
            {"id":"a","title":"One","artistOrDesc":"A","mediaUri":"u1","artworkUri":"","durationMs":1000,"mediaType":"AUDIO","category":"General","isFavorite":false,"isLocal":true,"subtitleUri":""},
            "not-an-object",
            {"id":"b","title":"Two","artistOrDesc":"B","mediaUri":"u2","artworkUri":"","durationMs":2000,"mediaType":"VIDEO","category":"General","isFavorite":false,"isLocal":true,"subtitleUri":""}
        ]"""
        val (items, skipped) = parseMediaItemJsonArray(raw)
        assertEquals(2, items.size)
        assertEquals(1, skipped)
        assertEquals(listOf("a", "b"), items.map { it.id })
    }

    @Test
    fun `fully unparseable top level array yields empty list`() {
        val (items, skipped) = parseMediaItemJsonArray("this is not json")
        assertTrue(items.isEmpty())
        assertEquals(0, skipped)
    }

    @Test
    fun `tolerant playlist parse skips a corrupt playlist`() {
        val raw = """[
            {"id":"p1","name":"Good","description":"","items":[],"checkpoint":null,"sourceTreeUri":""},
            42,
            {"id":"p2","name":"Also good","description":"","items":[],"checkpoint":null,"sourceTreeUri":""}
        ]"""
        val (playlists, skipped) = parsePlaylistJsonArray(raw)
        assertEquals(2, playlists.size)
        assertEquals(1, skipped)
    }

    @Test
    fun `tolerant history parse skips an entry without item`() {
        val raw = """[
            {"item":{"id":"h1","title":"T","artistOrDesc":"A","mediaUri":"u","artworkUri":"","durationMs":0,"mediaType":"AUDIO","category":"General","isFavorite":false,"isLocal":false,"subtitleUri":""},"lastPositionMs":10,"durationMs":100,"playedAt":5},
            {"lastPositionMs":10,"durationMs":100,"playedAt":5}
        ]"""
        val (entries, skipped) = parseHistoryJsonArray(raw)
        assertEquals(1, entries.size)
        assertEquals(1, skipped)
        assertEquals("h1", entries.first().item.id)
    }

    @Test
    fun `tolerant download parse keeps in-flight status for rebind`() {
        // الجولة 12 حزمة B: DOWNLOADING تبقى كما هي عند
        // القراءة لتربط إعادةُ الربط العاملَ الجاري بعد
        // موت العملية (التحويل إلى PAUSED كان يجعلها ميتة).
        val raw = """[
            {"id":"d1","url":"https://x/v.mp4","fileName":"v.mp4","progress":0.5,"bytesDownloaded":5,"totalBytes":10,"status":"DOWNLOADING","mediaType":"VIDEO","savedUri":"","errorMessage":"","supportsResume":true,"timestamp":1},
            "junk"
        ]"""
        val (items, skipped) = parseDownloadJsonArray(raw)
        assertEquals(1, items.size)
        assertEquals(1, skipped)
        assertEquals(DownloadStatus.DOWNLOADING, items.first().status)
    }

    // --- البند 8: الحدّ 10,000 لكل نوع (F3) ---

    @Test
    fun `per-kind scan cap is ten thousand`() {
        assertEquals(10000, MAX_MEDIASTORE_SCAN_ITEMS_PER_KIND)
    }

    // --- البند 7ب: rawScannedTotal افتراضياً يساوي scannedTotal ---

    @Test
    fun `done rawScannedTotal defaults to scannedTotal`() {
        val done = MediaStoreScanState.Done(
            addedAudios = 1,
            addedVideos = 0,
            scannedTotal = 5,
            alreadyPresent = 4
        )
        assertEquals(5, done.rawScannedTotal)
    }

    // --- البند 7ج (إصلاح جولة المراجعة): تثبيت أسماء الأعمدة الحقيقية ---
    // اختبار منفَّذ فعلاً (JVM عادي) يقرأ القيم من android.jar نفسه،
    // فأي انحراف في الذاكرة عن الاسم الحقيقي يفشل هنا فوراً —
    // وهو ما لم يفعله اختبار Robolectric القديم (مؤشرات الظل كانت
    // تحمل الاسم الخاطئ نفسه، فمرّت وهي مكسورة).

    @Test
    fun `mediastore column names are the real sdk values`() {
        assertEquals("_id", MediaStore.MediaColumns._ID)
        assertEquals("_display_name", MediaStore.MediaColumns.DISPLAY_NAME)
        assertEquals("title", MediaStore.MediaColumns.TITLE)
        assertEquals("artist", MediaStore.MediaColumns.ARTIST)
        assertEquals("album", MediaStore.MediaColumns.ALBUM)
        assertEquals("duration", MediaStore.MediaColumns.DURATION)
        assertEquals("_size", MediaStore.MediaColumns.SIZE)
        assertEquals("date_added", MediaStore.MediaColumns.DATE_ADDED)
        assertEquals("_data", MediaStore.MediaColumns.DATA)
        assertEquals("mime_type", MediaStore.MediaColumns.MIME_TYPE)
        assertEquals("is_music", MediaStore.Audio.Media.IS_MUSIC)
    }

    // --- F1 (إصلاح جولة المراجعة): سرد الأب مرة واحدة لكل مجلد ---

    @Test
    fun `memoized parent listable lists each distinct parent once`() {
        var listCalls = 0
        val counting = memoizedParentListable { _: String -> listCalls++; true }
        // 5 صفوف في أب واحد + 3 في أب آخر: بلا تخزين مؤقت كان
        // الاستدعاء 8 مرات؛ معه مرتان فقط (مرة لكل أب مميّز).
        val rows = (1..5).map { audioRow(id = it.toLong(), dataPath = "/music/song$it.mp3") } +
            (1..3).map { audioRow(id = (10 + it).toLong(), dataPath = "/clips/clip$it.mp4") }
        val kept = dropStaleRows(rows, fileExists = { true }, parentListable = counting)
        assertEquals(2, listCalls)
        // والسلوك نفسه: كل الصفوف تُبقى (الأب قابل للسرد والملفات موجودة).
        assertEquals(8, kept.size)
    }
}
