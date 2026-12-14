package com.example.media

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicLong

/**
 * الجولة 27 (حزمة D) — باقي الجولة 26: تصدير أثناء
 * مسح قد يلقط حالة ممزقة، ونوافذ موت العملية منتصف
 * الاستعادة، وكاتبون صغار خارج بوابة الاستعادة.
 */
class Round27dStableGenerationTest {

    @Test
    fun `read retries when generation changes mid read`() {
        val generation = AtomicLong(0L)
        var reads = 0
        val (value, stable) = readWithStableGeneration(
            generation = { generation.get() },
            maxAttempts = 3
        ) {
            reads++
            // كاتب كتب أثناء القراءة الأولى فقط.
            if (reads == 1) generation.incrementAndGet()
            "snapshot-$reads"
        }
        assertTrue(stable)
        assertEquals(2, reads)
        assertEquals("snapshot-2", value)
    }

    @Test
    fun `read reports instability instead of claiming consistency`() {
        val generation = AtomicLong(0L)
        var reads = 0
        val (_, stable) = readWithStableGeneration(
            generation = { generation.get() },
            maxAttempts = 3
        ) {
            reads++
            generation.incrementAndGet()
            reads
        }
        assertFalse(stable)
        assertEquals(3, reads)
    }

    @Test
    fun `library writer task ids are recognised`() {
        // مهام تكتب المكتبة/الإعدادات الداخلة في النسخ:
        // تصدير ينتظرها فلا يلقط نصف كتابتها.
        for (id in listOf(
            "mediastore_scan",
            "bulk_tag_edit",
            "artwork_fetch",
            "artwork_clear",
            "cover_hashes",
            "person_grouping",
            "voiceprint_delete",
            "whatsapp_status_scan",
            "whatsapp_status_save_task_3",
            "import_local_123",
            "import_folder_abc",
            "import_files_abc",
            "sync_folder_pl1",
            "download_process_dl1"
        )) {
            assertTrue(id, isLibraryWriterTask(id))
        }
        // مهام لا تكتب ما في النسخ لا تعطّل التصدير.
        for (id in listOf(
            "backup_export",
            "backup_import",
            "resume_extract_x",
            "voiceprint_scan",
            "update_download"
        )) {
            assertFalse(id, isLibraryWriterTask(id))
        }
    }
}

class Round27dRestoreGatePermitTest {

    @Test
    fun `stale writer permit is refused and fresh one runs`() =
        kotlinx.coroutines.runBlocking {
            val gate = RestoreGate()
            val captured = gate.captureGeneration()
            var ran = 0
            assertTrue(gate.runIfNotStale(captured) { ran++ })
            assertEquals(1, ran)
            assertTrue(gate.beginRestore())
            // كاتب بالٍ لا يكتب فوق الاستعادة الجارية.
            assertFalse(gate.runIfNotStale(captured) { ran++ })
            assertEquals(1, ran)
            // وحفظ صغير أثناءها يُرفض ليؤجَّل لبعدها.
            assertFalse(gate.runIfNotRestoring { ran++ })
            gate.endRestore()
            assertTrue(gate.runIfNotRestoring { ran++ })
            assertEquals(2, ran)
        }

    @Test
    fun `restore begin waits for permitted write to finish`() =
        kotlinx.coroutines.runBlocking {
            val gate = RestoreGate()
            val captured = gate.captureGeneration()
            val writeStarted =
                java.util.concurrent.CountDownLatch(1)
            val releaseWrite =
                java.util.concurrent.CountDownLatch(1)
            val writer = Thread {
                gate.runIfNotStale(captured) {
                    writeStarted.countDown()
                    releaseWrite.await()
                }
            }
            writer.start()
            assertTrue(
                writeStarted.await(
                    5, java.util.concurrent.TimeUnit.SECONDS
                )
            )
            val restoreBegan = java.util.concurrent
                .atomic.AtomicBoolean(false)
            val restorer = Thread {
                if (gate.beginRestore()) {
                    restoreBegan.set(true)
                }
            }
            restorer.start()
            // بدء الاستعادة محجوب حتى تنتهي الكتابة
            // المصرّحة — لا كتابة فوق معاملتها.
            Thread.sleep(150)
            assertFalse(restoreBegan.get())
            releaseWrite.countDown()
            writer.join(5_000)
            restorer.join(5_000)
            assertTrue(restoreBegan.get())
            gate.endRestore()
        }

