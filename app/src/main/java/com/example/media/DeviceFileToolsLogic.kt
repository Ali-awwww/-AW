package com.example.media

import java.util.Locale

/**
 * منطق أدوات الملفات الفيزيائية النقي (طلب علي 2026-12-27 مع
 * لقطات النموذج: create/delete/move/copy/rename لمجلدات
 * وملفات حقيقية تظهر في مدير ملفات الهاتف، حذف جماعي
 * delete_person_folders، تنظيف clean_non_scholar_folders).
 *
 * أمان صارم قبل أي تنفيذ: مسارات نسبية داخل جذور مستخدم
 * مسموحة فقط، لا جذر ولا نظام ولا «..» ولا Android/data،
 * لا كتابة فوق موجود (إعادة تسمية تلقائية معلنة)، نتيجة
 * لكل عنصر، وسجل عمليات بتراجع حيث يمكن. لا حذف صامت
 * أبداً: كل حذف/نقل فيزيائي خلف بطاقة تأكيد واحدة واضحة
 * تبين العدد.
 */

// --------------------------------------------------------------------
// تحقق المسارات
// --------------------------------------------------------------------

/** جذور تخزين المستخدم المسموحة لأدوات الملفات الفيزيائية. */
val DEVICE_FILE_ALLOWED_ROOTS = setOf(
    "Music", "Movies", "Download", "Downloads", "Documents",
    "Podcasts", "Audiobooks", "Recordings", "DCIM", "Pictures"
)

/** مجلدات نظام/تطبيقات محظورة أينما ظهرت في المسار. */
private val DEVICE_FILE_FORBIDDEN_SEGMENTS = setOf(
    "android", "data", "obb", "system", ".thumbnails", ".trash"
)

const val DEVICE_FILE_MAX_DEPTH = 6
const val DEVICE_FILE_MAX_SEGMENT_LENGTH = 100

sealed interface DevicePathResult {
    data class Ok(val relativePath: String) : DevicePathResult
    data class Rejected(val errorCode: String, val arabicMessage: String) : DevicePathResult
}

private fun rejected(code: String, message: String) =
    DevicePathResult.Rejected(code, message)

/**
 * تطبيع وتحقق مسار نسبي داخل تخزين المستخدم (مثل
 * `Music/Sheiks/عبد الرزاق`). يرفض: الفراغ، المطلق
 * (`/storage/...` أو `C:`)، «..» و«.»، الشرطة الخلفية،
 * مقاطع مخفية أو نظامية، جذراً خارج القائمة المسموحة،
 * وعمقاً/طولاً مفرطين. [requireSubfolder] للحذف وإعادة
 * التسمية: الجذر المسموح نفسه (Music) لا يُحذف ولا يُعاد
 * تسميته أبداً.
 */
