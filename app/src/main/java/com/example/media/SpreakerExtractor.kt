package com.example.media

import org.json.JSONObject

/**
 * الجولة 32 (حزمة B) — توسعة المنصات: Spreaker
 * (المنصة 40). تحقق حي 2026-12-14 بطلب يحاكي
 * الهاتف (ترويسات التطبيق نفسها، gzip كما يضيفه
 * العميل، بلا كوكيز/تسجيل، لا Accept-Encoding
 * يدوي) على حلقتين عامتين حقيقيتين (إنجليزية
 * ومحاضرة عربية):
 * صفحة الحلقة `spreaker.com/episode/<slug>--<id>`
 * ‏(ونطاقات اللغة مثل en-us.spreaker.com مثبتة
 * حياً) وواجهتها العامة بلا مصادقة
 * `api.spreaker.com/v2/episodes/<id>` تعيد الحلقة
 * مثبَّتة على `episode_id` بعنوانها وبرنامجها
 * ‏(`show.title` لمجلد الشخص) وغلافها و
 * `download_url`/`playback_url` على
 * `api.spreaker.com/v2/episodes/<id>/…` نفسهما
 * ‏(mp3 كامل، Range 206 مثبت على إعادة توجيههما
 * لملف CloudFront الموقَّع). رابط الواجهة نفسه لا
 * ينتهي (التوقيع في وجهة التوجيه ويُجدَّد كل طلب)
 * فالاستئناف لا يموت بانتهاء توقيع.
 *
 * جدران صادقة: معرّف وهمي 404 JSON «The episode
 * does not exist» فيُصنَّف غياباً؛ صفحة برنامج
 * ‏(`/podcast/<slug>--<id>`) ليست حلقة واحدة؛
 * حلقة بث جارٍ (`type` غير RECORDED مع غياب
 * تيار مسجل) بث مباشر بصدق؛ وتيار لا يطابق
 * شكل `v2/episodes/<id>/` المثبَّت لا يُقدَّم
 * ‏(بنية تغيّرت) فلا يُسرق ملف حلقة أخرى.
 * `download_enabled` المغلق من الناشر لا يحجب
 * التشغيل العام فحينها `playback_url`، ووسم
 * `explicit` تصنيف محتوى لا جدار عمر فلا يمنع.
 *
 * إعادة تحقق العيّنة الأقدم في الجولة نفسها
 * ‏(BitChute وTenor وAparat، آخرها من الجولة 28):
 * كلها سليمة حياً — تضمين BitChute وoEmbed بـ
 * `format=json` واسم القناة، وog:video Tenor
 * مثبَّتاً بأبعاده ومؤلفه، وواجهة Aparat بدرجاتها
 * الست — وتياراتها 206 وجدران الوهمي 404،
 * فلا كسر يُصلَح.
 */

private val SPREAKER_ID = Regex("\\d{5,12}")
private val SPREAKER_LOCALE_HOST =
    Regex("[a-z]{2}-[a-z]{2}\\.spreaker\\.com")

/** هل المضيف صفحة Spreaker (لا واجهتها/وسائطها)؟ */
fun isSpreakerPageHost(host: String?): Boolean =
    host == "spreaker.com" || host == "www.spreaker.com" ||
        (host != null && SPREAKER_LOCALE_HOST.matches(host))

/**
 * معرّف حلقة Spreaker من `/episode/<slug>--<id>`
 * على مضيف صفحتها حصراً؛ برنامج/مستخدم ليس
 * حلقة واحدة، ورابط الواجهة ملف مستخرَج لا صفحة.
 * الصيغة بلا slug لم تُثبت حياً فلا تُدّعى.
 */
fun extractSpreakerEpisodeId(url: String): String? {
    if (!isSpreakerPageHost(extractUrlHost(url))) return null
    val segments = extractUrlPath(url).split('/')
        .filter { it.isNotEmpty() }
    if (segments.size != 2 || segments[0] != "episode") {
        return null
    }
    val id = segments[1].substringAfterLast("--", "")
    return id.takeIf { SPREAKER_ID.matches(it) }
}

/** هل الرابط حلقة Spreaker واحدة قانونية الشكل؟ */
fun isSpreakerEpisodeUrl(url: String): Boolean =
    extractSpreakerEpisodeId(url) != null

/**
 * مهمة 1555: هل رابط صورة مصغرة على بنية Spreaker
 * نفسها؟ يُفحص مخططاً ومضيفاً عبر `HttpUrl` لا ببادئة
 * https وحدها التي قبلت أي مضيف غريب. المشروع بدليل
 * الرد الحي الشكل في الاختبارات: نطاق المنصة ونطاقاته
 * الفرعية، وتوزيع CloudFront المثبت
 * `d3wo5wojvuv7l.cloudfront.net` بمسار أصله
 * `/images.spreaker.com/…` حصراً — أي توزيع CloudFront
 * آخر (ولو بمسار مشابه) أو مسار آخر على التوزيع نفسه
 * مرفوض، فلا تُسرق صورة حلقة/منصة أخرى.
 */
