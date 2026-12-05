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
 *
 * النطاق الصادق — كان الفنان والأحدث مؤجلين إلى دورة
 * الترحيل (v1.0.19) لحاجتهما إلى حقل محفوظ + ترحيل
 * Room؛ وهما هنا الآن (`artist` / `addedAtMs` +
 * `MIGRATION_1_2`) — انظر RESEARCH-1.0.18 §2-528.
 */
enum class LibrarySort {
    /** ترتيب الإدخال كما هو — الافتراضي، بلا تغيير سلوك. */
    DEFAULT,

    /** العنوان تصاعدياً بترتيب عربي. */
    TITLE,

    /** المدة تنازلياً (الأطول أولاً). */
    DURATION,

    /**
     * v1.0.19 (528) — الفنان تصاعدياً بترتيب عربي على حقل
     * `artist` الحقيقي؛ الفارغ أخيراً. شاشة الموسيقى فقط
     * (الفيديو بلا فنان).
     */
    ARTIST,

    /**
     * v1.0.19 (528) — الأحدث أولاً: `addedAtMs` تنازلياً،
     * والمجهول (0) أخيراً.
     */
    NEWEST;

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
    LibrarySort.ARTIST -> {
        val collator = Collator.getInstance(Locale.forLanguageTag("ar"))
        // الفارغ أخيراً أولاً (false < true)، ثم ترتيب اللغة؛
        // `sortedWith` مستقر فيحفظ المتساوون ترتيب الإدخال.
        items.sortedWith(
            compareBy<MediaItemData> { it.artist.isBlank() }
                .thenBy(collator) { it.artist }
        )
    }
    LibrarySort.NEWEST -> items.sortedWith(
        compareByDescending<MediaItemData> { it.addedAtMs != 0L }
            .thenByDescending { it.addedAtMs }
    )
}
