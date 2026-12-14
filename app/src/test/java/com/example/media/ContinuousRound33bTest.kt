package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 33 (حزمة B): Podbean (المنصة 41) مثبتة
 * حياً 2026-12-14 — صفحة حلقة برنامج فرعي تحمل
 * JSON-LD ‏PodcastEpisode مثبَّتاً بسلَغ الحلقة
 * ومضيف السلسلة ووسائط mcdn (Range 206 على
 * حلقتين عربيتين)؛ الوهمي صفحة خطأ بلا JSON-LD،
 * وصيغة مشاركة www محجوبة Cloudflare حياً فلا
 * تُدّعى. الأشكال أدناه من بنى الصفحات الحية.
 * إعادة تحقق PeerTube وRutube وCoub حياً في
 * الجولة نفسها: سليمة، وإصلاح تصنيف 400
 * PeerTube المشوّه البنية موثق في PodbeanExtractor.
 */
class ContinuousRound33bTest {

    private val episodeUrl =
        "https://midan.podbean.com/e/" +
            "the-title-of-270_ready76b1z/"
    private val ref = PodbeanEpisodeRef(
        "midan.podbean.com", "the-title-of-270_ready76b1z"
    )

    private fun page(
        ldUrl: String = "/e/the-title-of-270_ready76b1z/",
        seriesUrl: String = "https://midan.podbean.com",
        mediaUrl: String = "https://mcdn.podbean.com/mf/web/" +
            "vnwa4m64epzzqhpg/270_ready76b1z-ajd9kn-Optimized.mp3",
        includeLd: Boolean = true
    ): String {
        val ld = if (!includeLd) "" else """
            <script type="application/ld+json">
            {"@context":"https://schema.org/",
             "@type":"PodcastEpisode","url":"$ldUrl",
             "name":"الانتخابات في إسرائيل 260#",
             "datePublished":"2026-11-26",
             "associatedMedia":{"@type":"MediaObject",
               "contentUrl":"$mediaUrl"},
             "partOfSeries":{"@type":"PodcastSeries",
               "name":"الميدان","url":"$seriesUrl"}}
            </script>
        """.trimIndent()
        return """
            <html><head>
            <meta property="og:title" content="حلقة | الميدان"/>
            <meta property="og:image"
              content="https://d2bwo9zemjwxh5.cloudfront.net/ep-logo/x.jpg"/>
            $ld
            </head><body>
            <a href="https://mcdn.podbean.com/mf/web/other/other.mp3">x</a>
            </body></html>
        """.trimIndent()
    }

    @Test
    fun `podbean detection registry and canonical`() {
        assertEquals("Podbean", detectExternalPlatform(episodeUrl))
        assertEquals(
            ExtractorSite.PODBEAN,
            extractorSiteForPlatform("Podbean")
        )
        assertTrue(hasRegisteredExtractor("Podbean"))
        assertEquals(41, ExtractorSite.values().size)
        assertTrue(isCanonicalVideoUrl("Podbean", episodeUrl))
        assertTrue(shouldSkipRedirectResolve("Podbean", episodeUrl))
        assertEquals(ref, extractPodbeanEpisodeRef(episodeUrl))
        // صفحة برنامج ليست حلقة واحدة.
        val showUrl = "https://midan.podbean.com/"
        assertEquals("Podbean", detectExternalPlatform(showUrl))
        assertFalse(isCanonicalVideoUrl("Podbean", showUrl))
        assertNull(extractPodbeanEpisodeRef(showUrl))
        // صيغة مشاركة www محجوبة حياً فلا تُدّعى قانونية.
        val shareUrl =
            "https://www.podbean.com/media/share/pb-e6scg-1bc0386"
        assertEquals("Podbean", detectExternalPlatform(shareUrl))
        assertFalse(isCanonicalVideoUrl("Podbean", shareUrl))
        assertNull(extractPodbeanEpisodeRef(shareUrl))
        // الوسائط والخدمات ملفات مستخرَجة لا صفحات.
        assertNull(
            detectExternalPlatform(
                "https://mcdn.podbean.com/mf/web/x/y.mp3"
            )
        )
        assertNull(
            detectExternalPlatform(
                "https://s418.podbean.com/pb/x/y.mp3"
            )
        )
        assertNull(
            detectExternalPlatform(
                "https://feed.podbean.com/midan/feed.xml"
            )
        )
        assertNull(
            detectExternalPlatform(
                "https://admin5.podbean.com/embed.html?id=pb-x-y"
            )
        )
        // مضيف غريب بمسار /e/ وحده لا يُصنَّف.
        assertNull(
            detectExternalPlatform("https://example.com/e/slug/")
        )
    }

