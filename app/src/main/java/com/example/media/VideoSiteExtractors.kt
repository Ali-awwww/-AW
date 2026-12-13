package com.example.media

import org.json.JSONObject
import java.net.URLEncoder

/**
 * مستخرجات فيميو وديلي موشن وساوند كلاود (أمر علي
 * 2026-12-12: دعم جميع المنصات). مثبت حياً بلا كوكيز
 * وبلا تسجيل دخول وبلا Accept-Encoding يدوي:
 * - Vimeo: oEmbed للبيانات، وconfig المشغّل للملفات
 *   (محجوب من بيئة الفحص بـ403 — قد يعمل على الهاتف؛
 *   عند الحجب رسالة صادقة لا ادعاء نجاح).
 * - Dailymotion: metadata المشغّل يعطي HLS موقّعاً
 *   (الـCDN رفض curl هنا بـ403 — يُجرَّب من التطبيق).
 * - SoundCloud: hydration الصفحة + api-v2؛ ملف صريح
 *   فقط حين policy=ALLOW، والمشفَّر يُرفَض بصدق.
 */

private fun qualityForHeightValue(height: Int): FacebookVideoQuality =
    qualityForMeasuredHeight(height)

/** معرّف فيديو فيميو الرقمي من الرابط؛ null لغيره. */
fun extractVimeoVideoId(url: String): String? =
    extractVimeoVideoRef(url)?.first

/**
 * الجولة 15 (تدقيق P2) — مرجع فيديو فيميو: المعرّف
 * وhash الرابط غير المدرج إن وُجد (`/id/hash` أو
 * `?h=hash` في روابط المشغّل). كان الـhash يُسقَط فيفشل
 * الفيديو غير المدرج كأنه خاص. null لغير الفيديوهات.
 */
fun extractVimeoVideoRef(url: String): Pair<String, String?>? {
    val segments = extractUrlPath(url).split('/').filter { it.isNotEmpty() }
    val idIndex = segments.indexOfLast {
        it.all { c -> c.isDigit() } && it.length >= 6
    }
    if (idIndex < 0) return null
    val id = segments[idIndex]
    val queryHash = url.substringAfter('?', "").substringBefore('#')
        .split('&').firstOrNull { it.startsWith("h=") }
        ?.substringAfter('=')?.takeIf { it.isNotBlank() }
    val pathHash = segments.getOrNull(idIndex + 1)?.takeIf {
        it.length >= 6 && it.all { c -> c.isLetterOrDigit() }
    }
    return id to (queryHash ?: pathHash)
}

/** خيارات فيميو من JSON config المشغّل — خالصة للاختبار. */
fun vimeoConfigOptions(jsonText: String): List<ResolvedMediaOption> {
    val root = try {
        JSONObject(jsonText)
    } catch (_: Exception) {
        return emptyList()
    }
    val files = root.optJSONObject("request")?.optJSONObject("files") ?: return emptyList()
    val byQuality = linkedMapOf<FacebookVideoQuality, ResolvedMediaOption>()
    val progressive = files.optJSONArray("progressive")
    if (progressive != null) {
        for (i in 0 until progressive.length()) {
            val file = progressive.optJSONObject(i) ?: continue
            val fileUrl = file.optString("url").takeIf { it.isNotBlank() } ?: continue
            val quality = qualityForHeightValue(file.optInt("height", 0))
            if (quality !in byQuality) {
                byQuality[quality] = ResolvedMediaOption(quality, fileUrl)
            }
        }
    }
    if (byQuality.isEmpty()) {
        val hls = files.optJSONObject("hls")
        val cdns = hls?.optJSONObject("cdns")
        // CDN الافتراضي المعلن أولاً ثم أي CDN متاح.
        val defaultCdn = hls?.optString("default_cdn")
            ?.takeIf { it.isNotBlank() }
        var hlsUrl = defaultCdn?.let {
            cdns?.optJSONObject(it)?.optString("url")
                ?.takeIf { url -> url.isNotBlank() }
        }
        if (hlsUrl == null && cdns != null) {
            val keys = cdns.keys()
            while (keys.hasNext() && hlsUrl == null) {
                hlsUrl = cdns.optJSONObject(keys.next())
                    ?.optString("url")?.takeIf { it.isNotBlank() }
            }
        }
        if (hlsUrl != null) {
            // الجولة 15: HLS لا يُسمّى HD ادعاءً — جودته
            // أعلى ارتفاع حقيقي في streams (تحقق حي
            // 2026-12-13: quality "720p" وأخواتها)، وإلا
            // ارتفاع الفيديو نفسه، وإلا UNKNOWN بصدق.
            val streamHeight = listOf("streams", "streams_avc")
                .flatMap { key ->
                    val array = hls?.optJSONArray(key)
                    if (array == null) {
                        emptyList()
                    } else {
                        (0 until array.length()).mapNotNull { i ->
                            array.optJSONObject(i)?.optString("quality")
                                ?.removeSuffix("p")?.toIntOrNull()
                        }
                    }
                }.maxOrNull() ?: 0
            val height = if (streamHeight > 0) {
                streamHeight
            } else {
                root.optJSONObject("video")?.optInt("height", 0) ?: 0
            }
            val quality = qualityForHeightValue(height)
            byQuality[quality] = ResolvedMediaOption(quality, hlsUrl)
        }
    }
    val order = listOf(
        FacebookVideoQuality.SD, FacebookVideoQuality.P360,
        FacebookVideoQuality.P480, FacebookVideoQuality.P720,
        FacebookVideoQuality.P1080, FacebookVideoQuality.HD,
        FacebookVideoQuality.UNKNOWN
    )
    return order.mapNotNull { byQuality[it] }
}

