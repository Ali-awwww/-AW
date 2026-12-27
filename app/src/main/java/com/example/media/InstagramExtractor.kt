package com.example.media

import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * v1.0.24 — مستخرج إنستغرام (خطة SnapTube §8 خطوة 4).
 *
 * نظيف الغرفة من السلوك الموثَّق في تحليل SnapTube
 * (ANALYSIS.md §2.2ج) مع فحص قواعد المحتوى
 * (`content_ruling`) قبل أي تنزيل، وروابط `ig.me`
 * القصيرة عبر حلّ إعادة التوجيه (خطوة 1). القناة
 * الوحيدة HTML الصفحة العامة — قناة `api/v1` المعلنة
 * سابقاً لم تكن موصولة أصلاً فحُذفت (الجولة 14،
 * تدقيق P3) بدل ادعاء دعم غير موجود.
 *
 * بلا تسجيل دخول ولا كوكيز ولا رموز: روابط عامة فقط.
 * رابط خاص/مقفل يرجع `InstagramFailureKind.LOGIN_WALL_OR_PRIVATE`
 * (لا يُطلب من المستخدم كلمة مرور أبداً)؛ والصيغة بلا
 * مفاتيح وسيطة تُصنَّف `PAGE_STRUCTURE_CHANGED`.
 *
 * لا تنزيل هنا — الاستخراج يعيد الخيارات فقط؛ والتنزيل
 * نفسه في `DownloadWorker` كما كان.
 */

/** أنواع فشل استخراج إنستغرام (رسائلها في `instagramFailureMessage`). */
enum class InstagramFailureKind {
    NOT_SINGLE_MEDIA,
    NO_MEDIA_FOUND,
    LOGIN_WALL_OR_PRIVATE,
    PAGE_STRUCTURE_CHANGED,
    NETWORK_FAILURE,
    INSTAGRAM_BLOCKED
}

/** رسائل الفشل العربية (نفس أسلوب `facebookFailureMessage` حرفياً). */
fun instagramFailureMessage(kind: InstagramFailureKind): String = when (kind) {
    InstagramFailureKind.NOT_SINGLE_MEDIA ->
        "الرابط ليس منشوراً واحداً — الصق رابط منشور (صورة أو فيديو) مباشرة"
    InstagramFailureKind.NO_MEDIA_FOUND ->
        "لم أجد وسائط في هذا المنشور — قد يكون محذوفاً أو غير متاح"
    InstagramFailureKind.LOGIN_WALL_OR_PRIVATE ->
        "هذا المنشور خاص أو يحتاج تسجيل دخول — التطبيق لا يطلب كلمة مرورك أبداً"
    InstagramFailureKind.PAGE_STRUCTURE_CHANGED ->
        "غيّرت إنستغرام شكل صفحتها — أعد فحص الرابط بعد تحديث التطبيق"
    InstagramFailureKind.NETWORK_FAILURE ->
        "تعذّر الاتصال بإنستغرام — تحقق من الإنترنت ثم أعد المحاولة"
    InstagramFailureKind.INSTAGRAM_BLOCKED ->
        "رفضت إنستغرام الطلب مؤقتاً — أعد المحاولة بعد قليل"
}

/** هل يعرض فحص إعادة المحاولة بعد هذا الفشل؟ (شبكة/رفض فقط). */
fun instagramFailureShowsRecheck(kind: InstagramFailureKind): Boolean = when (kind) {
    InstagramFailureKind.NETWORK_FAILURE,
    InstagramFailureKind.INSTAGRAM_BLOCKED -> true
    else -> false
}

/** نتيجة استخراج إنستغرام: خيارات أو فشل مصنَّف. */
sealed class InstagramPageOutcome {
    data class Resolved(val options: List<ResolvedMediaOption>, val title: String?, val channel: String? = null, val thumbnailUrl: String? = null) : InstagramPageOutcome()
    data class Failed(val kind: InstagramFailureKind) : InstagramPageOutcome()
}

private const val INSTAGRAM_FETCH_TIMEOUT_MS: Long = 10_000
private const val INSTAGRAM_BODY_CAP_BYTES: Int = 2 * 1024 * 1024

