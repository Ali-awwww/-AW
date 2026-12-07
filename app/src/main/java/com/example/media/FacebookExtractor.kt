package com.example.media

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * v1.0.22 (الشريحة B) — مستخرج فيديو فيسبوك العام.
 *
 * ملف واحد لكل منصة (RESEARCH-1.0.22 §3): يأخذ رابط فيديو
 * فيسبوك قانونياً بعد حلّه (من `inspectPlatformUrl`)، فيجلب
 * الصفحة العامة بمتصفّح مكتبي مثبَّت، ويستخرج ملفَي MP4
 * التدريجيين (SD/HD) بأنماط P1–P3، ثم يغذّي الرابط المحلول
 * إلى `inspectDirectUrl` → `startDownload` → العامل القائم —
 * بلا تغيير بعد `startDownload`.
 *
 * لا تسجيل دخول، لا كوكيز، لا رموز، لا جلسات. لا خادم وسيط:
 * الجلب من الهاتف إلى facebook.com مباشرةً. الرابط المستخرج
 * موقَّع ومؤقت — لا يُحفَظ أبداً؛ يُنزَّل فوراً ويُعاد
 * استخراجه عند إعادة المحاولة.
 *
 * القرار المسجَّل (علي 2026-12-05): الاستخراج يخالف شروط
 * فيسبوك (وصول آلي بلا إذن مسبق) — خرقٌ مسجَّل ومقرَّر
 * للاستخدام الشخصي فقط، لا ادعاء أنه «مسموح» أو «قانوني»
 * عموماً. يوتيوب خارج هذه النسخة نهائياً.
 */

/** v1.0.22 — إصدار المحلِّل (RESEARCH-1.0.22 §5): يُرفَع +1 مع كل تغيير في المحلِّل. */
const val PARSER_VERSION: Int = 1

/** مهلة الجلب الكاملة 10 ثوانٍ (سقف زمني حقيقي — `callTimeout`). */
const val FACEBOOK_PAGE_FETCH_TIMEOUT_MS: Long = 10_000L

/** سقف جسم الصفحة المقروء: أول 2 م.ب فقط — المفاتيح في أول ~1 م.ب. */
const val FACEBOOK_PAGE_BODY_CAP_BYTES: Int = 2 * 1024 * 1024

/**
 * وكيل المتصفح المكتبي المثبَّت (RESEARCH-1.0.22 §3.2 — مُتحقَّق
 * حياً: وكيل الجوال يعيد HTTP 400 من هذا الجهاز؛ وكيل المكتبة
 * يعيد 200 مع المفاتيح). تغييره تغييرٌ في المحلِّل — يرفع
 * `PARSER_VERSION`.
 */
const val FACEBOOK_DESKTOP_UA: String =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

/** ملاحظة الاستخدام الشخصي N-0 — تُعرَض في بطاقة الفحص فوق اختيار الجودة. */
const val FACEBOOK_PERSONAL_USE_NOTE: String =
    "هذا الفيديو للعرض دون اتصال لاستخدامك الشخصي فقط — لا تعيد رفعه أو مشاركته دون إذن صاحبه."

/** مفاتيح عدّاد F-4 (RESEARCH-1.0.22 §5) في SharedPreferences. */
const val FACEBOOK_PARSER_FAILURES_PREF_KEY: String = "facebook_parser_structure_failures"
const val FACEBOOK_PARSER_FIRST_FAILURE_MS_KEY: String = "facebook_parser_structure_failure_first_ms"
const val FACEBOOK_PARSER_LAST_FAILURE_MS_KEY: String = "facebook_parser_structure_failure_last_ms"

enum class FacebookVideoQuality {
    SD,
    HD,
    AUDIO_ONLY
}

data class ResolvedMediaOption(
    val quality: FacebookVideoQuality,
    val url: String,
    val sizeBytes: Long = -1L
)

enum class FacebookFailureKind {
    NOT_SINGLE_VIDEO,
    NO_VIDEO_FOUND,
    LOGIN_WALL_OR_PRIVATE,
    REDIRECT_NEEDS_BROWSER,
    LIVE_NOT_READY,
    PAGE_STRUCTURE_CHANGED,
    FACEBOOK_BLOCKED,
    NETWORK_FAILURE,
    AUDIO_SPLIT_FAILED,
    YOUTUBE_REFUSED
}

/** تصنيف الفشل — الرسائل العشر الحرفية (RESEARCH-1.0.22 §6). */
fun facebookFailureMessage(kind: FacebookFailureKind): String = when (kind) {
    FacebookFailureKind.NOT_SINGLE_VIDEO ->
        "هذا الرابط ليس فيديو واحداً — الصق رابط الفيديو نفسه."
    FacebookFailureKind.NO_VIDEO_FOUND ->
        "لم يتم العثور على فيديو في هذا الرابط."
    FacebookFailureKind.LOGIN_WALL_OR_PRIVATE ->
        "هذا الفيديو خاص أو يحتاج تسجيل دخول — التطبيق لا يطلب كلمة مرورك أبداً."
    FacebookFailureKind.REDIRECT_NEEDS_BROWSER ->
        "تعذّر فتح هذا الرابط المختصر داخل التطبيق — افتحه في المتصفح وانسخ الرابط النهائي ثم الصقه هنا."
    FacebookFailureKind.LIVE_NOT_READY ->
        "هذا بث مباشر أو لم يكتمل تجهيزه بعد — حاول مجدداً بعد انتهاء البث بنصف ساعة."
    FacebookFailureKind.PAGE_STRUCTURE_CHANGED ->
        "غيّر فيسبوك شكل صفحته — سيُصلح ذلك في تحديث قادم."
    FacebookFailureKind.FACEBOOK_BLOCKED ->
        "رفض فيسبوك فتح الصفحة الآن — تحقق من الاتصال وحاول لاحقاً."
    FacebookFailureKind.NETWORK_FAILURE ->
        // حكم إكمال 14: نص F-6 المثبَّت في RESEARCH-1.0.22 §6
        // وBUILD §1.4 ينتهي بنقطة («…مجدداً.»)، بينما
        // PROBE_FAILURE_NOTE (v1.0.21، مثبَّت باختبار 1021)
        // بلا نقطة — فالادعاء «نفس السلسلة» غير دقيق بحرف
        // واحد. يُستخدَم النص الحرفي هنا (العقد هو الاختبار
        // والجدول المثبَّت)، ويُترَك الثابت بلا مساس حفاظاً
        // على سلوك v1.0.21 حرفياً.
        "تعذّر الوصول إلى الرابط — تحقق من الاتصال وحاول مجدداً."
    FacebookFailureKind.AUDIO_SPLIT_FAILED ->
        "تم تنزيل الفيديو، لكن تعذّر استخراج الصوت منه — الملف الكامل موجود في مكتبتك."
    FacebookFailureKind.YOUTUBE_REFUSED ->
        "روابط يوتيوب لا تُنزَّل في هذه النسخة"
}

