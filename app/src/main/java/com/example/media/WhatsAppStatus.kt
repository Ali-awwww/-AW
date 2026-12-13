package com.example.media

import java.security.MessageDigest

/**
 * الجولة 22 (حزمة F) — «حالات واتساب»: حفظ الحالات التي
 * شاهدها المستخدم قبل انتهائها (واتساب يحذفها بعد 24 ساعة).
 *
 * هذا الملف منطق نقي خالٍ من واجهات Android (تصنيف/ترتيب/
 * كشف مسارات/منع تكرار) فيُختبر باختبارات وحدة عادية.
 * طبقة SAF النحيفة (قراءة أبناء المجلد عبر ContentResolver
 * والنسخ إلى التنزيلات) تعيش في MediaPlayerViewModel،
 * والواجهة في ui/screens/WhatsAppStatusScreen.kt.
 *
 * طريق الصلاحية المختار (الأقل طلباً والأصدق): منح مجلد
 * `.Statuses` نفسه عبر SAF ‏(ACTION_OPEN_DOCUMENT_TREE)
 * بإذن دائم — لا صلاحية جديدة في الـManifest إطلاقاً:
 * - ملفات `.Statuses` مخفية عن MediaStore (مجلد يبدأ بنقطة)
 *   فلا تنفع READ_MEDIA_VIDEO/AUDIO التي يملكها التطبيق
 *   أصلاً، وطلب READ_MEDIA_IMAGES لن يراها أيضاً.
 * - القراءة المباشرة بالمسار محجوبة في أندرويد الحديث
 *   (scoped storage: مجلد Android/media لتطبيق آخر)،
 *   وMANAGE_EXTERNAL_STORAGE طلب واسع مرفوض مبدئياً.
 * - منح SAF مقيّد بمجلد واحد اختاره المستخدم بنفسه،
 *   وقراءة فقط — لا حذف من مجلد واتساب أبداً، ولا رفع
 *   ولا مشاركة: الحفظ نسخ محلي فقط.
 */

/** نوع حالة واتساب كما تُعرض وتُحفظ. */
enum class WhatsAppStatusKind {
    VIDEO,
    IMAGE,
    AUDIO
}

/** حالة واحدة مقروءة من مجلد `.Statuses` — بيانات فقط. */
data class WhatsAppStatusItem(
    /** رابط المستند (SAF) أو ملف مباشر على الأجهزة القديمة. */
    val uri: String,
    val name: String,
    val kind: WhatsAppStatusKind,
    /** الحجم بالبايت؛ ‎-1 = غير معروف. */
    val sizeBytes: Long = -1L,
    /** وقت آخر تعديل (وقت وصول الحالة تقريباً)؛ 0 = غير معروف. */
    val modifiedMs: Long = 0L,
    /** مصدرها: «واتساب»/«واتساب أعمال»/«مجلد ممنوح». */
    val sourceLabel: String = "واتساب",
    /** مدة الفيديو/الصوت إن عُرفت؛ 0 = غير معروفة بعد. */
    val durationMs: Long = 0L
)

/** مسار معروف لمجلد حالات واتساب (نسبي لجذر التخزين). */
data class WhatsAppStatusSource(
    val label: String,
    val relativePath: String
)

/**
 * المسارات المعروفة لمجلد `.Statuses` بترتيب الأولوية:
 * الحديث أولاً (Android/media) ثم القديم قبل أندرويد 11.
 */
val WHATSAPP_STATUS_SOURCES: List<WhatsAppStatusSource> = listOf(
    WhatsAppStatusSource(
        "واتساب",
        "Android/media/com.whatsapp/WhatsApp/Media/.Statuses"
    ),
    WhatsAppStatusSource(
        "واتساب أعمال",
        "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/.Statuses"
    ),
    WhatsAppStatusSource(
        "واتساب",
        "WhatsApp/Media/.Statuses"
    ),
    WhatsAppStatusSource(
        "واتساب أعمال",
        "WhatsApp Business/Media/.Statuses"
    )
)

/** امتدادات صور الحالات (واتساب: jpg غالباً، وwebp للملصقات). */
val WHATSAPP_IMAGE_EXTENSIONS: Set<String> = setOf(
    "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif"
)

/** امتدادات صوت الحالات فوق قائمة المكتبة: opus صيغة واتساب. */
val WHATSAPP_AUDIO_EXTENSIONS: Set<String> =
    MEDIA_AUDIO_EXTENSIONS + setOf("opus", "amr")

/**
 * يصنّف ملف حالة من اسمه ونوع MIME: نوع MIME أولاً (أدق)،
 * والامتداد احتياط عند غيابه أو عموميته. يعيد null لما
 * ليس وسائط (‏.nomedia وملفات النظام داخل المجلد).
 */
