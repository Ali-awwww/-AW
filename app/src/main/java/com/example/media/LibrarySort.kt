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

/** مسار مجلد مطبَّع للفرز: شرطات موحّدة وبلا طرفية. */
private fun normalizedFolderPath(item: MediaItemData): String =
    item.folderPath.trim().replace('\\', '/').trim('/')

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
    val collator = Collator.getInstance(Locale.forLanguageTag("ar"))
    // الجولة 20 (حزمة D، أداء): مفاتيح تجميع محسوبة مرة
    // لكل نص مميز في هذا الفرز، لا مقارنة Collator كاملة
    // عند كل مقارنة (n log n مقارنة × تحليل تجميعي).
    // CollationKey.compareTo يعادل collator.compare
    // للنصين أنفسهما، فالترتيب لا يتغير — التوقيت فقط.
    val keyCache = HashMap<String, java.text.CollationKey>()
    fun collationCompare(a: String, b: String): Int {
        if (a === b) return 0
        val ka = keyCache.getOrPut(a) { collator.getCollationKey(a) }
        val kb = keyCache.getOrPut(b) { collator.getCollationKey(b) }
        return ka.compareTo(kb)
    }
    // مقارنة نصّية باتجاه: القلب على نتيجة المقارنة وحدها.
    fun textCompare(a: String, b: String): Int {
        val c = collationCompare(a, b)
        return if (ascending) c else -c
    }
    fun longCompare(a: Long, b: Long): Int {
        val c = a.compareTo(b)
        return if (ascending) c else -c
    }
    // الفارغ أخيراً في الاتجاهين: يُحسم قبل مقارنة النص.
    fun blankLastText(
        a: String,
        b: String,
        tieBreak: () -> Int = { 0 }
    ): Int {
        val aBlank = a.isBlank()
        val bBlank = b.isBlank()
        if (aBlank != bBlank) return if (aBlank) 1 else -1
        if (aBlank) return tieBreak()
        val c = textCompare(a, b)
        return if (c != 0) c else tieBreak()
    }

    return when (sort) {
        LibrarySort.DEFAULT ->
            // الافتراضي تصاعدياً هو الإدخال نفسه؛ تنازلياً
            // عكسه (الأخير إدخالاً أولاً).
            if (ascending) items else items.reversed()
        LibrarySort.TITLE -> items.sortedWith { a, b ->
            textCompare(a.title, b.title)
        }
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
        // كما كان قبل الجولة 16 حرفياً.
        LibrarySort.ARTIST -> items.sortedWith { a, b ->
            blankLastText(a.artist, b.artist)
        }
        LibrarySort.NEWEST -> items.sortedWith { a, b ->
            val aUnknown = a.addedAtMs == 0L
            val bUnknown = b.addedAtMs == 0L
            if (aUnknown != bUnknown) {
                if (aUnknown) 1 else -1
            } else if (aUnknown) {
                0
            } else {
                longCompare(a.addedAtMs, b.addedAtMs)
            }
        }
        LibrarySort.ALBUM -> items.sortedWith { a, b ->
            blankLastText(a.album, b.album) {
                // داخل الألبوم الواحد: القرص ثم المقطع
                // (0 مجهول أخيراً) ثم العنوان — ولا يُقلَب
                // ترتيب المقاطع داخل ألبومه بقلب الاتجاه،
                // فالقلب لترتيب الألبومات نفسها.
                val aDisc = if (a.discNumber <= 0) 1 else a.discNumber
                val bDisc = if (b.discNumber <= 0) 1 else b.discNumber
                if (aDisc != bDisc) {
                    aDisc.compareTo(bDisc)
                } else {
                    val aTrack = a.trackNumber
                    val bTrack = b.trackNumber
                    val aUnknown = aTrack <= 0
                    val bUnknown = bTrack <= 0
                    if (aUnknown != bUnknown) {
                        if (aUnknown) 1 else -1
                    } else if (!aUnknown && aTrack != bTrack) {
                        aTrack.compareTo(bTrack)
                    } else {
                        collationCompare(a.title, b.title)
                    }
                }
            }
        }
        LibrarySort.FOLDER -> items.sortedWith { a, b ->
            blankLastText(
                normalizedFolderPath(a),
                normalizedFolderPath(b)
            ) {
                // داخل المجلد الواحد بالعنوان، ولا يُقلَب
                // بقلب ترتيب المجلدات.
                collationCompare(a.title, b.title)
            }
        }
    }
}
