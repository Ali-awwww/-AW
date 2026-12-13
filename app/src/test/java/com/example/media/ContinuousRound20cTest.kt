package com.example.media

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ui.components.isSupportedSubtitleFile
import com.example.ui.screens.audioSliderSeekTargetMs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * الجولة 20 (حزمة C) — عدّادات التشغيل داخل النسخ
 * الاحتياطي (باقي موثق من الجولة 17)، ومنزلق فيديو
 * بمدة مجهولة، وترجمة خارجية مدعومة الامتداد فقط،
 * وتمديد مؤقت بعد تجاوز موعده، ونقر الجاري في الطابور.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ContinuousRound20cTest {

    private lateinit var app: Application

    @Before
    fun setup() {
        app = ApplicationProvider.getApplicationContext()
    }

    private fun backupJson(
        playCounts: List<PlayCount> = emptyList()
    ): String = AppBackup.buildJson(
        audios = emptyList(),
        videos = emptyList(),
        downloaded = emptyList(),
        playlists = emptyList(),
        history = emptyList(),
        settings = emptyMap(),
        manualArtwork = emptyMap(),
        appVersion = "1.0.52",
        exportedAtMs = 123L,
        playCounts = playCounts
    )

    @Test
    fun `play counts round trip through backup`() {
        val counts = listOf(
            PlayCount("a1", MediaType.AUDIO, 7, 1_000L),
            PlayCount("v1", MediaType.VIDEO, 3, 2_000L),
            // المعرّف نفسه بنوعين عدّادان منفصلان.
            PlayCount("a1", MediaType.VIDEO, 1, 3_000L)
        )
        val parsed = AppBackup.parse(backupJson(counts))
        assertNotNull(parsed)
        parsed!!
        assertTrue(parsed.hasPlayCounts)
        assertEquals(counts.toSet(), parsed.playCounts.toSet())
        assertEquals(0, parsed.skippedEntries)
    }

    @Test
    fun `old backup without play counts parses and summary is honest`() {
        // نسخ قبل الجولة 20: لا حقل playCounts أصلاً.
        val json = backupJson().replace(
            "\"playCounts\":[]", "\"legacy\":0"
        )
        val parsed = AppBackup.parse(json)!!
        assertFalse(parsed.hasPlayCounts)
        assertTrue(parsed.playCounts.isEmpty())

        val summary = AppBackup.reportFor(
            audios = emptyList(),
            videos = emptyList(),
            downloaded = emptyList(),
            playlists = emptyList(),
            manualArtworkCount = 0,
            playCountsIncluded = parsed.hasPlayCounts
        ).summaryArabic(restored = true)
        assertTrue(summary.contains("لا يحمل عدّادات التشغيل"))
        assertTrue(summary.contains("بقيت عدّاداتك"))
    }

    @Test
    fun `invalid play count rows are skipped and duplicates keep max`() {
        val json = """
            {"format":"aw-player-backup","formatVersion":1,
             "playCounts":[
               {"itemId":"a1","mediaType":"AUDIO","count":2,"lastPlayedAtMs":10},
               {"itemId":"a1","mediaType":"AUDIO","count":9,"lastPlayedAtMs":20},
               {"itemId":"","mediaType":"AUDIO","count":5,"lastPlayedAtMs":10},
               {"itemId":"x","mediaType":"BOOK","count":5,"lastPlayedAtMs":10},
               {"itemId":"y","mediaType":"VIDEO","count":0,"lastPlayedAtMs":10},
               {"itemId":"z","mediaType":"VIDEO","count":5,"lastPlayedAtMs":-1},
               {"itemId":"w","mediaType":"VIDEO","count":9999999999,"lastPlayedAtMs":10}
             ]}
        """.trimIndent()
        val parsed = AppBackup.parse(json)!!
        assertTrue(parsed.hasPlayCounts)
        assertEquals(1, parsed.playCounts.size)
        assertEquals(9, parsed.playCounts.single().count)
        assertEquals(5, parsed.skippedEntries)
    }

    @Test
    fun `export summary counts play count entries`() {
        val summary = AppBackup.reportFor(
            audios = emptyList(),
            videos = emptyList(),
            downloaded = emptyList(),
            playlists = emptyList(),
            manualArtworkCount = 0,
            playCountEntries = 42,
            playCountsIncluded = true
        ).summaryArabic(restored = false)
        assertTrue(summary.contains("عدّادات التشغيل (42"))
    }

    @Test
    fun `savePlayCounts replaces stored counts atomically`() {
        val db = Room.inMemoryDatabaseBuilder(
            app, AWLibraryDatabase::class.java
        ).allowMainThreadQueries().build()
        try {
            val storage = LibraryPersistence(app, db)
            storage.savePlayCounts(
                listOf(PlayCount("old", MediaType.AUDIO, 5, 1L))
            )
            storage.savePlayCounts(
                listOf(
                    PlayCount("new", MediaType.VIDEO, 2, 2L),
                    // صف فاسد لا يدخل التخزين.
                    PlayCount("", MediaType.AUDIO, 3, 3L),
                    PlayCount("zero", MediaType.AUDIO, 0, 3L)
                )
            )
            val loaded = storage.loadPlayCounts()
            assertEquals(1, loaded.size)
            val entry = loaded.values.single()
            assertEquals("new", entry.itemId)
            assertEquals(MediaType.VIDEO, entry.mediaType)
            assertEquals(2, entry.count)
        } finally {
            db.close()
        }
    }

    @Test
    fun `video slider with unknown duration never seeks to zero`() {
        // الدرز نفسه الذي يستعمله منزلق الفيديو الآن.
        assertNull(audioSliderSeekTargetMs(0.5f, 0L))
        assertNull(audioSliderSeekTargetMs(1f, -1L))
        assertEquals(30_000L, audioSliderSeekTargetMs(0.5f, 60_000L))
    }

    @Test
    fun `only supported subtitle files are accepted`() {
        assertTrue(isSupportedSubtitleFile("lecture.srt", null))
        assertTrue(isSupportedSubtitleFile("LECTURE.VTT", null))
        assertTrue(isSupportedSubtitleFile("a.ass", null))
        assertTrue(isSupportedSubtitleFile("a.ssa", null))
        assertTrue(
            isSupportedSubtitleFile(
                null, "content://docs/sub.srt?x=1"
            )
        )
        assertFalse(isSupportedSubtitleFile("photo.jpg", null))
        assertFalse(isSupportedSubtitleFile("archive.zip", null))
        assertFalse(isSupportedSubtitleFile("noext", null))
        assertFalse(isSupportedSubtitleFile(null, null))
        assertFalse(
            isSupportedSubtitleFile(
                null, "content://docs/document/123"
            )
        )
    }

    @Test
    fun `sleep timer extension after overdue deadline extends from now`() {
        // موعد تجاوزه نوم الجهاز 10 دقائق: +5 منه كانت
        // تبقى ماضية فينتهي المؤقّت فوراً.
        val now = 1_000_000L
        val overdue = now - 600_000L
        assertEquals(
            now + 300_000L,
            sleepTimerExtendedDeadlineMs(overdue, now)
        )
        // موعد مستقبلي: التمديد منه كما كان.
        assertEquals(
            now + 600_000L,
            sleepTimerExtendedDeadlineMs(now + 300_000L, now)
        )
    }

    @Test
    fun `tapping current queue row toggles instead of restarting`() {
        assertTrue(queueTapTogglesCurrent(3, 3))
        assertFalse(queueTapTogglesCurrent(2, 3))
        assertFalse(queueTapTogglesCurrent(0, -1))
    }
}
