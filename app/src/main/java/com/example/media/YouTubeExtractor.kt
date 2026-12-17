package com.example.media

import org.json.JSONObject

/**
 * مستخرج يوتيوب (أمر علي 2026-12-12: «+ هذا الاصلاح» —
 * كان مرفوضاً صراحةً منذ v1.0.22).
 *
 * الطريق: واجهة Innertube الداخلية (`youtubei/v1/player`)
 * بعميل IOS أولاً — يعيد روابط مباشرة بلا توقيع مشفَّر
 * للفيديوهات العامة (مثبت حياً على رابط علي Shorts:
 * درجات 144p–720p + صوت m4a، تنزيل ودمج سليمان) — ثم
 * ANDROID_VR وMWEB بديلين عند رفض العميل الأول. هذا ما
 * تفعله طبقات سناب تيوب الدفاعية (ANALYSIS §2.1) بلا
 * مفسّر توقيع ولا رمز PO: ما احتاج توقيعاً لا يُخمَّن،
 * يُتخطى لعميل آخر أو يُقال بصدق.
 *
 * الحدود: عام فقط — خاص/مدفوع/مقيّد بالعمر/بث مباشر
 * يُصنَّف برسالة صادقة؛ لا كوكيز ولا تسجيل دخول ولا DRM.
 * لا Accept-Encoding يدوي (درس Brotli).
 */

/** معرّف فيديو يوتيوب من أي صيغة رابط عامة؛ null لغير فيديو واحد. */
fun extractYouTubeVideoId(url: String): String? {
    val host = extractUrlHost(url) ?: return null
    val segments = extractUrlPath(url).split('/').filter { it.isNotEmpty() }
    val idPattern = Regex("^[A-Za-z0-9_-]{6,20}$")
    fun valid(id: String?): String? = id?.takeIf { idPattern.matches(it) }
    return when {
        isHostOrSubdomain(host, "youtu.be") -> valid(segments.firstOrNull())
        isHostOrSubdomain(host, "youtube.com") ||
            isHostOrSubdomain(host, "youtube-nocookie.com") -> when {
            segments.firstOrNull() == "watch" -> {
                val query = url.substringAfter('?', "")
                val v = query.split('&').firstOrNull { it.startsWith("v=") }
                    ?.substringAfter('=')?.substringBefore('#')
                valid(v)
            }
            // /clip/<id> معرّفه معرّف مقطع لا فيديو —
            // يُصنَّف وحده (isYouTubeClipUrl) برسالة صادقة
            // بدل «قد يكون محذوفاً» الكاذبة (تدقيق P1).
            segments.size >= 2 && segments[0] in setOf("shorts", "live", "embed", "v") ->
                valid(segments[1])
            else -> null
        }
        else -> null
    }
}

/** هل الرابط رابط مقطع قصير (Clip) يوتيوب؟ */
fun isYouTubeClipUrl(url: String): Boolean {
    val host = extractUrlHost(url) ?: return false
    if (!isHostOrSubdomain(host, "youtube.com") &&
        !isHostOrSubdomain(host, "youtube-nocookie.com")
    ) {
        return false
    }
    val segments = extractUrlPath(url).split('/').filter { it.isNotEmpty() }
    return segments.size >= 2 && segments[0] == "clip"
}

private data class InnertubeClient(
    val clientName: String,
    val clientVersion: String,
    val clientIdHeader: String,
    val userAgent: String,
    val contextJson: String
)

private val YOUTUBE_CLIENTS = listOf(
    InnertubeClient(
        clientName = "IOS",
        clientVersion = "20.10.4",
        clientIdHeader = "5",
        userAgent = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
        contextJson = """{"clientName":"IOS","clientVersion":"20.10.4","deviceMake":"Apple","deviceModel":"iPhone16,2","osName":"iPhone","osVersion":"18.3.2.22D82","hl":"en","gl":"US"}"""
    ),
    InnertubeClient(
        clientName = "ANDROID_VR",
        clientVersion = "1.65.10",
        clientIdHeader = "28",
        userAgent = "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
        contextJson = """{"clientName":"ANDROID_VR","clientVersion":"1.65.10","deviceMake":"Oculus","deviceModel":"Quest 3","androidSdkVersion":32,"osName":"Android","osVersion":"12L","hl":"en","gl":"US"}"""
    ),
    InnertubeClient(
        clientName = "MWEB",
        clientVersion = "2.20250101.00.00",
        clientIdHeader = "2",
        userAgent = "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1",
        contextJson = """{"clientName":"MWEB","clientVersion":"2.20250101.00.00","hl":"en","gl":"US"}"""
    )
)

