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

internal const val YOUTUBE_IOS_UA =
    "com.google.ios.youtube/20.20.7 (iPhone16,2; U; CPU iOS 18_4 like Mac OS X;)"
internal const val YOUTUBE_ANDROID_VR_UA =
    "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
internal const val YOUTUBE_TV_UA =
    "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version"
internal const val YOUTUBE_MWEB_UA =
    "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1"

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
        clientVersion = "20.20.7",
        clientIdHeader = "5",
        userAgent = YOUTUBE_IOS_UA,
        contextJson = """{"clientName":"IOS","clientVersion":"20.20.7","deviceMake":"Apple","deviceModel":"iPhone16,2","osName":"iPhone","osVersion":"18.4.0.22E240","hl":"en","gl":"US"}"""
    ),
    InnertubeClient(
        clientName = "ANDROID_VR",
        clientVersion = "1.65.10",
        clientIdHeader = "28",
        userAgent = YOUTUBE_ANDROID_VR_UA,
        contextJson = """{"clientName":"ANDROID_VR","clientVersion":"1.65.10","deviceMake":"Oculus","deviceModel":"Quest 3","androidSdkVersion":32,"osName":"Android","osVersion":"12L","hl":"en","gl":"US"}"""
    ),
    InnertubeClient(
        clientName = "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
        clientVersion = "2.0",
        clientIdHeader = "85",
        userAgent = YOUTUBE_TV_UA,
        contextJson = """{"clientName":"TVHTML5_SIMPLY_EMBEDDED_PLAYER","clientVersion":"2.0","hl":"en","gl":"US"}"""
    ),
    InnertubeClient(
        clientName = "MWEB",
        clientVersion = "2.20250501.00.00",
        clientIdHeader = "2",
        userAgent = YOUTUBE_MWEB_UA,
        contextJson = """{"clientName":"MWEB","clientVersion":"2.20250501.00.00","hl":"en","gl":"US"}"""
    )
)

@Volatile
private var cachedVisitorData: Pair<String, Long>? = null
private const val VISITOR_CACHE_TTL_MS = 15 * 60 * 1000L

/** جلب visitorData اختياري من YouTube لتقليل الحجب المؤقت عند فحص الروابط العامة. */
private fun fetchYouTubeVisitorData(): String? {
    val now = System.currentTimeMillis()
    cachedVisitorData?.let { (value, expiresAt) ->
        if (now < expiresAt && value.isNotBlank()) return value
    }
    val fetch = postPlatformJson(
        url = "https://www.youtube.com/youtubei/v1/visitor_id?prettyPrint=false",
        jsonBody = """{"context":{"client":{"clientName":"IOS","clientVersion":"20.20.7","hl":"en","gl":"US"}}}""",
        headers = mapOf(
            "Content-Type" to "application/json",
            "User-Agent" to YOUTUBE_IOS_UA,
            "X-YouTube-Client-Name" to "5",
            "X-YouTube-Client-Version" to "20.20.7",
            "Origin" to "https://www.youtube.com",
            "Accept-Language" to "en-US,en;q=0.9,ar;q=0.8"
        )
    )
    if (fetch !is PlatformFetch.Body || fetch.code !in 200..299) return null
    val data = runCatching {
        JSONObject(fetch.text)
            .optJSONObject("responseContext")
            ?.optString("visitorData")
            ?.takeIf { it.isNotBlank() }
    }.getOrNull() ?: return null
    cachedVisitorData = data to (now + VISITOR_CACHE_TTL_MS)
    return data
}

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
        val (kind, detail) = when {
            // بث لم يبدأ/جارٍ يردّ بهذه الصيغ — رسالة
            // بث صادقة لا «محذوف» (تدقيق P1).
            statusText == "LIVE_STREAM_OFFLINE" ||
                "live event" in lower || "live stream" in lower ->
                PlatformFailureKind.LIVE_STREAM to null
            "age" in lower ->
                PlatformFailureKind.AGE_RESTRICTED to null
            statusText == "LOGIN_REQUIRED" && "bot" in lower ->
                PlatformFailureKind.PLATFORM_BLOCKED to "طلب تحقق أمني مؤقت (${bidiLtr("bot check")})"
            statusText == "LOGIN_REQUIRED" || "private" in lower ||
                "sign in" in lower ->
                PlatformFailureKind.LOGIN_WALL_OR_PRIVATE to null
            "unavailable" in lower || "removed" in lower ->
                PlatformFailureKind.NO_VIDEO_FOUND to null
            statusText == "UNPLAYABLE" ->
                PlatformFailureKind.PLATFORM_BLOCKED to "ردّ الخادم بحالة عدم قابلية التشغيل (${bidiLtr("UNPLAYABLE")})"
            else ->
                PlatformFailureKind.NO_VIDEO_FOUND to statusText.takeIf { it.isNotBlank() }?.let { bidiLtr(it) }
        }
        return PlatformMediaOutcome.Failed(kind, detail)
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

