package com.example.media

import okhttp3.CookieJar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 25 (حزمة B):
 * (1) عميل OkHttp مشترك singleton لكل جلب المنصات بدل
 * عميل جديد كل جلب — بنفس المهلات وإعادة التوجيه، بلا
 * مخزن كوكيز (لا تسرب كوكيز لأي نطاق) وبلا معترض
 * Accept-Encoding يدوي (gzip شفاف فقط).
 * (2) Coub المنصة 28 بواجهتها العامة بلا مصادقة
 * `/api/v2/coubs/<permalink>`: الأساسي share.default
 * mp4 مدمج الصوت، وhtml5.video الصامت لا يُقدَّم
 * كاملاً، وhtml5.audio.high خيار صوت. الأشكال أدناه
 * من بنية الرد الحي المثبتة في التصميم.
 */
class ContinuousRound25bTest {

    // ---- (1) العميل المشترك ----

    @Test
    fun `platform http client is one shared singleton`() {
        assertSame(platformHttpClient(), platformHttpClient())
        val client = platformHttpClient()
        // السلوك كما كان: مهلات وإعادة توجيه نفسها.
        assertEquals(
            PLATFORM_FETCH_TIMEOUT_MS.toInt(),
            client.connectTimeoutMillis
        )
        assertEquals(
            PLATFORM_FETCH_TIMEOUT_MS.toInt(),
            client.readTimeoutMillis
        )
        assertEquals(
            PLATFORM_FETCH_TIMEOUT_MS.toInt(),
            client.writeTimeoutMillis
        )
        // استثناء مشروع موثّق: مهلة النداء الكلي
        // أطول بـ10 ثوانٍ من مهلة كل مرحلة، حتى لا
        // يقطع سقف النداء اتصالاً+قراءةً كلٌّ منهما
        // ضمن مهلته — والسقف الكلي يبقى محدوداً.
        assertEquals(
            (PLATFORM_FETCH_TIMEOUT_MS + 10_000L).toInt(),
            client.callTimeoutMillis
        )
        assertTrue(client.followRedirects)
        // بلا مخزن كوكيز: لا حفظ ولا إرسال لاحق لأي نطاق،
        // فكوكيز فيسبوك لا تتسرب عبر العميل المشترك.
        assertSame(CookieJar.NO_COOKIES, client.cookieJar)
        // بلا معترضات: لا Accept-Encoding يدوي أبداً،
        // gzip الشفاف من OkHttp وحده.
        assertTrue(client.interceptors.isEmpty())
        assertTrue(client.networkInterceptors.isEmpty())
    }

    // ---- (2) Coub: كشف وتسجيل وقانونية ----

    private val permalink = "2xK9pQ"
    private val viewUrl = "https://coub.com/view/$permalink"

    @Test
    fun `coub detection registry and canonical`() {
        assertEquals("Coub", detectExternalPlatform(viewUrl))
        assertEquals(
            ExtractorSite.COUB, extractorSiteForPlatform("Coub")
        )
        assertTrue(hasRegisteredExtractor("Coub"))
        assertEquals(41, ExtractorSite.values().size) // الجولة 27ب: VK Video وVocaroo وiFunny
        assertTrue(isCanonicalVideoUrl("Coub", viewUrl))
        assertTrue(shouldSkipRedirectResolve("Coub", viewUrl))
        assertEquals(permalink, extractCoubPermalink(viewUrl))
        // التضمين بنفس permalink.
        assertEquals(
            permalink,
            extractCoubPermalink("https://coub.com/embed/$permalink")
        )
        assertTrue(
            isCanonicalVideoUrl(
                "Coub", "https://www.coub.com/view/$permalink"
            )
        )
        // صفحة قناة ورئيسية ليستا كوباً واحداً.
        assertFalse(
            isCanonicalVideoUrl("Coub", "https://coub.com/somechannel")
        )
        assertFalse(isCanonicalVideoUrl("Coub", "https://coub.com/"))
        // مضيف غريب بمسار مشابه لا يُصنَّف.
        assertNull(
            detectExternalPlatform(
                "https://coub.com.evil.com/view/$permalink"
            )
        )
        assertNull(
            extractCoubPermalink(
                "https://evil.com/view/$permalink"
            )
        )
    }

    // ---- Coub: تحليل الرد ----

