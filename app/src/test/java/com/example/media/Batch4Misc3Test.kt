package com.example.media

import com.example.ui.components.FabScrollState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * دفعة batch4-misc3: مهام 1193 و1202 و1283 و1350
 * و1386 و1544 (1247 في Batch4Misc3UiTest).
 */
class Batch4Misc3Test {

    // ---- 1193: حجم فيديو Bilibili بلا صوت مصاحب ----

    @Test
    fun `bilibili dash without mp4a audio sizes video alone`() {
        val json = """
            {"code":0,"data":{"dash":{
              "video":[{"codecs":"avc1.640028","width":1280,
                "height":720,"bandwidth":2000000,
                "baseUrl":"https://cdn.example.com/v720.m4s"}],
              "audio":[{"codecs":"ec-3","bandwidth":192000,
                "baseUrl":"https://cdn.example.com/a.ec3"}]
            }}}
        """.trimIndent()
        val outcome = parseBilibiliPlayUrl(
            json, BilibiliPageData(1L, null, null, null)
        ) as PlatformMediaOutcome.Resolved
        assertEquals(1, outcome.options.size)
        assertFalse(outcome.options[0].needsAudioMux)
        val sized = sizeBilibiliOptions(outcome.options) { 5_000_000L }
        assertEquals(5_000_000L, sized[0].sizeBytes)
        assertFalse(sized[0].needsAudioMux)
    }

    @Test
    fun `bilibili with companion audio sums or stays unknown`() {
        val video = ResolvedMediaOption(
            quality = FacebookVideoQuality.P720,
            url = "https://cdn.example.com/v.m4s",
            audioUrl = "https://cdn.example.com/a.m4s",
            needsAudioMux = true
        )
        val audio = ResolvedMediaOption(
            quality = FacebookVideoQuality.AUDIO_ONLY,
            url = "https://cdn.example.com/a.m4s"
        )
        val sizes = mapOf(video.url to 100L, audio.url to 40L)
        val sized = sizeBilibiliOptions(listOf(video, audio)) {
            sizes[it] ?: -1L
        }
        assertEquals(140L, sized[0].sizeBytes)
        assertEquals(40L, sized[1].sizeBytes)
        // فشل فحص الصوت: المجموع مجهول بصدق.
        val failed = sizeBilibiliOptions(listOf(video, audio)) {
            if (it == audio.url) -1L else 100L
        }
        assertEquals(-1L, failed[0].sizeBytes)
        assertEquals(-1L, failed[1].sizeBytes)
    }

    // ---- 1202: Spreaker يرشّح المثبَّت قبل الاختيار ----

    private fun spreakerResponse(
        downloadUrl: String,
        playbackUrl: String,
        downloadEnabled: Boolean = true
    ): String = """
        {"response":{"episode":{
          "episode_id":75635519,"type":"RECORDED",
          "title":"حلقة","download_enabled":$downloadEnabled,
          "download_url":"$downloadUrl",
          "playback_url":"$playbackUrl"
        }}}
    """.trimIndent()

    @Test
    fun `spreaker unpinned download falls back to pinned playback`() {
        val outcome = parseSpreakerResponse(
            spreakerResponse(
                downloadUrl = "https://evil.example.com/x.mp3",
                playbackUrl = "https://api.spreaker.com/v2/" +
                    "episodes/75635519/play.mp3"
            ),
            "75635519"
        ) as PlatformMediaOutcome.Resolved
        assertEquals(
            "https://api.spreaker.com/v2/episodes/75635519/play.mp3",
            outcome.options[0].url
        )
    }

    @Test
    fun `spreaker pinned download still preferred and none pinned fails`() {
        val outcome = parseSpreakerResponse(
            spreakerResponse(
                downloadUrl = "https://api.spreaker.com/v2/" +
                    "episodes/75635519/download.mp3",
                playbackUrl = "https://api.spreaker.com/v2/" +
                    "episodes/75635519/play.mp3"
            ),
            "75635519"
        ) as PlatformMediaOutcome.Resolved
        assertTrue(outcome.options[0].url.endsWith("download.mp3"))

        val failed = parseSpreakerResponse(
            spreakerResponse(
                downloadUrl = "https://evil.example.com/x.mp3",
                playbackUrl = "https://evil.example.com/y.mp3"
            ),
            "75635519"
        ) as PlatformMediaOutcome.Failed
        assertEquals(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED, failed.kind
        )
    }

