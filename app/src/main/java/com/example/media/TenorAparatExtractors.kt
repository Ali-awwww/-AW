package com.example.media

import org.json.JSONObject

/**
 * الجولة 28 (حزمة B) — توسعة المنصات: Tenor (35)
 * وAparat (36). تصاميم مثبتة حياً بمحاكاة هاتف
 * (ترويسات التطبيق نفسها، gzip فقط كما يضيفه
 * OkHttp، بلا كوكيز، بلا Accept-Encoding يدوي) على
 * روابط عامة حقيقية، وإعادة تحقق من عيّنة قائمة
 * (VK وVocaroo وiFunny وCoub وHearThis وStreamable
 * وDTube) كلها سليمة بلا كسر يُصلَح:
 *
 * - Tenor: صفحة `/view/<slug>-<id>` مرسومة خادمياً
 *   تحمل `og:video` mp4 مباشراً على media.tenor.com
 *   (Range 206 مثبت) بأبعاده المقاسة، ونسخة webm
 *   ثانية لا تُقدَّم (mp4 وحده). التثبيت على
 *   المعرّف من رابط الصفحة في بيانات ld+json
 *   (`url`/`mainEntityOfPage` ينتهي بـ`-<id>`) لأن
 *   `og:url` عندها رابط ملف gif لا الصفحة، والمؤلف
 *   `author` في الكتلة نفسها. غير الموجود 404.
 *   الصفحة تحمل mp4 لمقترحات أيضاً فلا يُقرأ إلا
 *   `og:video` نفسه.
 * - Aparat: واجهة عامة بلا حساب
 *   `etc/api/video/videohash/<hash>` تردّ عنصراً
 *   مثبَّتاً على `uid` بعنوانه وقناته (`sender_name`)
 *   وغلافه ودرجات `file_link_all` ‏(144–1080p)
 *   mp4 موقّعة على asset.aparat.com (Range 206
 *   مثبت، انتهاء التوقيع من `exp` في JWT
 *   ‏`wmsAuthSign`). غير الموجود 404 JSON
 *   `not found`، والمدفوع (`cost_type` غير free)
 *   أو فعل مشاهدة غير `watch` جدار صادق.
 *
 * مستبعدة حياً بتوثيق لا بغياب محاولة:
 * - Odysee: الصفحة تحمل `contentUrl` على
 *   player.odycdn.com لكن مضيف البث ردّ 401 ثم
 *   429 «Try again later» من شبكة الخروج فتوقف
 *   الفحص عنده — لا تنفيذ بلا تحقق تنزيل كامل.
 * - Loom: صفحة التضمين العامة تعطي HLS موقّعاً
 *   فقط ودرجاته مرتبطة بمسار صوت منفصل
 *   (`EXT-X-MEDIA`) لا يدمجه منزّل HLS الحالي
 *   فيرفضه بصدق بدل فيديو صامت، ونقطة mp4
 *   التقدمي (`transcoded-url`) علقت بمهلة مرتين —
 *   لا منصة تُعلَن ثم تُرفَض عند التنزيل.
 */

// ---------------------------------------------------------------------
// Tenor (35)
// ---------------------------------------------------------------------

private val TENOR_ID = Regex("""(\d{5,25})""")

/** مرجع GIF واحد: مقطع الصفحة ومعرّفه الرقمي. */
data class TenorRef(val segment: String, val id: String)

/**
 * مرجع من `/view/<slug>-<id>` على tenor.com نفسه
 * حصراً؛ بحث/مستخدم/وسم ليس GIF واحداً، ورابط
 * وسائط media*.tenor.com ملف مباشر لا صفحة.
 */
fun extractTenorRef(url: String): TenorRef? {
    val host = extractUrlHost(url) ?: return null
    if (host != "tenor.com" && host != "www.tenor.com") {
        return null
    }
    val segments = extractUrlPath(url).split('/')
        .filter { it.isNotEmpty() }
    if (segments.size != 2 || segments[0] != "view") {
        return null
    }
    val id = segments[1].substringAfterLast('-')
    if (!TENOR_ID.matches(id)) return null
    return TenorRef(segments[1], id)
}