fun classifyWhatsAppStatus(
    fileName: String,
    mimeType: String
): WhatsAppStatusKind? {
    val cleanName = fileName.trim()
    if (cleanName.isEmpty() || cleanName.startsWith(".")) return null
    val mime = mimeType.substringBefore(';').trim().lowercase()
    when {
        mime.startsWith("video/") -> return WhatsAppStatusKind.VIDEO
        mime.startsWith("image/") -> return WhatsAppStatusKind.IMAGE
        mime.startsWith("audio/") -> return WhatsAppStatusKind.AUDIO
    }
    return when (mediaExtensionOf(cleanName)) {
        in MEDIA_VIDEO_EXTENSIONS -> WhatsAppStatusKind.VIDEO
        in WHATSAPP_IMAGE_EXTENSIONS -> WhatsAppStatusKind.IMAGE
        in WHATSAPP_AUDIO_EXTENSIONS -> WhatsAppStatusKind.AUDIO
        else -> null
    }
}

/**
 * المسار النسبي من معرّف مستند SAF: ‏`primary:Android/media/…`
 * يعطي `Android/media/…`. حجم آخر غير primary (بطاقة SD)
 * يبقى مساره كما هو بعد النقطتين. بلا نقطتين يعاد كما هو.
 */
fun relativePathFromStatusDocId(docId: String): String =
    docId.substringAfter(':', docId).trim('/')

/** تطبيع مسار للمقارنة: شرطات موحّدة وبلا أطراف فارغة. */
internal fun normalizedStatusPath(path: String): String =
    path.replace('\\', '/').trim().trim('/')

/**
 * مصدر مجلد ممنوح من مساره النسبي: مطابقة تامة لأحد
 * المسارات المعروفة، أو مجلد أبٍ لها (منح المستخدم مجلد
 * Media أو WhatsApp بدل .Statuses نفسه فننزل إليه)، أو
 * null لمجلد لا علاقة له بواتساب.
 */
fun whatsAppStatusSourceForPath(relativePath: String): WhatsAppStatusSource? {
    val path = normalizedStatusPath(relativePath)
    if (path.isEmpty()) return null
    return WHATSAPP_STATUS_SOURCES.firstOrNull { source ->
        path.equals(source.relativePath, ignoreCase = true) ||
            source.relativePath.startsWith("$path/", ignoreCase = true)
    }
}

/** هل هذا المسار مجلد `.Statuses` نفسه (لا أباً له)؟ */
fun isStatusesDirPath(relativePath: String): Boolean =
    normalizedStatusPath(relativePath)
        .substringAfterLast('/')
        .equals(".Statuses", ignoreCase = true)

/**
 * مسار مجلد الحالات تحت مجلد ممنوح: إن كان الممنوح هو
 * `.Statuses` نفسه أعيد كما هو، وإن كان أباً معروفاً أُكمل
 * إلى مسار `.Statuses` الكامل، وإلا أُلحق `.Statuses`
 * بالمجلد الممنوح (محاولة صادقة واحدة، والفشل فارغ).
 */
fun statusesDirPathUnder(relativePath: String): String {
    val path = normalizedStatusPath(relativePath)
    if (isStatusesDirPath(path)) return path
    val source = whatsAppStatusSourceForPath(path)
    if (source != null &&
        source.relativePath.startsWith("$path/", ignoreCase = true)
    ) {
        return source.relativePath
    }
    return if (path.isEmpty()) ".Statuses" else "$path/.Statuses"
}

/** ترتيب الحالات: الأحدث أولاً، والاسم/الرابط كاسر تعادل ثابت. */
fun sortWhatsAppStatuses(
    items: List<WhatsAppStatusItem>
): List<WhatsAppStatusItem> = items.sortedWith(
    compareByDescending<WhatsAppStatusItem> { it.modifiedMs }
        .thenBy { it.name.lowercase() }
        .thenBy { it.uri }
)

/** تصفية بنوع واحد؛ null = الكل. الترتيب محفوظ. */
fun filterWhatsAppStatuses(
    items: List<WhatsAppStatusItem>,
    kind: WhatsAppStatusKind?
): List<WhatsAppStatusItem> =
    if (kind == null) items else items.filter { it.kind == kind }

/**
 * هوية حالة لمنع التكرار: الاسم + الحجم + وقت التعديل.
 * ثابتة عبر إعادة المسح ما دام الملف في مجلد واتساب،
 * وتختلف لحالتين مختلفتين ولو تشابه الاسم. إن غاب الحجم
 * والوقت معاً فالرابط نفسه هو الهوية (لا تخمين).
 */
