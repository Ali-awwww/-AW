package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اختبارات قرار تشغيل التنزيل من إشعار الاكتمال (v1.0.13، D1).
 * اختبار JVM عادٍ: `resolveDownloadPlayTarget` درز نقي بلا Android —
 * فحص الوجود نفسه (`downloadUriExists`) يحتاج ContentResolver
 * فيبقى في `playDownloadBySavedUri` الذي يمرّر نتيجته إلى هنا.
 * الاختبار المميِّز: رابط ملف محذوف (`exists == false`) يرفض
 * التشغيل حتى مع وجود مدخله في التنزيلات — كود ما قبل الإصلاح
 * (بلا بوابة وجود) كان يعيد المدخل فيُشغَّل رابط ميت.
 */
class DownloadPlayTargetTest {

    private fun download(id: String, savedUri: String?) = DownloadItem(
        id = id,
        url = "https://example.com/$id.mp4",
        fileName = "$id.mp4",
        status = DownloadStatus.COMPLETED,
        mediaType = MediaType.VIDEO,
        savedUri = savedUri
    )

    private fun libraryItem(id: String, uri: String, type: MediaType = MediaType.VIDEO) =
        MediaItemData(
            id = id,
            title = "مقطع $id",
            artistOrDesc = "",
            mediaUri = uri,
            artworkUri = "",
            durationMs = 1000L,
            mediaType = type
        )

    private val downloads = listOf(
        download("one", "content://media/video/1"),
        download("two", "content://media/video/2")
    )
    private val library = listOf(
        libraryItem("lib-audio", "content://media/audio/9", MediaType.AUDIO),
        libraryItem("lib-video", "content://media/video/9", MediaType.VIDEO)
    )

    @Test
    fun `missing file is never played even when its download entry still exists`() {
        assertNull(
            resolveDownloadPlayTarget(
                savedUri = "content://media/video/1",
                exists = false,
                downloads = downloads,
                library = library
            )
        )
    }

    @Test
    fun `missing file is never played even when it is in the library`() {
        assertNull(
            resolveDownloadPlayTarget(
                savedUri = "content://media/video/9",
                exists = false,
                downloads = downloads,
                library = library
            )
        )
    }

    @Test
    fun `unknown existence does not claim absence and still plays`() {
        assertEquals(
            DownloadPlayTarget.Download(downloads[0]),
            resolveDownloadPlayTarget(
                savedUri = "content://media/video/1",
                exists = null,
                downloads = downloads,
                library = library
            )
        )
    }

    @Test
    fun `existing download plays from the download entry`() {
        assertEquals(
            DownloadPlayTarget.Download(downloads[1]),
            resolveDownloadPlayTarget(
                savedUri = "content://media/video/2",
                exists = true,
                downloads = downloads,
                library = library
            )
        )
    }

    @Test
    fun `download entry wins over a library item with the same uri`() {
        val both = library + libraryItem("lib-dup", "content://media/video/1")
        assertEquals(
            DownloadPlayTarget.Download(downloads[0]),
            resolveDownloadPlayTarget(
                savedUri = "content://media/video/1",
                exists = true,
                downloads = downloads,
                library = both
            )
        )
    }

    @Test
    fun `library audio item plays when no download entry matches`() {
        val result = resolveDownloadPlayTarget(
            savedUri = "content://media/audio/9",
            exists = true,
            downloads = downloads,
            library = library
        )
        assertTrue(result is DownloadPlayTarget.Library)
        assertEquals(MediaType.AUDIO, (result as DownloadPlayTarget.Library).item.mediaType)
        assertEquals("lib-audio", result.item.id)
    }

    @Test
    fun `library video item plays when no download entry matches`() {
        assertEquals(
            DownloadPlayTarget.Library(library[1]),
            resolveDownloadPlayTarget(
                savedUri = "content://media/video/9",
                exists = true,
                downloads = downloads,
                library = library
            )
        )
    }

    @Test
    fun `uri in neither downloads nor library plays nothing`() {
        assertNull(
            resolveDownloadPlayTarget(
                savedUri = "content://media/video/99",
                exists = true,
                downloads = downloads,
                library = library
            )
        )
    }

    @Test
    fun `blank or null saved uri plays nothing whatever the existence flag`() {
        assertNull(resolveDownloadPlayTarget(null, true, downloads, library))
        assertNull(resolveDownloadPlayTarget("", true, downloads, library))
        assertNull(resolveDownloadPlayTarget("   ", false, downloads, library))
        assertNull(resolveDownloadPlayTarget(null, null, downloads, library))
    }
}
