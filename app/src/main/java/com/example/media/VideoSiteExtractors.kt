package com.example.media

import org.json.JSONObject
import java.net.URLEncoder

/**
 * مستخرجات فيميو وديلي موشن وساوند كلاود (أمر علي
 * 2026-12-12: دعم جميع المنصات). مثبت حياً بلا كوكيز
 * وبلا تسجيل دخول وبلا Accept-Encoding يدوي:
 * - Vimeo: oEmbed للبيانات، وconfig المشغّل للملفات
 *   (محجوب من بيئة الفحص بـ403 — قد يعمل على الهاتف؛
 *   عند الحجب رسالة صادقة لا ادعاء نجاح).
 * - Dailymotion: metadata المشغّل يعطي HLS موقّعاً
 *   (الـCDN رفض curl هنا بـ403 — يُجرَّب من التطبيق).
 * - SoundCloud: hydration الصفحة + api-v2؛ ملف صريح
 *   فقط حين policy=ALLOW، والمشفَّر يُرفَض بصدق.
 */

private fun qualityForHeightValue(height: Int): FacebookVideoQuality = when {
    height >= 1000 -> FacebookVideoQuality.P1080
    height >= 700 -> FacebookVideoQuality.P720
    height >= 460 -> FacebookVideoQuality.P480
    height >= 340 -> FacebookVideoQuality.P360
    else -> FacebookVideoQuality.SD
}

/** معرّف فيديو فيميو الرقمي من الرابط؛ null لغيره. */
fun extractVimeoVideoId(url: String): String? {
    val segments = extractUrlPath(url).split('/').filter { it.isNotEmpty() }
    return segments.lastOrNull { it.all { c -> c.isDigit() } && it.length >= 6 }
}

/** خيارات فيميو من JSON config المشغّل — خالصة للاختبار. */
fun vimeoConfigOptions(jsonText: String): List<ResolvedMediaOption> {
    val root = try {
        JSONObject(jsonText)
    } catch (_: Exception) {
        return emptyList()
    }
    val files = root.optJSONObject("request")?.optJSONObject("files") ?: return emptyList()
    val byQuality = linkedMapOf<FacebookVideoQuality, ResolvedMediaOption>()
    val progressive = files.optJSONArray("progressive")
    if (progressive != null) {
        for (i in 0 until progressive.length()) {
            val file = progressive.optJSONObject(i) ?: continue
            val fileUrl = file.optString("url").takeIf { it.isNotBlank() } ?: continue
            val quality = qualityForHeightValue(file.optInt("height", 0))
            if (quality !in byQuality) {
                byQuality[quality] = ResolvedMediaOption(quality, fileUrl)
            }
        }
    }
    if (byQuality.isEmpty()) {
        val hlsUrl = files.optJSONObject("hls")
            ?.optJSONObject("cdns")?.let { cdns ->
                val keys = cdns.keys()
                var found: String? = null
                while (keys.hasNext() && found == null) {
                    found = cdns.optJSONObject(keys.next())
                        ?.optString("url")?.takeIf { it.isNotBlank() }
                }
                found
            }
        if (hlsUrl != null) {
            byQuality[FacebookVideoQuality.HD] =
                ResolvedMediaOption(FacebookVideoQuality.HD, hlsUrl)
        }
    }
    val order = listOf(
        FacebookVideoQuality.SD, FacebookVideoQuality.P360,
        FacebookVideoQuality.P480, FacebookVideoQuality.P720,
        FacebookVideoQuality.P1080, FacebookVideoQuality.HD
    )
    return order.mapNotNull { byQuality[it] }
}