private val INSTAGRAM_VIDEO_URL_REGEX =
    Regex(""""video_url"\s*:\s*"((?:[^"\\]|\\.)*)"""")
private val INSTAGRAM_DISPLAY_URL_REGEX =
    Regex(""""display_url"\s*:\s*"((?:[^"\\]|\\.)*)"""")
/**
 * الجولة 18 (تحقق حي 2026-12-13) — شكل Polaris الحالي
 * لصفحة المنشور العامة بلا تسجيل: لا `video_url` ولا
 * `display_url` أصلاً؛ الفيديو في `video_versions`
 * (إدخالات type/url لدرجات الوسيط نفسه — نأخذ الأول
 * ولا ندّعي درجة من رقم type) والصورة في `display_uri`.
 * كان الاستخراج يفشل «غيّرت شكل صفحتها» على منشور عام
 * سليم. الشكلان القديم والجديد معاً، والقديم أولاً.
 */
private val INSTAGRAM_VIDEO_VERSIONS_REGEX =
    Regex(""""video_versions"\s*:\s*\[\s*\{[^{}]*?"url"\s*:\s*"((?:[^"\\]|\\.)*)"""")
private val INSTAGRAM_DISPLAY_URI_REGEX =
    Regex(""""display_uri"\s*:\s*"((?:[^"\\]|\\.)*)"""")
private val INSTAGRAM_CONTENT_RULING_REGEX =
    Regex(""""content_ruling"\s*:\s*\{\s*"is_allowed_for_public"\s*:\s*(true|false)""")

/**
 * الجولة 15 (تدقيق P2) — shortcode المنشور من رابطه
 * (`/p/<code>/` أو `/reel/<code>/` أو `/reels/<code>/`
 * أو `/tv/<code>/`، وقد يسبقه اسم المستخدم). null لغير
 * المنشورات (روابط قصيرة/ملفات شخصية) — عندها لا تثبيت
 * ممكناً ويبقى السلوك القديم موثقاً كحدّ صادق.
 */
fun instagramShortcodeFromUrl(url: String): String? {
    val segments = extractUrlPath(url).split('/').filter { it.isNotEmpty() }
    for (i in segments.indices) {
        if (segments[i] in setOf("p", "reel", "reels", "tv") &&
            i + 1 < segments.size
        ) {
            return segments[i + 1].takeIf {
                it.length >= 5 && it.all { c ->
                    c.isLetterOrDigit() || c == '-' || c == '_'
                }
            }
        }
    }
    return null
}

private val INSTAGRAM_SHORTCODE_MARKER_REGEX =
    Regex(""""shortcode"\s*:\s*"([A-Za-z0-9_-]{5,})"""")

/** علامات ملكية الوسائط: shortcode كل منشور في الصفحة. */
private fun instagramOwnerMarkers(
    html: String,
    wantedShortcode: String?
): List<Pair<Int, String>> {
    val markers = INSTAGRAM_SHORTCODE_MARKER_REGEX.findAll(html)
        .map { it.range.first to it.groupValues[1] }.toMutableList()
    // شكل آخر يحمل المنشور المطلوب بمفتاح "code" وحده —
    // نطابق المطلوب حرفياً فقط حتى لا تلتقط علامات غريبة.
    if (!wantedShortcode.isNullOrBlank()) {
        Regex(""""code"\s*:\s*"""" + Regex.escape(wantedShortcode) + "\"")
            .findAll(html)
            .forEach { markers += it.range.first to wantedShortcode }
    }
    return markers
}

/**
 * جلب صفحة منشور إنستغرام بطلب متصفح كامل (نفس ترويسات
 * استخراج فيسبوك — وكيل سطح مكتب + `sec-fetch-*`).
 * ردّ غير ناجح → `Blocked`؛ استثناء → `NetworkError`.
 */
private sealed class InstagramFetch {
    data class Html(val html: String) : InstagramFetch()
    object Blocked : InstagramFetch()
    object NetworkError : InstagramFetch()
}

private fun fetchInstagramPage(url: String): InstagramFetch {
    return try {
        val client = OkHttpClient.Builder()
            .connectTimeout(INSTAGRAM_FETCH_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(INSTAGRAM_FETCH_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .callTimeout(INSTAGRAM_FETCH_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .followRedirects(true)
            .build()
        val requestBuilder = Request.Builder().url(url)
        for ((name, value) in browserRequestHeaders()) {
            requestBuilder.header(name, value)
        }
        val response = client.newCall(requestBuilder.get().build()).execute()
        try {
            if (!response.isSuccessful) return InstagramFetch.Blocked
            val stream = response.body?.byteStream() ?: return InstagramFetch.Blocked
            val capped = stream.use { readCappedBytes(it, INSTAGRAM_BODY_CAP_BYTES) }
            InstagramFetch.Html(String(capped, Charsets.UTF_8))
        } finally {
            response.close()
        }
    } catch (_: Exception) {
        InstagramFetch.NetworkError
    }
}

/**
 * البند 1119 — تطابقات مثبَّتة على كائن shortcode المطلوب
 * وحده: أقرب علامة ملكية سابقة هي مالكه (أو لاحقة
 * قريبة عند غياب سابقة)؛
 * علامة مقترح لا تحجب المطلوب ولا تتجاوز حجبه. بلا
 * shortcode أو بلا أي علامات في الصفحة يبقى السلوك القديم
 * (كل التطابقات) — صفحة دخول بلا علامات تُصنَّف كما كانت؛
 * أما بوجود علامات فغير المثبَّت للمطلوب يُتجاهل.
 */
private fun instagramPinnedMatches(
    html: String,
    regex: Regex,
    shortcode: String?
): List<MatchResult> {
    val matches = regex.findAll(html).toList()
    if (shortcode.isNullOrBlank() || matches.isEmpty()) return matches
    val markers = instagramOwnerMarkers(html, shortcode)
    if (markers.isEmpty()) return matches
    return matches.filter { match ->
        val pos = match.range.first
        // كتثبيت الوسائط: أقرب علامة سابقة هي المالك
        // (علامة المنشور التالي قد تكون أقرب مسافةً
        // لعلامة آخر المنشور الحالي فتسرقها)؛ وبلا سابقة
        // فأقرب لاحقة قريبة (shortcode بعد العلامة في
        // كائنها).
        val owner = markers
            .filter { it.first <= pos && pos - it.first <= 20_000 }
            .maxByOrNull { it.first }?.second
            ?: markers
                .filter { it.first > pos && it.first - pos <= 1_500 }
                .minByOrNull { it.first }?.second
        owner == shortcode
    }
}

/**
 * فحص قواعد المحتوى (`content_ruling.is_allowed_for_public`):
 * false صراحة → خاص/مقفل؛ غائب أو true → يُسمَح بالمتابعة.
 * مثبَّت على shortcode المطلوب متى عُرف (البند 1119).
 */
fun instagramContentAllowed(
    html: String,
    shortcode: String? = null
): Boolean {
    val pinned = instagramPinnedMatches(
        html, INSTAGRAM_CONTENT_RULING_REGEX, shortcode
    )
    if (pinned.isEmpty()) return true
    // بلا تثبيت ممكن يبقى أول تطابق هو الحكم كما كان؛
    // وبالتثبيت أي false للمطلوب نفسه يحجب.
    val pinning = !shortcode.isNullOrBlank() &&
        instagramOwnerMarkers(html, shortcode).isNotEmpty()
    return if (pinning) {
        pinned.none { it.groupValues[1] == "false" }
    } else {
        pinned.first().groupValues[1] == "true"
    }
}

/**
 * عنوان المنشور من `og:title` أو `<title>`؛ null عند
 * الغياب. الجولة 21 (حزمة B): صيغة og الحية
 * «<حساب> on Instagram: "<نص>"» — البادئة ليست من
 * العنوان فتُجرَّد وعلامتا الاقتباس حول النص.
 */
fun instagramTitle(html: String): String? {
    val raw = extractPageTitle(html) ?: return null
    val stripped = raw.replace(
        Regex("""^.+? on Instagram:\s*"""), ""
    ).trim().trim('"', '“', '”').trim()
    return stripped.takeIf { it.isNotBlank() } ?: raw
}

/**
 * خيارات الوسائط من HTML الصفحة: `video_url` أولاً (فيديو
 * بلا صوت منفصل هنا — إنستغرام تقدّمي)، ثم `display_url`
 * (صورة) إن لم يوجد فيديو. بلا أيهما → قائمة فارغة.
 *
 * الجولة 15: التطابقات مثبَّتة بـshortcode المنشور
 * المطلوب متى عُرف — أول `video_url` في الصفحة قد يكون
 * لمنشور مقترح. وسائط مملوكة لغير المطلوب وحدها تُستبعد
 * كلها (قائمة فارغة → فشل صادق) بدل تنزيل منشور آخر.
 */
/**
 * الجولة 18 — صيغ أبعاد الوسيط في بيانات إنستغرام:
 * كائن `dimensions` (بأي ترتيب) أو `original_width`/
 * `original_height` أو `video_width`/`video_height`.
 * لا `width`/`height` عارية هنا — تلك في إنستغرام
 * لمرشحات الصورة المصغرة فقد تسرق أبعاد الغلاف.
 */
private val INSTAGRAM_DIMENSION_PATTERNS: List<Triple<Regex, Int, Int>> =
    listOf(
        Triple(
            Regex(
                """"dimensions"\s*:\s*\{[^{}]*?"height"\s*:\s*(\d+)[^{}]*?"width"\s*:\s*(\d+)"""
            ), 2, 1
        ),
        Triple(
            Regex(
                """"dimensions"\s*:\s*\{[^{}]*?"width"\s*:\s*(\d+)[^{}]*?"height"\s*:\s*(\d+)"""
            ), 1, 2
        ),
        Triple(
            Regex(
                """"original_width"\s*:\s*(\d+)\s*,\s*"original_height"\s*:\s*(\d+)"""
            ), 1, 2
        ),
        Triple(
            Regex(
                """"original_height"\s*:\s*(\d+)\s*,\s*"original_width"\s*:\s*(\d+)"""
            ), 2, 1
        ),
        Triple(
            Regex(
                """"video_width"\s*:\s*(\d+)\s*,\s*"video_height"\s*:\s*(\d+)"""
            ), 1, 2
        ),
        Triple(
            Regex(
                """"video_height"\s*:\s*(\d+)\s*,\s*"video_width"\s*:\s*(\d+)"""
            ), 2, 1
        )
    )

fun extractInstagramMediaOptions(
    html: String,
    shortcode: String? = null
): List<ResolvedMediaOption> {
    val markers = instagramOwnerMarkers(html, shortcode)
    // الجولة 16: كاروسيل بعدة وسائط مثبَّتة للمنشور نفسه
    // خيارات مميزة بتسمية لا أول وسيط صامتاً؛ بلا تثبيت
    // (لا shortcode/علامات) الأول فقط حتى لا تدخل وسائط
    // مقترحة.
    // الجولة 18: أبعاد كل وسيط من بياناته هو (dimensions/
    // original_*) فتُسمّى «720×1280» كما قِيست؛ أبعاد
    // og:video احتياط للفيديو الوحيد فقط لأنها تصف
    // المنشور لا كل وسيط كاروسيل، وغياب الأبعاد كلها
    // UNKNOWN «الملف الأصلي» — لا HD/SD مدّعاة أبداً.
    val pinned = !shortcode.isNullOrBlank() && markers.isNotEmpty()
    fun pinnedMatches(regex: Regex): List<Pair<MatchResult, String>> {
        val matches = pinMatchesToOwner(
            regex.findAll(html).toList(),
            markers, shortcode, precedingWindow = 20_000
        )
        val seen = mutableSetOf<String>()
        val pairs = matches.mapNotNull { match ->
            val url = match.groupValues.getOrNull(1)
                ?.let { raw -> unescapeFacebookJsonString(raw) }
                ?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            if (!seen.add(url)) null else match to url
        }
        return if (pinned) pairs else pairs.take(1)
    }
    // حدود المنطقة بين روابط الوسائط نفسها: وسيط
    // كاروسيل بلا أبعاد لا يسرق أبعاد سابقه.
    fun dimensionsOf(
        matches: List<Pair<MatchResult, String>>,
        index: Int
    ): MeasuredDimensions? {
        val match = matches[index].first
        return measuredDimensionsNear(
            html, match.range.first, match.range.last,
            INSTAGRAM_DIMENSION_PATTERNS,
            regionStart = if (index > 0) {
                matches[index - 1].first.range.last + 1
            } else {
                0
            },
            regionEnd = if (index + 1 < matches.size) {
                matches[index + 1].first.range.first - 1
            } else {
                Int.MAX_VALUE
            }
        )
    }
    val videoMatches = pinnedMatches(INSTAGRAM_VIDEO_URL_REGEX)
        .ifEmpty { pinnedMatches(INSTAGRAM_VIDEO_VERSIONS_REGEX) }
    // الجولة 34 (حزمة B): كاروسيل مختلط مثبَّت للمنشور
    // نفسه كان يرجع بالفيديوهات فقط وتختفي صوره صامتاً.
    // الصور المثبَّتة تُدمج مع الفيديوهات بترتيب ظهورها
    // وتسمية واضحة، بعد استبعاد غلاف كل فيديو: أقرب
    // display سابقة له هي غلافه (display_url/display_uri
    // تسبق رابط الفيديو في كائنه)، فإن لم توجد سابقة
    // وكانت الصور بعدد الفيديوهات أو أقل فأقرب لاحقة
    // غلافه — فيديو وحيد بغلافه يبقى خياراً واحداً كما
    // كان، وما زاد عن الأغلفة صور كاروسيل حقيقية.
    // بلا تثبيت يبقى السلوك القديم (الأول فقط، فيديو
    // قبل صورة) حتى لا تدخل وسائط مقترحة.
    if (pinned && videoMatches.isNotEmpty()) {
        val displayMatches = (
            pinnedMatches(INSTAGRAM_DISPLAY_URL_REGEX) +
                pinnedMatches(INSTAGRAM_DISPLAY_URI_REGEX)
            )
            .distinctBy { it.second }
            .sortedBy { it.first.range.first }
        if (displayMatches.isNotEmpty()) {
            val posters = mutableSetOf<String>()
            for ((videoMatch, _) in videoMatches) {
                val preceding = displayMatches
                    .filter {
                        it.second !in posters &&
                            it.first.range.first <
                            videoMatch.range.first
                    }
                    .maxByOrNull { it.first.range.first }
                val poster = preceding ?: if (
                    displayMatches.size <= videoMatches.size
                ) {
                    displayMatches
                        .filter { it.second !in posters }
                        .minByOrNull {
                            kotlin.math.abs(
                                it.first.range.first -
                                    videoMatch.range.first
                            )
                        }
                } else {
                    null
                }
                poster?.let { posters += it.second }
            }
            val imageMatches = displayMatches
                .filter { it.second !in posters }
            if (imageMatches.isNotEmpty()) {
                data class Entry(
                    val match: MatchResult,
                    val url: String,
                    val isVideo: Boolean
                )
                val entries = (
                    videoMatches.map { Entry(it.first, it.second, true) } +
                        imageMatches.map {
                            Entry(it.first, it.second, false)
                        }
                    ).sortedBy { it.match.range.first }
                val anchors = entries.map { it.match to it.url }
                var videoIndex = 0
                var imageIndex = 0
                return entries.mapIndexed { index, entry ->
                    val dimensions = dimensionsOf(anchors, index)
                    ResolvedMediaOption(
                        quality = if (entry.isVideo) {
                            qualityForMeasuredDimensions(dimensions)
                        } else {
                            FacebookVideoQuality.UNKNOWN
                        },
                        url = entry.url,
                        expiresAtMs =
                            extractMediaUrlExpiryMs(entry.url) ?: 0L,
                        label = if (entry.isVideo) {
                            "فيديو ${++videoIndex}"
                        } else {
                            "صورة ${++imageIndex}"
                        },
                        width = dimensions?.width ?: 0,
                        height = dimensions?.height ?: 0
                    )
                }
            }
        }
    }
    if (videoMatches.isNotEmpty()) {
        val ogDimensions =
            if (videoMatches.size == 1) ogVideoDimensions(html) else null
        // شكل Polaris: original_* بعيدة عن video_versions
        // (مرشحات صورة ضخمة بينهما) لكنها وحيدة في
        // الصفحة كلها — للفيديو الوحيد هي أبعاده هو.
        val uniqueDimensions = if (videoMatches.size == 1) {
            val all = INSTAGRAM_DIMENSION_PATTERNS.flatMap {
                (regex, widthGroup, heightGroup) ->
                regex.findAll(html).mapNotNull { match ->
                    val width = match.groupValues.getOrNull(widthGroup)
                        ?.toIntOrNull()
                    val height = match.groupValues.getOrNull(heightGroup)
                        ?.toIntOrNull()
                    if (width != null && height != null &&
                        width in 16..16384 && height in 16..16384
                    ) {
                        MeasuredDimensions(width, height)
                    } else {
                        null
                    }
                }
            }.distinct()
            all.singleOrNull()
        } else {
            null
        }
        return videoMatches.mapIndexed { index, (match, url) ->
            val dimensions = dimensionsOf(videoMatches, index)
                ?: uniqueDimensions ?: ogDimensions
            ResolvedMediaOption(
                qualityForMeasuredDimensions(dimensions), url,
                expiresAtMs = extractMediaUrlExpiryMs(url) ?: 0L,
                label = if (videoMatches.size > 1) {
                    "فيديو ${index + 1}"
                } else {
                    null
                },
                width = dimensions?.width ?: 0,
                height = dimensions?.height ?: 0
            )
        }
    }
    val displayMatches = pinnedMatches(INSTAGRAM_DISPLAY_URL_REGEX)
        .ifEmpty { pinnedMatches(INSTAGRAM_DISPLAY_URI_REGEX) }
    return displayMatches.mapIndexed { index, (match, url) ->
        val dimensions = dimensionsOf(displayMatches, index)
        ResolvedMediaOption(
            FacebookVideoQuality.UNKNOWN, url,
            expiresAtMs = extractMediaUrlExpiryMs(url) ?: 0L,
            label = if (displayMatches.size > 1) {
                "صورة ${index + 1}"
            } else {
                null
            },
            width = dimensions?.width ?: 0,
            height = dimensions?.height ?: 0
        )
    }
}

/**
 * جدار دخول/حساب خاص بردّ 200 (تدقيق P2: كان يُصنَّف
 * «غيّرت شكل صفحتها»). علامات قوية فقط — روابط تسجيل
 * الدخول في تذييل الصفحات العامة لا تُحسَب.
 */
fun looksLikeInstagramLoginWall(
    html: String,
    shortcode: String? = null
): Boolean {
    // البند 1119: is_private مثبَّتة على المطلوب — حساب
    // مقترح خاص لا يجعل المنشور العام جدار دخول.
    if (instagramPinnedMatches(
            html,
            Regex(""""is_private"\s*:\s*true"""),
            shortcode
        ).isNotEmpty()
    ) {
        return true
    }
    if (html.contains("id=\"loginForm\"")) return true
    val title = instagramTitle(html)?.lowercase().orEmpty()
    return title.contains("login") && title.contains("instagram") ||
        title.contains("log in") && title.contains("instagram")
}

/** تصنيف HTML صفحة إنستغرام: خيارات أو فشل مصنَّف. */
fun instagramPageOutcome(
    html: String,
    shortcode: String? = null
): InstagramPageOutcome {
    if (!instagramContentAllowed(html, shortcode)) {
        return InstagramPageOutcome.Failed(InstagramFailureKind.LOGIN_WALL_OR_PRIVATE)
    }
    val options = extractInstagramMediaOptions(html, shortcode)
    if (options.isNotEmpty()) {
        return InstagramPageOutcome.Resolved(options, instagramTitle(html), extractInstagramChannelName(html), extractOgMeta(html, "image"))
    }
    // وسائط موجودة لكنها لمنشورات أخرى لا للمطلوب — لا
    // ننزّل مقترحاً ولا ندّعي تغيّر بنية: المطلوب غير موجود.
    if (!shortcode.isNullOrBlank() &&
        extractInstagramMediaOptions(html).isNotEmpty()
    ) {
        return InstagramPageOutcome.Failed(InstagramFailureKind.NO_MEDIA_FOUND)
    }
    if (looksLikeInstagramLoginWall(html, shortcode)) {
        return InstagramPageOutcome.Failed(InstagramFailureKind.LOGIN_WALL_OR_PRIVATE)
    }
    val title = instagramTitle(html)
    if (title != null && title.isNotBlank()) {
        return InstagramPageOutcome.Failed(InstagramFailureKind.PAGE_STRUCTURE_CHANGED)
    }
    return InstagramPageOutcome.Failed(InstagramFailureKind.NO_MEDIA_FOUND)
}

/**
 * الاستخراج الكامل لرابط منشور إنستغرام: جلب HTML ثم
 * تصنيف. بلا إعادة محاولة بصيغة بديلة — GraphQL
 * و`api/v1` تتطلب رموزاً لا نملكها؛ HTML العامة هي
 * القناة المتاحة الوحيدة.
 */
fun extractInstagramMedia(url: String): InstagramPageOutcome {
    val normalized = url.trim()
    return when (val fetch = fetchInstagramPage(normalized)) {
        is InstagramFetch.NetworkError ->
            InstagramPageOutcome.Failed(InstagramFailureKind.NETWORK_FAILURE)
        is InstagramFetch.Blocked ->
            InstagramPageOutcome.Failed(InstagramFailureKind.INSTAGRAM_BLOCKED)
        is InstagramFetch.Html ->
            instagramPageOutcome(fetch.html, instagramShortcodeFromUrl(normalized))
    }
}
