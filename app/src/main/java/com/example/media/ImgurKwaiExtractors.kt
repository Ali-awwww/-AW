package com.example.media

import org.json.JSONObject

/**
 * الجولة 8 — توسعة المنصات: Imgur وKwai.
 * تحقق حي 2026-12-12 بطلب يحاكي الهاتف (gzip فقط، بلا
 * كوكيز/تسجيل، لا Accept-Encoding يدوي):
 * - Imgur: صفحة المعرف الواحد تحمل twitter:player:stream
 *   mp4 غير موقّع يدعم Range (206 مثبت) وog:image غلافاً
 *   وأبعاداً. فخ مثبت: og:video قد ينتهي .gif رغم نوع
 *   mp4، فالاعتماد على twitter:player:stream أولاً.
 *   gallery/a هيكل JS فارغ، فيُجرَّب تحويلهما إلى /<id>
 *   ويُقبَل فقط إن وُجد فيديو، وإلا فشل صادق.
 * - Kwai: صيغة @user/video/id تحمل JSON-LD VideoObject
 *   فيه contentUrl mp4 يدعم Range (206 مثبت) والعنوان
 *   والقناة والغلاف. بلا @user ترجع صفحة عامة بفيديوهات
 *   أخرى، فالصيغة شرط ومطابقة معرّف الرابط شرط.
 * محتوى عام فقط.
 */

/** معرّف Imgur من /<id> أو آخر مقطع gallery/a؛ null لغيره. */
fun extractImgurId(url: String): String? {
    val segments = extractUrlPath(url).split('/').filter { it.isNotEmpty() }
    val candidate = when {
        segments.size == 1 -> segments[0]
        segments.size == 2 && segments[0] in setOf("gallery", "a") ->
            segments[1].substringAfterLast('-')
        else -> return null
    }
    return candidate.takeIf {
        it.length in 5..10 && it.all { c -> c.isLetterOrDigit() }
    }
}

