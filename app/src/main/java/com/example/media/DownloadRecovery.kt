package com.example.media

/**
 * دفعة 5 — HTTP 403 وتكرار التحميل.
 *
 * دروز نقية فقط (لا شبكة ولا Android) لقرارين:
 *
 * 1. استرداد 403/410 أثناء التحميل: العامل يعيد المحاولة
 *    مرة واحدة بترويسات/جلسة مجدَّدة (انظر
 *    [downloadRequestHeaders])، فإن بقي الرفض وكان للتنزيل
 *    رابط أصلي قابل لإعادة الاستخراج أعاد
 *    `MediaPlayerViewModel` استخراج الرابط الأصلي واستأنف
 *    — بحدّ واضح [MAX_AUTO_403_REEXTRACT_ATTEMPTS] محاولات
 *    تلقائية لكل بدء/استئناف صريح من المستخدم، عدّادها
 *    محفوظ في التفضيلات فلا يعيد موت العملية تصفيره
 *    في حلقة لا نهائية. استحال الاسترداد → فشل صادق
 *    محدد [download403HonestMessage] وزر إعادة المحاولة
 *    القائم في الواجهة والإشعار.
 * 2. منع/دمج التحميل المكرر: طلب عادي لنفس المحتوى
 *    (رابط أصلي مطبَّع، أو رابط وسائط نفسه، أو عنوان+حجم)
 *    وبنفس الصيغة لا يُنشئ نسخة ثانية: النشط يُدمج فيه،
 *    والفاشل/الموقوف يُستأنف (جزئيه محفوظ)، والمكتمل
 *    يُبلَّغ أنه موجود. صيغة أخرى مثبتة (نوع آخر، حجم
 *    آخر، وسيط آخر، ارتفاع HLS آخر، امتداد آخر) تمرّ
 *    نسخة إضافية، و«إعادة التحميل بصيغة أخرى» الصريحة
 *    تمرّ دائماً بعلم `allowDuplicateCopy` لأنها نسخة
 *    إضافية مقصودة بنص حوارها.
 */

/** حدّ محاولات إعادة الاستخراج التلقائية عند 403/410. */
const val MAX_AUTO_403_REEXTRACT_ATTEMPTS: Int = 2

/** قرار استرداد رفض 403/410 بعد تجديد الترويسات في العامل. */
enum class Download403Recovery {
    /** إعادة استخراج الرابط الأصلي ثم الاستئناف. */
    REEXTRACT_ORIGIN,

    /** استحال الاسترداد التلقائي — فشل صادق محدد. */
    FAIL_HONEST
}

/** رمز HTTP من رسالة خطأ العامل («خطأ من الخادم: HTTP 403»). */
fun httpStatusCodeFromDownloadError(error: String?): Int? =
    error?.let {
        Regex("""HTTP\s+(\d{3})""").find(it)?.groupValues?.get(1)
            ?.toIntOrNull()
    }

/**
 * قرار الاسترداد: 403/410 وحدهما (رابط موقّع منتهٍ/مرفوض)
 * مع أصل قابل لإعادة الاستخراج ومحاولات متبقية →
 * إعادة استخراج؛ غير ذلك فشل صادق. بلا أصل كان العامل
 * قد جرّب تجديد الترويسات/الجلسة مرة قبل الوصول هنا.
 */
fun decideDownload403Recovery(
    error: String?,
    canReextractOrigin: Boolean,
    attemptsUsed: Int
): Download403Recovery {
    val code = httpStatusCodeFromDownloadError(error)
    return if (
        (code == 403 || code == 410) && canReextractOrigin &&
        attemptsUsed < MAX_AUTO_403_REEXTRACT_ATTEMPTS
    ) {
        Download403Recovery.REEXTRACT_ORIGIN
    } else {
        Download403Recovery.FAIL_HONEST
    }
}

/**
 * رسالة الفشل الصادقة المحددة عند استحالة استرداد
 * 403/410: تقول ما جُرّب فعلاً (تجديد الترويسات، وإعادة
 * استخراج الأصل بعددها) وزر إعادة المحاولة القائم في
 * بطاقة التنزيل وإشعار الفشل هو طريق المحاولة التالية.
 */
