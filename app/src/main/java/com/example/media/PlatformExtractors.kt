package com.example.media

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * دعم جميع المنصات العامة (أمر علي 2026-12-12): بنية
 * مشتركة لمستخرجات المنصات الجديدة — يوتيوب وإكس
 * وتيليغرام وريديت وفيميو وديلي موشن وساوند كلاود
 * وبنترست وسناب شات وثريدز — فوق فيسبوك وإنستغرام
 * وتيك توك القائمة.
 *
 * القواعد الثابتة في كل مسار:
 * - محتوى عام فقط: لا تسجيل دخول، لا كوكيز، لا بيانات
 *   اعتماد، لا تجاوز DRM أو محتوى خاص/مدفوع.
 * - لا `Accept-Encoding` يدوياً أبداً (درس Brotli في
 *   v1.0.28): OkHttp يضيف gzip ويفكّه شفافاً.
 * - ما تعذّر يُصنَّف ويُقال بصدق، لا «لم يتم العثور» عامة.
 */

/** أنواع فشل استخراج المنصات العامة (رسائلها أدناه). */
enum class PlatformFailureKind {
    NOT_SINGLE_VIDEO,
    NO_VIDEO_FOUND,
    LOGIN_WALL_OR_PRIVATE,
    AGE_RESTRICTED,
    PAGE_STRUCTURE_CHANGED,
    NETWORK_FAILURE,
    PLATFORM_BLOCKED,
    /** بث مباشر جارٍ أو لم يبدأ — لا يُنزَّل حتى ينتهي. */
    LIVE_STREAM,
    /** رابط مقطع قصير (Clip) — معرّفه ليس معرّف فيديو. */
    CLIP_LINK,
    /** محجوب جغرافياً في بلد المستخدم (الجولة 15). */
    GEO_BLOCKED,
    /**
     * ملف Drive كبير لا يستطيع Google فحصه من الفيروسات
     * ويطلب تأكيداً صريحاً — لا نتجاوزه نيابة عن المستخدم
     * (الجولة 15، تدقيق P2: كان `confirm=t` يتجاوزه صامتاً).
     */
    VIRUS_SCAN_CONFIRMATION,
    /**
     * ملف أكبر مما يعرضه تضمين المنصة العام (Telegram
     * «Media is too big») — إعادة المحاولة لا تنفع،
     * والحل فتحه في تطبيق المنصة (الجولة 16).
     */
    MEDIA_TOO_BIG,
    /**
     * الرابط ملف/صورة ليس فيديو ولا صوتاً (PDF في Drive،
     * صورة Imgur) — لا «قد يكون محذوفاً» كذباً (الجولة 16).
     */
    NOT_MEDIA_FILE
}

/** رسالة الفشل العربية الدقيقة باسم المنصة. */
fun platformFailureMessage(platformName: String, kind: PlatformFailureKind): String =
    when (kind) {
        PlatformFailureKind.NOT_SINGLE_VIDEO ->
            "الرابط ليس فيديو واحداً على $platformName — الصق رابط الفيديو نفسه"
        PlatformFailureKind.NO_VIDEO_FOUND ->
            "لم أجد فيديو في هذا الرابط على $platformName — قد يكون محذوفاً أو غير متاح"
        PlatformFailureKind.LOGIN_WALL_OR_PRIVATE ->
            "هذا المحتوى خاص أو يحتاج تسجيل دخول في $platformName — التطبيق لا يطلب كلمة مرورك أبداً"
        PlatformFailureKind.AGE_RESTRICTED ->
            "هذا الفيديو مقيّد بالعمر في $platformName ويحتاج تسجيل دخول — لا يُنزَّل هنا"
        PlatformFailureKind.PAGE_STRUCTURE_CHANGED ->
            "غيّر $platformName شكل صفحته — أعد فحص الرابط بعد تحديث التطبيق"
        PlatformFailureKind.NETWORK_FAILURE ->
            "تعذّر الاتصال بـ$platformName — تحقق من الإنترنت ثم أعد المحاولة"
        PlatformFailureKind.PLATFORM_BLOCKED ->
            "رفض $platformName الطلب مؤقتاً — أعد المحاولة بعد قليل أو افتح الرابط في متصفح التطبيق"
        PlatformFailureKind.LIVE_STREAM ->
            "هذا بث مباشر على $platformName — لا يُنزَّل أثناء البث. أعد فحص الرابط بعد انتهاء البث وتحوّله إلى فيديو"
        PlatformFailureKind.CLIP_LINK ->
            "هذا رابط مقطع قصير (Clip) من فيديو على $platformName — الصق رابط الفيديو الأصلي نفسه لتنزيله"
        PlatformFailureKind.GEO_BLOCKED ->
            "هذا الفيديو محجوب جغرافياً في بلدك على $platformName — لا يمكن تنزيله من هنا"
        PlatformFailureKind.MEDIA_TOO_BIG ->
            "هذا الملف أكبر مما يعرضه $platformName في صفحته العامة، فلا يمكن تنزيله من هنا — افتح الرابط في تطبيق $platformName نفسه لتنزيله"
        PlatformFailureKind.NOT_MEDIA_FILE ->
            "هذا الرابط على $platformName ليس ملف فيديو أو صوت — الصق رابط فيديو أو مقطع صوتي"
        PlatformFailureKind.VIRUS_SCAN_CONFIRMATION ->
            "هذا الملف كبير ولا يستطيع Google Drive فحصه من الفيروسات، ويطلب تأكيداً صريحاً قبل التنزيل — التطبيق لا يتجاوز هذا التحذير نيابة عنك. افتح الرابط في متصفح التطبيق واقرأ تحذير Google ثم نزّله بنفسك إن وثقت بمصدره"
    }

