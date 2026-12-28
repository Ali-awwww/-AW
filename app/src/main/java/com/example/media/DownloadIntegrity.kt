package com.example.media

import androidx.work.WorkInfo
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock

/**
 * الجولة 12 (حزمة B) — سلامة ملف `.part` وتنسيق الوصول
 * إليه (P0-5/P0-6 في تدقيق التحميل):
 *
 * - قفل لكل معرّف تنزيل: العامل يمسكه طوال كتابته في
 *   `.part`، فلا حذف من تحت عامل جارٍ ولا عاملان يكتبان
 *   في الملف نفسه (إيقاف ثم استئناف سريع: العامل الجديد
 *   ينتظر خروج القديم كاملاً قبل أول بايت).
 * - شاهد حذف (tombstone): حذف المستخدم أثناء عمل العامل
 *   يُسجَّل، فلا يُحفَظ ملف نهائي لتنزيل محذوف، وحذف
 *   الجزئي المؤجل لا يمسّ جزئي تنزيل جديد بالمعرّف نفسه
 *   (بدء جديد يمسح الشاهد).
 * - تحقق Content-Range والحجم النهائي وهوية الملف عند
 *   الاستئناف، وجزئي مكتمل على HTTP 416 يُعتمد مكتملاً
 *   إن طابق الحجم المعلن بدل التعليق الأبدي.
 */
object DownloadPartGuard {

    private val locks = ConcurrentHashMap<String, ReentrantLock>()
    private val deletedIds: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun lockFor(downloadId: String): ReentrantLock =
        locks.computeIfAbsent(downloadId) { ReentrantLock() }

    fun markDeleted(downloadId: String) {
        deletedIds.add(downloadId)
    }

    fun clearDeleted(downloadId: String) {
        deletedIds.remove(downloadId)
    }

    fun isDeleted(downloadId: String): Boolean = downloadId in deletedIds

    /**
     * حذف ملفات الجزئي وحالتيه ومؤقتي كتابتهما الذرية
     * (البند 3004: بقايا `.tmp` لا تبقى يتيمة بعد حذف
     * التنزيل) — يُستدعى والقفل ممسوك.
     */
    fun deletePartialFiles(partialDir: File, downloadId: String) {
        File(partialDir, "$downloadId.part").delete()
        File(partialDir, "$downloadId.segstate").delete()
        File(partialDir, "$downloadId.hlsstate").delete()
        cleanupDownloadStateTemp(File(partialDir, "$downloadId.segstate"))
        cleanupDownloadStateTemp(File(partialDir, "$downloadId.hlsstate"))
    }
}

/** ترويسة Content-Range محللة؛ `total = -1` إن كان `*`. */
data class ContentRange(val start: Long, val endInclusive: Long, val total: Long)

/**
 * تحليل `Content-Range`: صيغة `bytes <start>-<end>/<total|*>`
 * وصيغة 416 `bytes * /<total>` (تُعاد start=end=-1).
 * أي صيغة أخرى → null (لا يُوثق بها).
 */
fun parseContentRange(header: String?): ContentRange? {
    val value = header?.trim() ?: return null
    // صيغة 416: bytes */N — بلا شرطة أصلاً.
    Regex("""bytes\s+\*/(\d+)""", RegexOption.IGNORE_CASE)
        .matchEntire(value)?.let { star ->
            val total = star.groupValues[1].toLongOrNull() ?: return null
            if (total <= 0L) return null
            return ContentRange(-1L, -1L, total)
        }
    val match = Regex("""bytes\s+(\d+)-(\d+)/(\d+|\*)""", RegexOption.IGNORE_CASE)
        .matchEntire(value) ?: return null
    val (startRaw, endRaw, totalRaw) = match.destructured
    val total = if (totalRaw == "*") -1L else totalRaw.toLongOrNull() ?: return null
    val start = startRaw.toLongOrNull() ?: return null
    val end = endRaw.toLongOrNull() ?: return null
    if (end < start) return null
    if (total > 0L && end >= total) return null
    return ContentRange(start, end, total)
}

/** حكم الاستئناف الأحادي من ردّ الخادم على طلب Range. */
enum class ResumeRangeVerdict {
    /** 206 سليم يبدأ من حيث توقف الجزئي — إلحاق. */
    APPEND,

    /** 200 رغم طلب Range — الخادم أرسل الملف كاملاً، كتابة فوق الجزئي من الصفر. */
    OVERWRITE_FRESH,

    /** الجزئي مكتمل أصلاً (416 وحجمه = الحجم المعلن) — يُعتمد مكتملاً ويُحفَظ. */
    COMPLETE_ALREADY,

    /** ردّ لا يُوثق به للاستئناف — يُرمى الجزئي ويُطلب الملف من الصفر بلا Range. */
    RESTART_FRESH,

    /**
     * دفعة 5 — ردّ خطأ HTTP (403/410 وغيرهما) مع جزئي
     * قائم: الخطأ يُرمى والجزئي يبقى للاستئناف بعد
     * تجديد الترويسات/إعادة استخراج الأصل. كان يقع في
     * RESTART_FRESH فيُحذف الجزئي كله ثم يفشل الطلب
     * الجديد بـ403 نفسه — خسارة تقدم بلا أي مكسب.
     */
    KEEP_PARTIAL_ERROR
}

