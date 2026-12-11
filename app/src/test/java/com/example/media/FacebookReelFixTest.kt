package com.example.media

import com.example.ui.screens.resolveInAppBrowserNavigation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * إصلاح ريل فيسبوك (2026-12-11، رابط علي): بيان DASH بصيغة
 * MPD XML، اعتراض fb:// في متصفح التطبيق، وتصنيف صفحة
 * الجدار/الفحص بدل «لم يتم العثور على فيديو».
 */
class FacebookReelFixTest {

    /** بيان MPD XML كما يصل مضمّناً (مقتبس JSON) — ريل عمودي. */
    private fun mpdXmlHtml(key: String = "dash_manifest"): String {
        val mpd = "<?xml version=\\\"1.0\\\" encoding=\\\"UTF-8\\\"?>" +
            "<MPD xmlns=\\\"urn:mpeg:dash:schema:mpd:2011\\\" type=\\\"static\\\"><Period id=\\\"0\\\">" +
            "<AdaptationSet id=\\\"0\\\" contentType=\\\"video\\\">" +
            "<Representation id=\\\"1v\\\" bandwidth=\\\"140725\\\" codecs=\\\"av01.0.04M.08\\\" mimeType=\\\"video/mp4\\\" width=\\\"540\\\" height=\\\"960\\\">" +
            "<BaseURL>https://video-atl3-2.xx.fbcdn.net/o1/v/540.mp4?oe=695A1234&amp;oh=abc</BaseURL></Representation>" +
            "<Representation id=\\\"2v\\\" bandwidth=\\\"976057\\\" codecs=\\\"av01.0.08M.08\\\" mimeType=\\\"video/mp4\\\" width=\\\"1080\\\" height=\\\"1920\\\">" +
            "<BaseURL>https://video-atl3-2.xx.fbcdn.net/o1/v/1080.mp4?oe=695A1234</BaseURL></Representation>" +
            "<Representation id=\\\"3v\\\" bandwidth=\\\"2000000\\\" codecs=\\\"avc1.640028\\\" mimeType=\\\"video/mp4\\\" width=\\\"720\\\" height=\\\"1280\\\">" +
            "<BaseURL>https://video-atl3-2.xx.fbcdn.net/o1/v/720avc.mp4?oe=695A1234</BaseURL></Representation>" +
            "</AdaptationSet>" +
            "<AdaptationSet id=\\\"1\\\" contentType=\\\"audio\\\">" +
            "<Representation id=\\\"4a\\\" bandwidth=\\\"49777\\\" codecs=\\\"mp4a.40.5\\\" mimeType=\\\"audio/mp4\\\">" +
            "<BaseURL>https://video-atl3-2.xx.fbcdn.net/o1/a/audio.mp4?oe=695A1234</BaseURL></Representation>" +
            "</AdaptationSet></Period></MPD>"
        return "<html><head><title>Reel</title></head><body>\"$key\":\"$mpd\"</body></html>"
    }

    @Test
    fun `parseFacebookDashOptions reads MPD XML ladder by short side with audio`() {
        val options = parseFacebookDashOptions(mpdXmlHtml())
        // 540×960 → 480p، 720×1280 → 720p، 1080×1920 → 1080p.
        assertEquals(3, options.size)
        assertEquals(FacebookVideoQuality.P480, options[0].quality)
        assertEquals(FacebookVideoQuality.P720, options[1].quality)
        assertEquals(FacebookVideoQuality.P1080, options[2].quality)
        for (option in options) {
            assertTrue(option.needsAudioMux)
            assertEquals(
                "https://video-atl3-2.xx.fbcdn.net/o1/a/audio.mp4?oe=695A1234",
                option.audioUrl
            )
        }
        // كيان &amp; في BaseURL يُفكّ.
        assertEquals(
            "https://video-atl3-2.xx.fbcdn.net/o1/v/540.mp4?oe=695A1234&oh=abc",
            options[0].url
        )
    }

    @Test
    fun `parseFacebookDashOptions reads dash_manifest_xml_string key`() {
        val options = parseFacebookDashOptions(mpdXmlHtml("dash_manifest_xml_string"))
        assertEquals(3, options.size)
    }

    @Test
    fun `AV1-only ladder yields to progressive but remains as fallback`() {
        val av1Only = mpdXmlHtml().replace("avc1.640028", "av01.0.08M.08")
        assertTrue(facebookDashIsAv1Only(av1Only))
        val withProgressive = av1Only +
            "\"browser_native_hd_url\":\"https://video-atl3-2.xx.fbcdn.net/v/hd.mp4?oe=695A1234\""
        val preferred = extractFacebookVideoOptions(withProgressive)
        assertEquals(1, preferred.size)
        assertEquals(FacebookVideoQuality.HD, preferred[0].quality)
        // بلا تدريجي يبقى سلّم DASH.
        assertEquals(3, extractFacebookVideoOptions(av1Only).size)
        // بيان فيه AVC ليس AV1 وحده.
        assertFalse(facebookDashIsAv1Only(mpdXmlHtml()))
    }

    @Test
    fun `resolveInAppBrowserNavigation converts fb scheme and blocks unknown`() {
        assertEquals(
            "https://www.facebook.com/reel/3212318338973508/",
            resolveInAppBrowserNavigation("fb://fullscreen_video/3212318338973508")
        )
        assertEquals(
            "https://www.facebook.com/reel/42/",
            resolveInAppBrowserNavigation("fb://video/42?x=1")
        )
        assertEquals(
            "https://www.facebook.com/reel/42/",
            resolveInAppBrowserNavigation("https://www.facebook.com/reel/42/")
        )
        assertNull(resolveInAppBrowserNavigation("fb://profile/123"))
        assertNull(resolveInAppBrowserNavigation("intent://scan#Intent;scheme=zxing;end"))
        assertNull(resolveInAppBrowserNavigation("tel:+963000000000"))
    }

    @Test
    fun `wall page is classified as needs browser not no video`() {
        val wall = "<html><head><title>Facebook</title></head><body>" +
            "<form id=\"login_form\" action=\"/login.php\"></form></body></html>"
        val outcome = facebookPageOutcome(wall, "3212318338973508")
        assertTrue(outcome is FacebookPageOutcome.Failed)
        assertEquals(
            FacebookFailureKind.WALL_NEEDS_BROWSER,
            (outcome as FacebookPageOutcome.Failed).kind
        )
        assertTrue(
            facebookFailureMessage(FacebookFailureKind.WALL_NEEDS_BROWSER)
                .contains("متصفح التطبيق")
        )
        // صفحة بلا عنوان وبلا علامات جدار تبقى «لا فيديو».
        val plain = "<html><head><title>Facebook</title></head><body>some page</body></html>"
        val plainOutcome = facebookPageOutcome(plain, "3212318338973508")
        assertEquals(
            FacebookFailureKind.NO_VIDEO_FOUND,
            (plainOutcome as FacebookPageOutcome.Failed).kind
        )
    }
}
