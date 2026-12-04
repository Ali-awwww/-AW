package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اختبارات ترتيب فتح Phone Master لترانسشن (v1.0.13، البند 185).
 * اختبار JVM عادٍ: `transsionLaunchPackages` درز نقي بلا Android —
 * وهو الترتيب نفسه الذي يحوّله `openOemBackgroundSettings` إلى
 * نوايا إطلاق بالترتيب نفسه.
 * الاختبار المميِّز: القائمة الكاملة تساوي بالضبط
 * `[phonemaster, phonemanager]` — نسخة مبادَلة الترتيب تفشل
 * هنا، فإطلاق `phonemanager` وحده (خدمة بلا واجهة) كان يسقط
 * على إعدادات التطبيق بدل فتح Phone Master.
 */
class TranssionLaunchOrderTest {

    @Test
    fun `phonemaster always comes before phonemanager when both are installed`() {
        assertEquals(
            listOf("com.transsion.phonemaster", "com.transsion.phonemanager"),
            transsionLaunchPackages(
                phonemasterInstalled = true,
                phonemanagerInstalled = true
            )
        )
    }

    @Test
    fun `only phonemanager installed leaves only phonemanager`() {
        assertEquals(
            listOf("com.transsion.phonemanager"),
            transsionLaunchPackages(
                phonemasterInstalled = false,
                phonemanagerInstalled = true
            )
        )
    }

    @Test
    fun `only phonemaster installed leaves only phonemaster`() {
        assertEquals(
            listOf("com.transsion.phonemaster"),
            transsionLaunchPackages(
                phonemasterInstalled = true,
                phonemanagerInstalled = false
            )
        )
    }

    @Test
    fun `neither package installed leaves an empty list`() {
        assertTrue(
            transsionLaunchPackages(
                phonemasterInstalled = false,
                phonemanagerInstalled = false
            ).isEmpty()
        )
    }

    @Test
    fun `phonemaster is the first package whenever it is present`() {
        assertEquals(
            "com.transsion.phonemaster",
            transsionLaunchPackages(
                phonemasterInstalled = true,
                phonemanagerInstalled = true
            ).first()
        )
    }
}