fun whatsAppStatusIdentityKey(item: WhatsAppStatusItem): String =
    if (item.sizeBytes > 0 || item.modifiedMs > 0) {
        "${item.name.lowercase()}|${item.sizeBytes}|${item.modifiedMs}"
    } else {
        "uri|${item.uri}"
    }

/**
 * إزالة مكرر داخل قائمة واحدة (الحالة نفسها من واتساب
 * وواتساب أعمال، أو مجلد ممنوح مرتين): أول ظهور يبقى.
 */
fun dedupeWhatsAppStatuses(
    items: List<WhatsAppStatusItem>
): List<WhatsAppStatusItem> {
    val seen = mutableSetOf<String>()
    return items.filter { seen.add(whatsAppStatusIdentityKey(it)) }
}

/**
 * معرّف عنصر المكتبة الحتمي لحالة محفوظة: الحفظ الثاني
 * للحالة نفسها يجد العنصر نفسه فلا نسخة مكررة أبداً.
 */
fun whatsAppStatusLibraryItemId(item: WhatsAppStatusItem): String {
    val digest = MessageDigest.getInstance("SHA-256")
        .digest(whatsAppStatusIdentityKey(item).toByteArray(Charsets.UTF_8))
    val hex = digest.take(10).joinToString("") { "%02x".format(it) }
    return "wa_$hex"
}

/**
 * الجولة 23 (حزمة E) — تقليم سجل المحفوظة: كان ينمو
 * بلا حدّ في التفضيلات ويُقرأ كاملاً عند كل إقلاع.
 * الحالة تنتهي بعد 24 ساعة، فمفتاح وقت تعديله أقدم
 * من 90 يوماً لن يقابل حالة ظاهرة أبداً (إعادة
 * مشاركة الملف نفسه تعطيه وقتاً جديداً) — يُحذف.
 * مفاتيح `uri|` بلا وقت وغير القابلة للفكّ تبقى:
 * لا حذف بتخمين.
 */
fun pruneWhatsAppSavedKeys(
    keys: Set<String>,
    nowMs: Long,
    maxAgeMs: Long = 90L * 24 * 60 * 60 * 1000
): Set<String> = keys.filterTo(mutableSetOf()) { key ->
    if (key.startsWith("uri|")) return@filterTo true
    val modified = key.substringAfterLast('|')
        .toLongOrNull() ?: return@filterTo true
    modified <= 0L || nowMs - modified <= maxAgeMs
}

/**
 * هل الحالة محفوظة فعلاً؟ سجل المحفوظة (صور/الكل) أو
 * عنصر مكتبة بمعرّفها الحتمي (صوت/فيديو) — علامة صادقة
 * لا تُدّعى بلا دليل.
 */
fun isWhatsAppStatusSaved(
    item: WhatsAppStatusItem,
    savedKeys: Set<String>,
    libraryItemIds: Set<String>
): Boolean =
    whatsAppStatusIdentityKey(item) in savedKeys ||
        whatsAppStatusLibraryItemId(item) in libraryItemIds

/** خطة حفظ جماعي: ما يُنسخ فعلاً وما هو محفوظ أصلاً. */
data class WhatsAppStatusSavePlan(
    val toSave: List<WhatsAppStatusItem>,
    val alreadySaved: List<WhatsAppStatusItem>
)

/**
 * يخطط حفظاً (فردياً أو جماعياً) بلا تكرار: المحفوظ
 * يُستبعد، والمكرر داخل الدفعة نفسها يُنسخ مرة واحدة.
 */
fun planWhatsAppStatusSave(
    items: List<WhatsAppStatusItem>,
    savedKeys: Set<String>,
    libraryItemIds: Set<String>
): WhatsAppStatusSavePlan {
    val unique = dedupeWhatsAppStatuses(items)
    val (saved, fresh) = unique.partition {
        isWhatsAppStatusSaved(it, savedKeys, libraryItemIds)
    }
    return WhatsAppStatusSavePlan(toSave = fresh, alreadySaved = saved)
}

/** نوع MIME لنسخة محفوظة من امتدادها ونوعها. */
fun whatsAppStatusMimeType(item: WhatsAppStatusItem): String {
    val ext = mediaExtensionOf(item.name)
    mimeTypeForExtension(ext)?.let { return it }
    return when (ext) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "bmp" -> "image/bmp"
        "heic" -> "image/heic"
        "heif" -> "image/heif"
        "opus" -> "audio/opus"
        "amr" -> "audio/amr"
        else -> when (item.kind) {
            WhatsAppStatusKind.VIDEO -> "video/mp4"
            WhatsAppStatusKind.IMAGE -> "image/jpeg"
            WhatsAppStatusKind.AUDIO -> "audio/ogg"
        }
    }
}

