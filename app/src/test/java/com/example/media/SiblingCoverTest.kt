package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * اختبارات درز الغلاف المجاور (v1.0.17، البند 255): عند غياب
 * المضمّن يُبحث عن `folder.jpg` / `cover.jpg` في مجلد الملف
 * نفسه — بلا حساسية لحالة الأحرف، و`folder.jpg` أولاً.
 */
class SiblingCoverTest {

    @Test
    fun `folder jpg wins over cover jpg`() {
        assertEquals(
            "folder.jpg",
            siblingCoverFileName(listOf("song.mp3", "cover.jpg", "folder.jpg"))
        )
    }

    @Test
    fun `cover jpg alone is used`() {
        assertEquals(
            "cover.jpg",
            siblingCoverFileName(listOf("song.mp3", "cover.jpg"))
        )
    }

    @Test
    fun `matching is case insensitive and returns the real name`() {
        assertEquals(
            "FOLDER.JPG",
            siblingCoverFileName(listOf("song.mp3", "FOLDER.JPG"))
        )
        assertEquals(
            "Cover.Jpg",
            siblingCoverFileName(listOf("song.mp3", "Cover.Jpg"))
        )
    }

    @Test
    fun `no sibling cover returns null`() {
        assertNull(siblingCoverFileName(listOf("song.mp3", "other.jpg")))
        assertNull(siblingCoverFileName(emptyList()))
    }

    @Test
    fun `other image names are ignored`() {
        // front.jpg / album.png ليست من الاسمين المثبّتين.
        assertNull(siblingCoverFileName(listOf("front.jpg", "album.png", "cover.jpeg")))
    }
}