/** هل يعرض هذا الفشل زر «إعادة فحص الرابط»؟ V-1 وF-5 وF-6 فقط. */
fun facebookFailureShowsRecheck(kind: FacebookFailureKind): Boolean = when (kind) {
    FacebookFailureKind.LIVE_NOT_READY,
    FacebookFailureKind.FACEBOOK_BLOCKED,
    FacebookFailureKind.NETWORK_FAILURE -> true
    else -> false
}

fun facebookQualityLabel(quality: FacebookVideoQuality): String = when (quality) {
    FacebookVideoQuality.SD -> "جودة عادية (SD)"
    FacebookVideoQuality.HD -> "جودة عالية (HD)"
    FacebookVideoQuality.AUDIO_ONLY -> "صوت فقط (M4A)"
}

// ---------------------------------------------------------------------
// تطبيع الرابط — RESEARCH-1.0.22 §3.1 خطوة 2
// ---------------------------------------------------------------------

private val FACEBOOK_TRACKING_PARAMS: Set<String> =
    setOf("rdid", "s", "__cft__", "__tn__", "fbclid")

/**
 * تطبيع رابط فيسبوك: تقليم الفراغات + تجريد معاملات التتبع
 * (`mibextid` ومتغيراتها — أي اسم يبدأ بها — و`rdid` و`s`
 * و`__cft__` و`__tn__` و`fbclid` وأي `utm_*`)؛ ويُبقي معامل
 * `v` وسائر المعاملات غير التتبعية بترتيبها. بلا استعلام يبقى
 * الرابط بلا `؟`.
 */
fun normalizeFacebookUrl(rawUrl: String): String {
    val trimmed = rawUrl.trim()
    val withoutFragment = trimmed.substringBefore('#')
    val qIndex = withoutFragment.indexOf('?')
    if (qIndex < 0) return withoutFragment
    val base = withoutFragment.substring(0, qIndex)
    val query = withoutFragment.substring(qIndex + 1)
    val kept = query.split('&').filter { pair ->
        val name = pair.substringBefore('=')
        name.isNotEmpty() && name !in FACEBOOK_TRACKING_PARAMS &&
            !name.startsWith("mibextid") && !name.startsWith("utm_")
    }
    return if (kept.isEmpty()) base else "$base?${kept.joinToString("&")}"
}

// ---------------------------------------------------------------------
// معرّف الفيديو والصيغة البديلة — أساس إعادة المحاولة
// ---------------------------------------------------------------------