/**
 * تصنيف فشل فيميو من رمزي oEmbed وconfig (درز نقي):
 * 403 بلا عنوان كان يُصنَّف جدار دخول رغم أنه قد يكون
 * حجباً (تدقيق P2). oEmbed ناجح + config محجوب = حجب؛
 * oEmbed 404 = غير موجود؛ oEmbed محجوب أيضاً = خاص/غير
 * مدرج بلا hash؛ غير ذلك حجب مؤقت قابل لإعادة الفحص.
 */
fun vimeoFailureKind(oembedCode: Int, configCode: Int): PlatformFailureKind =
    when {
        oembedCode == 404 || configCode == 404 ->
            PlatformFailureKind.NO_VIDEO_FOUND
        oembedCode in 200..299 ->
            PlatformFailureKind.PLATFORM_BLOCKED
        oembedCode == 401 || oembedCode == 403 ->
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
        else -> PlatformFailureKind.PLATFORM_BLOCKED
    }

fun extractVimeoVideo(url: String): PlatformMediaOutcome {
    val (videoId, hash) = extractVimeoVideoRef(url)
        ?: return PlatformMediaOutcome.Failed(PlatformFailureKind.NOT_SINGLE_VIDEO)
    // hash غير المدرج يرافق كل طلب كما في الرابط الأصلي.
    val pageUrl = "https://vimeo.com/$videoId" +
        if (hash != null) "/$hash" else ""
    var title: String? = null
    var author: String? = null
    var thumbnail: String? = null
    var oembedCode = -1
    val oembed = fetchPlatformPage(
        "https://vimeo.com/api/oembed.json?url=" +
            URLEncoder.encode(pageUrl, "UTF-8")
    )
    if (oembed is PlatformFetch.Body) {
        oembedCode = oembed.code
        if (oembed.code in 200..299) {
            try {
                val json = JSONObject(oembed.text)
                title = json.optString("title").takeIf { it.isNotBlank() }
                author = json.optString("author_name").takeIf { it.isNotBlank() }
                thumbnail = json.optString("thumbnail_url").takeIf { it.isNotBlank() }
            } catch (_: Exception) {
                // بيانات وصفية اختيارية — الملف هو الأساس.
            }
        }
    }
    val config = fetchPlatformPage(
        "https://player.vimeo.com/video/$videoId/config" +
            if (hash != null) "?h=$hash" else "",
        mapOf("Referer" to pageUrl)
    )
    return when (config) {
        is PlatformFetch.NetworkError ->
            PlatformMediaOutcome.Failed(PlatformFailureKind.NETWORK_FAILURE)
        is PlatformFetch.Body -> {
            if (config.code !in 200..299) {
                PlatformMediaOutcome.Failed(
                    vimeoFailureKind(oembedCode, config.code)
                )
            } else {
                val options = vimeoConfigOptions(config.text)
                if (options.isEmpty()) {
                    PlatformMediaOutcome.Failed(PlatformFailureKind.PAGE_STRUCTURE_CHANGED)
                } else {
                    PlatformMediaOutcome.Resolved(options, title, author, thumbnail)
                }
            }
        }
    }
}

