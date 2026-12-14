package com.example.media

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * الجولة 32 (حزمة D) — مكتبة وواتساب ونسخ احتياطي:
 * عنصر قائمة تالف يُعدّ متخطّى في ملخص الاستعادة،
 * وترحيل أسقط عناصر لا يحذف خامها الوحيد ولا
 * يحذفه تنظيف الإقلاع التالي، وصف سجل تالف لا
 * يصير مدخلاً شبحاً، وحالة واتساب محفوظة بقراءة
 * ناقصة الحقول تُعرف من مكتبتها بلا سجل محفوظة،
 * وبلوغ سقف مسح مجلد قبل مجلد فارغ ليس قصّاً.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Round32dLibraryWhatsAppBackupTest {

    private val context: Context =
        ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        context.getSharedPreferences(
            "media_player_storage", Context.MODE_PRIVATE
        ).edit().clear().commit()
    }

    private fun prefs() = context.getSharedPreferences(
        "media_player_storage", Context.MODE_PRIVATE
    )

    private fun itemJson(
        id: String,
        mediaType: String = "AUDIO",
        uri: String = "content://media/external/audio/media/1"
    ): String =
        """{"id":"$id","title":"T-$id","artistOrDesc":"A",""" +
            """"mediaUri":"$uri","artworkUri":"","durationMs":1000,""" +
            """"mediaType":"$mediaType","category":"General",""" +
            """"isFavorite":false,"isLocal":true,"subtitleUri":""}"""

    private fun persistence(
        db: AWLibraryDatabase
    ): LibraryPersistence = LibraryPersistence(context, db)

    private fun inMemoryDb(): AWLibraryDatabase =
        Room.inMemoryDatabaseBuilder(
            context, AWLibraryDatabase::class.java
        ).allowMainThreadQueries().build()

    // --- عدّ متخطّى عناصر القوائم ---

    @Test
    fun `corrupt playlist item is counted as skipped`() {
        val raw = """[{"id":"p1","name":"L","description":"","items":[""" +
            itemJson("a1") + "," +
            itemJson("bad", mediaType = "IMAGE") +
            """],"sourceTreeUri":""}]"""
        val (playlists, skipped) = parsePlaylistJsonArray(raw)
        assertEquals(1, playlists.size)
        assertEquals(1, playlists.first().items.size)
        assertEquals(1, skipped)
    }

    @Test
    fun `backup parse counts corrupt playlist item`() {
        val json = """{"format":"aw-player-backup","formatVersion":1,""" +
            """"audios":[],"videos":[],"downloaded":[],"history":[],""" +
            """"playlists":[{"id":"p1","name":"L","description":"","items":[""" +
            itemJson("a1") + "," +
            itemJson("bad", mediaType = "IMAGE") +
            """],"sourceTreeUri":""}]}"""
        val parsed = AppBackup.parse(json)
        assertNotNull(parsed)
        assertEquals(1, parsed!!.playlists.first().items.size)
        assertEquals(1, parsed.skippedEntries)
    }

    // --- ترحيل أسقط عناصر يبقي الخام ---

    @Test
    fun `migration with skipped item keeps legacy raw`() {
        prefs().edit().putString(
            "library_audios_json",
            "[" + itemJson("a1") + "," +
                itemJson("bad", mediaType = "IMAGE") + "]"
        ).commit()
        val db = inMemoryDb()
        val storage = persistence(db)
        assertEquals(1, storage.loadAudios().size)
        // الخام ونسخته باقيان: النسخة الوحيدة من
        // العنصر الساقط لا تُحذف بتأكيد كاذب.
        assertTrue(prefs().contains("library_audios_json"))
        assertTrue(
            prefs().contains("library_audios_json.bak_v1")
        )
        // إقلاع تالٍ (نسخة Persistence جديدة): تنظيف
        // البقايا يحترم علامة الإبقاء فلا يحذفها.
        val nextLaunch = persistence(db)
        assertEquals(1, nextLaunch.loadAudios().size)
        assertTrue(prefs().contains("library_audios_json"))
        assertTrue(
            prefs().contains("library_audios_json.bak_v1")
        )
        db.close()
    }

    @Test
    fun `clean migration still removes legacy raw`() {
        prefs().edit().putString(
            "library_audios_json",
            "[" + itemJson("a1") + "]"
        ).commit()
        val db = inMemoryDb()
        val storage = persistence(db)
        assertEquals(1, storage.loadAudios().size)
        assertFalse(prefs().contains("library_audios_json"))
        assertFalse(
            prefs().contains("library_audios_json.bak_v1")
        )
        db.close()
    }

    // --- صف سجل تالف لا شبح ---

    @Test
    fun `corrupt history row is dropped not ghosted`() {
        val db = inMemoryDb()
        val storage = persistence(db)
        val good = MediaItemData(
            id = "h1", title = "Heard", artistOrDesc = "A",
            mediaUri = "content://media/external/audio/media/9",
            artworkUri = ""
        )
        storage.saveHistory(
            listOf(PlaybackHistoryEntry(good, 100L, 1000L, 5L))
        )
        // صفان تالفان: JSON ممزق، وعنصر بلا رابط.
        db.historyDao().replaceAll(
            db.historyDao().getAll() + listOf(
                HistoryEntity(
                    itemJson = "{not json",
                    lastPositionMs = 0L, durationMs = 0L,
                    playedAt = 6L
                ),
                HistoryEntity(
                    itemJson = itemJson("h2", uri = ""),
                    lastPositionMs = 0L, durationMs = 0L,
                    playedAt = 7L
                )
            )
        )
        val history = storage.loadHistory()
        assertEquals(listOf("h1"), history.map { it.item.id })
        assertEquals(
            listOf("h1"),
            storage.loadStartupSnapshot().history
                .map { it.item.id }
        )
        db.close()
    }

    // --- حالة واتساب محفوظة بقراءة ناقصة ---

    @Test
    fun `whatsapp saved known from library variant id`() {
        val savedRead = WhatsAppStatusItem(
            uri = "content://tree/doc/VID-1.mp4",
            name = "VID-1.mp4",
            kind = WhatsAppStatusKind.VIDEO,
            sizeBytes = -1L,
            modifiedMs = 1_700_000_000_000L
        )
        val todayRead = savedRead.copy(sizeBytes = 123_456L)
        val libraryIds = setOf(
            whatsAppStatusLibraryItemId(savedRead)
        )
        // بلا سجل محفوظة إطلاقاً: المكتبة وحدها دليل.
        assertTrue(
            isWhatsAppStatusSaved(
                todayRead, emptySet(), libraryIds
            )
        )
        val plan = planWhatsAppStatusSave(
            listOf(todayRead), emptySet(), libraryIds
        )
        assertTrue(plan.toSave.isEmpty())
        assertEquals(1, plan.alreadySaved.size)
        // حالة أخرى بالاسم نفسه ووقت مختلف ليست هي.
        val other = todayRead.copy(
            modifiedMs = 1_700_000_100_000L
        )
        assertFalse(
            isWhatsAppStatusSaved(
                other, emptySet(), libraryIds
            )
        )
    }

    // --- سقف مسح مجلد ومجلد فارغ لاحق ---

    private fun scan(
        tree: Map<String, List<FolderDocEntry>>,
        maxFiles: Int
    ): Pair<List<FolderDocEntry>, Boolean> {
        var truncated = false
        val found = collectFolderMediaDocs(
            rootDocId = "root",
            maxFiles = maxFiles,
            onTruncated = { truncated = true }
        ) { docId -> tree[docId].orEmpty() }
        return found to truncated
    }

    private fun file(id: String) = FolderDocEntry(
        docId = id, name = "$id.mp3",
        mimeType = "audio/mpeg", isDirectory = false
    )

    private fun dir(id: String) = FolderDocEntry(
        docId = id, name = id,
        mimeType = "vnd.android.document/directory",
        isDirectory = true
    )

    @Test
    fun `cap reached before empty folder is not truncation`() {
        val (found, truncated) = scan(
            mapOf(
                "root" to listOf(file("a"), dir("empty")),
                "empty" to emptyList()
            ),
            maxFiles = 1
        )
        assertEquals(1, found.size)
        assertFalse(truncated)
    }

    @Test
    fun `cap reached before folder with media truncates`() {
        val (found, truncated) = scan(
            mapOf(
                "root" to listOf(file("a"), dir("full")),
                "full" to listOf(file("b"))
            ),
            maxFiles = 1
        )
        assertEquals(1, found.size)
        assertTrue(truncated)
    }

    @Test
    fun `cap reached before second file truncates`() {
        val (found, truncated) = scan(
            mapOf("root" to listOf(file("a"), file("b"))),
            maxFiles = 1
        )
        assertEquals(1, found.size)
        assertTrue(truncated)
    }

    @Test
    fun `exact cap at last file is complete`() {
        val (found, truncated) = scan(
            mapOf(
                "root" to listOf(dir("empty"), file("a")),
                "empty" to emptyList()
            ),
            maxFiles = 1
        )
        assertEquals(1, found.size)
        assertFalse(truncated)
    }
}
