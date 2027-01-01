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

/** v1.0.24 — إصدار المحلِّل (RESEARCH-1.0.22 §5): يُرفَع +1 مع كل تغيير في المحلِّل. v3: قارئ MPD XML + تصنيف جدار الفحص. */
const val PARSER_VERSION: Int = 3

/** مهلة الجلب الكاملة 10 ثوانٍ (سقف زمني حقيقي — `callTimeout`). */
const val FACEBOOK_PAGE_FETCH_TIMEOUT_MS: Long = 10_000L

/**
 * الجولة 14 (تدقيق P1): سقف زمني إجمالي لفحص فيسبوك —
 * 4 استراتيجيات × حتى 6 قفزات × 10 ثوانٍ ثم HEAD لكل
 * خيار كانت أسوأ حالة دقائق من «جاري فحص الرابط» على
 * شبكة ضعيفة. الميزانية واحدة للاستخراج وفحص الأحجام
 * معاً: مهلة كل قفزة/فحص هي المتبقي منها (بسقف القفزة
 * الواحدة)، وانتهاؤها يوقف الاستراتيجيات التالية
 * وفحوص الأحجام (حجم غير معروف بصدق) بدل التعليق.
 */
const val FACEBOOK_INSPECT_BUDGET_MS: Long = 45_000L

/**
 * v1.0.86 (بلاغ علي: فحص ريل فيسبوك يتأخر) — مهلة فحص
 * حجم خيار واحد: الحجم معلومة عرض لا شرط تنزيل، فلا
 * يستحق 10 ثوانٍ. الفحوص متوازية وبعميل مشترك (إعادة
 * استخدام اتصال fbcdn)، والبطاقة تظهر قبلها أصلاً
 * والأحجام تُملأ بعدها.
 */
const val FACEBOOK_SIZE_PROBE_TIMEOUT_MS: Long = 5_000L

/** عميل أساس مشترك: تجمع اتصالات واحد لكل طلبات الفحص بدل مصافحة TLS جديدة لكل طلب. */
private val facebookBaseClient: OkHttpClient = OkHttpClient.Builder().build()

/**
 * مهلة طلب واحد داخل ميزانية الفحص: الأصغر من سقف
 * الطلب الواحد والمتبقي حتى الموعد النهائي؛ صفر أو
 * أقل = انتهت الميزانية فلا طلب أصلاً (callTimeout(0)
 * في OkHttp تعني «بلا مهلة» فلا تُمرَّر أبداً).
 */
fun facebookBudgetTimeoutMs(
    deadlineMs: Long,
    nowMs: Long,
    perCallCapMs: Long = FACEBOOK_PAGE_FETCH_TIMEOUT_MS
): Long = minOf(perCallCapMs, deadlineMs - nowMs)

/** سقف جسم الصفحة المقروء: أول 2 م.ب فقط — المفاتيح في أول ~1 م.ب. */
const val FACEBOOK_PAGE_BODY_CAP_BYTES: Int = 2 * 1024 * 1024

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
    AUDIO_ONLY,
    /** v1.0.24 — درجات بيان DASH (SnapTube: 17 خياراً 108p–1080p؛ هنا الدرجات القياسية الأربع). */
    P360,
    P480,
    P720,
    P1080,
    /**
     * الجولة 14 (تدقيق P2) — جودة غير مقاسة: ملف واحد
     * بلا أبعاد معروفة (تيليغرام/Drive/Dropbox وبنترست
     * بلا ارتفاع). كانت تُسمّى SD أو HD ادعاءً بلا قياس —
     * فيُعرَض «الملف الأصلي» بصدق. آخر قيمة قصداً حتى لا
     * تتغير أرقام ترتيب الدرجات القائمة.
     */
    UNKNOWN
}

data class ResolvedMediaOption(
    val quality: FacebookVideoQuality,
    val url: String,
    val sizeBytes: Long = -1L,
    /**
     * v1.0.24 — رابط الصوت المصاحب لخيارات DASH (فيديو بلا
     * صوت + صوت منفصل — `needMixAudio` في SnapTube): يُنزَّل
     * مع الفيديو ويُدمَج بعده (MediaMuxer). null للتقدمي.
     */
    val audioUrl: String? = null,
    /** v1.0.24 — هل يحتاج هذا الخيار دمج صوت بعد التنزيل؟ */
    val needsAudioMux: Boolean = false,
    /**
     * v1.0.24 — انتهاء صلاحية الرابط الموقَّع (مللي ثانية
     * منذ الحقبة، من معامل `oe`)؛ 0 = غير معروف. يُعاد
     * الاستخراج قبل الاستئناف عند انتهائه (خطة §8 خطوة 6).
     */
    val expiresAtMs: Long = 0L,
    /**
     * الجولة 15 (تدقيق P2) — تسمية مميزة للخيار حين تكون
     * الخيارات أعمالاً مختلفة لا درجات جودة لعمل واحد
     * (ألبوم/حلقات Archive.org: اسم المقطع/الحلقة). null
     * لخيارات الجودة العادية. الواجهة تعرضها متى وُجدت.
     */
    val label: String? = null,
    /**
     * الجولة 18 (حزمة A) — أبعاد مقاسة فعلية من بيانات
     * الاستخراج نفسها (`width`/`height` بجانب رابط
     * الوسيط، إنستغرام/تيك توك)؛ 0 = غير مقاسة. التسمية
     * تعرضها كما هي بدل ادعاء HD/SD، وغيابها سقوط صادق
     * لدرجة الجودة وحدها (UNKNOWN = «الملف الأصلي»).
     */
    val width: Int = 0,
    val height: Int = 0
)

enum class FacebookFailureKind {
    NOT_SINGLE_VIDEO,
    NO_VIDEO_FOUND,
    LOGIN_WALL_OR_PRIVATE,
    REDIRECT_NEEDS_BROWSER,
    LIVE_NOT_READY,
    PAGE_STRUCTURE_CHANGED,
    FACEBOOK_BLOCKED,
    /** صفحة جدار/فحص (تسجيل أو تحقق) بلا مفاتيح — البديل متصفح التطبيق، لا «لا فيديو». */
    WALL_NEEDS_BROWSER,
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
    FacebookFailureKind.WALL_NEEDS_BROWSER ->
        "فيسبوك يعرض صفحة تحقق بدل الفيديو — افتح الرابط في متصفح التطبيق ثم اضغط «تنزيل هذا الفيديو»."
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
    FacebookVideoQuality.P360 -> "360p"
    FacebookVideoQuality.P480 -> "480p"
    FacebookVideoQuality.P720 -> "720p"
    FacebookVideoQuality.P1080 -> "1080p"
    FacebookVideoQuality.UNKNOWN -> "الملف الأصلي"
}

/**
 * تسمية صف خيار التحميل: اسم المقطع/الحلقة أولاً متى وُجد
 * (ألبوم Archive.org — الخيارات أعمال مختلفة)، ثم الجودة
 * والحجم. بلا تسمية يبقى النص القديم حرفياً.
 */
/**
 * الجولة 18 — تسمية جودة الخيار: الأبعاد المقاسة كما هي
 * («720×1280») متى وُجدت، وإلا درجة الجودة وحدها —
 * فلا HD/SD مدّعاة لفيديو قِيست أبعاده فعلاً، ولا أبعاد
 * مخترعة لفيديو لم تُقَس.
 */
fun resolvedOptionQualityLabel(option: ResolvedMediaOption): String =
    if (option.width > 0 && option.height > 0) {
        "${option.width}×${option.height}"
    } else {
        facebookQualityLabel(option.quality)
    }

fun resolvedOptionLabel(option: ResolvedMediaOption, sizeLabel: String): String {
    val quality = resolvedOptionQualityLabel(option)
    val name = option.label?.trim().orEmpty()
    return if (name.isEmpty()) "$quality • $sizeLabel"
    else "$name • $quality • $sizeLabel"
}

/**
 * حجم تقديري لكل دقيقة عند غياب الحجم الفعلي — معدلات
 * بت نموذجية لكل درجة، تُعرَض بعلامة «≈» و«/دقيقة» بصدق
 * لا حجماً مؤكداً (فجوة القمة: الحجم بجانب كل جودة).
 */