private fun metaContent(html: String, key: String): String? {
    val patterns = listOf(
        Regex("""<meta[^>]+(?:property|name)="${Regex.escape(key)}"[^>]+content="([^"]+)""""),
        Regex("""<meta[^>]+content="([^"]+)"[^>]+(?:property|name)="${Regex.escape(key)}"""")
    )
    for (pattern in patterns) {
        pattern.find(html)?.groupValues?.get(1)
            ?.replace("&amp;", "&")?.takeIf { it.isNotBlank() }
            ?.let { return it }
    }
    return null
}

private fun qualityForHeight(height: Int): FacebookVideoQuality =
    qualityForMeasuredHeight(height)

/** تحليل صفحة Imgur (درز نقي). */
fun parseImgurPage(html: String): PlatformMediaOutcome {
    val stream = metaContent(html, "twitter:player:stream")
        ?.takeIf { it.contains(".mp4", ignoreCase = true) }
    val ogVideo = metaContent(html, "og:video")
        ?.takeIf { it.substringBefore('?').endsWith(".mp4", ignoreCase = true) }
    val videoUrl = stream ?: ogVideo
    if (videoUrl == null) {
        // منشور صورة (og:image بلا فيديو): ليس فيديو — لا
        // «قد يكون محذوفاً» (تدقيق P2).
        val hasImage = metaContent(html, "og:image") != null
        return PlatformMediaOutcome.Failed(
            if (hasImage) {
                PlatformFailureKind.NOT_MEDIA_FILE
            } else {
                PlatformFailureKind.NO_VIDEO_FOUND
            }
        )
    }
    val height = metaContent(html, "og:video:height")?.toIntOrNull() ?: 0
    val ogTitle = metaContent(html, "og:title")
    val title = ogTitle
        ?.takeIf { it.isNotBlank() && !it.equals("imgur.com", ignoreCase = true) }
    // مؤلف من صيغة «الاسم on Imgur» في og:title إن وُجدت.
    val author = ogTitle
        ?.substringBefore(" on Imgur")
        ?.takeIf { it != ogTitle && it.isNotBlank() }
        ?.let { cleanChannelName(it) }
    return PlatformMediaOutcome.Resolved(
        options = listOf(
            ResolvedMediaOption(
                quality = qualityForHeight(height),
                url = videoUrl,
                sizeBytes = -1L
            )
        ),
        title = title,
        author = author,
        thumbnailUrl = metaContent(html, "og:image")
    )
}

/** استخراج فيديو Imgur من صفحة معرفه العامة. */
fun extractImgurVideo(url: String): PlatformMediaOutcome {
    val id = extractImgurId(url)
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NOT_SINGLE_VIDEO
        )
    return when (val fetch = fetchPlatformPage("https://imgur.com/$id")) {
        is PlatformFetch.NetworkError -> PlatformMediaOutcome.Failed(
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
            fetch.code !in 200..299 -> PlatformMediaOutcome.Failed(
                PlatformFailureKind.PLATFORM_BLOCKED
            )
            else -> parseImgurPage(fetch.text)
        }
    }
}

/** معرّف Kwai من @user/video/<id> حصراً؛ null لغيره. */
fun extractKwaiVideoId(url: String): String? {
    val segments = extractUrlPath(url).split('/').filter { it.isNotEmpty() }
    if (segments.size >= 3 && segments[0].startsWith("@") &&
        segments[1] == "video"
    ) {
        val id = segments[2]
        if (id.length in 10..25 && id.all { it.isDigit() }) return id
    }
    return null
}

/**
 * تحليل صفحة Kwai بصيغتها الجديدة (الجولة 21، حزمة B —
 * كسر مثبت حياً): لم تعد تحمل `<script id="VideoObject">`
 * بل كائن JS داخل seoData فيه `contentUrl:"https:\\u002F…mp4"`
 * و`name:"…"`. التثبيت: `photo_id_str` أو og:url يحمل
 * المعرّف المطلوب، وإلا لا يُؤخذ فيديو غيره. الأبعاد
 * مراجع متغيرات لا قيماً فالجودة UNKNOWN بصدق.
 */
internal fun parseKwaiSeoDataPage(
    html: String,
    expectedId: String
): PlatformMediaOutcome? {
    val pinned = html.contains("\"photo_id_str\":\"$expectedId\"") ||
        html.contains("photo-id=\"$expectedId\"") ||
        metaContent(html, "og:url")?.contains(expectedId) == true
    if (!pinned) return null
    val contentUrl = Regex(
        """contentUrl:"(https:[^"]+\.mp4[^"]*)""""
    ).find(html)?.groupValues?.get(1)
        ?.replace("\\u002F", "/")
        ?.replace("\\/", "/")
        ?: return null
    val title = Regex("""seoData:\[\{[^}]*?name:"([^"]+)"""")
        .find(html)?.groupValues?.get(1)
        ?.takeIf { it.isNotBlank() }
        ?: metaContent(html, "og:title")
    return PlatformMediaOutcome.Resolved(
        options = listOf(
            ResolvedMediaOption(
                quality = FacebookVideoQuality.UNKNOWN,
                url = contentUrl,
                sizeBytes = -1L
            )
        ),
        title = title,
        author = null,
        thumbnailUrl = metaContent(html, "og:image")
    )
}

/** تحليل صفحة Kwai (درز نقي): JSON-LD VideoObject. */
fun parseKwaiPage(html: String, expectedId: String): PlatformMediaOutcome {
    val jsonText = Regex(
        """<script[^>]+id="VideoObject"[^>]*>(.*?)</script>""",
        RegexOption.DOT_MATCHES_ALL
    ).find(html)?.groupValues?.get(1)
        ?: return parseKwaiSeoDataPage(html, expectedId)
            ?: PlatformMediaOutcome.Failed(
                PlatformFailureKind.NO_VIDEO_FOUND
            )
    val root = try {
        JSONObject(jsonText.trim())
    } catch (_: Exception) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    }
    // لا نأخذ فيديو غير المطلوب: هوية الكائن (url أو
    // @id أو embedUrl) يجب أن تحمل المعرّف — غيابها كلها
    // كان يتجاوز الفحص فيُؤخَذ أي فيديو (تدقيق P2).
    val identity = listOf("url", "@id", "embedUrl")
        .map { root.optString(it) }
        .firstOrNull { it.isNotBlank() }
    if (identity == null || !identity.contains(expectedId)) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NO_VIDEO_FOUND
        )
    }
    val contentUrl = root.optString("contentUrl").takeIf { it.isNotBlank() }
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NO_VIDEO_FOUND
        )
    val creator = root.optJSONObject("creator")
        ?.optJSONObject("mainEntity")
    val author = creator?.optString("name")?.takeIf { it.isNotBlank() }
        ?: creator?.optString("alternateName")?.takeIf { it.isNotBlank() }
    val thumbnail = when (val raw = root.opt("thumbnailUrl")) {
        is String -> raw.takeIf { it.isNotBlank() }
        else -> root.optJSONArray("thumbnailUrl")?.optString(0)
            ?.takeIf { it.isNotBlank() }
    }
    return PlatformMediaOutcome.Resolved(
        options = listOf(
            ResolvedMediaOption(
                quality = qualityForHeight(root.optInt("height", 0)),
                url = contentUrl,
                sizeBytes = -1L
            )
        ),
        title = root.optString("name").takeIf { it.isNotBlank() },
        author = author,
        thumbnailUrl = thumbnail ?: metaContent(html, "og:image")
    )
}

/** استخراج فيديو Kwai من صفحته العامة. */
fun extractKwaiVideo(url: String): PlatformMediaOutcome {
    val id = extractKwaiVideoId(url)
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NOT_SINGLE_VIDEO
        )
    val segments = extractUrlPath(url).split('/').filter { it.isNotEmpty() }
    val pageUrl = "https://www.kwai.com/${segments[0]}/video/$id"
    return when (val fetch = fetchPlatformPage(pageUrl)) {
        is PlatformFetch.NetworkError -> PlatformMediaOutcome.Failed(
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
            fetch.code !in 200..299 -> PlatformMediaOutcome.Failed(
                PlatformFailureKind.PLATFORM_BLOCKED
            )
            else -> parseKwaiPage(fetch.text, id)
        }
    }
}
