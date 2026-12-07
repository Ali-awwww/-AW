package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اختبارات الاستئناف بعد انتهاء صلاحية الرابط v1.0.23 —
 * الشريحة 580 (RESEARCH-1.0.23 §5.2).
 *
 * اختبار JVM عادٍ: كل ما هنا دروز نقية بلا Android وبلا
 * شبكة — فكّ `efg` (معرّف الملف والجودة)، واختيار خيار
 * الاستئناف (الجودة أولاً ثم الملف نفسه)، وتعيين رسائل
 * الفشل، وتعيين خطأ 403 القديم، واستمرارية الحقل الجديد
 * في التخزين وJSON الاحتياطي. التدفق غير المتزامن نفسه
 * (`resumeDownload` → إعادة استخراج → إدراج العامل) لا
 * يعمل في JVM — يغطيه هاتف علي + CI كما هو مسجَّل في
 * BUILD-1.0.23.
 *
 * قاعدة الأجهزة (صارمة، RESEARCH-1.0.23 §5.1): أجهزة
 * `efg` مبنية من JSON المفكوك المُتحقَّق حياً
 * (RESEARCH-1.0.22 §2.3 سطر 64) بترميز base64url،
 * لا من أي نمط مخترَع. المفتاح الحي هو `vencode_tag`
 * (بشرطة سفلية — هكذا يفكّ الـ base64 المقتبس حياً؛
 * صيغة `vencodetag` بلا شرطة في نص البحث هي خطأ نسخ،
 * والمحلِّل يقبل الصيغتين دفاعاً — انظر BUILD-1.0.23
 * §1). لا يُدَّعى «6 ساعات» في أي مكان: المحفِّز هو
 * 403 لا ساعة.
 */
class DownloadResume1023Test {

    // --- أجهزة efg: JSON المفكوك المُتحقَّق حياً، بترميز base64url ---

    // SD حي: {"vencode_tag":"xvp_progressive.FACEBOOK..C3.360.progressive_h264-basic-gen2_360p",
    // "xpv_asset_id":1817208419264415,"asset_age_days":115,"vi_usecase_id":10099,
    // "duration_s":90,"urlgen_source":"www"} — بادئته تطابق حرفياً
    // البادئة المقتبسة حيةً في RESEARCH-1.0.22 §2.3.
    private val sdEfg =
        "eyJ2ZW5jb2RlX3RhZyI6Inh2cF9wcm9ncmVzc2l2ZS5GQUNFQk9PSy4uQzMuMzYwLnByb2dyZXNzaXZlX2gyNjQtYmFzaWMtZ2VuMl8zNjBwIiwieHB2X2Fzc2V0X2lkIjoxODE3MjA4NDE5MjY0NDE1LCJhc3NldF9hZ2VfZGF5cyI6MTE1LCJ2aV91c2VjYXNlX2lkIjoxMDA5OSwiZHVyYXRpb25fcyI6OTAsInVybGdlbl9zb3VyY2UiOiJ3d3cifQ"

    // HD: JSON نفسه بمؤشر 720p (نهاية `…720p` متحققَة حيةً).
    private val hdEfg =
        "eyJ2ZW5jb2RlX3RhZyI6Inh2cF9wcm9ncmVzc2l2ZS5GQUNFQk9PSy4uQzMuNzIwLnByb2dyZXNzaXZlX2gyNjQtYmFzaWMtZ2VuMl83MjBwIiwieHB2X2Fzc2V0X2lkIjoxODE3MjA4NDE5MjY0NDE1LCJhc3NldF9hZ2VfZGF5cyI6MTE1LCJ2aV91c2VjYXNlX2lkIjoxMDA5OSwiZHVyYXRpb25fcyI6OTAsInVybGdlbl9zb3VyY2UiOiJ3d3cifQ"

    // ملف آخر: JSON نفسه بمعرّف مختلف (+1) — لمحاكاة فيديو تغيّر.
    private val sdDiffEfg =
        "eyJ2ZW5jb2RlX3RhZyI6Inh2cF9wcm9ncmVzc2l2ZS5GQUNFQk9PSy4uQzMuMzYwLnByb2dyZXNzaXZlX2gyNjQtYmFzaWMtZ2VuMl8zNjBwIiwieHB2X2Fzc2V0X2lkIjoxODE3MjA4NDE5MjY0NDE2LCJhc3NldF9hZ2VfZGF5cyI6MTE1LCJ2aV91c2VjYXNlX2lkIjoxMDA5OSwiZHVyYXRpb25fcyI6OTAsInVybGdlbl9zb3VyY2UiOiJ3d3cifQ"
    private val hdDiffEfg =
        "eyJ2ZW5jb2RlX3RhZyI6Inh2cF9wcm9ncmVzc2l2ZS5GQUNFQk9PSy4uQzMuNzIwLnByb2dyZXNzaXZlX2gyNjQtYmFzaWMtZ2VuMl83MjBwIiwieHB2X2Fzc2V0X2lkIjoxODE3MjA4NDE5MjY0NDE2LCJhc3NldF9hZ2VfZGF5cyI6MTE1LCJ2aV91c2VjYXNlX2lkIjoxMDA5OSwiZHVyYXRpb25fcyI6OTAsInVybGdlbl9zb3VyY2UiOiJ3d3cifQ"

