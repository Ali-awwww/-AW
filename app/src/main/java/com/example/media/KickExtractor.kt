package com.example.media

import org.json.JSONObject

/**
 * الجولة 30 (حزمة B) — توسعة المنصات: Kick (المنصة 38).
 * تحقق حي 2026-12-14 بطلب يحاكي الهاتف (gzip فقط، بلا
 * كوكيز/تسجيل، لا Accept-Encoding يدوي — درس Brotli):
 * واجهة المقاطع العامة بلا مصادقة
 * `GET kick.com/api/v2/clips/<clip_id>` تعيد كائن
 * `clip` مثبَّتاً على `id` نفسه، فيه `privacy`
 * ‏(public حصراً يُحلّ) و`is_mature` و`clip_url` على
 * `clips.kick.com` بمسار يحمل معرّف المقطع نفسه —
 * شكلان حيّان: `master.m3u8` بدرجة واحدة مقاسة
 * ‏(RESOLUTION، صوت مضمّن، ومسارات ترجمة جانبية
 * لا تُنزَّل) أو `playlist.m3u8` مباشرة مقاطعها TS
 * بنطاقات `EXT-X-BYTERANGE` (يدعمها عامل HLS فعلاً)
 * وبلا أبعاد معلنة فجودتها UNKNOWN بصدق. غير الموجود
 * 404 بجسم `{"message":"Clip not found"}`.
 *
 * رابط المستخدم القانوني `kick.com/<channel>/clips/
 * <clip_id>` (200 حياً)؛ `kick.com/clips/<id>` وحده
 * 404 حياً فليس قانونياً. تسجيلات VOD
 * ‏(`/<channel>/videos/<uuid>`) مستبعدة بالأدلة:
 * واجهة الفيديو الواحد 404 حياً و`source` في قائمة
 * فيديوهات القناة فارغ دائماً فلا رابط مصدر عام —
 * لا تُصنَّف قانونية ولا يُخمَّن رابطها. البث الجاري
 * صفحة قناة لا مقطعاً واحداً.
 *
 * محتوى عام فقط: `privacy` غير public جدار صادق،
 * و`is_mature` تقييد عمر (سابقة Rutube is_adult).
 * Twitch أُعيد فحصها هذه الجولة وبقيت مهلة GQL من
 * بيئة الفحص كما في الجولة 29 — غير مثبتة فلم تُضف.
 */

private val KICK_CLIP_ID = Regex("clip_[0-9A-Za-z]{16,40}")

/** هل المضيف Kick نفسه (لا نطاق فرعي عشوائي)؟ */
private fun isKickHost(url: String): Boolean {
    val host = extractUrlHost(url) ?: return false
    return host == "kick.com" || host == "www.kick.com"
}

/**
 * معرّف مقطع Kick من `/<channel>/clips/<clip_id>`
 * حصراً؛ null لغيره — صفحة قناة وتسجيل VOD وبث جارٍ
 * لا تمر من هنا.
 */
fun extractKickClipId(url: String): String? {
    if (!isKickHost(url)) return null
    val segments = extractUrlPath(url).split('/')
        .filter { it.isNotEmpty() }
    if (segments.size != 3 || segments[1] != "clips") return null
    return segments[2].takeIf { KICK_CLIP_ID.matches(it) }
}

/** هل الرابط مقطع Kick واحد قانوني؟ */
fun isKickClipUrl(url: String): Boolean =
    extractKickClipId(url) != null

/** بيانات مقطع Kick بعد التحقق — قبل جلب القائمة. */
data class KickClipInfo(
    val title: String?,
    val author: String?,
    val thumbnailUrl: String?,
    val playlistUrl: String
)

/** نتيجة تحليل ردّ واجهة Kick — درز نقي. */
sealed class KickParseResult {
    data class Info(val info: KickClipInfo) : KickParseResult()
    data class Failed(val kind: PlatformFailureKind) : KickParseResult()
}

/**
 * تحليل ردّ `/api/v2/clips/<id>` — درز نقي للاختبار.
 * التثبيت على `clip.id` قبل أي حلّ، والخصوصية/النضج
 * جدران صادقة، ورابط القائمة مثبَّت على مضيف وسائط
 * Kick ومسار يحمل معرّف المقطع نفسه فلا يُنزَّل
 * مقطع غير المطلوب.
 */
