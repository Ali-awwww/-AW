package com.example.media

import org.json.JSONObject
import kotlin.math.PI

/**
 * مستخرجات إكس وثريدز وسناب شات العام (أمر علي
 * 2026-12-12: دعم جميع المنصات). كل مسار مثبت حياً
 * بلا كوكيز وبلا تسجيل دخول وبلا Accept-Encoding يدوي:
 * - X: نقطة syndication العامة بتوكن مشتق من المعرّف.
 * - Threads: HTML المنشور بوكيل زاحف — بوكيل متصفح
 *   عادي تردّ Meta هيكل JS فارغاً (مثبت حياً)، والزاحف
 *   يعطي SSR كاملة بمحتوى عام أصلاً.
 * - Snapchat: `og:video` في صفحة Spotlight العامة.
 */

/** قيمة وسم og: meta من HTML؛ null عند الغياب. */
fun extractOgMeta(html: String, property: String): String? {
    val pattern = Regex(
        """<meta[^>]+property=["']og:${Regex.escape(property)}["'][^>]+content=["']([^"']*)["']""" +
            """|<meta[^>]+content=["']([^"']*)["'][^>]+property=["']og:${Regex.escape(property)}["']""",
        RegexOption.IGNORE_CASE
    )
    val match = pattern.find(html) ?: return null
    val value = match.groupValues.getOrNull(1)?.takeIf { it.isNotBlank() }
        ?: match.groupValues.getOrNull(2)?.takeIf { it.isNotBlank() }
    return value?.let { unescapeHtmlEntities(it) }
}

private fun qualityForMinDimension(minDim: Int): FacebookVideoQuality =
    qualityForMeasuredHeight(minDim)

/** أبعاد من رابط فيديو إكس `.../480x848/...`؛ null عند الغياب. */
fun twitterVariantDimensions(url: String): Pair<Int, Int>? {
    val match = Regex("""/(\d+)x(\d+)/""").find(url) ?: return null
    val w = match.groupValues[1].toIntOrNull() ?: return null
    val h = match.groupValues[2].toIntOrNull() ?: return null
    if (w !in 16..16384 || h !in 16..16384) return null
    return w to h
}

fun twitterVariantMinDimension(url: String): Int? =
    twitterVariantDimensions(url)?.let { minOf(it.first, it.second) }

/** توكن syndication المشتق من معرّف التغريدة (الصيغة المعروفة). */
fun twitterSyndicationToken(tweetId: String): String {
    val id = tweetId.toDoubleOrNull() ?: return ""
    val value = (id / 1e15) * PI
    var intPart = value.toLong()
    val digits = "0123456789abcdefghijklmnopqrstuvwxyz"
    val intStr = StringBuilder()
    if (intPart == 0L) intStr.append('0')
    while (intPart > 0) {
        intStr.insert(0, digits[(intPart % 36).toInt()])
        intPart /= 36
    }
    var fraction = value - value.toLong()
    val fracStr = StringBuilder()
    repeat(20) {
        fraction *= 36
        val digit = fraction.toInt()
        fracStr.append(digits[digit.coerceIn(0, 35)])
        fraction -= digit
    }
    return (intStr.toString() + fracStr.toString()).replace("0", "")
}

/** معرّف تغريدة من رابط status؛ null لغيره. */
fun extractTweetId(url: String): String? {
    val segments = extractUrlPath(url).split('/').filter { it.isNotEmpty() }
    val statusIndex = segments.indexOf("status")
    if (statusIndex < 0 || statusIndex + 1 >= segments.size) return null
    return segments[statusIndex + 1].takeIf { it.all { c -> c.isDigit() } }
}