    private fun coubJson(
        link: String = permalink,
        extra: String = "",
        share: String =
            """"share":{"default":"https://coub-attachments.akamaized.net/share/$permalink.mp4?expires=1797802942"},""",
        audio: String =
            """"audio":{"high":{"url":"https://coub-attachments.akamaized.net/audio/$permalink.mp3","size":456789}}"""
    ): String = """
        {"id":1234567,"permalink":"$link","title":"Loop title",
         "age_restricted":false,"not_safe_for_work":false,
         "banned":false,
         "channel":{"title":"Loop Channel","banned":false},
         "dimensions":{"big":[640,360],"med":[480,270]},
         "image_versions":{"template":"https://coub-attachments.akamaized.net/pic/%{version}_$permalink.jpg"},
         "file_versions":{
           $share
           "html5":{
             "video":{"high":{"url":"https://coub-attachments.akamaized.net/video/$permalink.mp4","size":987654}},
             $audio
           }
         }$extra}
    """.trimIndent()

    @Test
    fun `coub resolves share mp4 and audio only option`() {
        val outcome = parseCoubResponse(coubJson(), permalink)
        val resolved = outcome as PlatformMediaOutcome.Resolved
        assertEquals("Loop title", resolved.title)
        assertEquals("Loop Channel", resolved.author)
        assertEquals(
            "https://coub-attachments.akamaized.net/pic/" +
                "big_$permalink.jpg",
            resolved.thumbnailUrl
        )
        // خياران فقط: share مدمج الصوت + صوت mp3؛ الفيديو
        // الصامت html5.video لا يظهر كخيار كامل أبداً.
        assertEquals(2, resolved.options.size)
        assertTrue(
            resolved.options.none { it.url.contains("/video/") }
        )
        val main = resolved.options[0]
        assertTrue(main.url.contains("/share/"))
        assertEquals(640, main.width)
        assertEquals(360, main.height)
        assertEquals(FacebookVideoQuality.P360, main.quality)
        // حجم share غير محمول في الرد: مجهول بصدق في
        // التحليل النقي (الفحص الفعلي في المستخرج)،
        // والانتهاء مقروء من الرابط الموقَّع.
        assertEquals(-1L, main.sizeBytes)
        assertEquals(1797802942000L, main.expiresAtMs)
        assertFalse(main.needsAudioMux)
        val audio = resolved.options[1]
        assertEquals(FacebookVideoQuality.AUDIO_ONLY, audio.quality)
        assertTrue(audio.url.endsWith(".mp3"))
        assertEquals(456789L, audio.sizeBytes)
        assertEquals(0L, audio.expiresAtMs)
    }

    @Test
    fun `coub pinning walls and honesty`() {
        fun kind(json: String): PlatformFailureKind =
            (parseCoubResponse(json, permalink)
                as PlatformMediaOutcome.Failed).kind
        // ردّ لكوب آخر لا يُحلّ صامتاً.
        assertEquals(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED,
            kind(coubJson(link = "9zZ9zZ"))
        )
        // جسم غير JSON = تغيّر شكل، لا «لا فيديو» كاذبة.
        assertEquals(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED,
            kind("<html>login</html>")
        )
        // جدران صادقة: عمر وNSFW تقييد، وحظر الكوب أو
        // قناته محذوف/غير متاح.
        assertEquals(
            PlatformFailureKind.AGE_RESTRICTED,
            kind(
                coubJson().replace(
                    "\"age_restricted\":false",
                    "\"age_restricted\":true"
                )
            )
        )
        assertEquals(
            PlatformFailureKind.AGE_RESTRICTED,
            kind(
                coubJson().replace(
                    "\"not_safe_for_work\":false",
                    "\"not_safe_for_work\":true"
                )
            )
        )
        assertEquals(
            PlatformFailureKind.NO_VIDEO_FOUND,
            kind(
                coubJson().replaceFirst(
                    "\"banned\":false", "\"banned\":true"
                )
            )
        )
        assertEquals(
            PlatformFailureKind.NO_VIDEO_FOUND,
            kind(
                coubJson().replace(
                    "\"title\":\"Loop Channel\",\"banned\":false",
                    "\"title\":\"Loop Channel\",\"banned\":true"
                )
            )
        )
        // صامت وحده (لا share ولا صوت) = لا فيديو بصدق،
        // لا تقديم للصامت كأنه كامل.
        assertEquals(
            PlatformFailureKind.NO_VIDEO_FOUND,
            kind(coubJson(share = "", audio = "\"audio\":{}"))
        )
        // بلا share لكن بصوت: خيار الصوت وحده بصدق.
        val audioOnly = parseCoubResponse(
            coubJson(share = ""), permalink
        ) as PlatformMediaOutcome.Resolved
        assertEquals(1, audioOnly.options.size)
        assertEquals(
            FacebookVideoQuality.AUDIO_ONLY,
            audioOnly.options[0].quality
        )
    }
}
