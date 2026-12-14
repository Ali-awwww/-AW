package com.example.media

import java.util.Locale

/**
 * v1.0.18 (527) — قائمة استبعاد مجلدات/مقاطع من مكتبة المسح
 * (نموذج BlackPlayer EX «Blacklist Folders and Tracks»).
 *
 * - الاستبعاد قابل للعكس: مجموعة مفاتيح نصية تُحفَظ في
 *   SharedPreferences (`library_exclusions`)، ورفع قيدٍ
 *   يعيد العنصر في المسح التالي — بلا حذف ملفات أبداً.
 * - مفتاح المجلد `folder:<مسار نسبي>` — المسار النسبي كما
 *   يعيده عمود MediaStore `RELATIVE_PATH` (مثل
 *   `Music/Ringtones/`) أو معرّف مستند SAF بعد `primary:`
 *   — لا عمود DATA (غالباً null في API 29+) ولا مسار
 *   مطلق (يتغيّر بين التخزين الداخلي وبطاقة SD).
 * - مفتاح المقطع `track:<mediaUri>` — رابط المحتوى أو رابط
 *   المستند، وهو معرّف العنصر الثابت عبر المسحات.
 * - مطابقة المجلد على حدود المقاطع (`Music/Ringtones` لا
 *   تطابق `Music/Ringtones2`) وبالمسار النسبي بعد التطبيع
 *   (أحرف صغيرة، بلا شرطات زائدة) — فلا استبعاد عرضي.
 * - العنصر المستبعَد يغادر المكتبة فقط: قوائم التشغيل
 *   والسجل يبقيان، والتنزيلات لا تمسّها القائمة أصلاً.
 */
fun normalizeExclusionPath(path: String): String =
    path.trim()
        .replace('\\', '/')
        .split('/')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .joinToString("/") { it.lowercase(Locale.ROOT) }

/** مفتاح استبعاد مجلد من مساره النسبي. */
fun folderExclusionKey(relativePath: String): String =
    "folder:${normalizeExclusionPath(relativePath)}"

/** مفتاح استبعاد مقطع من رابط وسائطه. */
fun trackExclusionKey(mediaUri: String): String =
    "track:${mediaUri.trim()}"

/**
 * هل هذا المسار النسبي مستبعَد — هو نفسه أو تحت مجلد
 * مستبعَد؟ مسار null أو فارغ لا يُستبعَد أبداً.
 */
fun isExcludedFolder(relativePath: String?, exclusions: Set<String>): Boolean {
    val normalized = relativePath
        ?.let { normalizeExclusionPath(it) }
        ?.takeIf { it.isNotBlank() }
        ?: return false
    return exclusions.any { entry ->
        // الجولة 25: القيد نفسه يُطبَّع كما في
        // PreparedExclusions — قيد مستعاد من نسخ
        // احتياطي بأحرف كبيرة/شرطة أخيرة كان يطابق
        // في مسح MediaStore ولا يطابق في مسح مجلد SAF.
        entry.startsWith("folder:") &&
            normalizeExclusionPath(
                entry.removePrefix("folder:")
            ).let { excluded ->
                excluded.isNotEmpty() &&
                    (normalized == excluded ||
                        normalized.startsWith("$excluded/"))
            }
    }
}

/** هل رابط الوسائط هذا مستبعَد كمقطع؟ */
fun isExcludedTrack(mediaUri: String, exclusions: Set<String>): Boolean =
    trackExclusionKey(mediaUri) in exclusions

/** مستبعَد كمقطع أو بمجلده؟ */
fun isExcludedItem(
    mediaUri: String,
    relativePath: String?,
    exclusions: Set<String>
): Boolean =
    isExcludedTrack(mediaUri, exclusions) ||
        isExcludedFolder(relativePath, exclusions)

