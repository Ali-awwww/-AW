package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 21 (حزمة B) — منصات التحميل: إعادة تحقق حي
 * يحاكي الهاتف (gzip فقط، بلا كوكيز، بلا Accept-Encoding
 * يدوي — 2026-12-13) للمنصات الـ11 التي لم تدخل عيّنة
 * الجولة 20، ومنصة جديدة بتحقق حي: Mastodon (المنصة 25)
 * بواجهة الحالة العامة بلا مصادقة. الأشكال أدناه من
 * الرد الحي نفسه (mastodon.social/@Gargron حالة فيديو
 * عامة: media_attachments بنوع video وأبعاد مقاسة ورابط
 * mp4 يدعم Range 206). Odysee فُحص حياً واستُبعد
 * وموثق في MastodonExtractor.
 */
class ContinuousRound21bTest {

    private val statusUrl =
        "https://mastodon.social/@Gargron/117634749643899696"

    // ---- كشف وتسجيل وقانونية ----

    @Test
    fun `mastodon detection registry and canonical`() {
        assertEquals("Mastodon", detectExternalPlatform(statusUrl))
        assertEquals(
            ExtractorSite.MASTODON,
            extractorSiteForPlatform("Mastodon")
        )
        assertTrue(hasRegisteredExtractor("Mastodon"))
        assertTrue(isCanonicalVideoUrl("Mastodon", statusUrl))
        assertTrue(shouldSkipRedirectResolve("Mastodon", statusUrl))
        // صفحة ملف ليست حالة واحدة.
        assertFalse(
            isCanonicalVideoUrl(
                "Mastodon", "https://mastodon.social/@Gargron"
            )
        )
        assertNull(
            extractMastodonStatusRef("https://mastodon.social/@Gargron")
        )
    }

    @Test
    fun `mastodon federated forms and lookalikes`() {
        // نسخة معروفة بمعرّف قصير قديم.
        assertEquals(
            "Mastodon",
            detectExternalPlatform("https://fosstodon.org/@user/123456")
        )
        // مضيف غريب بمعرّف ثلجي طويل: صيغة مميزة تُقبل
        // والتحقق الحاسم من واجهة النسخة.
        assertEquals(
            "Mastodon",
            detectExternalPlatform(
                "https://example.social/@user/117634749643899696"
            )
        )
        // مضيف غريب بمعرّف قصير: لا تُصنَّف منصة خطأً.
        assertNull(
            detectExternalPlatform("https://example.com/@user/123456")
        )
        // صيغة الحساب البعيد وصيغة users/statuses.
        assertEquals(
            MastodonStatusRef(
                "mastodon.social", "user", "117634749643899696"
            ),
            extractMastodonStatusRef(
                "https://mastodon.social/@user@other.social/117634749643899696"
            )
        )
        assertEquals(
            MastodonStatusRef(
                "mastodon.social", "Gargron", "117634749643899696"
            ),
            extractMastodonStatusRef(
                "https://mastodon.social/users/Gargron/statuses/117634749643899696"
            )
        )
        // مضيف الوسائط المستخرَجة لا يُصنَّف صفحة منصة
        // فيرفضه بدء التحميل بعد استخراج ناجح.
        assertNull(
            detectExternalPlatform(
                "https://files.mastodon.social/media_attachments/files/" +
                    "117/634/744/051/859/345/original/d9f7d9ce7c753fff.mp4"
            )
        )
        // منصات بصيغ مشابهة لا تُسرق: Threads وKwai.
        assertEquals(
            "Threads",
            detectExternalPlatform(
                "https://www.threads.net/@zuck/post/DgA_nk4kiBd"
            )
        )
        assertEquals(
            "Kwai",
            detectExternalPlatform(
                "https://www.kwai.com/@anaeai/video/5248251051480395931"
            )
        )
    }

    // ---- تحليل الرد الحي الشكل ----

    private fun ref() = MastodonStatusRef(
        "mastodon.social", "Gargron", "117634749643899696"
    )

    private fun statusJson(
        visibility: String = "public",
        attachments: String = """
            [{
              "id": "117634744051859345",
              "type": "video",
              "url": "https://files.mastodon.social/media_attachments/files/117/634/744/051/859/345/original/d9f7d9ce7c753fff.mp4",
              "preview_url": "https://files.mastodon.social/media_attachments/files/117/634/744/051/859/345/small/d9f7d9ce7c753fff.png",
              "meta": {"original": {"width": 720, "height": 1280,
                "frame_rate": "30/1", "duration": 60.83,
                "bitrate": 3130695}}
            }]
        """.trimIndent(),
        id: String = "117634749643899696",
        username: String = "Gargron"
    ): String = """
        {
          "id": "$id",
          "visibility": "$visibility",
          "content": "<p>Shenanigans <a href=\"https://mastodon.social/tags/Plushtodon\" class=\"mention hashtag\" rel=\"tag\">#<span>Plushtodon</span></a></p>",
          "url": "https://mastodon.social/@Gargron/117634749643899696",
          "account": {"username": "$username",
            "display_name": "Eugen Rochko"},
          "media_attachments": $attachments,
          "reblog": null
        }
    """.trimIndent()

