package com.example.media

import com.example.ui.screens.downloadCardStatusText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 14 حزمة A (باقي P1 تحميل من التدقيق الشامل):
 * sourceChannel للمنصات العامة، سقف زمني لفحص
 * فيسبوك، إيقاف من إشعار التقدم بعلم صريح، الدمج
 * قبل إعلان الاكتمال (PROCESSING)، كوكيز بصدق،
 * يوتيوب /clip/ والبث، وثغرات HLS. دروز نقية.
 */
class ContinuousRound14aTest {

    // --- 1) sourceChannel للمنصات العامة ---

    @Test
    fun `channel name cleaning accepts author and rejects platform names`() {
        assertEquals("سمير مصطفى", cleanChannelName("  سمير   مصطفى "))
        assertEquals("Some Channel", cleanChannelName("\"Some Channel\""))
        // اسم منصة في og:site_name ليس قناة شخص.
        assertNull(cleanChannelName("Bandcamp"))
        assertNull(cleanChannelName("YouTube"))
        assertNull(cleanChannelName("SoundCloud"))
        assertNull(cleanChannelName(null))
        assertNull(cleanChannelName("https://example.com/x"))
    }

    @Test
    fun `linkedin author comes from og title pattern only`() {
        val html = """
            <html><head>
            <meta property="og:title" content="Ahmad Ali on LinkedIn: محاضرة جديدة">
            </head><body>
            <video data-sources="[{&quot;src&quot;:&quot;https://dms.licdn.com/vid/mp4-720p-30fp/x/0/2?e=1&quot;,&quot;type&quot;:&quot;video/mp4&quot;}]"></video>
            </body></html>
        """.trimIndent()
        val outcome = parseLinkedInPage(html)
        assertTrue(outcome is PlatformMediaOutcome.Resolved)
        assertEquals(
            "Ahmad Ali",
            (outcome as PlatformMediaOutcome.Resolved).author
        )
        // بلا الصيغة لا مؤلف مخترعاً.
        val plain = parseLinkedInPage(
            html.replace(
                "Ahmad Ali on LinkedIn: محاضرة جديدة",
                "محاضرة جديدة"
            )
        ) as PlatformMediaOutcome.Resolved
        assertNull(plain.author)
    }

    // --- 2) سقف زمني لفحص فيسبوك ---

    @Test
    fun `facebook budget timeout is remaining capped per call`() {
        val deadline = 100_000L
        // متبقٍّ كبير: سقف الطلب الواحد 10 ثوانٍ.
        assertEquals(
            FACEBOOK_PAGE_FETCH_TIMEOUT_MS,
            facebookBudgetTimeoutMs(deadline, nowMs = 0L)
        )
        // متبقٍّ صغير: المتبقي نفسه لا 10 ثوانٍ جديدة.
        assertEquals(
            3_000L,
            facebookBudgetTimeoutMs(deadline, nowMs = 97_000L)
        )
        // انتهت الميزانية: صفر/سالب = لا طلب أصلاً.
        assertTrue(facebookBudgetTimeoutMs(deadline, 100_000L) <= 0L)
        assertTrue(facebookBudgetTimeoutMs(deadline, 120_000L) <= 0L)
        // الميزانية الإجمالية محدودة فعلاً.
        assertTrue(FACEBOOK_INSPECT_BUDGET_MS in 10_000L..90_000L)
    }

    @Test
    fun `facebook size probe skips after deadline keeping known size`() {
        val options = listOf(
            ResolvedMediaOption(
                FacebookVideoQuality.SD,
                "https://video.xx.fbcdn.net/a.mp4",
                sizeBytes = 123L
            ),
            ResolvedMediaOption(
                FacebookVideoQuality.HD,
                "https://video.xx.fbcdn.net/b.mp4"
            )
        )
        // موعد نهائي ماضٍ: لا شبكة، المعروف يبقى والمجهول -1.
        val probed = probeFacebookOptionSizes(
            options,
            deadlineMs = System.currentTimeMillis() - 1_000L
        )
        assertEquals(123L, probed[0].sizeBytes)
        assertEquals(-1L, probed[1].sizeBytes)
    }