/** هل الرابط GIF Tenor واحد قانوني الشكل؟ */
fun isTenorGifUrl(url: String): Boolean =
    extractTenorRef(url) != null

/** قيمة خاصية وسم meta بصيغتي الترتيب؛ null عند الغياب. */
private fun tenorMetaPairs(
    html: String
): List<Pair<String, String>> {
    val tagPattern = Regex("""<meta[^>]+>""")
    val propertyPattern = Regex(
        """(?:property|name)="([^"]+)""""
    )
    val contentPattern = Regex("""content="([^"]*)"""")
    return tagPattern.findAll(html).mapNotNull { tag ->
        val property = propertyPattern.find(tag.value)
            ?.groupValues?.get(1) ?: return@mapNotNull null
        val content = contentPattern.find(tag.value)
            ?.groupValues?.get(1)
            ?.let { unescapeHtmlEntities(it) }
            ?.takeIf { it.isNotBlank() }
            ?: return@mapNotNull null
        property to content
    }.toList()
}

/**
 * تحليل صفحة Tenor — درز نقي للاختبار. التثبيت:
 * رابط الصفحة في ld+json ينتهي بمعرّف المطلوب،
 * و`og:video` mp4 على نطاق tenor.com بأبعاده
 * المرافقة له في ترتيب الوسوم (نسخة webm تُتخطى
 * بأبعادها معها). بلا mp4: صورة gif وحدها ليست
 * ملف وسائط يُنزَّل هنا.
 */
fun parseTenorPage(
    html: String,
    ref: TenorRef
): PlatformMediaOutcome {
    val normalized = html
        .replace("\\u002F", "/")
        .replace("\\/", "/")
    val pinPattern = Regex(
        """"(?:url|mainEntityOfPage)"\s*:\s*"""" +
            """https://tenor\.com/view/[^"]*-""" +
            Regex.escape(ref.id) + """""""
    )
    val pin = pinPattern.find(normalized)
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    val metas = tenorMetaPairs(html)
    data class VideoEntry(
        val url: String,
        var type: String? = null,
        var width: Int = 0,
        var height: Int = 0
    )
    val entries = mutableListOf<VideoEntry>()
    for ((property, content) in metas) {
        when (property) {
            "og:video", "og:video:url",
            "og:video:secure_url" -> {
                if (entries.lastOrNull()?.url != content) {
                    entries += VideoEntry(content)
                }
            }
            "og:video:type" ->
                entries.lastOrNull()?.type = content
            "og:video:width" -> entries.lastOrNull()
                ?.width = content.toIntOrNull()
                ?.takeIf { it in 16..16384 } ?: 0
            "og:video:height" -> entries.lastOrNull()
                ?.height = content.toIntOrNull()
                ?.takeIf { it in 16..16384 } ?: 0
        }
    }
    val mp4 = entries.firstOrNull { entry ->
        entry.url.startsWith("https://") &&
            entry.url.substringBefore('?')
                .endsWith(".mp4", ignoreCase = true) &&
            (entry.type == null ||
                entry.type.equals("video/mp4", true))
    }
    if (mp4 == null) {
        return PlatformMediaOutcome.Failed(
            if (metas.any { it.first == "og:image" }) {
                PlatformFailureKind.NOT_MEDIA_FILE
            } else {
                PlatformFailureKind.NO_VIDEO_FOUND
            }
        )
    }
    val videoHost = extractUrlHost(mp4.url)
    if (videoHost == null ||
        !isHostOrSubdomain(videoHost, "tenor.com")
    ) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    }
    val dimensions = if (mp4.width > 0 && mp4.height > 0) {
        MeasuredDimensions(mp4.width, mp4.height)
    } else {
        null
    }
    val title = metas.firstOrNull { it.first == "og:title" }
        ?.second
        ?.removeSuffix(" - Discover & Share GIFs")
        ?.takeIf { it.isNotBlank() }
    // المؤلف في كتلة ld+json المثبَّتة نفسها حول
    // رابط الصفحة، لا أول اسم في مقترحات الصفحة.
    val aroundPin = normalized.substring(
        maxOf(0, pin.range.first - 2000),
        minOf(normalized.length, pin.range.last + 2000)
    )
    val author = Regex(""""author"\s*:\s*"([^"]+)"""")
        .find(aroundPin)?.groupValues?.get(1)
        ?.let { cleanChannelName(it) }
    return PlatformMediaOutcome.Resolved(
        options = listOf(
            ResolvedMediaOption(
                quality = qualityForMeasuredDimensions(
                    dimensions
                ),
                url = mp4.url,
                expiresAtMs =
                    extractMediaUrlExpiryMs(mp4.url) ?: 0L,
                width = mp4.width,
                height = mp4.height
            )
        ),
        title = title,
        author = author,
        thumbnailUrl = metas
            .firstOrNull { it.first == "og:image" }
            ?.second
            ?.takeIf { it.startsWith("https://") }
    )
}

/** استخراج GIF Tenor العام من صفحة عرضه. */
fun extractTenorVideo(url: String): PlatformMediaOutcome {
    val ref = extractTenorRef(url)
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NOT_SINGLE_VIDEO
        )
    val fetch = fetchPlatformPage(
        "https://tenor.com/view/${ref.segment}"
    )
    val resolved = when (fetch) {
        is PlatformFetch.NetworkError ->
            return PlatformMediaOutcome.Failed(
                PlatformFailureKind.NETWORK_FAILURE
            )
        is PlatformFetch.Body -> when {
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
                val outcome = parseTenorPage(fetch.text, ref)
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

// ---------------------------------------------------------------------
// Aparat (36)
// ---------------------------------------------------------------------

private val APARAT_HASH = Regex("[A-Za-z0-9]{5,16}")

/**
 * بصمة فيديو Aparat من `/v/<hash>` أو تضمين
 * `/video/video/embed/videohash/<hash>` على
 * aparat.com نفسه حصراً؛ قناة/قائمة ليست فيديو.
 */
fun extractAparatHash(url: String): String? {
    val host = extractUrlHost(url) ?: return null
    if (host != "aparat.com" && host != "www.aparat.com") {
        return null
    }
    val segments = extractUrlPath(url).split('/')
        .filter { it.isNotEmpty() }
    val candidate = when {
        segments.size == 2 && segments[0] == "v" ->
            segments[1]
        segments.size >= 5 &&
            segments.subList(0, 4) == listOf(
                "video", "video", "embed", "videohash"
            ) -> segments[4]
        else -> return null
    }
    return candidate.takeIf { APARAT_HASH.matches(it) }
}

/** هل الرابط فيديو Aparat واحد قانوني الشكل؟ */
fun isAparatVideoUrl(url: String): Boolean =
    extractAparatHash(url) != null

/**
 * انتهاء توقيع رابط Aparat من `exp` في حمولة JWT
 * ‏`wmsAuthSign` — درز نقي؛ أي عيب 0 (مجهول بصدق).
 */
fun aparatSignedExpiryMs(url: String): Long {
    val token = url.substringAfter("wmsAuthSign=", "")
        .substringBefore('&')
        .takeIf { it.isNotBlank() } ?: return 0L
    val payload = token.split('.').getOrNull(1)
        ?: return 0L
    val standard = payload.replace('-', '+')
        .replace('_', '/').trimEnd('=')
    val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ" +
        "abcdefghijklmnopqrstuvwxyz0123456789+/"
    if (standard.isEmpty() ||
        standard.any { it !in alphabet }
    ) {
        return 0L
    }
    val bytes = mutableListOf<Byte>()
    var buffer = 0
    var bits = 0
    for (char in standard) {
        buffer = (buffer shl 6) or alphabet.indexOf(char)
        bits += 6
        if (bits >= 8) {
            bits -= 8
            bytes += ((buffer shr bits) and 0xFF).toByte()
        }
    }
    val json = String(bytes.toByteArray(), Charsets.UTF_8)
    val seconds = Regex(""""exp"\s*:\s*(\d+)""")
        .find(json)?.groupValues?.get(1)?.toLongOrNull()
        ?: return 0L
    val ms = seconds * 1000L
    return ms.takeIf {
        it in 1_577_836_800_000L..4_102_444_800_000L
    } ?: 0L
}

/**
 * تحليل ردّ واجهة Aparat — درز نقي للاختبار.
 * الجدران قبل أي حلّ: خطأ الواجهة، مخفي، مدفوع،
 * فعل مشاهدة غير `watch`، معالجة لم تنتهِ. ثم
 * التثبيت على `uid` ودرجات `file_link_all` على
 * نطاق aparat.com حصراً بارتفاع ملفها المعلن —
 * العرض لا تعلنه هذه الواجهة فلا يُخترع، ونص
 * الحجم الفارسي تقريبي بالميبي بايت فالحجم
 * الفعلي من فحص Range عند الاستخراج.
 */
fun parseAparatResponse(
    jsonText: String,
    hash: String
): PlatformMediaOutcome {
    val root = try {
        JSONObject(jsonText)
    } catch (_: Exception) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    }
    if (root.has("errors")) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NO_VIDEO_FOUND
        )
    }
    val video = root.optJSONObject("video")
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NO_VIDEO_FOUND
        )
    if (video.optString("uid") != hash) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    }
    val hidden = video.opt("isHidden")
    if (hidden == true || hidden == 1 ||
        hidden?.toString() == "1"
    ) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
        )
    }
    val costType = video.optJSONObject("cost_type")
        ?.optString("type")?.lowercase()
    if (!costType.isNullOrBlank() && costType != "free") {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
        )
    }
    val watchAction = video.optJSONObject("watch_action")
        ?.optString("type")?.lowercase()
    if (!watchAction.isNullOrBlank() &&
        watchAction != "watch"
    ) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
        )
    }
    val process = video.optString("process").lowercase()
    if (process.isNotBlank() && process != "done") {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.PLATFORM_BLOCKED
        )
    }
    val tiers = mutableListOf<Pair<Int, String>>()
    val all = video.optJSONArray("file_link_all")
    for (index in 0 until (all?.length() ?: 0)) {
        val tier = all?.optJSONObject(index) ?: continue
        val height = Regex("""(\d{3,4})p""")
            .matchEntire(tier.optString("profile").trim())
            ?.groupValues?.get(1)?.toIntOrNull()
            ?: continue
        if (height !in 100..4320) continue
        val mediaUrl = tier.optJSONArray("urls")
            ?.optString(0)
            ?.takeIf { it.startsWith("https://") }
            ?: continue
        val mediaHost = extractUrlHost(mediaUrl)
        if (mediaHost == null ||
            !isHostOrSubdomain(mediaHost, "aparat.com")
        ) {
            continue
        }
        tiers += height to mediaUrl
    }
    val options = tiers
        .distinctBy { it.first }
        .sortedByDescending { it.first }
        .map { (height, mediaUrl) ->
            ResolvedMediaOption(
                quality = qualityForMeasuredHeight(height),
                url = mediaUrl,
                expiresAtMs = aparatSignedExpiryMs(mediaUrl),
                width = 0,
                height = height
            )
        }
    if (options.isEmpty()) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NO_VIDEO_FOUND
        )
    }
    return PlatformMediaOutcome.Resolved(
        options = options,
        title = video.optString("title")
            .takeIf { it.isNotBlank() },
        author = listOf(
            video.optString("sender_name"),
            video.optString("username")
        ).firstOrNull { it.isNotBlank() }
            ?.let { cleanChannelName(it) },
        thumbnailUrl = listOf(
            video.optString("big_poster"),
            video.optString("small_poster")
        ).firstOrNull { it.startsWith("https://") }
    )
}

/** استخراج فيديو Aparat العام من واجهته العامة. */
fun extractAparatVideo(url: String): PlatformMediaOutcome {
    val hash = extractAparatHash(url)
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NOT_SINGLE_VIDEO
        )
    val fetch = fetchPlatformPage(
        "https://www.aparat.com/etc/api/video/" +
            "videohash/$hash"
    )
    val resolved = when (fetch) {
        is PlatformFetch.NetworkError ->
            return PlatformMediaOutcome.Failed(
                PlatformFailureKind.NETWORK_FAILURE
            )
        is PlatformFetch.Body -> when {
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
                    parseAparatResponse(fetch.text, hash)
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
