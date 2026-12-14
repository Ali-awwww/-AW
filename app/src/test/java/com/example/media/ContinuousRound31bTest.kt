package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 31 (حزمة B): Apple Podcasts (المنصة 39)
 * مثبتة حياً 2026-12-14 — صفحة حلقة عامة تحمل
 * canonical بـ`i=<episode>` و`contentId` مثبَّتاً
 * و`mediaEnclosures` بتيار كامل STDQ؛ الحلقة
 * الوهمية تعيد التوجيه لصفحة البرنامج بلا `i=`
 * فغياب صادق. الأشكال أدناه من بنى الصفحات الحية
 * (حلقة إنجليزية وعربية من المتجر السعودي).
 * Audius ثبتت صالحة حياً ولم تُضف (موسيقى أساساً؛
 * Apple أولى) — موثقة في ApplePodcastsExtractor.
 */
class ContinuousRound31bTest {

    private val episodeUrl =
        "https://podcasts.apple.com/us/podcast/" +
            "lex-fridman-podcast/id1434243584?i=1000805143809"
    private val arabicEpisodeUrl =
        "https://podcasts.apple.com/sa/podcast/id1690567404" +
            "?i=1000806558394"

    private fun page(
        episodeId: String,
        collectionId: String,
        title: String,
        show: String,
        streamUrl: String,
        priceType: String = "STDQ",
        mediaKinds: String = "\"audio\""
    ): String = """
        <html><head>
        <link rel="canonical" href="https://podcasts.apple.com/us/podcast/x/id$collectionId?i=$episodeId">
        <meta property="og:title" content="$title">
        <meta property="og:description" content="Podcast Episode · $show · December 1 · 3h 48m">
        <meta property="og:image" content="https://is1-ssl.mzstatic.com/image/thumb/x.jpg">
        </head><body><script>
        {"contentId":"$episodeId","title":"$title",
        "mediaEnclosures":[{"streamUrl":"$streamUrl","priceType":"$priceType","duration":13681,"mediaKinds":[$mediaKinds],"priorityScore":0}],
        "currentMediaEnclosure":{"streamUrl":"$streamUrl","priceType":"$priceType","duration":13681,"mediaKinds":[$mediaKinds]}}
        </script></body></html>
    """.trimIndent()

    @Test
    fun `apple podcasts detection registry and canonical`() {
        assertEquals(
            "Apple Podcasts", detectExternalPlatform(episodeUrl)
        )
        assertEquals(
            ExtractorSite.APPLE_PODCASTS,
            extractorSiteForPlatform("Apple Podcasts")
        )
        assertTrue(hasRegisteredExtractor("Apple Podcasts"))
        assertEquals(39, ExtractorSite.values().size)
        assertTrue(isCanonicalVideoUrl("Apple Podcasts", episodeUrl))
        assertTrue(
            isCanonicalVideoUrl("Apple Podcasts", arabicEpisodeUrl)
        )
        assertTrue(
            shouldSkipRedirectResolve("Apple Podcasts", episodeUrl)
        )
        // صفحة برنامج بلا i= ليست حلقة واحدة.
        val showUrl = "https://podcasts.apple.com/us/podcast/" +
            "lex-fridman-podcast/id1434243584"
        assertEquals(
            "Apple Podcasts", detectExternalPlatform(showUrl)
        )
        assertFalse(isCanonicalVideoUrl("Apple Podcasts", showUrl))
        assertNull(extractApplePodcastsRef(showUrl))
        // مضيف مهاجم بصيغة الحلقة نفسها لا يُصنَّف.
        assertNull(
            extractApplePodcastsRef(
                "https://podcasts.apple.com.evil.com/us/podcast/" +
                    "x/id1434243584?i=1000805143809"
            )
        )
        // itunes القديم بصيغة podcast فقط؛ ألبوم موسيقى لا.
        assertEquals(
            "Apple Podcasts",
            detectExternalPlatform(
                "https://itunes.apple.com/us/podcast/x/" +
                    "id1434243584?i=1000805143809"
            )
        )
        assertNull(
            detectExternalPlatform(
                "https://itunes.apple.com/us/album/x/id1434243584"
            )
        )
        val ref = extractApplePodcastsRef(arabicEpisodeUrl)!!
        assertEquals("sa", ref.country)
        assertEquals("1690567404", ref.collectionId)
        assertEquals("1000806558394", ref.episodeId)
    }

    @Test
    fun `apple podcasts page resolves pinned audio`() {
        val ref = extractApplePodcastsRef(episodeUrl)!!
        val outcome = parseApplePodcastsPage(
            page(
                episodeId = "1000805143809",
                collectionId = "1434243584",
                title = "#506 – Threat of Superintelligent AI",
                show = "Lex Fridman Podcast",
                streamUrl = "https://media.blubrry.com/takeituneasy/" +
                    "ins.blubrry.com/takeituneasy/" +
                    "lex_ai_daniel_kokotajlo.mp3"
            ),
            ref
        ) as PlatformMediaOutcome.Resolved
        // enclosure مكرر (mediaEnclosures + current) يُدمج.
        assertEquals(1, outcome.options.size)
        assertEquals(
            FacebookVideoQuality.AUDIO_ONLY,
            outcome.options[0].quality
        )
        assertTrue(outcome.options[0].url.endsWith(".mp3"))
        assertEquals(
            "#506 – Threat of Superintelligent AI", outcome.title
        )
        assertEquals("Lex Fridman Podcast", outcome.author)
        assertTrue(outcome.thumbnailUrl!!.startsWith("https://"))
    }

