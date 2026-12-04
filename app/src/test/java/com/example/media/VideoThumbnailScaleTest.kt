package com.example.media

import android.graphics.Bitmap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اختبارات درز تصغير مصغّر الفيديو (v1.0.17، البند NB-4 + 516/A3):
 * `scaleBitmapToFit` بلا حارس أبعاد صفرية، والمصدر لا يُدوَّر
 * عند إنشاء نسخة مصغّرة. يعمل على نسخة Bitmap المزيفة في
 * الحارس (أبعاد حقيقية + `createScaledBitmap` يعمل + علم
 * `isRecycled`) — أما `BitmapFactory.decode*` فما زال
 * غير منفَّذ في الحارس، فمسار الفكّ التالف يبقى للجهاز.
 */
class VideoThumbnailScaleTest {

    @Test
    fun `zero width bitmap returns the same instance without crashing`() {
        val bitmap = Bitmap(0, 480)
        assertSame(bitmap, scaleBitmapToFit(bitmap, 640, 480))
    }

    @Test
    fun `zero height bitmap returns the same instance without crashing`() {
        val bitmap = Bitmap(640, 0)
        assertSame(bitmap, scaleBitmapToFit(bitmap, 640, 480))
    }

    @Test
    fun `downscale fits inside the box preserving aspect`() {
        // 1280×720 في صندوق 640×480 → 640×360 (نسبة 16:9).
        val bitmap = Bitmap(1280, 720)
        val scaled = scaleBitmapToFit(bitmap, 640, 480)
        assertEquals(640, scaled.width)
        assertEquals(360, scaled.height)
    }

    @Test
    fun `smaller bitmap is never upscaled`() {
        val bitmap = Bitmap(320, 240)
        assertSame(bitmap, scaleBitmapToFit(bitmap, 640, 480))
    }

    @Test
    fun `source bitmap is recycled when a new bitmap is created`() {
        val bitmap = Bitmap(1280, 720)
        val scaled = scaleBitmapToFit(bitmap, 640, 480)
        assertTrue(bitmap.isRecycled())
        assertFalse(scaled.isRecycled())
    }
}
