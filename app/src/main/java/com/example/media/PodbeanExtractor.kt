package com.example.media

import org.json.JSONObject

/**
 * الجولة 33 (حزمة B) — توسعة المنصات: Podbean
 * (المنصة 41). بودكاست/محاضرات عامة. تحقق حي
 * 2026-12-14 بطلب يحاكي الهاتف (ترويسات التطبيق
 * نفسها، gzip كما يضيفه العميل، بلا كوكيز/تسجيل،
 * لا Accept-Encoding يدوي) على حلقتين عربيتين
 * حقيقيتين من برنامجين (`midan.podbean.com` و
 * `ramadanarab48.podbean.com`):
 * صفحة الحلقة `<show>.podbean.com/e/<slug>/` تحمل
 * JSON-LD ‏`PodcastEpisode` مثبَّتاً ثلاثياً —
 * `url` هو `/e/<slug>/` المطلوب نفسه (مقارنة بعد
 * فكّ ترميز النسبة فالسلَغ العربي المرمَّز والمفكوك
 * سواء)، و`partOfSeries.url` على مضيف البرنامج
 * نفسه واسم السلسلة لمجلد الشخص، و
 * `associatedMedia.contentUrl` ملف mp3 على
 * `mcdn.podbean.com` وحده (Range 206 مثبت على
 * الحلقتين، 62MB و51MB، ويحوّل لخادم وسائط
 * موقَّع يُجدَّد كل طلب فرابط mcdn نفسه لا ينتهي
 * والاستئناف لا يموت بانتهاء توقيع). عنوان الحلقة
 * من `name` والغلاف من og:image.
 *
 * جدران صادقة: سلَغ وهمي يحوّل (200) لصفحة خطأ
 * `www.podbean.com/site/error` بلا JSON-LD حلقة
 * فيُصنَّف غياباً؛ صفحة البرنامج (تحمل mp3
 * حلقات كثيرة) ليست حلقة واحدة فلا تُسرق أول
 * حلقة منها؛ وJSON-LD بسلَغ أو مضيف سلسلة لا
 * يطابق المطلوب، أو وسائط خارج mcdn، بنية
 * متغيرة لا خيار يُقدَّم. صيغة المشاركة
 * `www.podbean.com/media/share/pb-…` ردّت حياً
 * 403 «Just a moment» من Cloudflare (و`ew/pb-…`
 * حوّلت إليها) فلا تُدّعى قانونية — تُصنَّف
 * Podbean ويرفضها «ليس فيديو واحداً» حتى تُثبت؛
 * ونطاقات البرامج المخصصة خارج `.podbean.com`
 * لا تُدّعى أيضاً. مضيفات الوسائط (`mcdn` و
 * `s<رقم>`) و`feed`/`ms`/`admin*` ملفات/خدمات
 * مستخرَجة لا صفحات فلا تُصنَّف.
 *
 * إعادة تحقق العيّنة الأقدم في الجولة نفسها
 * (PeerTube من الجولة 23 وRutube من 24 وCoub
 * من 25) بترويسات الهاتف: سليمة كلها — PeerTube
 * بملفاته التقدمية (1080/480/صوت) وRange 206
 * والوهمي بصيغة سليمة 404، وRutube بقائمته
 * ودرجاته ومقطع TS بـ206 والوهمي 404 باسمه،
 * وCoub بـshare مدمج الصوت وصوته المنفصل بـ206
 * وحجم الصوت مطابق والوهمي 404. كسر واحد صغير
 * مثبت أُصلح: معرّف PeerTube قصير مشوّه البنية
 * (22 محرفاً لا يفكّ uuid) يردّ 400 «valid video
 * id» فكان يُصنَّف PLATFORM_BLOCKED كذباً، وصار
 * NO_VIDEO_FOUND (PeerTubeExtractor).
 */

private val PODBEAN_SHOW_LABEL =
    Regex("[a-z0-9][a-z0-9-]{0,62}")
private val PODBEAN_MEDIA_SERVER =
    Regex("s\\d+")
private val PODBEAN_RESERVED_LABELS = setOf(
    "www", "ms", "feed", "mcdn", "api", "player",
    "static", "assets", "cdn", "media", "admin",
    "app", "help", "support", "blog", "podcasts"
)

/** وسم البرنامج من `<show>.podbean.com`؛ null لغيره. */
fun extractPodbeanShowLabel(host: String?): String? {
    if (host == null || !host.endsWith(".podbean.com")) {
        return null
    }
    val label = host.removeSuffix(".podbean.com")
    if (!PODBEAN_SHOW_LABEL.matches(label)) return null
    if (label in PODBEAN_RESERVED_LABELS ||
        label.startsWith("admin") ||
        PODBEAN_MEDIA_SERVER.matches(label)
    ) {
        return null
    }
    return label
}

/** هل المضيف صفحة Podbean (برنامج أو www)؟ */
fun isPodbeanPageHost(host: String?): Boolean =
    host == "podbean.com" || host == "www.podbean.com" ||
        extractPodbeanShowLabel(host) != null

/** مرجع حلقة Podbean: مضيف البرنامج وسلَغ الحلقة. */
data class PodbeanEpisodeRef(val host: String, val slug: String)

/**
 * مرجع حلقة واحدة من `<show>.podbean.com/e/<slug>`
 * حصراً؛ صفحة برنامج وصيغة مشاركة www ليستا
 * حلقة قانونية (المشاركة محجوبة حياً، انظر أعلاه).
 */
