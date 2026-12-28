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
 * طريق الصلاحية (طلب علي 2026-12-22 «اجعله يحدد
 * المجلد لوحده»): التطبيق نفسه يحدّد مجلدي `.Statuses`
 * لواتساب وواتساب أعمال من المسارات المعروفة ويقرأهما
 * مباشرة، بلا منتقي مجلدات وبلا منح منفصل لكل تطبيق.
 * الاستثناء الوحيد موافقة نظام أندرويد الواحدة على
 * «الوصول إلى جميع الملفات» (MANAGE_EXTERNAL_STORAGE
 * في أندرويد 11+) التي لا يمكن تجاوزها؛ تُطلب فقط من
 * زر «تفعيل الوصول التلقائي» في قسم الحالات. من يرفض
 * الإذن الواسع يبقى له منح مجلد SAF احتياطياً ثانوياً.
 * ملفات `.Statuses` مخفية عن MediaStore (مجلد يبدأ
 * بنقطة) فلا تنفع صلاحيات الوسائط. قراءة فقط — لا حذف
 * من مجلد واتساب أبداً، ولا رفع ولا مشاركة: الحفظ نسخ
 * محلي فقط.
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

/**
 * مرشّحو مجلد الحالات تحت مجلد ممنوح، بمسارات نسبية
 * ووسوم مصدرها (الجولة 23 حزمة A — صيد أخطاء):
 * - الممنوح `.Statuses` نفسه: هو وحده.
 * - الممنوح أبٌ معروف (Media/WhatsApp/Android/media…):
 *   كل `.Statuses` معروف تحته — منح `Android/media`
 *   يشمل واتساب وواتساب أعمال معاً، وكان المسار الأول
 *   وحده يُقرأ فيضيع الثاني بصمت. ولا سقوط لقراءة
 *   الأب نفسه: ملفات شاردة في Media ليست حالات.
 * - مجلد مخصص مجهول: `.Statuses` تحته أولاً ثم هو
 *   نفسه (اختيار المستخدم الصريح)، بوسم «مجلد ممنوح»
 *   الصادق لا «واتساب».
 */
fun whatsAppStatusCandidatePaths(
    relativePath: String
): List<Pair<String, String>> {
    val path = normalizedStatusPath(relativePath)
    if (isStatusesDirPath(path)) {
        val label = whatsAppStatusSourceForPath(path)?.label
            ?: "مجلد ممنوح"
        return listOf(path to label)
    }
    val knownUnder = WHATSAPP_STATUS_SOURCES.filter { source ->
        path.isEmpty() ||
            source.relativePath.startsWith("$path/", ignoreCase = true)
    }
    if (knownUnder.isNotEmpty()) {
        return knownUnder.map { it.relativePath to it.label }
    }
    return listOf(
        "$path/.Statuses" to "مجلد ممنوح",
        path to "مجلد ممنوح"
    )
}

/**
 * حالات قابلة للحفظ فعلاً: ملف حجمه صفر ناقص/تالف
 * (حالة تُنزَّل الآن أو بقايا) — عرضه و«حفظه» يصنع
 * نسخة فارغة كاذبة في التنزيلات والمكتبة. الحجم
 * المجهول (-1) يبقى: لا دليل على فساده.
 */
fun filterUsableWhatsAppStatuses(
    items: List<WhatsAppStatusItem>
): List<WhatsAppStatusItem> = items.filter { it.sizeBytes != 0L }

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
 * الجولة 30 (حزمة D، صيد أخطاء) — هل الحالتان
 * الحالة نفسها رغم اختلاف ما عُرف عنهما؟ مفتاح
 * الهوية يحمل الحجم/الوقت كما قُرئا: قراءة SAF بلا
 * حجم (-1) وقراءة مباشرة بالحجم للملف نفسه كانتا
 * هويتين مختلفتين فتظهر الحالة مكررة وتُحفظ
 * مرتين. المطابقة المتسامحة: الاسم نفسه، والحجم
 * متفق أو أحدهما مجهول، والوقت متفق أو أحدهما
 * مجهول — معلومتان متعارضتان معروفتان = حالتان.
 */
fun whatsAppStatusSameIdentity(
    a: WhatsAppStatusItem,
    b: WhatsAppStatusItem
): Boolean =
    a.name.lowercase() == b.name.lowercase() &&
        (a.sizeBytes <= 0 || b.sizeBytes <= 0 ||
            a.sizeBytes == b.sizeBytes) &&
        (a.modifiedMs <= 0 || b.modifiedMs <= 0 ||
            a.modifiedMs == b.modifiedMs)

/**
 * إزالة مكرر داخل قائمة واحدة (الحالة نفسها من واتساب
 * وواتساب أعمال، أو مجلد ممنوح مرتين، أو SAF وقراءة
 * مباشرة بحقول معروفة مختلفة — الجولة 30): أول
 * موضع يبقى، لكن النسخة الأغنى بالحقول المعروفة
 * تحلّ فيه (حجم/وقت/مدة) فلا يضيع ما عُرف.
 */