private fun youTubeFailurePriority(kind: PlatformFailureKind): Int = when (kind) {
    PlatformFailureKind.LOGIN_WALL_OR_PRIVATE,
    PlatformFailureKind.AGE_RESTRICTED,
    PlatformFailureKind.NO_VIDEO_FOUND,
    PlatformFailureKind.LIVE_STREAM,
    PlatformFailureKind.CLIP_LINK,
    PlatformFailureKind.GEO_BLOCKED -> 4
    PlatformFailureKind.PLATFORM_BLOCKED -> 3
    PlatformFailureKind.PAGE_STRUCTURE_CHANGED -> 2
    PlatformFailureKind.NETWORK_FAILURE -> 1
    else -> 2
}

private fun probeYouTubeStreamOk(url: String, userAgent: String): Boolean {
    return try {
        val req = okhttp3.Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Range", "bytes=0-1")
            .get()
            .build()
        platformHttpClient().newCall(req).execute().use { resp ->
            resp.code != 403 && resp.code != 401
        }
    } catch (_: Exception) {
        // خطأ شبكة لحظي أثناء الفحص لا يعني 403؛ يُقبل الرابط ويعالجه محرك التحميل.
        true
    }
}

/**
 * الاستخراج الكامل: عميل IOS أولاً، وإن لم يرد أو ردّ 403
 * تنطلق البدائل تباعاً (سباق متدرج). أول نجاح يتحقق من صلاحية
 * البث فعلياً يفوز، وعند فشل الجميع يُحفظ أدق سبب رفض.
 */
