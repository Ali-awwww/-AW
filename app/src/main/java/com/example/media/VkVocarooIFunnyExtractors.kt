package com.example.media

import okhttp3.Request
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * الجولة 27 (حزمة B) — توسعة المنصات: VK Video (32)
 * وVocaroo (33) وiFunny (34). تصاميم مثبتة حياً
 * بمحاكاة هاتف (ترويسات التطبيق نفسها، gzip فقط،
 * بلا كوكيز، بلا Accept-Encoding يدوي) على روابط
 * عامة حقيقية:
 *
 * - VK Video: صفحة المشاهدة تحوّل لزائر بلا حساب
 *   إلى تسجيل الدخول، لكن صفحة التضمين العامة
 *   `vkvideo.ru/video_ext.php?oid=<oid>&id=<id>`
 *   تحمل رمزاً مجهولاً (`anonym.…`، بلا حساب ولا
 *   كوكيز) به ترد واجهة `api.vkvideo.ru/method/
 *   video.get` بعنصر مثبَّت على `owner_id`/`id`،
 *   بعنوانه وقناته (`groups`/`profiles` مع
 *   `extended=1`) وغلافه ودرجات `files.mp4_<h>`
 *   المباشرة على okcdn.ru (Range 206 مثبت،
 *   `expires` بثواني epoch). `trailer` مقتطف
 *   ترويجي فلا يُقدَّم أبداً. غير الموجود يرد
 *   عنصراً `content_restricted=1` ورسالة
 *   «Video deleted» فيُصنَّف غياباً، وقيود
 *   العمر/البلد/الخصوصية جدرانها الصادقة.
 * - Vocaroo: الصفحة قشرة JS واحدة للموجود وغيره،
 *   لكن قشرتها نفسها تعلن قاعدة الوسائط
 *   `MEDIA_MP3_FILE_URL=https://media.vocaroo.com/mp3/`
 *   فيُبنى رابط المقطع من معرّفه ويُثبَت بفحص
 *   Range: الموجود 206 `audio/mpeg` بحجم كلي،
 *   وغير الموجود 404 JSON `not_found`. لا عنوان
 *   ولا قناة في المنصة فالعنوان اسم ملفها نفسه
 *   «Vocaroo <id>» ولا قناة مخترعة.
 * - iFunny: صفحة المنشور مرسومة خادمياً تحمل
 *   `og:url` مثبِّتاً على معرّف المنشور و`og:video`
 *   mp4 مباشراً على img.getfn.io (Range 206 مثبت)
 *   بأبعاد `og:video:width/height` المقاسة وغلاف
 *   ومؤلف `meta author`. منشور الصورة (`og:image`
 *   بلا فيديو) ليس ملف وسائط، وغير الموجود 404.
 *
 * مستبعدتان حياً بتوثيق لا بغياب محاولة:
 * - 9GAG: صفحة المنشور وواجهته `/v1/post` تردّان
 *   403 «Just a moment...» (جدار Cloudflare) للموجود
 *   والوهمي معاً من شبكة الخروج؛ رابط CDN وحده
 *   يُبنى من المعرّف لكن بلا صفحة لا يُتحقق من
 *   حذف/تقييد عمر/عنوان — لا تنفيذ بالتخمين
 *   (درس Newgrounds في الجولة 26).
 * - Coub مرشحة الجولة لكنها موجودة أصلاً (المنصة
 *   28 منذ الجولة 25) فلا تُعاد.
 */

// ---------------------------------------------------------------------
// VK Video (32)
// ---------------------------------------------------------------------

private val VK_HOSTS = setOf(
    "vk.com", "www.vk.com", "m.vk.com",
    "vk.ru", "www.vk.ru",
    "vkvideo.ru", "www.vkvideo.ru", "m.vkvideo.ru"
)

private val VK_VIDEO_SEGMENT =
    Regex("""(?:video|clip)(-?\d{1,20})_(\d{1,20})""")

/** مرجع فيديو VK واحد: مالك ومعرّف. */
data class VkVideoRef(val ownerId: Long, val videoId: Long)

