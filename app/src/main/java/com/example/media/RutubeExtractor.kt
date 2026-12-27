package com.example.media

import org.json.JSONObject

/**
 * الجولة 24 (حزمة B) — توسعة المنصات: Rutube (المنصة 27).
 * تحقق حي 2026-12-14 بطلب يحاكي الهاتف (gzip فقط، بلا
 * كوكيز/تسجيل، لا Accept-Encoding يدوي — درس Brotli):
 * واجهة المشغّل العامة بلا مصادقة
 * `GET /api/play/options/<id>/?format=json` على
 * `rutube.ru` تعيد العنوان والمؤلف والصورة و`video_id`
 * المثبِّت و`video_balancer.m3u8` (قائمة HLS رئيسية
 * موقّعة بـ`expire`) — مثبت على فيديوهات عادية وShorts
 * بمعرّف 32 سداسياً نفسه. القائمة الرئيسية درجات
 * مكررة على شبكتي توصيل لكل ارتفاع (الأولى تُؤخذ)،
 * وقائمة الدرجة مقاطع TS بلا تشفير، ومقطعها يردّ
 * Range ‏206 بلا Referer. لا ملفات تقدمية: خياراتها
 * قوائم الدرجات نفسها بأبعاد مقاسة من `RESOLUTION`.
 *
 * محتوى عام فقط: رابط `/video/private/<id>` (مفتاح وصول
 * في الاستعلام) يُرفض جداراً صادقاً ولا يُستعمل مفتاحه،
 * و`is_hidden`/رفض `acl_access` جدار، و`is_adult`
 * تقييد عمر، والبث الجاري (`stream_type=broadcast` مع
 * `live_streams` وبلا موازن VOD) رسالته LIVE_STREAM.
 * غياب الفيديو 404 بجسم `detail`: اسم
 * `blocking_rule_*` (قيود بلد/VPN أو انتهاء حقوق —
 * نصه الحي نفسه) = GEO_BLOCKED، و
 * `default_does_not_exists_video` = NO_VIDEO_FOUND.
 * التثبيت: `video_id` في الرد يطابق المطلوب قبل أي حلّ.
 */

private val RUTUBE_VIDEO_ID = Regex("[0-9a-fA-F]{32}")

/** هل المضيف Rutube نفسه (لا نطاق فرعي عشوائي)؟ */
private fun isRutubeHost(url: String): Boolean {
    val host = extractUrlHost(url) ?: return false
    return host == "rutube.ru" || host == "www.rutube.ru"
}

/**
 * معرّف فيديو Rutube العام من `/video/<id>` أو
 * `/shorts/<id>` أو `/play/embed/<id>` أو `/embed/<id>`
 * (32 محرفاً سداسياً)؛ null لغيرها — صفحة مؤلف
 * `/video/person/<رقم>` والخاص `/video/private/<id>`
 * لا يمران من هنا.
 */
fun extractRutubeVideoId(url: String): String? {
    if (!isRutubeHost(url)) return null
    val segments = extractUrlPath(url).split('/')
        .filter { it.isNotEmpty() }
    val id = when {
        segments.size == 2 &&
            segments[0] in setOf("video", "shorts", "embed") ->
            segments[1]
        segments.size == 3 && segments[0] == "play" &&
            segments[1] == "embed" -> segments[2]
        else -> return null
    }
    return id.takeIf { RUTUBE_VIDEO_ID.matches(it) }?.lowercase()
}

/** رابط فيديو خاص بمفتاح وصول — يُرفض بصدق ولا يُفتح. */
fun isRutubePrivateVideoUrl(url: String): Boolean {
    if (!isRutubeHost(url)) return false
    val segments = extractUrlPath(url).split('/')
        .filter { it.isNotEmpty() }
    return segments.size == 3 && segments[0] == "video" &&
        segments[1] == "private" &&
        RUTUBE_VIDEO_ID.matches(segments[2])
}

