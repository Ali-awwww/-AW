package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * أدوات الملفات الفيزيائية (طلب علي 2026-12-27): إنشاء/حذف/
 * نقل/نسخ/إعادة تسمية حقيقية على تخزين مؤقت، حذف جماعي،
 * تنظيف فارغ وغير عالم، مسار خطير مرفوض، تعارض أسماء،
 * نتيجة لكل عنصر، وتراجع من سجل العمليات. مكتبة كبيرة
 * صوت+فيديو لبحث الفنان/المدة/النوع.
 */
class DeviceFileToolsTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun item(
        id: String,
        file: File,
        type: MediaType = MediaType.AUDIO,
        artist: String = "",
        durationMs: Long = 20 * 60_000L
    ) = MediaItemData(
        id = id,
        title = "مقطع $id",
        artistOrDesc = "",
        mediaUri = "file://${file.absolutePath}",
        artworkUri = "",
        durationMs = durationMs,
        mediaType = type,
        artist = artist
    )

    private fun engine(
        scanned: MutableList<String> = mutableListOf()
    ): Triple<DeviceFileEngine, File, File> {
        val root = temp.newFolder("storage")
        File(root, "Music").mkdirs()
        File(root, "Download").mkdirs()
        val trash = File(temp.root, "trash")
        val engine = DeviceFileEngine(
            storageRoot = root,
            trashDir = trash,
            logFile = File(temp.root, "op-log.json"),
            scanner = { paths -> scanned += paths }
        )
        return Triple(engine, root, trash)
    }

    private fun writeFile(root: File, relative: String, content: String): File {
        val file = File(root, relative)
        file.parentFile?.mkdirs()
        file.writeText(content)
        return file
    }

    // --------------------------------------------------------------
    // تحقق المسارات
    // --------------------------------------------------------------

    @Test
    fun `valid relative paths normalize root case`() {
        val ok = validateDeviceRelativePath("music/Sheiks/عبد الرزاق")
        assertEquals(
            "Music/Sheiks/عبد الرزاق",
            (ok as DevicePathResult.Ok).relativePath
        )
        assertTrue(
            validateDeviceRelativePath("Download/محاضرات") is DevicePathResult.Ok
        )
    }

    @Test
    fun `dangerous paths are rejected with arabic reasons`() {
        val dangerous = listOf(
            "../Music", "Music/../Download", "Music/./Sheiks",
            "/storage/emulated/0/Music", "C:\\Music", "Music\\Sheiks",
            "Android/data/com.example", "Music/Android/data",
            "Music/.hidden", ".thumbnails/x", "System/app",
            "WhatsApp/Media", "", "  ", "Music/bad:name",
            "Music/a/b/c/d/e/f/g"
        )
        for (path in dangerous) {
            val result = validateDeviceRelativePath(path)
            assertTrue(
                "expected rejection for '$path'",
                result is DevicePathResult.Rejected
            )
            val rejected = result as DevicePathResult.Rejected
            assertTrue(rejected.arabicMessage.any { it in '\u0600'..'\u06FF' })
        }
    }

    @Test
    fun `allowed root itself is protected from delete and rename`() {
        assertTrue(
            validateDeviceRelativePath("Music", requireSubfolder = true)
                is DevicePathResult.Rejected
        )
        assertTrue(
            validateDeviceRelativePath("Music/Sheiks", requireSubfolder = true)
                is DevicePathResult.Ok
        )
    }

    @Test
    fun `single names reject separators and bad chars`() {
        assertTrue(validateDeviceName("سمير مصطفى") is DevicePathResult.Ok)
        assertTrue(validateDeviceName("a/b") is DevicePathResult.Rejected)
        assertTrue(validateDeviceName("") is DevicePathResult.Rejected)
        assertTrue(validateDeviceName("bad|name") is DevicePathResult.Rejected)
    }

    @Test
    fun `collision policy auto-renames and never overwrites`() {
        assertEquals(
            "درس.mp3",
            resolveCollisionName(listOf("آخر.mp3"), "درس.mp3")
        )
        assertEquals(
            "درس (1).mp3",
            resolveCollisionName(listOf("درس.mp3"), "درس.mp3")
        )
        assertEquals(
            "درس (2).mp3",
            resolveCollisionName(listOf("درس.mp3", "درس (1).mp3"), "درس.mp3")
        )
        assertEquals(
            "Sheiks (1)",
            resolveCollisionName(listOf("sheiks"), "Sheiks")
        )
    }

    // --------------------------------------------------------------
    // حذف جماعي وتنظيف غير العلماء
    // --------------------------------------------------------------

    private fun folder(
        id: String,
        name: String,
        count: Int,
        source: AiAudioMatchSource = AiAudioMatchSource.METADATA_ONLY
    ) = AiPersonFolder(
        id = id,
        name = name,
        itemIds = (0 until count).map { "$id-item$it" },
        matchSource = source
    )

    @Test
    fun `bulk person folder delete reports per item and snapshot`() {
        val folders = listOf(
            folder("f1", "قناة عامة", 10),
            folder("f2", "سمير مصطفى", 50),
            folder("f3", "منصة", 3)
        )
        val plan = planBulkPersonFolderDelete(
            folders, listOf("f1", "f3", "f1", "missing")
        )
        assertEquals(2, plan.deleteCount)
        assertEquals(13, plan.totalItems)
        assertEquals(1, plan.duplicateCount)
        assertEquals(1, plan.notFoundCount)
        assertEquals(listOf("f2"), plan.foldersAfter.map { it.id })
        assertEquals(folders, plan.foldersBefore)
    }

    @Test
    fun `non scholar detection flags channels platforms and random names`() {
        val folders = listOf(
            folder("a", "قناة القرآن الكريم", 100),
            folder("b", "YouTube Official", 40),
            folder("c", "VID_20241227_123456", 5),
            folder("d", "غير مصنّف", 200),
            folder("e", "downloads", 9),
            folder("f", "سمير مصطفى", 300),
            folder("g", "الشيخ عبد الرزاق البدر", 150),
            folder("h", "محمد صديق المنشاوي", 80),
            folder(
                "i", "قناة يدوية اختارها المستخدم", 7,
                AiAudioMatchSource.MANUAL
            )
        )
        val candidates = findNonScholarFolders(folders)
        assertEquals(
            setOf("a", "b", "c", "d", "e"),
            candidates.map { it.folderId }.toSet()
        )
        // الأكبر أولاً لعرض أوضح في بطاقة التأكيد.
        assertEquals("d", candidates.first().folderId)
        assertTrue(candidates.all { it.reasonArabic.isNotBlank() })
        assertNull(classifyNonScholarFolder(folders[5]))
        assertNull(classifyNonScholarFolder(folders[8]))
    }

    @Test
    fun `empty folders are cleanable separately from non scholars`() {
        val folders = listOf(
            folder("empty1", "شيخ بلا مقاطع", 0),
            folder("full", "سمير مصطفى", 10)
        )
        assertEquals(
            listOf("empty1"),
            folders.filter { it.itemIds.isEmpty() }.map { it.id }
        )
        // الفارغ باسم عالم لا يُرشَّح في تنظيف غير العلماء.
        assertTrue(findNonScholarFolders(folders).isEmpty())
    }

    // --------------------------------------------------------------
    // بحث متقدم: فنان + مدة + نوع على مكتبة كبيرة
    // --------------------------------------------------------------

    @Test
    fun `search filters artist duration and type over large library`() {
        fun make(prefix: String, count: Int, type: MediaType) =
            (0 until count).map { i ->
                MediaItemData(
                    id = "$prefix$i",
                    title = "مقطع $i",
                    artistOrDesc = "",
                    mediaUri = "file:///dl/$prefix$i.mp3",
                    artworkUri = "",
                    durationMs = ((i % 40) + 1) * 60_000L,
                    mediaType = type,
                    artist = if (i % 3 == 0) "سمير مصطفى" else "آخر",
                    sourceChannel = if (i % 5 == 0) "قناة سمير مصطفى" else "",
                    addedAtMs = i.toLong()
                )
            }
        val audios = make("a", 670, MediaType.AUDIO)
        val videos = make("v", 857, MediaType.VIDEO)
        val page = searchMediaPage(
            audios, videos,
            mediaType = "AUDIO",
            minDurationSec = 900,
            artist = "الشيخ سمير مصطفى",
            limit = 100
        )
        val expected = audios.count {
            it.durationMs >= 900_000L &&
                (it.artist == "سمير مصطفى" || it.sourceChannel.contains("سمير"))
        }
        assertEquals(expected, page.total)
        assertTrue(page.items.all { it.mediaType == MediaType.AUDIO })
        assertTrue(page.items.all { it.durationMs >= 900_000L })
        // تصفح ثابت بلا تكرار عبر الصفحات.
        val first = searchMediaPage(
            audios, videos, artist = "سمير مصطفى", limit = 50, offset = 0
        )
        val second = searchMediaPage(
            audios, videos, artist = "سمير مصطفى", limit = 50,
            offset = first.nextOffset ?: -1
        )
        assertTrue(first.hasMore)
        assertTrue(
            first.items.map { it.id }.intersect(second.items.map { it.id }.toSet())
                .isEmpty()
        )
    }

    // --------------------------------------------------------------
    // محرك فيزيائي على تخزين مؤقت
    // --------------------------------------------------------------

    @Test
    fun `create folder physically and undo removes it`() {
        val (engine, root, _) = engine()
        val outcome = engine.createFolder("Music/Sheiks/عبد الرزاق")
        assertTrue(outcome.ok)
        assertTrue(File(root, "Music/Sheiks/عبد الرزاق").isDirectory)
        assertTrue(engine.lastUndoable() != null)
        val undo = engine.undoLast()
        assertTrue(undo.allOk)
        assertFalse(File(root, "Music/Sheiks/عبد الرزاق").exists())
        assertNull(engine.lastUndoable())
    }

    @Test
    fun `undo refuses to delete a created folder that gained contents`() {
        val (engine, root, _) = engine()
        assertTrue(engine.createFolder("Music/Sheiks").ok)
        writeFile(root, "Music/Sheiks/درس.mp3", "audio")
        val undo = engine.undoLast()
        assertFalse(undo.allOk)
        assertTrue(File(root, "Music/Sheiks/درس.mp3").isFile)
    }

    @Test
    fun `move audio file physically scans and undo restores`() {
        val scanned = mutableListOf<String>()
        val (engine, root, _) = engine(scanned)
        val source = writeFile(root, "Download/درس الصبر.mp3", "audio-bytes")
        val outcome = engine.moveOrCopyFile(
            item("a1", source), "Music/Sheiks/سمير مصطفى", copy = false
        )
        assertTrue(outcome.detailArabic, outcome.ok)
        assertFalse(source.exists())
        val dest = File(root, "Music/Sheiks/سمير مصطفى/درس الصبر.mp3")
        assertTrue(dest.isFile)
        assertEquals("audio-bytes", dest.readText())
        assertTrue(scanned.any { it.endsWith("درس الصبر.mp3") })
        assertTrue(engine.undoLast().allOk)
        assertTrue(source.isFile)
        assertFalse(dest.exists())
    }

    @Test
    fun `copy video keeps original collision auto-renames undo removes copy`() {
        val (engine, root, _) = engine()
        val source = writeFile(root, "Download/محاضرة.mp4", "video-bytes")
        writeFile(root, "Movies/محاضرة.mp4", "existing")
        val outcome = engine.moveOrCopyFile(
            item("v1", source, MediaType.VIDEO), "Movies", copy = true
        )
        assertTrue(outcome.detailArabic, outcome.ok)
        assertTrue(source.isFile)
        assertEquals("existing", File(root, "Movies/محاضرة.mp4").readText())
        assertEquals(
            "video-bytes", File(root, "Movies/محاضرة (1).mp4").readText()
        )
        assertTrue(outcome.detailArabic.contains("محاضرة (1).mp4"))
        assertTrue(engine.undoLast().allOk)
        assertFalse(File(root, "Movies/محاضرة (1).mp4").exists())
        assertTrue(source.isFile)
    }

    @Test
    fun `rename folder and file physically with collision policy`() {
        val (engine, root, _) = engine()
        writeFile(root, "Music/OldName/درس.mp3", "x")
        File(root, "Music/Taken").mkdirs()
        val folderOutcome = engine.renameFolder("Music/OldName", "Taken")
        assertTrue(folderOutcome.detailArabic, folderOutcome.ok)
        assertTrue(File(root, "Music/Taken (1)/درس.mp3").isFile)
        assertTrue(engine.undoLast().allOk)
        assertTrue(File(root, "Music/OldName/درس.mp3").isFile)

        val file = File(root, "Music/OldName/درس.mp3")
        val fileOutcome = engine.renameFile(item("a2", file), "درس التوحيد")
        assertTrue(fileOutcome.detailArabic, fileOutcome.ok)
        assertTrue(File(root, "Music/OldName/درس التوحيد.mp3").isFile)
        assertTrue(engine.undoLast().allOk)
        assertTrue(file.isFile)
    }

    @Test
    fun `delete folder to trash counts contents and undo restores`() {
        val (engine, root, _) = engine()
        writeFile(root, "Music/Sheiks/قناة/أ.mp3", "1")
        writeFile(root, "Music/Sheiks/قناة/ب.mp4", "22")
        val inspection = engine.inspectFolder("Music/Sheiks/قناة")
        assertEquals(2, inspection.fileCount)
        assertEquals(3L, inspection.totalBytes)
        val outcome = engine.deleteFolder("Music/Sheiks/قناة", permanent = false)
        assertTrue(outcome.detailArabic, outcome.ok)
        assertFalse(File(root, "Music/Sheiks/قناة").exists())
        assertTrue(engine.undoLast().allOk)
        assertEquals("1", File(root, "Music/Sheiks/قناة/أ.mp3").readText())
        assertEquals("22", File(root, "Music/Sheiks/قناة/ب.mp4").readText())
    }

    @Test
    fun `permanent delete removes contents and is not undoable`() {
        val (engine, root, _) = engine()
        writeFile(root, "Music/Junk/أ.mp3", "1")
        val outcome = engine.deleteFolder("Music/Junk", permanent = true)
        assertTrue(outcome.ok)
        assertFalse(File(root, "Music/Junk").exists())
        assertNull(engine.lastUndoable())
        val undo = engine.undoLast()
        assertFalse(undo.allOk)
        assertEquals(
            "nothing_to_undo", undo.outcomes.first().errorCode
        )
    }

    @Test
    fun `unsafe source missing file and same location fail classified`() {
        val (engine, root, _) = engine()
        val systemFile = writeFile(
            root, "Android/data/com.other/files/درس.mp3", "x"
        )
        val unsafe = engine.moveOrCopyFile(
            item("s1", systemFile), "Music/Sheiks", copy = false
        )
        assertFalse(unsafe.ok)
        assertEquals("path_root_not_allowed", unsafe.errorCode)
        assertTrue(systemFile.isFile)

        val missing = engine.moveOrCopyFile(
            item("s2", File(root, "Download/غائب.mp3")),
            "Music/Sheiks", copy = false
        )
        assertFalse(missing.ok)
        assertEquals("not_found", missing.errorCode)
        assertTrue(missing.hintArabic!!.isNotBlank())

        val here = writeFile(root, "Music/Sheiks/هنا.mp3", "x")
        val same = engine.moveOrCopyFile(
            item("s3", here), "Music/Sheiks", copy = false
        )
        assertFalse(same.ok)
        assertEquals("same_location", same.errorCode)
    }

    @Test
    fun `op log persists across engine instances and trash purges expired`() {
        val (engine, root, trash) = engine()
        assertTrue(engine.createFolder("Music/Persisted").ok)
        val reopened = DeviceFileEngine(
            storageRoot = root,
            trashDir = trash,
            logFile = File(temp.root, "op-log.json")
        )
        assertEquals(
            "إنشاء مجلد Music/Persisted",
            reopened.lastUndoable()?.descriptionArabic
        )
        val oldStamp = System.currentTimeMillis() -
            (FILE_TRASH_RETENTION_DAYS + 1) * 24 * 60 * 60 * 1000
        writeFile(trash, "$oldStamp/Music/Old/أ.mp3", "x")
        writeFile(
            trash,
            "${System.currentTimeMillis()}/Music/New/أ.mp3", "x"
        )
        assertEquals(1, reopened.purgeExpiredTrash())
        assertFalse(File(trash, "$oldStamp").exists())
    }

    @Test
    fun `batch summary reports every failure in arabic`() {
        val result = DeviceFileBatchResult(
            listOf(
                DeviceFileOutcome("أ", true, "تم"),
                deviceFileFailure("ب", "permission_all_files"),
                deviceFileFailure("ج", "not_found")
            )
        )
        assertEquals(1, result.successCount)
        assertEquals(2, result.failureCount)
        val summary = result.arabicSummary("النقل")
        assertTrue(summary.contains("نجح 1 من 3"))
        assertTrue(summary.contains("«ب»"))
        assertTrue(summary.contains("«ج»"))
        assertTrue(summary.contains("الوصول إلى جميع الملفات"))
    }
}
