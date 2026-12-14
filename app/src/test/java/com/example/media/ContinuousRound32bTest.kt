package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 32 (حزمة B): Spreaker (المنصة 40) مثبتة
 * حياً 2026-12-14 — واجهة عامة بلا مصادقة تعيد
 * الحلقة مثبَّتة على `episode_id` وتيارها على
 * `v2/episodes/<id>/` (Range 206 على حلقة إنجليزية
 * ومحاضرة عربية)؛ الوهمي 404 «does not exist».
 * الأشكال أدناه من بنى الردود الحية. إعادة تحقق
 * BitChute وTenor وAparat حياً في الجولة نفسها:
 * سليمة كلها بلا كسر (موثقة في SpreakerExtractor).
 */
class ContinuousRound32bTest {

    private val episodeUrl =
        "https://www.spreaker.com/episode/" +
            "alt-lyq-ly-alarshad--75635519"
    private val englishUrl =
        "https://en-us.spreaker.com/episode/" +
            "episode-772-midrats--75985084"

    private fun response(
        episodeId: String = "75635519",
        type: String = "RECORDED",
        downloadEnabled: Boolean = true,
        downloadUrl: String =
            "https://api.spreaker.com/v2/episodes/" +
                "75635519/download.mp3",
        playbackUrl: String =
            "https://api.spreaker.com/v2/episodes/" +
                "75635519/play.mp3",
        hasVideo: Boolean = false
    ): String = """
        {"response":{"episode":{
          "episode_id":$episodeId,"type":"$type",
          "title":"التعليق على الإرشاد إلى صحيح الاعتقاد",
          "duration":7813540,"explicit":false,
          "download_enabled":$downloadEnabled,
          "has_video":$hasVideo,
          "image_url":"https://d3wo5wojvuv7l.cloudfront.net/t_square_limited_160/images.spreaker.com/original/x.jpg",
          "image_original_url":"https://d3wo5wojvuv7l.cloudfront.net/images.spreaker.com/original/x.jpg",
          "site_url":"$episodeUrl",
          "download_url":"$downloadUrl",
          "playback_url":"$playbackUrl",
          "author":{"fullname":"Fahad Al-Fuhaid"},
          "show":{"show_id":6038471,
            "title":"بودكاست الشيخ فهد بن سليمان الفهيد"}
        }}}
    """.trimIndent()

    @Test
    fun `spreaker detection registry and canonical`() {
        assertEquals("Spreaker", detectExternalPlatform(episodeUrl))
        assertEquals("Spreaker", detectExternalPlatform(englishUrl))
        assertEquals(
            ExtractorSite.SPREAKER,
            extractorSiteForPlatform("Spreaker")
        )
        assertTrue(hasRegisteredExtractor("Spreaker"))
        assertEquals(40, ExtractorSite.values().size)
        assertTrue(isCanonicalVideoUrl("Spreaker", episodeUrl))
        assertTrue(isCanonicalVideoUrl("Spreaker", englishUrl))
        assertTrue(shouldSkipRedirectResolve("Spreaker", episodeUrl))
        assertEquals(
            "75635519", extractSpreakerEpisodeId(episodeUrl)
        )
        // صفحة برنامج ليست حلقة واحدة.
        val showUrl = "https://www.spreaker.com/podcast/" +
            "access-to-inspiration--4156820"
        assertEquals("Spreaker", detectExternalPlatform(showUrl))
        assertFalse(isCanonicalVideoUrl("Spreaker", showUrl))
        assertNull(extractSpreakerEpisodeId(showUrl))
        // الواجهة والوسائط ملفات مستخرَجة لا صفحات.
        assertNull(
            detectExternalPlatform(
                "https://api.spreaker.com/v2/episodes/" +
                    "75635519/download.mp3"
            )
        )
        // مضيف مهاجم بصيغة الحلقة نفسها لا يُصنَّف.
        assertNull(
            extractSpreakerEpisodeId(
                "https://www.spreaker.com.evil.com/episode/" +
                    "x--75635519"
            )
        )
        assertNull(
            detectExternalPlatform(
                "https://spreaker.com.evil.com/episode/x--75635519"
            )
        )
        // بلا slug لم يُثبت حياً فليس قانونياً.
        assertFalse(
            isCanonicalVideoUrl(
                "Spreaker",
                "https://www.spreaker.com/episode/75635519"
            )
        )
    }

