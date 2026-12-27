package com.example.media

import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket
import kotlin.concurrent.thread

/**
 * دفعة 3 (مستخرجات): 417 جزء Bilibili خارج النطاق،
 * 502 روابط HLS بعد التوجيه، 833 رابط مباشر ميت،
 * 859 سقف الصورة المضمّنة، 895 تثبيت Threads،
 * 1074 رابط VK المرمّز، 1093 ترقيم عربي في المشاركة،
 * 1119 بوابتا إنستغرام مثبّتتان.
 */
class Batch3ExtractTest {

    /** خادم وهمي محلي: يردّ حسب المسار ويغلق كل اتصال. */
    private fun fakeServer(
        requests: Int,
        handler: (String) -> String
    ): Pair<Int, Thread> {
        val server = ServerSocket(0)
        val port = server.localPort
        val worker = thread(isDaemon = true) {
            repeat(requests) {
                server.accept().use { socket ->
                    val input = socket.getInputStream()
                    val request = StringBuilder()
                    var prev = 0
                    var cur = input.read()
                    while (cur != -1) {
                        request.append(cur.toChar())
                        if (prev == '\r'.code && cur == '\n'.code &&
                            request.endsWith("\r\n\r\n")
                        ) {
                            break
                        }
                        prev = cur
                        cur = input.read()
                    }
                    val path = request.toString()
                        .substringAfter(' ').substringBefore(' ')
                    socket.getOutputStream().write(
                        handler(path).toByteArray(Charsets.UTF_8)
                    )
                    socket.getOutputStream().flush()
                }
            }
            server.close()
        }
        return port to worker
    }

    private fun httpResponse(
        status: String,
        headers: Map<String, String> = emptyMap(),
        body: String = ""
    ): String {
        val all = headers + mapOf(
            "Content-Length" to body.toByteArray().size.toString(),
            "Connection" to "close"
        )
        return "HTTP/1.1 $status\r\n" +
            all.entries.joinToString("") { "${it.key}: ${it.value}\r\n" } +
            "\r\n" + body
    }

    // ---- 417 ----

    @Test
    fun `bilibili part beyond pages rejected not clamped`() {
        val html = """{"videoData":{"bvid":"BV1oMCozLEPz","aid":1,"cid":111,"title":"t","owner":{"name":"a"},"pages":[{"cid":111,"page":1,"part":"الأول"},{"cid":222,"page":2,"part":"الثاني"},{"cid":333,"page":3,"part":"الثالث"}]}}"""
        val (none, failure) = parseBilibiliPage(
            html, BilibiliRef("BV1oMCozLEPz", 5)
        )
        assertNull(none)
        assertEquals(PlatformFailureKind.NO_VIDEO_FOUND, failure)
        val (second, secondFailure) = parseBilibiliPage(
            html, BilibiliRef("BV1oMCozLEPz", 2)
        )
        assertNull(secondFailure)
        assertEquals(222L, second!!.cid)
        val (third, _) = parseBilibiliPage(
            html, BilibiliRef("BV1oMCozLEPz", 3)
        )
        assertEquals(333L, third!!.cid)
    }

    // ---- 502 ----

    @Test
    fun `hls relative urls resolve against final redirected url`() {
        val (port, worker) = fakeServer(4) { path ->
            when (path) {
                "/old/master.m3u8" -> httpResponse(
                    "302 Found",
                    mapOf("Location" to "/cdn/master.m3u8")
                )
                "/cdn/master.m3u8" -> httpResponse(
                    "200 OK", body = "#EXTM3U\n" +
                        "#EXT-X-STREAM-INF:BANDWIDTH=800000," +
                        "RESOLUTION=1280x720\nv720/index.m3u8\n"
                )
                "/cdn/v720/index.m3u8" -> httpResponse(
                    "302 Found",
                    mapOf("Location" to "/cdn2/v720/index.m3u8")
                )
                else -> httpResponse(
                    "200 OK", body = "#EXTM3U\n" +
                        "#EXT-X-MAP:URI=\"init.mp4\"\n" +
                        "#EXTINF:4,\nseg1.ts\n#EXTINF:4,\n" +
                        "sub/seg2.ts\n#EXT-X-ENDLIST\n"
                )
            }
        }
        val client = OkHttpClient()
        val (masterText, masterFinal) = fetchHlsPlaylistText(
            client, "http://127.0.0.1:$port/old/master.m3u8",
            emptyMap()
        )
        val master = parseHlsPlaylist(masterFinal, masterText)
        assertEquals(
            "http://127.0.0.1:$port/cdn/v720/index.m3u8",
            master.variants.single().url
        )
        val (variantText, variantFinal) = fetchHlsPlaylistText(
            client, master.variants.single().url, emptyMap()
        )
        val media = parseHlsPlaylist(variantFinal, variantText)
        assertEquals(
            "http://127.0.0.1:$port/cdn2/v720/init.mp4",
            media.initSegmentUrl
        )
        assertEquals(
            listOf(
                "http://127.0.0.1:$port/cdn2/v720/seg1.ts",
                "http://127.0.0.1:$port/cdn2/v720/sub/seg2.ts"
            ),
            media.segmentUrls
        )
        worker.join(5_000)
    }

