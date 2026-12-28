package com.example.media

import org.json.JSONObject
import java.net.URLEncoder

/**
 * الجولة 20 (حزمة B) — توسعة المنصات: Bluesky.
 * تحقق حي 2026-12-13 بطلب يحاكي الهاتف (gzip فقط، بلا
 * كوكيز/تسجيل، لا Accept-Encoding يدوي — درس Brotli) على
 * منشور فيديو عام (`bsky.app/profile/bsky.app/post/…`):
 * واجهة AppView العامة بلا مصادقة —
 * `com.atproto.identity.resolveHandle` يحوّل المعرّف إلى
 * DID، و`app.bsky.feed.getPosts` يعيد المنشور بتضمين
 * `app.bsky.embed.video#view` فيه `playlist` (HLS على
 * `video.bsky.app` بدرجات RESOLUTION صريحة 360/720)
 * و`thumbnail` و`aspectRatio`، واسم العرض والمعرّف
 * ونص المنشور. منشور مفقود = `{"posts":[]}` بـ200،
 * ومعرّف مفقود = 400. محتوى عام فقط كما في كل
 * المستخرجات؛ منشور بلا فيديو (نص/صور/رابط خارجي)
 * رسالته الصادقة NOT_MEDIA_FILE لا «قد يكون محذوفاً».
 *
 * بدائل فُحصت حياً واستُبعدت في الجولة نفسها: Mixcloud
 * (واجهته العامة بلا رابط بث وصفحته 403)، وBilibili
 * (412 على واجهته)، وTwitch clips (صفحتها بلا og:video
 * ولا mp4 — تحتاج GQL بمعرّف عميل/رمز).
 */

/** مرجع منشور Bluesky: معرّف أو DID + مفتاح السجل. */
data class BlueskyPostRef(val actor: String, val rkey: String)

/**
 * مرجع المنشور من `/profile/<actor>/post/<rkey>` على
 * مضيف bsky.app نفسه حصراً — `video.bsky.app` مضيف
 * وسائط لا صفحة، و`bsky.app.evil.com` ليس المنصة.
 */
fun extractBlueskyPostRef(url: String): BlueskyPostRef? {
    val host = extractUrlHost(url) ?: return null
    if (host != "bsky.app" && host != "www.bsky.app") return null
    val segments = extractUrlPath(url).split('/')
        .filter { it.isNotEmpty() }
    if (segments.size != 4 || segments[0] != "profile" ||
        segments[2] != "post"
    ) {
        return null
    }
    val actor = segments[1]
    val rkey = segments[3]
    // المعرّف نطاق (حروف/أرقام/نقاط/شرطات) أو DID
    // (did:plc:… بنقطتين رأسيتين)؛ مفتاح السجل أبجدي رقمي.
    val actorOk = actor.startsWith("did:") ||
        (actor.contains('.') &&
            actor.all { it.isLetterOrDigit() || it == '.' || it == '-' })
    if (!actorOk) return null
    if (rkey.length !in 5..32 || !rkey.all { it.isLetterOrDigit() }) {
        return null
    }
    return BlueskyPostRef(actor, rkey)
}

/** هل الرابط منشور Bluesky واحد؟ */
fun isBlueskyPostUrl(url: String): Boolean =
    extractBlueskyPostRef(url) != null

/** DID من ردّ resolveHandle — درز نقي. */
fun parseBlueskyResolvedDid(jsonText: String): String? = try {
    JSONObject(jsonText).optString("did")
        .takeIf { it.startsWith("did:") }
} catch (_: Exception) {
    null
}

/** بيانات فيديو المنشور قبل جلب قائمة HLS — درز نقي. */
data class BlueskyVideoInfo(
    val playlistUrl: String,
    val title: String?,
    val author: String?,
    val thumbnailUrl: String?,
    val aspectWidth: Int,
    val aspectHeight: Int
)

/**
 * تحليل ردّ getPosts — درز نقي: فيديو المنشور نفسه
 * (`embed.video#view`) أو فيديو اقتباسه المرفق
 * (`recordWithMedia#view` وحقل `media`)، لا فيديو
 * المنشور المقتبَس وحده فهو محتوى غيره. غياب المنشور
 * NO_VIDEO_FOUND، وحضوره بلا فيديو NOT_MEDIA_FILE،
 * وشكل غير مفهوم PAGE_STRUCTURE_CHANGED.
 */
fun parseBlueskyPostVideo(
    jsonText: String
): Pair<BlueskyVideoInfo?, PlatformFailureKind?> {
    val root = try {
        JSONObject(jsonText)
    } catch (_: Exception) {
        return null to PlatformFailureKind.PAGE_STRUCTURE_CHANGED
    }
    val posts = root.optJSONArray("posts")
        ?: return null to PlatformFailureKind.PAGE_STRUCTURE_CHANGED
    if (posts.length() == 0) {
        return null to PlatformFailureKind.NO_VIDEO_FOUND
    }
    val post = posts.optJSONObject(0)
        ?: return null to PlatformFailureKind.PAGE_STRUCTURE_CHANGED
    val embed = post.optJSONObject("embed")
    val video = when (embed?.optString("\$type")) {
        "app.bsky.embed.video#view" -> embed
        "app.bsky.embed.recordWithMedia#view" ->
            embed.optJSONObject("media")?.takeIf {
                it.optString("\$type") == "app.bsky.embed.video#view"
            }
        else -> null
    }
    val playlist = video?.optString("playlist")
        ?.takeIf { it.startsWith("https://") }
        ?: return null to PlatformFailureKind.NOT_MEDIA_FILE
    val authorObj = post.optJSONObject("author")
    val author = authorObj?.optString("displayName")
        ?.takeIf { it.isNotBlank() }
        ?: authorObj?.optString("handle")?.takeIf { it.isNotBlank() }
    val text = post.optJSONObject("record")?.optString("text")
        ?.lineSequence()?.firstOrNull { it.isNotBlank() }?.trim()
        ?.take(120)?.takeIf { it.isNotBlank() }
    val aspect = video.optJSONObject("aspectRatio")
    return BlueskyVideoInfo(
        playlistUrl = playlist,
        title = text,
        author = author,
        thumbnailUrl = video.optString("thumbnail")
            .takeIf { it.startsWith("https://") },
        aspectWidth = aspect?.optInt("width", 0) ?: 0,
        aspectHeight = aspect?.optInt("height", 0) ?: 0
    ) to null
}

