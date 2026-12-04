package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اختبارات أسماء القوائم المدمجة العربية فقط (v1.0.13، البند 109).
 * اختبار JVM عادٍ: `builtinPlaylistName` درز نقي بلا Android —
 * وهو المصدر الواحد الذي تستخدمه مواقع إنشاء القائمتين
 * الأربعة وتطبيع الأسماء المحفوظة قديماً عند التحميل.
 * الاختبار المميِّز: الاسمان بلا أي حرف لاتيني وبلا قوسين —
 * الاسم القديم «المفضلة (Favorites)» يفشل كلا الفحصين.
 */
class BuiltInPlaylistNamesTest {

    @Test
    fun `favorites playlist is arabic only`() {
        assertEquals("المفضلة", builtinPlaylistName("fav_playlist"))
    }

    @Test
    fun `downloads playlist is arabic only`() {
        assertEquals("التحميلات", builtinPlaylistName("downloads_playlist"))
    }

    @Test
    fun `built in names contain no latin letters and no parentheses`() {
        for (id in listOf("fav_playlist", "downloads_playlist")) {
            val name = builtinPlaylistName(id)
            assertFalse(name.contains('('))
            assertFalse(name.contains(')'))
            assertTrue(name.none { it in 'A'..'Z' || it in 'a'..'z' })
        }
    }
}
