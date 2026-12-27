package com.example.media

/**
 * حدود ذاكرة صريحة (كراش LMK — قتل النظام لنفاد
 * الذاكرة 8 مرات، إصدارات 1.0.74–1.0.79): كل كاش
 * صور في العملية له سقف بايتات مكتوب هنا، لا سقف
 * عدد وحده ولا افتراضي مكتبة. مكتبة علي المرجعية
 * 670 صوتاً + 857 فيديو؛ الأرقام قبل/بعد في
 * اختبار MemoryBudgetTest.
 *
 * - كاش Coil الافتراضي 25% من heap العملية (قد
 *   يتجاوز 64MB على heap كبير) ولا يُفرَّغ عند
 *   ضغط الذاكرة؛ الآن 16MiB صريحة وتُفرَّغ في
 *   onTrimMemory (انظر AwApp).
 * - كاش مصغّرات حالات واتساب كان 90 مصغّرة بالعدد:
 *   90 × ‏(360×400×4) = 51,840,000 بايت (~49MiB)
 *   محتجزة بعمر العملية؛ الآن 8MiB بالبايتات.
 * - توليد مصغّرات الفيديو: تزامن 3 كما كان، لكن
 *   الطابور نفسه كان بلا سقف (فتح مجلد الشخص يطلب
 *   كل فيديو بلا غلاف دفعة واحدة — حتى 857
 *   كوروتين منتظرة)؛ الآن 24 منتظراً كحد أقصى
 *   والزائد يُطلب كسولاً عند عرض بطاقته.
 * - مصدر غلاف (مضمّن/مجاور/يدوي) كان يُقرأ حتى
 *   20MB ويُفكّ؛ الهدف 512px فـ 8MiB سخية جداً.
 * - بصمة غلاف dHash تحتاج 9×8 فقط؛ فكّها كان
 *   inSampleSize=4 ثابتاً فغلاف 4000×4000 يفكّ
 *   1000×1000×4 = 4MB عابرة؛ الآن أطول ضلع ≤64px.
 */

/** سقف كاش صور Coil في الذاكرة بالبايتات. */
const val COIL_MEMORY_CACHE_BYTES: Long = 16L * 1024 * 1024

/** سقف كاش مصغّرات فيديو حالات واتساب بالبايتات. */
const val WHATSAPP_THUMBNAIL_CACHE_BYTES: Long = 8L * 1024 * 1024

/** تزامن توليد مصغّرات حالات واتساب (كان بلا حد). */
const val WHATSAPP_THUMBNAIL_MAX_CONCURRENT = 2

/** أبعاد مصغّرة حالة واتساب المثبّتة. */
const val WHATSAPP_THUMBNAIL_WIDTH_PX = 360
const val WHATSAPP_THUMBNAIL_HEIGHT_PX = 400

/** تزامن توليد مصغّرات فيديو المكتبة (كما كان 3). */
const val VIDEO_THUMBNAIL_MAX_CONCURRENT = 3

/** سقف منتظري توليد مصغّرات الفيديو (جارٍ + منتظر). */
const val VIDEO_THUMBNAIL_MAX_QUEUED = 24

/** سقف بايتات مصدر غلاف واحد قبل الفكّ. */
const val MAX_ARTWORK_SOURCE_BYTES: Long = 8L * 1024 * 1024

/** أطول ضلع عند فكّ غلاف لحساب بصمته (dHash ‏9×8). */
const val COVER_HASH_MAX_DIMENSION_PX = 64

/**
 * هل تُفرَّغ كاشات الصور عند مستوى ضغط ذاكرة؟
 * ‏15 = TRIM_MEMORY_RUNNING_CRITICAL، و20 =
 * UI_HIDDEN، وما فوقهما خلفية أشد. دون ذلك
 * (RUNNING_MODERATE/LOW) الكاش يخدم التمرير
 * الجاري فلا يُفرَّغ عبثاً.
 */
fun shouldClearImageCaches(trimLevel: Int): Boolean =
    trimLevel >= 15

/** هل حجم مصدر غلاف مقبول للفكّ؟ */
fun artworkSourceBytesAcceptable(sizeBytes: Long): Boolean =
    sizeBytes in 1..MAX_ARTWORK_SOURCE_BYTES

/**
 * عامل inSampleSize (قوة 2) لفكّ غلاف بصمة: أطول
 * ضلع بعد الفكّ ≤ [COVER_HASH_MAX_DIMENSION_PX]
 * مهما كان المصدر، فذاكرة الفكّ ≤ ~64×64×4 بايت
 * تقريباً (مع تقريب قوة 2 قد يبقى الضلع حتى
 * 127px في أسوأ حالة: 127×127×4 ≈ 63KB).
 */
fun coverHashSampleSize(width: Int, height: Int): Int {
    if (width <= 0 || height <= 0) return 1
    val longest = maxOf(width, height)
    var sample = 1
    while (longest / sample > COVER_HASH_MAX_DIMENSION_PX) {
        sample *= 2
    }
    return sample
}

/** بايتات Bitmap ‏ARGB_8888 تقديرياً من أبعادها. */
fun bitmapBytesEstimate(width: Int, height: Int): Long =
    if (width <= 0 || height <= 0) {
        0L
    } else {
        width.toLong() * height.toLong() * 4L
    }

/**
 * كاش LRU بسقف بايتات صريح لا بعدد: الإدخال
 * يُخلي الأقدم وصولاً حتى يعود المجموع ≤
 * [maxBytes]؛ عنصر وحده أكبر من السقف لا يُخزَّن
 * أصلاً (يُعرض من مصدره ولا يحتجز العملية).
 * متزامن كله — يُستدعى من خيوط IO والواجهة.
 * الإخلاء يسقط المرجع فقط ولا يُدوِّر Bitmap:
 * قد يكون معروضاً الآن في Compose وتدويره
 * المعروض انهيار، والـGC يسترد ذاكرته الأصلية.
 */
class ByteBoundedLruCache<K, V>(
    private val maxBytes: Long,
    private val sizeOf: (V) -> Long
) {
    private val entries =
        object : LinkedHashMap<K, V>(16, 0.75f, true) {}
    private var totalBytes = 0L

    @Synchronized
    fun get(key: K): V? = entries[key]

    /** يعيد true إن خُزّن فعلاً (لا إن تجاوز وحده السقف). */
    @Synchronized
    fun put(key: K, value: V): Boolean {
        val bytes = sizeOf(value).coerceAtLeast(0L)
        entries.remove(key)?.let {
            totalBytes -= sizeOf(it).coerceAtLeast(0L)
        }
        if (bytes > maxBytes) return false
        entries[key] = value
        totalBytes += bytes
        val iterator = entries.entries.iterator()
        while (totalBytes > maxBytes && iterator.hasNext()) {
            val eldest = iterator.next()
            // العنصر المُدخل للتو آخر الوصول فلا يُخلى
            // قبل أقدم منه إلا إن كان وحده — وحينها
            // مجموعه ≤ السقف بفحص الأعلى.
            iterator.remove()
            totalBytes -= sizeOf(eldest.value).coerceAtLeast(0L)
        }
        return true
    }

    @Synchronized
    fun clear() {
        entries.clear()
        totalBytes = 0L
    }

    @Synchronized
    fun currentBytes(): Long = totalBytes

    @Synchronized
    fun size(): Int = entries.size
}
