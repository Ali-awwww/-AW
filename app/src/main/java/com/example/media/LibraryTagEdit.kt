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
    val oldManual = oldItems
        .filter { hasManualTags(it) }
        .associateBy { it.id }
    if (oldManual.isEmpty()) return newItems
    return newItems.map { newItem ->
        val old = oldManual[newItem.id]
        if (old != null) applyManualTags(newItem, old) else newItem
    }
}
