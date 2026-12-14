package com.example.media

import android.app.Application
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
 * الجولة المستمرة 6: Streamable (منصة 15) بتحقق حي،
 * ولقطة إقلاع متوازية تساوي القراءات الست المتتالية.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ContinuousRound6Test {

    @Test
    fun `streamable id forms and parse`() {
        assertEquals("7d2df", extractStreamableId("https://streamable.com/7d2df"))
        assertEquals("7d2df", extractStreamableId("https://streamable.com/e/7d2df"))
        assertEquals(
            "69ixh",
            extractStreamableId("https://streamable.com/s/69ixh/dwrdve")
        )
        assertEquals(null, extractStreamableId("https://streamable.com/login"))
        assertEquals(null, extractStreamableId("https://streamable.com/"))
        assertEquals(
            "Streamable",
            detectExternalPlatform("https://streamable.com/7d2df")
        )
        assertTrue(isCanonicalVideoUrl("Streamable", "https://streamable.com/7d2df"))
        assertEquals(38, ExtractorSite.values().size) // الجولة 27ب: VK Video وVocaroo وiFunny
        // عينة بشكل واجهة البيانات الحقيقية (تحقق حي
        // 2026-12-12): mp4 ‏720 + mp4-mobile ‏360 بأحجام
        // فعلية، وoriginal بلا رابط يُستبعد.
        val outcome = parseStreamableVideo(
            """
            {"status":2,"title":"درس","thumbnail_url":"//cdn.example/i.jpg",
             "files":{
              "mp4":{"status":2,"url":"https://cdn.example/v.mp4",
                     "height":720,"width":1280,"size":1250941},
              "mp4-mobile":{"status":2,"url":"https://cdn.example/m.mp4",
                     "height":360,"width":640,"size":1298828},
              "original":{"height":720,"width":1280,"size":395}
             }}
            """.trimIndent()
        )
        val resolved = outcome as PlatformMediaOutcome.Resolved
        assertEquals("درس", resolved.title)
        assertEquals("https://cdn.example/i.jpg", resolved.thumbnailUrl)
        assertEquals(2, resolved.options.size)
        assertEquals(FacebookVideoQuality.P720, resolved.options[0].quality)
        assertEquals(1250941L, resolved.options[0].sizeBytes)
        assertEquals(FacebookVideoQuality.P360, resolved.options[1].quality)
    }

    @Test
    fun `startup snapshot equals sequential loads at scale`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        app.getSharedPreferences("media_player_storage", Context.MODE_PRIVATE)
            .edit().clear().commit()
        val db = Room.inMemoryDatabaseBuilder(
            app, AWLibraryDatabase::class.java
        ).build()
        val storage = LibraryPersistence(app, db)
        fun item(id: String, type: MediaType) = MediaItemData(
            id = id, title = "محاضرة $id", artistOrDesc = "الشيخ",
            mediaUri = "file:///x/$id.mp3", artworkUri = "",
            mediaType = type
        )
        storage.saveAudios((1..1800).map { item("a$it", MediaType.AUDIO) })
        storage.saveVideos((1..600).map { item("v$it", MediaType.VIDEO) })
        storage.saveDownloadedMedia(
            (1..200).map { item("d$it", MediaType.AUDIO) }
        )
        val sequentialMs = measureTimeMillis {
            storage.loadDownloadedMedia(); storage.loadVideos()
            storage.loadAudios(); storage.loadHistory()
            storage.loadDownloads(); storage.loadPlaylists()
        }
        lateinit var snapshot: LibraryPersistence.StartupSnapshot
        val snapshotMs = measureTimeMillis {
            snapshot = storage.loadStartupSnapshot()
        }
        println(
            "ROUND6 startup: sequential=${sequentialMs}ms " +
                "snapshot=${snapshotMs}ms"
        )
        assertEquals(1800, snapshot.audios.size)
        assertEquals(600, snapshot.videos.size)
        assertEquals(200, snapshot.downloaded.size)
        assertEquals(storage.loadAudios(), snapshot.audios)
        assertEquals(storage.loadVideos(), snapshot.videos)
        assertEquals(storage.loadPlaylists(), snapshot.playlists)
        assertTrue(snapshotMs < 5000)
    }
}
