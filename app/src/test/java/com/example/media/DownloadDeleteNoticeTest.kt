package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * اختبارات تمييز تنبيه حذف التنزيل (v1.0.12، F2).
 * اختبار JVM عادٍ: `resolveDownloadDeleteNotice` درز نقي.
 * فحص الوجود نفسه (downloadUriExists عبر ContentResolver)
 * لا يعمل في JVM — يُتتبَّع يدوياً من removeDownload.
 */
class DownloadDeleteNoticeTest {

    @Test
    fun `successful delete shows no notice`() {
        assertNull(resolveDownloadDeleteNotice(rowsDeleted = 1, existedBeforeDelete = true))
        assertNull(resolveDownloadDeleteNotice(rowsDeleted = 3, existedBeforeDelete = null))
    }

    @Test
    fun `file already gone before delete gets the already gone notice`() {
        assertEquals(
            "الملف غير موجود على الجهاز أصلاً — أُزيل من المكتبة فقط.",
            resolveDownloadDeleteNotice(rowsDeleted = 0, existedBeforeDelete = false)
        )
        assertEquals(
            "الملف غير موجود على الجهاز أصلاً — أُزيل من المكتبة فقط.",
            resolveDownloadDeleteNotice(rowsDeleted = null, existedBeforeDelete = false)
        )
    }

    @Test
    fun `existing file that failed to delete gets the could not remove notice`() {
        assertEquals(
            "تعذّرت إزالة الملف من مجلد التنزيلات — أُزيل من المكتبة فقط.",
            resolveDownloadDeleteNotice(rowsDeleted = 0, existedBeforeDelete = true)
        )
        assertEquals(
            "تعذّرت إزالة الملف من مجلد التنزيلات — أُزيل من المكتبة فقط.",
            resolveDownloadDeleteNotice(rowsDeleted = null, existedBeforeDelete = true)
        )
    }

    @Test
    fun `unknown existence is treated as existing never as already gone`() {
        assertEquals(
            "تعذّرت إزالة الملف من مجلد التنزيلات — أُزيل من المكتبة فقط.",
            resolveDownloadDeleteNotice(rowsDeleted = 0, existedBeforeDelete = null)
        )
    }

    @Test
    fun `negative rows deleted is a failure like zero`() {
        // QA §7 obs 2: −1 كان يُصنَّف نجاحاً مع `== 0`.
        assertEquals(
            "تعذّرت إزالة الملف من مجلد التنزيلات — أُزيل من المكتبة فقط.",
            resolveDownloadDeleteNotice(rowsDeleted = -1, existedBeforeDelete = true)
        )
    }
}