private fun isSpreakerThumbnailUrl(url: String): Boolean {
    val parsed = parseHttpsUrl(url) ?: return false
    if (isHostOrSubdomain(parsed.host, "spreaker.com")) {
        return true
    }
    return parsed.host == "d3wo5wojvuv7l.cloudfront.net" &&
        "/images.spreaker.com/" in parsed.encodedPath
}

/**
 * تحليل ردّ واجهة Spreaker — درز نقي للاختبار.
 * التثبيت مزدوج: `episode_id` هو المطلوب، ورابط
 * التيار نفسه على `api.spreaker.com/v2/episodes/
 * <id>/` — غيره بنية متغيرة لا خيار يُقدَّم.
 */
fun parseSpreakerResponse(
    jsonText: String,
    episodeId: String
): PlatformMediaOutcome {
    val root = try {
        JSONObject(jsonText)
    } catch (_: Exception) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    }
    val response = root.optJSONObject("response")
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    if (response.has("error")) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NO_VIDEO_FOUND
        )
    }
    val episode = response.optJSONObject("episode")
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NO_VIDEO_FOUND
        )
    if (episode.opt("episode_id")?.toString() != episodeId) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    }
    val downloadEnabled = episode.opt("download_enabled")
    // مهمة 1202: تُرشَّح الروابط المثبَّتة فقط ثم يُختار
    // أولها — رابط أول غير فارغ خارج الشكل المثبَّت لا
    // يقتل بديلاً صالحاً بعده.
    val pinnedPrefix =
        "https://api.spreaker.com/v2/episodes/$episodeId/"
    val candidates = listOf(
        if (downloadEnabled == false) {
            episode.optString("playback_url")
        } else {
            episode.optString("download_url")
        },
        episode.optString("playback_url")
    )
    val streamUrl = candidates.firstOrNull {
        it.isNotBlank() && it.startsWith(pinnedPrefix)
    }
    if (streamUrl.isNullOrBlank()) {
        if (candidates.any { it.isNotBlank() }) {
            return PlatformMediaOutcome.Failed(
                PlatformFailureKind.PAGE_STRUCTURE_CHANGED
            )
        }
        // لا تيار مسجل: بث جارٍ لم ينتهِ، أو حلقة
        // محجوبة — النوع يحسم بصدق.
        val type = episode.optString("type").uppercase()
        return PlatformMediaOutcome.Failed(
            if (type.isNotBlank() && type != "RECORDED") {
                PlatformFailureKind.LIVE_STREAM
            } else {
                PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
            }
        )
    }
    val extension = streamUrl.substringBefore('?')
        .substringAfterLast('.', "").lowercase()
    val isVideo = extension in setOf("mp4", "mov", "webm") ||
        (extension !in setOf("mp3", "m4a", "aac", "ogg") &&
            episode.opt("has_video") == true)
    val author = listOf(
        episode.optJSONObject("show")?.optString("title"),
        episode.optJSONObject("author")?.optString("fullname")
    ).firstOrNull { !it.isNullOrBlank() }
        ?.let { cleanChannelName(it) }
    return PlatformMediaOutcome.Resolved(
        options = listOf(
            ResolvedMediaOption(
                quality = if (isVideo) {
                    FacebookVideoQuality.UNKNOWN
                } else {
                    FacebookVideoQuality.AUDIO_ONLY
                },
                url = streamUrl,
                expiresAtMs =
                    extractMediaUrlExpiryMs(streamUrl) ?: 0L
            )
        ),
        title = episode.optString("title")
            .takeIf { it.isNotBlank() },
        author = author,
        thumbnailUrl = listOf(
            episode.optString("image_original_url"),
            episode.optString("image_url")
        ).firstOrNull { isSpreakerThumbnailUrl(it) }
    )
}

/** استخراج حلقة Spreaker العامة من واجهتها العامة. */
fun extractSpreakerEpisode(url: String): PlatformMediaOutcome {
    val episodeId = extractSpreakerEpisodeId(url)
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NOT_SINGLE_VIDEO
        )
    val fetch = fetchPlatformPage(
        "https://api.spreaker.com/v2/episodes/$episodeId"
    )
    val resolved = when (fetch) {
        is PlatformFetch.NetworkError ->
            return PlatformMediaOutcome.Failed(
                PlatformFailureKind.NETWORK_FAILURE
            )
        is PlatformFetch.Body -> when {
            // مثبت حياً: الوهمي 404 JSON «does not exist».
            fetch.code == 404 ->
                return PlatformMediaOutcome.Failed(
                    PlatformFailureKind.NO_VIDEO_FOUND
                )
            fetch.code == 401 || fetch.code == 403 ->
                return PlatformMediaOutcome.Failed(
                    PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
                )
            fetch.code !in 200..299 ->
                return PlatformMediaOutcome.Failed(
                    PlatformFailureKind.PLATFORM_BLOCKED
                )
            else -> when (
                val outcome =
                    parseSpreakerResponse(fetch.text, episodeId)
            ) {
                is PlatformMediaOutcome.Failed -> return outcome
                is PlatformMediaOutcome.Resolved -> outcome
            }
        }
    }
    return resolved.copy(
        options = resolved.options.map { option ->
            option.copy(
                sizeBytes = probeRemoteFileSize(option.url)
            )
        }
    )
}
