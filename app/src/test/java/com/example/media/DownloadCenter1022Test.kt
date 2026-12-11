package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اختبارات مركز التحميل v1.0.22 — الشريحة B: تنزيل فيديو
 * فيسبوك العام (RESEARCH-1.0.22.md).
 *
 * اختبار JVM عادٍ: كل ما هنا دروز نقية بلا Android — تطبيع
 * الرابط، ونموذج الجودة واختيار الافتراضي، وتصنيف الفشل
 * ورسائله العشر، واستخراج P1–P3 وفكّ ترميزها، والتحقق من
 * رابط الوسائط، وتعقيم العنوان، وتقسيم نتيجة الصفحة
 * الثلاثي (F-4/N-2/L-1 + V-1)، ومعرّف الفيديو والصيغة
 * البديلة، وسقف الجسم، وعدّاد F-4، ودرز نتيجة بوابة الفحص،
 * ودرز البوابة الثانية، ومصدر الصوت. الجلب الشبكي نفسه
 * (صفحة حية، وWorkManager، وحلّ Intent على جهاز حقيقي)
 * لا يعمل في JVM — يغطيه هاتف علي + CI كما هو مسجَّل في
 * BUILD-1.0.22.
 */
class DownloadCenter1022Test {

    // --- تطبيع الرابط — قائمة التتبع المثبَّتة في RESEARCH-1.0.22 §3.1 ---

    @Test
    fun `normalisation strips the pinned facebook tracking params`() {
        assertEquals(
            "https://www.facebook.com/watch/?v=123",
            normalizeFacebookUrl("https://www.facebook.com/watch/?v=123&mibextid=abc")
        )
        assertEquals(
            "https://www.facebook.com/watch/?v=123",
            normalizeFacebookUrl("https://www.facebook.com/watch/?v=123&rdid=xyz")
        )
        assertEquals(
            "https://www.facebook.com/watch/?v=123",
            normalizeFacebookUrl("https://www.facebook.com/watch/?v=123&s=AbC")
        )
        assertEquals(
            "https://www.facebook.com/watch/?v=123",
            normalizeFacebookUrl("https://www.facebook.com/watch/?v=123&__cft__=x&__tn__=y")
        )
        assertEquals(
            "https://www.facebook.com/watch/?v=123",
            normalizeFacebookUrl("https://www.facebook.com/watch/?v=123&fbclid=AbC")
        )
        assertEquals(
            "https://www.facebook.com/watch/?v=123",
            normalizeFacebookUrl("https://www.facebook.com/watch/?v=123&utm_source=x&utm_medium=y")
        )
        // متغيرات mibextid: أي اسم يبدأ بـ mibextid يُجرَّد.
        assertEquals(
            "https://www.facebook.com/watch/?v=123",
            normalizeFacebookUrl("https://www.facebook.com/watch/?v=123&mibextidXYZ=1")
        )
    }

    @Test
    fun `normalisation preserves unrelated params and trims whitespace`() {
        assertEquals(
            "https://www.facebook.com/watch/?v=123",
            normalizeFacebookUrl("  https://www.facebook.com/watch/?v=123  ")
        )
        assertEquals(
            "https://www.facebook.com/reel/123",
            normalizeFacebookUrl("https://www.facebook.com/reel/123")
        )
        assertEquals(
            "https://www.facebook.com/watch/?v=123&x=1",
            normalizeFacebookUrl("https://www.facebook.com/watch/?mibextid=abc&v=123&rdid=xyz&x=1")
        )
    }

    @Test
    fun `normalised share link still counts as a canonical video`() {
        val normalised = normalizeFacebookUrl(
            "https://www.facebook.com/share/abc?mibextid=xyz"
        )
        assertEquals("https://www.facebook.com/share/abc", normalised)
        assertTrue(isCanonicalVideoUrl("Facebook", normalised))
    }

    // --- نموذج الجودة — الافتراضي الأصغر أولاً أبداً الأكبر ---