fun extractYouTubeVideo(url: String): PlatformMediaOutcome {
    if (isYouTubeClipUrl(url)) {
        return PlatformMediaOutcome.Failed(PlatformFailureKind.CLIP_LINK)
    }
    val videoId = extractYouTubeVideoId(url)
        ?: return PlatformMediaOutcome.Failed(PlatformFailureKind.NOT_SINGLE_VIDEO)

    val visitorData = fetchYouTubeVisitorData()

    fun tryClient(client: InnertubeClient): PlatformMediaOutcome {
        val headers = mutableMapOf(
            "Content-Type" to "application/json",
            "User-Agent" to client.userAgent,
            "X-YouTube-Client-Name" to client.clientIdHeader,
            "X-YouTube-Client-Version" to client.clientVersion,
            "X-Goog-Api-Format-Version" to "2",
            "Origin" to "https://www.youtube.com",
            "Accept-Language" to "en-US,en;q=0.9,ar;q=0.8"
        )
        if (!visitorData.isNullOrBlank()) {
            headers["X-Goog-Visitor-Id"] = visitorData
        }
        val fetch = postPlatformJson(
            url = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false",
            jsonBody = youTubePlayerRequestBody(videoId, client.contextJson),
            headers = headers
        )
        return when (fetch) {
            is PlatformFetch.NetworkError ->
                PlatformMediaOutcome.Failed(
                    PlatformFailureKind.NETWORK_FAILURE,
                    "تعذّر الوصول لخادم ${bidiLtr("YouTube")}"
                )
            is PlatformFetch.Body ->
                if (fetch.code !in 200..299) {
                    PlatformMediaOutcome.Failed(
                        PlatformFailureKind.PLATFORM_BLOCKED,
                        "استجابة ${bidiLtr("HTTP ${fetch.code}")}"
                    )
                } else {
                    val outcome = youTubePlayerOutcome(fetch.text)
                    if (outcome is PlatformMediaOutcome.Resolved) {
                        val probeTarget = selectDefaultQualityOption(outcome.options)
                            ?: outcome.options.firstOrNull()
                        if (probeTarget != null && !probeYouTubeStreamOk(probeTarget.url, client.userAgent)) {
                            PlatformMediaOutcome.Failed(
                                PlatformFailureKind.PLATFORM_BLOCKED,
                                "رفض خادم البث الوصول (${bidiLtr("HTTP 403")})"
                            )
                        } else {
                            outcome
                        }
                    } else {
                        outcome
                    }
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
    return raceYouTubeClients(
        clientCount = YOUTUBE_CLIENTS.size,
        terminal = terminal
    ) { index -> tryClient(YOUTUBE_CLIENTS[index]) }
}

/**
 * عامل عميل واحد في السباق — درز داخلي للاختبار.
 *
 * كراش مثبت (قسم الكراشات، 3 مرات على 1.0.78/1.0.79):
 * عند فوز عميل أو فشل نهائي تُقاطع بقية الخيوط، وخيط
 * أنهى عمله للتوّ كان يضع نتيجته بـ`results.put(...)`
 * والعلم مضبوط، فترمي `put` ‏InterruptedException غير
 * ملتقطة (قفلها interruptibly حتى والطابور غير ممتلئ)
 * فينهار التطبيق كله. المقاطعة هنا إلغاء مقصود لا خطأ:
 * تُبتلع في كل مرحلة (النوم المتدرج، عمل العميل، وضع
 * النتيجة)، يُعاد علم المقاطعة، ويخرج العامل بصمت دون
 * أي نتيجة — فلا نتيجة بعد الإلغاء ولا انهيار.
 *
 * @return true إن وُضعت النتيجة في الطابور فعلاً.
 */
internal fun runYouTubeClientWorker(
    index: Int,
    staggerMs: Long,
    results: java.util.concurrent.BlockingQueue<PlatformMediaOutcome>,
    tryClient: () -> PlatformMediaOutcome
): Boolean {
    if (index > 0 && staggerMs > 0) {
        try {
            Thread.sleep(staggerMs * index)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return false
        }
    }
    val outcome = try {
        tryClient()
    } catch (_: InterruptedException) {
        Thread.currentThread().interrupt()
        return false
    } catch (_: Exception) {
        // عميل رمى استثناء غير متوقع: فشل شبكة مصنَّف
        // يوضع في الطابور بدل موت الخيط وعلوق المستقبِل
        // منتظراً نتيجة لن تأتي أبداً.
        PlatformMediaOutcome.Failed(PlatformFailureKind.NETWORK_FAILURE)
    }
    // أُلغي أثناء عمل العميل وابتلع العميلُ المقاطعةَ
    // داخلياً (مثلاً نوم إعادة المحاولة في postPlatformJson):
    // لا نتيجة بعد الإلغاء، والعلم يبقى مضبوطاً كما هو.
    if (Thread.currentThread().isInterrupted) return false
    return try {
        results.put(outcome)
        true
    } catch (_: InterruptedException) {
        Thread.currentThread().interrupt()
        false
    }
}

/**
 * سباق العملاء المتدرج — درز داخلي للاختبار بلا شبكة.
 * أول نجاح أو فشل نهائي يفوز ويقاطع البقية؛ ومقاطعة
 * الخيط المستدعي أثناء `take()` (إلغاء من الأعلى) تقاطع
 * العمال وتعيد علم المقاطعة وتخرج بأفضل فشل معروف بصمت
 * بدل انهيار غير ملتقط في خيط المستدعي.
 */
internal fun raceYouTubeClients(
    clientCount: Int,
    staggerMs: Long = 1_200L,
    terminal: Set<PlatformFailureKind>,
    tryClient: (Int) -> PlatformMediaOutcome
): PlatformMediaOutcome {
    val results = java.util.concurrent.LinkedBlockingQueue<PlatformMediaOutcome>()
    val threads = (0 until clientCount).map { index ->
        Thread {
            runYouTubeClientWorker(index, staggerMs, results) { tryClient(index) }
        }.apply {
            name = "aw-youtube-client-$index"
            isDaemon = true
            start()
        }
    }
    var bestFailure = PlatformMediaOutcome.Failed(PlatformFailureKind.NETWORK_FAILURE)
    try {
        repeat(clientCount) {
            val outcome = results.take()
            when (outcome) {
                is PlatformMediaOutcome.Resolved -> {
                    threads.forEach { it.interrupt() }
                    return outcome
                }
                is PlatformMediaOutcome.Failed -> {
                    if (youTubeFailurePriority(outcome.kind) > youTubeFailurePriority(bestFailure.kind) ||
                        (youTubeFailurePriority(outcome.kind) == youTubeFailurePriority(bestFailure.kind) &&
                            bestFailure.detail.isNullOrBlank() && !outcome.detail.isNullOrBlank())
                    ) {
                        bestFailure = outcome
                    }
                    if (outcome.kind in terminal) {
                        threads.forEach { it.interrupt() }
                        return outcome
                    }
                }
            }
        }
    } catch (_: InterruptedException) {
        threads.forEach { it.interrupt() }
        Thread.currentThread().interrupt()
        return bestFailure
    }
    return bestFailure
}
