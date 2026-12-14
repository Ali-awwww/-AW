package com.example.media

/**
 * الجولة 31 (حزمة B) — توسعة المنصات: Apple Podcasts
 * (المنصة 39). تحقق حي 2026-12-14 بطلب يحاكي الهاتف
 * (gzip فقط، بلا كوكيز/تسجيل، لا Accept-Encoding
 * يدوي — درس Brotli) على حلقتين عامتين حقيقيتين
 * (إنجليزية وعربية من المتجر السعودي):
 * صفحة الحلقة العامة
 * `podcasts.apple.com/<cc>/podcast/id<collection>?i=<episode>`
 * ‏(بلا slug أيضاً، وتعيد التوجيه للرابط القانوني)
 * تحمل في JSON المضمَّن `contentId` = معرّف الحلقة
 * نفسه و`mediaEnclosures` فيها `streamUrl` ملف
 * الحلقة الكامل (mp3، Range 206 مثبت على مضيف
 * الناشر) و`priceType":"STDQ"` و`mediaKinds`
 * ‏(audio/video). التثبيت ثلاثي: الرابط القانوني
 * ‏(canonical) يحمل `i=<episode>` نفسه، وعلامات
 * `contentId` تملك تطابق التيار (pinMatchesToOwner
 * فلا يُسرق تيار حلقة مقترحة)، و`og:title` عنوان
 * الحلقة و`og:description` بصيغة
 * «Podcast Episode · <اسم البرنامج> · …» فيعطي
 * القناة لمجلد الشخص و`og:image` الغلاف.
 *
 * جدران صادقة مثبتة حياً: معرّف حلقة وهمي يعيد
 * التوجيه لصفحة البرنامج (canonical بلا `i=`)
 * فيُصنَّف غياباً لا يُنزَّل أحدث حلقة صامتاً؛ وصفحة
 * برنامج بلا `i=` ليست حلقة واحدة. واجهة iTunes
 * lookup العامة فُحصت أيضاً: الحلقة بمعرّفها وحده
 * تعيد 0 نتيجة، وبالمجموعة تعيد أحدث 200 حلقة فقط
 * فالحلقات الأقدم تضيع — صفحة الحلقة نفسها أدق
 * وأشمل فهي المسار. اشتراك/مدفوع: enclosure بسعر
 * غير STDQ لا يُقدَّم، وغياب enclosure عام مع
 * تثبيت الحلقة جدار دخول/اشتراك بصدق (لا عيّنة
 * مدفوعة حية متاحة للفحص — حدّ موثق).
 *
 * Audius فُحصت في الجولة نفسها وثبتت صالحة حياً
 * ‏(واجهة عامة، resolve مثبّت على permalink، تيار
 * 206) لكنها موسيقى أساساً؛ Apple Podcasts أولى
 * لمحاضرات/بودكاست المستخدم فاختيرت، وAudius
 * مرشحة موثقة لجولة لاحقة إن طلبها علي.
 */

/** مرجع حلقة Apple Podcasts: متجر ومجموعة وحلقة. */
data class ApplePodcastsRef(
    val country: String,
    val collectionId: String,
    val episodeId: String
)

private val APPLE_PODCASTS_ID = Regex("\\d{5,15}")
private val APPLE_PODCASTS_COUNTRY = Regex("[a-z]{2}")

/**
 * مرجع حلقة من
 * `/<cc>/podcast/<slug>/id<collection>?i=<episode>`
 * أو بلا slug، على مضيف Apple Podcasts نفسه حصراً
 * ‏(و`itunes.apple.com` القديم بصيغة podcast نفسها).
 * صفحة برنامج بلا `i=` ليست حلقة واحدة فتعود null.
 */
fun extractApplePodcastsRef(url: String): ApplePodcastsRef? {
    val host = extractUrlHost(url) ?: return null
    if (host != "podcasts.apple.com" &&
        host != "itunes.apple.com"
    ) {
        return null
    }
    val segments = extractUrlPath(url).split('/')
        .filter { it.isNotEmpty() }
    val podcastIndex = segments.indexOf("podcast")
    if (podcastIndex < 0) return null
    val collectionSegment = segments.lastOrNull() ?: return null
    if (!collectionSegment.startsWith("id")) return null
    val collectionId = collectionSegment.removePrefix("id")
    if (!APPLE_PODCASTS_ID.matches(collectionId)) return null
    val query = url.substringAfter('?', "")
        .substringBefore('#')
    val episodeId = query.split('&')
        .firstOrNull { it.startsWith("i=") }
        ?.removePrefix("i=")
        ?: return null
    if (!APPLE_PODCASTS_ID.matches(episodeId)) return null
    val country = segments.getOrNull(podcastIndex - 1)
        ?.lowercase()
        ?.takeIf { APPLE_PODCASTS_COUNTRY.matches(it) }
        ?: "us"
    return ApplePodcastsRef(country, collectionId, episodeId)
}

