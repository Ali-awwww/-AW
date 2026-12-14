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

/** أنواع ملفات الغلاف في الذاكرة — بادئة التسمية لكل منها. */
enum class ArtworkKind {
    /** صورة مضمّنة من ملف صوتي: `art_<itemId>.jpg`. */
    EMBEDDED,

    /** مصغّر مولّد من فيديو: `vthumb_<itemId>.jpg`. */
    VIDEO_THUMB,

    /**
     * v1.0.18 (521) — غلاف يدوي اختاره المستخدم:
     * `manual_<itemId>.jpg`. معفيّ من الإخلاء صراحةً
     * (انظر [isEvictableArtworkFile]) — اختيار المستخدم لا
     * يحذفه نظام تلقائي أبداً؛ الكنس اليتيم يغطيه (بلا
     * عنصر حي يشير إليه يُكنس)، والمسح الكلي اليدوي يمسحه
     * مع روابطه قصداً (انظر [isArtworkCacheFileUri]).
     */
    MANUAL
}

/**
 * الحد الأقصى لعدد ملفات ذاكرة الغلاف. الجولة 5: كان 200
 * فمكتبة آلاف المقاطع تطحن إعادة توليد دائمة (تمرير
 * يولّد مصغرات تُخلي أغلفة أقدم، والعودة تعيد توليدها).
 * 2000 ملف مصغّر (~10–30KB) يبقى داخل سقف الحجم 50MB
 * الذي ما زال الحارس الفعلي.
 */
const val MAX_ARTWORK_CACHE_FILES = 2000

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
 * المضمّنة، `vthumb_<id>.jpg` لمصغّر الفيديو،
 * `manual_<id>.jpg` للغلاف اليدوي (v1.0.18، 521). التعقيم يستبدل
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
        ArtworkKind.MANUAL -> "manual_"
    }
    return "$prefix${sanitizeArtworkId(itemId)}.jpg"
}

/**
 * v1.0.18 (521) — هل الرابط غلاف يدوي؟ `file://…/
 * manual_<id>.jpg` فقط. تُستعمل لإظهار «إزالة الغلاف
 * المخصص» في القائمة، ولحفظ اليدوي عند إعادة الاستيراد
 * (انظر [preserveManualArtwork]).
 */
fun isManualArtworkUri(artworkUri: String): Boolean {
    val path = artworkUri.removePrefix("file://")
    if (!artworkUri.startsWith("file://") || path == artworkUri) return false
    val name = path.substringAfterLast("/")
    return name.matches(Regex("manual_[A-Za-z0-9._-]+\\.jpg"))
}

/**
 * v1.0.17 (514/A1) — هل الرابط أحد ملفات ذاكرة الغلاف
 * الخاصة بنا؟ `file://…/art_<id>.jpg` أو `vthumb_<id>.jpg`
 * أو `manual_<id>.jpg` (v1.0.18، 521 — فالمسح الكلي يمسح
 * روابط اليدوي مع ملفاتها، بلا روابط معلّقة بعده). روابط
 * غلاف الألبوم من MediaStore
 * (`content://…/albumart/…`) وأي رابط آخر → false: لا
 * يُحكَم عليها هنا أبداً.
 */
fun isArtworkCacheFileUri(artworkUri: String): Boolean {
    val path = artworkUri.removePrefix("file://")
    if (!artworkUri.startsWith("file://") || path == artworkUri) return false
    val name = path.substringAfterLast("/")
    return name.matches(Regex("(art|vthumb|manual)_[A-Za-z0-9._-]+\\.jpg"))
}

/**
 * v1.0.18 (521) — هل ملف الذاكرة هذا قابل للإخلاء؟ التلقائي
 * فقط (`art_` / `vthumb_`)؛ اليدوي (`manual_`) معفيّ —
 * القرار الحاسم في تعارض 521 مع 514: المُخلي يحذف الأقدم
 * أولاً بلا فحص «حيّ»، فلو خضع اليدوي له لحذف اختيار
 * المستخدم صامتاً. أي اسم آخر → false أيضاً.
 */
fun isEvictableArtworkFile(fileName: String): Boolean =
    fileName.matches(Regex("(art|vthumb)_[A-Za-z0-9._-]+\\.jpg"))

/**
 * v1.0.18 (521) — معرّف العنصر من اسم ملف ذاكرة
 * (`manual_abc.jpg` / `art_abc.jpg` / `vthumb_abc.jpg` →
 * `abc`)؛ اسم لا يطابق النمط → null. تُستعمل في الكنس
 * اليتيم (فيشمل اليدوي: بلا عنصر حي يشير إليه يُكنس).
 */
fun artworkCacheFileId(fileName: String): String? {
    val match = Regex("(art|vthumb|manual)_([A-Za-z0-9._-]+)\\.jpg")
        .matchEntire(fileName) ?: return null
    return match.groupValues[2]
}

/**
 * v1.0.17 (514/A1) — هل ملف الغلاف المخزَّن مفقود؟ true
 * فقط عندما يكون الرابط ملف ذاكرة لنا (§`isArtworkCacheFileUri`)
 * والملف لم يعد موجوداً (أُخلي، كُنس، مُسح يدوياً، طهّره
 * النظام). روابط غير الذاكرة → false دائماً (لا ملف محلي
 * يُفحص لها). استدعاء واحد `File.exists()` — رخيص بما يكفي
 * لمحفّز البطاقة الكسول.
 */
