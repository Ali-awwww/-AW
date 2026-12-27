package com.example.media

import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * الجولة 9 — سرعة فحص الرابط (ملاحظة علي 2026-12-12
 * 19:50: «الفحص ياخذ وقتا كبيرا» على شبكته الضعيفة).
 * كان الفحص سلسلة طلبات متتابعة: حلّ إعادة توجيه HEAD،
 * ثم الاستخراج، ثم HEAD أخير على رابط الخيار الافتراضي —
 * ثلاث رحلات شبكة على الأقل قبل ظهور البطاقة. القياس
 * الحي على رابط Shorts من لقطة علي: HEAD التوجيه 0.84ث
 * وInnertube ‏0.83ث هنا، وكل رحلة تتضاعف على شبكته.
 * الإصلاح: رابط قانوني لمنصة مسجَّلة يُستخرَج مباشرة بلا
 * حلّ توجيه، وبطاقة الخيارات المحلولة تُبنى من بيانات
 * الاستخراج بلا HEAD أخير، ونتيجة الفحص تُخزَّن مؤقتاً
 * فيعود اللصق الثاني فورياً.
 */

/**
 * هل يُتخطى حلّ إعادة التوجيه؟ نعم إن كان الرابط أصلاً
 * قانونياً لمنصة مسجَّلة (فيديو واحد معروف الشكل) — الحلّ
 * لا يضيف شيئاً إلا رحلة شبكة. روابط المشاركة المبهمة
 * وغير القانونية تبقى تُحلّ كما كانت.
 */
fun shouldSkipRedirectResolve(platform: String?, url: String): Boolean {
    if (platform == null || !hasRegisteredExtractor(platform)) return false
    if (isShareLinkUrl(url)) return false
    return isCanonicalVideoUrl(platform, url)
}

/** ذاكرة نتائج فحص مؤقتة: رابط ← نتيجة ووقتها. */
class InspectionCache(
    private val ttlMs: Long = 5 * 60_000L,
    private val maxEntries: Int = 20
) {
    private val entries =
        LinkedHashMap<String, Pair<Long, LinkInspectionResult>>()

    @Synchronized
    fun get(url: String, nowMs: Long): LinkInspectionResult? {
        val (at, result) = entries[url] ?: return null
        if (nowMs - at > ttlMs) {
            entries.remove(url)
            return null
        }
        return result
    }

    @Synchronized
    fun put(url: String, result: LinkInspectionResult, nowMs: Long) {
        // لا تُخزَّن نتائج الرفض/الفشل: إعادة الفحص يجب أن
        // تجرّب الشبكة من جديد بصدق.
        if (result.isSupportedPlatformPage || result.errorNote != null) return
        entries.remove(url)
        entries[url] = nowMs to result
        while (entries.size > maxEntries) {
            entries.remove(entries.keys.first())
        }
    }

    /**
     * الجولة 13 (تدقيق P1): النتيجة تُخزَّن بكل مفاتيحها —
     * الملصوق والمحلول والأصل — فاللصق الثاني لأيٍّ منها
     * يصيب الذاكرة (كان مفتاح الأصل وحده فلا يصيبها
     * الملصوق أبداً).
     */
    @Synchronized
    fun putAll(
        urls: Collection<String>,
        result: LinkInspectionResult,
        nowMs: Long
    ) {
        for (url in urls) {
            if (url.isNotBlank()) put(url, result, nowMs)
        }
    }

    /**
     * الجولة 13 (تدقيق P1): «إعادة فحص» تُخلي الذاكرة
     * فعلاً — كانت تعيد اللصق نفسه فتصيب النتيجة القديمة
     * بلا أي شبكة وتبدو ميتة.
     */
    @Synchronized
    fun remove(urls: Collection<String>) {
        for (url in urls) {
            entries.remove(url)
            entries.remove(url.trim())
        }
    }
}

/** قرار استئناف منصة عامة بعد إعادة الاستخراج. */
sealed interface GenericResumeChoice {
    /** الملف نفسه (تطابق وحيد لا لبس فيه): يُحفَظ الجزئي ويُستأنَف. */
    data class SameFile(val option: ResolvedMediaOption) : GenericResumeChoice
    /** ملف مختلف أو ملتبس: بدء من الصفر بتنبيه صادق. */
    data class Restart(val option: ResolvedMediaOption) : GenericResumeChoice
}

/**
 * البند 1273 — مرشح الحجم المطابق الوحيد لا لبس فيه:
 * تطابق الحجم وحده كان دليل «الملف نفسه» فيُركَّب
 * جزئي درجة على بايتات درجة أخرى تساوت معها حجماً
 * فيفسد الملف. الآن SameFile فقط إن وُجد مرشح واحد
 * بالحجم الأصلي (تكرار الرابط نفسه مرشح واحد — بايتاته
 * نفسها مهما اختلفت تسميته)؛ تعدد روابط بالحجم نفسه
 * (درجتان متساويتان) التباس لا دليل، فيعيد null
 * ويبدأ المستدعي من الصفر بتنبيه صادق. درز نقي.
 */
fun uniqueSameSizeResumeOption(
    options: List<ResolvedMediaOption>,
    totalBytes: Long
): ResolvedMediaOption? {
    if (totalBytes <= 0L) return null
    return options
        .filter { it.sizeBytes == totalBytes }
        .distinctBy { it.url }
        .singleOrNull()
}

