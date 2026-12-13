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

/**
 * مرجع منشور تيليغرام العام من رابطه (الجولة 16):
 * `<channel>/<id>` و`/s/<channel>/<id>` (صيغة العرض
 * العام — تحقق حي 2026-12-13: تضمينها يعيد صفحة القناة
 * كلها بأول فيديو فيها لا المنشور المطلوب، فالتحويل
 * لصيغة التضمين شرط). `/c/<internal>/<id>` قناة خاصة
 * بلا اسم عام — null مع علم الخصوصية في المستخرج.
 */
fun telegramPostRef(url: String): Pair<String, String>? {
    val segments = extractUrlPath(url).split('/').filter { it.isNotEmpty() }
    val pair = when {
        segments.size >= 3 && segments[0] == "s" ->
            segments[1] to segments[2]
        segments.size >= 2 -> segments[0] to segments[1]
        else -> return null
    }
    if (pair.first == "c" || pair.first == "s") return null
    if (!pair.second.all { it.isDigit() }) return null
    return pair
}

/** هل الرابط منشور قناة تيليغرام خاصة `/c/…`؟ */
fun isTelegramPrivatePostUrl(url: String): Boolean {
    val segments = extractUrlPath(url).split('/').filter { it.isNotEmpty() }
    return segments.size >= 3 && segments[0] == "c" &&
        segments[2].all { it.isDigit() }
}

/**
 * أبعاد فيديو تيليغرام من غلافه في embed — خالصة
 * للاختبار. الجولة 19 (حزمة B): الغلاف
 * `tgme_widget_message_video_wrap` يحمل
 * `style="width:<w>px;padding-top:<h/w*100>%"` — تحقق
 * حي 2026-12-13 (gzip فقط، بلا كوكيز): المشتق طابق
 * tkhd الفعلي تماماً في 1920x1920 و1920x1080 و1280x720،
 * فالدرجة من أبعاد مقاسة لا HD مدّعاة (تدقيق P2) ولا
 * UNKNOWN مع وجود القياس. بلا غلاف/نسبة سليمة = null
 * فيسقط الخيار لدرجة UNKNOWN بصدق.
 */
fun telegramWrapDimensions(style: String): Pair<Int, Int>? {
    val width = Regex("""width:\s*(\d+)px""").find(style)
        ?.groupValues?.getOrNull(1)?.toIntOrNull() ?: return null
    val padding = Regex("""padding-top:\s*([\d.]+)%""").find(style)
        ?.groupValues?.getOrNull(1)?.toDoubleOrNull() ?: return null
    if (width !in 16..16384 || padding !in 10.0..400.0) return null
    val height = kotlin.math.round(width * padding / 100.0).toInt()
    if (height !in 16..16384) return null
    return width to height
}

