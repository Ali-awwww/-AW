package com.example.media

import java.text.Collator
import java.util.Locale

/**
 * v1.0.18 (528) — خيارات فرز المكتبة، عرضية فقط.
 *
 * - الفرز لا يعيد ترتيب القوائم المخزّنة أبداً: `filteredVideos`
 *   / `filteredAudios` في MediaPlayerViewModel تطبّقانه على
 *   نسخة معروضة بعد البحث والفئة؛ ترتيب التشغيل والطابور
 *   والاستيراد يبقى ترتيب الإدخال.
 * - لكل شاشة اختيارها المحفوظ (موسيقى/فيديو) في
 *   SharedPreferences — نموذج Poweramp لا نموذج BlackPlayer
 *   (إعداد واحد عام).
 * - العنوان بترتيب لغة (`Collator` بلكنة عربية) لا بمقارنة
 *   نقاط الشفرة الخام: الترتيب الخام يضع «Banana» قبل
 *   «apple» (B قبل a)، بينما الترتيب بلكنة يقدّم «apple».
 *   (موثَّق بالتنفيذ: الألفات المهموزة تبقى على ترتيب نقاط
 *   الشفرة بينها — «إيمان» قبل «احمد» — فلا ادّعاء هنا
 *   بترتيب مختلف لها.)
 * - المدة تنازلياً (الأطول أولاً)؛ مجهولة المدة (0) أخيراً
 *   ضمناً، والمتساوية تحفظ ترتيب الإدخال (الفرز مستقر).
 * - الفنان (v1.0.19): حقل `artist` الحقيقي بترتيب لغة
 *   أيضاً — لا سلسلة `artistOrDesc` المطوية («فنان —
 *   ألبوم»)، ففرزها يخطئ حين يختلف الألبوم؛ والفارغ
 *   أخيراً (بلا فنان)، والمتساوون يحفظون ترتيب الإدخال.
 *   الفيديو بلا فنان أبداً (`artist = ""`) فقائمة الفيديو
 *   لا تعرض الخيار أصلاً.
 * - الأحدث (v1.0.19): وقت الإضافة إلى المكتبة
 *   (`addedAtMs`) تنازلياً — تعريف Poweramp «تاريخ
 *   الإضافة إلى المكتبة»، لا `mtime` الملف (لا حقل mtime
 *   هنا أصلاً فلا تزوير)؛ والمجهول (0 — عنصر من مكتبة ما
 *   قبل الترقية) أخيراً. بعد إعادة تثبيت/استعادة يصير كل
 *   شيء «جديداً» دفعة واحدة (سلوك Poweramp نفسه) —
 *   التعريف صادق هنا لا متستّر.
 * - الجولة 16 (تدقيق 49): فرز باتجاهين لكل خيار، وخيارا
 *   الألبوم والمجلد. الاتجاه الطبيعي لكل خيار هو سلوكه
 *   القديم نفسه ([librarySortNaturalAscending]: العنوان/
 *   الفنان/الألبوم/المجلد/الافتراضي تصاعدياً، المدة
 *   والأحدث تنازلياً) — اختيار خيار جديد يعود لاتجاهه
 *   الطبيعي، وقلب الاتجاه صريح من قائمة الفرز ويُحفَظ
 *   لكل شاشة. «المجهول أخيراً» ثابت في الاتجاهين: بلا
 *   فنان/ألبوم/مجلد ومدة/إضافة صفرية تبقى أخيراً حتى
 *   عند القلب — القلب يعكس المعروف فقط، فلا يتصدّر
 *   المجهول القائمة لمجرد قلب الاتجاه.
 * - الألبوم: حقل `album` الحقيقي، وداخل الألبوم الواحد
 *   القرص ثم رقم المقطع (المجهول 0 أخيراً داخل ألبومه)
 *   ثم العنوان — ففرز الألبوم يعيد ترتيب المقاطع كما
 *   في عرض الألبومات، لا أبجدياً بالعنوان. الفيديو بلا
 *   ألبوم فلا تعرض قائمته الخيار.
 * - المجلد: `folderPath` النسبي كما قرأه المسح (مثل
 *   `Download/الشيخ/`) بعد تطبيع الشرطات الطرفية، ثم
 *   العنوان داخل المجلد. عنصر بلا مجلد معروف (تنزيل
 *   قديم/رابط) أخيراً — لا مجلد مخترَع له.
 *
 * النطاق الصادق — كان الفنان والأحدث مؤجلين إلى دورة
 * الترحيل (v1.0.19) لحاجتهما إلى حقل محفوظ + ترحيل
 * Room؛ وهما هنا الآن (`artist` / `addedAtMs` +
 * `MIGRATION_1_2`) — انظر RESEARCH-1.0.18 §2-528.
 */
