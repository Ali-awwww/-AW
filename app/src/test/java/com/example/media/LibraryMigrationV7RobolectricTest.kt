package com.example.media

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * الجولة 12 حزمة B — ترحيل Room v6→v7 على قاعدة حقيقية:
 * مفتاح `media_items` يصير مركّباً (`list`, `id`) بدل
 * `id` وحده، فالعنصر المنزّل نفسه يعيش في المكتبة وفي
 * `downloaded` معاً بدل أن يسرق صفّه بسباق حفظ.
 *
 * ملف v6 يدوي بـ SQL الخام من `app/schemas/.../6.json`
 * (جمل CREATE الأربع + هاش الهوية v6) على نمط اختبارات
 * الترحيل السابقة، ثم يفتحه Room v7 بكل الترحيلات
 * فيُنفَّذ إعادة بناء الجدول الحقيقية ويُتحقَّق مخططها.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LibraryMigrationV7RobolectricTest {

    private lateinit var app: Application

    @Before
    fun setup() {
        app = ApplicationProvider.getApplicationContext()
        app.deleteDatabase(DB_NAME)
        app.getSharedPreferences("media_player_storage", Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @After
    fun teardown() {
        app.deleteDatabase(DB_NAME)
    }

    private class V6OpenHelper(context: Context) :
        SQLiteOpenHelper(context, DB_NAME, null, 6) {

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `media_items` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `artistOrDesc` TEXT NOT NULL, `artist` TEXT NOT NULL DEFAULT '', `addedAtMs` INTEGER NOT NULL DEFAULT 0, `album` TEXT NOT NULL DEFAULT '', `trackNumber` INTEGER NOT NULL DEFAULT 0, `discNumber` INTEGER NOT NULL DEFAULT 0, `mediaUri` TEXT NOT NULL, `artworkUri` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, `mediaType` TEXT NOT NULL, `category` TEXT NOT NULL, `isFavorite` INTEGER NOT NULL, `isLocal` INTEGER NOT NULL, `subtitleUri` TEXT, `list` TEXT NOT NULL, `sourceChannel` TEXT NOT NULL DEFAULT '', `folderPath` TEXT NOT NULL DEFAULT '', PRIMARY KEY(`id`))")
            db.execSQL("CREATE TABLE IF NOT EXISTS `playlists` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL, `itemsJson` TEXT NOT NULL, `checkpointJson` TEXT, `sourceTreeUri` TEXT, PRIMARY KEY(`id`))")
            db.execSQL("CREATE TABLE IF NOT EXISTS `history` (`rowId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `itemJson` TEXT NOT NULL, `lastPositionMs` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, `playedAt` INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `download_tasks` (`id` TEXT NOT NULL, `url` TEXT NOT NULL, `fileName` TEXT NOT NULL, `progress` REAL NOT NULL, `bytesDownloaded` INTEGER NOT NULL, `totalBytes` INTEGER NOT NULL, `status` TEXT NOT NULL, `mediaType` TEXT NOT NULL, `savedUri` TEXT, `errorMessage` TEXT, `supportsResume` INTEGER NOT NULL, `timestamp` INTEGER NOT NULL, `originUrl` TEXT NOT NULL, `audioUrl` TEXT NOT NULL, `expiresAtMs` INTEGER NOT NULL, `sourceChannel` TEXT NOT NULL, PRIMARY KEY(`id`))")
            db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            db.execSQL("INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '096eafe5924c3fff5d963321edf9a3f4')")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            // لا ترقية هنا قصداً — Room هو من يرحّل عند الفتح.
        }
    }

    @Test
    fun `v6 rows survive and same id lives in two lists after migration`() {
        val helper = V6OpenHelper(app)
        val wdb = helper.writableDatabase
        // عنصر منزّل في المكتبة (videos) — في v6 لا يستطيع
        // العيش في downloaded أيضاً بالمعرّف نفسه.
        wdb.execSQL(
            "INSERT INTO media_items (id, title, artistOrDesc, artist, addedAtMs, album, trackNumber, discNumber, mediaUri, artworkUri, durationMs, mediaType, category, isFavorite, isLocal, subtitleUri, list, sourceChannel, folderPath) " +
                "VALUES ('dl_x', 'Lecture.mp4', 'محمّل', '', 999, '', 0, 0, 'content://dl/x', 'art-x', 60000, 'VIDEO', 'التحميلات', 1, 1, NULL, 'videos', 'قناة', '')"
        )
        wdb.execSQL(
            "INSERT INTO media_items (id, title, artistOrDesc, artist, addedAtMs, album, trackNumber, discNumber, mediaUri, artworkUri, durationMs, mediaType, category, isFavorite, isLocal, subtitleUri, list, sourceChannel, folderPath) " +
                "VALUES ('a1', 'Song One', 'Artist', 'Beatles', 777, 'Abbey Road', 3, 2, 'u-a1', '', 1000, 'AUDIO', 'General', 0, 1, NULL, 'audios', '', 'Music')"
        )
        // مهمة تنزيل جارية عند موت العملية — حالتها تبقى
        // DOWNLOADING بعد الترحيل والقراءة لإعادة الربط.
        wdb.execSQL(
            "INSERT INTO download_tasks (id, url, fileName, progress, bytesDownloaded, totalBytes, status, mediaType, savedUri, errorMessage, supportsResume, timestamp, originUrl, audioUrl, expiresAtMs, sourceChannel) " +
                "VALUES ('x', 'https://cdn.example.com/v.mp4', 'Lecture.mp4', 0.5, 500, 1000, 'DOWNLOADING', 'VIDEO', NULL, NULL, 1, 12345, '', '', 0, 'قناة')"
        )
        wdb.close()
        helper.close()

        val db = Room.databaseBuilder(app, AWLibraryDatabase::class.java, DB_NAME)
            .addMigrations(
                MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4,
                MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8,
                MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11
            )
            .build()
        val storage = LibraryPersistence(app, db)
        try {
            // لا فقدان: الصفان بكل حقولهما بعد إعادة البناء.
            val videos = storage.loadVideos()
            assertEquals(listOf("dl_x"), videos.map { it.id })
            assertEquals("Lecture.mp4", videos.first().title)
            assertEquals("art-x", videos.first().artworkUri)
            assertEquals("قناة", videos.first().sourceChannel)
            assertTrue(videos.first().isFavorite)
            val audios = storage.loadAudios()
            assertEquals(listOf("Song One"), audios.map { it.title })
            assertEquals("Abbey Road", audios.first().album)
            assertEquals("Music", audios.first().folderPath)
            assertEquals(
                DownloadStatus.DOWNLOADING,
                storage.loadDownloads().first().status
            )

            // المعرّف نفسه في قائمتين معاً: حفظ downloaded
            // لا يسرق صف videos ولا العكس، بأي ترتيب كتابة.
            val downloadedItem = videos.first()
            storage.saveDownloadedMedia(listOf(downloadedItem))
            storage.saveVideos(videos)
            assertEquals(
                listOf("dl_x"),
                storage.loadDownloadedMedia().map { it.id }
            )
            assertEquals(listOf("dl_x"), storage.loadVideos().map { it.id })

            // تحديث غلاف قائمة واحدة لا يمسّ الأخرى.
            val updated = storage.updateMediaItemArtwork(
                LibraryPersistence.LIST_DOWNLOADED, "dl_x", "art-new"
            )
            assertEquals(1, updated)
            assertEquals(
                "art-new",
                storage.loadDownloadedMedia().first().artworkUri
            )
            assertEquals("art-x", storage.loadVideos().first().artworkUri)

            // استبدال قائمة كاملة لا يحذف صف القائمة الأخرى.
            storage.saveVideos(emptyList())
            assertEquals(emptyList<String>(), storage.loadVideos().map { it.id })
            assertEquals(
                listOf("dl_x"),
                storage.loadDownloadedMedia().map { it.id }
            )
            assertEquals(listOf("a1"), storage.loadAudios().map { it.id })
        } finally {
            db.close()
        }
    }

    private companion object {
        const val DB_NAME = "migration-v7-test.db"
    }
}
