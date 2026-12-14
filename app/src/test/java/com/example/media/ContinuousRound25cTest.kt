package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * الجولة 25 (حزمة C) — المشغّل والترجمة والمعادل
 * والطابور:
 * 1) سباق اكتمال تنزيل أثناء استعادة نسخة احتياطية
 *    (باقٍ موثق من الجولة 24): ما وصل بعد بدء
 *    الاستعادة يُحفظ ولا تمحوه.
 * 2) فصل ترجمة خارجية أُرفقت خطأً: كل نسخ الطابور
 *    تُمسح ترجمتها، لا تعطيل جلسة يعود بعده.
 */
@RunWith(RobolectricTestRunner::class)
class ContinuousRound25cTest {

    private fun item(
        id: String,
        type: MediaType = MediaType.AUDIO,
        subtitleUri: String? = null
    ) = MediaItemData(
        id = id,
        title = id,
        artistOrDesc = "",
        mediaUri = "file:///$id",
        artworkUri = "",
        durationMs = 60_000L,
        mediaType = type,
        category = "عام",
        isLocal = true,
        subtitleUri = subtitleUri
    )

    // --- 1) دمج الواصل أثناء الاستعادة ---

    @Test
    fun `download completing during restore is preserved`() {
        val old = item("old_audio")
        val restored = item("restored_audio")
        val arrived = item("dl_new1")
        val merge = AppBackup.mergeArrivalsDuringRestore(
            snapshotIds = setOf(old.id),
            currentAudios = listOf(arrived, old),
            currentVideos = emptyList(),
            restoredAudios = listOf(restored),
            restoredVideos = emptyList(),
            restoredDownloaded = emptyList()
        )
        assertEquals(1, merge.preservedCount)
        assertEquals(
            listOf("dl_new1", "restored_audio"),
            merge.audios.map { it.id }
        )
        assertEquals(
            listOf("dl_new1"),
            merge.downloaded.map { it.id }
        )
    }

    @Test
    fun `pre-existing items are replaced by restore as confirmed`() {
        val old = item("old_audio")
        val restored = item("restored_audio")
        val merge = AppBackup.mergeArrivalsDuringRestore(
            snapshotIds = setOf(old.id),
            currentAudios = listOf(old),
            currentVideos = emptyList(),
            restoredAudios = listOf(restored),
            restoredVideos = emptyList(),
            restoredDownloaded = emptyList()
        )
        assertEquals(0, merge.preservedCount)
        assertEquals(
            listOf("restored_audio"),
            merge.audios.map { it.id }
        )
        assertTrue(merge.downloaded.isEmpty())
    }

    @Test
    fun `arrival already in backup is not duplicated`() {
        val arrived = item("dl_same", MediaType.VIDEO)
        val merge = AppBackup.mergeArrivalsDuringRestore(
            snapshotIds = emptySet(),
            currentAudios = emptyList(),
            currentVideos = listOf(arrived),
            restoredAudios = emptyList(),
            restoredVideos = emptyList(),
            restoredDownloaded = listOf(arrived)
        )
        assertEquals(0, merge.preservedCount)
        assertEquals(
            listOf("dl_same"),
            merge.videos.map { it.id }
        )
        assertEquals(
            listOf("dl_same"),
            merge.downloaded.map { it.id }
        )
    }

    @Test
    fun `arrival deleted before apply is not resurrected`() {
        val old = item("old_audio")
        val merge = AppBackup.mergeArrivalsDuringRestore(
            snapshotIds = setOf(old.id),
            currentAudios = listOf(old),
            currentVideos = emptyList(),
            restoredAudios = listOf(item("restored_audio")),
            restoredVideos = emptyList(),
            restoredDownloaded = emptyList()
        )
        assertEquals(0, merge.preservedCount)
    }

    @Test
    fun `video arrival lands in videos and downloads playlist source`() {
        val arrived = item("dl_vid", MediaType.VIDEO)
        val restoredVideo = item("restored_video", MediaType.VIDEO)
        val merge = AppBackup.mergeArrivalsDuringRestore(
            snapshotIds = emptySet(),
            currentAudios = emptyList(),
            currentVideos = listOf(arrived),
            restoredAudios = emptyList(),
            restoredVideos = listOf(restoredVideo),
            restoredDownloaded = emptyList()
        )
        assertEquals(
            listOf("dl_vid", "restored_video"),
            merge.videos.map { it.id }
        )
        val playlists = AppBackup.ensureBuiltinPlaylistsForRestore(
            emptyList(), merge.downloaded
        )
        val downloads = playlists.first {
            it.id == "downloads_playlist"
        }
        assertEquals(
            listOf("dl_vid"),
            downloads.items.map { it.id }
        )
    }

    @Test
    fun `non-download arrival preserved in library only`() {
        val imported = item("imported_1", MediaType.VIDEO)
        val merge = AppBackup.mergeArrivalsDuringRestore(
            snapshotIds = emptySet(),
            currentAudios = emptyList(),
            currentVideos = listOf(imported),
            restoredAudios = emptyList(),
            restoredVideos = emptyList(),
            restoredDownloaded = emptyList()
        )
        assertEquals(1, merge.preservedCount)
        assertEquals(
            listOf("imported_1"),
            merge.videos.map { it.id }
        )
        assertTrue(merge.downloaded.isEmpty())
    }

    // --- 2) فصل الترجمة من كل نسخ الطابور ---

    @Test
    fun `detach clears subtitle from every queue copy`() {
        val sub = "file:///subtitles/sub_v1.srt"
        val queue = listOf(
            item("v1", MediaType.VIDEO, sub),
            item("v2", MediaType.VIDEO, sub),
            item("v1", MediaType.VIDEO, sub)
        )
        val detached = queueWithSubtitleAttached(queue, "v1", null)
        assertNull(detached[0].subtitleUri)
        assertEquals(sub, detached[1].subtitleUri)
        assertNull(detached[2].subtitleUri)
    }

    @Test
    fun `detach without subtitle is a no-op`() {
        val queue = listOf(item("v1", MediaType.VIDEO))
        val detached = queueWithSubtitleAttached(queue, "v1", null)
        assertEquals(queue, detached)
    }
}
