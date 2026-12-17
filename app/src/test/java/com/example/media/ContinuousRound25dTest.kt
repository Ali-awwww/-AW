package com.example.media

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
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
 * الجولة 25 (حزمة D) — المكتبة والأداء وحالات واتساب
 * والمجلدات: كتابة تصدير SAF ذرية المعنى، صيد أخطاء
 * مسح/مزامنة/مجلد هرمي/حالات واتساب، وأداء مكافئ.
 */
class ContinuousRound25dTest {

    // ---- تصدير SAF الذري ----

    /** هدف SAF وهمي: فتح الكتابة يقصّ، كـ"wt". */
    private class FakeSafTarget(
        initial: ByteArray,
        /** فشل الكتابة بعد هذا العدد من البايتات. */
        var failWriteAfterBytes: Int = -1,
        /** قصّ صامت: الكتابة «تنجح» لكن تخزّن نصفها. */
        var silentlyTruncate: Boolean = false,
        var readFails: Boolean = false,
        var openOutputFails: Boolean = false
    ) {
        var content: ByteArray = initial
        var deleted = false
        var writeOpens = 0

        fun openInput(): InputStream? {
            if (readFails) throw IOException("no read grant")
            return ByteArrayInputStream(content)
        }

        fun openOutput(): OutputStream? {
            if (openOutputFails) throw IOException("provider down")
            writeOpens++
            // "wt": القصّ عند الفتح.
            content = ByteArray(0)
            val sink = ByteArrayOutputStream()
            var written = 0
            return object : OutputStream() {
                override fun write(b: Int) {
                    write(byteArrayOf(b.toByte()), 0, 1)
                }

                override fun write(b: ByteArray, off: Int, len: Int) {
                    if (failWriteAfterBytes >= 0 &&
                        written + len > failWriteAfterBytes
                    ) {
                        val allowed = failWriteAfterBytes - written
                        if (allowed > 0) {
                            sink.write(b, off, allowed)
                            written += allowed
                        }
                        content = sink.toByteArray()
                        throw IOException("disk full mid-write")
                    }
                    sink.write(b, off, len)
                    written += len
                }

                override fun close() {
                    val bytes = sink.toByteArray()
                    content = if (silentlyTruncate) {
                        bytes.copyOf(bytes.size / 2)
                    } else {
                        bytes
                    }
                }
            }
        }

        fun delete(): Boolean {
            deleted = true
            content = ByteArray(0)
            return true
        }
    }

    private fun stagingDir(): File =
        java.nio.file.Files.createTempDirectory("saf25d").toFile()

    private fun export(
        target: FakeSafTarget,
        newBytes: ByteArray,
        maxPreserveBytes: Long = 1024L * 1024
    ): SafExportResult {
        val dir = stagingDir()
        try {
            return atomicSafWrite(
                newBytes = newBytes,
                stagingDir = dir,
                maxPreserveBytes = maxPreserveBytes,
                openInput = { target.openInput() },
                openOutput = { target.openOutput() },
                deleteTarget = { target.delete() }
            )
        } finally {
            // لا بقايا تجميع بعد أي نتيجة.
            assertEquals(
                emptyList<String>(),
                dir.listFiles().orEmpty().map { it.name }
            )
            dir.delete()
        }
    }

    @Test
    fun `saf export overwrites previous and verifies by readback`() {
        val target = FakeSafTarget("old-backup".toByteArray())
        val result = export(target, "new-backup-json".toByteArray())
        assertEquals(SafExportOutcome.WRITTEN_VERIFIED, result.outcome)
        assertArrayEquals(
            "new-backup-json".toByteArray(), target.content
        )
    }

    @Test
    fun `saf export to fresh empty file verifies`() {
        val target = FakeSafTarget(ByteArray(0))
        val result = export(target, "fresh".toByteArray())
        assertEquals(SafExportOutcome.WRITTEN_VERIFIED, result.outcome)
        assertArrayEquals("fresh".toByteArray(), target.content)
    }