/**
 * الجولة 9 (لقطة علي 2026-12-12 19:58): استئناف يوتيوب
 * كان يحذف الجزئي دائماً ويبدأ من الصفر مع رسالة «تغيّر
 * رابط الفيديو» حتى لو كان الملف نفسه — الرابط الموقّع
 * يتغيّر كل استخراج بطبيعته، لا الملف. الآن: خيار وحيد
 * بحجم مطابق لحجم التنزيل الأصلي = الملف نفسه
 * فيُستأنَف من الجزئي بـ Range؛ وإعادة من الصفر عند
 * اختلاف الحجم أو غياب دليل المطابقة أو التباسه
 * (البند 1273: درجتان بالحجم نفسه لا يُركَّب جزئي
 * إحداهما على الأخرى).
 */
fun genericResumeChoice(
    options: List<ResolvedMediaOption>,
    totalBytes: Long,
    bytesDownloaded: Long
): GenericResumeChoice? {
    if (options.isEmpty()) return null
    if (bytesDownloaded <= 0L) {
        val chosen = selectDefaultQualityOption(options) ?: options.first()
        return GenericResumeChoice.SameFile(chosen)
    }
    val sameSize = uniqueSameSizeResumeOption(options, totalBytes)
    if (sameSize != null) return GenericResumeChoice.SameFile(sameSize)
    val chosen = selectDefaultQualityOption(options) ?: options.first()
    return GenericResumeChoice.Restart(chosen)
}

/**
 * الجولة 9 — إصلاح أمني: كوكيز جلسة فيسبوك تُجمَع
 * وتُرسَل لنطاقات فيسبوك عبر https فقط. قبل الإصلاح كان
 * الالتقاط من أي صفحة https في المتصفح الداخلي ثم
 * إرسالها مع استخراج فيسبوك، وكان الجلب يتبع التحويلات
 * تلقائياً مع Cookie يدوية فقد تعبر لنطاق آخر.
 */
fun isFacebookHostUrl(url: String): Boolean {
    if (!url.startsWith("https://", ignoreCase = true)) return false
    val host = extractUrlHost(url) ?: return false
    // الجولة 16 (حزمة C): فرع fb.com كان ميتاً ومضللاً —
    // كل مستدعٍ يقترن بـ isFacebookCookieHost التي تقصر
    // الكوكيز على facebook.com حصراً (إصلاح كونان)، فلا
    // كوكيز لـ fb.com فعلاً ولا ادّعاء عكس ذلك.
    return isHostOrSubdomain(host, "facebook.com")
}

/** هل تُرسَل كوكيز الجلسة إلى هذا الرابط؟ فيسبوك https فقط. */
fun shouldSendFacebookCookies(url: String): Boolean =
    isFacebookHostUrl(url)

/** ترويسات فحص رابط مباشر وكود رده النهائي. */
internal data class DirectProbeHeaders(
    val mimeType: String?,
    val contentLengthBytes: Long,
    val acceptRanges: Boolean,
    val contentDisposition: String?,
    val httpCode: Int
) {
    /** البند 833: ردّ نهائي غير ناجح = رابط ميت لا صالح. */
    val failed: Boolean get() = httpCode !in 200..299
}

/**
 * البند 833 — فحص HEAD لرابط مباشر مع بديل Range عند
 * رفض HEAD (405/403 أو أي ردّ غير ناجح) أو غياب
 * النوع/الحجم. الكود النهائي (بعد البديل) هو الحكم:
 * 404/410/500 بترويسات فيديو فشلٌ صريح لا نتيجة صالحة
 * تُخزَّن. درز قابل لخادم وهمي في الاختبار.
 */
internal fun probeDirectUrlHeaders(
    url: String,
    client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
): DirectProbeHeaders {
    val headResp = client.newCall(
        Request.Builder().url(url).head()
            .header("User-Agent", BROWSER_DESKTOP_UA).build()
    ).execute()
    var mime = headResp.header("Content-Type")
        ?.substringBefore(";")?.trim()
    var length = headResp.header("Content-Length")
        ?.toLongOrNull() ?: -1L
    var acceptRanges = headResp.header("Accept-Ranges")
        ?.contains("bytes", true) == true
    var disposition = headResp.header("Content-Disposition")
    var code = headResp.code
    headResp.close()

    if (code !in 200..299 || (mime == null && length <= 0)) {
        val rangeResp = client.newCall(
            Request.Builder()
                .url(url)
                .header("Range", "bytes=0-0")
                .header("User-Agent", BROWSER_DESKTOP_UA)
                .build()
        ).execute()
        mime = rangeResp.header("Content-Type")
            ?.substringBefore(";")?.trim() ?: mime
        val contentRange = rangeResp.header("Content-Range")
        val rangeTotal = contentRange?.substringAfterLast("/")
            ?.toLongOrNull()
        length = rangeTotal
            ?: rangeResp.header("Content-Length")?.toLongOrNull()
            ?: length
        acceptRanges = acceptRanges || rangeResp.code == 206 ||
            rangeResp.header("Accept-Ranges")
                ?.contains("bytes", true) == true
        disposition = disposition
            ?: rangeResp.header("Content-Disposition")
        code = rangeResp.code
        rangeResp.close()
    }
    return DirectProbeHeaders(
        mimeType = mime,
        contentLengthBytes = length,
        acceptRanges = acceptRanges,
        contentDisposition = disposition,
        httpCode = code
    )
}
