package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة المستمرة 10: منصة Google Drive (تحقق حي
 * 2026-12-12، Range 206 مثبت) وقفز الطابور نفسه بدل
 * إعادة بناء المكتبة كلها عند كل نقرة.
 */
class ContinuousRound10Test {

    @Test
    fun `registry has 22 platforms`() {
        assertEquals(34, ExtractorSite.values().size) // الجولة 27ب: VK Video وVocaroo وiFunny
        assertEquals(
            ExtractorSite.GOOGLE_DRIVE,
            extractorSiteForPlatform("Google Drive")
        )
    }

    @Test
    fun `drive detection and file id forms`() {
        val id = "1CGfuuk-tCG_EYDPgXaig0Q_913T8fOs9"
        assertEquals(
            "Google Drive",
            detectExternalPlatform(
                "https://drive.google.com/file/d/$id/view?usp=sharing"
            )
        )
        assertEquals(
            id,
            extractGoogleDriveFileId(
                "https://drive.google.com/file/d/$id/view?usp=sharing"
            )
        )
        assertEquals(
            id,
            extractGoogleDriveFileId(
                "https://drive.google.com/open?id=$id"
            )
        )
        assertEquals(
            id,
            extractGoogleDriveFileId(
                "https://drive.google.com/uc?id=$id&export=download"
            )
        )
        assertTrue(
            isCanonicalVideoUrl(
                "Google Drive",
                "https://drive.google.com/file/d/$id/view"
            )
        )
        // مجلد ليس ملفاً واحداً، ومضيف مزيف لا يُصنَّف.
        assertNull(
            extractGoogleDriveFileId(
                "https://drive.google.com/drive/folders/$id"
            )
        )
        assertNull(
            detectExternalPlatform(
                "https://drive.google.com.evil.com/file/d/$id/view"
            )
        )
        assertNull(
            extractGoogleDriveFileId(
                "https://example.com/file/d/$id/view"
            )
        )
    }

    @Test
    fun `drive probe parses video with size title and cover`() {
        val id = "1CGfuuk-tCG_EYDPgXaig0Q_913T8fOs9"
        val outcome = parseGoogleDriveProbe(
            fileId = id,
            code = 206,
            contentType = "video/mp4",
            contentDisposition =
                "attachment; filename=\"CesiumSampleCollisions5_1.mp4\"",
            contentRange = "bytes 0-0/9463711"
        )
        val resolved = outcome as PlatformMediaOutcome.Resolved
        assertEquals(1, resolved.options.size)
        assertEquals(9463711L, resolved.options[0].sizeBytes)
        assertEquals(
            googleDriveDownloadUrl(id),
            resolved.options[0].url
        )
        assertEquals("CesiumSampleCollisions5_1", resolved.title)
        assertEquals(googleDriveThumbnailUrl(id), resolved.thumbnailUrl)
    }

    @Test
    fun `drive probe audio and honest failures`() {
        val id = "1CGfuuk-tCG_EYDPgXaig0Q_913T8fOs9"
        val audio = parseGoogleDriveProbe(
            id, 206, "audio/mpeg",
            "attachment; filename*=UTF-8''%D9%85%D8%AD%D8%A7%D8%B6%D8%B1%D8%A9.mp3",
            "bytes 0-0/12345"
        ) as PlatformMediaOutcome.Resolved
        assertEquals(
            FacebookVideoQuality.AUDIO_ONLY,
            audio.options[0].quality
        )
        assertEquals("محاضرة", audio.title)
        assertNull(audio.thumbnailUrl)

        fun kind(outcome: PlatformMediaOutcome) =
            (outcome as PlatformMediaOutcome.Failed).kind
        assertEquals(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE,
            kind(parseGoogleDriveProbe(id, 200, "text/html", null, null))
        )
        assertEquals(
            PlatformFailureKind.NO_VIDEO_FOUND,
            kind(parseGoogleDriveProbe(id, 404, "text/html", null, null))
        )
        assertEquals(
            PlatformFailureKind.NOT_MEDIA_FILE,
            kind(
                parseGoogleDriveProbe(
                    id, 206, "application/pdf", null, "bytes 0-0/10"
                )
            )
        )
    }

    @Test
    fun `same queue seeks instead of rebuilding library`() {
        val ids = listOf("a", "b", "c")
        assertTrue(shouldSeekSameQueue(ids, ids, ids, true))
        // ترتيب مختلف أو عناصر مشغّل مختلفة أو بيانات
        // تغيّرت: إعادة بناء كما كانت.
        assertFalse(
            shouldSeekSameQueue(
                listOf("b", "a", "c"), ids, ids, true
            )
        )
        assertFalse(
            shouldSeekSameQueue(ids, ids, listOf("a", "b"), true)
        )
        assertFalse(shouldSeekSameQueue(ids, ids, ids, false))
        assertFalse(
            shouldSeekSameQueue(
                emptyList(), emptyList(), emptyList(), true
            )
        )
    }
}