    private fun sd(url: String = "https://video-sea5-2.xx.fbcdn.net/sd.mp4?_nc_cat=1", size: Long = -1L) =
        ResolvedMediaOption(FacebookVideoQuality.SD, url, size)

    private fun hd(url: String = "https://video-sea5-1.xx.fbcdn.net/hd.mp4?_nc_cat=1", size: Long = -1L) =
        ResolvedMediaOption(FacebookVideoQuality.HD, url, size)

    private fun audio(url: String = "https://video-sea5-2.xx.fbcdn.net/a.m4a?_nc_cat=1", size: Long = -1L) =
        ResolvedMediaOption(FacebookVideoQuality.AUDIO_ONLY, url, size)

    @Test
    fun `default quality is SD when both SD and HD exist`() {
        assertEquals(sd(), selectDefaultQualityOption(listOf(hd(), sd())))
        assertEquals(sd(), selectDefaultQualityOption(listOf(sd(), hd())))
    }

    @Test
    fun `default quality is HD when only HD exists`() {
        assertEquals(hd(), selectDefaultQualityOption(listOf(hd())))
    }

    @Test
    fun `default quality is the smallest video when sizes are known`() {
        val smallSd = sd(size = 10_000_000L)
        val bigHd = hd(size = 50_000_000L)
        assertEquals(smallSd, selectDefaultQualityOption(listOf(bigHd, smallSd)))
        // حتى لو انعكست الأحجام عن التسميات يبقى الأصغر هو الافتراضي.
        val bigSd = sd(size = 50_000_000L)
        val smallHd = hd(size = 10_000_000L)
        assertEquals(smallHd, selectDefaultQualityOption(listOf(bigSd, smallHd)))
    }

    @Test
    fun `default quality never picks audio only and never picks from nothing`() {
        assertNull(selectDefaultQualityOption(listOf(audio())))
        assertNull(selectDefaultQualityOption(emptyList()))
        // صوت + SD: الافتراضي فيديو SD، والصوت خيار منفصل لا افتراضي.
        assertEquals(sd(), selectDefaultQualityOption(listOf(audio(), sd())))
    }

    @Test
    fun `quality labels are the pinned arabic strings`() {
        assertEquals("جودة عادية (SD)", facebookQualityLabel(FacebookVideoQuality.SD))
        assertEquals("جودة عالية (HD)", facebookQualityLabel(FacebookVideoQuality.HD))
        assertEquals("صوت فقط (M4A)", facebookQualityLabel(FacebookVideoQuality.AUDIO_ONLY))
    }

    // --- تصنيف الفشل — الرسائل العشر الحرفية في RESEARCH-1.0.22 §6 ---

    @Test
    fun `failure taxonomy messages are the pinned arabic strings`() {
        assertEquals(
            "هذا الرابط ليس فيديو واحداً — الصق رابط الفيديو نفسه.",
            facebookFailureMessage(FacebookFailureKind.NOT_SINGLE_VIDEO)
        )
        assertEquals(
            "لم يتم العثور على فيديو في هذا الرابط.",
            facebookFailureMessage(FacebookFailureKind.NO_VIDEO_FOUND)
        )
        assertEquals(
            "هذا الفيديو خاص أو يحتاج تسجيل دخول — التطبيق لا يطلب كلمة مرورك أبداً.",
            facebookFailureMessage(FacebookFailureKind.LOGIN_WALL_OR_PRIVATE)
        )
        assertEquals(
            "تعذّر فتح هذا الرابط المختصر داخل التطبيق — افتحه في المتصفح وانسخ الرابط النهائي ثم الصقه هنا.",
            facebookFailureMessage(FacebookFailureKind.REDIRECT_NEEDS_BROWSER)
        )
        assertEquals(
            "هذا بث مباشر أو لم يكتمل تجهيزه بعد — حاول مجدداً بعد انتهاء البث بنصف ساعة.",
            facebookFailureMessage(FacebookFailureKind.LIVE_NOT_READY)
        )
        assertEquals(
            "غيّر فيسبوك شكل صفحته — سيُصلح ذلك في تحديث قادم.",
            facebookFailureMessage(FacebookFailureKind.PAGE_STRUCTURE_CHANGED)
        )
        assertEquals(
            "رفض فيسبوك فتح الصفحة الآن — تحقق من الاتصال وحاول لاحقاً.",
            facebookFailureMessage(FacebookFailureKind.FACEBOOK_BLOCKED)
        )
        assertEquals(
            "تعذّر الوصول إلى الرابط — تحقق من الاتصال وحاول مجدداً.",
            facebookFailureMessage(FacebookFailureKind.NETWORK_FAILURE)
        )
        assertEquals(
            "تم تنزيل الفيديو، لكن تعذّر استخراج الصوت منه — الملف الكامل موجود في مكتبتك.",
            facebookFailureMessage(FacebookFailureKind.AUDIO_SPLIT_FAILED)
        )
        assertEquals(
            "روابط يوتيوب لا تُنزَّل في هذه النسخة",
            facebookFailureMessage(FacebookFailureKind.YOUTUBE_REFUSED)
        )
    }