fun extractVimeoVideo(url: String): PlatformMediaOutcome {
    val videoId = extractVimeoVideoId(url)
        ?: return PlatformMediaOutcome.Failed(PlatformFailureKind.NOT_SINGLE_VIDEO)
    var title: String? = null
    var author: String? = null
    var thumbnail: String? = null
    val oembed = fetchPlatformPage(
        "https://vimeo.com/api/oembed.json?url=" +
            URLEncoder.encode("https://vimeo.com/$videoId", "UTF-8")
    )
    if (oembed is PlatformFetch.Body && oembed.code in 200..299) {
        try {
            val json = JSONObject(oembed.text)
            title = json.optString("title").takeIf { it.isNotBlank() }
            author = json.optString("author_name").takeIf { it.isNotBlank() }
            thumbnail = json.optString("thumbnail_url").takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            // بيانات وصفية اختيارية — الملف هو الأساس.
        }
    }
    val config = fetchPlatformPage(
        "https://player.vimeo.com/video/$videoId/config",
        mapOf("Referer" to "https://vimeo.com/$videoId")
    )
    return when (config) {
        is PlatformFetch.NetworkError ->
            PlatformMediaOutcome.Failed(PlatformFailureKind.NETWORK_FAILURE)
        is PlatformFetch.Body -> {
            if (config.code !in 200..299) {
                PlatformMediaOutcome.Failed(
                    if (title != null) PlatformFailureKind.PLATFORM_BLOCKED
                    else PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
                )
            } else {
                val options = vimeoConfigOptions(config.text)
                if (options.isEmpty()) {
                    PlatformMediaOutcome.Failed(PlatformFailureKind.PAGE_STRUCTURE_CHANGED)
                } else {
                    PlatformMediaOutcome.Resolved(options, title, author, thumbnail)
                }
            }
        }
    }
}

/** معرّف فيديو ديلي موشن من الرابط؛ null لغيره. */
fun extractDailymotionVideoId(url: String): String? {
    val host = extractUrlHost(url) ?: return null
    val segments = extractUrlPath(url).split('/').filter { it.isNotEmpty() }
    return when {
        isHostOrSubdomain(host, "dai.ly") -> segments.firstOrNull()
        segments.firstOrNull() == "video" && segments.size >= 2 ->
            segments[1].substringBefore('_').takeIf { it.isNotBlank() }
        else -> null
    }
}

/** نتيجة ديلي موشن من JSON metadata — خالصة للاختبار. */
fun dailymotionMetadataOutcome(jsonText: String): PlatformMediaOutcome {
    val root = try {
        JSONObject(jsonText)
    } catch (_: Exception) {
        return PlatformMediaOutcome.Failed(PlatformFailureKind.PAGE_STRUCTURE_CHANGED)
    }
    if (root.optBoolean("private") || root.optBoolean("protected_delivery")) {
        return PlatformMediaOutcome.Failed(PlatformFailureKind.LOGIN_WALL_OR_PRIVATE)
    }
    val title = root.optString("title").takeIf { it.isNotBlank() }
    val author = root.optJSONObject("owner")
        ?.optString("screenname")?.takeIf { it.isNotBlank() }
    val thumbnails = root.optJSONObject("thumbnails")
    val thumbnail = listOf("720", "480", "360").firstNotNullOfOrNull { size ->
        thumbnails?.optString(size)?.takeIf { it.isNotBlank() }
    }
    val auto = root.optJSONObject("qualities")?.optJSONArray("auto")
    var hlsUrl: String? = null
    if (auto != null) {
        for (i in 0 until auto.length()) {
            val entry = auto.optJSONObject(i) ?: continue
            if (entry.optString("type").contains("mpegURL")) {
                hlsUrl = entry.optString("url").takeIf { it.isNotBlank() }
                if (hlsUrl != null) break
            }
        }
    }
    if (hlsUrl == null) {
        return PlatformMediaOutcome.Failed(PlatformFailureKind.NO_VIDEO_FOUND)
    }
    return PlatformMediaOutcome.Resolved(
        options = listOf(ResolvedMediaOption(FacebookVideoQuality.HD, hlsUrl)),
        title = title,
        author = author,
        thumbnailUrl = thumbnail
    )
}