    @Test
    fun `spreaker response resolves pinned audio`() {
        val outcome = parseSpreakerResponse(
            response(), "75635519"
        ) as PlatformMediaOutcome.Resolved
        assertEquals(1, outcome.options.size)
        assertEquals(
            FacebookVideoQuality.AUDIO_ONLY,
            outcome.options[0].quality
        )
        assertEquals(
            "https://api.spreaker.com/v2/episodes/" +
                "75635519/download.mp3",
            outcome.options[0].url
        )
        assertEquals(
            "التعليق على الإرشاد إلى صحيح الاعتقاد",
            outcome.title
        )
        // البرنامج لمجلد الشخص لا اسم المؤلف الإنجليزي.
        assertEquals(
            "بودكاست الشيخ فهد بن سليمان الفهيد",
            outcome.author
        )
        assertEquals(
            "https://d3wo5wojvuv7l.cloudfront.net/" +
                "images.spreaker.com/original/x.jpg",
            outcome.thumbnailUrl
        )
    }

    @Test
    fun `spreaker download disabled falls back to playback`() {
        val outcome = parseSpreakerResponse(
            response(downloadEnabled = false), "75635519"
        ) as PlatformMediaOutcome.Resolved
        assertEquals(
            "https://api.spreaker.com/v2/episodes/" +
                "75635519/play.mp3",
            outcome.options[0].url
        )
    }

    @Test
    fun `spreaker video episode is unknown quality video`() {
        val outcome = parseSpreakerResponse(
            response(
                downloadUrl = "https://api.spreaker.com/" +
                    "v2/episodes/75635519/download.mp4",
                playbackUrl = "https://api.spreaker.com/" +
                    "v2/episodes/75635519/play.mp4",
                hasVideo = true
            ),
            "75635519"
        ) as PlatformMediaOutcome.Resolved
        assertEquals(
            FacebookVideoQuality.UNKNOWN,
            outcome.options[0].quality
        )
    }

    @Test
    fun `spreaker walls are honest`() {
        fun kind(json: String): PlatformFailureKind =
            (parseSpreakerResponse(json, "75635519")
                as PlatformMediaOutcome.Failed).kind
        // الشكل الحي للوهمي.
        assertEquals(
            PlatformFailureKind.NO_VIDEO_FOUND,
            kind(
                """{"response":{"error":{"messages":""" +
                    """["The episode does not exist"],""" +
                    """"code":404}}}"""
            )
        )
        // حلقة أخرى في الرد لا تُسرق.
        assertEquals(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED,
            kind(response(episodeId = "75985084"))
        )
        // تيار غير مثبَّت على الحلقة لا يُقدَّم.
        assertEquals(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED,
            kind(
                response(
                    downloadUrl = "https://evil.example/x.mp3",
                    playbackUrl = "https://evil.example/x.mp3"
                )
            )
        )
        assertEquals(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED,
            kind(
                response(
                    downloadUrl = "https://api.spreaker.com/" +
                        "v2/episodes/99999999/download.mp3",
                    playbackUrl = "https://api.spreaker.com/" +
                        "v2/episodes/99999999/play.mp3"
                )
            )
        )
        // بث جارٍ بلا تيار مسجل.
        assertEquals(
            PlatformFailureKind.LIVE_STREAM,
            kind(
                response(
                    type = "LIVE",
                    downloadUrl = "",
                    playbackUrl = ""
                )
            )
        )
        // مسجلة بلا تيار: جدار دخول/خاص بصدق.
        assertEquals(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE,
            kind(response(downloadUrl = "", playbackUrl = ""))
        )
        // قمامة ليست JSON.
        assertEquals(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED,
            kind("<html>blocked</html>")
        )
    }
}