    @Test
    fun `personal use note is the pinned string`() {
        assertEquals(
            "هذا الفيديو للعرض دون اتصال لاستخدامك الشخصي فقط — لا تعيد رفعه أو مشاركته دون إذن صاحبه.",
            FACEBOOK_PERSONAL_USE_NOTE
        )
    }

    // --- الاستخراج P1–P3 — عينات بشكل الصفحات الحية في RESEARCH-1.0.22 §2.3 ---

    private val desktopHtml = """
        <html><head><meta property="og:title" content="1.9M views &#xb7; 1.8M reactions | Marble Run Fun" />
        </head><body>{"browser_native_hd_url":"https:\/\/video-sea5-1.xx.fbcdn.net\/o1\/v\/t2\/f2\/m367\/AQOYm3fx.mp4?_nc_cat=102\u0026efg=xyz\u00253D\u00253D","browser_native_sd_url":"https:\/\/video-sea5-2.xx.fbcdn.net\/o1\/v\/t2\/f2\/m367\/AQOl82E5abc.mp4?_nc_cat=102\u0026efg=abc\u00253D"}</body></html>
    """.trimIndent()

    @Test
    fun `P1 extracts HD and SD with json unescaping`() {
        val options = extractFacebookVideoOptions(desktopHtml)
        assertEquals(2, options.size)
        assertEquals(
            "https://video-sea5-2.xx.fbcdn.net/o1/v/t2/f2/m367/AQOl82E5abc.mp4?_nc_cat=102&efg=abc=",
            options[0].url
        )
        assertEquals(FacebookVideoQuality.SD, options[0].quality)
        assertEquals(
            "https://video-sea5-1.xx.fbcdn.net/o1/v/t2/f2/m367/AQOYm3fx.mp4?_nc_cat=102&efg=xyz==",
            options[1].url
        )
        assertEquals(FacebookVideoQuality.HD, options[1].quality)
    }

    @Test
    fun `P1 with SD only returns SD alone`() {
        val html = """{"browser_native_sd_url":"https:\/\/video-sea5-2.xx.fbcdn.net\/x.mp4?q=1"}"""
        val options = extractFacebookVideoOptions(html)
        assertEquals(1, options.size)
        assertEquals(FacebookVideoQuality.SD, options[0].quality)
    }

    @Test
    fun `P1 invalid url falls through to P2`() {
        // HD على مضيف غير فيسبوك يُرفَض فيُستخدَم P2.
        val html = """{"browser_native_hd_url":"https://evil.example.com/hd.mp4?q=1","playable_url":"https:\/\/video-ord5-2.xx.fbcdn.net\/x.mp4?oe=1"}"""
        val options = extractFacebookVideoOptions(html)
        assertEquals(1, options.size)
        assertEquals(FacebookVideoQuality.SD, options[0].quality)
        assertEquals("https://video-ord5-2.xx.fbcdn.net/x.mp4?oe=1", options[0].url)
    }