/** نتيجة تيليغرام من HTML embed — خالصة للاختبار. */
fun telegramEmbedOutcome(html: String): PlatformMediaOutcome {
    // فيديوهات المنشور نفسه (ألبوم = عدة) مميزة بتسمية
    // عند التعدد؛ فيديو معاينة رابط لا يحل محلها إن وُجدت.
    // كل فيديو بأبعاد غلافه السابق له مباشرة إن وُجد.
    val videoTag = Regex("""<video\b[^>]*>""")
    val srcAttr = Regex("""src=["']([^"']+)["']""")
    val wrapStyle = Regex(
        """tgme_widget_message_video_wrap"[^>]*style=["']([^"']*)["']"""
    )
    val wraps = wrapStyle.findAll(html).toList()
    val mainVideos = mutableListOf<Pair<String, Pair<Int, Int>?>>()
    val previewVideos = mutableListOf<Pair<String, Pair<Int, Int>?>>()
    var previousVideoEnd = 0
    for (tag in videoTag.findAll(html)) {
        val src = srcAttr.find(tag.value)?.groupValues?.getOrNull(1)
            ?.let { unescapeHtmlEntities(it) }
            ?.takeIf { it.isNotBlank() }
        if (src != null) {
            val dimensions = wraps.lastOrNull {
                it.range.last < tag.range.first &&
                    it.range.first >= previousVideoEnd &&
                    tag.range.first - it.range.last <= 500
            }?.groupValues?.getOrNull(1)?.let { telegramWrapDimensions(it) }
            if (tag.value.contains("link_preview_video")) {
                previewVideos += src to dimensions
            } else {
                mainVideos += src to dimensions
            }
        }
        previousVideoEnd = tag.range.last + 1
    }
    val videos = (mainVideos.ifEmpty { previewVideos })
        .distinctBy { it.first }
    val videoUrls = videos.map { it.first }
    if (videoUrls.isEmpty()) {
        return PlatformMediaOutcome.Failed(
            if (html.contains("Media is too big")) {
                // أكبر من التضمين العام — إعادة المحاولة
                // عبثية فلا «رفض مؤقتاً» (تدقيق P2).
                PlatformFailureKind.MEDIA_TOO_BIG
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
        // الجولة 14: لا HD مدّعاة. الجولة 19: الدرجة من
        // أبعاد الغلاف المقاسة متى وُجدت، وإلا UNKNOWN.
        options = videos.mapIndexed { index, (videoUrl, dimensions) ->
            ResolvedMediaOption(
                quality = qualityForMeasuredDimensions(
                    dimensions?.let {
                        MeasuredDimensions(it.first, it.second)
                    }
                ),
                url = videoUrl,
                label = if (videos.size > 1) "فيديو ${index + 1}" else null,
                width = dimensions?.first ?: 0,
                height = dimensions?.second ?: 0
            )
        },
        title = title,
        author = author,
        thumbnailUrl = thumbnail
    )
}

fun extractTelegramVideo(url: String): PlatformMediaOutcome {
    if (isTelegramPrivatePostUrl(url)) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
        )
    }
    val (channel, postId) = telegramPostRef(url)
        ?: return PlatformMediaOutcome.Failed(PlatformFailureKind.NOT_SINGLE_VIDEO)
    val embedUrl = "https://t.me/$channel/$postId?embed=1"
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

/**
 * معرّف فيديو v.redd.it من HTML embed — خالص للاختبار.
 *
 * الجولة 15 (تدقيق P2): أول `v.redd.it` في الصفحة قد
 * يكون لفيديو تعليق/منشور مرتبط لا للمنشور المطلوب.
 * التثبيت بالأولوية: (1) معرّف سياقه القريب يحمل معرّف
 * المنشور المطلوب (`comments/<postId>` أو `t3_<postId>`)؛
 * (2) مشغّل المنشور نفسه `<shreddit-player src=…>`؛
 * (3) معرّف وحيد في الصفحة كلها. معرّفات متعددة بلا أي
 * رابط بالمطلوب → null بفشل صادق بدل تخمين مقترح.
 * (تعذّر التحقق الحي من شكل embed الحالي: Reddit يردّ
 * 403 من بيئة الفحص — البنية مثبَّتة على الشكل المختبر
 * سابقاً وموثقة كحدّ.)
 */
fun extractRedditVideoId(html: String, postId: String? = null): String? {
    val occurrences = Regex("""v\.redd\.it/([A-Za-z0-9]+)/""")
        .findAll(html).toList()
    if (occurrences.isEmpty()) return null
    if (!postId.isNullOrBlank()) {
        val linked = occurrences.firstOrNull { match ->
            val start = maxOf(0, match.range.first - 3000)
            val context = html.substring(start, match.range.first)
            context.contains("comments/$postId") ||
                context.contains("t3_$postId")
        }
        if (linked != null) return linked.groupValues[1]
    }
    val player = Regex(
        """<shreddit-player[^>]+src="https://v\.redd\.it/([A-Za-z0-9]+)/"""
    ).find(html)?.groupValues?.getOrNull(1)
    if (player != null) return player
    val distinct = occurrences.map { it.groupValues[1] }.distinct()
    return distinct.singleOrNull()
}

/** معرّف منشور Reddit من رابطه (redd.it أو comments). */
fun redditPostIdFromUrl(url: String): String? {
    val host = extractUrlHost(url) ?: return null
    val segments = extractUrlPath(url).split('/').filter { it.isNotEmpty() }
    if (host == "redd.it" || host == "www.redd.it") {
        return segments.firstOrNull()
            ?.takeIf { it.all { c -> c.isLetterOrDigit() } }
    }
    val commentsIndex = segments.indexOf("comments")
    if (commentsIndex >= 0 && commentsIndex + 1 < segments.size) {
        return segments[commentsIndex + 1]
            .takeIf { it.all { c -> c.isLetterOrDigit() } }
    }
    return null
}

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
        // الجولة 18: حدّ كلمة إلزامي — `width=` بلا حدّ
        // تطابق داخل `bandwidth="800000"` فتقرأ البت‌ريت
        // عرضاً (800000) وترفع الدرجة كذباً.
        val width = Regex("""\bwidth="(\d+)"""").find(attrs)?.groupValues?.getOrNull(1)
            ?.toIntOrNull() ?: continue
        val height = Regex("""\bheight="(\d+)"""").find(attrs)?.groupValues?.getOrNull(1)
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
            // الجولة 18: أبعاد التمثيل المقاسة تُحمَل
            // للتسمية بدل رميها والاكتفاء بدرجة SD/Pxxx.
            byQuality[quality] = ResolvedMediaOption(
                quality, fileUrl, width = width, height = height
            )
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
    val videoId = extractRedditVideoId(html, redditPostIdFromUrl(url))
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
/**
 * مؤلف الـpin من كائنه لا أول `full_name` في الصفحة
 * (الجولة 15، تدقيق P2): كائن `pinner`/`native_creator`
 * الأقرب إلى فيديو الـpin، و`full_name` داخله. بلا كائن
 * مؤلف (شكل مختصر) أقرب `full_name` إلى الفيديو مسافةً
 * لا الأول في الصفحة — أسماء أصحاب pins مقترحة بعيدة
 * لا تسرق المؤلف. بلا أيهما null، لا اسم مخترعاً.
 */
fun pinterestAuthor(html: String, videoPos: Int): String? {
    // الجولة 17 (تحقق حي 2026-12-13): الشكل الحالي يحمل
    // `fullName` داخل `pinner` لا `full_name` — كان المؤلف
    // يضيع دائماً فلا مجلد شخص لبنترست. الصيغتان مقبولتان.
    val fullNamePattern =
        Regex(""""(?:full_name|fullName)"\s*:\s*"((?:[^"\\]|\\.)*)"""")
    fun nameIn(start: Int, end: Int): String? =
        fullNamePattern.find(html.substring(start, end))
            ?.groupValues?.getOrNull(1)
            ?.let { unescapeFacebookJsonString(it) }
            ?.takeIf { it.isNotBlank() }
    val authorObjects = Regex(""""(?:pinner|native_creator)"\s*:\s*\{""")
        .findAll(html).toList()
    if (authorObjects.isNotEmpty()) {
        val nearest = authorObjects.minByOrNull {
            kotlin.math.abs(it.range.first - videoPos)
        } ?: return null
        val end = minOf(html.length, nearest.range.first + 1500)
        nameIn(nearest.range.first, end)?.let { return it }
    }
    val nearestName = fullNamePattern.findAll(html)
        .minByOrNull { kotlin.math.abs(it.range.first - videoPos) }
        ?: return null
    return unescapeFacebookJsonString(nearestName.groupValues[1])
        .takeIf { it.isNotBlank() }
}

/**
 * معرّف pin من رابطه `/pin/<id>/`؛ null لغيره (روابط
 * pin.it القصيرة تُحلّ توجيهها قبل الاستخراج عادة).
 */
fun pinterestPinIdFromUrl(url: String): String? {
    val segments = extractUrlPath(url).split('/').filter { it.isNotEmpty() }
    if (segments.size >= 2 && segments[0] == "pin") {
        return segments[1].takeIf { it.all { c -> c.isDigit() } }
    }
    return null
}

fun pinterestPageOutcome(
    html: String,
    pinId: String? = null
): PlatformMediaOutcome {
    val mp4Pattern = Regex(
        """"url"\s*:\s*"(https://v1\.pinimg\.com/videos/[^"]+\.mp4)""""
    )
    // الجولة 16 (تدقيق P2): صفحة الـpin تحمل pins مقترحة
    // بفيديوهاتها — التثبيت بمعرّف الـpin المطلوب متى
    // وُجدت علامات ملكية؛ مملوك لغير المطلوب وحده يُرفَض
    // بصدق، وبلا علامات يبقى السلوك القديم حدّاً موثقاً.
    val allMp4Matches = mp4Pattern.findAll(html).toList()
    val markers = mutableListOf<Pair<Int, String>>()
    Regex("\"pin_id\"\\s*:\\s*\"?(\\d+)\"?").findAll(html)
        .forEach { markers += it.range.first to it.groupValues[1] }
    if (!pinId.isNullOrBlank()) {
        Regex("\"id\"\\s*:\\s*\"" + Regex.escape(pinId) + "\"")
            .findAll(html)
            .forEach { markers += it.range.first to pinId }
    }
    val mp4Matches = pinMatchesToOwner(
        allMp4Matches, markers, pinId, precedingWindow = 40_000
    )
    val urls = mp4Matches
        .map { unescapeFacebookJsonString(it.groupValues[1]) }
        .distinct().toList()
    val contentUrl = Regex(""""contentUrl"\s*:\s*"(https://[^"]+\.mp4)"""")
        .find(html)?.groupValues?.getOrNull(1)
        ?.let { unescapeFacebookJsonString(it) }
    val allUrls = if (allMp4Matches.isNotEmpty() && urls.isEmpty()) {
        // فيديوهات الصفحة كلها لـpins أخرى — لا مقترح صامتاً.
        emptyList()
    } else {
        (urls + listOfNotNull(contentUrl)).distinct()
    }
    if (allUrls.isEmpty()) {
        return PlatformMediaOutcome.Failed(PlatformFailureKind.NO_VIDEO_FOUND)
    }
    fun heightOf(videoUrl: String): Int =
        Regex("""/(\d+)p/""").find(videoUrl)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
    // الجولة 17 (تحقق حي): اسم درجة المسار (`/720p/`) ليس
    // أبعاد الملف — عيّنة حية ملفها 1080×1920 تحت اسم
    // v720P فكانت الجودة مدّعاة أقل من المقاس. كائن
    // VideoDetail يحمل width/height قبل url مباشرة:
    // المقاس أولاً، واسم المسار احتياطاً فقط.
    fun measuredMinDimension(videoUrl: String): Int {
        val pos = html.indexOf(videoUrl)
        if (pos < 0) return 0
        val window = html.substring(maxOf(0, pos - 400), pos)
        val dims = Regex(
            """"width"\s*:\s*(\d+)\s*,\s*"height"\s*:\s*(\d+)"""
        ).findAll(window).lastOrNull() ?: return 0
        val width = dims.groupValues[1].toIntOrNull() ?: return 0
        val height = dims.groupValues[2].toIntOrNull() ?: return 0
        return minOf(width, height)
    }
    fun qualityOf(videoUrl: String): FacebookVideoQuality {
        val measured = measuredMinDimension(videoUrl)
        if (measured > 0) return qualityForMeasuredHeight(measured)
        return when {
            heightOf(videoUrl) >= 1000 -> FacebookVideoQuality.P1080
            heightOf(videoUrl) >= 700 -> FacebookVideoQuality.P720
            heightOf(videoUrl) >= 460 -> FacebookVideoQuality.P480
            heightOf(videoUrl) >= 340 -> FacebookVideoQuality.P360
            // ارتفاع مجهول/منخفض لا يُسمّى HD (الجولة 14).
            else -> FacebookVideoQuality.UNKNOWN
        }
    }
    val byQuality = linkedMapOf<FacebookVideoQuality, ResolvedMediaOption>()
    for (videoUrl in allUrls.sortedByDescending {
        maxOf(measuredMinDimension(it), heightOf(it))
    }) {
        val quality = qualityOf(videoUrl)
        if (quality !in byQuality) {
            byQuality[quality] = ResolvedMediaOption(quality, videoUrl)
        }
    }
    val order = listOf(
        FacebookVideoQuality.SD, FacebookVideoQuality.P360,
        FacebookVideoQuality.P480, FacebookVideoQuality.P720,
        FacebookVideoQuality.P1080, FacebookVideoQuality.UNKNOWN
    )
    // الجولة 17 (تحقق حي): og:title بصيغة «العنوان [Video]
    // | كلمات مفتاحية، …» — الذيل حشو بحث لا عنوان،
    // فيُجرَّد بصيغته المثبتة فقط ويبقى العنوان نفسه.
    val title = extractOgMeta(html, "title")?.let { ogTitle ->
        val marker = ogTitle.indexOf(" [Video]")
        if (marker > 0) ogTitle.substring(0, marker).trim()
            .takeIf { it.isNotBlank() } ?: ogTitle
        else ogTitle
    }
    val videoPos = mp4Matches.firstOrNull()?.range?.first
        ?: Regex(""""contentUrl"\s*:""").find(html)?.range?.first
        ?: 0
    val author = pinterestAuthor(html, videoPos)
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
            pinterestPageOutcome(fetch.text, pinterestPinIdFromUrl(url))
        }
    }
}