/** قيمة معامل استعلام ما (أول ظهور) أو null. */
private fun facebookQueryParam(url: String, name: String): String? {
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

/** معرّف الفيديو من صيغة قانونية (`/watch/?v=` أو `/reel/` أو `/videos/`)؛ null لغيرها. */
fun facebookVideoId(canonicalUrl: String): String? {
    val segments = extractUrlPath(canonicalUrl).split('/').filter { it.isNotEmpty() }
    return when {
        segments.firstOrNull() == "watch" -> facebookQueryParam(canonicalUrl, "v")
        segments.firstOrNull() == "reel" && segments.size >= 2 -> segments[1]
        segments.size >= 3 && segments[1] == "videos" -> segments[2]
        else -> null
    }
}

/**
 * الصيغة القانونية البديلة لنفس الفيديو (`/watch/?v=` ↔ `/reel/`)؛
 * صيغة `/videos/` البديلة هي `/watch/` — لا يُجلَب نموذج `/videos/`
 * المجرد مباشرةً أبداً (قد يعيد صفحة بلا مفاتيح حتى حين يحمل
 * `/watch/` المفاتيح نفسها). null إن لم يكن للرابط معرّف.
 */
fun alternateFacebookCanonicalForm(canonicalUrl: String): String? {
    val id = facebookVideoId(canonicalUrl) ?: return null
    val segments = extractUrlPath(canonicalUrl).split('/').filter { it.isNotEmpty() }
    return when {
        segments.firstOrNull() == "watch" -> "https://www.facebook.com/reel/$id/"
        segments.firstOrNull() == "reel" -> "https://www.facebook.com/watch/?v=$id"
        segments.size >= 3 && segments[1] == "videos" -> "https://www.facebook.com/watch/?v=$id"
        else -> null
    }
}

// ---------------------------------------------------------------------
// التحقق من رابط الوسائط المستخرج — RESEARCH-1.0.22 §3.4 خطوة 1
// ---------------------------------------------------------------------

/**
 * رابط وسائط مستخرج صالح فقط إن اجتاز الأربعة كلها: مخطط
 * `https`، ومضيف `*.xx.fbcdn.net`، ومسار ينتهي بـ `.mp4`،
 * واستعلام موجود (معاملات موقَّعة). أي رابط صفحة نصية يشير
 * إلى موضع آخر لا يُنزَّل أبداً.
 */
fun isValidExtractedMediaUrl(url: String): Boolean {
    val trimmed = url.trim()
    if (!trimmed.startsWith("https://")) return false
    val host = extractUrlHost(trimmed) ?: return false
    if (!isHostOrSubdomain(host, "xx.fbcdn.net")) return false
    val path = extractUrlPath(trimmed)
    if (!path.endsWith(".mp4")) return false
    val query = trimmed.substringAfter('?', "").substringBefore('#')
    return query.isNotEmpty()
}

/** درز البوابة الثانية: الرابط المحلول لا يُرفَض ثانيةً — فحص الشكل نفسه. */
fun isResolvedMediaUrl(url: String): Boolean = isValidExtractedMediaUrl(url)

// ---------------------------------------------------------------------
// فكّ الترميز — P1/P2 (JSON) وP3 (HTML)
// ---------------------------------------------------------------------

/**
 * فكّ ترميز قيمة JSON مقتبسة من صفحة فيسبوك، بهذا الترتيب:
 * `\u00253D` → `=` (يساوي مزدوجة التهرب، تُرى حيةً في `efg`)،
 * ثم `\u0026` → `&`، ثم أي `\uXXXX` متبقٍّ، ثم `\/` → `/`،
 * ثم `\"` → `"`، ثم `\\` → `\`. الترتيب مهم: التمريرة
 * العامة `\uXXXX` لو سبقت الخاصتين لأكلت `\u0025` تاركةً
 * `%3D` بدل `=`.
 */
fun unescapeFacebookJsonString(raw: String): String {
    var s = raw
    s = s.replace("\\u00253D", "=", ignoreCase = true)
    s = s.replace("\\u0026", "&", ignoreCase = true)
    s = Regex("""\\u([0-9a-fA-F]{4})""").replace(s) { match ->
        match.groupValues[1].toInt(16).toChar().toString()
    }
    s = s.replace("\\/", "/")
    s = s.replace("\\\"", "\"")
    s = s.replace("\\\\", "\\")
    return s
}

/** فكّ كيانات HTML (`&amp;` والكيانات الرقمية العشرية/الست عشرية). */
fun unescapeHtmlEntities(raw: String): String {
    var s = raw
    s = Regex("&#x([0-9a-fA-F]+);").replace(s) { match ->
        match.groupValues[1].toInt(16).toChar().toString()
    }
    s = Regex("&#([0-9]+);").replace(s) { match ->
        match.groupValues[1].toInt().toChar().toString()
    }
    s = s.replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&apos;", "'")
        .replace("&#39;", "'")
    return s
}

// ---------------------------------------------------------------------
// الاستخراج P1–P3 + العنوان P4
// ---------------------------------------------------------------------

private val BROWSER_NATIVE_URL_REGEX =
    Regex("\"browser_native_(hd|sd)_url\":\"((?:[^\"\\\\]|\\\\.)*)\"")
private val PLAYABLE_URL_REGEX =
    Regex("\"playable_url\":\"((?:[^\"\\\\]|\\\\.)*)\"")
private val OG_VIDEO_REGEX =
    Regex("""<meta property="og:video(?::(?:url|secure_url))?" content="([^"]+)"""")
private val OG_TITLE_REGEX =
    Regex("""<meta property="og:title" content="([^"]+)"""")
private val HTML_TITLE_REGEX =
    Regex("""<title>([^<]+)</title>""", RegexOption.IGNORE_CASE)
private val IS_LIVE_REGEX =
    Regex(""""is_live"\s*:\s*true""")
private val TITLE_PREFIX_REGEX =
    Regex("""^[^|]*\bviews\b[^|]*\breactions\b[^|]*\| """)
private val LOGIN_TITLE_REGEX =
    Regex("""log\s*in|login""", RegexOption.IGNORE_CASE)

/** علامة بيان DASH في الصفحة — بث مباشر أو تجهيز لم يكتمل بعد (مستدَلّ، RESEARCH-1.0.22 §6). */
private const val DASH_MANIFEST_MARKER: String = "dash_mpd"

// ---------------------------------------------------------------------
// العنوان P4 — تعقيمه وبديله
// ---------------------------------------------------------------------

/**
 * تعقيم عنوان فيديو ليصلح اسم ملف: تُحذَف الأحرف المحظورة
 * (`/ \ : * ? " < > |`) حذفاً لا استبدالاً، ويُدمَج الفراغ
 * المتكرر، ويُقصّ إلى 80 حرفاً. (مثبَّت بالاختبار: «My/Video»
 * تصير «MyVideo» لا «My Video».)
 */
fun sanitizeFacebookTitle(raw: String): String {
    val stripped = raw.replace(Regex("[/\\\\:*?\"<>|]"), "")
    return stripped.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ").take(80)
}

/**
 * عنوان الفيديو P4: `og:title` أولاً (بعد فكّ الكيانات وقصّ
 * بادئة «… مشاهدة · … تفاعل | »)، ثم `<title>`، ثم البديل
 * «فيديو فيسبوك <id>» أو «فيديو فيسبوك» بلا معرّف.
 */
fun extractFacebookVideoTitle(html: String, videoId: String?): String {
    val fallback = if (videoId.isNullOrBlank()) "فيديو فيسبوك" else "فيديو فيسبوك $videoId"
    val ogTitle = OG_TITLE_REGEX.find(html)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
    val rawTitle = ogTitle
        ?: HTML_TITLE_REGEX.find(html)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
        ?: return fallback
    val decoded = unescapeHtmlEntities(rawTitle)
    val withoutPrefix = TITLE_PREFIX_REGEX.replace(decoded, "")
    val clean = sanitizeFacebookTitle(withoutPrefix)
    return clean.ifBlank { fallback }
}

/** هل عنوان الصفحة (`og:title` أو `<title>`) عنوان تسجيل دخول؟ روابط «Log in» في الجسم لا تُحسَب. */
private fun isLoginTitlePage(html: String): Boolean {
    val ogTitle = OG_TITLE_REGEX.find(html)?.groupValues?.getOrNull(1).orEmpty()
    val htmlTitle = HTML_TITLE_REGEX.find(html)?.groupValues?.getOrNull(1).orEmpty()
    return LOGIN_TITLE_REGEX.containsMatchIn(ogTitle) || LOGIN_TITLE_REGEX.containsMatchIn(htmlTitle)
}

// ---------------------------------------------------------------------
// الاستخراج P1–P3 — القائمة النهائية للخيارات
// ---------------------------------------------------------------------

/**
 * استخراج خيارات الفيديو من HTML الصفحة، بالترتيب P1→P2→P3،
 * ويُتوقَّف عند أول نمط يعطي رابطاً صالحاً. P1 يعطي SD ثم
 * HD (بهذا الترتيب دائماً، لا بترتيب ظهورهما في الصفحة)؛
 * وP2 وP3 يعطيان SD وحده. رابط غير صالح يُرفَض فيسقط
 * المحلِّل إلى النمط التالي؛ ومسحٌ عارٍ عن `.mp4` لا يُقبَل أبداً.
 */
fun extractFacebookVideoOptions(html: String): List<ResolvedMediaOption> {
    var sdUrl: String? = null
    var hdUrl: String? = null
    for (match in BROWSER_NATIVE_URL_REGEX.findAll(html)) {
        val url = unescapeFacebookJsonString(match.groupValues[2])
        if (!isValidExtractedMediaUrl(url)) continue
        if (match.groupValues[1] == "sd") {
            if (sdUrl == null) sdUrl = url
        } else {
            if (hdUrl == null) hdUrl = url
        }
    }
    if (sdUrl != null || hdUrl != null) {
        return listOfNotNull(
            sdUrl?.let { ResolvedMediaOption(FacebookVideoQuality.SD, it) },
            hdUrl?.let { ResolvedMediaOption(FacebookVideoQuality.HD, it) }
        )
    }
    val playable = PLAYABLE_URL_REGEX.find(html)?.groupValues?.getOrNull(1)
    if (playable != null) {
        val url = unescapeFacebookJsonString(playable)
        if (isValidExtractedMediaUrl(url)) {
            return listOf(ResolvedMediaOption(FacebookVideoQuality.SD, url))
        }
    }
    val ogVideo = OG_VIDEO_REGEX.find(html)?.groupValues?.getOrNull(1)
    if (ogVideo != null) {
        val url = unescapeHtmlEntities(ogVideo)
        if (isValidExtractedMediaUrl(url)) {
            return listOf(ResolvedMediaOption(FacebookVideoQuality.SD, url))
        }
    }
    return emptyList()
}

/** هل الصفحة صفحة خطأ فيسبوك (عنوانها «Error Facebook»)؟ تُعامَل كرفض F-5 لا كفشل شبكة. */
fun isFacebookErrorPage(html: String): Boolean {
    val title = HTML_TITLE_REGEX.find(html)?.groupValues?.getOrNull(1)?.trim() ?: return false
    return title.equals("Error Facebook", ignoreCase = true)
}

/**
 * هل تبدو الصفحة بثاً مباشراً أو فيديو لم يكتمل تجهيزه؟
 * إرشادي غير متحقق حياً (RESEARCH-1.0.22 §6 ملاحظة، Q4):
 * علامة `"is_live":true`، أو بيان DASH بلا ملف تدريجي.
 * يُختبَر بعلامة `is_live` فقط؛ وتأكيد جهاز حقيقي مطلوب.
 */
fun looksLikeLiveVideoPage(html: String): Boolean {
    if (IS_LIVE_REGEX.containsMatchIn(html)) return true
    return html.contains(DASH_MANIFEST_MARKER) && extractFacebookVideoOptions(html).isEmpty()
}

// ---------------------------------------------------------------------
// نتيجة الصفحة — التقسيم الثلاثي F-4 / N-2 / L-1 مع V-1
// ---------------------------------------------------------------------

sealed interface FacebookPageOutcome {
    data class Resolved(val options: List<ResolvedMediaOption>, val title: String) : FacebookPageOutcome
    data class Failed(val kind: FacebookFailureKind) : FacebookPageOutcome
}

/**
 * تصنيف صفحة مجلوبة: خيارات موجودة → محلولة؛ وإلا بث مباشر
 * (V-1) → عنوان تسجيل دخول (L-1) → عنوان فيديو بلا مفاتيح
 * (F-4: المحلِّل قديم) → لا عنوان ولا مفاتيح (N-2: ليس فيديو).
 * الترتيب مقصود: صفحة فيديو حية تحمل عنواناً، فلا تُحسَب F-4.
 */
fun facebookPageOutcome(html: String, videoId: String?): FacebookPageOutcome {
    val options = extractFacebookVideoOptions(html)
    if (options.isNotEmpty()) {
        return FacebookPageOutcome.Resolved(options, extractFacebookVideoTitle(html, videoId))
    }
    if (looksLikeLiveVideoPage(html)) {
        return FacebookPageOutcome.Failed(FacebookFailureKind.LIVE_NOT_READY)
    }
    if (isLoginTitlePage(html)) {
        return FacebookPageOutcome.Failed(FacebookFailureKind.LOGIN_WALL_OR_PRIVATE)
    }
    val ogTitle = OG_TITLE_REGEX.find(html)?.groupValues?.getOrNull(1)
    if (!ogTitle.isNullOrBlank()) {
        return FacebookPageOutcome.Failed(FacebookFailureKind.PAGE_STRUCTURE_CHANGED)
    }
    return FacebookPageOutcome.Failed(FacebookFailureKind.NO_VIDEO_FOUND)
}

// ---------------------------------------------------------------------
// سقف الجسم وعدّاد F-4
// ---------------------------------------------------------------------

/** قصّ جسم الصفحة إلى أول 2 م.ب — ما زاد يُهمَل لا يُقرَأ. */
fun capPageBodyBytes(bytes: ByteArray): ByteArray =
    if (bytes.size <= FACEBOOK_PAGE_BODY_CAP_BYTES) bytes else bytes.copyOf(FACEBOOK_PAGE_BODY_CAP_BYTES)

/** قراءة مقيَّدة من تدفق: أول `capBytes` بايت فقط، ثم التوقف. */
private fun readCappedBytes(stream: java.io.InputStream, capBytes: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    var remaining = capBytes
    while (remaining > 0) {
        val read = stream.read(buffer, 0, minOf(buffer.size, remaining))
        if (read < 0) break
        out.write(buffer, 0, read)
        remaining -= read
    }
    return out.toByteArray()
}

/**
 * هل يستدعي وضع العدّاد تصعيداً؟ 3 إخفاقات F-4 أو أكثر، أو
 * أي إخفاق أقدم من 7 أيام (RESEARCH-1.0.22 §5).
 */
fun facebookParserEscalationNeeded(failureCount: Int, daysSinceFirstFailure: Int): Boolean =
    failureCount >= 3 || daysSinceFirstFailure >= 7

/** تسجيل إخفاق F-4: العدّاد + أول/آخر تاريخ (SharedPreferences). */
fun recordFacebookParserFailure(context: Context) {
    val prefs = context.getSharedPreferences("facebook_parser", Context.MODE_PRIVATE)
    val now = System.currentTimeMillis()
    val count = prefs.getInt(FACEBOOK_PARSER_FAILURES_PREF_KEY, 0)
    val first = prefs.getLong(FACEBOOK_PARSER_FIRST_FAILURE_MS_KEY, 0L)
    prefs.edit()
        .putInt(FACEBOOK_PARSER_FAILURES_PREF_KEY, count + 1)
        .putLong(FACEBOOK_PARSER_FIRST_FAILURE_MS_KEY, if (first == 0L) now else first)
        .putLong(FACEBOOK_PARSER_LAST_FAILURE_MS_KEY, now)
        .apply()
}

// ---------------------------------------------------------------------
// نموذج الجودة — الافتراضي الأصغر أولاً أبداً الأكبر
// ---------------------------------------------------------------------

/**
 * الخيار الافتراضي: أصغر خيار فيديو حين تُعرَف الأحجام؛
 * وإلا SD إن وُجد؛ وإلا أول خيار فيديو. الصوت وحده لا
 * يُختار افتراضياً أبداً، ولا شيء من لا شيء.
 */
fun selectDefaultQualityOption(options: List<ResolvedMediaOption>): ResolvedMediaOption? {
    val video = options.filter { it.quality != FacebookVideoQuality.AUDIO_ONLY }
    if (video.isEmpty()) return null
    if (video.all { it.sizeBytes > 0 }) {
        return video.minWithOrNull(
            compareBy({ it.sizeBytes }, { if (it.quality == FacebookVideoQuality.SD) 0 else 1 })
        )
    }
    return video.firstOrNull { it.quality == FacebookVideoQuality.SD } ?: video.first()
}

/** مصدر الصوت: خيار SD إن وُجد، وإلا خيار الفيديو الافتراضي؛ null بلا فيديو. */
fun audioSourceOption(options: List<ResolvedMediaOption>): ResolvedMediaOption? {
    val video = options.filter { it.quality != FacebookVideoQuality.AUDIO_ONLY }
    if (video.isEmpty()) return null
    return video.firstOrNull { it.quality == FacebookVideoQuality.SD } ?: video.first()
}

// ---------------------------------------------------------------------
// الاستئناف بعد انتهاء صلاحية الرابط — v1.0.23 (الشريحة 580)
// ---------------------------------------------------------------------

/** v1.0.23 — تنبيه إعادة البدء من الصفر عند تغيّر الفيديو (يُعرَض عبر قناة التنبيهات). */
const val FACEBOOK_RESUME_RESTART_NOTICE: String =
    "تغيّر الفيديو على فيسبوك منذ بدء التنزيل — سيبدأ التنزيل من جديد من الصفر."

/** v1.0.23 — نتيجة اختيار خيار الاستئناف: الملف نفسه، أو ملف آخر، أو بلا خيار. */
sealed interface ResumeChoice {
    data class SameFile(val url: String) : ResumeChoice
    data class DifferentFile(val url: String) : ResumeChoice
    data object NoOption : ResumeChoice
}

/** قيمة حرف base64url واحد، أو null لغير الصالح. */
private fun base64UrlValue(c: Char): Int? = when (c) {
    in 'A'..'Z' -> c - 'A'
    in 'a'..'z' -> c - 'a' + 26
    in '0'..'9' -> c - '0' + 52
    '-' -> 62
    '_' -> 63
    else -> null
}

/**
 * فكّ ترميز base64url يدوياً (Kotlin خالص، بلا Android —
 * `java.util.Base64` يتطلب API 26 و`minSdk = 24`):
 * يقبل الحشو `=` أو غيابه، ويعيد null عند أي حرف غير
 * صالح أو طول غير صالح (باقي 1) — لا يرمي أبداً.
 */
internal fun decodeBase64Url(encoded: String): ByteArray? {
    val clean = encoded.trim().trimEnd('=')
    if (clean.isEmpty() || clean.length % 4 == 1) return null
    val out = ByteArrayOutputStream((clean.length * 3) / 4)
    var i = 0
    while (i + 4 <= clean.length) {
        val a = base64UrlValue(clean[i]) ?: return null
        val b = base64UrlValue(clean[i + 1]) ?: return null
        val c = base64UrlValue(clean[i + 2]) ?: return null
        val d = base64UrlValue(clean[i + 3]) ?: return null
        out.write((a shl 2) or (b shr 4))
        out.write(((b and 0x0F) shl 4) or (c shr 2))
        out.write(((c and 0x03) shl 6) or d)
        i += 4
    }
    when (clean.length - i) {
        2 -> {
            val a = base64UrlValue(clean[i]) ?: return null
            val b = base64UrlValue(clean[i + 1]) ?: return null
            out.write((a shl 2) or (b shr 4))
        }
        3 -> {
            val a = base64UrlValue(clean[i]) ?: return null
            val b = base64UrlValue(clean[i + 1]) ?: return null
            val c = base64UrlValue(clean[i + 2]) ?: return null
            out.write((a shl 2) or (b shr 4))
            out.write(((b and 0x0F) shl 4) or (c shr 2))
        }
    }
    return out.toByteArray()
}

/** فكّ ترميز base64url إلى نص UTF-8، أو null عند أي عيب — لا يرمي أبداً. */
internal fun decodeBase64UrlToString(encoded: String): String? {
    val bytes = decodeBase64Url(encoded) ?: return null
    return String(bytes, Charsets.UTF_8)
}

/**
 * قراءة حقل نصي من JSON صغير بتعبير نمطي (بلا محلِّل JSON —
 * الحمولة مولَّدة آلياً بحقلين فقط): يجرَّب كل اسم بالترتيب،
 * ويُفكّ تهريب `\/` و`\"` و`\\`؛ null عند الغياب — لا يرمي.
 */
private fun efgJsonStringField(json: String, vararg names: String): String? {
    for (name in names) {
        val match = Regex("\"$name\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").find(json) ?: continue
        return match.groupValues[1]
            .replace("\\/", "/")
            .replace("\\\"", "\"")
            .replace("\\\\", "\\")
    }
    return null
}

/** قراءة حقل عددي صحيح من JSON صغير؛ null عند الغياب أو عدم الرقمية — لا يرمي. */
private fun efgJsonLongField(json: String, vararg names: String): Long? {
    for (name in names) {
        val match = Regex("\"$name\"\\s*:\\s*(-?\\d+)").find(json) ?: continue
        return match.groupValues[1].toLongOrNull() ?: continue
    }
    return null
}

/** JSON حمولة `efg` من الرابط، أو null عند أي عيب — لا يرمي أبداً. */
private fun extractFacebookEfgJson(url: String): String? {
    val encoded = facebookQueryParam(url, "efg") ?: return null
    return decodeBase64UrlToString(encoded)
}

/**
 * معرّف الملف من `efg`: `xpv_asset_id` (الصيغة المقتبسة
 * في البحث) أو `xvp_asset_id` (المنقولة، كسابقة
 * `xvp_progressive` — لم تُتحقَّق حياً لاقتطاع الـ base64
 * قبلها، فيُقبلان معاً دفاعاً). null عند أي عيب — لا يرمي.
 */
fun extractFacebookAssetId(url: String): Long? {
    val json = extractFacebookEfgJson(url) ?: return null
    return efgJsonLongField(json, "xpv_asset_id", "xvp_asset_id")
}

/**
 * مؤشر الترميز من `efg`: `vencode_tag` (الصيغة الحية —
 * هكذا يفكّ الـ base64 المقتبس حياً في RESEARCH-1.0.22
 * §2.3) أو `vencodetag` (صيغة نص البحث، بلا شرطة — تُقبَل
 * دفاعاً). null عند أي عيب — لا يرمي.
 */
fun extractFacebookVencodetag(url: String): String? {
    val json = extractFacebookEfgJson(url) ?: return null
    return efgJsonStringField(json, "vencode_tag", "vencodetag")
}

/**
 * اختيار خيار الاستئناف — الجودة أولاً ثم الملف نفسه
 * (RESEARCH-1.0.23 §4.4):
 * - الجودة الأصلية من `efg` الرابط المخزَّن (`…360p` →
 *   SD، `…720p` → HD)؛ والصوت من SD أصلاً (نُزِّل من MP4
 *   الـ SD). جودة مجهولة (فكّ مستحيل) → إعادة من الصفر.
 * - الخيار من الجودة نفسها إن وُجد، وإلا المتاح (SD أولاً)
 *   كملف آخر لا كـ «بلا خيار».
 * - الملف نفسه يتطلب الجودة نفسها والمعرّف نفسه معاً:
 *   معرّف متساوٍ بجودة مختلفة ملف آخر (SD وHD قد
 *   يتشاركان المعرّف وهما ملفان مختلفان)، وأي طرف غير
 *   قابل للفكّ ملف آخر — لا إلحاق على شكّ أبداً.
 * - بلا خيارات فيديو أصلاً → `NoOption`.
 */
fun selectResumeOption(
    options: List<ResolvedMediaOption>,
    originalUrl: String,
    mediaType: MediaType
): ResumeChoice {
    val video = options.filter { it.quality != FacebookVideoQuality.AUDIO_ONLY }
    if (video.isEmpty()) return ResumeChoice.NoOption
    val originalTag = if (mediaType == MediaType.AUDIO) null
    else extractFacebookVencodetag(originalUrl)
    val originalQuality: FacebookVideoQuality? = when (mediaType) {
        MediaType.AUDIO -> FacebookVideoQuality.SD
        MediaType.VIDEO -> when {
            originalTag?.endsWith("720p") == true -> FacebookVideoQuality.HD
            originalTag?.endsWith("360p") == true -> FacebookVideoQuality.SD
            else -> null
        }
    }
    val chosen = originalQuality?.let { quality ->
        video.firstOrNull { it.quality == quality }
    } ?: audioSourceOption(options) ?: video.first()
    if (originalQuality == null || chosen.quality != originalQuality) {
        return ResumeChoice.DifferentFile(chosen.url)
    }
    val originalAssetId = extractFacebookAssetId(originalUrl)
    val chosenAssetId = extractFacebookAssetId(chosen.url)
    return if (originalAssetId != null && originalAssetId == chosenAssetId) {
        ResumeChoice.SameFile(chosen.url)
    } else {
        ResumeChoice.DifferentFile(chosen.url)
    }
}

/**
 * رسالة فشل إعادة الاستخراج على الاستئناف (§4.7): «فيديو
 * ذهب» رسالته الخاصة الجديدة؛ والباقي نصوص التصنيف حرفياً.
 */
fun mapResumeFailure(kind: FacebookFailureKind): String = when (kind) {
    FacebookFailureKind.NO_VIDEO_FOUND ->
        "تعذّر العثور على الفيديو مجدداً — قد يكون حُذف من فيسبوك. الصق الرابط من جديد لتنزيله."
    else -> facebookFailureMessage(kind)
}

/** نمط خطأ العامل الخام لغير 2xx: «خطأ من الخادم: HTTP 4xx». */
private val EXPIRED_RESUME_HTTP_4XX_REGEX = Regex("خطأ من الخادم: HTTP 4\\d\\d")

/**
 * تعيين خطأ 403 القديم (§4.7): رابط محلول بلا أصل مخزَّن
 * فشل بـ HTTP 4xx من موقع رمي العامل → رسالة انتهاء
 * الصلاحية القابلة للفعل؛ وغير ذلك null (يُبقي الرسالة
 * الخام). رابط مباشر، أو أصل مخزَّن (يمتلكه مسار إعادة
 * الاستخراج)، أو خطأ غير 4xx → null.
 */
fun mapExpiredResumeError(rawError: String?, itemUrl: String, originUrl: String): String? {
    if (originUrl.isNotBlank()) return null
    if (!isResolvedMediaUrl(itemUrl)) return null
    if (rawError == null || !EXPIRED_RESUME_HTTP_4XX_REGEX.containsMatchIn(rawError)) return null
    return "انتهت صلاحية رابط هذا التنزيل — الصق رابط الفيديو من جديد لاستئنافه."
}

// ---------------------------------------------------------------------
// درز نتيجة بوابة الفحص — يُحلَّل أولاً ثم يُستخرَج
// ---------------------------------------------------------------------

sealed interface FacebookGateOutcome {
    data class ResolveToDirect(val url: String) : FacebookGateOutcome
    data class Refuse(val reason: String) : FacebookGateOutcome
}

/**
 * نتيجة بوابة الفحص لرابط بعد حلّه: فيديو فيسبوك قانوني →
 * يُستخرَج؛ جدار تسجيل دخول → L-1؛ رابط مشاركة ما زال مبهماً
 * بعد الحلّ → R-1؛ غير فيديو واحد → N-1؛ يوتيوب → Y-1؛
 * منصة أخرى → سبب v1.0.21 نفسه؛ بلا منصة → رابط مباشر.
 * (رابط المشاركة يُفحَص قبل القانونية: `isCanonicalVideoUrl`
 * تعتبره فيديو مبهم الهوية، فلو تأخر الفحص لمرّ كفيديو.)
 */
fun facebookGateOutcome(platform: String?, url: String): FacebookGateOutcome {
    if (platform == "YouTube") {
        return FacebookGateOutcome.Refuse(facebookFailureMessage(FacebookFailureKind.YOUTUBE_REFUSED))
    }
    if (platform == "Facebook") {
        val normalized = normalizeFacebookUrl(url)
        if (isFacebookLoginWallUrl(normalized)) {
            return FacebookGateOutcome.Refuse(facebookFailureMessage(FacebookFailureKind.LOGIN_WALL_OR_PRIVATE))
        }
        if (isShareLinkUrl(normalized)) {
            return FacebookGateOutcome.Refuse(facebookFailureMessage(FacebookFailureKind.REDIRECT_NEEDS_BROWSER))
        }
        if (!isCanonicalVideoUrl("Facebook", normalized)) {
            return FacebookGateOutcome.Refuse(facebookFailureMessage(FacebookFailureKind.NOT_SINGLE_VIDEO))
        }
        return FacebookGateOutcome.ResolveToDirect(normalized)
    }
    if (platform != null) {
        return FacebookGateOutcome.Refuse(selectPlatformRefusalReason(platform, url))
    }
    return FacebookGateOutcome.ResolveToDirect(url)
}

// ---------------------------------------------------------------------
// جلب الصفحة + الاستخراج الكامل (حاجب — يُستدعى من Dispatchers.IO)
// ---------------------------------------------------------------------

private sealed interface FacebookPageFetch {
    data class Html(val html: String) : FacebookPageFetch
    data object Blocked : FacebookPageFetch
    data object NetworkError : FacebookPageFetch
}

/**
 * جلب صفحة فيسبوك العامة: عميل جديد، وكيل المكتب الثابت،
 * `callTimeout` 10 ثوانٍ سقفاً حقيقياً، والجسم مقصور على
 * أول 2 م.ب. أي ردّ غير ناجح (400/403/429 وغيرها) رفضٌ
 * من فيسبوك (F-5) لا فشل شبكة — الاتصال عمل والردّ خطأ.
 * الاستثناء (DNS، مهلة، انقطاع) فشل شبكة (F-6).
 */
private fun fetchFacebookPageText(url: String): FacebookPageFetch {
    return try {
        val client = OkHttpClient.Builder()
            .connectTimeout(FACEBOOK_PAGE_FETCH_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(FACEBOOK_PAGE_FETCH_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .callTimeout(FACEBOOK_PAGE_FETCH_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .followRedirects(true)
            .build()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", FACEBOOK_DESKTOP_UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "en-US,en;q=0.9")
            .get()
            .build()
        val response = client.newCall(request).execute()
        try {
            if (!response.isSuccessful) return FacebookPageFetch.Blocked
            val stream = response.body?.byteStream() ?: return FacebookPageFetch.Blocked
            val capped = stream.use { readCappedBytes(it, FACEBOOK_PAGE_BODY_CAP_BYTES) }
            FacebookPageFetch.Html(String(capped, Charsets.UTF_8))
        } finally {
            response.close()
        }
    } catch (_: Exception) {
        FacebookPageFetch.NetworkError
    }
}

/**
 * الاستخراج الكامل لرابط قانوني: جلبٌ ثم تصنيف، مع إعادة
 * محاولة واحدة بالصيغة البديلة عند الرفض (400/صفحة خطأ)
 * أو صفحة 200 بلا مفاتيح (F-4/N-2). لا إعادة على فشل
 * الشبكة (F-6 نهائي)، ولا على L-1 وV-1 (صفحة بديلة لن
 * تجعل خاصاً عاماً ولا بثاً مكتملاً)، ولا محاولة ثالثة أبداً.
 */
fun extractFacebookVideo(canonicalUrl: String): FacebookPageOutcome {
    val normalized = normalizeFacebookUrl(canonicalUrl)
    return when (val first = fetchFacebookPageText(normalized)) {
        is FacebookPageFetch.NetworkError ->
            FacebookPageOutcome.Failed(FacebookFailureKind.NETWORK_FAILURE)
        is FacebookPageFetch.Blocked ->
            retryFacebookExtraction(normalized)
        is FacebookPageFetch.Html -> {
            if (isFacebookErrorPage(first.html)) return retryFacebookExtraction(normalized)
            val outcome = facebookPageOutcome(first.html, facebookVideoId(normalized))
            if (outcome is FacebookPageOutcome.Failed &&
                (outcome.kind == FacebookFailureKind.NO_VIDEO_FOUND ||
                    outcome.kind == FacebookFailureKind.PAGE_STRUCTURE_CHANGED)
            ) {
                retryFacebookExtraction(normalized)
            } else {
                outcome
            }
        }
    }
}

private fun retryFacebookExtraction(normalizedUrl: String): FacebookPageOutcome {
    val alternate = alternateFacebookCanonicalForm(normalizedUrl)
        ?: return FacebookPageOutcome.Failed(FacebookFailureKind.FACEBOOK_BLOCKED)
    return when (val retry = fetchFacebookPageText(alternate)) {
        is FacebookPageFetch.NetworkError ->
            FacebookPageOutcome.Failed(FacebookFailureKind.NETWORK_FAILURE)
        is FacebookPageFetch.Blocked ->
            FacebookPageOutcome.Failed(FacebookFailureKind.FACEBOOK_BLOCKED)
        is FacebookPageFetch.Html -> {
            if (isFacebookErrorPage(retry.html)) {
                FacebookPageOutcome.Failed(FacebookFailureKind.FACEBOOK_BLOCKED)
            } else {
                facebookPageOutcome(retry.html, facebookVideoId(alternate))
            }
        }
    }
}

// ---------------------------------------------------------------------
// فحص أحجام الخيارات (HEAD لكل خيار — حاجب، من Dispatchers.IO)
// ---------------------------------------------------------------------

/** حجم خيار واحد بـ HEAD: `Content-Length` أو -1 عند أي فشل. لا يُخترَع حجم. */
fun probeFacebookOptionSize(url: String): Long {
    return try {
        val client = OkHttpClient.Builder()
            .connectTimeout(FACEBOOK_PAGE_FETCH_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(FACEBOOK_PAGE_FETCH_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .callTimeout(FACEBOOK_PAGE_FETCH_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .followRedirects(true)
            .build()
        val response = client.newCall(
            Request.Builder().url(url).head().header("User-Agent", FACEBOOK_DESKTOP_UA).build()
        ).execute()
        try {
            if (!response.isSuccessful) -1L
            else response.header("Content-Length")?.toLongOrNull() ?: -1L
        } finally {
            response.close()
        }
    } catch (_: Exception) {
        -1L
    }
}

/** فحص أحجام كل الخيارات (بالترتيب نفسه) — حجم -1 يعني غير معروف لا صفراً. */
fun probeFacebookOptionSizes(options: List<ResolvedMediaOption>): List<ResolvedMediaOption> =
    options.map { it.copy(sizeBytes = probeFacebookOptionSize(it.url)) }

// ---------------------------------------------------------------------
// الصوت فقط — نسخ مسار AAC الأصلي إلى .m4a (بلا إعادة ترميز)
// ---------------------------------------------------------------------

/**
 * استخراج مسار الصوت (AAC) من MP4 فيسبوك إلى ملف .m4a،
 * بواجهات Android نفسها (`MediaExtractor`/`MediaMuxer`) —
 * نسخ أصلي بلا إعادة ترميز وبلا محرك خارجي. يعيد true عند
 * نجاح النسخ، وfalse عند أي فشل (بلا مسار صوتي، ملف تالف،
 * استثناء) — والمتصل يُبقي MP4 ويُظهر A-1، ولا يُسقِط
 * التنزيل أبداً بسبب الفصل. مخزن الإخراج المؤقت 1 م.ب
 * لإطار العينة — إطارات AAC أصغر منه بأمرٍ كبير.
 */
fun extractAacToM4a(context: Context, sourceUri: Uri, outputFile: File): Boolean {
    val extractor = MediaExtractor()
    try {
        extractor.setDataSource(context, sourceUri, null)
        var audioTrack = -1
        var audioFormat: MediaFormat? = null
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            if (format.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                audioTrack = i
                audioFormat = format
                break
            }
        }
        if (audioTrack < 0 || audioFormat == null) return false
        extractor.selectTrack(audioTrack)
        val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            val outTrack = muxer.addTrack(audioFormat)
            muxer.start()
            val buffer = ByteBuffer.allocate(1024 * 1024)
            val info = MediaCodec.BufferInfo()
            while (true) {
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                info.offset = 0
                info.size = size
                info.presentationTimeUs = extractor.sampleTime
                info.flags = extractor.sampleFlags
                muxer.writeSampleData(outTrack, buffer, info)
                extractor.advance()
            }
            muxer.stop()
        } finally {
            muxer.release()
        }
        return true
    } catch (_: Exception) {
        return false
    } finally {
        extractor.release()
    }
}