    @Test
    fun `P2 playable url is the SD fallback`() {
        val html = """{"video_dash_manifest":null,"playable_url":"https:\/\/video-ord5-2.xx.fbcdn.net\/o1\/v\/t2\/f2\/m367\/AQOl82E5abc.mp4?oe=6B19EEFC\u0026bitrate=396229"}"""
        val options = extractFacebookVideoOptions(html)
        assertEquals(1, options.size)
        assertEquals(
            "https://video-ord5-2.xx.fbcdn.net/o1/v/t2/f2/m367/AQOl82E5abc.mp4?oe=6B19EEFC&bitrate=396229",
            options[0].url
        )
    }

    @Test
    fun `P2 never matches playable url quality hd`() {
        val html = """{"playable_url_quality_hd":"https://video-1.xx.fbcdn.net/hd.mp4?x=1"}"""
        assertTrue(extractFacebookVideoOptions(html).isEmpty())
    }

    @Test
    fun `P3 og video is the last fallback with html unescaping`() {
        val html = """<meta property="og:video" content="https://video-ord5-2.xx.fbcdn.net/x.mp4?oe=1&amp;bitrate=2" />"""
        val options = extractFacebookVideoOptions(html)
        assertEquals(1, options.size)
        assertEquals(
            "https://video-ord5-2.xx.fbcdn.net/x.mp4?oe=1&bitrate=2",
            options[0].url
        )
    }

    @Test
    fun `no anchored pattern means no options`() {
        val html = """<html><body>https://video-sea5-2.xx.fbcdn.net/loose.mp4?q=1 and more .mp4 text</body></html>"""
        assertTrue(extractFacebookVideoOptions(html).isEmpty())
    }

    // --- التحقق من رابط الوسائط — القواعد الأربع المثبَّتة ---

    @Test
    fun `extracted media url validation accepts only fbcdn https mp4 with query`() {
        assertTrue(isValidExtractedMediaUrl("https://video-sea5-2.xx.fbcdn.net/o1/v/t2/f2/m367/AQOl82E5abc.mp4?_nc_cat=102&efg=abc="))
        assertTrue(isValidExtractedMediaUrl("https://video-ord5-2.xx.fbcdn.net/x.mp4?oe=1"))
        assertFalse(isValidExtractedMediaUrl("http://video-sea5-2.xx.fbcdn.net/x.mp4?q=1"))
        assertFalse(isValidExtractedMediaUrl("https://cdn.example.com/sd.mp4?q=1"))
        assertFalse(isValidExtractedMediaUrl("https://video-sea5-2.xx.fbcdn.net/x.mp4"))
        assertFalse(isValidExtractedMediaUrl("https://video-sea5-2.xx.fbcdn.net/x.webm?q=1"))
        assertFalse(isValidExtractedMediaUrl("https://www.facebook.com/watch/?v=123"))
    }

    // --- العنوان — البادئة والتعقيم والاحتياطي ---

    @Test
    fun `title strips the views reactions prefix and decodes entities`() {
        assertEquals("Marble Run Fun", extractFacebookVideoTitle(desktopHtml, "1592147285776312"))
    }

    @Test
    fun `title sanitising strips forbidden chars collapses whitespace caps at 80`() {
        assertEquals(
            "MyVideo Best Moments 2026",
            sanitizeFacebookTitle("My/Video: Best *Moments*?  <2026>  ")
        )
        val long = "a".repeat(100)
        assertEquals(80, sanitizeFacebookTitle(long).length)
    }

    @Test
    fun `title falls back to facebook video plus id`() {
        val html = "<html><head></head><body>no title here</body></html>"
        assertEquals("فيديو فيسبوك 1592147285776312", extractFacebookVideoTitle(html, "1592147285776312"))
        assertEquals("فيديو فيسبوك", extractFacebookVideoTitle(html, null))
    }

    // --- نتيجة الصفحة — التقسيم الثلاثي F-4 وN-2 وL-1 مع V-1 ---