/** جسم طلب Innertube لفيديو وعميل — خالص للاختبار. */
fun youTubePlayerRequestBody(videoId: String, clientContextJson: String): String =
    """{"context":{"client":$clientContextJson},"videoId":"$videoId","playbackContext":{"contentPlaybackContext":{"html5Preference":"HTML5_PREF_WANTS"}},"contentCheckOk":true,"racyCheckOk":true}"""

/**
 * درجة من البعد الأقصر المقاس: ما تحت 340 (144p/240p)
 * SD مقاسة لا إسقاط — الجولة 34 (حزمة B): فيديو أعلى
 * درجاته 240p كان يعطي صوتاً فقط رغم وجود mp4.
 * بعد مجهول (≤0) وحده يُسقط الصيغة.
 */
private fun qualityForHeight(height: Int): FacebookVideoQuality? =
    if (height <= 0) null else qualityForMeasuredHeight(height)

/**
 * تحليل ردّ Innertube player إلى خيارات أو فشل مصنَّف —
 * خالص للاختبار بلا شبكة. الدرجات: فيديو AVC/mp4 فقط
 * (توافق MediaMuxer عند الدمج) بأقصر بعدٍ للدرجة، مع
 * أفضل صوت m4a مصاحباً؛ والصيغ التقدمية (صوت+صورة)
 * إن وُجدت تُفضَّل لدرجتها. خيار صوت فقط أخيراً.
 */