fun validateDeviceRelativePath(
    raw: String,
    requireSubfolder: Boolean = false
): DevicePathResult {
    val input = raw.trim()
    if (input.isBlank()) {
        return rejected("path_empty", "المسار فارغ؛ حدّد مجلداً مثل Music/Sheiks/اسم الشيخ.")
    }
    if (input.startsWith("/") || input.startsWith("\\") ||
        Regex("^[A-Za-z]:").containsMatchIn(input) ||
        input.contains("://")
    ) {
        return rejected(
            "path_absolute",
            "المسارات المطلقة مرفوضة؛ استخدم مساراً نسبياً داخل التخزين مثل Music/Sheiks."
        )
    }
    if (input.contains('\\')) {
        return rejected("path_backslash", "استخدم «/» لفصل المجلدات لا الشرطة الخلفية.")
    }
    if (input.any { it.code < 32 || it.code == 127 }) {
        return rejected("path_control", "المسار يحوي محارف تحكم غير مسموحة.")
    }
    val segments = input.split('/').map { it.trim() }.filter { it.isNotEmpty() }
    if (segments.isEmpty()) {
        return rejected("path_empty", "المسار فارغ؛ حدّد مجلداً مثل Music/Sheiks/اسم الشيخ.")
    }
    if (segments.size > DEVICE_FILE_MAX_DEPTH) {
        return rejected(
            "path_too_deep",
            "المسار عميق جداً (${segments.size} مستويات، الحد $DEVICE_FILE_MAX_DEPTH)."
        )
    }
    for (segment in segments) {
        when {
            segment == ".." || segment == "." ->
                return rejected("path_traversal", "مقطع «$segment» مرفوض: لا خروج عن مكتبة المستخدم.")
            segment.startsWith(".") ->
                return rejected("path_hidden", "المجلدات المخفية («$segment») خارج نطاق أدوات المنظّم.")
            segment.lowercase(Locale.ROOT) in DEVICE_FILE_FORBIDDEN_SEGMENTS ->
                return rejected("path_system", "«$segment» مجلد نظام/تطبيقات لا تلمسه أدوات المنظّم.")
            segment.length > DEVICE_FILE_MAX_SEGMENT_LENGTH ->
                return rejected("path_segment_long", "اسم «${segment.take(24)}…» أطول من $DEVICE_FILE_MAX_SEGMENT_LENGTH محرفاً.")
            segment.any { it in "<>:\"|?*" } ->
                return rejected("path_bad_chars", "الاسم «$segment» يحوي محارف لا يقبلها نظام الملفات (<>:\"|?*).")
            segment.endsWith(".") || segment.endsWith(" ") ->
                return rejected("path_bad_ending", "الاسم «$segment» ينتهي بنقطة أو مسافة، وهو غير صالح.")
        }
    }
    val root = segments.first()
    val canonicalRoot = DEVICE_FILE_ALLOWED_ROOTS.firstOrNull {
        it.equals(root, ignoreCase = true)
    } ?: return rejected(
        "path_root_not_allowed",
        "الجذر «$root» خارج مكتبة المستخدم المسموحة؛ المسموح: " +
            DEVICE_FILE_ALLOWED_ROOTS.joinToString("، ") + "."
    )
    if (requireSubfolder && segments.size < 2) {
        return rejected(
            "path_root_protected",
            "«$canonicalRoot» مجلد رئيسي في الهاتف لا يُحذف ولا يُعاد تسميته؛ حدّد مجلداً داخله."
        )
    }
    return DevicePathResult.Ok(
        (listOf(canonicalRoot) + segments.drop(1)).joinToString("/")
    )
}

/** تحقق اسم مفرد (مجلد/ملف جديد) بلا فواصل مسار. */
fun validateDeviceName(raw: String): DevicePathResult {
    val name = raw.trim()
    if (name.isBlank()) return rejected("name_empty", "الاسم الجديد فارغ.")
    if (name.contains('/') || name.contains('\\')) {
        return rejected("name_has_separator", "الاسم لا يحوي فواصل مسار؛ اكتب الاسم وحده.")
    }
    // إعادة استعمال قواعد مقطع واحد عبر مسار اصطناعي آمن.
    return when (val r = validateDeviceRelativePath("Music/$name")) {
        is DevicePathResult.Ok ->
            DevicePathResult.Ok(r.relativePath.substringAfter("Music/"))
        is DevicePathResult.Rejected -> r
    }
}

/**
 * سياسة تعارض الأسماء المعلنة: لا كتابة فوق موجود أبداً؛
 * الاسم المشغول يأخذ لاحقة « (1)» ثم « (2)» قبل الامتداد،
 * ويُبلَّغ الاسم الفعلي في نتيجة الأداة وبطاقة التأكيد.
 */
fun resolveCollisionName(existingNames: Collection<String>, desired: String): String {
    val taken = existingNames.map { it.lowercase(Locale.ROOT) }.toSet()
    if (desired.lowercase(Locale.ROOT) !in taken) return desired
    val dot = desired.lastIndexOf('.')
    val base = if (dot > 0) desired.substring(0, dot) else desired
    val ext = if (dot > 0) desired.substring(dot) else ""
    var n = 1
    while (true) {
        val candidate = "$base ($n)$ext"
        if (candidate.lowercase(Locale.ROOT) !in taken) return candidate
        n++
    }
}

// --------------------------------------------------------------------
// نتائج لكل عنصر وأخطاء مصنفة
// --------------------------------------------------------------------

enum class DeviceFileOpKind {
    CREATE_FOLDER, DELETE_FOLDER, MOVE_FILE, COPY_FILE,
    RENAME_FOLDER, RENAME_FILE, DELETE_PERSON_FOLDERS,
    CLEAN_EMPTY, CLEAN_NON_SCHOLAR, UNDO
}

