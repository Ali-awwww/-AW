package com.example.media

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URLDecoder
import java.security.MessageDigest

/**
 * دفعة 5 (طلب علي 2026-12-27): «واجعل التطبيق يعرف
 * روابط الفيديوهات او الاصوات بمجرد الدخول له».
 *
 * عند دخول التطبيق/عودته للواجهة تُفحَص الحافظة، وعند
 * وصول مشاركة (`ACTION_SEND`) يُفحَص نصها، فإن وُجد رابط
 * فيديو/صوت مدعوم ظهرت بطاقة هادئة بزرّي تحميل/تجاهل.
 *
 * قواعد ثابتة:
 * - الكشف نفسه قائم لا قائمة جديدة: المنصة من
 *   [detectExternalPlatform] (41 منصة)، والقبول من
 *   [hasRegisteredExtractor] و[isCanonicalVideoUrl]،
 *   والملف المباشر من امتدادات [MEDIA_VIDEO_EXTENSIONS]/
 *   [MEDIA_AUDIO_EXTENSIONS] المدعومة فعلاً.
 * - لا تحميل صامت أبداً، ولا أي طلب شبكة قبل ضغط
 *   «تحميل»: العنوان المعروض محلي فقط (موضوع المشاركة
 *   إن وصل، أو اسم الملف المباشر) — جلب عنوان من الشبكة
 *   يعني إرسال محتوى الحافظة لخادم قبل موافقة المستخدم،
 *   فلا يُفعَل.
 * - لا تكرار: بصمة الرابط المطبَّع تُحفَظ عند العرض،
 *   فلا تعود البطاقة لنفس الرابط عند كل دخول، والتجاهل
 *   يبقى. المشاركة الصريحة فعل مقصود من المستخدم فتُعرَض
 *   بطاقتها ولو سبق تجاهل الرابط من الحافظة.
 * - رابط غير مدعوم أو نص بلا رابط: صمت تام بلا بطاقة.
 * - إعداد الإيقاف يوقف فحص الحافظة التلقائي؛ المشاركة
 *   الصريحة ليست فحصاً تلقائياً فتبقى بطاقتها.
 *
 * كل ما هنا نقي بلا Android — يُختبر باختبارات وحدة.
 * قراءة الحافظة نفسها في الواجهة فقط (MainActivity عند
 * الاستئناف/تركيز النافذة)، والحالة والحفظ في
 * MediaPlayerViewModel.
 */

/** مصدر الرابط المكتشَف. */
enum class DetectedLinkSource {
    CLIPBOARD,
    SHARE
}

/**
 * رابط مدعوم جاهز للعرض في البطاقة.
 * [platform] اسم المنصة كما يعيده الكشف القائم، أو null
 * لملف وسائط مباشر. [mediaType] معروف للملف المباشر
 * فقط — نوع رابط المنصة لا يُعرَف قبل الفحص فلا يُخمَّن.
 * [title] محلي فقط (موضوع مشاركة/اسم ملف) أو null.
 */
data class DetectedLink(
    val url: String,
    val platform: String?,
    val mediaType: MediaType?,
    val title: String?,
    val fingerprint: String,
    val source: DetectedLinkSource
)

/**
 * مضيفات روابط مشاركة قصيرة لمنصات مدعومة: الرابط
 * نفسه لا يحمل شكل الفيديو القانوني (يوجّه إليه)،
 * فبوابة [isCanonicalVideoUrl] وحدها تُسكت عن أكثر
 * صيغة نسخ شيوعاً (زر «نسخ الرابط» في تيك توك يعطي
 * vm.tiktok.com). ليست قائمة منصات جديدة — المنصة
 * تُكشَف أولاً بالكشف القائم، وهذه المضيفات كلها من
 * نطاقات تلك المنصات نفسها.
 */
private val SHARE_SHORT_HOSTS = setOf(
    "vm.tiktok.com",
    "vt.tiktok.com",
    "redd.it",
    "www.redd.it",
    "b23.tv",
    "kw.ai",
    "lnkd.in"
)

/** كل روابط http(s) في نص، بترتيب ظهورها، مقصوصة الترقيم اللاحق. */
fun extractAllHttpUrls(text: String): List<String> =
    Regex("""https?://[^\s"'<>]+""").findAll(text)
        .map { trimUrlTrailingPunctuation(it.value) }
        .filter { it.isNotEmpty() }
        .toList()