/** هل الرابط فيديو Rutube واحد (عام أو خاص يُرفض)؟ */
fun isRutubeVideoUrl(url: String): Boolean =
    extractRutubeVideoId(url) != null || isRutubePrivateVideoUrl(url)

/** بيانات تشغيل Rutube بعد التحقق — قبل جلب القائمة. */
data class RutubePlayInfo(
    val title: String?,
    val author: String?,
    val thumbnailUrl: String?,
    val masterUrl: String
)

/** نتيجة تحليل ردّ واجهة Rutube — درز نقي. */
sealed class RutubeParseResult {
    data class Info(val info: RutubePlayInfo) : RutubeParseResult()
    data class Failed(val kind: PlatformFailureKind) : RutubeParseResult()
}

/**
 * مهمة 1554: هل رابط قائمة رئيسية على بنية Rutube
 * نفسها؟ يُفحص مخططاً ومضيفاً عبر `HttpUrl` لا ببادئة
 * https وحدها التي قبلت أي مضيف غريب. المضيفات
 * المشروعة بدليل الكود/الاختبارات الحية الشكل: نطاق
 * المنصة ونطاقاته الفرعية (القائمة الحية على
 * `bl.rutube.ru` وبديلتها `river-1.rutube.ru`) وشبكة
 * توصيلها `rtbcdn.ru` ونطاقاتها الفرعية (درجات
 * القائمة الحية وصورتها عليها). غيرها مرفوض ولو
 * https سليم الشكل.
 */
private fun isRutubeMasterUrl(url: String): Boolean {
    val host = parseHttpsUrl(url)?.host ?: return false
    return isHostOrSubdomain(host, "rutube.ru") ||
        isHostOrSubdomain(host, "rtbcdn.ru")
}

/**
 * تحليل ردّ `/api/play/options/` — درز نقي للاختبار.
 * جسم `detail` (404) يُصنَّف باسمه الحي، والتثبيت على
 * `video_id` قبل أي حلّ، والخصوصية/العمر/البث جدران
 * صادقة كما في ترويسة الملف.
 */
fun parseRutubePlayOptions(
    jsonText: String,
    videoId: String
): RutubeParseResult {
    val root = try {
        JSONObject(jsonText)
    } catch (_: Exception) {
        return RutubeParseResult.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    }
    val detail = root.optJSONObject("detail")
    if (detail != null) {
        val name = detail.optString("name")
        val type = detail.optString("type")
        return RutubeParseResult.Failed(
            if (type == "blocking_rule" ||
                name.startsWith("blocking_rule")
            ) {
                PlatformFailureKind.GEO_BLOCKED
            } else {
                PlatformFailureKind.NO_VIDEO_FOUND
            }
        )
    }
    if (!root.optString("video_id")
            .equals(videoId, ignoreCase = true)
    ) {
        return RutubeParseResult.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    }
    if (root.optBoolean("is_hidden", false) ||
        root.optJSONObject("acl_access")
            ?.optBoolean("allowed", true) == false
    ) {
        return RutubeParseResult.Failed(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
        )
    }
    if (root.optBoolean("is_adult", false)) {
        return RutubeParseResult.Failed(
            PlatformFailureKind.AGE_RESTRICTED
        )
    }
    val masterUrl = root.optJSONObject("video_balancer")
        ?.optString("m3u8")
        ?.takeIf { isRutubeMasterUrl(it) }
    val liveStreams = root.optJSONObject("live_streams")
    val isLive = root.optString("stream_type") == "broadcast" ||
        (liveStreams != null && liveStreams.length() > 0)
    if (masterUrl == null) {
        return RutubeParseResult.Failed(
            if (isLive) {
                PlatformFailureKind.LIVE_STREAM
            } else {
                PlatformFailureKind.NO_VIDEO_FOUND
            }
        )
    }
    if (!root.optBoolean("has_video", true)) {
        return RutubeParseResult.Failed(
            PlatformFailureKind.NO_VIDEO_FOUND
        )
    }
    return RutubeParseResult.Info(
        RutubePlayInfo(
            title = root.optString("title")
                .takeIf { it.isNotBlank() },
            author = root.optJSONObject("author")
                ?.optString("name")?.takeIf { it.isNotBlank() }
                ?.let { cleanChannelName(it) },
            thumbnailUrl = root.optString("thumbnail_url")
                .takeIf { it.startsWith("https://") },
            masterUrl = masterUrl
        )
    )
}

