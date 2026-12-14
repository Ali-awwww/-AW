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
        Regex("""<meta[^>]+(?:property|name)="${Regex.escape(key)}"[^>]+content="([^"]+)""""),
        Regex("""<meta[^>]+content="([^"]+)"[^>]+(?:property|name)="${Regex.escape(key)}"""")
    )
    for (pattern in patterns) {
        pattern.find(html)?.groupValues?.get(1)
            ?.let { unescapeHtml(it) }?.takeIf { it.isNotBlank() }
            ?.let { return it }
    }
    return null
}

private fun qualityForHeight9(height: Int): FacebookVideoQuality =
    qualityForMeasuredHeight(height)

/**
 * الجولة 15 (تدقيق P2) — معرّف نشاط منشور LinkedIn من
 * رابطه: `/posts/<slug>-activity-<id>-…` أو
 * `/feed/update/urn:li:activity:<id>` (قد يكون مرمَّزاً).
 */
fun linkedInActivityIdFromUrl(url: String): String? {
    val decoded = try {
        java.net.URLDecoder.decode(url, "UTF-8")
    } catch (_: Exception) {
        url
    }
    return Regex("""activity[:-](\d{10,})""").find(decoded)
        ?.groupValues?.get(1)
}

private val LINKEDIN_ACTIVITY_MARKER_REGEX =
    Regex("""activity[:-](\d{10,})""")

/** تحليل صفحة منشور LinkedIn (درز نقي): data-sources. */
fun parseLinkedInPage(
    html: String,
    activityId: String? = null
): PlatformMediaOutcome {
    // تثبيت بمعرّف النشاط: أول data-sources في الصفحة قد
    // يكون لتعليق/منشور مقترح لا للمنشور المطلوب. علامات
    // الملكية ظهورات `activity-<id>`/`activity:<id>` في
    // الصفحة؛ بلا علامات أو بلا معرّف يبقى الأول كما كان
    // (حدّ صادق موثق). مصادر مملوكة لغير المطلوب وحدها
    // تُستبعد كلها بفشل صادق.
    val sourceMatches = Regex("""data-sources="([^"]+)"""")
        .findAll(html).toList()
    if (sourceMatches.isEmpty()) {
        // جدار دخول بردّ 200 كان يعطي «لم أجد فيديو».
        val wall = listOf(
            "authwall", "Sign in to LinkedIn", "/uas/login",
            "join_now", "auth_wall"
        ).any { html.contains(it, ignoreCase = true) }
        return PlatformMediaOutcome.Failed(
            if (wall) {
                PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
            } else {
                PlatformFailureKind.NO_VIDEO_FOUND
            }
        )
    }
    val markers = LINKEDIN_ACTIVITY_MARKER_REGEX.findAll(html)
        .map { it.range.first to it.groupValues[1] }.toList()
    val pinned = pinMatchesToOwner(
        sourceMatches, markers, activityId,
        precedingWindow = 40_000
    )
    if (pinned.isEmpty()) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NO_VIDEO_FOUND
        )
    }
    val raw = pinned.first().groupValues[1]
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
    // الجولة 31 (حزمة B): صيغة حية جديدة مثبتة
    // «<عنوان> | <الاسم> posted on the topic | LinkedIn»
    // كانت تُضيع المؤلف (مجلد الشخص) — تُقرأ أيضاً.
    val author = ogTitle?.let { title ->
        val onLinkedIn = title.substringBefore(" on LinkedIn")
            .takeIf { it != title }
        val postedOnTopic = Regex(
            """\|\s*(.+?)\s+posted on the topic\s*\|"""
        ).find(title)?.groupValues?.getOrNull(1)
        (onLinkedIn ?: postedOnTopic)?.let { cleanChannelName(it) }
    }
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
            else -> parseLinkedInPage(
                fetch.text, linkedInActivityIdFromUrl(url)
            )
        }
    }
}

/** هل رابط Bandcamp مقطعاً واحداً؟ /track/<slug> حصراً. */
fun isBandcampTrackUrl(url: String): Boolean {
    val segments = extractUrlPath(url).split('/').filter { it.isNotEmpty() }
    return segments.size >= 2 && segments[0] == "track"
}

/** slug مقطع Bandcamp من رابطه `/track/<slug>`؛ null لغيره. */
fun bandcampTrackSlugFromUrl(url: String): String? {
    val segments = extractUrlPath(url).split('/').filter { it.isNotEmpty() }
    if (segments.size >= 2 && segments[0] == "track") return segments[1]
    return null
}

/**
 * تحليل صفحة مقطع Bandcamp (درز نقي): data-tralbum.
 * الجولة 16: المقطع يُثبَّت بـ`title_link` المطابق
 * لslug الرابط (تحقق حي 2026-12-13: `/track/sweden`) —
 * أول trackinfo قد يكون لمقطع آخر في صفحة ألبوم/مقترحات
 * فلا يُنزَّل صامتاً. بلا slug أو بلا title_link يبقى
 * الأول كما كان (حدّ موثق).
 */
fun parseBandcampPage(
    html: String,
    expectedSlug: String? = null
): PlatformMediaOutcome {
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
    val track = if (tracks != null && expectedSlug != null) {
        var matched: org.json.JSONObject? = null
        var anyTitleLink = false
        for (i in 0 until tracks.length()) {
            val candidate = tracks.optJSONObject(i) ?: continue
            val link = candidate.optString("title_link")
            if (link.isNotBlank()) {
                anyTitleLink = true
                if (link.trimEnd('/').substringAfterLast('/') ==
                    expectedSlug
                ) {
                    matched = candidate
                    break
                }
            }
        }
        // روابط موجودة ولا واحد يطابق المطلوب: لا تخمين.
        if (matched == null && anyTitleLink) {
            return PlatformMediaOutcome.Failed(
                PlatformFailureKind.NO_VIDEO_FOUND
            )
        }
        matched ?: tracks.optJSONObject(0)
    } else {
        tracks?.optJSONObject(0)
    }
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
            else -> when (
                val outcome = parseBandcampPage(
                    fetch.text, bandcampTrackSlugFromUrl(url)
                )
            ) {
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
