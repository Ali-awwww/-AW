package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة الثانية لجدار فيسبوك (2026-12-11، هاتف علي v1.0.28):
 * السبب الجذري أن التطبيق أعلن Accept-Encoding فيه br، فردّ
 * فيسبوك بجسم Brotli لا يفكّه OkHttp، فوصل المحلِّل قمامة
 * ثنائية بلا مفاتيح ولا og:title ولا علامات جدار، فصُنّف
 * «لم يتم العثور على فيديو». هذه الاختبارات تثبّت الإصلاح.
 */
class FacebookWallRound2Test {

    @Test
    fun `browser headers never advertise brotli or manual accept-encoding`() {
        val headers = browserRequestHeaders()
        // OkHttp يضيف gzip ويفكّه شفافاً فقط بلا ترويسة يدوية.
        assertNull(headers["Accept-Encoding"])
        assertFalse(headers.values.any { it.contains("br") && it.contains("gzip") })
    }

    @Test
    fun `unreadable binary body is blocked not no-video`() {
        val garbage = "�".repeat(2000) + "x".repeat(2000)
        assertTrue(looksLikeUnreadableBody(garbage))
        val outcome = facebookPageOutcome(garbage, "3212318338973508")
        assertEquals(
            FacebookPageOutcome.Failed(FacebookFailureKind.FACEBOOK_BLOCKED),
            outcome
        )
    }

    @Test
    fun `wall page with generic og title is wall not structure-changed`() {
        val html = """
            <html><head><meta property="og:title" content="Facebook"></head>
            <body><form id="login_form" action="/login"></form></body></html>
        """.trimIndent()
        val outcome = facebookPageOutcome(html, "3212318338973508")
        assertEquals(
            FacebookPageOutcome.Failed(FacebookFailureKind.WALL_NEEDS_BROWSER),
            outcome
        )
    }

    @Test
    fun `generic og title alone is no-video not structure-changed`() {
        val html = """
            <html><head><meta property="og:title" content="Facebook"></head>
            <body>hello</body></html>
        """.trimIndent()
        val outcome = facebookPageOutcome(html, "3212318338973508")
        assertEquals(
            FacebookPageOutcome.Failed(FacebookFailureKind.NO_VIDEO_FOUND),
            outcome
        )
    }

    @Test
    fun `real video og title without keys stays structure-changed`() {
        val html = """
            <html><head><meta property="og:title" content="محاضرة في الصبر"></head>
            <body>hello</body></html>
        """.trimIndent()
        val outcome = facebookPageOutcome(html, "3212318338973508")
        assertEquals(
            FacebookPageOutcome.Failed(FacebookFailureKind.PAGE_STRUCTURE_CHANGED),
            outcome
        )
    }

    @Test
    fun `arabic login wall markers detected`() {
        assertTrue(looksLikeFacebookWallPage("<html>تسجيل الدخول إلى فيسبوك</html>"))
        assertFalse(looksLikeFacebookWallPage("<html><body>video page</body></html>"))
    }
}