/** تحليل ردّ syndication إلى خيارات — خالص للاختبار. */
fun twitterSyndicationOutcome(jsonText: String): PlatformMediaOutcome {
    val root = try {
        JSONObject(jsonText)
    } catch (_: Exception) {
        return PlatformMediaOutcome.Failed(PlatformFailureKind.PAGE_STRUCTURE_CHANGED)
    }
    if (root.length() == 0) {
        return PlatformMediaOutcome.Failed(PlatformFailureKind.NO_VIDEO_FOUND)
    }
    val title = root.optString("text").takeIf { it.isNotBlank() }
    val user = root.optJSONObject("user")
    val author = user?.optString("name")?.takeIf { it.isNotBlank() }
        ?: user?.optString("screen_name")?.takeIf { it.isNotBlank() }
    val mediaDetails = root.optJSONArray("mediaDetails")
    // الجولة 14: تغريدة بعدة فيديوهات كانت تُدمَج خياراتها
    // في خريطة جودة واحدة. الجولة 16: كل فيديو خياراته
    // المميزة بتسمية «فيديو N» (كما ألبوم Archive) فلا
    // يُحجَب الثاني صامتاً ولا يُدمَج بغيره؛ فيديو واحد
    // بلا تسمية كما كان. الغلاف غلاف الأول.
    val perVideo = mutableListOf<List<ResolvedMediaOption>>()
    var thumbnail: String? = null
    if (mediaDetails != null) {
        for (i in 0 until mediaDetails.length()) {
            val media = mediaDetails.optJSONObject(i) ?: continue
            val variants = media.optJSONObject("video_info")?.optJSONArray("variants")
                ?: continue
            // الجولة 19 (حزمة B): الخريطة بدرجة الجودة كانت
            // تطوي متغيرات الدرجة نفسها صامتاً — تحقق حي
            // 2026-12-13: تغريدة فيها 1920x1080 و3840x2160
            // كلاهما P1080 فيُحذف 4K، والأول بترتيب المصفوفة
            // (تصاعدي البت‌ريت) يفوز دائماً. الآن كل متغير
            // خياره بأبعاده المقاسة من رابطه، وتكرار الأبعاد
            // نفسها يُطوى لأعلى بت‌ريت فقط.
            data class Variant(
                val option: ResolvedMediaOption,
                val minDim: Int,
                val bitrate: Long
            )
            val byDimensions = linkedMapOf<Pair<Int, Int>?, Variant>()
            for (j in 0 until variants.length()) {
                val variant = variants.optJSONObject(j) ?: continue
                if (!variant.optString("content_type").startsWith("video/mp4")) continue
                val variantUrl = variant.optString("url").takeIf { it.isNotBlank() }
                    ?: continue
                val dimensions = twitterVariantDimensions(variantUrl)
                val minDim = dimensions?.let { minOf(it.first, it.second) } ?: 0
                val candidate = Variant(
                    option = ResolvedMediaOption(
                        quality = qualityForMinDimension(minDim),
                        url = variantUrl,
                        width = dimensions?.first ?: 0,
                        height = dimensions?.second ?: 0
                    ),
                    minDim = minDim,
                    bitrate = variant.optLong("bitrate", 0L)
                )
                val existing = byDimensions[dimensions]
                if (existing == null || candidate.bitrate > existing.bitrate) {
                    byDimensions[dimensions] = candidate
                }
            }
            if (byDimensions.isNotEmpty()) {
                if (thumbnail == null) {
                    thumbnail = media.optString("media_url_https")
                        .takeIf { it.isNotBlank() }
                }
                perVideo += byDimensions.values
                    .sortedWith(
                        compareBy(
                            { if (it.minDim == 0) Int.MAX_VALUE else it.minDim },
                            { it.bitrate }
                        )
                    )
                    .map { it.option }
            }
        }
    }
    if (perVideo.isEmpty()) {
        return PlatformMediaOutcome.Failed(PlatformFailureKind.NO_VIDEO_FOUND)
    }
    val options = if (perVideo.size == 1) {
        perVideo.single()
    } else {
        perVideo.flatMapIndexed { index, videoOptions ->
            videoOptions.map { it.copy(label = "فيديو ${index + 1}") }
        }
    }
    return PlatformMediaOutcome.Resolved(options, title, author, thumbnail)
}

