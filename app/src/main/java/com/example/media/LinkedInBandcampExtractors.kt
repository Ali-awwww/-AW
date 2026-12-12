package com.example.media

import org.json.JSONArray
import org.json.JSONObject

/**
 * الجولة 9 — توسعة المنصات: LinkedIn وBandcamp.
 * تحقق حي 2026-12-12 بطلب يحاكي الهاتف (gzip فقط، بلا
 * كوكيز/تسجيل، لا Accept-Encoding يدوي — درس Brotli):
 * - LinkedIn: منشور عام /posts/<slug>-activity-<id>
 *   يحمل data-sources JSON بجودات mp4 (720/640/360)
 *   على dms.licdn.com تدعم Range (206 مثبت)، وog:image
 *   غلافاً وog:title نص المنشور. بلا فيديو لا data-sources.
 * - Bandcamp: صفحة /track/<slug> تحمل data-tralbum JSON
 *   فيه trackinfo برابط mp3-128 موقّع يدعم Range (206
 *   مثبت)، وog:site_name اسم الفنان وog:image الغلاف.
 *   الألبوم الكامل لا يُنزَّل دفعة واحدة هنا — رابط
 *   المقطع نفسه هو المدعوم، بصدق.
 * محتوى عام فقط.
 */

/** هل رابط LinkedIn منشوراً عاماً؟ /posts/… أو /feed/update/… */
fun isLinkedInPostUrl(url: String): Boolean {
    val segments = extractUrlPath(url).split('/').filter { it.isNotEmpty() }
    return (segments.firstOrNull() == "posts" && segments.size >= 2) ||
        (segments.size >= 3 && segments[0] == "feed" && segments[1] == "update")
}

private fun unescapeHtml(value: String): String = value
    .replace("&quot;", "\"")
    .replace("&#39;", "'")
    .replace("&amp;", "&")

private fun metaContent9(html: String, key: String): String? {
    val patterns = listOf(
        Regex("""<meta[^>]+(?:property|name)="$key"[^>]+content="([^"]+)""""),
        Regex("""<meta[^>]+content="([^"]+)"[^>]+(?:property|name)="$key"""")
    )
    for (pattern in patterns) {
        pattern.find(html)?.groupValues?.get(1)
            ?.let { unescapeHtml(it) }?.takeIf { it.isNotBlank() }
            ?.let { return it }
    }
    return null
}

private fun qualityForHeight9(height: Int): FacebookVideoQuality = when {
    height >= 1000 -> FacebookVideoQuality.P1080
    height >= 700 -> FacebookVideoQuality.P720
    height >= 460 -> FacebookVideoQuality.P480
    height > 0 -> FacebookVideoQuality.P360
    else -> FacebookVideoQuality.SD
}

/** تحليل صفحة منشور LinkedIn (درز نقي): data-sources. */
fun parseLinkedInPage(html: String): PlatformMediaOutcome {
    val raw = Regex("""data-sources="([^"]+)"""").find(html)
        ?.groupValues?.get(1)
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NO_VIDEO_FOUND
        )
    val sources = try {
        JSONArray(unescapeHtml(raw))
    } catch (_: Exception) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    }
    val options = mutableListOf<ResolvedMediaOption>()
    for (i in 0 until sources.length()) {
        val item = sources.optJSONObject(i) ?: continue
        val src = item.optString("src").takeIf { it.isNotBlank() } ?: continue
        val height = Regex("""mp4-(\d+)p""").find(src)
            ?.groupValues?.get(1)?.toIntOrNull() ?: 0
        options += ResolvedMediaOption(
            quality = qualityForHeight9(height),
            url = src,
            sizeBytes = -1L
        )
    }
    if (options.isEmpty()) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NO_VIDEO_FOUND
        )
    }
    // الأعلى جودة أولاً، بلا تكرار درجة.
    val sorted = options
        .sortedByDescending { it.quality.ordinal }
        .distinctBy { it.quality }
    val ogTitle = metaContent9(html, "og:title")
        ?.lineSequence()?.firstOrNull()?.trim()
        ?.takeIf { it.isNotBlank() }
    val title = ogTitle?.take(120)
    // الجولة 14 (تدقيق P1): مؤلف المنشور من صيغة og:title
    // «الاسم on LinkedIn: …» — بلا الصيغة لا اسم مخترعاً.
    val author = ogTitle
        ?.substringBefore(" on LinkedIn")
        ?.takeIf { it != ogTitle }
        ?.let { cleanChannelName(it) }
    return PlatformMediaOutcome.Resolved(
        options = sorted,
        title = title,
        author = author,
        thumbnailUrl = metaContent9(html, "og:image")
    )
}

