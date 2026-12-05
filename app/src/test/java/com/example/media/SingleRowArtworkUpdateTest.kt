package com.example.media

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v1.0.18 (A2 — 515 remainder) — تحديث غلاف عنصر واحد كان
 * يعيد كتابة الجدول كاملاً (`replaceList` = حذف الكل ثم
 * إدراج الكل) لكل عنصر: `updateItemArtwork` يستدعي
 * `persistVideos()` / `persistAudios()` / `persistPlaylists()`
 * زائد جولة تحميل/حفظ كاملة للتنزيلات. هذه الاختبارات تثبت
 * أن تحديث عنصر واحد يكتب صفاً واحداً بالضبط — لا إعادة
 * كتابة جدول — على Room حقيقي في الذاكرة.
 *
 * CI-only: تحتاج Room حقيقياً وRobolectric (مثل
 * LibraryMigrationAndScanRobolectricTest) فلا تعمل في
 * kotlinc harness؛ الدليل الكامل هو workflow النشر.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SingleRowArtworkUpdateTest {

    private lateinit var app: Application
    private lateinit var storage: LibraryPersistence

    @Before
    fun setup() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences("media_player_storage", Context.MODE_PRIVATE)
            .edit().clear().commit()
        val db = Room.inMemoryDatabaseBuilder(app, AWLibraryDatabase::class.java).build()
        storage = LibraryPersistence(app, db)
    }

    private fun video(id: String, artworkUri: String) = MediaItemData(
        id = id, title = "t-$id", artistOrDesc = "a",
        mediaUri = "file:///x/$id.mp4", artworkUri = artworkUri,
        mediaType = MediaType.VIDEO
    )

    private fun audio(id: String, artworkUri: String) = MediaItemData(
        id = id, title = "t-$id", artistOrDesc = "a",
        mediaUri = "file:///x/$id.mp3", artworkUri = artworkUri,
        mediaType = MediaType.AUDIO
    )

    @Test
    fun `video artwork update writes exactly one row`() {
        storage.saveVideos(
            listOf(video("v1", "old1"), video("v2", "old2"), video("v3", "old3"))
        )
        val rows = storage.updateMediaItemArtwork("videos", "v2", "new2")
        assertEquals(1, rows)
        val after = storage.loadVideos()
        assertEquals("new2", after.find { it.id == "v2" }?.artworkUri)
        assertEquals("old1", after.find { it.id == "v1" }?.artworkUri)
        assertEquals("old3", after.find { it.id == "v3" }?.artworkUri)
    }

    @Test
    fun `audio artwork update does not touch videos`() {
        storage.saveVideos(listOf(video("v1", "old1")))
        storage.saveAudios(listOf(audio("a1", "oldA"), audio("a2", "oldB")))
        val rows = storage.updateMediaItemArtwork("audios", "a2", "newB")
        assertEquals(1, rows)
        assertEquals("old1", storage.loadVideos().single().artworkUri)
        val audios = storage.loadAudios()
        assertEquals("oldA", audios.find { it.id == "a1" }?.artworkUri)
        assertEquals("newB", audios.find { it.id == "a2" }?.artworkUri)
    }

    @Test
    fun `downloaded artwork update writes exactly one row`() {
        storage.saveDownloadedMedia(
            listOf(video("d1", "oldD1"), video("d2", "oldD2"))
        )
        val rows = storage.updateMediaItemArtwork("downloaded", "d1", "newD1")
        assertEquals(1, rows)
        val after = storage.loadDownloadedMedia()
        assertEquals("newD1", after.find { it.id == "d1" }?.artworkUri)
        assertEquals("oldD2", after.find { it.id == "d2" }?.artworkUri)
    }

    @Test
    fun `update of a missing id writes zero rows and changes nothing`() {
        storage.saveVideos(listOf(video("v1", "old1")))
        val rows = storage.updateMediaItemArtwork("videos", "nope", "new")
        assertEquals(0, rows)
        assertEquals("old1", storage.loadVideos().single().artworkUri)
    }

    @Test
    fun `playlist member update rewrites only that playlist row`() {
        val pl1 = Playlist(
            id = "p1", name = "one",
            items = listOf(audio("a1", "old1"), audio("a2", "old2"))
        )
        val pl2 = Playlist(
            id = "p2", name = "two",
            items = listOf(audio("a1", "old1"))
        )
        storage.savePlaylists(listOf(pl1, pl2))
        assertTrue(storage.updatePlaylistItemArtwork("p1", "a2", "new2"))
        val after = storage.loadPlaylists()
        val afterPl1 = after.find { it.id == "p1" }!!
        val afterPl2 = after.find { it.id == "p2" }!!
        assertEquals("new2", afterPl1.items.find { it.id == "a2" }?.artworkUri)
        assertEquals("old1", afterPl1.items.find { it.id == "a1" }?.artworkUri)
        // القائمة الأخرى لم تُمسّ: عنصرها نفسه ما زال بالغلاف القديم.
        assertEquals("old1", afterPl2.items.single().artworkUri)
    }

    @Test
    fun `playlist update of a missing member returns false`() {
        storage.savePlaylists(
            listOf(Playlist(id = "p1", name = "one", items = listOf(audio("a1", "old1"))))
        )
        assertTrue(!storage.updatePlaylistItemArtwork("p1", "nope", "new"))
        assertEquals("old1", storage.loadPlaylists().single().items.single().artworkUri)
    }

    @Test
    fun `history artwork update touches only the matching entry`() {
        val e1 = PlaybackHistoryEntry(item = video("v1", "old1"), playedAt = 1000L)
        val e2 = PlaybackHistoryEntry(item = video("v2", "old2"), playedAt = 2000L)
        storage.saveHistory(listOf(e1, e2))
        val rows = storage.updateHistoryItemArtwork("v2", "new2")
        assertEquals(1, rows)
        val after = storage.loadHistory()
        assertEquals("new2", after.find { it.item.id == "v2" }?.item?.artworkUri)
        assertEquals("old1", after.find { it.item.id == "v1" }?.item?.artworkUri)
    }

    @Test
    fun `history batch update touches only the listed entries`() {
        val e1 = PlaybackHistoryEntry(item = video("v1", "old1"), playedAt = 1000L)
        val e2 = PlaybackHistoryEntry(item = audio("a1", "oldA"), playedAt = 2000L)
        val e3 = PlaybackHistoryEntry(item = video("v3", "old3"), playedAt = 3000L)
        storage.saveHistory(listOf(e1, e2, e3))
        val rows = storage.updateHistoryArtwork(mapOf("v1" to "", "a1" to ""))
        assertEquals(2, rows)
        val after = storage.loadHistory()
        assertEquals("", after.find { it.item.id == "v1" }?.item?.artworkUri)
        assertEquals("", after.find { it.item.id == "a1" }?.item?.artworkUri)
        assertEquals("old3", after.find { it.item.id == "v3" }?.item?.artworkUri)
    }
}
