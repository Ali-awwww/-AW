package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 13 (حزمة B) — «إعادة التحميل بصيغة أخرى»:
 * دروز [RedownloadFormat] النقية. النسخة الجديدة مستقلة
 * دائماً (اسم مميَّز بالصيغة، والتنزيل نفسه بمعرّف جديد
 * في `startDownload`) والأصلية لا تُمسّ؛ والتعذّر يُعلَن
 * برسالة صادقة لا بصمت.
 */
class RedownloadFormatTest {

    private fun inspection(
        url: String = "https://example.com/lecture.mp4",
        resolvedOptions: List<ResolvedMediaOption> = emptyList(),
        detectedMediaType: MediaType = MediaType.VIDEO,
        mimeType: String? = "video/mp4",
        suggestedFileName: String = "lecture.mp4",
        contentLengthBytes: Long = 10_000_000L,
        errorNote: String? = null,
        refusalReason: String? = null,
        isSupportedPlatformPage: Boolean = false,
        originUrl: String = ""
    ) = LinkInspectionResult(
        url = url,
        isSupportedPlatformPage = isSupportedPlatformPage,
        platformName = "",
        suggestedFileName = suggestedFileName,
        mimeType = mimeType,
        contentLengthBytes = contentLengthBytes,
        supportsRange = true,
        detectedMediaType = detectedMediaType,
        errorNote = errorNote,
        resolvedOptions = resolvedOptions,
        refusalReason = refusalReason,
        originUrl = originUrl
    )

    // --- اختيار الرابط القابل لإعادة الفحص ---

    @Test
    fun `platform origin wins over signed media url`() {
        assertEquals(
            "https://www.youtube.com/watch?v=abc",
            redownloadableSourceUrl(
                "https://www.youtube.com/watch?v=abc",
                "https://rr1.googlevideo.com/videoplayback?expire=1"
            )
        )
    }

    @Test
    fun `direct download url is the source when no origin`() {
        assertEquals(
            "https://example.com/lecture.mp3",
            redownloadableSourceUrl("", "https://example.com/lecture.mp3")
        )
    }

    @Test
    fun `no http source means honest failure`() {
        assertNull(redownloadableSourceUrl("", ""))
        assertNull(redownloadableSourceUrl("", "content://media/1"))
        assertNull(redownloadableSourceUrl("file:///x", ""))
    }

    // --- من يُعرض له الخيار ---

    @Test
    fun `only downloaded library items get the option`() {
        assertTrue(
            isDownloadedLibraryItem(
                MediaItemData(
                    id = "dl_1", title = "t", artistOrDesc = "",
                    mediaUri = "content://x", artworkUri = ""
                )
            )
        )
        assertTrue(
            isDownloadedLibraryItem(
                MediaItemData(
                    id = "x", title = "t", artistOrDesc = "",
                    mediaUri = "content://x", artworkUri = "",
                    category = "التحميلات"
                )
            )
        )
        assertFalse(
            isDownloadedLibraryItem(
                MediaItemData(
                    id = "ms_1", title = "t", artistOrDesc = "",
                    mediaUri = "content://x", artworkUri = "",
                    category = "General", isLocal = true
                )
            )
        )
    }

    // --- خيارات منصة محلولة: جودات فيديو + صوت واحد ---

    @Test
    fun `resolved options give every video quality plus one audio`() {
        val options = redownloadFormatOptions(
            inspection(
                url = "https://www.facebook.com/watch/?v=1",
                isSupportedPlatformPage = true,
                originUrl = "https://www.facebook.com/watch/?v=1",
                resolvedOptions = listOf(
                    ResolvedMediaOption(
                        FacebookVideoQuality.SD,
                        "https://video.xx.fbcdn.net/sd.mp4?oh=1",
                        sizeBytes = 5_000_000L
                    ),
                    ResolvedMediaOption(
                        FacebookVideoQuality.HD,
                        "https://video.xx.fbcdn.net/hd.mp4?oh=2",
                        sizeBytes = 12_000_000L
                    )
                )
            )
        )
        assertEquals(3, options.size)
        assertEquals(
            listOf(MediaType.VIDEO, MediaType.VIDEO, MediaType.AUDIO),
            options.map { it.mediaType }
        )
        assertTrue(options[0].label.contains("SD"))
        assertTrue(options[1].label.contains("HD"))
        // الصوت من فيديو قابل للفصل → فصل إلى m4a،
        // وحجمه غير معروف بصدق (حجم الفيديو ليس حجمه).
        assertTrue(options[2].needsAudioSplit)
        assertEquals("m4a", options[2].fileExtension)
        assertEquals("mp4", options[1].fileExtension)
    }

    @Test
    fun `explicit audio option is not duplicated`() {
        val options = redownloadFormatOptions(
            inspection(
                resolvedOptions = listOf(
                    ResolvedMediaOption(
                        FacebookVideoQuality.P720,
                        "https://cdn.example.com/v720.mp4",
                        audioUrl = "https://cdn.example.com/a.m4a",
                        needsAudioMux = true
                    ),
                    ResolvedMediaOption(
                        FacebookVideoQuality.AUDIO_ONLY,
                        "https://cdn.example.com/only.m4a",
                        sizeBytes = 3_000_000L
                    )
                )
            )
        )
        assertEquals(2, options.size)
        assertEquals(MediaType.VIDEO, options[0].mediaType)
        assertTrue(options[0].needsAudioMux)
        assertEquals("https://cdn.example.com/a.m4a", options[0].audioUrl)
        assertEquals(MediaType.AUDIO, options[1].mediaType)
        assertEquals("https://cdn.example.com/only.m4a", options[1].url)
        assertFalse(options[1].needsAudioSplit)
    }