fun dedupeWhatsAppStatuses(
    items: List<WhatsAppStatusItem>
): List<WhatsAppStatusItem> {
    fun richness(item: WhatsAppStatusItem): Int =
        (if (item.sizeBytes > 0) 1 else 0) +
            (if (item.modifiedMs > 0) 1 else 0) +
            (if (item.durationMs > 0) 1 else 0)
    // الجولة 30 (أداء): التجميع بالاسم أولاً —
    // المطابقة المتسامحة تشترط الاسم نفسه فلا
    // مقارنة عبر أسماء مختلفة أصلاً؛ بلا تجميع
    // كانت المقارنات تربيعية مع تخفيض حالة الاسم
    // عند كل مقارنة (قياس 500 حالة في ملف القياس).
    val kept = mutableListOf<WhatsAppStatusItem>()
    val keptIndexByName =
        HashMap<String, MutableList<Int>>()
    // الجولة 34 (حزمة ج، عيب كونان): المطابقة
    // المتسامحة متعدّية عبر قراءة ناقصة الحقول —
    // (حجم مجهول، وقت 1000) ثم (100، وقت مجهول)
    // ثم (200، 1000) كانت تُدمج ثلاثتها في واحدة
    // رغم تعارض الحجمين المعلومين، وبتغيّر الترتيب
    // تبقى اثنتان. الحقول المعروفة للمجموعة
    // المدمجة تُثبَّت وتُقارن بها كل قراءة لاحقة،
    // فما عارض معلوماً مثبتاً حالة أخرى مهما
    // توسطته قراءة ناقصة.
    val groupKnownSize = mutableListOf<Long?>()
    val groupKnownModified = mutableListOf<Long?>()
    fun matchesGroup(index: Int, item: WhatsAppStatusItem): Boolean {
        val knownSize = groupKnownSize[index]
        val knownModified = groupKnownModified[index]
        return (knownSize == null || item.sizeBytes <= 0 ||
            item.sizeBytes == knownSize) &&
            (knownModified == null || item.modifiedMs <= 0 ||
                item.modifiedMs == knownModified)
    }
    for (item in items) {
        val nameKey = item.name.lowercase()
        val candidates = keptIndexByName[nameKey].orEmpty()
        val index = candidates.firstOrNull {
            matchesGroup(it, item)
        }
        if (index == null) {
            keptIndexByName.getOrPut(nameKey) {
                mutableListOf()
            }.add(kept.size)
            kept.add(item)
            groupKnownSize.add(
                item.sizeBytes.takeIf { it > 0 }
            )
            groupKnownModified.add(
                item.modifiedMs.takeIf { it > 0 }
            )
        } else {
            if (groupKnownSize[index] == null &&
                item.sizeBytes > 0
            ) {
                groupKnownSize[index] = item.sizeBytes
            }
            if (groupKnownModified[index] == null &&
                item.modifiedMs > 0
            ) {
                groupKnownModified[index] = item.modifiedMs
            }
            if (richness(item) > richness(kept[index])) {
                kept[index] = item
            }
        }
    }
    return kept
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
 * الجولة 32 (حزمة D، صيد أخطاء) — معرّفات مكتبة
 * محتملة للحالة نفسها بصيغ ما عُرف عنها عند
 * الحفظ: حُفظت بقراءة بلا حجم (SAF) فمعرّفها من
 * `name|-1|modified`، وقراءة اليوم بالحجم الكامل
 * تحسب معرّفاً آخر فلا تجدها علامة «محفوظة» في
 * المكتبة — وإن غاب سجل المحفوظة (استعادة نسخ
 * بلا مفاتيحه/تقليم) نُسخت ثانية نسخة «(1)» وعنصر
 * مكتبة ثانٍ للملف نفسه. المرشحات: الصيغة الحالية،
 * وكل صيغة بحقل مجهول مكان معروف، وصيغة الرابط
 * وحدها. العكس (اليوم مجهول وعند الحفظ معروف)
 * لا يُولَّد من بصمة — سجل المحفوظة المتسامح
 * يغطيه، وحدّه موثق هنا.
 */
fun whatsAppStatusLibraryIdCandidates(
    item: WhatsAppStatusItem
): Set<String> {
    val name = item.name.lowercase()
    val keys = mutableSetOf(
        whatsAppStatusIdentityKey(item),
        "uri|${item.uri}"
    )
    if (item.sizeBytes > 0 || item.modifiedMs > 0) {
        keys += "$name|-1|${item.modifiedMs}"
        keys += "$name|${item.sizeBytes}|0"
        keys += "$name|-1|0"
    }
    return keys.mapTo(mutableSetOf()) { key ->
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(key.toByteArray(Charsets.UTF_8))
        val hex = digest.take(10)
            .joinToString("") { "%02x".format(it) }
        "wa_$hex"
    }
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
): Boolean {
    if (whatsAppStatusIdentityKey(item) in savedKeys ||
        whatsAppStatusLibraryIdCandidates(item)
            .any { it in libraryItemIds }
    ) {
        return true
    }
    // الجولة 30: مفتاح محفوظ بحقل مجهول (-1/0) من
    // قراءة سابقة لا يطابق مفتاح اليوم المعروف
    // حرفياً فتضيع علامة «محفوظة» ويُعاد النسخ.
    // مطابقة متسامحة على مفاتيح الاسم نفسه وحده:
    // الحجم/الوقت متفقان أو أحدهما مجهول.
    val namePrefix = item.name.lowercase() + "|"
    return savedKeys.any { key ->
        if (!key.startsWith(namePrefix)) {
            false
        } else {
            val modifiedSep = key.lastIndexOf('|')
            val sizeSep = if (modifiedSep > 0) {
                key.lastIndexOf('|', modifiedSep - 1)
            } else {
                -1
            }
            if (sizeSep <= 0) {
                false
            } else {
                val size = key.substring(
                    sizeSep + 1, modifiedSep
                ).toLongOrNull()
                val modified = key.substring(modifiedSep + 1)
                    .toLongOrNull()
                size != null && modified != null &&
                    (size <= 0 || item.sizeBytes <= 0 ||
                        size == item.sizeBytes) &&
                    (modified <= 0 || item.modifiedMs <= 0 ||
                        modified == item.modifiedMs)
            }
        }
    }
}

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
    libraryItemIds: Set<String>,
    force: Boolean = false
): WhatsAppStatusSavePlan {
    val unique = dedupeWhatsAppStatuses(items)
    // حفظ صريح مجدداً (الجولة 23): المستخدم حذف النسخة
    // المحفوظة ويريدها ثانية قبل انتهاء الحالة — سجل
    // «محفوظة» وحده كان يسدّ الباب نهائياً. الإجبار
    // قراره الصريح وحده، والافتراضي منع التكرار كما هو.
    if (force) {
        return WhatsAppStatusSavePlan(
            toSave = unique, alreadySaved = emptyList()
        )
    }
    val (saved, fresh) = unique.partition {
        isWhatsAppStatusSaved(it, savedKeys, libraryItemIds)
    }
    return WhatsAppStatusSavePlan(toSave = fresh, alreadySaved = saved)
}

