package com.example.media

import org.json.JSONObject

/**
 * الجولة 29 (حزمة B) — توسعة المنصات: Bilibili (المنصة 37).
 * تصميم مثبت حياً (2026-12-14، بلا كوكيز وgzip فقط):
 * - واجهة `x/web-interface/view` تردّ 412 (حماية مخاطر)
 *   دائماً من بيئة الفحص فلا تُستخدم؛ صفحة الفيديو نفسها
 *   تحمل `videoData` مثبَّتاً على `bvid`/`aid` المطلوب
 *   بعنوانه وصاحبه (`owner.name`) وغلافه و`cid` وأجزائه
 *   (`pages`) وحقوقه (`rights`).
 * - `x/player/playurl?fnval=16` (DASH) بمرجع صفحة الفيديو
 *   يعيد نسخ AVC بأبعاد مقاسة وصوت mp4a منفصلاً يُدمج
 *   كما في يوتيوب. بلا تسجيل دخول السقف المثبت 480p
 *   (852×480) ولو أعلنت `accept_quality` أعلى — تُقدَّم
 *   المقاسة فقط. الملف التقدمي `fnval=0` قد يكون أعلى
 *   لكن أبعاده غير مقاسة في الرد فلا يُسمّى بجودة مدّعاة
 *   ولا يُقدَّم. HEVC/AV1 تُتخطى لتوافق الدمج/التشغيل.
 * - CDN ‏`*.bilivideo.com` يردّ 403 بلا Referer و206 به
 *   (مثبت حياً) — مرجعه في `mediaRefererForUrl`.
 * - غير الموجود: صفحة 200 بـ`videoData` فارغ (مثبت
 *   حياً) فيُصنَّف غير موجود بصدق. المدفوع
 *   (`rights.pay`/`ugc_pay`/`arc_pay` أو
 *   `is_upower_exclusive`) جدار صادق لا تجاوز.
 *
 * مستبعدون في هذه الجولة بالأدلة: Mixcloud (الموقع 403
 * تحدي Cloudflare، وواجهته العامة بلا رابط بث، وصفحة
 * widget تطبيق JS بلا رابط في HTML)، وLikee (الويب قشرة
 * JS وصفحة الحساب تُحوَّل للرئيسية بلا أي بيانات SSR)،
 * وTwitch (واجهة GQL تنتهي مهلتها 60ث ثلاث مرات من
 * بيئة الفحص وصفحة VOD قشرة بلا og) — لا يُضاف ما لم
 * يثبت حياً هنا، وقد يعمل من شبكة الهاتف.
 */

/** مرجع فيديو Bilibili واحد: BV أو av، وجزؤه (1-مبني). */
data class BilibiliRef(val id: String, val part: Int = 1)

private val BILIBILI_BV = Regex("BV[0-9A-Za-z]{10}")
private val BILIBILI_AV = Regex("av[0-9]{1,19}")

/** هل المضيف صفحة Bilibili نفسها (لا CDN وسائطها)؟ */
private fun isBilibiliPageHost(url: String): Boolean {
    val host = extractUrlHost(url) ?: return false
    return host == "bilibili.com" || host == "www.bilibili.com" ||
        host == "m.bilibili.com"
}

/**
 * مرجع فيديو واحد من `/video/BV…` أو `/video/av…` مع
 * `?p=` للجزء؛ null لغيرهما — القناة والبحث وbangumi
 * المرخَّص ليست فيديو مستخدم واحداً هنا.
 */
fun extractBilibiliRef(url: String): BilibiliRef? {
    if (!isBilibiliPageHost(url)) return null
    val segments = extractUrlPath(url).split('/')
        .filter { it.isNotEmpty() }
    if (segments.size != 2 || segments[0] != "video") return null
    val id = segments[1].takeIf {
        BILIBILI_BV.matches(it) || BILIBILI_AV.matches(it)
    } ?: return null
    val part = url.substringAfter('?', "").substringBefore('#')
        .split('&').firstOrNull { it.startsWith("p=") }
        ?.substringAfter('=')?.toIntOrNull()
        ?.takeIf { it in 1..1000 } ?: 1
    return BilibiliRef(id, part)
}