    // --- 3) إيقاف من إشعار التقدم ---

    @Test
    fun `notification pause uses explicit paused flag and unique work`() {
        assertEquals(
            "${DownloadWorker.PAUSED_FLAG_PREFIX}abc",
            downloadPausedFlagKey("abc")
        )
        assertEquals("dl_abc", downloadUniqueWorkName("abc"))
    }

    // --- 4) الدمج قبل إعلان الاكتمال ---

    @Test
    fun `processing status text announces mux or split not completion`() {
        val video = DownloadItem(
            id = "1", url = "https://example.com/v.mp4",
            fileName = "v.mp4",
            status = DownloadStatus.PROCESSING,
            mediaType = MediaType.VIDEO
        )
        val audio = video.copy(mediaType = MediaType.AUDIO)
        assertTrue(downloadCardStatusText(video, false).contains("دمج الصوت"))
        assertTrue(downloadCardStatusText(audio, false).contains("فصل الصوت"))
        assertFalse(downloadCardStatusText(video, false).contains("تم الحفظ"))
    }

    @Test
    fun `pending audio work peek does not consume`() {
        val registry = PendingAudioWorkRegistry()
        registry.registerMux("dl1", "https://example.com/audio.m4a")
        // peek مرتين: العمل يبقى لموت العملية أثناء الدمج.
        assertEquals(
            "https://example.com/audio.m4a",
            registry.peekMux("dl1") { null }
        )
        assertEquals(
            "https://example.com/audio.m4a",
            registry.peekMux("dl1") { null }
        )
        // الاستهلاك عند الإنهاء فقط.
        assertEquals(
            "https://example.com/audio.m4a",
            registry.consumeMux("dl1", { null }, {})
        )
        assertNull(registry.peekMux("dl1") { null })
        // المحفوظ يُقرأ بـ peek بعد موت العملية بلا مسح.
        assertEquals(
            "saved.m4a",
            registry.peekSplit("dl9") { "saved.m4a" }
        )
    }

    // --- 6) يوتيوب /clip/ والبث ---

    @Test
    fun `youtube clip url is not a video id and fails honestly`() {
        val clip = "https://www.youtube.com/clip/UgkxAbCdEfGhIjKlMnOp"
        assertTrue(isYouTubeClipUrl(clip))
        assertNull(extractYouTubeVideoId(clip))
        // قانوني الشكل ليصل رسالة المقطع لا رفضاً عاماً.
        assertTrue(isCanonicalVideoUrl("YouTube", clip))
        val outcome = extractYouTubeVideo(clip)
        assertTrue(outcome is PlatformMediaOutcome.Failed)
        assertEquals(
            PlatformFailureKind.CLIP_LINK,
            (outcome as PlatformMediaOutcome.Failed).kind
        )
        val message = platformFailureMessage(
            "YouTube", PlatformFailureKind.CLIP_LINK
        )
        assertTrue(message.contains("Clip"))
        assertFalse(message.contains("محذوف"))
        assertFalse(
            isYouTubeClipUrl("https://www.youtube.com/watch?v=nFIJYshYQNE")
        )
        assertFalse(
            isYouTubeClipUrl("https://notyoutube.com/clip/UgkxAbCd")
        )
    }

