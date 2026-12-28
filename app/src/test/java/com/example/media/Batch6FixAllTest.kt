package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * دفعة 6 (اقتراحات علي 2026-12-27): «أصلح كل شيء»
 * تقرير قبل بلا تنفيذ وتأكيد وتراجع، مكررات بالبصمة
 * بمساحة محسوبة وحذف مؤكد إلى سلة، نسخة/استعادة
 * كاملة وجزئية فاشلة بصدق، ومكتبة كبيرة صوت+فيديو.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Batch6FixAllTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun audio(
        id: String,
        title: String = "محاضرة $id",
        artist: String = "",
        durationMs: Long = 600_000L,
        addedAtMs: Long = 0L,
        isFavorite: Boolean = false,
        uri: String = "file:///storage/emulated/0/Download/$id.mp3"
    ) = MediaItemData(
        id = id,
        title = title,
        artistOrDesc = artist,
        mediaUri = uri,
        artworkUri = "",
        durationMs = durationMs,
        mediaType = MediaType.AUDIO,
        isLocal = true,
        artist = artist,
        addedAtMs = addedAtMs,
        isFavorite = isFavorite
    )

    private fun video(id: String, title: String = "فيديو $id") =
        audio(id, title).copy(
            mediaType = MediaType.VIDEO,
            mediaUri = "file:///storage/emulated/0/Movies/$id.mp4"
        )

    private fun folder(
        id: String,
        name: String,
        itemIds: List<String>,
        source: AiAudioMatchSource = AiAudioMatchSource.METADATA_ONLY
    ) = AiPersonFolder(id, name, itemIds, source, "", 1L)

    // ---- تقرير قبل التنفيذ: لا شيء يتغير ---------------------------

    @Test
    fun `report counts issues and changes nothing`() {
        val audios = listOf(
            audio("a1", artist = "سمير مصطفى"),
            audio("a2"),
            audio("a3", artist = "الشيخ سمير مصطفى")
        )
        val folders = listOf(
            folder("f1", "سمير مصطفى", listOf("a1", "a1", "ghost")),
            folder("f2", "فارغ", emptyList()),
            folder("f3", "حالات واتساب", listOf("a2")),
            folder("f4", AI_UNASSIGNED_FOLDER_NAME, emptyList())
        )
        val before = folders.map { it.copy(itemIds = it.itemIds.toList()) }
        val report = buildFixAllReport(folders, audios, emptyList())

        assertEquals(before, folders) // التقرير قراءة فقط
        assertEquals(2, report.emptyFolders.size)
        assertEquals(listOf("f3"), report.nonPersonFolders.map { it.id })
        assertEquals(1, report.staleAssignmentCount)
        // a1 مسند مرتين داخل مجلده: إسناد زائد واحد
        assertEquals(1, report.duplicateAssignmentCount)
        // a2 في مجلد غير شخص وa3 بلا مجلد: غير مصنّفان فعلياً
        assertEquals(2, report.unclassifiedAudioCount)
        // a3 اسمه يطابق مجلد سمير: نقل مقترح واحد
        assertEquals(1, report.proposedMoves.size)
        assertEquals("a3", report.proposedMoves.single().itemId)
        assertEquals("f1", report.proposedMoves.single().toFolderId)
        assertFalse(report.isClean)
    }

    @Test
    fun `duplicate assignment across folders is counted`() {
        val folders = listOf(
            folder("f1", "سمير مصطفى", listOf("a1")),
            folder("f2", "صالح الفوزان", listOf("a1"))
        )
        val report = buildFixAllReport(
            folders, listOf(audio("a1")), emptyList()
        )
        assertEquals(1, report.duplicateAssignmentCount)
    }

    @Test
    fun `manual folder is never dissolved as non-person`() {
        val folders = listOf(
            folder(
                "m1", "حالات واتساب", listOf("a1"),
                AiAudioMatchSource.MANUAL
            )
        )
        val report = buildFixAllReport(
            folders, listOf(audio("a1")), emptyList()
        )
        assertTrue(report.nonPersonFolders.isEmpty())
    }

    // ---- تأكيد ينفذ، وتراجع (لقطة) يعيد ---------------------------

    @Test
    fun `confirm applies plan and snapshot restores exactly`() {
        val audios = listOf(
            audio("a1", artist = "سمير مصطفى"),
            audio("a2"),
            audio("a3", artist = "الشيخ سمير مصطفى")
        )
        val folders = listOf(
            folder("f1", "سمير مصطفى", listOf("a1", "ghost")),
            folder("f2", "فارغ", emptyList()),
            folder("f3", "حالات واتساب", listOf("a2"))
        )
        val backup = buildOrganizerPlanBackup(
            "b1", 100L, "قبل الإصلاح", folders, PersonOverrides(), audios
        )
        val report = buildFixAllReport(folders, audios, emptyList())
        val outcome = applyFixAllPlan(
            folders, report, FixAllSelection(),
            validItemIds = audios.map { it.id }.toSet()
        )
        val after = outcome.foldersAfter
        // فارغ حُذف، غير الشخص حُلّ وعنصره في غير مصنّف،
        // الميت نُظّف، والمقترح نُقل لصاحبه.
        assertNull(after.firstOrNull { it.id == "f2" })
        assertNull(after.firstOrNull { it.id == "f3" })
        assertEquals(
            setOf("a1", "a3"),
            after.first { it.id == "f1" }.itemIds.toSet()
        )
        assertEquals(
            listOf("a2"),
            after.first { it.name == AI_UNASSIGNED_FOLDER_NAME }.itemIds
        )
        assertTrue(outcome.resultLines.isNotEmpty())

        // التراجع = استعادة اللقطة حرفياً + تحقق كامل.
        val restored = backup.folders
        assertEquals(folders, restored)
        val verification = verifyOrganizerRestore(
            backup, restored, audios.map { it.id }.toSet() + "ghost"
        )
        assertTrue(verification.isComplete)
    }

    @Test
    fun `selection off means category untouched`() {
        val folders = listOf(folder("f2", "فارغ", emptyList()))
        val report = buildFixAllReport(folders, emptyList(), emptyList())
        val outcome = applyFixAllPlan(
            folders, report,
            FixAllSelection(removeEmptyFolders = false),
            validItemIds = emptySet()
        )
        assertEquals(1, outcome.foldersAfter.size)
        assertEquals(0, outcome.removedFolderCount)
    }

    // ---- مكررات بالبصمة --------------------------------------------

    @Test
    fun `confirmed duplicates by content hash with reclaimable space`() {
        val entries = listOf(
            DuplicateEntry(
                audio("a1", title = "الصبر", addedAtMs = 100L),
                sizeBytes = 10_000_000L, contentHash = "hash1"
            ),
            DuplicateEntry(
                audio("a2", title = "الصبر (1)", addedAtMs = 200L),
                sizeBytes = 10_000_000L, contentHash = "hash1"
            ),
            DuplicateEntry(
                audio("a3", title = "الشكر"),
                sizeBytes = 5_000_000L, contentHash = "hash2"
            )
        )
        val groups = findDuplicateGroups(entries)
        assertEquals(1, groups.size)
        val group = groups.single()
        assertEquals(DuplicateTier.CONFIRMED, group.tier)
        assertEquals(1, group.extraCount)
        // جودة متساوية: الأقدم باقٍ
        assertEquals("a1", group.suggestedKeeperId)
        assertEquals(
            10_000_000L,
            group.reclaimableBytes(group.suggestedKeeperId)
        )
        // تغيير الباقية يعيد الحساب
        assertEquals(10_000_000L, group.reclaimableBytes("a2"))
    }

    @Test
    fun `keeper prefers favorite then quality`() {
        val entries = listOf(
            DuplicateEntry(
                audio("low", title = "درس", addedAtMs = 50L),
                sizeBytes = 2_000_000L, contentHash = "h"
            ),
            DuplicateEntry(
                audio("high", title = "درس", addedAtMs = 900L),
                sizeBytes = 20_000_000L, contentHash = "h"
            )
        )
        assertEquals(
            "high",
            findDuplicateGroups(entries).single().suggestedKeeperId
        )
        val withFavorite = entries.map {
            if (it.item.id == "low") {
                it.copy(item = it.item.copy(isFavorite = true))
            } else {
                it
            }
        }
        assertEquals(
            "low",
            findDuplicateGroups(withFavorite).single().suggestedKeeperId
        )
    }

    @Test
    fun `probable needs title and duration and differing hashes refute`() {
        val probable = findDuplicateGroups(
            listOf(
                DuplicateEntry(audio("a1", title = "درس الصبر")),
                DuplicateEntry(audio("a2", title = "درس-الصبر"))
            )
        )
        assertEquals(1, probable.size)
        assertEquals(DuplicateTier.PROBABLE, probable.single().tier)

        val refuted = findDuplicateGroups(
            listOf(
                DuplicateEntry(
                    audio("a1", title = "درس الصبر"), contentHash = "x"
                ),
                DuplicateEntry(
                    audio("a2", title = "درس الصبر"), contentHash = "y"
                )
            )
        )
        assertTrue(refuted.isEmpty())

        // مدة مختلفة جداً: ليست مكررة ولو تطابق العنوان
        val differentDuration = findDuplicateGroups(
            listOf(
                DuplicateEntry(audio("a1", title = "درس", durationMs = 60_000L)),
                DuplicateEntry(audio("a2", title = "درس", durationMs = 900_000L))
            )
        )
        assertTrue(differentDuration.isEmpty())

        // صوت وفيديو بنفس البصمة لا يجتمعان
        val crossType = findDuplicateGroups(
            listOf(
                DuplicateEntry(audio("a1"), contentHash = "h"),
                DuplicateEntry(video("v1"), contentHash = "h")
            )
        )
        assertTrue(crossType.isEmpty())
    }

    @Test
    fun `probable cluster crosses artificial duration bucket boundary`() {
        // مدتان فرقهما مللي ثانيتان عند حدّ قسمة 2000:
        // التجميع بالعنقود يجمعهما، والقسمة كانت تفصلهما.
        val groups = findDuplicateGroups(
            listOf(
                DuplicateEntry(
                    audio("a1", title = "درس", durationMs = 601_999L)
                ),
                DuplicateEntry(
                    audio("a2", title = "درس", durationMs = 602_001L)
                ),
                DuplicateEntry(
                    audio("a3", title = "درس", durationMs = 610_000L)
                )
            )
        )
        assertEquals(1, groups.size)
        assertEquals(
            setOf("a1", "a2"),
            groups.single().entries.map { it.item.id }.toSet()
        )
    }

    @Test
    fun `relative folder sanitize and extension ensure`() {
        assertEquals(
            "Download/دروس",
            sanitizeRelativeFolder("Download/دروس/")
        )
        assertEquals(
            "Download/دروس",
            sanitizeRelativeFolder("/storage/emulated/0/Download/دروس")
        )
        assertEquals("Download/AWPlayer", sanitizeRelativeFolder(""))
        assertEquals(
            "Download/AWPlayer",
            sanitizeRelativeFolder("../../etc")
        )
        assertEquals("درس.mp3", ensureFileExtension("درس", "درس.mp3"))
        assertEquals("درس.mp3", ensureFileExtension("درس.mp3", "x.m4a"))
        assertEquals("درس", ensureFileExtension("درس", "بلا-امتداد"))
    }

    // ---- سلة: حذف مؤكد قابل للتراجع، ورفض الخطر --------------------

    @Test
    fun `trash moves file and restore returns it byte for byte`() {
        val sourceDir = temp.newFolder("downloads")
        val source = File(sourceDir, "درس.mp3").apply {
            writeBytes(ByteArray(4096) { (it % 251).toByte() })
        }
        val core = OrganizerTrashCore(temp.newFolder("trash"))
        val item = audio("a1", uri = "file://${source.absolutePath}")

        val entry = core.trashPhysicalFile(source, "batch1", item)
            .getOrThrow()
        assertFalse(source.exists())
        assertTrue(File(entry.trashPath).isFile)
        assertEquals(4096L, entry.sizeBytes)
        assertEquals(1, core.loadEntries().size)

        val restored = core.restorePhysicalFile(entry).getOrThrow()
        assertEquals(source.absolutePath, restored.absolutePath)
        assertEquals(4096L, restored.length())
        assertTrue(core.loadEntries().isEmpty())
    }

    @Test
    fun `trash refuses dangerous and missing and restore never overwrites`() {
        val core = OrganizerTrashCore(temp.newFolder("trash"))
        val system = core.trashPhysicalFile(
            File("/system/etc/hosts"), "b", audio("x")
        )
        assertTrue(system.isFailure)
        val missing = core.trashPhysicalFile(
            File(temp.root, "لا-يوجد.mp3"), "b", audio("y")
        )
        assertTrue(missing.isFailure)
        assertTrue(isDangerousPhysicalPath("/"))
        assertTrue(isDangerousPhysicalPath("/proc/self"))
        assertFalse(isDangerousPhysicalPath("/storage/emulated/0/Download"))

        // وجهة الاستعادة عادت مشغولة: فشل صريح وبقاء في السلة
        val dir = temp.newFolder("d")
        val source = File(dir, "a.mp3").apply { writeText("original") }
        val entry = core.trashPhysicalFile(
            source, "b", audio("a1", uri = "file://${source.absolutePath}")
        ).getOrThrow()
        File(dir, "a.mp3").writeText("new file")
        val restore = core.restorePhysicalFile(entry)
        assertTrue(restore.isFailure)
        assertEquals("new file", File(dir, "a.mp3").readText())
        assertEquals(1, core.loadEntries().size)
    }

    @Test
    fun `trash never overwrites an existing trash file`() {
        val core = OrganizerTrashCore(temp.newFolder("trash"))
        val dir1 = temp.newFolder("d1")
        val dir2 = temp.newFolder("d2")
        val first = File(dir1, "درس.mp3").apply { writeText("one") }
        val second = File(dir2, "درس.mp3").apply { writeText("two!!") }
        val e1 = core.trashPhysicalFile(first, "batch", audio("a1"))
            .getOrThrow()
        val e2 = core.trashPhysicalFile(second, "batch", audio("a2"))
            .getOrThrow()
        assertTrue(e1.trashPath != e2.trashPath)
        assertEquals("one", File(e1.trashPath).readText())
        assertEquals("two!!", File(e2.trashPath).readText())
    }

    // ---- نسخة/استعادة: كاملة وجزئية بصدق --------------------------

    @Test
    fun `backup round trips folders overrides and paths`() {
        val audios = listOf(audio("a1"), audio("a2"))
        val folders = listOf(folder("f1", "سمير مصطفى", listOf("a1", "a2")))
        val overrides = PersonOverrides(
            merges = mapOf("سمير" to "سمير مصطفى"),
            trackAssignments = mapOf("file:///x.mp3" to "سمير مصطفى"),
            rejectedSuggestions = setOf("k")
        )
        val backup = buildOrganizerPlanBackup(
            "b1", 123L, "قبل النقل", folders, overrides, audios
        )
        val decoded = decodeOrganizerPlanBackup(
            encodeOrganizerPlanBackup(backup)
        )
        assertNotNull(decoded)
        assertEquals(backup.folders, decoded!!.folders)
        assertEquals(backup.personOverrides, decoded.personOverrides)
        assertEquals(backup.itemPaths, decoded.itemPaths)
        assertNull(decodeOrganizerPlanBackup("ليس JSON"))
        assertNull(decodeOrganizerPlanBackup("{}"))
    }

    @Test
    fun `partial restore is reported honestly`() {
        val audios = listOf(audio("a1"), audio("a2", title = "المفقود"))
        val folders = listOf(folder("f1", "سمير مصطفى", listOf("a1", "a2")))
        val backup = buildOrganizerPlanBackup(
            "b1", 1L, "نسخة", folders, PersonOverrides(), audios
        )
        // a2 حُذف ملفه من المكتبة: الاستعادة جزئية مصرَّح بها
        val verification = verifyOrganizerRestore(
            backup, backup.folders, currentItemIds = setOf("a1")
        )
        assertFalse(verification.isComplete)
        assertEquals(listOf("a2"), verification.missingItems.map { it.itemId })
        assertTrue(verification.summaryArabic().contains("المفقود"))

        // مجلد لم يعد كما في النسخة: عدم مطابقة مصرَّح به
        val tampered = listOf(folder("f1", "سمير مصطفى", listOf("a1")))
        val mismatch = verifyOrganizerRestore(
            backup, tampered, setOf("a1", "a2")
        )
        assertEquals(listOf("سمير مصطفى"), mismatch.mismatchedFolderNames)
    }

    // ---- مكتبة كبيرة صوت+فيديو ------------------------------------

    @Test
    fun `large audio video library report and duplicates stay correct`() {
        val audios = (1..4000).map { i ->
            audio(
                "a$i",
                title = "محاضرة ${i % 500}",
                artist = if (i % 3 == 0) "سمير مصطفى" else "",
                durationMs = 300_000L + (i % 7) * 60_000L
            )
        }
        val videos = (1..2000).map { i ->
            video("v$i", title = "فيديو ${i % 300}")
        }
        val folders = listOf(
            folder(
                "f1", "سمير مصطفى",
                audios.filterIndexed { index, _ -> index % 3 == 0 }
                    .map { it.id }
            ),
            folder("f2", "فارغ", emptyList()),
            folder("f3", "حالات واتساب", listOf("a1", "a2"))
        )
        val entries = (audios + videos).mapIndexed { index, item ->
            DuplicateEntry(
                item = item,
                sizeBytes = 1_000_000L + index,
                // كل 1000 عنصر نسخة مكررة مؤكدة من سابقه
                contentHash = if (index % 1000 == 999) {
                    "hash-${index - 1}"
                } else {
                    "hash-$index"
                }
            )
        }
        val started = System.currentTimeMillis()
        val groups = findDuplicateGroups(entries)
        val report = buildFixAllReport(folders, audios, videos, groups)
        val outcome = applyFixAllPlan(
            folders, report, FixAllSelection(),
            validItemIds = (audios + videos).map { it.id }.toSet()
        )
        val elapsed = System.currentTimeMillis() - started

        assertEquals(
            6,
            groups.count { it.tier == DuplicateTier.CONFIRMED }
        )
        assertEquals(1, report.emptyFolders.size)
        assertEquals(1, report.nonPersonFolders.size)
        assertTrue(report.unclassifiedAudioCount > 0)
        assertNull(outcome.foldersAfter.firstOrNull { it.id == "f2" })
        assertTrue("الفحص بطيء: ${elapsed}ms", elapsed < 10_000L)
    }
}