/**
 * إعادة تخطيط متبقي دفعة حفظ بعد استعادة بدأت منتصفها
 * (عيب كونان 2026-12-22): كل الحالات المتبقية تُعاد
 * فحصها على سجل «محفوظة» والمكتبة المستعادين، لا أول
 * حالة متبقية وحدها — فما صار محفوظاً في الحالة
 * المستعادة لا يُنسخ ثانية بنسخة «(1)». الإجبار الصريح
 * يبقى قرار المستخدم: يعيد الكل للنسخ كما في الخطة
 * الأولى.
 */
fun replanWhatsAppStatusSaveAfterRestore(
    remaining: List<WhatsAppStatusItem>,
    savedKeys: Set<String>,
    libraryItemIds: Set<String>,
    force: Boolean = false
): WhatsAppStatusSavePlan =
    planWhatsAppStatusSave(remaining, savedKeys, libraryItemIds, force)

/**
 * هل امتداد الاسم من عائلة نوع الحالة نفسه؟
 * الجولة 25 (حزمة D، صيد أخطاء): حالة فيديو باسم
 * `.jpg` (مجلد مخصص/اسم مضلّل) كانت تُحفظ بنوع
 * صورة واسم صورة فتضيع من مكتبة الفيديو ويكذب
 * نوعها في التنزيلات — فصل الأنواع يبدأ من الاسم.
 */
fun whatsAppStatusExtensionMatchesKind(
    fileName: String,
    kind: WhatsAppStatusKind
): Boolean {
    val ext = mediaExtensionOf(fileName)
    return when (kind) {
        WhatsAppStatusKind.VIDEO ->
            ext in MEDIA_VIDEO_EXTENSIONS ||
                ext in UNSUPPORTED_VIDEO_EXTENSIONS
        WhatsAppStatusKind.IMAGE -> ext in WHATSAPP_IMAGE_EXTENSIONS
        WhatsAppStatusKind.AUDIO ->
            ext in WHATSAPP_AUDIO_EXTENSIONS ||
                ext in UNSUPPORTED_AUDIO_EXTENSIONS
    }
}

