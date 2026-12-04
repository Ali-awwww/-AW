package com.example.media

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اختبارات نتيجة حذف MediaStore عند حذف تنزيل مكتمل (v1.0.11، N4).
 * اختبار JVM عادٍ: `mediaStoreDeleteFailed` درز نقي بلا Android.
 * استدعاء `ContentResolver.delete` نفسه لا يعمل دون جهاز — يُختبَر
 * قرار الفشل/النجاح من نتيجته فقط، ويُتتبَّع مسار الربط يدوياً
 * (انظر `removeDownload`): الاستثناء يُسجَّل ويعيد null، و0 صفوف
 * أو null تُسجَّل وتملأ `downloadDeleteNotice`، وأي عدد موجب لا
 * يفعل شيئاً.
 */
class DownloadDeleteOutcomeTest {

    @Test
    fun `zero rows deleted is a failure`() {
        // الملف غير موجود أصلاً (حُذف من خارج التطبيق مثلاً) — لم
        // يُحذف شيء من الجهاز.
        assertTrue(mediaStoreDeleteFailed(0))
    }

    @Test
    fun `null result after an exception is a failure`() {
        assertTrue(mediaStoreDeleteFailed(null))
    }

    @Test
    fun `one or more rows deleted is a success`() {
        assertFalse(mediaStoreDeleteFailed(1))
        assertFalse(mediaStoreDeleteFailed(5))
    }

    @Test
    fun `negative rows deleted is a failure not a success`() {
        // v1.0.12 (QA §7 obs 2): `<= 0` بدل `== 0` — عدد سالب
        // افتراضي (−1) كان يُصنَّف نجاحاً.
        assertTrue(mediaStoreDeleteFailed(-1))
    }
}
