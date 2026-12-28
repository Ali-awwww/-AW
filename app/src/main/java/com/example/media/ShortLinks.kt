package com.example.media

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

import java.net.URLDecoder

/**
 * v1.0.24 — حلّ الروابط القصيرة والمغلَّفة (خطة SnapTube §8 خطوتا 1 و2).
 *
 * دروز نقية خالصة (بلا Android وبلا شبكة) — تُختبر باختبارات
 * وحدة عادية. كلها مقتبسة من سلوك موثَّق في تحليل SnapTube
 * (ANALYSIS.md §2.2ب/ج و§3)، لا من كود منسوخ:
 * - `C2227Nf0.d`: تجريد `share_url` من روابط `share/r`.
 * - `C2227Nf0.g`: تحويل `m.facebook.com` إلى `www.facebook.com`.
 * - `i.o(url)`: تتبّع معامل `next` من صفحة `/login`.
 *
 * لا تسجيل دخول هنا أبداً: هذه الدوال تفكّ تغليف روابط عامة
 * فقط — رابط خاص فعلاً يبقى جدار تسجيل دخول (L-1) بعدها.
 */

/** وكيل سطح المكتب الحديث لطلبات الاستخراج (SnapTube: Chrome 138 على ماك). */
const val BROWSER_DESKTOP_UA: String =
    "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/138.0.0.0 Safari/537.36"

/**
 * ترويسات طلب متصفح كامل (SnapTube `C2227Nf0.a/c`): وكيل سطح
 * مكتب + `sec-fetch-*` + `Accept` كامل + لغة. تُرفَق الكوكيز
 * — إن وُجدت من جلسة متصفح التطبيق الداخلي — عبر المعامل
 * الاختياري (لا تُبنى كوكيز من لا شيء، ولا تُخزَّن هنا).
 */
fun browserRequestHeaders(cookies: String? = null): Map<String, String> {
    val headers = linkedMapOf(
        "User-Agent" to BROWSER_DESKTOP_UA,
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8",
        "Accept-Language" to "en-US,en;q=0.9",
        // لا Accept-Encoding يدوياً أبداً: إعلانه يعطّل فكّ gzip
        // الشفاف في OkHttp، وإعلان br يجعل فيسبوك يردّ بجسم
        // Brotli لا يفكّه OkHttp فيصل المحلِّل قمامة ثنائية
        // (سبب فشل رابط علي على هاتفه في v1.0.28). بلا الترويسة
        // يضيف OkHttp gzip ويفكّه بنفسه.
        "sec-fetch-site" to "none",
        "sec-fetch-mode" to "navigate",
        "sec-fetch-user" to "?1",
        "sec-fetch-dest" to "document",
        "Upgrade-Insecure-Requests" to "1"
    )
    if (!cookies.isNullOrBlank()) headers["Cookie"] = cookies
    return headers
}

/** فكّ ترميز قيمة استعلام مرة واحدة (URL-decode)؛ null عند أي عيب — لا يرمي أبداً. */
private fun decodeQueryValueOnce(encoded: String): String? {
    return try {
        URLDecoder.decode(encoded, "UTF-8")
    } catch (_: Exception) {
        null
    }
}

/** قيمة معامل استعلام ما (أول ظهور، دون فكّ ترميز) أو null. */
private fun rawQueryParam(url: String, name: String): String? {
    val query = url.trim().substringAfter('?', "").substringBefore('#')
    if (query.isEmpty()) return null
    for (pair in query.split('&')) {
        if (pair.startsWith("$name=")) {
            val value = pair.substringAfter('=')
            if (value.isNotEmpty()) return value
        }
    }
    return null
}

/**
 * تجريد الرابط الحقيقي من رابط مشاركة فيسبوك المغلَّف:
 * - `facebook.com/share/r/?share_url=<الرابط>` → الرابط نفسه
 *   (يفكّ الترميز مرة واحدة — القيمة نفسها قد تكون مرمَّزة مرتين
 *   داخل `next`، فيفكّها كل طبقة على حدة).
 * - `l.facebook.com/l.php?u=<الرابط>` (محوّل روابط فيسبوك) → `u`.
 * - غير ذلك → الرابط نفسه بلا مساس.
 */
fun unwrapShareUrl(url: String): String {
    val host = extractUrlHost(url) ?: return url
    val path = extractUrlPath(url)
    if (isHostOrSubdomain(host, "facebook.com") && path.startsWith("/share/r/")) {
        val inner = rawQueryParam(url, "share_url") ?: return url
        return decodeQueryValueOnce(inner) ?: url
    }
    if (isHostOrSubdomain(host, "l.facebook.com") && path == "/l.php") {
        val inner = rawQueryParam(url, "u") ?: return url
        return decodeQueryValueOnce(inner) ?: url
    }
    return url
}

