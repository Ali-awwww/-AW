package com.example.media

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اختبارات درز إزالة تكرار توليد مصغّرات الفيديو (v1.0.16،
 * عيب الأيقونة/الصورة — P2 الشريحة 2). `generateVideoThumbnail`
 * نفسه يحتاج Android (ContentResolver / MediaMetadataRetriever)
 * فلا يُختبر JVM؛ أما قرار البدء — فيديو بلا غلاف وليس قيد
 * التوليد — فدرز نقي يُختبر هنا.
 */
class VideoThumbnailDedupTest {

    @Test
    fun `video without artwork and not in flight should start`() {
        assertTrue(
            shouldStartThumbnailGeneration(
                inFlightIds = emptySet(),
                itemId = "mediastore_video_42",
                mediaType = MediaType.VIDEO,
                artworkUri = ""
            )
        )
    }

    @Test
    fun `audio never starts thumbnail generation`() {
        assertFalse(
            shouldStartThumbnailGeneration(
                inFlightIds = emptySet(),
                itemId = "mediastore_audio_7",
                mediaType = MediaType.AUDIO,
                artworkUri = ""
            )
        )
    }

    @Test
    fun `video with artwork already never starts`() {
        assertFalse(
            shouldStartThumbnailGeneration(
                inFlightIds = emptySet(),
                itemId = "mediastore_video_42",
                mediaType = MediaType.VIDEO,
                artworkUri = "file:///artwork/vthumb_mediastore_video_42.jpg"
            )
        )
    }

    @Test
    fun `video already in flight never starts again`() {
        assertFalse(
            shouldStartThumbnailGeneration(
                inFlightIds = setOf("mediastore_video_42"),
                itemId = "mediastore_video_42",
                mediaType = MediaType.VIDEO,
                artworkUri = ""
            )
        )
    }

    @Test
    fun `another video in flight does not block this video`() {
        assertTrue(
            shouldStartThumbnailGeneration(
                inFlightIds = setOf("mediastore_video_43"),
                itemId = "mediastore_video_42",
                mediaType = MediaType.VIDEO,
                artworkUri = ""
            )
        )
    }
}
