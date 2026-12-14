package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 26 (حزمة B): ثلاث منصات جديدة مثبتة حياً —
 * HearThis.at (29) بواجهة قراءة عامة، وBitChute (30)
 * من صفحة تضمينها وoEmbed، وDTube (31) من صفحة
 * مشاهدتها وقائمة HLS الرئيسية. الأشكال أدناه من
 * بنى الردود الحية المثبتة في التصميم. Audiomack
 * (401 بلا مفتاح OAuth) وNewgrounds (403 جدار بوت
 * وتثبيت غير مثبت) مستبعدتان موثّقاً في
 * HearThisBitChuteDTubeExtractors.
 */
class ContinuousRound26bTest {

    // ---- HearThis: كشف وتسجيل وقانونية ----

    private val hearThisUrl =
        "https://hearthis.at/lorazz/lorazz-winter-emotions-2026-2027/"
    private val hearThisRef = HearThisRef(
        "lorazz", "lorazz-winter-emotions-2026-2027"
    )

    @Test
    fun `hearthis detection registry and canonical`() {
        assertEquals("HearThis", detectExternalPlatform(hearThisUrl))
        assertEquals(
            ExtractorSite.HEARTHIS,
            extractorSiteForPlatform("HearThis")
        )
        assertTrue(hasRegisteredExtractor("HearThis"))
        assertEquals(37, ExtractorSite.values().size) // الجولة 27ب: VK Video وVocaroo وiFunny
        assertTrue(isCanonicalVideoUrl("HearThis", hearThisUrl))
        assertTrue(shouldSkipRedirectResolve("HearThis", hearThisUrl))
        assertEquals(hearThisRef, extractHearThisRef(hearThisUrl))
        // صفحة مستخدم ومجموعة وبودكاست ليست مقطعاً واحداً.
        assertFalse(
            isCanonicalVideoUrl("HearThis", "https://hearthis.at/lorazz/")
        )
        assertFalse(
            isCanonicalVideoUrl(
                "HearThis",
                "https://hearthis.at/lorazz/set/winter-mixes/"
            )
        )
        assertFalse(
            isCanonicalVideoUrl(
                "HearThis", "https://hearthis.at/eastformsdnb/podcast/"
            )
        )
        // مضيف وسائط مستخرَجة ومضيف غريب لا يُصنَّفان صفحة.
        assertNull(
            detectExternalPlatform(
                "https://stream78.hearthis.at/play/abc.mp3"
            )
        )
        assertNull(
            detectExternalPlatform(
                "https://hearthis.at.evil.com/lorazz/track/"
            )
        )
    }

    private fun hearThisJson(
        extra: String = "",
        permalink: String = "lorazz-winter-emotions-2026-2027",
        userPermalink: String = "lorazz",
        streamUrl: String =
            "https://hearthis.app/lorazz/" +
                "lorazz-winter-emotions-2026-2027/listen/?s=4Um"
    ): String = """
        {"id":"14803448","private":"0","duration":"5572",
         "permalink":"$permalink",
         "title":"Lorazz - Winter Emotions 2026-2027",
         "artwork_url":"https://img.hearthis.at/cover.jpg",
         "user":{"id":"1108280","permalink":"$userPermalink",
                 "username":"Lorazz / Nilenia Official"},
         "stream_url":"$streamUrl",
         "preview_url":"https://preview.hearthis.at/files/abc.mp3",
         "download_url":"","downloadable":"0",
         "fan_exclusive_play":0,"is_live":false$extra}
    """.trimIndent()

    @Test
    fun `hearthis resolves stream pinned with channel and cover`() {
        val outcome = parseHearThisResponse(hearThisJson(), hearThisRef)
        val resolved = outcome as PlatformMediaOutcome.Resolved
        assertEquals(1, resolved.options.size)
        val option = resolved.options.single()
        assertEquals(FacebookVideoQuality.AUDIO_ONLY, option.quality)
        assertTrue(option.url.contains("/listen/"))
        // المقتطف preview لا يُقدَّم أبداً كأنه المقطع.
        assertFalse(option.url.contains("preview.hearthis.at"))
        assertEquals(
            "Lorazz - Winter Emotions 2026-2027", resolved.title
        )
        assertEquals("Lorazz / Nilenia Official", resolved.author)
        assertEquals(
            "https://img.hearthis.at/cover.jpg",
            resolved.thumbnailUrl
        )
    }