/** معرّف فيديو ديلي موشن من الرابط؛ null لغيره. */
fun extractDailymotionVideoId(url: String): String? {
    val host = extractUrlHost(url) ?: return null
    val segments = extractUrlPath(url).split('/').filter { it.isNotEmpty() }
    return when {
        isHostOrSubdomain(host, "dai.ly") -> segments.firstOrNull()
        segments.firstOrNull() == "video" && segments.size >= 2 ->
            segments[1].substringBefore('_').takeIf { it.isNotBlank() }
        else -> null
    }
}

/** نتيجة ديلي موشن من JSON metadata — خالصة للاختبار. */
fun dailymotionMetadataOutcome(jsonText: String): PlatformMediaOutcome {
    val root = try {
        JSONObject(jsonText)
    } catch (_: Exception) {
        return PlatformMediaOutcome.Failed(PlatformFailureKind.PAGE_STRUCTURE_CHANGED)
    }
    if (root.optBoolean("private") || root.optBoolean("protected_delivery") ||
        root.optBoolean("is_password_protected")
    ) {
        return PlatformMediaOutcome.Failed(PlatformFailureKind.LOGIN_WALL_OR_PRIVATE)
    }
    // الجولة 15 (تدقيق P2): كائن error — الحجب الجغرافي
    // كان يعطي «لم أجد فيديو». نص الخطأ نفسه يحسم: بلد/
    // منطقة/غير متاح في بلدك = GEO_BLOCKED بصدق.
    val error = root.optJSONObject("error")
    if (error != null) {
        val errorText = listOf(
            error.optString("title"), error.optString("message"),
            error.optString("code")
        ).joinToString(" ").lowercase()
        val geo = listOf(
            "country", "region", "geoblock", "geo-block",
            "not available in your", "in your area"
        ).any { errorText.contains(it) }
        return PlatformMediaOutcome.Failed(
            if (geo) {
                PlatformFailureKind.GEO_BLOCKED
            } else {
                PlatformFailureKind.NO_VIDEO_FOUND
            }
        )
    }
    val title = root.optString("title").takeIf { it.isNotBlank() }
    val author = root.optJSONObject("owner")
        ?.optString("screenname")?.takeIf { it.isNotBlank() }
    val thumbnails = root.optJSONObject("thumbnails")
    val thumbnail = listOf("720", "480", "360").firstNotNullOfOrNull { size ->
        thumbnails?.optString(size)?.takeIf { it.isNotBlank() }
    }
    // كل الدرجات المعلنة لا auto وحده: مفاتيح رقمية
    // (ارتفاع حقيقي) بملفاتها، وauto HLS بجودة أعلى
    // ارتفاع في stream_formats (تحقق حي 2026-12-13:
    // {"380":"fMP4",...,"1080":"fMP4"} مع auto وحده) —
    // لا HD مدّعاة، وبلا ارتفاع معروف UNKNOWN.
    val qualities = root.optJSONObject("qualities")
    val byQuality = linkedMapOf<FacebookVideoQuality, ResolvedMediaOption>()
    var autoHlsUrl: String? = null
    if (qualities != null) {
        val keys = qualities.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val entries = qualities.optJSONArray(key) ?: continue
            for (i in 0 until entries.length()) {
                val entry = entries.optJSONObject(i) ?: continue
                val entryUrl = entry.optString("url")
                    .takeIf { it.isNotBlank() } ?: continue
                val height = key.toIntOrNull()
                if (height != null && height > 0) {
                    val quality = qualityForHeightValue(height)
                    if (quality !in byQuality) {
                        byQuality[quality] =
                            ResolvedMediaOption(quality, entryUrl)
                    }
                } else if (key == "auto" &&
                    entry.optString("type").contains("mpegURL")
                ) {
                    autoHlsUrl = entryUrl
                }
            }
        }
    }
    if (byQuality.isEmpty() && autoHlsUrl != null) {
        val streamFormats = root.optJSONObject("stream_formats")
        val maxHeight = streamFormats?.keys()?.asSequence()
            ?.mapNotNull { it.toIntOrNull() }?.maxOrNull() ?: 0
        val quality = qualityForHeightValue(maxHeight)
        byQuality[quality] = ResolvedMediaOption(quality, autoHlsUrl)
    }
    if (byQuality.isEmpty()) {
        return PlatformMediaOutcome.Failed(PlatformFailureKind.NO_VIDEO_FOUND)
    }
    val order = listOf(
        FacebookVideoQuality.SD, FacebookVideoQuality.P360,
        FacebookVideoQuality.P480, FacebookVideoQuality.P720,
        FacebookVideoQuality.P1080, FacebookVideoQuality.UNKNOWN
    )
    return PlatformMediaOutcome.Resolved(
        options = order.mapNotNull { byQuality[it] },
        title = title,
        author = author,
        thumbnailUrl = thumbnail
    )
}

