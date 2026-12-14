package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 28 (حزمة B): منصتان جديدتان مثبتتان حياً —
 * Tenor (35) من صفحة عرضه وAparat (36) من واجهتها
 * العامة. الأشكال أدناه من بنى الردود الحية المثبتة
 * في التصميم. Odysee مستبعدة (401 ثم 429 من مضيف
 * بثها) وLoom مستبعدة (HLS بصوت منفصل لا يُدمج)
 * في TenorAparatExtractors، وعيّنة قائمة أُعيد
 * التحقق منها حياً بلا كسر.
 */
class ContinuousRound28bTest {

    // ---- Tenor: كشف وتسجيل وقانونية ----

    private val tenorUrl =
        "https://tenor.com/view/dhkd-gif-15573518903242917631"
    private val tenorRef = TenorRef(
        "dhkd-gif-15573518903242917631",
        "15573518903242917631"
    )

    @Test
    fun `tenor detection registry and canonical`() {
        assertEquals("Tenor", detectExternalPlatform(tenorUrl))
        assertEquals(
            ExtractorSite.TENOR,
            extractorSiteForPlatform("Tenor")
        )
        assertTrue(hasRegisteredExtractor("Tenor"))
        assertEquals(40, ExtractorSite.values().size)
        assertTrue(isCanonicalVideoUrl("Tenor", tenorUrl))
        assertTrue(shouldSkipRedirectResolve("Tenor", tenorUrl))
        assertEquals(tenorRef, extractTenorRef(tenorUrl))
        // بحث ومستخدم ليسا GIF واحداً.
        assertFalse(
            isCanonicalVideoUrl(
                "Tenor", "https://tenor.com/search/dhkd-gifs"
            )
        )
        assertFalse(
            isCanonicalVideoUrl(
                "Tenor", "https://tenor.com/users/dhkd"
            )
        )
        // مضيف الوسائط لا يُصنَّف صفحة.
        assertNull(
            detectExternalPlatform(
                "https://media.tenor.com/abc/dhkd.mp4"
            )
        )
        assertNull(
            detectExternalPlatform(
                "https://tenor.com.evil.example/view/x-12345"
            )
        )
    }

    private fun tenorHtml(
        pinId: String = "15573518903242917631",
        videoMetas: String = """
            <meta class="dynamic" property="og:video" content="https://media.tenor.com/2CBA7jKgBv8AAAPo/dhkd.mp4">
            <meta class="dynamic" property="og:video:type" content="video/mp4">
            <meta class="dynamic" property="og:video:width" content="400">
            <meta class="dynamic" property="og:video:height" content="222">
            <meta class="dynamic" property="og:video" content="https://media.tenor.com/2CBA7jKgBv8AAAPs/dhkd.webm">
            <meta class="dynamic" property="og:video:type" content="video/webm">
            <meta class="dynamic" property="og:video:width" content="400">
            <meta class="dynamic" property="og:video:height" content="222">
        """.trimIndent()
    ): String = """
        <html><head>
        <meta class="dynamic" property="og:title" content="Dhkd GIF - Dhkd - Discover &amp; Share GIFs">
        <meta class="dynamic" property="og:url" content="https://media1.tenor.com/m/2CBA7jKgBv8AAAAC/dhkd.gif">
        <meta class="dynamic" property="og:image" content="https://media1.tenor.com/m/2CBA7jKgBv8AAAAC/dhkd.gif">
        $videoMetas
        <script type="application/ld+json">{"@type":"Article","author":"DHKD","url":"https:\u002F\u002Ftenor.com\u002Fview\u002Fdhkd-gif-$pinId"}</script>
        </head><body>
        <a href="https://media.tenor.com/fpS21FGP-M0AAAP1/kpop.mp4">مقترح</a>
        </body></html>
    """.trimIndent()