/**
 * قرار استئناف الملف الأحادي: لا إلحاق إلا بـ 206 يبدأ
 * بالضبط عند [existingBytes] ويطابق حجمه الكلي المعلن
 * [expectedTotalBytes] إن عُرف. 416 بجزئي يساوي الحجم
 * المعلن = مكتمل (كان يعلق في كل استئناف). غير ذلك
 * بدء نظيف بصدق بدل ملف مكرر البداية أو ملصق من ملف آخر.
 */
fun resumeRangeVerdict(
    httpCode: Int,
    contentRangeHeader: String?,
    existingBytes: Long,
    expectedTotalBytes: Long
): ResumeRangeVerdict {
    if (existingBytes <= 0L) {
        return if (httpCode == 206) {
            val range = parseContentRange(contentRangeHeader)
            if (range != null && range.start == 0L) ResumeRangeVerdict.OVERWRITE_FRESH
            else ResumeRangeVerdict.RESTART_FRESH
        } else {
            ResumeRangeVerdict.OVERWRITE_FRESH
        }
    }
    return when (httpCode) {
        200 -> ResumeRangeVerdict.OVERWRITE_FRESH
        206 -> {
            val range = parseContentRange(contentRangeHeader)
                ?: return ResumeRangeVerdict.RESTART_FRESH
            when {
                range.start != existingBytes -> ResumeRangeVerdict.RESTART_FRESH
                range.total > 0L && expectedTotalBytes > 0L &&
                    range.total != expectedTotalBytes -> ResumeRangeVerdict.RESTART_FRESH
                range.total > 0L && existingBytes >= range.total ->
                    ResumeRangeVerdict.RESTART_FRESH
                else -> ResumeRangeVerdict.APPEND
            }
        }
        416 -> {
            val range = parseContentRange(contentRangeHeader)
            if (range != null && range.total == existingBytes) {
                ResumeRangeVerdict.COMPLETE_ALREADY
            } else {
                ResumeRangeVerdict.RESTART_FRESH
            }
        }
        // دفعة 5: خطأ HTTP لا يمسّ الجزئي أبداً.
        !in 200..299 -> ResumeRangeVerdict.KEEP_PARTIAL_ERROR
        else -> ResumeRangeVerdict.RESTART_FRESH
    }
}

/**
 * تحقق ردّ جزء في التنزيل المجزّأ: 206 يبدأ عند [expectedStart]
 * بالضبط، وينتهي داخل حدود الجزء، وحجمه الكلي هو حجم
 * الملف نفسه إن أُعلن — وإلا فالأجزاء من ملف آخر.
 */
fun isValidChunkRange(
    contentRangeHeader: String?,
    expectedStart: Long,
    chunkEndInclusive: Long,
    expectedTotalBytes: Long
): Boolean {
    val range = parseContentRange(contentRangeHeader) ?: return false
    if (range.start != expectedStart) return false
    if (range.endInclusive > chunkEndInclusive) return false
    if (range.total > 0L && range.total != expectedTotalBytes) return false
    return true
}

/**
 * هوية ملف من ترويسات الخادم: ETag أولاً (بلا بادئة
 * الضعف `W/`) وإلا Last-Modified؛ "" إن لم يُعلن أيٌّ
 * منهما — عندها لا هوية تُفرض ويبقى الحجم وحده الحكم.
 * الفاصل `|` يُنقّى لأن الهوية تسكن ملف الحالة.
 */
fun downloadFileIdentity(etag: String?, lastModified: String?): String {
    val raw = etag?.trim()?.removePrefix("W/")?.trim()?.trim('"')
        ?.takeIf { it.isNotBlank() }
        ?: lastModified?.trim()?.takeIf { it.isNotBlank() }
        ?: return ""
    return raw.replace("|", "").replace("\n", "").trim()
}

/** هويتان تتطابقان إن غابت إحداهما (لا دليل اختلاف) أو تساوتا. */
fun downloadIdentitiesMatch(saved: String, current: String): Boolean =
    saved.isBlank() || current.isBlank() || saved == current

/**
 * هوية قائمة HLS: بصمة روابط المقاطع بمساراتها فقط —
 * الاستعلام (توقيع منتهٍ غالباً) يُجرَّد، فإعادة جلب
 * القائمة نفسها بتوقيع جديد تطابق، وقائمة مختلفة
 * بالعدد نفسه لا تطابق فلا تُلصق مقاطعها.
 */
fun hlsPlaylistIdentity(segmentUrls: List<String>): String {
    if (segmentUrls.isEmpty()) return ""
    val joined = segmentUrls.joinToString("\n") { url ->
        url.substringBefore('?').substringBefore('#')
    }
    val digest = MessageDigest.getInstance("SHA-256")
        .digest(joined.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }
}

/**
 * اختيار عمل إعادة الربط من أعمال الاسم الفريد الواحد:
 * إيقاف/استئناف متكرر يترك أعمالاً منتهية بجانب الجاري،
 * وأول القائمة قد يكون ملغياً قديماً. يُختار أحدث جيل
 * غير منتهٍ، وإلا أحدث جيل منتهٍ (نتيجته تُطبَّق: اكتمل
 * أثناء موت العملية فيدخل المكتبة). -1 = لا عمل أصلاً.
 */
fun selectRebindWorkIndex(statesAndGenerations: List<Pair<WorkInfo.State, Int>>): Int {
    if (statesAndGenerations.isEmpty()) return -1
    val active = statesAndGenerations.withIndex()
        .filter { !it.value.first.isFinished }
    val pool = active.ifEmpty { statesAndGenerations.withIndex().toList() }
    return pool.maxByOrNull { it.value.second }?.index ?: -1
}
