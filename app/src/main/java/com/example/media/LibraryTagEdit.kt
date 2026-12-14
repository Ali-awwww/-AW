package com.example.media

/**
 * الجولة 20 (حزمة D، تدقيق P3 بند 48) — تحرير وسوم
 * عنصر مكتبة داخل التطبيق: العنوان، وللصوت الفنان
 * والألبوم، وللفيديو الوصف. تحرير لبيانات المكتبة
 * وحدها — لا يُكتب في وسوم الملف نفسه أبداً، فملف
 * يُفتح بتطبيق آخر يبقى بوسومه الأصلية.
 *
 * الجولة 21 (حزمة D) — عنصر المسح (`mediastore_…`)
 * صار يُحرَّر أيضاً: التحرير يُحفَظ وسوماً يدوية
 * حقلاً حقلاً (`manualTitle` وأخواتها في
 * [MediaItemData]، أعمدة Room v11)، ومصالحة المسح
 * التالي تطبّق اليدوي فوق وسوم MediaStore الجديدة
 * فلا يختفي التحرير بصمت. حقل لم يُحرَّر (null)
 * يبقى تابعاً للمسح كما كان.
 */

/** هل هذا عنصر مسح MediaStore تملك وسومه المصالحة؟ */
fun isScanOwnedLibraryItem(item: MediaItemData): Boolean =
    item.id.startsWith("mediastore_")

/**
 * هل يجوز تحرير وسوم هذا العنصر داخل التطبيق؟
 * الجولة 21: نعم للكل — الممسوح تحريره محفوظ
 * وسوماً يدوية تصمد بعد إعادة المسح.
 */
fun canEditLibraryTags(item: MediaItemData): Boolean = true

/** هل لهذا العنصر أي وسم معدَّل يدوياً؟ */
fun hasManualTags(item: MediaItemData): Boolean =
    item.manualTitle != null || item.manualArtist != null ||
        item.manualAlbum != null || item.manualDescription != null

/** قيم التحرير كما كتبها المستخدم (تُقصّ مسافاتها). */
data class LibraryTagEdit(
    val title: String,
    /** فنان الصوت؛ يُتجاهَل للفيديو. */
    val artist: String = "",
    /** ألبوم الصوت؛ يُتجاهَل للفيديو. */
    val album: String = "",
    /** وصف الفيديو؛ يُتجاهَل للصوت. */
    val description: String = ""
)

/**
 * يطبّق التحرير على نسخة من العنصر، أو null إن كان
 * العنوان فارغاً بعد القصّ. الوسوم اليدوية تُختم
 * مع العرض معاً: لعنصر المسح هي ما تطبّقه المصالحة
 * فوق المسح التالي، ولغيره توثيق صريح يدخل النسخ
 * الاحتياطي مع العنصر. وصف الصوت المعروض يُعاد
 * بناؤه بالقاعدة المشتركة [formatArtistAlbumDesc]
 * فلا ينفصل عن فنان/ألبوم محرَّرين. بقية الحقول
 * (مفضلة، إضافة، غلاف، قناة، مجلد) كما هي حرفياً.
 * حقل حُفظ كما هو معروض لا يُختم يدوياً جديداً:
 * فتح الحوار والحفظ بلا تغيير لا يجمّد وسم مسح
 * ضد مسح لاحق، وختم سابق يبقى كما هو.
 */
fun editedLibraryItem(
    item: MediaItemData,
    edit: LibraryTagEdit
): MediaItemData? {
    val title = edit.title.trim()
    if (title.isEmpty()) return null
    // ختم يدوي فقط لما تغيّر فعلاً عن المعروض الحالي.
    fun stamp(new: String, current: String, prior: String?) =
        if (new != current) new else prior
    return if (item.mediaType == MediaType.VIDEO) {
        // وصف فارغ قصداً = الاحتياط العام نفسه الذي
        // يضعه المسح/الاستيراد، لا إبقاء صامت للقديم؛
        // واليدوي يحفظ الاحتياط نفسه فيصمد بعد المسح.
        val description = edit.description.trim()
            .ifBlank { "فيديو من الجهاز" }
        item.copy(
            title = title,
            artistOrDesc = description,
            manualTitle = stamp(title, item.title, item.manualTitle),
            manualDescription = stamp(
                description, item.artistOrDesc, item.manualDescription
            )
        )
    } else {
        val artist = edit.artist.trim()
        val album = edit.album.trim()
        item.copy(
            title = title,
            artist = artist,
            album = album,
            artistOrDesc = formatArtistAlbumDesc(
                artist, album, isVideo = false
            ),
            manualTitle = stamp(title, item.title, item.manualTitle),
            manualArtist = stamp(artist, item.artist, item.manualArtist),
            manualAlbum = stamp(album, item.album, item.manualAlbum)
        )
    }
}

