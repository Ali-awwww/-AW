package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة المستمرة 3: مكتبة كبيرة الحجم (آلاف المقاطع) في
 * التجميع والبحث والفرز — قياس زمني بسقف سخي يصيد
 * التربيعي/التكعيبي لا فروق أجهزة، مع صحة النتيجة.
 */
class ContinuousRound3Test {

    private fun item(
        id: String,
        title: String,
        artist: String = "",
        album: String = "",
        mediaType: MediaType = MediaType.AUDIO
    ) = MediaItemData(
        id = id, title = title, artistOrDesc = artist,
        mediaUri = "content://media/external/audio/media/$id",
        artworkUri = "", durationMs = 1_800_000L,
        mediaType = mediaType, artist = artist, album = album,
        addedAtMs = id.hashCode().toLong()
    )

    @Test
    fun `person grouping stays fast with thousands of tracks`() {
        // 300 شخص مسمّى + 1500 مقطع بلا اسم: حلقة
        // «اسم معروف داخل عنوان مجهول» كانت تفحص عضوية
        // القائمة (O(n)) وتوحّد الاسم من جديد لكل زوج —
        // تكعيبي عملياً عند هذا الحجم.
        val named = (1..300).map { i ->
            item("n$i", "محاضرة $i", artist = "الشيخ رقم$i الحلبي")
        }
        val unnamed = (1..1500).map { i ->
            item("u$i", "تسجيل صوتي $i")
        }
        val start = System.nanoTime()
        val result = groupPersonFolders(named + unnamed)
        val elapsedMs = (System.nanoTime() - start) / 1_000_000
        println("groupPersonFolders 1800 tracks: ${elapsedMs}ms")
        assertEquals(1800, result.groups.sumOf { it.tracks.size })
        assertTrue(
            "grouping 1800 tracks took ${elapsedMs}ms",
            elapsedMs < 1500
        )
    }

    @Test
    fun `album grouping and title sort stay fast with ten thousand tracks`() {
        val items = (1..10_000).map { i ->
            item(
                "a$i", "مقطع رقم ${10_000 - i}",
                artist = "فنان ${i % 200}", album = "ألبوم ${i % 500}"
            )
        }
        val start = System.nanoTime()
        val albums = groupAlbums(items)
        val sorted = sortLibraryItems(items, LibrarySort.TITLE)
        val elapsedMs = (System.nanoTime() - start) / 1_000_000
        println("groupAlbums+sort 10000 tracks: ${elapsedMs}ms")
        assertEquals(500, albums.size)
        assertEquals(10_000, sorted.size)
        assertTrue("albums+sort took ${elapsedMs}ms", elapsedMs < 3000)
    }

    // ---- الزر العائم ينكمش بالتمرير (الجولة 3) ----

    @Test
    fun `fab collapses scrolling down and expands scrolling up or at top`() {
        val state = com.example.ui.components.FabScrollState(thresholdPx = 48)
        assertTrue(state.expanded)
        // حركة صغيرة تحت العتبة: لا رفرفة.
        assertTrue(state.onScroll(0, 30))
        // تجاوز العتبة للأسفل: ينكمش.
        assertFalse(state.onScroll(0, 120))
        // استمرار للأسفل: يبقى منكمشاً.
        assertFalse(state.onScroll(3, 40))
        assertFalse(state.onScroll(5, 10))
        // صعود واضح: يتوسّع.
        assertTrue(state.onScroll(4, 0))
        // نزول ثم عودة للقمة: يتوسّع دائماً.
        assertFalse(state.onScroll(6, 0))
        assertTrue(state.onScroll(0, 0))
    }

    // ---- غلاف التحميل (الجولة 3) ----

    @Test
    fun `cover url and content type seams reject non images`() {
        assertTrue(isPlausibleCoverUrl("https://cdn.example.com/cover.jpg"))
        assertTrue(isPlausibleCoverUrl(" http://cdn.example.com/c.jpg "))
        assertFalse(isPlausibleCoverUrl(""))
        assertFalse(isPlausibleCoverUrl("file:///etc/passwd"))
        assertFalse(isPlausibleCoverUrl("content://media/external/images/1"))
        assertTrue(isCoverContentType("image/jpeg"))
        assertTrue(isCoverContentType("image/webp; charset=binary"))
        assertTrue(isCoverContentType(null))
        assertFalse(isCoverContentType("text/html; charset=utf-8"))
        assertFalse(isCoverContentType("video/mp4"))
    }

    @Test
    fun `og image extracted for facebook instagram tiktok covers`() {
        val html = """<html><head>
            <meta property="og:image" content="https://cdn.example.com/poster.jpg?a=1&amp;b=2" />
            </head></html>"""
        assertEquals(
            "https://cdn.example.com/poster.jpg?a=1&b=2",
            extractOgMeta(html, "image")
        )
        assertNull(extractOgMeta("<html></html>", "image"))
    }

    @Test
    fun `download json carries thumbnail url and old json defaults empty`() {
        val (items, skipped) = parseDownloadJsonArray(
            """[{"id":"1","url":"https://x/v.mp4","fileName":"v.mp4",
                "status":"PAUSED","mediaType":"VIDEO",
                "thumbnailUrl":"https://cdn.example.com/c.jpg"},
               {"id":"2","url":"https://x/a.mp3","fileName":"a.mp3",
                "status":"PAUSED","mediaType":"AUDIO"}]"""
        )
        assertEquals(0, skipped)
        assertEquals("https://cdn.example.com/c.jpg", items[0].thumbnailUrl)
        assertEquals("", items[1].thumbnailUrl)
    }
}
