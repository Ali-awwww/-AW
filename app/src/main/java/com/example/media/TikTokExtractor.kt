package com.example.media

import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * v1.0.24 — مستخرج تيك توك (خطة SnapTube §8 خطوة 4).
 *
 * نظيف الغرفة من السلوك الموثَّق في تحليل SnapTube
 * (ANALYSIS.md §2.2د): مستخرج تيك توك 49 سطراً يفوّض
 * إلى محرك — هنا المحرك هو HTML الصفحة العامة نفسها
 * (بلا محرك خارجي ولا خدمة طرف ثالث): مفاتيح
 * `playAddr`/`downloadAddr` و`playAddr` في بيانات
 * `SIGI_STATE`، مع حلّ روابط `tt.site` القصيرة عبر حلّ
 * إعادة التوجيه (خطوة 1) قبل أي تصنيف.
 *
 * بلا تسجيل دخول ولا كوكيز ولا رموز: روابط عامة فقط.
 * رابط خاص/مقفل يرجع `TikTokFailureKind.LOGIN_WALL_OR_PRIVATE`
 * (لا يُطلب من المستخدم كلمة مرور أبداً).
 *
 * لا تنزيل هنا — الاستخراج يعيد الخيارات فقط؛ والتنزيل
 * نفسه في `DownloadWorker` كما كان.
 */

/** أنواع فشل استخراج تيك توك (رسائلها في `tikTokFailureMessage`). */
enum class TikTokFailureKind {
    NOT_SINGLE_VIDEO,
    NO_VIDEO_FOUND,
    LOGIN_WALL_OR_PRIVATE,
    PAGE_STRUCTURE_CHANGED,
    NETWORK_FAILURE,
    TIKTOK_BLOCKED
}

/** رسائل الفشل العربية (نفس أسلوب `facebookFailureMessage` حرفياً). */
fun tikTokFailureMessage(kind: TikTokFailureKind): String = when (kind) {
    TikTokFailureKind.NOT_SINGLE_VIDEO ->
        "الرابط ليس فيديو تيك توك واحداً — الصق رابط فيديو مباشرة"
    TikTokFailureKind.NO_VIDEO_FOUND ->
        "لم أجد فيديو في هذه الصفحة — قد يكون محذوفاً أو غير متاح"
    TikTokFailureKind.LOGIN_WALL_OR_PRIVATE ->
        "هذا الفيديو خاص أو يحتاج تسجيل دخول — التطبيق لا يطلب كلمة مرورك أبداً"
    TikTokFailureKind.PAGE_STRUCTURE_CHANGED ->
        "غيّر تيك توك شكل صفحته — أعد فحص الرابط بعد تحديث التطبيق"
    TikTokFailureKind.NETWORK_FAILURE ->
        "تعذّر الاتصال بتيك توك — تحقق من الإنترنت ثم أعد المحاولة"
    TikTokFailureKind.TIKTOK_BLOCKED ->
        "رفض تيك توك الطلب مؤقتاً — أعد المحاولة بعد قليل"
}

/** هل يعرض فحص إعادة المحاولة بعد هذا الفشل؟ (شبكة/رفض فقط). */
fun tikTokFailureShowsRecheck(kind: TikTokFailureKind): Boolean = when (kind) {
    TikTokFailureKind.NETWORK_FAILURE,
    TikTokFailureKind.TIKTOK_BLOCKED -> true
    else -> false
}

/** نتيجة استخراج تيك توك: خيارات أو فشل مصنَّف. */
sealed class TikTokPageOutcome {
    data class Resolved(val options: List<ResolvedMediaOption>, val title: String?, val channel: String? = null, val thumbnailUrl: String? = null) : TikTokPageOutcome()
    data class Failed(val kind: TikTokFailureKind) : TikTokPageOutcome()
}

private const val TIKTOK_FETCH_TIMEOUT_MS: Long = 10_000
private const val TIKTOK_BODY_CAP_BYTES: Int = 2 * 1024 * 1024

