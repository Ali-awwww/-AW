package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 12 حزمة A (P0): بوابة المنصات الخمس، استئناف
 * إنستغرام/تيك توك، استدعاء ذاتي في تسجيل الفصل/الدمج،
 * وتصنيف زرّي الفيديو/الصوت. دروز نقية بلا شبكة/Android.
 */
class ContinuousRound12aTest {

    // --- 1) بوابة startDownload: ملف مستخرَج يبدأ، صفحة تُرفَض ---

    @Test
    fun `extracted media urls of five platforms pass the gate`() {
        // Google Drive: نقطة التنزيل التي يبنيها المستخرج.
        assertTrue(
            isExtractedPlatformMediaUrl(
                googleDriveDownloadUrl("1AbC_dEfGhIjKlMnOpQrStUv")
            )
        )
        // Dropbox: رابط مباشر dl=1 ومضيف المحتوى.
        assertTrue(
            isExtractedPlatformMediaUrl(
                "https://www.dropbox.com/scl/fi/abc123/lecture.mp4" +
                    "?rlkey=xyz&dl=1"
            )
        )
        assertTrue(
            isExtractedPlatformMediaUrl(
                "https://dl.dropboxusercontent.com/scl/fi/abc123/" +
                    "lecture.mp4?rlkey=xyz"
            )
        )
        // Archive.org: ملف فيديو وصوت تحت /download/.
        assertTrue(
            isExtractedPlatformMediaUrl(
                "https://archive.org/download/BigBuckBunny_124/" +
                    "bbb_1080p.mp4"
            )
        )
        assertTrue(
            isExtractedPlatformMediaUrl(
                "https://archive.org/download/item/lecture.mp3"
            )
        )
        // Streamable: CDN فرعي بملف mp4 موقّع.
        assertTrue(
            isExtractedPlatformMediaUrl(
                "https://cdn-cf-east.streamable.com/video/mp4/" +
                    "abc123.mp4?Expires=1&Signature=x"
            )
        )
        // Reddit: ملف فيديو وصوت DASH على v.redd.it.
        assertTrue(
            isExtractedPlatformMediaUrl(
                "https://v.redd.it/fko4j44oa9g81/CMAF_720.mp4"
            )
        )
        assertTrue(
            isExtractedPlatformMediaUrl(
                "https://v.redd.it/fko4j44oa9g81/CMAF_AUDIO_128.mp4"
            )
        )
        // كلها مصنَّفة منصات أصلاً — هذا سبب كسر البوابة.
        assertEquals(
            "Google Drive",
            detectExternalPlatform(
                googleDriveDownloadUrl("1AbC_dEfGhIjKlMnOpQrStUv")
            )
        )
        assertEquals(
            "Reddit",
            detectExternalPlatform(
                "https://v.redd.it/fko4j44oa9g81/CMAF_720.mp4"
            )
        )
    }

    @Test
    fun `platform pages and unsafe shapes stay rejected`() {
        // صفحات المنصات الخمس نفسها لا تمرّ.
        assertFalse(
            isExtractedPlatformMediaUrl(
                "https://drive.google.com/file/d/" +
                    "1AbC_dEfGhIjKlMnOpQrStUv/view"
            )
        )
        assertFalse(
            isExtractedPlatformMediaUrl(
                "https://www.dropbox.com/scl/fi/abc123/lecture.mp4" +
                    "?rlkey=xyz&dl=0"
            )
        )
        assertFalse(
            isExtractedPlatformMediaUrl(
                "https://www.dropbox.com/scl/fo/abc123/folder?dl=1"
            )
        )
        assertFalse(
            isExtractedPlatformMediaUrl(
                "https://archive.org/details/BigBuckBunny_124"
            )
        )
        assertFalse(
            isExtractedPlatformMediaUrl(
                "https://archive.org/download/item/readme.txt"
            )
        )
        assertFalse(
            isExtractedPlatformMediaUrl("https://streamable.com/7d2df")
        )
        assertFalse(
            isExtractedPlatformMediaUrl(
                "https://api.streamable.com/videos/7d2df"
            )
        )
        assertFalse(
            isExtractedPlatformMediaUrl(
                "https://www.reddit.com/r/videos/comments/abc123/title/"
            )
        )
        assertFalse(
            isExtractedPlatformMediaUrl("https://redd.it/abc123")
        )
        assertFalse(
            isExtractedPlatformMediaUrl(
                "https://v.redd.it/fko4j44oa9g81/DASHPlaylist.mpd"
            )
        )
        // http ومضيفات مزيفة وحيلة معلومات المستخدم لا تمرّ.
        assertFalse(
            isExtractedPlatformMediaUrl(
                "http://archive.org/download/item/movie.mp4"
            )
        )
        assertFalse(
            isExtractedPlatformMediaUrl(
                "https://archive.org.evil.com/download/item/movie.mp4"
            )
        )
        assertFalse(
            isExtractedPlatformMediaUrl(
                "https://cdn.streamable.com.evil.com/movie.mp4"
            )
        )
        assertFalse(
            isExtractedPlatformMediaUrl(
                "https://v.redd.it.evil.com/abc/movie.mp4"
            )
        )
        assertFalse(
            isExtractedPlatformMediaUrl(
                "https://drive.usercontent.google.com@evil.com/" +
                    "download?id=1AbC_dEfGhIjKlMnOpQrStUv" +
                    "&export=download"
            )
        )
        assertFalse(
            isExtractedPlatformMediaUrl(
                "https://www.dropbox.com.evil.com/scl/fi/x/y.mp4?dl=1"
            )
        )
        // Drive بلا export=download أو بمعرّف قصير لا يمرّ.
        assertFalse(
            isExtractedPlatformMediaUrl(
                "https://drive.usercontent.google.com/download" +
                    "?id=1AbC_dEfGhIjKlMnOpQrStUv"
            )
        )
        assertFalse(
            isExtractedPlatformMediaUrl(
                "https://drive.usercontent.google.com/download" +
                    "?id=short&export=download"
            )
        )
    }

