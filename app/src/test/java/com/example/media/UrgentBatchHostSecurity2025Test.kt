package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * مهمة 2025 (أمنية) — تحليل المضيف يوافق OkHttp حرفياً.
 *
 * الثغرة: `extractUrlHost` اليدوي لم يُنهِ السلطة عند
 * الشرطة الخلفية، فصيغة
 * `https://attacker.example\@www.facebook.com/reel/123`
 * كانت تُقرأ فيسبوك عند بوابة الكوكيز بينما OkHttp ينهي
 * السلطة عند `\` ويرسل الطلب — مع كوكيز الجلسة — إلى
 * مضيف المهاجم. الإصلاح: `HttpUrl` نفسه مصدر الحكم.
 */
class UrgentBatchHostSecurity2025Test {

    // --- الشرطة الخلفية تنهي السلطة كما عند OkHttp ---

    @Test
    fun `backslash ends authority so attacker host is not facebook`() {
        val attack = "https://attacker.example\\@www.facebook.com/reel/123"
        assertEquals("attacker.example", extractUrlHost(attack))
        assertFalse(isFacebookCookieHost(attack))
        assertFalse(shouldSendFacebookCookies(attack))
        assertFalse(isFacebookHostUrl(attack))
        assertNull(detectExternalPlatform(attack))
        assertFalse(isCanonicalVideoUrl("Facebook", attack))
        assertFalse(isShareLinkUrl(attack))
        assertFalse(isFacebookLoginWallUrl(attack))
    }

    @Test
    fun `backslash variants never read as facebook`() {
        // شرطة خلفية قبل @ مع مسار فيديو كامل الشكل.
        assertEquals(
            "attacker.example",
            extractUrlHost("https://attacker.example\\@www.facebook.com/watch/?v=1")
        )
        // مضيف مهاجم ثم شرطة ثم اسم فيسبوك في المسار.
        assertEquals(
            "attacker.example",
            extractUrlHost("https://attacker.example\\www.facebook.com/reel/1")
        )
        // فيسبوك حقيقي ثم شرطة: المسار يبدأ عندها.
        assertEquals(
            "www.facebook.com",
            extractUrlHost("https://www.facebook.com\\reel\\123")
        )
        assertEquals("/reel/123", extractUrlPath("https://www.facebook.com\\reel\\123"))
        assertTrue(isFacebookCookieHost("https://www.facebook.com\\reel\\123"))
        assertTrue(
            isCanonicalVideoUrl(
                "Facebook", "https://www.facebook.com\\reel\\123"
            )
        )
    }

    @Test
    fun `evil backslash next is not unwrapped from login wall`() {
        val login = "https://www.facebook.com/login/?next=" +
            "https%3A%2F%2Fattacker.example%5C%40www.facebook.com%2Freel%2F123"
        assertEquals(login, unwrapLoginNext(login))
    }

    // --- @ ومعلومات المستخدم ---

    @Test
    fun `userinfo never hides the real host`() {
        assertEquals(
            "evil.example",
            extractUrlHost("https://www.facebook.com@evil.example/reel/1")
        )
        assertFalse(
            isFacebookCookieHost("https://www.facebook.com@evil.example/reel/1")
        )
        // @ متعددة: المضيف بعد الأخيرة كما عند OkHttp.
        assertEquals(
            "evil.example",
            extractUrlHost("https://a@www.facebook.com@evil.example/reel/1")
        )
        assertEquals(
            "www.facebook.com",
            extractUrlHost("https://user:pass@www.facebook.com/reel/1")
        )
        assertTrue(
            isFacebookCookieHost("https://user:pass@www.facebook.com/reel/1")
        )
        // تبويب داخل السلطة يحذفه OkHttp فيتغيّر المضيف:
        // البوابة ترى ما يراه الطلب.
        assertEquals(
            "evil.example",
            extractUrlHost("https://www.facebook.com\t@evil.example/reel/1")
        )
    }

    // --- المنفذ ---

    @Test
    fun `port parsing matches okhttp`() {
        assertEquals(
            "www.facebook.com",
            extractUrlHost("https://www.facebook.com:443/reel/1")
        )
        assertEquals(
            "www.facebook.com",
            extractUrlHost("https://www.facebook.com:8443/reel/1")
        )
        assertTrue(isFacebookCookieHost("https://www.facebook.com:8443/reel/1"))
        // منفذ غير صالح: OkHttp يرفض الرابط أصلاً فلا مضيف.
        assertNull(extractUrlHost("https://www.facebook.com:abc/reel/1"))
        assertNull(extractUrlHost("https://www.facebook.com:99999/reel/1"))
        assertNull(extractUrlHost("https://www.facebook.com:0/reel/1"))
        assertFalse(isFacebookCookieHost("https://www.facebook.com:abc/reel/1"))
        // السلطة: غير الافتراضي يبقى، الافتراضي الصريح يسقط.
        assertEquals(
            "example.org:8443",
            extractUrlAuthority("https://example.org:8443/@user/1")
        )
        assertEquals(
            "example.org",
            extractUrlAuthority("https://example.org:443/@user/1")
        )
        assertEquals(
            "attacker.example",
            extractUrlAuthority("https://attacker.example\\@www.facebook.com/")
        )
    }

    // --- مخططات وصيغ حدّية ---

    @Test
    fun `non http schemes and hostless urls have no host`() {
        assertNull(extractUrlHost("ftp://www.facebook.com/reel/1"))
        assertNull(extractUrlHost("www.facebook.com/reel/1"))
        assertNull(extractUrlHost(""))
        // شرطات زائدة يتجاوزها OkHttp فيقرأ «reel» مضيفاً —
        // البوابة ترى وجهة الطلب نفسها لا null مطمئناً كاذباً.
        assertEquals("reel", extractUrlHost("https:///reel/1"))
        assertFalse(isFacebookCookieHost("https:///reel/1"))
        assertFalse(isFacebookCookieHost("http://www.facebook.com/reel/1"))
        assertEquals(
            "www.facebook.com",
            extractUrlHost("HTTPS://WWW.FACEBOOK.COM/reel/1")
        )
        assertTrue(isFacebookCookieHost("HTTPS://WWW.FACEBOOK.COM/reel/1"))
    }

    // --- مواضع إعادة البناء المراجعة ---

    @Test
    fun `prefer desktop host keeps backslash path and drops userinfo`() {
        assertEquals(
            "https://www.facebook.com/reel/42/?v=1",
            preferDesktopFacebookHost("https://m.facebook.com\\reel\\42/?v=1")
        )
        assertEquals(
            "https://www.facebook.com/reel/42/",
            preferDesktopFacebookHost(
                "https://user:pass@m.facebook.com:8443/reel/42/"
            )
        )
        // مضيف مهاجم بصيغة شرطة خلفية لا يُحوَّل ولا يُقرأ موبايل.
        val attack = "https://attacker.example\\@m.facebook.com/reel/1"
        assertEquals(attack, preferDesktopFacebookHost(attack))
    }

    @Test
    fun `redirect resolution matches okhttp`() {
        assertEquals(
            "https://www.facebook.com/watch/?v=1",
            resolveRedirectLocation(
                "https://www.facebook.com/share/abc", "/watch/?v=1"
            )
        )
        assertEquals(
            "https://m.facebook.com/watch/?v=1",
            resolveRedirectLocation(
                "https://www.facebook.com/share/abc",
                "//m.facebook.com/watch/?v=1"
            )
        )
        assertEquals(
            "https://www.facebook.com/share/reel/5",
            resolveRedirectLocation(
                "https://www.facebook.com/share/abc", "reel/5"
            )
        )
        // قفزة لمهاجم بصيغة شرطة خلفية تُحسَم على مضيفه
        // الحقيقي فتسقط الكوكيز عند فحص القفزة التالية.
        val hop = resolveRedirectLocation(
            "https://www.facebook.com/share/abc",
            "https://attacker.example\\@www.facebook.com/reel/123"
        )
        assertEquals("attacker.example", extractUrlHost(hop))
        assertFalse(isFacebookCookieHost(hop))
        // نسبي بشرطة خلفية يبقى على مضيف الأساس.
        val relative = resolveRedirectLocation(
            "https://www.facebook.com/share/abc", "\\watch/?v=1"
        )
        assertEquals("www.facebook.com", extractUrlHost(relative))
    }
}