fun estimatedBytesPerMinute(quality: FacebookVideoQuality): Long = when (quality) {
    FacebookVideoQuality.AUDIO_ONLY -> 128_000L * 60 / 8
    FacebookVideoQuality.SD, FacebookVideoQuality.P360 -> 700_000L * 60 / 8
    FacebookVideoQuality.P480 -> 1_200_000L * 60 / 8
    FacebookVideoQuality.HD, FacebookVideoQuality.P720 -> 2_500_000L * 60 / 8
    FacebookVideoQuality.P1080 -> 5_000_000L * 60 / 8
    // جودة غير مقاسة: تقدير وسطي يُعرَض بـ«≈» كغيره.
    FacebookVideoQuality.UNKNOWN -> 1_200_000L * 60 / 8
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
    // الجولة 8: فيسبوك https فقط — رابط http ملصوق يُرقَّى
    // قبل أي طلب تُرفق به كوكيز الجلسة.
    val trimmed = upgradeKnownPlatformToHttps(rawUrl.trim())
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

/**
 * كيان رقمي إلى نقطة ترميزه كاملة (مهمة 1544):
 * ‏toChar يقصّ ما فوق BMP (‏😀 تصير U+F600) وtoInt
 * يفيض على الكبير فيرمي؛ ما خارج 0..0x10FFFF أو
 * الفائض يبقى نصاً كما هو.
 */
private fun htmlNumericEntity(match: MatchResult, radix: Int): String {
    val codePoint = match.groupValues[1].toLongOrNull(radix)
    return if (codePoint != null && codePoint in 0..0x10FFFFL) {
        String(Character.toChars(codePoint.toInt()))
    } else {
        match.value
    }
}

/** فكّ كيانات HTML (`&amp;` والكيانات الرقمية العشرية/الست عشرية). */
fun unescapeHtmlEntities(raw: String): String {
    var s = raw
    s = Regex("&#x([0-9a-fA-F]+);").replace(s) { match ->
        htmlNumericEntity(match, 16)
    }
    s = Regex("&#([0-9]+);").replace(s) { match ->
        htmlNumericEntity(match, 10)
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

// الجولة 21 (حزمة B) — كسر مثبت حياً: نمط
// `(?:[^"\\]|\\.)*` على بيان DASH الطويل (عشرات
// الكيلوبايتات مهربّة) يفيض مكدس محرك regex
// (StackOverflowError على صفحة ريل حقيقية) فينهار
// الاستخراج بدل فشل مصنَّف. القيم النصية في JSON
// تُمسح يدوياً بحلقة تكرارية تحترم التهريب، والتعبير
// النمطي للمفتاح وحده القصير.
internal data class JsonStringMatch(
    val range: IntRange,
    val keyGroup: String?,
    val value: String
)

/** مسح قيم حقل نصي في JSON: مفتاح بنمط قصير وقيمة بحلقة. */
internal fun scanJsonStringField(
    html: String,
    keyRegex: Regex
): List<JsonStringMatch> {
    val results = mutableListOf<JsonStringMatch>()
    for (key in keyRegex.findAll(html)) {
        var i = key.range.last + 1
        val valueStart = i
        var closed = false
        while (i < html.length) {
            when (html[i]) {
                '\\' -> i += 2
                '"' -> {
                    closed = true
                    break
                }
                else -> i++
            }
        }
        if (!closed || i > html.length) continue
        results += JsonStringMatch(
            range = key.range.first..i,
            keyGroup = key.groupValues.getOrNull(1)
                ?.takeIf { it.isNotEmpty() },
            value = html.substring(valueStart, i)
        )
    }
    return results
}

private val BROWSER_NATIVE_KEY_REGEX =
    Regex("\"browser_native_(hd|sd)_url\"\\s*:\\s*\"")
private val PLAYABLE_KEY_REGEX =
    Regex("\"playable_url\"\\s*:\\s*\"")
private val EMBED_VIDEO_KEY_REGEX =
    Regex("\"(hd_src|sd_src)\"\\s*:\\s*\"")
private val DASH_MANIFEST_KEY_REGEX =
    Regex("\"dash_manifest(?:_xml_string)?\"\\s*:\\s*\"")
private val DASH_BASE_URL_KEY_REGEX =
    Regex("\"baseUrl\"\\s*:\\s*\"")
private val DASH_XML_REPRESENTATION_REGEX =
    Regex("""<Representation\b([^>]*)>(.*?)</Representation>""", RegexOption.DOT_MATCHES_ALL)
private val DASH_XML_BASE_URL_REGEX =
    Regex("""<BaseURL>([^<]+)</BaseURL>""")
private fun dashXmlAttr(attrs: String, name: String): String? =
    Regex("""\b${Regex.escape(name)}="([^"]*)"""").find(attrs)?.groupValues?.getOrNull(1)

private val DASH_REP_WIDTH_REGEX = Regex(""""width"\s*:\s*(\d+)""")
private val DASH_REP_HEIGHT_REGEX = Regex(""""height"\s*:\s*(\d+)""")
private val DASH_REP_BANDWIDTH_REGEX = Regex(""""bandwidth"\s*:\s*(\d+)""")
private val DASH_REP_AUDIO_MIME_REGEX = Regex(""""mimeType"\s*:\s*"audio/""")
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

/**
 * v1.0.24 — درجة DASH من الارتفاع: أقرب درجة قياسية لا
 * تتجاوز 1080p؛ ما فوقها يُعامَل 1080p (سقف العرض).
 */
fun dashQualityRung(height: Int): FacebookVideoQuality = when {
    // حدود منتصف بين الدرجات: بعد أقصر 540 (ريل عمودي) درجته 480p لا 720p.
    height <= 420 -> FacebookVideoQuality.P360
    height <= 600 -> FacebookVideoQuality.P480
    height <= 900 -> FacebookVideoQuality.P720
    else -> FacebookVideoQuality.P1080
}

/**
 * v1.0.24 — استخراج خيارات بيان DASH من HTML الصفحة
 * (SnapTube `FacebookCodec$FBVideo` + مفاتيح `dash_manifest`):
 * يفكّ البيان المضمّن، ويقرأ تمثيلات الفيديو (عرض/ارتفاع/
 * رابط) وتمثيل الصوت الأول، ويعيد سلّم 360p–1080p مرتباً
 * تصاعدياً — كل خيار فيديو يحمل رابط صوته و`needsAudioMux`
 * (فيديو DASH بلا صوت). بلا بيان أو بلا تمثيلات صالحة →
 * قائمة فارغة (يسقط المتصل إلى P1–P3 التقدمية).
 * لا يرمي أبداً على HTML مشوَّه — يعيد ما استطاع أو فارغة.
 */
/** تمثيل DASH واحد: البعد الأقصر للدرجة، النطاق، الرابط، أولوية الترميز (الأقل أفضل). */
private data class DashRep(val shortSide: Int, val bandwidth: Long, val url: String, val codecRank: Int)

/** أولوية ترميز الفيديو للتوافق مع أجهزة أندرويد: AVC ثم VP9 ثم AV1 ثم غيرها. */
private fun dashCodecRank(codecs: String?): Int = when {
    codecs == null -> 3
    codecs.startsWith("avc1") || codecs.startsWith("avc3") -> 0
    codecs.startsWith("vp09") || codecs.startsWith("vp9") -> 1
    codecs.startsWith("av01") -> 2
    else -> 3
}

/**
 * قراءة بيان DASH بصيغة MPD XML (الصيغة الحالية حياً:
 * `dash_manifest_xml_string` في صفحة الريل و`dash_manifest`
 * بقيمة `<?xml…<MPD>` في التضمين). الدرجة من البعد الأقصر
 * (ريل عمودي 540×960 درجته 480p لا 1080p)، وعند تكرار
 * الدرجة يُفضَّل الترميز الأكثر توافقاً ثم الأعلى نطاقاً.
 */
private fun parseDashXmlReps(manifest: String): Pair<List<DashRep>, String?> {
    var audioUrl: String? = null
    var audioBandwidth = -1L
    val videoReps = mutableListOf<DashRep>()
    for (match in DASH_XML_REPRESENTATION_REGEX.findAll(manifest)) {
        val attrs = match.groupValues[1]
        val baseUrl = DASH_XML_BASE_URL_REGEX.find(match.groupValues[2])
            ?.groupValues?.getOrNull(1)?.trim() ?: continue
        val url = unescapeHtmlEntities(baseUrl)
        // مهمة 2253: تمثيلات DASH تمرّ بفحص الوسائط نفسه
        // (https ومضيف *.xx.fbcdn.net و.mp4 واستعلام موقّع)
        // لا بادئة https لأي مضيف.
        if (!isValidExtractedMediaUrl(url)) continue
        val mime = dashXmlAttr(attrs, "mimeType").orEmpty()
        val bandwidth = dashXmlAttr(attrs, "bandwidth")?.toLongOrNull() ?: 0L
        if (mime.startsWith("audio/")) {
            if (bandwidth > audioBandwidth) {
                audioBandwidth = bandwidth
                audioUrl = url
            }
            continue
        }
        val width = dashXmlAttr(attrs, "width")?.toIntOrNull()
        val height = dashXmlAttr(attrs, "height")?.toIntOrNull()
        if (width == null || height == null || width <= 0 || height <= 0) continue
        videoReps.add(
            DashRep(minOf(width, height), bandwidth, url, dashCodecRank(dashXmlAttr(attrs, "codecs")))
        )
    }
    return videoReps to audioUrl
}

fun parseFacebookDashOptions(
    html: String,
    videoId: String? = null
): List<ResolvedMediaOption> {
    val manifestEscaped = selectFacebookMatchesForVideo(
        html, scanJsonStringField(html, DASH_MANIFEST_KEY_REGEX), videoId
    ).firstOrNull()?.value
        ?: return emptyList()
    val manifest = try {
        unescapeFacebookJsonString(manifestEscaped)
    } catch (_: Exception) {
        return emptyList()
    }
    val (videoReps, audioUrl) = if (manifest.contains("<MPD")) {
        parseDashXmlReps(manifest)
    } else {
        var jsonAudioUrl: String? = null
        val jsonReps = mutableListOf<DashRep>()
        for (match in scanJsonStringField(manifest, DASH_BASE_URL_KEY_REGEX)) {
            val objStart = manifest.lastIndexOf('{', match.range.first)
            val objEnd = manifest.indexOf('}', match.range.last)
            if (objStart < 0 || objEnd < 0) continue
            val obj = manifest.substring(objStart, objEnd + 1)
            val url = unescapeFacebookJsonString(match.value)
            // مهمة 2253: مسار JSON أيضاً — لا رابط غير فارغ
            // ولو http أو مضيفاً غريباً.
            if (!isValidExtractedMediaUrl(url)) continue
            val height = DASH_REP_HEIGHT_REGEX.find(obj)?.groupValues?.getOrNull(1)?.toIntOrNull()
            val width = DASH_REP_WIDTH_REGEX.find(obj)?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (height != null && height > 0 && width != null && width > 0) {
                val bandwidth = DASH_REP_BANDWIDTH_REGEX.find(obj)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
                val codecs = Regex(""""codecs"\s*:\s*"([^"]*)"""").find(obj)?.groupValues?.getOrNull(1)
                jsonReps.add(DashRep(minOf(width, height), bandwidth, url, dashCodecRank(codecs)))
            } else if (jsonAudioUrl == null && DASH_REP_AUDIO_MIME_REGEX.containsMatchIn(obj)) {
                jsonAudioUrl = url
            }
        }
        jsonReps to jsonAudioUrl
    }
    if (videoReps.isEmpty()) return emptyList()
    // درجة واحدة لكل بعد أقصر: الترميز الأكثر توافقاً أولاً، ثم الأعلى نطاقاً.
    val byRung = linkedMapOf<FacebookVideoQuality, DashRep>()
    for (rep in videoReps.sortedBy { it.shortSide }) {
        val rung = dashQualityRung(rep.shortSide)
        val existing = byRung[rung]
        if (existing == null || rep.codecRank < existing.codecRank ||
            (rep.codecRank == existing.codecRank && rep.bandwidth > existing.bandwidth)
        ) byRung[rung] = rep
    }
    return byRung.entries.sortedBy { it.key.ordinal }.map { (quality, rep) ->
        ResolvedMediaOption(
            quality = quality,
            url = rep.url,
            audioUrl = audioUrl,
            needsAudioMux = audioUrl != null,
            expiresAtMs = extractMediaUrlExpiryMs(rep.url) ?: 0L
        )
    }
}

/**
 * هل بيان DASH في الصفحة بترميز AV1 وحده؟ كثير من أجهزة
 * أندرويد لا تشغّل AV1 ولا تدمجه — عندها يُفضَّل الملف
 * التدريجي إن وُجد على سلّم DASH.
 */
fun facebookDashIsAv1Only(html: String, videoId: String? = null): Boolean {
    val manifestEscaped = selectFacebookMatchesForVideo(
        html, scanJsonStringField(html, DASH_MANIFEST_KEY_REGEX), videoId
    ).firstOrNull()?.value ?: return false
    val manifest = try {
        unescapeFacebookJsonString(manifestEscaped)
    } catch (_: Exception) {
        return false
    }
    return manifest.contains("av01") && !manifest.contains("avc1") &&
        !manifest.contains("vp09") && !manifest.contains("vp9")
}

/**
 * v1.0.24 — الحالة الطرفية لصفحة فيسبوك (SnapTube
 * `TerminalKind`): محذوف أو خاص — فشل نهائي لا تُعاد
 * محاولته بصيغة بديلة. تُكتشَف من علامات الصفحة نفسها:
 * `StoryAttachmentUnavailableStyleRenderer` أو عبارة
 * "isn't available right now" → محذوف؛ `"privacy": true` → خاص.
 */
enum class TerminalFacebookState {
    NONE,
    DELETED,
    PRIVATE
}

fun detectTerminalFacebookState(html: String): TerminalFacebookState {
    if (html.contains("StoryAttachmentUnavailableStyleRenderer")) {
        return TerminalFacebookState.DELETED
    }
    if (html.contains("isn't available right now", ignoreCase = true)) {
        return TerminalFacebookState.DELETED
    }
    if (Regex(""""privacy"\s*:\s*true""").containsMatchIn(html)) {
        return TerminalFacebookState.PRIVATE
    }
    return TerminalFacebookState.NONE
}

/**
 * هل الصفحة صفحة جدار/فحص من فيسبوك (نموذج تسجيل، نقطة
 * تحقق، كابتشا)؟ علامات بنيوية لا عبارات عابرة — روابط
 * «Log in» في جسم صفحة فيديو عادية لا تُحسَب جداراً.
 */
fun looksLikeFacebookWallPage(html: String): Boolean {
    val markers = listOf(
        "id=\"login_form\"",
        "name=\"login\"",
        "/checkpoint/",
        "checkpoint_required",
        "captcha",
        "recaptcha",
        "must log in to continue",
        "confirm your identity",
        "security check",
        "login_form",
        "Log in to Facebook",
        "تسجيل الدخول إلى فيسبوك",
        "يجب تسجيل الدخول"
    )
    return markers.any { html.contains(it, ignoreCase = true) }
}

/**
 * هل الجسم غير مقروء كنص HTML (ضغط لم يُفكّ مثل Brotli، أو
 * ثنائي)؟ علامته كثافة أحرف الاستبدال U+FFFD أو غياب أي وسم
 * HTML في جسم كبير. صفحة فيسبوك الحقيقية — ولو جداراً — HTML
 * مقروء، فلا تُحسَب هنا.
 */
fun looksLikeUnreadableBody(html: String): Boolean {
    if (html.isEmpty()) return true
    val sample = if (html.length > 8192) html.substring(0, 8192) else html
    val replacements = sample.count { it == '�' }
    if (replacements > sample.length / 50) return true
    return html.length > 512 && !html.contains("<html", ignoreCase = true) &&
        !html.contains("<!DOCTYPE", ignoreCase = true) &&
        !html.contains("<head", ignoreCase = true)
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
 * الجولة 14 (تدقيق P2) — تثبيت تطابقات الوسائط بمعرّف
 * الفيديو المطلوب: صفحة فيسبوك تحمل فيديوهات مقترحة
 * بمفاتيح الوسائط نفسها، وأول تطابق في الصفحة قد يكون
 * لمقترح لا للمطلوب فيُنزَّل فيديو آخر صامتاً.
 *
 * مالك التطابق = أقرب علامة `"video_id"`/`"videoID"`
 * حوله (قبلاً حتى 6000 حرف — كائن الفيديو الواحد — أو
 * بعداً حتى 1500). الاختيار: المملوك للمطلوب إن وُجد؛
 * وإلا غير المملوك لأحد (شكل صفحة بلا علامات — السلوك
 * القديم كما هو فلا ينكسر استخراج يعمل)؛ والمملوك
 * لغير المطلوب وحده يُستبعد كله فيسقط للاستراتيجية
 * التالية بصدق بدل تنزيل فيديو آخر. بلا معرّف معروف
 * كل التطابقات كما كانت.
 */
private val FACEBOOK_VIDEO_ID_MARKER_REGEX =
    Regex(""""video_?[iI][dD]"\s*:\s*"?(\d+)"?""")

internal fun selectFacebookMatchesForVideo(
    html: String,
    matches: List<JsonStringMatch>,
    videoId: String?
): List<JsonStringMatch> {
    if (videoId.isNullOrBlank() || matches.isEmpty()) return matches
    val markers = FACEBOOK_VIDEO_ID_MARKER_REGEX.findAll(html)
        .map { it.range.first to it.groupValues[1] }.toList()
    if (markers.isEmpty()) return matches
    fun ownerOf(match: JsonStringMatch): String? {
        val pos = match.range.first
        // العلامة السابقة أولاً دائماً: معرّف الفيديو يسبق
        // مفاتيح وسائطه في كائنه، وعلامة الفيديو التالي
        // القريبة بعداً لا تسرق ملكية تطابق سابقها.
        var preceding: Pair<Int, String>? = null
        var following: Pair<Int, String>? = null
        for ((markerPos, markerId) in markers) {
            if (markerPos <= pos && pos - markerPos <= 6000) {
                val distance = pos - markerPos
                if (preceding == null || distance < preceding.first) {
                    preceding = distance to markerId
                }
            } else if (markerPos > pos && markerPos - pos <= 1500) {
                val distance = markerPos - pos
                if (following == null || distance < following.first) {
                    following = distance to markerId
                }
            }
        }
        return (preceding ?: following)?.second
    }
    val owned = matches.filter { ownerOf(it) == videoId }
    if (owned.isNotEmpty()) return owned
    return matches.filter { ownerOf(it) == null }
}

/**
 * استخراج خيارات الفيديو من HTML الصفحة، بالترتيب P0→P1→P2→P3→P4،
 * ويُتوقَّف عند أول نمط يعطي رابطاً صالحاً.
 * P0 (v1.0.24): بيان DASH — سلّم 360p–1080p الحقيقي مع صوت
 * منفصل يُدمَج بعده (SnapTube `dash_manifest`).
 * P1 يعطي SD ثم HD (بهذا الترتيب دائماً، لا بترتيب ظهورهما في الصفحة)؛
 * وP2 وP3 يعطيان SD وحده؛ وP4 (v1.0.24) مفاتيح صفحة التضمين
 * `hd_src`/`sd_src` (SnapTube `VideoDataKeys.EMBED`).
 * رابط غير صالح يُرفَض فيسقط المحلِّل إلى النمط التالي؛ ومسحٌ عارٍ عن `.mp4` لا يُقبَل أبداً.
 * ملاحظة: روابط DASH التقدمية نفسها تُقبَل هنا (fbcdn + `.mp4` +
 * استعلام) — فالدالة لا تفرّق بين مصدرَي الرابط، بل بين الصيغ.
 */
fun extractFacebookVideoOptions(
    html: String,
    videoId: String? = null
): List<ResolvedMediaOption> {
    val dashOptions = parseFacebookDashOptions(html, videoId)
    // سلّم AV1 وحده قد لا يُشغَّل ولا يُدمَج على الجهاز —
    // إن وُجد ملف تدريجي يُفضَّل عليه؛ وبلا تدريجي يبقى السلّم.
    val browserMatches = selectFacebookMatchesForVideo(
        html, scanJsonStringField(html, BROWSER_NATIVE_KEY_REGEX), videoId
    )
    val embedMatches = selectFacebookMatchesForVideo(
        html, scanJsonStringField(html, EMBED_VIDEO_KEY_REGEX), videoId
    )
    val hasProgressive = browserMatches.isNotEmpty() ||
        embedMatches.isNotEmpty()
    if (dashOptions.isNotEmpty() &&
        !(facebookDashIsAv1Only(html, videoId) && hasProgressive)
    ) {
        return dashOptions
    }
    var sdUrl: String? = null
    var hdUrl: String? = null
    for (match in browserMatches) {
        val url = unescapeFacebookJsonString(match.value)
        if (!isValidExtractedMediaUrl(url)) continue
        if (match.keyGroup == "sd") {
            if (sdUrl == null) sdUrl = url
        } else {
            if (hdUrl == null) hdUrl = url
        }
    }
    if (sdUrl != null || hdUrl != null) {
        return listOfNotNull(
            sdUrl?.let { ResolvedMediaOption(FacebookVideoQuality.SD, it, expiresAtMs = extractMediaUrlExpiryMs(it) ?: 0L) },
            hdUrl?.let { ResolvedMediaOption(FacebookVideoQuality.HD, it, expiresAtMs = extractMediaUrlExpiryMs(it) ?: 0L) }
        )
    }
    val playable = selectFacebookMatchesForVideo(
        html, scanJsonStringField(html, PLAYABLE_KEY_REGEX), videoId
    ).firstOrNull()?.value
    if (playable != null) {
        val url = unescapeFacebookJsonString(playable)
        if (isValidExtractedMediaUrl(url)) {
            return listOf(
                ResolvedMediaOption(
                    FacebookVideoQuality.SD, url,
                    expiresAtMs = extractMediaUrlExpiryMs(url) ?: 0L
                )
            )
        }
    }
    val ogVideo = OG_VIDEO_REGEX.find(html)?.groupValues?.getOrNull(1)
    if (ogVideo != null) {
        val url = unescapeHtmlEntities(ogVideo)
        if (isValidExtractedMediaUrl(url)) {
            return listOf(
                ResolvedMediaOption(
                    FacebookVideoQuality.SD, url,
                    expiresAtMs = extractMediaUrlExpiryMs(url) ?: 0L
                )
            )
        }
    }
    var embedSdUrl: String? = null
    var embedHdUrl: String? = null
    for (match in embedMatches) {
        val url = unescapeFacebookJsonString(match.value)
        if (!isValidExtractedMediaUrl(url)) continue
        if (match.keyGroup == "sd_src") {
            if (embedSdUrl == null) embedSdUrl = url
        } else {
            if (embedHdUrl == null) embedHdUrl = url
        }
    }
    if (embedSdUrl != null || embedHdUrl != null) {
        return listOfNotNull(
            embedSdUrl?.let { ResolvedMediaOption(FacebookVideoQuality.SD, it, expiresAtMs = extractMediaUrlExpiryMs(it) ?: 0L) },
            embedHdUrl?.let { ResolvedMediaOption(FacebookVideoQuality.HD, it, expiresAtMs = extractMediaUrlExpiryMs(it) ?: 0L) }
        )
    }
    // التدريجي الموعود لم يصلح — سلّم DASH (ولو AV1) خير من لا شيء.
    return dashOptions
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
fun looksLikeLiveVideoPage(html: String, videoId: String? = null): Boolean {
    if (IS_LIVE_REGEX.containsMatchIn(html)) return true
    return html.contains(DASH_MANIFEST_MARKER) &&
        extractFacebookVideoOptions(html, videoId).isEmpty()
}

// ---------------------------------------------------------------------
// نتيجة الصفحة — التقسيم الثلاثي F-4 / N-2 / L-1 مع V-1
// ---------------------------------------------------------------------

sealed interface FacebookPageOutcome {
    data class Resolved(val options: List<ResolvedMediaOption>, val title: String, val channel: String? = null, val thumbnailUrl: String? = null) : FacebookPageOutcome
    data class Failed(val kind: FacebookFailureKind) : FacebookPageOutcome
}

/**
 * تصنيف صفحة مجلوبة: خيارات موجودة → محلولة؛ وإلا بث مباشر
 * (V-1) → عنوان تسجيل دخول (L-1) → عنوان فيديو بلا مفاتيح
 * (F-4: المحلِّل قديم) → لا عنوان ولا مفاتيح (N-2: ليس فيديو).
 * الترتيب مقصود: صفحة فيديو حية تحمل عنواناً، فلا تُحسَب F-4.
 */
fun facebookPageOutcome(html: String, videoId: String?): FacebookPageOutcome {
    val options = extractFacebookVideoOptions(html, videoId)
    if (options.isNotEmpty()) {
        return FacebookPageOutcome.Resolved(options, extractFacebookVideoTitle(html, videoId), extractFacebookChannelName(html, videoId), extractOgMeta(html, "image"))
    }
    if (looksLikeLiveVideoPage(html, videoId)) {
        return FacebookPageOutcome.Failed(FacebookFailureKind.LIVE_NOT_READY)
    }
    if (isLoginTitlePage(html)) {
        return FacebookPageOutcome.Failed(FacebookFailureKind.LOGIN_WALL_OR_PRIVATE)
    }
    // الجدار قبل عنوان og: صفحات الجدار تحمل og:title عاماً
    // («Facebook») فكانت تُصنَّف تغيّر بنية أو لا فيديو.
    if (looksLikeFacebookWallPage(html)) {
        return FacebookPageOutcome.Failed(FacebookFailureKind.WALL_NEEDS_BROWSER)
    }
    // جسم غير مقروء (ضغط لم يُفكّ/ثنائي) ليس «لا فيديو» —
    // هو رفض/حجب يُعاد فحصه، لا غياب مثبت.
    if (looksLikeUnreadableBody(html)) {
        return FacebookPageOutcome.Failed(FacebookFailureKind.FACEBOOK_BLOCKED)
    }
    val ogTitle = OG_TITLE_REGEX.find(html)?.groupValues?.getOrNull(1)
    if (!ogTitle.isNullOrBlank() && !ogTitle.trim().equals("Facebook", ignoreCase = true)) {
        return FacebookPageOutcome.Failed(FacebookFailureKind.PAGE_STRUCTURE_CHANGED)
    }
    return FacebookPageOutcome.Failed(FacebookFailureKind.NO_VIDEO_FOUND)
}

// ---------------------------------------------------------------------
// سقف الجسم وعدّاد F-4
// ---------------------------------------------------------------------

/** قراءة مقيَّدة من تدفق: أول `capBytes` بايت فقط، ثم التوقف. (مشتركة مع مستخرجات المواقع الأخرى.) */
fun readCappedBytes(stream: java.io.InputStream, capBytes: Int): ByteArray {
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
 * v1.0.86 — قراءة صفحة فيسبوك بإيقاف مبكر: الصفحة قد
 * تبلغ سقف 2 م.ب ومفاتيح الجودات تكتمل قبل نهايتها
 * بكثير، فقراءة الباقي على شبكة ضعيفة انتظار بلا فائدة.
 * تُقرأ دفعات، وبعد كل 256 ك.ب يُفحص هل اكتملت خيارات
 * الفيديو المطلوب فتتوقف القراءة. بلا خيارات تُقرأ حتى
 * السقف/النهاية كما كانت (تصنيف الجدار/الخطأ يحتاجها).
 */
internal fun readFacebookPageEarlyStop(
    stream: java.io.InputStream,
    capBytes: Int,
    videoId: String?
): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(65_536)
    var remaining = capBytes
    var nextCheckAt = 262_144
    while (remaining > 0) {
        val read = stream.read(buffer, 0, minOf(buffer.size, remaining))
        if (read < 0) break
        out.write(buffer, 0, read)
        remaining -= read
        if (out.size() >= nextCheckAt) {
            nextCheckAt += 262_144
            val text = String(out.toByteArray(), Charsets.UTF_8)
            if (extractFacebookVideoOptions(text, videoId).isNotEmpty()) break
        }
    }
    return out.toByteArray()
}

/**
 * عنوان صفحة من `og:title` أو `<title>` — مشترك بين
 * مستخرجات المواقع (فيسبوك/إنستغرام). null عند الغياب.
 */
fun extractPageTitle(html: String): String? {
    val og = OG_TITLE_REGEX.find(html)?.groupValues?.getOrNull(1)
    if (!og.isNullOrBlank()) return unescapeHtmlEntities(og)
    val title = HTML_TITLE_REGEX.find(html)?.groupValues?.getOrNull(1)
    if (!title.isNullOrBlank()) return unescapeHtmlEntities(title)
    return null
}
fun facebookParserEscalationNeeded(failureCount: Int, daysSinceFirstFailure: Int): Boolean =
    failureCount >= 3 || daysSinceFirstFailure >= 7

/**
 * الجولة 16 (حزمة C) — رسالة فشل بنية صفحة فيسبوك:
 * العدّاد كان يُسجَّل ولا يُقرأ أبداً فلا تصعيد. عند
 * بلوغ عتبة التصعيد تُضاف إرشادات صادقة (تحديث التطبيق
 * أو متصفحه الداخلي) بدل وعد «سيُصلح في تحديث قادم»
 * وحده بعد تكرار الفشل أياماً.
 */
fun facebookParserFailureMessage(escalated: Boolean): String =
    if (escalated) {
        "غيّر فيسبوك شكل صفحته وتكرر تعذّر قراءتها — حدّث التطبيق إن توفر تحديث، أو افتح الرابط في متصفح التطبيق ثم اضغط «تنزيل هذا الفيديو»."
    } else {
        facebookFailureMessage(FacebookFailureKind.PAGE_STRUCTURE_CHANGED)
    }

/**
 * تسجيل إخفاق F-4: العدّاد + أول/آخر تاريخ
 * (SharedPreferences). يعيد هل بلغ التصعيد عتبته بعد
 * هذا الإخفاق — المستدعي يعرض الرسالة المُصعَّدة.
 */
fun recordFacebookParserFailure(context: Context): Boolean {
    val prefs = context.getSharedPreferences("facebook_parser", Context.MODE_PRIVATE)
    val now = System.currentTimeMillis()
    val count = prefs.getInt(FACEBOOK_PARSER_FAILURES_PREF_KEY, 0) + 1
    val storedFirst = prefs.getLong(FACEBOOK_PARSER_FIRST_FAILURE_MS_KEY, 0L)
    val first = if (storedFirst == 0L) now else storedFirst
    prefs.edit()
        .putInt(FACEBOOK_PARSER_FAILURES_PREF_KEY, count)
        .putLong(FACEBOOK_PARSER_FIRST_FAILURE_MS_KEY, first)
        .putLong(FACEBOOK_PARSER_LAST_FAILURE_MS_KEY, now)
        .apply()
    val daysSinceFirst = ((now - first) / 86_400_000L).toInt()
    return facebookParserEscalationNeeded(count, daysSinceFirst)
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
    // الجولة 16: خيارات أعمال مختلفة مميزة بتسمية (ألبوم
    // Archive، فيديوهات تغريدة/منشور متعددة) — الافتراضي
    // من أول عمل فقط، فلا يقفز لعمل آخر لمجرد أن درجته
    // SD أو حجمه أصغر.
    val firstLabel = options.firstOrNull {
        it.quality != FacebookVideoQuality.AUDIO_ONLY &&
            !it.label.isNullOrBlank()
    }?.label
    val scoped = if (firstLabel != null &&
        options.any { it.label != null && it.label != firstLabel }
    ) {
        options.filter { it.label == firstLabel }
    } else {
        options
    }
    val video = scoped.filter { it.quality != FacebookVideoQuality.AUDIO_ONLY }
    if (video.isEmpty()) return null
    if (video.all { it.sizeBytes > 0 }) {
        return video.minWithOrNull(
            compareBy({ it.sizeBytes }, { if (it.quality == FacebookVideoQuality.SD) 0 else 1 })
        )
    }
    return video.firstOrNull { it.quality == FacebookVideoQuality.SD } ?: video.first()
}

/**
 * الجودة الأصلية (قرار علي 2026-12-28): عند مشاركة رابط
 * للتنزيل تفتح شاشة اختيار الجودة والأصلية محددة،
 * والمستخدم يستطيع تغييرها. الأصلية هي أعلى درجة
 * متاحة لعمل واحد: «الملف الأصلي» (UNKNOWN) أولاً، ثم
 * أعلى ارتفاع مقاس/درجة، والحجم الأكبر عند التعادل.
 * الصوت وحده لا يُختار، ولا قفز لعمل آخر عند تعدد
 * الأعمال المميزة بتسمية.
 */
fun selectOriginalQualityOption(options: List<ResolvedMediaOption>): ResolvedMediaOption? {
    val firstLabel = options.firstOrNull {
        it.quality != FacebookVideoQuality.AUDIO_ONLY &&
            !it.label.isNullOrBlank()
    }?.label
    val scoped = if (firstLabel != null &&
        options.any { it.label != null && it.label != firstLabel }
    ) {
        options.filter { it.label == firstLabel }
    } else {
        options
    }
    val video = scoped.filter { it.quality != FacebookVideoQuality.AUDIO_ONLY }
    if (video.isEmpty()) return null
    fun rank(option: ResolvedMediaOption): Int = when (option.quality) {
        FacebookVideoQuality.UNKNOWN -> Int.MAX_VALUE
        FacebookVideoQuality.P1080 -> 1080
        FacebookVideoQuality.HD, FacebookVideoQuality.P720 -> 720
        FacebookVideoQuality.P480 -> 480
        FacebookVideoQuality.SD, FacebookVideoQuality.P360 -> 360
        FacebookVideoQuality.AUDIO_ONLY -> 0
    }
    return video.maxWithOrNull(
        compareBy(
            { rank(it) },
            { maxOf(it.height, it.width) },
            { it.sizeBytes }
        )
    )
}

/**
 * الافتراضي المحدد عند ظهور خيارات الجودة/النوع
 * (قرار علي 2027-01-01): «تحميله كصوت» هو الخيار
 * الافتراضي إن وُجد خيار صوت فقط، والمستخدم يستطيع
 * تغييره من القائمة نفسها؛ وبلا خيار صوت تبقى الجودة
 * الأصلية افتراضية كما كانت.
 */
fun selectDefaultDownloadOption(options: List<ResolvedMediaOption>): ResolvedMediaOption? =
    options.firstOrNull { it.quality == FacebookVideoQuality.AUDIO_ONLY }
        ?: selectOriginalQualityOption(options)
        ?: options.firstOrNull()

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

/** v1.0.24 — تنبيه فشل دمج صوت DASH (يُعرَض عبر قناة التنبيهات): الفيديو يبقى بلا صوت. */
const val FACEBOOK_AUDIO_MUX_FAILED_NOTICE: String =
    "تعذّر دمج الصوت مع الفيديو — الفيديو المحمّل بلا صوت."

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
        val match = scanJsonStringField(
            json, Regex("\"${Regex.escape(name)}\"\\s*:\\s*\"")
        ).firstOrNull() ?: continue
        return match.value
            .replace("\\/", "/")
            .replace("\\\"", "\"")
            .replace("\\\\", "\\")
    }
    return null
}

/** قراءة حقل عددي صحيح من JSON صغير؛ null عند الغياب أو عدم الرقمية — لا يرمي. */
private fun efgJsonLongField(json: String, vararg names: String): Long? {
    for (name in names) {
        val match = Regex("\"${Regex.escape(name)}\"\\s*:\\s*(-?\\d+)").find(json) ?: continue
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
 * v1.0.24 — تكافؤ درجات الاستئناف: خيار DASH بدرجة P720
 * هو HD نفسه بوجه آخر، وP360 هو SD نفسه — فاستئناف تنزيل
 * HD الذي تعيد إعادة الاستخراج درجات DASH لا يُعيد من
 * الصفر بلا سبب. P480/P1080 بلا مكافئ تقدّمي (ملف آخر).
 */
fun resumeQualityEquivalent(a: FacebookVideoQuality, b: FacebookVideoQuality): Boolean {
    if (a == b) return true
    return (a == FacebookVideoQuality.HD && b == FacebookVideoQuality.P720) ||
        (a == FacebookVideoQuality.P720 && b == FacebookVideoQuality.HD) ||
        (a == FacebookVideoQuality.SD && b == FacebookVideoQuality.P360) ||
        (a == FacebookVideoQuality.P360 && b == FacebookVideoQuality.SD)
}

/**
 * اختيار خيار الاستئناف — الجودة أولاً ثم الملف نفسه
 * (RESEARCH-1.0.23 §4.4):
 * - الجودة الأصلية من `efg` الرابط المخزَّن (`…360p` →
 *   SD، `…720p` → HD)؛ والصوت من SD أصلاً (نُزِّل من MP4
 *   الـ SD). جودة مجهولة (فكّ مستحيل) → إعادة من الصفر.
 * - الخيار من الجودة نفسها إن وُجد، وإلا المتاح (SD أولاً)
 *   كملف آخر لا كـ «بلا خيار».
 * - الملف نفسه يتطلب الجودة نفسها (أو مكافئها في v1.0.24:
 *   P720≈HD وP360≈SD) والمعرّف نفسه معاً:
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
        MediaType.VIDEO -> {
            // الجولة 16 (تدقيق P2): الوسم كان يعرف 360/720
            // فقط فاستئناف P480/P1080 يعيد من الصفر دائماً.
            // أي ارتفاع في الوسم يُقابَل بدرجته (720→HD
            // و360→SD لمكافئَي التقدمي، وغيرهما درجته).
            val tagHeight = originalTag
                ?.let { Regex("""(\d+)p$""").find(it) }
                ?.groupValues?.getOrNull(1)?.toIntOrNull()
            when (tagHeight) {
                null -> null
                720 -> FacebookVideoQuality.HD
                360 -> FacebookVideoQuality.SD
                else -> dashQualityRung(tagHeight)
            }
        }
    }
    val chosen = originalQuality?.let { quality ->
        video.firstOrNull { resumeQualityEquivalent(it.quality, quality) }
    } ?: audioSourceOption(options) ?: video.first()
    if (originalQuality == null || !resumeQualityEquivalent(chosen.quality, originalQuality)) {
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
            // v1.0.24 — فكّ قفل التسجيل (SnapTube `i.o`):
            // صفحة `/login` تحمل `next` بالرابط الحقيقي —
            // يُتَّبَع بدل الاستسلام للجدار. لقطة علي حياً:
            // `m.facebook.com/login/?next=.../reel/145...`
            // → الرابط القانوني نفسه. بلا `next` صالح أو
            // ليس فيديو قانونياً يبقى الرفض L-1 كما كان.
            val unwrapped = preferDesktopFacebookHost(
                unwrapLoginNext(normalized)
            )
            val unwrappedNormalized = normalizeFacebookUrl(unwrapped)
            if (unwrappedNormalized != normalized &&
                isCanonicalVideoUrl("Facebook", unwrappedNormalized)
            ) {
                return FacebookGateOutcome.ResolveToDirect(unwrappedNormalized)
            }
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
 * جلب صفحة فيسبوك العامة: طلب متصفح كامل (v1.0.24 —
 * `browserRequestHeaders`: وكيل سطح مكتب حديث + `sec-fetch-*`
 * + `Accept` كامل)، وتحويل `m.facebook.com` إلى
 * `www.facebook.com` قبل الطلب (صفحات الموبايل تُقفَل
 * بالتسجيل أكثر)، وكوكيز جلسة المتصفح الداخلي إن وُجدت.
 * `callTimeout` 10 ثوانٍ سقفاً حقيقياً، والجسم مقصور على
 * أول 2 م.ب. أي ردّ غير ناجح (400/403/429 وغيرها) رفضٌ
 * من فيسبوك (F-5) لا فشل شبكة — الاتصال عمل والردّ خطأ.
 * الاستثناء (DNS، مهلة، انقطاع) فشل شبكة (F-6).
 */
private fun fetchFacebookPageText(
    url: String,
    cookies: String? = null,
    deadlineMs: Long = System.currentTimeMillis() + FACEBOOK_INSPECT_BUDGET_MS,
    videoId: String? = null,
    onStep: (String) -> Unit = {}
): FacebookPageFetch {
    var current = upgradeKnownPlatformToHttps(preferDesktopFacebookHost(url))
    return try {
        // عميل لكل قفزة بمهلة المتبقي من الميزانية —
        // عميل واحد بمهلة ثابتة كان يمنح كل قفزة 10
        // ثوانٍ جديدة فوق الميزانية الإجمالية.
        fun hopClient(timeoutMs: Long) = facebookBaseClient.newBuilder()
            .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .callTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            // أمني (الجولة 9 + إصلاح كونان): تحويلات يدوية —
            // Cookie اليدوية مع followRedirects كانت تعبر لأي
            // نطاق يحوّل إليه فيسبوك. الآن كل قفزة تُفحص:
            // الكوكيز لمضيف facebook.com عبر https فقط
            // وتُسقَط عند أي تحويل خارجه.
            .followRedirects(false)
            .build()
        var hops = 0
        while (true) {
            val safeCookies = cookies?.takeIf {
                shouldSendFacebookCookies(current) &&
                    isFacebookCookieHost(current)
            }
            val requestBuilder = Request.Builder().url(current)
            for ((name, value) in browserRequestHeaders(safeCookies)) {
                requestBuilder.header(name, value)
            }
            val hopTimeoutMs = facebookBudgetTimeoutMs(
                deadlineMs, System.currentTimeMillis()
            )
            if (hopTimeoutMs <= 0L) return FacebookPageFetch.NetworkError
            onStep("الاتصال بفيسبوك…")
            val response = hopClient(hopTimeoutMs)
                .newCall(requestBuilder.get().build()).execute()
            try {
                val location = response.header("Location")
                if (response.code in 300..399 &&
                    !location.isNullOrBlank() && hops < 5
                ) {
                    current = resolveRedirectLocation(current, location)
                    hops++
                    continue
                }
                if (!response.isSuccessful) return FacebookPageFetch.Blocked
                val stream = response.body?.byteStream()
                    ?: return FacebookPageFetch.Blocked
                onStep("قراءة بيانات الفيديو…")
                val capped = stream.use {
                    readFacebookPageEarlyStop(
                        it, FACEBOOK_PAGE_BODY_CAP_BYTES, videoId
                    )
                }
                return FacebookPageFetch.Html(String(capped, Charsets.UTF_8))
            } finally {
                response.close()
            }
        }
        @Suppress("UNREACHABLE_CODE")
        FacebookPageFetch.Blocked
    } catch (_: Exception) {
        FacebookPageFetch.NetworkError
    }
}

/**
 * v1.0.24 — جلب صفحة تضمين فيسبوك (`/plugins/video.php`):
 * استراتيجية بديلة في سلسلة الاستخراج (SnapTube
 * `VideoDataKeys.EMBED`): صفحة التضمين تخدم الفيديو العام
 * غالباً دون تسجيل، بمفاتيح `hd_src`/`sd_src` الخاصة بها.
 * تُقرَأ بنفس محلِّل الصفحة (P4)؛ ويُمرَّر `href` مرمَّزاً.
 */
private fun fetchFacebookEmbedPage(
    canonicalUrl: String,
    cookies: String? = null,
    deadlineMs: Long = System.currentTimeMillis() + FACEBOOK_INSPECT_BUDGET_MS,
    videoId: String? = null,
    onStep: (String) -> Unit = {}
): FacebookPageFetch {
    val encoded = try {
        java.net.URLEncoder.encode(canonicalUrl, "UTF-8")
    } catch (_: Exception) {
        return FacebookPageFetch.Blocked
    }
    val embedUrl = "https://www.facebook.com/plugins/video.php?href=$encoded&show_text=false"
    return fetchFacebookPageText(embedUrl, cookies, deadlineMs, videoId, onStep)
}

/**
 * الاستخراج الكامل لرابط قانوني — سلسلة استراتيجيات
 * (v1.0.24، خطة §8 خطوة 3): HTML القانونية، ثم صفحة
 * التضمين، ثم HTML الصيغة البديلة، ثم تضمين الصيغة
 * البديلة — بالترتيب، مع توقف واحد لكل فشل نهائي:
 * - فشل الشبكة (F-6) نهائي فوراً (لا فائدة من محاولة أخرى).
 * - صفحة محذوفة/خاصة (طرفية) نهائية فوراً (لا تُعاد محاولتها).
 * - بث مباشر أو جدار تسجيل (V-1/L-1) نهائيان — صيغة
 * بديلة لن تجعل خاصاً عاماً ولا بثاً مكتملاً.
 * - رفض HTTP أو صفحة خطأ أو صفحة بلا مفاتيح (F-4/N-2)
 *   تنتقل إلى الاستراتيجية التالية؛ ولا محاولة خامسة أبداً.
 */
fun extractFacebookVideo(
    canonicalUrl: String,
    cookies: String? = null,
    deadlineMs: Long = System.currentTimeMillis() + FACEBOOK_INSPECT_BUDGET_MS,
    onStep: (String) -> Unit = {}
): FacebookPageOutcome {
    val normalized = normalizeFacebookUrl(canonicalUrl)
    val alternate = alternateFacebookCanonicalForm(normalized)
    val mainId = facebookVideoId(normalized)
    val altId = alternate?.let { facebookVideoId(it) }
    // خطوات حقيقية (طلب علي): كل استراتيجية تعلن نفسها
    // قبل تنفيذها، فلا انتظار أعمى.
    val fetches = listOfNotNull(
        {
            onStep("الاتصال بفيسبوك وقراءة صفحة الفيديو…")
            fetchFacebookPageText(normalized, cookies, deadlineMs, mainId, onStep)
        },
        {
            onStep("تجربة صفحة التضمين…")
            fetchFacebookEmbedPage(normalized, cookies, deadlineMs, mainId, onStep)
        },
        alternate?.let { alt ->
            {
                onStep("تجربة صيغة الرابط البديلة…")
                fetchFacebookPageText(alt, cookies, deadlineMs, altId, onStep)
            }
        },
        alternate?.let { alt ->
            {
                onStep("تجربة تضمين الصيغة البديلة…")
                fetchFacebookEmbedPage(alt, cookies, deadlineMs, altId, onStep)
            }
        }
    )
    var lastFailure: FacebookFailureKind? = null
    // أولوية الرسالة النهائية: الجدار أصدق من الحجب، والحجب
    // أصدق من «لا فيديو» — استراتيجية أخيرة صامتة لا تمحو
    // ما رأته سابقة.
    fun noteFailure(kind: FacebookFailureKind) {
        fun rank(k: FacebookFailureKind) = when (k) {
            FacebookFailureKind.WALL_NEEDS_BROWSER -> 4
            FacebookFailureKind.PAGE_STRUCTURE_CHANGED -> 3
            FacebookFailureKind.FACEBOOK_BLOCKED -> 2
            else -> 1
        }
        val current = lastFailure
        if (current == null || rank(kind) >= rank(current)) lastFailure = kind
    }
    for ((index, fetch) in fetches.withIndex()) {
        // انتهت الميزانية: لا استراتيجية جديدة — آخر فشل
        // معروف أصدق رسالة، وإلا فشل شبكة (مهلة).
        if (System.currentTimeMillis() >= deadlineMs) {
            return FacebookPageOutcome.Failed(
                lastFailure ?: FacebookFailureKind.NETWORK_FAILURE
            )
        }
        val videoId = facebookVideoId(if (index < 2) normalized else alternate ?: normalized)
        when (val result = fetch()) {
            is FacebookPageFetch.NetworkError ->
                return FacebookPageOutcome.Failed(FacebookFailureKind.NETWORK_FAILURE)
            is FacebookPageFetch.Blocked -> noteFailure(FacebookFailureKind.FACEBOOK_BLOCKED)
            is FacebookPageFetch.Html -> {
                if (isFacebookErrorPage(result.html)) {
                    noteFailure(FacebookFailureKind.FACEBOOK_BLOCKED)
                    continue
                }
                when (detectTerminalFacebookState(result.html)) {
                    TerminalFacebookState.DELETED ->
                        return FacebookPageOutcome.Failed(FacebookFailureKind.NO_VIDEO_FOUND)
                    TerminalFacebookState.PRIVATE ->
                        return FacebookPageOutcome.Failed(FacebookFailureKind.LOGIN_WALL_OR_PRIVATE)
                    TerminalFacebookState.NONE -> {
                        val outcome = facebookPageOutcome(result.html, videoId)
                        if (outcome is FacebookPageOutcome.Resolved) return outcome
                        if (outcome is FacebookPageOutcome.Failed) {
                            if (outcome.kind == FacebookFailureKind.LIVE_NOT_READY ||
                                outcome.kind == FacebookFailureKind.LOGIN_WALL_OR_PRIVATE
                            ) {
                                return outcome
                            }
                            noteFailure(outcome.kind)
                        }
                    }
                }
            }
        }
    }
    return FacebookPageOutcome.Failed(lastFailure ?: FacebookFailureKind.FACEBOOK_BLOCKED)
}

// ---------------------------------------------------------------------
// فحص أحجام الخيارات (HEAD لكل خيار — حاجب، من Dispatchers.IO)
// ---------------------------------------------------------------------

/** حجم خيار واحد بـ HEAD: `Content-Length` أو -1 عند أي فشل. لا يُخترَع حجم. */
fun probeFacebookOptionSize(
    url: String,
    deadlineMs: Long = System.currentTimeMillis() + FACEBOOK_INSPECT_BUDGET_MS
): Long {
    val timeoutMs = facebookBudgetTimeoutMs(
        deadlineMs, System.currentTimeMillis(),
        FACEBOOK_SIZE_PROBE_TIMEOUT_MS
    )
    if (timeoutMs <= 0L) return -1L
    return try {
        val client = facebookBaseClient.newBuilder()
            .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .callTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .followRedirects(true)
            .build()
        val requestBuilder = Request.Builder().url(url).head()
        for ((name, value) in browserRequestHeaders()) {
            if (name != "Accept-Encoding") requestBuilder.header(name, value)
        }
        val response = client.newCall(requestBuilder.build()).execute()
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
fun probeFacebookOptionSizes(
    options: List<ResolvedMediaOption>,
    deadlineMs: Long = System.currentTimeMillis() + FACEBOOK_INSPECT_BUDGET_MS
): List<ResolvedMediaOption> = probeFacebookOptionSizes(
    options, deadlineMs, ::probeFacebookOptionSize
)

/**
 * مهمة 615: خيار DASH ينزّل مسار صوت منفصلاً ويُدمج
 * بعده، فحجمه المعروض مجموع الفيديو والصوت لا
 * الفيديو وحده. الصوت المشترك بين الخيارات يُفحص
 * مرة واحدة. فشل فحص أيٍّ منهما يجعل الحجم غير
 * معروف (-1) بدل رقم جزئي يُعرض دقيقاً. [probe]
 * درز اختبار؛ الإنتاج يمرّر فحص HEAD الحقيقي.
 */
internal fun probeFacebookOptionSizes(
    options: List<ResolvedMediaOption>,
    deadlineMs: Long,
    probe: (url: String, deadlineMs: Long) -> Long
): List<ResolvedMediaOption> {
    // v1.0.86: الفحوص متوازية لا متسلسلة — سلّم DASH
    // أربعة خيارات وصوتها كانت خمس رحلات HEAD متتابعة
    // قبل ظهور البطاقة. الروابط الفريدة تُفحص مرة واحدة
    // (الصوت المشترك ضمناً) وبالتوازي، والترتيب محفوظ.
    val urls = LinkedHashSet<String>()
    for (option in options) {
        urls.add(option.url)
        option.audioUrl?.takeIf { it.isNotBlank() }?.let { urls.add(it) }
    }
    val sizes = java.util.concurrent.ConcurrentHashMap<String, Long>()
    if (urls.isNotEmpty() && System.currentTimeMillis() < deadlineMs) {
        val pool = java.util.concurrent.Executors.newFixedThreadPool(
            minOf(6, urls.size)
        )
        try {
            val futures = urls.map { url ->
                pool.submit<Long> {
                    if (System.currentTimeMillis() >= deadlineMs) -1L
                    else probe(url, deadlineMs)
                } to url
            }
            for ((future, url) in futures) {
                sizes[url] = try {
                    future.get()
                } catch (_: Exception) {
                    -1L
                }
            }
        } finally {
            pool.shutdownNow()
        }
    }
    return options.map { option ->
        val probed = sizes[option.url] ?: -1L
        if (!option.needsAudioMux) {
            option.copy(
                sizeBytes = if (probed > 0) probed else option.sizeBytes
            )
        } else {
            val audioSize = option.audioUrl
                ?.takeIf { it.isNotBlank() }
                ?.let { sizes[it] } ?: -1L
            option.copy(
                sizeBytes = if (probed > 0 && audioSize > 0) {
                    probed + audioSize
                } else {
                    -1L
                }
            )
        }
    }
}

// ---------------------------------------------------------------------
// الصوت فقط — نسخ مسار AAC الأصلي إلى .m4a (بلا إعادة ترميز)
// ---------------------------------------------------------------------

/**
 * v1.0.24 — دمج فيديو DASH (بلا صوت) مع صوته المنفصل في
 * ملف MP4 واحد، بواجهات Android نفسها (`MediaExtractor`/
 * `MediaMuxer`) — نسخ أصلي بلا إعادة ترميز وبلا محرك خارجي.
 * يعيد true عند نجاح الدمج، وfalse عند أي فشل (بلا مسار
 * فيديو/صوت، ملف تالف، استثناء) — والمتصل يُبقي الفيديو
 * بلا صوت ويُظهر تنبيه الفصل، ولا يُسقِط التنزيل أبداً
 * بسبب الدمج. مخزن الإخراج المؤقت 1 م.ب لإطار العينة.
 */
/**
 * الجولة 29 (حزمة C) — نسبة تقدم دمج/فصل الصوت:
 * كانت مهمة خلفية بلا نسبة (حدّ موثق) رغم أن زمن
 * العيّنة الجارية ومدة المسار يعطيان نسبة حقيقية.
 * مرحلة [phaseStart]..[phaseEnd] من الكل (فيديو
 * الدمج نصفه الأول وصوته الثاني)، ومدة مجهولة
 * تعيد null فيبقى التقدم غير محدد بصدق لا نسبة
 * مخترعة. السقف دون نهاية المرحلة: 100 لا تُقال
 * إلا باكتمال المهمة نفسها.
 */
internal fun muxPhasePercent(
    sampleTimeUs: Long,
    durationUs: Long,
    phaseStart: Int,
    phaseEnd: Int
): Int? {
    if (durationUs <= 0L || phaseEnd <= phaseStart) return null
    val fraction = (sampleTimeUs.coerceIn(0L, durationUs)
        .toDouble() / durationUs)
    val percent = phaseStart +
        ((phaseEnd - phaseStart) * fraction).toInt()
    return percent.coerceIn(phaseStart, phaseEnd - 1)
}

/** مدة مسار من تنسيقه، أو 0 إن غابت/فسدت. */
private fun trackDurationUs(format: MediaFormat): Long =
    runCatching {
        if (format.containsKey(MediaFormat.KEY_DURATION)) {
            format.getLong(MediaFormat.KEY_DURATION)
        } else {
            0L
        }
    }.getOrDefault(0L).coerceAtLeast(0L)

fun muxVideoAudioToMp4(
    context: Context,
    videoUri: Uri,
    audioFile: File,
    outputFile: File,
    onProgress: ((Int) -> Unit)? = null
): Boolean {
    val videoExtractor = MediaExtractor()
    val audioExtractor = MediaExtractor()
    try {
        videoExtractor.setDataSource(context, videoUri, null)
        var videoTrack = -1
        var videoFormat: MediaFormat? = null
        for (i in 0 until videoExtractor.trackCount) {
            val format = videoExtractor.getTrackFormat(i)
            if (format.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true) {
                videoTrack = i
                videoFormat = format
                break
            }
        }
        if (videoTrack < 0 || videoFormat == null) return false
        audioExtractor.setDataSource(audioFile.absolutePath)
        var audioTrack = -1
        var audioFormat: MediaFormat? = null
        for (i in 0 until audioExtractor.trackCount) {
            val format = audioExtractor.getTrackFormat(i)
            if (format.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                audioTrack = i
                audioFormat = format
                break
            }
        }
        if (audioTrack < 0 || audioFormat == null) return false
        videoExtractor.selectTrack(videoTrack)
        audioExtractor.selectTrack(audioTrack)
        val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            val outVideoTrack = muxer.addTrack(videoFormat)
            val outAudioTrack = muxer.addTrack(audioFormat)
            muxer.start()
            val buffer = ByteBuffer.allocate(1024 * 1024)
            val info = MediaCodec.BufferInfo()
            // إبلاغ عند تغيّر النسبة فقط، لا لكل عيّنة.
            var lastPercent = -1
            fun report(percent: Int?) {
                if (percent != null && percent != lastPercent) {
                    lastPercent = percent
                    onProgress?.invoke(percent)
                }
            }
            val videoDurationUs = trackDurationUs(videoFormat)
            val audioDurationUs = trackDurationUs(audioFormat)
            while (true) {
                val size = videoExtractor.readSampleData(buffer, 0)
                if (size < 0) break
                info.offset = 0
                info.size = size
                info.presentationTimeUs = videoExtractor.sampleTime
                info.flags = videoExtractor.sampleFlags
                muxer.writeSampleData(outVideoTrack, buffer, info)
                report(
                    muxPhasePercent(
                        videoExtractor.sampleTime,
                        videoDurationUs, 0, 50
                    )
                )
                videoExtractor.advance()
            }
            while (true) {
                val size = audioExtractor.readSampleData(buffer, 0)
                if (size < 0) break
                info.offset = 0
                info.size = size
                info.presentationTimeUs = audioExtractor.sampleTime
                info.flags = audioExtractor.sampleFlags
                muxer.writeSampleData(outAudioTrack, buffer, info)
                report(
                    muxPhasePercent(
                        audioExtractor.sampleTime,
                        audioDurationUs, 50, 100
                    )
                )
                audioExtractor.advance()
            }
            muxer.stop()
        } finally {
            muxer.release()
        }
        return true
    } catch (_: Exception) {
        return false
    } finally {
        videoExtractor.release()
        audioExtractor.release()
    }
}
fun extractAacToM4a(
    context: Context,
    sourceUri: Uri,
    outputFile: File,
    onProgress: ((Int) -> Unit)? = null
): Boolean {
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
            var lastPercent = -1
            val durationUs = trackDurationUs(audioFormat)
            while (true) {
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                info.offset = 0
                info.size = size
                info.presentationTimeUs = extractor.sampleTime
                info.flags = extractor.sampleFlags
                muxer.writeSampleData(outTrack, buffer, info)
                val percent = muxPhasePercent(
                    extractor.sampleTime, durationUs, 0, 100
                )
                if (percent != null && percent != lastPercent) {
                    lastPercent = percent
                    onProgress?.invoke(percent)
                }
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
