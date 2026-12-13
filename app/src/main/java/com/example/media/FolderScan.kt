package com.example.media

/**
 * منطق مسح المجلدات النقي (البندان 81 و82) — خالٍ تماماً من واجهات Android،
 * فيُختبر باختبارات وحدة عادية دون Robolectric. طبقة SAF النحيفة التي تقرأ
 * أبناء كل مجلد عبر ContentResolver تعيش في
 * MediaPlayerViewModel.scanTreeFolderItems وتستدعي collectFolderMediaDocs.
 */

/** أقصى عمق للتنقّل داخل مجلد مستورد (البند 81): الجذر + 5 مستويات تحته. */
const val MAX_FOLDER_SCAN_DEPTH = 5

/** أقصى عدد ملفات يجمعه مسح مجلد واحد (البند 81) حتى لا ينفجر المسح. */
const val MAX_FOLDER_SCAN_FILES = 5000

/**
 * امتدادات الصوت المقبولة في مسح المجلدات (البند 82).
 * القائمة القديمة: mp3/m4a/wav/aac/flac/ogg.
 * أُضيفت: opus/mka/wma/aiff.
 *
 * البند 132 (v1.0.8): القائمة الحقيقية الوحيدة تعيش الآن في
 * `MediaClassification.kt` ([MEDIA_AUDIO_EXTENSIONS])، وهذه القيمة
 * مجرد اسم قديم يشير إليها — لا قائمة ثانية.
 */
val FOLDER_AUDIO_EXTENSIONS: Set<String> = MEDIA_AUDIO_EXTENSIONS

/**
 * امتدادات الفيديو المقبولة في مسح المجلدات (البند 82).
 * القائمة القديمة: mp4/mkv/mov/webm.
 * أُضيفت: avi/flv/3gp.
 *
 * البند 132 (v1.0.8): القائمة الحقيقية الوحيدة تعيش الآن في
 * `MediaClassification.kt` ([MEDIA_VIDEO_EXTENSIONS])، وهذه القيمة
 * مجرد اسم قديم يشير إليها — لا قائمة ثانية.
 */
val FOLDER_VIDEO_EXTENSIONS: Set<String> = MEDIA_VIDEO_EXTENSIONS

/**
 * يصنّف ملفاً من اسمه ونوع MIME. نوع MIME أولاً (أدق عند توفّره)،
 * والامتداد احتياط عند غيابه أو عموميته (مثل application/octet-stream).
 * يعيد null لغير ملفات الوسائط. الامتداد يُقارَن دون حساسية لحالة الأحرف.
 *
 * البند 132 (v1.0.8): التفويض إلى [classifyMedia] في
 * `MediaClassification.kt` — المصدر الواحد للتصنيف. البند 146:
 * مقارنة نوع MIME غير حساسة لحالة الأحرف (`AUDIO/MPEG` تُصنَّف صوتاً).
 */
fun classifyFolderMedia(fileName: String, mimeType: String): MediaType? =
    classifyMedia(fileName, mimeType)

/** مجلد مخفي/نظام: اسمه يبدأ بنقطة (مثل ‎.nomedia‎ أو ‎.thumbnails‎) — يُتخطّى. */
fun isHiddenFolderName(name: String): Boolean = name.startsWith(".")

/** صف واحد من نتائج مسح SAF — بيانات فقط، دون أي نوع من Android. */
data class FolderDocEntry(
    val docId: String,
    val name: String,
    val mimeType: String,
    val isDirectory: Boolean
)

/**
 * يجمع ملفات الوسائط من شجرة مجلدات بشكل متكرّر (البند 81).
 *
 * - يبدأ من `rootDocId` (المجلد الذي اختاره المستخدم) وينزل في المجلدات
 *   الفرعية حتى عمق [maxDepth]؛ شجرة فنان/ألبوم/مقطع (3 مستويات) تُجمَع
 *   كاملةً، بينما كانت النسخة القديمة تقرأ أبناء الجذر فقط.
 * - يتوقف عند [maxFiles] ملفاً حتى لا ينفجر المسح في مجلد ضخم.
 * - يتخطّى المجلدات المخفية/النظام (اسم يبدأ بنقطة).
 * - أي خطأ في قراءة مجلد فرعي واحد لا يوقف المسح كله (يُعامَل كمجلد فارغ).
 *
 * `listChildren` هي محوّل SAF الذي يقرأ أبناء مجلد واحد ويعيدهم كقائمة.
 *
 * v1.0.18 (527): `isExcludedDir` — حارس الاستبعاد للمجلدات
 * الفرعية (يتلقّى معرّف المستند؛ وViewModel يحوّله إلى مسار
 * نسبي عبر [relativePathFromDocId]). الجذر نفسه لا يُفحَص
 * أبداً — الاستيراد الصريح لمجلد مستبعَد تجاوز مقصود من
 * المستخدم، لا خطأ.
 */
