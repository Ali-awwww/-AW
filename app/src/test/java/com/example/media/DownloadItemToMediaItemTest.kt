package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اختبارات تحويل صف تنزيل إلى عنصر وسائط (v1.0.14، البند 206 — بقية).
 * `downloadItemToMediaItem` درز نقي يعيش في `MediaPlayerViewModel.kt`؛
 * التعيين نفسه الذي كان مبنياً داخل `playDownloadedItem` — المعرّف
 * `dl_<id>` والوصف والفئة — فيستعمله التشغيل والمشاركة معاً بلا
 * نسختين. التحويل فقط، والمشاركة نفسها تبقى في `shareMediaItem`.
 */
class DownloadItemToMediaItemTest {

    private fun completedDownload(
        savedUri: String?,
        mediaType: MediaType = MediaType.AUDIO,
        fileName: String = "song.mp3"
    ) = DownloadItem(
        id = "dl-1",
        url = "https://example.com/song.mp3",
        fileName = fileName,
        status = DownloadStatus.COMPLETED,
        mediaType = mediaType,
        savedUri = savedUri
    )

    @Test
    fun `completed audio download maps to the same item playback uses`() {
        val item = downloadItemToMediaItem(
            completedDownload("content://com.android.providers.downloads.documents/document/7")
        )
        assertEquals("dl_dl-1", item!!.id)
        assertEquals("song.mp3", item.title)
        assertEquals("محمّل على الجهاز", item.artistOrDesc)
        assertEquals(
            "content://com.android.providers.downloads.documents/document/7",
            item.mediaUri
        )
        assertEquals("التحميلات", item.category)
        assertEquals(MediaType.AUDIO, item.mediaType)
        assertTrue(item.isLocal)
    }

    @Test
    fun `completed video download keeps the video type and file name`() {
        val item = downloadItemToMediaItem(
            completedDownload(
                savedUri = "content://media/external/video/media/42",
                mediaType = MediaType.VIDEO,
                fileName = "clip.mp4"
            )
        )
        assertEquals("dl_dl-1", item!!.id)
        assertEquals("clip.mp4", item.title)
        assertEquals("content://media/external/video/media/42", item.mediaUri)
        assertEquals(MediaType.VIDEO, item.mediaType)
    }

    @Test
    fun `saved cover passes through and defaults empty`() {
        // الجولة 4: التشغيل من قائمة التنزيلات يحمل الغلاف
        // المحفوظ بمفتاح dl_<id> كما في المكتبة؛ بلا غلاف
        // يبقى فارغاً كما كان.
        val withCover = downloadItemToMediaItem(
            completedDownload("content://media/external/audio/media/7"),
            artworkUri = "file:///cache/artwork/art_dl_dl-1.jpg"
        )
        assertEquals(
            "file:///cache/artwork/art_dl_dl-1.jpg",
            withCover!!.artworkUri
        )
        val without = downloadItemToMediaItem(
            completedDownload("content://media/external/audio/media/7")
        )
        assertEquals("", without!!.artworkUri)
    }

    @Test
    fun `null saved uri maps to null`() {
        assertNull(downloadItemToMediaItem(completedDownload(null)))
    }

    @Test
    fun `blank saved uri maps to null`() {
        assertNull(downloadItemToMediaItem(completedDownload("")))
        assertNull(downloadItemToMediaItem(completedDownload("   ")))
    }
}
