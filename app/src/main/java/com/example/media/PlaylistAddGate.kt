package com.example.media

/**
 * الجولة 13 (تدقيق P1) — قوائم لا تقبل إضافة يدوية
 * تخالف طبيعتها:
 * - «التحميلات» سجل تنزيلات فعلية؛ مقطع لم يُنزَّل فيها
 *   كذب، وإزالة مقطع منها يعيده الدمج عند إعادة التشغيل.
 * - قائمة مجلد متزامن (`sourceTreeUri`) مرآة مجلد؛
 *   إضافة/إزالة يدوية تمسحها المزامنة التالية بصمت.
 * - القائمتان الذكيتان («الأكثر تشغيلاً»/«المضافة
 *   حديثاً»، الجولة 17) مشتقتان لحظياً؛ إضافة/إزالة
 *   يدوية فيهما وهمٌ يمحوه الاشتقاق التالي.
 * - «المفضلة» تقبل الإضافة (تعني تفضيلاً ويُضبط علمه)
 *   والإزالة منها تعني إلغاء التفضيل.
 * دروز نقية بلا Android.
 */

const val FAVORITES_PLAYLIST_ID: String = "fav_playlist"
const val DOWNLOADS_PLAYLIST_ID: String = "downloads_playlist"

/** هل تقبل القائمة إضافة يدوية من المستخدم؟ */
fun canManuallyAddToPlaylist(playlist: Playlist): Boolean =
    playlist.id != DOWNLOADS_PLAYLIST_ID &&
        !isSmartPlaylistId(playlist.id) &&
        playlist.sourceTreeUri == null

/** هل تقبل القائمة إزالة يدوية لمقطع منها؟ */
fun canManuallyRemoveFromPlaylist(playlist: Playlist): Boolean =
    playlist.id != DOWNLOADS_PLAYLIST_ID &&
        !isSmartPlaylistId(playlist.id) &&
        playlist.sourceTreeUri == null

/** سبب صادق لرفض الإضافة اليدوية، أو null إن كانت مقبولة. */
fun manualPlaylistAddRejectionNote(playlist: Playlist): String? = when {
    playlist.id == DOWNLOADS_PLAYLIST_ID ->
        "قائمة التحميلات للتنزيلات الفعلية فقط"
    isSmartPlaylistId(playlist.id) ->
        "قائمة ذكية — محتواها يتحدّث تلقائياً"
    playlist.sourceTreeUri != null ->
        "قائمة مجلد متزامن — محتواها من المجلد نفسه"
    else -> null
}

/** القوائم التي يعرضها حوار «إضافة إلى قائمة» أهدافاً. */
fun addablePlaylists(playlists: List<Playlist>): List<Playlist> =
    playlists.filter { canManuallyAddToPlaylist(it) }
