package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة المستمرة 9: منصتا LinkedIn وBandcamp
 * (تحقق حي 2026-12-12، Range 206 مثبت للاثنتين).
 */
class ContinuousRound9Test {

    @Test
    fun `registry has 22 platforms`() {
        assertEquals(41, ExtractorSite.values().size) // الجولة 27ب: VK Video وVocaroo وiFunny
        assertEquals(
            ExtractorSite.LINKEDIN,
            extractorSiteForPlatform("LinkedIn")
        )
        assertEquals(
            ExtractorSite.BANDCAMP,
            extractorSiteForPlatform("Bandcamp")
        )
    }

    @Test
    fun `linkedin detection and canonical post only`() {
        assertEquals(
            "LinkedIn",
            detectExternalPlatform(
                "https://www.linkedin.com/posts/simonsinek_x-activity-7487538095807197184-ZoaT"
            )
        )
        assertTrue(
            isLinkedInPostUrl(
                "https://www.linkedin.com/posts/simonsinek_x-activity-7487538095807197184-ZoaT"
            )
        )
        assertFalse(
            isLinkedInPostUrl("https://www.linkedin.com/in/simonsinek")
        )
        assertEquals(
            "Bandcamp",
            detectExternalPlatform("https://c418.bandcamp.com/track/sweden")
        )
        assertTrue(
            isBandcampTrackUrl("https://c418.bandcamp.com/track/sweden")
        )
        assertFalse(
            isBandcampTrackUrl(
                "https://c418.bandcamp.com/album/minecraft-volume-alpha"
            )
        )
    }

    @Test
    fun `linkedin page parses qualities highest first`() {
        val html = """
            <html><head>
            <meta property="og:title" content="People are still people">
            <meta property="og:image" content="https://media.licdn.com/cover.jpg">
            </head><body>
            <video data-sources="[{&quot;src&quot;:&quot;https://dms.licdn.com/vid/mp4-360p-30fp/x/0/1?e=1&amp;v=beta&quot;,&quot;type&quot;:&quot;video/mp4&quot;,&quot;data-bitrate&quot;:177576},{&quot;src&quot;:&quot;https://dms.licdn.com/vid/mp4-720p-30fp/x/0/2?e=1&amp;v=beta&quot;,&quot;type&quot;:&quot;video/mp4&quot;,&quot;data-bitrate&quot;:571909}]"></video>
            </body></html>
        """.trimIndent()
        val outcome = parseLinkedInPage(html)
        assertTrue(outcome is PlatformMediaOutcome.Resolved)
        outcome as PlatformMediaOutcome.Resolved
        assertEquals(2, outcome.options.size)
        assertEquals(
            FacebookVideoQuality.P720,
            outcome.options[0].quality
        )
        assertEquals(
            FacebookVideoQuality.P360,
            outcome.options[1].quality
        )
        assertEquals("People are still people", outcome.title)
        assertEquals(
            "https://media.licdn.com/cover.jpg",
            outcome.thumbnailUrl
        )
        assertTrue(
            parseLinkedInPage("<html></html>")
                is PlatformMediaOutcome.Failed
        )
    }

    @Test
    fun `bandcamp track page parses mp3 with artist and cover`() {
        val html = """
            <html><head>
            <meta property="og:site_name" content="C418">
            <meta property="og:image" content="https://f4.bcbits.com/img/a3390257927_5.jpg">
            </head><body>
            <div data-tralbum="{&quot;current&quot;:{&quot;title&quot;:&quot;Sweden&quot;},&quot;trackinfo&quot;:[{&quot;title&quot;:&quot;Sweden&quot;,&quot;duration&quot;:215.5,&quot;file&quot;:{&quot;mp3-128&quot;:&quot;https://t4.bcbits.com/stream/abc/mp3-128/890894942?p=0&amp;ts=1&quot;}}]}"></div>
            </body></html>
        """.trimIndent()
        val outcome = parseBandcampPage(html)
        assertTrue(outcome is PlatformMediaOutcome.Resolved)
        outcome as PlatformMediaOutcome.Resolved
        assertEquals(1, outcome.options.size)
        assertEquals(
            FacebookVideoQuality.AUDIO_ONLY,
            outcome.options[0].quality
        )
        // الجولة 14: لا حجم تقديري من المدة يُعرض كفعلي —
        // الحجم مجهول من التحليل ويُفحص فعلياً عند الاستخراج.
        assertEquals(-1L, outcome.options[0].sizeBytes)
        assertEquals("Sweden", outcome.title)
        assertEquals("C418", outcome.author)
        assertTrue(
            parseBandcampPage("<html></html>")
                is PlatformMediaOutcome.Failed
        )
    }

