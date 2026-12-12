package com.example.media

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
    val afterScheme = url.trim().substringAfter("://", "")
    if (afterScheme.isEmpty()) return url
    val rest = afterScheme.substringAfter('/', "")
    val prefix = url.trim().substringBefore("://", "")
    val newHost = "www.facebook.com"
    return if (rest.isEmpty()) {
        "$prefix://$newHost"
    } else {
        "$prefix://$newHost/$rest"
    }
}

/**
 * هل الرابط رابط قصير/مبهم الهوية يحتاج حلّ إعادة توجيه
 * قبل أي تصنيف؟ `fb.watch` و`ig.me` و`tt.site` و`facebook.com/share/`.
 * (النسخة الفيسبوكية وحدها في `isShareLinkUrl` — هذه أوسع،
 * لكل المواقع، وتُستخدم في حلّال إعادة التوجيه.)
 */
fun isShortLinkUrl(url: String): Boolean {
    val host = extractUrlHost(url) ?: return false
    if (isHostOrSubdomain(host, "fb.watch")) return true
    if (isHostOrSubdomain(host, "ig.me")) return true
    if (isHostOrSubdomain(host, "tt.site")) return true
    if (!isHostOrSubdomain(host, "facebook.com")) return false
    return extractUrlPath(url).startsWith("/share/")
}

/**
 * انتهاء صلاحية رابط وسائط موقَّع من معامل `oe` (epoch
 * سداسي عشري، كما في روابط fbcdn): يعيد مللي ثانية منذ
 * الحقبة، أو null عند الغياب/العيب — لا يرمي أبداً.
 * يُخزَّن مع العنصر عند التنزيل ليُعاد الاستخراج قبل
 * الاستئناف عند انتهائه (خطة §8 خطوة 6).
 */
fun extractMediaUrlExpiryMs(url: String): Long? {
    val hex = rawQueryParam(url, "oe") ?: return null
    val seconds = hex.toLongOrNull(16) ?: return null
    if (seconds <= 0L) return null
    return seconds * 1000L
}

/**
 * تحويل اختصار إنستغرام (`/p/<shortcode>/`) إلى معرّفه الرقمي:
 * فكّ base64 بأبجدية إنستغرام (`A-Za-z0-9-_`)؛ null عند أي
 * حرف غير صالح أو فراغ — لا يرمي أبداً.
 */
fun instagramShortcodeToId(shortcode: String): Long? {
    val clean = shortcode.trim()
    if (clean.isEmpty() || clean.length > 12) return null
    val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
    var value = 0L
    for (c in clean) {
        val digit = alphabet.indexOf(c)
        if (digit < 0) return null
        value = value * 64L + digit
        if (value < 0L) return null
    }
    return value
}

/** معرّف إنستغرام الرقمي من رابط `/p/<shortcode>/` أو `/reel/<shortcode>/`؛ null لغيره. */
fun instagramMediaIdFromUrl(url: String): Long? {
    val segments = extractUrlPath(url).split('/').filter { it.isNotEmpty() }
    if (segments.size < 2) return null
    if (segments[0] != "p" && segments[0] != "reel" && segments[0] != "reels" && segments[0] != "tv") {
        return null
    }
    return instagramShortcodeToId(segments[1])
}

/**
 * أول رابط http(s) في نص (نص مشاركة `ACTION_SEND`)؛ null
 * عند غيابه. يجرّد علامات الترقيم اللاحقة الشائعة (`)`, `]`, `.`).
 */
fun extractFirstHttpUrl(text: String): String? {
    val match = Regex("""https?://[^\s"'<>]+""").find(text) ?: return null
    return match.value.trimEnd('.', ',', ')', ']', '!', '?')
}
