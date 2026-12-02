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
 */
val FOLDER_AUDIO_EXTENSIONS: Set<String> = setOf(
    "mp3", "m4a", "wav", "aac", "flac", "ogg",
    "opus", "mka", "wma", "aiff"
)

/**
 * امتدادات الفيديو المقبولة في مسح المجلدات (البند 82).
 * القائمة القديمة: mp4/mkv/mov/webm.
 * أُضيفت: avi/flv/3gp.
 */
val FOLDER_VIDEO_EXTENSIONS: Set<String> = setOf(
    "mp4", "mkv", "mov", "webm",
    "avi", "flv", "3gp"
)

/**
 * يصنّف ملفاً من اسمه ونوع MIME. نوع MIME أولاً (أدق عند توفّره)،
 * والامتداد احتياط عند غيابه أو عموميته (مثل application/octet-stream).
 * يعيد null لغير ملفات الوسائط. الامتداد يُقارَن دون حساسية لحالة الأحرف.
 */
fun classifyFolderMedia(fileName: String, mimeType: String): MediaType? {
    if (mimeType.startsWith("audio/")) return MediaType.AUDIO
    if (mimeType.startsWith("video/")) return MediaType.VIDEO
    val extension = fileName.substringAfterLast('.', "").lowercase()
    return when (extension) {
        in FOLDER_AUDIO_EXTENSIONS -> MediaType.AUDIO
        in FOLDER_VIDEO_EXTENSIONS -> MediaType.VIDEO
        else -> null
    }
}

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
 */
fun collectFolderMediaDocs(
    rootDocId: String,
    maxDepth: Int = MAX_FOLDER_SCAN_DEPTH,
    maxFiles: Int = MAX_FOLDER_SCAN_FILES,
    listChildren: (String) -> List<FolderDocEntry>
): List<FolderDocEntry> {
    val found = mutableListOf<FolderDocEntry>()

    fun walk(docId: String, depth: Int) {
        if (depth > maxDepth || found.size >= maxFiles) return
        val children = runCatching { listChildren(docId) }.getOrDefault(emptyList())
        for (child in children) {
            if (found.size >= maxFiles) return
            if (child.isDirectory) {
                if (isHiddenFolderName(child.name)) continue
                walk(child.docId, depth + 1)
            } else if (classifyFolderMedia(child.name, child.mimeType) != null) {
                found.add(child)
            }
        }
    }

    walk(rootDocId, 0)
    return found
}
