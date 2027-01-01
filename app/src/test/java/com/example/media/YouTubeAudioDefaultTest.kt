package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * علي 2027-01-01: رابط يوتيوب EbDbbZZoxYE يفشل كصوت
 * (طلب كامل/نطاق كبير 403، نطاقات 1MiB تنجح) و«تحميله
 * كصوت» خيار افتراضي.
 */
class YouTubeAudioDefaultTest {

    private fun option(quality: FacebookVideoQuality, url: String) =
        ResolvedMediaOption(quality, url, -1L)

    @Test
    fun `audio only is the default selected download option`() {
        val audio = option(FacebookVideoQuality.AUDIO_ONLY, "https://x/a.m4a")
        val hd = option(FacebookVideoQuality.HD, "https://x/hd.mp4")
        assertEquals(audio, selectDefaultDownloadOption(listOf(hd, audio)))
        assertEquals(audio, selectDefaultDownloadOption(listOf(audio, hd)))
    }

    @Test
    fun `without audio option original quality stays default`() {
        val sd = option(FacebookVideoQuality.SD, "https://x/sd.mp4")
        val hd = option(FacebookVideoQuality.HD, "https://x/hd.mp4")
        assertEquals(hd, selectDefaultDownloadOption(listOf(sd, hd)))
        assertNull(selectDefaultDownloadOption(emptyList()))
    }

    @Test
    fun `googlevideo chunks are at most one mib and cover the file`() {
        val total = 4_398_329L
        var offset = 0L
        var chunks = 0
        while (true) {
            val end = googleVideoChunkEnd(offset, total) ?: break
            assertTrue(end - offset + 1 <= GOOGLE_VIDEO_CHUNK_BYTES)
            offset = end + 1
            chunks++
        }
        assertEquals(total, offset)
        assertEquals(5, chunks)
        assertNull(googleVideoChunkEnd(total, total))
    }

    @Test
    fun `threads share links are recognised for resolution`() {
        assertTrue(isThreadsShareUrl("https://www.threads.com/share/G9Y_gDxyz"))
        assertTrue(isThreadsShareUrl("https://www.threads.net/t/ABC123"))
        assertFalse(isThreadsShareUrl("https://www.threads.com/@user/post/ABC123"))
        assertEquals(
            "ABC123",
            extractThreadsPostCode("https://www.threads.com/@user/post/ABC123?xmt=1")
        )
    }

    @Test
    fun `shared threads share link is detected alone and in mixed text`() {
        val url = "https://www.threads.com/share/G9Y_gDxyz"
        assertEquals(
            url,
            detectSupportedLinkInText(url, DetectedLinkSource.SHARE)?.url
        )
        assertEquals(
            url,
            detectSupportedLinkInText(
                "شاهد هذا الفيديو $url من Threads",
                DetectedLinkSource.SHARE
            )?.url
        )
    }

    @Test
    fun `only googlevideo hosts take the chunked path`() {
        assertTrue(isGoogleVideoUrl("https://rr2---sn.googlevideo.com/videoplayback?id=x"))
        assertFalse(isGoogleVideoUrl("https://www.youtube.com/watch?v=x"))
        assertFalse(isGoogleVideoUrl("https://evilgooglevideo.com/x"))
        assertFalse(isGoogleVideoUrl("https://googlevideo.com.evil.com/x"))
    }

    @Test
    fun `newest sort uses phone file date not first scan stamp`() {
        val oldRow = MediaStoreRow(
            mediaId = 1, displayName = "old.mp3", title = "old",
            artist = null, album = null, durationMs = 1000,
            sizeBytes = 10, dateAddedSecs = 1_600_000_000L,
            dataPath = null, mimeType = "audio/mpeg",
            mediaType = MediaType.AUDIO
        )
        val item = oldRow.toMediaItem()
        assertEquals(1_600_000_000_000L, item.addedAtMs)
        val merged = mergeScannedTracks(
            existing = emptyList(), scanned = listOf(item),
            addedAtMs = 1_800_000_000_000L
        )
        assertEquals(1_600_000_000_000L, merged.newItems.single().addedAtMs)
    }
}