enum class LibrarySort {
    /** ترتيب الإدخال كما هو — الافتراضي، بلا تغيير سلوك. */
    DEFAULT,

    /** العنوان بترتيب عربي. */
    TITLE,

    /** المدة (الطبيعي: الأطول أولاً). */
    DURATION,

    /**
     * v1.0.19 (528) — الفنان بترتيب عربي على حقل
     * `artist` الحقيقي؛ الفارغ أخيراً. شاشة الموسيقى فقط
     * (الفيديو بلا فنان).
     */
    ARTIST,

    /**
     * v1.0.19 (528) — الأحدث: `addedAtMs` (الطبيعي
     * تنازلياً)، والمجهول (0) أخيراً.
     */
    NEWEST,

    /**
     * الجولة 16 (49) — الألبوم بترتيب عربي على حقل
     * `album`؛ الفارغ أخيراً، وداخل الألبوم برقم القرص
     * والمقطع. شاشة الموسيقى فقط (الفيديو بلا ألبوم).
     */
    ALBUM,

    /**
     * الجولة 16 (49) — مجلد الملف النسبي `folderPath`؛
     * المجهول أخيراً. صوت وفيديو معاً.
     */
    FOLDER;

    companion object {
        /** اسم غير معروف أو فارغ → الافتراضي (لا انهيار أبداً). */
        fun fromName(name: String?): LibrarySort =
            entries.find { it.name == name } ?: DEFAULT
    }
}

/** تسمية الخيار العربية كما تظهر في القائمة. */
fun librarySortLabel(sort: LibrarySort): String = when (sort) {
    LibrarySort.DEFAULT -> "الافتراضي"
    LibrarySort.TITLE -> "العنوان"
    LibrarySort.DURATION -> "المدة"
    LibrarySort.ARTIST -> "الفنان"
    LibrarySort.NEWEST -> "الأحدث"
    LibrarySort.ALBUM -> "الألبوم"
    LibrarySort.FOLDER -> "المجلد"
}

/**
 * الاتجاه الطبيعي للخيار — سلوكه قبل الجولة 16 حرفياً:
 * النصّي تصاعدياً، والمدة والأحدث تنازلياً. اختيار خيار
 * جديد من القائمة يبدأ من اتجاهه الطبيعي، فلا يفاجأ
 * المستخدم بمدة تصاعدية لأنه قلب العنوان قبلها.
 */
fun librarySortNaturalAscending(sort: LibrarySort): Boolean =
    when (sort) {
        LibrarySort.DURATION, LibrarySort.NEWEST -> false
        else -> true
    }

/** تسمية الاتجاه كما تظهر في قائمة الفرز وعلى زرّها. */
fun librarySortDirectionLabel(ascending: Boolean): String =
    if (ascending) "تصاعدي" else "تنازلي"

/**
 * الجولة 23 (أداء فرز) — ذاكرة مفاتيح تجميع عابرة
 * للفرزات بسقف صارم: توليد CollationKey هو كلفة
 * الفرز النصي كلها تقريباً (قياس 10 آلاف: فرز عنوان
 * بمفاتيح باردة ~294ms، وبمفاتيح دافئة ~5ms،
 * ومقارنة Collator مباشرة ~819ms)، والفرز يتكرر
 * مع كل حرف بحث وكل تغيّر قائمة. المفاتيح من
 * Collator عربي واحد القواعد دائماً فمقارنتها عبر
 * الفرزات صحيحة، والترتيب لا يتغير — التوقيت فقط.
 * سقف 20 ألف نص بأقدمية الاستعمال حتى لا تنمو
 * الذاكرة بلا حدّ في مكتبة ضخمة.
 */
/**
 * الجولة 24 (حزمة D): الذاكرة مشتركة الآن بين الفرز
 * وشجرة المجلدات وتجميع الألبومات — كلها تعيد البناء
 * عند تغيّر القائمة فتجد المفاتيح دافئة بدل توليدها
 * من الصفر عند كل فتح عرض.
 */
internal fun cachedCollationKey(text: String): java.text.CollationKey =
    CollationKeyCache.key(text)