/**
 * الجولة 21 — يطبّق وسوم [manual] اليدوية فوق عنصر
 * جديد من مسح/مزامنة (نفس المعرّف): اليدوي يغلب،
 * وما لم يُحرَّر يبقى من الجديد. وصف الصوت يُعاد
 * بناؤه من الفنان/الألبوم الفعليين إن مسّ التحرير
 * أياً منهما، وإلا يبقى وصف الجديد كما هو.
 */
fun applyManualTags(
    fresh: MediaItemData,
    manual: MediaItemData
): MediaItemData {
    if (!hasManualTags(manual)) return fresh
    val artist = manual.manualArtist ?: fresh.artist
    val album = manual.manualAlbum ?: fresh.album
    val desc = when {
        fresh.mediaType == MediaType.VIDEO ->
            manual.manualDescription ?: fresh.artistOrDesc
        manual.manualArtist != null || manual.manualAlbum != null ->
            formatArtistAlbumDesc(artist, album, isVideo = false)
        else -> fresh.artistOrDesc
    }
    return fresh.copy(
        title = manual.manualTitle ?: fresh.title,
        artist = artist,
        album = album,
        artistOrDesc = desc,
        manualTitle = manual.manualTitle,
        manualArtist = manual.manualArtist,
        manualAlbum = manual.manualAlbum,
        manualDescription = manual.manualDescription
    )
}

/**
 * الجولة 21 — يحفظ الوسوم اليدوية عند إعادة
 * استيراد/مزامنة مجلد (على نمط `preserveManualArtwork`):
 * العناصر الجديدة تستبدل القديمة جملةً بمسح جديد
 * بوسوم الملفات، فتُعاد وسوم كل عنصر محرَّر من
 * القائمة القديمة إلى نظيره الجديد بالمعرّف نفسه.
 * يعيد قائمة جديدة بلا تعديل للمدخلات؛ بلا محرَّر
 * في القديمة يعيد الجديدة نفسها.
 */
fun preserveManualTags(
    oldItems: List<MediaItemData>,
    newItems: List<MediaItemData>
): List<MediaItemData> {
    val manual = oldItems.filter { hasManualTags(it) }
    // الجولة 29 (حزمة D): المعرّف مع النوع — معرّف
    // واحد لنسختي صوت وفيديو لا يخلط وسومهما/غلافهما.
    val oldManual = manual.associateBy { it.id to it.mediaType }
    // الجولة 24 (حزمة D): مطابقة احتياطية برابط
    // الوسائط عند تغيّر معرّف العنصر (ترقية معرّف
    // مجلد الشجرة) فلا تضيع الوسوم اليدوية.
    // الجولة 29 (حزمة D): الرابط مع النوع معاً —
    // نسختا ملف واحد صوتاً وفيديو بالرابط نفسه
    // كانت آخراهما في القائمة تغطي وسوم أختها
    // فتعبر وسوم الصوت إلى الفيديو عند تغيّر
    // المعرّفات (فصل النوعين صارم).
    val oldByUri = manual
        .filter { it.mediaUri.isNotBlank() }
        .associateBy { it.mediaUri to it.mediaType }
    if (oldManual.isEmpty()) return newItems
    return newItems.map { newItem ->
        val old = oldManual[newItem.id to newItem.mediaType]
            ?: oldByUri[newItem.mediaUri to newItem.mediaType]
        if (old != null) applyManualTags(newItem, old) else newItem
    }
}