private val TIKTOK_PLAY_ADDR_REGEX =
    Regex(""""playAddr"\s*:\s*"((?:[^"\\]|\\.)*)"""")
private val TIKTOK_DOWNLOAD_ADDR_REGEX =
    Regex(""""downloadAddr"\s*:\s*"((?:[^"\\]|\\.)*)"""")

/**
 * الجولة 15 (تدقيق P2) — معرّف فيديو تيك توك من رابطه
 * (`/@user/video/<id>`). null للروابط القصيرة وغيرها —
 * عندها لا تثبيت ممكناً ويبقى السلوك القديم حدّاً صادقاً.
 */
fun tikTokVideoIdFromUrl(url: String): String? {
    val segments = extractUrlPath(url).split('/').filter { it.isNotEmpty() }
    for (i in segments.indices) {
        if (segments[i] == "video" && i + 1 < segments.size) {
            return segments[i + 1].takeIf {
                it.length >= 10 && it.all { c -> c.isDigit() }
            }
        }
    }
    return null
}

private val TIKTOK_ITEM_STRUCT_MARKER_REGEX =
    Regex(""""itemStruct"\s*:\s*\{\s*"id"\s*:\s*"(\d+)"""")
private val TIKTOK_ITEM_MODULE_MARKER_REGEX =
    Regex(""""ItemModule"\s*:\s*\{\s*"(\d+)"""")

/** علامات ملكية الفيديوهات في بيانات الصفحة المضمّنة. */
private fun tikTokOwnerMarkers(
    html: String,
    wantedId: String?
): List<Pair<Int, String>> {
    val markers = mutableListOf<Pair<Int, String>>()
    TIKTOK_ITEM_STRUCT_MARKER_REGEX.findAll(html)
        .forEach { markers += it.range.first to it.groupValues[1] }
    TIKTOK_ITEM_MODULE_MARKER_REGEX.findAll(html)
        .forEach { markers += it.range.first to it.groupValues[1] }
    // مفاتيح ItemModule اللاحقة: `"<id>":{"id":"<id>",...}`
    // للمقترحات — نلتقط أي معرّف طويل بصيغة مفتاح كائن.
    Regex(""""(\d{15,})"\s*:\s*\{\s*"id"\s*:\s*"\1"""").findAll(html)
        .forEach { markers += it.range.first to it.groupValues[1] }
    if (!wantedId.isNullOrBlank()) {
        Regex(""""id"\s*:\s*"""" + Regex.escape(wantedId) + "\"")
            .findAll(html)
            .forEach { markers += it.range.first to wantedId }
    }
    return markers
}

/**
 * جلب صفحة فيديو تيك توك بطلب متصفح كامل (نفس ترويسات
 * استخراج فيسبوك — وكيل سطح مكتب + `sec-fetch-*`).
 * ردّ غير ناجح → `Blocked`؛ استثناء → `NetworkError`.
 */
private sealed class TikTokFetch {
    data class Html(val html: String) : TikTokFetch()
    object Blocked : TikTokFetch()
    object NetworkError : TikTokFetch()
}

private fun fetchTikTokPage(url: String): TikTokFetch {
    return try {
        val client = OkHttpClient.Builder()
            .connectTimeout(TIKTOK_FETCH_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(TIKTOK_FETCH_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .callTimeout(TIKTOK_FETCH_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .followRedirects(true)
            .build()
        val requestBuilder = Request.Builder().url(url)
        for ((name, value) in browserRequestHeaders()) {
            requestBuilder.header(name, value)
        }
        val response = client.newCall(requestBuilder.get().build()).execute()
        try {
            if (!response.isSuccessful) return TikTokFetch.Blocked
            val stream = response.body?.byteStream() ?: return TikTokFetch.Blocked
            val capped = stream.use { readCappedBytes(it, TIKTOK_BODY_CAP_BYTES) }
            TikTokFetch.Html(String(capped, Charsets.UTF_8))
        } finally {
            response.close()
        }
    } catch (_: Exception) {
        TikTokFetch.NetworkError
    }
}

/**
 * خيارات الفيديو من HTML الصفحة: `playAddr` أولاً (فيديو
 * بلا علامة مائية)، ثم `downloadAddr` (مع علامة مائية)
 * إن لم يوجد الأول. القيمة نفسها قد تكون مرمَّزة مرتين
 * (`\u002F` وغيرها) — `unescapeFacebookJsonString` يفكّ
 * الطبقتين معاً. بلا أيهما → قائمة فارغة.
 */
fun extractTikTokVideoOptions(
    html: String,
    videoId: String? = null
): List<ResolvedMediaOption> {
    // الجولة 15: تثبيت بمعرّف الفيديو المطلوب — أول
    // playAddr قد يكون لفيديو مقترح في البيانات نفسها.
    // كائن itemStruct كبير فالنافذة أوسع، وأقرب علامة
    // سابقة تحسم الملكية فلا تسرق مقترحات لاحقة.
    val markers = tikTokOwnerMarkers(html, videoId)
    val playAddr = pinMatchesToOwner(
        TIKTOK_PLAY_ADDR_REGEX.findAll(html).toList(),
        markers, videoId, precedingWindow = 40_000
    ).firstOrNull()?.groupValues?.getOrNull(1)
    // الجولة 16: الدرجة من أبعاد og:video المقاسة أو
    // UNKNOWN — لا HD مدّعاة لplayAddr ولا SD لdownloadAddr.
    val ogWidth = extractOgMeta(html, "video:width")?.toIntOrNull() ?: 0
    val ogHeight = extractOgMeta(html, "video:height")?.toIntOrNull() ?: 0
    val measuredQuality = qualityForMeasuredHeight(minOf(ogWidth, ogHeight))
    if (playAddr != null) {
        val url = unescapeFacebookJsonString(playAddr)
        if (url.isNotBlank()) {
            return listOf(
                ResolvedMediaOption(
                    measuredQuality, url,
                    expiresAtMs = extractMediaUrlExpiryMs(url) ?: 0L
                )
            )
        }
    }
    val downloadAddr = pinMatchesToOwner(
        TIKTOK_DOWNLOAD_ADDR_REGEX.findAll(html).toList(),
        markers, videoId, precedingWindow = 40_000
    ).firstOrNull()?.groupValues?.getOrNull(1)
    if (downloadAddr != null) {
        val url = unescapeFacebookJsonString(downloadAddr)
        if (url.isNotBlank()) {
            return listOf(
                ResolvedMediaOption(
                    measuredQuality, url,
                    expiresAtMs = extractMediaUrlExpiryMs(url) ?: 0L
                )
            )
        }
    }
    return emptyList()
}

/** تصنيف HTML صفحة تيك توك: خيارات أو فشل مصنَّف. */
fun tikTokPageOutcome(
    html: String,
    videoId: String? = null
): TikTokPageOutcome {
    val options = extractTikTokVideoOptions(html, videoId)
    if (options.isNotEmpty()) {
        return TikTokPageOutcome.Resolved(options, extractPageTitle(html), extractTikTokChannelName(html), extractOgMeta(html, "image"))
    }
    // فيديوهات موجودة لكنها لغير المطلوب — فشل صادق لا
    // تنزيل مقترح ولا ادعاء تغيّر بنية.
    if (!videoId.isNullOrBlank() &&
        extractTikTokVideoOptions(html).isNotEmpty()
    ) {
        return TikTokPageOutcome.Failed(TikTokFailureKind.NO_VIDEO_FOUND)
    }
    // فيديو خاص مصرَّح في البيانات (تدقيق P2: نوع جدار
    // الدخول لم يكن يُنتَج أبداً). علامة صريحة فقط.
    if (Regex(""""privateItem"\s*:\s*true""").containsMatchIn(html)) {
        return TikTokPageOutcome.Failed(TikTokFailureKind.LOGIN_WALL_OR_PRIVATE)
    }
    val title = extractPageTitle(html)
    if (title != null && title.isNotBlank()) {
        return TikTokPageOutcome.Failed(TikTokFailureKind.PAGE_STRUCTURE_CHANGED)
    }
    return TikTokPageOutcome.Failed(TikTokFailureKind.NO_VIDEO_FOUND)
}

/**
 * الاستخراج الكامل لرابط فيديو تيك توك: جلب HTML ثم
 * تصنيف. بلا إعادة محاولة بصيغة بديلة — HTML الصفحة
 * العامة هي القناة المتاحة (المحرك الخارجي الذي يفوّض
 * إليه SnapTube خدمة طرف ثالث — ممنوع نسخه هنا).
 */
fun extractTikTokVideo(url: String): TikTokPageOutcome {
    val normalized = url.trim()
    return when (val fetch = fetchTikTokPage(normalized)) {
        is TikTokFetch.NetworkError ->
            TikTokPageOutcome.Failed(TikTokFailureKind.NETWORK_FAILURE)
        is TikTokFetch.Blocked ->
            TikTokPageOutcome.Failed(TikTokFailureKind.TIKTOK_BLOCKED)
        is TikTokFetch.Html ->
            tikTokPageOutcome(fetch.html, tikTokVideoIdFromUrl(normalized))
    }
}