private object CollationKeyCache {
    private const val MAX_ENTRIES = 20_000
    private val map = LinkedHashMap<String, java.text.CollationKey>(
        1024, 0.75f, true
    )

    // الجولة 25 (أداء): Collator عربي واحد مشترك —
    // كان يُنشأ من جديد عند كل طلب مفتاح ولو كان
    // المفتاح مخبّأً دافئاً (إنشاء Collator بحث
    // لغة واستنساخ قواعد، أغلى من بحث الخريطة
    // نفسه بمراحل)، وعند كل فرز وتجميع ألبومات.
    // الاستعمال داخل @Synchronized وحده فلا سباق
    // على حالته الداخلية، والقواعد نفسها حرفياً
    // فالترتيب لا يتغير.
    private val collator: Collator =
        Collator.getInstance(Locale.forLanguageTag("ar"))

    @Synchronized
    fun key(text: String): java.text.CollationKey {
        map[text]?.let { return it }
        val created = collator.getCollationKey(text)
        map[text] = created
        if (map.size > MAX_ENTRIES) {
            val iterator = map.entries.iterator()
            iterator.next()
            iterator.remove()
        }
        return created
    }
}

/**
 * مسار مجلد مطبَّع للفرز: شرطات موحّدة وبلا طرفية،
 * والمكررة تنهار (الجولة 24: `Download//الشيخ` كان
 * مجلداً آخر غير `Download/الشيخ` في الفرز).
 */
private fun normalizedFolderPath(item: MediaItemData): String =
    item.folderPath.trim().replace('\\', '/')
        .split('/').filter { it.isNotBlank() }
        .joinToString("/") { it.trim() }

/**
 * يفرز نسخة معروضة من عناصر المكتبة حسب الخيار واتجاهه —
 * بلا تعديل للقائمة المدخَلة أبداً. الاتجاه الافتراضي هو
 * الطبيعي للخيار، فالمستدعون القدامى بلا تغيير سلوك.
 *
 * القلب يعكس ترتيب المعروف فقط: الفارغ/المجهول (فنان/
 * ألبوم/مجلد فارغ، مدة أو إضافة صفرية) أخيراً في
 * الاتجاهين، والمتساوون يحفظون ترتيب الإدخال دائماً
 * (لا عكس للقائمة كلها — عكسها كان سيقلب المتساوين
 * ويقدّم المجهول).
 */