    @Test
    fun `hearthis walls and pinning`() {
        fun kind(json: String): PlatformFailureKind =
            (parseHearThisResponse(json, hearThisRef)
                as PlatformMediaOutcome.Failed).kind
        assertEquals(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE,
            kind(hearThisJson().replace("\"private\":\"0\"",
                "\"private\":\"1\""))
        )
        assertEquals(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE,
            kind(hearThisJson().replace("\"fan_exclusive_play\":0",
                "\"fan_exclusive_play\":1"))
        )
        assertEquals(
            PlatformFailureKind.LIVE_STREAM,
            kind(hearThisJson().replace("\"is_live\":false",
                "\"is_live\":true"))
        )
        // ردّ مقطع آخر أو مستخدم آخر لا يُحلّ.
        assertEquals(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED,
            kind(hearThisJson(permalink = "other-track"))
        )
        assertEquals(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED,
            kind(hearThisJson(userPermalink = "someone-else"))
        )
        // تيار غير مثبَّت على مسار المقطع لا يُقدَّم.
        assertEquals(
            PlatformFailureKind.NO_VIDEO_FOUND,
            kind(
                hearThisJson(
                    streamUrl =
                        "https://hearthis.app/other/track/listen/?s=x"
                )
            )
        )
        assertEquals(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED,
            kind("not json")
        )
    }

    // ---- BitChute: كشف وتسجيل وقانونية ----

    private val bitChuteId = "r1Ub0BBfGsVC"
    private val bitChuteUrl =
        "https://www.bitchute.com/video/$bitChuteId/"

    @Test
    fun `bitchute detection registry and canonical`() {
        assertEquals("BitChute", detectExternalPlatform(bitChuteUrl))
        assertEquals(
            ExtractorSite.BITCHUTE,
            extractorSiteForPlatform("BitChute")
        )
        assertTrue(isCanonicalVideoUrl("BitChute", bitChuteUrl))
        assertTrue(shouldSkipRedirectResolve("BitChute", bitChuteUrl))
        assertEquals(bitChuteId, extractBitChuteVideoId(bitChuteUrl))
        assertEquals(
            bitChuteId,
            extractBitChuteVideoId(
                "https://www.bitchute.com/embed/$bitChuteId/"
            )
        )
        // قناة ورئيسية ليستا فيديو واحداً.
        assertFalse(
            isCanonicalVideoUrl(
                "BitChute",
                "https://www.bitchute.com/channel/FUVtFbxLn4K5/"
            )
        )
        assertFalse(
            isCanonicalVideoUrl("BitChute", "https://www.bitchute.com/")
        )
        // مضيف وسائط مستخرَجة ومضيف غريب لا يُصنَّفان صفحة.
        assertNull(
            detectExternalPlatform(
                "https://seed200b.bitchute.com/chan/$bitChuteId.mp4"
            )
        )
        assertNull(
            detectExternalPlatform(
                "https://bitchute.com.evil.com/video/$bitChuteId/"
            )
        )
    }

    private fun bitChuteEmbed(
        mediaUrl: String =
            "https://seed200b.bitchute.com/FUVtFbxLn4K5/$bitChuteId.mp4",
        extra: String = ""
    ): String = """
        <html><body>
        <video id="player_one"
          data-matomo-title="Utsava&apos;s Updates"
          class="video-js"></video>
        <script>
        var thumbnail_url = 'https://static-3.bitchute.com/live/cover_images/FUVtFbxLn4K5/${bitChuteId}_640x360.jpg';
        var media_url = '$mediaUrl';
        $extra
        </script></body></html>
    """.trimIndent()

    @Test
    fun `bitchute embed resolves pinned mp4 unknown quality`() {
        val outcome = parseBitChuteEmbed(bitChuteEmbed(), bitChuteId)
        val resolved = outcome as PlatformMediaOutcome.Resolved
        val option = resolved.options.single()
        assertTrue(option.url.endsWith("/$bitChuteId.mp4"))
        // لا أبعاد مقاسة — UNKNOWN بصدق لا ادعاء جودة.
        assertEquals(FacebookVideoQuality.UNKNOWN, option.quality)
        assertEquals("Utsava's Updates", resolved.title)
        assertTrue(
            resolved.thumbnailUrl!!.contains(bitChuteId)
        )
    }

    @Test
    fun `bitchute pinning age wall and oembed author`() {
        fun kind(html: String): PlatformFailureKind =
            (parseBitChuteEmbed(html, bitChuteId)
                as PlatformMediaOutcome.Failed).kind
        // ملف فيديو آخر لا يُقدَّم.
        assertEquals(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED,
            kind(
                bitChuteEmbed(
                    mediaUrl =
                        "https://seed200b.bitchute.com/chan/OTHER.mp4"
                )
            )
        )
        // ملف على مضيف غريب لا يُقدَّم.
        assertEquals(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED,
            kind(
                bitChuteEmbed(
                    mediaUrl = "https://evil.com/chan/$bitChuteId.mp4"
                )
            )
        )
        assertEquals(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED,
            kind("<html><body>no player</body></html>")
        )
        assertEquals(
            PlatformFailureKind.AGE_RESTRICTED,
            kind(bitChuteEmbed(extra = """var x = {"nsfw":true};"""))
        )
        // قناة oEmbed مثبَّتة على المعرّف.
        val oembed = """
            {"title":"T","author_name":"Utsava",
             "thumbnail_url":"https://static-3.bitchute.com/live/cover_images/FUVtFbxLn4K5/${bitChuteId}_320x180.jpg",
             "html":"<iframe src=\"https://www.bitchute.com/embed/$bitChuteId/?feature=oembed\"></iframe>"}
        """.trimIndent()
        assertEquals(
            "Utsava", parseBitChuteOEmbedAuthor(oembed, bitChuteId)
        )
        assertNull(
            parseBitChuteOEmbedAuthor(oembed, "dUFoDmXiJ5V0")
        )
        assertNull(parseBitChuteOEmbedAuthor("not json", bitChuteId))
    }

