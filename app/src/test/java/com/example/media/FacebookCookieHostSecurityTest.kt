package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ثغرة كونان 2026-12-12: رابط
 * `facebook.com/login/?next=https://evil.example/reel/123`
 * كان يمرّ من البوابة (فحص مسار بلا مضيف) فتصل كوكيز جلسة
 * المتصفح الداخلي إلى مضيف المهاجم. الإصلاح ثلاث طبقات:
 * فكّ `next`، وقانونية الفيديو، وإرفاق الكوكيز.
 */
class FacebookCookieHostSecurityTest {

    @Test
    fun `evil next is not unwrapped`() {
        val login = "https://www.facebook.com/login/?next=" +
            "https%3A%2F%2Fevil.example%2Freel%2F123"
        assertEquals(login, unwrapLoginNext(login))
    }

    @Test
    fun `evil next variants are not unwrapped`() {
        // مضيف يشبه فيسبوك نصياً وليس نطاقاً فرعياً منه.
        val lookalike = "https://www.facebook.com/login/?next=" +
            "https%3A%2F%2Ffacebook.com.evil.example%2Freel%2F123"
        assertEquals(lookalike, unwrapLoginNext(lookalike))
        // معلومات مستخدم تخفي المضيف الحقيقي.
        val userinfo = "https://www.facebook.com/login/?next=" +
            "https%3A%2F%2Ffacebook.com%40evil.example%2Freel%2F123"
        assertEquals(userinfo, unwrapLoginNext(userinfo))
        // بروتوكول نسبي لمضيف مهاجم.
        val protocolRelative = "https://www.facebook.com/login/?next=" +
            "%2F%2Fevil.example%2Freel%2F123"
        assertEquals(protocolRelative, unwrapLoginNext(protocolRelative))
    }

    @Test
    fun `legit facebook next still unwraps`() {
        assertEquals(
            "https://m.facebook.com/reel/1454916290118199/",
            unwrapLoginNext(
                "https://m.facebook.com/login/?next=" +
                    "https%3A%2F%2Fm.facebook.com%2Freel%2F1454916290118199%2F"
            )
        )
        // مسار نسبي يُحسَم على أصل فيسبوك لا على مضيف غريب.
        assertEquals(
            "https://www.facebook.com/reel/123/",
            unwrapLoginNext("https://www.facebook.com/login/?next=%2Freel%2F123%2F")
        )
    }

    @Test
    fun `gate refuses evil next login wall`() {
        val outcome = facebookGateOutcome(
            "Facebook",
            "https://www.facebook.com/login/?next=" +
                "https%3A%2F%2Fevil.example%2Freel%2F123"
        )
        assertTrue(outcome is FacebookGateOutcome.Refuse)
    }

    @Test
    fun `canonical facebook video requires facebook host`() {
        assertFalse(isCanonicalVideoUrl("Facebook", "https://evil.example/reel/123"))
        assertFalse(
            isCanonicalVideoUrl("Facebook", "https://evil.example/watch/?v=123")
        )
        assertFalse(
            isCanonicalVideoUrl("Facebook", "https://evil.example/page/videos/123/")
        )
        assertFalse(
            isCanonicalVideoUrl(
                "Facebook",
                "https://facebook.com.evil.example/reel/123"
            )
        )
        assertTrue(
            isCanonicalVideoUrl("Facebook", "https://www.facebook.com/reel/123")
        )
        assertTrue(
            isCanonicalVideoUrl("Facebook", "https://m.facebook.com/watch/?v=123")
        )
        assertTrue(isCanonicalVideoUrl("Facebook", "https://fb.watch/abc/"))
    }

    @Test
    fun `cookies attach only to facebook https host`() {
        assertTrue(isFacebookCookieHost("https://www.facebook.com/reel/123"))
        assertTrue(isFacebookCookieHost("https://m.facebook.com/reel/123"))
        assertFalse(isFacebookCookieHost("http://www.facebook.com/reel/123"))
        assertFalse(isFacebookCookieHost("https://evil.example/reel/123"))
        assertFalse(isFacebookCookieHost("https://facebook.com.evil.example/reel/1"))
        assertFalse(isFacebookCookieHost("https://fb.watch/abc/"))
        assertFalse(isFacebookCookieHost("https://www.facebook.com@evil.example/"))
    }
}