    @Test
    fun `tenor page resolves pinned mp4 not webm or related`() {
        val outcome = parseTenorPage(tenorHtml(), tenorRef)
        assertTrue(outcome is PlatformMediaOutcome.Resolved)
        outcome as PlatformMediaOutcome.Resolved
        assertEquals("Dhkd GIF - Dhkd", outcome.title)
        assertEquals("DHKD", outcome.author)
        assertEquals(
            "https://media1.tenor.com/m/2CBA7jKgBv8AAAAC/dhkd.gif",
            outcome.thumbnailUrl
        )
        assertEquals(1, outcome.options.size)
        val option = outcome.options[0]
        assertEquals(
            "https://media.tenor.com/2CBA7jKgBv8AAAPo/dhkd.mp4",
            option.url
        )
        assertEquals(400, option.width)
        assertEquals(222, option.height)
        // البعد الأقصر المقاس 222 = SD بصدق.
        assertEquals(FacebookVideoQuality.SD, option.quality)
    }

    @Test
    fun `tenor pinning and walls`() {
        fun kind(html: String): PlatformFailureKind =
            (parseTenorPage(html, tenorRef)
                as PlatformMediaOutcome.Failed).kind
        // صفحة GIF آخر لا تُقدَّم (تثبيت المعرّف).
        assertEquals(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED,
            kind(tenorHtml(pinId = "99999999999999999999"))
        )
        // فيديو على مضيف غريب لا يُقدَّم.
        assertEquals(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED,
            kind(
                tenorHtml(
                    videoMetas = """
                        <meta property="og:video" content="https://evil.example/v.mp4">
                        <meta property="og:video:type" content="video/mp4">
                    """.trimIndent()
                )
            )
        )
        // صورة gif وحدها بلا mp4 ليست ملف وسائط.
        assertEquals(
            PlatformFailureKind.NOT_MEDIA_FILE,
            kind(tenorHtml(videoMetas = ""))
        )
    }

    // ---- Aparat: كشف وتسجيل وقانونية ----

    private val aparatUrl = "https://www.aparat.com/v/rajj65c"

    @Test
    fun `aparat detection registry and canonical`() {
        assertEquals(
            "Aparat", detectExternalPlatform(aparatUrl)
        )
        assertEquals(
            ExtractorSite.APARAT,
            extractorSiteForPlatform("Aparat")
        )
        assertTrue(hasRegisteredExtractor("Aparat"))
        assertTrue(isCanonicalVideoUrl("Aparat", aparatUrl))
        assertTrue(
            shouldSkipRedirectResolve("Aparat", aparatUrl)
        )
        assertEquals("rajj65c", extractAparatHash(aparatUrl))
        assertEquals(
            "rajj65c",
            extractAparatHash(
                "https://www.aparat.com/video/video/embed/" +
                    "videohash/rajj65c/vt/frame"
            )
        )
        // قناة وقائمة ليستا فيديو واحداً.
        assertFalse(
            isCanonicalVideoUrl(
                "Aparat", "https://www.aparat.com/Ketab_tv"
            )
        )
        assertFalse(
            isCanonicalVideoUrl(
                "Aparat",
                "https://www.aparat.com/playlist/123"
            )
        )
        // مضيف الوسائط لا يُصنَّف صفحة.
        assertNull(
            detectExternalPlatform(
                "https://caspian4.asset.aparat.com/x.mp4"
            )
        )
        assertNull(
            detectExternalPlatform(
                "https://aparat.com.evil.example/v/rajj65c"
            )
        )
    }

    // JWT حمولته {"exp":1797252532} كما في الرد الحي.
    private val aparatToken =
        "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9." +
            "eyJleHAiOjE3OTcyNTI1MzJ9.signature"

