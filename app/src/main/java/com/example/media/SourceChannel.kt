package com.example.media

/**
 * اسم قناة/صفحة/حساب المصدر من صفحة المنصة — إشارة
 * «مجلد الشخص» الثانية. دوال نقية على HTML الصفحة العامة
 * نفسها التي يقرأها المستخرجون (بلا طلب شبكة إضافي وبلا
 * تسجيل دخول)؛ غياب النمط → null صادقاً، لا اسم مخترع.
 * الجولة 14 (تدقيق P1): المنصات العامة تمرّر `author`
 * المستخرَج نفسه عبر [cleanChannelName] إلى
 * `sourceChannel` — كان يصل مدفوناً في اسم الملف فقط
 * فلا مجلد شخص لعشرين منصة. من لا مؤلف له في نتيجته
 * (Drive/Dropbox/Streamable/Imgur) يبقى بلا قناة بصدق.
 */

/** تنظيف اسم قناة مستخرج: فك ترميز JSON/HTML وقصّ وحدّ طول. */
internal fun cleanChannelName(raw: String?): String? {
    val cleaned = raw
        ?.let { unescapeFacebookJsonString(it) }
        ?.let { unescapeHtmlEntities(it) }
        ?.trim()
        ?.trim('"', '\'', '«', '»')
        ?.replace(Regex("\\s+"), " ")
        ?.take(80)
        ?.trim()
    if (cleaned.isNullOrBlank() || cleaned.length < 2) return null
    if (cleaned.contains("http", ignoreCase = true)) return null
    val generic = setOf(
        "facebook", "instagram", "tiktok", "watch", "reels",
        "log in", "login", "sign up",
        // أسماء منصات تقع في og:site_name وأمثاله — ليست
        // قناة شخص أبداً (Bandcamp قد يعيد اسم المنصة).
        "youtube", "x", "twitter", "telegram", "reddit",
        "vimeo", "dailymotion", "soundcloud", "pinterest",
        "snapchat", "threads", "archive.org", "streamable",
        "rumble", "ok.ru", "imgur", "kwai", "linkedin",
        "bandcamp", "google drive", "dropbox"
    )
    if (cleaned.lowercase() in generic) return null
    return cleaned
}

private val FB_OWNER_NAME_REGEX = Regex(
    """"owner"\s*:\s*\{[^{}]*"name"\s*:\s*"((?:[^"\\]|\\.)*)""""
)
private val FB_ACTOR_NAME_REGEX = Regex(
    """"actors"\s*:\s*\[\s*\{[^{}]*"name"\s*:\s*"((?:[^"\\]|\\.)*)""""
)
private val FB_AUTHOR_NAME_REGEX = Regex(
    """"author"\s*:\s*\{[^{}]*"name"\s*:\s*"((?:[^"\\]|\\.)*)""""
)
private val FB_PAGE_NAME_REGEX = Regex(
    """"page"\s*:\s*\{[^{}]*"name"\s*:\s*"((?:[^"\\]|\\.)*)""""
)

/**
 * اسم صفحة/حساب فيسبوك الناشر من HTML الفيديو: مالك
 * المنشور (`owner`) ثم الفاعل (`actors`) ثم المؤلف
 * (`author`) ثم الصفحة (`page`). عنوان `og:title` نفسه
 * لا يُخمَّن قناة — قد يكون نص المنشور لا اسم الصفحة.
 */
fun extractFacebookChannelName(html: String): String? {
    for (regex in listOf(
        FB_OWNER_NAME_REGEX, FB_ACTOR_NAME_REGEX,
        FB_AUTHOR_NAME_REGEX, FB_PAGE_NAME_REGEX
    )) {
        cleanChannelName(regex.find(html)?.groupValues?.getOrNull(1))
            ?.let { return it }
    }
    return null
}

private val IG_FULL_NAME_REGEX = Regex(
    """"full_name"\s*:\s*"((?:[^"\\]|\\.)*)""""
)
private val IG_USERNAME_REGEX = Regex(
    """"username"\s*:\s*"([A-Za-z0-9._]+)""""
)
private val IG_OG_TITLE_REGEX = Regex(
    """<meta property="og:title" content="([^"]+)""""
)

/**
 * اسم حساب إنستغرام: صيغة `og:title` الموثقة أولاً
 * («الاسم (@user) • Instagram…» أو «user on Instagram: …»)
 * لأنها مثبَّتة على صاحب المنشور نفسه — الجولة 34
 * (حزمة B): أول `full_name` في الصفحة قد يكون لمعلّق أو
 * مقترح يسبق صاحب المنشور فيُحفظ التنزيل في مجلد شخص
 * خاطئ. بلا og:title صالح يبقى `full_name` ثم
 * `username` احتياطاً كما كان.
 */
fun extractInstagramChannelName(html: String): String? {
    val ogTitle = IG_OG_TITLE_REGEX.find(html)?.groupValues?.getOrNull(1)
        ?.let { unescapeHtmlEntities(it) }
    if (ogTitle != null) {
        val beforeAt = ogTitle.substringBefore(" (@").trim()
        if (beforeAt != ogTitle.trim()) {
            cleanChannelName(beforeAt)?.let { return it }
        }
        val beforeOn = ogTitle.substringBefore(" on Instagram").trim()
        if (beforeOn != ogTitle.trim()) {
            cleanChannelName(beforeOn)?.let { return it }
        }
    }
    cleanChannelName(IG_FULL_NAME_REGEX.find(html)?.groupValues?.getOrNull(1))
        ?.let { return it }
    return cleanChannelName(
        IG_USERNAME_REGEX.find(html)?.groupValues?.getOrNull(1)
    )
}

private val TIKTOK_NICKNAME_REGEX = Regex(
    """"nickname"\s*:\s*"((?:[^"\\]|\\.)*)""""
)
private val TIKTOK_UNIQUE_ID_REGEX = Regex(
    """"uniqueId"\s*:\s*"([A-Za-z0-9._]+)""""
)
private val TIKTOK_URL_USER_REGEX = Regex(
    """tiktok\.com/@([A-Za-z0-9._]+)"""
)

/** اسم مستخدم تيك توك من رابط الفيديو نفسه (`/@user/video/…`). */
fun tikTokChannelFromUrl(url: String): String? =
    cleanChannelName(TIKTOK_URL_USER_REGEX.find(url)?.groupValues?.getOrNull(1))

/**
 * اسم حساب تيك توك: اللقب المعروض (`nickname`) أولاً،
 * ثم المعرّف (`uniqueId`)، ثم اسم المستخدم من الرابط.
 */
fun extractTikTokChannelName(html: String, url: String = ""): String? {
    cleanChannelName(TIKTOK_NICKNAME_REGEX.find(html)?.groupValues?.getOrNull(1))
        ?.let { return it }
    cleanChannelName(TIKTOK_UNIQUE_ID_REGEX.find(html)?.groupValues?.getOrNull(1))
        ?.let { return it }
    return tikTokChannelFromUrl(url)
}
