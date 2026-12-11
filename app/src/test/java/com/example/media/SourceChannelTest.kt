package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * اسم قناة المصدر من صفحة المنصة (مجلد الشخص): أنماط
 * HTML العامة لفيسبوك/إنستغرام/تيك توك، وغياب النمط
 * يعيد null صادقاً لا اسماً مخترعاً.
 */
class SourceChannelTest {

    @Test
    fun `facebook channel from owner actor author page`() {
        assertEquals(
            "الشيخ سمير مصطفى",
            extractFacebookChannelName(
                """{"owner":{"__typename":"Page","id":"123","name":"الشيخ سمير مصطفى"}}"""
            )
        )
        assertEquals(
            "قناة الدروس",
            extractFacebookChannelName(
                """{"actors":[{"__typename":"Page","name":"قناة الدروس"}]}"""
            )
        )
        assertEquals(
            "صالح الفوزان",
            extractFacebookChannelName(
                """{"author":{"id":"9","name":"صالح الفوزان"}}"""
            )
        )
        // عنوان المنشور وحده لا يُخمَّن قناة.
        assertNull(
            extractFacebookChannelName(
                """<meta property="og:title" content="محاضرة في الصبر">"""
            )
        )
    }

    @Test
    fun `instagram channel from full name og title username`() {
        assertEquals(
            "سمير مصطفى",
            extractInstagramChannelName(
                """{"full_name":"سمير مصطفى","username":"samir.mustafa"}"""
            )
        )
        assertEquals(
            "سمير مصطفى",
            extractInstagramChannelName(
                """<meta property="og:title" content="سمير مصطفى (@samir.mustafa) • Instagram photos and videos">"""
            )
        )
        assertEquals(
            "samir.mustafa",
            extractInstagramChannelName(
                """<meta property="og:title" content="samir.mustafa on Instagram: &quot;محاضرة&quot;">"""
            )
        )
        assertNull(extractInstagramChannelName("<html></html>"))
    }

    @Test
    fun `tiktok channel from nickname unique id and url`() {
        assertEquals(
            "الشيخ سمير مصطفى",
            extractTikTokChannelName(
                """{"uniqueId":"samir.mustafa","nickname":"الشيخ سمير مصطفى"}"""
            )
        )
        assertEquals(
            "samir.mustafa",
            extractTikTokChannelName("""{"uniqueId":"samir.mustafa"}""")
        )
        assertEquals(
            "samir.mustafa",
            tikTokChannelFromUrl(
                "https://www.tiktok.com/@samir.mustafa/video/1234567890"
            )
        )
        assertNull(tikTokChannelFromUrl("https://www.facebook.com/watch/?v=1"))
        assertNull(extractTikTokChannelName("<html></html>"))
    }
}
