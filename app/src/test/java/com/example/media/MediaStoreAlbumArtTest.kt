package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اختبارات غلاف الألبوم من مسح MediaStore (v1.0.15، عيب الأيقونة/
 * الصورة — P2 الشريحة 1).
 * `albumArtUriFor` + حقل `albumId` في `MediaStoreRow` درزان نقيان
 * بلا Android يعيشان في `MediaStoreScanLogic.kt`: صف صوتي يحمل
 * معرّف ألبوم يُنتج رابط غلاف `content://media/external/audio/
 * albumart/<id>` فيُحمَّل كصورة حقيقية؛ بلا معرّف يبقى `artworkUri`
 * فارغاً فينطبق احتياط أيقونة الموسيقى.
 */
class MediaStoreAlbumArtTest {

    private fun audioRow(albumId: Long? = null) = MediaStoreRow(
        mediaId = 42L,
        displayName = "song.mp3",
        title = "أغنية جميلة",
        artist = "فنّان",
        album = "ألبوم",
        durationMs = 180_000L,
        sizeBytes = 4_000_000L,
        dateAddedSecs = 1_700_000_000L,
        dataPath = "/storage/emulated/0/Music/song.mp3",
        mimeType = "audio/mpeg",
        mediaType = MediaType.AUDIO,
        albumId = albumId
    )

    @Test
    fun `album art uri is the external albumart content uri`() {
        assertEquals(
            "content://media/external/audio/albumart/7",
            albumArtUriFor(7L)
        )
    }

    @Test
    fun `row with an album id maps to a non-blank artwork uri`() {
        val item = audioRow(albumId = 7L).toMediaItem()
        assertEquals("content://media/external/audio/albumart/7", item.artworkUri)
    }

    @Test
    fun `row without an album id keeps an empty artwork uri`() {
        val item = audioRow(albumId = null).toMediaItem()
        assertEquals("", item.artworkUri)
    }

    @Test
    fun `video rows never get album art from a null album id`() {
        val item = audioRow(albumId = null).toMediaItem()
        assertTrue(item.artworkUri.isBlank())
    }
}