fun extractDailymotionVideo(url: String): PlatformMediaOutcome {
    val videoId = extractDailymotionVideoId(url)
        ?: return PlatformMediaOutcome.Failed(PlatformFailureKind.NOT_SINGLE_VIDEO)
    val fetch = fetchPlatformPage(
        "https://www.dailymotion.com/player/metadata/video/$videoId"
    )
    return when (fetch) {
        is PlatformFetch.NetworkError ->
            PlatformMediaOutcome.Failed(PlatformFailureKind.NETWORK_FAILURE)
        is PlatformFetch.Body -> when {
            fetch.code == 404 ->
                PlatformMediaOutcome.Failed(PlatformFailureKind.NO_VIDEO_FOUND)
            fetch.code !in 200..299 ->
                PlatformMediaOutcome.Failed(PlatformFailureKind.PLATFORM_BLOCKED)
            else -> dailymotionMetadataOutcome(fetch.text)
        }
    }
}

/**
 * بيانات مقطع ساوند كلاود من hydration الصفحة:
 * client_id الطازج ورابط transcoding صريح وبيانات
 * المقطع — أو سبب تعذر صادق. خالصة للاختبار.
 */
data class SoundCloudTrackInfo(
    val clientId: String?,
    val transcodingUrl: String?,
    val title: String?,
    val author: String?,
    val artworkUrl: String?,
    val failure: PlatformFailureKind?
)

/**
 * بت‌ريت preset ساوند كلاود المعلن (kbps) لترتيب HLS —
 * خالص للاختبار. `aac_160k`/`aac_96k` رقمهما صريح،
 * و`mp3_*` هو 128 المعروف، و`opus_*` هو 64، و`abr_sq`
 * تكيّفي بلا رقم فيُحسب وسطاً (128) فلا يهزم صريحاً
 * أعلى ولا يسقط تحت صريح أدنى. غير المعروف 0.
 */
fun soundCloudPresetRankKbps(preset: String): Int {
    Regex("""_(\d+)k$""").find(preset)?.groupValues?.getOrNull(1)
        ?.toIntOrNull()?.let { return it }
    return when {
        preset.startsWith("mp3") -> 128
        preset.startsWith("opus") -> 64
        preset.startsWith("abr") -> 128
        else -> 0
    }
}

