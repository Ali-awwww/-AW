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
 * v1.0.19 (528) — ترحيل Room v1→v2 على قاعدة حقيقية
 * (CI-only — يحتاج Room حقيقياً + SQLite حقيقياً، فلا
 * يعمل في حارس kotlinc؛ يُترجَم فحصاً في scratch كاختبار
 * A2 في v1.0.18، والتنفيذ إثباته CI).
 *
 * لماذا ملف v1 يدوي لا MigrationTestHelper: لا اعتماد
 * `room-testing` في المشروع، وإضافته + تمرير مخططات JSON
 * كأصول اختبار لا يمكن التحقق منها على هذه الآلة (بلا
 * Gradle)؛ فالاختبار يبني ملف v1 بنفسه بـ SQL الخام من
 * `app/schemas/.../1.json` (جمل CREATE الأربع + جدول
 * `room_master_table` بهاش الهوية v1) — وهو بالضبط ما
 * يفعله MigrationTestHelper داخلياً — ثم يفتحه Room v4
 * مع `MIGRATION_1_2` + `MIGRATION_2_3` + `MIGRATION_3_4`
 * فيُنفَّذ الترحيل الحقيقي مسلسلاً 1→2→3→4 ويُتحقَّق مخططه
 * (Room يتحقق من TableInfo بعد الترحيل، فيفشل الفتح نفسه
 * إن خالف ALTER المخطط المتوقع).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LibraryMigrationV2RobolectricTest {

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

    private fun mediaItemJson(id: String, title: String, mediaType: String = "AUDIO"): String =
        """{"id":"$id","title":"$title","artistOrDesc":"A","mediaUri":"u-$id","artworkUri":"","durationMs":1000,"mediaType":"$mediaType","category":"General","isFavorite":false,"isLocal":true,"subtitleUri":""}"""

    /**
     * مساعد SQLite ينشئ ملف قاعدة v1 حرفياً: جمل CREATE
     * من `1.json` + هاش الهوية v1 في `room_master_table`.
     * `user_version` = 1 من معامل الباني — فيرى Room عند
     * الفتح قاعدة v1 ويشغّل `MIGRATION_1_2` ثم
     * `MIGRATION_2_3` ثم `MIGRATION_3_4` مسلسلين (1→2→3→4).
     */
    private class V1OpenHelper(context: Context) :
        SQLiteOpenHelper(context, DB_NAME, null, 1) {

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `media_items` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `artistOrDesc` TEXT NOT NULL, `mediaUri` TEXT NOT NULL, `artworkUri` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, `mediaType` TEXT NOT NULL, `category` TEXT NOT NULL, `isFavorite` INTEGER NOT NULL, `isLocal` INTEGER NOT NULL, `subtitleUri` TEXT, `list` TEXT NOT NULL, PRIMARY KEY(`id`))")
            db.execSQL("CREATE TABLE IF NOT EXISTS `playlists` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL, `itemsJson` TEXT NOT NULL, `checkpointJson` TEXT, `sourceTreeUri` TEXT, PRIMARY KEY(`id`))")
            db.execSQL("CREATE TABLE IF NOT EXISTS `history` (`rowId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `itemJson` TEXT NOT NULL, `lastPositionMs` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, `playedAt` INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `download_tasks` (`id` TEXT NOT NULL, `url` TEXT NOT NULL, `fileName` TEXT NOT NULL, `progress` REAL NOT NULL, `bytesDownloaded` INTEGER NOT NULL, `totalBytes` INTEGER NOT NULL, `status` TEXT NOT NULL, `mediaType` TEXT NOT NULL, `savedUri` TEXT, `errorMessage` TEXT, `supportsResume` INTEGER NOT NULL, `timestamp` INTEGER NOT NULL, PRIMARY KEY(`id`))")
            db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            db.execSQL("INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '17886b3e6854bb9c235301995c5931a8')")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            // لا ترقية هنا قصداً — Room هو من يرحّل عند الفتح.
        }
    }

    @Test
    fun `v1 rows survive migration with default artist and addedAtMs`() {
        val helper = V1OpenHelper(app)
        val wdb = helper.writableDatabase
        wdb.execSQL(
            "INSERT INTO media_items (id, title, artistOrDesc, mediaUri, artworkUri, durationMs, mediaType, category, isFavorite, isLocal, subtitleUri, list) " +
                "VALUES ('a1', 'Song One', 'Artist — Album', 'u-a1', '', 1000, 'AUDIO', 'General', 0, 1, NULL, 'audios')"
        )
        wdb.execSQL(
            "INSERT INTO media_items (id, title, artistOrDesc, mediaUri, artworkUri, durationMs, mediaType, category, isFavorite, isLocal, subtitleUri, list) " +
                "VALUES ('v1', 'Clip One', 'فيديو من الجهاز', 'u-v1', '', 2000, 'VIDEO', 'General', 0, 1, NULL, 'videos')"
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

        // القاعدة الآن v4 (`LibraryDatabase.kt:301`)، وقاعدة v1
        // تحتاج المسلسل كاملاً 1→2→3→4: تسجيل `MIGRATION_1_2`
        // وحده يجعل Room لا يجد مساراً 1→3 فيفشل الفتح بـ
        // `IllegalStateException: A migration from 1 to 3 was
        // required but not found` — فشل CI #314 (بلا تفصيل
        // تأكيد في السجل، لأن الفشل استثناء عند الفتح لا
        // `ComparisonFailure`). وتسجيل `MIGRATION_1_2` +
        // `MIGRATION_2_3` وحدهما يجعل Room لا يجد مساراً 3→4
        // فيفشل الفتح بـ `IllegalStateException: A migration
        // from 3 to 4 was required but not found` — فشل CI #336.
        // كالباني الإنتاجي (`LibraryPersistence.kt:234`) واختبار v3.
        val db = Room.databaseBuilder(app, AWLibraryDatabase::class.java, DB_NAME)
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11)
            .build()
        val storage = LibraryPersistence(app, db)
        try {
            val audios = storage.loadAudios()
            assertEquals(listOf("Song One"), audios.map { it.title })
            assertEquals("", audios.first().artist)
            assertEquals(0L, audios.first().addedAtMs)
            // حقول v3 الجديدة افتراضية بعد الترحيل 1→2→3→4
            // (أعمدة `ALTER ... DEFAULT` في `MIGRATION_2_3`).
            assertEquals("", audios.first().album)
            assertEquals(0, audios.first().trackNumber)
            assertEquals(0, audios.first().discNumber)
            val videos = storage.loadVideos()
            assertEquals(listOf("Clip One"), videos.map { it.title })
            assertEquals("", videos.first().artist)
            assertEquals(0L, videos.first().addedAtMs)
            assertEquals("", videos.first().album)
            assertEquals(0, videos.first().trackNumber)
            assertEquals(0, videos.first().discNumber)
            // JSON القديم (بلا الحقلين الجديدين) في قوائم
            // التشغيل والسجل ما زال يُقرأ — الحقلان
            // افتراضيان في المحلل.
            assertEquals(1, storage.loadPlaylists().size)
            val playlistItem = storage.loadPlaylists().first().items.first()
            assertEquals("Song One", playlistItem.title)
            assertEquals("", playlistItem.album)
            assertEquals(0, playlistItem.trackNumber)
            assertEquals(0, playlistItem.discNumber)
            assertEquals(1, storage.loadHistory().size)
            val history = storage.loadHistory().first()
            assertEquals("Song One", history.item.title)
            assertEquals("", history.item.album)
            assertEquals(0, history.item.trackNumber)
            assertEquals(0, history.item.discNumber)
            assertEquals(5000L, history.lastPositionMs)
            assertEquals(60000L, history.durationMs)
            assertEquals(123L, history.playedAt)

            // وكتابة جديدة بالحقلين تعود بهما (ذهاب وإياب).
            val stamped = audios.first().copy(artist = "فنّان", addedAtMs = 777L)
            storage.saveAudios(listOf(stamped))
            val reloaded = storage.loadAudios().first()
            assertEquals("فنّان", reloaded.artist)
            assertEquals(777L, reloaded.addedAtMs)
        } finally {
            db.close()
        }
    }

    private companion object {
        const val DB_NAME = "migration-v2-test.db"
    }
}
