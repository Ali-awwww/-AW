package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * دفعة 5 — HTTP 403 وتكرار التحميل:
 * - 403 ثم نجاح بعد إعادة استخراج الأصل (قرار الاسترداد
 *   بحدّه، والجزئي محفوظ لا محذوف).
 * - 403 دائم → فشل صادق محدد بعد حدّ المحاولات.
 * - مكرر نفس المحتوى والصيغة يُدمج (نشط/فاشل/مكتمل).
 * - إعادة التحميل بصيغة أخرى لا تُمنع.
 * - ترويسات التجديد تحاكي طلب وسائط الهاتف وبلا
 *   Accept-Encoding يدوي أبداً.
 */
class Batch5Download403DuplicateTest {

    // ---------- 403: استرداد ثم نجاح ----------

    @Test
    fun `403 then success after reextracting origin`() {
        // محاكاة التسلسل الكامل: تحميل يردّ 403، قرار
        // الاسترداد إعادة استخراج، المستخرج يعيد رابطاً
        // موقّعاً جديداً، التحميل به ينجح من الجزئي.
        var attemptsUsed = 0
        var currentUrl = "https://cdn.example/v.mp4?sig=old"
        var downloaded = false
        val extractOrigin = {
            "https://cdn.example/v.mp4?sig=fresh"
        }
        repeat(4) {
            if (downloaded) return@repeat
            val error = if (currentUrl.endsWith("sig=old")) {
                "خطأ من الخادم: HTTP 403"
            } else {
                null
            }
            if (error == null) {
                downloaded = true
                return@repeat
            }
            when (
                decideDownload403Recovery(
                    error,
                    canReextractOrigin = true,
                    attemptsUsed = attemptsUsed
                )
            ) {
                Download403Recovery.REEXTRACT_ORIGIN -> {
                    attemptsUsed++
                    currentUrl = extractOrigin()
                }
                Download403Recovery.FAIL_HONEST ->
                    return@repeat
            }
        }
        assertTrue(downloaded)
        assertEquals(1, attemptsUsed)
        assertTrue(currentUrl.endsWith("sig=fresh"))
    }

    @Test
    fun `403 and 410 with partial keep partial for resume`() {
        // كان الحكم RESTART_FRESH فيُحذف الجزئي كله ثم
        // يفشل الطلب الجديد بالرفض نفسه.
        assertEquals(
            ResumeRangeVerdict.KEEP_PARTIAL_ERROR,
            resumeRangeVerdict(403, null, 400L, 1000L)
        )
        assertEquals(
            ResumeRangeVerdict.KEEP_PARTIAL_ERROR,
            resumeRangeVerdict(410, null, 400L, 1000L)
        )
        assertEquals(
            ResumeRangeVerdict.KEEP_PARTIAL_ERROR,
            resumeRangeVerdict(404, null, 400L, 1000L)
        )
        // الأحكام السليمة كما كانت.
        assertEquals(
            ResumeRangeVerdict.APPEND,
            resumeRangeVerdict(206, "bytes 400-999/1000", 400L, 1000L)
        )
        assertEquals(
            ResumeRangeVerdict.COMPLETE_ALREADY,
            resumeRangeVerdict(416, "bytes */1000", 1000L, 1000L)
        )
    }

    @Test
    fun `refreshed headers mimic phone media request without accept-encoding`() {
        val headers = downloadRequestHeaders(
            url = "https://cdn.example/v.mp4?sig=x",
            originUrl = "https://www.facebook.com/watch/?v=123",
            mediaType = MediaType.VIDEO,
            refreshed = true,
            userAgent = "ExtractorUA/1.0",
            mediaReferer = "https://facebook.com/"
        )
        assertFalse(
            headers.keys.any {
                it.equals("Accept-Encoding", ignoreCase = true)
            }
        )
        // Referer الأصل نفسه لا جذر المضيف، وUA المستخرج ثابت.
        assertEquals(
            "https://www.facebook.com/watch/?v=123",
            headers["Referer"]
        )
        assertEquals("ExtractorUA/1.0", headers["User-Agent"])
        assertEquals("video", headers["sec-fetch-dest"])
        assertEquals("no-cors", headers["sec-fetch-mode"])
        assertEquals("cross-site", headers["sec-fetch-site"])
        assertEquals("*/*", headers["Accept"])

        val audio = downloadRequestHeaders(
            url = "https://cdn.example/a.m4a",
            originUrl = "",
            mediaType = MediaType.AUDIO,
            refreshed = true,
            userAgent = "UA",
            mediaReferer = "https://imgur.com/"
        )
        assertEquals("audio", audio["sec-fetch-dest"])
        assertEquals("https://imgur.com/", audio["Referer"])

        // العادية كما كانت: UA + Referer منصة فقط.
        val plain = downloadRequestHeaders(
            url = "https://i.imgur.com/x.mp4",
            originUrl = "https://imgur.com/gallery/x",
            mediaType = MediaType.VIDEO,
            refreshed = false,
            userAgent = "UA",
            mediaReferer = "https://imgur.com/"
        )
        assertEquals(
            mapOf(
                "User-Agent" to "UA",
                "Referer" to "https://imgur.com/"
            ),
            plain
        )
    }