fun download403HonestMessage(
    code: Int,
    hasOrigin: Boolean,
    attemptsUsed: Int
): String = if (hasOrigin && attemptsUsed > 0) {
    "رفض الخادم التحميل (HTTP $code) حتى بعد إعادة استخراج " +
        "الرابط الأصلي $attemptsUsed مرة وتجديد طلب التحميل — " +
        "اضغط زر إعادة المحاولة في بطاقة التنزيل للمحاولة من جديد."
} else if (hasOrigin) {
    "رفض الخادم التحميل (HTTP $code) حتى بعد تجديد طلب " +
        "التحميل — اضغط زر إعادة المحاولة في بطاقة التنزيل " +
        "لإعادة استخراج الرابط الأصلي والمحاولة من جديد."
} else {
    "رفض الخادم التحميل (HTTP $code) حتى بعد تجديد ترويسات " +
        "طلب التحميل — اضغط زر إعادة المحاولة في بطاقة " +
        "التنزيل للمحاولة من جديد."
}

/**
 * ترويسات طلب تحميل الوسائط. العادية كما كانت (User-Agent
 * مطابق لعميل الاستخراج + Referer المنصة إن وُجد).
 * المجدَّدة بعد 403 تحاكي طلب وسائط متصفح الهاتف الحقيقي:
 * Referer هو الرابط الأصلي نفسه (صفحة المنصة) لا جذر
 * المضيف، وAccept/Accept-Language/sec-fetch-* لعنصر
 * وسائط — وبلا `Accept-Encoding` يدوي أبداً (درس Brotli:
 * إعلانه يعطّل فكّ gzip الشفاف في OkHttp) وبلا كوكيز
 * مخترعة؛ تجديد الجلسة نفسه (إفراغ مجمّع الاتصالات)
 * عند العامل.
 */
fun downloadRequestHeaders(
    url: String,
    originUrl: String,
    mediaType: MediaType,
    refreshed: Boolean,
    userAgent: String,
    mediaReferer: String?
): Map<String, String> {
    if (!refreshed) {
        val headers = linkedMapOf("User-Agent" to userAgent)
        mediaReferer?.let { headers["Referer"] = it }
        return headers
    }
    val origin = originUrl.trim().takeIf {
        it.startsWith("http://", true) ||
            it.startsWith("https://", true)
    }
    val originHost = origin?.let { extractUrlHost(it) }
    val mediaHost = extractUrlHost(url)
    val headers = linkedMapOf(
        "User-Agent" to userAgent,
        "Accept" to "*/*",
        "Accept-Language" to "en-US,en;q=0.9",
        "sec-fetch-dest" to if (mediaType == MediaType.AUDIO) {
            "audio"
        } else {
            "video"
        },
        "sec-fetch-mode" to "no-cors",
        "sec-fetch-site" to when {
            originHost == null -> "cross-site"
            originHost == mediaHost -> "same-origin"
            else -> "cross-site"
        }
    )
    (origin ?: mediaReferer)?.let { headers["Referer"] = it }
    return headers
}

/** معلمات تتبّع لا تغيّر المحتوى — تُحذف عند التطبيع. */
private val TRACKING_QUERY_PARAMS = setOf(
    "fbclid", "gclid", "dclid", "igshid", "mc_cid", "mc_eid",
    "si", "feature", "ref_src", "ref_url", "spm",
    "_branch_match_id", "mibextid", "sfnsn", "wtsid", "__tn__",
    "igsh"
)

/**
 * تطبيع رابط لأغراض هوية المحتوى (لا للجلب): مخطط
 * https موحَّد، مضيف صغير الحروف بلا www (وبلا m. لمنصات
 * معروفة)، منفذ افتراضي محذوف، شرطة أخيرة وشظية
 * محذوفتان، معلمات تتبّع محذوفة وبقية الاستعلام مرتّب،
 * وروابط يوتيوب المختصرة/القصيرة تُردّ إلى watch?v=.
 * غير http(s) → النص مشذّباً كما هو.
 */
