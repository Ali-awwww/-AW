package com.example.media

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.MediaStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver

/**
 * اختبارات Robolectric لـ v1.0.7 — تحتاج Android حقيقياً (أو ظله):
 * ترحيل Room من JSON، واحتياط المستخرج، والحدّ لكل نوع، وعدّادات
 * المسح الخام مقابل المفلترة. كلها `@Config(sdk = [35])` — SDK 36
 * مكسور على CI هذا المستودع (تثبيت إصلاح v1.0.5).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LibraryMigrationAndScanRobolectricTest {

    private lateinit var app: Application

    @Before
    fun setup() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences("media_player_storage", Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    private fun prefs() =
        app.getSharedPreferences("media_player_storage", Context.MODE_PRIVATE)

    private fun mediaItemJson(
        id: String,
        title: String,
        mediaType: String = "AUDIO"
    ): String = """{"id":"$id","title":"$title","artistOrDesc":"A","mediaUri":"u-$id","artworkUri":"","durationMs":1000,"mediaType":"$mediaType","category":"General","isFavorite":false,"isLocal":true,"subtitleUri":""}"""

    private fun inMemoryPersistence(): LibraryPersistence {
        val db = Room.inMemoryDatabaseBuilder(app, AWLibraryDatabase::class.java).build()
        return LibraryPersistence(app, db)
    }

    // --- البند 84: الترحيل من JSON إلى Room ---

    @Test
    fun `migration moves all six collections into room`() {
        prefs().edit()
            .putString(
                "library_audios_json",
                "[${mediaItemJson("a1", "Song One")},${mediaItemJson("a2", "Song Two")}]"
            )
            .putString(
                "library_videos_json",
                "[${mediaItemJson("v1", "Clip One", "VIDEO")}]"
            )
            .putString("downloaded_media_json", "[${mediaItemJson("d1", "DL One")}]")
            .putString(
                "playback_history_json",
                """[{"item":${mediaItemJson("h1", "Heard")},"lastPositionMs":5000,"durationMs":60000,"playedAt":123}]"""
            )
            .putString(
                "playlists_json",
                """[{"id":"p1","name":"My list","description":"","items":[${mediaItemJson("a1", "Song One")}],"checkpoint":{"playlistId":"p1","trackId":"a1","trackTitle":"Song One","positionMs":12000,"durationMs":60000,"updatedAt":9},"sourceTreeUri":""}]"""
            )
            .putString(
                "download_tasks_json",
                """[{"id":"dl1","url":"https://x/v.mp4","fileName":"v.mp4","progress":0.5,"bytesDownloaded":5,"totalBytes":10,"status":"DOWNLOADING","mediaType":"VIDEO","savedUri":"","errorMessage":"","supportsResume":true,"timestamp":1}]"""
            )
            .commit()

        val storage = inMemoryPersistence()
        assertEquals(listOf("Song One", "Song Two"), storage.loadAudios().map { it.title })
        assertEquals(listOf("Clip One"), storage.loadVideos().map { it.title })
        assertEquals(listOf("DL One"), storage.loadDownloadedMedia().map { it.title })
        assertEquals(1, storage.loadHistory().size)
        assertEquals("Heard", storage.loadHistory().first().item.title)
        val playlists = storage.loadPlaylists()
        assertEquals(1, playlists.size)
        assertEquals("My list", playlists.first().name)
        assertEquals(1, playlists.first().items.size)
        assertEquals(12000L, playlists.first().checkpoint?.positionMs)
        val downloads = storage.loadDownloads()
        assertEquals(1, downloads.size)
        // الجولة 12 حزمة B: DOWNLOADING تبقى عند القراءة
        // لإعادة ربط العامل الجاري بعد موت العملية.
        assertEquals(DownloadStatus.DOWNLOADING, downloads.first().status)

        // الجولة 17 (بند 54): العلم مرفوع، وبعد تأكيد
        // الترحيل بقراءة راجعة حُذف JSON القديم ونسخه
        // `.bak_v1` — البيانات في Room أعلاه كاملة.
        assertTrue(prefs().getBoolean("room_migrated_v1", false))
        for (key in listOf(
            "library_audios_json", "library_videos_json", "downloaded_media_json",
            "playback_history_json", "playlists_json", "download_tasks_json"
        )) {
            assertNull(prefs().getString("$key.bak_v1", null))
            assertNull(prefs().getString(key, null))
        }
    }

    @Test
    fun `migration rerun adds no duplicates`() {
        prefs().edit()
            .putString("library_audios_json", "[${mediaItemJson("a1", "Song One")}]")
            .commit()
        val storage = inMemoryPersistence()
        assertEquals(1, storage.loadAudios().size)
        storage.migrateFromJsonIfNeeded()
        assertEquals(1, storage.loadAudios().size)
        storage.migrateFromJsonIfNeeded()
        assertEquals(1, storage.loadAudios().size)
    }

    @Test
    fun `corrupt item migrates without it and flag is still set`() {
        prefs().edit()
            .putString(
                "library_audios_json",
                "[${mediaItemJson("a1", "Good One")},\"junk\",${mediaItemJson("a2", "Good Two")}]"
            )
            .commit()
        val storage = inMemoryPersistence()
        val audios = storage.loadAudios()
        assertEquals(listOf("Good One", "Good Two"), audios.map { it.title })
        assertTrue(prefs().getBoolean("room_migrated_v1", false))
        // الجولة 17 (بند 54) حذفت القديم ونسخته هنا؛
        // الجولة 32 (حزمة D): التالف تُخطّي وحده
        // والسليم في Room والعلم مرفوع، لكن الخام
        // ونسخته يبقيان — هما النسخة الوحيدة من
        // العنصر الساقط، وحذفهما فقدان صامت.
        assertNotNull(prefs().getString("library_audios_json", null))
        assertNotNull(prefs().getString("library_audios_json.bak_v1", null))
    }

    @Test
    fun `already migrated install cleans legacy json and bak`() {
        // تثبيت رحّل في نسخة سابقة (العلم مرفوع) وبقي
        // JSON القديم و`.bak_v1` على القرص: أول وصول
        // إلى Room مقروء يحذفهما ولا يمسّ بيانات Room.
        prefs().edit()
            .putBoolean("room_migrated_v1", true)
            .putString(
                "library_audios_json",
                "[${mediaItemJson("old1", "Stale Copy")}]"
            )
            .putString(
                "library_audios_json.bak_v1",
                "[${mediaItemJson("old1", "Stale Copy")}]"
            )
            .commit()
        val db = Room.inMemoryDatabaseBuilder(
            app, AWLibraryDatabase::class.java
        ).build()
        val storage = LibraryPersistence(app, db)
        storage.saveAudios(
            listOf(
                MediaItemData(
                    id = "a1", title = "Current", artistOrDesc = "A",
                    mediaUri = "u-a1", artworkUri = ""
                )
            )
        )
        // أول عملية: Room كان فارغاً لحظة التنظيف
        // فأبقى الحارس البقايا؛ العملية التالية
        // (مثيل جديد على القاعدة نفسها) ترى بيانات
        // Room فتنظّف، وبيانات Room كما هي.
        val nextProcess = LibraryPersistence(app, db)
        assertEquals(
            listOf("Current"),
            nextProcess.loadAudios().map { it.title }
        )
        assertNull(prefs().getString("library_audios_json", null))
        assertNull(
            prefs().getString("library_audios_json.bak_v1", null)
        )
        assertTrue(prefs().getBoolean("room_migrated_v1", false))
    }

    @Test
    fun `bak only copy still migrates instead of being deleted`() {
        // الخام غائب و`.bak_v1` وحده يحمل البيانات:
        // يُرحَّل منه لا يُحذف صامتاً.
        prefs().edit()
            .putString(
                "library_audios_json.bak_v1",
                "[${mediaItemJson("a1", "From Backup")}]"
            )
            .commit()
        val storage = inMemoryPersistence()
        assertEquals(
            listOf("From Backup"),
            storage.loadAudios().map { it.title }
        )
        assertTrue(prefs().getBoolean("room_migrated_v1", false))
        assertNull(
            prefs().getString("library_audios_json.bak_v1", null)
        )
    }

    @Test
    fun `empty room with legacy entries keeps the only copy`() {
        // علم مرفوع لكن Room فارغ تماماً والبقايا تحمل
        // عناصر (ملف قاعدة حُذف؟) — لا حذف.
        prefs().edit()
            .putBoolean("room_migrated_v1", true)
            .putString(
                "library_audios_json.bak_v1",
                "[${mediaItemJson("a1", "Only Copy")}]"
            )
            .commit()
        val storage = inMemoryPersistence()
        assertTrue(storage.loadAudios().isEmpty())
        // النسخة الوحيدة تبقى — لا حذف وRoom فارغ.
        assertNotNull(
            prefs().getString("library_audios_json.bak_v1", null)
        )
    }

    @Test
    fun `corrupt top level json keeps its backup`() {
        // خام غير فارغ لا يُحلَّل أصلاً ولا نسخة صالحة:
        // الترحيل يرفع العلم (Room المرجع) والخام يبقى،
        // ولا تُكتب نسخة احتياط من مصدر تالف (الجولة 31)
        // حتى لا تدهس نسخة صالحة لو وُجدت.
        prefs().edit()
            .putString("library_audios_json", "not json at all")
            .commit()
        val storage = inMemoryPersistence()
        assertTrue(storage.loadAudios().isEmpty())
        assertTrue(prefs().getBoolean("room_migrated_v1", false))
        assertNotNull(prefs().getString("library_audios_json", null))
        assertNull(
            prefs().getString("library_audios_json.bak_v1", null)
        )
    }

    @Test
    fun `empty library migrates to nothing and sets the flag`() {
        val storage = inMemoryPersistence()
        assertTrue(storage.loadAudios().isEmpty())
        assertTrue(prefs().getBoolean("room_migrated_v1", false))
    }

    @Test
    fun `room round trip preserves a playlist with subtitle uri`() {
        val storage = inMemoryPersistence()
        val track = MediaItemData(
            id = "t1", title = "Track", artistOrDesc = "A",
            mediaUri = "u1", artworkUri = "", durationMs = 1000L,
            mediaType = MediaType.AUDIO, subtitleUri = "content://subs/t.srt"
        )
        storage.savePlaylists(listOf(Playlist(id = "p1", name = "P", items = listOf(track))))
        val restored = storage.loadPlaylists().first()
        assertEquals("content://subs/t.srt", restored.items.first().subtitleUri)
        storage.saveAudios(listOf(track))
        assertEquals("content://subs/t.srt", storage.loadAudios().first().subtitleUri)
    }

    // --- البند 83: احتياط المستخرج ---

    @Test
    fun `extractor returns null for an invalid uri`() {
        assertNull(extractImportMetadata(app, Uri.parse("content://invalid.example/nope.mp3")))
        assertNull(extractImportMetadata(app, Uri.parse("file:///definitely/not/a/real/file.mp3")))
    }

    // --- البند 8: الحدّ 10,000 لكل نوع + البند 7ب: العدّاد الخام ---

    // كيف تُزرَع صفوف MediaStore هنا (إصلاح hotfix3، CI run #78):
    // `shadowOf(resolver).setCursor(uri, RoboCursor)` لا يصل إلى
    // الاستعلام إطلاقاً في Robolectric 4.16: مزوّد FakeMediaProvider
    // المدمج يجيب عن مرجع «media» فيعترض query() قبل أن يُنظَر في
    // مؤشر الظل، فيعيد مؤشر SQLite فارغاً (0 صفوف) — وبهذا فشلت
    // اختبارات المسح الثلاثة كلها بـ 0 بدل القيم المتوقعة، رغم أن
    // RoboCursor نفسه وتوقيع setCursor سليمان. وFakeMediaProvider
    // نفسه لا يصلح بديلاً: جدول `files` واحد بلا تمييز بين الصوت
    // والفيديو (استعلام الفيديو يعيد صفوف الصوت أيضاً)، وinsert()
    // يرفض أي قيمة _data ويملأ العنوان الفارغ باسم الملف.
    // فالزرع هنا عبر مزوّد اختبار مسجَّل على مرجع «media» نفسه
    // (ShadowContentResolver.registerProviderInternal) يخدم كل نوع
    // صفوفه من MatrixCursor، بلا تطبيق selection: الـ selection
    // (is_music = 1) شغل المزوّد الحقيقي على الجهاز، أما هنا فموضوع
    // الاختبار هو منطق التطبيق نفسه بعد وصول الصفوف — شبكة أمان
    // filterMusicRows والحدّ لكل نوع والعدّادان — فيُختبَر كما صُمم.
    // (Robolectric يصفّر خريطة المزوّدين بين الاختبارات، فيسجَّل
    // المزوّد من جديد في كل اختبار عبر seedMediaStore.)
    private class FixedMediaStoreProvider(
        private val audioRows: List<Array<Any?>>,
        private val videoRows: List<Array<Any?>>,
        private val audioColumns: List<String>,
        private val videoColumns: List<String>
    ) : ContentProvider() {
        override fun onCreate(): Boolean = true
        override fun query(
            uri: Uri,
            projection: Array<String>?,
            selection: String?,
            selectionArgs: Array<String>?,
            sortOrder: String?
        ): Cursor? {
            val isAudio = uri == MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            // الأعمدة من قوائم الاختبار نفسها لا من projection: الصفوف
            // مبنية بترتيب قوائم الاختبار (DISPLAY_NAME ثانياً)، بينما
            // يطلب الماسح الـ projection بترتيب آخر (DISPLAY_NAME
            // أخيراً) — وبناء المؤشر على الـ projection كان يزيح كل
            // عمود عن قيمته (duration تقرأ "Album" فيرمي
            // NumberFormatException فيبتلعه catch في queryOne فتصير
            // صفوف الصوت []). queryOne يقرأ بالاسم عبر
            // getColumnIndex فالترتيب نفسه لا يهم، والمجموعة نفسها
            // في الطرفين؛ المهم تطابق الأعمدة مع الصفوف.
            val columns = (if (isAudio) audioColumns else videoColumns).toTypedArray()
            val cursor = MatrixCursor(columns)
            val rows = if (isAudio) audioRows else videoRows
            rows.forEach { cursor.addRow(it) }
            return cursor
        }

        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = 0
        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            selectionArgs: Array<String>?
        ): Int = 0
    }

    private fun seedMediaStore(audioRows: List<Array<Any?>>, videoRows: List<Array<Any?>>) {
        ShadowContentResolver.registerProviderInternal(
            "media",
            FixedMediaStoreProvider(audioRows, videoRows, audioColumnNames(), videoColumnNames())
        )
    }

    // أسماء الأعمدة من MediaStore.MediaColumns نفسها — مصدر واحد
    // للحقيقة مع MediaStoreScanner.kt: مؤشرات الاختبار تطابق المزوّد
    // الحقيقي حرفاً بحرف، فلا يمرّ اسم عمود خاطئ من الاختبار.
    // (إصلاح جولة المراجعة: النسخة الأولى كتبت "display_name" /
    // "size" حرفياً هنا وفي الماسح — والصحيح "_display_name" /
    // "_size" — فمرّر الاختبار بينما كان المسح الحقيقي يفشل.)
    private fun audioColumnNames() = listOf(
        MediaStore.MediaColumns._ID,
        MediaStore.MediaColumns.DISPLAY_NAME,
        MediaStore.MediaColumns.TITLE,
        MediaStore.MediaColumns.ARTIST,
        MediaStore.MediaColumns.ALBUM,
        MediaStore.MediaColumns.DURATION,
        MediaStore.MediaColumns.SIZE,
        MediaStore.MediaColumns.DATE_ADDED,
        MediaStore.MediaColumns.DATA,
        MediaStore.MediaColumns.MIME_TYPE,
        MediaStore.Audio.Media.IS_MUSIC
    )

    private fun videoColumnNames() = listOf(
        MediaStore.MediaColumns._ID,
        MediaStore.MediaColumns.DISPLAY_NAME,
        MediaStore.MediaColumns.TITLE,
        MediaStore.MediaColumns.ARTIST,
        MediaStore.MediaColumns.ALBUM,
        MediaStore.MediaColumns.DURATION,
        MediaStore.MediaColumns.SIZE,
        MediaStore.MediaColumns.DATE_ADDED,
        MediaStore.MediaColumns.DATA,
        MediaStore.MediaColumns.MIME_TYPE
    )

    private fun audioRows(rowCount: Int, isMusic: Int = 1, dataPath: String? = null): List<Array<Any?>> {
        return Array(rowCount) { i ->
            arrayOf<Any?>(
                i.toLong(), "song$i.mp3", "Song $i", "Artist", "Album",
                180_000L, 4_000_000L, 1_700_000_000L, dataPath, "audio/mpeg", isMusic
            )
        }.toList()
    }

    private fun videoRows(rowCount: Int, dataPath: String? = null): List<Array<Any?>> {
        return Array(rowCount) { i ->
            arrayOf<Any?>(
                i.toLong(), "clip$i.mp4", "Clip $i", null, null,
                60_000L, 20_000_000L, 1_700_000_000L, dataPath, "video/mp4"
            )
        }.toList()
    }

    @Test
    fun `per-kind cap ten thousand audio while video still collects its own`() {
        seedMediaStore(audioRows(10_005), videoRows(3))
        val outcome = scanMediaStore(app)
        // 10,000 صوت (الحدّ لكل نوع) + 3 فيديو؛ والخام 10,005 + 3.
        assertEquals(10_003, outcome.items.size)
        assertEquals(10_000, outcome.items.count { it.mediaType == MediaType.AUDIO })
        assertEquals(3, outcome.items.count { it.mediaType == MediaType.VIDEO })
        assertEquals(10_003, outcome.scannedTotal)
        assertEquals(10_008, outcome.rawScannedTotal)
    }

    @Test
    fun `raw total counts filtered and stale rows while scanned total excludes them`() {
        val dir = java.nio.file.Files.createTempDirectory("aw-scan-raw").toFile()
        try {
            val present1 = java.io.File(dir, "keep1.mp3").apply { writeText("x") }
            val present2 = java.io.File(dir, "keep2.mp3").apply { writeText("x") }
            val missing = java.io.File(dir, "gone.mp3") // غير موجود، والأب قابل للسرد → يُسقَط
            val audio = listOf(
                arrayOf<Any?>(1L, "keep1.mp3", "Keep 1", "A", "Al", 1000L, 1L, 1L, present1.absolutePath, "audio/mpeg", 1),
                arrayOf<Any?>(2L, "keep2.mp3", "Keep 2", "A", "Al", 1000L, 1L, 1L, present2.absolutePath, "audio/mpeg", 1),
                arrayOf<Any?>(3L, "gone.mp3", "Gone", "A", "Al", 1000L, 1L, 1L, missing.absolutePath, "audio/mpeg", 1),
                arrayOf<Any?>(4L, "ring.mp3", "Ring", "A", "Al", 1000L, 1L, 1L, null, "audio/mpeg", 0)
            )
            seedMediaStore(audio, videoRows(1))
            val outcome = scanMediaStore(app)
            assertEquals(5, outcome.rawScannedTotal)
            assertEquals(3, outcome.scannedTotal)
            assertEquals(3, outcome.items.size)
            assertEquals(listOf("Keep 1", "Keep 2", "Clip 0"), outcome.items.map { it.title })
        } finally {
            dir.deleteRecursively()
        }
    }

    // --- البند 7ج (إصلاح جولة المراجعة): اختبار انحدار لأسماء الأعمدة ---
    // صف بلا عنوان (title = null) وله اسم ملف: العنوان الممسوح يجب
    // أن يكون اسم الملف نفسه. مع الاسم الحرفي الخاطئ "display_name"
    // كان getColumnIndex يعيد -1 فيُقرأ "" فيصير العنوان "ملف وسائط"
    // فيفشل هذا الاختبار — ومع الثابت الصحيح "_display_name" ينجح.
    // (الحجم sizeBytes يُقرأ في queryOne لكن MediaItemData لا يحمل
    // حقل حجم، فلا يُؤكَّد عبر العنصر؛ قيمة "_size" نفسها مثبّتة
    // بالاختبار المنفَّذ في MediaStoreScannerTest.)

    @Test
    fun `title null row falls back to display name read through real column names`() {
        val audio = listOf(
            arrayOf<Any?>(
                1L, "mystery-song.mp3", null, "Artist", "Album",
                123_456L, 7_890_123L, 1_700_000_000L, null, "audio/mpeg", 1
            )
        )
        seedMediaStore(audio, videoRows(0))
        val outcome = scanMediaStore(app)
        assertEquals(1, outcome.items.size)
        val item = outcome.items.first()
        assertEquals("mystery-song.mp3", item.title)
        assertEquals(123_456L, item.durationMs)
        assertEquals(1, outcome.rawScannedTotal)
    }
}