    // صيغة `vencodetag` بلا شرطة (كما نُسخت في نص البحث) — يقبلها المحلِّل دفاعاً.
    private val legacySpellingEfg =
        "eyJ2ZW5jb2RldGFnIjoieHZwX3Byb2dyZXNzaXZlLkZBQ0VCT09LLi5DMy4zNjAucHJvZ3Jlc3NpdmVfaDI2NC1iYXNpYy1nZW4yXzM2MHAiLCJ4cHZfYXNzZXRfaWQiOjE4MTcyMDg0MTkyNjQ0MTUsImFzc2V0X2FnZV9kYXlzIjoxMTUsInZpX3VzZWNhc2VfaWQiOjEwMDk5LCJkdXJhdGlvbl9zIjo5MCwidXJsZ2VuX3NvdXJjZSI6Ind3dyJ9"

    // base64url لـ "not json at all".
    private val nonJsonEfg = "bm90IGpzb24gYXQgYWxs"

    // JSON سليم بمعرّف غير رقمي ("xpv_asset_id":"abc").
    private val nonNumericEfg =
        "eyJ2ZW5jb2RlX3RhZyI6Inh2cF9wcm9ncmVzc2l2ZS5GQUNFQk9PSy4uQzMuMzYwLnByb2dyZXNzaXZlX2gyNjQtYmFzaWMtZ2VuMl8zNjBwIiwieHB2X2Fzc2V0X2lkIjoiYWJjIn0"

    private fun sdUrl(efg: String = sdEfg, token: String = "AQOl82E5") =
        "https://video-sea5-2.xx.fbcdn.net/o1/v/t2/f2/m367/$token.mp4?_nc_cat=102&efg=$efg&ccb=17-1"

    private fun hdUrl(efg: String = hdEfg, token: String = "AQOYm3fx") =
        "https://video-sea5-1.xx.fbcdn.net/o1/v/t2/f2/m367/$token.mp4?_nc_cat=102&efg=$efg&ccb=17-1"

    private fun sdOption(efg: String = sdEfg, url: String = sdUrl(efg)) =
        ResolvedMediaOption(FacebookVideoQuality.SD, url)

    private fun hdOption(efg: String = hdEfg, url: String = hdUrl(efg)) =
        ResolvedMediaOption(FacebookVideoQuality.HD, url)

    // --- 1+2: فكّ efg من الجهاز الحي ---

    @Test
    fun `asset id decodes from the verified-live efg fixture`() {
        assertEquals(1817208419264415L, extractFacebookAssetId(sdUrl()))
    }

    @Test
    fun `vencodetag decodes to 360p from the live fixture`() {
        assertEquals(
            "xvp_progressive.FACEBOOK..C3.360.progressive_h264-basic-gen2_360p",
            extractFacebookVencodetag(sdUrl())
        )
    }

    @Test
    fun `vencodetag decodes to 720p from the HD fixture`() {
        val tag = extractFacebookVencodetag(hdUrl())
        assertTrue(tag != null && tag.endsWith("720p"))
    }

    @Test
    fun `legacy vencodetag spelling still decodes`() {
        assertEquals(1817208419264415L, extractFacebookAssetId(sdUrl(legacySpellingEfg)))
        assertTrue(extractFacebookVencodetag(sdUrl(legacySpellingEfg))?.endsWith("360p") == true)
    }

    // --- 3: أربع حالات null بلا رمي ---

    @Test
    fun `missing efg returns null for both seams`() {
        val url = "https://video-sea5-2.xx.fbcdn.net/o1/v/t2/f2/m367/AQOl82E5.mp4?_nc_cat=102&ccb=17-1"
        assertNull(extractFacebookAssetId(url))
        assertNull(extractFacebookVencodetag(url))
    }

    @Test
    fun `truncated base64 efg returns null`() {
        assertNull(extractFacebookAssetId(sdUrl("eyJ2")))
        assertNull(extractFacebookVencodetag(sdUrl("eyJ2")))
    }