/**
 * خيارات الفيديو من قائمة HLS الرئيسية — درز نقي:
 * كل درجة معلنة خيارها برابط قائمتها وارتفاعها المقاس
 * (لا طيّ لدرجتين في درجة واحدة كما أُصلح في X)،
 * مرتبة تنازلياً. قائمة بلا درجات (وسائط مباشرة) أو
 * فشل جلبها = خيار واحد بالقائمة الأصلية وجودة من
 * أبعاد aspectRatio المقاسة، وUNKNOWN بصدق بلا أبعاد.
 */
fun blueskyVideoOptions(
    info: BlueskyVideoInfo,
    masterPlaylistText: String?
): List<ResolvedMediaOption> {
    if (masterPlaylistText != null) {
        val variants = parseHlsPlaylist(
            info.playlistUrl, masterPlaylistText
        ).variants
        if (variants.isNotEmpty()) {
            return variants
                .sortedWith(
                    compareByDescending<HlsVariant> { it.height }
                        .thenByDescending { it.bandwidth }
                )
                .map { variant ->
                    ResolvedMediaOption(
                        quality = qualityForMeasuredHeight(variant.height),
                        url = variant.url
                    )
                }
        }
    }
    // مهمة 2001: aspectRatio في البروتوكول نسبة قد تكون
    // مختزلة (16:9) لا بكسلات مقاسة؛ معاملتها أبعاداً
    // تسمّي فيديو 1080p ‏SD. لا تُعدّ مقاسة إلا إذا كان
    // البعد الأقصر بحجم بكسل معقول، وإلا UNKNOWN بصدق.
    val dimensions = if (
        minOf(info.aspectWidth, info.aspectHeight) >= 100
    ) {
        MeasuredDimensions(info.aspectWidth, info.aspectHeight)
    } else {
        null
    }
    return listOf(
        ResolvedMediaOption(
            quality = qualityForMeasuredDimensions(dimensions),
            url = info.playlistUrl
        )
    )
}

/** استخراج فيديو منشور Bluesky العام من واجهته العامة. */
fun extractBlueskyVideo(url: String): PlatformMediaOutcome {
    val ref = extractBlueskyPostRef(url)
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NOT_SINGLE_VIDEO
        )
    val did = if (ref.actor.startsWith("did:")) {
        ref.actor
    } else {
        when (
            val fetch = fetchPlatformPage(
                "https://public.api.bsky.app/xrpc/" +
                    "com.atproto.identity.resolveHandle?handle=" +
                    URLEncoder.encode(ref.actor, "UTF-8")
            )
        ) {
            is PlatformFetch.NetworkError ->
                return PlatformMediaOutcome.Failed(
                    PlatformFailureKind.NETWORK_FAILURE
                )
            is PlatformFetch.Body -> {
                if (fetch.code == 400 || fetch.code == 404) {
                    return PlatformMediaOutcome.Failed(
                        PlatformFailureKind.NO_VIDEO_FOUND
                    )
                }
                if (fetch.code !in 200..299) {
                    return PlatformMediaOutcome.Failed(
                        PlatformFailureKind.PLATFORM_BLOCKED
                    )
                }
                parseBlueskyResolvedDid(fetch.text)
                    ?: return PlatformMediaOutcome.Failed(
                        PlatformFailureKind.PAGE_STRUCTURE_CHANGED
                    )
            }
        }
    }
    val uri = "at://$did/app.bsky.feed.post/${ref.rkey}"
    val postFetch = fetchPlatformPage(
        "https://public.api.bsky.app/xrpc/app.bsky.feed.getPosts" +
            "?uris=" + URLEncoder.encode(uri, "UTF-8")
    )
    val info = when (postFetch) {
        is PlatformFetch.NetworkError ->
            return PlatformMediaOutcome.Failed(
                PlatformFailureKind.NETWORK_FAILURE
            )
        is PlatformFetch.Body -> {
            if (postFetch.code !in 200..299) {
                return PlatformMediaOutcome.Failed(
                    PlatformFailureKind.PLATFORM_BLOCKED
                )
            }
            val (parsed, failure) = parseBlueskyPostVideo(postFetch.text)
            if (parsed == null) {
                return PlatformMediaOutcome.Failed(
                    failure ?: PlatformFailureKind.PAGE_STRUCTURE_CHANGED
                )
            }
            parsed
        }
    }
    // قائمة الدرجات رحلة واحدة صغيرة؛ فشلها لا يقتل
    // الاستخراج — القائمة الأصلية خيار صالح للعامل.
    val playlistText = when (val fetch = fetchPlatformPage(info.playlistUrl)) {
        is PlatformFetch.Body ->
            fetch.text.takeIf { fetch.code in 200..299 }
        is PlatformFetch.NetworkError -> null
    }
    return PlatformMediaOutcome.Resolved(
        options = blueskyVideoOptions(info, playlistText),
        title = info.title,
        author = info.author,
        thumbnailUrl = info.thumbnailUrl
    )
}