    @Test
    fun `page outcome resolves when keys are present`() {
        val outcome = facebookPageOutcome(desktopHtml, "1592147285776312")
        assertTrue(outcome is FacebookPageOutcome.Resolved)
        val resolved = outcome as FacebookPageOutcome.Resolved
        assertEquals(2, resolved.options.size)
        assertEquals("Marble Run Fun", resolved.title)
    }

    @Test
    fun `page outcome resolves when login links appear in the body`() {
        // فخ روابط تسجيل الدخول (RESEARCH-1.0.22 §6): صفحة فيديو
        // عادية تحمل 12 رابط «Log in» في جسمها — وجودها وحده
        // ليس جدار تسجيل دخول؛ المفاتيح موجودة فيُحلَّل الفيديو.
        val html = """<html><head><meta property="og:title" content="Marble Run Fun" /></head><body><a href="/login.php">Log in</a><a href="/login.php">Log in</a>{"browser_native_sd_url":"https:\/\/video-sea5-2.xx.fbcdn.net\/x.mp4?q=1"}</body></html>"""
        val outcome = facebookPageOutcome(html, "1592147285776312")
        assertTrue(outcome is FacebookPageOutcome.Resolved)
    }

    @Test
    fun `page outcome is structure changed when title exists but no keys`() {
        val html = """<html><head><meta property="og:title" content="Marble Run Fun" /></head><body>no video keys here</body></html>"""
        val outcome = facebookPageOutcome(html, "1592147285776312")
        assertTrue(outcome is FacebookPageOutcome.Failed)
        assertEquals(
            FacebookFailureKind.PAGE_STRUCTURE_CHANGED,
            (outcome as FacebookPageOutcome.Failed).kind
        )
    }

    @Test
    fun `page outcome is no video when no title and no keys`() {
        val html = """<html><head><title>Facebook</title></head><body>some page without video</body></html>"""
        val outcome = facebookPageOutcome(html, "1592147285776312")
        assertTrue(outcome is FacebookPageOutcome.Failed)
        assertEquals(
            FacebookFailureKind.NO_VIDEO_FOUND,
            (outcome as FacebookPageOutcome.Failed).kind
        )
    }

    @Test
    fun `page outcome is login wall when the title is a login title`() {
        val html = """<html><head><title>Log into Facebook</title></head><body>login form</body></html>"""
        val outcome = facebookPageOutcome(html, "1592147285776312")
        assertTrue(outcome is FacebookPageOutcome.Failed)
        assertEquals(
            FacebookFailureKind.LOGIN_WALL_OR_PRIVATE,
            (outcome as FacebookPageOutcome.Failed).kind
        )
    }

    @Test
    fun `page outcome is live when live markers are present`() {
        val html = """<html><head><meta property="og:title" content="Live Now" /></head><body>"is_live":true ... dash_mpd ...</body></html>"""
        val outcome = facebookPageOutcome(html, "1592147285776312")
        assertTrue(outcome is FacebookPageOutcome.Failed)
        assertEquals(
            FacebookFailureKind.LIVE_NOT_READY,
            (outcome as FacebookPageOutcome.Failed).kind
        )
    }

    @Test
    fun `page outcome is live when a dash manifest exists but no progressive file`() {
        val html = """<html><body>...dash_mpd_debug.mpd?v=1592147285776312...</body></html>"""
        val outcome = facebookPageOutcome(html, "1592147285776312")
        assertTrue(outcome is FacebookPageOutcome.Failed)
        assertEquals(
            FacebookFailureKind.LIVE_NOT_READY,
            (outcome as FacebookPageOutcome.Failed).kind
        )
    }

    @Test
    fun `error page detection is title based`() {
        assertTrue(isFacebookErrorPage("<html><head><title>Error Facebook</title></head></html>"))
        assertFalse(isFacebookErrorPage("<html><head><title>Marble Run Fun</title></head></html>"))
    }

    // --- معرّف الفيديو والصيغة البديلة — أساس إعادة المحاولة ---

