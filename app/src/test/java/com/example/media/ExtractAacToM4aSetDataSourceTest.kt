package com.example.media

import android.app.Application
import android.content.Context
import android.media.MediaExtractor
import android.net.Uri
import java.io.File
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implements
import org.robolectric.annotation.Implementation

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
 *
 * v1.0.22-fix2 (CI run #330): التسجيل لم يعد في الحاضن.
 * الـ SDK الحقيقي لا يملك أي واجهة تسجيل في MediaExtractor
 * (لا resetRecording ولا setDataSourceCalls ولا lastContext/
 * lastUri/lastHeaders)، وContext/Uri مجرّدان لا يُبنيان —
 * فالاختبار القديم الذي اعتمد على الحاضن فشل في CI بثمانية
 * أخطاء. التسجيل يعيش الآن في ظلّ Robolectric خاص بهذا
 * الملف (ShadowMediaExtractorRecording أدناه) — آلية حقيقية
 * في مسار اختبار CI (Robolectric 4.16.1)، لا في الحاضن،
 * فيبقى الحاضن أميناً لسطح SDK.
 *
 * CI-only: يحتاج Robolectric حقيقياً فلا يعمل في kotlinc
 * harness؛ الدليل الكامل هو workflow النشر (مثل
 * SingleRowArtworkUpdateTest).
 */
@Implements(MediaExtractor::class)
class ShadowMediaExtractorRecording {

    companion object {
        var setDataSourceCalls: Int = 0
            private set
        var lastContext: Context? = null
            private set
        var lastUri: Uri? = null
            private set
        var lastHeaders: Map<String, String>? = null
            private set

        fun reset() {
            setDataSourceCalls = 0
            lastContext = null
            lastUri = null
            lastHeaders = null
        }
    }

    @Implementation
    protected fun setDataSource(context: Context, uri: Uri, headers: Map<String, String>?) {
        lastContext = context
        lastUri = uri
        lastHeaders = headers
        setDataSourceCalls++
    }

    @Implementation
    protected fun getTrackCount(): Int = 0

    @Implementation
    protected fun release() {}
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], shadows = [ShadowMediaExtractorRecording::class])
class ExtractAacToM4aSetDataSourceTest {

    private lateinit var app: Application

    @Before
    fun setup() {
        app = ApplicationProvider.getApplicationContext()
        ShadowMediaExtractorRecording.reset()
    }

    @Test
    fun `extractAacToM4a opens the source with the 3-arg setDataSource and null headers`() {
        val sourceUri = Uri.parse("file:///nonexistent-audio.mp4")
        val outputFile = File("extract-aac-test.m4a")

        val result = extractAacToM4a(app, sourceUri, outputFile)

        assertFalse(result)
        assertEquals(1, ShadowMediaExtractorRecording.setDataSourceCalls)
        assertSame(app, ShadowMediaExtractorRecording.lastContext)
        assertSame(sourceUri, ShadowMediaExtractorRecording.lastUri)
        assertNull(ShadowMediaExtractorRecording.lastHeaders)
    }
}
