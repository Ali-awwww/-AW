package com.example.media

import com.example.NotificationEnableAction
import com.example.notificationEnableAction
import com.example.ui.screens.isDownloadableVideoLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 13 حزمة C (تدقيق P1): خطأ تشغيل ظاهر، عنوان
 * فيديو يتبع الطابور، مسح القادم يبقي السابق، منزلقات
 * معادل تتراكم، رقاقة مخصص، بوابة قوائم مدمجة، redd.it،
 * فجوات كشف الروابط وانتحال Pinterest، ذاكرة فحص تُخلى
 * وتُخزَّن بكل مفاتيحها، وزر إشعارات لا يموت. دروز نقية.
 */
class ContinuousRound13cTest {

    private fun item(id: String, type: MediaType) = MediaItemData(
        id = id,
        title = id,
        artistOrDesc = "",
        mediaUri = "https://example.com/$id",
        artworkUri = "",
        mediaType = type
    )

    // --- مسح القادم يبقي السابق والجاري ---

    @Test
    fun `clear upcoming keeps previous and current`() {
        val queue = listOf("a", "b", "c", "d")
        assertEquals(listOf("a", "b"), queueAfterClearUpcoming(queue, 1))
        assertEquals(listOf("a"), queueAfterClearUpcoming(queue, 0))
        assertEquals(queue, queueAfterClearUpcoming(queue, 3))
        assertEquals(queue, queueAfterClearUpcoming(queue, -1))
        assertEquals(queue, queueAfterClearUpcoming(queue, 9))
        assertEquals(
            emptyList<String>(),
            queueAfterClearUpcoming<String>(emptyList(), 0)
        )
    }

    // --- خطأ التشغيل عربي دائماً ---

    @Test
    fun `playback error message is arabic for skip and stop`() {
        assertTrue(playbackErrorMessage(skipped = true).contains("تخطيه"))
        assertTrue(
            playbackErrorMessage(skipped = false).contains("تعذر تشغيل")
        )
    }

    // --- شاشة الفيديو تتبع الجاري ---

    @Test
    fun `video screen item follows queue advance`() {
        val first = item("v1", MediaType.VIDEO)
        val next = item("v2", MediaType.VIDEO)
        val audio = item("a1", MediaType.AUDIO)
        assertEquals(next, videoScreenItem(first, next))
        assertEquals(first, videoScreenItem(first, null))
        assertEquals(first, videoScreenItem(first, audio))
        assertNull(videoScreenItem(null, audio))
    }

    @Test
    fun `video screen closes when queue advances to audio`() {
        val video = item("v1", MediaType.VIDEO)
        assertTrue(
            shouldCloseVideoScreen(video, item("a1", MediaType.AUDIO))
        )
        assertFalse(
            shouldCloseVideoScreen(video, item("v2", MediaType.VIDEO))
        )
        assertFalse(shouldCloseVideoScreen(video, null))
        assertFalse(
            shouldCloseVideoScreen(null, item("a1", MediaType.AUDIO))
        )
    }

    // --- منزلق المعادل يتراكم ولا يبتلع الدلتا ---

    @Test
    fun `equalizer drag accumulates small movements`() {
        // سحب بطيء صاعد بمجموعه يصل +1dB رغم صغر خطواته.
        assertEquals(1, equalizerDragTargetDb(0f, -12f, 200f))
        assertEquals(0, equalizerDragTargetDb(0f, -4f, 200f))
        assertEquals(-3, equalizerDragTargetDb(2f, 50f, 200f))
        assertEquals(10, equalizerDragTargetDb(8f, -200f, 200f))
        assertEquals(-10, equalizerDragTargetDb(-8f, 200f, 200f))
        assertEquals(3, equalizerDragTargetDb(3f, -50f, 0f))
    }

    @Test
    fun `custom preset is not a selectable chip`() {
        assertTrue(selectableEqualizerPresets().none { it.id == "custom" })
        assertTrue(selectableEqualizerPresets().any { it.id == "flat" })
    }

    // --- بوابة القوائم المدمجة والمتزامنة ---

    @Test
    fun `downloads and synced playlists reject manual add and remove`() {
        val downloads = Playlist(
            id = DOWNLOADS_PLAYLIST_ID, name = "التحميلات"
        )
        val synced = Playlist(
            id = "folder1", name = "مجلد",
            sourceTreeUri = "content://tree/x"
        )
        val favorites = Playlist(
            id = FAVORITES_PLAYLIST_ID, name = "المفضلة"
        )
        val normal = Playlist(id = "p1", name = "قائمتي")
        assertFalse(canManuallyAddToPlaylist(downloads))
        assertFalse(canManuallyRemoveFromPlaylist(downloads))
        assertFalse(canManuallyAddToPlaylist(synced))
        assertFalse(canManuallyRemoveFromPlaylist(synced))
        assertTrue(canManuallyAddToPlaylist(favorites))
        assertTrue(canManuallyRemoveFromPlaylist(favorites))
        assertTrue(canManuallyAddToPlaylist(normal))
        assertEquals(
            listOf(favorites, normal),
            addablePlaylists(listOf(downloads, favorites, synced, normal))
        )
        assertTrue(
            manualPlaylistAddRejectionNote(downloads) != null
        )
        assertNull(manualPlaylistAddRejectionNote(normal))
    }

