package com.example.media

import android.graphics.Bitmap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * اختبارات درز تصغير مصغّر الفيديو (v1.0.17، البند NB-4 + 516/A3):
 * `scaleBitmapToFit` بلا حارس أبعاد صفرية، والمصدر لا يُدوَّر
 * عند إنشاء نسخة مصغّرة.
 *
 * v1.0.17 compile-fix round 2 — أُعيدت كتابة هذا الملف لأن
 * بنائه الأصلي `Bitmap(…)` مستحيل عبر API الحقيقي (المُنشئ
 * package-private — خطأ CI run #263): الإنشاء الآن عبر
 * `Bitmap.createBitmap(…, ARGB_8888)`، والملف يعمل تحت
 * Robolectric (النمط المثبت في المشروع — `@Config(sdk = [35])`)
 * حيث `ShadowBitmap` يوفّر `createBitmap` / `createScaledBitmap` /
 * `recycle()` الحقيقية؛ أما في حارس kotlinc فيعمل عبر Bitmap
 * المزيف المطابق (مُنشئ خاص + `createBitmap` يعمل).
 *
 * اختبارا الأبعاد الصفرية لا يمكنهما إطعام `scaleBitmapToFit`
 * Bitmap بعرض/ارتفاع 0 — فمثل هذا Bitmap غير قابل للإنشاء
 * أصلاً: `createBitmap` و`createScaledBitmap` يرميان
 * IllegalArgumentException لأبعاد <= 0 (توثيق Android؛
 * ShadowBitmap يطابق التحقق نفسه). لذا يُثبت الحارس عبر
 * الدرز النقي `scaledSize` (يعيد null بالضبط عندما يجب أن
 * يعيد `scaleBitmapToFit` المصدر نفسه — `?: return bitmap`)،
 * واختبار «بلا تكبير» أدناه يثبت تلك الإحالة عبر الدالة
 * الحقيقية مع Bitmap حقيقي. معاً يثبتان الحارس كاملاً.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class VideoThumbnailScaleTest {

    @Test
    fun `zero width bitmap needs no scaling`() {
        assertNull(scaledSize(0, 480, 640, 480))
    }

    @Test
    fun `zero height bitmap needs no scaling`() {
        assertNull(scaledSize(640, 0, 640, 480))
    }

    @Test
    fun `zero size target box needs no scaling`() {
        // النصف الآخر من حارس NB-4 (صندوق بأبعاد 0) — لم يكن
        // قابلاً للاختبار قبل الدرز، إذ لا Bitmap في الأمر.
        assertNull(scaledSize(1280, 720, 0, 480))
        assertNull(scaledSize(1280, 720, 640, 0))
    }

    @Test
    fun `downscale fits inside the box preserving aspect`() {
        // 1280×720 في صندوق 640×480 → 640×360 (نسبة 16:9).
        val bitmap = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
        val scaled = scaleBitmapToFit(bitmap, 640, 480)
        assertEquals(640, scaled.width)
        assertEquals(360, scaled.height)
    }

    @Test
    fun `smaller bitmap is never upscaled`() {
        val bitmap = Bitmap.createBitmap(320, 240, Bitmap.Config.ARGB_8888)
        assertSame(bitmap, scaleBitmapToFit(bitmap, 640, 480))
    }

    @Test
    fun `source bitmap is recycled when a new bitmap is created`() {
        val bitmap = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
        val scaled = scaleBitmapToFit(bitmap, 640, 480)
        assertTrue(bitmap.isRecycled())
        assertFalse(scaled.isRecycled())
    }
}
