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
 *
 * النطاق الصادق — الفنان والأحدث ليسا هنا: الفنان مطوي في
 * `artistOrDesc` («فنان — ألبوم») بلا حقل منفصل، ولا حقل
 * تاريخ إضافة في `MediaItemData` أصلاً (عمود `dateAddedSecs`
 * يُقرأ في المسح ثم يُسقَط)؛ كلاهما يحتاج حقلاً محفوظاً +
 * ترحيل Room، فيُرحَّلان إلى دورة الترحيل (v1.0.19) بدل
 * تزوير «الأحدث» من `mtime` — انظر RESEARCH-1.0.18 §2-528.
 */
enum class LibrarySort {
    /** ترتيب الإدخال كما هو — الافتراضي، بلا تغيير سلوك. */
    DEFAULT,

    /** العنوان تصاعدياً بترتيب عربي. */
    TITLE,

    /** المدة تنازلياً (الأطول أولاً). */
    DURATION;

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
}

/**
 * يفرز نسخة معروضة من عناصر المكتبة حسب الخيار — بلا تعديل
 * للقائمة المدخَلة أبداً (`sortedWith` / `sortedByDescending`
 * يعيدان قائمة جديدة؛ والافتراضي يعيد المدخَلة نفسها).
 */
fun sortLibraryItems(
    items: List<MediaItemData>,
    sort: LibrarySort
): List<MediaItemData> = when (sort) {
    LibrarySort.DEFAULT -> items
    LibrarySort.TITLE -> {
        val collator = Collator.getInstance(Locale.forLanguageTag("ar"))
        items.sortedWith(compareBy(collator) { it.title })
    }
    LibrarySort.DURATION -> items.sortedByDescending { it.durationMs }
}