fun youTubePlayerOutcome(jsonText: String): PlatformMediaOutcome {
    val root = try {
        JSONObject(jsonText)
    } catch (_: Exception) {
        return PlatformMediaOutcome.Failed(PlatformFailureKind.PAGE_STRUCTURE_CHANGED)
    }
    val status = root.optJSONObject("playabilityStatus")
    val statusText = status?.optString("status").orEmpty()
    val reason = status?.optString("reason").orEmpty()
    if (statusText != "OK") {
        val lower = reason.lowercase()
        return PlatformMediaOutcome.Failed(
            when {
                // بث لم يبدأ/جارٍ يردّ بهذه الصيغ — رسالة
                // بث صادقة لا «محذوف» (تدقيق P1).
                statusText == "LIVE_STREAM_OFFLINE" ||
                    "live event" in lower || "live stream" in lower ->
                    PlatformFailureKind.LIVE_STREAM
                "age" in lower -> PlatformFailureKind.AGE_RESTRICTED
                statusText == "LOGIN_REQUIRED" && "bot" in lower ->
                    PlatformFailureKind.PLATFORM_BLOCKED
                statusText == "LOGIN_REQUIRED" || "private" in lower ||
                    "sign in" in lower -> PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
                "unavailable" in lower || "removed" in lower ->
                    PlatformFailureKind.NO_VIDEO_FOUND
                statusText == "UNPLAYABLE" -> PlatformFailureKind.PLATFORM_BLOCKED
                else -> PlatformFailureKind.NO_VIDEO_FOUND
            }
        )
    }
    val details = root.optJSONObject("videoDetails")
    if (details?.optBoolean("isLive") == true) {
        // بث جارٍ: لا ملف مكتمل يُنزَّل — بصدق لا «محذوف».
        return PlatformMediaOutcome.Failed(PlatformFailureKind.LIVE_STREAM)
    }
    val title = details?.optString("title")?.takeIf { it.isNotBlank() }
    val author = details?.optString("author")?.takeIf { it.isNotBlank() }
    val thumbnails = details?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
    val thumbnail = thumbnails?.let {
        if (it.length() == 0) null
        else it.optJSONObject(it.length() - 1)?.optString("url")?.takeIf { u -> u.isNotBlank() }
    }
    val streaming = root.optJSONObject("streamingData")
        ?: return PlatformMediaOutcome.Failed(PlatformFailureKind.PAGE_STRUCTURE_CHANGED)
    val expiresAtMs = streaming.optLong("expiresInSeconds", 0L)
        .takeIf { it > 0 }?.let { System.currentTimeMillis() + it * 1000 } ?: 0L

    var bestAudioUrl: String? = null
    var bestAudioSize = -1L
    var bestAudioBitrate = -1
    val adaptive = streaming.optJSONArray("adaptiveFormats")
    val videoByQuality = linkedMapOf<FacebookVideoQuality, ResolvedMediaOption>()
    if (adaptive != null) {
        for (i in 0 until adaptive.length()) {
            val format = adaptive.optJSONObject(i) ?: continue
            val url = format.optString("url").takeIf { it.isNotBlank() } ?: continue
            val mime = format.optString("mimeType")
            if (mime.startsWith("audio/mp4")) {
                val bitrate = format.optInt("bitrate", 0)
                if (bitrate > bestAudioBitrate) {
                    bestAudioBitrate = bitrate
                    bestAudioUrl = url
                    bestAudioSize = format.optString("contentLength").toLongOrNull() ?: -1L
                }
            } else if (mime.startsWith("video/mp4") && "avc1" in mime) {
                val width = format.optInt("width", 0)
                val height = format.optInt("height", 0)
                val quality = qualityForHeight(minOf(width, height)) ?: continue
                val size = format.optString("contentLength").toLongOrNull() ?: -1L
                val existing = videoByQuality[quality]
                if (existing == null || (size > 0 && (existing.sizeBytes < 0 || size < existing.sizeBytes))) {
                    videoByQuality[quality] = ResolvedMediaOption(
                        quality = quality,
                        url = url,
                        sizeBytes = size,
                        expiresAtMs = expiresAtMs
                    )
                }
            }
        }
    }
    val progressive = streaming.optJSONArray("formats")
    if (progressive != null) {
        for (i in 0 until progressive.length()) {
            val format = progressive.optJSONObject(i) ?: continue
            val url = format.optString("url").takeIf { it.isNotBlank() } ?: continue
            val mime = format.optString("mimeType")
            if (!mime.startsWith("video/mp4")) continue
            val quality = qualityForHeight(
                minOf(format.optInt("width", 0), format.optInt("height", 0))
            ) ?: continue
            videoByQuality[quality] = ResolvedMediaOption(
                quality = quality,
                url = url,
                sizeBytes = format.optString("contentLength").toLongOrNull() ?: -1L,
                expiresAtMs = expiresAtMs
            )
        }
    }
    if (videoByQuality.isEmpty() && bestAudioUrl == null) {
        return PlatformMediaOutcome.Failed(PlatformFailureKind.PAGE_STRUCTURE_CHANGED)
    }
    val options = mutableListOf<ResolvedMediaOption>()
    for (quality in listOf(
        FacebookVideoQuality.SD,
        FacebookVideoQuality.P360, FacebookVideoQuality.P480,
        FacebookVideoQuality.P720, FacebookVideoQuality.P1080
    )) {
        val option = videoByQuality[quality] ?: continue
        options.add(
            if (bestAudioUrl != null && needsYouTubeMux(option, progressive)) {
                option.copy(
                    audioUrl = bestAudioUrl,
                    needsAudioMux = true,
                    sizeBytes = if (option.sizeBytes > 0 && bestAudioSize > 0) {
                        option.sizeBytes + bestAudioSize
                    } else option.sizeBytes
                )
            } else option
        )
    }
    if (bestAudioUrl != null) {
        options.add(
            ResolvedMediaOption(
                quality = FacebookVideoQuality.AUDIO_ONLY,
                url = bestAudioUrl,
                sizeBytes = bestAudioSize,
                expiresAtMs = expiresAtMs
            )
        )
    }
    return PlatformMediaOutcome.Resolved(options, title, author, thumbnail)
}

