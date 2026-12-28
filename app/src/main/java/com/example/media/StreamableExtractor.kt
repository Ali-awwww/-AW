package com.example.media

import org.json.JSONObject

/**
 * الجولة 6 — توسعة المنصات: Streamable.
 * تحقق حي 2026-12-12 بطلب يحاكي الهاتف (gzip فقط، بلا
 * كوكيز/تسجيل): واجهة البيانات العامة
 * `api.streamable.com/videos/<id>` تعيد ملفات mp4
 * وmp4-mobile بأبعادها وأحجامها وروابط CDN موقّعة تدعم
 * Range (206 مثبت)، و404 نصي لغير الموجود. محتوى عام
 * فقط كما في كل المستخرجات.
 */

/** معرّف فيديو Streamable من /<id> أو /e/<id> أو /o/<id> أو /s/<id>/<hash>. */
fun extractStreamableId(url: String): String? {
    val segments = extractUrlPath(url).split('/').filter { it.isNotEmpty() }
    val id = when {
        segments.size == 1 -> segments[0]
        segments.size >= 2 && segments[0] in setOf("e", "o", "s") ->
            segments[1]
        else -> return null
    }
    // معرّفات Streamable أبجدية رقمية قصيرة؛ صفحة قسم
    // مثل /login ليست فيديو. الجولة 20 (حزمة B): تحقق
    // حي — معرّف ثلاثي حقيقي (streamable.com/moo) كان
    // يُرفض NOT_SINGLE_VIDEO رغم أن واجهته تعيد ملفاته.
    if (id.length !in 3..10 || !id.all { it.isLetterOrDigit() }) return null
    if (id.lowercase() in setOf("login", "signup", "upload", "pricing")) {
        return null
    }
    return id
}

private fun streamableQualityForHeight(height: Int): FacebookVideoQuality =
    qualityForMeasuredHeight(height)

/**
 * تطبيع رابط ملف Streamable (درز نقي): رابط بلا مخطط
 * (`//cdn…streamable.com/…mp4`) أو http على نطاقه الفرعي
 * يُرقَّى https — وإلا رفضته بوابة بدء التحميل صامتاً رغم
 * نجاح الاستخراج (الجولة 12، P0). الجولة 20 (حزمة B):
 * تحقق حي — ملف moo يأتي بمخطط مكرر
 * (`https:https://cdn…mp4`) فينكسر الرابط كله؛ يُجرَّد
 * التكرار. غير ذلك كما هو.
 */
fun normalizeStreamableFileUrl(fileUrl: String): String {
    var trimmed = fileUrl.trim()
    while (true) {
        val lower = trimmed.lowercase()
        trimmed = when {
            lower.startsWith("https:https://") ->
                trimmed.substring("https:".length)
            lower.startsWith("https:http://") ->
                trimmed.substring("https:".length)
            lower.startsWith("http:https://") ->
                trimmed.substring("http:".length)
            lower.startsWith("http:http://") ->
                trimmed.substring("http:".length)
            else -> break
        }
    }
    if (trimmed.startsWith("//")) return "https:$trimmed"
    if (trimmed.startsWith("http://", ignoreCase = true)) {
        val host = extractUrlHost(trimmed)
        if (host != null && host.endsWith(".streamable.com")) {
            return "https://" + trimmed.substring("http://".length)
        }
    }
    return trimmed
}

/**
 * تحليل بيانات فيديو Streamable (درز نقي): خيارات mp4
 * مرتبة بالارتفاع تنازلياً مع الحجم الفعلي، والعنوان
 * والغلاف. ملف بلا رابط (original) يُستبعد.
 */
fun parseStreamableVideo(jsonText: String): PlatformMediaOutcome {
    val root = try {
        JSONObject(jsonText)
    } catch (_: Exception) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    }
    val files = root.optJSONObject("files")
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NO_VIDEO_FOUND
        )
    data class Candidate(val option: ResolvedMediaOption, val height: Int)
    val candidates = mutableListOf<Candidate>()
    val keys = files.keys()
    while (keys.hasNext()) {
        val file = files.optJSONObject(keys.next()) ?: continue
        val fileUrl = file.optString("url").takeIf { it.isNotBlank() }
            ?: continue
        val height = file.optInt("height", 0)
        val normalizedUrl = normalizeStreamableFileUrl(fileUrl)
        candidates += Candidate(
            option = ResolvedMediaOption(
                quality = streamableQualityForHeight(height),
                url = normalizedUrl,
                // مهمة 1350: روابط CDN موقَّعة تحمل Expires؛
                // يُحفظ الانتهاء ليُعاد الاستخراج قبل
                // استئناف تنزيل متوقف برابط ميت.
                expiresAtMs =
                    extractMediaUrlExpiryMs(normalizedUrl) ?: 0L,
                // الجولة 20: حجم 0 الحي (ملف moo) ليس حجماً
                // فعلياً — مجهول بصدق -1 لا صفر يكسر المطابقة.
                sizeBytes = file.optLong("size", -1L)
                    .takeIf { it > 0 } ?: -1L
            ),
            height = height
        )
    }
    if (candidates.isEmpty()) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NO_VIDEO_FOUND
        )
    }
    val options = candidates
        .sortedWith(
            compareByDescending<Candidate> { it.height }
                .thenByDescending { it.option.sizeBytes }
        )
        .distinctBy { it.option.quality }
        .map { it.option }
    val thumbnail = root.optString("thumbnail_url")
        .takeIf { it.isNotBlank() }
        ?.let { if (it.startsWith("//")) "https:$it" else it }
    return PlatformMediaOutcome.Resolved(
        options = options,
        title = root.optString("title").takeIf { it.isNotBlank() },
        author = null,
        thumbnailUrl = thumbnail
    )
}

/** استخراج فيديو Streamable من واجهة بياناته العامة. */
fun extractStreamableVideo(url: String): PlatformMediaOutcome {
    val id = extractStreamableId(url)
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NOT_SINGLE_VIDEO
        )
    return when (
        val fetch = fetchPlatformPage("https://api.streamable.com/videos/$id")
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
            else -> parseStreamableVideo(fetch.text)
        }
    }
}
