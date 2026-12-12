package com.example.media

import com.example.ui.screens.downloadCardStatusText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة المستمرة 5: درزات نقية لإصلاحات التدقيق —
 * إيقاف أثناء النسخ النهائي، تشويش سرعة التحميل،
 * وسقف ذاكرة الأغلفة.
 */
class ContinuousRound5Test {

    @Test
    fun `stop during final copy with saved file is success not paused`() {
        // الملف حُفظ فعلاً وحُذف الجزئي: إبلاغه إيقافاً
        // يعني استئنافاً من الصفر ونسخة ثانية وملفاً يتيماً.
        assertEquals(
            DownloadStopOutcome.KEEP_ON_ERROR,
            resolveDownloadStopOutcome(
                isPaused = true, isStopped = true, error = null,
                hasSavedFile = true
            )
        )
        // بلا ملف محفوظ يبقى السلوك كما كان حرفياً.
        assertEquals(
            DownloadStopOutcome.PAUSED,
            resolveDownloadStopOutcome(
                isPaused = true, isStopped = true, error = null,
                hasSavedFile = false
            )
        )
        assertEquals(
            DownloadStopOutcome.KEEP_RESUMABLE,
            resolveDownloadStopOutcome(
                isPaused = false, isStopped = true, error = null
            )
        )
    }

    @Test
    fun `download speed unit stays after the number`() {
        val downloading = DownloadItem(
            id = "r5_speed",
            url = "https://example.com/lecture.mp4",
            fileName = "درس.mp4",
            progress = 0.42f,
            bytesDownloaded = 18_000_000L,
            totalBytes = 43_000_000L,
            speedBytesPerSec = 1_200_000L,
            status = DownloadStatus.DOWNLOADING,
            mediaType = MediaType.VIDEO
        )
        val text = downloadCardStatusText(downloading, false)
        // «ث» خارج العزل اللاتيني: لا «ث1.14 MB/» مشوشة.
        assertTrue(text, text.contains("\u2069/ث"))
        assertTrue(text, !text.contains("/ث\u2069"))
    }

    @Test
    fun `archive org identifier and metadata parse`() {
        assertEquals(
            "BigBuckBunny_124",
            extractArchiveOrgIdentifier(
                "https://archive.org/details/BigBuckBunny_124"
            )
        )
        assertEquals(
            null,
            extractArchiveOrgIdentifier("https://archive.org/")
        )
        assertEquals(
            "Archive.org",
            detectExternalPlatform(
                "https://archive.org/details/BigBuckBunny_124"
            )
        )
        assertTrue(
            isCanonicalVideoUrl(
                "Archive.org",
                "https://archive.org/details/BigBuckBunny_124"
            )
        )
        // عينة بشكل واجهة البيانات الحقيقية (تحقق حي
        // 2026-12-12): فيديو بأبعاد وحجم + صوت + مصغّر
        // ونص يُستبعدان.
        val outcome = parseArchiveOrgMetadata(
            "BigBuckBunny_124",
            """
            {"metadata":{"title":"Big Buck Bunny","creator":"Blender"},
             "files":[
              {"name":"bbb.thumbs/shot_000001.jpg","size":"10377"},
              {"name":"Content/big_buck_bunny_720p.mp4","size":"61878609","height":"360","width":"640"},
              {"name":"bbb_1080p.mp4","size":"200000000","height":"1080","width":"1920"},
              {"name":"soundtrack.mp3","size":"5000000"},
              {"name":"readme.txt","size":"100"}
             ]}
            """.trimIndent()
        )
        val resolved = outcome as PlatformMediaOutcome.Resolved
        assertEquals("Big Buck Bunny", resolved.title)
        assertEquals("Blender", resolved.author)
        assertEquals(3, resolved.options.size)
        assertEquals(
            FacebookVideoQuality.P1080, resolved.options[0].quality
        )
        assertEquals(
            "https://archive.org/download/BigBuckBunny_124/bbb_1080p.mp4",
            resolved.options[0].url
        )
        assertEquals(
            FacebookVideoQuality.AUDIO_ONLY,
            resolved.options.last().quality
        )
    }

    @Test
    fun `artwork cache holds a large library`() {
        // مكتبة آلاف المقاطع: سقف 200 كان طحن إعادة توليد
        // دائماً؛ سقف الحجم 50MB يبقى الحارس الفعلي.
        assertTrue(MAX_ARTWORK_CACHE_FILES >= 2000)
        assertEquals(50L * 1024 * 1024, MAX_ARTWORK_CACHE_BYTES)
    }
}
