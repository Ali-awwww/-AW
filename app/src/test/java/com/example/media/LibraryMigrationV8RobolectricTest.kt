package com.example.media

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * الجولة 13 (حزمة A) — ترحيل Room v7→v8 على قاعدة
 * حقيقية: جدول `voiceprints` جديد فقط (بصمات صوت
 * المتحدث)، والجداول الأربعة القائمة بلا مساس فمكتبة
 * مستخدم قائم تنتقل دون فقدان.
 *
 * ملف v7 يدوي بـ SQL الخام من `app/schemas/.../7.json`
 * (جمل CREATE الأربع + هاش الهوية v7) على نمط اختبارات
 * الترحيل السابقة، ثم يفتحه Room v8 بكل الترحيلات
 * فيُنفَّذ إنشاء الجدول الحقيقي ويُتحقَّق مخططه.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LibraryMigrationV8RobolectricTest {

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

    private class V7OpenHelper(context: Context) :
        SQLiteOpenHelper(context, DB_NAME, null, 7) {

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `media_items` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `artistOrDesc` TEXT NOT NULL, `artist` TEXT NOT NULL DEFAULT '', `addedAtMs` INTEGER NOT NULL DEFAULT 0, `album` TEXT NOT NULL DEFAULT '', `trackNumber` INTEGER NOT NULL DEFAULT 0, `discNumber` INTEGER NOT NULL DEFAULT 0, `mediaUri` TEXT NOT NULL, `artworkUri` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, `mediaType` TEXT NOT NULL, `category` TEXT NOT NULL, `isFavorite` INTEGER NOT NULL, `isLocal` INTEGER NOT NULL, `subtitleUri` TEXT, `list` TEXT NOT NULL, `sourceChannel` TEXT NOT NULL DEFAULT '', `folderPath` TEXT NOT NULL DEFAULT '', PRIMARY KEY(`list`, `id`))")
            db.execSQL("CREATE TABLE IF NOT EXISTS `playlists` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL, `itemsJson` TEXT NOT NULL, `checkpointJson` TEXT, `sourceTreeUri` TEXT, PRIMARY KEY(`id`))")
            db.execSQL("CREATE TABLE IF NOT EXISTS `history` (`rowId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `itemJson` TEXT NOT NULL, `lastPositionMs` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, `playedAt` INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `download_tasks` (`id` TEXT NOT NULL, `url` TEXT NOT NULL, `fileName` TEXT NOT NULL, `progress` REAL NOT NULL, `bytesDownloaded` INTEGER NOT NULL, `totalBytes` INTEGER NOT NULL, `status` TEXT NOT NULL, `mediaType` TEXT NOT NULL, `savedUri` TEXT, `errorMessage` TEXT, `supportsResume` INTEGER NOT NULL, `timestamp` INTEGER NOT NULL, `originUrl` TEXT NOT NULL, `audioUrl` TEXT NOT NULL, `expiresAtMs` INTEGER NOT NULL, `sourceChannel` TEXT NOT NULL, PRIMARY KEY(`id`))")
            db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            db.execSQL("INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, 'a9afd32ed394b53999481af8963e44c7')")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            // لا ترقية هنا قصداً — Room هو من يرحّل عند الفتح.
        }
    }

    @Test
    fun `v7 library survives and voiceprints table works`() {
        val helper = V7OpenHelper(app)
        val wdb = helper.writableDatabase
        wdb.execSQL(
            "INSERT INTO media_items (id, title, artistOrDesc, artist, addedAtMs, album, trackNumber, discNumber, mediaUri, artworkUri, durationMs, mediaType, category, isFavorite, isLocal, subtitleUri, list, sourceChannel, folderPath) " +
                "VALUES ('dl_x', 'Lecture.mp4', 'محمّل', '', 999, '', 0, 0, 'content://dl/x', 'art-x', 60000, 'VIDEO', 'التحميلات', 1, 1, NULL, 'videos', 'قناة سمير', '')"
        )
        wdb.execSQL(
            "INSERT INTO playlists (id, name, description, itemsJson, checkpointJson, sourceTreeUri) " +
                "VALUES ('p1', 'محاضرات', '', '[]', NULL, NULL)"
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
            // لا فقدان: المكتبة والقوائم كما كانت.
            val videos = storage.loadVideos()
            assertEquals(listOf("dl_x"), videos.map { it.id })
            assertEquals("قناة سمير", videos.first().sourceChannel)
            assertEquals(
                listOf("محاضرات"), storage.loadPlaylists().map { it.name }
            )

            // جدول البصمات فارغ أولاً ثم يعمل كاملاً.
            assertTrue(storage.loadVoiceprints().isEmpty())
            val embedding = l2Normalize(
                FloatArray(192) { if (it == 0) 1f else 0.01f }
            )
            storage.saveVoiceprint(
                TrackVoiceprint("content://dl/x", embedding, 0.9f)
                    .toEntity("12345:60000", VOICEPRINT_MODEL_VERSION, 111L)
            )
            storage.saveVoiceprint(
                TrackVoiceprint(
                    "content://broken", null,
                    failureReason = "صيغة صوت لا يفكّها الجهاز"
                ).toEntity("9:1000", VOICEPRINT_MODEL_VERSION, 222L)
            )
            val loaded = storage.loadVoiceprints()
            assertEquals(2, loaded.size)
            val restored = storage.loadVoiceprint("content://dl/x")
            assertNotNull(restored)
            val restoredPrint = restored!!.toTrackVoiceprint()
            assertNotNull(restoredPrint.embedding)
            assertTrue(
                cosineSimilarity(embedding, restoredPrint.embedding!!) > 0.999f
            )
            assertEquals(0.9f, restoredPrint.quality, 0.001f)
            assertEquals(
                "صيغة صوت لا يفكّها الجهاز",
                storage.loadVoiceprint("content://broken")?.failureReason
            )

            // حذف البصمات لا يمسّ المكتبة.
            storage.clearVoiceprints()
            assertTrue(storage.loadVoiceprints().isEmpty())
            assertEquals(listOf("dl_x"), storage.loadVideos().map { it.id })
        } finally {
            db.close()
        }
    }

    private companion object {
        const val DB_NAME = "migration-v8-test.db"
    }
}