/**
 * الجولة 22 (حزمة C، خطة التفوق 4 + باقي 21) — تحرير
 * وسوم جماعي وإعادة للوسوم الأصلية.
 *
 * التحديد المتعدد في المكتبة/الألبوم يطبّق الشخص
 * و/أو الألبوم على المحدد كله دفعة واحدة، ختماً
 * يدوياً في أعمدة Room v11 الأربعة نفسها
 * (`manualArtist`/`manualAlbum` هنا) فيصمد بعد إعادة
 * المسح كتحرير العنصر الواحد. العنوان لا يمسّه
 * التطبيق الجماعي أبداً — عنوان واحد لعشرات المقاطع
 * إتلاف لا تحرير.
 */

/**
 * قيم التطبيق الجماعي: null = لا تمسّ الحقل، وقيمة
 * (ولو فارغة) = تعيين صريح لكل محدد — الفارغة مسح
 * صريح يُختم يدوياً فيبقى ممسوحاً بعد المسح.
 */
/** يبني التحرير من حقول الحوار: غير المفعَّل null لا يُمسّ. */
fun bulkEditFromFields(
    setArtist: Boolean,
    artist: String,
    setAlbum: Boolean,
    album: String,
    mediaType: MediaType
): BulkLibraryTagEdit = BulkLibraryTagEdit(
    artist = if (setArtist) artist else null,
    album = if (mediaType != MediaType.VIDEO && setAlbum) {
        album
    } else {
        null
    }
)

data class BulkLibraryTagEdit(
    /** الشخص/الفنان؛ للفيديو يُختم في `manualArtist` فيجمعه مجلد الشخص. */
    val artist: String? = null,
    /** الألبوم/السلسلة؛ صوتي فقط — يُتجاهَل للفيديو. */
    val album: String? = null
) {
    val isEmpty: Boolean get() = artist == null && album == null
}

/**
 * يطبّق التحرير الجماعي على نسخة من العنصر. التعيين
 * الصريح يُختم يدوياً ولو ساوى المعروض الحالي —
 * بخلاف حفظ حوار العنصر الواحد بلا تغيير: هنا قرار
 * جماعي مقصود «هؤلاء لهذا الشخص»، فلا يفرّقهم مسح
 * لاحق بوسم ملف مختلف. فصل النوعين صارم: ألبوم
 * الفيديو يبقى "" ولا يُختم له `manualAlbum`، ووصف
 * الفيديو لا يمسّه تعيين الشخص. بقية الحقول
 * (عنوان، مفضلة، غلاف، قناة، مجلد) كما هي حرفياً.
 */
fun bulkEditedLibraryItem(
    item: MediaItemData,
    edit: BulkLibraryTagEdit
): MediaItemData {
    val artist = edit.artist?.trim()
    if (item.mediaType == MediaType.VIDEO) {
        if (artist == null) return item
        return item.copy(
            artist = artist,
            manualArtist = artist
        )
    }
    val album = edit.album?.trim()
    if (artist == null && album == null) return item
    val newArtist = artist ?: item.artist
    val newAlbum = album ?: item.album
    return item.copy(
        artist = newArtist,
        album = newAlbum,
        artistOrDesc = formatArtistAlbumDesc(
            newArtist, newAlbum, isVideo = false
        ),
        manualArtist = artist ?: item.manualArtist,
        manualAlbum = album ?: item.manualAlbum
    )
}

/**
 * «إعادة للوسوم الأصلية»: يمسح اليدوي الأربعة فقط،
 * ومع [fresh] (وسوم المصدر كما قُرئت الآن — مسح
 * MediaStore أو وسوم الملف) تعود حقول العرض إليها
 * فوراً. بلا [fresh] يبقى العرض كما هو حتى المسح
 * التالي فيعود للممسوح وحده — لا أصل يُخترع. عنصر
 * بلا يدوي أصلاً لا يُمسّ ولو وُجد [fresh]: الإعادة
 * تمسح اليدوي فقط، لا تحدّث وسوماً تتبع مصدرها.
 * [fresh] بمعرّف أو نوع مختلف يُتجاهَل عرضه (فصل
 * الصوت/الفيديو) ويُمسح اليدوي وحده.
 */