/** هل الرابط فيديو Bilibili واحد قانوني الشكل؟ */
fun isBilibiliVideoUrl(url: String): Boolean =
    extractBilibiliRef(url) != null

/** بيانات الفيديو المثبَّتة من `videoData` في الصفحة. */
data class BilibiliPageData(
    val cid: Long,
    val title: String?,
    val author: String?,
    val thumbnailUrl: String?
)

/** كائن JSON متوازن بدءاً من أول `{` بعد علامة ما. */
private fun balancedJsonObjectAfter(
    text: String,
    marker: String
): JSONObject? {
    val markerIndex = text.indexOf(marker)
    if (markerIndex < 0) return null
    val start = text.indexOf('{', markerIndex + marker.length)
    if (start < 0) return null
    var depth = 0
    var inString = false
    var escaped = false
    for (i in start until text.length) {
        val c = text[i]
        when {
            escaped -> escaped = false
            inString && c == '\\' -> escaped = true
            c == '"' -> inString = !inString
            !inString && c == '{' -> depth++
            !inString && c == '}' -> {
                depth--
                if (depth == 0) {
                    return try {
                        JSONObject(text.substring(start, i + 1))
                    } catch (_: Exception) {
                        null
                    }
                }
            }
        }
    }
    return null
}

/**
 * تحليل صفحة فيديو Bilibili — درز نقي للاختبار. التثبيت
 * على `bvid`/`aid` المطلوب حرفياً قبل أي حلّ: غياب
 * `videoData` = غير موجود (شكل الصفحة الحية لمعرّف
 * باطل)، وعدم تطابق المعرّف = تغيّر شكل، والمدفوع جدار.
 * `cid` من جزء `pages` المطلوب إن وُجد وإلا الرئيسي.
 */
fun parseBilibiliPage(
    html: String,
    ref: BilibiliRef
): Pair<BilibiliPageData?, PlatformFailureKind?> {
    val data = balancedJsonObjectAfter(html, "\"videoData\":")
        ?: return null to PlatformFailureKind.NO_VIDEO_FOUND
    // معرّف باطل حياً: videoData فارغ {"stat":{},"owner":{}}
    // بلا bvid/aid أصلاً — غير موجود لا تغيّر بنية.
    if (data.optString("bvid").isBlank() &&
        data.optLong("aid", 0L) <= 0L
    ) {
        return null to PlatformFailureKind.NO_VIDEO_FOUND
    }
    val pinned = if (ref.id.startsWith("BV")) {
        data.optString("bvid") == ref.id
    } else {
        data.optLong("aid", -1L).toString() ==
            ref.id.removePrefix("av")
    }
    if (!pinned) {
        return null to PlatformFailureKind.PAGE_STRUCTURE_CHANGED
    }
    val rights = data.optJSONObject("rights")
    val paid = rights != null && (
        rights.optInt("pay", 0) == 1 ||
            rights.optInt("ugc_pay", 0) == 1 ||
            rights.optInt("arc_pay", 0) == 1
        )
    if (paid || data.optBoolean("is_upower_exclusive", false)) {
        return null to PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
    }
    val pages = data.optJSONArray("pages")
    var cid = data.optLong("cid", 0L)
    var partTitle: String? = null
    if (pages != null && pages.length() > 0) {
        // البند 417: جزء خارج النطاق غير موجود صراحة —
        // قصّه لآخر جزء كان ينزّل جزءاً غير المطلوب صامتاً.
        if (ref.part < 1 || ref.part > pages.length()) {
            return null to PlatformFailureKind.NO_VIDEO_FOUND
        }
        val index = ref.part - 1
        val page = pages.optJSONObject(index)
        if (page != null) {
            val pageCid = page.optLong("cid", 0L)
            if (pageCid > 0) cid = pageCid
            if (pages.length() > 1) {
                partTitle = page.optString("part")
                    .takeIf { it.isNotBlank() }
            }
        }
    }
    if (cid <= 0) {
        return null to PlatformFailureKind.NO_VIDEO_FOUND
    }
    val title = data.optString("title").takeIf { it.isNotBlank() }
    val fullTitle = when {
        title != null && partTitle != null &&
            partTitle != title -> "$title - $partTitle"
        else -> title ?: partTitle
    }
    val pic = data.optString("pic")
        .takeIf { it.isNotBlank() && !it.contains("transparent.png") }
        ?.let {
            if (it.startsWith("http://")) {
                "https://" + it.removePrefix("http://")
            } else {
                it
            }
        }?.takeIf { it.startsWith("https://") }
    return BilibiliPageData(
        cid = cid,
        title = fullTitle,
        author = data.optJSONObject("owner")
            ?.optString("name")?.takeIf { it.isNotBlank() }
            ?.let { cleanChannelName(it) },
        thumbnailUrl = pic
    ) to null
}