    @Test
    fun `canonical platform links skip redirect resolve`() {
        assertTrue(
            shouldSkipRedirectResolve(
                "YouTube",
                "https://youtube.com/shorts/zUNP4i6Bqrk?si=x"
            )
        )
        assertTrue(
            shouldSkipRedirectResolve(
                "LinkedIn",
                "https://www.linkedin.com/posts/a_b-activity-123-x"
            )
        )
        // رابط مشاركة مبهم يبقى يُحلّ، وغير القانوني كذلك.
        assertFalse(
            shouldSkipRedirectResolve(
                "Facebook",
                "https://www.facebook.com/share/r/abc/"
            )
        )
        assertFalse(
            shouldSkipRedirectResolve(
                "YouTube",
                "https://www.youtube.com/@channel"
            )
        )
        assertFalse(shouldSkipRedirectResolve(null, "https://x.com/a"))
    }

    @Test
    fun `inspection cache hits within ttl and never caches refusal`() {
        val cache = InspectionCache(ttlMs = 1_000L)
        val ok = LinkInspectionResult(
            url = "https://youtube.com/shorts/abc",
            isSupportedPlatformPage = false,
            platformName = "رابط مباشر",
            suggestedFileName = "x.mp4",
            mimeType = "video/mp4",
            contentLengthBytes = 10L,
            supportsRange = true,
            detectedMediaType = MediaType.VIDEO
        )
        cache.put(ok.url, ok, nowMs = 0L)
        assertEquals(ok, cache.get(ok.url, nowMs = 500L))
        assertEquals(null, cache.get(ok.url, nowMs = 2_000L))
        val refusal = ok.copy(isSupportedPlatformPage = true)
        cache.put(refusal.url, refusal, nowMs = 0L)
        assertEquals(null, cache.get(refusal.url, nowMs = 100L))
    }

    @Test
    fun `update download progress fraction`() {
        assertEquals(
            0.5f,
            com.example.util.UpdateDownloader
                .progressFraction(50L, 100L)
        )
        assertEquals(
            1f,
            com.example.util.UpdateDownloader
                .progressFraction(150L, 100L)
        )
        assertEquals(
            null,
            com.example.util.UpdateDownloader
                .progressFraction(50L, -1L)
        )
    }

    @Test
    fun `generic resume keeps partial when size matches`() {
        val options = listOf(
            ResolvedMediaOption(
                FacebookVideoQuality.P360, "https://cdn/360", 1_000_000L
            ),
            ResolvedMediaOption(
                FacebookVideoQuality.P720, "https://cdn/720", 2_000_000L
            )
        )
        val same = genericResumeChoice(options, 1_000_000L, 400_000L)
        assertTrue(same is GenericResumeChoice.SameFile)
        assertEquals(
            "https://cdn/360",
            (same as GenericResumeChoice.SameFile).option.url
        )
        val different = genericResumeChoice(options, 999L, 400_000L)
        assertTrue(different is GenericResumeChoice.Restart)
        val fresh = genericResumeChoice(options, -1L, 0L)
        assertTrue(fresh is GenericResumeChoice.SameFile)
    }

    @Test
    fun `facebook cookies only for facebook https hosts`() {
        assertTrue(isFacebookHostUrl("https://www.facebook.com/reel/1"))
        assertTrue(isFacebookHostUrl("https://m.facebook.com/watch?v=1"))
        assertFalse(shouldSendFacebookCookies("https://fb.com/x"))
        assertFalse(isFacebookHostUrl("https://example.com/"))
        assertFalse(isFacebookHostUrl("https://notfacebook.com/"))
        assertFalse(isFacebookHostUrl("https://facebook.com.evil.com/"))
        assertFalse(isFacebookHostUrl("http://www.facebook.com/reel/1"))
        assertFalse(shouldSendFacebookCookies("https://www.google.com/"))
    }
}
