package com.example.media

/**
 * تنزيل HLS (دعم جميع المنصات 2026-12-12): ديلي موشن
 * وساوند كلاود يعطيان بث HLS فقط. القائمة تُقرأ،
 * والمقاطع (مع خريطة التهيئة fMP4 إن وُجدت) تُنزَّل
 * بالترتيب وتُلصَق في ملف واحد — fMP4 وTS كلاهما
 * قابل للتشغيل ملصوقاً. المشفَّر (EXT-X-KEY) يُرفَض
 * بصدق: لا فكّ تشفير DRM هنا.
 *
 * التحليل خالص للاختبار؛ التنزيل في DownloadWorker.
 */

data class HlsVariant(val url: String, val height: Int, val bandwidth: Long)

data class HlsPlaylist(
    val variants: List<HlsVariant>,
    val initSegmentUrl: String?,
    val segmentUrls: List<String>,
    val encrypted: Boolean
)

/** حلّ رابط نسبي ضد رابط القائمة. */
fun resolveHlsUrl(baseUrl: String, reference: String): String {
    val ref = reference.trim()
    if (ref.startsWith("http://") || ref.startsWith("https://")) return ref
    if (ref.startsWith("//")) {
        return baseUrl.substringBefore("://") + ":" + ref
    }
    val baseNoQuery = baseUrl.substringBefore('?')
    if (ref.startsWith("/")) {
        val host = baseNoQuery.substringAfter("://").substringBefore('/')
        return baseNoQuery.substringBefore("://") + "://" + host + ref
    }
    val directory = baseNoQuery.substringBeforeLast('/', baseNoQuery)
    return "$directory/$ref"
}

/** تحليل قائمة HLS (رئيسية أو وسائط) — خالص. */
fun parseHlsPlaylist(playlistUrl: String, text: String): HlsPlaylist {
    val variants = mutableListOf<HlsVariant>()
    val segments = mutableListOf<String>()
    var initSegment: String? = null
    var encrypted = false
    var pendingVariant: Pair<Int, Long>? = null
    for (rawLine in text.lineSequence()) {
        val line = rawLine.trim()
        when {
            line.startsWith("#EXT-X-STREAM-INF:") -> {
                val height = Regex("""RESOLUTION=\d+x(\d+)""").find(line)
                    ?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                val bandwidth = Regex("""BANDWIDTH=(\d+)""").find(line)
                    ?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
                pendingVariant = height to bandwidth
            }
            line.startsWith("#EXT-X-MAP:") -> {
                val uri = Regex("""URI="([^"]+)"""").find(line)?.groupValues?.getOrNull(1)
                if (uri != null) initSegment = resolveHlsUrl(playlistUrl, uri)
            }
            line.startsWith("#EXT-X-KEY:") -> {
                if (!line.contains("METHOD=NONE")) encrypted = true
            }
            line.isEmpty() || line.startsWith("#") -> Unit
            else -> {
                val resolved = resolveHlsUrl(playlistUrl, line)
                val variant = pendingVariant
                if (variant != null) {
                    variants.add(HlsVariant(resolved, variant.first, variant.second))
                    pendingVariant = null
                } else {
                    segments.add(resolved)
                }
            }
        }
    }
    return HlsPlaylist(variants, initSegment, segments, encrypted)
}

/** هل الرابط قائمة HLS بشكلها؟ */
fun isHlsPlaylistUrl(url: String): Boolean =
    url.substringBefore('?').endsWith(".m3u8", ignoreCase = true)