/**
 * تحليل ردّ `playurl` DASH — درز نقي للاختبار. نسخ AVC
 * فقط بأبعادها المقاسة (تكرار الأبعاد يُحسم بأعلى
 * بت‌ريت)، أفضل صوت mp4a مصاحباً للدمج وخيار صوت فقط
 * أخيراً. كود غير صفر يُصنَّف: ‏-404 غير موجود،
 * و-403/-10403 جدار، وغيره رفض منصة.
 */
fun parseBilibiliPlayUrl(
    jsonText: String,
    page: BilibiliPageData
): PlatformMediaOutcome {
    val root = try {
        JSONObject(jsonText)
    } catch (_: Exception) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    }
    when (val code = root.optInt("code", -1)) {
        0 -> Unit
        -404 -> return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NO_VIDEO_FOUND
        )
        -403, -10403 -> return PlatformMediaOutcome.Failed(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
        )
        else -> return PlatformMediaOutcome.Failed(
            if (code == -412) {
                PlatformFailureKind.PLATFORM_BLOCKED
            } else {
                PlatformFailureKind.PAGE_STRUCTURE_CHANGED
            }
        )
    }
    val dash = root.optJSONObject("data")?.optJSONObject("dash")
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NO_VIDEO_FOUND
        )
    fun mediaUrl(node: JSONObject): String? =
        (node.optString("baseUrl").takeIf { it.isNotBlank() }
            ?: node.optString("base_url").takeIf { it.isNotBlank() })
            ?.takeIf { it.startsWith("https://") }

    val audio = dash.optJSONArray("audio")
    var bestAudioUrl: String? = null
    var bestAudioBandwidth = -1L
    if (audio != null) {
        for (i in 0 until audio.length()) {
            val node = audio.optJSONObject(i) ?: continue
            if (!node.optString("codecs").startsWith("mp4a")) continue
            val url = mediaUrl(node) ?: continue
            val bandwidth = node.optLong("bandwidth", 0L)
            if (bandwidth > bestAudioBandwidth) {
                bestAudioBandwidth = bandwidth
                bestAudioUrl = url
            }
        }
    }

    val video = dash.optJSONArray("video")
    val byDimensions =
        linkedMapOf<Pair<Int, Int>, Pair<Long, ResolvedMediaOption>>()
    if (video != null) {
        for (i in 0 until video.length()) {
            val node = video.optJSONObject(i) ?: continue
            if (!node.optString("codecs").startsWith("avc1")) continue
            val width = node.optInt("width", 0)
            val height = node.optInt("height", 0)
            if (width !in 16..16384 || height !in 16..16384) continue
            val url = mediaUrl(node) ?: continue
            val bandwidth = node.optLong("bandwidth", 0L)
            val key = width to height
            val existing = byDimensions[key]
            if (existing != null && existing.first >= bandwidth) continue
            byDimensions[key] = bandwidth to ResolvedMediaOption(
                quality = qualityForMeasuredDimensions(
                    MeasuredDimensions(width, height)
                ),
                url = url,
                audioUrl = bestAudioUrl,
                needsAudioMux = bestAudioUrl != null,
                expiresAtMs = extractMediaUrlExpiryMs(url) ?: 0L,
                width = width,
                height = height
            )
        }
    }
    if (byDimensions.isEmpty()) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NO_VIDEO_FOUND
        )
    }
    val options = byDimensions.values.map { it.second }
        .sortedBy { minOf(it.width, it.height) }
        .toMutableList()
    if (bestAudioUrl != null) {
        options += ResolvedMediaOption(
            quality = FacebookVideoQuality.AUDIO_ONLY,
            url = bestAudioUrl,
            expiresAtMs = extractMediaUrlExpiryMs(bestAudioUrl) ?: 0L
        )
    }
    return PlatformMediaOutcome.Resolved(
        options = options,
        title = page.title,
        author = page.author,
        thumbnailUrl = page.thumbnailUrl
    )
}

