package com.example.media

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.system.measureTimeMillis

/**
 * الجولة المستمرة 7: Rumble وOK.ru (منصتان 16 و17)
 * بتحقق حي، وحفظ قوائم غير متزامن مجمّع بلا فقدان.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ContinuousRound7Test {

    @Test
    fun `rumble url forms and embed parse`() {
        assertEquals(
            "v1ioitr",
            extractRumbleEmbedId("https://rumble.com/embed/v1ioitr/?pub=xjrrg")
        )
        assertTrue(
            isRumbleVideoUrl(
                "https://rumble.com/v1laoqz-ft-mini-dr1-on-erc-timsav.html"
            )
        )
        assertEquals(
            "Rumble",
            detectExternalPlatform("https://rumble.com/embed/v1ioitr/")
        )
        assertTrue(
            isCanonicalVideoUrl(
                "Rumble",
                "https://rumble.com/v1laoqz-ft-mini-dr1.html"
            )
        )
        // عينة بشكل صفحة التضمين الحقيقية (تحقق حي
        // 2026-12-12): mp4 بالارتفاع مع الحجم الفعلي
        // وروابط مهربّة.
        val outcome = parseRumbleEmbedPage(
            """
            <html><head><title>FT Mini DR1 - Rumble</title></head>
            <body><script>var x={"author":{"name":"luvmy40"},
            "ua":{"mp4":{"360":{"url":"https:\/\/cdn.example\/v.baa.mp4",
            "meta":{"bitrate":636,"size":15414075}},
            "720":{"url":"https:\/\/cdn.example\/v.gaa.mp4",
            "meta":{"bitrate":1965,"size":47592982}}}}};
            </script></body></html>
            """.trimIndent()
        )
        val resolved = outcome as PlatformMediaOutcome.Resolved
        assertEquals("FT Mini DR1", resolved.title)
        assertEquals("luvmy40", resolved.author)
        assertEquals(2, resolved.options.size)
        assertEquals(FacebookVideoQuality.P720, resolved.options[0].quality)
        assertEquals(47592982L, resolved.options[0].sizeBytes)
        assertEquals("https://cdn.example/v.gaa.mp4", resolved.options[0].url)
        assertEquals(FacebookVideoQuality.P360, resolved.options[1].quality)
    }

    @Test
    fun `ok ru url forms and embed parse`() {
        assertEquals(
            "1385206973937",
            extractOkRuVideoId("https://ok.ru/video/1385206973937")
        )
        assertEquals(
            "1385206973937",
            extractOkRuVideoId("https://m.ok.ru/videoembed/1385206973937")
        )
        assertEquals(
            "OK.ru",
            detectExternalPlatform("https://ok.ru/video/1385206973937")
        )
        assertEquals(37, ExtractorSite.values().size) // الجولة 27ب: VK Video وVocaroo وiFunny
        // عينة بشكل صفحة التضمين الحقيقية (تحقق حي
        // 2026-12-12): data-options مهربّة HTML وmetadata
        // كائن بقائمة videos بالأسماء.
        val outcome = parseOkRuEmbedPage(
            """
            <div data-options="{&quot;flashvars&quot;:{&quot;metadata&quot;:
            {&quot;movie&quot;:{&quot;title&quot;:&quot;درس&quot;,
            &quot;poster&quot;:&quot;https://iv.example/p.jpg&quot;},
            &quot;author&quot;:{&quot;name&quot;:&quot;قناة&quot;},
            &quot;videos&quot;:[
            {&quot;name&quot;:&quot;mobile&quot;,&quot;url&quot;:&quot;https://vd695.okcdn.ru/m&quot;},
            {&quot;name&quot;:&quot;low&quot;,&quot;url&quot;:&quot;https://vd695.okcdn.ru/l&quot;},
            {&quot;name&quot;:&quot;hd&quot;,&quot;url&quot;:&quot;https://vd695.okcdn.ru/h&quot;}]}}}"></div>
            """.trimIndent()
        )
        val resolved = outcome as PlatformMediaOutcome.Resolved
        assertEquals("درس", resolved.title)
        assertEquals("قناة", resolved.author)
        assertEquals("https://iv.example/p.jpg", resolved.thumbnailUrl)
        assertEquals(3, resolved.options.size)
        assertEquals(FacebookVideoQuality.P720, resolved.options[0].quality)
        assertEquals(FacebookVideoQuality.P360, resolved.options[1].quality)
        assertEquals(FacebookVideoQuality.SD, resolved.options[2].quality)
    }

    @Test
    fun `async batched save keeps latest state and sync cancels pending`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(
            context, AWLibraryDatabase::class.java
        ).allowMainThreadQueries().build()
        val storage = LibraryPersistence(context, db)
        fun item(id: String) = MediaItemData(
            id = id, title = "t$id", artistOrDesc = "",
            mediaUri = "file:///$id.mp4", artworkUri = "",
            durationMs = 1000, mediaType = MediaType.VIDEO,
            category = "General", isFavorite = false, isLocal = true
        )
        val big = (1..2600).map { item("v$it") }
        val syncMs = measureTimeMillis { storage.saveVideos(big) }
        val asyncMs = measureTimeMillis {
            storage.saveVideosAsync(big)
            storage.saveVideosAsync(big.drop(100))
            storage.saveVideosAsync(listOf(item("only")))
        }
        storage.flushPendingSaves()
        assertEquals(listOf("only"), storage.loadVideos().map { it.id })
        // حفظ متزامن بعد معلّق: المعلّق القديم لا يكتب فوقه.
        storage.saveVideosAsync(big)
        storage.saveVideos(listOf(item("sync")))
        storage.flushPendingSaves()
        assertEquals(listOf("sync"), storage.loadVideos().map { it.id })
        println("ROUND7 save sync=${syncMs}ms asyncEnqueue=${asyncMs}ms")
        db.close()
    }
}
