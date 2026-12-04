package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * اختبارات مسار تشغيل التنزيل من إشعار الاكتمال (v1.0.12، البند 180).
 * اختبار JVM عادٍ: `findDownloadBySavedUri` درز نقي بلا Android.
 * الربط نفسه (handleNavigationIntent → playDownloadBySavedUri →
 * playDownloadedItem) يُتتبَّع يدوياً من الكود: البحث في
 * التنزيلات النشطة ثم في المكتبة، والعودة إلى تبويب التنزيلات
 * عند غياب الملف — لا ViewModel حقيقي في JVM.
 */
class DownloadNotificationPlayTest {

    private fun download(id: String, savedUri: String?) = DownloadItem(
        id = id,
        url = "https://example.com/$id.mp4",
        fileName = "$id.mp4",
        status = DownloadStatus.COMPLETED,
        mediaType = MediaType.VIDEO,
        savedUri = savedUri
    )

    private val downloads = listOf(
        download("one", "content://media/video/1"),
        download("two", "content://media/video/2"),
        download("pending", null)
    )

    @Test
    fun `exact saved uri finds its download`() {
        assertEquals("two", findDownloadBySavedUri(downloads, "content://media/video/2")?.id)
    }

    @Test
    fun `unknown saved uri finds nothing`() {
        assertNull(findDownloadBySavedUri(downloads, "content://media/video/99"))
    }

    @Test
    fun `blank or null saved uri finds nothing`() {
        assertNull(findDownloadBySavedUri(downloads, null))
        assertNull(findDownloadBySavedUri(downloads, ""))
        assertNull(findDownloadBySavedUri(downloads, "   "))
    }

    @Test
    fun `empty download list finds nothing`() {
        assertNull(findDownloadBySavedUri(emptyList(), "content://media/video/1"))
    }

    @Test
    fun `uri match is exact not a substring`() {
        assertNull(findDownloadBySavedUri(downloads, "content://media/video/"))
        assertNull(findDownloadBySavedUri(downloads, "content://media/video/1/extra"))
    }
}