fun normalizeDownloadIdentityUrl(rawUrl: String): String {
    val trimmed = rawUrl.trim()
    val schemeEnd = trimmed.indexOf("://")
    if (schemeEnd <= 0) return trimmed
    val scheme = trimmed.substring(0, schemeEnd).lowercase()
    if (scheme != "http" && scheme != "https") return trimmed
    val rest = trimmed.substring(schemeEnd + 3)
        .substringBefore('#')
    val authority = rest.substringBefore('/').substringBefore('?')
    val afterAuthority = rest.removePrefix(authority)
    val pathPart = afterAuthority.substringBefore('?')
    val queryPart = afterAuthority.substringAfter('?', "")
    var host = authority.substringBefore(':').lowercase()
    val port = authority.substringAfter(':', "")
    val knownMobileHosts = setOf(
        "m.facebook.com", "web.facebook.com", "m.youtube.com",
        "music.youtube.com", "m.instagram.com", "mobile.twitter.com",
        "m.tiktok.com"
    )
    if (host in knownMobileHosts) {
        host = host.substringAfter('.')
    }
    if (host.startsWith("www.")) host = host.removePrefix("www.")
    val keptPort = port.takeIf {
        it.isNotBlank() && it != "80" && it != "443"
    }
    val path = pathPart.replace(Regex("/{2,}"), "/")
        .trimEnd('/').ifBlank { "" }
    val params = queryPart.split('&')
        .filter { it.isNotBlank() }
        .map {
            it.substringBefore('=') to it.substringAfter('=', "")
        }
        .filter { (key, _) ->
            val lower = key.lowercase()
            !lower.startsWith("utm_") && lower !in TRACKING_QUERY_PARAMS
        }

    // يوتيوب: كل صيغ الرابط لنفس الفيديو هوية واحدة.
    if (host == "youtu.be") {
        val id = path.trim('/').substringBefore('/')
        if (id.isNotBlank()) {
            return "https://youtube.com/watch?v=$id"
        }
    }
    if (host == "youtube.com") {
        val segments = path.trim('/').split('/')
            .filter { it.isNotBlank() }
        val videoId = when {
            segments.size >= 2 && segments[0] in setOf(
                "shorts", "embed", "live", "v"
            ) -> segments[1]
            path == "/watch" ->
                params.firstOrNull { it.first == "v" }?.second
            else -> null
        }
        if (!videoId.isNullOrBlank()) {
            return "https://youtube.com/watch?v=$videoId"
        }
    }

    val query = params
        .sortedWith(compareBy({ it.first }, { it.second }))
        .joinToString("&") {
            if (it.second.isEmpty()) it.first
            else "${it.first}=${it.second}"
        }
    return buildString {
        append("https://").append(host)
        keptPort?.let { append(':').append(it) }
        append(path)
        if (query.isNotEmpty()) append('?').append(query)
    }
}

/** واصف هوية طلب/عنصر تحميل لقرار الدمج. */
data class DownloadIdentityDescriptor(
    val originUrl: String,
    val url: String,
    val mediaType: MediaType,
    val mediaLabel: String = "",
    val totalBytes: Long = -1L,
    val fileName: String = "",
    val hlsTargetHeight: Int = 0
)

enum class DuplicateDownloadDecision {
    /** لا مكرر — يُنشأ تحميل جديد. */
    ALLOW,

    /** نفس المحتوى والصيغة يجري الآن — يُدمج فيه. */
    MERGE_ACTIVE,

    /** نفس المحتوى والصيغة فاشل/موقوف — يُستأنف هو. */
    MERGE_RESUME_INACTIVE,

    /** نفس المحتوى والصيغة مكتمل — موجود مسبقاً. */
    MERGE_COMPLETED
}

/** عنوان ملف مطبَّع: بلا امتداد ولا لاحقة صيغة إعادة تحميل. */
private fun normalizedDownloadTitle(fileName: String): String {
    var base = fileName.trim()
    val extension = mediaExtensionOf(base)
    if (extension.isNotBlank() && extension.length <= 5) {
        base = base.dropLast(extension.length + 1)
    }
    val suffixStart = base.lastIndexOf(" (")
    if (suffixStart > 0 && base.endsWith(")")) {
        val suffix = base.substring(suffixStart + 2, base.length - 1)
        if (suffix == "صوت فقط" || suffix == "فيديو" ||
            suffix.startsWith("فيديو —")
        ) {
            base = base.substring(0, suffixStart)
        }
    }
    return base.trim().lowercase()
        .replace(Regex("\\s+"), " ")
}

/** هل الواصفان نفس المحتوى (بغض النظر عن الصيغة)؟ */
fun sameDownloadContent(
    a: DownloadIdentityDescriptor,
    b: DownloadIdentityDescriptor
): Boolean {
    val aOrigin = normalizeDownloadIdentityUrl(a.originUrl)
    val bOrigin = normalizeDownloadIdentityUrl(b.originUrl)
    if (aOrigin.isNotBlank() && aOrigin == bOrigin) return true
    val aUrl = normalizeDownloadIdentityUrl(a.url)
    val bUrl = normalizeDownloadIdentityUrl(b.url)
    if (aUrl.isNotBlank() && aUrl == bUrl) return true
    if (aOrigin.isNotBlank() && aOrigin == bUrl) return true
    if (bOrigin.isNotBlank() && bOrigin == aUrl) return true
    // عنوان+حجم: رابطان مختلفان لنفس الملف (مرآتان مثلاً).
    // الأسماء المخترعة (download_1234) لا هوية لها.
    val aTitle = normalizedDownloadTitle(a.fileName)
    val bTitle = normalizedDownloadTitle(b.fileName)
    return aTitle.isNotBlank() && aTitle == bTitle &&
        !isInventedFallbackName(a.fileName) &&
        a.totalBytes > 0L && a.totalBytes == b.totalBytes &&
        a.mediaType == b.mediaType
}