fun extractPodbeanEpisodeRef(url: String): PodbeanEpisodeRef? {
    val host = extractUrlHost(url) ?: return null
    extractPodbeanShowLabel(host) ?: return null
    val segments = extractUrlPath(url).split('/')
        .filter { it.isNotEmpty() }
    if (segments.size != 2 || segments[0] != "e") return null
    val slug = segments[1]
    if (slug.length > 512 || slug == "." || slug == "..") {
        return null
    }
    return PodbeanEpisodeRef(host, slug)
}

/** هل الرابط حلقة Podbean واحدة قانونية الشكل؟ */
fun isPodbeanEpisodeUrl(url: String): Boolean =
    extractPodbeanEpisodeRef(url) != null

private val PODBEAN_LD_JSON = Regex(
    """<script[^>]+type=["']application/ld\+json["'][^>]*>(.*?)</script>""",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
)
private val PODBEAN_AUDIO_EXTS =
    setOf("mp3", "m4a", "aac", "ogg", "opus", "wav")

/**
 * تحليل صفحة حلقة Podbean — درز نقي للاختبار.
 * التثبيت ثلاثي قبل أي حلّ: JSON-LD حلقة بسلَغ
 * المطلوب، وسلسلة على مضيف البرنامج نفسه،
 * ووسائط على mcdn.podbean.com. لا JSON-LD حلقة
 * أصلاً = غياب (صفحة خطأ الوهمي المثبتة حياً)؛
 * وحلقة لا تطابق المطلوب أو وسائط خارج mcdn =
 * بنية متغيرة، فلا يُقدَّم mp3 حلقة أخرى من
 * الصفحة ولو وُجد.
 */
fun parsePodbeanEpisodePage(
    html: String,
    ref: PodbeanEpisodeRef
): PlatformMediaOutcome {
    var sawEpisode = false
    for (match in PODBEAN_LD_JSON.findAll(html)) {
        val root = try {
            JSONObject(match.groupValues[1].trim())
        } catch (_: Exception) {
            continue
        }
        if (root.optString("@type") != "PodcastEpisode") {
            continue
        }
        sawEpisode = true
        val ldUrl = root.optString("url")
        val ldSegments = extractUrlPath(
            when {
                ldUrl.startsWith("https://") ||
                    ldUrl.startsWith("http://") -> ldUrl
                ldUrl.startsWith("/") -> "https://x$ldUrl"
                else -> "https://x/$ldUrl"
            }
        ).split('/').filter { it.isNotEmpty() }
        val ldSlug = ldSegments
            .takeIf { it.size == 2 && it[0] == "e" }
            ?.get(1)
        if (ldSlug == null ||
            percentDecodeUtf8(ldSlug) !=
            percentDecodeUtf8(ref.slug)
        ) {
            continue
        }
        val series = root.optJSONObject("partOfSeries")
        if (extractUrlHost(series?.optString("url") ?: "") !=
            ref.host
        ) {
            return PlatformMediaOutcome.Failed(
                PlatformFailureKind.PAGE_STRUCTURE_CHANGED
            )
        }
        val mediaUrl = root.optJSONObject("associatedMedia")
            ?.optString("contentUrl")
            ?.takeIf { it.isNotBlank() }
            ?: return PlatformMediaOutcome.Failed(
                PlatformFailureKind.PAGE_STRUCTURE_CHANGED
            )
        val extension = mediaUrl.substringBefore('?')
            .substringAfterLast('.', "").lowercase()
        if (extractUrlHost(mediaUrl) != "mcdn.podbean.com" ||
            !mediaUrl.startsWith("https://") ||
            extension !in PODBEAN_AUDIO_EXTS
        ) {
            return PlatformMediaOutcome.Failed(
                PlatformFailureKind.PAGE_STRUCTURE_CHANGED
            )
        }
        return PlatformMediaOutcome.Resolved(
            options = listOf(
                ResolvedMediaOption(
                    quality = FacebookVideoQuality.AUDIO_ONLY,
                    url = mediaUrl,
                    expiresAtMs =
                        extractMediaUrlExpiryMs(mediaUrl) ?: 0L
                )
            ),
            title = root.optString("name")
                .takeIf { it.isNotBlank() },
            author = series?.optString("name")
                ?.takeIf { it.isNotBlank() }
                ?.let { cleanChannelName(it) },
            thumbnailUrl = extractOgMeta(html, "image")
                ?.takeIf { it.startsWith("https://") }
        )
    }
    return PlatformMediaOutcome.Failed(
        if (sawEpisode) {
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        } else {
            PlatformFailureKind.NO_VIDEO_FOUND
        }
    )
}

/** استخراج حلقة Podbean العامة من صفحة برنامجها. */
fun extractPodbeanEpisode(url: String): PlatformMediaOutcome {
    val ref = extractPodbeanEpisodeRef(url)
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NOT_SINGLE_VIDEO
        )
    val fetch = fetchPlatformPage(
        "https://${ref.host}/e/${ref.slug}/"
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
            fetch.code == 401 ->
                return PlatformMediaOutcome.Failed(
                    PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
                )
            fetch.code !in 200..299 ->
                return PlatformMediaOutcome.Failed(
                    PlatformFailureKind.PLATFORM_BLOCKED
                )
            else -> when (
                val outcome =
                    parsePodbeanEpisodePage(fetch.text, ref)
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
