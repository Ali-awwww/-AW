package com.example.media

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * دفعة ANR/LMK (2026-12-28):
 * - خدمة المهام الخلفية تصير أمامية في onCreate
 *   نفسها لا بعد رسالة onStartCommand وبناء إشعار
 *   كامل (ForegroundServiceDidNotStartInTime ظهر
 *   5 مرات في 1.0.74/1.0.78).
 * - حفظ قوائم التشغيل والسجل والتنزيلات صار
 *   مجمّعاً غير حاجب للخيط الرئيسي كقوائم
 *   الوسائط، بآخر حالة وحدها، وحفظ متزامن أحدث
 *   يلغي المعلّق، وقراءة بعد حفظ معلّق تراه.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Batch6AnrTest {

    @Test
    fun `background task service is foreground from onCreate`() {
        val controller =
            Robolectric.buildService(BackgroundTaskService::class.java)
        val service = controller.create().get()
        val shadow = Shadows.shadowOf(service)
        // قبل أي onStartCommand: الترقية تمّت أصلاً.
        assertNotNull(shadow.lastForegroundNotification)
        assertEquals(
            BackgroundTasks.NOTIFICATION_ID,
            shadow.lastForegroundNotificationId
        )
        // بدء بسجل فارغ (دفعة 5): الترقية وفاءً بالعقد
        // ثم إزالة الإشعار وإيقاف النفس — لا إشعار
        // دائم بلا مهمة.
        controller.startCommand(0, 1)
        assertTrue(shadow.isStoppedBySelf)
        controller.destroy()
    }

    @Test
    fun `async typed saves keep latest and sync cancels pending`() {
        val context =
            ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(
            context, AWLibraryDatabase::class.java
        ).allowMainThreadQueries().build()
        val storage = LibraryPersistence(context, db)
        fun item(id: String) = MediaItemData(
            id = id, title = "t$id", artistOrDesc = "",
            mediaUri = "file:///$id.mp4", artworkUri = "",
            durationMs = 1000, mediaType = MediaType.AUDIO,
            category = "General", isFavorite = false,
            isLocal = true
        )
        // مكتبة علي المرجعية: قائمة تنزيلات بمئات
        // العناصر كانت تُكتب JSON كاملة والخيط
        // الرئيسي منتظر؛ الآن الإدراج وحده على
        // المستدعي والكتابة مجمّعة في الخلفية.
        val bigPlaylist = Playlist(
            id = "downloads_playlist", name = "التنزيلات",
            items = (1..857).map { item("v$it") }
        )
        storage.savePlaylistsAsync(listOf(bigPlaylist))
        storage.savePlaylistsAsync(
            listOf(bigPlaylist.copy(items = listOf(item("only"))))
        )
        storage.saveHistoryAsync(
            listOf(PlaybackHistoryEntry(item("h1")))
        )
        val dropped = storage.saveDownloadsAsync(
            (1..60).map {
                DownloadItem(
                    id = "d$it", url = "https://x/$it",
                    fileName = "f$it.mp4"
                )
            }
        )
        // عدد المقصوص حساب نقي يعاد فوراً كما قبل.
        assertEquals(10, dropped)
        // قراءة بلا flush صريح ترى المعلّق (تفرّغه).
        assertEquals(
            listOf("only"),
            storage.loadPlaylists().single().items.map { it.id }
        )
        assertEquals(
            listOf("h1"),
            storage.loadHistory().map { it.item.id }
        )
        assertEquals(50, storage.loadDownloads().size)

        // حفظ متزامن أحدث يلغي معلّقاً أقدم فلا يدهسه.
        storage.savePlaylistsAsync(listOf(bigPlaylist))
        storage.savePlaylists(
            listOf(Playlist(id = "sync", name = "متزامنة"))
        )
        storage.flushPendingSaves()
        assertEquals(
            listOf("sync"),
            storage.loadPlaylists().map { it.id }
        )
        assertTrue(storage.flushPendingSaves())
        db.close()
    }

    @Test
    fun `row artwork update patches pending playlist save`() {
        val context =
            ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(
            context, AWLibraryDatabase::class.java
        ).allowMainThreadQueries().build()
        val storage = LibraryPersistence(context, db)
        fun item(id: String, art: String) = MediaItemData(
            id = id, title = "t$id", artistOrDesc = "",
            mediaUri = "file:///$id.mp3", artworkUri = art,
            durationMs = 1000, mediaType = MediaType.AUDIO,
            category = "General", isFavorite = false,
            isLocal = true
        )
        storage.savePlaylists(
            listOf(
                Playlist(
                    id = "p1", name = "قائمة",
                    items = listOf(item("a", "old.jpg"))
                )
            )
        )
        // حفظ كامل معلّق بالغلاف القديم ثم تحديث صفّي
        // أحدث: المعلّق يُرقَّع فلا يرجع الغلاف القديم.
        storage.savePlaylistsAsync(
            listOf(
                Playlist(
                    id = "p1", name = "قائمة",
                    items = listOf(item("a", "old.jpg"))
                )
            )
        )
        assertTrue(
            storage.updatePlaylistItemArtwork(
                "p1", "a", "new.jpg"
            )
        )
        storage.flushPendingSaves()
        assertEquals(
            "new.jpg",
            storage.loadPlaylists().single().items.single()
                .artworkUri
        )
        db.close()
    }
}
