package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * اختبارات عدّ المقاطع القادمة في الطابور (v1.0.14، البند 214).
 * `upcomingQueueCount` درز نقي يعيش في `PlaybackManager.kt`؛
 * يقرره حوار تأكيد «مسح القادم» (نصّه وعدد المقاطع) وزرّه
 * (يختفي عندما لا يكون بعد الجاري شيء).
 */
class UpcomingQueueCountTest {

    @Test
    fun `counts everything after the current index`() {
        assertEquals(4, upcomingQueueCount(5, 0))
        assertEquals(2, upcomingQueueCount(5, 2))
        assertEquals(1, upcomingQueueCount(5, 3))
    }

    @Test
    fun `current track at the end means zero upcoming`() {
        assertEquals(0, upcomingQueueCount(5, 4))
        assertEquals(0, upcomingQueueCount(1, 0))
    }

    @Test
    fun `empty queue and out of range index mean zero`() {
        assertEquals(0, upcomingQueueCount(0, 0))
        assertEquals(0, upcomingQueueCount(3, -1))
        assertEquals(0, upcomingQueueCount(3, 3))
        assertEquals(0, upcomingQueueCount(3, 9))
    }
}
