package com.example.media

import androidx.work.WorkInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * الجولة 12 حزمة B (P0): سلامة `.part` وإعادة الربط —
 * تحقق Content-Range والحجم والهوية، 416 بجزئي مكتمل،
 * قفل الجزئي وشاهد الحذف، اختيار عمل إعادة الربط،
 * وبقاء DOWNLOADING/QUEUED عند القراءة (كان التحويل
 * إلى PAUSED يجعل إعادة الربط مساراً ميتاً).
 */
class ContinuousRound12bTest {

    @Test
    fun `content range parses valid forms and rejects junk`() {
        assertEquals(
            ContentRange(200L, 999L, 1000L),
            parseContentRange("bytes 200-999/1000")
        )
        assertEquals(
            ContentRange(0L, 0L, 5000L),
            parseContentRange("bytes 0-0/5000")
        )
        assertEquals(
            ContentRange(200L, 999L, -1L),
            parseContentRange("bytes 200-999/*")
        )
        // صيغة 416
        assertEquals(
            ContentRange(-1L, -1L, 1000L),
            parseContentRange("bytes */1000")
        )
        assertNull(parseContentRange(null))
        assertNull(parseContentRange(""))
        assertNull(parseContentRange("bytes 999-200/1000"))
        assertNull(parseContentRange("bytes 0-1000/1000"))
        assertNull(parseContentRange("items 0-9/10"))
        assertNull(parseContentRange("bytes */0"))
    }

    @Test
    fun `resume appends only on exact 206 range`() {
        // 206 يبدأ من حيث توقف الجزئي ويطابق الحجم المعلن
        assertEquals(
            ResumeRangeVerdict.APPEND,
            resumeRangeVerdict(206, "bytes 400-999/1000", 400L, 1000L)
        )
        // خادم يرد 206 من الصفر: إلحاقه يكرر البداية — بدء نظيف
        assertEquals(
            ResumeRangeVerdict.RESTART_FRESH,
            resumeRangeVerdict(206, "bytes 0-999/1000", 400L, 1000L)
        )
        // 206 بلا ترويسة لا يُوثق به
        assertEquals(
            ResumeRangeVerdict.RESTART_FRESH,
            resumeRangeVerdict(206, null, 400L, 1000L)
        )
        // حجم كلي مخالف للمعروف: ملف آخر (تبديل جودة)
        assertEquals(
            ResumeRangeVerdict.RESTART_FRESH,
            resumeRangeVerdict(206, "bytes 400-1999/2000", 400L, 1000L)
        )
        // 200 رغم طلب Range: الملف كاملاً فوق الجزئي
        assertEquals(
            ResumeRangeVerdict.OVERWRITE_FRESH,
            resumeRangeVerdict(200, null, 400L, 1000L)
        )
        // بلا جزئي: كتابة من الصفر
        assertEquals(
            ResumeRangeVerdict.OVERWRITE_FRESH,
            resumeRangeVerdict(200, null, 0L, -1L)
        )
        assertEquals(
            ResumeRangeVerdict.RESTART_FRESH,
            resumeRangeVerdict(206, "bytes 50-999/1000", 0L, -1L)
        )
    }

    @Test
    fun `complete partial on 416 is adopted not stuck`() {
        // جزئي مكتمل الحجم قُتل قبل الحفظ: يُعتمد مكتملاً
        assertEquals(
            ResumeRangeVerdict.COMPLETE_ALREADY,
            resumeRangeVerdict(416, "bytes */1000", 1000L, 1000L)
        )
        // جزئي أكبر من الملف المعلن: ملف آخر — بدء نظيف بصدق
        assertEquals(
            ResumeRangeVerdict.RESTART_FRESH,
            resumeRangeVerdict(416, "bytes */1000", 1500L, -1L)
        )
        // 416 بلا حجم معلن: بدء نظيف لا تعليق أبدي
        assertEquals(
            ResumeRangeVerdict.RESTART_FRESH,
            resumeRangeVerdict(416, null, 1000L, 1000L)
        )
    }

