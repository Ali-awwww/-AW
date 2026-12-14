package com.example.media

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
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
import java.io.File

/**
 * الجولة 12 (P0-9) — النسخ الاحتياطي داخل التطبيق:
 * ذهاب وإياب كامل (مكتبة/قوائم/إعدادات/أغلفة يدوية)،
 * رفض ملف غريب قبل لمس البيانات، وعدّ روابط SAF التي
 * لا تنتقل منحتها بدل فقدان صامت.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AppBackupTest {

    private lateinit var app: Application

    @Before
    fun setup() {
        app = ApplicationProvider.getApplicationContext()
    }

    private fun item(
        id: String,
        uri: String = "content://media/external/audio/media/$id",
        artwork: String = "",
        type: MediaType = MediaType.AUDIO
    ) = MediaItemData(
        id = id,
        title = "مقطع $id",
        artistOrDesc = "فنان",
        mediaUri = uri,
        artworkUri = artwork,
        durationMs = 1000L,
        mediaType = type,
        isFavorite = true,
        sourceChannel = "قناة"
    )

    private val jpegBytes = byteArrayOf(
        0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3
    )

    private fun sampleJson(): String = AppBackup.buildJson(
        audios = listOf(item("a1", artwork = "file:///old/cache/artwork/manual_a1.jpg")),
        videos = listOf(item("v1", type = MediaType.VIDEO)),
        downloaded = listOf(item("d1", uri = "content://media/external/video/media/9")),
        playlists = listOf(
            Playlist(
                id = "pl1",
                name = "قائمتي",
                items = listOf(item("a1")),
                checkpoint = PlaylistCheckpoint("pl1", "a1", "مقطع a1", 500L, 1000L, 7L),
                sourceTreeUri = "content://com.android.externalstorage.documents/tree/primary%3AMusic"
            )
        ),
        history = listOf(PlaybackHistoryEntry(item("a1"), 100L, 1000L, 9L)),
        settings = mapOf(
            "vibe_player_checkpoints" to mapOf(
                "library_sort_audio" to "TITLE",
                "library_exclusions" to setOf("folder:Music/x")
            ),
            "vibe_player_eq" to mapOf("eq_enabled" to true, "eq_band_0" to 3),
            // ملف غير مسموح: لا يدخل النسخ أبداً.
            "facebook_parser" to mapOf("secret" to "x")
        ),
        manualArtwork = mapOf("manual_a1.jpg" to jpegBytes),
        appVersion = "1.0.43",
        exportedAtMs = 123L
    )

    @Test
    fun `round trip preserves library playlists settings and manual artwork`() {
        val parsed = AppBackup.parse(sampleJson())
        assertNotNull(parsed)
        parsed!!
        assertEquals(listOf("a1"), parsed.audios.map { it.id })
        assertEquals(listOf("v1"), parsed.videos.map { it.id })
        assertEquals(listOf("d1"), parsed.downloaded.map { it.id })
        assertEquals("قناة", parsed.audios[0].sourceChannel)
        assertTrue(parsed.audios[0].isFavorite)
        assertEquals(1, parsed.playlists.size)
        assertEquals("قائمتي", parsed.playlists[0].name)
        assertEquals(500L, parsed.playlists[0].checkpoint!!.positionMs)
        assertEquals(1, parsed.history.size)
        assertEquals(
            "TITLE",
            parsed.settings["vibe_player_checkpoints"]!!["library_sort_audio"]
        )
        assertEquals(
            setOf("folder:Music/x"),
            parsed.settings["vibe_player_checkpoints"]!!["library_exclusions"]
        )
        assertEquals(true, parsed.settings["vibe_player_eq"]!!["eq_enabled"])
        assertEquals(3, parsed.settings["vibe_player_eq"]!!["eq_band_0"])
        // ملف التفضيلات غير المسموح لا يُنسخ.
        assertFalse(parsed.settings.containsKey("facebook_parser"))
        assertTrue(jpegBytes.contentEquals(parsed.manualArtwork["manual_a1.jpg"]))
        assertEquals(0, parsed.skippedEntries)
    }

    @Test
    fun `parse rejects foreign or wrong version files`() {
        assertNull(AppBackup.parse("not json"))
        assertNull(AppBackup.parse("{}"))
        assertNull(
            AppBackup.parse(
                """{"format":"other","formatVersion":1}"""
            )
        )
        assertNull(
            AppBackup.parse(
                """{"format":"aw-player-backup","formatVersion":99}"""
            )
        )
    }

    @Test
    fun `parse skips blank and duplicate entries and counts them`() {
        val json = AppBackup.buildJson(
            audios = listOf(
                item("a1"),
                item("a1"),
                item("", uri = "content://media/x"),
                item("a2", uri = "")
            ),
            videos = emptyList(),
            downloaded = emptyList(),
            playlists = emptyList(),
            history = emptyList(),
            settings = emptyMap(),
            manualArtwork = mapOf(
                "../evil.jpg" to jpegBytes,
                "manual_bad.jpg" to byteArrayOf(1, 2, 3)
            ),
            appVersion = "1.0.43",
            exportedAtMs = 0L
        )
        val parsed = AppBackup.parse(json)!!
        assertEquals(listOf("a1"), parsed.audios.map { it.id })
        assertTrue(parsed.manualArtwork.isEmpty())
        // مكرر + معرّف فارغ + رابط فارغ. الغلاف غير JPEG
        // واسم «../evil.jpg» يُرشَّحان عند التصدير أصلاً
        // (الجولة 31) فلا يصلان إلى الملف ولا يُعدّان هنا.
        assertEquals(3, parsed.skippedEntries)
    }

    @Test
    fun `saf uris are counted and reported not silently dropped`() {
        val safItem = item(
            "s1",
            uri = "content://com.android.externalstorage.documents/document/primary%3AMusic%2Fx.mp3"
        )
        val mediaItem = item("m1")
        assertTrue(AppBackup.isSafUri(safItem.mediaUri))
        assertFalse(AppBackup.isSafUri(mediaItem.mediaUri))
        assertFalse(AppBackup.isSafUri("https://example.com/x.mp3"))
        val report = AppBackup.reportFor(
            audios = listOf(safItem, mediaItem),
            videos = emptyList(),
            downloaded = emptyList(),
            playlists = listOf(
                Playlist(
                    id = "pl",
                    name = "مجلد",
                    items = listOf(safItem),
                    sourceTreeUri = "content://com.android.externalstorage.documents/tree/primary%3AMusic"
                )
            ),
            manualArtworkCount = 0
        )
        // عنصر SAF واحد مميز رغم ظهوره في المكتبة والقائمة.
        assertEquals(1, report.safItems)
        assertEquals(1, report.safPlaylists)
        assertTrue(report.summaryArabic(restored = true).contains("SAF"))
    }

    @Test
    fun `artwork uri rewrites to this device cache dir`() {
        val rewritten = AppBackup.rewriteArtworkUri(
            "file:///data/user/0/old/cache/artwork/manual_a1.jpg",
            "/data/user/0/new/cache/artwork"
        )
        assertEquals(
            "file:///data/user/0/new/cache/artwork/manual_a1.jpg",
            rewritten
        )
        // روابط ليست ذاكرتنا تبقى كما هي.
        assertEquals(
            "content://media/external/audio/albumart/5",
            AppBackup.rewriteArtworkUri(
                "content://media/external/audio/albumart/5",
                "/data/user/0/new/cache/artwork"
            )
        )
        assertEquals("", AppBackup.rewriteArtworkUri("", "/x"))
    }

    @Test
    fun `manual artwork file name validation rejects traversal`() {
        assertTrue(AppBackup.isManualArtworkFileName("manual_a1.jpg"))
        assertFalse(AppBackup.isManualArtworkFileName("../manual_a1.jpg"))
        assertFalse(AppBackup.isManualArtworkFileName("manual_../x.jpg"))
        assertFalse(AppBackup.isManualArtworkFileName("art_a1.jpg"))
    }

    @Test
    fun `settings apply and collect round trip on device prefs`() {
        AppBackup.applySettings(
            app,
            mapOf(
                "vibe_player_eq" to mapOf("eq_enabled" to false, "eq_band_1" to -2),
                "facebook_parser" to mapOf("x" to "y")
            )
        )
        val collected = AppBackup.collectSettings(app)
        assertEquals(false, collected["vibe_player_eq"]!!["eq_enabled"])
        assertEquals(-2, collected["vibe_player_eq"]!!["eq_band_1"])
        assertFalse(collected.containsKey("facebook_parser"))
        // الملف غير المسموح لم يُكتب أصلاً.
        assertNull(
            app.getSharedPreferences("facebook_parser", Context.MODE_PRIVATE)
                .getString("x", null)
        )
    }

    @Test
    fun `manual artwork writes to durable storage and collects back`() {
        val written = AppBackup.writeManualArtwork(
            app,
            mapOf("manual_a1.jpg" to jpegBytes, "../evil.jpg" to jpegBytes)
        )
        assertEquals(1, written)
        val file = File(manualArtworkDir(app), "manual_a1.jpg")
        assertTrue(file.isFile)
        assertTrue(jpegBytes.contentEquals(file.readBytes()))
        val collected = AppBackup.collectManualArtwork(app)
        assertTrue(jpegBytes.contentEquals(collected["manual_a1.jpg"]))
    }

    @Test
    fun `voiceprint keys never enter backup but album decisions do`() {
        // الجولة 13 (حزمة A): بصمات صوت المتحدث مستثناة
        // صراحة من النسخ — حتى لو ظهر مفتاح بصمة في
        // التفضيلات — وقرارات الألبومات (أسماء/نقولات)
        // تُنسخ كقرارات الدمج اليدوية.
        val json = AppBackup.buildJson(
            audios = emptyList(),
            videos = emptyList(),
            downloaded = emptyList(),
            playlists = emptyList(),
            history = emptyList(),
            settings = mapOf(
                "vibe_player_checkpoints" to mapOf(
                    "voiceprint_embeddings" to "سر-بصمة",
                    "speaker_embedding_cache" to "سر-آخر",
                    "speaker_album_state" to setOf("seeded\t1"),
                    "person_overrides" to setOf("merge\tأ\tب")
                )
            ),
            manualArtwork = emptyMap(),
            appVersion = "1.0.44",
            exportedAtMs = 456L
        )
        assertFalse(json.contains("سر-بصمة"))
        assertFalse(json.contains("voiceprint_embeddings"))
        val parsed = AppBackup.parse(json)
        assertNotNull(parsed)
        val settings = parsed!!.settings["vibe_player_checkpoints"]!!
        assertFalse(settings.containsKey("voiceprint_embeddings"))
        assertFalse(settings.containsKey("speaker_embedding_cache"))
        assertTrue(settings.containsKey("speaker_album_state"))
        assertTrue(settings.containsKey("person_overrides"))
        assertTrue(AppBackup.isVoiceprintSettingKey("voiceprint_x"))
        assertFalse(AppBackup.isVoiceprintSettingKey("speaker_album_state"))
    }
}