    // --- redd.it منشور لا فيديو ---

    @Test
    fun `redd it is a post embed not a dash video`() {
        assertEquals(
            "https://embed.reddit.com/comments/abc123/",
            redditEmbedUrlForPost("https://redd.it/abc123")
        )
        assertEquals(
            "https://embed.reddit.com/r/videos/comments/abc123/",
            redditEmbedUrlForPost(
                "https://www.reddit.com/r/videos/comments/abc123/title/"
            )
        )
        assertNull(
            redditEmbedUrlForPost("https://v.redd.it/abc123/CMAF_720.mp4")
        )
        assertNull(redditEmbedUrlForPost("https://redd.it/"))
        // ليس قانونياً فيُحلّ توجيهه قبل الاستخراج.
        assertFalse(
            isCanonicalVideoUrl("Reddit", "https://redd.it/abc123")
        )
        assertTrue(
            isCanonicalVideoUrl(
                "Reddit",
                "https://www.reddit.com/r/videos/comments/abc123/"
            )
        )
        assertEquals(
            "Reddit", detectExternalPlatform("https://redd.it/abc123")
        )
    }

    // --- فجوات كشف الروابط وانتحال Pinterest ---

    @Test
    fun `short link hosts are detected as their platforms`() {
        assertEquals(
            "Instagram", detectExternalPlatform("https://ig.me/p/abc/")
        )
        assertEquals(
            "Google Drive",
            detectExternalPlatform(
                "https://docs.google.com/file/d/1AbC_dEfGhIjKlMnOpQrStUv/view"
            )
        )
        assertEquals(
            "LinkedIn", detectExternalPlatform("https://lnkd.in/abc123")
        )
        assertEquals(
            "Kwai", detectExternalPlatform("https://kw.ai/abc123")
        )
    }

    @Test
    fun `drive file id is read from docs google host`() {
        assertEquals(
            "1AbC_dEfGhIjKlMnOpQrStUv",
            extractGoogleDriveFileId(
                "https://docs.google.com/file/d/1AbC_dEfGhIjKlMnOpQrStUv/view"
            )
        )
    }

    @Test
    fun `pinterest evil host is not pinterest`() {
        assertNull(
            detectExternalPlatform("https://pinterest.evil.com/pin/123/")
        )
        assertFalse(isPinterestHost("pinterest.evil.com"))
        assertTrue(isPinterestHost("www.pinterest.com"))
        assertTrue(isPinterestHost("ar.pinterest.com"))
        assertTrue(isPinterestHost("www.pinterest.co.uk"))
        assertTrue(isPinterestHost("pinterest.de"))
        assertEquals(
            "Pinterest",
            detectExternalPlatform("https://www.pinterest.co.uk/pin/123/")
        )
    }

    @Test
    fun `non link text is not a link`() {
        assertFalse(isHttpUrlText("مرحبا بالعالم"))
        assertFalse(isHttpUrlText("www.example.com/video.mp4"))
        assertFalse(isHttpUrlText(""))
        assertTrue(isHttpUrlText(" https://example.com/v.mp4 "))
        assertTrue(isHttpUrlText("HTTP://example.com/v.mp4"))
    }

    // --- امتداد الخيار المحلول من رابطه ---

    @Test
    fun `resolved extension comes from the option url`() {
        assertEquals(
            "webm",
            resolvedMediaExtension(
                "https://archive.org/download/x/movie.webm", false
            )
        )
        assertEquals(
            "mp3",
            resolvedMediaExtension(
                "https://bandcamp.com/track.mp3?token=1", true
            )
        )
        assertEquals(
            "flac",
            resolvedMediaExtension("https://example.com/song.flac", true)
        )
        assertEquals(
            "mp4",
            resolvedMediaExtension("https://cdn.example.com/video", false)
        )
        assertEquals(
            "m4a",
            resolvedMediaExtension("https://cdn.example.com/audio", true)
        )
    }

    // --- ذاكرة الفحص: كل المفاتيح وإخلاء فعلي ---

    private fun inspection(url: String) = LinkInspectionResult(
        url = url,
        isSupportedPlatformPage = false,
        platformName = "YouTube",
        suggestedFileName = "x.mp4",
        mimeType = "video/mp4",
        contentLengthBytes = 10L,
        supportsRange = false,
        detectedMediaType = MediaType.VIDEO
    )