    @Test
    fun `chunk range must start at offset inside chunk with same total`() {
        assertTrue(isValidChunkRange("bytes 250-499/1000", 250L, 499L, 1000L))
        assertTrue(isValidChunkRange("bytes 250-399/1000", 250L, 499L, 1000L))
        assertFalse(isValidChunkRange("bytes 0-499/1000", 250L, 499L, 1000L))
        assertFalse(isValidChunkRange("bytes 250-999/1000", 250L, 499L, 1000L))
        assertFalse(isValidChunkRange("bytes 250-499/2000", 250L, 499L, 1000L))
        assertFalse(isValidChunkRange(null, 250L, 499L, 1000L))
    }

    @Test
    fun `file identity from etag or last modified`() {
        assertEquals("abc123", downloadFileIdentity("\"abc123\"", null))
        assertEquals("abc123", downloadFileIdentity("W/\"abc123\"", null))
        assertEquals(
            "Wed, 21 Oct 2015 07:28:00 GMT",
            downloadFileIdentity(null, "Wed, 21 Oct 2015 07:28:00 GMT")
        )
        assertEquals("", downloadFileIdentity(null, null))
        assertEquals("", downloadFileIdentity("  ", ""))
        assertTrue(downloadIdentitiesMatch("", "abc"))
        assertTrue(downloadIdentitiesMatch("abc", ""))
        assertTrue(downloadIdentitiesMatch("abc", "abc"))
        assertFalse(downloadIdentitiesMatch("abc", "xyz"))
    }

    @Test
    fun `segmented state carries identity and old v1 still reads`() {
        val state = SegmentedState(1000L, listOf(10L, 20L), "etag1")
        assertEquals(state, SegmentedState.decode(state.encode()))
        // صيغة v1 القديمة: هوية فارغة، لا فقدان تقدم
        assertEquals(
            SegmentedState(1000L, listOf(10L, 20L), ""),
            SegmentedState.decode("v1|1000|10,20")
        )
        val chunks = planDownloadChunks(
            16L * 1024 * 1024, connections = 4
        )
        val saved = SegmentedState(
            16L * 1024 * 1024, listOf(100L, 0L, 0L, 0L), "etag1"
        )
        assertEquals(
            saved,
            resumableSegmentedState(saved, saved.totalBytes, chunks, "etag1")
        )
        // ملف آخر بالحجم نفسه وهوية مختلفة: لا استئناف على أجزاء غريبة
        assertNull(
            resumableSegmentedState(saved, saved.totalBytes, chunks, "etag2")
        )
        // هوية حالية مجهولة: الحجم وحده الحكم كما كان
        assertEquals(
            saved,
            resumableSegmentedState(saved, saved.totalBytes, chunks, "")
        )
    }

    @Test
    fun `hls identity distinguishes playlists with same count and bytes`() {
        val urlsA = listOf(
            "https://cdn.example.com/a/seg1.ts?token=old",
            "https://cdn.example.com/a/seg2.ts?token=old"
        )
        val urlsAResigned = listOf(
            "https://cdn.example.com/a/seg1.ts?token=new",
            "https://cdn.example.com/a/seg2.ts?token=new"
        )
        val urlsB = listOf(
            "https://cdn.example.com/b/seg1.ts?token=old",
            "https://cdn.example.com/b/seg2.ts?token=old"
        )
        // توقيع جديد للقائمة نفسها يطابق؛ قائمة أخرى لا تطابق
        assertEquals(hlsPlaylistIdentity(urlsA), hlsPlaylistIdentity(urlsAResigned))
        assertFalse(hlsPlaylistIdentity(urlsA) == hlsPlaylistIdentity(urlsB))

        val saved = HlsResumeState(2, 1, 5000L, hlsPlaylistIdentity(urlsA))
        assertEquals(saved, HlsResumeState.decode(saved.encode()))
        assertEquals(
            HlsResumeState(2, 1, 5000L, ""),
            HlsResumeState.decode("hls1|2|1|5000")
        )
        assertEquals(
            1,
            hlsResumeFromSegment(saved, 2, 5000L, hlsPlaylistIdentity(urlsAResigned))
        )
        // العدد والبايتات نفسيهما لكن قائمة أخرى: بدء نظيف
        assertEquals(
            0,
            hlsResumeFromSegment(saved, 2, 5000L, hlsPlaylistIdentity(urlsB))
        )
    }