/**
 * فكّ قفل التسجيل (`i.o` في SnapTube): رابط `/login` أو
 * `/login.php` على فيسبوك يحمل معامل `next` بالرابط الحقيقي
 * — يُعاد الرابط الحقيقي (بعد فكّ ترميزه مرة واحدة)؛ وغير
 * رابط تسجيل الدخول أو بلا `next` صالح → الرابط نفسه.
 * مثال حي (لقطة علي): `m.facebook.com/login/?next=https%3A%2F%2Fm.facebook.com%2Freel%2F145...`
 * → `https://m.facebook.com/reel/145...`.
 */
fun unwrapLoginNext(url: String): String {
    val host = extractUrlHost(url) ?: return url
    if (!isHostOrSubdomain(host, "facebook.com")) return url
    val path = extractUrlPath(url)
    if (path != "/login" && path != "/login/" && path != "/login.php" && !path.startsWith("/login/")) {
        return url
    }
    val next = rawQueryParam(url, "next") ?: return url
    val decoded = decodeQueryValueOnce(next) ?: return url
    if (decoded.isBlank()) return url
    // ثغرة كونان 2026-12-12: `next` قد يشير لمضيف مهاجم
    // بمسار يشبه فيديو فيسبوك فيستلم كوكيز الجلسة. لا يُقبَل
    // إلا مضيف فيسبوك، أو مسار نسبي يُحسَم على أصل فيسبوك.
    val decodedHost = extractUrlHost(decoded)
    if (decodedHost != null) {
        val facebookHost = isHostOrSubdomain(decodedHost, "facebook.com") ||
            isHostOrSubdomain(decodedHost, "fb.watch") ||
            isHostOrSubdomain(decodedHost, "fb.com")
        return if (facebookHost) decoded else url
    }
    if (decoded.startsWith("/") && !decoded.startsWith("//")) {
        return "https://www.facebook.com$decoded"
    }
    return url
}

/**
 * تحويل مضيف موبايل فيسبوك إلى سطح المكتب (`C2227Nf0.g`):
 * صفحات `m.facebook.com` تُقفَل بالتسجيل أكثر بكثير؛ صفحة
 * سطح المكتب تعطي بيانات الفيديو. نطاقات فرعية أخرى بلا مساس.
 */
fun preferDesktopFacebookHost(url: String): String {
    val host = extractUrlHost(url) ?: return url
    if (host != "m.facebook.com" && !host.endsWith(".m.facebook.com")) return url
    // مهمة 2025: إعادة البناء بـ HttpUrl لا بتقطيع نصي —
    // التقطيع القديم كان يسقط المسار كله عند شرطة خلفية
    // (`m.facebook.com\\reel\\1` → الجذر) ويبقي أي
    // معلومات مستخدم/منفذ غريب في السلطة. الآن المسار
    // والاستعلام محفوظان كما يقرؤهما OkHttp، والسلطة
    // نظيفة: www.facebook.com بلا مستخدم ولا منفذ.
    val parsed = url.trim().toHttpUrlOrNull() ?: return url
    return parsed.newBuilder()
        .host("www.facebook.com")
        .username("")
        .password("")
        .port(okhttp3.HttpUrl.defaultPort(parsed.scheme))
        .build()
        .toString()
}

/**
 * انتهاء صلاحية رابط وسائط موقَّع: يعيد مللي ثانية منذ
 * الحقبة، أو null عند الغياب/العيب — لا يرمي أبداً.
 * يُخزَّن مع العنصر عند التنزيل ليُقارَن قبل الاستئناف
 * (غير المنتهي يُستأنَف مباشرة، والمنتهي يُعاد استخراجه).
 *
 * الصيغ المثبتة: `oe` سداسي عشري (fbcdn وCDN ميتا)،
 * و`expire`/`expires`/`exp` epoch عشري بالثواني أو
 * المللي (googlevideo وDailymotion وLinkedIn)، وسياسة
 * CloudFront الموقَّعة (`Policy` base64 تحمل
 * `AWS:EpochTime` — SoundCloud). قيمة خارج نطاق معقول
 * (2020–2100) تُرفَض: معامل بنفس الاسم لمعنى آخر لا
 * يصنع انتهاءً كاذباً يفرض إعادة استخراج أبدية أو
 * استئنافاً مباشراً برابط ميت.
 */
fun extractMediaUrlExpiryMs(url: String): Long? {
    rawQueryParam(url, "oe")?.let { hex ->
        hex.toLongOrNull(16)?.let { seconds ->
            plausibleExpiryMs(seconds * 1000L)?.let { return it }
        }
    }
    // deadline: انتهاء روابط CDN Bilibili الموقَّعة
    // (الجولة 29) — النطاق المعقول يحسم أي قيمة غريبة.
    for (name in listOf("expire", "expires", "Expires", "exp", "deadline")) {
        val raw = rawQueryParam(url, name) ?: continue
        val value = raw.toLongOrNull() ?: continue
        // ثوانٍ epoch (~1.7e9) أو مللي (~1.7e12) — التمييز
        // بالمقدار، والنطاق المعقول يحسم الباقي.
        val ms = if (value > 100_000_000_000L) value else value * 1000L
        plausibleExpiryMs(ms)?.let { return it }
    }
    rawQueryParam(url, "Policy")?.let { policy ->
        cloudFrontPolicyExpiryMs(policy)?.let { return it }
    }
    return null
}

