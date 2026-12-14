package com.example.media

import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 30 (حزمة D) — مكتبة/مسح/حالات واتساب/نسخ
 * احتياطي: صيد أخطاء حقيقي بأدلة، وفصل صوت/فيديو
 * صارم، وقياس أداء بحث/فرز في ملف القياس المرافق.
 */
class ContinuousRound30dTest {

    private fun item(id: String) = MediaItemData(
        id = id,
        title = "مقطع $id",
        artistOrDesc = "",
        mediaUri = "content://tree/$id",
        artworkUri = "",
        durationMs = 1000L,
        mediaType = MediaType.AUDIO
    )

    private val treeUri =
        "content://com.android.externalstorage.documents" +
            "/tree/primary%3AMusic"

    // ---- مزامنة مجلد أُفرغ تماماً ----

    @Test
    fun `complete empty rescan empties the folder playlist`() {
        // حذف كل ملفات المجلد: مسح مكتمل فارغ يجب أن
        // يُزامَن كحذف أي ملف — كان الحارس القديم يُبقي
        // العناصر الميتة للأبد لأن علم الاكتمال لم يكن
        // يصل قرار الاستيراد أصلاً.
        val existing = Playlist(
            id = "pl-1",
            name = "مجلد: الموسيقى",
            description = "2 ملفات وسائط متزامنة",
            items = listOf(item("a"), item("b")),
            checkpoint = null,
            sourceTreeUri = treeUri
        )
        val result = resolveFolderPlaylistImport(
            playlists = listOf(existing),
            treeUriString = treeUri,
            folderName = "الموسيقى",
            items = emptyList(),
            scanComplete = true
        )
        assertTrue(result is FolderPlaylistImport.Reused)
        val reused =
            (result as FolderPlaylistImport.Reused).playlist
        assertEquals("pl-1", reused.id)
        assertTrue(reused.items.isEmpty())
        assertEquals(
            "0 ملفات وسائط متزامنة", reused.description
        )
    }

    @Test
    fun `incomplete empty rescan still keeps existing items`() {
        // فشل قراءة/سحب منح = مسح جزئي فارغ: الحارس
        // باقٍ فلا يمسح فشلٌ قائمةً قائمة.
        val existing = Playlist(
            id = "pl-1",
            name = "مجلد: الموسيقى",
            description = "2 ملفات وسائط متزامنة",
            items = listOf(item("a"), item("b")),
            checkpoint = null,
            sourceTreeUri = treeUri
        )
        val result = resolveFolderPlaylistImport(
            playlists = listOf(existing),
            treeUriString = treeUri,
            folderName = "الموسيقى",
            items = emptyList(),
            scanComplete = false
        )
        val reused =
            (result as FolderPlaylistImport.Reused).playlist
        assertEquals(
            listOf("a", "b"), reused.items.map { it.id }
        )
    }

    // ---- قصّ مسح كاذب لمجلد مزار ----

    @Test
    fun `folder reached beyond depth but visited shallow is not truncated`() {
        fun dir(id: String) = FolderDocEntry(
            id, id, "vnd.android.document/directory", true
        )
        fun file(id: String) = FolderDocEntry(
            id, "$id.mp3", "audio/mpeg", false
        )
        // «shared» يظهر أولاً وراء حد العمق (طريق طويل)
        // ثم من الجذر مباشرة (اختصار مزوّد): محتواه
        // يُجمع كاملاً فلا قصّ يُعلَن.
        val tree = mapOf(
            "root" to listOf(dir("a"), dir("shared")),
            "a" to listOf(dir("b")),
            "b" to listOf(dir("shared")),
            "shared" to listOf(file("f1"))
        )
        var truncated = false
        val found = collectFolderMediaDocs(
            "root", maxDepth = 2,
            onTruncated = { truncated = true }
        ) { tree[it].orEmpty() }
        assertEquals(listOf("f1"), found.map { it.docId })
        assertFalse(truncated)

        // وبلا الطريق القصير يبقى القصّ معلناً كما كان.
        truncated = false
        val deepOnly = mapOf(
            "root" to listOf(dir("a")),
            "a" to listOf(dir("b")),
            "b" to listOf(dir("shared")),
            "shared" to listOf(file("f1"))
        )
        val foundDeep = collectFolderMediaDocs(
            "root", maxDepth = 2,
            onTruncated = { truncated = true }
        ) { deepOnly[it].orEmpty() }
        assertTrue(foundDeep.isEmpty())
        assertTrue(truncated)
    }