fun extractTwitterVideo(url: String): PlatformMediaOutcome {
    val tweetId = extractTweetId(url)
        ?: return PlatformMediaOutcome.Failed(PlatformFailureKind.NOT_SINGLE_VIDEO)
    val token = twitterSyndicationToken(tweetId)
    val fetch = fetchPlatformPage(
        "https://cdn.syndication.twimg.com/tweet-result?id=$tweetId&lang=en&token=$token"
    )
    return when (fetch) {
        is PlatformFetch.NetworkError ->
            PlatformMediaOutcome.Failed(PlatformFailureKind.NETWORK_FAILURE)
        is PlatformFetch.Body -> when {
            fetch.code == 404 ->
                PlatformMediaOutcome.Failed(PlatformFailureKind.NO_VIDEO_FOUND)
            fetch.code !in 200..299 ->
                PlatformMediaOutcome.Failed(PlatformFailureKind.PLATFORM_BLOCKED)
            else -> twitterSyndicationOutcome(fetch.text)
        }
    }
}

/** كود منشور ثريدز من الرابط؛ null لغيره. */
fun extractThreadsPostCode(url: String): String? {
    val segments = extractUrlPath(url).split('/').filter { it.isNotEmpty() }
    val postIndex = segments.indexOf("post")
    if (postIndex < 0 || postIndex + 1 >= segments.size) return null
    return segments[postIndex + 1].takeIf { it.isNotBlank() }
}

/**
 * خيارات فيديو ثريدز من HTML: أقرب `video_versions`
 * قبل `"code":"<shortcode>"` (الصفحة تحمل الردود أيضاً —
 * أول ظهور عشوائي قد يكون رداً لا المنشور). خالص للاختبار.
 */
/**
 * عنوان/مؤلف ثريدز من og — درز نقي. الجولة 21 (حزمة B):
 * صفحة الزاحف قد تحمل og عاماً لصفحة الدخول
 * («Join Threads… Log in» عنواناً و«Threads • Log in»
 * مؤلفاً — مثبت حياً) فلا يُعرض كأنه المنشور؛ غيابهما
 * بصدق خير من عنوان كاذب.
 */
internal fun threadsTitleAuthor(html: String): Pair<String?, String?> {
    val ogTitle = extractOgMeta(html, "title")
    val description = extractOgMeta(html, "description")
    val generic = ogTitle?.contains("Log in", ignoreCase = true) == true ||
        description?.startsWith("Join Threads", ignoreCase = true) == true
    if (generic) return null to null
    val author = ogTitle
        ?.substringBefore(" (@")?.takeIf { it.isNotBlank() }
    return (description ?: ogTitle) to author
}

