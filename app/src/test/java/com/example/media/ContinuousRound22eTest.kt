package com.example.media

import androidx.media3.common.PlaybackException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 22 (حزمة E — بند خطة التفوق 7): قياس الصيغ
 * النادرة قبل كلفة FFmpeg. محرك Media3 1.5.1 الافتراضي
 * بلا FFmpeg: AVI/FLV مدعومتا حاوية، وWMA/ASF/RM/AIFF
 * بلا مستخرج. كان wma/aiff «مقبولين» كأنهما يعملان،
 * وكل فشل تشغيل يُقال عنه «محذوف أو تالف»، ورابط
 * .ra المباشر يُصنَّف فيديو افتراضياً، وAMR/M4B/TS
 * المدعومة فعلياً غائبة من القبول. زائد صيد أخطاء:
 * تخطي الخطأ كان يشغّل التالي ولو كان المستخدم
 * موقوفاً، وبحث المكتبة لا يطابق الأرقام المشرقية.
 */
class ContinuousRound22eTest {

    @Test
    fun `unsupported formats are classified by kind but not promised playable`() {
        assertFalse("wma" in MEDIA_AUDIO_EXTENSIONS)
        assertFalse("aiff" in MEDIA_AUDIO_EXTENSIONS)
        assertEquals(
            MediaType.AUDIO, classifyMedia("song.wma", "")
        )
        assertEquals(
            MediaType.AUDIO, classifyMedia("song.aiff", "")
        )
        assertEquals(
            MediaType.AUDIO,
            classifyMedia("lecture.ra", "application/octet-stream")
        )
        assertEquals(
            MediaType.VIDEO,
            classifyMedia("clip.rm", "application/octet-stream")
        )
        assertEquals(
            MediaType.VIDEO, classifyMedia("clip.wmv", "")
        )
        assertTrue(isVideoFile("clip.asf", null))
        assertFalse(isVideoFile("song.wma", null))
    }

    @Test
    fun `supported formats that were missing are accepted`() {
        assertEquals(
            MediaType.AUDIO, classifyMedia("voice.amr", "")
        )
        assertEquals(
            MediaType.AUDIO, classifyMedia("voice.awb", "")
        )
        assertEquals(
            MediaType.AUDIO, classifyMedia("book.m4b", "")
        )
        assertEquals(
            MediaType.VIDEO, classifyMedia("clip.m4v", "")
        )
        assertEquals(
            MediaType.VIDEO, classifyMedia("clip.ts", "")
        )
        assertEquals(
            MediaType.VIDEO, classifyMedia("clip.m2ts", "")
        )
        assertEquals(
            MediaType.VIDEO, classifyMedia("clip.vob", "")
        )
        // AVI/FLV حاويتاهما مدعومتان في Media3 1.5.1.
        assertEquals(
            MediaType.VIDEO, classifyMedia("clip.avi", "")
        )
        assertEquals(
            MediaType.VIDEO, classifyMedia("clip.flv", "")
        )
    }

    @Test
    fun `mime naming stays honest for shared and unsupported types`() {
        assertEquals(
            "audio/x-ms-wma",
            resolveMimeTypeForFile("song.wma", null, MediaType.AUDIO)
        )
        assertEquals(
            "video/x-ms-wmv",
            resolveMimeTypeForFile("clip.wmv", null, MediaType.VIDEO)
        )
        // أنواع مشتركة لا تسرق تسمية الامتداد الأصلي.
        assertEquals("ogg", extensionForMimeType("audio/ogg"))
        assertEquals("ts", extensionForMimeType("video/mp2t"))
        assertEquals("aiff", extensionForMimeType("audio/aiff"))
        assertEquals("rm", extensionForMimeType("video/vnd.rn-realvideo"))
        assertEquals("amr", extensionForMimeType("audio/amr"))
    }

    @Test
    fun `unsupported label comes from mime first then extension`() {
        assertEquals(
            "WMA",
            unsupportedFormatLabel(
                "https://x/download?id=1", "audio/x-ms-wma"
            )
        )
        assertEquals(
            "RM",
            unsupportedFormatLabel("https://x/lecture.rm?token=abc")
        )
        assertEquals(
            "AIFF", unsupportedFormatLabel("song.AIFF")
        )
        assertNull(unsupportedFormatLabel("song.mp3", "audio/mpeg"))
        assertNull(unsupportedFormatLabel("clip.avi", "video/x-msvideo"))
        assertNull(unsupportedFormatLabel(null, null))
        assertTrue(
            unsupportedFormatWarning("song.wma")!!
                .contains("لا يعملها مشغّل التطبيق")
        )
        assertNull(unsupportedFormatWarning("song.mp3"))
    }

    @Test
    fun `direct download warns but stays available`() {
        val audio = directDownloadKindAvailability(
            "https://x/song.wma", MediaType.AUDIO, "audio/x-ms-wma"
        )
        assertTrue(audio.audio)
        assertFalse(audio.video)
        assertTrue(audio.note!!.contains("WMA"))

        val video = directDownloadKindAvailability(
            "https://x/clip.rm",
            MediaType.VIDEO,
            "video/vnd.rn-realvideo"
        )
        assertTrue(video.video)
        // لا ادعاء فصل صوت من حاوية بلا مستخرج.
        assertFalse(video.audio)
        assertTrue(video.note!!.contains("RealVideo"))

        val fine = directDownloadKindAvailability(
            "https://x/song.mp3", MediaType.AUDIO, "audio/mpeg"
        )
        assertFalse(fine.note!!.contains("تنبيه"))
    }

