package com.example.media

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.R
import com.example.ui.screens.resolveInAppBrowserNavigation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

/**
 * الجولة المستمرة 8 (ملاحظتا كونان 2026-12-12):
 * cleartext العالمي وallowBackup بقواعد فارغة.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ContinuousRound8Test {

    @Test
    fun `known platform http urls upgrade to https`() {
        assertEquals(
            "https://www.facebook.com/reel/123/",
            upgradeKnownPlatformToHttps("http://www.facebook.com/reel/123/")
        )
        assertEquals(
            "https://www.youtube.com/watch?v=abc",
            upgradeKnownPlatformToHttps("http://www.youtube.com/watch?v=abc")
        )
        assertEquals(
            "https://t.me/channel/1",
            upgradeKnownPlatformToHttps("http://t.me/channel/1")
        )
        assertEquals(
            "https://ok.ru/video/1",
            upgradeKnownPlatformToHttps("http://ok.ru/video/1")
        )
    }

    @Test
    fun `unknown http direct urls stay untouched`() {
        // تنزيل مباشر/HLS من مضيف يختاره المستخدم: لا كسر.
        assertEquals(
            "http://example.com/movie.mp4",
            upgradeKnownPlatformToHttps("http://example.com/movie.mp4")
        )
        assertEquals(
            "http://192.168.1.10:8080/stream.m3u8",
            upgradeKnownPlatformToHttps("http://192.168.1.10:8080/stream.m3u8")
        )
        // https لا يُمسّ أبداً، ولا روابط بلا مخطط.
        assertEquals(
            "https://www.facebook.com/reel/123/",
            upgradeKnownPlatformToHttps("https://www.facebook.com/reel/123/")
        )
        assertEquals(
            "www.facebook.com/reel/123/",
            upgradeKnownPlatformToHttps("www.facebook.com/reel/123/")
        )
    }

    @Test
    fun `facebook normalize upgrades scheme before cookies`() {
        assertEquals(
            "https://www.facebook.com/reel/123/",
            normalizeFacebookUrl("http://www.facebook.com/reel/123/?fbclid=x")
        )
    }

    @Test
    fun `in app browser upgrades known platforms only`() {
        assertEquals(
            "https://www.instagram.com/reel/abc/",
            resolveInAppBrowserNavigation("http://www.instagram.com/reel/abc/")
        )
        assertEquals(
            "http://example.com/page",
            resolveInAppBrowserNavigation("http://example.com/page")
        )
    }

    @Test
    fun `http cover tries https first then falls back`() {
        assertEquals(
            listOf("https://cdn.example.com/a.jpg", "http://cdn.example.com/a.jpg"),
            coverUrlAttempts("http://cdn.example.com/a.jpg")
        )
        assertEquals(
            listOf("https://cdn.example.com/a.jpg"),
            coverUrlAttempts("https://cdn.example.com/a.jpg")
        )
    }

    @Test
    fun `imgur prefers twitter stream over gif og video`() {
        val html = """
            <meta property="og:title" content="Demolition Man">
            <meta property="og:image" content="https://i.imgur.com/V1bfdrB.jpg?fbplay">
            <meta property="og:video" content="https://i.imgur.com/V1bfdrB.gif">
            <meta property="og:video:type" content="video/mp4">
            <meta property="og:video:height" content="540">
            <meta name="twitter:player:stream" content="https://i.imgur.com/V1bfdrB.mp4">
        """.trimIndent()
        val outcome = parseImgurPage(html)
        assertTrue(outcome is PlatformMediaOutcome.Resolved)
        outcome as PlatformMediaOutcome.Resolved
        assertEquals("https://i.imgur.com/V1bfdrB.mp4", outcome.options[0].url)
        assertEquals(FacebookVideoQuality.P480, outcome.options[0].quality)
        assertEquals("Demolition Man", outcome.title)
        assertEquals("uOXPQwu", extractImgurId("https://imgur.com/uOXPQwu"))
        assertEquals(
            "uOXPQwu",
            extractImgurId("https://imgur.com/gallery/some-slug-uOXPQwu")
        )
        assertEquals(null, extractImgurId("https://imgur.com/"))
        assertEquals("Imgur", detectExternalPlatform("https://imgur.com/uOXPQwu"))
        // رابط الوسائط المباشر لا يُصنَّف صفحة منصة.
        assertEquals(null, detectExternalPlatform("https://i.imgur.com/uOXPQwu.mp4"))
        assertTrue(
            parseImgurPage("<html></html>") is PlatformMediaOutcome.Failed
        )
    }

    @Test
    fun `kwai parses video object and rejects mismatched id`() {
        val html = """
            <script type="application/ld+json" id="VideoObject">
            {"@type":"VideoObject","name":"clip","contentUrl":"https://aws-br-cdn.kwai.net/upic/x.mp4?tag=1",
             "url":"https://www.kwai.com/@wowqb400/video/5236710577228737003",
             "thumbnailUrl":"https://cdn.example.com/t.webp","height":1280,
             "creator":{"mainEntity":{"name":"DEUS E FIEL","alternateName":"wowqb400"}}}
            </script>
        """.trimIndent()
        val outcome = parseKwaiPage(html, "5236710577228737003")
        assertTrue(outcome is PlatformMediaOutcome.Resolved)
        outcome as PlatformMediaOutcome.Resolved
        assertEquals(
            "https://aws-br-cdn.kwai.net/upic/x.mp4?tag=1",
            outcome.options[0].url
        )
        assertEquals(FacebookVideoQuality.P1080, outcome.options[0].quality)
        assertEquals("DEUS E FIEL", outcome.author)
        assertTrue(
            parseKwaiPage(html, "9999999999999999999")
                is PlatformMediaOutcome.Failed
        )
        assertEquals(
            "5236710577228737003",
            extractKwaiVideoId(
                "https://www.kwai.com/@wowqb400/video/5236710577228737003"
            )
        )
        // بلا @user صفحة عامة بفيديوهات أخرى — تُرفض.
        assertEquals(
            null,
            extractKwaiVideoId("https://www.kwai.com/video/5236710577228737003")
        )
        assertEquals(39, ExtractorSite.values().size) // الجولة 27ب: VK Video وVocaroo وiFunny
    }

    private fun rules(resId: Int): Pair<Set<String>, Set<String>> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val parser = context.resources.getXml(resId)
        val includes = mutableSetOf<String>()
        val excludes = mutableSetOf<String>()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                val domain = parser.getAttributeValue(null, "domain")
                val path = parser.getAttributeValue(null, "path")
                if (domain != null && path != null) {
                    when (parser.name) {
                        "include" -> includes += "$domain:$path"
                        "exclude" -> excludes += "$domain:$path"
                    }
                }
            }
            event = parser.next()
        }
        return includes to excludes
    }

    @Test
    fun `backup rules keep settings and playlists and exclude cookies`() {
        // التزام فريم في الغرفة: الكوكيز/الجلسات خارج النسخ،
        // والإعدادات والقوائم (في قاعدة المكتبة) تبقى.
        // الآلية قائمة سماح: بوجود <include> ينسخ النظام
        // المدرج فقط (وثائق Auto Backup الرسمية)، فلا حاجة
        // لعناصر <exclude> — وكانت زائدة فأسقطها lintVitalRelease.
        // لذلك يفرض الاختبار تطابقاً دقيقاً مع قائمة السماح:
        // أي إضافة جديدة للنسخ يجب أن تمرّ من هنا قصداً.
        val sensitive = setOf(
            "sharedpref:media_player_storage.xml",
            "sharedpref:media_player_downloads_prefs.xml",
            "sharedpref:facebook_parser.xml",
            "file:app_webview/",
            "external:."
        )
        val allowlist = setOf(
            "sharedpref:vibe_player_eq.xml",
            "sharedpref:aw_player_banners_prefs.xml",
            "sharedpref:app_update_check.xml",
            "sharedpref:vibe_player_checkpoints.xml",
            // الجولة 23 (حزمة E): سجل حالات واتساب
            // المحفوظة وإعدادات التشغيل/الترجمة.
            "sharedpref:whatsapp_status_prefs.xml",
            "sharedpref:vibe_player_playback.xml",
            "database:aw_library.db",
            "database:aw_library.db-wal",
            // الجولة 21 (حزمة C): أغلفة يدوية وترجمات
            // خارجية في تخزين دائم — اختيار المستخدم
            // يرافق النسخ التلقائي، بلا كوكيز ولا جلسات.
            "file:manual_artwork/",
            "file:subtitles/"
        )
        for (resId in listOf(R.xml.backup_rules, R.xml.data_extraction_rules)) {
            val (includes, excludes) = rules(resId)
            assertEquals(
                "backup allowlist must match exactly",
                allowlist,
                includes
            )
            assertTrue(
                "no sensitive data included",
                includes.intersect(sensitive).isEmpty()
            )
            assertTrue(
                "redundant excludes dropped for lint: $excludes",
                excludes.isEmpty()
            )
        }
    }
}
