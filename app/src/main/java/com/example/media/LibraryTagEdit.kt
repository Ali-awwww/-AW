package com.example.media

/**
 * الجولة 20 (حزمة D، تدقيق P3 بند 48) — تحرير وسوم
 * عنصر مكتبة داخل التطبيق: العنوان، وللصوت الفنان
 * والألبوم، وللفيديو الوصف. تحرير لبيانات المكتبة
 * وحدها — لا يُكتب في وسوم الملف نفسه أبداً، فملف
 * يُفتح بتطبيق آخر يبقى بوسومه الأصلية.
 *
 * حدّ صادق: عنصر المسح (`mediastore_…`) لا يُحرَّر —
 * مصالحة المسح التالي تعيد كتابة عنوانه وفنانه
 * وألبومه من MediaStore، فتحريره كان سيختفي بصمت
 * عند أول مسح. بقاء تحريره يحتاج عمود «وسوم معدّلة
 * يدوياً» بترحيل قاعدة، مؤجل لجولة بلا حزم متوازية.
 * المحمَّل والمستورَد ورابط البث لا يطغى عليهم مسح،
 * فتحريرهم يبقى.
 */

/** هل هذا عنصر مسح MediaStore تملك وسومه المصالحة؟ */
fun isScanOwnedLibraryItem(item: MediaItemData): Boolean =
    item.id.startsWith("mediastore_")

/** هل يجوز تحرير وسوم هذا العنصر داخل التطبيق؟ */
fun canEditLibraryTags(item: MediaItemData): Boolean =
    !isScanOwnedLibraryItem(item)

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
 * العنوان فارغاً بعد القصّ أو العنصر ممسوحاً. وصف
 * الصوت المعروض يُعاد بناؤه بالقاعدة المشتركة
 * [formatArtistAlbumDesc] فلا ينفصل عن فنان/ألبوم
 * محرَّرين. بقية الحقول (مفضلة، إضافة، غلاف، قناة،
 * مجلد) كما هي حرفياً.
 */
fun editedLibraryItem(
    item: MediaItemData,
    edit: LibraryTagEdit
): MediaItemData? {
    if (!canEditLibraryTags(item)) return null
    val title = edit.title.trim()
    if (title.isEmpty()) return null
    return if (item.mediaType == MediaType.VIDEO) {
        item.copy(
            title = title,
            // وصف فارغ قصداً = الاحتياط العام نفسه الذي
            // يضعه المسح/الاستيراد، لا إبقاء صامت للقديم.
            artistOrDesc = edit.description.trim()
                .ifBlank { "فيديو من الجهاز" }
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
            )
        )
    }
}