data class DeviceFileOutcome(
    val label: String,
    val ok: Boolean,
    val detailArabic: String,
    val errorCode: String? = null,
    val hintArabic: String? = null
)

data class DeviceFileBatchResult(
    val outcomes: List<DeviceFileOutcome>
) {
    val successCount: Int get() = outcomes.count { it.ok }
    val failureCount: Int get() = outcomes.count { !it.ok }
    val allOk: Boolean get() = outcomes.isNotEmpty() && failureCount == 0

    /** ملخص عربي بنتيجة كل عنصر فاشل وسببه وخطوته التالية. */
    fun arabicSummary(doneLabel: String): String = buildString {
        append(doneLabel)
        append(": نجح $successCount من ${outcomes.size}")
        if (failureCount > 0) {
            append("، وفشل $failureCount: ")
            append(
                outcomes.filterNot { it.ok }.joinToString("؛ ") { o ->
                    "«${o.label}» ${o.detailArabic}" +
                        (o.hintArabic?.let { " — $it" } ?: "")
                }
            )
        }
        append(".")
    }
}

/** أخطاء أدوات الملفات: سبب عربي مصنف وخطوة تالية، لا خام أبداً. */
fun deviceFileError(code: String): Pair<String, String> = when (code) {
    "permission_all_files" ->
        "لا صلاحية كتابة على هذا المسار في التخزين المشترك." to
            "فعّل «الوصول إلى جميع الملفات» من قسم حالات واتساب في التطبيق ثم أعد المحاولة."
    "not_found" ->
        "الهدف غير موجود على التخزين." to
            "ابحث مجدداً بـ search_media أو تحقق من المسار؛ ربما نُقل أو حُذف خارج التطبيق."
    "no_physical_path" ->
        "هذا العنصر بلا ملف فيزيائي على الهاتف (رابط/بث أو منح SAF فقط)." to
            "نزّله أولاً أو اختر عنصراً محلياً من المكتبة."
    "mediastore_rejected" ->
        "رفض MediaStore العملية لأن الملف ليس من إنشاء التطبيق." to
        "فعّل «الوصول إلى جميع الملفات» ثم أعد المحاولة."
    "io_error" ->
        "فشلت عملية الملفات أثناء التنفيذ." to
            "تحقق من مساحة التخزين الحرة ثم أعد المحاولة؛ لم يُكتب فوق أي ملف موجود."
    "already_exists" ->
        "يوجد عنصر بهذا الاسم في الوجهة." to
            "سيُعاد تسمية المنقول تلقائياً بلاحقة رقمية عند التأكيد، أو اختر وجهة أخرى."
    "same_location" ->
        "الملف موجود في الوجهة نفسها أصلاً." to "اختر مجلد وجهة مختلفاً."
    else ->
        "تعذّرت عملية الملفات." to "أعد المحاولة؛ إن تكرر الخطأ جرّب مجلد وجهة آخر."
}

fun deviceFileFailure(label: String, code: String): DeviceFileOutcome {
    val (message, hint) = deviceFileError(code)
    return DeviceFileOutcome(label, ok = false, message, code, hint)
}

// --------------------------------------------------------------------
// حذف جماعي لمجلدات الأشخاص (افتراضية داخل التطبيق)
// --------------------------------------------------------------------

enum class BulkFolderDeleteStatus { WILL_DELETE, NOT_FOUND, DUPLICATE }

data class BulkFolderDeleteOutcome(
    val folderId: String,
    val folderName: String?,
    val itemCount: Int,
    val status: BulkFolderDeleteStatus
)

data class BulkPersonFolderDeletePlan(
    val outcomes: List<BulkFolderDeleteOutcome>,
    val foldersBefore: List<AiPersonFolder>,
    val foldersAfter: List<AiPersonFolder>
) {
    val deleteCount: Int
        get() = outcomes.count { it.status == BulkFolderDeleteStatus.WILL_DELETE }
    val totalItems: Int
        get() = outcomes.filter { it.status == BulkFolderDeleteStatus.WILL_DELETE }
            .sumOf { it.itemCount }
    val notFoundCount: Int
        get() = outcomes.count { it.status == BulkFolderDeleteStatus.NOT_FOUND }
    val duplicateCount: Int
        get() = outcomes.count { it.status == BulkFolderDeleteStatus.DUPLICATE }
}