    @Test
    fun `apple podcasts fake episode is honest absence`() {
        val ref = extractApplePodcastsRef(episodeUrl)!!
        // شكل حي: الحلقة الوهمية تعيد التوجيه لصفحة
        // البرنامج — canonical بلا i= وenclosures
        // حلقات أخرى لا تُسرق.
        val showPage = """
            <html><head>
            <link rel="canonical" href="https://podcasts.apple.com/us/podcast/lex-fridman-podcast/id1434243584">
            <meta property="og:title" content="Lex Fridman Podcast">
            </head><body><script>
            {"contentId":"1000802857471","mediaEnclosures":[{"streamUrl":"https://example.com/other.mp3","priceType":"STDQ","duration":1,"mediaKinds":["audio"]}]}
            </script></body></html>
        """.trimIndent()
        val outcome = parseApplePodcastsPage(showPage, ref)
            as PlatformMediaOutcome.Failed
        assertEquals(
            PlatformFailureKind.NO_VIDEO_FOUND, outcome.kind
        )
    }

    @Test
    fun `apple podcasts paid enclosure is login wall`() {
        val ref = extractApplePodcastsRef(episodeUrl)!!
        val outcome = parseApplePodcastsPage(
            page(
                episodeId = "1000805143809",
                collectionId = "1434243584",
                title = "Paid episode",
                show = "Some Show",
                streamUrl = "https://example.com/paid.mp3",
                priceType = "SUBS"
            ),
            ref
        ) as PlatformMediaOutcome.Failed
        assertEquals(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE, outcome.kind
        )
    }

    @Test
    fun `apple podcasts video enclosure is unknown quality`() {
        val ref = extractApplePodcastsRef(arabicEpisodeUrl)!!
        val outcome = parseApplePodcastsPage(
            page(
                episodeId = "1000806558394",
                collectionId = "1690567404",
                title = "حلقة فيديو",
                show = "بودكاست يصير خير",
                streamUrl = "https://example.com/ep.mp4",
                mediaKinds = "\"video\""
            ),
            ref
        ) as PlatformMediaOutcome.Resolved
        assertEquals(1, outcome.options.size)
        assertEquals(
            FacebookVideoQuality.UNKNOWN,
            outcome.options[0].quality
        )
        assertEquals("بودكاست يصير خير", outcome.author)
    }

    @Test
    fun `apple podcasts other episode stream not stolen`() {
        val ref = extractApplePodcastsRef(episodeUrl)!!
        // canonical مثبَّت لكن enclosure الوحيد مملوك
        // لحلقة أخرى بعلامة contentId مختلفة قريبة.
        val html = """
            <html><head>
            <link rel="canonical" href="https://podcasts.apple.com/us/podcast/x/id1434243584?i=1000805143809">
            <meta property="og:title" content="Ep">
            </head><body><script>
            {"contentId":"1000805143809","title":"Ep"}
            ${" ".repeat(7000)}
            {"contentId":"1000802857471","mediaEnclosures":[{"streamUrl":"https://example.com/other.mp3","priceType":"STDQ","duration":1,"mediaKinds":["audio"]}]}
            </script></body></html>
        """.trimIndent()
        val outcome = parseApplePodcastsPage(html, ref)
            as PlatformMediaOutcome.Failed
        assertEquals(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED, outcome.kind
        )
    }

    @Test
    fun `linkedin author from posted on the topic og title`() {
        // شكل حي 2026-12-14: og:title بصيغة
        // «<عنوان> | <الاسم> posted on the topic | LinkedIn».
        val html = """
            <html><head>
            <meta property="og:title" content="Holiday Windows | Walmart Canada posted on the topic | LinkedIn">
            <meta property="og:image" content="https://media.licdn.com/x.jpg">
            </head><body>
            <video data-sources="[{&quot;src&quot;:&quot;https://dms.licdn.com/playlist/vid/v2/X/mp4-720p-30fp-crf28/Y/0/1?e=2&quot;}]"></video>
            </body></html>
        """.trimIndent()
        val outcome = parseLinkedInPage(html)
            as PlatformMediaOutcome.Resolved
        assertEquals("Walmart Canada", outcome.author)
        assertEquals(1, outcome.options.size)
        assertEquals(
            FacebookVideoQuality.P720, outcome.options[0].quality
        )
    }

    @Test
    fun `snapchat author from on snapchat og title`() {
        // شكل حي 2026-12-14: og:title «<الاسم> on Snapchat».
        val html = """
            <html><head>
            <meta property="og:title" content="Zachary on Snapchat">
            <meta property="og:description" content="A cat video">
            <meta property="og:video" content="https://cf-st.sc-cdn.net/c/x.mp4">
            <meta property="og:video:width" content="540">
            <meta property="og:video:height" content="960">
            </head></html>
        """.trimIndent()
        val outcome = snapchatPageOutcome(html)
            as PlatformMediaOutcome.Resolved
        assertEquals("Zachary", outcome.author)
        assertEquals(
            FacebookVideoQuality.P480, outcome.options[0].quality
        )
    }
}
