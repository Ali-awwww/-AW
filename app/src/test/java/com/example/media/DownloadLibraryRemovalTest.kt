package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اختبارات إزالة مدخل تنزيل مكتمل من قوائم المكتبة (البند 130 + 175).
 * اختبار JVM عادٍ: `removeDownloadFromLibraryLists` درز نقي بلا Android.
 */
class DownloadLibraryRemovalTest {

    private fun entry(id: String) = MediaItemData(
        id = id,
        title = "مقطع $id",
        artistOrDesc = "",
        mediaUri = "content://example/$id",
        artworkUri = "",
        mediaType = MediaType.VIDEO
    )

    private fun downloadsPlaylist(vararg items: MediaItemData) = Playlist(
        id = "downloads_playlist",
        name = "التحميلات",
        items = items.toList()
    )

    @Test
    fun `removes the completed download entry from all four lists`() {
        val target = entry("dl_abc")
        val other = entry("other")
        val playlists = listOf(
            downloadsPlaylist(target, other),
            Playlist(id = "fav_playlist", name = "المفضلة", items = listOf(target))
        )

        val result = removeDownloadFromLibraryLists(
            videos = listOf(target, other),
            audios = listOf(target),
            downloadedMedia = listOf(target, other),
            playlists = playlists,
            downloadId = "abc"
        )

        assertEquals(listOf(other), result.videos)
        assertEquals(emptyList<MediaItemData>(), result.audios)
        assertEquals(listOf(other), result.downloadedMedia)
        // قائمة التحميلات تفقد المدخل، وقائمة أخرى تحويه تبقى كما هي.
        assertEquals(listOf(other), result.playlists[0].items)
        assertEquals(listOf(target), result.playlists[1].items)
    }

    @Test
    fun `removing an unknown download leaves every list unchanged`() {
        val kept = entry("dl_xyz")
        val playlists = listOf(downloadsPlaylist(kept))

        val result = removeDownloadFromLibraryLists(
            videos = listOf(kept),
            audios = emptyList(),
            downloadedMedia = listOf(kept),
            playlists = playlists,
            downloadId = "nope"
        )

        assertEquals(listOf(kept), result.videos)
        assertEquals(emptyList<MediaItemData>(), result.audios)
        assertEquals(listOf(kept), result.downloadedMedia)
        assertEquals(listOf(kept), result.playlists[0].items)
    }

    @Test
    fun `original lists are not mutated`() {
        val target = entry("dl_abc")
        val videos = listOf(target)
        val playlists = listOf(downloadsPlaylist(target))

        removeDownloadFromLibraryLists(
            videos = videos,
            audios = emptyList(),
            downloadedMedia = listOf(target),
            playlists = playlists,
            downloadId = "abc"
        )

        assertEquals(1, videos.size)
        assertEquals(1, playlists[0].items.size)
        assertTrue(videos.contains(target))
    }
}
