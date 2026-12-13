package com.example.media

import com.example.ui.screens.trackOccurrences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 18 (حزمة B) — مجلد الشخص: مفاتيح صفوف بترتيب
 * ظهور المعرّف لا بالموضع المطلق، وإحصاءات بطاقة
 * مخزّنة كسولاً مرة واحدة بدل مسح آلاف المقاطع عند كل
 * إعادة تركيب. قائمة مجلد الشخص الكسولة نفسها من
 * الجولة 16، ونقرة النسخة المكررة من ظهورها تُختبر
 * واجهةً في Round18bUiTest.
 */
class ContinuousRound18bTest {

    private fun item(
        id: String,
        durationMs: Long = 600_000,
        mediaType: MediaType = MediaType.AUDIO,
        artworkUri: String = ""
    ) = MediaItemData(
        id = id,
        title = "مقطع $id",
        artistOrDesc = "سمير مصطفى",
        mediaUri = "content://media/$id",
        artworkUri = artworkUri,
        durationMs = durationMs,
        mediaType = mediaType
    )

    @Test
    fun `occurrences count repeats per id in order`() {
        assertEquals(
            listOf(0, 0, 1, 0, 2),
            trackOccurrences(listOf("a", "b", "a", "c", "a"))
        )
        assertEquals(emptyList<Int>(), trackOccurrences(emptyList()))
        assertEquals(
            listOf(0, 1, 2, 3),
            trackOccurrences(listOf("x", "x", "x", "x"))
        )
    }

    @Test
    fun `inserting at top keeps existing row keys stable`() {
        val before = listOf("a", "dup", "b", "dup")
        val after = listOf("new") + before
        fun keys(ids: List<String>) =
            ids.zip(trackOccurrences(ids)) { id, occ -> "$id#$occ" }
        // كل مفتاح قديم يبقى كما هو رغم انزياح المواضع —
        // بمفتاح الموضع المطلق كانت كلها تتغير.
        assertEquals(keys(before), keys(after).drop(1))
        assertTrue(keys(after).toSet().size == after.size)
    }

    @Test
    fun `person group header stats are computed once and correct`() {
        val cover = item("c", durationMs = 300, artworkUri = "content://art/c")
        val group = PersonFolderGroup(
            key = "samir",
            name = "سمير مصطفى",
            channelName = "سمير مصطفى",
            tracks = listOf(
                item("a", durationMs = 100),
                item("v", durationMs = 200, mediaType = MediaType.VIDEO),
                cover
            ),
            signals = setOf(PersonSignal.NAME),
            confidence = PersonFolderConfidence.HIGH,
            nameSource = ArtistNameSource.METADATA
        )
        assertEquals(2, group.audioCount)
        assertEquals(1, group.videoCount)
        assertEquals(600L, group.totalDurationMs)
        assertSame(cover, group.coverTrack)
        // القيم نفسها عند الوصول الثاني (مخزّنة لا معاد حسابها).
        assertEquals(600L, group.totalDurationMs)
    }

    @Test
    fun `speaker album tracks list is cached not rebuilt per access`() {
        val dup = item("dup", durationMs = 100)
        val album = SpeakerAlbumView(
            def = SpeakerAlbumDef(id = "alb1", name = "سمير مصطفى"),
            assignments = listOf(
                AlbumTrackAssignment(dup, "alb1", AlbumAssignReason.VOICE),
                AlbumTrackAssignment(
                    item("v", durationMs = 200, mediaType = MediaType.VIDEO),
                    "alb1",
                    AlbumAssignReason.CONFIRMED
                ),
                AlbumTrackAssignment(dup, "alb1", AlbumAssignReason.VOICE)
            )
        )
        // الهوية نفسها: لا قائمة آلاف تُبنى عند كل وصول.
        assertSame(album.tracks, album.tracks)
        assertEquals(listOf("dup", "v", "dup"), album.tracks.map { it.id })
        assertEquals(2, album.audioCount)
        assertEquals(1, album.videoCount)
        assertEquals(1, album.confirmedCount)
        assertEquals(400L, album.totalDurationMs)
    }
}