    @Test
    fun `facebook video id is extracted from canonical forms`() {
        assertEquals("1592147285776312", facebookVideoId("https://www.facebook.com/watch/?v=1592147285776312"))
        assertEquals("1592147285776312", facebookVideoId("https://www.facebook.com/reel/1592147285776312/"))
        assertEquals("1592147285776312", facebookVideoId("https://www.facebook.com/61581305252670/videos/1592147285776312/"))
        assertNull(facebookVideoId("https://www.facebook.com/share/abc"))
        assertNull(facebookVideoId("https://www.facebook.com/somepage"))
    }

    @Test
    fun `alternate canonical form swaps watch and reel`() {
        assertEquals(
            "https://www.facebook.com/reel/1592147285776312/",
            alternateFacebookCanonicalForm("https://www.facebook.com/watch/?v=1592147285776312")
        )
        assertEquals(
            "https://www.facebook.com/watch/?v=1592147285776312",
            alternateFacebookCanonicalForm("https://www.facebook.com/reel/1592147285776312/")
        )
        assertEquals(
            "https://www.facebook.com/watch/?v=1592147285776312",
            alternateFacebookCanonicalForm("https://www.facebook.com/61581305252670/videos/1592147285776312/")
        )
        assertNull(alternateFacebookCanonicalForm("https://www.facebook.com/share/abc"))
    }

    // --- سقف الجسم — أول 2 م.ب فقط ---

    @Test
    fun `page body cap truncates at two megabytes`() {
        val big = ByteArray(3 * 1024 * 1024) { 65 }
        assertEquals(FACEBOOK_PAGE_BODY_CAP_BYTES, capPageBodyBytes(big).size)
        val small = ByteArray(100) { 65 }
        assertEquals(100, capPageBodyBytes(small).size)
    }

    // --- تصعيد F-4 — 3 في أسبوع أو أقدم من 7 أيام ---

    @Test
    fun `parser break escalation needs three in a week or seven days old`() {
        assertTrue(facebookParserEscalationNeeded(3, 0))
        assertFalse(facebookParserEscalationNeeded(2, 0))
        assertTrue(facebookParserEscalationNeeded(1, 7))
        assertFalse(facebookParserEscalationNeeded(1, 6))
    }

    // --- درز نتيجة بوابة الفحص — يُحلَّل أولاً ثم يُستخرَج ---

    @Test
    fun `gate outcome resolves a canonical facebook video to extraction`() {
        val outcome = facebookGateOutcome("Facebook", "https://www.facebook.com/watch/?v=123")
        assertTrue(outcome is FacebookGateOutcome.ResolveToDirect)
    }

    @Test
    fun `gate outcome refuses login wall private and non video with taxonomy strings`() {
        val login = facebookGateOutcome("Facebook", "https://www.facebook.com/login.php")
        assertTrue(login is FacebookGateOutcome.Refuse)
        assertEquals(
            "هذا الفيديو خاص أو يحتاج تسجيل دخول — التطبيق لا يطلب كلمة مرورك أبداً.",
            (login as FacebookGateOutcome.Refuse).reason
        )
        val share = facebookGateOutcome("Facebook", "https://www.facebook.com/share/abc")
        assertTrue(share is FacebookGateOutcome.Refuse)
        assertEquals(
            "تعذّر فتح هذا الرابط المختصر داخل التطبيق — افتحه في المتصفح وانسخ الرابط النهائي ثم الصقه هنا.",
            (share as FacebookGateOutcome.Refuse).reason
        )
        val profile = facebookGateOutcome("Facebook", "https://www.facebook.com/somepage")
        assertTrue(profile is FacebookGateOutcome.Refuse)
        assertEquals(
            "هذا الرابط ليس فيديو واحداً — الصق رابط الفيديو نفسه.",
            (profile as FacebookGateOutcome.Refuse).reason
        )
    }