/** نوع MIME لنسخة محفوظة من امتدادها ونوعها. */
fun whatsAppStatusMimeType(item: WhatsAppStatusItem): String {
    val ext = mediaExtensionOf(item.name)
    // امتداد من عائلة أخرى لا يفرض نوعه على الحالة.
    if (whatsAppStatusExtensionMatchesKind(item.name, item.kind)) {
        mimeTypeForExtension(ext)?.let { return it }
    }
    return when (ext.takeIf {
        whatsAppStatusExtensionMatchesKind(item.name, item.kind)
    }) {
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
    // الجولة 25: امتداد حاضر لكن من عائلة أخرى
    // (فيديو باسم .jpg) يُلحَق بامتداد نوعه الصحيح
    // فلا تُحفظ النسخة متنكرة بنوع غيرها.
    if (whatsAppStatusExtensionMatchesKind(base, item.kind)) {
        return base
    }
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

/** عمر حالة واتساب قبل حذفها من مجلدها: 24 ساعة. */
const val WHATSAPP_STATUS_LIFETIME_MS: Long = 24L * 60 * 60 * 1000

/**
 * وصف انتهاء الحالة (الجولة 23): كم بقي لها قبل أن
 * يحذفها واتساب، أو أنها تجاوزت 24 ساعة وما زالت على
 * الجهاز (واتساب لم يُفتح لينظّفها) فحفظها الآن آخر
 * فرصة. وقت مجهول/مستقبلي يعيد "" فلا يُخترع انتهاء.
 */
fun whatsAppStatusExpiryLabel(nowMs: Long, modifiedMs: Long): String {
    if (modifiedMs <= 0 || nowMs < modifiedMs) return ""
    val remainingMs = modifiedMs + WHATSAPP_STATUS_LIFETIME_MS - nowMs
    if (remainingMs <= 0) {
        return "تجاوزت 24 ساعة وما زالت على الجهاز — احفظها الآن"
    }
    val minutes = remainingMs / 60_000L
    return when {
        minutes < 1 -> "تنتهي الآن تقريباً"
        minutes < 60 -> "تنتهي خلال $minutes دقيقة"
        else -> {
            val hours = minutes / 60
            if (hours == 1L) {
                "تنتهي خلال ساعة"
            } else {
                "تنتهي خلال $hours ساعة"
            }
        }
    }
}

/**
 * قصّ سجل مفاتيح المحفوظة (الجولة 23): مفتاح حالة
 * انتهت منذ زمن طويل لا يفيد علامةً ولا منع تكرار،
 * وتراكمه بلا حدّ يثقل التفضيلات. يُستخرج وقت الحالة
 * من آخر المفتاح؛ مفتاح بلا وقت قابل للقراءة يبقى
 * (لا حذف بتخمين). الحدّ سخي (30 يوماً) فلا تختفي
 * علامة حالة ما زالت على الجهاز واقعياً.
 */
fun pruneWhatsAppSavedKeys(
    keys: Set<String>,
    nowMs: Long,
    maxAgeMs: Long = 30L * WHATSAPP_STATUS_LIFETIME_MS
): Set<String> = keys.filter { key ->
    // مفاتيح `uri|` بلا وقت تبقى دائماً (حزمة E).
    if (key.startsWith("uri|")) return@filter true
    val modifiedMs = key.substringAfterLast('|', "")
        .toLongOrNull() ?: return@filter true
    modifiedMs <= 0 || nowMs - modifiedMs <= maxAgeMs
}.toSet()

/**
 * رسالة نتيجة حفظ صادقة بأعدادها (الجولة 23): تفرّق
 * فشل «الحالة لم تعد موجودة» (انتهت/حُذفت — إعادة
 * المحاولة لا تنفع) عن فشل عابر يستحق إعادة. درز
 * نقي مختبَر بدل بناء السلسلة داخل الـViewModel.
 */
fun whatsAppStatusSaveNotice(
    saved: Int,
    savedToLibrary: Int,
    alreadySaved: Int,
    failedGone: Int,
    failedOther: Int,
    // الجولة 24 (حزمة D): فشل إذن المجلد (سُحب المنح)
    // ليس «انتهت الحالة» ولا «جرّب مرة أخرى» — علاجه
    // إعادة المنح، فيُقال باسمه.
    failedGrant: Int = 0,
    // الجولة 33 (حزمة D): نسخة حُفظت وفشل تسجيل
    // علامة «محفوظة» الدائم — تُقال فلا يُفاجأ
    // المستخدم بنسخة مكررة عند إعادة الحفظ بعد
    // إعادة فتح التطبيق.
    failedRecord: Int = 0
): String {
    if (saved == 0 && failedGone == 0 && failedOther == 0 &&
        failedGrant == 0 && failedRecord == 0 &&
        alreadySaved > 0
    ) {
        return "محفوظة أصلاً — لا نسخة مكررة"
    }
    return buildString {
        if (saved > 0) {
            append("حُفظت $saved حالة محلياً في التنزيلات")
            if (savedToLibrary > 0) {
                append(" وأُضيفت $savedToLibrary إلى المكتبة")
            }
        }
        if (alreadySaved > 0) {
            if (isNotEmpty()) append("؛ ")
            append("$alreadySaved محفوظة أصلاً بلا نسخ مكرر")
        }
        if (failedGone > 0) {
            if (isNotEmpty()) append("؛ ")
            append(
                "تعذّر حفظ $failedGone — لم تعد موجودة في " +
                    "مجلد واتساب (ربما انتهت)؛ حُدّثت القائمة"
            )
        }
        if (failedGrant > 0) {
            if (isNotEmpty()) append("؛ ")
            append(
                "تعذّر حفظ $failedGrant — إذن مجلد الحالات " +
                    "لم يعد قائماً؛ امنح المجلد من جديد"
            )
        }
        if (failedOther > 0) {
            if (isNotEmpty()) append("؛ ")
            append("تعذّر حفظ $failedOther — جرّب مرة أخرى")
        }
        if (failedRecord > 0) {
            if (isNotEmpty()) append("؛ ")
            append(
                "تعذّر تسجيل علامة «محفوظة» لـ$failedRecord" +
                    " — قد تُنسخ ثانية إن أعدت حفظها بعد" +
                    " إعادة فتح التطبيق"
            )
        }
    }
}

/**
 * الجولة 33 (حزمة D، صيد أخطاء): تصنيف فشل نسخ
 * حالة من استثنائه أينما وقع — كان التصنيف عند
 * فتح المصدر وحده، فانتهاء الحالة أو سحب الإذن
 * منتصف النسخ يُقال «جرّب مرة أخرى» العبثية.
 * سلسلة الأسباب تُفحص بترتيبها: أول سبب معروف
 * يحسم، وغيره فشل عابر.
 */
fun classifyWhatsAppCopyFailure(
    error: Throwable
): WhatsAppCopyFailure {
    var current: Throwable? = error
    while (current != null) {
        when (current) {
            is SecurityException ->
                return WhatsAppCopyFailure.GRANT
            is java.io.FileNotFoundException ->
                return WhatsAppCopyFailure.GONE
        }
        current = current.cause
    }
    return WhatsAppCopyFailure.OTHER
}

/**
 * الجولة 24 (حزمة D، صيد أخطاء) — قبول نسخة محفوظة
 * بحجمها المنسوخ: كان يُشترط مساواة الحجم المعروف
 * عند القراءة تماماً، فحالة كانت تُنزَّل أثناء القراءة
 * (حجمها المسجل أصغر) ثم اكتملت عند النسخ تُرفض
 * نسختها الكاملة وتُحذف ويُقال «فشل». المنسوخ الأكبر
 * من المسجل نسخة أحدث كاملة؛ الأصغر وحده ناقص.
 * فارغ دائماً فشل، وحجم مجهول يقبل أي منسوخ موجب.
 */
fun whatsAppCopySizeAcceptable(copiedBytes: Long, knownSizeBytes: Long): Boolean =
    copiedBytes > 0 &&
        (knownSizeBytes <= 0 || copiedBytes >= knownSizeBytes)

/**
 * الجولة 24 (حزمة D، صيد أخطاء) — مفاتيح حالات
 * تُحفظ الآن بعدّاد مرجعي: دفعتا حفظ متداخلتان على
 * الحالة نفسها كانت أولاهما تنتهي فتمسح المفتاح
 * بينما الثانية ما زالت تنسخ، فيختفي مؤشر «جارٍ
 * الحفظ» ويُفتح باب ضغطة ثالثة. المفتاح يبقى ما
 * دامت دفعة واحدة على الأقل تمسكه.
 */
/** تصنيف فشل نسخ حالة: علاج كل نوع مختلف فيُفرَّق. */
enum class WhatsAppCopyFailure {
    NONE,
    /** المصدر لم يعد موجوداً (انتهت الحالة). */
    GONE,
    /** إذن مجلد الحالات لم يعد قائماً. */
    GRANT,
    /** فشل عابر يستحق إعادة. */
    OTHER
}

/**
 * مهمة 831: تنسيق طلبات إعادة قراءة الحالات مع
 * القراءة الجارية بقفل واحد يحسم الفحص والانتهاء
 * معاً. طلب يصل أثناء قراءة يُعلَّم فيعيد
 * [finishScan] ‏true فتُعاد القراءة داخل المهمة
 * نفسها؛ وطلب يصل بعد فحص الانتهاء يجد النشاط
 * مصفّراً ذرياً فيبدأ قراءة جديدة — لا طلب معلّم
 * بلا من ينفّذه، لا عند نهاية الحلقة ولا عند
 * استثناء القراءة (المستدعي يفحص الانتهاء بعده).
 */
internal class WhatsAppRescanCoordinator {
    private var active = false
    private var requested = false

    /** true إن على المستدعي بدء قراءة الآن. */
    @Synchronized
    fun request(): Boolean {
        if (active) {
            requested = true
            return false
        }
        active = true
        requested = false
        return true
    }

    @Synchronized
    fun isActive(): Boolean = active

    /**
     * انتهت قراءة واحدة: true إن وُجد طلب معلّم
     * فتُعاد القراءة فوراً (النشاط يبقى)، وإلا
     * يُصفَّر النشاط ذرياً مع الفحص نفسه.
     */
    @Synchronized
    fun finishScan(): Boolean {
        if (requested) {
            requested = false
            return true
        }
        active = false
        return false
    }

    /** إلغاء المهمة: لا نشاط ولا طلب معلّق بعده. */
    @Synchronized
    fun abort() {
        active = false
        requested = false
    }
}

class WhatsAppSavingKeys {
    private val counts = mutableMapOf<String, Int>()

    @Synchronized
    fun acquire(keys: Set<String>): Set<String> {
        for (key in keys) counts[key] = (counts[key] ?: 0) + 1
        return counts.keys.toSet()
    }

    @Synchronized
    fun release(keys: Set<String>): Set<String> {
        for (key in keys) {
            val next = (counts[key] ?: 0) - 1
            if (next <= 0) counts.remove(key) else counts[key] = next
        }
        return counts.keys.toSet()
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
    data class Empty(
        val grantedLabels: List<String>,
        /**
         * الجولة 25 (حزمة D، صيد أخطاء): مجلدات
         * ممنوحة فشلت قراءتها بينما نجح غيرها —
         * «لا حالات» وحدها كاذبة إن كان الفاشل
         * هو صاحب الحالات. يُعلَن العدد في الواجهة.
         */
        val failedFolderCount: Int = 0,
        /** الوصول التلقائي مفعّل: التطبيق حدّد المجلدين بنفسه. */
        val autoAccess: Boolean = false
    ) : WhatsAppStatusState

    /** حالات جاهزة، الأحدث أولاً، بلا مكرر. */
    data class Ready(
        val items: List<WhatsAppStatusItem>,
        val grantedLabels: List<String>,
        /** كما في [Empty.failedFolderCount]. */
        val failedFolderCount: Int = 0,
        /** كما في [Empty.autoAccess]. */
        val autoAccess: Boolean = false
    ) : WhatsAppStatusState

    /** فشل قراءة صريح بسببٍ يُعرض كما هو. */
    data class Failed(val reason: String) : WhatsAppStatusState
}

/**
 * نتيجة قراءة مجلد ممنوح واحد بمرشحيه (الجولة 30):
 * [allFailed] فشل كل المرشحين، و[partialFailed]
 * فشل مرشح حقيقي ونجاح غيره — قائمة ناقصة تُعلَن
 * لا تُبتلع.
 */
data class WhatsAppTreeRead(
    val items: List<WhatsAppStatusItem>,
    val labels: List<String>,
    val allFailed: Boolean,
    val partialFailed: Boolean
)

/** نتيجة قراءة مرشح مجلد حالات واحد. */
enum class WhatsAppCandidateOutcome {
    /** قُرئ فعلاً (ولو فارغاً). */
    READ,

    /**
     * المجلد غير موجود أصلاً (واتساب أعمال غير
     * مثبّت تحت منح Android/media، أو .Statuses لم
     * يُنشأ بعد) — غياب صادق لا فشل إذن.
     */
    ABSENT,

    /** فشل حقيقي: إذن مسحوب/مزوّد ميت. */
    FAILED
}

/**
 * الجولة 31 (حزمة D، صيد أخطاء) — حسم فشل مرشحي
 * مجلد ممنوح: غياب مرشح (أعمال غير مثبّت) كان
 * يُعدّ فشلاً جزئياً معلناً عند كل قراءة لمنح
 * Android/media، وغياب الكل «تعذّرت القراءة —
 * امنح من جديد» رغم سلامة المنح. الغائب محسوم
 * كالمقروء في نفي الفشل الكلي، ولا يُعلن جزئياً؛
 * الفاشل وحده يُعلن. مجسّ `.Statuses` تحت مجلد
 * مخصص ([probeFlags]) فشله متوقع بالتصميم فيُعفى
 * من الإعلان الجزئي كما كان. يعيد
 * (فشل كلي، فشل جزئي معلن).
 */
fun resolveWhatsAppCandidateOutcomes(
    outcomes: List<WhatsAppCandidateOutcome>,
    probeFlags: List<Boolean> = outcomes.map { false }
): Pair<Boolean, Boolean> {
    val resolved = outcomes.any {
        it == WhatsAppCandidateOutcome.READ ||
            it == WhatsAppCandidateOutcome.ABSENT
    }
    val announcedFailure = outcomes.withIndex().any {
        (index, outcome) ->
            outcome == WhatsAppCandidateOutcome.FAILED &&
                probeFlags.getOrElse(index) { false } != true
    }
    val allFailed = outcomes.isNotEmpty() && !resolved &&
        outcomes.any { it == WhatsAppCandidateOutcome.FAILED }
    return allFailed to (announcedFailure && resolved)
}

/**
 * الجولة 25 (حزمة D) — حسم حالة الشاشة من نتيجة
 * قراءة واحدة، درز نقي: فشل كل المجلدات الممنوحة
 * بلا أي حالة = فشل صريح؛ فشل بعضها يُحمل عدده
 * إلى Empty/Ready فيُعلَن جزئياً لا يُبتلع؛ بلا منح
 * وبلا وسوم = NoGrant.
 */
fun whatsAppStatusStateFor(
    grantedTreeCount: Int,
    failedTreeCount: Int,
    grantedLabels: List<String>,
    items: List<WhatsAppStatusItem>,
    // الجولة 30 (حزمة D، صيد أخطاء): مجلد ممنوح
    // واحد قد يحمل مرشحين (واتساب + واتساب أعمال
    // تحت Android/media) — فشل أحدهما ونجاح الآخر
    // كان يُبتلع كلياً فتظهر قائمة ناقصة كأنها
    // كاملة. الجزئي يُعدّ في failedFolderCount
    // المعلن دون أن يقلب الحالة فشلاً كلياً.
    partialFailedTreeCount: Int = 0,
    // الوصول التلقائي مفعّل (2026-12-22): التطبيق حدّد
    // مجلدي .Statuses بنفسه وقرأهما مباشرة — غيابهما أو
    // فراغهما «لا حالات مشاهدة» صادقة، لا «لا منح» ولا
    // طلب منح واتساب أعمال منفصل، وفشل مجلد SAF قديم
    // لا يقلبها فشلاً كلياً ما دام الطريق التلقائي قائماً.
    autoAccess: Boolean = false
): WhatsAppStatusState = when {
    !autoAccess && grantedTreeCount > 0 &&
        failedTreeCount >= grantedTreeCount &&
        items.isEmpty() ->
        WhatsAppStatusState.Failed(
            "تعذّرت قراءة مجلد الحالات الممنوح — " +
                "ربما سُحب الإذن؛ امنح المجلد من جديد"
        )
    !autoAccess && grantedTreeCount == 0 &&
        grantedLabels.isEmpty() ->
        WhatsAppStatusState.NoGrant
    items.isEmpty() -> WhatsAppStatusState.Empty(
        grantedLabels.distinct(),
        failedFolderCount = (failedTreeCount +
            partialFailedTreeCount).coerceAtLeast(0),
        autoAccess = autoAccess
    )
    else -> WhatsAppStatusState.Ready(
        items,
        grantedLabels.distinct(),
        failedFolderCount = (failedTreeCount +
            partialFailedTreeCount).coerceAtLeast(0),
        autoAccess = autoAccess
    )
}

/**
 * البند 2295 — هل الوصول التلقائي مفعّل فعلاً؟
 * أندرويد 11+ بموافقة «جميع الملفات» وحدها. API 29
 * مع targetSdk 35 تخزينه مقيّد: إذن التخزين القديم
 * الممنوح لا يفتح مجلد .Statuses التابع لواتساب،
 * فادعاء التفعيل به وحده كان يخفي بديل SAF ويترك
 * المستخدم بلا حالات وبلا طريق — لا تفعيل على 29
 * إلا إن قُرئ أحد المجلدين فعلاً. قبل 29 الإذن
 * القديم هو الطريق القائم كما كان.
 */
fun whatsAppAutoAccessEnabled(
    sdkInt: Int,
    externalStorageManager: Boolean,
    legacyPermissionGranted: Boolean,
    anyStatusDirReadable: Boolean
): Boolean = when {
    sdkInt >= 30 -> externalStorageManager
    sdkInt == 29 ->
        legacyPermissionGranted && anyStatusDirReadable
    else -> legacyPermissionGranted
}

/**
 * ما تعرضه واجهة الحالات من أزرار الوصول (2026-12-22):
 * الوصول التلقائي هو الطريق الأساسي — عند تفعيله تختفي
 * أزرار المنح المنفصل (واتساب أعمال أيضاً/مجلد آخر)
 * وإلغاء منح SAF من الواجهة الأساسية ويظهر «مفعّل» مع
 * إدارة الإذن؛ وعند غيابه يظهر زر التفعيل أساسياً ويبقى
 * SAF احتياطياً ثانوياً لمن يرفض إذن جميع الملفات.
 */
data class WhatsAppAccessUi(
    val showAutoEnable: Boolean,
    val showAutoEnabled: Boolean,
    val showSeparateGrant: Boolean,
    val showRevokeSaf: Boolean
)

fun whatsAppAccessUi(
    autoAccess: Boolean,
    hasSafGrant: Boolean
): WhatsAppAccessUi = WhatsAppAccessUi(
    showAutoEnable = !autoAccess,
    showAutoEnabled = autoAccess,
    showSeparateGrant = !autoAccess,
    showRevokeSaf = !autoAccess && hasSafGrant
)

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
        // الجولة 25: قيم سالبة تالفة في سجل الاستئناف
        // تُقصّ إلى «غير معروف» لا تُعرض ولا تُقارَن.
        sizeBytes = (parts[3].toLongOrNull() ?: -1L)
            .let { if (it < 0L) -1L else it },
        modifiedMs = (parts[4].toLongOrNull() ?: 0L)
            .coerceAtLeast(0L),
        sourceLabel = parts[5].ifBlank { "واتساب" },
        durationMs = (parts[6].toLongOrNull() ?: 0L)
            .coerceAtLeast(0L)
    )
}

/**
 * نسبة تقدم حفظ دفعة حالات (الجولة 29، حزمة D):
 * كان التقدم بعدد الحالات وحده، فحفظ فيديو واحد
 * كبير يقف الإشعار عند 0% طوال النسخ ثم يقفز
 * 100 — عملية طويلة بلا تقدم حقيقي خلاف قاعدة
 * علي. الآن داخل الحالة الواحدة بنسبة بايتاتها
 * المنسوخة إن عُرف حجمها، والدفعة كلها مقياس
 * 0..100 واحد. حجم مجهول: حصة الحالة لا تتقدم
 * حتى تكتمل (لا نسبة مخترعة).
 */
fun whatsAppSavePercent(
    itemIndex: Int,
    itemCount: Int,
    copiedBytes: Long,
    knownSizeBytes: Long
): Int {
    if (itemCount <= 0) return 100
    val index = itemIndex.coerceIn(0, itemCount)
    if (index >= itemCount) return 100
    val itemFraction = if (knownSizeBytes > 0) {
        (copiedBytes.coerceIn(0L, knownSizeBytes).toDouble() /
            knownSizeBytes.toDouble())
    } else {
        0.0
    }
    val percent = ((index + itemFraction) * 100.0 / itemCount)
        .toInt()
    return percent.coerceIn(0, 100)
}

/**
 * نسخ دفق حالة مع إبلاغ بايتات منسوخة (الجولة 29):
 * قطع 64KB وإبلاغ عند كل قطعة — التخنيق على
 * المستدعي (نسبة الإشعار لا تتغير إلا 100 مرة).
 * يعيد مجموع المنسوخ؛ الاستثناءات للمستدعي كما هي.
 */
fun copyWhatsAppStreamWithProgress(
    input: java.io.InputStream,
    output: java.io.OutputStream,
    onCopiedBytes: (Long) -> Unit
): Long {
    val buffer = ByteArray(64 * 1024)
    var copied = 0L
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        if (read == 0) continue
        output.write(buffer, 0, read)
        copied += read
        onCopiedBytes(copied)
    }
    output.flush()
    return copied
}