    @Test
    fun `streamable protocol relative file url is normalized`() {
        val outcome = parseStreamableVideo(
            """{"title":"x","files":{"mp4":{"url":""" +
                """"//cdn-cf-east.streamable.com/video/mp4/a.mp4",""" +
                """"height":720,"size":123}}}"""
        )
        val resolved = outcome as PlatformMediaOutcome.Resolved
        assertEquals(
            "https://cdn-cf-east.streamable.com/video/mp4/a.mp4",
            resolved.options.single().url
        )
        assertTrue(
            isExtractedPlatformMediaUrl(resolved.options.single().url)
        )
        assertEquals(
            "https://cdn.streamable.com/a.mp4",
            normalizeStreamableFileUrl("http://cdn.streamable.com/a.mp4")
        )
    }

    // --- 2) استئناف إنستغرام/تيك توك عبر الموزّع العام ---

    @Test
    fun `instagram and tiktok outcomes map to platform outcome`() {
        val option = ResolvedMediaOption(
            FacebookVideoQuality.HD,
            "https://scontent.cdninstagram.com/v/123.mp4"
        )
        val ig = instagramOutcomeToPlatform(
            InstagramPageOutcome.Resolved(
                listOf(option), "عنوان", "channel", "https://x/y.jpg"
            )
        ) as PlatformMediaOutcome.Resolved
        assertEquals(listOf(option), ig.options)
        assertEquals("channel", ig.author)
        assertEquals("https://x/y.jpg", ig.thumbnailUrl)

        val ttOption = ResolvedMediaOption(
            FacebookVideoQuality.HD,
            "https://v16-webapp-prime.tiktok.com/video/tos/1/play.mp4"
        )
        val tt = tikTokOutcomeToPlatform(
            TikTokPageOutcome.Resolved(
                listOf(ttOption), "عنوان", "user", null
            )
        ) as PlatformMediaOutcome.Resolved
        assertEquals(listOf(ttOption), tt.options)
        assertEquals("user", tt.author)

        // الفشل مصنَّف بصدق لا NO_VIDEO_FOUND دائماً.
        assertEquals(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE,
            (instagramOutcomeToPlatform(
                InstagramPageOutcome.Failed(
                    InstagramFailureKind.LOGIN_WALL_OR_PRIVATE
                )
            ) as PlatformMediaOutcome.Failed).kind
        )
        assertEquals(
            PlatformFailureKind.NETWORK_FAILURE,
            (tikTokOutcomeToPlatform(
                TikTokPageOutcome.Failed(
                    TikTokFailureKind.NETWORK_FAILURE
                )
            ) as PlatformMediaOutcome.Failed).kind
        )
        assertEquals(
            PlatformFailureKind.PLATFORM_BLOCKED,
            (tikTokOutcomeToPlatform(
                TikTokPageOutcome.Failed(
                    TikTokFailureKind.TIKTOK_BLOCKED
                )
            ) as PlatformMediaOutcome.Failed).kind
        )
        // المنصتان مسجّلتان فيصل إليهما مسار الاستئناف العام.
        assertTrue(hasRegisteredExtractor("Instagram"))
        assertTrue(hasRegisteredExtractor("TikTok"))
    }

    // --- 3) تسجيل الفصل/الدمج بلا استدعاء ذاتي ---