/** هل يعرض فحص إعادة المحاولة بعد هذا الفشل؟ (شبكة/رفض فقط). */
fun platformFailureShowsRecheck(kind: PlatformFailureKind): Boolean = when (kind) {
    PlatformFailureKind.NETWORK_FAILURE,
    PlatformFailureKind.PLATFORM_BLOCKED,
    // البث ينتهي فيصير فيديو — إعادة الفحص لها معنى.
    PlatformFailureKind.LIVE_STREAM -> true
    else -> false
}

/**
 * الجولة 15 (تدقيق P2) — تثبيت تطابقات الوسائط بمعرّف
 * المنشور/الفيديو المطلوب، بنفس منطق تثبيت فيسبوك
 * (الجولة 14): صفحات المنصات تحمل محتوى مقترحاً بمفاتيح
 * الوسائط نفسها، وأول تطابق قد يكون لمقترح لا للمطلوب
 * فيُنزَّل فيديو آخر صامتاً.
 *
 * مالك التطابق = أقرب علامة معرّف حوله (السابقة أولاً
 * حتى [precedingWindow] حرفاً — كائن المنشور الواحد — أو
 * اللاحقة حتى [followingWindow]). الاختيار: المملوك
 * للمطلوب إن وُجد؛ وإلا غير المملوك لأحد (شكل صفحة بلا
 * علامات — السلوك القديم فلا ينكسر استخراج يعمل)؛
 * والمملوك لغير المطلوب وحده يُستبعد كله فيفشل الاستخراج
 * بصدق بدل تنزيل محتوى آخر. بلا معرّف مطلوب أو بلا
 * علامات أصلاً كل التطابقات كما كانت — عندها التحقق غير
 * ممكن ويُوثَّق كحدّ صادق لا يُدَّعى.
 */
internal fun pinMatchesToOwner(
    matches: List<MatchResult>,
    markers: List<Pair<Int, String>>,
    wantedId: String?,
    precedingWindow: Int = 6000,
    followingWindow: Int = 1500
): List<MatchResult> {
    if (wantedId.isNullOrBlank() || matches.isEmpty() || markers.isEmpty()) {
        return matches
    }
    fun ownerOf(match: MatchResult): String? {
        val pos = match.range.first
        var preceding: Pair<Int, String>? = null
        var following: Pair<Int, String>? = null
        for ((markerPos, markerId) in markers) {
            if (markerPos <= pos && pos - markerPos <= precedingWindow) {
                val distance = pos - markerPos
                if (preceding == null || distance < preceding.first) {
                    preceding = distance to markerId
                }
            } else if (markerPos > pos && markerPos - pos <= followingWindow) {
                val distance = markerPos - pos
                if (following == null || distance < following.first) {
                    following = distance to markerId
                }
            }
        }
        return (preceding ?: following)?.second
    }
    val owned = matches.filter { ownerOf(it) == wantedId }
    if (owned.isNotEmpty()) return owned
    return matches.filter { ownerOf(it) == null }
}