    @Test
    fun `inspection cache hits pasted resolved and origin keys`() {
        val cache = InspectionCache()
        val result = inspection("https://cdn.example.com/v.mp4")
        cache.putAll(
            listOf(
                "https://youtu.be/abc",
                "https://www.youtube.com/watch?v=abc",
                "https://cdn.example.com/v.mp4",
                ""
            ),
            result,
            nowMs = 1_000L
        )
        assertEquals(result, cache.get("https://youtu.be/abc", 2_000L))
        assertEquals(
            result,
            cache.get("https://www.youtube.com/watch?v=abc", 2_000L)
        )
    }

    @Test
    fun `recheck eviction removes every key`() {
        val cache = InspectionCache()
        val result = inspection("https://cdn.example.com/v.mp4")
        cache.putAll(
            listOf("https://youtu.be/abc", "https://cdn.example.com/v.mp4"),
            result,
            nowMs = 1_000L
        )
        cache.remove(
            listOf("https://youtu.be/abc", "https://cdn.example.com/v.mp4")
        )
        assertNull(cache.get("https://youtu.be/abc", 2_000L))
        assertNull(cache.get("https://cdn.example.com/v.mp4", 2_000L))
    }

    // --- زر الإشعارات لا يموت ---

    @Test
    fun `notification enable action never dead ends`() {
        // أول طلب: حوار الإذن.
        assertEquals(
            NotificationEnableAction.REQUEST_PERMISSION,
            notificationEnableAction(
                isTiramisuOrLater = true,
                hasPermission = false,
                notificationsEnabled = false,
                askedBefore = false,
                shouldShowRationale = false
            )
        )
        // رفض مع إمكان إعادة السؤال: حوار من جديد.
        assertEquals(
            NotificationEnableAction.REQUEST_PERMISSION,
            notificationEnableAction(
                isTiramisuOrLater = true,
                hasPermission = false,
                notificationsEnabled = false,
                askedBefore = true,
                shouldShowRationale = true
            )
        )
        // رفض نهائي: إعدادات التطبيق.
        assertEquals(
            NotificationEnableAction.OPEN_APP_NOTIFICATION_SETTINGS,
            notificationEnableAction(
                isTiramisuOrLater = true,
                hasPermission = false,
                notificationsEnabled = false,
                askedBefore = true,
                shouldShowRationale = false
            )
        )
        // قبل Android 13 وإشعارات معطلة: إعدادات التطبيق.
        assertEquals(
            NotificationEnableAction.OPEN_APP_NOTIFICATION_SETTINGS,
            notificationEnableAction(
                isTiramisuOrLater = false,
                hasPermission = true,
                notificationsEnabled = false,
                askedBefore = false,
                shouldShowRationale = false
            )
        )
        // مفعّلة أصلاً: لا شيء.
        assertEquals(
            NotificationEnableAction.NONE,
            notificationEnableAction(
                isTiramisuOrLater = true,
                hasPermission = true,
                notificationsEnabled = true,
                askedBefore = true,
                shouldShowRationale = false
            )
        )
    }

    @Test
    fun `vanished category falls back to all`() {
        val items = listOf(
            item("a", MediaType.AUDIO).copy(category = "محاضرات")
        )
        assertEquals(
            "محاضرات", effectiveLibraryCategory("محاضرات", items)
        )
        assertEquals("All", effectiveLibraryCategory("أغاني", items))
        assertEquals("All", effectiveLibraryCategory("All", items))
        assertEquals(
            "All", effectiveLibraryCategory("محاضرات", emptyList())
        )
    }

    @Test
    fun `queue add toast tells the truth on empty queue`() {
        assertEquals("يُشغَّل الآن", queueAddToast(false, playNext = true))
        assertEquals("يُشغَّل الآن", queueAddToast(false, playNext = false))
        assertEquals(
            "سيتم تشغيله تالياً", queueAddToast(true, playNext = true)
        )
        assertEquals(
            "تمت الإضافة للطابور", queueAddToast(true, playNext = false)
        )
    }

    // --- متصفح التطبيق يكشف كل المنصات ---

    @Test
    fun `in app browser detects every registered platform`() {
        assertTrue(
            isDownloadableVideoLink(
                "https://www.youtube.com/watch?v=dQw4w9WgXcQ"
            )
        )
        assertTrue(
            isDownloadableVideoLink("https://x.com/user/status/123456")
        )
        assertFalse(
            isDownloadableVideoLink("https://www.youtube.com/@channel")
        )
        assertFalse(
            isDownloadableVideoLink("https://pinterest.evil.com/pin/1/")
        )
    }
}