/**
 * نسخ حالة إلى ملف وجهة (مسار ما قبل أندرويد 10 —
 * الجولة 30، صيد أخطاء): استثناء منتصف النسخ (انتهت
 * الحالة أثناءه) كان يترك ملفاً ناقصاً في التنزيلات
 * يبدو محفوظاً، وإعادة المحاولة تصنع «(2)» بجواره.
 * أي فشل/نقص يحذف الوجهة — لا نسخة ناقصة متنكرة،
 * كمسار MediaStore تماماً. يعيد نجاح النسخ الكامل.
 */
fun copyWhatsAppStatusToFile(
    dest: java.io.File,
    source: java.io.InputStream,
    knownSizeBytes: Long,
    onCopiedBytes: (Long) -> Unit = {}
): Boolean {
    val copied = try {
        dest.outputStream().use { output ->
            copyWhatsAppStreamWithProgress(
                source, output, onCopiedBytes
            )
        }
    } catch (_: Exception) {
        runCatching { dest.delete() }
        return false
    }
    if (!whatsAppCopySizeAcceptable(copied, knownSizeBytes)) {
        runCatching { dest.delete() }
        return false
    }
    return true
}

/**
 * نسبة مرحلة قراءة حالات واتساب (الجولة 29):
 * قراءة المجلدات الممنوحة النصف الأول واستخراج
 * المدد النصف الثاني، فلا يقف الإشعار غير محدد
 * طوال قراءة مجلدات بطيئة ثم يقفز. بلا مجلدات
 * ممنوحة القراءة المباشرة وحدها في النصف الأول.
 */
fun whatsAppScanPercent(
    foldersDone: Int,
    folderCount: Int,
    durationsDone: Int,
    durationCount: Int
): Int {
    val folderFraction = if (folderCount > 0) {
        foldersDone.coerceIn(0, folderCount).toDouble() /
            folderCount.toDouble()
    } else {
        1.0
    }
    val durationFraction = if (durationCount > 0) {
        durationsDone.coerceIn(0, durationCount).toDouble() /
            durationCount.toDouble()
    } else {
        1.0
    }
    return ((folderFraction * 50.0) +
        (durationFraction * 50.0)).toInt().coerceIn(0, 100)
}
