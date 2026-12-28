package com.example.media

import org.json.JSONObject

/**
 * الجولة 21 (حزمة B) — توسعة المنصات: Mastodon (المنصة 25).
 * تحقق حي 2026-12-13 بطلب يحاكي الهاتف (gzip فقط، بلا
 * كوكيز/تسجيل، لا Accept-Encoding يدوي — درس Brotli) على
 * منشور فيديو عام (`mastodon.social/@Gargron/117634749643899696`):
 * واجهة الحالة العامة بلا مصادقة —
 * `GET /api/v1/statuses/<id>` على مضيف النسخة نفسه يعيد
 * الحالة بـ`visibility` و`account` و`media_attachments`
 * (نوع `video`/`gifv`/`audio`، ورابط `url` mp4 مباشر على
 * مضيف ملفات النسخة يدعم Range — 206 مثبت حياً — و
 * `preview_url` غلافاً وأبعاد `meta.original` مقاسة).
 * الخط الزمني العام يتطلب مصادقة على mastodon.social،
 * لكن حالة واحدة عامة لا تتطلبها. محتوى عام فقط كما في
 * كل المستخرجات؛ منشور بلا وسائط قابلة للتنزيل (نص/صور)
 * رسالته الصادقة NOT_MEDIA_FILE، وغير العام/المحذوف
 * يُرفض بصدق من رد الواجهة نفسه.
 *
 * النسخ فدرالية بلا مضيف واحد: الكشف على نسخ معروفة
 * كبرى بأي معرّف حالة، أو أي مضيف آخر بصيغة
 * `/@user/<معرّف ثلجي ≥17 رقماً>` المميزة — والتحقق
 * الحاسم من رد الواجهة (مطابقة المعرّف واسم الحساب)
 * قبل أي حلّ، فلا يُنزَّل محتوى غير المطلوب. بديل
 * فُحص حياً واستُبعد في الجولة نفسها: Odysee (صفحته
 * هيكل JS صغير بلا og:video، وواجهة resolve العامة
 * انتهت مهلتها بلا رد).
 */

/** نسخ Mastodon الكبرى المعروفة — الكشف عليها بأي معرّف. */
internal val MASTODON_KNOWN_HOSTS = setOf(
    "mastodon.social", "mastodon.online", "mstdn.social",
    "fosstodon.org", "hachyderm.io", "mas.to",
    "mastodon.world", "infosec.exchange", "techhub.social",
    "social.vivaldi.net", "universeodon.com", "mastodon.art",
    "masto.ai", "ieji.de", "mastodonapp.uk", "c.im",
    "mastodon.scot", "social.coop", "kolektiva.social",
    "mindly.social", "ravenation.club", "mastodon.green",
    "pdx.social", "sfba.social", "indieweb.social"
)

/** مرجع حالة Mastodon: سلطة النسخة (مضيف+منفذ/IPv6) واسم الحساب والمعرّف. */
data class MastodonStatusRef(
    val host: String,
    val username: String,
    val statusId: String
)

/**
 * مرجع الحالة من `/@user/<id>` أو `/@user@instance/<id>`
 * أو `/users/<user>/statuses/<id>`. على نسخة معروفة يكفي
 * معرّف رقمي (≥5 أرقام)؛ على مضيف غريب يُشترط المعرّف
 * الثلجي الطويل (≥17 رقماً) حتى لا تُصنَّف صفحات أخرى
 * بصيغة مشابهة منصةً خطأً.
 */
fun extractMastodonStatusRef(url: String): MastodonStatusRef? {
    val host = extractUrlHost(url) ?: return null
    // الجولة 34: السلطة كاملة للجلب (منفذ/IPv6)،
    // والمضيف العاري وحده لفحص النسخ المعروفة.
    val authority = extractUrlAuthority(url) ?: return null
    val segments = extractUrlPath(url).split('/')
        .filter { it.isNotEmpty() }
    val (rawUser, id) = when {
        segments.size == 2 && segments[0].startsWith("@") ->
            segments[0].removePrefix("@") to segments[1]
        segments.size == 4 && segments[0] == "users" &&
            segments[2] == "statuses" -> segments[1] to segments[3]
        else -> return null
    }
    // اسم الحساب المحلي قبل @ النسخة البعيدة إن وُجدت.
    val username = rawUser.substringBefore('@')
    if (username.isEmpty() || !username.all {
            it.isLetterOrDigit() || it == '_' || it == '.' || it == '-'
        }
    ) {
        return null
    }
    if (id.isEmpty() || !id.all { it.isDigit() }) return null
    val known = host in MASTODON_KNOWN_HOSTS
    if (known && id.length < 5) return null
    if (!known && id.length < 17) return null
    return MastodonStatusRef(authority, username, id)
}