    // ---- 833 ----

    @Test
    fun `direct probe 404 with video headers is honest failure`() {
        val (port, worker) = fakeServer(2) {
            httpResponse(
                "404 Not Found",
                mapOf("Content-Type" to "video/mp4"),
                body = "x".repeat(10)
            )
        }
        // ترويسات فيديو وحجم على ردّ ميت لا تجعله صالحاً،
        // وبديل Range يردّ 404 أيضاً فيبقى الفشل نهائياً.
        val probe = probeDirectUrlHeaders(
            "http://127.0.0.1:$port/dead.mp4"
        )
        assertTrue(probe.failed)
        assertEquals(404, probe.httpCode)
        worker.join(5_000)
        // نتيجة الفشل بـerrorNote لا تُخزَّن في ذاكرة الفحص.
        val cache = InspectionCache()
        val failure = probeFailureResult(
            "http://127.0.0.1:$port/dead.mp4",
            "dead.mp4", MediaType.VIDEO
        )
        assertNotNull(failure.errorNote)
        cache.put(failure.url, failure, 1_000L)
        assertNull(cache.get(failure.url, 1_000L))
    }

    @Test
    fun `direct probe 200 head stays valid`() {
        val (port, worker) = fakeServer(1) {
            httpResponse(
                "200 OK",
                mapOf(
                    "Content-Type" to "video/mp4",
                    "Accept-Ranges" to "bytes"
                ),
                body = "x".repeat(12345)
            )
        }
        val probe = probeDirectUrlHeaders(
            "http://127.0.0.1:$port/ok.mp4"
        )
        assertFalse(probe.failed)
        assertEquals(12345L, probe.contentLengthBytes)
        assertTrue(probe.acceptRanges)
        worker.join(5_000)
    }

    // ---- 859 ----

    @Test
    fun `oversized embedded picture ignored tags survive`() {
        val oversized = ByteArray(MAX_EMBEDDED_PICTURE_BYTES + 1)
        assertNull(cappedEmbeddedPicture(oversized))
        val small = ByteArray(1024)
        assertTrue(cappedEmbeddedPicture(small) === small)
        val metadata = ImportMetadata(
            title = "عنوان", artist = "فنان", album = "ألبوم",
            durationMs = 60_000L, embeddedPicture = oversized
        )
        val capped = withCappedEmbeddedPicture(metadata)
        assertNull(capped.embeddedPicture)
        assertEquals("عنوان", capped.title)
        assertEquals("فنان", capped.artist)
        assertEquals(60_000L, capped.durationMs)
        assertNotNull(importMetadataOrNull(capped))
    }

    // ---- 895 ----

    @Test
    fun `threads options require post code`() {
        val noCode = """{"video_versions":[{"type":101,"url":"https://scontent.cdninstagram.com/reply.mp4","width":720,"height":1280}],"code":"ReplyCode1"}"""
        assertTrue(
            extractThreadsVideoOptions(noCode, "WantedCode1")
                .isEmpty()
        )
        val pinned = """{"video_versions":[{"type":101,"url":"https://scontent.cdninstagram.com/main.mp4","width":720,"height":1280}],"code":"WantedCode1"}"""
        val options = extractThreadsVideoOptions(
            pinned, "WantedCode1"
        )
        assertEquals(1, options.size)
        assertTrue(options[0].url.contains("main.mp4"))
    }

