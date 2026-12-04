package com.example.media

/**
 * v1.0.16 (عيب الأيقونة/الصورة — P2 الشريحة 2) — المنطق النقي
 * لذاكرة الغلاف، بلا أي استيراد Android فيُختبر JVM:
 * تسمية ملفات الذاكرة + منتقي الإخلاء LRU.
 *
 * دورة الحياة الكاملة في `ArtworkCache.kt` (كتابة/حذف/كنس/
 * إخلاء) و`VideoThumbnail.kt` (توليد مصغّر الفيديو)؛ هنا فقط
 * القواعد النقية التي تحكمها.
 */

/** نوعا ملف الغلاف في الذاكرة — بادئة التسمية لكل منهما. */
enum class ArtworkKind {
    /** صورة مضمّنة من ملف صوتي: `art_<itemId>.jpg`. */
    EMBEDDED,

    /** مصغّر مولّد من فيديو: `vthumb_<itemId>.jpg`. */
    VIDEO_THUMB
}

/** الحد الأقصى لعدد ملفات ذاكرة الغلاف (مثبّت — لا يُغيَّر بلا سبب مسجّل). */
const val MAX_ARTWORK_CACHE_FILES = 200

/** الحد الأقصى لحجم ذاكرة الغلاف بالبايت — 50MB (مثبّت). */
const val MAX_ARTWORK_CACHE_BYTES: Long = 50L * 1024 * 1024

/** حامل بيانات نقي لملف ذاكرة واحد، يبنيه `ArtworkCache` من سرد المجلد. */
data class ArtworkCacheFile(
    val name: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long
)

/**
 * تعقيم معرّف عنصر لاسم ملف: كل حرف خارج `[A-Za-z0-9._-]`
 * يُستبدل بـ «_». يُستعمل في التسمية وفي الكنس (مقارنة
 * المعرّفات الحية بعد تعقيمها نفسها).
 */
internal fun sanitizeArtworkId(itemId: String): String =
    itemId.map { ch ->
        if (ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' ||
            ch == '.' || ch == '_' || ch == '-'
        ) {
            ch
        } else {
            '_'
        }
    }.joinToString("")

/**
 * اسم ملف الذاكرة لنوع غلاف وعنصر: `art_<id>.jpg` للصورة
 * المضمّنة، `vthumb_<id>.jpg` لمصغّر الفيديو. التعقيم يستبدل
 * كل حرف خارج `[A-Za-z0-9._-]` بـ «_» — حارس ضد اجتياز
 * المسار: الاسم الناتج لا يحوي «/» أبداً فيُستعمل كاسم مفرد
 * داخل مجلد artwork/ فقط. معرّفات هذا التطبيق أصلاً آمنة
 * (`mediastore_<audio|video>_<id>`، UUID، `tree_<hash>`،
 * `dl_<id>`)؛ التعقيم حارس لا تحويل يُعتمَد عليه لإصلاح
 * معرّف سيئ.
 */
fun artworkCacheFileName(kind: ArtworkKind, itemId: String): String {
    val prefix = when (kind) {
        ArtworkKind.EMBEDDED -> "art_"
        ArtworkKind.VIDEO_THUMB -> "vthumb_"
    }
    return "$prefix${sanitizeArtworkId(itemId)}.jpg"
}

/**
 * منتقي الإخلاء LRU النقي: يرتّب الملفات بالأقدم
 * (`lastModified` تصاعدياً) ويُخلي الأقدم أولاً حتى يتحقق
 * الشرطان معاً: العدد ≤ `maxFiles` والحجم الإجمالي ≤
 * `maxBytes`. يعيد الملفات المراد حذفها فقط — الحذف نفسه
 * في `ArtworkCache.evictArtworkIfNeeded`.
 */
fun selectArtworkEvictions(
    files: List<ArtworkCacheFile>,
    maxFiles: Int,
    maxBytes: Long
): List<ArtworkCacheFile> {
    val sorted = files.sortedBy { it.lastModifiedMs }
    var remainingCount = files.size
    var remainingBytes = files.sumOf { it.sizeBytes }
    val evicted = mutableListOf<ArtworkCacheFile>()
    for (file in sorted) {
        if (remainingCount <= maxFiles && remainingBytes <= maxBytes) break
        evicted.add(file)
        remainingCount--
        remainingBytes -= file.sizeBytes
    }
    return evicted
}
