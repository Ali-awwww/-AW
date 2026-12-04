package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * اختبارات تسمية نوع الوسائط بالعربية (v1.0.15، البند 234).
 * `mediaTypeArabicLabel` درز نقي بلا Android يعيش في
 * `MediaClassification.kt`: بطاقة فحص الرابط تعرض «فيديو»
 * أو «صوت» بدل الاسم الخام `VIDEO`/`AUDIO` عندما يغيب MIME.
 */
class MediaTypeLabelTest {

    @Test
    fun `video shows the Arabic word for video`() {
        assertEquals("فيديو", mediaTypeArabicLabel(MediaType.VIDEO))
    }

    @Test
    fun `audio shows the Arabic word for audio`() {
        assertEquals("صوت", mediaTypeArabicLabel(MediaType.AUDIO))
    }
}