    // ---- 1074 ----

    @Test
    fun `vk encoded z param extracts same ref`() {
        val expected = VkVideoRef(-8906758L, 456239217L)
        assertEquals(
            expected,
            extractVkVideoRef(
                "https://vk.com/wall-1_1?z=video-8906758" +
                    "_456239217%2Fpl_-8906758"
            )
        )
        assertEquals(
            expected,
            extractVkVideoRef(
                "https://vk.com/wall-1_1?z=video-8906758" +
                    "_456239217/pl_-8906758"
            )
        )
        // فكّ مرة واحدة فقط: الترميز المضاعف لا يُفكّ مرتين.
        assertNull(
            extractVkVideoRef(
                "https://vk.com/wall-1_1?z=video-8906758" +
                    "_456239217%252Fpl_-8906758"
            )
        )
    }

    // ---- 1093 ----

    @Test
    fun `share url strips arabic punctuation keeps balanced paren`() {
        assertEquals(
            "https://fb.watch/abc123",
            extractFirstHttpUrl("شاهد https://fb.watch/abc123؟")
        )
        assertEquals(
            "https://fb.watch/abc123",
            extractFirstHttpUrl("شاهد https://fb.watch/abc123، ثم")
        )
        assertEquals(
            "https://fb.watch/abc123",
            extractFirstHttpUrl("«https://fb.watch/abc123»")
        )
        assertEquals(
            "https://fb.watch/abc123",
            extractFirstHttpUrl("رابط https://fb.watch/abc123؛")
        )
        assertEquals(
            "https://example.com/video_(1)",
            extractFirstHttpUrl(
                "شاهد https://example.com/video_(1) الآن"
            )
        )
        assertEquals(
            "https://example.com/a",
            extractFirstHttpUrl("(شاهد https://example.com/a)")
        )
    }

    // ---- 1119 ----

    @Test
    fun `instagram gates pinned to wanted post both orders`() {
        val suggestedBlocked = """{"shortcode":"Suggested1","content_ruling":{"is_allowed_for_public":false},"is_private":true,"video_url":"https://cdn.example/suggested.mp4"}"""
        val wantedAllowed = """{"shortcode":"WantedPost1","content_ruling":{"is_allowed_for_public":true},"is_private":false,"video_url":"https://cdn.example/wanted.mp4"}"""
        // مقترح مقيّد/خاص يسبق المطلوب العام: لا حجب.
        val html1 = suggestedBlocked + wantedAllowed
        assertTrue(instagramContentAllowed(html1, "WantedPost1"))
        assertFalse(looksLikeInstagramLoginWall(html1, "WantedPost1"))
        val outcome1 = instagramPageOutcome(html1, "WantedPost1")
        assertTrue(outcome1 is InstagramPageOutcome.Resolved)
        assertTrue(
            (outcome1 as InstagramPageOutcome.Resolved)
                .options.single().url.contains("wanted.mp4")
        )
        // مقترح مسموح يسبق المطلوب المحجوب: لا تجاوز.
        val suggestedAllowed = """{"shortcode":"Suggested1","content_ruling":{"is_allowed_for_public":true},"is_private":false,"video_url":"https://cdn.example/suggested.mp4"}"""
        val wantedBlocked = """{"shortcode":"WantedPost1","content_ruling":{"is_allowed_for_public":false},"is_private":true,"video_url":"https://cdn.example/wanted.mp4"}"""
        val html2 = suggestedAllowed + wantedBlocked
        assertFalse(instagramContentAllowed(html2, "WantedPost1"))
        assertTrue(looksLikeInstagramLoginWall(html2, "WantedPost1"))
        val outcome2 = instagramPageOutcome(html2, "WantedPost1")
        assertEquals(
            InstagramFailureKind.LOGIN_WALL_OR_PRIVATE,
            (outcome2 as InstagramPageOutcome.Failed).kind
        )
        // وبالترتيب المعاكس أيضاً.
        val html3 = wantedBlocked + suggestedAllowed
        assertFalse(instagramContentAllowed(html3, "WantedPost1"))
        assertTrue(looksLikeInstagramLoginWall(html3, "WantedPost1"))
    }
}