/**
 * أحجام خيارات Bilibili بفحص [probe] (درز نقي): خيار
 * الصوت حجمه وحده؛ الفيديو مع صوت مصاحب مجموعهما
 * وفشل أي فحص يبقيه مجهولاً؛ وبلا صوت مصاحب (فيديو
 * صامت أو صوت بترميز غير mp4a) حجم الفيديو وحده —
 * كان يُنسخ مجهولاً رغم نجاح فحصه (مهمة 1193).
 */
internal fun sizeBilibiliOptions(
    options: List<ResolvedMediaOption>,
    probe: (String) -> Long
): List<ResolvedMediaOption> {
    val cache = mutableMapOf<String, Long>()
    fun probed(url: String): Long = cache.getOrPut(url) { probe(url) }
    val audioOption = options.firstOrNull {
        it.quality == FacebookVideoQuality.AUDIO_ONLY
    }
    val audioSize = audioOption?.let { probed(it.url) } ?: -1L
    return options.map { option ->
        val own = probed(option.url)
        val total = when {
            option.quality == FacebookVideoQuality.AUDIO_ONLY -> own
            audioOption == null -> own
            own > 0 && audioSize > 0 -> own + audioSize
            else -> -1L
        }
        option.copy(sizeBytes = total)
    }
}

/** استخراج فيديو Bilibili العام: صفحة ثم playurl DASH. */
fun extractBilibiliVideo(url: String): PlatformMediaOutcome {
    val ref = extractBilibiliRef(url)
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NOT_SINGLE_VIDEO
        )
    val pageUrl = "https://www.bilibili.com/video/${ref.id}"
    val pageFetch = fetchPlatformPage(pageUrl)
    val page = when (pageFetch) {
        is PlatformFetch.NetworkError -> return PlatformMediaOutcome
            .Failed(PlatformFailureKind.NETWORK_FAILURE)
        is PlatformFetch.Body -> when {
            pageFetch.code == 404 -> return PlatformMediaOutcome
                .Failed(PlatformFailureKind.NO_VIDEO_FOUND)
            pageFetch.code == 401 || pageFetch.code == 403 ->
                return PlatformMediaOutcome.Failed(
                    PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
                )
            pageFetch.code !in 200..299 -> return PlatformMediaOutcome
                .Failed(PlatformFailureKind.PLATFORM_BLOCKED)
            else -> {
                val (data, failure) =
                    parseBilibiliPage(pageFetch.text, ref)
                if (data == null) {
                    return PlatformMediaOutcome.Failed(
                        failure ?: PlatformFailureKind.NO_VIDEO_FOUND
                    )
                }
                data
            }
        }
    }
    val idParam = if (ref.id.startsWith("BV")) {
        "bvid=${ref.id}"
    } else {
        "avid=${ref.id.removePrefix("av")}"
    }
    val playFetch = fetchPlatformPage(
        "https://api.bilibili.com/x/player/playurl" +
            "?$idParam&cid=${page.cid}&qn=80&fnval=16&fourk=1",
        extraHeaders = mapOf("Referer" to pageUrl)
    )
    return when (playFetch) {
        is PlatformFetch.NetworkError -> PlatformMediaOutcome.Failed(
            PlatformFailureKind.NETWORK_FAILURE
        )
        is PlatformFetch.Body -> when {
            playFetch.code !in 200..299 -> PlatformMediaOutcome.Failed(
                PlatformFailureKind.PLATFORM_BLOCKED
            )
            else -> when (
                val outcome =
                    parseBilibiliPlayUrl(playFetch.text, page)
            ) {
                is PlatformMediaOutcome.Failed -> outcome
                is PlatformMediaOutcome.Resolved -> {
                    // حجم فعلي بفحص Range (بمرجع Bilibili عبر
                    // mediaRefererForUrl): الفيديو + صوته
                    // المصاحب، وفشل أيٍّ يبقيه مجهولاً بصدق.
                    val sized = sizeBilibiliOptions(
                        outcome.options
                    ) { probeRemoteFileSize(it) }
                    outcome.copy(options = sized)
                }
            }
        }
    }
}
