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
    if (segments.size != 1 || !first.startsWith("v")) return false
    val id = first.removeSuffix(".html").substringBefore('-')
    if (id.length !in 5..13 || !id.all { it.isLetterOrDigit() }) {
        return false
    }
    // مهمة 2000: مسارات كلمية محجوزة (/videos و/video)
    // كانت تمرّ كمعرّف فيديو. صيغة المشاهدة الموثقة
    // /v<id>-… أو .html، والمعرّف المجرّد الحقيقي يحمل
    // رقماً (v1laoqz) — كلمة حروف فقط بلا شرطة/لاحقة
    // ليست فيديو واحداً.
    return first.contains('-') || first.endsWith(".html") ||
        id.any { it.isDigit() }
}

private fun rumbleQualityForHeight(height: Int): FacebookVideoQuality =
    qualityForMeasuredHeight(height)

// خريطة mp4 بالارتفاع: ترتيب الحقول داخل الكائن قد
// يتغير (تدقيق P2: regex صارم الترتيب) — نلتقط كائن
// الدرجة ثم url/size داخله بأي ترتيب.
private val RUMBLE_MP4_ENTRY = Regex(
    """"(\d{3,4})":\s*\{([^{}]*\{[^{}]*\}[^{}]*|[^{}]*)\}"""
)
private val RUMBLE_ENTRY_URL = Regex(""""url"\s*:\s*"([^"]+)"""")
private val RUMBLE_ENTRY_SIZE = Regex(""""size"\s*:\s*(\d+)""")

/**
 * تحليل صفحة تضمين Rumble (درز نقي): خيارات مرتبة
 * بالارتفاع تنازلياً مع الحجم الفعلي. روابط CDN مهربّة
 * بشرطة مائلة عكسية في الصفحة.
 *
 * الجولة 20 (حزمة B) — كسر مثبت حياً (2026-12-13،
 * gzip فقط بلا كوكيز): شكل التضمين تغيّر؛ خريطة
 * `ua.mp4` اختفت وصارت الدرجات `ua.tar` بقوائم HLS
 * (`.tar?r_file=chunklist.m3u8`، مقاطعها صوت وصورة
 * مدمجة — تحقق ffprobe حياً)، والـmp4 الوحيد الباقي
 * ملف `timeline` المصغّر (320x180) فكان المحلِّل يعيده
 * خياراً وحيداً صامتاً بدل الفيديو. الآن درجات tar
 * خيارات HLS بأبعادها وحجمها المعلن، وملف timeline
 * مستبعَد صراحة، وشكل mp4 القديم يبقى احتياطاً.
 */
fun parseRumbleEmbedPage(html: String): PlatformMediaOutcome {
    data class Candidate(
        val option: ResolvedMediaOption,
        val height: Int,
        val progressive: Boolean
    )
    val timelineUrl = Regex(
        """"timeline"\s*:\s*\{\s*"url"\s*:\s*"([^"]+)""""
    ).find(html)?.groupValues?.getOrNull(1)
        ?.replace("\\/", "/")
    val candidates = RUMBLE_MP4_ENTRY.findAll(html).mapNotNull { match ->
        val height = match.groupValues[1].toIntOrNull() ?: 0
        val body = match.groupValues[2]
        val rawUrl = RUMBLE_ENTRY_URL.find(body)?.groupValues?.getOrNull(1)
            ?: return@mapNotNull null
        val entryUrl = rawUrl.replace("\\/", "/")
        val isMp4 = entryUrl.contains(".mp4")
        val isTarHls = entryUrl.contains(".tar?") &&
            entryUrl.contains("r_file=chunklist.m3u8")
        if (!isMp4 && !isTarHls) return@mapNotNull null
        if (entryUrl == timelineUrl) return@mapNotNull null
        val width = Regex(""""w"\s*:\s*(\d+)""").find(body)
            ?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        val measuredHeight = Regex(""""h"\s*:\s*(\d+)""").find(body)
            ?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?.takeIf { it > 0 } ?: height
        Candidate(
            option = ResolvedMediaOption(
                quality = rumbleQualityForHeight(measuredHeight),
                url = entryUrl,
                sizeBytes = RUMBLE_ENTRY_SIZE.find(body)
                    ?.groupValues?.getOrNull(1)?.toLongOrNull()
                    ?.takeIf { it > 0 } ?: -1L,
                width = width,
                height = measuredHeight
            ),
            height = measuredHeight,
            progressive = isMp4
        )
    }.toList()
    if (candidates.isEmpty()) {
        // بث مباشر بلا mp4 بعد: رسالة البث لا «لم أجد».
        val live = html.contains("\"is_live\":true") ||
            html.contains("\"is_live\" : true") ||
            html.contains("rumble-live", ignoreCase = true)
        return PlatformMediaOutcome.Failed(
            if (live) {
                PlatformFailureKind.LIVE_STREAM
            } else {
                PlatformFailureKind.NO_VIDEO_FOUND
            }
        )
    }
    val options = candidates
        .sortedWith(
            compareByDescending<Candidate> { it.height }
                // mp4 تقدمي يدعم Range يُفضَّل على HLS
                // بالارتفاع نفسه إن اجتمعا.
                .thenByDescending { it.progressive }
                .thenByDescending { it.option.sizeBytes }
        )
        .distinctBy { it.height }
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