/** فكّ ترميز %XX مرة واحدة؛ التسلسل الفاسد يبقى حرفياً. */
private fun percentDecodeOnce(value: String): String {
    if ('%' !in value) return value
    val bytes = java.io.ByteArrayOutputStream()
    var i = 0
    while (i < value.length) {
        val hex = if (value[i] == '%' && i + 2 < value.length) {
            value.substring(i + 1, i + 3).toIntOrNull(16)
        } else {
            null
        }
        if (hex != null) {
            bytes.write(hex)
            i += 3
        } else {
            bytes.write(value[i].toString().toByteArray(Charsets.UTF_8))
            i++
        }
    }
    return String(bytes.toByteArray(), Charsets.UTF_8)
}

/**
 * مرجع فيديو من `video<oid>_<id>`/`clip<oid>_<id>`
 * على مضيفات VK نفسها حصراً، أو تضمين
 * `video_ext.php?oid=&id=`، أو `z=video…` في رابط
 * منشور. صفحة قناة/قائمة ليست فيديو واحداً.
 */
fun extractVkVideoRef(url: String): VkVideoRef? {
    val host = extractUrlHost(url) ?: return null
    if (host !in VK_HOSTS) return null
    val segments = extractUrlPath(url).split('/')
        .filter { it.isNotEmpty() }
    val query = url.substringAfter('?', "")
        .substringBefore('#')
    val params = query.split('&').mapNotNull { part ->
        val key = part.substringBefore('=', "")
        val value = part.substringAfter('=', "")
        if (key.isEmpty() || value.isEmpty()) {
            null
        } else {
            key to value
        }
    }.toMap()
    if (segments == listOf("video_ext.php")) {
        val owner = params["oid"]?.toLongOrNull()
        val video = params["id"]?.toLongOrNull()
        return if (owner != null && owner != 0L &&
            video != null && video > 0
        ) {
            VkVideoRef(owner, video)
        } else {
            null
        }
    }
    val candidate = segments.firstOrNull()
        ?.takeIf { VK_VIDEO_SEGMENT.matches(it) }
        // البند 1074: قيمة z تأتي مرمّزة (%2F) في روابط
        // المشاركة الشائعة — فكّ ترميزها مرة واحدة قبل
        // القطع عند / (لا مرتين: %252F يبقى مرمّزاً).
        ?: params["z"]?.let { percentDecodeOnce(it) }
            ?.substringBefore('/')
            ?.takeIf { VK_VIDEO_SEGMENT.matches(it) }
        ?: return null
    val match = VK_VIDEO_SEGMENT.matchEntire(candidate)
        ?: return null
    val owner = match.groupValues[1].toLongOrNull()
        ?: return null
    val video = match.groupValues[2].toLongOrNull()
        ?: return null
    if (owner == 0L || video <= 0) return null
    return VkVideoRef(owner, video)
}

/** هل الرابط فيديو VK واحد قانوني الشكل؟ */
fun isVkVideoUrl(url: String): Boolean =
    extractVkVideoRef(url) != null

/** قيمة منطقية بصيغ VK: 1/true/"1". */
private fun vkTruthy(value: Any?): Boolean = when (value) {
    is Boolean -> value
    is Number -> value.toInt() != 0
    is String -> value == "1" || value.equals("true", true)
    else -> false
}

/** تصنيف قيد VK من رسالته الصريحة؛ غيرها جدار دخول. */
private fun vkRestrictionKind(message: String): PlatformFailureKind {
    val text = message.lowercase()
    return when {
        "deleted" in text || "not found" in text ||
            "removed" in text || "unavailable" in text ->
            PlatformFailureKind.NO_VIDEO_FOUND
        "age" in text || "18+" in text || "adult" in text ->
            PlatformFailureKind.AGE_RESTRICTED
        "country" in text || "region" in text ||
            "geo" in text ->
            PlatformFailureKind.GEO_BLOCKED
        else -> PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
    }
}

private val VK_MP4_KEY = Regex("""mp4_(\d{3,4})""")

/**
 * تحليل ردّ `video.get` — درز نقي للاختبار.
 * الجدران قبل أي حلّ: خطأ الواجهة، خاص، بث
 * مباشر، قيد محتوى بلا ملفات. ثم التثبيت على
 * `owner_id`/`id` المطلوبين ودرجات `files.mp4_<h>`
 * على okcdn.ru حصراً — `trailer` لا يُقرأ أبداً.
 */