    @Test
    fun `mastodon live shaped status resolves measured option`() {
        val outcome = parseMastodonStatus(statusJson(), ref())
        val resolved = outcome as PlatformMediaOutcome.Resolved
        assertEquals(1, resolved.options.size)
        val option = resolved.options[0]
        // البعد الأقصر المقاس 720: درجة P720 لا ادعاء.
        assertEquals(FacebookVideoQuality.P720, option.quality)
        assertTrue(option.url.endsWith(".mp4"))
        // الحجم غير معلن في الرد: لا يُخترع.
        assertEquals(-1L, option.sizeBytes)
        assertEquals("Shenanigans #Plushtodon", resolved.title)
        assertEquals("Eugen Rochko", resolved.author)
        assertTrue(resolved.thumbnailUrl!!.endsWith(".png"))
    }

    @Test
    fun `mastodon pinning rejects other status or account`() {
        val wrongId = parseMastodonStatus(
            statusJson(id = "117634749643899697"), ref()
        ) as PlatformMediaOutcome.Failed
        assertEquals(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED, wrongId.kind
        )
        val wrongUser = parseMastodonStatus(
            statusJson(username = "someoneelse"), ref()
        ) as PlatformMediaOutcome.Failed
        assertEquals(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED, wrongUser.kind
        )
    }

    @Test
    fun `mastodon non public and media less honest failures`() {
        val privateStatus = parseMastodonStatus(
            statusJson(visibility = "private"), ref()
        ) as PlatformMediaOutcome.Failed
        assertEquals(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE,
            privateStatus.kind
        )
        val imageOnly = parseMastodonStatus(
            statusJson(
                attachments = """
                    [{"id": "1", "type": "image",
                      "url": "https://files.mastodon.social/x.jpeg",
                      "preview_url": "https://files.mastodon.social/x.png",
                      "meta": {"original": {"width": 800, "height": 600}}}]
                """.trimIndent()
            ),
            ref()
        ) as PlatformMediaOutcome.Failed
        assertEquals(PlatformFailureKind.NOT_MEDIA_FILE, imageOnly.kind)
        val broken = parseMastodonStatus("not json", ref())
            as PlatformMediaOutcome.Failed
        assertEquals(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED, broken.kind
        )
    }

    @Test
    fun `mastodon audio gifv and multiple attachments`() {
        val outcome = parseMastodonStatus(
            statusJson(
                attachments = """
                    [
                      {"id": "1", "type": "gifv",
                       "url": "https://files.mastodon.social/a.mp4",
                       "preview_url": "https://files.mastodon.social/a.png",
                       "meta": {"original": {"width": 480, "height": 480}}},
                      {"id": "2", "type": "audio",
                       "url": "https://files.mastodon.social/b.mp3",
                       "preview_url": null,
                       "meta": {"original": {}}}
                    ]
                """.trimIndent()
            ),
            ref()
        ) as PlatformMediaOutcome.Resolved
        assertEquals(2, outcome.options.size)
        assertEquals(
            FacebookVideoQuality.P480, outcome.options[0].quality
        )
        assertEquals(
            FacebookVideoQuality.AUDIO_ONLY, outcome.options[1].quality
        )
    }

    @Test
    fun `mastodon reblog resolves original media`() {
        val inner = statusJson(username = "original")
            .replace("\"id\": \"117634749643899696\"",
                "\"id\": \"117634749643899600\"")
        val boosted = """
            {
              "id": "117634749643899696",
              "visibility": "public",
              "content": "",
              "account": {"username": "Gargron",
                "display_name": "Eugen Rochko"},
              "media_attachments": [],
              "reblog": $inner
            }
        """.trimIndent()
        val outcome = parseMastodonStatus(boosted, ref())
            as PlatformMediaOutcome.Resolved
        assertEquals(1, outcome.options.size)
        assertEquals("Eugen Rochko", outcome.author)
    }

    @Test
    fun `mastodon title plain text`() {
        assertEquals(
            "Hello & welcome",
            mastodonPlainTitle("<p>Hello &amp; welcome</p>")
        )
        assertNull(mastodonPlainTitle("<p></p>"))
    }

    // ---- إصلاحات كسور مثبتة حياً في إعادة التحقق ----

