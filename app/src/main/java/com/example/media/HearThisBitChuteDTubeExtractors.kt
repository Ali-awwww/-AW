package com.example.media

import org.json.JSONObject

/**
 * الجولة 26 (حزمة B) — توسعة المنصات: HearThis.at
 * (29) وBitChute (30) وDTube (31). تصاميم مثبتة حياً
 * بمحاكاة هاتف (gzip فقط، بلا كوكيز، بلا
 * Accept-Encoding يدوي) على روابط عامة حقيقية:
 *
 * - HearThis.at: واجهة قراءة عامة بلا مصادقة
 *   `GET https://api-v2.hearthis.at/<user>/<track>/`
 *   تعيد المقطع مثبَّتاً على `permalink` و
 *   `user.permalink`، بعنوانه واسم قناته
 *   (`user.username`) وغلافه (`artwork_url`) وتيار
 *   تشغيله العام `stream_url` (mp3 كامل، Range 206
 *   مثبت؛ `preview_url` مقتطف قصير فلا يُقدَّم أبداً
 *   كأنه المقطع، و`download_url` يحمل سراً فلا
 *   يُستخدم). الخاص `private=1` والمعجبين فقط
 *   `fan_exclusive_play` جدار دخول، والبث الجاري
 *   `is_live` بث مباشر، وغير الموجود 404.
 * - BitChute: صفحة المشاهدة قشرة JS، لكن صفحة
 *   التضمين العامة `/embed/<id>/` تحمل `media_url`
 *   (mp4 مباشر على seed*.bitchute.com مثبَّتاً على
 *   `<id>.mp4` في اسمه، Range 206 مثبت) و
 *   `thumbnail_url` وعنوان `data-matomo-title`؛
 *   وoEmbed العام يعطي اسم القناة `author_name`
 *   لمجلد الشخص (أفضل جهد: فشله لا يقتل استخراجاً
 *   أثبته التضمين). غير الموجود 404 من التضمين
 *   نفسه. لا أبعاد مقاسة في التضمين فالجودة UNKNOWN
 *   بصدق (أبعاد الغلاف ليست أبعاد الفيديو).
 * - DTube: صفحة `/watch/<id>` مرسومة خادمياً تحمل
 *   `og:url` مثبِّتاً على المعرّف، وعنواناً وغلافاً
 *   وأبعاداً، وقناة في JSON-LD، و`video_url` قائمة
 *   HLS رئيسية على nas*.d.tube بدرجات مقاسة
 *   `RESOLUTION` (مقاطعها مثبتة). `is_nsfw` تقييد
 *   عمر، و`hold_reason` غير فارغ محجوب/محذوف،
 *   وغير الموجود 500 من المنصة فيُصنَّف غياباً لا
 *   حظراً (مثبت حياً: المعرّف الوهمي يرد 500).
 *
 * مستبعدتان حياً بتوثيق لا بغياب محاولة:
 * - Audiomack: واجهتها `api.audiomack.com/v1/...`
 *   ترد 401 «Invalid consumer key» بلا مفتاح OAuth
 *   ليس لنا، وصفحة المقطع العامة لا تحمل رابط
 *   تيار — لا مسار عام صادق.
 * - Newgrounds: صفحة `/portal/view/<id>` ردّت 200
 *   أحياناً (فيها mp4 على ungrounded.net بلا علاقة
 *   ظاهرة بمعرّف الصفحة فيثبت التثبيت) ثم 403 جدار
 *   بوت متكرراً من شبكة الخروج — لا إثبات موثوق
 *   ولا تثبيت على المعرّف، فلا تنفيذ بالتخمين.
 * (Mixcloud/Bilibili/Twitch/Odysee مستبعدة من جولات
 * سابقة ولم تُعد.)
 */

// ---------------------------------------------------------------------
// HearThis.at (29)
// ---------------------------------------------------------------------

private val HEARTHIS_SLUG = Regex("[A-Za-z0-9][A-Za-z0-9._~-]{0,127}")

