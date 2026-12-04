package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * اختبارات درزي ملف الغلاف المفقود (v1.0.17، البند 514/A1):
 * «رابط غير فارغ لكن ملفه غير موجود» يُعامل كفارغ عند العرض/
 * التوليد — فالإخلاء (200 ملف / 50MB) لا يترك `artworkUri`
 * معلّقاً بلا إعادة توليد أبداً.
 *
 * القاعدة: يُحكَم فقط على روابط ملفات ذاكرتنا (`file://` +
 * `art_`/`vthumb_` + `.jpg`)؛ روابط غلاف الألبوم من MediaStore
 * (`content://…/albumart/…`) وأي رابط آخر لا تُحكَم هنا أبداً.
 */
class ArtworkCacheFileMissingTest {

    @Test
    fun `embedded cache file uri is recognised`() {
        assertTrue(isArtworkCacheFileUri("file:///data/data/app/cache/artwork/art_abc123.jpg"))
    }

    @Test
    fun `video thumb cache file uri is recognised`() {
        assertTrue(isArtworkCacheFileUri("file:///data/data/app/cache/artwork/vthumb_mediastore_video_42.jpg"))
    }

    @Test
    fun `mediastore album art uri is not a cache file`() {
        assertFalse(isArtworkCacheFileUri("content://media/external/audio/albumart/7"))
    }

    @Test
    fun `blank uri is not a cache file`() {
        assertFalse(isArtworkCacheFileUri(""))
    }

    @Test
    fun `other file uri is not a cache file`() {
        assertFalse(isArtworkCacheFileUri("file:///storage/emulated/0/Music/cover.jpg"))
    }

    @Test
    fun `cache prefix with other extension is not a cache file`() {
        assertFalse(isArtworkCacheFileUri("file:///data/data/app/cache/artwork/art_abc123.png"))
    }

    @Test
    fun `existing cache file is not missing`() {
        val dir = java.nio.file.Files.createTempDirectory("artwork-test").toFile()
        try {
            val file = File(dir, "art_abc123.jpg")
            file.writeBytes(byteArrayOf(1, 2, 3))
            assertFalse(artworkCacheFileMissing("file://${file.absolutePath}"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `deleted cache file is missing`() {
        val dir = java.nio.file.Files.createTempDirectory("artwork-test").toFile()
        try {
            val file = File(dir, "vthumb_video_9.jpg")
            file.writeBytes(byteArrayOf(1, 2, 3))
            val uri = "file://${file.absolutePath}"
            assertFalse(artworkCacheFileMissing(uri))
            assertTrue(file.delete())
            assertTrue(artworkCacheFileMissing(uri))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `non cache uri is never reported missing`() {
        // غلاف ألبوم MediaStore أو رابط بث: لا ملف محلي يُفحص.
        assertFalse(artworkCacheFileMissing("content://media/external/audio/albumart/7"))
        assertFalse(artworkCacheFileMissing("https://example.com/cover.jpg"))
        assertFalse(artworkCacheFileMissing(""))
    }
}
