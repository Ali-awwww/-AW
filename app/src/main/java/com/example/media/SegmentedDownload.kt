package com.example.media

/**
 * الجولة المستمرة 2 (2026-12-12) — منطق نقي لتعدد
 * الاتصالات والاستئناف الجزئي، قابل للاختبار بلا عامل:
 *
 * - ملف مباشر كبير يدعم خادمه Range يُقسَّم إلى أجزاء
 *   تُنزَّل باتصالات متوازية في ملف .part واحد، وتقدّم
 *   كل جزء يُحفَظ في ملف حالة جانبي فيستأنف من حيث
 *   توقف كل جزء لا من الصفر.
 * - HLS: تقدّم المقاطع المكتملة يُحفَظ جانبياً، فالاستئناف
 *   يكمل من المقطع التالي إن طابقت القائمة والبايتات،
 *   وإلا يبدأ من جديد بصدق (روابط المقاطع قد تنتهي).
 */

data class DownloadChunk(val index: Int, val start: Long, val endInclusive: Long) {
    val length: Long get() = endInclusive - start + 1
}

/** حدّ تفعيل تعدد الاتصالات: أصغر من هذا لا يستحق التقسيم. */
const val SEGMENTED_MIN_BYTES: Long = 8L * 1024 * 1024
const val SEGMENTED_CONNECTIONS: Int = 4

/**
 * تقسيم [totalBytes] إلى [connections] أجزاء متجاورة
 * تغطي الملف كاملاً بلا فجوات ولا تداخل. ملف أصغر من
 * الحد أو حجم مجهول → جزء واحد (المسار الأحادي القائم).
 */
fun planDownloadChunks(
    totalBytes: Long,
    connections: Int = SEGMENTED_CONNECTIONS,
    minBytes: Long = SEGMENTED_MIN_BYTES
): List<DownloadChunk> {
    if (totalBytes < minBytes || connections <= 1) {
        return listOf(DownloadChunk(0, 0L, maxOf(0L, totalBytes - 1)))
    }
    val count = connections.coerceAtMost(8)
    val base = totalBytes / count
    val chunks = mutableListOf<DownloadChunk>()
    var start = 0L
    for (i in 0 until count) {
        val end = if (i == count - 1) totalBytes - 1 else start + base - 1
        chunks += DownloadChunk(i, start, end)
        start = end + 1
    }
    return chunks
}

/**
 * حالة أجزاء محفوظة: حجم كلي + بايتات مكتملة لكل جزء +
 * هوية الملف (ETag/Last-Modified، الجولة 12 حزمة B) —
 * ملف آخر بالحجم نفسه لا يكمل على أجزاء غريبة. الصيغة
 * v2 تحمل الهوية؛ v1 القديمة تُقرأ بهوية فارغة (لا دليل
 * اختلاف، فيبقى الحجم الحكم كما كان لمرة واحدة).
 */
data class SegmentedState(
    val totalBytes: Long,
    val downloadedPerChunk: List<Long>,
    val identity: String = ""
) {

    fun encode(): String =
        "v2|$totalBytes|$identity|${downloadedPerChunk.joinToString(",")}"

    val downloadedTotal: Long get() = downloadedPerChunk.sum()

    companion object {
        fun decode(text: String?): SegmentedState? {
            if (text.isNullOrBlank()) return null
            val parts = text.trim().split("|")
            val (totalRaw, identity, perRaw) = when {
                parts.size == 3 && parts[0] == "v1" -> Triple(parts[1], "", parts[2])
                parts.size == 4 && parts[0] == "v2" -> Triple(parts[1], parts[2], parts[3])
                else -> return null
            }
            val total = totalRaw.toLongOrNull() ?: return null
            if (total <= 0) return null
            val per = perRaw.split(",").map { it.toLongOrNull() ?: return null }
            if (per.isEmpty() || per.any { it < 0 }) return null
            return SegmentedState(total, per, identity)
        }
    }
}

/**
 * قرار استئناف الأجزاء: الحالة صالحة فقط إن طابق الحجم
 * الكلي الحالي وعدد الأجزاء المخطط، وكل تقدّم ضمن طول
 * جزئه. غير ذلك → null (بدء نظيف، لا ملف ملوث).
 */
fun resumableSegmentedState(
    saved: SegmentedState?,
    totalBytes: Long,
    chunks: List<DownloadChunk>,
    currentIdentity: String = ""
): SegmentedState? {
    if (saved == null) return null
    if (saved.totalBytes != totalBytes) return null
    // هوية مختلفة معروفة الطرفين = ملف آخر ولو تساوى الحجم.
    if (!downloadIdentitiesMatch(saved.identity, currentIdentity)) return null
    if (saved.downloadedPerChunk.size != chunks.size) return null
    for ((chunk, done) in chunks.zip(saved.downloadedPerChunk)) {
        if (done > chunk.length) return null
    }
    return saved
}

/**
 * حالة HLS محفوظة: عدد المقاطع الكلي والمكتمل وبايتات
 * الجزئي + هوية القائمة (بصمة مسارات المقاطع، الجولة 12
 * حزمة B) — قائمة مختلفة بالعدد والبايتات نفسيهما لا
 * تُلصق مقاطعها. الصيغة hls2 تحمل الهوية؛ hls1 القديمة
 * تُقرأ بهوية فارغة كما في حالة الأجزاء.
 */
data class HlsResumeState(
    val segmentCount: Int,
    val completedSegments: Int,
    val partBytes: Long,
    val identity: String = ""
) {
    fun encode(): String = "hls2|$segmentCount|$completedSegments|$partBytes|$identity"

    companion object {
        fun decode(text: String?): HlsResumeState? {
            if (text.isNullOrBlank()) return null
            val parts = text.trim().split("|")
            val identity = when {
                parts.size == 4 && parts[0] == "hls1" -> ""
                parts.size == 5 && parts[0] == "hls2" -> parts[4]
                else -> return null
            }
            val count = parts[1].toIntOrNull() ?: return null
            val done = parts[2].toIntOrNull() ?: return null
            val bytes = parts[3].toLongOrNull() ?: return null
            if (count <= 0 || done < 0 || done > count || bytes < 0) return null
            return HlsResumeState(count, done, bytes, identity)
        }
    }
}

/**
 * قرار استئناف HLS: يكمل من المقطع التالي فقط إن طابق
 * عدد مقاطع القائمة الجديدة وطول ملف .part الفعلي
 * البايتات المسجلة — أي اختلاف يعني قائمة مختلفة أو
 * ملفاً مبتوراً، فيبدأ من جديد بدل لصق مقاطع غريبة.
 * يعيد عدد المقاطع المكتملة الصالحة (0 = بدء جديد).
 */
fun hlsResumeFromSegment(
    saved: HlsResumeState?,
    currentSegmentCount: Int,
    actualPartBytes: Long,
    currentIdentity: String = ""
): Int {
    if (saved == null) return 0
    if (saved.segmentCount != currentSegmentCount) return 0
    if (saved.partBytes != actualPartBytes) return 0
    if (!downloadIdentitiesMatch(saved.identity, currentIdentity)) return 0
    if (saved.completedSegments <= 0) return 0
    return saved.completedSegments
}