private val HEARTHIS_RESERVED_USERS = setOf(
    "api", "search", "login", "signup", "genres",
    "charts", "feed", "sets", "groups", "events"
)

private val HEARTHIS_RESERVED_TRACKS = setOf(
    "podcast", "set", "sets", "likes", "followers",
    "following", "playlists"
)

/** مرجع مقطع HearThis واحد: مستخدم ومقطع. */
data class HearThisRef(val user: String, val track: String)

/**
 * مرجع مقطع من `/<user>/<track>/` على مضيف HearThis
 * نفسه حصراً؛ صفحة مستخدم وحدها ومجموعة
 * `/<user>/set/<name>` ليستا مقطعاً واحداً.
 */
fun extractHearThisRef(url: String): HearThisRef? {
    val host = extractUrlHost(url) ?: return null
    if (host != "hearthis.at" && host != "www.hearthis.at") {
        return null
    }
    val segments = extractUrlPath(url).split('/')
        .filter { it.isNotEmpty() }
    if (segments.size != 2) return null
    val (user, track) = segments
    if (!HEARTHIS_SLUG.matches(user) ||
        !HEARTHIS_SLUG.matches(track)
    ) {
        return null
    }
    if (user.lowercase() in HEARTHIS_RESERVED_USERS ||
        track.lowercase() in HEARTHIS_RESERVED_TRACKS
    ) {
        return null
    }
    return HearThisRef(user, track)
}

/** هل الرابط مقطع HearThis واحد قانوني الشكل؟ */
fun isHearThisTrackUrl(url: String): Boolean =
    extractHearThisRef(url) != null

/** قيمة منطقية بصيغ HearThis: "1"/1/true. */
private fun hearThisTruthy(value: Any?): Boolean = when (value) {
    is Boolean -> value
    is Number -> value.toInt() != 0
    is String -> value == "1" || value.equals("true", true)
    else -> false
}

/**
 * تحليل ردّ واجهة HearThis — درز نقي للاختبار.
 * الجدران تُصنَّف قبل أي حلّ، ثم التثبيت على
 * `permalink` و`user.permalink` المطلوبين، ثم تيار
 * التشغيل العام مثبَّتاً على مسار المقطع نفسه —
 * `preview_url` المقتطف لا يُقدَّم أبداً.
 */
fun parseHearThisResponse(
    jsonText: String,
    ref: HearThisRef
): PlatformMediaOutcome {
    val root = try {
        JSONObject(jsonText)
    } catch (_: Exception) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    }
    if (hearThisTruthy(root.opt("private")) ||
        hearThisTruthy(root.opt("fan_exclusive_play"))
    ) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
        )
    }
    if (hearThisTruthy(root.opt("is_live"))) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.LIVE_STREAM
        )
    }
    val user = root.optJSONObject("user")
    if (!root.optString("permalink")
            .equals(ref.track, ignoreCase = true) ||
        user == null ||
        !user.optString("permalink")
            .equals(ref.user, ignoreCase = true)
    ) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    }
    val streamUrl = root.optString("stream_url")
        .takeIf { it.startsWith("https://") }
    val streamHost = streamUrl?.let { extractUrlHost(it) }
    val streamPath = streamUrl?.let { extractUrlPath(it) }
        ?.lowercase()
    val pinnedPath =
        "/${ref.user.lowercase()}/${ref.track.lowercase()}/listen"
    if (streamUrl == null ||
        (streamHost != "hearthis.app" &&
            streamHost != "hearthis.at" &&
            streamHost != "www.hearthis.at") ||
        streamPath == null ||
        !streamPath.startsWith(pinnedPath)
    ) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NO_VIDEO_FOUND
        )
    }
    val thumbnail = listOf("artwork_url", "thumb_hires", "thumb")
        .firstNotNullOfOrNull { key ->
            root.optString(key)
                .takeIf { it.startsWith("https://") }
        }
    return PlatformMediaOutcome.Resolved(
        options = listOf(
            ResolvedMediaOption(
                quality = FacebookVideoQuality.AUDIO_ONLY,
                url = streamUrl,
                expiresAtMs =
                    extractMediaUrlExpiryMs(streamUrl) ?: 0L
            )
        ),
        title = root.optString("title")
            .takeIf { it.isNotBlank() },
        author = user.optString("username")
            .takeIf { it.isNotBlank() }
            ?.let { cleanChannelName(it) },
        thumbnailUrl = thumbnail
    )
}