fun parseSoundCloudHydration(
    html: String,
    expectedSlug: String? = null
): SoundCloudTrackInfo {
    // الجولة 19 (حزمة B): شكل hydration الحي تغيّر —
    // تحقق حي 2026-12-13 (gzip فقط، بلا كوكيز) على مقطع
    // عام: الكائن صار
    // `{"hydratable":"apiClient","data":{"id":"…"}}`
    // فلم يطابق النمط القديم `"apiClient":{"id":…}` ولا
    // يوجد `client_id` في الصفحة أصلاً، فكان كل استخراج
    // SoundCloud ينتهي PAGE_STRUCTURE_CHANGED رغم سلامة
    // بقية البيانات. الشكل الحي أولاً والقديم احتياطاً.
    val clientId = Regex(
        """"hydratable"\s*:\s*"apiClient"\s*,\s*"data"\s*:\s*\{\s*"id"\s*:\s*"([A-Za-z0-9]+)""""
    ).find(html)?.groupValues?.getOrNull(1)
        ?: Regex(""""apiClient"\s*:\s*\{\s*"id"\s*:\s*"([A-Za-z0-9]+)"""")
            .find(html)?.groupValues?.getOrNull(1)
        ?: Regex(""""client_id"\s*:\s*"([A-Za-z0-9]+)"""")
            .find(html)?.groupValues?.getOrNull(1)
    // الجولة 14 (تدقيق P2): أول title/username/policy في
    // الصفحة قد يكون لكائن المستخدم أو مقطع مقترح لا
    // للمقطع المطلوب. التثبيت على كائن
    // `"hydratable":"sound"` وحده: حقوله من بعده حتى
    // كائن hydratable التالي. بلا كائن صوت (صفحة مجموعة
    // مثلاً) لا يُستخرَج أول مقطع صامتاً — فشل صادق.
    val soundAnchor = Regex(""""hydratable"\s*:\s*"sound"""")
        .find(html)
    val region: String = if (soundAnchor != null) {
        val start = soundAnchor.range.last + 1
        val next = Regex(""""hydratable"\s*:""")
            .find(html, start)?.range?.first ?: html.length
        html.substring(start, next)
    } else if (html.contains("\"hydratable\"")) {
        // صفحة hydration بلا مقطع (مجموعة/قناة): لا تخمين.
        return SoundCloudTrackInfo(
            clientId, null, null, null, null,
            PlatformFailureKind.NOT_SINGLE_VIDEO
        )
    } else {
        // شكل قديم/مختصر بلا hydration أصلاً — الصفحة كلها.
        html
    }
    // تحقق هوية: permalink المقطع يجب أن ينتهي بمعرّف
    // الرابط المطلوب إن عُرفا معاً؛ اختلافهما يعني أن
    // كائن الصوت لغير المطلوب فلا يُنزَّل.
    if (expectedSlug != null) {
        val permalink = Regex(""""permalink_url"\s*:\s*"((?:[^"\\]|\\.)*)"""")
            .find(region)?.groupValues?.getOrNull(1)
            ?.let { unescapeFacebookJsonString(it) }
        val permalinkSlug = permalink
            ?.substringBefore('?')?.trimEnd('/')
            ?.substringAfterLast('/')
        if (permalinkSlug != null && permalinkSlug.isNotBlank() &&
            permalinkSlug != expectedSlug
        ) {
            return SoundCloudTrackInfo(
                clientId, null, null, null, null,
                PlatformFailureKind.NO_VIDEO_FOUND
            )
        }
    }
    val title = Regex(""""title"\s*:\s*"((?:[^"\\]|\\.)*)"""")
        .find(region)?.groupValues?.getOrNull(1)
        ?.let { unescapeFacebookJsonString(it) }?.takeIf { it.isNotBlank() }
    val author = Regex(""""username"\s*:\s*"((?:[^"\\]|\\.)*)"""")
        .find(region)?.groupValues?.getOrNull(1)
        ?.let { unescapeFacebookJsonString(it) }?.takeIf { it.isNotBlank() }
    val artwork = Regex(""""artwork_url"\s*:\s*"((?:[^"\\]|\\.)*)"""")
        .find(region)?.groupValues?.getOrNull(1)
        ?.let { unescapeFacebookJsonString(it) }?.takeIf { it.isNotBlank() }
    val policy = Regex(""""policy"\s*:\s*"([A-Z_]+)"""")
        .find(region)?.groupValues?.getOrNull(1)
    val transcodingPattern = Regex(
        """"url"\s*:\s*"(https://api-v2\.soundcloud\.com/media/[^"]+)"\s*,\s*"preset"\s*:\s*"([^"]+)"\s*,\s*"duration"\s*:\s*\d+\s*,\s*"snipped"\s*:\s*(true|false)\s*,\s*"format"\s*:\s*\{\s*"protocol"\s*:\s*"([^"]+)""""
    )
    // الجولة 16: progressive (mp3 مباشر يدعم Range
    // والاستئناف) يُفضَّل على HLS، وHLS الصريح بديله —
    // كان HLS وحده يُؤخَذ فمقطع مشفَّر HLS وله progressive
    // صريح يفشل بلا سبب. المشفَّر والمقتطع مرفوضان دائماً.
    // الجولة 19: HLS بأعلى بت‌ريت معلن في preset لا أول
    // ظهور — الشكل الحي (2026-12-13) aac_160k ثم aac_96k
    // ثم abr_sq، فأي إعادة ترتيب من المنصة كانت تُنزّل
    // الأضعف صامتاً.
    var progressiveUrl: String? = null
    var hlsUrl: String? = null
    var hlsRank = -1
    for (match in transcodingPattern.findAll(region)) {
        val preset = match.groupValues[2]
        val snipped = match.groupValues[3] == "true"
        val protocol = match.groupValues[4]
        if (snipped || "encrypted" in preset) continue
        val candidate = unescapeFacebookJsonString(match.groupValues[1])
        if (protocol == "progressive" && progressiveUrl == null) {
            progressiveUrl = candidate
        } else if (protocol == "hls") {
            val rank = soundCloudPresetRankKbps(preset)
            if (rank > hlsRank) {
                hlsRank = rank
                hlsUrl = candidate
            }
        }
    }
    val transcodingUrl = progressiveUrl ?: hlsUrl
    val failure = when {
        transcodingUrl != null -> null
        policy == "BLOCK" -> PlatformFailureKind.NO_VIDEO_FOUND
        policy != null -> PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
        else -> PlatformFailureKind.PAGE_STRUCTURE_CHANGED
    }
    return SoundCloudTrackInfo(clientId, transcodingUrl, title, author, artwork, failure)
}

fun extractSoundCloudAudio(url: String): PlatformMediaOutcome {
    // رابط مجموعة (/sets/) ليس مقطعاً واحداً — كان يستخرج
    // أول مقطع فيها صامتاً (تدقيق P2).
    val segments = extractUrlPath(url).split('/').filter { it.isNotEmpty() }
    if ("sets" in segments) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NOT_SINGLE_VIDEO
        )
    }
    val expectedSlug = segments.lastOrNull()
        ?.takeIf { segments.size >= 2 }
    val page = fetchPlatformPage(url)
    val html = when (page) {
        is PlatformFetch.NetworkError ->
            return PlatformMediaOutcome.Failed(PlatformFailureKind.NETWORK_FAILURE)
        is PlatformFetch.Body -> {
            if (page.code !in 200..299) {
                return PlatformMediaOutcome.Failed(PlatformFailureKind.PLATFORM_BLOCKED)
            }
            page.text
        }
    }
    val info = parseSoundCloudHydration(html, expectedSlug)
    if (info.failure != null || info.transcodingUrl == null || info.clientId == null) {
        return PlatformMediaOutcome.Failed(
            info.failure ?: PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    }
    val streamFetch = fetchPlatformPage(
        info.transcodingUrl + "?client_id=" + info.clientId
    )
    val playlistUrl = when (streamFetch) {
        is PlatformFetch.NetworkError ->
            return PlatformMediaOutcome.Failed(PlatformFailureKind.NETWORK_FAILURE)
        is PlatformFetch.Body -> {
            if (streamFetch.code !in 200..299) {
                return PlatformMediaOutcome.Failed(PlatformFailureKind.PLATFORM_BLOCKED)
            }
            try {
                JSONObject(streamFetch.text).optString("url")
                    .takeIf { it.isNotBlank() }
            } catch (_: Exception) {
                null
            } ?: return PlatformMediaOutcome.Failed(
                PlatformFailureKind.PAGE_STRUCTURE_CHANGED
            )
        }
    }
    return PlatformMediaOutcome.Resolved(
        options = listOf(
            ResolvedMediaOption(FacebookVideoQuality.AUDIO_ONLY, playlistUrl)
        ),
        title = info.title,
        author = info.author,
        thumbnailUrl = info.artworkUrl
    )
}