fun collectFolderMediaDocs(
    rootDocId: String,
    maxDepth: Int = MAX_FOLDER_SCAN_DEPTH,
    maxFiles: Int = MAX_FOLDER_SCAN_FILES,
    isExcludedDir: (String) -> Boolean = { false },
    // الجولة 24 (حزمة D): تقدّم صادق وإلغاء متجاوب —
    // مسح مجلد ضخم كان صامتاً حتى نهايته ولا يتوقف
    // بإلغاء مهمته الخلفية إلا بعد اكتماله.
    onProgress: (found: Int) -> Unit = {},
    shouldStop: () -> Boolean = { false },
    listChildren: (String) -> List<FolderDocEntry>
): List<FolderDocEntry> {
    val found = mutableListOf<FolderDocEntry>()
    // الجولة 24 (حزمة D، صيد أخطاء): مزوّد SAF قد يعيد
    // المجلد نفسه بمعرّف مكرر (روابط/اختصارات عند بعض
    // المزوّدين) فيُمسح مرتين وتتكرر ملفاته في القائمة،
    // أو يشير ابنٌ إلى سلفه فيدور حتى حدّ العمق مكرراً
    // كل شيء. المجلد المزار والملف المجموع لا يُعادان.
    val visitedDirs = mutableSetOf<String>()
    val seenFiles = mutableSetOf<String>()

    fun walk(docId: String, depth: Int) {
        if (depth > maxDepth || found.size >= maxFiles) return
        if (!visitedDirs.add(docId)) return
        val children = runCatching { listChildren(docId) }.getOrDefault(emptyList())
        for (child in children) {
            if (shouldStop()) {
                throw kotlin.coroutines.cancellation.CancellationException(
                    "folder scan cancelled"
                )
            }
            if (found.size >= maxFiles) return
            if (child.isDirectory) {
                if (isHiddenFolderName(child.name)) continue
                if (isExcludedDir(child.docId)) continue
                walk(child.docId, depth + 1)
            } else if (classifyFolderMedia(child.name, child.mimeType) != null &&
                seenFiles.add(child.docId)
            ) {
                found.add(child)
                onProgress(found.size)
            }
        }
    }

    walk(rootDocId, 0)
    return found
}

/**
 * الجولة 24 (حزمة D) — معرّف ثابت قوي لعنصر/مهمة من
 * مفتاح نصي (رابط ملف/مجلد): كان `hashCode` ‏32 بت
 * فتصادم ملفين مختلفين في مجلد كبير وارد فعلاً
 * (احتمال ملموس عند آلاف الملفات) فيندمجان عنصراً
 * واحداً ويتشاركان الغلاف. SHA-256 مقصوصاً كما
 * معرّف حالة واتساب الحتمي.
 */
/**
 * الجولة 24 (حزمة D) — مقارنة عناوين طبيعية لترتيب
 * قائمة مجلد: مقاطع الأرقام تُقارن بقيمتها لا
 * بمحارفها، فـ«الدرس 2» قبل «الدرس 10» (كان الفرز
 * الخام يقدّم 10 على 2 في كل سلسلة مرقّمة).
 * الأرقام العربية المشرقية تُقرأ بقيمتها أيضاً.
 * غير الأرقام مقارنة بلا حساسية حالة، وكسر التعادل
 * الأخير بالمقارنة الخام فالترتيب حتمي.
 */
fun naturalTitleCompare(a: String, b: String): Int {
    fun digitValue(ch: Char): Int? = when (ch) {
        in '0'..'9' -> ch - '0'
        in '٠'..'٩' -> ch - '٠'
        in '۰'..'۹' -> ch - '۰'
        else -> null
    }
    var i = 0
    var j = 0
    while (i < a.length && j < b.length) {
        val da = digitValue(a[i])
        val db = digitValue(b[j])
        if (da != null && db != null) {
            var endA = i
            while (endA < a.length && digitValue(a[endA]) != null) endA++
            var endB = j
            while (endB < b.length && digitValue(b[endB]) != null) endB++
            val numA = a.substring(i, endA)
                .map { digitValue(it)!! }.joinToString("")
                .trimStart('0')
            val numB = b.substring(j, endB)
                .map { digitValue(it)!! }.joinToString("")
                .trimStart('0')
            if (numA.length != numB.length) {
                return numA.length.compareTo(numB.length)
            }
            val byNumber = numA.compareTo(numB)
            if (byNumber != 0) return byNumber
            i = endA
            j = endB
        } else {
            val byChar = a[i].lowercaseChar()
                .compareTo(b[j].lowercaseChar())
            if (byChar != 0) return byChar
            i++
            j++
        }
    }
    val byRemaining = (a.length - i).compareTo(b.length - j)
    return if (byRemaining != 0) byRemaining else a.compareTo(b)
}

fun stableIdFromKey(prefix: String, key: String): String {
    val digest = java.security.MessageDigest.getInstance("SHA-256")
        .digest(key.toByteArray(Charsets.UTF_8))
    val hex = digest.take(10).joinToString("") { "%02x".format(it) }
    return "${prefix}_$hex"
}
