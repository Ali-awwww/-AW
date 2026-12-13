package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * فرز الصوتيات في ألبوم لكل شخص (بأمر علي 2026-12-11):
 * الوسم أولاً، ثم مجلد الملف، ثم نمط اسم الملف، ثم
 * «غير معروف» — دون استبعاد أي مقطع ودون اختراع أسماء.
 */
class ArtistAlbumsGroupingTest {

    private fun item(
        id: String,
        title: String = "مقطع $id",
        artist: String = "",
        album: String = "",
        mediaUri: String = "content://media/external/audio/media/$id",
        mediaType: MediaType = MediaType.AUDIO,
        artworkUri: String = ""
    ) = MediaItemData(
        id = id, title = title, artistOrDesc = "",
        mediaUri = mediaUri, artworkUri = artworkUri,
        mediaType = mediaType, artist = artist, album = album
    )

    @Test
    fun `metadata artist wins over folder and file name`() {
        val track = item(
            id = "1", artist = "الشيخ ابن عثيمين",
            mediaUri = "file:///storage/emulated/0/الشيخ الفوزان/الشيخ الألباني - شرح.mp3"
        )
        assertEquals(
            "الشيخ ابن عثيمين" to ArtistNameSource.METADATA,
            resolveArtistName(track)
        )
    }

    @Test
    fun `generic metadata falls through to folder`() {
        val track = item(
            id = "1", artist = "<unknown>",
            mediaUri = "file:///storage/emulated/0/Music/الشيخ ابن باز/فتاوى.mp3"
        )
        assertEquals(
            "الشيخ ابن باز" to ArtistNameSource.FOLDER,
            resolveArtistName(track)
        )
    }

    @Test
    fun `saf document uri folder is resolved`() {
        val track = item(
            id = "1",
            mediaUri = "content://com.android.externalstorage.documents/tree/" +
                "primary%3A%D8%A7%D9%84%D8%B4%D9%8A%D8%AE%20%D8%A7%D9%84%D8%A3%D9%84%D8%A8%D8%A7%D9%86%D9%8A" +
                "/document/primary%3A%D8%A7%D9%84%D8%B4%D9%8A%D8%AE%20%D8%A7%D9%84%D8%A3%D9%84%D8%A8%D8%A7%D9%86%D9%8A%2F%D8%B3%D9%84%D8%B3%D9%84%D8%A9.mp3"
        )
        val (name, source) = resolveArtistName(track)
        assertEquals(ArtistNameSource.FOLDER, source)
        assertTrue(name.contains("الألباني"))
    }

    @Test
    fun `generic download folder falls through to file name pattern`() {
        val track = item(
            id = "1",
            mediaUri = "file:///storage/emulated/0/Download/الشيخ صالح الفوزان - شرح كتاب التوحيد.mp3"
        )
        assertEquals(
            "الشيخ صالح الفوزان" to ArtistNameSource.FILE_NAME,
            resolveArtistName(track)
        )
    }

    @Test
    fun `title pattern used when no file path`() {
        val track = item(id = "1", title = "القارئ مشاري العفاسي - سورة الكهف")
        assertEquals(
            "القارئ مشاري العفاسي" to ArtistNameSource.FILE_NAME,
            resolveArtistName(track)
        )
    }

    @Test
    fun `content title is not guessed as a person`() {
        val track = item(id = "1", title = "سورة الكهف - تلاوة خاشعة")
        assertEquals("" to ArtistNameSource.UNKNOWN, resolveArtistName(track))
    }

    @Test
    fun `no tag folder or pattern goes to unknown`() {
        val track = item(id = "1", title = "تسجيل صوتي")
        assertEquals("" to ArtistNameSource.UNKNOWN, resolveArtistName(track))
    }



}
