package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اختبارات عدم تكرار قائمة المجلد عند إعادة الاستيراد (v1.0.13، 205).
 * اختبار JVM عادٍ: `resolveFolderPlaylistImport` درز نقي بلا Android —
 * وهو القرار نفسه الذي ينفذه `importFolderAsPlaylist`.
 * الاختبار المميِّز: استيراد المجلد نفسه ثانيةً يعيد `Reused`
 * بالمعرّف نفسه لا `Created` بمعرّف جديد — كود ما قبل الإصلاح
 * كان يبني قائمة جديدة بـ UUID جديد في كل مرة دون أي فحص.
 */
class FolderPlaylistImportTest {

    private fun item(id: String) = MediaItemData(
        id = id,
        title = "مقطع $id",
        artistOrDesc = "",
        mediaUri = "content://tree/$id",
        artworkUri = "",
        durationMs = 1000L,
        mediaType = MediaType.AUDIO
    )

    private val treeUri = "content://com.android.externalstorage.documents/tree/primary%3AMusic"
    private val otherTreeUri = "content://com.android.externalstorage.documents/tree/primary%3AVideos"

    private fun folderPlaylist(id: String, tree: String, items: List<MediaItemData>) =
        Playlist(
            id = id,
            name = "مجلد: الموسيقى",
            description = "${items.size} ملفات وسائط مستوردة",
            items = items,
            checkpoint = null,
            sourceTreeUri = tree
        )

    @Test
    fun `reimporting the same folder reuses the existing playlist id`() {
        val existing = folderPlaylist("pl-1", treeUri, listOf(item("a")))
        val result = resolveFolderPlaylistImport(
            playlists = listOf(existing),
            treeUriString = treeUri,
            folderName = "الموسيقى",
            items = listOf(item("a"), item("b"))
        )
        assertTrue(result is FolderPlaylistImport.Reused)
        val reused = (result as FolderPlaylistImport.Reused).playlist
        assertEquals("pl-1", reused.id)
        assertEquals(listOf("a", "b"), reused.items.map { it.id })
        assertEquals("مجلد: الموسيقى", reused.name)
        assertEquals("2 ملفات وسائط متزامنة", reused.description)
        assertEquals(treeUri, reused.sourceTreeUri)
    }

    @Test
    fun `reimport does not mutate the original playlist list`() {
        val existing = folderPlaylist("pl-1", treeUri, listOf(item("a")))
        val before = listOf(existing)
        resolveFolderPlaylistImport(
            playlists = before,
            treeUriString = treeUri,
            folderName = "الموسيقى",
            items = listOf(item("a"), item("b"))
        )
        assertEquals(1, before[0].items.size)
    }

    @Test
    fun `reimport updates the name when the folder was renamed`() {
        val existing = folderPlaylist("pl-1", treeUri, listOf(item("a")))
        val result = resolveFolderPlaylistImport(
            playlists = listOf(existing),
            treeUriString = treeUri,
            folderName = "أغاني جديدة",
            items = listOf(item("a"))
        )
        assertTrue(result is FolderPlaylistImport.Reused)
        assertEquals("مجلد: أغاني جديدة", (result as FolderPlaylistImport.Reused).playlist.name)
    }

    @Test
    fun `empty rescan keeps the existing items instead of wiping the playlist`() {
        val existing = folderPlaylist("pl-1", treeUri, listOf(item("a"), item("b")))
        val result = resolveFolderPlaylistImport(
            playlists = listOf(existing),
            treeUriString = treeUri,
            folderName = "الموسيقى",
            items = emptyList()
        )
        assertTrue(result is FolderPlaylistImport.Reused)
        val reused = (result as FolderPlaylistImport.Reused).playlist
        assertEquals(listOf("a", "b"), reused.items.map { it.id })
        assertEquals("2 ملفات وسائط متزامنة", reused.description)
    }

    @Test
    fun `importing a different folder creates a new playlist`() {
        val existing = folderPlaylist("pl-1", treeUri, listOf(item("a")))
        val result = resolveFolderPlaylistImport(
            playlists = listOf(existing),
            treeUriString = otherTreeUri,
            folderName = "الفيديوهات",
            items = listOf(item("v"))
        )
        assertTrue(result is FolderPlaylistImport.Created)
        val created = (result as FolderPlaylistImport.Created).playlist
        assertNotEquals("pl-1", created.id)
        assertEquals("مجلد: الفيديوهات", created.name)
        assertEquals("1 ملفات وسائط مستوردة", created.description)
        assertEquals(otherTreeUri, created.sourceTreeUri)
        assertEquals(listOf("v"), created.items.map { it.id })
    }

    @Test
    fun `first import of an empty folder creates an empty playlist`() {
        val result = resolveFolderPlaylistImport(
            playlists = emptyList(),
            treeUriString = treeUri,
            folderName = "الموسيقى",
            items = emptyList()
        )
        assertTrue(result is FolderPlaylistImport.Created)
        val created = (result as FolderPlaylistImport.Created).playlist
        assertTrue(created.items.isEmpty())
        assertEquals("0 ملفات وسائط مستوردة", created.description)
    }
}
