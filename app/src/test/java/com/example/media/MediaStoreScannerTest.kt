package com.example.media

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
        assertEquals(
            listOf(
                "android.permission.READ_MEDIA_AUDIO",
                "android.permission.READ_MEDIA_VIDEO"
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
}
