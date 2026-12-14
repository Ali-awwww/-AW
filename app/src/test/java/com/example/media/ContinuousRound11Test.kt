package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة المستمرة 11: منصة Dropbox (تحقق حي 2026-12-12،
 * dl=1 يعيد 302 ثم 206 مع Range واسم ملف وحجم كامل).
 */
class ContinuousRound11Test {

    private val share =
        "https://www.dropbox.com/scl/fi/1m02uglezb6ejtrcz65zf/" +
            "GPUBreach.mp4?rlkey=rzrrh7cauajan78gytum3c2pi&dl=0"

    @Test
    fun `registry has 23 platforms`() {
        assertEquals(38, ExtractorSite.values().size) // الجولة 27ب: VK Video وVocaroo وiFunny
        assertEquals(
            ExtractorSite.DROPBOX,
            extractorSiteForPlatform("Dropbox")
        )
    }

    @Test
    fun `dropbox detection and file forms`() {
        assertEquals("Dropbox", detectExternalPlatform(share))
        assertTrue(isDropboxFileUrl(share))
        assertTrue(isCanonicalVideoUrl("Dropbox", share))
        assertTrue(
            isDropboxFileUrl(
                "https://www.dropbox.com/s/abc123/lecture.mp3?dl=0"
            )
        )
        assertTrue(
            isDropboxFileUrl(
                "https://dl.dropboxusercontent.com/scl/fi/x/y.mp4?rlkey=z"
            )
        )
        // مجلد ليس ملفاً واحداً، ومضيف مزيف لا يُصنَّف.
        assertFalse(
            isDropboxFileUrl(
                "https://www.dropbox.com/scl/fo/abc123/folder?rlkey=z&dl=0"
            )
        )
        assertFalse(
            isDropboxFileUrl(
                "https://www.dropbox.com/sh/abc123/folder?dl=0"
            )
        )
        assertNull(
            detectExternalPlatform(
                "https://www.dropbox.com.evil.com/scl/fi/x/y.mp4"
            )
        )
    }

    @Test
    fun `direct url forces dl 1 and keeps rlkey`() {
        assertEquals(
            "https://www.dropbox.com/scl/fi/1m02uglezb6ejtrcz65zf/" +
                "GPUBreach.mp4?rlkey=rzrrh7cauajan78gytum3c2pi&dl=1",
            dropboxDirectUrl(share)
        )
        assertEquals(
            "https://www.dropbox.com/scl/fi/x/y.mp4?dl=1",
            dropboxDirectUrl(
                "https://www.dropbox.com/scl/fi/x/y.mp4?raw=1"
            )
        )
    }

    @Test
    fun `probe parses video by extension with size and title`() {
        // الترويسة binary دائماً — النوع من الامتداد.
        val outcome = parseDropboxProbe(
            directUrl = dropboxDirectUrl(share),
            code = 206,
            contentType = "application/binary",
            contentDisposition =
                "attachment; filename=\"GPUBreach.mp4\"; " +
                    "filename*=UTF-8''GPUBreach.mp4",
            contentRange = "bytes 0-0/44791188"
        )
        val resolved = outcome as PlatformMediaOutcome.Resolved
        assertEquals(1, resolved.options.size)
        assertEquals(44791188L, resolved.options[0].sizeBytes)
        assertEquals(dropboxDirectUrl(share), resolved.options[0].url)
        assertEquals("GPUBreach", resolved.title)
        assertNull(resolved.thumbnailUrl)
    }

    @Test
    fun `probe audio and honest failures`() {
        val audio = parseDropboxProbe(
            "https://www.dropbox.com/scl/fi/x/lecture.mp3?dl=1",
            206, "application/binary", null, "bytes 0-0/12345"
        ) as PlatformMediaOutcome.Resolved
        assertEquals(
            FacebookVideoQuality.AUDIO_ONLY,
            audio.options[0].quality
        )
        assertEquals("lecture", audio.title)

        fun kind(outcome: PlatformMediaOutcome) =
            (outcome as PlatformMediaOutcome.Failed).kind
        assertEquals(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE,
            kind(
                parseDropboxProbe(
                    dropboxDirectUrl(share), 200, "text/html", null, null
                )
            )
        )
        assertEquals(
            PlatformFailureKind.NO_VIDEO_FOUND,
            kind(
                parseDropboxProbe(
                    dropboxDirectUrl(share), 404, "text/html", null, null
                )
            )
        )
        assertEquals(
            PlatformFailureKind.NOT_MEDIA_FILE,
            kind(
                parseDropboxProbe(
                    "https://www.dropbox.com/scl/fi/x/doc.pdf?dl=1",
                    206, "application/binary",
                    "attachment; filename=\"doc.pdf\"",
                    "bytes 0-0/10"
                )
            )
        )
    }
}