    @Test
    fun `gate outcome refuses youtube and other platforms and passes direct urls`() {
        val youtube = facebookGateOutcome("YouTube", "https://www.youtube.com/watch?v=x")
        assertTrue(youtube is FacebookGateOutcome.Refuse)
        assertEquals(
            "روابط يوتيوب لا تُنزَّل في هذه النسخة",
            (youtube as FacebookGateOutcome.Refuse).reason
        )
        val instagram = facebookGateOutcome("Instagram", "https://www.instagram.com/reel/abc/")
        assertTrue(instagram is FacebookGateOutcome.Refuse)
        assertEquals(
            "هذا رابط صفحة فيديو على Instagram، وليس ملف فيديو مباشر. التطبيق لا يستخرج الفيديو من صفحات المنصات حالياً.",
            (instagram as FacebookGateOutcome.Refuse).reason
        )
        val direct = facebookGateOutcome(null, "https://example.com/v.mp4")
        assertTrue(direct is FacebookGateOutcome.ResolveToDirect)
    }

    @Test
    fun `failure recheck is offered only for blocked network and live`() {
        assertTrue(facebookFailureShowsRecheck(FacebookFailureKind.FACEBOOK_BLOCKED))
        assertTrue(facebookFailureShowsRecheck(FacebookFailureKind.NETWORK_FAILURE))
        assertTrue(facebookFailureShowsRecheck(FacebookFailureKind.LIVE_NOT_READY))
        assertFalse(facebookFailureShowsRecheck(FacebookFailureKind.NOT_SINGLE_VIDEO))
        assertFalse(facebookFailureShowsRecheck(FacebookFailureKind.NO_VIDEO_FOUND))
        assertFalse(facebookFailureShowsRecheck(FacebookFailureKind.LOGIN_WALL_OR_PRIVATE))
        assertFalse(facebookFailureShowsRecheck(FacebookFailureKind.REDIRECT_NEEDS_BROWSER))
        assertFalse(facebookFailureShowsRecheck(FacebookFailureKind.PAGE_STRUCTURE_CHANGED))
        assertFalse(facebookFailureShowsRecheck(FacebookFailureKind.AUDIO_SPLIT_FAILED))
        assertFalse(facebookFailureShowsRecheck(FacebookFailureKind.YOUTUBE_REFUSED))
    }

    // --- درز البوابة الثانية — رابط محلول لا يُرفَض ثانية ---

    @Test
    fun `resolved media url is recognised by shape even on a platform host`() {
        assertTrue(
            isResolvedMediaUrl("https://video-sea5-2.xx.fbcdn.net/o1/v/t2/f2/m367/AQOl82E5abc.mp4?_nc_cat=102&efg=abc=")
        )
    }

    @Test
    fun `unresolved urls are not recognised as resolved media`() {
        assertFalse(isResolvedMediaUrl("https://www.facebook.com/watch/?v=123"))
        assertFalse(isResolvedMediaUrl("https://cdn.example.com/sd.mp4?q=1"))
        assertFalse(isResolvedMediaUrl("http://video-sea5-2.xx.fbcdn.net/x.mp4?q=1"))
        assertFalse(isResolvedMediaUrl("https://video-sea5-2.xx.fbcdn.net/x.mp4"))
        assertFalse(isResolvedMediaUrl("https://video-sea5-2.xx.fbcdn.net/x.webm?q=1"))
    }

    // --- مصدر الصوت — ملف SD هو مصدر المسار الصوتي ---

    @Test
    fun `audio source is the SD option or the default video option`() {
        assertEquals(sd(), audioSourceOption(listOf(hd(), sd())))
        assertEquals(hd(), audioSourceOption(listOf(hd())))
        assertNull(audioSourceOption(listOf(audio())))
        assertNull(audioSourceOption(emptyList()))
    }

    // --- إصدار المحلِّل — 2 في v1.0.24 (بيان DASH + مفاتيح
    // التضمين + الحالات الطرفية + ترويسات المتصفح الكامل) ---

    @Test
    fun `parser version is two`() {
        assertEquals(3, PARSER_VERSION)
    }
}