fun extractThreadsVideoOptions(html: String, postCode: String): List<ResolvedMediaOption> {
    val codeIndex = html.indexOf("\"code\":\"$postCode\"")
    // البند 895: غياب كود المنشور = لا خيارات — البحث في
    // الصفحة كلها كان يأخذ فيديو رد/مقترح كأنه المطلوب.
    if (codeIndex < 0) return emptyList()
    val searchRegion = html.substring(0, codeIndex)
    val versionsIndex = searchRegion.lastIndexOf("\"video_versions\":[")
    if (versionsIndex < 0) return emptyList()
    val arrayStart = searchRegion.indexOf('[', versionsIndex)
    var depth = 0
    var arrayEnd = -1
    for (i in arrayStart until searchRegion.length) {
        when (searchRegion[i]) {
            '[' -> depth++
            ']' -> {
                depth--
                if (depth == 0) {
                    arrayEnd = i
                    break
                }
            }
        }
    }
    if (arrayEnd < 0) return emptyList()
    val arrayText = searchRegion.substring(arrayStart, arrayEnd + 1)
    val urlPattern = Regex(""""url"\s*:\s*"((?:[^"\\]|\\.)*)"""")
    val widthPattern = Regex(""""width"\s*:\s*(\d+)""")
    val heightPattern = Regex(""""height"\s*:\s*(\d+)""")
    val byQuality = linkedMapOf<FacebookVideoQuality, ResolvedMediaOption>()
    for (chunk in arrayText.split("},{")) {
        val rawUrl = urlPattern.find(chunk)?.groupValues?.getOrNull(1) ?: continue
        val videoUrl = unescapeFacebookJsonString(rawUrl)
        if (!videoUrl.startsWith("http")) continue
        val width = widthPattern.find(chunk)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        val height = heightPattern.find(chunk)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        val quality = qualityForMinDimension(minOf(width, height))
        if (quality !in byQuality) {
            byQuality[quality] = ResolvedMediaOption(
                quality, videoUrl,
                expiresAtMs = extractMediaUrlExpiryMs(videoUrl) ?: 0L
            )
        }
    }
    val order = listOf(
        FacebookVideoQuality.SD, FacebookVideoQuality.P360,
        FacebookVideoQuality.P480, FacebookVideoQuality.P720,
        FacebookVideoQuality.P1080, FacebookVideoQuality.UNKNOWN
    )
    return order.mapNotNull { byQuality[it] }
}

/** هل الرابط رابط مشاركة/قصير ثريدز يحتاج حلّ توجيهه؟ */
fun isThreadsShareUrl(url: String): Boolean {
    val segments = extractUrlPath(url).split('/').filter { it.isNotEmpty() }
    return segments.size >= 2 && segments[0] in setOf("share", "t")
}

fun extractThreadsVideo(url: String): PlatformMediaOutcome {
    // رابط المشاركة threads.com/share/<token> (علي
    // 2027-01-01) يُحلّ ويُستخرج في الجلب نفسه: وكيل
    // الزاحف أولاً (مثبت حياً: صفحة المنشور به تحمل
    // video_versions وكود المنشور، وصفحة المتصفح هيكل
    // فارغ)، ثم المتصفح. الكود من الرابط أو وجهة
    // التوجيه النهائية أو og:url/canonical في الصفحة.
    var code = extractThreadsPostCode(url)
    val agents = listOf(
        mapOf(
            "User-Agent" to
                "Mozilla/5.0 (compatible; Googlebot/2.1; +http://www.google.com/bot.html)"
        ),
        emptyMap()
    )
    var sawNetworkError = false
    var sawBlockedCode = false
    var sawPostCode = false
    val urlsToTry = mutableListOf(url)
    var attemptIndex = 0
    while (attemptIndex < urlsToTry.size * agents.size) {
        val pageUrl = urlsToTry[attemptIndex / agents.size]
        val headers = agents[attemptIndex % agents.size]
        attemptIndex++
        when (val fetch = fetchPlatformPage(pageUrl, headers)) {
            is PlatformFetch.NetworkError -> sawNetworkError = true
            is PlatformFetch.Body -> {
                if (fetch.code !in 200..299) {
                    sawBlockedCode = true
                    continue
                }
                if (code == null) {
                    code = extractThreadsPostCode(fetch.finalUrl)
                        ?: extractOgMeta(fetch.text, "url")
                            ?.let { extractThreadsPostCode(it) }
                        ?: Regex(
                            """rel="canonical"[^>]*href="([^"]+)""""
                        ).find(fetch.text)?.groupValues?.getOrNull(1)
                            ?.let { extractThreadsPostCode(it) }
                    val finalUrl = fetch.finalUrl
                    if (code != null && finalUrl.isNotBlank() &&
                        finalUrl !in urlsToTry
                    ) {
                        urlsToTry.add(finalUrl)
                    }
                }
                val postCode = code ?: continue
                if (fetch.text.contains("\"code\":\"$postCode\"")) {
                    sawPostCode = true
                }
                val options =
                    extractThreadsVideoOptions(fetch.text, postCode)
                if (options.isNotEmpty()) {
                    val (title, author) =
                        threadsTitleAuthor(fetch.text)
                    return PlatformMediaOutcome.Resolved(
                        options = options,
                        title = title,
                        author = author,
                        thumbnailUrl = extractOgMeta(fetch.text, "image")
                    )
                }
            }
        }
    }
    if (code == null && isThreadsShareUrl(url)) {
        return PlatformMediaOutcome.Failed(
            if (sawNetworkError && !sawBlockedCode) {
                PlatformFailureKind.NETWORK_FAILURE
            } else {
                PlatformFailureKind.PLATFORM_BLOCKED
            }
        )
    }
    if (code == null) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NOT_SINGLE_VIDEO
        )
    }
    return PlatformMediaOutcome.Failed(
        when {
            sawPostCode -> PlatformFailureKind.NO_VIDEO_FOUND
            sawBlockedCode -> PlatformFailureKind.PLATFORM_BLOCKED
            sawNetworkError -> PlatformFailureKind.NETWORK_FAILURE
            else -> PlatformFailureKind.PLATFORM_BLOCKED
        }
    )
}