/**
 * الجولة 24 (أداء مسح): استبعادات محضّرة مرة واحدة
 * لفحص آلاف الصفوف — كان كل صف يعيد مسح مجموعة
 * الاستبعادات كلها وتطبيع مساره من جديد، فمكتبة
 * 10 آلاف مع مئات القيود تدفع ملايين المقارنات
 * عند كل مسح. الدلالة حرفياً دلالة [isExcludedItem].
 */
class PreparedExclusions(exclusions: Set<String>) {
    private val folderPrefixes: List<String> = exclusions
        .filter { it.startsWith("folder:") }
        .map { normalizeExclusionPath(it.removePrefix("folder:")) }
        .filter { it.isNotBlank() }
    private val trackKeys: Set<String> = exclusions
        .filter { it.startsWith("track:") }
        .toSet()

    val isEmpty: Boolean
        get() = folderPrefixes.isEmpty() && trackKeys.isEmpty()

    // مسارات المجلدات تتكرر على آلاف الصفوف — تطبيعها
    // يُخبَّأ هنا (قياس الجولة 24: كان نصف الكلفة).
    private val normalizedPathCache = HashMap<String, String>()

    fun isExcluded(mediaUri: String, relativePath: String?): Boolean {
        if (trackExclusionKey(mediaUri) in trackKeys) return true
        if (folderPrefixes.isEmpty()) return false
        val normalized = relativePath
            ?.let { raw ->
                normalizedPathCache.getOrPut(raw) {
                    normalizeExclusionPath(raw)
                }
            }
            ?.takeIf { it.isNotBlank() }
            ?: return false
        return folderPrefixes.any { excluded ->
            normalized == excluded ||
                normalized.startsWith("$excluded/")
        }
    }
}

/**
 * المسار النسبي من معرّف مستند SAF (`primary:Music/...` →
 * `Music/...`)؛ بلا نقطتين أو بلا ما بعدهما → null.
 * يُستخدَم لحارس `isExcludedDir` في مسح المجلدات.
 */
fun relativePathFromDocId(docId: String): String? =
    docId.substringAfter(":", "").trim().takeIf { it.isNotBlank() }

/**
 * مجلد ملف نسبياً من مساره المطلق (`/storage/emulated/0/
 * Music/Ringtones/song.mp3` → `Music/Ringtones`)؛ خارج
 * جذري التخزين أو بلا مجلد أب → null.
 */
fun folderRelativePathOfMediaPath(filePath: String): String? {
    val path = filePath.trim()
    val relative = when {
        // الجولة 25: مستخدم آخر غير 0 (emulated/10)
        // كان يسقط للفرع العام فيبقى emulated/10 في
        // المسار النسبي فلا يطابق أي استبعاد/مجلد.
        path.startsWith("/storage/emulated/") ->
            Regex("^/storage/emulated/\\d+/(.+)$")
                .matchEntire(path)?.groupValues?.getOrNull(1)
                ?: return null
        else ->
            Regex("^/storage/[^/]+/(.+)$").matchEntire(path)
                ?.groupValues?.getOrNull(1)
                ?: return null
    }
    return relative.substringBeforeLast("/", "").takeIf { it.isNotBlank() }
}

/**
 * وصف قيد للعرض في الإعدادات: (نوع القيد، نصه) — المجلد
 * بمساره النسبي، والمقطع بآخر جزء من رابطه (مفكوك الترميز
 * إن أمكن، مثل `song.mp3` من رابط مستند SAF).
 */
fun describeExclusion(entry: String): Pair<String, String> = when {
    entry.startsWith("folder:") ->
        "مجلد" to entry.removePrefix("folder:")
    entry.startsWith("track:") -> {
        val uri = entry.removePrefix("track:")
        val tail = uri.substringAfterLast("/").substringAfterLast("%2F")
            .takeIf { it.isNotBlank() } ?: uri
        // فكّ مئوي صرف: «+» في اسم الملف تبقى كما هي.
        val decoded = percentDecodeUtf8(tail)
        "مقطع" to decoded
    }
    else -> "مستبعَد" to entry
}