fun extractDailymotionVideo(url: String): PlatformMediaOutcome {
    val videoId = extractDailymotionVideoId(url)
        ?: return PlatformMediaOutcome.Failed(PlatformFailureKind.NOT_SINGLE_VIDEO)
    val fetch = fetchPlatformPage(
        "https://www.dailymotion.com/player/metadata/video/$videoId"
    )
    return when (fetch) {
        is PlatformFetch.NetworkError ->
            PlatformMediaOutcome.Failed(PlatformFailureKind.NETWORK_FAILURE)
        is PlatformFetch.Body -> when {
            fetch.code == 404 ->
                PlatformMediaOutcome.Failed(PlatformFailureKind.NO_VIDEO_FOUND)
            fetch.code !in 200..299 ->
                PlatformMediaOutcome.Failed(PlatformFailureKind.PLATFORM_BLOCKED)
            else -> dailymotionMetadataOutcome(fetch.text)
        }
    }
}

/**
 * بيانات مقطع ساوند كلاود من hydration الصفحة:
 * client_id الطازج ورابط transcoding صريح وبيانات
 * المقطع — أو سبب تعذر صادق. خالصة للاختبار.
 */
data class SoundCloudTrackInfo(
    val clientId: String?,
    val transcodingUrl: String?,
    val title: String?,
    val author: String?,
    val artworkUrl: String?,
    val failure: PlatformFailureKind?
)