fun resetManualTags(
    item: MediaItemData,
    fresh: MediaItemData?
): MediaItemData {
    if (!hasManualTags(item)) return item
    val cleared = item.copy(
        manualTitle = null,
        manualArtist = null,
        manualAlbum = null,
        manualDescription = null
    )
    if (fresh == null || fresh.id != item.id ||
        fresh.mediaType != item.mediaType
    ) {
        return cleared
    }
    return cleared.copy(
        title = fresh.title,
        artist = fresh.artist,
        album = fresh.album,
        artistOrDesc = fresh.artistOrDesc
    )
}

/**
 * مفتاح عنصر مكتبة بنوعه ومعرّفه معاً — المعرّف وحده
 * قد يتكرر بين صوت وفيديو، والتحديد الجماعي لا يعبر
 * النوعين أبداً (فصل مجلد الشخص الصارم).
 */
data class LibraryItemKey(
    val mediaType: MediaType,
    val id: String
)

fun MediaItemData.libraryKey(): LibraryItemKey =
    LibraryItemKey(mediaType, id)

/**
 * يطبّق [transform] على نسخ العناصر المحددة في قائمة
 * واحدة (مكتبة/قائمة تشغيل/سجل/تحميلات): كل نسخة
 * تُبنى من حالتها هي فتبقى مفضلتها وغلافها كما هما،
 * وغير المحدد — ومنه عنصر النوع الآخر بالمعرّف نفسه —
 * يمرّ كما هو حرفياً. بلا محدد تعود القائمة نفسها.
 */
fun transformLibraryTagCopies(
    items: List<MediaItemData>,
    keys: Set<LibraryItemKey>,
    transform: (MediaItemData) -> MediaItemData
): List<MediaItemData> {
    if (keys.isEmpty()) return items
    return items.map { item ->
        if (item.libraryKey() in keys) transform(item) else item
    }
}

/** لقطة وسوم المحدد قبل عملية جماعية — أساس التراجع. */
fun tagSnapshotOf(
    items: List<MediaItemData>,
    keys: Set<LibraryItemKey>
): Map<LibraryItemKey, MediaItemData> {
    val snapshot = LinkedHashMap<LibraryItemKey, MediaItemData>()
    for (item in items) {
        val key = item.libraryKey()
        if (key in keys && key !in snapshot) snapshot[key] = item
    }
    return snapshot
}

/**
 * تراجع عملية جماعية: حقول الوسوم وحدها تعود من
 * اللقطة (عرضاً ويدوياً)، وبقية النسخة الحالية —
 * مفضلة بدّلها المستخدم بعد العملية، غلاف، مدة —
 * تبقى كما هي، فلا يلغي التراجع عملاً آخر.
 */
fun restoreTagFields(
    current: MediaItemData,
    snapshot: MediaItemData
): MediaItemData = current.copy(
    title = snapshot.title,
    artist = snapshot.artist,
    album = snapshot.album,
    artistOrDesc = snapshot.artistOrDesc,
    manualTitle = snapshot.manualTitle,
    manualArtist = snapshot.manualArtist,
    manualAlbum = snapshot.manualAlbum,
    manualDescription = snapshot.manualDescription
)

/** عدّ عملية جماعية على قائمة مكتبة نوعها واحد. */
data class BulkTagCounts(
    val requested: Int,
    val changed: Int,
    val unchanged: Int,
    val missing: Int
)

/**
 * يحسب أثر [transform] على المحدد في [items] دون
 * تعديلها: تغيّر فعلي، أو بقي كما هو (قيمته أصلاً)،
 * أو غائب من المكتبة (حُذف منذ التحديد) — الصدق في
 * رسالة النتيجة بدل «تم» عامة.
 */
fun countBulkTagTransform(
    items: List<MediaItemData>,
    keys: Set<LibraryItemKey>,
    transform: (MediaItemData) -> MediaItemData
): BulkTagCounts {
    var changed = 0
    var unchanged = 0
    val present = HashSet<LibraryItemKey>()
    for (item in items) {
        val key = item.libraryKey()
        if (key !in keys || !present.add(key)) continue
        if (transform(item) != item) changed++ else unchanged++
    }
    return BulkTagCounts(
        requested = keys.size,
        changed = changed,
        unchanged = unchanged,
        missing = keys.size - present.size
    )
}