fun parseKickClip(jsonText: String, clipId: String): KickParseResult {
    val root = try {
        JSONObject(jsonText)
    } catch (_: Exception) {
        return KickParseResult.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    }
    val clip = root.optJSONObject("clip")
        ?: return KickParseResult.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    if (clip.optString("id") != clipId) {
        return KickParseResult.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    }
    val privacy = clip.optString("privacy")
    if (privacy.isBlank()) {
        return KickParseResult.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    }
    if (privacy != "public") {
        return KickParseResult.Failed(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
        )
    }
    if (clip.optBoolean("is_mature", false)) {
        return KickParseResult.Failed(
            PlatformFailureKind.AGE_RESTRICTED
        )
    }
    val playlistUrl = clip.optString("clip_url")
        .takeIf { it.startsWith("https://") }
        ?: return KickParseResult.Failed(
            PlatformFailureKind.NO_VIDEO_FOUND
        )
    if (extractUrlHost(playlistUrl) != "clips.kick.com" ||
        !extractUrlPath(playlistUrl).contains("/$clipId/")
    ) {
        return KickParseResult.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    }
    return KickParseResult.Info(
        KickClipInfo(
            title = clip.optString("title")
                .takeIf { it.isNotBlank() },
            author = clip.optJSONObject("channel")
                ?.optString("username")
                ?.takeIf { it.isNotBlank() }
                ?.let { cleanChannelName(it) },
            thumbnailUrl = clip.optString("thumbnail_url")
                .takeIf { it.startsWith("https://") },
            playlistUrl = playlistUrl
        )
    )
}

/**
 * خيارات الدرجات من قائمة Kick الرئيسية — درز نقي.
 * كل ارتفاع مرة واحدة، أبعاد مقاسة من `RESOLUTION`،
 * ومسارات الترجمة (`EXT-X-MEDIA`) ليست درجات.
 * الحجم مجهول بصدق (-1): عرض النطاق تقدير لا حجم ملف.
 */
fun parseKickMasterPlaylist(
    playlistText: String,
    masterUrl: String
): List<ResolvedMediaOption> {
    val byHeight = linkedMapOf<Int, ResolvedMediaOption>()
    var pending: Pair<Int, Int>? = null
    for (rawLine in playlistText.lineSequence()) {
        val line = rawLine.trim()
        when {
            line.startsWith("#EXT-X-STREAM-INF:") -> {
                val resolution = Regex("""RESOLUTION=(\d+)x(\d+)""")
                    .find(line)
                val width = resolution?.groupValues?.getOrNull(1)
                    ?.toIntOrNull() ?: 0
                val height = resolution?.groupValues?.getOrNull(2)
                    ?.toIntOrNull() ?: 0
                pending = if (width in 16..16384 &&
                    height in 16..16384
                ) {
                    width to height
                } else {
                    null
                }
            }
            line.isEmpty() || line.startsWith("#") -> Unit
            else -> {
                val dimensions = pending
                pending = null
                if (dimensions == null) continue
                val (width, height) = dimensions
                if (height in byHeight) continue
                byHeight[height] = ResolvedMediaOption(
                    quality = qualityForMeasuredDimensions(
                        MeasuredDimensions(width, height)
                    ),
                    url = resolveHlsUrl(masterUrl, line),
                    width = width,
                    height = height
                )
            }
        }
    }
    return byHeight.entries
        .sortedByDescending { it.key }
        .map { it.value }
}

/** استخراج مقطع Kick العام من واجهته العامة. */
fun extractKickVideo(url: String): PlatformMediaOutcome {
    val clipId = extractKickClipId(url)
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NOT_SINGLE_VIDEO
        )
    val info = when (
        val fetch = fetchPlatformPage(
            "https://kick.com/api/v2/clips/$clipId"
        )
    ) {
        is PlatformFetch.NetworkError -> return PlatformMediaOutcome
            .Failed(PlatformFailureKind.NETWORK_FAILURE)
        is PlatformFetch.Body -> when {
            fetch.code == 404 -> return PlatformMediaOutcome
                .Failed(PlatformFailureKind.NO_VIDEO_FOUND)
            fetch.code == 401 || fetch.code == 403 ->
                return PlatformMediaOutcome.Failed(
                    PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
                )
            fetch.code !in 200..299 -> return PlatformMediaOutcome
                .Failed(PlatformFailureKind.PLATFORM_BLOCKED)
            else -> when (
                val parsed = parseKickClip(fetch.text, clipId)
            ) {
                is KickParseResult.Failed ->
                    return PlatformMediaOutcome.Failed(parsed.kind)
                is KickParseResult.Info -> parsed.info
            }
        }
    }
    // القائمة الرئيسية تُجلب لدرجات مقاسة؛ فشل جلبها
    // لا يقتل الاستخراج — رابطها نفسه خيار صالح لعامل
    // HLS (يختار درجته) بجودة UNKNOWN بصدق. القائمة
    // المباشرة بلا أبعاد معلنة فUNKNOWN كذلك.
    val options = if (info.playlistUrl.endsWith("/master.m3u8")) {
        val masterText = when (
            val fetch = fetchPlatformPage(info.playlistUrl)
        ) {
            is PlatformFetch.Body ->
                fetch.text.takeIf { fetch.code in 200..299 }
            is PlatformFetch.NetworkError -> null
        }
        val measured = masterText?.let {
            parseKickMasterPlaylist(it, info.playlistUrl)
        }.orEmpty()
        measured.ifEmpty {
            listOf(
                ResolvedMediaOption(
                    FacebookVideoQuality.UNKNOWN, info.playlistUrl
                )
            )
        }
    } else {
        listOf(
            ResolvedMediaOption(
                FacebookVideoQuality.UNKNOWN, info.playlistUrl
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