/** استخراج مقطع HearThis العام من واجهته العامة. */
fun extractHearThisAudio(url: String): PlatformMediaOutcome {
    val ref = extractHearThisRef(url)
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NOT_SINGLE_VIDEO
        )
    return when (
        val fetch = fetchPlatformPage(
            "https://api-v2.hearthis.at/${ref.user}/${ref.track}/"
        )
    ) {
        is PlatformFetch.NetworkError ->
            PlatformMediaOutcome.Failed(
                PlatformFailureKind.NETWORK_FAILURE
            )
        is PlatformFetch.Body -> when {
            fetch.code == 404 -> PlatformMediaOutcome.Failed(
                PlatformFailureKind.NO_VIDEO_FOUND
            )
            fetch.code == 401 || fetch.code == 403 ->
                PlatformMediaOutcome.Failed(
                    PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
                )
            fetch.code !in 200..299 ->
                PlatformMediaOutcome.Failed(
                    PlatformFailureKind.PLATFORM_BLOCKED
                )
            else -> when (
                val outcome = parseHearThisResponse(fetch.text, ref)
            ) {
                is PlatformMediaOutcome.Failed -> outcome
                is PlatformMediaOutcome.Resolved -> outcome.copy(
                    // حجم فعلي بفحص Range (يتبع إعادة توجيه
                    // listen إلى mp3)؛ فشله مجهول بصدق.
                    options = outcome.options.map { option ->
                        option.copy(
                            sizeBytes =
                                probeRemoteFileSize(option.url)
                        )
                    }
                )
            }
        }
    }
}

// ---------------------------------------------------------------------
// BitChute (30)
// ---------------------------------------------------------------------

private val BITCHUTE_ID = Regex("[A-Za-z0-9_-]{6,32}")

/**
 * معرّف فيديو BitChute من `/video/<id>/` أو
 * `/embed/<id>/` على مضيفه نفسه حصراً؛ صفحة قناة
 * `/channel/<ref>/` ليست فيديو واحداً.
 */
fun extractBitChuteVideoId(url: String): String? {
    val host = extractUrlHost(url) ?: return null
    if (host != "bitchute.com" && host != "www.bitchute.com") {
        return null
    }
    val segments = extractUrlPath(url).split('/')
        .filter { it.isNotEmpty() }
    if (segments.size != 2 ||
        segments[0] !in setOf("video", "embed")
    ) {
        return null
    }
    return segments[1].takeIf { BITCHUTE_ID.matches(it) }
}

/** هل الرابط فيديو BitChute واحد قانوني الشكل؟ */
fun isBitChuteVideoUrl(url: String): Boolean =
    extractBitChuteVideoId(url) != null

private val BITCHUTE_MEDIA_URL =
    Regex("""var media_url = '(https://[^']+)'""")
private val BITCHUTE_THUMBNAIL_URL =
    Regex("""var thumbnail_url = '(https://[^']+)'""")