    @Test
    fun `pending audio work registry registers and consumes`() {
        val registry = PendingAudioWorkRegistry()
        registry.registerSplit("dl1", "lecture.m4a")
        registry.registerMux("dl2", "https://v.redd.it/x/audio.mp4")
        var cleared = 0
        assertEquals(
            "lecture.m4a",
            registry.consumeSplit("dl1", { null }, { cleared++ })
        )
        assertEquals(
            "https://v.redd.it/x/audio.mp4",
            registry.consumeMux("dl2", { null }, { cleared++ })
        )
        assertEquals(2, cleared)
        // استهلاك ثانٍ بلا محفوظ → null، والمحفوظ يُقرأ عند
        // غياب الذاكرة (موت العملية) ثم يُمسَح.
        assertNull(registry.consumeSplit("dl1", { null }, {}))
        assertEquals(
            "saved.m4a",
            registry.consumeSplit("dl9", { "saved.m4a" }, {})
        )
        // إعادة التسجيل تستبدل لا تتراكم.
        registry.registerSplit("dl3", "a.m4a")
        registry.registerSplit("dl3", "b.m4a")
        assertEquals("b.m4a", registry.consumeSplit("dl3", { null }, {}))
    }

    // --- 4) زرّا الفيديو/الصوت لا يصنّفان خطأً ---

    private fun videoOption(
        url: String,
        quality: FacebookVideoQuality = FacebookVideoQuality.SD,
        size: Long = -1L,
        audioUrl: String? = null
    ) = ResolvedMediaOption(
        quality, url, size,
        audioUrl = audioUrl,
        needsAudioMux = audioUrl != null
    )

    @Test
    fun `audio button splits video instead of classifying it audio`() {
        val options = listOf(
            videoOption("https://video.twimg.com/x/b.mp4",
                FacebookVideoQuality.HD, 900),
            videoOption("https://video.twimg.com/x/a.mp4",
                FacebookVideoQuality.SD, 400)
        )
        val choice = audioDownloadChoice(options)
            as DownloadKindChoice.Available
        // أصغر مصدر (SD) مع فصل صوت مسجَّل — لا فيديو في الصوت.
        assertEquals("https://video.twimg.com/x/a.mp4", choice.url)
        assertTrue(choice.needsAudioSplit)
        // بلا امتداد (تيك توك/Drive) قابل للفصل أيضاً.
        val noExt = audioDownloadChoice(
            listOf(videoOption("https://v16.tiktokcdn.com/video/tos/1/?a=1"))
        ) as DownloadKindChoice.Available
        assertTrue(noExt.needsAudioSplit)
    }

    @Test
    fun `audio button prefers explicit audio and dash audio`() {
        val audioOnly = ResolvedMediaOption(
            FacebookVideoQuality.AUDIO_ONLY,
            "https://rr.googlevideo.com/a140", 246_201
        )
        val withAudio = audioDownloadChoice(
            listOf(
                videoOption("https://rr.googlevideo.com/v360"),
                audioOnly
            )
        ) as DownloadKindChoice.Available
        assertEquals(audioOnly.url, withAudio.url)
        assertFalse(withAudio.needsAudioSplit)

        // ريديت: صوت DASH المنفصل وحده، بلا تنزيل فيديو أخرس.
        val dash = audioDownloadChoice(
            listOf(
                videoOption(
                    "https://v.redd.it/x/CMAF_720.mp4",
                    FacebookVideoQuality.P720, 5_000,
                    audioUrl = "https://v.redd.it/x/CMAF_AUDIO_128.mp4"
                )
            )
        ) as DownloadKindChoice.Available
        assertEquals("https://v.redd.it/x/CMAF_AUDIO_128.mp4", dash.url)
        assertFalse(dash.needsAudioSplit)
        assertEquals(-1L, dash.sizeBytes)
    }

    @Test
    fun `video button refuses audio only options honestly`() {
        val audioOnly = listOf(
            ResolvedMediaOption(
                FacebookVideoQuality.AUDIO_ONLY,
                "https://cf-media.sndcdn.com/track.m3u8"
            )
        )
        val choice = videoDownloadChoice(audioOnly)
        assertTrue(choice is DownloadKindChoice.Unavailable)
        assertEquals(
            NO_VIDEO_OPTION_NOTE,
            (choice as DownloadKindChoice.Unavailable).reason
        )
        // صورة إنستغرام ليست فيديو ولا صوتاً.
        val image = listOf(
            videoOption("https://scontent.cdninstagram.com/p.jpg")
        )
        assertTrue(
            videoDownloadChoice(image)
                is DownloadKindChoice.Unavailable
        )
        assertTrue(
            audioDownloadChoice(image)
                is DownloadKindChoice.Unavailable
        )
        // HLS وحده: فيديو متاح، صوت غير قابل للفصل بصدق.
        val hls = listOf(
            videoOption("https://cdn.example.com/master.m3u8",
                FacebookVideoQuality.HD)
        )
        assertTrue(
            videoDownloadChoice(hls) is DownloadKindChoice.Available
        )
        assertEquals(
            NO_AUDIO_OPTION_NOTE,
            (audioDownloadChoice(hls)
                as DownloadKindChoice.Unavailable).reason
        )
        // المختار صوتاً وزر الفيديو يأخذ خيار فيديو لا المختار.
        val mixed = listOf(
            ResolvedMediaOption(
                FacebookVideoQuality.AUDIO_ONLY,
                "https://rr.googlevideo.com/a140"
            ),
            videoOption("https://rr.googlevideo.com/v360")
        )
        val video = videoDownloadChoice(mixed, mixed.first())
            as DownloadKindChoice.Available
        assertEquals("https://rr.googlevideo.com/v360", video.url)
    }

