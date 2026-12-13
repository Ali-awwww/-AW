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
 * v1.0.20 (557) — ترحيل Room v2→v3 على قاعدة حقيقية
 * (CI-only — يحتاج Room حقيقياً + SQLite حقيقياً، فلا
 * يعمل في حارس kotlinc؛ يُترجَم فحصاً في scratch كاختبار
 * V2 في v1.0.19، والتنفيذ إثباته CI).
 *
 * لماذا ملف v2 يدوي لا MigrationTestHelper: لا اعتماد
 * `room-testing` في المشروع، وإضافته + تمرير مخططات JSON
 * كأصول اختبار لا يمكن التحقق منها على هذه الآلة (بلا
 * Gradle)؛ فالاختبار يبني ملف v2 بنفسه بـ SQL الخام من
 * `app/schemas/.../2.json` (جمل CREATE الأربع + جدول
 * `room_master_table` بهاش الهوية v2) — وهو بالضبط ما
 * يفعله MigrationTestHelper داخلياً — ثم يفتحه Room v4
 * مع `MIGRATION_1_2` + `MIGRATION_2_3` + `MIGRATION_3_4`
 * فيُنفَّذ الترحيل الحقيقي مسلسلاً 2→3→4 ويُتحقَّق مخططه
 * (Room يتحقق من TableInfo بعد الترحيل، فيفشل الفتح نفسه
 * إن خالف ALTER المخطط المتوقع).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LibraryMigrationV3RobolectricTest {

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

    // JSON عصر v2: فيه artist + addedAtMs، وبلا album /
    // trackNumber / discNumber.
    private fun mediaItemJson(id: String, title: String, mediaType: String = "AUDIO"): String =
        """{"id":"$id","title":"$title","artistOrDesc":"A","mediaUri":"u-$id","artworkUri":"","durationMs":1000,"mediaType":"$mediaType","category":"General","isFavorite":false,"isLocal":true,"subtitleUri":"","artist":"Beatles","addedAtMs":777}"""

    /**
     * مساعد SQLite ينشئ ملف قاعدة v2 حرفياً: جمل CREATE
     * من `2.json` + هاش الهوية v2 في `room_master_table`.
     * `user_version` = 2 من معامل الباني — فيرى Room عند
     * الفتح قاعدة v2 ويشغّل `MIGRATION_2_3` ثم
     * `MIGRATION_3_4` مسلسلين (2→3→4).
     */
    private class V2OpenHelper(context: Context) :
        SQLiteOpenHelper(context, DB_NAME, null, 2) {

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `media_items` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `artistOrDesc` TEXT NOT NULL, `artist` TEXT NOT NULL DEFAULT '', `addedAtMs` INTEGER NOT NULL DEFAULT 0, `mediaUri` TEXT NOT NULL, `artworkUri` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, `mediaType` TEXT NOT NULL, `category` TEXT NOT NULL, `isFavorite` INTEGER NOT NULL, `isLocal` INTEGER NOT NULL, `subtitleUri` TEXT, `list` TEXT NOT NULL, PRIMARY KEY(`id`))")
            db.execSQL("CREATE TABLE IF NOT EXISTS `playlists` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL, `itemsJson` TEXT NOT NULL, `checkpointJson` TEXT, `sourceTreeUri` TEXT, PRIMARY KEY(`id`))")
            db.execSQL("CREATE TABLE IF NOT EXISTS `history` (`rowId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `itemJson` TEXT NOT NULL, `lastPositionMs` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, `playedAt` INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `download_tasks` (`id` TEXT NOT NULL, `url` TEXT NOT NULL, `fileName` TEXT NOT NULL, `progress` REAL NOT NULL, `bytesDownloaded` INTEGER NOT NULL, `totalBytes` INTEGER NOT NULL, `status` TEXT NOT NULL, `mediaType` TEXT NOT NULL, `savedUri` TEXT, `errorMessage` TEXT, `supportsResume` INTEGER NOT NULL, `timestamp` INTEGER NOT NULL, PRIMARY KEY(`id`))")
            db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            db.execSQL("INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, 'b9209f46753510ecf42cf9488ce48ad9')")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            // لا ترقية هنا قصداً — Room هو من يرحّل عند الفتح.
        }
    }

    @Test
    fun `v2 rows survive migration with default album track and disc`() {
        val helper = V2OpenHelper(app)
        val wdb = helper.writableDatabase
        wdb.execSQL(
            "INSERT INTO media_items (id, title, artistOrDesc, artist, addedAtMs, mediaUri, artworkUri, durationMs, mediaType, category, isFavorite, isLocal, subtitleUri, list) " +
                "VALUES ('a1', 'Song One', 'Artist — Album', 'Beatles', 777, 'u-a1', '', 1000, 'AUDIO', 'General', 0, 1, NULL, 'audios')"
        )
        wdb.execSQL(
            "INSERT INTO media_items (id, title, artistOrDesc, artist, addedAtMs, mediaUri, artworkUri, durationMs, mediaType, category, isFavorite, isLocal, subtitleUri, list) " +
                "VALUES ('v1', 'Clip One', 'فيديو من الجهاز', '', 0, 'u-v1', '', 2000, 'VIDEO', 'General', 0, 1, NULL, 'videos')"
        )
        val playlistJson = "[${mediaItemJson("a1", "Song One")}]"
        wdb.execSQL(
            "INSERT INTO playlists (id, name, description, itemsJson, checkpointJson, sourceTreeUri) " +
                "VALUES ('p1', 'My list', '', '" + playlistJson.replace("'", "''") + "', NULL, NULL)"
        )
        // صف `history` في Room يخزّن العنصر عارياً في `itemJson`
        // (`PlaybackHistoryEntry.toEntity()` يكتب `item.toJsonObject()`
        // منذ v1.0.7) — لا غلاف `{"item":...}`؛ ذلك الغلاف صيغة
        // `playback_history_json` في SharedPreferences وحدها،
        // ويفكّها `parseHistoryJsonArray`. إدخال الغلاف هنا كان
        // يجعل `toEntry()` يقرأ عنواناً فارغاً (بلا استثناء،
        // فلا يعمل بديل العنصر الفارغ) — فشل CI #305 سطر 124.
        val historyJson = mediaItemJson("a1", "Song One")
        wdb.execSQL(
            "INSERT INTO history (itemJson, lastPositionMs, durationMs, playedAt) " +
                "VALUES ('" + historyJson.replace("'", "''") + "', 5000, 60000, 123)"
        )
        wdb.close()
        helper.close()

        // القاعدة الآن v4، وقاعدة v2 تحتاج المسلسل كاملاً 2→3→4:
        // تسجيل `MIGRATION_1_2` + `MIGRATION_2_3` وحدهما يجعل
        // Room لا يجد مساراً 3→4 فيفشل الفتح بـ
        // `IllegalStateException: A migration from 3 to 4 was
        // required but not found` — فشل CI #336 (بلا تفصيل
        // تأكيد في السجل، لأن الفشل استثناء عند الفتح لا
        // `ComparisonFailure`). كالباني الإنتاجي
        // (`LibraryPersistence.kt:234`) واختبار v2.
        val db = Room.databaseBuilder(app, AWLibraryDatabase::class.java, DB_NAME)
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11)
            .build()
        val storage = LibraryPersistence(app, db)
        try {
            val audios = storage.loadAudios()
            assertEquals(listOf("Song One"), audios.map { it.title })
            // قيم v2 محفوظة، والجديدة افتراضية.
            assertEquals("Beatles", audios.first().artist)
            assertEquals(777L, audios.first().addedAtMs)
            assertEquals("", audios.first().album)
            assertEquals(0, audios.first().trackNumber)
            assertEquals(0, audios.first().discNumber)
            val videos = storage.loadVideos()
            assertEquals(listOf("Clip One"), videos.map { it.title })
            assertEquals("", videos.first().album)
            assertEquals(0, videos.first().trackNumber)
            assertEquals(0, videos.first().discNumber)
            // JSON القديم (بلا الحقول الجديدة) في قوائم
            // التشغيل والسجل ما زال يُقرأ — الحقول
            // افتراضية في المحلل، وقيم v2 فيه محفوظة.
            assertEquals(1, storage.loadPlaylists().size)
            val playlistItem = storage.loadPlaylists().first().items.first()
            assertEquals("Song One", playlistItem.title)
            assertEquals("Beatles", playlistItem.artist)
            assertEquals(777L, playlistItem.addedAtMs)
            assertEquals("", playlistItem.album)
            assertEquals(0, playlistItem.trackNumber)
            assertEquals(0, playlistItem.discNumber)
            assertEquals(1, storage.loadHistory().size)
            val history = storage.loadHistory().first()
            assertEquals("Song One", history.item.title)
            assertEquals("", history.item.album)
            assertEquals(5000L, history.lastPositionMs)
            assertEquals(60000L, history.durationMs)
            assertEquals(123L, history.playedAt)

            // وكتابة جديدة بالحقول تعود بها (ذهاب وإياب).
            val stamped = audios.first().copy(
                album = "Abbey Road", trackNumber = 3, discNumber = 2
            )
            storage.saveAudios(listOf(stamped))
            val reloaded = storage.loadAudios().first()
            assertEquals("Abbey Road", reloaded.album)
            assertEquals(3, reloaded.trackNumber)
            assertEquals(2, reloaded.discNumber)
        } finally {
            db.close()
        }
    }

    private companion object {
        const val DB_NAME = "migration-v3-test.db"
    }
}