    @Test
    fun `stale artwork map does not overwrite manual artwork`() {
        val manual = "file:///data/manual_a1.jpg"
        val extracted = "file:///cache/art_a1.jpg"
        // غلاف يدوي قائم وملفه موجود: مستخرَج أقدم لا يدهسه.
        assertFalse(
            artworkUpdateApplies(manual, extracted, false)
        )
        // يدوي مفقود الملف: المستخرَج أفضل من رابط ميت.
        assertTrue(
            artworkUpdateApplies(manual, extracted, true)
        )
        // مسح رابط وغلاف فارغ يطبَّقان كالمعتاد.
        assertTrue(artworkUpdateApplies(manual, "", false))
        assertTrue(artworkUpdateApplies("", extracted, false))
        assertTrue(
            artworkUpdateApplies(extracted, extracted, false)
        )
    }

    @Test
    fun `export sweeps orphan staging from process death`() {
        val dir = java.nio.file.Files.createTempDirectory(
            "aw27d-export"
        ).toFile()
        try {
            val orphanNew = java.io.File(
                dir, "saf-export-new-123.tmp"
            ).apply { writeText("ناقص") }
            val orphanPrev = java.io.File(
                dir, "saf-export-prev-123.tmp"
            ).apply { writeText("نسخ سابق كامل") }
            val keep = java.io.File(dir, "other.tmp")
                .apply { writeText("يبقى") }
            var target = ByteArray(0)
            val result = atomicSafWrite(
                newBytes = "جديد".toByteArray(),
                stagingDir = dir,
                maxPreserveBytes = 1024,
                openInput = {
                    java.io.ByteArrayInputStream(target)
                },
                openOutput = {
                    object : java.io.ByteArrayOutputStream() {
                        override fun close() {
                            target = toByteArray()
                            super.close()
                        }
                    }
                }
            )
            assertTrue(result.succeeded)
            assertFalse(orphanNew.exists())
            assertFalse(orphanPrev.exists())
            assertTrue(keep.exists())
        } finally {
            dir.deleteRecursively()
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Round27dRestoreTransactionTest {

    private lateinit var storage: LibraryPersistence
    private lateinit var db: AWLibraryDatabase
    private lateinit var app: Application

    @Before
    fun setup() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences(
            "media_player_storage", Context.MODE_PRIVATE
        ).edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(
            app, AWLibraryDatabase::class.java
        ).allowMainThreadQueries().build()
        storage = LibraryPersistence(app, db)
    }

    private fun item(id: String, type: MediaType = MediaType.AUDIO) =
        MediaItemData(
            id = id, title = "t-$id", artistOrDesc = "a",
            mediaUri = "file:///x/$id", artworkUri = "",
            mediaType = type
        )

    private fun playlist(id: String, items: List<MediaItemData>) =
        Playlist(id = id, name = "p-$id", items = items)

    @Test
    fun `restore replaces every list in one commit`() {
        storage.saveAudios(listOf(item("old-a")))
        storage.saveVideos(listOf(item("old-v", MediaType.VIDEO)))
        storage.savePlaylists(listOf(playlist("old-p", emptyList())))
        storage.savePlayCounts(
            listOf(PlayCount("old-a", MediaType.AUDIO, 5, 1L))
        )
        // حفظ معلّق أقدم من الاستعادة لا يكتب فوقها.
        storage.saveAudiosAsync(listOf(item("stale-a")))

        storage.replaceLibraryForRestore(
            audios = listOf(item("new-a")),
            videos = listOf(item("new-v", MediaType.VIDEO)),
            downloaded = listOf(item("dl_new")),
            playlists = listOf(
                playlist("new-p", listOf(item("new-a")))
            ),
            history = listOf(
                PlaybackHistoryEntry(item("new-a"), 10L, 20L, 30L)
            ),
            playCounts = listOf(
                PlayCount("new-a", MediaType.AUDIO, 2, 3L)
            )
        )
        storage.flushPendingSaves()

        assertEquals(listOf("new-a"), storage.loadAudios().map { it.id })
        assertEquals(listOf("new-v"), storage.loadVideos().map { it.id })
        assertEquals(
            listOf("dl_new"),
            storage.loadDownloadedMedia().map { it.id }
        )
        assertEquals(
            listOf("new-p"), storage.loadPlaylists().map { it.id }
        )
        assertEquals(
            listOf("new-a"),
            storage.loadHistory().map { it.item.id }
        )
        assertEquals(
            2,
            storage.loadPlayCounts().values.single().count
        )
    }

    @Test
    fun `restore failure mid transaction keeps old library whole`() {
        storage.saveAudios(listOf(item("old-a")))
        storage.saveVideos(listOf(item("old-v", MediaType.VIDEO)))
        storage.savePlaylists(listOf(playlist("old-p", emptyList())))
        // فشل قسري عند إدراج قوائم التشغيل — بعد كتابة
        // الصوت/الفيديو داخل المعاملة نفسها: موت عملية
        // أو خطأ هنا كان يترك مكتبة ممزقة قبل الجولة 27.
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_restore BEFORE INSERT ON playlists " +
                "WHEN NEW.id = 'boom' " +
                "BEGIN SELECT RAISE(ABORT, 'boom'); END"
        )
        try {
            storage.replaceLibraryForRestore(
                audios = listOf(item("new-a")),
                videos = listOf(item("new-v", MediaType.VIDEO)),
                downloaded = emptyList(),
                playlists = listOf(playlist("boom", emptyList())),
                history = emptyList(),
                playCounts = null
            )
            fail("expected restore write to fail")
        } catch (_: Exception) {
            // متوقع: المعاملة كلها تتراجع.
        }
        assertEquals(listOf("old-a"), storage.loadAudios().map { it.id })
        assertEquals(listOf("old-v"), storage.loadVideos().map { it.id })
        assertEquals(
            listOf("old-p"), storage.loadPlaylists().map { it.id }
        )
    }

    @Test
    fun `consistent snapshot is stable when library is quiet`() {
        storage.saveAudios(listOf(item("a1")))
        storage.saveVideos(listOf(item("v1", MediaType.VIDEO)))
        val generationBefore = storage.libraryWriteGeneration()
        val (snapshot, stable) = storage.loadConsistentSnapshot()
        assertTrue(stable)
        assertEquals(listOf("a1"), snapshot.audios.map { it.id })
        assertEquals(listOf("v1"), snapshot.videos.map { it.id })
        // القراءة نفسها لا تكتب فلا ترفع الجيل.
        assertEquals(
            generationBefore, storage.libraryWriteGeneration()
        )
        // وكل كتابة مكتبة ترفعه فيُكشف أي كاتب متزامن.
        storage.saveAudios(listOf(item("a2")))
        assertTrue(
            storage.libraryWriteGeneration() > generationBefore
        )
    }

    @Test
    fun `restore sweeps orphan tmp files from process death`() {
        val dir = manualArtworkDir(app)
        val orphan = java.io.File(
            dir, "manual_a1.jpg.restore-tmp"
        ).apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val jpeg = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte()
        )
        val written = AppBackup.writeManualArtwork(
            app, mapOf("manual_a1.jpg" to jpeg)
        )
        assertEquals(1, written)
        assertFalse(orphan.exists())
        assertTrue(
            java.io.File(dir, "manual_a1.jpg").isFile
        )
    }

    @Test
    fun `old backup without play counts keeps device counts`() {
        storage.savePlayCounts(
            listOf(PlayCount("a1", MediaType.AUDIO, 7, 1L))
        )
        storage.replaceLibraryForRestore(
            audios = listOf(item("a1")),
            videos = emptyList(),
            downloaded = emptyList(),
            playlists = emptyList(),
            history = emptyList(),
            playCounts = null
        )
        assertEquals(
            7, storage.loadPlayCounts().values.single().count
        )
    }
}
