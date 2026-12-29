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
 * الجولة 33 (حزمة D): سقف مجلدات التحقق من فراغ
 * ما وراء سقف الملفات/حد العمق — التحقق يقرأ
 * الأسماء فقط بحثاً عن وسائط كانت ستُجمع، وسقفه
 * يمنع شجرة فارغة عملاقة من تحويل المسح إلى
 * قراءة بلا حدّ؛ تجاوزه قصّ معلن بصدق.
 */
const val MAX_FOLDER_SCAN_VERIFY_DIRS = 5000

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

/**
 * الجولة 25 (حزمة D، صيد أخطاء): ملف مهملات/معلّق
 * نظامي — أندرويد يسمّي المحذوف في المهملات
 * `.trashed-<وقت>-<الاسم>` والمعلّق أثناء الكتابة
 * `.pending-<وقت>-<الاسم>`؛ مسح مجلد كان يستوردهما
 * مقاطع حية بعنوان مشوّه، والمحذوف يعود للمكتبة
 * من باب المجلد. يُتخطّى دائماً.
 */
fun isSystemTrashOrPendingFileName(name: String): Boolean {
    val lower = name.trim().lowercase()
    return lower.startsWith(".trashed-") ||
        lower.startsWith(".pending-")
}

/** قيمة `DocumentsContract.Document.MIME_TYPE_DIR`. */
const val FOLDER_DOC_MIME_DIR: String =
    "vnd.android.document/directory"

/**
 * البند 2166 — أعمدة مسح SAF الثلاثة إلزامية: غياب
 * عمود الاسم أو النوع كان يصير «Media» و«» فيبدو
 * المسح كاملاً فارغاً (مجلدات لا تُنزَل وملفات لا
 * تُصنَّف) وتفرّغ المزامنة قائمة المجلد. الغياب فشل
 * قراءة معلن كغياب عمود المعرّف تماماً، فيصير المسح
 * جزئياً ولا تُستبدَل القائمة بالناقص.
 */
fun requireFolderDocColumns(
    idCol: Int,
    nameCol: Int,
    mimeCol: Int
) {
    if (idCol < 0 || nameCol < 0 || mimeCol < 0) {
        throw IllegalStateException(
            "folder query missing document columns " +
                "id=$idCol name=$nameCol mime=$mimeCol"
        )
    }
}

/**
 * البند 2166 — صف واحد من مؤشر SAF: بلا معرّف، أو
 * بلا نوع وبلا اسم قابل للتصنيف (قد يكون مجلداً لا
 * يُنزَل)، أو مجلد بلا اسم (يستحيل فحص إخفائه) =
 * فشل قراءة جزئي معلن لا تخطٍّ صامت. بلا نوع لكن
 * باسم وسائط قابل للتصنيف يُجمَع بالامتداد، وبلا
 * اسم لكن بنوع وسائط يُجمَع بالاسم البديل القائم.
 */
