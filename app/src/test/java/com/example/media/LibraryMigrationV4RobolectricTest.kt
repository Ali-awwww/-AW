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
 * v1.0.23 (580) — ترحيل Room v3→v4 على قاعدة حقيقية
 * (CI-only — يحتاج Room حقيقياً + SQLite حقيقياً، فلا
 * يعمل في حارس kotlinc؛ يُترجَم فحصاً في scratch كما في
 * v1.0.19، والتنفيذ إثباته CI).
 *
 * لماذا ملف v3 يدوي لا MigrationTestHelper: لا اعتماد
 * `room-testing` في المشروع، وإضافته + تمرير مخططات JSON
 * كأصول اختبار لا يمكن التحقق منها على هذه الآلة (بلا
 * Gradle)؛ فالاختبار يبني ملف v3 بنفسه بـ SQL الخام من
 * `app/schemas/.../3.json` (جمل CREATE الأربع + جدول
 * `room_master_table` بهاش الهوية v3) — وهو بالضبط ما
 * يفعله MigrationTestHelper داخلياً — ثم يفتحه Room v4
 * مع `MIGRATION_1_2` + `MIGRATION_2_3` + `MIGRATION_3_4`
 * فيُنفَّذ الترحيل الحقيقي ويُتحقَّق مخططه (Room يتحقق من
 * TableInfo بعد الترحيل، فيفشل الفتح نفسه إن خالف ALTER
 * المخطط المتوقع).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LibraryMigrationV4RobolectricTest {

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

    /**
     * مساعد SQLite ينشئ ملف قاعدة v3 حرفياً: جمل CREATE
     * من `3.json` + هاش الهوية v3 في `room_master_table`.
     * `user_version` = 3 من معامل الباني — فيرى Room عند
     * الفتح قاعدة v3 ويشغّل `MIGRATION_3_4`.
     */
    private class V3OpenHelper(context: Context) :
        SQLiteOpenHelper(context, DB_NAME, null, 3) {

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `media_items` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `artistOrDesc` TEXT NOT NULL, `artist` TEXT NOT NULL DEFAULT '', `addedAtMs` INTEGER NOT NULL DEFAULT 0, `album` TEXT NOT NULL DEFAULT '', `trackNumber` INTEGER NOT NULL DEFAULT 0, `discNumber` INTEGER NOT NULL DEFAULT 0, `mediaUri` TEXT NOT NULL, `artworkUri` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, `mediaType` TEXT NOT NULL, `category` TEXT NOT NULL, `isFavorite` INTEGER NOT NULL, `isLocal` INTEGER NOT NULL, `subtitleUri` TEXT, `list` TEXT NOT NULL, PRIMARY KEY(`id`))")
            db.execSQL("CREATE TABLE IF NOT EXISTS `playlists` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL, `itemsJson` TEXT NOT NULL, `checkpointJson` TEXT, `sourceTreeUri` TEXT, PRIMARY KEY(`id`))")
            db.execSQL("CREATE TABLE IF NOT EXISTS `history` (`rowId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `itemJson` TEXT NOT NULL, `lastPositionMs` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, `playedAt` INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `download_tasks` (`id` TEXT NOT NULL, `url` TEXT NOT NULL, `fileName` TEXT NOT NULL, `progress` REAL NOT NULL, `bytesDownloaded` INTEGER NOT NULL, `totalBytes` INTEGER NOT NULL, `status` TEXT NOT NULL, `mediaType` TEXT NOT NULL, `savedUri` TEXT, `errorMessage` TEXT, `supportsResume` INTEGER NOT NULL, `timestamp` INTEGER NOT NULL, PRIMARY KEY(`id`))")
            db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            db.execSQL("INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, 'fd45257038be0f359b0b125ff42c566d')")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            // لا ترقية هنا قصداً — Room هو من يرحّل عند الفتح.
        }
    }

    @Test
    fun `v3 download rows survive migration with empty originUrl`() {
        val helper = V3OpenHelper(app)
        val wdb = helper.writableDatabase
        // صف وسائط v3 واحد — يثبت أن الترحيل لا يمسّ غير `download_tasks`.
        wdb.execSQL(
            "INSERT INTO media_items (id, title, artistOrDesc, artist, addedAtMs, album, trackNumber, discNumber, mediaUri, artworkUri, durationMs, mediaType, category, isFavorite, isLocal, subtitleUri, list) " +
                "VALUES ('a1', 'Song One', 'Artist — Album', 'Beatles', 777, 'Abbey Road', 3, 2, 'u-a1', '', 1000, 'AUDIO', 'General', 0, 1, NULL, 'audios')"
        )
        // صف تنزيل v3 — بلا عمود `originUrl` أصلاً: الرابط
        // الموقَّع وحده مخزَّن، كما قبل v1.0.23.
        wdb.execSQL(
            "INSERT INTO download_tasks (id, url, fileName, progress, bytesDownloaded, totalBytes, status, mediaType, savedUri, errorMessage, supportsResume, timestamp) " +
                "VALUES ('dl1', 'https://video-sea5-2.xx.fbcdn.net/o1/v/t2/f2/m367/AQOl82E5.mp4?_nc_cat=102&efg=abc', 'Video.mp4', 0.5, 1000, 4000, 'PAUSED', 'VIDEO', NULL, NULL, 1, 12345)"
        )
        wdb.close()
        helper.close()

        val db = Room.databaseBuilder(app, AWLibraryDatabase::class.java, DB_NAME)
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11)
            .build()
        val storage = LibraryPersistence(app, db)
        try {
            // صف التنزيل القديم يبقى كاملاً، وأصلُه "".
            val downloads = storage.loadDownloads()
            assertEquals(1, downloads.size)
            val old = downloads.first()
            assertEquals("dl1", old.id)
            assertEquals(
                "https://video-sea5-2.xx.fbcdn.net/o1/v/t2/f2/m367/AQOl82E5.mp4?_nc_cat=102&efg=abc",
                old.url
            )
            assertEquals("Video.mp4", old.fileName)
            assertEquals(0.5f, old.progress)
            assertEquals(1000L, old.bytesDownloaded)
            assertEquals(4000L, old.totalBytes)
            assertEquals(DownloadStatus.PAUSED, old.status)
            assertEquals(MediaType.VIDEO, old.mediaType)
            assertEquals("", old.originUrl)
            // v1.0.24 — عمودا v5 الجديدان بقيمهما الافتراضية
            // للصفوف القديمة (بلا صوت منفصل، بلا انتهاء معروف).
            assertEquals("", old.audioUrl)
            assertEquals(0L, old.expiresAtMs)
            // صف الوسائط v3 بقي كما هو.
            val audios = storage.loadAudios()
            assertEquals(listOf("Song One"), audios.map { it.title })
            assertEquals("Abbey Road", audios.first().album)
            assertEquals(3, audios.first().trackNumber)
            assertEquals(2, audios.first().discNumber)

            // وكتابة جديدة بالأصل تعود به (ذهاب وإياب).
            val stamped = old.copy(
                originUrl = "https://www.facebook.com/watch/?v=123",
                // v1.0.24 — وعمودا v5 الجديدان يعودان بهما أيضاً.
                audioUrl = "https://scontent.xx.fbcdn.net/a/audio.mp4",
                expiresAtMs = 1767510580000L
            )
            storage.saveDownloads(listOf(stamped))
            val reloaded = storage.loadDownloads().first()
            assertEquals("https://www.facebook.com/watch/?v=123", reloaded.originUrl)
            assertEquals("https://scontent.xx.fbcdn.net/a/audio.mp4", reloaded.audioUrl)
            assertEquals(1767510580000L, reloaded.expiresAtMs)
            assertEquals("dl1", reloaded.id)
            assertEquals(1000L, reloaded.bytesDownloaded)
        } finally {
            db.close()
        }
    }

    private companion object {
        const val DB_NAME = "migration-v4-test.db"
    }
}
