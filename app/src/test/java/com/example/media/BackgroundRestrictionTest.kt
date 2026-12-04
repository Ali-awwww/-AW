package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * اختبارات كشف شركة الجهاز (v1.0.12، البند 185).
 * اختبار JVM عادٍ: `detectOemFromManufacturer` درز نقي بلا Android.
 * `detectOem()` نفسه يمرّر نص Build إليه مباشرةً.
 */
class BackgroundRestrictionTest {

    @Test
    fun `infinix tecno and itel all detect as Transsion`() {
        assertEquals(DeviceOem.TRANSSION, BackgroundRestrictionManager.detectOemFromManufacturer("Infinix Infinix"))
        assertEquals(DeviceOem.TRANSSION, BackgroundRestrictionManager.detectOemFromManufacturer("TECNO Tecno"))
        assertEquals(DeviceOem.TRANSSION, BackgroundRestrictionManager.detectOemFromManufacturer("itel itel"))
        assertEquals(DeviceOem.TRANSSION, BackgroundRestrictionManager.detectOemFromManufacturer("Transsion Infinix"))
    }

    @Test
    fun `transsion detection is case insensitive`() {
        assertEquals(DeviceOem.TRANSSION, BackgroundRestrictionManager.detectOemFromManufacturer("INFINIX HOT 50"))
    }

    @Test
    fun `known oems still detect as before`() {
        assertEquals(DeviceOem.XIAOMI, BackgroundRestrictionManager.detectOemFromManufacturer("Xiaomi Redmi"))
        assertEquals(DeviceOem.SAMSUNG, BackgroundRestrictionManager.detectOemFromManufacturer("samsung samsung"))
        assertEquals(DeviceOem.HUAWEI, BackgroundRestrictionManager.detectOemFromManufacturer("HUAWEI HUAWEI"))
        assertEquals(DeviceOem.OPPO_REALME, BackgroundRestrictionManager.detectOemFromManufacturer("OPPO OPPO"))
        assertEquals(DeviceOem.VIVO, BackgroundRestrictionManager.detectOemFromManufacturer("vivo vivo"))
    }

    @Test
    fun `unknown manufacturer falls back to generic`() {
        assertEquals(DeviceOem.GENERIC, BackgroundRestrictionManager.detectOemFromManufacturer("Google Pixel"))
        assertEquals(DeviceOem.GENERIC, BackgroundRestrictionManager.detectOemFromManufacturer(""))
    }

    @Test
    fun `transsion has its own distinct display name`() {
        // الخطوات نفسها تُبنى في getProtectionState (يحتاج Context)
        // فلا تُختبَر هنا؛ لكن اسم العرض يثبت أن الفرع موجود
        // ومميَّز عن GENERIC. (إصلاح جولة المراجعة N1: الاسم
        // القديم كان يوحي بتغطية نص الخطوات وهو لا يفحصها.)
        assertEquals("إنفينكس / تكنو / آيتل (XOS / HiOS)", DeviceOem.TRANSSION.displayName)
    }
}