    @Test
    fun `rebind picks newest active work not first listed`() {
        // ملغي قديم أولاً ثم جارٍ أحدث: يُربط الجاري
        assertEquals(
            1,
            selectRebindWorkIndex(
                listOf(
                    WorkInfo.State.CANCELLED to 0,
                    WorkInfo.State.RUNNING to 1
                )
            )
        )
        // اكتمل أثناء موت العملية: نتيجته تُطبَّق
        assertEquals(
            0,
            selectRebindWorkIndex(listOf(WorkInfo.State.SUCCEEDED to 0))
        )
        // جارٍ مهما كان جيله يُربط قبل أي منتهٍ: هو من
        // يكتب في `.part` الآن واكتماله هو ما يدخل المكتبة
        assertEquals(
            0,
            selectRebindWorkIndex(
                listOf(
                    WorkInfo.State.RUNNING to 0,
                    WorkInfo.State.SUCCEEDED to 1
                )
            )
        )
        assertEquals(-1, selectRebindWorkIndex(emptyList()))
    }

    @Test
    fun `saved downloading and queued survive reading for rebind`() {
        fun entity(status: String) = DownloadTaskEntity(
            id = "d1", url = "https://x/v.mp4", fileName = "v.mp4",
            progress = 0.5f, bytesDownloaded = 5L, totalBytes = 10L,
            status = status, mediaType = "VIDEO", savedUri = null,
            errorMessage = null, supportsResume = true, timestamp = 1L,
            originUrl = "", audioUrl = "", expiresAtMs = 0L,
            sourceChannel = ""
        )
        // كان التحويل إلى PAUSED هنا يجعل إعادة الربط ميتة
        assertEquals(
            DownloadStatus.DOWNLOADING,
            entity("DOWNLOADING").toDownloadItem().status
        )
        assertEquals(
            DownloadStatus.QUEUED,
            entity("QUEUED").toDownloadItem().status
        )
        val (items, skipped) = parseDownloadJsonArray(
            """[{"id":"1","url":"https://x/v.mp4","fileName":"v.mp4",
                "status":"DOWNLOADING","mediaType":"VIDEO"},
               {"id":"2","url":"https://x/a.mp3","fileName":"a.mp3",
                "status":"QUEUED","mediaType":"AUDIO"}]"""
        )
        assertEquals(0, skipped)
        assertEquals(DownloadStatus.DOWNLOADING, items[0].status)
        assertEquals(DownloadStatus.QUEUED, items[1].status)
    }

    @Test
    fun `part guard lock tombstone and partial deletion`() {
        val id = "guard-test-${System.nanoTime()}"
        val lock = DownloadPartGuard.lockFor(id)
        assertTrue(lock === DownloadPartGuard.lockFor(id))
        assertFalse(DownloadPartGuard.isDeleted(id))
        DownloadPartGuard.markDeleted(id)
        assertTrue(DownloadPartGuard.isDeleted(id))
        DownloadPartGuard.clearDeleted(id)
        assertFalse(DownloadPartGuard.isDeleted(id))

        val dir = Files.createTempDirectory("aw-part-guard").toFile()
        try {
            val part = File(dir, "$id.part").apply { writeText("x") }
            val seg = File(dir, "$id.segstate").apply { writeText("x") }
            val hls = File(dir, "$id.hlsstate").apply { writeText("x") }
            val other = File(dir, "other.part").apply { writeText("x") }
            DownloadPartGuard.deletePartialFiles(dir, id)
            assertFalse(part.exists())
            assertFalse(seg.exists())
            assertFalse(hls.exists())
            assertTrue(other.exists())
        } finally {
            dir.deleteRecursively()
        }
    }
}