fun parseVkVideoResponse(
    jsonText: String,
    ref: VkVideoRef
): PlatformMediaOutcome {
    val root = try {
        JSONObject(jsonText)
    } catch (_: Exception) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    }
    root.optJSONObject("error")?.let { error ->
        val message = error.optString("error_msg")
        val code = error.optInt("error_code", -1)
        return PlatformMediaOutcome.Failed(
            when {
                message.isNotBlank() &&
                    vkRestrictionKind(message) ==
                    PlatformFailureKind.NO_VIDEO_FOUND ->
                    PlatformFailureKind.NO_VIDEO_FOUND
                code in setOf(7, 15, 18, 204) ->
                    PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
                else -> PlatformFailureKind.PLATFORM_BLOCKED
            }
        )
    }
    val items = root.optJSONObject("response")
        ?.optJSONArray("items")
    val item = items?.optJSONObject(0)
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NO_VIDEO_FOUND
        )
    if (item.optLong("owner_id", 0L) != ref.ownerId ||
        item.optLong("id", 0L) != ref.videoId
    ) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    }
    if (vkTruthy(item.opt("is_private"))) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
        )
    }
    val type = item.optString("type").lowercase()
    val liveStatus = item.optString("live_status").lowercase()
    if (type == "live" || vkTruthy(item.opt("is_live")) ||
        liveStatus in setOf("started", "upcoming", "live")
    ) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.LIVE_STREAM
        )
    }
    val files = item.optJSONObject("files")
    val tiers = mutableListOf<Pair<Int, String>>()
    if (files != null) {
        val keys = files.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val height = VK_MP4_KEY.matchEntire(key)
                ?.groupValues?.get(1)?.toIntOrNull()
                ?: continue
            if (height !in 100..4320) continue
            val mediaUrl = files.optString(key)
                .takeIf { it.startsWith("https://") }
                ?: continue
            val mediaHost = extractUrlHost(mediaUrl)
            if (mediaHost == null ||
                !isHostOrSubdomain(mediaHost, "okcdn.ru")
            ) {
                continue
            }
            tiers += height to mediaUrl
        }
    }
    if (tiers.isEmpty()) {
        val restriction = item.optJSONObject("restriction")
        val message = listOf(
            item.optString("content_restricted_message"),
            restriction?.optString("text").orEmpty(),
            restriction?.optString("title").orEmpty()
        ).firstOrNull { it.isNotBlank() }.orEmpty()
        return PlatformMediaOutcome.Failed(
            if (vkTruthy(item.opt("content_restricted")) ||
                restriction != null
            ) {
                vkRestrictionKind(message)
            } else {
                PlatformFailureKind.NO_VIDEO_FOUND
            }
        )
    }
    val itemWidth = item.optInt("width", 0)
        .takeIf { it in 16..16384 } ?: 0
    val itemHeight = item.optInt("height", 0)
        .takeIf { it in 16..16384 } ?: 0
    val options = tiers
        .distinctBy { it.first }
        .sortedByDescending { it.first }
        .map { (tier, mediaUrl) ->
            // أبعاد الدرجة من أبعاد العنصر المقاسة
            // بمقياس الدرجة إلى بعده الأقصر؛ بلا
            // أبعاد عنصر يبقى الارتفاع وحده مقاساً.
            var width = 0
            var height = tier
            if (itemWidth > 0 && itemHeight > 0) {
                val scale = minOf(
                    1.0,
                    tier.toDouble() /
                        minOf(itemWidth, itemHeight)
                )
                width = (itemWidth * scale).roundToInt()
                height = (itemHeight * scale).roundToInt()
            }
            ResolvedMediaOption(
                quality = qualityForMeasuredHeight(
                    minOf(width.takeIf { it > 0 } ?: tier, height)
                ),
                url = mediaUrl,
                // الجولة 34 (حزمة B): expires بثواني epoch
                // — الدالة المشتركة تضربها في 1000 وتفحص
                // النطاق، فلا يُحفظ الانتهاء عام 1970.
                expiresAtMs = extractMediaUrlExpiryMs(mediaUrl)
                    ?: 0L,
                width = width,
                height = height
            )
        }
    val response = root.optJSONObject("response")
    val author = if (ref.ownerId < 0) {
        val groups = response?.optJSONArray("groups")
        (0 until (groups?.length() ?: 0))
            .firstNotNullOfOrNull { index ->
                groups?.optJSONObject(index)
                    ?.takeIf {
                        it.optLong("id", 0L) == -ref.ownerId
                    }
                    ?.optString("name")
            }
    } else {
        val profiles = response?.optJSONArray("profiles")
        (0 until (profiles?.length() ?: 0))
            .firstNotNullOfOrNull { index ->
                profiles?.optJSONObject(index)
                    ?.takeIf {
                        it.optLong("id", 0L) == ref.ownerId
                    }
                    ?.let { profile ->
                        listOf(
                            profile.optString("first_name"),
                            profile.optString("last_name")
                        ).filter { it.isNotBlank() }
                            .joinToString(" ")
                    }
            }
    }?.takeIf { it.isNotBlank() }
        ?.let { cleanChannelName(it) }
    val images = item.optJSONArray("image")
    val thumbnail = (0 until (images?.length() ?: 0))
        .mapNotNull { index -> images?.optJSONObject(index) }
        .maxByOrNull { it.optInt("width", 0) }
        ?.optString("url")
        ?.takeIf { it.startsWith("https://") }
    return PlatformMediaOutcome.Resolved(
        options = options,
        title = item.optString("title")
            .takeIf { it.isNotBlank() },
        author = author,
        thumbnailUrl = thumbnail
    )
}