/** هل الرابط حلقة Apple Podcasts واحدة قانونية؟ */
fun isApplePodcastsEpisodeUrl(url: String): Boolean =
    extractApplePodcastsRef(url) != null

/**
 * تحليل صفحة حلقة Apple Podcasts — درز نقي للاختبار.
 * التثبيت على canonical `i=` وعلامات contentId قبل
 * أي حلّ؛ enclosure مدفوع (priceType غير STDQ) لا
 * يُقدَّم أبداً.
 */
fun parseApplePodcastsPage(
    html: String,
    ref: ApplePodcastsRef
): PlatformMediaOutcome {
    val canonicalEpisode = Regex(
        """rel="canonical"[^>]+href="[^"]*[?&]i=(\d+)"""
    ).find(html)?.groupValues?.getOrNull(1)
    if (canonicalEpisode != ref.episodeId) {
        // حلقة وهمية/محذوفة: Apple تعيد التوجيه لصفحة
        // البرنامج بلا i= — غياب صادق، لا أحدث حلقة.
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NO_VIDEO_FOUND
        )
    }
    val markers = Regex(""""contentId":"(\d+)"""")
        .findAll(html)
        .map { it.range.first to it.groupValues[1] }
        .toList()
    if (markers.none { it.second == ref.episodeId }) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    }
    // تنبيه: إغلاق raw-string بعد `([^"]*)` يبتلع علامة
    // الاقتباس الختامية من النمط (مثبت بفحص حي على
    // صفحة حقيقية) — تُبنى صراحة بدمج.
    val enclosurePattern = Regex(
        """"streamUrl":"((?:[^"\\]|\\.)*)","priceType":"""" +
            """([^"]*)"(?:,"duration":\d+)?,"mediaKinds":""" +
            """\[([^\]]*)\]"""
    )
    val allEnclosures = enclosurePattern.findAll(html).toList()
    val owned = pinMatchesToOwner(
        allEnclosures,
        markers,
        ref.episodeId
    )
    val seen = linkedSetOf<String>()
    val audioOptions = mutableListOf<ResolvedMediaOption>()
    val videoOptions = mutableListOf<ResolvedMediaOption>()
    var sawPaidEnclosure = false
    for (match in owned) {
        val streamUrl = unescapeFacebookJsonString(
            match.groupValues[1]
        )
        if (!streamUrl.startsWith("https://")) continue
        val priceType = match.groupValues[2]
        if (priceType != "STDQ") {
            sawPaidEnclosure = true
            continue
        }
        val mediaKinds = match.groupValues[3]
        val isVideo = mediaKinds.contains("\"video\"")
        val key = "$isVideo|$streamUrl"
        if (!seen.add(key)) continue
        val option = ResolvedMediaOption(
            quality = if (isVideo) {
                FacebookVideoQuality.UNKNOWN
            } else {
                FacebookVideoQuality.AUDIO_ONLY
            },
            url = streamUrl,
            expiresAtMs = extractMediaUrlExpiryMs(streamUrl) ?: 0L
        )
        if (isVideo) videoOptions += option else audioOptions += option
    }
    val options = videoOptions + audioOptions
    if (options.isEmpty()) {
        return PlatformMediaOutcome.Failed(
            when {
                // enclosure مدفوع وحده، أو لا enclosure
                // أصلاً مع تثبيت الحلقة: اشتراك Apple
                // Podcasts غالباً — جدار دخول صادق.
                sawPaidEnclosure || allEnclosures.isEmpty() ->
                    PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
                // enclosures موجودة لكن لا واحد مملوك
                // للحلقة المطلوبة: بنية تغيّرت، لا نسرق
                // تيار حلقة أخرى.
                else -> PlatformFailureKind.PAGE_STRUCTURE_CHANGED
            }
        )
    }
    val description = extractOgMeta(html, "description")
    val author = description
        ?.split(" · ")
        ?.takeIf { it.size >= 3 && it[0] == "Podcast Episode" }
        ?.getOrNull(1)
        ?.let { cleanChannelName(it) }
    return PlatformMediaOutcome.Resolved(
        options = options,
        title = extractOgMeta(html, "title"),
        author = author,
        thumbnailUrl = extractOgMeta(html, "image")
            ?.takeIf { it.startsWith("https://") }
    )
}

/** استخراج حلقة Apple Podcasts العامة من صفحتها. */
fun extractApplePodcastsEpisode(url: String): PlatformMediaOutcome {
    val ref = extractApplePodcastsRef(url)
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NOT_SINGLE_VIDEO
        )
    // رابط مطبَّع بلا slug: مثبت حياً أنه يعيد التوجيه
    // لصفحة الحلقة القانونية نفسها، ويتجنب ترميز slug.
    val pageUrl = "https://podcasts.apple.com/${ref.country}" +
        "/podcast/id${ref.collectionId}?i=${ref.episodeId}"
    return when (val fetch = fetchPlatformPage(pageUrl)) {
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
            else -> parseApplePodcastsPage(fetch.text, ref)
        }
    }
}
