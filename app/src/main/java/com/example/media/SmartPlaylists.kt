package com.example.media

/**
 * الجولة 17 (حزمة B، تدقيق P3 بند 50) — قائمتان
 * ذكيتان افتراضيتان: «الأكثر تشغيلاً» و«المضافة
 * حديثاً». لا تُحفَظان في جدول القوائم ولا تقبلان
 * إضافة/إزالة يدوية (انظر PlaylistAddGate)؛ محتواهما
 * مشتق لحظياً من المكتبة وعدّاد التشغيل.
 *
 * صدق البيانات:
 * - «المضافة حديثاً» من `addedAtMs` الحقيقي (وقت أول
 *   ظهور في المكتبة)؛ عنصر بلا ختم (0، مكتبة ما قبل
 *   الترقية) لا يدخلها — لا تاريخ مخترَع له.
 * - «الأكثر تشغيلاً» من عدّاد بدأ مع هذه الجولة
 *   (جدول `play_counts`)؛ ما شُغِّل قبلها غير معروف
 *   ولا يُدَّعى — الوصف يقول ذلك صراحة، والقائمة
 *   فارغة حتى أول تشغيل بعد التحديث.
 * دروز نقية بلا Android.
 */

const val SMART_MOST_PLAYED_ID: String = "smart_most_played"
const val SMART_RECENTLY_ADDED_ID: String = "smart_recently_added"

/** سقف عناصر كل قائمة ذكية — قائمة تشغيل لا أرشيف. */
internal const val SMART_PLAYLIST_LIMIT: Int = 100

/** هل هذا معرّف قائمة ذكية افتراضية؟ */
fun isSmartPlaylistId(playlistId: String): Boolean =
    playlistId == SMART_MOST_PLAYED_ID ||
        playlistId == SMART_RECENTLY_ADDED_ID

/**
 * عدّاد تشغيل مقطع واحد: كم مرة بدأ تشغيله منذ بدء
 * العدّ (الجولة 17)، وآخر بدء. لا تاريخ قبل العدّ.
 */
data class PlayCount(
    val itemId: String,
    val mediaType: MediaType,
    val count: Int,
    val lastPlayedAtMs: Long
)

/** مفتاح العدّاد: النوع + المعرّف (المعرّف وحده قد يتكرر بين النوعين). */
fun playCountKey(mediaType: MediaType, itemId: String): String =
    "${mediaType.name}|$itemId"

/**
 * يبني القائمتين الذكيتين من عناصر المكتبة (صوت +
 * فيديو) وعدّادات التشغيل بمفتاح [playCountKey].
 * الترتيب حتمي: الأكثر تشغيلاً بعدد تنازلي ثم آخر
 * تشغيل تنازلي ثم العنوان؛ والمضافة حديثاً بختم
 * الإضافة تنازلياً ثم العنوان.
 */
fun buildSmartPlaylists(
    items: List<MediaItemData>,
    playCounts: Map<String, PlayCount>,
    limit: Int = SMART_PLAYLIST_LIMIT
): List<Playlist> {
    val library = items.distinctBy {
        playCountKey(it.mediaType, it.id)
    }
    val mostPlayed = library
        .mapNotNull { item ->
            val entry = playCounts[
                playCountKey(item.mediaType, item.id)
            ]
            if (entry == null || entry.count <= 0) {
                null
            } else {
                item to entry
            }
        }
        .sortedWith(
            compareByDescending<Pair<MediaItemData, PlayCount>> {
                it.second.count
            }.thenByDescending { it.second.lastPlayedAtMs }
                .thenBy { it.first.title.lowercase() }
        )
        .take(limit)
        .map { it.first }
    val recentlyAdded = library
        .filter { it.addedAtMs > 0L }
        .sortedWith(
            compareByDescending<MediaItemData> { it.addedAtMs }
                .thenBy { it.title.lowercase() }
        )
        .take(limit)
    return listOf(
        Playlist(
            id = SMART_MOST_PLAYED_ID,
            name = "الأكثر تشغيلاً",
            description = "عدّ التشغيل يبدأ من الآن، بلا تاريخ سابق",
            items = mostPlayed
        ),
        Playlist(
            id = SMART_RECENTLY_ADDED_ID,
            name = "المضافة حديثاً",
            description = "الأحدث إضافة إلى المكتبة أولاً",
            items = recentlyAdded
        )
    )
}