    @Test
    fun `podbean page resolves pinned episode`() {
        val outcome = parsePodbeanEpisodePage(page(), ref)
        val resolved = outcome as PlatformMediaOutcome.Resolved
        assertEquals(1, resolved.options.size)
        assertEquals(
            FacebookVideoQuality.AUDIO_ONLY,
            resolved.options[0].quality
        )
        assertTrue(
            resolved.options[0].url.startsWith(
                "https://mcdn.podbean.com/mf/web/vnwa4m64epzzqhpg/"
            )
        )
        assertEquals("الانتخابات في إسرائيل 260#", resolved.title)
        assertEquals("الميدان", resolved.author)
        assertTrue(
            resolved.thumbnailUrl!!.startsWith("https://")
        )
    }

    @Test
    fun `podbean arabic slug encoded and decoded match`() {
        val encoded = "%d8%a8%d9%88%d8%af%d9%83%d8%a7%d8%b3%d8%aa"
        val arabicRef =
            PodbeanEpisodeRef("ramadanarab48.podbean.com", encoded)
        val html = page(
            ldUrl = "/e/$encoded/",
            seriesUrl = "https://ramadanarab48.podbean.com"
        )
        assertTrue(
            parsePodbeanEpisodePage(html, arabicRef)
                is PlatformMediaOutcome.Resolved
        )
        // سلَغ مفكوك في الرابط الملصوق يطابق المرمَّز في الصفحة.
        val decodedRef = PodbeanEpisodeRef(
            "ramadanarab48.podbean.com", "بودكاست"
        )
        assertTrue(
            parsePodbeanEpisodePage(html, decodedRef)
                is PlatformMediaOutcome.Resolved
        )
    }

    @Test
    fun `podbean walls are honest`() {
        // وهمي: صفحة خطأ بلا JSON-LD حلقة = غياب.
        assertEquals(
            PlatformFailureKind.NO_VIDEO_FOUND,
            (parsePodbeanEpisodePage(
                page(includeLd = false), ref
            ) as PlatformMediaOutcome.Failed).kind
        )
        // حلقة أخرى في الصفحة لا تُسرق.
        assertEquals(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED,
            (parsePodbeanEpisodePage(
                page(ldUrl = "/e/some-other-episode/"), ref
            ) as PlatformMediaOutcome.Failed).kind
        )
        // سلسلة على مضيف برنامج آخر لا تُقدَّم.
        assertEquals(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED,
            (parsePodbeanEpisodePage(
                page(seriesUrl = "https://other.podbean.com"), ref
            ) as PlatformMediaOutcome.Failed).kind
        )
        // وسائط خارج mcdn لا تُقدَّم ولو mp3.
        assertEquals(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED,
            (parsePodbeanEpisodePage(
                page(mediaUrl = "https://evil.example.com/x.mp3"),
                ref
            ) as PlatformMediaOutcome.Failed).kind
        )
        assertEquals(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED,
            (parsePodbeanEpisodePage(
                page(
                    mediaUrl =
                        "https://mcdn.podbean.com/mf/web/x/y.exe"
                ),
                ref
            ) as PlatformMediaOutcome.Failed).kind
        )
    }

    @Test
    fun `peertube malformed id 400 is absence not block`() {
        assertEquals(
            PlatformFailureKind.NO_VIDEO_FOUND,
            peerTubeFailureKindForCode(400)
        )
        assertEquals(
            PlatformFailureKind.NO_VIDEO_FOUND,
            peerTubeFailureKindForCode(404)
        )
        assertEquals(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE,
            peerTubeFailureKindForCode(403)
        )
        assertEquals(
            PlatformFailureKind.PLATFORM_BLOCKED,
            peerTubeFailureKindForCode(500)
        )
    }
}