private val BITCHUTE_TITLE =
    Regex("""data-matomo-title="([^"]*)"""")

/** علامات تقييد عمر صريحة بصيغة بيانات لا كلمة في عنوان. */
private val BITCHUTE_AGE_MARKERS = listOf(
    "\"nsfw\":true", "\"nsfw\": true",
    "\"is_nsfw\":true", "\"is_nsfw\": true",
    "\"age_restricted\":true", "\"age_restricted\": true"
)

/**
 * تحليل صفحة تضمين BitChute — درز نقي للاختبار.
 * التثبيت: اسم ملف `media_url` هو `<id>.mp4` نفسه
 * وعلى نطاق bitchute.com الفرعي؛ غيره بنية متغيرة
 * لا خيار يُقدَّم. القناة تُملأ من oEmbed لاحقاً.
 */
fun parseBitChuteEmbed(
    html: String,
    videoId: String
): PlatformMediaOutcome {
    val lower = html.lowercase()
    if (BITCHUTE_AGE_MARKERS.any { it in lower }) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.AGE_RESTRICTED
        )
    }
    val mediaUrl = BITCHUTE_MEDIA_URL.find(html)
        ?.groupValues?.getOrNull(1)
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    val mediaHost = extractUrlHost(mediaUrl)
    if (mediaHost == null ||
        !isHostOrSubdomain(mediaHost, "bitchute.com") ||
        !extractUrlPath(mediaUrl).endsWith("/$videoId.mp4")
    ) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    }
    val thumbnail = BITCHUTE_THUMBNAIL_URL.find(html)
        ?.groupValues?.getOrNull(1)
        ?.takeIf { videoId in it }
    val title = BITCHUTE_TITLE.find(html)
        ?.groupValues?.getOrNull(1)
        ?.let { unescapeHtmlEntities(it) }
        ?.takeIf { it.isNotBlank() }
    return PlatformMediaOutcome.Resolved(
        options = listOf(
            ResolvedMediaOption(
                // لا أبعاد مقاسة في التضمين — UNKNOWN بصدق.
                quality = FacebookVideoQuality.UNKNOWN,
                url = mediaUrl,
                expiresAtMs =
                    extractMediaUrlExpiryMs(mediaUrl) ?: 0L
            )
        ),
        title = title,
        thumbnailUrl = thumbnail
    )
}

/**
 * قناة BitChute من oEmbed العام — درز نقي. التثبيت:
 * html التضمين أو الغلاف يحمل المعرّف نفسه؛ غيره
 * null فلا تُنسب قناة فيديو آخر لمجلد الشخص.
 */
fun parseBitChuteOEmbedAuthor(
    jsonText: String,
    videoId: String
): String? {
    val root = try {
        JSONObject(jsonText)
    } catch (_: Exception) {
        return null
    }
    val pinned = videoId in root.optString("html") ||
        videoId in root.optString("thumbnail_url")
    if (!pinned) return null
    return root.optString("author_name")
        .takeIf { it.isNotBlank() }
        ?.let { cleanChannelName(it) }
}

/** استخراج فيديو BitChute العام من تضمينه العام. */
fun extractBitChuteVideo(url: String): PlatformMediaOutcome {
    val videoId = extractBitChuteVideoId(url)
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NOT_SINGLE_VIDEO
        )
    val fetch = fetchPlatformPage(
        "https://www.bitchute.com/embed/$videoId/"
    )
    val resolved = when (fetch) {
        is PlatformFetch.NetworkError ->
            return PlatformMediaOutcome.Failed(
                PlatformFailureKind.NETWORK_FAILURE
            )
        is PlatformFetch.Body -> when {
            // مثبت حياً: المعرّف الوهمي يرد 404 من التضمين.
            fetch.code == 404 -> return PlatformMediaOutcome.Failed(
                PlatformFailureKind.NO_VIDEO_FOUND
            )
            fetch.code == 401 || fetch.code == 403 ->
                return PlatformMediaOutcome.Failed(
                    PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
                )
            fetch.code !in 200..299 ->
                return PlatformMediaOutcome.Failed(
                    PlatformFailureKind.PLATFORM_BLOCKED
                )
            else -> when (
                val outcome = parseBitChuteEmbed(fetch.text, videoId)
            ) {
                is PlatformMediaOutcome.Failed -> return outcome
                is PlatformMediaOutcome.Resolved -> outcome
            }
        }
    }
    // القناة من oEmbed أفضل جهد لمجلد الشخص؛ فشلها
    // لا يقتل استخراجاً أثبته التضمين.
    val author = when (
        val oembed = fetchPlatformPage(
            "https://api.bitchute.com/oembed/?url=" +
                "https%3A%2F%2Fwww.bitchute.com%2Fvideo%2F" +
                "$videoId%2F&format=json"
        )
    ) {
        is PlatformFetch.Body ->
            if (oembed.code in 200..299) {
                parseBitChuteOEmbedAuthor(oembed.text, videoId)
            } else {
                null
            }
        is PlatformFetch.NetworkError -> null
    }
    return resolved.copy(
        author = author,
        options = resolved.options.map { option ->
            option.copy(
                sizeBytes = probeRemoteFileSize(option.url)
            )
        }
    )
}