/**
 * هل هذا الرابط وحده فيديو/صوت مدعوم؟ يعيد وصفه أو
 * null للصمت: منصة مكتشَفة بمستخرج مسجَّل وشكل فيديو
 * قانوني أو رابط مشاركة/قصير، أو ملف مباشر بامتداد
 * مدعوم فعلاً (لا wma/rm غير المدعومة — بطاقة تعد
 * بتحميل لا يعمل وعد كاذب).
 */
fun detectSupportedLink(
    url: String,
    source: DetectedLinkSource,
    sharedTitle: String? = null
): DetectedLink? {
    val trimmed = url.trim()
    if (!isHttpUrlText(trimmed)) return null
    val platform = detectExternalPlatform(trimmed)
    if (platform != null) {
        if (!hasRegisteredExtractor(platform)) return null
        val host = extractUrlHost(trimmed)
        val looksLikeMediaPost = isCanonicalVideoUrl(platform, trimmed) ||
            isShareLinkUrl(trimmed) ||
            (host != null && host in SHARE_SHORT_HOSTS)
        if (!looksLikeMediaPost) return null
        return DetectedLink(
            url = trimmed,
            platform = platform,
            mediaType = null,
            title = cleanSharedTitle(sharedTitle, trimmed),
            fingerprint = linkFingerprint(trimmed),
            source = source
        )
    }
    val fileName = extractUrlPath(trimmed)
        .split('/').lastOrNull { it.isNotEmpty() }.orEmpty()
    val extension = mediaExtensionOf(fileName)
    val mediaType = when (extension) {
        in MEDIA_VIDEO_EXTENSIONS -> MediaType.VIDEO
        in MEDIA_AUDIO_EXTENSIONS -> MediaType.AUDIO
        else -> return null
    }
    return DetectedLink(
        url = trimmed,
        platform = null,
        mediaType = mediaType,
        title = cleanSharedTitle(sharedTitle, trimmed)
            ?: decodeFileNameTitle(fileName),
        fingerprint = linkFingerprint(trimmed),
        source = source
    )
}

/** أول رابط مدعوم في نص مختلط (كلام حوله) أو null للصمت. */
fun detectSupportedLinkInText(
    text: String?,
    source: DetectedLinkSource,
    sharedTitle: String? = null
): DetectedLink? {
    if (text.isNullOrBlank()) return null
    for (url in extractAllHttpUrls(text)) {
        detectSupportedLink(url, source, sharedTitle)?.let { return it }
    }
    return null
}

/**
 * قرار عرض البطاقة — درز نقي واحد يجمع كل البوابات:
 * الإعداد يوقف فحص الحافظة، والبصمة المعروضة/المتجاهَلة
 * لا تعود من الحافظة، والرابط الموجود أصلاً في حقل
 * التحميل لا تُعرَض له بطاقة (المستخدم يعالجه فعلاً).
 * المشاركة الصريحة تتجاوز ذاكرة التجاهل والإعداد معاً
 * لأنها فعل مقصود الآن، لكنها لا تتجاوز «في الحقل أصلاً».
 */
fun decideDetectedLinkCard(
    text: String?,
    source: DetectedLinkSource,
    autoDetectEnabled: Boolean,
    seenFingerprints: Set<String>,
    currentDownloadUrl: String,
    sharedTitle: String? = null
): DetectedLink? {
    if (source == DetectedLinkSource.CLIPBOARD && !autoDetectEnabled) {
        return null
    }
    val detected = detectSupportedLinkInText(text, source, sharedTitle)
        ?: return null
    if (detected.url.trim() == currentDownloadUrl.trim()) return null
    if (source == DetectedLinkSource.CLIPBOARD &&
        detected.fingerprint in seenFingerprints
    ) {
        return null
    }
    return detected
}

/**
 * معاملا تتبّع/مشاركة لا يغيّران هوية المحتوى: رابطه
 * نفسه بمعامل مختلف هو الرابط نفسه فلا تعود بطاقته.
 * القائمة محافظة — معامل هوية (v في يوتيوب مثلاً)
 * لا يُمسّ أبداً.
 */
private val TRACKING_QUERY_PARAMS = setOf(
    "utm_source", "utm_medium", "utm_campaign", "utm_term",
    "utm_content", "fbclid", "igsh", "igshid", "si",
    "feature"
)