/** نتيجة سناب شات من HTML صفحة Spotlight — خالصة للاختبار. */
fun snapchatPageOutcome(html: String): PlatformMediaOutcome {
    val videoUrl = extractOgMeta(html, "video")
        ?: extractOgMeta(html, "video:url")
        ?: return PlatformMediaOutcome.Failed(PlatformFailureKind.NO_VIDEO_FOUND)
    val width = extractOgMeta(html, "video:width")?.toIntOrNull() ?: 0
    val height = extractOgMeta(html, "video:height")?.toIntOrNull() ?: 0
    val ogTitle = extractOgMeta(html, "title")
    val titleParts = ogTitle?.split(" | ")?.map { it.trim() }.orEmpty()
    // الجولة 31 (حزمة B): صيغة og:title حية جديدة
    // «<الاسم> on Snapchat» بلا (@user) كانت تُضيع
    // المؤلف — تُقرأ احتياطاً بعد الصيغة القديمة.
    val author = titleParts.firstOrNull { it.contains("(@") }
        ?.substringBefore(" (@")?.takeIf { it.isNotBlank() }
        ?: ogTitle?.substringBefore(" on Snapchat")
            ?.takeIf { it != ogTitle && it.isNotBlank() }
            ?.let { cleanChannelName(it) }
    val title = extractOgMeta(html, "description")
        ?: titleParts.getOrNull(1)?.takeIf { it.isNotBlank() }
        ?: ogTitle
    return PlatformMediaOutcome.Resolved(
        options = listOf(
            ResolvedMediaOption(
                qualityForMinDimension(minOf(width, height)), videoUrl
            )
        ),
        title = title,
        author = author,
        thumbnailUrl = extractOgMeta(html, "image")
    )
}

/**
 * هل رابط Snapchat فيديو واحداً؟ Spotlight أو رابط
 * مشاركة `/t/` أو `/p/` — ملف شخصي/قسم ليس فيديو
 * (تدقيق P2: أي مسار كان قانونياً فيعطي «لم أجد»).
 */
fun isSnapchatVideoUrl(url: String): Boolean {
    val segments = extractUrlPath(url).split('/').filter { it.isNotEmpty() }
    if (segments.size >= 2 && segments[0] in setOf("spotlight", "t", "p")) {
        return true
    }
    // /@user/spotlight/<id>
    return segments.size >= 3 && segments[1] == "spotlight"
}

fun extractSnapchatVideo(url: String): PlatformMediaOutcome {
    if (!isSnapchatVideoUrl(url)) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NOT_SINGLE_VIDEO
        )
    }
    val fetch = fetchPlatformPage(url)
    return when (fetch) {
        is PlatformFetch.NetworkError ->
            PlatformMediaOutcome.Failed(PlatformFailureKind.NETWORK_FAILURE)
        is PlatformFetch.Body -> if (fetch.code !in 200..299) {
            PlatformMediaOutcome.Failed(PlatformFailureKind.PLATFORM_BLOCKED)
        } else {
            snapchatPageOutcome(fetch.text)
        }
    }
}