    @Test
    fun `non-JSON efg returns null`() {
        assertNull(extractFacebookAssetId(sdUrl(nonJsonEfg)))
        assertNull(extractFacebookVencodetag(sdUrl(nonJsonEfg)))
    }

    @Test
    fun `non-numeric asset id returns null but tag still decodes`() {
        assertNull(extractFacebookAssetId(sdUrl(nonNumericEfg)))
        assertTrue(extractFacebookVencodetag(sdUrl(nonNumericEfg))?.endsWith("360p") == true)
    }

    // --- 4+5+6: اختيار خيار الاستئناف ---

    @Test
    fun `same asset id and same quality resumes the fresh URL`() {
        val freshSd = sdUrl(token = "AQOl82E6")
        val choice = selectResumeOption(
            listOf(sdOption(url = freshSd), hdOption()),
            sdUrl(),
            MediaType.VIDEO
        )
        assertEquals(ResumeChoice.SameFile(freshSd), choice)
    }

    @Test
    fun `different asset id restarts from zero`() {
        val freshSd = sdUrl(efg = sdDiffEfg, token = "AQOl82E6")
        val choice = selectResumeOption(
            listOf(sdOption(efg = sdDiffEfg, url = freshSd)),
            sdUrl(),
            MediaType.VIDEO
        )
        assertEquals(ResumeChoice.DifferentFile(freshSd), choice)
    }

    @Test
    fun `undecodable original restarts from zero`() {
        val freshSd = sdUrl(token = "AQOl82E6")
        val noEfg = "https://video-sea5-2.xx.fbcdn.net/o1/v/t2/f2/m367/AQOl82E5.mp4?_nc_cat=102"
        val choice = selectResumeOption(
            listOf(sdOption(url = freshSd)),
            noEfg,
            MediaType.VIDEO
        )
        assertEquals(ResumeChoice.DifferentFile(freshSd), choice)
    }

    @Test
    fun `undecodable fresh option restarts from zero`() {
        val noEfg = "https://video-sea5-2.xx.fbcdn.net/o1/v/t2/f2/m367/AQOl82E6.mp4?_nc_cat=102"
        val choice = selectResumeOption(
            listOf(sdOption(url = noEfg)),
            sdUrl(),
            MediaType.VIDEO
        )
        assertEquals(ResumeChoice.DifferentFile(noEfg), choice)
    }

    // --- 7: الجودة أولاً (قراءتا معرّف SD/HD كلتاهما) ---

    @Test
    fun `HD original re-extracts to the HD option when asset ids are shared`() {
        // القراءة «المعرّف مشترك»: SD وHD يحملان المعرّف نفسه —
        // الجودة أولاً تختار HD لا الافتراضي SD، والمعرّف
        // المتساوي يجعلها الملف نفسه.
        val freshHd = hdUrl(token = "AQOYm3fy")
        val choice = selectResumeOption(
            listOf(sdOption(), hdOption(url = freshHd)),
            hdUrl(),
            MediaType.VIDEO
        )
        assertEquals(ResumeChoice.SameFile(freshHd), choice)
    }

    @Test
    fun `HD original re-extracts to the HD option when asset ids differ`() {
        // القراءة «المعرّف مختلف»: SD بمعرّف آخر وHD بالمعرّف
        // الأصلي — اختيار SD افتراضياً كان سيعيد من الصفر
        // خطأً؛ الجودة أولاً تختار HD فيستأنف.
        val freshHd = hdUrl(token = "AQOYm3fy")
        val choice = selectResumeOption(
            listOf(sdOption(efg = sdDiffEfg), hdOption(url = freshHd)),
            hdUrl(),
            MediaType.VIDEO
        )
        assertEquals(ResumeChoice.SameFile(freshHd), choice)
    }

    @Test
    fun `AUDIO original re-extracts via the SD option`() {
        val freshSd = sdUrl(token = "AQOl82E6")
        val choice = selectResumeOption(
            listOf(hdOption(), sdOption(url = freshSd)),
            sdUrl(),
            MediaType.AUDIO
        )
        assertEquals(ResumeChoice.SameFile(freshSd), choice)
    }

    // --- 8: جودة مفقودة / بلا خيارات ---

    @Test
    fun `missing same-quality option restarts with the available option`() {
        val freshSd = sdUrl(token = "AQOl82E6")
        val choice = selectResumeOption(
            listOf(sdOption(url = freshSd)),
            hdUrl(),
            MediaType.VIDEO
        )
        assertEquals(ResumeChoice.DifferentFile(freshSd), choice)
    }

