package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 30 (حزمة B): Kick (المنصة 38) مثبتة حياً —
 * واجهة مقاطع عامة بلا مصادقة، تثبيت على clip.id،
 * خصوصية public حصراً، master بدرجة مقاسة أو
 * playlist مباشرة UNKNOWN. الأشكال أدناه من بنى
 * الردود الحية 2026-12-14. VOD مستبعد بالأدلة و
 * Twitch بقيت مهلة GQL (KickExtractor).
 */
class ContinuousRound30bTest {

    private val clipId = "clip_01M9T7BKAN0Y3MZRYQJVSY37HG"
    private val clipUrl =
        "https://kick.com/officialjaidynalexxis/clips/$clipId"

    private val clipJson = """
        {"clip":{"id":"$clipId","livestream_id":"143689643",
        "title":"CHRISEAN ?!?!?! ",
        "clip_url":"https:\/\/clips.kick.com\/clips\/d5\/$clipId\/master.m3u8",
        "thumbnail_url":"https:\/\/clips.kick.com\/clips\/d5\/$clipId\/thumbnail.webp",
        "privacy":"public","duration":180,"is_mature":false,
        "video_url":"https:\/\/clips.kick.com\/clips\/d5\/$clipId\/master.m3u8",
        "channel":{"id":114056360,"username":"officialjaidynalexxis",
        "slug":"officialjaidynalexxis"}}}
    """.trimIndent()

    private val masterPlaylist = """
        #EXTM3U
        #EXT-X-VERSION:4
        #EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="subs",NAME="English",LANGUAGE="en",DEFAULT=NO,AUTOSELECT=YES,URI="subtitles_en.m3u8"
        #EXT-X-STREAM-INF:BANDWIDTH=8316067,CODECS="avc1.64002A,mp4a.40.2",RESOLUTION=1920x1080,FRAME-RATE=60.000,SUBTITLES="subs"
        playlist.m3u8
    """.trimIndent()

    @Test
    fun `kick detection registry and canonical`() {
        assertEquals("Kick", detectExternalPlatform(clipUrl))
        assertEquals(
            "Kick",
            detectExternalPlatform("https://www.kick.com/xqc")
        )
        assertEquals(
            ExtractorSite.KICK, extractorSiteForPlatform("Kick")
        )
        assertTrue(hasRegisteredExtractor("Kick"))
        assertEquals(41, ExtractorSite.values().size)
        assertTrue(isCanonicalVideoUrl("Kick", clipUrl))
        assertTrue(shouldSkipRedirectResolve("Kick", clipUrl))
        // صفحة قناة وبث وتسجيل VOD ليست مقطعاً واحداً.
        assertFalse(
            isCanonicalVideoUrl("Kick", "https://kick.com/xqc")
        )
        assertFalse(
            isCanonicalVideoUrl(
                "Kick",
                "https://kick.com/xqc/videos/" +
                    "01a270cd-fac8-71fa-94f6-f3f3c0af0ee8"
            )
        )
        // kick.com/clips/<id> وحده 404 حياً — ليس قانونياً.
        assertFalse(
            isCanonicalVideoUrl(
                "Kick", "https://kick.com/clips/$clipId"
            )
        )
        // نطاق الوسائط ملف مستخرَج لا صفحة.
        assertNull(
            detectExternalPlatform(
                "https://clips.kick.com/clips/d5/$clipId/master.m3u8"
            )
        )
        assertNull(extractKickClipId("https://kick.evil.com/x/clips/$clipId"))
    }

    @Test
    fun `kick clip parse pins id and reads fields`() {
        val result = parseKickClip(clipJson, clipId)
        val info = (result as KickParseResult.Info).info
        assertEquals("CHRISEAN ?!?!?! ", info.title)
        assertEquals("officialjaidynalexxis", info.author)
        assertEquals(
            "https://clips.kick.com/clips/d5/$clipId/master.m3u8",
            info.playlistUrl
        )
        assertTrue(info.thumbnailUrl!!.endsWith("thumbnail.webp"))
    }

    @Test
    fun `kick clip walls are honest`() {
        // معرّف مختلف: لا يُنزَّل مقطع غير المطلوب.
        val other = parseKickClip(
            clipJson, "clip_01M9T7CJAWKSH6QEJ7N6Z1NQ39"
        )
        assertEquals(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED,
            (other as KickParseResult.Failed).kind
        )
        val privateClip = parseKickClip(
            clipJson.replace(
                "\"privacy\":\"public\"", "\"privacy\":\"private\""
            ),
            clipId
        )
        assertEquals(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE,
            (privateClip as KickParseResult.Failed).kind
        )
        val mature = parseKickClip(
            clipJson.replace(
                "\"is_mature\":false", "\"is_mature\":true"
            ),
            clipId
        )
        assertEquals(
            PlatformFailureKind.AGE_RESTRICTED,
            (mature as KickParseResult.Failed).kind
        )
        // رابط قائمة لا يحمل معرّف المقطع: تثبيت مكسور.
        val foreign = parseKickClip(
            clipJson.replace(
                "\\/d5\\/$clipId\\/master.m3u8",
                "\\/d5\\/clip_01M9T7CJAWKSH6QEJ7N6Z1NQ39\\/master.m3u8"
            ),
            clipId
        )
        assertEquals(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED,
            (foreign as KickParseResult.Failed).kind
        )
        val broken = parseKickClip("{\"message\":\"Clip not found\"}", clipId)
        assertEquals(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED,
            (broken as KickParseResult.Failed).kind
        )
    }

    @Test
    fun `kick master playlist measured variant subtitles ignored`() {
        val options = parseKickMasterPlaylist(
            masterPlaylist,
            "https://clips.kick.com/clips/d5/$clipId/master.m3u8"
        )
        assertEquals(1, options.size)
        assertEquals(FacebookVideoQuality.P1080, options[0].quality)
        assertEquals(1920, options[0].width)
        assertEquals(1080, options[0].height)
        assertEquals(
            "https://clips.kick.com/clips/d5/$clipId/playlist.m3u8",
            options[0].url
        )
        assertEquals(-1L, options[0].sizeBytes)
    }
}
