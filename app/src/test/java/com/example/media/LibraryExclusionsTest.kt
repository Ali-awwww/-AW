package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.0.18 (527) — قائمة استبعاد مجلدات/مقاطع (نموذج BlackPlayer
 * «Blacklist Folders and Tracks»): الاستبعاد قابل للعكس،
 * يُحفَظ كمجموعة مفاتيح (`folder:` / `track:`) في
 * SharedPreferences، ويُطبَّق في المسح والدمج — والعنصر
 * المستبعَد يغادر المكتبة فقط، فقوائم التشغيل والسجل
 * يبقيان، ولا يُحذَف أي ملف أبداً.
 */
class LibraryExclusionsTest {

    private fun row(
        id: Long = 1L,
        type: MediaType = MediaType.AUDIO,
        relativePath: String? = null,
        dataPath: String? = null
    ) = MediaStoreRow(
        mediaId = id,
        displayName = "song.mp3",
        title = "Song",
        artist = null,
        album = null,
        durationMs = 1000L,
        sizeBytes = 100L,
        dateAddedSecs = 0L,
        dataPath = dataPath,
        mimeType = "audio/mpeg",
        mediaType = type,
        relativePath = relativePath
    )

    private fun item(id: String, uri: String) = MediaItemData(
        id = id,
        title = "t",
        artistOrDesc = "",
        mediaUri = uri,
        artworkUri = "",
        durationMs = 1000L,
        mediaType = MediaType.AUDIO,
        category = "x",
        isLocal = true
    )

    @Test
    fun `folder key normalizes case slashes and trailing slash`() {
        assertEquals(
            "folder:music/ringtones",
            folderExclusionKey("Music/Ringtones/")
        )
        assertEquals(
            "folder:music/ringtones",
            folderExclusionKey("/Music//Ringtones")
        )
    }

    @Test
    fun `excluded folder matches its subfolders but not siblings`() {
        val exclusions = setOf(folderExclusionKey("Music/Ringtones"))
        assertTrue(isExcludedFolder("Music/Ringtones", exclusions))
        assertTrue(isExcludedFolder("Music/Ringtones/Sub", exclusions))
        assertTrue(isExcludedFolder("music/ringtones/deep/x", exclusions))
        assertFalse(isExcludedFolder("Music/Ringtones2", exclusions))
        assertFalse(isExcludedFolder("Music", exclusions))
        assertFalse(isExcludedFolder(null, exclusions))
        assertFalse(isExcludedFolder("Download", exclusions))
    }

    @Test
    fun `track exclusion matches exact uri only`() {
        val uri = "content://media/external/audio/media/42"
        val exclusions = setOf(trackExclusionKey(uri))
        assertTrue(isExcludedTrack(uri, exclusions))
        assertTrue(isExcludedTrack("content://media/external/audio/media/43", exclusions).not())
        // المسافات الزائدة تُقصّ من الطرفين: المفتاح والمدخل.
        assertTrue(isExcludedTrack(" $uri ", setOf(trackExclusionKey(uri))))
    }

    @Test
    fun `isExcludedItem combines track and folder`() {
        val exclusions = setOf(folderExclusionKey("Music/Ringtones"))
        assertTrue(
            isExcludedItem(
                mediaUri = "content://media/external/audio/media/1",
                relativePath = "Music/Ringtones/",
                exclusions = exclusions
            )
        )
        assertFalse(
            isExcludedItem(
                mediaUri = "content://media/external/audio/media/1",
                relativePath = "Music/Songs/",
                exclusions = exclusions
            )
        )
        val trackOnly = setOf(trackExclusionKey("content://media/external/audio/media/1"))
        assertTrue(
            isExcludedItem(
                mediaUri = "content://media/external/audio/media/1",
                relativePath = "Music/Songs/",
                exclusions = trackOnly
            )
        )
    }

    @Test
    fun `relativePathFromDocId strips volume prefix`() {
        assertEquals("Music/Ringtones", relativePathFromDocId("primary:Music/Ringtones"))
        assertEquals("Music/song.mp3", relativePathFromDocId("primary:Music/song.mp3"))
        assertEquals("Music", relativePathFromDocId("1234-ABCD:Music"))
        assertNull(relativePathFromDocId("nodivider"))
        assertNull(relativePathFromDocId("primary:"))
    }

    @Test
    fun `folderRelativePathOfMediaPath derives parent under storage roots`() {
        assertEquals(
            "Music/Ringtones",
            folderRelativePathOfMediaPath("/storage/emulated/0/Music/Ringtones/song.mp3")
        )
        assertEquals(
            "Music",
            folderRelativePathOfMediaPath("/storage/1234-ABCD/Music/song.mp3")
        )
        assertNull(folderRelativePathOfMediaPath("/other/path/song.mp3"))
        assertNull(folderRelativePathOfMediaPath("/storage/emulated/0/song.mp3"))
    }