fun artworkCacheFileMissing(artworkUri: String): Boolean {
    if (!isArtworkCacheFileUri(artworkUri)) return false
    val path = artworkUri.removePrefix("file://")
    return !java.io.File(path).exists()
}

/**
 * الجولة 27 (حزمة D) — هل يُطبَّق تحديث غلاف من خريطة
 * معرّفات على نسخة العنصر الحالية؟ الخريطة قد تكون
 * حُسبت قبل استعادة (جلب أغلفة استخراجي) ثم طُبّقت
 * بعدها على مكتبة مستعادة: غلاف يدوي قائم وملفه موجود
 * لا يدهسه مستخرَج أقدم منه، أما مسح الرابط ("") أو
 * غلاف فارغ/مفقود الملف فيُطبَّق كالمعتاد.
 */
internal fun artworkUpdateApplies(
    currentUri: String,
    updateUri: String,
    currentMissing: Boolean
): Boolean =
    updateUri.isBlank() ||
        currentUri.isBlank() ||
        currentMissing ||
        !isManualArtworkUri(currentUri)

/**
 * v1.0.17 (255) — درز نقي: أي ملف غلاف مجاور في قائمة
 * ملفات مجلد؟ `folder.jpg` أولاً، ثم `cover.jpg` — بلا
 * حساسية لحالة الأحرف، ويعيد الاسم الفعلي كما في القائمة
 * (محافظاً على حالته). لا شيء → null. أسماء أخرى
 * (`front.jpg`، `album.png`، `cover.jpeg`) ليست من الاسمين
 * المثبّتين فتُتجاهل.
 */
fun siblingCoverFileName(dirFileNames: List<String>): String? {
    for (wanted in listOf("folder.jpg", "cover.jpg")) {
        val found = dirFileNames.firstOrNull { it.equals(wanted, ignoreCase = true) }
        if (found != null) return found
    }
    return null
}

/**
 * منتقي الإخلاء LRU النقي: يرتّب الملفات بالأقدم
 * (`lastModified` تصاعدياً) ويُخلي الأقدم أولاً حتى يتحقق
 * الشرطان معاً: العدد ≤ `maxFiles` والحجم الإجمالي ≤
 * `maxBytes`. يعيد الملفات المراد حذفها فقط — الحذف نفسه
 * في `ArtworkCache.evictArtworkIfNeeded`.
 *
 * v1.0.18 (521): المرشّحون للإخلاء هم القابلون له فقط
 * ([isEvictableArtworkFile]) — اليدوي خارج الميزانية
 * تماماً: لا يُحذف ولا يُحسَب في العدد/الحجم، فلا يجبر
 * إخلاء ملف تلقائي إضافي.
 */
fun selectArtworkEvictions(
    files: List<ArtworkCacheFile>,
    maxFiles: Int,
    maxBytes: Long
): List<ArtworkCacheFile> {
    val candidates = files.filter { isEvictableArtworkFile(it.name) }
    val sorted = candidates.sortedBy { it.lastModifiedMs }
    var remainingCount = candidates.size
    var remainingBytes = candidates.sumOf { it.sizeBytes }
    val evicted = mutableListOf<ArtworkCacheFile>()
    for (file in sorted) {
        if (remainingCount <= maxFiles && remainingBytes <= maxBytes) break
        evicted.add(file)
        remainingCount--
        remainingBytes -= file.sizeBytes
    }
    return evicted
}

/**
 * v1.0.18 (521) — يحفظ الأغلفة اليدوية عند إعادة استيراد/
 * مزامنة مجلد: العناصر الجديدة تستبدل القديمة جملةً بمسح
 * جديد يعيد تشغيل `cacheAudioArtwork` (فيمسح رابطاً يدوياً
 * برابط مضمّن/مجاور/فارغ)؛ هنا يُعاد رابط كل عنصر كان
 * يدوياً من القائمة القديمة إلى نظيره الجديد بالمعرّف نفسه.
 * يعيد قائمة جديدة بلا تعديل للمدخلات؛ بلا يدوي في القديمة
 * يعيد الجديدة نفسها.
 */
fun preserveManualArtwork(
    oldItems: List<MediaItemData>,
    newItems: List<MediaItemData>
): List<MediaItemData> {
    val manual = oldItems.filter { isManualArtworkUri(it.artworkUri) }
    // الجولة 29 (حزمة D): المعرّف مع النوع — معرّف
    // واحد لنسختي صوت وفيديو لا يخلط وسومهما/غلافهما.
    val oldManual = manual.associateBy { it.id to it.mediaType }
    // الجولة 24 (حزمة D): مطابقة احتياطية برابط
    // الوسائط — معرّف عنصر المجلد تغيّر من hashCode
    // إلى بصمة قوية فلا يضيع غلافه اليدوي عند أول
    // مزامنة بعد الترقية.
    // الجولة 29 (حزمة D): الرابط مع النوع معاً —
    // نسختا ملف واحد صوتاً وفيديو بالرابط نفسه
    // كانت آخراهما تغطي غلاف أختها اليدوي فيعبر
    // غلاف الصوت إلى الفيديو عند تغيّر المعرّفات.
    val oldByUri = manual
        .filter { it.mediaUri.isNotBlank() }
        .associateBy { it.mediaUri to it.mediaType }
    if (oldManual.isEmpty()) return newItems
    return newItems.map { newItem ->
        val old = oldManual[newItem.id to newItem.mediaType]
            ?: oldByUri[newItem.mediaUri to newItem.mediaType]
        if (old != null) newItem.copy(artworkUri = old.artworkUri) else newItem
    }
}