/** انتهاء معقول زمنياً (2020–2100) أو null — لا انتهاء مخترَع. */
private fun plausibleExpiryMs(ms: Long): Long? =
    ms.takeIf { it in 1_577_836_800_000L..4_102_444_800_000L }

/**
 * انتهاء سياسة CloudFront الموقَّعة: `Policy` base64
 * (بأبجدية CloudFront الخاصة `-`/`_`/`~` بدل `+`/`/`/`=`)
 * تحمل JSON فيه `"AWS:EpochTime":<ثوانٍ>`. فكّ يدوي بلا
 * Android (الدالة نقية للاختبار)؛ أي عيب → null.
 */
private fun cloudFrontPolicyExpiryMs(policy: String): Long? {
    val standard = policy.replace('-', '+').replace('_', '=')
        .replace('~', '/')
    val decoded = decodeBase64ToString(standard) ?: return null
    val seconds = Regex(""""AWS:EpochTime"\s*:\s*(\d+)""")
        .find(decoded)?.groupValues?.getOrNull(1)
        ?.toLongOrNull() ?: return null
    return plausibleExpiryMs(seconds * 1000L)
}

/** فكّ base64 قياسي إلى نص؛ null عند أي عيب — لا يرمي. */
private fun decodeBase64ToString(encoded: String): String? {
    val alphabet =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    val clean = encoded.trim().trimEnd('=')
    if (clean.isEmpty() || clean.any { it !in alphabet }) return null
    val bytes = mutableListOf<Byte>()
    var buffer = 0
    var bits = 0
    for (char in clean) {
        buffer = (buffer shl 6) or alphabet.indexOf(char)
        bits += 6
        if (bits >= 8) {
            bits -= 8
            bytes += ((buffer shr bits) and 0xFF).toByte()
        }
    }
    return String(bytes.toByteArray(), Charsets.UTF_8)
}

/**
 * الجولة 14 (تدقيق P3) — هل الرابط الموقَّع المخزَّن ما
 * زال صالحاً للاستئناف المباشر بلا إعادة استخراج؟
 * `expiresAtMs` كان يُحفَظ ولا يُقارَن أبداً فيُعاد
 * الاستخراج عند كل استئناف (بطء، وفشل استخراج عابر
 * يقتل تنزيلاً رابطه سليم). صالح فقط بانتهاء معروف
 * يبعد عن الآن بهامش أمان؛ المجهول (0) والمنتهي
 * والقريب من الانتهاء → إعادة استخراج كما كان.
 */
fun signedUrlStillValid(
    expiresAtMs: Long,
    nowMs: Long,
    safetyMarginMs: Long = 120_000L
): Boolean = expiresAtMs > 0L && expiresAtMs - nowMs > safetyMarginMs

/**
 * الجولة 17 — هل الرابط المخزَّن منتهٍ بيقين (انتهاء معروف
 * مضى)؟ المجهول (0) ليس منتهياً بيقين: روابط X وTelegram
 * وPinterest وArchive غير موقَّعة بانتهاء معلن، ففشل إعادة
 * استخراج عابر (شبكة/رفض مؤقت/تغيّر صفحة) لا يقتل
 * استئنافاً رابطه المخزَّن قد يكون سليماً — يُجرَّب مباشرة
 * والعامل يفشل بصدق إن كان ميتاً فعلاً. المنتهي بيقين
 * وحده يُمنع من المحاولة المباشرة (يفشل حتماً بـ4xx).
 */
fun signedUrlKnownExpired(expiresAtMs: Long, nowMs: Long): Boolean =
    expiresAtMs > 0L && expiresAtMs <= nowMs

/**
 * أول رابط http(s) في نص (نص مشاركة `ACTION_SEND`)؛ null
 * عند غيابه. يجرّد علامات الترقيم اللاحقة الشائعة (`)`, `]`, `.`).
 */
fun extractFirstHttpUrl(text: String): String? {
    val match = Regex("""https?://[^\s"'<>]+""").find(text) ?: return null
    return trimUrlTrailingPunctuation(match.value)
}

/**
 * قصّ الترقيم اللاحق من رابط مستخرَج من نص (البند 1093):
 * ترقيم عربي لاحق (؟ ، ؛ ») ليس من الرابط، والقوس
 * المتوازن جزء شرعي منه (video_(1)) فلا يُجرَّد إلا
 * الزائد عن موازنه. تستعمله كل الروابط في النص
 * (LinkDetect) لا الأول وحده.
 */
internal fun trimUrlTrailingPunctuation(rawUrl: String): String {
    var url = rawUrl
    while (url.isNotEmpty()) {
        val last = url.last()
        val strip = when (last) {
            '.', ',', '!', '?', '؟', '،', '؛', '»', '”', '’' -> true
            ')' -> url.count { it == ')' } > url.count { it == '(' }
            ']' -> url.count { it == ']' } > url.count { it == '[' }
            '}' -> url.count { it == '}' } > url.count { it == '{' }
            else -> false
        }
        if (!strip) break
        url = url.dropLast(1)
    }
    return url
}