private val VK_ANONYM_TOKEN =
    Regex(""""access_token"\s*:\s*"(anonym\.[^"]+)"""")

/** استخراج فيديو VK العام: تضمين عام ثم واجهته. */
fun extractVkVideo(url: String): PlatformMediaOutcome {
    val ref = extractVkVideoRef(url)
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NOT_SINGLE_VIDEO
        )
    val embed = fetchPlatformPage(
        "https://vkvideo.ru/video_ext.php" +
            "?oid=${ref.ownerId}&id=${ref.videoId}&hd=1"
    )
    val token = when (embed) {
        is PlatformFetch.NetworkError ->
            return PlatformMediaOutcome.Failed(
                PlatformFailureKind.NETWORK_FAILURE
            )
        is PlatformFetch.Body -> when {
            embed.code == 404 ->
                return PlatformMediaOutcome.Failed(
                    PlatformFailureKind.NO_VIDEO_FOUND
                )
            embed.code == 401 || embed.code == 403 ->
                return PlatformMediaOutcome.Failed(
                    PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
                )
            embed.code !in 200..299 ->
                return PlatformMediaOutcome.Failed(
                    PlatformFailureKind.PLATFORM_BLOCKED
                )
            else -> VK_ANONYM_TOKEN.find(embed.text)
                ?.groupValues?.get(1)
                ?: return PlatformMediaOutcome.Failed(
                    PlatformFailureKind.PAGE_STRUCTURE_CHANGED
                )
        }
    }
    val api = fetchPlatformPage(
        "https://api.vkvideo.ru/method/video.get" +
            "?videos=${ref.ownerId}_${ref.videoId}" +
            "&extended=1&v=5.291&access_token=$token"
    )
    val resolved = when (api) {
        is PlatformFetch.NetworkError ->
            return PlatformMediaOutcome.Failed(
                PlatformFailureKind.NETWORK_FAILURE
            )
        is PlatformFetch.Body -> when {
            api.code == 401 || api.code == 403 ->
                return PlatformMediaOutcome.Failed(
                    PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
                )
            api.code !in 200..299 ->
                return PlatformMediaOutcome.Failed(
                    PlatformFailureKind.PLATFORM_BLOCKED
                )
            else -> when (
                val outcome = parseVkVideoResponse(api.text, ref)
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
// Vocaroo (33)
// ---------------------------------------------------------------------

private val VOCAROO_ID = Regex("[A-Za-z0-9]{6,32}")

private val VOCAROO_RESERVED = setOf(
    "embed", "privacy", "apps", "api", "login",
    "signup", "terms", "about", "help"
)

/**
 * معرّف تسجيل Vocaroo من `/<id>` أو `/embed/<id>`
 * أو القديم `/i/s<id>` (يحوّل حياً إلى `/<id>`) على
 * vocaroo.com أو قصيره voca.ro حصراً.
 */
fun extractVocarooId(url: String): String? {
    val host = extractUrlHost(url) ?: return null
    if (host != "vocaroo.com" && host != "www.vocaroo.com" &&
        host != "voca.ro" && host != "www.voca.ro"
    ) {
        return null
    }
    val segments = extractUrlPath(url).split('/')
        .filter { it.isNotEmpty() }
    val candidate = when {
        segments.size == 1 -> segments[0]
        segments.size == 2 && segments[0] == "embed" ->
            segments[1]
        segments.size == 2 && segments[0] == "i" &&
            segments[1].startsWith("s") ->
            segments[1].drop(1)
        else -> return null
    }
    if (candidate.lowercase() in VOCAROO_RESERVED) return null
    return candidate.takeIf { VOCAROO_ID.matches(it) }
}

/** هل الرابط تسجيل Vocaroo واحد قانوني الشكل؟ */
fun isVocarooRecordingUrl(url: String): Boolean =
    extractVocarooId(url) != null

/**
 * نتيجة فحص Range لملف Vocaroo — درز نقي.
 * الموجود 206/200 صوتي، وغير الموجود 404،
 * والجدار 401/403؛ غيرها حظر منصة بصدق.
 */
fun vocarooProbeOutcome(
    code: Int,
    contentType: String?,
    sizeBytes: Long,
    recordingId: String
): PlatformMediaOutcome {
    val type = contentType?.substringBefore(';')
        ?.trim()?.lowercase().orEmpty()
    return when {
        code == 404 -> PlatformMediaOutcome.Failed(
            PlatformFailureKind.NO_VIDEO_FOUND
        )
        code == 401 || code == 403 ->
            PlatformMediaOutcome.Failed(
                PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
            )
        (code == 206 || code in 200..299) &&
            type.startsWith("audio/") ->
            PlatformMediaOutcome.Resolved(
                options = listOf(
                    ResolvedMediaOption(
                        quality = FacebookVideoQuality.AUDIO_ONLY,
                        url = "https://media.vocaroo.com/mp3/" +
                            recordingId,
                        sizeBytes = sizeBytes
                    )
                ),
                // اسم ملف المنصة نفسها؛ لا عنوان
                // ولا قناة عندها فلا يُخترعان.
                title = "Vocaroo $recordingId"
            )
        code in 200..299 -> PlatformMediaOutcome.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
        else -> PlatformMediaOutcome.Failed(
            PlatformFailureKind.PLATFORM_BLOCKED
        )
    }
}

/** استخراج تسجيل Vocaroo العام بفحص Range مثبِّت. */
fun extractVocarooAudio(url: String): PlatformMediaOutcome {
    val recordingId = extractVocarooId(url)
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NOT_SINGLE_VIDEO
        )
    val mediaUrl = "https://media.vocaroo.com/mp3/$recordingId"
    return try {
        val builder = Request.Builder().url(mediaUrl)
            .header("Range", "bytes=0-0")
        for ((name, value) in browserRequestHeaders()) {
            builder.header(name, value)
        }
        val response = platformHttpClient()
            .newCall(builder.get().build()).execute()
        try {
            vocarooProbeOutcome(
                code = response.code,
                contentType = response.header("Content-Type"),
                sizeBytes = remoteProbeSizeBytes(
                    code = response.code,
                    contentType = response.header("Content-Type"),
                    contentRange =
                        response.header("Content-Range"),
                    contentLength =
                        response.header("Content-Length")
                ),
                recordingId = recordingId
            )
        } finally {
            response.close()
        }
    } catch (_: Exception) {
        PlatformMediaOutcome.Failed(
            PlatformFailureKind.NETWORK_FAILURE
        )
    }
}

// ---------------------------------------------------------------------
// iFunny (34)
// ---------------------------------------------------------------------

private val IFUNNY_KINDS = setOf("video", "picture", "meme")
private val IFUNNY_ID = Regex("[A-Za-z0-9]{5,16}")

/** مرجع منشور iFunny واحد: نوعه ومقطعه ومعرّفه. */
data class IFunnyRef(
    val kind: String,
    val segment: String,
    val id: String
)

/**
 * مرجع منشور من `/<kind>/<slug>-<id>` أو
 * `/<kind>/<id>` على ifunny.co نفسه حصراً؛
 * صفحة مستخدم/قناة ليست منشوراً واحداً.
 */
fun extractIFunnyRef(url: String): IFunnyRef? {
    val host = extractUrlHost(url) ?: return null
    if (host != "ifunny.co" && host != "www.ifunny.co") {
        return null
    }
    val segments = extractUrlPath(url).split('/')
        .filter { it.isNotEmpty() }
    if (segments.size != 2 || segments[0] !in IFUNNY_KINDS) {
        return null
    }
    val segment = segments[1]
    val id = segment.substringAfterLast('-')
    if (!IFUNNY_ID.matches(id)) return null
    return IFunnyRef(segments[0], segment, id)
}

/** هل الرابط منشور iFunny واحد قانوني الشكل؟ */
fun isIFunnyPostUrl(url: String): Boolean =
    extractIFunnyRef(url) != null

private fun ifunnyMetaContent(html: String, key: String): String? {
    val patterns = listOf(
        Regex(
            """<meta[^>]+(?:property|name)="${Regex.escape(key)}" """ +
                """content="([^"]*)""""
        ),
        Regex(
            """<meta[^>]+content="([^"]*)" """ +
                """(?:property|name)="${Regex.escape(key)}""""
        )
    )
    return patterns.firstNotNullOfOrNull { pattern ->
        pattern.find(html)?.groupValues?.get(1)
            ?.let { unescapeHtmlEntities(it) }
            ?.takeIf { it.isNotBlank() }
    }
}

/** علامات تقييد عمر صريحة بصيغة بيانات لا كلمة في عنوان. */
private val IFUNNY_AGE_MARKERS = listOf(
    "\"nsfw\":true", "\"nsfw\": true",
    "\"is_nsfw\":true", "\"is_nsfw\": true",
    "\"isNsfw\":true", "\"isNsfw\": true"
)

/**
 * تحليل صفحة منشور iFunny — درز نقي للاختبار.
 * التثبيت: `og:url` على معرّف المنشور نفسه،
 * و`og:video` mp4 على نطاق وسائط iFunny
 * (getfn.io/ifcdn.co) بأبعاده المقاسة. صورة بلا
 * فيديو ليست ملف وسائط.
 */
fun parseIFunnyPage(
    html: String,
    ref: IFunnyRef
): PlatformMediaOutcome {
    val lower = html.lowercase()
    if (IFUNNY_AGE_MARKERS.any { it in lower } ||
        ifunnyMetaContent(html, "rating")
            ?.equals("adult", ignoreCase = true) == true
    ) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.AGE_RESTRICTED
        )
    }
    val ogUrl = ifunnyMetaContent(html, "og:url")
    if (ogUrl == null ||
        extractIFunnyRef(ogUrl)?.id != ref.id
    ) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    }
    val videoUrl = listOf("og:video", "og:video:url")
        .firstNotNullOfOrNull { ifunnyMetaContent(html, it) }
        ?.takeIf {
            it.startsWith("https://") &&
                it.substringBefore('?')
                    .endsWith(".mp4", ignoreCase = true)
        }
    if (videoUrl == null) {
        return PlatformMediaOutcome.Failed(
            if (ifunnyMetaContent(html, "og:image") != null) {
                PlatformFailureKind.NOT_MEDIA_FILE
            } else {
                PlatformFailureKind.NO_VIDEO_FOUND
            }
        )
    }
    val videoHost = extractUrlHost(videoUrl)
    if (videoHost == null ||
        (!isHostOrSubdomain(videoHost, "getfn.io") &&
            !isHostOrSubdomain(videoHost, "ifcdn.co"))
    ) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    }
    val width = ifunnyMetaContent(html, "og:video:width")
        ?.toIntOrNull()?.takeIf { it in 16..16384 } ?: 0
    val height = ifunnyMetaContent(html, "og:video:height")
        ?.toIntOrNull()?.takeIf { it in 16..16384 } ?: 0
    val dimensions = if (width > 0 && height > 0) {
        MeasuredDimensions(width, height)
    } else {
        null
    }
    val title = ifunnyMetaContent(html, "og:title")
        ?.removeSuffix(" - iFunny")
        ?.takeIf { it.isNotBlank() }
    return PlatformMediaOutcome.Resolved(
        options = listOf(
            ResolvedMediaOption(
                quality = qualityForMeasuredDimensions(dimensions),
                url = videoUrl,
                expiresAtMs =
                    extractMediaUrlExpiryMs(videoUrl) ?: 0L,
                width = width,
                height = height
            )
        ),
        title = title,
        author = ifunnyMetaContent(html, "author")
            ?.let { cleanChannelName(it) },
        thumbnailUrl = ifunnyMetaContent(html, "og:image")
            ?.takeIf { it.startsWith("https://") }
    )
}

/** استخراج منشور iFunny العام من صفحة منشوره. */
fun extractIFunnyVideo(url: String): PlatformMediaOutcome {
    val ref = extractIFunnyRef(url)
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NOT_SINGLE_VIDEO
        )
    val fetch = fetchPlatformPage(
        "https://ifunny.co/${ref.kind}/${ref.segment}"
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
                val outcome = parseIFunnyPage(fetch.text, ref)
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