/**
 * الجولة 16 — درجة من ارتفاع/بعد أقصر مقاس فعلاً:
 * مجهول (≤0) = UNKNOWN «الملف الأصلي» لا SD مدّعاة،
 * وأقل من 340 = SD مقاسة لا P360 مدّعاة. كانت نسخ
 * مكررة في كل مستخرج تدّعي SD عند الجهل وP360 لأي
 * ارتفاع صغير.
 */
internal fun qualityForMeasuredHeight(height: Int): FacebookVideoQuality =
    when {
        height >= 1000 -> FacebookVideoQuality.P1080
        height >= 700 -> FacebookVideoQuality.P720
        height >= 460 -> FacebookVideoQuality.P480
        height >= 340 -> FacebookVideoQuality.P360
        height > 0 -> FacebookVideoQuality.SD
        else -> FacebookVideoQuality.UNKNOWN
    }

/** أبعاد مقاسة فعلية لوسيط واحد (كلاهما > 0 دائماً). */
internal data class MeasuredDimensions(val width: Int, val height: Int)

/** درجة الجودة من البعد الأقصر المقاس؛ بلا أبعاد UNKNOWN بصدق. */
internal fun qualityForMeasuredDimensions(
    dimensions: MeasuredDimensions?
): FacebookVideoQuality =
    if (dimensions == null) {
        FacebookVideoQuality.UNKNOWN
    } else {
        qualityForMeasuredHeight(minOf(dimensions.width, dimensions.height))
    }

private fun saneDimension(value: Int): Boolean = value in 16..16384

/**
 * الجولة 18 (حزمة A) — أبعاد الوسيط من بيانات الاستخراج
 * نفسها لا من og:video وحده (أبعاد الصفحة قد تغيب، وفي
 * كاروسيل تصف المنشور كله لا كل وسيط): نبحث عن زوج
 * width/height بصيغ المنصة حول تطابق رابط الوسيط.
 * بنية إنستغرام/تيك توك تضع الأبعاد قبل رابط الوسيط في
 * كائنه، فنفضّل أقرب زوج سابق ضمن [beforeWindow] حرفاً
 * حتى لا نسرق أبعاد وسيط مقترح لاحق، ولا نلجأ لزوج لاحق
 * ضمن [afterWindow] إلا عند غياب السابق. غياب الزوجين
 * = null فيسقط الخيار لدرجة UNKNOWN بصدق — لا HD/SD
 * مدّعاة ولا أبعاد مخترعة. كل نمط مع فهرسَي مجموعتَي
 * العرض والارتفاع فيه.
 */
internal fun measuredDimensionsNear(
    html: String,
    anchorStart: Int,
    anchorEnd: Int,
    patterns: List<Triple<Regex, Int, Int>>,
    beforeWindow: Int = 3000,
    afterWindow: Int = 800,
    regionStart: Int = 0,
    regionEnd: Int = Int.MAX_VALUE
): MeasuredDimensions? {
    var bestBefore: Pair<Int, MeasuredDimensions>? = null
    var bestAfter: Pair<Int, MeasuredDimensions>? = null
    for ((regex, widthGroup, heightGroup) in patterns) {
        for (match in regex.findAll(html)) {
            val width = match.groupValues.getOrNull(widthGroup)
                ?.toIntOrNull() ?: continue
            val height = match.groupValues.getOrNull(heightGroup)
                ?.toIntOrNull() ?: continue
            if (!saneDimension(width) || !saneDimension(height)) continue
            // حدود المنطقة: لا أبعاد من وسيط سابق/لاحق
            // (كاروسيل) ولا من فيديو مقترح قبل علامة المالك.
            if (match.range.first < regionStart ||
                match.range.last > regionEnd
            ) continue
            val dimensions = MeasuredDimensions(width, height)
            when {
                match.range.last < anchorStart -> {
                    val distance = anchorStart - match.range.last
                    if (distance <= beforeWindow &&
                        (bestBefore == null || distance < bestBefore.first)
                    ) {
                        bestBefore = distance to dimensions
                    }
                }
                match.range.first > anchorEnd -> {
                    val distance = match.range.first - anchorEnd
                    if (distance <= afterWindow &&
                        (bestAfter == null || distance < bestAfter.first)
                    ) {
                        bestAfter = distance to dimensions
                    }
                }
                else -> return dimensions
            }
        }
    }
    return bestBefore?.second ?: bestAfter?.second
}

