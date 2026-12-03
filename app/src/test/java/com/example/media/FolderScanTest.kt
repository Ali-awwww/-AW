package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اختبارات مسح المجلدات (البندان 81 و82). اختبار JVM عادٍ: المنطق
 * في FolderScan.kt خالٍ من Android، والشجرة تُبنى كخريطة وهمية.
 */
class FolderScanTest {

    private fun file(docId: String, name: String, mimeType: String = "") =
        FolderDocEntry(docId, name, mimeType, isDirectory = false)

    private fun dir(docId: String, name: String) =
        FolderDocEntry(docId, name, "vnd.android.document/directory", isDirectory = true)

    // --- البند 82: الصيغ السبع الجديدة مقبولة ---

    @Test
    fun `new audio formats are accepted by extension`() {
        assertEquals(MediaType.AUDIO, classifyFolderMedia("song.opus", ""))
        assertEquals(MediaType.AUDIO, classifyFolderMedia("song.mka", ""))
        assertEquals(MediaType.AUDIO, classifyFolderMedia("song.wma", ""))
        assertEquals(MediaType.AUDIO, classifyFolderMedia("song.aiff", ""))
    }

    @Test
    fun `new video formats are accepted by extension`() {
        assertEquals(MediaType.VIDEO, classifyFolderMedia("clip.avi", ""))
        assertEquals(MediaType.VIDEO, classifyFolderMedia("clip.flv", ""))
        assertEquals(MediaType.VIDEO, classifyFolderMedia("clip.3gp", ""))
    }

    @Test
    fun `old formats still accepted`() {
        assertEquals(MediaType.AUDIO, classifyFolderMedia("a.mp3", ""))
        assertEquals(MediaType.AUDIO, classifyFolderMedia("a.m4a", ""))
        assertEquals(MediaType.AUDIO, classifyFolderMedia("a.wav", ""))
        assertEquals(MediaType.AUDIO, classifyFolderMedia("a.aac", ""))
        assertEquals(MediaType.AUDIO, classifyFolderMedia("a.flac", ""))
        assertEquals(MediaType.AUDIO, classifyFolderMedia("a.ogg", ""))
        assertEquals(MediaType.VIDEO, classifyFolderMedia("v.mp4", ""))
        assertEquals(MediaType.VIDEO, classifyFolderMedia("v.mkv", ""))
        assertEquals(MediaType.VIDEO, classifyFolderMedia("v.mov", ""))
        assertEquals(MediaType.VIDEO, classifyFolderMedia("v.webm", ""))
    }

    @Test
    fun `extension match is case-insensitive and mime type wins`() {
        assertEquals(MediaType.AUDIO, classifyFolderMedia("SONG.OPUS", ""))
        assertEquals(MediaType.VIDEO, classifyFolderMedia("CLIP.AVI", ""))
        // نوع MIME أدق: ملف بلا امتداد معروف يُصنَّف بنوعه.
        assertEquals(MediaType.AUDIO, classifyFolderMedia("mystery.bin", "audio/mpeg"))
        assertEquals(MediaType.VIDEO, classifyFolderMedia("mystery.bin", "video/mp4"))
        // نوع عام + امتداد معروف: الامتداد يحسم.
        assertEquals(MediaType.AUDIO, classifyFolderMedia("song.wma", "application/octet-stream"))
    }

    @Test
    fun `non-media files are rejected`() {
        assertNull(classifyFolderMedia("photo.jpg", "image/jpeg"))
        assertNull(classifyFolderMedia("notes.txt", ""))
        assertNull(classifyFolderMedia("noextension", ""))
        assertNull(classifyFolderMedia(".nomedia", ""))
    }

    // --- البند 81: المسح المتكرّر ---

    @Test
    fun `three level artist album track tree is fully collected`() {
        val tree = mapOf(
            "root" to listOf(dir("artist", "Artist"), file("root-song", "loose.mp3")),
            "artist" to listOf(dir("album", "Album")),
            "album" to listOf(
                file("t1", "track01.mp3"),
                file("t2", "track02.flac"),
                file("t3", "track03.opus")
            )
        )
        val found = collectFolderMediaDocs("root") { tree[it] ?: emptyList() }
        assertEquals(
            setOf("loose.mp3", "track01.mp3", "track02.flac", "track03.opus"),
            found.map { it.name }.toSet()
        )
    }

