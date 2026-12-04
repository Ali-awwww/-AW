package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اختبارات درز المعرّفات الحية للكنس (v1.0.17، البند 519/A6):
 * كنس الغلاف بعد المسح كان يستثني عناصر سجل التشغيل من
 * «الحيّة» فيفقد عنصر في «متابعة التشغيل الأخيرة» ملف غلافه.
 */
class LiveArtworkIdsTest {

    @Test
    fun `history ids are included`() {
        val live = collectLiveArtworkIds(
            libraryAudioIds = listOf("a1"),
            libraryVideoIds = listOf("v1"),
            scannedIds = listOf("s1"),
            playlistItemIds = listOf("p1"),
            downloadedIds = listOf("dl_x"),
            historyIds = listOf("h1", "h2")
        )
        assertTrue("h1" in live)
        assertTrue("h2" in live)
    }

    @Test
    fun `duplicates across lists collapse to one entry`() {
        val live = collectLiveArtworkIds(
            libraryAudioIds = listOf("a1", "shared"),
            libraryVideoIds = emptyList(),
            scannedIds = listOf("shared"),
            playlistItemIds = listOf("shared"),
            downloadedIds = emptyList(),
            historyIds = listOf("shared")
        )
        assertEquals(setOf("a1", "shared"), live)
    }

    @Test
    fun `empty inputs give an empty set`() {
        assertEquals(
            emptySet<String>(),
            collectLiveArtworkIds(
                libraryAudioIds = emptyList(),
                libraryVideoIds = emptyList(),
                scannedIds = emptyList(),
                playlistItemIds = emptyList(),
                downloadedIds = emptyList(),
                historyIds = emptyList()
            )
        )
    }
}