/**
 * هل الصيغتان مختلفتان بيقين؟ اختلاف مثبت واحد يكفي
 * لنسخة إضافية مقصودة؛ غياب المعلومة (حجم مجهول مثلاً)
 * لا يُخترع اختلافاً.
 */
fun provablyDifferentDownloadFormat(
    a: DownloadIdentityDescriptor,
    b: DownloadIdentityDescriptor
): Boolean {
    if (a.mediaType != b.mediaType) return true
    if (a.mediaLabel.isNotBlank() && b.mediaLabel.isNotBlank() &&
        a.mediaLabel.trim() != b.mediaLabel.trim()
    ) {
        return true
    }
    if (a.totalBytes > 0L && b.totalBytes > 0L &&
        a.totalBytes != b.totalBytes
    ) {
        return true
    }
    if (a.hlsTargetHeight > 0 && b.hlsTargetHeight > 0 &&
        a.hlsTargetHeight != b.hlsTargetHeight
    ) {
        return true
    }
    val aExtension = mediaExtensionOf(a.fileName).lowercase()
    val bExtension = mediaExtensionOf(b.fileName).lowercase()
    return aExtension.isNotBlank() && bExtension.isNotBlank() &&
        aExtension != bExtension
}

/**
 * قرار دمج طلب تحميل عادي في عنصر قائم، أو null إن لم
 * يكن مكرراً له. الأولوية عند تعدد المطابقات في
 * [decideDuplicateDownload].
 */
fun duplicateDecisionFor(
    request: DownloadIdentityDescriptor,
    existing: DownloadItem,
    existingHlsTargetHeight: Int = 0
): DuplicateDownloadDecision? {
    val existingDescriptor = DownloadIdentityDescriptor(
        originUrl = existing.originUrl,
        url = existing.url,
        mediaType = existing.mediaType,
        mediaLabel = existing.mediaLabel,
        totalBytes = existing.totalBytes,
        fileName = existing.fileName,
        hlsTargetHeight = existingHlsTargetHeight
    )
    if (!sameDownloadContent(request, existingDescriptor)) {
        return null
    }
    if (provablyDifferentDownloadFormat(request, existingDescriptor)) {
        return null
    }
    return when (existing.status) {
        DownloadStatus.QUEUED,
        DownloadStatus.DOWNLOADING,
        DownloadStatus.PROCESSING ->
            DuplicateDownloadDecision.MERGE_ACTIVE
        DownloadStatus.FAILED,
        DownloadStatus.PAUSED ->
            DuplicateDownloadDecision.MERGE_RESUME_INACTIVE
        DownloadStatus.COMPLETED ->
            DuplicateDownloadDecision.MERGE_COMPLETED
    }
}

/**
 * قرار الدمج الكلي لطلب جديد أمام القائمة القائمة مع
 * العنصر المطابق. `allowDuplicateCopy` (إعادة التحميل
 * بصيغة أخرى الصريحة) يمرّ دائماً نسخة إضافية مقصودة.
 * الأولوية: نشط ثم فاشل/موقوف ثم مكتمل.
 */
fun decideDuplicateDownload(
    request: DownloadIdentityDescriptor,
    existing: List<DownloadItem>,
    existingHlsTargetHeight: (DownloadItem) -> Int = { 0 },
    allowDuplicateCopy: Boolean = false
): Pair<DuplicateDownloadDecision, DownloadItem?> {
    if (allowDuplicateCopy) {
        return DuplicateDownloadDecision.ALLOW to null
    }
    val matches = existing.mapNotNull { item ->
        duplicateDecisionFor(
            request, item, existingHlsTargetHeight(item)
        )?.let { it to item }
    }
    for (decision in listOf(
        DuplicateDownloadDecision.MERGE_ACTIVE,
        DuplicateDownloadDecision.MERGE_RESUME_INACTIVE,
        DuplicateDownloadDecision.MERGE_COMPLETED
    )) {
        matches.firstOrNull { it.first == decision }?.let {
            return it
        }
    }
    return DuplicateDownloadDecision.ALLOW to null
}