    @Test
    fun `depth limit stops descent beyond five levels`() {
        assertEquals(5, MAX_FOLDER_SCAN_DEPTH)
        // سلسلة: root -> L1 -> L2 -> L3 -> L4 -> L5 -> L6 (ملف في كل مستوى).
        val tree = mutableMapOf<String, List<FolderDocEntry>>()
        var parent = "root"
        for (level in 1..6) {
            val childDir = "L$level"
            tree[parent] = listOf(dir(childDir, "L$level"), file("f$level", "song$level.mp3"))
            parent = childDir
        }
        tree[parent] = listOf(file("f7", "song7.mp3"))
        val found = collectFolderMediaDocs("root") { tree[it] ?: emptyList() }
        val names = found.map { it.name }.toSet()
        // ملفات المستويات 0..5 تُجمَع (ملف L5 داخل مجلد L5 على عمق 5)،
        // أما مجلد L6 (عمق 6) فلا يُنزَل إليه.
        assertTrue(names.contains("song1.mp3"))
        assertTrue(names.contains("song5.mp3"))
        assertTrue(names.contains("song6.mp3"))
        assertTrue(!names.contains("song7.mp3"))
    }

    @Test
    fun `file cap bounds runaway scans`() {
        assertEquals(5000, MAX_FOLDER_SCAN_FILES)
        val many = (1..10).map { file("f$it", "song$it.mp3") }
        val found = collectFolderMediaDocs("root", maxFiles = 3) { many }
        assertEquals(3, found.size)
    }

    @Test
    fun `hidden folders are skipped but visible siblings are collected`() {
        val tree = mapOf(
            "root" to listOf(
                dir("hidden", ".thumbnails"),
                dir("visible", "Album"),
                file("top", "top.mp3")
            ),
            "hidden" to listOf(file("h1", "secret.mp3")),
            "visible" to listOf(file("v1", "track.mp3"))
        )
        val found = collectFolderMediaDocs("root") { tree[it] ?: emptyList() }
        assertEquals(setOf("top.mp3", "track.mp3"), found.map { it.name }.toSet())
    }

    @Test
    fun `error in one branch does not stop the rest of the scan`() {
        val tree = mapOf(
            "root" to listOf(dir("bad", "Bad"), dir("good", "Good")),
            "good" to listOf(file("g1", "track.mp3"))
        )
        val found = collectFolderMediaDocs("root") { parent ->
            if (parent == "bad") throw SecurityException("denied")
            tree[parent] ?: emptyList()
        }
        assertEquals(listOf("track.mp3"), found.map { it.name })
    }

    @Test
    fun `empty folder yields no files`() {
        val found = collectFolderMediaDocs("root") { emptyList() }
        assertTrue(found.isEmpty())
    }

    // --- البند 5: الاسم نفسه في مجلدين مختلفين ملفّان مختلفان ---

    @Test
    fun `same file name in different folders keeps both`() {
        val tree = mapOf(
            "root" to listOf(dir("a", "Album A"), dir("b", "Album B")),
            "a" to listOf(file("a1", "song.mp3")),
            "b" to listOf(file("b1", "song.mp3"))
        )
        val found = collectFolderMediaDocs("root") { tree[it] ?: emptyList() }
        assertEquals(2, found.size)
        assertEquals(listOf("a1", "b1"), found.map { it.docId })
        // ملاحظة صادقة: هذا يثبّت الدرز النقي (collectFolderMediaDocs)؛
        // أما scanTreeFolderItems نفسه فيحتاج ContentResolver فلا
        // يُختبر هنا — ومعرّف العنصر `tree_<hash>` فيه مبني على رابط
        // المستند الكامل لا على الاسم، فيبقى الملفّان مميّزين.
    }
}