// ---------------------------------------------------------------------
// DTube (31)
// ---------------------------------------------------------------------

private val DTUBE_ID = Regex("[A-Za-z0-9_-]{10,64}")

/**
 * معرّف فيديو DTube من `/watch/<id>` على d.tube أو
 * تضمين `play.d.tube?v=<id>`؛ صفحة قناة
 * `/channel/<name>` ومجتمع `/d/<name>` ليستا فيديو.
 */
fun extractDTubeVideoId(url: String): String? {
    val host = extractUrlHost(url) ?: return null
    if (host == "play.d.tube") {
        val query = url.substringAfter('?', "")
            .substringBefore('#')
        val id = query.split('&').firstNotNullOfOrNull { part ->
            part.takeIf { it.startsWith("v=") }
                ?.substringAfter("v=")
        }
        return id?.takeIf { DTUBE_ID.matches(it) }
    }
    if (host != "d.tube" && host != "www.d.tube") return null
    val segments = extractUrlPath(url).split('/')
        .filter { it.isNotEmpty() }
    if (segments.size != 2 || segments[0] != "watch") {
        return null
    }
    return segments[1].takeIf { DTUBE_ID.matches(it) }
}

/** هل الرابط فيديو DTube واحد قانوني الشكل؟ */
fun isDTubeVideoUrl(url: String): Boolean =
    extractDTubeVideoId(url) != null

/** معلومات صفحة DTube قبل جلب قائمة HLS الرئيسية. */
internal data class DTubePageInfo(
    val masterUrl: String,
    val title: String?,
    val author: String?,
    val thumbnailUrl: String?,
    val dimensions: MeasuredDimensions?
)

internal sealed class DTubeParseResult {
    data class Info(val info: DTubePageInfo) : DTubeParseResult()
    data class Failed(
        val kind: PlatformFailureKind
    ) : DTubeParseResult()
}

private fun dtubeMetaContent(html: String, property: String): String? =
    Regex(
        """<meta property="${Regex.escape(property)}" """ +
            """content="([^"]*)""""
    ).find(html)?.groupValues?.getOrNull(1)
        ?.let { unescapeHtmlEntities(it) }
        ?.takeIf { it.isNotBlank() }