/**
 * تطبيع رابط لبصمته: مخطط ومضيف بصيغة صغيرة (OkHttp
 * يفعلها)، منفذ افتراضي محذوف، جزء `#` محذوف، معاملات
 * التتبّع محذوفة وبقية المعاملات مرتبة، وشرطة المسار
 * الأخيرة محذوفة. رابط لا يحلّله OkHttp يُطبَّع نصياً
 * بأقل قدر (قصّ وتصغير) فتبقى بصمته ثابتة.
 */
fun normalizeLinkForFingerprint(url: String): String {
    // رابط منصة http ونسخته https محتوى واحد.
    val parsed = upgradeKnownPlatformToHttps(url.trim()).toHttpUrlOrNull()
        ?: return url.trim().lowercase().substringBefore('#')
    val keptParams = (0 until parsed.querySize)
        .map { parsed.queryParameterName(it) to parsed.queryParameterValue(it) }
        .filter { (name, _) -> name.lowercase() !in TRACKING_QUERY_PARAMS }
        .sortedWith(compareBy({ it.first }, { it.second.orEmpty() }))
    val builder = parsed.newBuilder()
        .username("")
        .password("")
        .fragment(null)
        .query(null)
    for ((name, value) in keptParams) {
        builder.addQueryParameter(name, value)
    }
    var normalized = builder.build().toString()
    // شرطة أخيرة في المسار وحده (لا في الجذر) لا تصنع رابطاً آخر.
    val queryStart = normalized.indexOf('?')
    val pathPart = if (queryStart >= 0) {
        normalized.substring(0, queryStart)
    } else {
        normalized
    }
    if (pathPart.length > 1 && pathPart.endsWith('/') &&
        pathPart.count { it == '/' } > 3
    ) {
        normalized = pathPart.dropLast(1) +
            if (queryStart >= 0) normalized.substring(queryStart) else ""
    }
    return normalized
}

/** بصمة SHA-256 للرابط المطبَّع — تُحفَظ بدل الرابط نفسه. */
fun linkFingerprint(url: String): String {
    val digest = MessageDigest.getInstance("SHA-256")
        .digest(normalizeLinkForFingerprint(url).toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }
}

/** سقف ذاكرة البصمات — الأقدم يخرج أولاً. */
const val MAX_SEEN_LINK_FINGERPRINTS = 200

/**
 * إضافة بصمة لذاكرة المعروض/المتجاهَل بترتيب الإدخال
 * وسقف ثابت، فلا تنمو بلا حد ولا تُنسى الأحدث.
 */
fun rememberSeenFingerprint(
    seen: List<String>,
    fingerprint: String,
    maxEntries: Int = MAX_SEEN_LINK_FINGERPRINTS
): List<String> {
    val next = seen.filter { it != fingerprint } + fingerprint
    return if (next.size > maxEntries) {
        next.drop(next.size - maxEntries)
    } else {
        next
    }
}

/** ترميز الذاكرة لسطر واحد في التفضيلات (بصمات سداسية فقط). */
fun encodeSeenFingerprints(seen: List<String>): String =
    seen.joinToString(",")

/** فكّ الذاكرة — أي جزء غير بصمة سداسية يُتجاهَل بصمت. */
fun decodeSeenFingerprints(raw: String?): List<String> {
    if (raw.isNullOrBlank()) return emptyList()
    val hex = Regex("^[0-9a-f]{64}$")
    return raw.split(',')
        .map { it.trim() }
        .filter { hex.matches(it) }
        .distinct()
        .takeLast(MAX_SEEN_LINK_FINGERPRINTS)
}

/**
 * عنوان المشاركة المحلي: موضوع `EXTRA_SUBJECT` إن وصل
 * نصاً حقيقياً — لا رابطاً نفسه ولا فراغاً، وبسقف طول
 * معقول لبطاقة هادئة.
 */
private fun cleanSharedTitle(title: String?, url: String): String? {
    val clean = title?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (clean == url.trim() || isHttpUrlText(clean)) return null
    return clean.take(120)
}

/** اسم ملف مباشر عنواناً محلياً (فكّ ترميز النسبة إن أمكن). */
private fun decodeFileNameTitle(fileName: String): String? {
    if (fileName.isBlank()) return null
    val decoded = try {
        URLDecoder.decode(fileName, "UTF-8")
    } catch (_: Exception) {
        fileName
    }
    return decoded.take(120).takeIf { it.isNotBlank() }
}
