package com.example.media

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اختبارات طلب إذن الإشعارات مرة واحدة (v1.0.12، البند 187).
 * اختبار JVM عادٍ: `shouldRequestNotificationPermission` درز نقي.
 * الحفظ في SharedPreferences والاستدعاء من LaunchedEffect
 * يُتتبَّعان يدوياً من MainActivity.
 */
class NotificationPermissionOnceTest {

    @Test
    fun `first track with permission missing requests once`() {
        assertTrue(
            shouldRequestNotificationPermission(
                alreadyAsked = false,
                hasPermission = false,
                isTiramisuOrLater = true,
                hasCurrentItem = true
            )
        )
    }

    @Test
    fun `second track after asking never requests again`() {
        assertFalse(
            shouldRequestNotificationPermission(
                alreadyAsked = true,
                hasPermission = false,
                isTiramisuOrLater = true,
                hasCurrentItem = true
            )
        )
    }

    @Test
    fun `granted permission never requests`() {
        assertFalse(
            shouldRequestNotificationPermission(
                alreadyAsked = false,
                hasPermission = true,
                isTiramisuOrLater = true,
                hasCurrentItem = true
            )
        )
    }

    @Test
    fun `no current item never requests`() {
        assertFalse(
            shouldRequestNotificationPermission(
                alreadyAsked = false,
                hasPermission = false,
                isTiramisuOrLater = true,
                hasCurrentItem = false
            )
        )
    }

    @Test
    fun `before Tiramisu there is no permission to request`() {
        assertFalse(
            shouldRequestNotificationPermission(
                alreadyAsked = false,
                hasPermission = false,
                isTiramisuOrLater = false,
                hasCurrentItem = true
            )
        )
    }
}
