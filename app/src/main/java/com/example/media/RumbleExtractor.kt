package com.example.media

import org.json.JSONObject
import java.net.URLEncoder

/**
 * الجولة 7 — توسعة المنصات: Rumble.
 * تحقق حي 2026-12-12 بطلب يحاكي الهاتف (gzip فقط، بلا
 * كوكيز/تسجيل): صفحة التضمين `rumble.com/embed/<id>/`
 * تحمل خريطة mp4 بالارتفاع (360/480/720/1080) مع الحجم
 * الفعلي وروابط CDN تدعم Range (206 مثبت)، وoEmbed العام
 * يحوّل رابط المشاهدة إلى معرّف التضمين مع العنوان
 * والقناة والغلاف. محتوى عام فقط.
 */

/** معرّف تضمين Rumble من /embed/<id>/ مباشرة؛ null لغيره. */
fun extractRumbleEmbedId(url: String): String? {
    val segments = extractUrlPath(url).split('/').filter { it.isNotEmpty() }
    if (segments.size >= 2 && segments[0] == "embed") {
        val id = segments[1].substringAfterLast('.')
        if (id.length in 4..12 && id.all { it.isLetterOrDigit() }) return id
    }
    return null
}

/** هل الرابط فيديو Rumble واحد (تضمين أو مشاهدة /v<id>-…)? */
fun isRumbleVideoUrl(url: String): Boolean {
    if (extractRumbleEmbedId(url) != null) return true
    val segments = extractUrlPath(url).split('/').filter { it.isNotEmpty() }
    val first = segments.firstOrNull() ?: return false
    return segments.size == 1 && first.startsWith("v") &&
        first.removeSuffix(".html").substringBefore('-')
            .let { it.length in 5..13 && it.all { c -> c.isLetterOrDigit() } }
}

private fun rumbleQualityForHeight(height: Int): FacebookVideoQuality =
    when {
        height >= 1000 -> FacebookVideoQuality.P1080
        height >= 700 -> FacebookVideoQuality.P720
        height >= 460 -> FacebookVideoQuality.P480
        height > 0 -> FacebookVideoQuality.P360
        else -> FacebookVideoQuality.SD
    }

private val RUMBLE_MP4 = Regex(
    """"(\d{3,4})":\s*\{\s*"url":"([^"]+)",\s*"meta":\s*\{\s*"bitrate":\d+,\s*"size":(\d+)"""
)

/**
 * تحليل صفحة تضمين Rumble (درز نقي): خيارات mp4 مرتبة
 * بالارتفاع تنازلياً مع الحجم الفعلي. روابط CDN مهربّة
 * بشرطة مائلة عكسية في الصفحة.
 */
fun parseRumbleEmbedPage(html: String): PlatformMediaOutcome {
    data class Candidate(val option: ResolvedMediaOption, val height: Int)
    val candidates = RUMBLE_MP4.findAll(html).map { match ->
        val height = match.groupValues[1].toIntOrNull() ?: 0
        Candidate(
            option = ResolvedMediaOption(
                quality = rumbleQualityForHeight(height),
                url = match.groupValues[2].replace("\\/", "/"),
                sizeBytes = match.groupValues[3].toLongOrNull() ?: -1L
            ),
            height = height
        )
    }.toList()
    if (candidates.isEmpty()) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NO_VIDEO_FOUND
        )
    }
    val options = candidates
        .sortedWith(
            compareByDescending<Candidate> { it.height }
                .thenByDescending { it.option.sizeBytes }
        )
        .distinctBy { it.option.quality }
        .map { it.option }
    val title = Regex("""<title>([^<]+)</title>""").find(html)
        ?.groupValues?.get(1)
        ?.removeSuffix(" - Rumble")?.trim()
        ?.takeIf { it.isNotBlank() }
    val author = Regex(""""author":\{"name":"([^"]+)"""").find(html)
        ?.groupValues?.get(1)?.takeIf { it.isNotBlank() }
    return PlatformMediaOutcome.Resolved(
        options = options,
        title = title,
        author = author,
        thumbnailUrl = null
    )
}

/** استخراج فيديو Rumble: تضمين مباشر أو مشاهدة عبر oEmbed. */
fun extractRumbleVideo(url: String): PlatformMediaOutcome {
    var embedId = extractRumbleEmbedId(url)
    var oembedTitle: String? = null
    var oembedAuthor: String? = null
    var oembedThumb: String? = null
    if (embedId == null) {
        if (!isRumbleVideoUrl(url)) {
            return PlatformMediaOutcome.Failed(
                PlatformFailureKind.NOT_SINGLE_VIDEO
            )
        }
        val encoded = URLEncoder.encode(url, "UTF-8")
        when (
            val fetch = fetchPlatformPage(
                "https://rumble.com/api/Media/oembed.json?url=$encoded"
            )
        ) {
            is PlatformFetch.NetworkError -> return PlatformMediaOutcome.Failed(
                PlatformFailureKind.NETWORK_FAILURE
            )
            is PlatformFetch.Body -> {
                if (fetch.code !in 200..299) {
                    return PlatformMediaOutcome.Failed(
                        PlatformFailureKind.NO_VIDEO_FOUND
                    )
                }
                val root = try {
                    JSONObject(fetch.text)
                } catch (_: Exception) {
                    return PlatformMediaOutcome.Failed(
                        PlatformFailureKind.PAGE_STRUCTURE_CHANGED
                    )
                }
                embedId = Regex("""rumble\.com/embed/([A-Za-z0-9]+)""")
                    .find(root.optString("html"))?.groupValues?.get(1)
                    ?: return PlatformMediaOutcome.Failed(
                        PlatformFailureKind.NO_VIDEO_FOUND
                    )
                oembedTitle = root.optString("title").takeIf { it.isNotBlank() }
                oembedAuthor = root.optString("author_name")
                    .takeIf { it.isNotBlank() }
                oembedThumb = root.optString("thumbnail_url")
                    .takeIf { it.isNotBlank() }
            }
        }
    }
    return when (
        val fetch = fetchPlatformPage("https://rumble.com/embed/$embedId/")
    ) {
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
            else -> when (val parsed = parseRumbleEmbedPage(fetch.text)) {
                is PlatformMediaOutcome.Resolved -> parsed.copy(
                    title = oembedTitle ?: parsed.title,
                    author = oembedAuthor ?: parsed.author,
                    thumbnailUrl = oembedThumb ?: parsed.thumbnailUrl
                )
                is PlatformMediaOutcome.Failed -> parsed
            }
        }
    }
}