fun sortLibraryItems(
    items: List<MediaItemData>,
    sort: LibrarySort,
    ascending: Boolean = librarySortNaturalAscending(sort)
): List<MediaItemData> {
    // الجولة 20 (حزمة D، أداء): مفاتيح تجميع محسوبة مرة
    // لكل نص مميز. الجولة 21: تُحسَب قبل الفرز لكل
    // عنصر (تزيين ثم فرز ثم فكّ) فلا بحث HashMap ولا
    // تطبيع مجلد (قصّ/استبدال/قصّ) عند كل مقارنة من
    // مقارنات n log n — كان فرز المجلد يطبّع المسارين
    // من جديد في كل مقارنة. CollationKey.compareTo
    // يعادل collator.compare للنصين أنفسهما، والفرز
    // مستقر، فالترتيب لا يتغير — التوقيت فقط.
    // الجولة 23: المفاتيح من ذاكرة عابرة للفرزات
    // (انظر CollationKeyCache) لا خريطة لكل فرز.
    // الجولة 30 (أداء): مذكرة محلية داخل الفرز
    // الواحد — فنان/ألبوم/مجلد يتكرر على آلاف
    // العناصر، وكل طلب مفتاح كان بحثاً متزامناً في
    // ذاكرة التجميع المشتركة. المذكرة تُرمى بعد
    // الفرز فلا نمو ولا قِدم، والترتيب حرفياً نفسه.
    val keyMemo = HashMap<String, java.text.CollationKey>()
    fun keyOf(text: String): java.text.CollationKey =
        keyMemo.getOrPut(text) { cachedCollationKey(text) }
    val folderMemo = HashMap<String, String>()
    fun directed(c: Int): Int = if (ascending) c else -c
    fun longCompare(a: Long, b: Long): Int =
        directed(a.compareTo(b))

    return when (sort) {
        LibrarySort.DEFAULT ->
            // الافتراضي تصاعدياً هو الإدخال نفسه؛ تنازلياً
            // عكسه (الأخير إدخالاً أولاً).
            if (ascending) items else items.reversed()
        LibrarySort.TITLE -> items
            .map { it to keyOf(it.title) }
            .sortedWith { a, b ->
                directed(a.second.compareTo(b.second))
            }
            .map { it.first }
        LibrarySort.DURATION -> items.sortedWith { a, b ->
            val aUnknown = a.durationMs <= 0L
            val bUnknown = b.durationMs <= 0L
            if (aUnknown != bUnknown) {
                if (aUnknown) 1 else -1
            } else if (aUnknown) {
                0
            } else {
                longCompare(a.durationMs, b.durationMs)
            }
        }
        // الفنان بلا كاسر تعادل: المتساوون بترتيب الإدخال
        // كما كان قبل الجولة 16 حرفياً. الفارغ أخيراً في
        // الاتجاهين: يُحسم قبل مقارنة المفتاح.
        LibrarySort.ARTIST -> items
            .map { it to keyOf(it.artist) }
            .sortedWith { a, b ->
                val aBlank = a.first.artist.isBlank()
                val bBlank = b.first.artist.isBlank()
                if (aBlank != bBlank) {
                    if (aBlank) 1 else -1
                } else if (aBlank) {
                    0
                } else {
                    directed(a.second.compareTo(b.second))
                }
            }
            .map { it.first }
        LibrarySort.NEWEST -> items.sortedWith { a, b ->
            // الجولة 24: السالب مجهول كالصفر (نسخة
            // احتياطية/ترحيل تالف) — كان يتصدّر الفرز
            // التصاعدي كأنه أقدم إضافة حقيقية.
            val aUnknown = a.addedAtMs <= 0L
            val bUnknown = b.addedAtMs <= 0L
            if (aUnknown != bUnknown) {
                if (aUnknown) 1 else -1
            } else if (aUnknown) {
                0
            } else {
                longCompare(a.addedAtMs, b.addedAtMs)
            }
        }
        LibrarySort.ALBUM -> items
            .map { Triple(it, keyOf(it.album), keyOf(it.title)) }
            .sortedWith { a, b ->
                val aBlank = a.first.album.isBlank()
                val bBlank = b.first.album.isBlank()
                if (aBlank != bBlank) {
                    if (aBlank) 1 else -1
                } else if (!aBlank) {
                    val byAlbum = directed(
                        a.second.compareTo(b.second)
                    )
                    if (byAlbum != 0) byAlbum else albumTrackCompare(
                        a.first, b.first, a.third, b.third
                    )
                } else {
                    albumTrackCompare(
                        a.first, b.first, a.third, b.third
                    )
                }
            }
            .map { it.first }
        LibrarySort.FOLDER -> items
            .map {
                val folder = folderMemo.getOrPut(it.folderPath) {
                    normalizedFolderPath(it)
                }
                Triple(it, folder, keyOf(folder) to keyOf(it.title))
            }
            .sortedWith { a, b ->
                val aBlank = a.second.isBlank()
                val bBlank = b.second.isBlank()
                if (aBlank != bBlank) {
                    if (aBlank) 1 else -1
                } else if (!aBlank) {
                    val byFolder = directed(
                        a.third.first.compareTo(b.third.first)
                    )
                    // داخل المجلد الواحد بالعنوان، ولا
                    // يُقلَب بقلب ترتيب المجلدات.
                    if (byFolder != 0) byFolder
                    else a.third.second.compareTo(b.third.second)
                } else {
                    a.third.second.compareTo(b.third.second)
                }
            }
            .map { it.first }
    }
}

/**
 * داخل الألبوم الواحد: القرص ثم رقم المقطع (0 مجهول
 * أخيراً) ثم العنوان — ولا يُقلَب ترتيب المقاطع داخل
 * ألبومه بقلب الاتجاه، فالقلب لترتيب الألبومات نفسها.
 */
private fun albumTrackCompare(
    a: MediaItemData,
    b: MediaItemData,
    aTitleKey: java.text.CollationKey,
    bTitleKey: java.text.CollationKey
): Int {
    val aDisc = if (a.discNumber <= 0) 1 else a.discNumber
    val bDisc = if (b.discNumber <= 0) 1 else b.discNumber
    if (aDisc != bDisc) return aDisc.compareTo(bDisc)
    val aUnknown = a.trackNumber <= 0
    val bUnknown = b.trackNumber <= 0
    if (aUnknown != bUnknown) return if (aUnknown) 1 else -1
    if (!aUnknown && a.trackNumber != b.trackNumber) {
        return a.trackNumber.compareTo(b.trackNumber)
    }
    return aTitleKey.compareTo(bTitleKey)
}