    // ---- DTube: كشف وتسجيل وقانونية ----

    private val dTubeId = "EmKDYXU4Srr57n37QPPU3G"
    private val dTubeUrl = "https://d.tube/watch/$dTubeId"

    @Test
    fun `dtube detection registry and canonical`() {
        assertEquals("DTube", detectExternalPlatform(dTubeUrl))
        assertEquals(
            ExtractorSite.DTUBE, extractorSiteForPlatform("DTube")
        )
        assertTrue(isCanonicalVideoUrl("DTube", dTubeUrl))
        assertTrue(shouldSkipRedirectResolve("DTube", dTubeUrl))
        assertEquals(dTubeId, extractDTubeVideoId(dTubeUrl))
        assertEquals(
            dTubeId,
            extractDTubeVideoId("https://play.d.tube?v=$dTubeId")
        )
        // قناة ومجتمع ليستا فيديو واحداً.
        assertFalse(
            isCanonicalVideoUrl("DTube", "https://d.tube/channel/bmh")
        )
        assertFalse(
            isCanonicalVideoUrl("DTube", "https://d.tube/d/music")
        )
        // مضيف وسائط مستخرَجة ومضيف غريب لا يُصنَّفان صفحة.
        assertNull(
            detectExternalPlatform(
                "https://nas1.d.tube/videos/abc/master.m3u8"
            )
        )
        assertNull(
            detectExternalPlatform(
                "https://d.tube.evil.com/watch/$dTubeId"
            )
        )
    }

    private fun dTubePage(
        ogUrl: String = dTubeUrl,
        extra: String = "is_nsfw:false,hold_reason:null",
        masterUrl: String =
            "https://nas1.d.tube/videos/6f76c12f/master.m3u8"
    ): String = """
        <html><head>
        <meta property="og:title" content="BMH - Volk na Luni"/>
        <meta property="og:url" content="$ogUrl"/>
        <meta property="og:image" content="https://nas1.d.tube/thumbnails/6f76c12f.jpg"/>
        <meta property="og:video:width" content="1280"/>
        <meta property="og:video:height" content="720"/>
        <script type="application/ld+json">{"author":{"@type":"Person","name":"bmh","url":"https://d.tube/channel/bmh"}}</script>
        </head><body><script>
        var v = {video_url:"$masterUrl",duration:359,status:"ready",
                 width:1280,height:720,$extra};
        </script></body></html>
    """.trimIndent()

    @Test
    fun `dtube watch page resolves master with channel cover dims`() {
        val parsed = parseDTubeWatchPage(dTubePage(), dTubeId)
        val info = (parsed as DTubeParseResult.Info).info
        assertTrue(info.masterUrl.endsWith("/master.m3u8"))
        assertEquals("BMH - Volk na Luni", info.title)
        assertEquals("bmh", info.author)
        assertTrue(info.thumbnailUrl!!.contains("thumbnails"))
        assertEquals(1280, info.dimensions?.width)
        assertEquals(720, info.dimensions?.height)
        // درجات القائمة الرئيسية المقاسة (المحلّل العام).
        val variants = parseRutubeMasterPlaylist(
            """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=1200000,RESOLUTION=640x360
            360p/playlist.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=4000000,RESOLUTION=1280x720
            720p/playlist.m3u8
            """.trimIndent(),
            info.masterUrl
        )
        assertEquals(2, variants.size)
        assertEquals(720, variants.first().height)
        assertTrue(
            variants.first().url.endsWith("/720p/playlist.m3u8")
        )
        assertEquals(-1L, variants.first().sizeBytes)
    }

    @Test
    fun `dtube walls and pinning`() {
        fun kind(html: String): PlatformFailureKind =
            (parseDTubeWatchPage(html, dTubeId)
                as DTubeParseResult.Failed).kind
        assertEquals(
            PlatformFailureKind.AGE_RESTRICTED,
            kind(
                dTubePage(
                    extra = "is_nsfw:true,hold_reason:null"
                )
            )
        )
        assertEquals(
            PlatformFailureKind.NO_VIDEO_FOUND,
            kind(
                dTubePage(
                    extra = """is_nsfw:false,hold_reason:"copyright""""
                )
            )
        )
        // صفحة فيديو آخر لا تُحلّ.
        assertEquals(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED,
            kind(
                dTubePage(
                    ogUrl =
                        "https://d.tube/watch/8414ht8w2dc5USYQXr4rBJ"
                )
            )
        )
        // قائمة على مضيف غريب لا تُقدَّم.
        assertEquals(
            PlatformFailureKind.NO_VIDEO_FOUND,
            kind(
                dTubePage(
                    masterUrl = "https://evil.com/videos/x/master.m3u8"
                )
            )
        )
    }
}