fun folderDocEntry(
    docId: String?,
    name: String?,
    mimeType: String?
): FolderDocEntry {
    if (docId.isNullOrBlank()) {
        throw IllegalStateException(
            "folder query row without document id"
        )
    }
    val mime = mimeType.orEmpty()
    val displayName = name.orEmpty()
    if (mime.isBlank() &&
        classifyFolderMedia(displayName, "") == null
    ) {
        throw IllegalStateException(
            "folder query row without mime type or " +
                "classifiable name"
        )
    }
    if (mime == FOLDER_DOC_MIME_DIR &&
        displayName.isBlank()
    ) {
        throw IllegalStateException(
            "folder query directory without name"
        )
    }
    return FolderDocEntry(
        docId = docId,
        name = displayName.ifBlank { "Media" },
        mimeType = mime,
        isDirectory = mime == FOLDER_DOC_MIME_DIR
    )
}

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
    // الجولة 25 (حزمة D، صيد أخطاء): فشل قراءة مجلد
    // واحد كان يُبتلع كمجلد فارغ فيبدو المسح كاملاً،
    // فتستبدل المزامنة قائمة المجلد بنسخة ناقصة
    // وتحذف مقاطع المجلد الفاشل من القائمة. الفشل
    // يُعلَن الآن فيعرف المستدعي أن المسح جزئي.
    onFolderFailure: (String) -> Unit = {},
    // الجولة 29 (حزمة D، صيد أخطاء): قصّ العمق/العدد
    // كان صامتاً — مجلد أعمق من الحد أو أكبر من سقف
    // الملفات يبدو مسحاً كاملاً فتستبدل المزامنة قائمة
    // المجلد بنسخة مقصوصة وتحذف ما وراء القصّ منها.
    // القصّ يُعلَن الآن فيُعامَل المسح جزئياً كفشل مجلد.
    onTruncated: () -> Unit = {},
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
    // الجولة 30: مجلدات وراء حد العمق تُجمَع ولا
    // يُعلَن قصّها فوراً — قد تُزار لاحقاً من طريق
    // أقصر (اختصار/رابط عند المزوّد) فيُجمع محتواها
    // كاملاً ويكون إعلان القصّ كاذباً يمنع المزامنة.
    val depthTruncatedDirs = mutableSetOf<String>()
    var verifyBudget = MAX_FOLDER_SCAN_VERIFY_DIRS

    /**
     * الجولة 33 (حزمة D، صيد أخطاء): هل في شجرة
     * مجلد وراء السقف/العمق وسائط كانت ستُجمع
     * فعلاً؟ تحقق الجولة 32 كان مستوى واحداً:
     * مجلد فيه مجلد فارغ وحده «ذا صلة» فيُعلن
     * قصّاً كاذباً، ومجلد فارغ وراء حد العمق
     * قصّ كاذب دائم — في الحالتين لا تُزامَن
     * قائمة المجلد أبداً رغم اكتمال المسح.
     * البحث هنا في الشجرة كلها (أسماء فقط،
     * بلا جمع) باحترام المخفي/المستبعَد/المهملات
     * والمزار والمجموع، وبسقف مجلدات معلن.
     * فشل قراءة أو نفاد السقف = جزئي معلن.
     */
    fun subtreeHasCollectable(rootId: String): Boolean {
        val stack = mutableListOf(rootId)
        while (stack.isNotEmpty()) {
            if (shouldStop()) {
                throw kotlin.coroutines.cancellation
                    .CancellationException(
                        "folder scan cancelled"
                    )
            }
            val docId = stack.removeAt(stack.lastIndex)
            if (docId in visitedDirs) continue
            if (verifyBudget <= 0) return true
            verifyBudget--
            visitedDirs.add(docId)
            val children = try {
                listChildren(docId)
            } catch (e: kotlin.coroutines.cancellation
                .CancellationException
            ) {
                throw e
            } catch (_: Exception) {
                onFolderFailure(docId)
                return true
            }
            for (child in children) {
                if (child.isDirectory) {
                    if (!isHiddenFolderName(child.name) &&
                        !isExcludedDir(child.docId) &&
                        child.docId !in visitedDirs
                    ) {
                        stack.add(child.docId)
                    }
                } else if (
                    !isSystemTrashOrPendingFileName(
                        child.name
                    ) &&
                    classifyFolderMedia(
                        child.name, child.mimeType
                    ) != null &&
                    child.docId !in seenFiles
                ) {
                    return true
                }
            }
        }
        return false
    }

    fun walk(docId: String, depth: Int) {
        // الجولة 30 (حزمة D، صيد أخطاء): مجلد زُير
        // أصلاً من طريق أقصر ثم ظهر ثانية وراء حد
        // العمق/بعد بلوغ السقف كان يُعلن قصّاً رغم
        // أن محتواه جُمع كاملاً — مسح كامل يُقال
        // جزئياً فلا تُزامَن القائمة أبداً. المزار
        // يُحسم قبل حدّي القصّ.
        if (docId in visitedDirs) return
        if (depth > maxDepth) {
            // مجلد حقيقي وراء حد العمق لم يُقرأ بعد:
            // قصّ معلن في نهاية المسح إن لم يُزَر من
            // طريق أقصر (الجولتان 29 و30).
            depthTruncatedDirs.add(docId)
            return
        }
        if (found.size >= maxFiles) {
            // الجولة 32: بلوغ السقف تماماً ثم مجلد
            // فارغ ليس قصّاً. الجولة 33: التحقق في
            // الشجرة كلها لا مستوى واحداً — مجلدات
            // فارغة متداخلة لا تمنع المزامنة أبداً،
            // ووسائط حقيقية وراءها قصّ معلن.
            if (subtreeHasCollectable(docId)) {
                onTruncated()
            }
            return
        }
        if (!visitedDirs.add(docId)) return
        val children = try {
            listChildren(docId)
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (_: Exception) {
            onFolderFailure(docId)
            emptyList()
        }
        for ((childIndex, child) in children.withIndex()) {
            if (shouldStop()) {
                throw kotlin.coroutines.cancellation.CancellationException(
                    "folder scan cancelled"
                )
            }
            if (found.size >= maxFiles) {
                // قصّ عدد معلن إن بقي ما كان سيُجمع
                // فعلاً — بلوغ السقف تماماً عند آخر
                // ملف مسح كامل لا قصّ. الجولة 32:
                // مجلد باقٍ لا يُعلن قصّاً بمجرد
                // وجوده (قد يكون فارغاً)؛ يُزار
                // بمدخل walk فيتحقق من أبنائه، وملف
                // وسائط جديد باقٍ قصّ حقيقي فوراً.
                for (rest in children.subList(
                    childIndex, children.size
                )) {
                    if (rest.isDirectory) {
                        if (!isHiddenFolderName(rest.name) &&
                            !isExcludedDir(rest.docId)
                        ) {
                            walk(rest.docId, depth + 1)
                        }
                    } else if (
                        !isSystemTrashOrPendingFileName(
                            rest.name
                        ) &&
                        classifyFolderMedia(
                            rest.name, rest.mimeType
                        ) != null &&
                        rest.docId !in seenFiles
                    ) {
                        onTruncated()
                        return
                    }
                }
                return
            }
            if (child.isDirectory) {
                if (isHiddenFolderName(child.name)) continue
                if (isExcludedDir(child.docId)) continue
                walk(child.docId, depth + 1)
            } else if (!isSystemTrashOrPendingFileName(child.name) &&
                classifyFolderMedia(child.name, child.mimeType) != null &&
                seenFiles.add(child.docId)
            ) {
                found.add(child)
                onProgress(found.size)
            }
        }
    }

    walk(rootDocId, 0)
    // الجولة 33: مجلد وراء حد العمق لم يُزَر من
    // طريق أقصر يُتحقق من شجرته قبل إعلان القصّ:
    // الفارغ/المستبعَد وحده اكتمال لا قصّ.
    if (depthTruncatedDirs.any {
            it !in visitedDirs && subtreeHasCollectable(it)
        }
    ) {
        onTruncated()
    }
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
            // الجولة 25 (أداء): مقارنة مقطع الرقم في
            // موضعه بلا سلاسل وسيطة — كان كل مقارنة
            // فرز تبني 4 سلاسل لكل مقطع رقم (substring
            // وmap وjoin وtrim) في فرز آلاف العناوين
            // المرقّمة. الدلالة حرفياً: أصفار بادئة
            // تُتجاهل، الطول الفعّال أولاً، ثم القيم
            // رقماً رقماً.
            var endA = i
            while (endA < a.length && digitValue(a[endA]) != null) endA++
            var endB = j
            while (endB < b.length && digitValue(b[endB]) != null) endB++
            var startA = i
            while (startA < endA && digitValue(a[startA]) == 0) startA++
            var startB = j
            while (startB < endB && digitValue(b[startB]) == 0) startB++
            val lenA = endA - startA
            val lenB = endB - startB
            if (lenA != lenB) return lenA.compareTo(lenB)
            var k = 0
            while (k < lenA) {
                val byDigit = digitValue(a[startA + k])!!
                    .compareTo(digitValue(b[startB + k])!!)
                if (byDigit != 0) return byDigit
                k++
            }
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