    @Test
    fun `facebook long dash manifest scan does not overflow`() {
        // بيان DASH مهربّ طويل: النمط القديم فاض مكدسه
        // حياً (StackOverflowError) على صفحة ريل حقيقية.
        val manifest = "<MPD>" + "x".repeat(60_000) +
            "\\\"quoted\\\"" + "y".repeat(60_000) + "</MPD>"
        val html = "{\"video_id\":\"123\"," +
            "\"dash_manifest\":\"" + manifest + "\"}"
        val matches = scanJsonStringField(
            html, Regex("\"dash_manifest\"\\s*:\\s*\"")
        )
        assertEquals(1, matches.size)
        assertEquals(manifest, matches[0].value)
        // مفاتيح hd/sd بمجموعتها وقيم مهربّة.
        val native = scanJsonStringField(
            "{\"browser_native_hd_url\":\"https:\\/\\/v.mp4\"}",
            Regex("\"browser_native_(hd|sd)_url\"\\s*:\\s*\"")
        )
        assertEquals("hd", native[0].keyGroup)
        assertEquals("https:\\/\\/v.mp4", native[0].value)
    }

    @Test
    fun `kwai seo data page resolves pinned video`() {
        val html = """
            <meta property="og:url" content="https://www.kwai.com/@baturajanews992/video/5188296880392547020">
            <meta property="og:image" content="https://cdn.example/cover.webp">
            <script>seoData:[{type:af,id:ag,innerHTML:{url:u,name:"Baturaja News. #curiosidades",description:q,thumbnailUrl:[p],contentUrl:"https:\\u002F\\u002Faws-br-cdn.kwai.net\\u002Fupic\\u002Fx.mp4?tag=1",duration:"PT8S",width:f,height:j}}]</script>
            photo_id_str:"5188296880392547020"
        """.trimIndent()
        val outcome = parseKwaiPage(html, "5188296880392547020")
            as PlatformMediaOutcome.Resolved
        assertEquals(
            "https://aws-br-cdn.kwai.net/upic/x.mp4?tag=1",
            outcome.options[0].url
        )
        assertEquals(
            FacebookVideoQuality.UNKNOWN, outcome.options[0].quality
        )
        assertEquals("Baturaja News. #curiosidades", outcome.title)
        // معرّف آخر: لا يُؤخذ فيديو غير المطلوب.
        val other = parseKwaiPage(html, "9999999999999999999")
            as PlatformMediaOutcome.Failed
        assertEquals(PlatformFailureKind.NO_VIDEO_FOUND, other.kind)
    }

    @Test
    fun `okru external embed options rejected`() {
        fun embedPage(videosJson: String): String {
            val options = "{\"flashvars\":{\"metadata\":" +
                "{\"provider\":\"OPEN_GRAPH\",\"videos\":" +
                videosJson + ",\"movie\":{\"title\":\"t\"}}}}"
            return "<div data-options=\"" +
                options.replace("\"", "&quot;") + "\"></div>"
        }
        val external = parseOkRuEmbedPage(
            embedPage(
                "[{\"name\":\"hd\"," +
                    "\"url\":\"https://coub.com/embed/1keok9?autoplay=true\"}]"
            )
        ) as PlatformMediaOutcome.Failed
        assertEquals(PlatformFailureKind.NO_VIDEO_FOUND, external.kind)
        val native = parseOkRuEmbedPage(
            embedPage(
                "[{\"name\":\"hd\"," +
                    "\"url\":\"https://vd695.okcdn.ru/?sig=x\"}]"
            )
        ) as PlatformMediaOutcome.Resolved
        assertEquals(1, native.options.size)
        assertEquals(FacebookVideoQuality.P720, native.options[0].quality)
    }

    @Test
    fun `threads generic login og is not title or author`() {
        val generic = """
            <meta property="og:title" content="Threads • Log in">
            <meta property="og:description" content="Join Threads to share ideas, ask questions, post random thoughts, find your people and more. Log in with your Instagram.">
        """.trimIndent()
        val (title, author) = threadsTitleAuthor(generic)
        assertNull(title)
        assertNull(author)
        val real = """
            <meta property="og:title" content="Mark Zuckerberg (@zuck) on Threads">
            <meta property="og:description" content="A real caption">
        """.trimIndent()
        val (realTitle, realAuthor) = threadsTitleAuthor(real)
        assertEquals("A real caption", realTitle)
        assertEquals("Mark Zuckerberg", realAuthor)
    }

    @Test
    fun `instagram title strips on instagram prefix`() {
        val html = "<meta property=\"og:title\" " +
            "content=\"Instagram on Instagram: &quot;Gingerton&quot;\">"
        assertEquals("Gingerton", instagramTitle(html))
    }
}
