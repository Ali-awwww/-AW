package com.example

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اختبارات فحص إغلاق اللافتتين مقابل تغيّر الحالة (v1.0.11، N5/N7).
 * اختبار JVM عادٍ: `refreshBannerDismissal` درز نقي بلا Android.
 * يُعيد الزوج (الإغلاق بعد الفحص، آخر حالة جيدة مسجَّلة).
 *
 * القاعدة: الإغلاق يُلغى فقط عند انتقال من جيد إلى سيئ منذ آخر
 * فحص — فمن أغلق اللافتة بـ «لاحقاً» والحالة سيئة كما هي لا يراها
 * مجدداً، ومن مُنح ثم سُحب منه يراها من جديد.
 */
class BannerResetTest {

    @Test
    fun `dismissed while bad and still bad stays dismissed`() {
        // «لاحقاً» والإذن/الحماية مسحوب كما كان: لا إعادة إظهار
        // عند التشغيل التالي، وآخر حالة تبقى سيئة.
        assertEquals(true to false, refreshBannerDismissal(true, false, false))
    }

    @Test
    fun `dismissed while good then revoked re-shows the banner`() {
        // مُنح الإذن/الحماية بعد الإغلاق، ثم سُحب من إعدادات النظام:
        // الإغلاق يُلغى وآخر حالة تصير سيئة.
        assertEquals(false to false, refreshBannerDismissal(true, true, false))
    }

    @Test
    fun `dismissed while good and still good stays dismissed`() {
        // الحالة جيدة كما كانت — اللافتة مخفية أصلاً لعدم الحاجة إليها.
        assertEquals(true to true, refreshBannerDismissal(true, true, true))
    }

    @Test
    fun `dismissed while bad then granted stays dismissed but records the grant`() {
        // هذا الانتقال هو الذي يجعل السحب اللاحق يُعيد الإظهار: لو
        // لم تُسجَّل المنحة هنا لبقيت آخر حالة سيئة فلا يُكتشف
        // السحب أبداً. الإغلاق نفسه يبقى (اللافتة مخفية والحالة جيدة).
        assertEquals(true to true, refreshBannerDismissal(true, false, true))
    }

    @Test
    fun `not dismissed stays not dismissed and only updates the recorded state`() {
        assertEquals(false to false, refreshBannerDismissal(false, false, false))
        assertEquals(false to true, refreshBannerDismissal(false, false, true))
        assertEquals(false to false, refreshBannerDismissal(false, true, false))
        assertEquals(false to true, refreshBannerDismissal(false, true, true))
    }

    @Test
    fun `a re-shown banner dismissed again does not re-show immediately`() {
        // بعد إعادة الإظهار (true, true, false) → (false, false)
        // يغلق المستخدم اللافتة من جديد: (true, false, false) تبقى
        // مغلقة — لأن آخر حالة حُدّثت إلى سيئة عند إعادة الإظهار،
        // فلا يُلغي الفحص التالي الإغلاق نفسه فوراً.
        val (dismissedAfterReset, lastGoodAfterReset) =
            refreshBannerDismissal(true, true, false)
        assertFalse(dismissedAfterReset)
        assertFalse(lastGoodAfterReset)
        assertEquals(
            true to false,
            refreshBannerDismissal(true, lastGoodAfterReset, false)
        )
    }

    @Test
    fun `grant then revoke after a fresh dismissal re-shows`() {
        // تسلسل كامل للافتة الإشعارات: إغلاق والحالة سيئة، ثم منحة
        // (عبر الطلب داخل التطبيق أو الإعدادات)، ثم سحب من الإعدادات.
        assertEquals(true to false, refreshBannerDismissal(true, false, false))
        assertEquals(true to true, refreshBannerDismissal(true, false, true))
        assertEquals(false to false, refreshBannerDismissal(true, true, false))
    }
}