    @Test
    fun `uninspected download kind respects unsupported formats`() {
        val wma = uninspectedKindAvailability("https://x/song.wma")
        assertTrue(wma.audio)
        assertFalse(wma.video)
        assertFalse(wma.audioNeedsSplit)
        assertTrue(wma.note!!.contains("WMA"))

        val rm = uninspectedKindAvailability("https://x/clip.rm")
        assertTrue(rm.video)
        assertFalse(rm.audio)
        assertTrue(rm.note!!.contains("RM"))

        assertFalse(isAudioSplitSourceUrl("https://x/clip.wmv"))
        assertFalse(isAudioSplitSourceUrl("https://x/clip.m2ts"))
        assertTrue(isAudioSplitSourceUrl("https://x/clip.mp4"))
        assertEquals(
            "clip.m4a", audioSplitTargetName("clip.wmv")
        )
        assertEquals(
            "wma", resolvedMediaExtension("https://x/song.wma", true)
        )
    }

    @Test
    fun `playback error message names unsupported format not deletion`() {
        val message = playbackErrorMessage(
            skipped = false,
            errorCode =
                PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            itemTitle = "محاضرة",
            itemUri = "content://media/external/audio/media/7"
        )
        // بلا امتداد معروف: صيغة غير مدعومة بلا ادعاء حذف.
        assertTrue(message.contains("غير مدعومة"))
        assertFalse(message.contains("محذوفاً"))

        val named = playbackErrorMessage(
            skipped = false,
            errorCode =
                PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            itemTitle = "محاضرة.wma",
            itemUri = "file:///storage/emulated/0/Music/lecture.wma"
        )
        assertTrue(named.contains("WMA"))
        assertTrue(named.contains("حوّله"))
    }

    @Test
    fun `playback error message distinguishes codec missing and network`() {
        val codec = playbackErrorMessage(
            skipped = false,
            errorCode =
                PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            itemTitle = "فيلم",
            itemUri = "file:///x/movie.avi"
        )
        assertTrue(codec.contains("ترميز"))
        assertFalse(codec.contains("محذوفاً"))

        val missing = playbackErrorMessage(
            skipped = false,
            errorCode = PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
            itemTitle = "محاضرة",
            itemUri = "file:///x/gone.mp3"
        )
        assertTrue(missing.contains("غير موجود"))

        val network = playbackErrorMessage(
            skipped = false,
            errorCode =
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            itemTitle = "بث",
            itemUri = "https://x/stream.mp3"
        )
        assertTrue(network.contains("الاتصال"))

        val malformed = playbackErrorMessage(
            skipped = false,
            errorCode =
                PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            itemTitle = "مقطع",
            itemUri = "file:///x/part.mp4"
        )
        assertTrue(malformed.contains("تالف أو غير مكتمل"))
    }

    @Test
    fun `skipped playback error names the track and reason`() {
        val message = playbackErrorMessage(
            skipped = true,
            errorCode =
                PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            itemTitle = "محاضرة قديمة",
            itemUri = "file:///x/old.rm"
        )
        assertTrue(message.contains("محاضرة قديمة"))
        assertTrue(message.contains("RM"))
        assertTrue(message.contains("تخطيه"))
        // الصيغة القديمة بلا سبب تبقى كما هي.
        assertTrue(
            playbackErrorMessage(skipped = true).contains("تخطيه")
        )
        assertTrue(
            playbackErrorMessage(skipped = false)
                .contains("تعذر تشغيل")
        )
    }

    @Test
    fun `error skip preserves paused intent`() {
        assertTrue(shouldPlayAfterErrorSkip(wasPlayWhenReady = true))
        assertFalse(shouldPlayAfterErrorSkip(wasPlayWhenReady = false))
    }

    @Test
    fun `redownload options keep honest file extensions`() {
        val inspection = LinkInspectionResult(
            url = "https://archive.org/details/lecture",
            isSupportedPlatformPage = true,
            platformName = "Archive.org",
            suggestedFileName = "lecture.mp4",
            mimeType = null,
            contentLengthBytes = -1L,
            supportsRange = true,
            detectedMediaType = MediaType.VIDEO,
            resolvedOptions = listOf(
                ResolvedMediaOption(
                    FacebookVideoQuality.HD,
                    "https://archive.org/download/lecture/lecture.webm",
                    sizeBytes = 5_000_000L
                ),
                ResolvedMediaOption(
                    FacebookVideoQuality.AUDIO_ONLY,
                    "https://archive.org/download/lecture/lecture.flac",
                    sizeBytes = 2_000_000L
                )
            )
        )
        val options = redownloadFormatOptions(inspection)
        assertEquals(
            listOf("webm", "flac"),
            options.map { it.fileExtension }
        )
    }

    @Test
    fun `library search matches arabic-indic digits both ways`() {
        val eastern = MediaItemData(
            id = "1", title = "شرح الجزء ١٢",
            artistOrDesc = "شيخ", mediaUri = "file:///x/1",
            artworkUri = "", durationMs = 0L,
            mediaType = MediaType.AUDIO
        )
        val western = eastern.copy(
            id = "2", title = "شرح الجزء 12"
        )
        assertTrue(matchesLibrarySearch(eastern, "الجزء 12"))
        assertTrue(matchesLibrarySearch(western, "الجزء ١٢"))
        assertEquals("12", normalizeSearchText("١٢"))
        assertEquals("12", normalizeSearchText("۱۲"))
    }
}