    private fun aparatJson(
        extra: String = "",
        tiers: String = """
            "file_link_all":[
              {"profile":"144p","urls":["https://caspian4.asset.aparat.com/aparat-video/x-144p.mp4?wmsAuthSign=$aparatToken"]},
              {"profile":"360p","urls":["https://caspian4.asset.aparat.com/aparat-video/x-360p.mp4?wmsAuthSign=$aparatToken"]},
              {"profile":"1080p","urls":["https://caspian4.asset.aparat.com/aparat-video/x-1080p.mp4?wmsAuthSign=$aparatToken"]}
            ],
        """.trimIndent()
    ): String = """
        {"video":{
          "uid":"rajj65c","title":"عنوان الفيديو",
          "sender_name":"شبكة کتاب","username":"Ketab_tv",
          "big_poster":"https://static.cdn.asset.aparat.com/avt/x.jpg",
          "cost_type":{"type":"free"},
          "watch_action":{"type":"watch"},
          "process":"done","isHidden":null,
          $tiers
          "duration":612$extra
        }}
    """.trimIndent()

    @Test
    fun `aparat response resolves pinned tiers with expiry`() {
        val outcome = parseAparatResponse(aparatJson(), "rajj65c")
        assertTrue(outcome is PlatformMediaOutcome.Resolved)
        outcome as PlatformMediaOutcome.Resolved
        assertEquals("عنوان الفيديو", outcome.title)
        assertEquals("شبكة کتاب", outcome.author)
        assertEquals(
            "https://static.cdn.asset.aparat.com/avt/x.jpg",
            outcome.thumbnailUrl
        )
        assertEquals(3, outcome.options.size)
        val best = outcome.options.first()
        assertEquals(FacebookVideoQuality.P1080, best.quality)
        assertEquals(1080, best.height)
        // العرض لا تعلنه الواجهة فلا يُخترع.
        assertEquals(0, best.width)
        assertEquals(1797252532000L, best.expiresAtMs)
        assertEquals(
            FacebookVideoQuality.P360,
            outcome.options[1].quality
        )
        assertEquals(
            FacebookVideoQuality.SD,
            outcome.options.last().quality
        )
    }

    @Test
    fun `aparat walls classified honestly`() {
        fun kind(json: String): PlatformFailureKind =
            (parseAparatResponse(json, "rajj65c")
                as PlatformMediaOutcome.Failed).kind
        // غير الموجود حياً: 404 بأخطاء JSON.
        assertEquals(
            PlatformFailureKind.NO_VIDEO_FOUND,
            kind(
                """{"errors":[{"status":404,""" +
                    """"detail":"not found"}]}"""
            )
        )
        // مدفوع ومخفي وفعل مشاهدة غير watch.
        assertEquals(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE,
            kind(
                aparatJson().replace(
                    "\"type\":\"free\"", "\"type\":\"paid\""
                )
            )
        )
        assertEquals(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE,
            kind(
                aparatJson().replace(
                    "\"isHidden\":null", "\"isHidden\":true"
                )
            )
        )
        assertEquals(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE,
            kind(
                aparatJson().replace(
                    "\"type\":\"watch\"", "\"type\":\"login\""
                )
            )
        )
        // معالجة لم تنتهِ: إعادة فحص لها معنى.
        assertEquals(
            PlatformFailureKind.PLATFORM_BLOCKED,
            kind(
                aparatJson().replace(
                    "\"process\":\"done\"",
                    "\"process\":\"converting\""
                )
            )
        )
        // فيديو آخر لا يُقدَّم (تثبيت uid).
        assertEquals(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED,
            kind(
                aparatJson().replace(
                    "\"uid\":\"rajj65c\"", "\"uid\":\"other99\""
                )
            )
        )
        // درجات على مضيف غريب لا تُقدَّم.
        assertEquals(
            PlatformFailureKind.NO_VIDEO_FOUND,
            kind(
                aparatJson(
                    tiers = """
                        "file_link_all":[{"profile":"720p",
                          "urls":["https://evil.example/v.mp4"]}],
                    """.trimIndent()
                )
            )
        )
    }
}
