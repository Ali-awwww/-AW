package com.example.media

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * v1.0.24 — مستخرج إنستغرام (خطة SnapTube §8 خطوة 4).
 *
 * نظيف الغرفة من السلوك الموثَّق في تحليل SnapTube
 * (ANALYSIS.md §2.2ج): إنستغرام GraphQL أولاً ثم نقاط
 * `api/v1/...`، مع فحص قواعد المحتوى (`content_ruling`)
 * قبل أي تنزيل، وتوحيد `/p/` إلى `/tv/` في الروابط، وروابط
 * `ig.me` القصيرة عبر حلّ إعادة التوجيه (خطوة 1).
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

private val INSTAGRAM_SHORTCODE_REGEX =
    Regex("""https?://(?:www\.)?instagram\.com/(?:p|reel|reels|tv)/([A-Za-z0-9_-]+)/?""")
private val INSTAGRAM_VIDEO_URL_REGEX =
    Regex(""""video_url"\s*:\s*"((?:[^"\\]|\\.)*)"""")
private val INSTAGRAM_DISPLAY_URL_REGEX =
    Regex(""""display_url"\s*:\s*"((?:[^"\\]|\\.)*)"""")
private val INSTAGRAM_CONTENT_RULING_REGEX =
    Regex(""""content_ruling"\s*:\s*\{\s*"is_allowed_for_public"\s*:\s*(true|false)""")

/** معرّف إنستغرام الرقمي من رابط منشور؛ null لغير روابط المنشورات. */
fun instagramPostMediaId(url: String): Long? = instagramMediaIdFromUrl(url)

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
 */
fun extractInstagramMediaOptions(html: String): List<ResolvedMediaOption> {
    val videoUrl = INSTAGRAM_VIDEO_URL_REGEX.find(html)?.groupValues?.getOrNull(1)
    if (videoUrl != null) {
        val url = unescapeFacebookJsonString(videoUrl)
        if (url.isNotBlank()) {
            return listOf(
                ResolvedMediaOption(
                    FacebookVideoQuality.HD, url,
                    expiresAtMs = extractMediaUrlExpiryMs(url) ?: 0L
                )
            )
        }
    }
    val displayUrl = INSTAGRAM_DISPLAY_URL_REGEX.find(html)?.groupValues?.getOrNull(1)
    if (displayUrl != null) {
        val url = unescapeFacebookJsonString(displayUrl)
        if (url.isNotBlank()) {
            return listOf(
                ResolvedMediaOption(
                    FacebookVideoQuality.SD, url,
                    expiresAtMs = extractMediaUrlExpiryMs(url) ?: 0L
                )
            )
        }
    }
    return emptyList()
}

/** تصنيف HTML صفحة إنستغرام: خيارات أو فشل مصنَّف. */
fun instagramPageOutcome(html: String): InstagramPageOutcome {
    if (!instagramContentAllowed(html)) {
        return InstagramPageOutcome.Failed(InstagramFailureKind.LOGIN_WALL_OR_PRIVATE)
    }
    val options = extractInstagramMediaOptions(html)
    if (options.isNotEmpty()) {
        return InstagramPageOutcome.Resolved(options, instagramTitle(html), extractInstagramChannelName(html), extractOgMeta(html, "image"))
    }
    val title = instagramTitle(html)
    if (title != null && title.isNotBlank()) {
        return InstagramPageOutcome.Failed(InstagramFailureKind.PAGE_STRUCTURE_CHANGED)
    }
    return InstagramPageOutcome.Failed(InstagramFailureKind.NO_MEDIA_FOUND)
}

/**
 * الاستخراج الكامل لرابط منشور إنستغرام: جلب HTML ثم
 * تصنيف. بلا إعادة محاولة بصيغة بديلة — إنستغرام لا
 * صيغ بديلة له هنا (خطوة 4: GraphQL/`api/v1` تتطلب
 * رموزاً لا نملكها؛ HTML العامة هي القناة المتاحة).
 */
fun extractInstagramMedia(url: String): InstagramPageOutcome {
    val normalized = url.trim()
    return when (val fetch = fetchInstagramPage(normalized)) {
        is InstagramFetch.NetworkError ->
            InstagramPageOutcome.Failed(InstagramFailureKind.NETWORK_FAILURE)
        is InstagramFetch.Blocked ->
            InstagramPageOutcome.Failed(InstagramFailureKind.INSTAGRAM_BLOCKED)
        is InstagramFetch.Html -> instagramPageOutcome(fetch.html)
    }
}

/**
 * `__a=1` نقطة `api/v1/media/{id}/info/` — بلا رموز
 * ولا كوكيز؛ تُستخدم عند توفر معرّف رقمي للمنشور.
 * (قناة SnapTube الثانية `api/v1/...` — نفس الاستخدام
 * العام بلا مصادقة؛ تُرجَع `null` عند أي فشل، فيسقط
 * المتصل إلى HTML الصفحة.)
 */
fun fetchInstagramMediaInfoJson(mediaId: Long): JSONObject? {
    return try {
        val client = OkHttpClient.Builder()
            .connectTimeout(INSTAGRAM_FETCH_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(INSTAGRAM_FETCH_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .callTimeout(INSTAGRAM_FETCH_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .followRedirects(true)
            .build()
        val requestBuilder = Request.Builder()
            .url("https://www.instagram.com/api/v1/media/$mediaId/info/")
        for ((name, value) in browserRequestHeaders()) {
            requestBuilder.header(name, value)
        }
        val response = client.newCall(requestBuilder.get().build()).execute()
        try {
            if (!response.isSuccessful) return null
            val body = response.body?.string() ?: return null
            JSONObject(body)
        } finally {
            response.close()
        }
    } catch (_: Exception) {
        null
    }
}