    // ---------- 403 دائم: فشل صادق بحدّ واضح ----------

    @Test
    fun `permanent 403 fails honestly after attempt limit`() {
        var attemptsUsed = 0
        var decision = decideDownload403Recovery(
            "خطأ من الخادم: HTTP 403", true, attemptsUsed
        )
        while (decision == Download403Recovery.REEXTRACT_ORIGIN) {
            attemptsUsed++
            decision = decideDownload403Recovery(
                "خطأ من الخادم: HTTP 403", true, attemptsUsed
            )
        }
        assertEquals(MAX_AUTO_403_REEXTRACT_ATTEMPTS, attemptsUsed)
        assertEquals(Download403Recovery.FAIL_HONEST, decision)

        val message = download403HonestMessage(
            403, hasOrigin = true, attemptsUsed = attemptsUsed
        )
        assertTrue(message.contains("HTTP 403"))
        assertTrue(message.contains("إعادة استخراج الرابط الأصلي"))
        assertTrue(message.contains("إعادة المحاولة"))

        // بلا أصل: لا وعد بإعادة استخراج، والتجديد مذكور.
        assertEquals(
            Download403Recovery.FAIL_HONEST,
            decideDownload403Recovery(
                "خطأ من الخادم: HTTP 403", false, 0
            )
        )
        val direct = download403HonestMessage(
            403, hasOrigin = false, attemptsUsed = 0
        )
        assertTrue(direct.contains("تجديد ترويسات"))
        assertFalse(direct.contains("إعادة استخراج الرابط الأصلي"))

        // غير 403/410 لا استرداد تلقائياً.
        assertEquals(
            Download403Recovery.FAIL_HONEST,
            decideDownload403Recovery(
                "خطأ من الخادم: HTTP 404", true, 0
            )
        )
        assertNull(httpStatusCodeFromDownloadError("انقطع الاتصال"))
        assertEquals(
            410,
            httpStatusCodeFromDownloadError("خطأ من الخادم: HTTP 410")
        )
    }

    // ---------- تطبيع هوية الرابط ----------

    @Test
    fun `identity url normalization unifies same content links`() {
        assertEquals(
            normalizeDownloadIdentityUrl(
                "https://www.youtube.com/watch?v=abc123&utm_source=x&t=42"
            ),
            normalizeDownloadIdentityUrl("https://youtu.be/abc123?si=zz")
        )
        assertEquals(
            normalizeDownloadIdentityUrl(
                "https://youtube.com/shorts/abc123"
            ),
            normalizeDownloadIdentityUrl(
                "http://m.youtube.com/watch?v=abc123&feature=share"
            )
        )
        assertEquals(
            normalizeDownloadIdentityUrl(
                "https://www.facebook.com/watch/?v=99&fbclid=zz"
            ),
            normalizeDownloadIdentityUrl(
                "https://m.facebook.com/watch?v=99"
            )
        )
        assertEquals(
            "https://example.com/a/b.mp4?x=1&y=2",
            normalizeDownloadIdentityUrl(
                "http://www.example.com:80/a//b.mp4/?y=2&x=1#frag"
            )
        )
        // محتوى مختلف يبقى مختلفاً.
        assertFalse(
            normalizeDownloadIdentityUrl(
                "https://youtube.com/watch?v=aaa"
            ) == normalizeDownloadIdentityUrl(
                "https://youtube.com/watch?v=bbb"
            )
        )
    }

    // ---------- دمج المكرر ----------

    private fun item(
        id: String,
        status: DownloadStatus,
        originUrl: String = "https://youtube.com/watch?v=abc123",
        url: String = "https://cdn.example/v.mp4?sig=1",
        mediaType: MediaType = MediaType.VIDEO,
        totalBytes: Long = 10_000L,
        fileName: String = "محاضرة.mp4",
        mediaLabel: String = ""
    ) = DownloadItem(
        id = id,
        url = url,
        fileName = fileName,
        totalBytes = totalBytes,
        status = status,
        mediaType = mediaType,
        originUrl = originUrl,
        mediaLabel = mediaLabel
    )

    private fun request(
        originUrl: String = "https://youtu.be/abc123?utm_medium=x",
        url: String = "https://cdn.example/v.mp4?sig=2",
        mediaType: MediaType = MediaType.VIDEO,
        totalBytes: Long = 10_000L,
        fileName: String = "محاضرة.mp4",
        mediaLabel: String = "",
        hlsTargetHeight: Int = 0
    ) = DownloadIdentityDescriptor(
        originUrl = originUrl,
        url = url,
        mediaType = mediaType,
        mediaLabel = mediaLabel,
        totalBytes = totalBytes,
        fileName = fileName,
        hlsTargetHeight = hlsTargetHeight
    )