    @Test
    fun `mid-write failure restores previous backup intact`() {
        val previous = "previous-complete-backup".toByteArray()
        val target = FakeSafTarget(
            previous, failWriteAfterBytes = 5
        )
        val result = export(
            target, "brand-new-backup-content".toByteArray()
        )
        // الاستعادة نفسها كتابة ثانية — حدّ الفشل كان
        // للكتابة الأولى فقط في هذا السيناريو الواقعي
        // (انقطاع عابر)، فأعد المحاكاة بلا حدّ عندها:
        // هنا الفشل دائم فالنتيجة خطر معلن لا صامت.
        assertEquals(
            SafExportOutcome.FAILED_PREVIOUS_AT_RISK, result.outcome
        )
        assertFalse(result.succeeded)
    }

    @Test
    fun `transient mid-write failure restores previous exactly`() {
        val previous = "previous-complete-backup".toByteArray()
        val target = FakeSafTarget(previous)
        var firstOpen = true
        val dir = stagingDir()
        try {
            val result = atomicSafWrite(
                newBytes = "brand-new-backup-content".toByteArray(),
                stagingDir = dir,
                maxPreserveBytes = 1024L * 1024,
                openInput = { target.openInput() },
                openOutput = {
                    if (firstOpen) {
                        firstOpen = false
                        target.failWriteAfterBytes = 5
                    } else {
                        target.failWriteAfterBytes = -1
                    }
                    target.openOutput()
                },
                deleteTarget = { target.delete() }
            )
            assertEquals(
                SafExportOutcome.FAILED_PREVIOUS_RESTORED,
                result.outcome
            )
            assertArrayEquals(previous, target.content)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `silent truncation is caught by readback and rolled back`() {
        val previous = "previous-complete-backup".toByteArray()
        val target = FakeSafTarget(previous)
        var firstOpen = true
        val dir = stagingDir()
        try {
            val result = atomicSafWrite(
                newBytes = "brand-new-backup-content".toByteArray(),
                stagingDir = dir,
                maxPreserveBytes = 1024L * 1024,
                openInput = { target.openInput() },
                openOutput = {
                    target.silentlyTruncate = firstOpen
                    firstOpen = false
                    target.openOutput()
                },
                deleteTarget = { target.delete() }
            )
            assertEquals(
                SafExportOutcome.FAILED_PREVIOUS_RESTORED,
                result.outcome
            )
            assertArrayEquals(previous, target.content)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `unreadable target writes unverified not rolled back`() {
        val target = FakeSafTarget(
            "old".toByteArray(), readFails = true
        )
        val result = export(target, "new-content".toByteArray())
        assertEquals(
            SafExportOutcome.WRITTEN_UNVERIFIED, result.outcome
        )
        assertTrue(result.succeeded)
        assertArrayEquals("new-content".toByteArray(), target.content)
    }

    @Test
    fun `oversized previous is not preserved and failure says at risk`() {
        val previous = ByteArray(2048) { 7 }
        val target = FakeSafTarget(previous)
        var firstOpen = true
        val dir = stagingDir()
        try {
            val result = atomicSafWrite(
                newBytes = "new".toByteArray(),
                stagingDir = dir,
                maxPreserveBytes = 1024,
                openInput = { target.openInput() },
                openOutput = {
                    if (firstOpen) {
                        firstOpen = false
                        target.failWriteAfterBytes = 1
                    }
                    target.openOutput()
                },
                deleteTarget = { target.delete() }
            )
            assertEquals(
                SafExportOutcome.FAILED_PREVIOUS_AT_RISK,
                result.outcome
            )
            // الناقص المتنكر حُذف بدل بقائه.
            assertTrue(target.deleted)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `provider down before truncation leaves previous untouched`() {
        val previous = "previous-complete-backup".toByteArray()
        val target = FakeSafTarget(
            previous, openOutputFails = true
        )
        val result = export(target, "new".toByteArray())
        // الجولة 34 (عيب كونان): فتح الكتابة فشل قبل
        // القصّ فالهدف لم يُمسّ والسابق باقٍ يقيناً —
        // النتيجة «بقي كما كان» لا خطر معلن، ولا
        // حذف ولا محاولة استعادة.
        assertEquals(
            SafExportOutcome.FAILED_PREVIOUS_RESTORED, result.outcome
        )
        assertFalse(target.deleted)
        assertArrayEquals(previous, target.content)
    }

    // ---- مسح مجلدات / مجلد هرمي ----

    private fun item(
        id: String,
        title: String = "عنوان $id",
        folderPath: String = "",
        mediaUri: String = "content://media/external/audio/media/$id",
        mediaType: MediaType = MediaType.AUDIO,
        trackNumber: Int = 0,
        album: String = "",
        artist: String = ""
    ) = MediaItemData(
        id = id,
        title = title,
        artistOrDesc = artist,
        mediaUri = mediaUri,
        artworkUri = "",
        mediaType = mediaType,
        album = album,
        artist = artist,
        trackNumber = trackNumber,
        folderPath = folderPath
    )

    @Test
    fun `folder scan announces subfolder failure as partial`() {
        val failures = mutableListOf<String>()
        val tree = mapOf(
            "root" to listOf(
                FolderDocEntry(
                    "sub", "فرعي",
                    "vnd.android.document/directory", true
                ),
                FolderDocEntry("f1", "واحد.mp3", "audio/mpeg", false)
            )
        )
        val found = collectFolderMediaDocs(
            "root",
            onFolderFailure = { failures.add(it) }
        ) { docId ->
            if (docId == "sub") throw IOException("grant revoked")
            tree[docId].orEmpty()
        }
        assertEquals(listOf("f1"), found.map { it.docId })
        assertEquals(listOf("sub"), failures)
    }

    @Test
    fun `folder scan skips trash and pending system files`() {
        val children = listOf(
            FolderDocEntry(
                "t", ".trashed-1712345678-درس.mp3",
                "audio/mpeg", false
            ),
            FolderDocEntry(
                "p", ".pending-1712345678-درس.mp3",
                "audio/mpeg", false
            ),
            FolderDocEntry("ok", "درس.mp3", "audio/mpeg", false)
        )
        val found = collectFolderMediaDocs("root") { children }
        assertEquals(listOf("ok"), found.map { it.docId })
        assertTrue(isSystemTrashOrPendingFileName(".TRASHED-1-x.mp3"))
        assertFalse(isSystemTrashOrPendingFileName("درس.mp3"))
    }

    @Test
    fun `relative storage folder is not stripped into another folder`() {
        // مجلد نسبي حقيقي اسمه storage/Music.
        assertEquals(
            listOf("storage", "Music"),
            folderSegmentsForItem(
                item("1", folderPath = "storage/Music/")
            )
        )
        // المطلق المتسرب ما زال يُقصّ لجذر التخزين.
        assertEquals(
            listOf("Music"),
            folderSegmentsForItem(
                item(
                    "2",
                    folderPath = "/storage/emulated/0/Music/"
                )
            )
        )
    }

    @Test
    fun `percent decoding keeps plus and emoji folder names`() {
        assertEquals(
            "/storage/emulated/0/دروس+جديدة/درس 1.mp3",
            extractMediaPath(
                "file:///storage/emulated/0/" +
                    "%D8%AF%D8%B1%D9%88%D8%B3+%D8%AC%D8%AF%D9%8A%D8%AF%D8%A9/" +
                    "%D8%AF%D8%B1%D8%B3%201.mp3"
            )
        )
        assertEquals(
            "/storage/emulated/0/Music/a+b.mp3",
            extractMediaPath(
                "content://com.android.externalstorage.documents/" +
                    "document/primary%3AMusic%2Fa+b.mp3"
            )
        )
        assertEquals(
            "/storage/emulated/0/Music/song.mp3",
            extractMediaPath(
                "file://localhost/storage/emulated/0/Music/song.mp3"
            )
        )
        // رمز تعبيري (خارج BMP) مع ترميز مئوي في المسار نفسه.
        val emojiFolder = folderSegmentsForItem(
            item(
                "3",
                mediaUri = "file:///storage/emulated/0/" +
                    "محاضرات\uD83C\uDFA7%20صوت/درس.mp3"
            )
        )
        assertEquals(
            listOf("محاضرات\uD83C\uDFA7 صوت"), emojiFolder
        )
    }

    @Test
    fun `natural compare matches old allocating implementation`() {
        // مرجع الأسلوب القديم حرفياً للمقارنة المكافئة.
        fun oldCompare(a: String, b: String): Int {
            fun digitValue(ch: Char): Int? = when (ch) {
                in '0'..'9' -> ch - '0'
                in '٠'..'٩' -> ch - '٠'
                in '۰'..'۹' -> ch - '۰'
                else -> null
            }
            var i = 0
            var j = 0
            while (i < a.length && j < b.length) {
                val da = digitValue(a[i])
                val db = digitValue(b[j])
                if (da != null && db != null) {
                    var endA = i
                    while (endA < a.length &&
                        digitValue(a[endA]) != null
                    ) endA++
                    var endB = j
                    while (endB < b.length &&
                        digitValue(b[endB]) != null
                    ) endB++
                    val numA = a.substring(i, endA)
                        .map { digitValue(it)!! }.joinToString("")
                        .trimStart('0')
                    val numB = b.substring(j, endB)
                        .map { digitValue(it)!! }.joinToString("")
                        .trimStart('0')
                    if (numA.length != numB.length) {
                        return numA.length.compareTo(numB.length)
                    }
                    val byNumber = numA.compareTo(numB)
                    if (byNumber != 0) return byNumber
                    i = endA
                    j = endB
                } else {
                    val byChar = a[i].lowercaseChar()
                        .compareTo(b[j].lowercaseChar())
                    if (byChar != 0) return byChar
                    i++
                    j++
                }
            }
            val byRemaining = (a.length - i).compareTo(b.length - j)
            return if (byRemaining != 0) byRemaining
            else a.compareTo(b)
        }
        val titles = listOf(
            "الدرس 2", "الدرس 10", "الدرس ٠٢", "الدرس 002",
            "الدرس 2 أ", "الدرس 2 ب", "حلقة ١٠٠", "حلقة 99",
            "a1b2", "a1b10", "a01b2", "بدون رقم", "الدرس",
            "الدرس 0", "الدرس 00", "الدرس 0001", "x9y", "x10y"
        )
        for (a in titles) {
            for (b in titles) {
                assertEquals(
                    "sign($a, $b)",
                    oldCompare(a, b).coerceIn(-1, 1),
                    naturalTitleCompare(a, b).coerceIn(-1, 1)
                )
            }
        }
        assertEquals(
            titles.sortedWith { x, y -> oldCompare(x, y) },
            titles.sortedWith { x, y -> naturalTitleCompare(x, y) }
        )
    }

    // ---- مسح MediaStore / مزامنة ----

    @Test
    fun `scan result announces failed kind query honestly`() {
        val text = mediaStoreScanResultText(
            MediaStoreScanState.Done(
                addedAudios = 0,
                addedVideos = 0,
                scannedTotal = 10,
                alreadyPresent = 10,
                rawScannedTotal = 10,
                audioQueryFailed = true
            )
        )
        assertTrue(text.contains("تعذّر استعلام الصوت"))
        assertFalse(text.contains("كل ما في الجهاز موجود"))
    }

    @Test
    fun `bogus album and item ids make no fake uris`() {
        val row = MediaStoreRow(
            mediaId = 5,
            displayName = "song.mp3",
            title = "song",
            artist = null,
            album = null,
            durationMs = 0,
            sizeBytes = 0,
            dateAddedSecs = 0,
            dataPath = null,
            mimeType = "audio/mpeg",
            mediaType = MediaType.AUDIO,
            albumId = 0L
        )
        assertEquals("", row.toMediaItem().artworkUri)
        assertNull(
            mediaStoreItemIdForContentUri(
                "content://media/external/audio/media/0"
            )
        )
        assertNull(
            mediaStoreItemIdForContentUri(
                "content://media/external/audio/media/-3"
            )
        )
    }

    @Test
    fun `exclusion matching is normalized on both paths`() {
        val exclusions = setOf("folder:Music/Ringtones/")
        assertTrue(
            isExcludedFolder("music/ringtones", exclusions)
        )
        assertTrue(
            PreparedExclusions(exclusions)
                .isExcluded("content://x", "Music/Ringtones/Sub/")
        )
        assertEquals(
            "Music/Ringtones",
            folderRelativePathOfMediaPath(
                "/storage/emulated/10/Music/Ringtones/song.mp3"
            )
        )
        assertEquals(
            "مقطع" to "a+b.mp3",
            describeExclusion(
                "track:content://x/document/primary%3AMusic%2Fa+b.mp3"
            )
        )
    }

    @Test
    fun `classify media trims mime and search ignores empty tokens`() {
        assertEquals(
            MediaType.AUDIO,
            classifyMedia("clip.mp4", " audio/mpeg; codecs=mp3")
        )
        assertEquals(
            MediaType.VIDEO,
            classifyMedia("song.mp3", "video/mp4")
        )
        val items = listOf(item("1"), item("2"))
        val index = LibrarySearchIndex(items)
        assertEquals(items, index.filter(listOf("")))
        assertEquals(items, index.filter(listOf("", "")))
    }

    @Test
    fun `negative track number sorts last in album`() {
        val tracks = listOf(
            item("neg", trackNumber = -2),
            item("one", trackNumber = 1),
            item("zero", trackNumber = 0),
            item("two", trackNumber = 2)
        )
        assertEquals(
            listOf("one", "two"),
            sortAlbumTracks(tracks).take(2).map { it.id }
        )
    }

    // ---- حالات واتساب ----

    private fun status(
        name: String,
        kind: WhatsAppStatusKind
    ) = WhatsAppStatusItem(
        uri = "content://x/$name",
        name = name,
        kind = kind,
        sizeBytes = 100,
        modifiedMs = 1000
    )

    @Test
    fun `whatsapp saved name and mime follow kind not stray extension`() {
        val video = status("حالة.jpg", WhatsAppStatusKind.VIDEO)
        assertEquals(
            "حالة.jpg.mp4", whatsAppStatusSaveFileName(video)
        )
        assertEquals("video/mp4", whatsAppStatusMimeType(video))
        val audio = status("صوت.mp4", WhatsAppStatusKind.AUDIO)
        assertEquals(
            "صوت.mp4.opus", whatsAppStatusSaveFileName(audio)
        )
        assertEquals("audio/ogg", whatsAppStatusMimeType(audio))
        val image = status("صورة.mp4", WhatsAppStatusKind.IMAGE)
        assertEquals(
            "صورة.mp4.jpg", whatsAppStatusSaveFileName(image)
        )
        assertEquals("image/jpeg", whatsAppStatusMimeType(image))
        // الصحيح يبقى كما هو.
        assertEquals(
            "VID-1.mp4",
            whatsAppStatusSaveFileName(
                status("VID-1.mp4", WhatsAppStatusKind.VIDEO)
            )
        )
    }

    @Test
    fun `whatsapp partial folder failure is announced not swallowed`() {
        val empty = whatsAppStatusStateFor(
            grantedTreeCount = 2,
            failedTreeCount = 1,
            grantedLabels = listOf("واتساب"),
            items = emptyList()
        )
        assertTrue(empty is WhatsAppStatusState.Empty)
        assertEquals(
            1,
            (empty as WhatsAppStatusState.Empty).failedFolderCount
        )
        val ready = whatsAppStatusStateFor(
            grantedTreeCount = 2,
            failedTreeCount = 1,
            grantedLabels = listOf("واتساب أعمال"),
            items = listOf(
                status("v.mp4", WhatsAppStatusKind.VIDEO)
            )
        )
        assertEquals(
            1,
            (ready as WhatsAppStatusState.Ready).failedFolderCount
        )
        val allFailed = whatsAppStatusStateFor(
            grantedTreeCount = 1,
            failedTreeCount = 1,
            grantedLabels = emptyList(),
            items = emptyList()
        )
        assertTrue(allFailed is WhatsAppStatusState.Failed)
    }

    @Test
    fun `whatsapp resume param clamps corrupt negatives`() {
        val decoded = decodeWhatsAppStatusParam(
            listOf(
                "content://x/1", "v.mp4", "VIDEO",
                "-99", "-5", "واتساب", "-7"
            ).joinToString("\u0002")
        )
        assertEquals(-1L, decoded?.sizeBytes)
        assertEquals(0L, decoded?.modifiedMs)
        assertEquals(0L, decoded?.durationMs)
    }
}