    @Test
    fun `zero options is NoOption`() {
        assertEquals(ResumeChoice.NoOption, selectResumeOption(emptyList(), sdUrl(), MediaType.VIDEO))
    }

    // --- 9: تعيين الفشل (عربي حرفي مثبَّت) ---

    @Test
    fun `resume failure mapping covers every kind`() {
        assertEquals(
            "تعذّر العثور على الفيديو مجدداً — قد يكون حُذف من فيسبوك. الصق الرابط من جديد لتنزيله.",
            mapResumeFailure(FacebookFailureKind.NO_VIDEO_FOUND)
        )
        // الباقي يعيد نصوص التصنيف حرفياً.
        for (kind in FacebookFailureKind.entries) {
            if (kind == FacebookFailureKind.NO_VIDEO_FOUND) continue
            assertEquals(facebookFailureMessage(kind), mapResumeFailure(kind))
        }
    }

    // --- 10: تعيين 403 القديم — ثلاث شعب ---

    @Test
    fun `legacy 403 maps to the actionable legacy string`() {
        assertEquals(
            "انتهت صلاحية رابط هذا التنزيل — الصق رابط الفيديو من جديد لاستئنافه.",
            mapExpiredResumeError("خطأ من الخادم: HTTP 403", sdUrl(), "")
        )
    }

    @Test
    fun `legacy mapping covers any HTTP 4xx but not 5xx`() {
        assertEquals(
            "انتهت صلاحية رابط هذا التنزيل — الصق رابط الفيديو من جديد لاستئنافه.",
            mapExpiredResumeError("خطأ من الخادم: HTTP 404", sdUrl(), "")
        )
        assertNull(mapExpiredResumeError("خطأ من الخادم: HTTP 500", sdUrl(), ""))
    }

    @Test
    fun `legacy mapping keeps the raw message for direct links`() {
        assertNull(
            mapExpiredResumeError(
                "خطأ من الخادم: HTTP 403",
                "https://example.com/video.mp4",
                ""
            )
        )
    }

    @Test
    fun `legacy mapping keeps the raw message when an origin is stored`() {
        assertNull(
            mapExpiredResumeError(
                "خطأ من الخادم: HTTP 403",
                sdUrl(),
                "https://www.facebook.com/watch/?v=123"
            )
        )
    }

    @Test
    fun `legacy mapping keeps unrelated errors untouched`() {
        assertNull(mapExpiredResumeError(null, sdUrl(), ""))
        assertNull(mapExpiredResumeError("تعذر إكمال التحميل", sdUrl(), ""))
    }

    // --- 11: استمرارية الحقل الجديد ---

    @Test
    fun `download item with originUrl survives entity round-trip`() {
        val item = DownloadItem(
            id = "dl1",
            url = sdUrl(),
            fileName = "Video.mp4",
            progress = 0.5f,
            bytesDownloaded = 1000L,
            totalBytes = 4000L,
            speedBytesPerSec = 0L,
            status = DownloadStatus.PAUSED,
            mediaType = MediaType.VIDEO,
            savedUri = null,
            errorMessage = null,
            supportsResume = true,
            timestamp = 12345L,
            originUrl = "https://www.facebook.com/watch/?v=123"
        )
        assertEquals(item, item.toEntity().toDownloadItem())
    }

    @Test
    fun `old download JSON without originUrl parses with empty origin`() {
        val raw = """[
            {"id":"d1","url":"https://x/v.mp4","fileName":"v.mp4","progress":0.5,"bytesDownloaded":5,"totalBytes":10,"status":"PAUSED","mediaType":"VIDEO","savedUri":"","errorMessage":"","supportsResume":true,"timestamp":1}
        ]"""
        val (items, skipped) = parseDownloadJsonArray(raw)
        assertEquals(0, skipped)
        assertEquals(1, items.size)
        assertEquals("", items.first().originUrl)
    }

    @Test
    fun `new download JSON with originUrl keeps it`() {
        val raw = """[
            {"id":"d1","url":"https://x/v.mp4","fileName":"v.mp4","progress":0.5,"bytesDownloaded":5,"totalBytes":10,"status":"PAUSED","mediaType":"VIDEO","savedUri":"","errorMessage":"","supportsResume":true,"timestamp":1,"originUrl":"https://www.facebook.com/watch/?v=123"}
        ]"""
        val (items, skipped) = parseDownloadJsonArray(raw)
        assertEquals(0, skipped)
        assertEquals("https://www.facebook.com/watch/?v=123", items.first().originUrl)
    }
}