const val BULK_DELETE_MAX_FOLDERS = 200

/**
 * خطة حذف جماعي نقية: نتيجة لكل معرّف (سيُحذف/غير
 * موجود/مكرر)، ولقطة ما قبل الحذف للتراجع عن الدفعة.
 * حذف مجلد شخص لا يحذف الملفات الأصلية أبداً.
 */
fun planBulkPersonFolderDelete(
    folders: List<AiPersonFolder>,
    folderIds: List<String>
): BulkPersonFolderDeletePlan {
    val byId = folders.associateBy { it.id }
    val seen = mutableSetOf<String>()
    val outcomes = mutableListOf<BulkFolderDeleteOutcome>()
    val toDelete = mutableSetOf<String>()
    for (rawId in folderIds.take(BULK_DELETE_MAX_FOLDERS)) {
        val id = rawId.trim()
        if (id.isBlank()) continue
        val folder = byId[id]
        when {
            !seen.add(id) -> outcomes += BulkFolderDeleteOutcome(
                id, folder?.name, folder?.itemIds?.size ?: 0,
                BulkFolderDeleteStatus.DUPLICATE
            )
            folder == null -> outcomes += BulkFolderDeleteOutcome(
                id, null, 0, BulkFolderDeleteStatus.NOT_FOUND
            )
            else -> {
                outcomes += BulkFolderDeleteOutcome(
                    id, folder.name, folder.itemIds.size,
                    BulkFolderDeleteStatus.WILL_DELETE
                )
                toDelete += id
            }
        }
    }
    return BulkPersonFolderDeletePlan(
        outcomes = outcomes,
        foldersBefore = folders,
        foldersAfter = folders.filterNot { it.id in toDelete }
    )
}

// --------------------------------------------------------------------
// كشف مجلدات لا تمثل علماء/شيوخاً (للعرض والتأكيد فقط)
// --------------------------------------------------------------------

data class NonScholarCandidate(
    val folderId: String,
    val folderName: String,
    val itemCount: Int,
    val reasonArabic: String
)

private val NON_SCHOLAR_KEYWORDS = listOf(
    "youtube", "facebook", "instagram", "tiktok", "telegram",
    "whatsapp", "twitter", "snapchat", "قناة", "channel",
    "منصة", "platform", "official", "رسمية", "tv", "radio",
    "إذاعة", "شبكة", "network", "media", "ميديا", "studio",
    "استوديو", "download", "downloads", "تنزيلات", "unknown",
    "غير مصنّف", "غير مصنف", "misc", "متنوعات", "عام",
    "general", "new folder", "مجلد جديد", "untitled",
    "بدون عنوان", "audio", "video", "music", "files",
    "ملفات", "صوتيات", "فيديوهات", "مقاطع", "clips",
    "shorts", "reels", "status", "حالات", "podcast", "بودكاست"
)

private val SCHOLAR_HONORIFICS = listOf(
    "الشيخ", "شيخ", "الدكتور", "دكتور", "الأستاذ", "استاذ",
    "القارئ", "قارئ", "العلامة", "الإمام", "امام", "المفتي",
    "الحافظ", "المقرئ", "الداعية", "الخطيب"
)

/**
 * تصنيف محافظ: يعيد سبباً عربياً إن بدا اسم المجلد قناة
 * عامة/منصة/اسماً عشوائياً لا اسم عالم أو شيخ، وnull إن
 * بدا اسم شخص. لا حذف تلقائياً أبداً — المرشحات تُعرض
 * دفعة واحدة في بطاقة تأكيد والمستخدم يقرر. المجلدات
 * اليدوية (MANUAL) لا تُرشَّح أبداً، وأسماء بألقاب علمية
 * أو اسمين عربيين فأكثر لا تُرشَّح إلا بكلمة منصة صريحة.
 */