/**
 * اسم ملف النسخة المحفوظة: اسم الحالة كما هو بعد تنقية
 * محارف المسار، مع إكمال امتداد صحيح إن غاب — فلا ملف
 * بلا امتداد يضيع نوعه في التنزيلات.
 */
fun whatsAppStatusSaveFileName(item: WhatsAppStatusItem): String {
    val cleaned = item.name
        .replace(Regex("[\\\\/:*?\"<>|]"), "_")
        .trim()
        .trim('.')
    val base = cleaned.ifBlank { "حالة-واتساب" }
    if (mediaExtensionOf(base).isNotEmpty()) return base
    val ext = when (item.kind) {
        WhatsAppStatusKind.VIDEO -> "mp4"
        WhatsAppStatusKind.IMAGE -> "jpg"
        WhatsAppStatusKind.AUDIO -> "opus"
    }
    return "$base.$ext"
}

/** نوع المكتبة المقابل؛ الصورة لا نوع لها في المكتبة (null). */
fun whatsAppStatusMediaType(kind: WhatsAppStatusKind): MediaType? =
    when (kind) {
        WhatsAppStatusKind.VIDEO -> MediaType.VIDEO
        WhatsAppStatusKind.AUDIO -> MediaType.AUDIO
        WhatsAppStatusKind.IMAGE -> null
    }

/**
 * وصف عمر الحالة عربياً («قبل ٥ دقائق» بأرقام غربية كما
 * بقية التطبيق): الحالات تنتهي بعد 24 ساعة فيهمّ عمرها.
 * وقت مجهول/مستقبلي يعيد "" فلا يُخترع عمر.
 */
fun whatsAppStatusAgeLabel(nowMs: Long, modifiedMs: Long): String {
    if (modifiedMs <= 0 || nowMs < modifiedMs) return ""
    val minutes = (nowMs - modifiedMs) / 60_000L
    return when {
        minutes < 1 -> "الآن"
        minutes < 60 -> "قبل $minutes دقيقة"
        minutes < 60 * 24 -> {
            val hours = minutes / 60
            if (hours == 1L) "قبل ساعة" else "قبل $hours ساعة"
        }
        else -> {
            val days = minutes / (60 * 24)
            if (days == 1L) "قبل يوم" else "قبل $days يوم"
        }
    }
}

/** حالة شاشة «حالات واتساب» كما تعرضها الواجهة بصدق. */
sealed interface WhatsAppStatusState {
    /** لم تُقرأ بعد (أول دخول يشغّل القراءة). */
    data object Idle : WhatsAppStatusState

    /** قراءة جارية في الخلفية. */
    data object Loading : WhatsAppStatusState

    /** لا منح SAF بعد ولا قراءة مباشرة ممكنة — زر المنح هو الطريق. */
    data object NoGrant : WhatsAppStatusState

    /** منح موجود لكن لا حالات مشاهدة الآن (أو واتساب غير مثبّت). */
    data class Empty(val grantedLabels: List<String>) : WhatsAppStatusState

    /** حالات جاهزة، الأحدث أولاً، بلا مكرر. */
    data class Ready(
        val items: List<WhatsAppStatusItem>,
        val grantedLabels: List<String>
    ) : WhatsAppStatusState

    /** فشل قراءة صريح بسببٍ يُعرض كما هو. */
    data class Failed(val reason: String) : WhatsAppStatusState
}

/**
 * ترميز حالة واحدة لسجل استئناف الحفظ بعد موت العملية
 * (PendingBackgroundTask): حقول بفاصل محرف تحكم لا يظهر
 * في الأسماء/الروابط المرمّزة.
 */
fun encodeWhatsAppStatusParam(item: WhatsAppStatusItem): String =
    listOf(
        item.uri,
        item.name,
        item.kind.name,
        item.sizeBytes.toString(),
        item.modifiedMs.toString(),
        item.sourceLabel,
        item.durationMs.toString()
    ).joinToString("\u0002")

/** فك ترميز [encodeWhatsAppStatusParam]؛ تالف يعيد null. */
fun decodeWhatsAppStatusParam(encoded: String): WhatsAppStatusItem? {
    val parts = encoded.split("\u0002")
    if (parts.size != 7 || parts[0].isBlank() || parts[1].isBlank()) {
        return null
    }
    val kind = runCatching {
        WhatsAppStatusKind.valueOf(parts[2])
    }.getOrNull() ?: return null
    return WhatsAppStatusItem(
        uri = parts[0],
        name = parts[1],
        kind = kind,
        sizeBytes = parts[3].toLongOrNull() ?: -1L,
        modifiedMs = parts[4].toLongOrNull() ?: 0L,
        sourceLabel = parts[5].ifBlank { "واتساب" },
        durationMs = parts[6].toLongOrNull() ?: 0L
    )
}
