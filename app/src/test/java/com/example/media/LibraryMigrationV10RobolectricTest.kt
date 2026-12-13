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
 * الجولة 17 (حزمة B) — ترحيل Room v9→v10 على قاعدة
 * حقيقية: جدول `play_counts` جديد (عدّاد «الأكثر
 * تشغيلاً») وعمود `mediaLabel` في `download_tasks`
 * (هوية الوسيط المختار) وبقية الجداول بلا مساس
 * فمكتبة مستخدم قائم تنتقل دون فقدان، وعدّاداته
 * تبدأ من الصفر بصدق — لا تاريخ تشغيل سابق يُخترع.
 *
 * ملف v9 يدوي بـ SQL الخام من `app/schemas/.../9.json`
 * (جمل CREATE الخمس + هاش الهوية v9) على نمط اختبارات
 * الترحيل السابقة، ثم يفتحه Room v10 بكل الترحيلات
 * فيُنفَّذ الترحيل الحقيقي ويُتحقَّق مخططه.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LibraryMigrationV10RobolectricTest {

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

    private class V9OpenHelper(context: Context) :
        SQLiteOpenHelper(context, DB_NAME, null, 9) {

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `media_items` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `artistOrDesc` TEXT NOT NULL, `artist` TEXT NOT NULL DEFAULT '', `addedAtMs` INTEGER NOT NULL DEFAULT 0, `album` TEXT NOT NULL DEFAULT '', `trackNumber` INTEGER NOT NULL DEFAULT 0, `discNumber` INTEGER NOT NULL DEFAULT 0, `mediaUri` TEXT NOT NULL, `artworkUri` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, `mediaType` TEXT NOT NULL, `category` TEXT NOT NULL, `isFavorite` INTEGER NOT NULL, `isLocal` INTEGER NOT NULL, `subtitleUri` TEXT, `list` TEXT NOT NULL, `sourceChannel` TEXT NOT NULL DEFAULT '', `folderPath` TEXT NOT NULL DEFAULT '', `sourceUrl` TEXT NOT NULL DEFAULT '', PRIMARY KEY(`list`, `id`))")
            db.execSQL("CREATE TABLE IF NOT EXISTS `playlists` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL, `itemsJson` TEXT NOT NULL, `checkpointJson` TEXT, `sourceTreeUri` TEXT, PRIMARY KEY(`id`))")
            db.execSQL("CREATE TABLE IF NOT EXISTS `history` (`rowId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `itemJson` TEXT NOT NULL, `lastPositionMs` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, `playedAt` INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `download_tasks` (`id` TEXT NOT NULL, `url` TEXT NOT NULL, `fileName` TEXT NOT NULL, `progress` REAL NOT NULL, `bytesDownloaded` INTEGER NOT NULL, `totalBytes` INTEGER NOT NULL, `status` TEXT NOT NULL, `mediaType` TEXT NOT NULL, `savedUri` TEXT, `errorMessage` TEXT, `supportsResume` INTEGER NOT NULL, `timestamp` INTEGER NOT NULL, `originUrl` TEXT NOT NULL, `audioUrl` TEXT NOT NULL, `expiresAtMs` INTEGER NOT NULL, `sourceChannel` TEXT NOT NULL, `thumbnailUrl` TEXT NOT NULL DEFAULT '', PRIMARY KEY(`id`))")
            db.execSQL("CREATE TABLE IF NOT EXISTS `voiceprints` (`trackKey` TEXT NOT NULL, `fileFingerprint` TEXT NOT NULL, `modelVersion` TEXT NOT NULL, `embedding` BLOB, `quality` REAL NOT NULL, `failureReason` TEXT, `updatedAtMs` INTEGER NOT NULL, PRIMARY KEY(`trackKey`))")
            db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            db.execSQL("INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '4f866cf280efea3e54a816e0004677cb')")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            // لا ترقية هنا قصداً — Room هو من يرحّل عند الفتح.
        }
    }

    @Test
    fun `v9 library survives and play counts start from zero`() {
        val helper = V9OpenHelper(app)
        val wdb = helper.writableDatabase
        wdb.execSQL(
            "INSERT INTO media_items (id, title, artistOrDesc, artist, addedAtMs, album, trackNumber, discNumber, mediaUri, artworkUri, durationMs, mediaType, category, isFavorite, isLocal, subtitleUri, list, sourceChannel, folderPath, sourceUrl) " +
                "VALUES ('a1', 'محاضرة الصبر', 'سمير مصطفى', 'سمير مصطفى', 999, 'شرح التوحيد', 1, 0, 'content://a/1', '', 60000, 'AUDIO', 'General', 1, 1, NULL, 'audios', '', '', '')"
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
            // لا فقدان، والعدّادات فارغة — لا تاريخ مخترع.
            val audios = storage.loadAudios()
            assertEquals(listOf("a1"), audios.map { it.id })
            assertTrue(storage.loadPlayCounts().isEmpty())

            // الزيادة تُحفَظ وتعود من Room نفسه،
            // وآخر تشغيل يتحدث مع كل زيادة.
            val first = storage.incrementPlayCount(audios.single(), 1_000L)
            assertEquals(1, first.count)
            assertEquals(1_000L, first.lastPlayedAtMs)
            val second = storage.incrementPlayCount(audios.single(), 2_000L)
            assertEquals(2, second.count)
            assertEquals(2_000L, second.lastPlayedAtMs)
            val loaded = storage.loadPlayCounts()
            assertEquals(1, loaded.size)
            assertEquals(
                2,
                loaded[playCountKey(MediaType.AUDIO, "a1")]?.count
            )
            // لقطة الإقلاع تحمل العدّادات معها.
            assertEquals(
                2,
                storage.loadStartupSnapshot().playCounts[
                    playCountKey(MediaType.AUDIO, "a1")
                ]?.count
            )
        } finally {
            db.close()
        }
    }

    @Test
    fun `v9 downloads survive and media label round trips`() {
        val helper = V9OpenHelper(app)
        val wdb = helper.writableDatabase
        wdb.execSQL(
            "INSERT INTO download_tasks (id, url, fileName, progress, bytesDownloaded, totalBytes, status, mediaType, savedUri, errorMessage, supportsResume, timestamp, originUrl, audioUrl, expiresAtMs, sourceChannel, thumbnailUrl) " +
                "VALUES ('d1', 'https://cdn.example.com/v2.mp4', 'تغريدة - فيديو 2.mp4', 0.5, 500, 1000, 'PAUSED', 'VIDEO', NULL, NULL, 1, 123, 'https://x.com/u/status/1', '', 0, 'قناة', '')"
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
            // لا فقدان: التنزيل القديم بهوية فارغة (سلوك ما
            // قبل الجولة 17) وبقية حقوله كما كانت.
            val downloads = storage.loadDownloads()
            assertEquals(listOf("d1"), downloads.map { it.id })
            assertEquals("", downloads.single().mediaLabel)
            assertEquals(
                "https://x.com/u/status/1",
                downloads.single().originUrl
            )

            // الهوية تُحفَظ وتعود من Room نفسه.
            storage.saveDownloads(
                downloads.map { it.copy(mediaLabel = "فيديو 2") }
            )
            assertEquals(
                "فيديو 2",
                storage.loadDownloads().single().mediaLabel
            )
        } finally {
            db.close()
        }
    }

    private companion object {
        const val DB_NAME = "migration-v10-test.db"
    }
}
