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
 * فحص قواعد المحتوى (`content_ruling.is_allowed_for_public`):
 * false صراحة → خاص/مقفل؛ غائب أو true → يُسمَح بالمتابعة.
 */
fun instagramContentAllowed(html: String): Boolean {
    val match = INSTAGRAM_CONTENT_RULING_REGEX.find(html) ?: return true
    return match.groupValues[1] == "true"
}

/** عنوان المنشور من `og:title` أو `<title>`؛ null عند الغياب. */
fun instagramTitle(html: String): String? = extractPageTitle(html)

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
fun extractInstagramMediaOptions(
    html: String,
    shortcode: String? = null
): List<ResolvedMediaOption> {
    val markers = instagramOwnerMarkers(html, shortcode)
    // الجولة 16: كاروسيل بعدة وسائط مثبَّتة للمنشور نفسه
    // خيارات مميزة بتسمية لا أول وسيط صامتاً؛ بلا تثبيت
    // (لا shortcode/علامات) الأول فقط حتى لا تدخل وسائط
    // مقترحة. الدرجة من أبعاد og:video المقاسة أو
    // UNKNOWN — لا HD/SD مدّعاة (حدّ الجولة 15 الصادق).
    val pinned = !shortcode.isNullOrBlank() && markers.isNotEmpty()
    fun pinnedUrls(regex: Regex): List<String> {
        val matches = pinMatchesToOwner(
            regex.findAll(html).toList(),
            markers, shortcode, precedingWindow = 20_000
        )
        val urls = matches.mapNotNull {
            it.groupValues.getOrNull(1)
                ?.let { raw -> unescapeFacebookJsonString(raw) }
                ?.takeIf { url -> url.isNotBlank() }
        }.distinct()
        return if (pinned) urls else urls.take(1)
    }
    val ogWidth = extractOgMeta(html, "video:width")?.toIntOrNull() ?: 0
    val ogHeight = extractOgMeta(html, "video:height")?.toIntOrNull() ?: 0
    val videoQuality = qualityForMeasuredHeight(minOf(ogWidth, ogHeight))
    val videoUrls = pinnedUrls(INSTAGRAM_VIDEO_URL_REGEX)
    if (videoUrls.isNotEmpty()) {
        return videoUrls.mapIndexed { index, url ->
            ResolvedMediaOption(
                videoQuality, url,
                expiresAtMs = extractMediaUrlExpiryMs(url) ?: 0L,
                label = if (videoUrls.size > 1) {
                    "فيديو ${index + 1}"
                } else {
                    null
                }
            )
        }
    }
    val displayUrls = pinnedUrls(INSTAGRAM_DISPLAY_URL_REGEX)
    return displayUrls.mapIndexed { index, url ->
        ResolvedMediaOption(
            FacebookVideoQuality.UNKNOWN, url,
            expiresAtMs = extractMediaUrlExpiryMs(url) ?: 0L,
            label = if (displayUrls.size > 1) {
                "صورة ${index + 1}"
            } else {
                null
            }
        )
    }
}

/**
 * جدار دخول/حساب خاص بردّ 200 (تدقيق P2: كان يُصنَّف
 * «غيّرت شكل صفحتها»). علامات قوية فقط — روابط تسجيل
 * الدخول في تذييل الصفحات العامة لا تُحسَب.
 */
fun looksLikeInstagramLoginWall(html: String): Boolean {
    if (Regex(""""is_private"\s*:\s*true""").containsMatchIn(html)) return true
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
    if (!instagramContentAllowed(html)) {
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
    if (looksLikeInstagramLoginWall(html)) {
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