/** نوع عملية الوسوم الجماعية لرسالة نتيجتها. */
enum class BulkTagOperation { APPLY, RESET, UNDO }

/**
 * نتيجة عملية وسوم جماعية كما تُقال للمستخدم:
 * أعدادها كاملة لا «تم» وحدها عند أي نقص.
 * [notRestored] للإعادة: مُسح يدويه ولم يُعثر على
 * أصله فبقي عرضه حتى المسح التالي. [failedLists]
 * قوائم تعذّر حفظها فلم تُنشر حالتها الجديدة.
 */
data class BulkTagOutcome(
    val operation: BulkTagOperation,
    val mediaType: MediaType,
    val requested: Int,
    val changed: Int,
    val unchanged: Int,
    val missing: Int,
    val notRestored: Int = 0,
    val failedLists: Int = 0,
    val canUndo: Boolean = false
)

/** رسالة نتيجة عملية جماعية بأعدادها الصادقة. */
fun bulkTagOutcomeMessage(outcome: BulkTagOutcome): String {
    val head = when (outcome.operation) {
        BulkTagOperation.APPLY ->
            "طُبّقت الوسوم على ${outcome.changed} من ${outcome.requested}"
        BulkTagOperation.RESET ->
            "أُعيدت الوسوم الأصلية لـ ${outcome.changed} من ${outcome.requested}"
        BulkTagOperation.UNDO ->
            "تُراجع عن وسوم ${outcome.changed} من ${outcome.requested}"
    }
    val notes = mutableListOf<String>()
    if (outcome.unchanged > 0) {
        notes.add("${outcome.unchanged} بلا تغيير")
    }
    if (outcome.missing > 0) {
        notes.add("${outcome.missing} لم يعد في المكتبة")
    }
    if (outcome.notRestored > 0) {
        notes.add(
            "${outcome.notRestored} مُسح تحريره ولم يُعثر على أصله" +
                " — يعود عند المسح التالي"
        )
    }
    if (outcome.failedLists > 0) {
        notes.add("تعذّر حفظ ${outcome.failedLists} قائمة فبقيت كما كانت")
    }
    return if (notes.isEmpty()) head else
        head + " (" + notes.joinToString("، ") + ")"
}

/**
 * ترميز عملية جماعية لسجل الاستئناف بعد موت
 * العملية ([PendingBackgroundTask]): النوع، حقلا
 * التحرير بعلامة «لا تمسّ/عيّن» (فالمسح الفارغ
 * يختلف عن عدم اللمس)، ثم المعرّفات. التطبيق
 * والإعادة idempotent فإعادة تنفيذهما آمنة.
 */
fun encodeBulkTagPending(
    mediaType: MediaType,
    ids: Collection<String>,
    edit: BulkLibraryTagEdit?
): List<String> {
    fun field(value: String?): String =
        if (value == null) "0" else "1" + value.replace("\u0001", " ")
    return listOf(
        mediaType.name,
        field(edit?.artist),
        field(edit?.album)
    ) + ids.map { it.replace("\u0001", " ") }
}

/** فكّ ترميز [encodeBulkTagPending]؛ null لوصف تالف. */
fun decodeBulkTagPending(
    params: List<String>
): Triple<MediaType, List<String>, BulkLibraryTagEdit?>? {
    if (params.size < 4) return null
    val mediaType = runCatching {
        MediaType.valueOf(params[0])
    }.getOrNull() ?: return null
    fun field(raw: String): Pair<Boolean, String?> = when {
        raw == "0" -> true to null
        raw.startsWith("1") -> true to raw.drop(1)
        else -> false to null
    }
    val (artistOk, artist) = field(params[1])
    val (albumOk, album) = field(params[2])
    if (!artistOk || !albumOk) return null
    val edit = if (artist == null && album == null) {
        null
    } else {
        BulkLibraryTagEdit(artist = artist, album = album)
    }
    return Triple(mediaType, params.drop(3), edit)
}