/**
 * أبعاد og:video على مستوى الصفحة — احتياط للوسيط
 * الوحيد فقط (تصف المنشور/الفيديو الرئيسي، لا كل
 * وسيط في كاروسيل). ناقصة أو غير سليمة = null.
 */
internal fun ogVideoDimensions(html: String): MeasuredDimensions? {
    val width = extractOgMeta(html, "video:width")?.toIntOrNull() ?: return null
    val height = extractOgMeta(html, "video:height")?.toIntOrNull() ?: return null
    if (!saneDimension(width) || !saneDimension(height)) return null
    return MeasuredDimensions(width, height)
}

/**
 * نتيجة استخراج منصة عامة: خيارات مع العنوان واسم
 * القناة/الحساب والغلاف (يخدمان «مجلد الشخص»)، أو
 * فشل مصنَّف.
 */
sealed class PlatformMediaOutcome {
    data class Resolved(
        val options: List<ResolvedMediaOption>,
        val title: String?,
        val author: String? = null,
        val thumbnailUrl: String? = null
    ) : PlatformMediaOutcome()

    data class Failed(val kind: PlatformFailureKind) : PlatformMediaOutcome()
}

internal const val PLATFORM_FETCH_TIMEOUT_MS: Long = 12_000
internal const val PLATFORM_BODY_CAP_BYTES: Int = 4 * 1024 * 1024

/**
 * الجولة 25 (حزمة B) — عميل OkHttp مشترك واحد لكل جلب
 * المنصات بدل عميل جديد عند كل جلب: مجمّع الاتصالات
 * وخيوط المرسِل تُشارَك فلا تُفتح اتصالات TLS جديدة لكل
 * فحص/استخراج/فحص حجم على المضيف نفسه. السلوك كما كان
 * حرفياً: المهلات وإعادة التوجيه نفسها، وبلا أي معترض
 * يضيف `Accept-Encoding` يدوياً (درس Brotli — OkHttp
 * يضيف gzip ويفكّه شفافاً ما دامت الترويسة غائبة من
 * الطلب)، وبلا مخزن كوكيز (`CookieJar.NO_COOKIES`
 * الافتراضي) فلا تُحفظ كوكيز ردّ ولا تُرسَل لطلب لاحق
 * على أي نطاق — كوكيز فيسبوك اليدوية تبقى في عميل
 * فيسبوك الخاص وبوابة مضيفه، ولا تمرّ من هنا أبداً.
 * التهيئة كسولة متزامنة: نسخة واحدة آمنة للخيوط.
 */