    // ---- 1283: الزر العائم لا يرفرف عند حد عنصر ----

    @Test
    fun `fab does not flap crossing item boundary by one pixel`() {
        val state = FabScrollState(thresholdPx = 48)
        // نزول حقيقي يتجاوز العتبة: ينكمش.
        assertFalse(state.onScroll(5, 199, 200))
        assertFalse(state.onScroll(6, 0, 200))
        // عبور الحد ببكسل واحد ذهاباً وإياباً: لا رفرفة.
        repeat(3) {
            assertFalse(state.onScroll(5, 199, 200))
            assertFalse(state.onScroll(6, 0, 200))
        }
        // صعود فعلي فوق العتبة عبر الحد: يتوسّع.
        assertTrue(state.onScroll(5, 140, 200))
        // ونزول فعلي فوق العتبة عبر الحد: ينكمش.
        assertFalse(state.onScroll(6, 30, 200))
    }

    @Test
    fun `fab small moves inside item still respect threshold`() {
        val state = FabScrollState(thresholdPx = 48)
        assertTrue(state.onScroll(0, 30, 200))
        assertTrue(state.onScroll(0, 10, 200))
        assertFalse(state.onScroll(0, 120, 200))
        assertTrue(state.onScroll(0, 0, 200))
    }

    // ---- 1350: انتهاء رابط Streamable الموقَّع ----

    @Test
    fun `streamable signed expiry is stored in millis`() {
        val json = "{\"title\":\"x\",\"files\":{\"mp4\":{" +
            "\"url\":\"//cdn.streamable.com/video/mp4/x.mp4" +
            "?Expires=1893456000&Signature=abc\"," +
            "\"height\":720,\"size\":12345}}}"
        val outcome = parseStreamableVideo(json)
            as PlatformMediaOutcome.Resolved
        assertEquals(1893456000000L, outcome.options[0].expiresAtMs)
        assertEquals(12345L, outcome.options[0].sizeBytes)
    }

    // ---- 1386: نسبة الشخص من اسم ملف بلا امتداد ----

    private fun track(mediaUri: String) = MediaItemData(
        id = "1", title = "تسجيل", artistOrDesc = "",
        mediaUri = mediaUri, artworkUri = "",
        mediaType = MediaType.AUDIO, artist = "", album = ""
    )

    @Test
    fun `person from extensionless file name is resolved`() {
        val noExt = track(
            "file:///storage/emulated/0/Download/" +
                "الشيخ صالح الفوزان - شرح كتاب التوحيد"
        )
        assertEquals(
            "الشيخ صالح الفوزان" to ArtistNameSource.FILE_NAME,
            resolveArtistName(noExt)
        )
        val withExt = track(
            "file:///storage/emulated/0/Download/" +
                "الشيخ صالح الفوزان - شرح كتاب التوحيد.mp3"
        )
        assertEquals(
            "الشيخ صالح الفوزان" to ArtistNameSource.FILE_NAME,
            resolveArtistName(withExt)
        )
    }

    // ---- 1544: كيانات HTML الرقمية فوق BMP والفائضة ----

    @Test
    fun `html numeric entities decode full code points`() {
        assertEquals("😀", unescapeHtmlEntities("&#128512;"))
        assertEquals("😀", unescapeHtmlEntities("&#x1F600;"))
        assertEquals(
            "a & b 'c'",
            unescapeHtmlEntities("a &amp; b &#39;c&#39;")
        )
    }

    @Test
    fun `html numeric entities out of range stay literal`() {
        assertEquals(
            "&#9999999999;",
            unescapeHtmlEntities("&#9999999999;")
        )
        assertEquals(
            "&#x110000;",
            unescapeHtmlEntities("&#x110000;")
        )
        assertEquals(
            "&#99999999999999999999;",
            unescapeHtmlEntities("&#99999999999999999999;")
        )
    }
}