/**
 * خيارات الدرجات من القائمة الرئيسية — درز نقي. كل
 * ارتفاع مرة واحدة (تكرار شبكتي التوصيل الحي: الأولى
 * تبقى)، أبعاد مقاسة من `RESOLUTION`، وانتهاء الرابط
 * الموقّع من `expire` في رابط القائمة الرئيسية نفسه
 * فيُحفظ مع كل خيار للاستئناف. الحجم مجهول بصدق (-1):
 * عرض النطاق تقدير لا حجم ملف.
 */
fun parseRutubeMasterPlaylist(
    playlistText: String,
    masterUrl: String
): List<ResolvedMediaOption> {
    val expiresAtMs = extractMediaUrlExpiryMs(masterUrl) ?: 0L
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
                    height = height,
                    expiresAtMs = expiresAtMs
                )
            }
        }
    }
    return byHeight.entries
        .sortedByDescending { it.key }
        .map { it.value }
}

/** استخراج فيديو Rutube العام من واجهة مشغّله. */
fun extractRutubeVideo(url: String): PlatformMediaOutcome {
    if (isRutubePrivateVideoUrl(url)) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
        )
    }
    val videoId = extractRutubeVideoId(url)
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NOT_SINGLE_VIDEO
        )
    val fetch = fetchPlatformPage(
        "https://rutube.ru/api/play/options/$videoId/?format=json"
    )
    val info = when (fetch) {
        is PlatformFetch.NetworkError ->
            return PlatformMediaOutcome.Failed(
                PlatformFailureKind.NETWORK_FAILURE
            )
        is PlatformFetch.Body -> when {
            // جسم detail يصنّف الحجب/الغياب بصدق.
            fetch.code == 404 -> when (
                val parsed = parseRutubePlayOptions(fetch.text, videoId)
            ) {
                is RutubeParseResult.Failed ->
                    return PlatformMediaOutcome.Failed(parsed.kind)
                is RutubeParseResult.Info -> parsed.info
            }
            fetch.code == 401 || fetch.code == 403 ->
                return PlatformMediaOutcome.Failed(
                    PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
                )
            fetch.code !in 200..299 ->
                return PlatformMediaOutcome.Failed(
                    PlatformFailureKind.PLATFORM_BLOCKED
                )
            else -> when (
                val parsed = parseRutubePlayOptions(fetch.text, videoId)
            ) {
                is RutubeParseResult.Failed ->
                    return PlatformMediaOutcome.Failed(parsed.kind)
                is RutubeParseResult.Info -> parsed.info
            }
        }
    }
    // القائمة الرئيسية لدرجات مقاسة؛ تعذّر جلبها/تحليلها
    // لا يقتل استخراجاً أثبتته الواجهة — خيار واحد
    // بجودة مجهولة بصدق على القائمة نفسها (عامل HLS
    // يختار الدرجة بسقف الافتراضي) كما في Dailymotion.
    val masterFetch = fetchPlatformPage(info.masterUrl)
    val options = if (masterFetch is PlatformFetch.Body &&
        masterFetch.code in 200..299
    ) {
        parseRutubeMasterPlaylist(masterFetch.text, info.masterUrl)
    } else {
        emptyList()
    }
    return PlatformMediaOutcome.Resolved(
        options = options.ifEmpty {
            listOf(
                ResolvedMediaOption(
                    quality = FacebookVideoQuality.UNKNOWN,
                    url = info.masterUrl,
                    expiresAtMs =
                        extractMediaUrlExpiryMs(info.masterUrl) ?: 0L
                )
            )
        },
        title = info.title,
        author = info.author,
        thumbnailUrl = info.thumbnailUrl
    )
}
