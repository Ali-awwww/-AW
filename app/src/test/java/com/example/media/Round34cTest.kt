package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 34 (حزمة ج) — عيوب منطق من طابور كونان:
 * 1) هوية مقطع القائمة بالنوع+المعرّف.
 */
class Round34cTest {

    private fun item(
        id: String,
        type: MediaType,
        title: String = id
    ) = MediaItemData(
        id = id,
        title = title,
        artistOrDesc = "",
        mediaUri = "content://media/$id",
        artworkUri = "",
        mediaType = type
    )

    // ---- 1) هوية القائمة: صوت وفيديو بنفس المعرّف ----

    @Test
    fun `merge keeps audio and video sharing an id`() {
        val audio = item("42", MediaType.AUDIO, "صوت")
        val video = item("42", MediaType.VIDEO, "فيديو")
        val merged = mergeLibraryItems(listOf(audio), listOf(video))
        assertEquals(listOf(audio, video), merged)
    }

    @Test
    fun `library filter hides only the same type and id`() {
        val audio = item("42", MediaType.AUDIO, "صوت")
        val video = item("42", MediaType.VIDEO, "فيديو")
        val available = libraryItemsNotInPlaylist(
            listOf(audio, video),
            listOf(audio)
        )
        assertEquals(listOf(video), available)
    }

    @Test
    fun `add allows second type with same id but not a true duplicate`() {
        val audio = item("42", MediaType.AUDIO, "صوت")
        val video = item("42", MediaType.VIDEO, "فيديو")
        assertEquals(
            listOf(video),
            playlistItemsToAdd(listOf(audio), listOf(video, audio, video))
        )
    }

    @Test
    fun `removal removes only the named type`() {
        val audio = item("42", MediaType.AUDIO, "صوت")
        val video = item("42", MediaType.VIDEO, "فيديو")
        assertEquals(
            listOf(video),
            playlistItemsAfterRemoval(
                listOf(audio, video), MediaType.AUDIO, "42"
            )
        )
        assertEquals(
            listOf(audio),
            playlistItemsAfterRemoval(
                listOf(audio, video), MediaType.VIDEO, "42"
            )
        )
    }
}