private val DTUBE_VIDEO_URL =
    Regex("""video_url:"(https://[^"]+\.m3u8)"""")
private val DTUBE_AUTHOR = Regex(
    """"author":\{"@type":"Person","name":"([^"]+)""""
)

/**
 * تحليل صفحة مشاهدة DTube — درز نقي للاختبار.
 * الجدران قبل الحلّ: `is_nsfw` عمر، و`hold_reason`
 * محجوب. التثبيت: `og:url` على `/watch/<id>` نفسه،
 * وقائمة HLS على نطاق d.tube الفرعي.
 */
internal fun parseDTubeWatchPage(
    html: String,
    videoId: String
): DTubeParseResult {
    if (Regex("""is_nsfw\s*:\s*true""").containsMatchIn(html)) {
        return DTubeParseResult.Failed(
            PlatformFailureKind.AGE_RESTRICTED
        )
    }
    val hold = Regex("""hold_reason\s*:\s*("[^"]+"|null)""")
        .find(html)?.groupValues?.getOrNull(1)
    if (hold != null && hold != "null" &&
        hold.trim('"').isNotBlank()
    ) {
        return DTubeParseResult.Failed(
            PlatformFailureKind.NO_VIDEO_FOUND
        )
    }
    val ogUrl = dtubeMetaContent(html, "og:url")
    if (ogUrl == null ||
        extractDTubeVideoId(ogUrl) != videoId
    ) {
        return DTubeParseResult.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    }
    val masterUrl = DTUBE_VIDEO_URL.find(html)
        ?.groupValues?.getOrNull(1)
    val masterHost = masterUrl?.let { extractUrlHost(it) }
    if (masterUrl == null || masterHost == null ||
        !isHostOrSubdomain(masterHost, "d.tube")
    ) {
        return DTubeParseResult.Failed(
            PlatformFailureKind.NO_VIDEO_FOUND
        )
    }
    val width = dtubeMetaContent(html, "og:video:width")
        ?.toIntOrNull() ?: 0
    val height = dtubeMetaContent(html, "og:video:height")
        ?.toIntOrNull() ?: 0
    val dimensions = if (width in 16..16384 &&
        height in 16..16384
    ) {
        MeasuredDimensions(width, height)
    } else {
        null
    }
    return DTubeParseResult.Info(
        DTubePageInfo(
            masterUrl = masterUrl,
            title = dtubeMetaContent(html, "og:title"),
            author = DTUBE_AUTHOR.find(html)
                ?.groupValues?.getOrNull(1)
                ?.let { cleanChannelName(it) },
            thumbnailUrl = dtubeMetaContent(html, "og:image")
                ?.takeIf { it.startsWith("https://") },
            dimensions = dimensions
        )
    )
}

/** استخراج فيديو DTube العام من صفحة مشاهدته. */
fun extractDTubeVideo(url: String): PlatformMediaOutcome {
    val videoId = extractDTubeVideoId(url)
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NOT_SINGLE_VIDEO
        )
    val fetch = fetchPlatformPage("https://d.tube/watch/$videoId")
    val info = when (fetch) {
        is PlatformFetch.NetworkError ->
            return PlatformMediaOutcome.Failed(
                PlatformFailureKind.NETWORK_FAILURE
            )
        is PlatformFetch.Body -> when {
            // مثبت حياً: المعرّف الوهمي يرد 500 من DTube
            // نفسها — غياب لا حظر منصة.
            fetch.code == 404 || fetch.code >= 500 ->
                return PlatformMediaOutcome.Failed(
                    PlatformFailureKind.NO_VIDEO_FOUND
                )
            fetch.code == 401 || fetch.code == 403 ->
                return PlatformMediaOutcome.Failed(
                    PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
                )
            fetch.code !in 200..299 ->
                return PlatformMediaOutcome.Failed(
                    PlatformFailureKind.PLATFORM_BLOCKED
                )
            else -> when (
                val parsed = parseDTubeWatchPage(fetch.text, videoId)
            ) {
                is DTubeParseResult.Failed ->
                    return PlatformMediaOutcome.Failed(parsed.kind)
                is DTubeParseResult.Info -> parsed.info
            }
        }
    }
    // درجات مقاسة من القائمة الرئيسية (محلّل Rutube
    // العام نفسه: RESOLUTION لكل درجة، حجم مجهول
    // بصدق)؛ تعذّر جلبها لا يقتل استخراجاً أثبتته
    // الصفحة — خيار واحد على القائمة بأبعاد og.
    val variants = when (
        val playlist = fetchPlatformPage(info.masterUrl)
    ) {
        is PlatformFetch.Body ->
            if (playlist.code in 200..299) {
                parseRutubeMasterPlaylist(
                    playlist.text, info.masterUrl
                )
            } else {
                emptyList()
            }
        is PlatformFetch.NetworkError -> emptyList()
    }
    val options = variants.ifEmpty {
        listOf(
            ResolvedMediaOption(
                quality = qualityForMeasuredDimensions(
                    info.dimensions
                ),
                url = info.masterUrl,
                width = info.dimensions?.width ?: 0,
                height = info.dimensions?.height ?: 0
            )
        )
    }
    return PlatformMediaOutcome.Resolved(
        options = options,
        title = info.title,
        author = info.author,
        thumbnailUrl = info.thumbnailUrl
    )
}