private val sharedPlatformHttpClient: OkHttpClient by lazy(
    LazyThreadSafetyMode.SYNCHRONIZED
) {
    OkHttpClient.Builder()
        .connectTimeout(PLATFORM_FETCH_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .readTimeout(PLATFORM_FETCH_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .callTimeout(PLATFORM_FETCH_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .followRedirects(true)
        .build()
}

/** العميل المشترك نفسه دائماً — لا عميل جديد لكل جلب. */
internal fun platformHttpClient(): OkHttpClient =
    sharedPlatformHttpClient

/** نتيجة جلب خام: جسم نصي مع حالة HTTP، أو فشل شبكة. */
internal sealed class PlatformFetch {
    data class Body(val code: Int, val text: String) : PlatformFetch()
    object NetworkError : PlatformFetch()
}

/**
 * جلب GET بترويسات متصفح (بلا Accept-Encoding يدوي —
 * درس Brotli). الترويسات الإضافية فوق الافتراضية.
 */
internal fun fetchPlatformPage(
    url: String,
    extraHeaders: Map<String, String> = emptyMap()
): PlatformFetch {
    return try {
        val builder = Request.Builder().url(url)
        for ((name, value) in browserRequestHeaders()) builder.header(name, value)
        for ((name, value) in extraHeaders) builder.header(name, value)
        val response = platformHttpClient().newCall(builder.get().build()).execute()
        try {
            val stream = response.body?.byteStream()
            val text = if (stream == null) "" else
                String(stream.use { readCappedBytes(it, PLATFORM_BODY_CAP_BYTES) }, Charsets.UTF_8)
            PlatformFetch.Body(response.code, text)
        } finally {
            response.close()
        }
    } catch (_: Exception) {
        PlatformFetch.NetworkError
    }
}

/**
 * الجولة 14 — حجم ملف بعيد فعلي بفحص Range ببايت واحد:
 * الحجم الكلي من `Content-Range` عند 206، أو
 * `Content-Length` عند 200. أي فشل → -1 (مجهول بصدق،
 * لا تقدير يُعرض كفعلي). بلا Accept-Encoding يدوي.
 */
/**
 * حجم من ردّ فحص Range — درز نقي للاختبار. الجولة 19
 * (حزمة B): ردّ HTML (صفحة حجب/خطأ بـ200 أو 206) طوله
 * ليس حجم الملف — قبوله كان يعيد كسر Bandcamp نفسه
 * (حجم غير فعلي يُحفظ totalBytes فيكسر مطابقة
 * الاستئناف). HTML = مجهول بصدق (-1).
 */
internal fun remoteProbeSizeBytes(
    code: Int,
    contentType: String?,
    contentRange: String?,
    contentLength: String?
): Long {
    val type = contentType?.substringBefore(';')?.trim()?.lowercase()
        .orEmpty()
    if (type.startsWith("text/html")) return -1L
    return when (code) {
        206 -> driveTotalSizeFromContentRange(contentRange)
        in 200..299 -> contentLength?.toLongOrNull()
            ?.takeIf { it > 0 } ?: -1L
        else -> -1L
    }
}

/**
 * الجولة 23 (حزمة B) — مرجع (Referer) لروابط وسائط
 * منصات تحجب الربط الساخن: مثبت حياً أن `i.imgur.com`
 * بلا Referer يردّ HTML ‏(5590 بايت) بدل mp4، وبـ
 * `Referer: https://imgur.com/` يردّ الملف نفسه بـ206 —
 * فتنزيل Imgur كان يجلب صفحة HTML لا الفيديو. القائمة
 * بمضيف الوسائط نفسه لا برابط الصفحة، فيعمل الاستئناف
 * ولو غاب الأصل. null لغيرها: لا Referer مخترع.
 */
fun mediaRefererForUrl(url: String): String? {
    val host = extractUrlHost(url) ?: return null
    return when {
        host == "i.imgur.com" -> "https://imgur.com/"
        host.endsWith(".tiktok.com") || host.contains("tiktokcdn") ->
            "https://www.tiktok.com/"
        host.endsWith(".rumble.cloud") || host.endsWith(".rumble.com") ->
            "https://rumble.com/"
        host.endsWith(".dailymotion.com") || host.endsWith(".dmcdn.net") ->
            "https://www.dailymotion.com/"
        // الجولة 29 (حزمة B): CDN Bilibili يردّ 403 بلا
        // مرجع و206 به (مثبت حياً)؛ مرآة akamaized
        // العامة تُقيَّد بمسار upgcxcode الخاص به.
        host.endsWith(".bilivideo.com") ||
            (host.endsWith(".akamaized.net") &&
                extractUrlPath(url).contains("/upgcxcode/")) ->
            "https://www.bilibili.com/"
        else -> null
    }
}

internal fun probeRemoteFileSize(url: String): Long {
    return try {
        val builder = Request.Builder().url(url)
            .header("Range", "bytes=0-0")
        for ((name, value) in browserRequestHeaders()) {
            builder.header(name, value)
        }
        mediaRefererForUrl(url)?.let { builder.header("Referer", it) }
        val response = platformHttpClient()
            .newCall(builder.get().build()).execute()
        try {
            remoteProbeSizeBytes(
                code = response.code,
                contentType = response.header("Content-Type"),
                contentRange = response.header("Content-Range"),
                contentLength = response.header("Content-Length")
            )
        } finally {
            response.close()
        }
    } catch (_: Exception) {
        -1L
    }
}

/** جلب POST JSON (واجهات Innertube وأمثالها) بلا Accept-Encoding يدوي. */
internal fun postPlatformJson(
    url: String,
    jsonBody: String,
    headers: Map<String, String>
): PlatformFetch {
    return try {
        val builder = Request.Builder().url(url)
            .post(jsonBody.toRequestBody("application/json; charset=utf-8".toMediaType()))
        for ((name, value) in headers) builder.header(name, value)
        val response = platformHttpClient().newCall(builder.build()).execute()
        try {
            val stream = response.body?.byteStream()
            val text = if (stream == null) "" else
                String(stream.use { readCappedBytes(it, PLATFORM_BODY_CAP_BYTES) }, Charsets.UTF_8)
            PlatformFetch.Body(response.code, text)
        } finally {
            response.close()
        }
    } catch (_: Exception) {
        PlatformFetch.NetworkError
    }
}

/**
 * اسم ملف المنزّل من القناة والعنوان: «القناة - العنوان»
 * فيجمعه فارز الأشخاص في مجلد صاحبه؛ بلا قناة العنوان
 * وحده؛ بلا أيهما null فيبقى اسم الرابط كما كان.
 */
fun platformDownloadTitle(author: String?, title: String?): String? {
    val cleanAuthor = author?.trim()?.takeIf { it.isNotBlank() }
    val cleanTitle = title?.trim()?.takeIf { it.isNotBlank() }
    return when {
        cleanAuthor != null && cleanTitle != null -> "$cleanAuthor - $cleanTitle"
        cleanTitle != null -> cleanTitle
        else -> cleanAuthor
    }
}

/**
 * توزيع الاستخراج على مستخرج المنصة المسجَّلة.
 * الجولة 12 (P0): إنستغرام وتيك توك داخل الموزّع أيضاً —
 * استئنافهما كان يوجَّه إليه وهو لا يحويهما فيفشل دائماً
 * بـ«لم أجد فيديو» رغم سلامة الرابط والأصل المحفوظ.
 */
fun extractGenericPlatform(platform: String, url: String): PlatformMediaOutcome =
    withFilledExpiry(when (platform) {
        "Instagram" -> instagramOutcomeToPlatform(extractInstagramMedia(url))
        "TikTok" -> tikTokOutcomeToPlatform(extractTikTokVideo(url))
        "YouTube" -> extractYouTubeVideo(url)
        "X / Twitter" -> extractTwitterVideo(url)
        "Telegram" -> extractTelegramVideo(url)
        "Reddit" -> extractRedditVideo(url)
        "Vimeo" -> extractVimeoVideo(url)
        "Dailymotion" -> extractDailymotionVideo(url)
        "SoundCloud" -> extractSoundCloudAudio(url)
        "Pinterest" -> extractPinterestVideo(url)
        "Snapchat" -> extractSnapchatVideo(url)
        "Threads" -> extractThreadsVideo(url)
        "Archive.org" -> extractArchiveOrgMedia(url)
        "Streamable" -> extractStreamableVideo(url)
        "Rumble" -> extractRumbleVideo(url)
        "OK.ru" -> extractOkRuVideo(url)
        "Imgur" -> extractImgurVideo(url)
        "Kwai" -> extractKwaiVideo(url)
        "LinkedIn" -> extractLinkedInVideo(url)
        "Bandcamp" -> extractBandcampAudio(url)
        "Google Drive" -> extractGoogleDriveMedia(url)
        "Dropbox" -> extractDropboxMedia(url)
        "Bluesky" -> extractBlueskyVideo(url)
        "Mastodon" -> extractMastodonVideo(url)
        "PeerTube" -> extractPeerTubeVideo(url)
        "Rutube" -> extractRutubeVideo(url)
        "Coub" -> extractCoubVideo(url)
        "HearThis" -> extractHearThisAudio(url)
        "BitChute" -> extractBitChuteVideo(url)
        "DTube" -> extractDTubeVideo(url)
        "VK Video" -> extractVkVideo(url)
        "Vocaroo" -> extractVocarooAudio(url)
        "iFunny" -> extractIFunnyVideo(url)
        "Tenor" -> extractTenorVideo(url)
        "Aparat" -> extractAparatVideo(url)
        "Bilibili" -> extractBilibiliVideo(url)
        "Kick" -> extractKickVideo(url)
        "Apple Podcasts" -> extractApplePodcastsEpisode(url)
        "Spreaker" -> extractSpreakerEpisode(url)
        "Podbean" -> extractPodbeanEpisode(url)
        else -> PlatformMediaOutcome.Failed(PlatformFailureKind.NO_VIDEO_FOUND)
    })

/**
 * الجولة 17 — ملء `expiresAtMs` مركزياً لأي خيار لم يملأه
 * مستخرجه: انتهاء الرابط الموقَّع يُقرأ من الرابط نفسه
 * ([extractMediaUrlExpiryMs]) فيصل إلى عنصر التنزيل
 * ويُقارَن عند الاستئناف لكل منصة، لا فيسبوك وإنستغرام
 * وتيك توك وحدها. قيمة المستخرج الصريحة لا تُستبدَل.
 */
internal fun withFilledExpiry(
    outcome: PlatformMediaOutcome
): PlatformMediaOutcome {
    if (outcome !is PlatformMediaOutcome.Resolved) return outcome
    if (outcome.options.all { it.expiresAtMs > 0L }) return outcome
    return outcome.copy(
        options = outcome.options.map { option ->
            if (option.expiresAtMs > 0L) option else option.copy(
                expiresAtMs = extractMediaUrlExpiryMs(option.url) ?: 0L
            )
        }
    )
}

/** تحويل نتيجة إنستغرام إلى نتيجة المنصات العامة (درز نقي للاستئناف). */
fun instagramOutcomeToPlatform(
    outcome: InstagramPageOutcome
): PlatformMediaOutcome = when (outcome) {
    is InstagramPageOutcome.Resolved -> PlatformMediaOutcome.Resolved(
        options = outcome.options,
        title = outcome.title,
        author = outcome.channel,
        thumbnailUrl = outcome.thumbnailUrl
    )
    is InstagramPageOutcome.Failed -> PlatformMediaOutcome.Failed(
        when (outcome.kind) {
            InstagramFailureKind.NOT_SINGLE_MEDIA ->
                PlatformFailureKind.NOT_SINGLE_VIDEO
            InstagramFailureKind.NO_MEDIA_FOUND ->
                PlatformFailureKind.NO_VIDEO_FOUND
            InstagramFailureKind.LOGIN_WALL_OR_PRIVATE ->
                PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
            InstagramFailureKind.PAGE_STRUCTURE_CHANGED ->
                PlatformFailureKind.PAGE_STRUCTURE_CHANGED
            InstagramFailureKind.NETWORK_FAILURE ->
                PlatformFailureKind.NETWORK_FAILURE
            InstagramFailureKind.INSTAGRAM_BLOCKED ->
                PlatformFailureKind.PLATFORM_BLOCKED
        }
    )
}

/** تحويل نتيجة تيك توك إلى نتيجة المنصات العامة (درز نقي للاستئناف). */
fun tikTokOutcomeToPlatform(
    outcome: TikTokPageOutcome
): PlatformMediaOutcome = when (outcome) {
    is TikTokPageOutcome.Resolved -> PlatformMediaOutcome.Resolved(
        options = outcome.options,
        title = outcome.title,
        author = outcome.channel,
        thumbnailUrl = outcome.thumbnailUrl
    )
    is TikTokPageOutcome.Failed -> PlatformMediaOutcome.Failed(
        when (outcome.kind) {
            TikTokFailureKind.NOT_SINGLE_VIDEO ->
                PlatformFailureKind.NOT_SINGLE_VIDEO
            TikTokFailureKind.NO_VIDEO_FOUND ->
                PlatformFailureKind.NO_VIDEO_FOUND
            TikTokFailureKind.LOGIN_WALL_OR_PRIVATE ->
                PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
            TikTokFailureKind.PAGE_STRUCTURE_CHANGED ->
                PlatformFailureKind.PAGE_STRUCTURE_CHANGED
            TikTokFailureKind.NETWORK_FAILURE ->
                PlatformFailureKind.NETWORK_FAILURE
            TikTokFailureKind.TIKTOK_BLOCKED ->
                PlatformFailureKind.PLATFORM_BLOCKED
        }
    )
}
