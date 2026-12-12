package com.example.media

/**
 * مستخرجات تيليغرام العام وريديت وبنترست (أمر علي
 * 2026-12-12: دعم جميع المنصات). مثبت حياً بلا كوكيز
 * وبلا تسجيل دخول وبلا Accept-Encoding يدوي:
 * - Telegram: صفحة embed فيها `<video src>` مباشر؛
 *   الفيديو الكبير «Media is too big» فشل صادق.
 * - Reddit: صفحة embed تعطي معرّف v.redd.it، وبيان
 *   DASH يعطي ملفات CMAF/DASH بصوت منفصل يُدمَج.
 * - Pinterest: JSON الصفحة `video_list` أو ld+json.
 */

private fun stripHtmlTags(html: String): String =
    unescapeHtmlEntities(html.replace(Regex("<[^>]+>"), " "))
        .replace(Regex("\\s+"), " ").trim()

/** نتيجة تيليغرام من HTML embed — خالصة للاختبار. */
fun telegramEmbedOutcome(html: String): PlatformMediaOutcome {
    val videoUrl = Regex("""<video[^>]+src=["']([^"']+)["']""")
        .find(html)?.groupValues?.getOrNull(1)
        ?.let { unescapeHtmlEntities(it) }
    if (videoUrl.isNullOrBlank()) {
        return PlatformMediaOutcome.Failed(
            if (html.contains("Media is too big")) {
                PlatformFailureKind.PLATFORM_BLOCKED
            } else {
                PlatformFailureKind.NO_VIDEO_FOUND
            }
        )
    }
    val author = Regex(
        """tgme_widget_message_owner_name[^>]*>(.*?)</a>""",
        RegexOption.DOT_MATCHES_ALL
    ).find(html)?.groupValues?.getOrNull(1)?.let { stripHtmlTags(it) }
        ?.takeIf { it.isNotBlank() }
    val title = Regex(
        """tgme_widget_message_text[^>]*>(.*?)</div>""",
        RegexOption.DOT_MATCHES_ALL
    ).find(html)?.groupValues?.getOrNull(1)?.let { stripHtmlTags(it) }
        ?.takeIf { it.isNotBlank() }
    val thumbnail = Regex(
        """tgme_widget_message_video_thumb[^>]*background-image:url\('([^']+)'\)"""
    ).find(html)?.groupValues?.getOrNull(1)
    return PlatformMediaOutcome.Resolved(
        // الجولة 14: أبعاد ملف embed غير معروفة — لا HD مدّعاة.
        options = listOf(ResolvedMediaOption(FacebookVideoQuality.UNKNOWN, videoUrl)),
        title = title,
        author = author,
        thumbnailUrl = thumbnail
    )
}

fun extractTelegramVideo(url: String): PlatformMediaOutcome {
    val segments = extractUrlPath(url).split('/').filter { it.isNotEmpty() }
    if (segments.size < 2 || !segments[1].all { it.isDigit() }) {
        return PlatformMediaOutcome.Failed(PlatformFailureKind.NOT_SINGLE_VIDEO)
    }
    val embedUrl = "https://t.me/${segments[0]}/${segments[1]}?embed=1"
    val fetch = fetchPlatformPage(embedUrl)
    return when (fetch) {
        is PlatformFetch.NetworkError ->
            PlatformMediaOutcome.Failed(PlatformFailureKind.NETWORK_FAILURE)
        is PlatformFetch.Body -> if (fetch.code !in 200..299) {
            PlatformMediaOutcome.Failed(PlatformFailureKind.PLATFORM_BLOCKED)
        } else {
            telegramEmbedOutcome(fetch.text)
        }
    }
}

/** معرّف فيديو v.redd.it من HTML embed — خالص للاختبار. */
fun extractRedditVideoId(html: String): String? =
    Regex("""v\.redd\.it/([A-Za-z0-9]+)/""").find(html)?.groupValues?.getOrNull(1)

/**
 * خيارات ريديت من بيان DASH: ملفات CMAF/DASH بدرجات،
 * وأفضل صوت مصاحباً للدمج. أسماء BaseURL نسبية ضد
 * مجلد الفيديو. خالصة للاختبار.
 */