    @Test
    fun `audio only source offers no fake video`() {
        val options = redownloadFormatOptions(
            inspection(
                resolvedOptions = listOf(
                    ResolvedMediaOption(
                        FacebookVideoQuality.AUDIO_ONLY,
                        "https://cdn.example.com/only.mp3"
                    )
                )
            )
        )
        assertEquals(1, options.size)
        assertEquals(MediaType.AUDIO, options.single().mediaType)
    }

    // --- رابط مباشر ---

    @Test
    fun `direct video offers video and split audio`() {
        val options = redownloadFormatOptions(inspection())
        assertEquals(2, options.size)
        assertEquals(MediaType.VIDEO, options[0].mediaType)
        assertEquals("mp4", options[0].fileExtension)
        assertEquals(MediaType.AUDIO, options[1].mediaType)
        assertTrue(options[1].needsAudioSplit)
        assertEquals("m4a", options[1].fileExtension)
        // حجم الصوت المفصول غير معروف — لا يُخترَع.
        assertEquals(-1L, options[1].sizeBytes)
    }

    @Test
    fun `direct audio offers audio only with its real extension`() {
        val options = redownloadFormatOptions(
            inspection(
                url = "https://example.com/lecture.mp3",
                detectedMediaType = MediaType.AUDIO,
                mimeType = "audio/mpeg",
                suggestedFileName = "lecture.mp3"
            )
        )
        assertEquals(1, options.size)
        assertEquals(MediaType.AUDIO, options.single().mediaType)
        assertEquals("mp3", options.single().fileExtension)
        assertFalse(options.single().needsAudioSplit)
    }

    @Test
    fun `unsplittable direct video offers no audio`() {
        val options = redownloadFormatOptions(
            inspection(
                url = "https://example.com/movie.webm",
                mimeType = "video/webm",
                suggestedFileName = "movie.webm"
            )
        )
        assertEquals(1, options.size)
        assertEquals(MediaType.VIDEO, options.single().mediaType)
        assertEquals("webm", options.single().fileExtension)
    }

    // --- تعذّر صادق ---

    @Test
    fun `failed inspection gives its honest message and no options`() {
        val failed = inspection(errorNote = "تعذّر الوصول إلى الرابط")
        assertTrue(redownloadFormatOptions(failed).isEmpty())
        assertEquals(
            "تعذّر الوصول إلى الرابط",
            redownloadFailureMessage(failed)
        )
        val refused = inspection(
            isSupportedPlatformPage = true,
            refusalReason = "هذا الفيديو خاص"
        )
        assertTrue(redownloadFormatOptions(refused).isEmpty())
        assertEquals("هذا الفيديو خاص", redownloadFailureMessage(refused))
    }

    @Test
    fun `successful inspection has no failure message`() {
        assertNull(redownloadFailureMessage(inspection()))
    }

    // --- اسم النسخة الجديدة مميَّز عن الأصلية ---

    @Test
    fun `new copy name carries the format and never equals original`() {
        val audio = RedownloadFormatOption(
            label = "صوت فقط",
            mediaType = MediaType.AUDIO,
            url = "https://example.com/x",
            needsAudioSplit = true,
            fileExtension = "m4a"
        )
        val name = redownloadFileName("محاضرة الشيخ.mp4", audio)
        assertEquals("محاضرة الشيخ (صوت فقط).m4a", name)
        assertFalse(name == "محاضرة الشيخ.mp4")

        val hd = RedownloadFormatOption(
            label = "فيديو — جودة عالية (HD)",
            mediaType = MediaType.VIDEO,
            url = "https://example.com/x",
            fileExtension = "mp4"
        )
        assertEquals(
            "محاضرة الشيخ (فيديو — جودة عالية (HD)).mp4",
            redownloadFileName("محاضرة الشيخ (صوت فقط).m4a", hd)
        )
        assertEquals(
            "تحميل (صوت فقط).m4a",
            redownloadFileName("", audio)
        )
    }

    // --- مطابقة نتيجة الفحص للطلب ---

    @Test
    fun `inspection of another pasted link does not match`() {
        assertTrue(
            redownloadInspectionMatches(
                "https://www.facebook.com/watch/?v=1",
                inspection(url = "https://www.facebook.com/watch/?v=1")
            )
        )
        // ترقية http→https في الفحص لا تكسر المطابقة.
        assertTrue(
            redownloadInspectionMatches(
                "http://www.facebook.com/watch/?v=1",
                inspection(url = "https://www.facebook.com/watch/?v=1")
            )
        )
        assertFalse(
            redownloadInspectionMatches(
                "https://www.facebook.com/watch/?v=1",
                inspection(url = "https://example.com/other.mp4")
            )
        )
    }

    // --- الرابط الأصلي يعبر إلى عنصر المكتبة ---

    @Test
    fun `download item carries its source url into the library item`() {
        val item = downloadItemToMediaItem(
            DownloadItem(
                id = "abc",
                url = "https://video.xx.fbcdn.net/hd.mp4?oh=2",
                fileName = "lecture.mp4",
                status = DownloadStatus.COMPLETED,
                mediaType = MediaType.VIDEO,
                savedUri = "content://downloads/1",
                originUrl = "https://www.facebook.com/watch/?v=1"
            )
        )
        assertEquals(
            "https://www.facebook.com/watch/?v=1",
            item?.sourceUrl
        )
        val direct = downloadItemToMediaItem(
            DownloadItem(
                id = "def",
                url = "https://example.com/lecture.mp3",
                fileName = "lecture.mp3",
                status = DownloadStatus.COMPLETED,
                mediaType = MediaType.AUDIO,
                savedUri = "content://downloads/2"
            )
        )
        assertEquals(
            "https://example.com/lecture.mp3",
            direct?.sourceUrl
        )
    }
}
