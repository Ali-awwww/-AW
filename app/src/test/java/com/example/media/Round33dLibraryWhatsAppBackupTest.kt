package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * الجولة 33 (حزمة D) — مكتبة وواتساب ونسخ احتياطي:
 * مجلدات فارغة متداخلة وراء سقف المسح أو حد العمق
 * ليست قصّاً كاذباً يمنع مزامنة قائمة المجلد أبداً،
 * وحقل عناصر/نقطة استئناف قائمة تالف النوع يُعدّ
 * متخطّى في ملخص الاستعادة ولا يختفي صامتاً،
 * ومفاتيح واتساب المحفوظة المكررة لا تستهلك سقفها،
 * ودمجها عند الاستعادة مقصوص بالأحدث، وفشل نسخ
 * حالة منتصفه يُصنَّف بسببه الحقيقي، وفشل تسجيل
 * «محفوظة» يُقال في الملخص.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Round33dLibraryWhatsAppBackupTest {

    // --- مسح مجلد: فارغ متداخل وراء السقف/العمق ---

    private fun file(id: String) = FolderDocEntry(
        docId = id, name = "$id.mp3",
        mimeType = "audio/mpeg", isDirectory = false
    )

    private fun dir(id: String) = FolderDocEntry(
        docId = id, name = id,
        mimeType = "vnd.android.document/directory",
        isDirectory = true
    )

    private fun scan(
        tree: Map<String, List<FolderDocEntry>>,
        maxFiles: Int = MAX_FOLDER_SCAN_FILES,
        maxDepth: Int = MAX_FOLDER_SCAN_DEPTH,
        failures: MutableList<String> = mutableListOf()
    ): Pair<List<FolderDocEntry>, Boolean> {
        var truncated = false
        val found = collectFolderMediaDocs(
            rootDocId = "root",
            maxDepth = maxDepth,
            maxFiles = maxFiles,
            onFolderFailure = { failures += it },
            onTruncated = { truncated = true }
        ) { docId ->
            tree[docId] ?: throw IllegalStateException(
                "unreadable $docId"
            )
        }
        return found to truncated
    }

    @Test
    fun `cap before nested empty folders is not truncation`() {
        // الجولة 32 تحققت من مستوى واحد: مجلد فيه
        // مجلد فارغ وحده كان «ذا صلة» فيُعلن قصّاً
        // كاذباً ولا تُزامَن القائمة أبداً.
        val (found, truncated) = scan(
            mapOf(
                "root" to listOf(file("a"), dir("outer")),
                "outer" to listOf(dir("inner")),
                "inner" to emptyList()
            ),
            maxFiles = 1
        )
        assertEquals(1, found.size)
        assertFalse(truncated)
    }

    @Test
    fun `cap before nested media still truncates`() {
        val (found, truncated) = scan(
            mapOf(
                "root" to listOf(file("a"), dir("outer")),
                "outer" to listOf(dir("inner")),
                "inner" to listOf(file("b"))
            ),
            maxFiles = 1
        )
        assertEquals(1, found.size)
        assertTrue(truncated)
    }

    @Test
    fun `empty folders beyond depth are not truncation`() {
        val (found, truncated) = scan(
            mapOf(
                "root" to listOf(dir("d1")),
                "d1" to listOf(dir("d2")),
                "d2" to listOf(dir("d3")),
                "d3" to emptyList()
            ),
            maxDepth = 1
        )
        assertEquals(0, found.size)
        assertFalse(truncated)
    }

    @Test
    fun `media beyond depth still truncates`() {
        val (found, truncated) = scan(
            mapOf(
                "root" to listOf(dir("d1")),
                "d1" to listOf(dir("d2")),
                "d2" to listOf(file("deep"))
            ),
            maxDepth = 1
        )
        assertEquals(0, found.size)
        assertTrue(truncated)
    }

    @Test
    fun `unreadable folder beyond cap is partial not complete`() {
        val failures = mutableListOf<String>()
        val (found, truncated) = scan(
            mapOf(
                "root" to listOf(file("a"), dir("outer")),
                "outer" to listOf(dir("broken"))
                // "broken" غائب: قراءته ترمي.
            ),
            maxFiles = 1,
            failures = failures
        )
        assertEquals(1, found.size)
        assertTrue(truncated)
        assertEquals(listOf("broken"), failures)
    }

    // --- قائمة تشغيل: حقل تالف النوع يُعدّ ---

    @Test
    fun `playlist items of wrong type counted as skipped`() {
        val raw = """[{"id":"p1","name":"L","description":"","items":"garbage","sourceTreeUri":""}]"""
        val (playlists, skipped) = parsePlaylistJsonArray(raw)
        assertEquals(1, playlists.size)
        assertEquals(0, playlists.first().items.size)
        assertEquals(1, skipped)
    }

    @Test
    fun `playlist checkpoint of wrong type counted as skipped`() {
        val raw = """[{"id":"p1","name":"L","description":"","items":[],"checkpoint":42,"sourceTreeUri":""}]"""
        val (playlists, skipped) = parsePlaylistJsonArray(raw)
        assertEquals(1, playlists.size)
        assertEquals(null, playlists.first().checkpoint)
        assertEquals(1, skipped)
    }

    @Test
    fun `playlist without items field counted as skipped`() {
        // كل نسخنا يكتب items دائماً؛ غيابها فساد
        // يُعدّ لا قائمة فارغة بريئة.
        val raw = """[{"id":"p1","name":"L","description":"","sourceTreeUri":""}]"""
        val (playlists, skipped) = parsePlaylistJsonArray(raw)
        assertEquals(1, playlists.size)
        assertEquals(1, skipped)
    }

    // --- مفاتيح محفوظة: تكرار وسقف بالأحدث ---

    @Test
    fun `duplicate saved keys do not consume the cap`() {
        val dup = "a.mp4|100|1700000000000"
        val other = "b.mp4|200|1700000001000"
        val clean = AppBackup.sanitizeWhatsAppSavedKeys(
            listOf(dup, dup, dup, other), maxKeys = 2
        )
        assertEquals(setOf(dup, other), clean)
    }

    @Test
    fun `saved keys cap keeps newest and uri keys`() {
        val old = "old.mp4|1|1000"
        val mid = "mid.mp4|1|2000"
        val new = "new.mp4|1|3000"
        val uri = "uri|content://tree/doc/1"
        val capped = AppBackup.capWhatsAppSavedKeys(
            setOf(old, mid, new, uri), maxKeys = 3
        )
        assertEquals(setOf(uri, new, mid), capped)
    }

    // --- تصنيف فشل نسخ حالة وملخصه ---

    @Test
    fun `copy failure classified by cause anywhere`() {
        assertEquals(
            WhatsAppCopyFailure.GRANT,
            classifyWhatsAppCopyFailure(SecurityException())
        )
        assertEquals(
            WhatsAppCopyFailure.GONE,
            classifyWhatsAppCopyFailure(
                IOException("wrap", FileNotFoundException())
            )
        )
        assertEquals(
            WhatsAppCopyFailure.OTHER,
            classifyWhatsAppCopyFailure(IOException("disk"))
        )
    }

    @Test
    fun `save notice says failed saved-record honestly`() {
        val notice = whatsAppStatusSaveNotice(
            saved = 1, savedToLibrary = 1, alreadySaved = 0,
            failedGone = 0, failedOther = 0, failedRecord = 1
        )
        assertTrue(notice.contains("علامة «محفوظة»"))
    }

    // --- غلاف لم يُجهّز يُسقَط ويُعدّ ---

    @Test
    fun `manual artwork not staged is dropped`() {
        val dir = createTempDir("r33d-artwork")
        try {
            val item = MediaItemData(
                id = "x1", title = "T", artistOrDesc = "A",
                mediaUri = "content://media/external/audio/media/1",
                artworkUri = "file:///old/manual_x1.jpg",
                durationMs = 1000, mediaType = MediaType.AUDIO,
                category = "General", isLocal = true
            )
            val result = AppBackup.rewriteItemForRestore(
                item = item,
                artworkCacheDirPath = dir.absolutePath,
                manualArtworkDirPath = dir.absolutePath,
                subtitleDirPath = dir.absolutePath,
                availableManualArtwork = emptySet(),
                availableSubtitles = emptySet()
            )
            assertTrue(result.droppedManualArtwork)
            assertEquals("", result.item.artworkUri)
        } finally {
            dir.deleteRecursively()
        }
    }
}