    @Test
    fun `duplicate active download is merged not recreated`() {
        val active = item("a", DownloadStatus.DOWNLOADING)
        val (decision, matched) = decideDuplicateDownload(
            request(), listOf(active)
        )
        assertEquals(
            DuplicateDownloadDecision.MERGE_ACTIVE, decision
        )
        assertEquals("a", matched?.id)

        val queued = item("q", DownloadStatus.QUEUED)
        assertEquals(
            DuplicateDownloadDecision.MERGE_ACTIVE,
            decideDuplicateDownload(request(), listOf(queued)).first
        )
    }

    @Test
    fun `duplicate failed or paused resumes existing partial`() {
        val failed = item("f", DownloadStatus.FAILED)
        val (decision, matched) = decideDuplicateDownload(
            request(), listOf(failed)
        )
        assertEquals(
            DuplicateDownloadDecision.MERGE_RESUME_INACTIVE,
            decision
        )
        assertEquals("f", matched?.id)
    }

    @Test
    fun `duplicate completed same format is merged`() {
        val completed = item("c", DownloadStatus.COMPLETED)
        assertEquals(
            DuplicateDownloadDecision.MERGE_COMPLETED,
            decideDuplicateDownload(request(), listOf(completed)).first
        )
        // رابط وسائط نفسه بلا أصل.
        val direct = item(
            "d", DownloadStatus.COMPLETED,
            originUrl = "",
            url = "https://example.com/lecture.mp3",
            mediaType = MediaType.AUDIO,
            fileName = "lecture.mp3"
        )
        assertEquals(
            DuplicateDownloadDecision.MERGE_COMPLETED,
            decideDuplicateDownload(
                request(
                    originUrl = "",
                    url = "http://www.example.com/lecture.mp3/",
                    mediaType = MediaType.AUDIO,
                    fileName = "lecture.mp3"
                ),
                listOf(direct)
            ).first
        )
        // عنوان+حجم من مرآتين مختلفتين.
        val mirror = item(
            "m", DownloadStatus.DOWNLOADING,
            originUrl = "",
            url = "https://mirror-a.example/x.mp4"
        )
        assertEquals(
            DuplicateDownloadDecision.MERGE_ACTIVE,
            decideDuplicateDownload(
                request(
                    originUrl = "",
                    url = "https://mirror-b.example/y.mp4"
                ),
                listOf(mirror)
            ).first
        )
    }

    @Test
    fun `different content is not merged`() {
        val other = item(
            "o", DownloadStatus.DOWNLOADING,
            originUrl = "https://youtube.com/watch?v=zzz999",
            url = "https://cdn.example/other.mp4",
            totalBytes = 20_000L,
            fileName = "أخرى.mp4"
        )
        val (decision, matched) = decideDuplicateDownload(
            request(), listOf(other)
        )
        assertEquals(DuplicateDownloadDecision.ALLOW, decision)
        assertNull(matched)
    }

    // ---------- إعادة بصيغة أخرى لا تُمنع ----------

    @Test
    fun `redownload in another format is not blocked`() {
        val completedHd = item("c", DownloadStatus.COMPLETED)
        // جودة أخرى بحجم آخر.
        assertEquals(
            DuplicateDownloadDecision.ALLOW,
            decideDuplicateDownload(
                request(totalBytes = 4_000L),
                listOf(completedHd)
            ).first
        )
        // صوت فقط بدل فيديو.
        assertEquals(
            DuplicateDownloadDecision.ALLOW,
            decideDuplicateDownload(
                request(
                    mediaType = MediaType.AUDIO,
                    totalBytes = 1_000L,
                    fileName = "محاضرة (صوت فقط).m4a"
                ),
                listOf(completedHd)
            ).first
        )
        // وسيط آخر من منشور متعدد الوسائط.
        val labelled = item(
            "l", DownloadStatus.COMPLETED,
            mediaLabel = "فيديو 1"
        )
        assertEquals(
            DuplicateDownloadDecision.ALLOW,
            decideDuplicateDownload(
                request(mediaLabel = "فيديو 2"),
                listOf(labelled)
            ).first
        )
        // ارتفاع HLS آخر.
        assertEquals(
            DuplicateDownloadDecision.ALLOW,
            decideDuplicateDownload(
                request(
                    totalBytes = -1L,
                    hlsTargetHeight = 720
                ),
                listOf(
                    item(
                        "h", DownloadStatus.COMPLETED,
                        totalBytes = -1L
                    )
                ),
                existingHlsTargetHeight = { 360 }
            ).first
        )
        // النسخة الإضافية المقصودة صراحة تمرّ ولو طابقت
        // الصيغة القائمة حرفياً (حوار إعادة التحميل).
        assertEquals(
            DuplicateDownloadDecision.ALLOW,
            decideDuplicateDownload(
                request(),
                listOf(completedHd),
                allowDuplicateCopy = true
            ).first
        )
    }
}