    @Test
    fun `direct link kinds are not misclassified`() {
        val audio = directDownloadKindAvailability(
            "https://example.com/lecture.mp3",
            MediaType.AUDIO, "audio/mpeg"
        )
        assertFalse(audio.video)
        assertTrue(audio.audio)
        assertFalse(audio.audioNeedsSplit)
        assertEquals(NO_VIDEO_OPTION_NOTE, audio.note)

        val mp4 = directDownloadKindAvailability(
            "https://example.com/movie.mp4",
            MediaType.VIDEO, "video/mp4"
        )
        assertTrue(mp4.video)
        assertTrue(mp4.audio)
        assertTrue(mp4.audioNeedsSplit)
        assertNull(mp4.note)

        val webm = directDownloadKindAvailability(
            "https://example.com/movie.webm",
            MediaType.VIDEO, "video/webm"
        )
        assertTrue(webm.video)
        assertFalse(webm.audio)
        assertEquals(NO_AUDIO_OPTION_NOTE, webm.note)

        // قبل الفحص: الامتداد المعروف يحسم.
        assertFalse(
            uninspectedKindAvailability("https://e.com/a.mp3").video
        )
        assertFalse(
            uninspectedKindAvailability("https://e.com/a.webm").audio
        )
        val unknown = uninspectedKindAvailability(
            "https://www.facebook.com/reel/123/"
        )
        assertTrue(unknown.video && unknown.audio)
    }

    @Test
    fun `resume choice respects item media type`() {
        val options = listOf(
            videoOption("https://rr.googlevideo.com/v360",
                FacebookVideoQuality.P360, 1_000),
            ResolvedMediaOption(
                FacebookVideoQuality.AUDIO_ONLY,
                "https://rr.googlevideo.com/a140", 200
            )
        )
        // عنصر صوتي بلا جزئي: خيار الصوت لا الفيديو الأصغر.
        val audioResume = resumeChoiceForMediaType(
            options, MediaType.AUDIO, totalBytes = 200,
            bytesDownloaded = 0
        ) as GenericResumeChoice.SameFile
        assertEquals(
            FacebookVideoQuality.AUDIO_ONLY, audioResume.option.quality
        )
        // جزئي وحجم مختلف: إعادة بدء بخيار الصوت نفسه.
        val audioRestart = resumeChoiceForMediaType(
            options, MediaType.AUDIO, totalBytes = 999,
            bytesDownloaded = 50
        ) as GenericResumeChoice.Restart
        assertEquals(
            FacebookVideoQuality.AUDIO_ONLY, audioRestart.option.quality
        )
        // عنصر فيديو بخيارات صوت فقط: لا مرشح — فشل صادق.
        assertNull(
            resumeChoiceForMediaType(
                listOf(options[1]), MediaType.VIDEO,
                totalBytes = 200, bytesDownloaded = 0
            )
        )
        // عنصر صوتي لفيديو قابل للفصل: مرشح فيديو للفصل.
        val splitResume = resumeChoiceForMediaType(
            listOf(videoOption("https://e.com/a.mp4",
                FacebookVideoQuality.SD, 400)),
            MediaType.AUDIO, totalBytes = 400, bytesDownloaded = 100
        ) as GenericResumeChoice.SameFile
        assertEquals("https://e.com/a.mp4", splitResume.option.url)
    }

    @Test
    fun `audio split target name replaces video extension`() {
        assertEquals("lecture.m4a", audioSplitTargetName("lecture.mp4"))
        assertEquals("lecture.m4a", audioSplitTargetName("lecture.mov"))
        assertEquals(
            "my.lecture.m4a", audioSplitTargetName("my.lecture.mp4")
        )
        assertEquals("lecture.m4a", audioSplitTargetName("lecture"))
        assertEquals("lecture.m4a", audioOnlyFileName("lecture.mp4"))
        assertEquals("lecture.mp3", audioOnlyFileName("lecture.mp3"))
    }
}