/** هل الرابط حالة Mastodon واحدة؟ */
fun isMastodonStatusUrl(url: String): Boolean =
    extractMastodonStatusRef(url) != null

/** نص HTML إلى نص عادي قصير للعنوان — درز نقي. */
internal fun mastodonPlainTitle(html: String): String? {
    val text = html
        .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), " ")
        .replace(Regex("</p>", RegexOption.IGNORE_CASE), " ")
        .replace(Regex("<[^>]+>"), "")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace(Regex("\\s+"), " ")
        .trim()
    return text.take(120).takeIf { it.isNotBlank() }
}

/**
 * تحليل ردّ حالة Mastodon — درز نقي. التثبيت أولاً:
 * معرّف الرد يطابق المطلوب واسم حسابه يطابق مسار
 * الرابط (إلا التعزيز `reblog` فوسائطه لصاحب الأصل
 * ويُتحقق من وجود رابطه)، والرؤية عامة/غير مدرجة فقط.
 * خيار لكل مرفق فيديو/صوت بجودة من أبعاده المقاسة؛
 * الحجم غير معلن في الرد فلا يُخترع (-1).
 */
fun parseMastodonStatus(
    jsonText: String,
    ref: MastodonStatusRef
): PlatformMediaOutcome {
    val root = try {
        JSONObject(jsonText)
    } catch (_: Exception) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    }
    if (root.optString("id") != ref.statusId) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    }
    val reblog = root.optJSONObject("reblog")
    val status = reblog ?: root
    val account = status.optJSONObject("account")
    val accountName = account?.optString("username")
        ?.substringBefore('@')
    if (reblog == null &&
        !accountName.equals(ref.username, ignoreCase = true)
    ) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    }
    when (status.optString("visibility")) {
        "public", "unlisted" -> Unit
        "private", "direct" -> return PlatformMediaOutcome.Failed(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
        )
        else -> return PlatformMediaOutcome.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    }
    val attachments = status.optJSONArray("media_attachments")
    val options = mutableListOf<ResolvedMediaOption>()
    var thumbnail: String? = null
    if (attachments != null) {
        for (i in 0 until attachments.length()) {
            val item = attachments.optJSONObject(i) ?: continue
            val type = item.optString("type")
            if (type !in setOf("video", "gifv", "audio")) continue
            // مهمة 2247: بادئة https وحدها تمرّر روابط
            // بلا مضيف؛ التحليل يشترط مضيفاً صالحاً دون
            // تثبيته على مضيف النسخة (فدرالية مشروعة).
            val mediaUrl = item.optString("url")
                .takeIf { parseHttpsUrl(it) != null } ?: continue
            val original = item.optJSONObject("meta")
                ?.optJSONObject("original")
            val width = original?.optInt("width", 0) ?: 0
            val height = original?.optInt("height", 0) ?: 0
            val quality = when {
                type == "audio" -> FacebookVideoQuality.AUDIO_ONLY
                width > 0 && height > 0 -> qualityForMeasuredDimensions(
                    MeasuredDimensions(width, height)
                )
                else -> FacebookVideoQuality.UNKNOWN
            }
            options += ResolvedMediaOption(
                quality = quality,
                url = mediaUrl,
                sizeBytes = -1L
            )
            if (thumbnail == null) {
                thumbnail = item.optString("preview_url")
                    .takeIf { parseHttpsUrl(it) != null }
            }
        }
    }
    if (options.isEmpty()) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NOT_MEDIA_FILE
        )
    }
    val author = account?.optString("display_name")
        ?.takeIf { it.isNotBlank() }
        ?: accountName?.takeIf { it.isNotBlank() }
    return PlatformMediaOutcome.Resolved(
        options = options,
        title = mastodonPlainTitle(status.optString("content")),
        author = author?.let { cleanChannelName(it) },
        thumbnailUrl = thumbnail
    )
}

/** استخراج وسائط حالة Mastodon العامة من واجهة نسختها. */
fun extractMastodonVideo(url: String): PlatformMediaOutcome {
    val ref = extractMastodonStatusRef(url)
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NOT_SINGLE_VIDEO
        )
    return when (
        val fetch = fetchPlatformPage(
            "https://${ref.host}/api/v1/statuses/${ref.statusId}"
        )
    ) {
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
            else -> parseMastodonStatus(fetch.text, ref)
        }
    }
}