    // ---- تصدير SAF: استعادة السابق تُتحقق ----

    @Test
    fun `saf export rollback silently truncated is at risk not restored`() {
        // مزوّد يقصّ كل كتابة صامتاً للنصف: الكتابة
        // الجديدة تُكشف بالقراءة الراجعة، وكتابة
        // الاستعادة تُقصّ أيضاً — كان يُعلَن «السابق
        // بقي كما كان» وهو نصف سابق.
        val previous = "previous-complete-backup".toByteArray()
        var content = previous.copyOf()
        val dir = java.nio.file.Files
            .createTempDirectory("saf30d").toFile()
        try {
            val result = atomicSafWrite(
                newBytes = "brand-new-backup-content".toByteArray(),
                stagingDir = dir,
                maxPreserveBytes = 1024L * 1024,
                openInput = { ByteArrayInputStream(content) },
                openOutput = {
                    object : OutputStream() {
                        private val sink =
                            java.io.ByteArrayOutputStream()
                        override fun write(b: Int) {
                            sink.write(b)
                        }
                        override fun write(
                            b: ByteArray, off: Int, len: Int
                        ) {
                            sink.write(b, off, len)
                        }
                        override fun close() {
                            val bytes = sink.toByteArray()
                            content = bytes.copyOf(bytes.size / 2)
                        }
                    }
                },
                deleteTarget = { false }
            )
            assertEquals(
                SafExportOutcome.FAILED_PREVIOUS_AT_RISK,
                result.outcome
            )
            assertFalse(result.succeeded)
            // المحتوى فعلاً نصف السابق — الخطر حقيقي.
            assertEquals(previous.size / 2, content.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `saf export rollback verified still reports restored`() {
        // قصّ الكتابة الأولى فقط: الاستعادة كاملة
        // وتُتحقق بالبصمة فتُعلَن مستعادة كما كان.
        val previous = "previous-complete-backup".toByteArray()
        var content = previous.copyOf()
        var firstOpen = true
        val dir = java.nio.file.Files
            .createTempDirectory("saf30d").toFile()
        try {
            val result = atomicSafWrite(
                newBytes = "brand-new-backup-content".toByteArray(),
                stagingDir = dir,
                maxPreserveBytes = 1024L * 1024,
                openInput = { ByteArrayInputStream(content) },
                openOutput = {
                    val truncate = firstOpen
                    firstOpen = false
                    object : OutputStream() {
                        private val sink =
                            java.io.ByteArrayOutputStream()
                        override fun write(b: Int) {
                            sink.write(b)
                        }
                        override fun write(
                            b: ByteArray, off: Int, len: Int
                        ) {
                            sink.write(b, off, len)
                        }
                        override fun close() {
                            val bytes = sink.toByteArray()
                            content = if (truncate) {
                                bytes.copyOf(bytes.size / 2)
                            } else {
                                bytes
                            }
                        }
                    }
                },
                deleteTarget = { false }
            )
            assertEquals(
                SafExportOutcome.FAILED_PREVIOUS_RESTORED,
                result.outcome
            )
            assertArrayEquals(previous, content)
        } finally {
            dir.deleteRecursively()
        }
    }

    // ---- حالات واتساب: جزئي معلن وهوية متسامحة ----

    private fun status(
        name: String,
        size: Long,
        modified: Long,
        kind: WhatsAppStatusKind = WhatsAppStatusKind.VIDEO,
        uri: String = "content://wa/$name"
    ) = WhatsAppStatusItem(
        uri = uri, name = name, kind = kind,
        sizeBytes = size, modifiedMs = modified
    )

    @Test
    fun `whatsapp partial candidate failure is announced not swallowed`() {
        val items = listOf(status("a.mp4", 100L, 1000L))
        val ready = whatsAppStatusStateFor(
            grantedTreeCount = 1,
            failedTreeCount = 0,
            grantedLabels = listOf("واتساب أعمال"),
            items = items,
            partialFailedTreeCount = 1
        )
        assertTrue(ready is WhatsAppStatusState.Ready)
        assertEquals(
            1,
            (ready as WhatsAppStatusState.Ready).failedFolderCount
        )
        // جزئي بلا حالات: فارغ معلن لا فشل كلي كاذب.
        val empty = whatsAppStatusStateFor(
            grantedTreeCount = 1,
            failedTreeCount = 0,
            grantedLabels = listOf("واتساب أعمال"),
            items = emptyList(),
            partialFailedTreeCount = 1
        )
        assertTrue(empty is WhatsAppStatusState.Empty)
        assertEquals(
            1,
            (empty as WhatsAppStatusState.Empty).failedFolderCount
        )
    }

    @Test
    fun `whatsapp same status with unknown size dedupes keeping richer`() {
        // SAF بلا حجم + قراءة مباشرة بالحجم: حالة
        // واحدة لا مكررة، والنسخة الأغنى تبقى.
        val saf = status("a.mp4", -1L, 1000L)
        val direct = status(
            "a.mp4", 5000L, 1000L, uri = "file:///wa/a.mp4"
        )
        val other = status("a.mp4", 7000L, 2000L)
        val deduped = dedupeWhatsAppStatuses(
            listOf(saf, direct, other)
        )
        assertEquals(2, deduped.size)
        assertEquals(5000L, deduped[0].sizeBytes)
        assertEquals(7000L, deduped[1].sizeBytes)
    }

    @Test
    fun `whatsapp saved key with unknown field still marks saved`() {
        // حُفظت من قراءة بلا حجم؛ قراءة اليوم بالحجم:
        // علامة «محفوظة» تبقى فلا نسخ مكرر.
        val item = status("a.mp4", 5000L, 1000L)
        assertTrue(
            isWhatsAppStatusSaved(
                item, setOf("a.mp4|-1|1000"), emptySet()
            )
        )
        // حجم معروف مختلف ووقت مختلف: حالة أخرى.
        assertFalse(
            isWhatsAppStatusSaved(
                item, setOf("a.mp4|7000|2000"), emptySet()
            )
        )
        // خطة الحفظ تستبعدها كمحفوظة أصلاً.
        val plan = planWhatsAppStatusSave(
            listOf(item), setOf("a.mp4|-1|1000"), emptySet()
        )
        assertTrue(plan.toSave.isEmpty())
        assertEquals(1, plan.alreadySaved.size)
    }

    @Test
    fun `whatsapp copy to file deletes partial on mid-copy failure`() {
        val dir = java.nio.file.Files
            .createTempDirectory("wa30d").toFile()
        try {
            val dest = File(dir, "status.mp4")
            val dying = object : InputStream() {
                private var sent = false
                override fun read(): Int = throw IOException("gone")
                override fun read(
                    b: ByteArray, off: Int, len: Int
                ): Int {
                    if (!sent) {
                        sent = true
                        b[off] = 1
                        return 1
                    }
                    throw IOException("status expired mid-copy")
                }
            }
            assertFalse(
                copyWhatsAppStatusToFile(dest, dying, 1000L)
            )
            // لا ملف ناقص يبدو محفوظاً في التنزيلات.
            assertFalse(dest.exists())

            val okDest = File(dir, "ok.mp4")
            assertTrue(
                copyWhatsAppStatusToFile(
                    okDest,
                    ByteArrayInputStream(ByteArray(1000) { 3 }),
                    1000L
                )
            )
            assertEquals(1000L, okDest.length())
        } finally {
            dir.deleteRecursively()
        }
    }

    // ---- فصل صوت/فيديو صارم في مطابقة الاستيراد ----

    @Test
    fun `import resolve never matches opposite media type`() {
        val audioInLibrary = item("lib-audio").copy(
            mediaUri = "content://doc/clip.mp4",
            mediaType = MediaType.AUDIO
        )
        val importedVideo = item("tree_new").copy(
            mediaUri = "content://doc/clip.mp4",
            mediaType = MediaType.VIDEO
        )
        val resolved = resolveImportedItems(
            listOf(audioInLibrary), listOf(importedVideo)
        ).single()
        // لا يأخذ معرّف عنصر الصوت: المعرّف لا يعيش
        // في قائمتي الصوت والفيديو معاً.
        assertEquals("tree_new", resolved.id)
        assertEquals(MediaType.VIDEO, resolved.mediaType)

        val importedAudio = item("tree_new2").copy(
            mediaUri = "content://doc/clip.mp4",
            mediaType = MediaType.AUDIO
        )
        assertEquals(
            "lib-audio",
            resolveImportedItems(
                listOf(audioInLibrary), listOf(importedAudio)
            ).single().id
        )
    }

    @Test
    fun `single file reimport target respects media type`() {
        val audio = item("lib-audio").copy(
            mediaUri = "file:///x/clip.mp4",
            mediaType = MediaType.AUDIO
        )
        assertNull(
            findSingleFileReimportTarget(
                listOf(audio), "file:///x/clip.mp4",
                mediaType = MediaType.VIDEO
            )
        )
        assertEquals(
            audio,
            findSingleFileReimportTarget(
                listOf(audio), "file:///x/clip.mp4",
                mediaType = MediaType.AUDIO
            )
        )
    }

    // ---- بحث/فرز: تكافؤ بعد تحسين الأداء ----

    @Test
    fun `search index char bucket matches brute force`() {
        val items = (0 until 2000).map { i ->
            item("id_$i").copy(
                title = "محاضرة ${i % 97} شرح باب ${i % 13}",
                artist = "شيخ ${i % 40}",
                album = "سلسلة ${i % 50}",
                folderPath = "Download/شيخ ${i % 40}/"
            )
        }
        val index = LibrarySearchIndex(items)
        for (query in listOf(
            "محاضرة", "شيخ 7", "شرح سلسلة", "غيرموجود",
            "محاضرة 42 باب", "باب 3 شيخ"
        )) {
            val tokens = librarySearchTokens(query)
            val expected = items.filter {
                matchesLibrarySearch(it, tokens)
            }
            assertEquals(
                query, expected.map { it.id },
                index.filter(tokens).map { it.id }
            )
        }
    }

    @Test
    fun `sort memo keeps exact order for repeated fields`() {
        val items = (0 until 500).map { i ->
            item("id_$i").copy(
                title = "عنوان ${500 - i}",
                artist = "شيخ ${i % 7}",
                album = "سلسلة ${i % 5}",
                trackNumber = (i % 9) + 1,
                folderPath = "Download//مجلد ${i % 11}/"
            )
        }
        for (sort in LibrarySort.entries) {
            for (ascending in listOf(true, false)) {
                val first = sortLibraryItems(items, sort, ascending)
                val second =
                    sortLibraryItems(items, sort, ascending)
                assertEquals(
                    "$sort/$ascending",
                    first.map { it.id }, second.map { it.id }
                )
                assertEquals(items.size, first.size)
                assertEquals(
                    items.map { it.id }.toSet(),
                    first.map { it.id }.toSet()
                )
            }
        }
        // داخل مجلد واحد بالعنوان، والمجلدات بترتيبها.
        val byFolder = sortLibraryItems(items, LibrarySort.FOLDER)
        val folders = byFolder.map {
            it.folderPath.replace("//", "/").trim('/')
        }
        // كل مجلد كتلة واحدة متصلة لا متناثرة.
        assertEquals(
            folders.distinct().size,
            folders.zipWithNext().count { (a, b) -> a != b } + 1
        )
    }
}
