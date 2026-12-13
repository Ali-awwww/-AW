package com.example.media

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * الجولة 14 (حزمة C) — ترحيل Room v8→v9 على قاعدة
 * حقيقية: عمود `thumbnailUrl` في `download_tasks` فقط
 * (رابط غلاف المنصة كان يضيع عند موت العملية)، وبقية
 * الجداول بلا مساس فمكتبة مستخدم قائم تنتقل دون فقدان.
 *
 * ملف v8 يدوي بـ SQL الخام من `app/schemas/.../8.json`
 * (جمل CREATE الخمس + هاش الهوية v8) على نمط اختبارات
 * الترحيل السابقة، ثم يفتحه Room v9 بكل الترحيلات
 * فيُنفَّذ الترحيل الحقيقي ويُتحقَّق مخططه.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LibraryMigrationV9RobolectricTest {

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

    private class V8OpenHelper(context: Context) :
        SQLiteOpenHelper(context, DB_NAME, null, 8) {

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `media_items` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `artistOrDesc` TEXT NOT NULL, `artist` TEXT NOT NULL DEFAULT '', `addedAtMs` INTEGER NOT NULL DEFAULT 0, `album` TEXT NOT NULL DEFAULT '', `trackNumber` INTEGER NOT NULL DEFAULT 0, `discNumber` INTEGER NOT NULL DEFAULT 0, `mediaUri` TEXT NOT NULL, `artworkUri` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, `mediaType` TEXT NOT NULL, `category` TEXT NOT NULL, `isFavorite` INTEGER NOT NULL, `isLocal` INTEGER NOT NULL, `subtitleUri` TEXT, `list` TEXT NOT NULL, `sourceChannel` TEXT NOT NULL DEFAULT '', `folderPath` TEXT NOT NULL DEFAULT '', `sourceUrl` TEXT NOT NULL DEFAULT '', PRIMARY KEY(`list`, `id`))")
            db.execSQL("CREATE TABLE IF NOT EXISTS `playlists` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL, `itemsJson` TEXT NOT NULL, `checkpointJson` TEXT, `sourceTreeUri` TEXT, PRIMARY KEY(`id`))")
            db.execSQL("CREATE TABLE IF NOT EXISTS `history` (`rowId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `itemJson` TEXT NOT NULL, `lastPositionMs` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, `playedAt` INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `download_tasks` (`id` TEXT NOT NULL, `url` TEXT NOT NULL, `fileName` TEXT NOT NULL, `progress` REAL NOT NULL, `bytesDownloaded` INTEGER NOT NULL, `totalBytes` INTEGER NOT NULL, `status` TEXT NOT NULL, `mediaType` TEXT NOT NULL, `savedUri` TEXT, `errorMessage` TEXT, `supportsResume` INTEGER NOT NULL, `timestamp` INTEGER NOT NULL, `originUrl` TEXT NOT NULL, `audioUrl` TEXT NOT NULL, `expiresAtMs` INTEGER NOT NULL, `sourceChannel` TEXT NOT NULL, PRIMARY KEY(`id`))")
            db.execSQL("CREATE TABLE IF NOT EXISTS `voiceprints` (`trackKey` TEXT NOT NULL, `fileFingerprint` TEXT NOT NULL, `modelVersion` TEXT NOT NULL, `embedding` BLOB, `quality` REAL NOT NULL, `failureReason` TEXT, `updatedAtMs` INTEGER NOT NULL, PRIMARY KEY(`trackKey`))")
            db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            db.execSQL("INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, 'e8628b989201b188efbea9fb06646e4c')")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            // لا ترقية هنا قصداً — Room هو من يرحّل عند الفتح.
        }
    }

    @Test
    fun `v8 downloads survive and thumbnail url round trips`() {
        val helper = V8OpenHelper(app)
        val wdb = helper.writableDatabase
        wdb.execSQL(
            "INSERT INTO download_tasks (id, url, fileName, progress, bytesDownloaded, totalBytes, status, mediaType, savedUri, errorMessage, supportsResume, timestamp, originUrl, audioUrl, expiresAtMs, sourceChannel) " +
                "VALUES ('d1', 'https://x/v.mp4', 'محاضرة.mp4', 0.5, 500, 1000, 'PAUSED', 'VIDEO', NULL, NULL, 1, 123, 'https://facebook.com/reel/1', '', 0, 'قناة سمير')"
        )
        wdb.execSQL(
            "INSERT INTO media_items (id, title, artistOrDesc, artist, addedAtMs, album, trackNumber, discNumber, mediaUri, artworkUri, durationMs, mediaType, category, isFavorite, isLocal, subtitleUri, list, sourceChannel, folderPath, sourceUrl) " +
                "VALUES ('dl_x', 'Lecture.mp4', 'محمّل', '', 999, '', 0, 0, 'content://dl/x', 'art-x', 60000, 'VIDEO', 'التحميلات', 1, 1, NULL, 'videos', 'قناة سمير', '', 'https://facebook.com/reel/1')"
        )
        wdb.close()
        helper.close()

        val db = Room.databaseBuilder(app, AWLibraryDatabase::class.java, DB_NAME)
            .addMigrations(
                MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4,
                MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7,
                MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11
            )
            .build()
        val storage = LibraryPersistence(app, db)
        try {
            // لا فقدان: التنزيل القديم بغلاف فارغ، والمكتبة كما كانت.
            val downloads = storage.loadDownloads()
            assertEquals(listOf("d1"), downloads.map { it.id })
            assertEquals("", downloads.single().thumbnailUrl)
            assertEquals("قناة سمير", downloads.single().sourceChannel)
            assertEquals(listOf("dl_x"), storage.loadVideos().map { it.id })

            // الغلاف يُحفَظ ويعود من Room نفسه.
            storage.saveDownloads(
                downloads.map {
                    it.copy(
                        thumbnailUrl = "https://cdn.example.com/cover.jpg"
                    )
                }
            )
            assertEquals(
                "https://cdn.example.com/cover.jpg",
                storage.loadDownloads().single().thumbnailUrl
            )
        } finally {
            db.close()
        }
    }

    private companion object {
        const val DB_NAME = "migration-v9-test.db"
    }
}
