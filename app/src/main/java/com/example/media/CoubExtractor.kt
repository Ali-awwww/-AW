package com.example.media

import org.json.JSONObject

/**
 * الجولة 25 (حزمة B) — توسعة المنصات: Coub (المنصة 28).
 * تصميم مثبت حياً: واجهة Coub العامة بلا مصادقة
 * `GET https://coub.com/api/v2/coubs/<permalink>` تعيد
 * الكوب نفسه مثبَّتاً على `permalink`، بعنوانه وقناته
 * (`channel.title`) وغلافه (`image_versions.template`)
 * وأبعاده (`dimensions.big`).
 *
 * الخيارات بصدق بنية Coub: الأساسي
 * `file_versions.share.default` — mp4 مدمج الصوت جاهز
 * كما يشاركه Coub نفسه. أما `file_versions.html5.video`
 * فصامت (الصوت ملف منفصل في بنية Coub) فلا يُقدَّم
 * أبداً كأنه فيديو كامل، ولا يُدمج هنا قسراً لأن حلقة
 * الفيديو أقصر من الصوت. و`file_versions.html5.audio.high`
 * ‏mp3 يُقدَّم خيار صوت فقط صريحاً. غياب share والصوت
 * معاً = لا فيديو، ولو وُجد الفيديو الصامت وحده.
 *
 * محتوى عام فقط: `age_restricted` و`not_safe_for_work`
 * تقييد عمر/محتوى بالغ بجدار صادق، و`banned` (الكوب أو
 * قناته) محذوف/غير متاح، وغير الموجود 404. الحجم من
 * الرد إن وُجد وإلا فحص Range فعلي، والفشل مجهول بصدق
 * (-1)؛ والانتهاء من رابط الوسيط الموقَّع إن حمل واحداً.
 */

private val COUB_PERMALINK = Regex("[A-Za-z0-9_-]{3,64}")

/** هل المضيف Coub نفسه (لا نطاق فرعي عشوائي)؟ */
private fun isCoubHost(url: String): Boolean {
    val host = extractUrlHost(url) ?: return false
    return host == "coub.com" || host == "www.coub.com"
}

/**
 * Permalink كوب واحد من `/view/<permalink>` أو
 * `/embed/<permalink>`؛ null لغيرهما — صفحة قناة
 * `/<channel>` والرئيسية ليستا كوباً واحداً.
 */
fun extractCoubPermalink(url: String): String? {
    if (!isCoubHost(url)) return null
    val segments = extractUrlPath(url).split('/')
        .filter { it.isNotEmpty() }
    if (segments.size != 2 ||
        segments[0] !in setOf("view", "embed")
    ) {
        return null
    }
    return segments[1].takeIf { COUB_PERMALINK.matches(it) }
}

/** هل الرابط كوب واحد قانوني الشكل؟ */
fun isCoubVideoUrl(url: String): Boolean =
    extractCoubPermalink(url) != null

/** أبعاد `dimensions.big` — مصفوفة [عرض، ارتفاع] أو كائن. */
private fun coubDimensions(root: JSONObject): MeasuredDimensions? {
    val big = root.optJSONObject("dimensions")?.opt("big")
        ?: return null
    val (width, height) = when (big) {
        is org.json.JSONArray ->
            big.optInt(0, 0) to big.optInt(1, 0)
        is JSONObject ->
            big.optInt("width", 0) to big.optInt("height", 0)
        else -> return null
    }
    if (width !in 16..16384 || height !in 16..16384) return null
    return MeasuredDimensions(width, height)
}

/** رابط وحجم نسخة ملف (`{url, size}` أو رابط نصي مباشر). */
private fun coubFileVersion(node: Any?): Pair<String, Long>? {
    val (url, size) = when (node) {
        is String -> node to -1L
        is JSONObject ->
            node.optString("url") to node.optLong("size", -1L)
        else -> return null
    }
    // مهمة 1658: بادئة https وحدها تمرّر روابط بلا مضيف
    // (https:// وhttps:///x.mp4)؛ التحليل بمحلِّل OkHttp
    // نفسه يشترط مضيفاً صالحاً غير فارغ.
    if (parseHttpsUrl(url) == null) return null
    return url to (size.takeIf { it > 0 } ?: -1L)
}