    @Test
    fun `describeExclusion labels kind and display text`() {
        // المفتاح المخزَّن مطبَّع (أحرف صغيرة) — فالعرض يعرض
        // الصيغة المطبَّعة نفسها، لا المسار الأصلي.
        assertEquals(
            "مجلد" to "music/ringtones",
            describeExclusion(folderExclusionKey("Music/Ringtones"))
        )
        assertEquals(
            "مقطع" to "song.mp3",
            describeExclusion("track:content://com.android.externalstorage.documents/document/primary%3AMusic%2Fsong.mp3")
        )
    }

    @Test
    fun `filterExcludedRows keeps clean rows and reports excluded ids`() {
        val rows = listOf(
            row(id = 1L, relativePath = "Music/Ringtones/"),
            row(id = 2L, relativePath = "Music/Songs/"),
            row(id = 3L, relativePath = "Music/Ringtones/Sub/")
        )
        val exclusions = setOf(folderExclusionKey("Music/Ringtones"))
        val (kept, excludedIds) = filterExcludedRows(rows, exclusions)
        assertEquals(listOf(2L), kept.map { it.mediaId })
        assertEquals(
            setOf("mediastore_audio_1", "mediastore_audio_3"),
            excludedIds.toSet()
        )
    }

    @Test
    fun `mergeScannedTracks skips excluded tracks and folders`() {
        val scanned = listOf(
            item("a", "content://media/external/audio/media/1"),
            item("b", "file:///storage/emulated/0/Music/Ringtones/x.mp3"),
            item("c", "file:///storage/emulated/0/Music/Songs/y.mp3")
        )
        val result = mergeScannedTracks(
            existing = emptyList(),
            scanned = scanned,
            exclusions = setOf(
                trackExclusionKey("content://media/external/audio/media/1"),
                folderExclusionKey("Music/Ringtones")
            )
        )
        assertEquals(listOf("c"), result.newItems.map { it.id })
    }

    @Test
    fun `collectFolderMediaDocs collects when doc ids match no exclusion`() {
        // معرّفات مستندات معتمة («d1») لا تطابق أي استبعاد —
        // لا استبعاد عرضي: المطابقة على المسار النسبي فقط.
        val tree = mapOf(
            "root" to listOf(
                FolderDocEntry("d1", "Ringtones", "vnd.android.document/directory", true),
                FolderDocEntry("d2", "Songs", "vnd.android.document/directory", true)
            ),
            "d1" to listOf(
                FolderDocEntry("f1", "tone.mp3", "audio/mpeg", false)
            ),
            "d2" to listOf(
                FolderDocEntry("f2", "song.mp3", "audio/mpeg", false)
            )
        )
        val found = collectFolderMediaDocs(
            rootDocId = "root",
            isExcludedDir = { docId ->
                isExcludedFolder(relativePathFromDocId(docId), setOf(folderExclusionKey("Music/Ringtones")))
            },
            listChildren = { tree[it].orEmpty() }
        )
        assertEquals(listOf("f1", "f2"), found.map { it.docId })
    }

    @Test
    fun `collectFolderMediaDocs skips subdir whose doc id is excluded`() {
        val tree = mapOf(
            "primary:Music" to listOf(
                FolderDocEntry("primary:Music/Ringtones", "Ringtones", "vnd.android.document/directory", true),
                FolderDocEntry("primary:Music/Songs", "Songs", "vnd.android.document/directory", true)
            ),
            "primary:Music/Ringtones" to listOf(
                FolderDocEntry("primary:Music/Ringtones/tone.mp3", "tone.mp3", "audio/mpeg", false)
            ),
            "primary:Music/Songs" to listOf(
                FolderDocEntry("primary:Music/Songs/song.mp3", "song.mp3", "audio/mpeg", false)
            )
        )
        val exclusions = setOf(folderExclusionKey("Music/Ringtones"))
        val found = collectFolderMediaDocs(
            rootDocId = "primary:Music",
            isExcludedDir = { docId -> isExcludedFolder(relativePathFromDocId(docId), exclusions) },
            listChildren = { tree[it].orEmpty() }
        )
        assertEquals(
            listOf("primary:Music/Songs/song.mp3"),
            found.map { it.docId }
        )
    }

    @Test
    fun `collectFolderMediaDocs never checks the root itself`() {
        // الاستيراد الصريح لمجلد مستبعَد تجاوز مقصود (override):
        // الجذر لا يُفحَص أبداً — فقط المجلدات الفرعية.
        val tree = mapOf(
            "primary:Music/Ringtones" to listOf(
                FolderDocEntry("primary:Music/Ringtones/tone.mp3", "tone.mp3", "audio/mpeg", false)
            )
        )
        val exclusions = setOf(folderExclusionKey("Music/Ringtones"))
        val found = collectFolderMediaDocs(
            rootDocId = "primary:Music/Ringtones",
            isExcludedDir = { docId -> isExcludedFolder(relativePathFromDocId(docId), exclusions) },
            listChildren = { tree[it].orEmpty() }
        )
        assertEquals(
            listOf("primary:Music/Ringtones/tone.mp3"),
            found.map { it.docId }
        )
    }
}