    @Test
    fun `youtube live stream fails with live message not deleted`() {
        fun kind(json: String): PlatformFailureKind =
            (youTubePlayerOutcome(json) as PlatformMediaOutcome.Failed).kind
        // بث جارٍ في videoDetails.
        assertEquals(
            PlatformFailureKind.LIVE_STREAM,
            kind(
                """{"playabilityStatus":{"status":"OK"},
                   "videoDetails":{"title":"بث","isLive":true,"isLiveContent":true}}"""
            )
        )
        // بث لم يبدأ.
        assertEquals(
            PlatformFailureKind.LIVE_STREAM,
            kind(
                """{"playabilityStatus":{"status":"LIVE_STREAM_OFFLINE",
                   "reason":"This live event will begin in a few moments"}}"""
            )
        )
        val message = platformFailureMessage(
            "YouTube", PlatformFailureKind.LIVE_STREAM
        )
        assertTrue(message.contains("بث مباشر"))
        assertFalse(message.contains("محذوف"))
        // إعادة فحص بعد انتهاء البث لها معنى.
        assertTrue(
            platformFailureShowsRecheck(PlatformFailureKind.LIVE_STREAM)
        )
    }

    // --- 7) HLS ---

    @Test
    fun `hls detection by content type and content not suffix only`() {
        assertTrue(isHlsContentType("application/vnd.apple.mpegurl"))
        assertTrue(
            isHlsContentType("application/x-mpegurl; charset=utf-8")
        )
        assertFalse(isHlsContentType("video/mp4"))
        assertFalse(isHlsContentType(null))
        assertTrue(
            looksLikeHlsPlaylist("#EXTM3U\n#EXT-X-VERSION:3".toByteArray())
        )
        assertTrue(
            looksLikeHlsPlaylist(
                byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) +
                    "#EXTM3U".toByteArray()
            )
        )
        assertFalse(looksLikeHlsPlaylist("<html></html>".toByteArray()))
        assertFalse(looksLikeHlsPlaylist(byteArrayOf(0, 1, 2, 3)))
    }

    @Test
    fun `hls variant selection respects user quality and default cap`() {
        val variants = listOf(
            HlsVariant("https://c/360.m3u8", 360, 800_000),
            HlsVariant("https://c/720.m3u8", 720, 2_500_000),
            HlsVariant("https://c/1080.m3u8", 1080, 5_000_000)
        )
        // اختيار صريح 360 لا يقفز للأعلى.
        assertEquals(360, selectHlsVariant(variants, 360)?.height)
        assertEquals(720, selectHlsVariant(variants, 720)?.height)
        assertEquals(1080, selectHlsVariant(variants, 1080)?.height)
        // بلا اختيار: سقف 720 لا الأعلى دائماً.
        assertEquals(720, selectHlsVariant(variants, 0)?.height)
        // هدف بين درجتين: أعلى درجة لا تتجاوزه.
        assertEquals(360, selectHlsVariant(variants, 480)?.height)
        // كلها فوق السقف: الأدنى.
        assertEquals(
            1080,
            selectHlsVariant(
                listOf(HlsVariant("https://c/1080.m3u8", 1080, 5_000_000)),
                0
            )?.height
        )
        // صوت بلا ارتفاع: أعلى عرض نطاق.
        assertEquals(
            "https://c/hi.m3u8",
            selectHlsVariant(
                listOf(
                    HlsVariant("https://c/lo.m3u8", 0, 64_000),
                    HlsVariant("https://c/hi.m3u8", 0, 128_000)
                ),
                0
            )?.url
        )
        assertNull(selectHlsVariant(emptyList(), 720))
        // ربط جودة الخيار بهدف الارتفاع بصدق التسمية.
        assertEquals(360, hlsTargetHeightForQuality(FacebookVideoQuality.SD))
        assertEquals(720, hlsTargetHeightForQuality(FacebookVideoQuality.HD))
        assertEquals(
            1080, hlsTargetHeightForQuality(FacebookVideoQuality.P1080)
        )
        assertEquals(
            0, hlsTargetHeightForQuality(FacebookVideoQuality.AUDIO_ONLY)
        )
        assertEquals(0, hlsTargetHeightForQuality(null))
    }

    @Test
    fun `hls parser reads endlist byterange and separate audio`() {
        val media = """
            #EXTM3U
            #EXT-X-VERSION:7
            #EXT-X-MAP:URI="init.mp4"
            #EXT-X-BYTERANGE:1000@0
            seg.mp4
            #EXT-X-BYTERANGE:500
            seg.mp4
            seg2.mp4
            #EXT-X-ENDLIST
        """.trimIndent()
        val parsed = parseHlsPlaylist("https://c/v/index.m3u8", media)
        assertTrue(parsed.hasEndList)
        assertEquals(3, parsed.segments.size)
        assertEquals(1000L, parsed.segments[0].byteRangeLength)
        assertEquals(0L, parsed.segments[0].byteRangeOffset)
        assertEquals(500L, parsed.segments[1].byteRangeLength)
        assertEquals(-1L, parsed.segments[1].byteRangeOffset)
        assertEquals(-1L, parsed.segments[2].byteRangeLength)

        // بلا ENDLIST = بث مباشر.
        val live = parseHlsPlaylist(
            "https://c/live.m3u8",
            "#EXTM3U\n#EXTINF:4,\nseg1.ts\n"
        )
        assertFalse(live.hasEndList)

        // مسار صوت منفصل مرتبط بدرجة.
        val master = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="ar",URI="audio.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=2500000,RESOLUTION=1280x720,AUDIO="aud"
            v720.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360
            v360.m3u8
        """.trimIndent()
        val parsedMaster = parseHlsPlaylist("https://c/master.m3u8", master)
        assertEquals(setOf("aud"), parsedMaster.separateAudioGroups)
        assertTrue(
            hlsVariantNeedsSeparateAudio(
                parsedMaster, parsedMaster.variants[0]
            )
        )
        assertFalse(
            hlsVariantNeedsSeparateAudio(
                parsedMaster, parsedMaster.variants[1]
            )
        )
    }

    @Test
    fun `hls download file name is mp4 not playlist`() {
        assertEquals("lecture.mp4", hlsDownloadFileName("lecture.m3u8"))
        assertEquals("lecture.mp4", hlsDownloadFileName("lecture"))
        assertEquals("lecture.mp4", hlsDownloadFileName("lecture.mp4"))
        assertEquals("download.mp4", hlsDownloadFileName(""))
    }

    @Test
    fun `download choice carries quality for hls target`() {
        val options = listOf(
            ResolvedMediaOption(
                FacebookVideoQuality.HD,
                "https://c/master.m3u8"
            )
        )
        val choice = videoDownloadChoice(options)
        assertTrue(choice is DownloadKindChoice.Available)
        assertEquals(
            FacebookVideoQuality.HD,
            (choice as DownloadKindChoice.Available).quality
        )
    }
}

/**
 * إيقاف الإشعار وكوكيز المتصفح يحتاجان Android
 * (تفضيلات/CookieManager) — Robolectric بظله.
 */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35])
class ContinuousRound14aRobolectricTest {

    @Test
    fun `notification pause marks explicit paused flag`() {
        val app = androidx.test.core.app.ApplicationProvider
            .getApplicationContext<android.app.Application>()
        val prefs = app.getSharedPreferences(
            DownloadWorker.PREFS_DOWNLOADS,
            android.content.Context.MODE_PRIVATE
        )
        prefs.edit().clear().commit()
        markDownloadPaused(prefs, "dl42")
        assertTrue(
            prefs.getBoolean(downloadPausedFlagKey("dl42"), false)
        )
    }

    @Test
    fun `clearing webview cookies removes stored session`() {
        val manager = android.webkit.CookieManager.getInstance()
        manager.setCookie(
            "https://www.facebook.com",
            "c_user=123; Path=/"
        )
        manager.flush()
        assertTrue(
            manager.getCookie("https://www.facebook.com")
                ?.contains("c_user=123") == true
        )
        com.example.ui.screens.clearWebViewCookies(manager)
        val after = manager.getCookie("https://www.facebook.com")
        assertTrue(after.isNullOrBlank())
    }
}
