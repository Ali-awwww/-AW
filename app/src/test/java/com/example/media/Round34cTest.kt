package com.example.media

import org.junit.Assert.assertArrayEquals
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

    // ---- 2) SAF: فشل فتح الإخراج لا يحذف السابق ----

    @Test
    fun `saf openOutput failure keeps oversized previous untouched`() {
        val previous = ByteArray(4096) { 7 }
        var content = previous.copyOf()
        var deleteCalled = false
        val dir = java.nio.file.Files
            .createTempDirectory("saf34c").toFile()
        try {
            val result = atomicSafWrite(
                newBytes = "new-backup".toByteArray(),
                stagingDir = dir,
                // السابق أكبر من سقف الحفظ: TOO_LARGE.
                maxPreserveBytes = 64L,
                openInput = {
                    java.io.ByteArrayInputStream(content)
                },
                openOutput = {
                    throw java.io.IOException("provider refused")
                },
                deleteTarget = {
                    deleteCalled = true
                    content = ByteArray(0)
                    true
                }
            )
            assertEquals(
                SafExportOutcome.FAILED_PREVIOUS_RESTORED,
                result.outcome
            )
            assertFalse(deleteCalled)
            assertArrayEquals(previous, content)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `saf null output keeps unreadable previous untouched`() {
        var deleteCalled = false
        val dir = java.nio.file.Files
            .createTempDirectory("saf34c").toFile()
        try {
            val result = atomicSafWrite(
                newBytes = "new-backup".toByteArray(),
                stagingDir = dir,
                maxPreserveBytes = 1024L,
                openInput = { null },
                openOutput = { null },
                deleteTarget = {
                    deleteCalled = true
                    true
                }
            )
            assertEquals(
                SafExportOutcome.FAILED_PREVIOUS_RESTORED,
                result.outcome
            )
            assertFalse(deleteCalled)
        } finally {
            dir.deleteRecursively()
        }
    }

    // ---- 6) الوسوم الجماعية: الألبوم وحده لا يمس الشخص ----

    @Test
    fun `bulk album only edit leaves artist untouched`() {
        val track = item("1", MediaType.AUDIO, "محاضرة").copy(
            artist = "سمير مصطفى",
            album = "قديم",
            manualArtist = "سمير مصطفى"
        )
        // حالة الحوار بعد تفعيل الألبوم وحده (الشخص
        // معطّل كما يفتح الحوار الآن).
        val edit = bulkEditFromFields(
            setArtist = false, artist = "",
            setAlbum = true, album = "جديد",
            mediaType = MediaType.AUDIO
        )
        assertEquals(null, edit.artist)
        val edited = bulkEditedLibraryItem(track, edit)
        assertEquals("سمير مصطفى", edited.artist)
        assertEquals("سمير مصطفى", edited.manualArtist)
        assertEquals("جديد", edited.album)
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