fun redditDashOptions(videoId: String, mpdText: String): List<ResolvedMediaOption> {
    val base = "https://v.redd.it/$videoId/"
    var audioUrl: String? = null
    var audioBandwidth = -1L
    val byQuality = linkedMapOf<FacebookVideoQuality, ResolvedMediaOption>()
    val representation = Regex(
        """<Representation\b([^>]*)>(.*?)</Representation>""",
        RegexOption.DOT_MATCHES_ALL
    )
    for (match in representation.findAll(mpdText)) {
        val attrs = match.groupValues[1]
        val baseUrl = Regex("""<BaseURL>([^<]+)</BaseURL>""")
            .find(match.groupValues[2])?.groupValues?.getOrNull(1)?.trim()
            ?: continue
        val fileUrl = if (baseUrl.startsWith("http")) baseUrl else base + baseUrl
        val mime = Regex("""mimeType="([^"]+)"""").find(attrs)?.groupValues?.getOrNull(1)
            .orEmpty()
        val bandwidth = Regex("""bandwidth="(\d+)"""").find(attrs)
            ?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
        if (mime.startsWith("audio/")) {
            if (bandwidth > audioBandwidth) {
                audioBandwidth = bandwidth
                audioUrl = fileUrl
            }
            continue
        }
        val width = Regex("""width="(\d+)"""").find(attrs)?.groupValues?.getOrNull(1)
            ?.toIntOrNull() ?: continue
        val height = Regex("""height="(\d+)"""").find(attrs)?.groupValues?.getOrNull(1)
            ?.toIntOrNull() ?: continue
        val shortSide = minOf(width, height)
        val quality = when {
            shortSide >= 1000 -> FacebookVideoQuality.P1080
            shortSide >= 700 -> FacebookVideoQuality.P720
            shortSide >= 460 -> FacebookVideoQuality.P480
            shortSide >= 340 -> FacebookVideoQuality.P360
            else -> FacebookVideoQuality.SD
        }
        if (quality !in byQuality) {
            byQuality[quality] = ResolvedMediaOption(quality, fileUrl)
        }
    }
    val order = listOf(
        FacebookVideoQuality.SD, FacebookVideoQuality.P360,
        FacebookVideoQuality.P480, FacebookVideoQuality.P720,
        FacebookVideoQuality.P1080
    )
    return order.mapNotNull { byQuality[it] }.map { option ->
        if (audioUrl != null) {
            option.copy(audioUrl = audioUrl, needsAudioMux = true)
        } else option
    }
}

/**
 * الجولة 13 (تدقيق P1) — رابط تضمين منشور Reddit من أي
 * شكل رابط منشور: `redd.it/<postId>` المختصر (معرّفه
 * معرّف منشور لا فيديو — كان يُبنى منه DASH ميت)، أو
 * `reddit.com/r/<sub>/comments/<postId>/…`. null لغير
 * المنشورات (و`v.redd.it` ملف فيديو لا منشور).
 */
fun redditEmbedUrlForPost(url: String): String? {
    val host = extractUrlHost(url) ?: return null
    val segments = extractUrlPath(url).split('/').filter { it.isNotEmpty() }
    if (host == "redd.it" || host == "www.redd.it") {
        val postId = segments.firstOrNull()
            ?.takeIf { it.all { c -> c.isLetterOrDigit() } }
            ?: return null
        return "https://embed.reddit.com/comments/$postId/"
    }
    if (!isHostOrSubdomain(host, "reddit.com")) return null
    val commentsIndex = segments.indexOf("comments")
    if (commentsIndex < 0 || commentsIndex + 1 >= segments.size) {
        return null
    }
    val subreddit = segments.getOrNull(commentsIndex - 1)
    val postId = segments[commentsIndex + 1]
    return if (subreddit != null && commentsIndex >= 2) {
        "https://embed.reddit.com/r/$subreddit/comments/$postId/"
    } else {
        "https://embed.reddit.com/comments/$postId/"
    }
}

fun extractRedditVideo(url: String): PlatformMediaOutcome {
    val host = extractUrlHost(url)
    val segments = extractUrlPath(url).split('/').filter { it.isNotEmpty() }
    // `v.redd.it/<videoId>/…` ملف الفيديو نفسه — DASH مباشرة.
    if (host == "v.redd.it" && segments.isNotEmpty()) {
        val videoId = segments[0]
        val mpd = fetchPlatformPage("https://v.redd.it/$videoId/DASHPlaylist.mpd")
        return when (mpd) {
            is PlatformFetch.NetworkError ->
                PlatformMediaOutcome.Failed(PlatformFailureKind.NETWORK_FAILURE)
            is PlatformFetch.Body -> {
                val options = if (mpd.code in 200..299) {
                    redditDashOptions(videoId, mpd.text)
                } else emptyList()
                if (options.isEmpty()) {
                    PlatformMediaOutcome.Failed(PlatformFailureKind.NO_VIDEO_FOUND)
                } else {
                    PlatformMediaOutcome.Resolved(options, null)
                }
            }
        }
    }
    val embedUrl = redditEmbedUrlForPost(url)
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NOT_SINGLE_VIDEO
        )
    val embed = fetchPlatformPage(embedUrl)
    val html = when (embed) {
        is PlatformFetch.NetworkError ->
            return PlatformMediaOutcome.Failed(PlatformFailureKind.NETWORK_FAILURE)
        is PlatformFetch.Body -> {
            if (embed.code !in 200..299) {
                return PlatformMediaOutcome.Failed(PlatformFailureKind.PLATFORM_BLOCKED)
            }
            embed.text
        }
    }
    val videoId = extractRedditVideoId(html)
        ?: return PlatformMediaOutcome.Failed(PlatformFailureKind.NO_VIDEO_FOUND)
    val title = extractOgMeta(html, "title")
        ?: Regex("""<title>([^<]+)</title>""").find(html)?.groupValues?.getOrNull(1)
            ?.let { unescapeHtmlEntities(it) }
    val author = Regex("""Posted by\s+([A-Za-z0-9_-]+)""")
        .find(html)?.groupValues?.getOrNull(1)
    val thumbnail = Regex("""alt="media poster"[^>]+src="([^"]+)"""")
        .find(html)?.groupValues?.getOrNull(1)?.let { unescapeHtmlEntities(it) }
        ?: extractOgMeta(html, "image")
    val mpd = fetchPlatformPage("https://v.redd.it/$videoId/DASHPlaylist.mpd")
    return when (mpd) {
        is PlatformFetch.NetworkError ->
            PlatformMediaOutcome.Failed(PlatformFailureKind.NETWORK_FAILURE)
        is PlatformFetch.Body -> {
            val options = if (mpd.code in 200..299) {
                redditDashOptions(videoId, mpd.text)
            } else emptyList()
            if (options.isEmpty()) {
                PlatformMediaOutcome.Failed(PlatformFailureKind.PLATFORM_BLOCKED)
            } else {
                PlatformMediaOutcome.Resolved(options, title, author, thumbnail)
            }
        }
    }
}

/**
 * خيارات بنترست من HTML الصفحة: أي رابط mp4 تحت
 * مفاتيح video_list/videoList (الشكلان المثبتان حياً)
 * أو ld+json contentUrl. خالصة للاختبار.
 */
fun pinterestPageOutcome(html: String): PlatformMediaOutcome {
    val mp4Pattern = Regex(
        """"url"\s*:\s*"(https://v1\.pinimg\.com/videos/[^"]+\.mp4)""""
    )
    val urls = mp4Pattern.findAll(html)
        .map { unescapeFacebookJsonString(it.groupValues[1]) }
        .distinct().toList()
    val contentUrl = Regex(""""contentUrl"\s*:\s*"(https://[^"]+\.mp4)"""")
        .find(html)?.groupValues?.getOrNull(1)
        ?.let { unescapeFacebookJsonString(it) }
    val allUrls = (urls + listOfNotNull(contentUrl)).distinct()
    if (allUrls.isEmpty()) {
        return PlatformMediaOutcome.Failed(PlatformFailureKind.NO_VIDEO_FOUND)
    }
    fun heightOf(videoUrl: String): Int =
        Regex("""/(\d+)p/""").find(videoUrl)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
    val byQuality = linkedMapOf<FacebookVideoQuality, ResolvedMediaOption>()
    for (videoUrl in allUrls.sortedByDescending { heightOf(it) }) {
        val quality = when {
            heightOf(videoUrl) >= 1000 -> FacebookVideoQuality.P1080
            heightOf(videoUrl) >= 700 -> FacebookVideoQuality.P720
            heightOf(videoUrl) >= 460 -> FacebookVideoQuality.P480
            heightOf(videoUrl) >= 340 -> FacebookVideoQuality.P360
            // ارتفاع مجهول/منخفض لا يُسمّى HD (الجولة 14).
            else -> FacebookVideoQuality.UNKNOWN
        }
        if (quality !in byQuality) {
            byQuality[quality] = ResolvedMediaOption(quality, videoUrl)
        }
    }
    val order = listOf(
        FacebookVideoQuality.SD, FacebookVideoQuality.P360,
        FacebookVideoQuality.P480, FacebookVideoQuality.P720,
        FacebookVideoQuality.P1080, FacebookVideoQuality.UNKNOWN
    )
    val title = extractOgMeta(html, "title")
    val author = Regex(""""full_name"\s*:\s*"((?:[^"\\]|\\.)*)"""")
        .find(html)?.groupValues?.getOrNull(1)
        ?.let { unescapeFacebookJsonString(it) }?.takeIf { it.isNotBlank() }
    return PlatformMediaOutcome.Resolved(
        options = order.mapNotNull { byQuality[it] },
        title = title,
        author = author,
        thumbnailUrl = extractOgMeta(html, "image")
    )
}

fun extractPinterestVideo(url: String): PlatformMediaOutcome {
    val fetch = fetchPlatformPage(url)
    return when (fetch) {
        is PlatformFetch.NetworkError ->
            PlatformMediaOutcome.Failed(PlatformFailureKind.NETWORK_FAILURE)
        is PlatformFetch.Body -> if (fetch.code !in 200..299) {
            PlatformMediaOutcome.Failed(PlatformFailureKind.PLATFORM_BLOCKED)
        } else {
            pinterestPageOutcome(fetch.text)
        }
    }
}
