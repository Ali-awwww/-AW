package com.example.media

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * الجولة 21 (حزمة D) — ترحيل Room v10→v11 على قاعدة
 * حقيقية: أربعة أعمدة وسوم يدوية قابلة للغياب في
 * `media_items` (تحرير وسوم عنصر المسح يصمد بعد
 * إعادة المسح) وبقية الجداول بلا مساس، فمكتبة
 * مستخدم قائم تنتقل دون فقدان ووسومه اليدوية تبدأ
 * غائبة بصدق (null = لم يُحرَّر قط).
 *
 * ملف v10 يدوي بـ SQL الخام من `app/schemas/.../10.json`
 * (جمل CREATE الست + هاش الهوية v10) على نمط اختبارات
 * الترحيل السابقة، ثم يفتحه Room v11 بكل الترحيلات
 * فيُنفَّذ الترحيل الحقيقي ويُتحقَّق مخططه.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LibraryMigrationV11RobolectricTest {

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

    private class V10OpenHelper(context: Context) :
        SQLiteOpenHelper(context, DB_NAME, null, 10) {

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `media_items` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `artistOrDesc` TEXT NOT NULL, `artist` TEXT NOT NULL DEFAULT '', `addedAtMs` INTEGER NOT NULL DEFAULT 0, `album` TEXT NOT NULL DEFAULT '', `trackNumber` INTEGER NOT NULL DEFAULT 0, `discNumber` INTEGER NOT NULL DEFAULT 0, `mediaUri` TEXT NOT NULL, `artworkUri` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, `mediaType` TEXT NOT NULL, `category` TEXT NOT NULL, `isFavorite` INTEGER NOT NULL, `isLocal` INTEGER NOT NULL, `subtitleUri` TEXT, `list` TEXT NOT NULL, `sourceChannel` TEXT NOT NULL DEFAULT '', `folderPath` TEXT NOT NULL DEFAULT '', `sourceUrl` TEXT NOT NULL DEFAULT '', PRIMARY KEY(`list`, `id`))")
            db.execSQL("CREATE TABLE IF NOT EXISTS `playlists` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL, `itemsJson` TEXT NOT NULL, `checkpointJson` TEXT, `sourceTreeUri` TEXT, PRIMARY KEY(`id`))")
            db.execSQL("CREATE TABLE IF NOT EXISTS `history` (`rowId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `itemJson` TEXT NOT NULL, `lastPositionMs` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, `playedAt` INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `download_tasks` (`id` TEXT NOT NULL, `url` TEXT NOT NULL, `fileName` TEXT NOT NULL, `progress` REAL NOT NULL, `bytesDownloaded` INTEGER NOT NULL, `totalBytes` INTEGER NOT NULL, `status` TEXT NOT NULL, `mediaType` TEXT NOT NULL, `savedUri` TEXT, `errorMessage` TEXT, `supportsResume` INTEGER NOT NULL, `timestamp` INTEGER NOT NULL, `originUrl` TEXT NOT NULL, `audioUrl` TEXT NOT NULL, `expiresAtMs` INTEGER NOT NULL, `sourceChannel` TEXT NOT NULL, `thumbnailUrl` TEXT NOT NULL DEFAULT '', `mediaLabel` TEXT NOT NULL DEFAULT '', PRIMARY KEY(`id`))")
            db.execSQL("CREATE TABLE IF NOT EXISTS `voiceprints` (`trackKey` TEXT NOT NULL, `fileFingerprint` TEXT NOT NULL, `modelVersion` TEXT NOT NULL, `embedding` BLOB, `quality` REAL NOT NULL, `failureReason` TEXT, `updatedAtMs` INTEGER NOT NULL, PRIMARY KEY(`trackKey`))")
            db.execSQL("CREATE TABLE IF NOT EXISTS `play_counts` (`mediaType` TEXT NOT NULL, `itemId` TEXT NOT NULL, `count` INTEGER NOT NULL, `lastPlayedAtMs` INTEGER NOT NULL, PRIMARY KEY(`mediaType`, `itemId`))")
            db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            db.execSQL("INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '8ecc5e568c4f5507a1a66d9d755d1d3b')")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            // لا ترقية هنا قصداً — Room هو من يرحّل عند الفتح.
        }
    }

    private fun openMigrated(): Pair<AWLibraryDatabase, LibraryPersistence> {
        val db = Room.databaseBuilder(app, AWLibraryDatabase::class.java, DB_NAME)
            .addMigrations(
                MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4,
                MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7,
                MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10,
                MIGRATION_10_11
            )
            .build()
        return db to LibraryPersistence(app, db)
    }

    @Test
    fun `v10 library survives with no manual tags invented`() {
        val helper = V10OpenHelper(app)
        val wdb = helper.writableDatabase
        wdb.execSQL(
            "INSERT INTO media_items (id, title, artistOrDesc, artist, addedAtMs, album, trackNumber, discNumber, mediaUri, artworkUri, durationMs, mediaType, category, isFavorite, isLocal, subtitleUri, list, sourceChannel, folderPath, sourceUrl) " +
                "VALUES ('mediastore_audio_7', 'track07', 'Unknown', 'Unknown', 999, 'Unknown album', 1, 0, 'content://media/external/audio/media/7', '', 60000, 'AUDIO', 'مكتبة الجهاز', 1, 1, NULL, 'audios', '', 'Download/', '')"
        )
        wdb.execSQL(
            "INSERT INTO play_counts (mediaType, itemId, count, lastPlayedAtMs) " +
                "VALUES ('AUDIO', 'mediastore_audio_7', 3, 1234)"
        )
        wdb.close()
        helper.close()

        val (db, storage) = openMigrated()
        try {
            val audios = storage.loadAudios()
            assertEquals(listOf("mediastore_audio_7"), audios.map { it.id })
            val item = audios.single()
            assertEquals("track07", item.title)
            assertEquals(999L, item.addedAtMs)
            // لا وسم يدوي يُخترع لمكتبة قائمة.
            assertNull(item.manualTitle)
            assertNull(item.manualArtist)
            assertNull(item.manualAlbum)
            assertNull(item.manualDescription)
            // بقية الجداول بلا مساس.
            assertEquals(
                3,
                storage.loadPlayCounts()[
                    playCountKey(MediaType.AUDIO, "mediastore_audio_7")
                ]?.count
            )
        } finally {
            db.close()
        }
    }

    @Test
    fun `manual tags round trip through migrated room incl cleared`() {
        val helper = V10OpenHelper(app)
        helper.writableDatabase.close()
        helper.close()

        val (db, storage) = openMigrated()
        try {
            val edited = MediaItemData(
                id = "mediastore_audio_7",
                title = "محاضرة الصبر",
                artistOrDesc = "سمير مصطفى",
                mediaUri = "content://media/external/audio/media/7",
                artworkUri = "",
                durationMs = 60_000L,
                mediaType = MediaType.AUDIO,
                category = "مكتبة الجهاز",
                isLocal = true,
                artist = "سمير مصطفى",
                album = "",
                manualTitle = "محاضرة الصبر",
                manualArtist = "سمير مصطفى",
                // مسح ألبوم قصداً: فارغ صريح لا غياب.
                manualAlbum = ""
            )
            storage.saveAudios(listOf(edited))
            val back = storage.loadAudios().single()
            assertEquals("محاضرة الصبر", back.manualTitle)
            assertEquals("سمير مصطفى", back.manualArtist)
            assertEquals("", back.manualAlbum)
            assertNull(back.manualDescription)
        } finally {
            db.close()
        }
    }

    private companion object {
        const val DB_NAME = "migration-v11-test.db"
    }
}
