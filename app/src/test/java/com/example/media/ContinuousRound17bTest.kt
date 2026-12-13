package com.example.media

import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 17 (حزمة B) — دروز نقية: القائمتان الذكيتان
 * (تدقيق P3 بند 50) وبوابتهما، وحارس عدّ بدء التشغيل.
 * حذف JSON القديم (بند 54) وترحيل v10 في اختبارات
 * Robolectric، وكسل الألبومات (بند 22) في اختبار واجهة.
 */
class ContinuousRound17bTest {

    private fun item(
        id: String,
        title: String = id,
        type: MediaType = MediaType.AUDIO,
        addedAtMs: Long = 0L
    ) = MediaItemData(
        id = id,
        title = title,
        artistOrDesc = "فنان",
        mediaUri = "content://media/$id",
        artworkUri = "",
        mediaType = type,
        addedAtMs = addedAtMs
    )

    private fun count(
        item: MediaItemData,
        count: Int,
        lastPlayedAtMs: Long
    ) = playCountKey(item.mediaType, item.id) to PlayCount(
        itemId = item.id,
        mediaType = item.mediaType,
        count = count,
        lastPlayedAtMs = lastPlayedAtMs
    )

    @Test
    fun `most played sorts by count then recency and skips uncounted`() {
        val a = item("a", "أ")
        val b = item("b", "ب")
        val c = item("c", "ج")
        val never = item("d", "د")
        val smart = buildSmartPlaylists(
            items = listOf(a, b, c, never),
            playCounts = mapOf(
                count(a, 3, 100L),
                count(b, 5, 50L),
                count(c, 5, 200L)
            )
        )
        val most = smart.first { it.id == SMART_MOST_PLAYED_ID }
        // 5 قبل 3، وعند التساوي الأحدث تشغيلاً أولاً،
        // ومن لم يُعَدّ له تشغيل لا يدخل أصلاً.
        assertEquals(listOf("c", "b", "a"), most.items.map { it.id })
        assertTrue(most.description.contains("يبدأ من الآن"))
    }

    @Test
    fun `most played is empty before any counted play`() {
        val smart = buildSmartPlaylists(
            items = listOf(item("a", addedAtMs = 10L)),
            playCounts = emptyMap()
        )
        assertTrue(
            smart.first { it.id == SMART_MOST_PLAYED_ID }
                .items.isEmpty()
        )
    }

    @Test
    fun `recently added uses real added stamp and skips unstamped`() {
        val old = item("old", addedAtMs = 100L)
        val new = item("new", addedAtMs = 300L)
        val mid = item("mid", addedAtMs = 200L)
        val unstamped = item("legacy", addedAtMs = 0L)
        val smart = buildSmartPlaylists(
            items = listOf(old, unstamped, new, mid),
            playCounts = emptyMap()
        )
        val recent = smart.first {
            it.id == SMART_RECENTLY_ADDED_ID
        }
        assertEquals(
            listOf("new", "mid", "old"),
            recent.items.map { it.id }
        )
    }

    @Test
    fun `same id in audio and video counts separately`() {
        val audio = item("x", "صوت", MediaType.AUDIO)
        val video = item("x", "فيديو", MediaType.VIDEO)
        val smart = buildSmartPlaylists(
            items = listOf(audio, video),
            playCounts = mapOf(count(video, 2, 100L))
        )
        val most = smart.first { it.id == SMART_MOST_PLAYED_ID }
        assertEquals(1, most.items.size)
        assertEquals(MediaType.VIDEO, most.items.single().mediaType)
    }

    @Test
    fun `smart lists are capped`() {
        val items = (1..150).map {
            item("i$it", addedAtMs = it.toLong())
        }
        val smart = buildSmartPlaylists(items, emptyMap())
        assertEquals(
            SMART_PLAYLIST_LIMIT,
            smart.first { it.id == SMART_RECENTLY_ADDED_ID }
                .items.size
        )
    }

    @Test
    fun `smart playlists reject manual add and remove`() {
        val smart = buildSmartPlaylists(emptyList(), emptyMap())
        for (playlist in smart) {
            assertTrue(isSmartPlaylistId(playlist.id))
            assertFalse(canManuallyAddToPlaylist(playlist))
            assertFalse(canManuallyRemoveFromPlaylist(playlist))
            assertTrue(
                manualPlaylistAddRejectionNote(playlist)
                    ?.contains("ذكية") == true
            )
        }
        assertFalse(isSmartPlaylistId("fav_playlist"))
        assertTrue(
            canManuallyAddToPlaylist(
                Playlist(id = "mine", name = "قائمتي")
            )
        )
    }

    @Test
    fun `play start counting needs transition and play intent`() {
        // تقدّم تلقائي وتكرار وقفز بنية تشغيل تُعَدّ.
        assertTrue(
            shouldCountPlayStart(
                Player.MEDIA_ITEM_TRANSITION_REASON_AUTO, true
            )
        )
        assertTrue(
            shouldCountPlayStart(
                Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT, true
            )
        )
        assertTrue(
            shouldCountPlayStart(
                Player.MEDIA_ITEM_TRANSITION_REASON_SEEK, true
            )
        )
        // إعادة بناء طابور (خلط/تعديل) لا تُعَدّ.
        assertFalse(
            shouldCountPlayStart(
                Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED,
                true
            )
        )
        // قفز أثناء إيقاف مؤقت لا يُعَدّ.
        assertFalse(
            shouldCountPlayStart(
                Player.MEDIA_ITEM_TRANSITION_REASON_SEEK, false
            )
        )
        assertFalse(
            shouldCountPlayStart(
                Player.MEDIA_ITEM_TRANSITION_REASON_AUTO, false
            )
        )
    }
}
