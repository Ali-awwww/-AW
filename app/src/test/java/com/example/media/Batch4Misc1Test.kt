package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * دفعة 4 (misc1) — بنود 105/107/113: دروز نقية.
 */
class Batch4Misc1Test {

    // 105: حارس الأقفال إمساك/تحرير واحد مهما تكرر النداء.
    @Test
    fun `download lock guard acquires and releases once`() {
        var acquires = 0
        var releases = 0
        val guard = DownloadLockGuard({ acquires++ }, { releases++ })
        guard.release()
        assertEquals(0, releases)
        guard.acquire()
        guard.acquire()
        assertEquals(1, acquires)
        guard.release()
        guard.release()
        assertEquals(1, releases)
        // دورة ثانية (إعادة محاولة) تعمل من جديد.
        guard.acquire()
        guard.release()
        assertEquals(2, acquires)
        assertEquals(2, releases)
    }

    // 107: رابط عنصر غير http يسقط لصف التنزيل لا للتعليق.
    @Test
    fun `redownload source falls back when item url not http`() {
        assertEquals(
            "https://youtube.com/watch?v=x",
            redownloadSourceForItem(
                "content://media/1",
                "https://youtube.com/watch?v=x",
                "https://cdn.example.com/v.mp4"
            )
        )
        assertEquals(
            "https://cdn.example.com/v.mp4",
            redownloadSourceForItem(
                "file:///sdcard/v.mp4", "", "https://cdn.example.com/v.mp4"
            )
        )
        assertEquals(
            "https://example.com/origin",
            redownloadSourceForItem(
                " https://example.com/origin ",
                "https://youtube.com/watch?v=x", null
            )
        )
        assertNull(redownloadSourceForItem("نص حر", null, null))
        assertNull(redownloadSourceForItem("", "file:///a", "ftp://b"))
    }

    // 107: انتهاء الفحص بلا نتيجة = فشل صريح لا فحص جارٍ.
    @Test
    fun `redownload dialog state never hangs on finished inspection`() {
        assertEquals(
            RedownloadDialogState.INSPECTION_FAILED,
            resolveRedownloadDialogState(null, false, false)
        )
        assertEquals(
            RedownloadDialogState.INSPECTING,
            resolveRedownloadDialogState(null, true, false)
        )
        assertEquals(
            RedownloadDialogState.OPTIONS,
            resolveRedownloadDialogState(null, false, true)
        )
        assertEquals(
            RedownloadDialogState.FAILURE_NOTE,
            resolveRedownloadDialogState("لا رابط", false, false)
        )
    }

    // 113: رابط البث http(s) بمضيف فقط.
    @Test
    fun `stream url requires http scheme and host`() {
        assertTrue(isValidStreamUrl("https://example.com/s.m3u8"))
        assertTrue(isValidStreamUrl(" http://192.168.1.5:8080/s.mp4 "))
        assertFalse(isValidStreamUrl("example.com/s.mp4"))
        assertFalse(isValidStreamUrl("file:///sdcard/s.mp4"))
        assertFalse(isValidStreamUrl("https://"))
        assertFalse(isValidStreamUrl("نص حر"))
        assertFalse(isValidStreamUrl(""))
    }
}