/**
 * هل خيار الفيديو هذا من الصيغ التكيفية (بلا صوت) فيحتاج
 * دمجاً؟ التقدمي يحمل صوته فلا دمج.
 */
private fun needsYouTubeMux(
    option: ResolvedMediaOption,
    progressive: org.json.JSONArray?
): Boolean {
    if (progressive == null) return true
    for (i in 0 until progressive.length()) {
        if (progressive.optJSONObject(i)?.optString("url") == option.url) return false
    }
    return true
}

/**
 * الاستخراج الكامل: عميل IOS أولاً، وإن لم يرد خلال
 * 3 ثوانٍ تنطلق البدائل بالتوازي (سباق متدرج — الجولة 9:
 * على شبكة ضعيفة كان انتظار مهلة عميل كاملة ثم التالي
 * يضاعف زمن الفحص). أول نجاح يفوز، وفشل نهائي
 * (خاص/عمر/محذوف) يوقف السلسلة فوراً.
 */
fun extractYouTubeVideo(url: String): PlatformMediaOutcome {
    if (isYouTubeClipUrl(url)) {
        return PlatformMediaOutcome.Failed(PlatformFailureKind.CLIP_LINK)
    }
    val videoId = extractYouTubeVideoId(url)
        ?: return PlatformMediaOutcome.Failed(PlatformFailureKind.NOT_SINGLE_VIDEO)

    fun tryClient(client: InnertubeClient): PlatformMediaOutcome {
        val fetch = postPlatformJson(
            url = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false",
            jsonBody = youTubePlayerRequestBody(videoId, client.contextJson),
            headers = mapOf(
                "Content-Type" to "application/json",
                "User-Agent" to client.userAgent,
                "X-YouTube-Client-Name" to client.clientIdHeader,
                "X-YouTube-Client-Version" to client.clientVersion,
                "Origin" to "https://www.youtube.com"
            )
        )
        return when (fetch) {
            is PlatformFetch.NetworkError ->
                PlatformMediaOutcome.Failed(PlatformFailureKind.NETWORK_FAILURE)
            is PlatformFetch.Body ->
                if (fetch.code !in 200..299) {
                    PlatformMediaOutcome.Failed(
                        PlatformFailureKind.PLATFORM_BLOCKED
                    )
                } else {
                    youTubePlayerOutcome(fetch.text)
                }
        }
    }

    val terminal = setOf(
        PlatformFailureKind.LOGIN_WALL_OR_PRIVATE,
        PlatformFailureKind.AGE_RESTRICTED,
        PlatformFailureKind.NO_VIDEO_FOUND,
        // بث/مقطع: عميل آخر لن يغيّر الحكم.
        PlatformFailureKind.LIVE_STREAM,
        PlatformFailureKind.CLIP_LINK
    )
    val results = java.util.concurrent.LinkedBlockingQueue<PlatformMediaOutcome>()
    val threads = YOUTUBE_CLIENTS.mapIndexed { index, client ->
        Thread {
            if (index > 0) {
                try {
                    Thread.sleep(3_000L * index)
                } catch (_: InterruptedException) {
                    return@Thread
                }
            }
            results.put(tryClient(client))
        }.apply { isDaemon = true; start() }
    }
    var lastFailure: PlatformFailureKind = PlatformFailureKind.NETWORK_FAILURE
    repeat(YOUTUBE_CLIENTS.size) {
        val outcome = results.take()
        when (outcome) {
            is PlatformMediaOutcome.Resolved -> {
                threads.forEach { it.interrupt() }
                return outcome
            }
            is PlatformMediaOutcome.Failed -> {
                lastFailure = outcome.kind
                if (outcome.kind in terminal) {
                    threads.forEach { it.interrupt() }
                    return outcome
                }
            }
        }
    }
    return PlatformMediaOutcome.Failed(lastFailure)
}
