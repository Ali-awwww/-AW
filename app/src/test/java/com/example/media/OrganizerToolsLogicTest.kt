package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * أدوات المنظّم المطوّرة: بحث بمدة وتصفح على مكتبة 670+857،
 * اختيار فرز بمدة/معرّفات، نقل جماعي وتراجع، وتشخيص خطأ
 * «Something unexpected happened» العام.
 */
class OrganizerToolsLogicTest {

    private fun library(): Pair<List<MediaItemData>, List<MediaItemData>> {
        fun make(prefix: String, count: Int, type: MediaType) =
            (0 until count).map { i ->
                MediaItemData(
                    id = "$prefix$i",
                    title = if (i % 10 == 0) "محاضرة الصبر $i" else "مقطع $i",
                    artistOrDesc = "",
                    mediaUri = "file:///dl/$prefix$i.mp3",
                    artworkUri = "",
                    // مدد موزعة 1..40 دقيقة حتمياً.
                    durationMs = ((i % 40) + 1) * 60_000L,
                    mediaType = type,
                    artist = if (i % 3 == 0) "سمير مصطفى" else "",
                    addedAtMs = i.toLong()
                )
            }
        return make("a", 670, MediaType.AUDIO) to make("v", 857, MediaType.VIDEO)
    }

    @Test
    fun `search filters duration over and under 15 minutes`() {
        val (audios, videos) = library()
        val long = searchMediaPage(
            audios, videos, mediaType = "AUDIO",
            minDurationSec = 900, limit = 100
        )
        // مدد الصوت: (i%40+1) دقيقة؛ ≥15 دقيقة تعني الباقي 14..39.
        val expectedLong = audios.count { it.durationMs >= 900_000L }
        assertEquals(expectedLong, long.total)
        assertTrue(long.items.all { it.durationMs >= 900_000L })

        val short = searchMediaPage(
            audios, videos, mediaType = "AUDIO",
            maxDurationSec = 899, limit = 100
        )
        assertEquals(670 - expectedLong, short.total)
        assertTrue(short.items.all { it.durationMs < 900_000L })

        val both = searchMediaPage(
            audios, videos, query = "الصبر",
            minDurationSec = 900, limit = 100
        )
        assertTrue(both.items.all {
            it.title.contains("الصبر") && it.durationMs >= 900_000L
        })
        assertTrue(both.total > 0)
    }

    @Test
    fun `pagination over large library has no duplicates or loss`() {
        val (audios, videos) = library()
        val seen = mutableListOf<String>()
        var offset: Int? = 0
        var pages = 0
        while (offset != null) {
            val page = searchMediaPage(
                audios, videos, mediaType = "ALL",
                limit = 100, offset = offset,
                sort = MediaSearchSort.DURATION_DESC
            )
            assertEquals(670 + 857, page.total)
            assertTrue(page.items.size <= 100)
            seen += page.items.map { it.id }
            offset = page.nextOffset
            pages++
            assertTrue(pages <= 20)
        }
        assertEquals(670 + 857, seen.size)
        assertEquals(seen.size, seen.toSet().size)
        assertEquals(16, pages)

        // حد قابل للضبط فوق 20 وصفحة أخيرة جزئية صادقة.
        val first = searchMediaPage(audios, videos, limit = 50)
        assertEquals(50, first.items.size)
        assertTrue(first.hasMore)
        assertEquals(50, first.nextOffset)
        val beyond = searchMediaPage(audios, videos, limit = 20, offset = 99999)
        assertTrue(beyond.items.isEmpty())
        assertFalse(beyond.hasMore)
        assertEquals(670 + 857, beyond.total)
    }

    @Test
    fun `sort selection by duration and specific ids`() {
        val (audios, videos) = library()
        val longOnly = selectSpeakerSortItems(
            audios, videos, minDurationSec = 900
        )
        assertTrue(longOnly.items.all { it.durationMs >= 900_000L })
        assertEquals(
            (audios + videos).count { it.durationMs >= 900_000L },
            longOnly.items.size
        )
        assertEquals(
            670 + 857 - longOnly.items.size,
            longOnly.excludedByDuration
        )

        val specific = selectSpeakerSortItems(
            audios, videos,
            audioIds = listOf("a1", "v2", "a1", "missing-id")
        )
        assertEquals(listOf("a1", "v2"), specific.items.map { it.id })
        assertEquals(listOf("missing-id"), specific.missingIds)

        val specificLong = selectSpeakerSortItems(
            audios, videos, minDurationSec = 900,
            audioIds = listOf("a0", "a20")
        )
        // a0 مدته دقيقة، a20 مدته 21 دقيقة.
        assertEquals(listOf("a20"), specificLong.items.map { it.id })
        assertEquals(1, specificLong.excludedByDuration)
    }

    @Test
    fun `bulk move dedupes reports per item and undoes as batch`() {
        val folders = listOf(
            AiPersonFolder("f1", "سمير مصطفى", listOf("a1", "a2")),
            AiPersonFolder("f2", "خالد الشامي", listOf("a3"))
        )
        val outcome = planBulkMove(
            folders = folders,
            itemIds = listOf("a2", "a3", "a3", "ghost", "a4"),
            targetFolderId = "f1",
            validItemIds = setOf("a1", "a2", "a3", "a4")
        )
        assertEquals(2, outcome.movedCount)
        assertEquals(1, outcome.alreadyThereCount)
        assertEquals(1, outcome.notFoundCount)
        assertEquals(1, outcome.duplicateCount)
        val target = outcome.foldersAfter.first { it.id == "f1" }
        assertEquals(listOf("a1", "a2", "a3", "a4"), target.itemIds)
        // لا عنصر في مجلدين.
        val allIds = outcome.foldersAfter.flatMap { it.itemIds }
        assertEquals(allIds.size, allIds.toSet().size)
        // التراجع = لقطة ما قبل الدفعة حرفياً.
        assertEquals(folders, outcome.foldersBefore)
    }

    @Test
    fun `generic firebase error becomes actionable arabic`() {
        val generic = organizerErrorInfo(
            RuntimeException("Something unexpected happened.")
        )
        assertEquals("server_error", generic.code)
        assertTrue(generic.retryable)
        assertTrue(generic.arabicMessage.contains("Gemini"))
        assertFalse(generic.arabicMessage.contains("Something unexpected"))
        assertTrue(generic.hint.contains("استأنف"))

        val quota = organizerErrorInfo(
            RuntimeException("HTTP 429 RESOURCE_EXHAUSTED quota")
        )
        assertEquals("quota_exceeded", quota.code)
        assertTrue(quota.retryable)

        val auth = organizerErrorInfo(RuntimeException("403 PERMISSION_DENIED"))
        assertEquals("auth_rejected", auth.code)
        assertFalse(auth.retryable)

        val network = organizerErrorInfo(
            RuntimeException("Unable to resolve host generativelanguage")
        )
        assertEquals("network", network.code)

        val empty = organizerErrorInfo(
            IllegalStateException("أعاد النموذج استجابة فارغة أثناء فرز الأصوات.")
        )
        assertEquals("empty_response", empty.code)
    }
}