/** استخراج فيديو منشور LinkedIn العام. */
fun extractLinkedInVideo(url: String): PlatformMediaOutcome {
    if (!isLinkedInPostUrl(url)) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NOT_SINGLE_VIDEO
        )
    }
    return when (val fetch = fetchPlatformPage(url)) {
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
            else -> parseLinkedInPage(fetch.text)
        }
    }
}

/** هل رابط Bandcamp مقطعاً واحداً؟ /track/<slug> حصراً. */
fun isBandcampTrackUrl(url: String): Boolean {
    val segments = extractUrlPath(url).split('/').filter { it.isNotEmpty() }
    return segments.size >= 2 && segments[0] == "track"
}

/** تحليل صفحة مقطع Bandcamp (درز نقي): data-tralbum. */
fun parseBandcampPage(html: String): PlatformMediaOutcome {
    val raw = Regex("""data-tralbum="([^"]+)"""").find(html)
        ?.groupValues?.get(1)
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NO_VIDEO_FOUND
        )
    val root = try {
        JSONObject(unescapeHtml(raw))
    } catch (_: Exception) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    }
    val tracks = root.optJSONArray("trackinfo")
    val track = tracks?.optJSONObject(0)
    val mp3 = track?.optJSONObject("file")?.optString("mp3-128")
        ?.takeIf { it.isNotBlank() }
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NO_VIDEO_FOUND
        )
    // الجولة 14 (تدقيق P2): الحجم كان تقديرياً من المدة
    // (128kbps × المدة) ويُعرض كحجم فعلي ويُحفظ totalBytes
    // فيكسر مطابقة استئناف الحجم. الآن مجهول هنا (-1)
    // ويُملأ بالفحص الفعلي في extractBandcampAudio.
    return PlatformMediaOutcome.Resolved(
        options = listOf(
            ResolvedMediaOption(
                quality = FacebookVideoQuality.AUDIO_ONLY,
                url = mp3,
                sizeBytes = -1L
            )
        ),
        title = track.optString("title").takeIf { it.isNotBlank() }
            ?: root.optJSONObject("current")?.optString("title")
                ?.takeIf { it.isNotBlank() },
        author = metaContent9(html, "og:site_name"),
        thumbnailUrl = metaContent9(html, "og:image")
    )
}

/** استخراج صوت مقطع Bandcamp العام. */
fun extractBandcampAudio(url: String): PlatformMediaOutcome {
    if (!isBandcampTrackUrl(url)) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NOT_SINGLE_VIDEO
        )
    }
    return when (val fetch = fetchPlatformPage(url)) {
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
            else -> when (val outcome = parseBandcampPage(fetch.text)) {
                is PlatformMediaOutcome.Failed -> outcome
                is PlatformMediaOutcome.Resolved -> {
                    // حجم فعلي بفحص Range (206 مثبت حياً
                    // جولة 9)؛ فشل الفحص يبقيه مجهولاً.
                    val sized = outcome.options.map { option ->
                        if (option.sizeBytes > 0) option
                        else option.copy(
                            sizeBytes = probeRemoteFileSize(option.url)
                        )
                    }
                    outcome.copy(options = sized)
                }
            }
        }
    }
}
