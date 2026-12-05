package com.example.media

import android.content.Context
import android.media.MediaExtractor
import android.net.Uri
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * انحدار v1.0.22-fix1 (CI run #328): `extractAacToM4a` كان يستدعي
 * `MediaExtractor.setDataSource(context, sourceUri)` بصيغتين —
 * ولا توجد صيغة كهذه في Android SDK أبداً. الصيغة الوحيدة
 * (Context, Uri) تأخذ معاملاً ثالثاً `headers` يقبل null
 * (راجع RESEARCH-1.0.22-FIX1 §2). الإصلاح: الصيغة الثلاثية
 * مع `null` (سطر 684 في FacebookExtractor.kt).
 *
 * هذا الاختبار يفشل على السطر القديم وينجح على الجديد:
 * - على السطر القديم لا يُترجَم أصلاً — الحاضن الأمين
 *   (stubs/android_media.kt) لا يعلن الصيغة الثنائية، فيفشل
 *   التجميع بخطأَي CI نفسهما (نوع الوسيط الأول والثاني).
 * - على السطر الجديد يُترجَم ويثبت أن الاستدعاء تمّ مرة
 *   واحدة، بالسياق والرابط نفسهما، وبرؤوس null (بلا رؤوس
 *   إضافية)، وأن الدالة تعيد false في الحاضن (لا مسارات
 *   صوتية في المُحاكي).
 */
class ExtractAacToM4aSetDataSourceTest {

    @Test
    fun `extractAacToM4a opens the source with the 3-arg setDataSource and null headers`() {
        MediaExtractor.resetRecording()
        val context = Context()
        val sourceUri = Uri()
        val outputFile = File("extract-aac-test.m4a")

        val result = extractAacToM4a(context, sourceUri, outputFile)

        assertFalse(result)
        assertEquals(1, MediaExtractor.setDataSourceCalls)
        assertSame(context, MediaExtractor.lastContext)
        assertSame(sourceUri, MediaExtractor.lastUri)
        assertNull(MediaExtractor.lastHeaders)
    }
}