/** غلاف من قالب `image_versions.template` بنسخة big. */
private fun coubThumbnailUrl(root: JSONObject): String? {
    val template = root.optJSONObject("image_versions")
        ?.optString("template")
        ?.takeIf { parseHttpsUrl(it) != null }
        ?: return null
    val resolved = template.replace("%{version}", "big")
    // قالب بمتغير آخر غير معروف لا يُقدَّم رابطاً مكسوراً.
    if (resolved.contains("%{")) return null
    return resolved
}

/**
 * تحليل ردّ `/api/v2/coubs/<permalink>` — درز نقي
 * للاختبار. الجدران تُصنَّف قبل أي حلّ (لا خطر تنزيل
 * محتوى آخر منها)، ثم التثبيت على `permalink` المطلوب
 * حرفياً قبل تقديم أي خيار.
 */
fun parseCoubResponse(
    jsonText: String,
    permalink: String
): PlatformMediaOutcome {
    val root = try {
        JSONObject(jsonText)
    } catch (_: Exception) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    }
    val channel = root.optJSONObject("channel")
    if (root.optBoolean("banned", false) ||
        channel?.optBoolean("banned", false) == true
    ) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NO_VIDEO_FOUND
        )
    }
    if (root.optBoolean("age_restricted", false) ||
        root.optBoolean("not_safe_for_work", false)
    ) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.AGE_RESTRICTED
        )
    }
    if (root.optString("permalink") != permalink) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    }
    val fileVersions = root.optJSONObject("file_versions")
    val dimensions = coubDimensions(root)
    val options = mutableListOf<ResolvedMediaOption>()
    // الأساسي: share.default mp4 مدمج الصوت، بأبعاد
    // dimensions.big المقاسة إن وُجدت وإلا UNKNOWN بصدق.
    coubFileVersion(
        fileVersions?.optJSONObject("share")?.opt("default")
    )?.let { (url, size) ->
        options += ResolvedMediaOption(
            quality = qualityForMeasuredDimensions(dimensions),
            url = url,
            sizeBytes = size,
            expiresAtMs = extractMediaUrlExpiryMs(url) ?: 0L,
            width = dimensions?.width ?: 0,
            height = dimensions?.height ?: 0
        )
    }
    // html5.video صامت فلا يُقدَّم كاملاً أبداً؛ الصوت
    // المنفصل html5.audio.high خيار صوت فقط صريح.
    coubFileVersion(
        fileVersions?.optJSONObject("html5")
            ?.optJSONObject("audio")?.opt("high")
    )?.let { (url, size) ->
        options += ResolvedMediaOption(
            quality = FacebookVideoQuality.AUDIO_ONLY,
            url = url,
            sizeBytes = size,
            expiresAtMs = extractMediaUrlExpiryMs(url) ?: 0L
        )
    }
    if (options.isEmpty()) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NO_VIDEO_FOUND
        )
    }
    return PlatformMediaOutcome.Resolved(
        options = options,
        title = root.optString("title").takeIf { it.isNotBlank() },
        author = channel?.optString("title")
            ?.takeIf { it.isNotBlank() }
            ?.let { cleanChannelName(it) },
        thumbnailUrl = coubThumbnailUrl(root)
    )
}

/** استخراج كوب Coub العام من واجهته العامة. */
fun extractCoubVideo(url: String): PlatformMediaOutcome {
    val permalink = extractCoubPermalink(url)
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NOT_SINGLE_VIDEO
        )
    return when (
        val fetch = fetchPlatformPage(
            "https://coub.com/api/v2/coubs/$permalink"
        )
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
            else -> when (
                val outcome = parseCoubResponse(fetch.text, permalink)
            ) {
                is PlatformMediaOutcome.Failed -> outcome
                is PlatformMediaOutcome.Resolved -> {
                    // حجم فعلي بفحص Range لما لم يحمله الرد
                    // (share.default رابط بلا حجم)؛ فشل
                    // الفحص يبقيه مجهولاً بصدق.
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