fun parseSoundCloudHydration(
    html: String,
    expectedSlug: String? = null
): SoundCloudTrackInfo {
    val clientId = Regex(""""apiClient"\s*:\s*\{\s*"id"\s*:\s*"([A-Za-z0-9]+)"""")
        .find(html)?.groupValues?.getOrNull(1)
        ?: Regex(""""client_id"\s*:\s*"([A-Za-z0-9]+)"""")
            .find(html)?.groupValues?.getOrNull(1)
    // الجولة 14 (تدقيق P2): أول title/username/policy في
    // الصفحة قد يكون لكائن المستخدم أو مقطع مقترح لا
    // للمقطع المطلوب. التثبيت على كائن
    // `"hydratable":"sound"` وحده: حقوله من بعده حتى
    // كائن hydratable التالي. بلا كائن صوت (صفحة مجموعة
    // مثلاً) لا يُستخرَج أول مقطع صامتاً — فشل صادق.
    val soundAnchor = Regex(""""hydratable"\s*:\s*"sound"""")
        .find(html)
    val region: String = if (soundAnchor != null) {
        val start = soundAnchor.range.last + 1
        val next = Regex(""""hydratable"\s*:""")
            .find(html, start)?.range?.first ?: html.length
        html.substring(start, next)
    } else if (html.contains("\"hydratable\"")) {
        // صفحة hydration بلا مقطع (مجموعة/قناة): لا تخمين.
        return SoundCloudTrackInfo(
            clientId, null, null, null, null,
            PlatformFailureKind.NOT_SINGLE_VIDEO
        )
    } else {
        // شكل قديم/مختصر بلا hydration أصلاً — الصفحة كلها.
        html
    }
    // تحقق هوية: permalink المقطع يجب أن ينتهي بمعرّف
    // الرابط المطلوب إن عُرفا معاً؛ اختلافهما يعني أن
    // كائن الصوت لغير المطلوب فلا يُنزَّل.
    if (expectedSlug != null) {
        val permalink = Regex(""""permalink_url"\s*:\s*"((?:[^"\\]|\\.)*)"""")
            .find(region)?.groupValues?.getOrNull(1)
            ?.let { unescapeFacebookJsonString(it) }
        val permalinkSlug = permalink
            ?.substringBefore('?')?.trimEnd('/')
            ?.substringAfterLast('/')
        if (permalinkSlug != null && permalinkSlug.isNotBlank() &&
            permalinkSlug != expectedSlug
        ) {
            return SoundCloudTrackInfo(
                clientId, null, null, null, null,
                PlatformFailureKind.NO_VIDEO_FOUND
            )
        }
    }
    val title = Regex(""""title"\s*:\s*"((?:[^"\\]|\\.)*)"""")
        .find(region)?.groupValues?.getOrNull(1)
        ?.let { unescapeFacebookJsonString(it) }?.takeIf { it.isNotBlank() }
    val author = Regex(""""username"\s*:\s*"((?:[^"\\]|\\.)*)"""")
        .find(region)?.groupValues?.getOrNull(1)
        ?.let { unescapeFacebookJsonString(it) }?.takeIf { it.isNotBlank() }
    val artwork = Regex(""""artwork_url"\s*:\s*"((?:[^"\\]|\\.)*)"""")
        .find(region)?.groupValues?.getOrNull(1)
        ?.let { unescapeFacebookJsonString(it) }?.takeIf { it.isNotBlank() }
    val policy = Regex(""""policy"\s*:\s*"([A-Z_]+)"""")
        .find(region)?.groupValues?.getOrNull(1)
    val transcodingPattern = Regex(
        """"url"\s*:\s*"(https://api-v2\.soundcloud\.com/media/[^"]+)"\s*,\s*"preset"\s*:\s*"([^"]+)"\s*,\s*"duration"\s*:\s*\d+\s*,\s*"snipped"\s*:\s*(true|false)\s*,\s*"format"\s*:\s*\{\s*"protocol"\s*:\s*"([^"]+)""""
    )
    var transcodingUrl: String? = null
    for (match in transcodingPattern.findAll(region)) {
        val preset = match.groupValues[2]
        val snipped = match.groupValues[3] == "true"
        val protocol = match.groupValues[4]
        if (!snipped && protocol == "hls" && "encrypted" !in preset) {
            transcodingUrl = unescapeFacebookJsonString(match.groupValues[1])
            break
        }
    }
    val failure = when {
        transcodingUrl != null -> null
        policy == "BLOCK" -> PlatformFailureKind.NO_VIDEO_FOUND
        policy != null -> PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
        else -> PlatformFailureKind.PAGE_STRUCTURE_CHANGED
    }
    return SoundCloudTrackInfo(clientId, transcodingUrl, title, author, artwork, failure)
}

fun extractSoundCloudAudio(url: String): PlatformMediaOutcome {
    // رابط مجموعة (/sets/) ليس مقطعاً واحداً — كان يستخرج
    // أول مقطع فيها صامتاً (تدقيق P2).
    val segments = extractUrlPath(url).split('/').filter { it.isNotEmpty() }
    if ("sets" in segments) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NOT_SINGLE_VIDEO
        )
    }
    val expectedSlug = segments.lastOrNull()
        ?.takeIf { segments.size >= 2 }
    val page = fetchPlatformPage(url)
    val html = when (page) {
        is PlatformFetch.NetworkError ->
            return PlatformMediaOutcome.Failed(PlatformFailureKind.NETWORK_FAILURE)
        is PlatformFetch.Body -> {
            if (page.code !in 200..299) {
                return PlatformMediaOutcome.Failed(PlatformFailureKind.PLATFORM_BLOCKED)
            }
            page.text
        }
    }
    val info = parseSoundCloudHydration(html, expectedSlug)
    if (info.failure != null || info.transcodingUrl == null || info.clientId == null) {
        return PlatformMediaOutcome.Failed(
            info.failure ?: PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    }
    val streamFetch = fetchPlatformPage(
        info.transcodingUrl + "?client_id=" + info.clientId
    )
    val playlistUrl = when (streamFetch) {
        is PlatformFetch.NetworkError ->
            return PlatformMediaOutcome.Failed(PlatformFailureKind.NETWORK_FAILURE)
        is PlatformFetch.Body -> {
            if (streamFetch.code !in 200..299) {
                return PlatformMediaOutcome.Failed(PlatformFailureKind.PLATFORM_BLOCKED)
            }
            try {
                JSONObject(streamFetch.text).optString("url")
                    .takeIf { it.isNotBlank() }
            } catch (_: Exception) {
                null
            } ?: return PlatformMediaOutcome.Failed(
                PlatformFailureKind.PAGE_STRUCTURE_CHANGED
            )
        }
    }
    return PlatformMediaOutcome.Resolved(
        options = listOf(
            ResolvedMediaOption(FacebookVideoQuality.AUDIO_ONLY, playlistUrl)
        ),
        title = info.title,
        author = info.author,
        thumbnailUrl = info.artworkUrl
    )
}