fun classifyNonScholarFolder(folder: AiPersonFolder): NonScholarCandidate? {
    if (folder.matchSource == AiAudioMatchSource.MANUAL) return null
    val name = folder.name.trim()
    fun candidate(reason: String) =
        NonScholarCandidate(folder.id, name, folder.itemIds.size, reason)
    if (name.isBlank()) return candidate("اسم فارغ لا يمثل شخصاً")
    val lower = name.lowercase(Locale.ROOT)
    val normalized = normalizePersonName(name)
    val hasHonorific = SCHOLAR_HONORIFICS.any {
        name.contains(it) || normalized.contains(normalizePersonName(it))
    }
    val keyword = NON_SCHOLAR_KEYWORDS.firstOrNull { kw ->
        lower.contains(kw) || normalized.contains(normalizePersonName(kw))
    }
    if (keyword != null && !hasHonorific) {
        return candidate("يحوي «$keyword»: يبدو قناة/منصة/تصنيفاً عاماً لا اسم عالم")
    }
    if (hasHonorific) return null
    // اسم ملف/معرّف عشوائي: أرقام ورموز تهيمن أو نمط كاميرا/تنزيل.
    val letters = name.count { it.isLetter() }
    val digits = name.count { it.isDigit() }
    val symbols = name.count { !it.isLetterOrDigit() && !it.isWhitespace() }
    if (Regex("^(vid|aud|img|dsc|rec|voice)[-_ ]?\\d+", RegexOption.IGNORE_CASE)
            .containsMatchIn(name) ||
        name.contains("://") || name.contains(".com") || name.contains('@')
    ) {
        return candidate("نمط اسم ملف/رابط لا اسم شخص")
    }
    if (digits > 0 && digits >= letters) {
        return candidate("أرقام تهيمن على الاسم: يبدو معرّفاً عشوائياً")
    }
    if (symbols >= 3 && symbols >= letters / 2) {
        return candidate("رموز كثيرة في الاسم: لا يشبه اسم عالم")
    }
    // كلمة لاتينية واحدة قصيرة بلا مسافة: غالباً تصنيف/منصة،
    // بينما أسماء العلماء عند علي عربية أو مركبة.
    val tokens = name.split(Regex("\\s+")).filter { it.isNotBlank() }
    val arabicTokens = tokens.count { t -> t.any { it in '\u0600'..'\u06FF' } }
    if (arabicTokens == 0 && tokens.size == 1 && letters in 1..12) {
        return candidate("كلمة لاتينية مفردة: تبدو تصنيفاً لا اسم عالم")
    }
    if (arabicTokens == 1 && tokens.size == 1 && letters <= 3) {
        return candidate("اسم عربي قصير جداً من كلمة واحدة: لا يمثل عالماً معروفاً")
    }
    return null
}

/** مرشحو التنظيف دفعة واحدة، الأكبر أولاً لعرض أوضح. */
fun findNonScholarFolders(
    folders: List<AiPersonFolder>
): List<NonScholarCandidate> =
    folders.mapNotNull(::classifyNonScholarFolder)
        .sortedByDescending { it.itemCount }

// --------------------------------------------------------------------
// سجل العمليات والتراجع
// --------------------------------------------------------------------

/**
 * خطوة تراجع واحدة قابلة للتنفيذ فيزيائياً. الحذف النهائي
 * وحده بلا تراجع؛ حذف المجلد الافتراضي يمر بسلة التطبيق
 * فيُستعاد منها، وحذف مجلدات الأشخاص يُستعاد من لقطة.
 */
sealed interface FileUndoStep {
    /** حذف مجلد أُنشئ (إن كان فارغاً وقت التراجع). */
    data class RemoveCreatedFolder(val relativePath: String) : FileUndoStep

    /** نقل ملف/مجلد من موضعه الحالي عودة إلى موضعه الأصلي. */
    data class MoveBack(val currentRelativePath: String, val originalRelativePath: String) :
        FileUndoStep

    /** حذف نسخة أُنشئت بالنسخ (إلى السلة). */
    data class RemoveCopy(val relativePath: String) : FileUndoStep

    /** استعادة مجلد/ملف من سلة التطبيق إلى موضعه الأصلي. */
    data class RestoreFromTrash(val trashRelativePath: String, val originalRelativePath: String) :
        FileUndoStep
}

data class FileOpLogEntry(
    val id: String,
    val timestampMs: Long,
    val kind: DeviceFileOpKind,
    val descriptionArabic: String,
    val undoSteps: List<FileUndoStep>,
    val undone: Boolean = false
) {
    val undoable: Boolean get() = undoSteps.isNotEmpty() && !undone
}

const val FILE_OP_LOG_MAX_ENTRIES = 50
const val FILE_TRASH_RETENTION_DAYS = 7L
