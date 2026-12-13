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

/**
 * الجولة 24 (حزمة E) — النسخ الاحتياطي والإعدادات
 * والواجهة: استعادة لا تفقد شيئاً بملف تالف النوع،
 * تحقق صارم من العناصر والمفاتيح والعدّادات، صدق
 * مع النسخ القديمة، وإعدادات تشغيل تدخل النسخ.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Round24eBackupSettingsUiTest {

    private lateinit var app: Application

    @Before
    fun setup() {
        app = ApplicationProvider.getApplicationContext()
    }

    private fun item(
        id: String,
        uri: String = "content://media/external/audio/media/$id",
        type: MediaType = MediaType.AUDIO,
        title: String = "مقطع $id"
    ) = MediaItemData(
        id = id,
        title = title,
        artistOrDesc = "فنان",
        mediaUri = uri,
        artworkUri = "",
        durationMs = 1000L,
        mediaType = type
    )

    private fun json(
        audios: List<MediaItemData> = emptyList(),
        videos: List<MediaItemData> = emptyList(),
        playlists: List<Playlist> = emptyList(),
        history: List<PlaybackHistoryEntry> = emptyList(),
        settings: Map<String, Map<String, Any>> = emptyMap()
    ): String = AppBackup.buildJson(
        audios = audios,
        videos = videos,
        downloaded = emptyList(),
        playlists = playlists,
        history = history,
        settings = settings,
        manualArtwork = emptyMap(),
        appVersion = "1.0.56",
        exportedAtMs = 1L
    )

    @Test
    fun `missing or mistyped core fields reject whole file`() {
        // غياب الحقول الأساسية: كان يُقرأ فراغاً يستعيد
        // فوق مكتبة المستخدم.
        assertNull(
            AppBackup.parse(
                """{"format":"aw-player-backup","formatVersion":1}"""
            )
        )
        // حقل أساسي بنوع خاطئ.
        assertNull(
            AppBackup.parse(
                """{"format":"aw-player-backup","formatVersion":1,
                 "audios":{},"videos":[],"downloaded":[],
                 "playlists":[],"history":[]}"""
            )
        )
        // إصدار صيغة نصي لا يُحوَّل صامتاً.
        assertNull(
            AppBackup.parse(
                """{"format":"aw-player-backup","formatVersion":"1",
                 "audios":[],"videos":[],"downloaded":[],
                 "playlists":[],"history":[]}"""
            )
        )
        // عدّادات حاضرة بنوع خاطئ: رفض لا مسح عدّادات الجهاز.
        assertNull(
            AppBackup.parse(
                """{"format":"aw-player-backup","formatVersion":1,
                 "audios":[],"videos":[],"downloaded":[],
                 "playlists":[],"history":[],"playCounts":{}}"""
            )
        )
        // إعدادات حاضرة بنوع خاطئ.
        assertNull(
            AppBackup.parse(
                """{"format":"aw-player-backup","formatVersion":1,
                 "audios":[],"videos":[],"downloaded":[],
                 "playlists":[],"history":[],"settings":[]}"""
            )
        )
        // ملف إعدادات حاضر بنوع خاطئ داخل settings.
        assertNull(
            AppBackup.parse(
                """{"format":"aw-player-backup","formatVersion":1,
                 "audios":[],"videos":[],"downloaded":[],
                 "playlists":[],"history":[],
                 "settings":{"vibe_player_checkpoints":[]}}"""
            )
        )
    }

    @Test
    fun `foreign uri schemes and type mismatch are skipped counted`() {
        val parsed = AppBackup.parse(
            json(
                audios = listOf(
                    item("ok"),
                    item("evil", uri = "intent://scan/#Intent;end"),
                    item("js", uri = "javascript:alert(1)"),
                    // فيديو في قائمة الصوت: نوع لا يطابق قائمته.
                    item("wrong", type = MediaType.VIDEO)
                ),
                videos = listOf(
                    // معرّف مكرر عبر الصوت والفيديو: الثاني يُتخطى.
                    item("ok", type = MediaType.VIDEO),
                    item("v1", type = MediaType.VIDEO)
                )
            )
        )!!
        assertEquals(listOf("ok"), parsed.audios.map { it.id })
        assertEquals(listOf("v1"), parsed.videos.map { it.id })
        assertEquals(4, parsed.skippedEntries)
    }

    @Test
    fun `restored item fields are clamped and blank title replaced`() {
        val dirty = item("a1", title = "").copy(
            durationMs = -5L,
            addedAtMs = -1L,
            trackNumber = -2,
            artworkUri = "intent://x",
            subtitleUri = "javascript:x",
            sourceUrl = "file:///etc/passwd"
        )
        val parsed = AppBackup.parse(json(audios = listOf(dirty)))!!
        val clean = parsed.audios.single()
        assertEquals("بدون عنوان", clean.title)
        assertEquals(0L, clean.durationMs)
        assertEquals(0L, clean.addedAtMs)
        assertEquals(0, clean.trackNumber)
        assertEquals("", clean.artworkUri)
        assertNull(clean.subtitleUri)
        assertEquals("", clean.sourceUrl)
    }

    @Test
    fun `dead playlist checkpoint and blank name are handled honestly`() {
        val parsed = AppBackup.parse(
            json(
                playlists = listOf(
                    Playlist(
                        id = "pl1",
                        name = "",
                        items = listOf(item("a1")),
                        checkpoint = PlaylistCheckpoint(
                            "pl1", "ghost", "شبح", 10L, 100L, 1L
                        ),
                        sourceTreeUri = "https://example.com/tree"
                    ),
                    Playlist(
                        id = "pl2",
                        name = "قائمة",
                        items = listOf(item("a2")),
                        checkpoint = PlaylistCheckpoint(
                            "other", "a2", "مقطع", 5000L, 1000L, 1L
                        )
                    )
                )
            )
        )!!
        assertEquals("قائمة بلا اسم", parsed.playlists[0].name)
        assertNull(parsed.playlists[0].checkpoint)
        assertNull(parsed.playlists[0].sourceTreeUri)
        // موضع بعد نهاية المدة: نقطة ميتة تُسقط.
        assertNull(parsed.playlists[1].checkpoint)
        assertEquals(2, parsed.skippedEntries)
    }

    @Test
    fun `history is deduped clamped and capped at storage limit`() {
        val entries = (1..40).map { i ->
            PlaybackHistoryEntry(
                item("h$i"), lastPositionMs = 5000L,
                durationMs = 1000L, playedAt = i.toLong()
            )
        } + PlaybackHistoryEntry(
            item("h1"), lastPositionMs = 1L,
            durationMs = 1000L, playedAt = 99L
        )
        val parsed = AppBackup.parse(json(history = entries))!!
        assertEquals(
            LibraryPersistence.MAX_HISTORY, parsed.history.size
        )
        assertEquals("h1", parsed.history.first().item.id)
        assertEquals(1000L, parsed.history.first().lastPositionMs)
        // 10 فوق الحد + مكرر واحد.
        assertEquals(11, parsed.skippedEntries)
    }

    @Test
    fun `unknown setting keys are not planted and are counted`() {
        val parsed = AppBackup.parse(
            """
            {"format":"aw-player-backup","formatVersion":1,
             "audios":[],"videos":[],"downloaded":[],
             "playlists":[],"history":[],
             "settings":{
               "vibe_player_checkpoints":{
                 "library_sort_audio":{"t":"s","v":"TITLE"},
                 "library_sort_video":{"t":"s","v":"NOPE"},
                 "planted_key":{"t":"s","v":"x"},
                 "cp_trackId_pl1":{"t":"s","v":"a1"},
                 "cp_pos_pl1":{"t":"l","v":42}
               },
               "aw_player_banners_prefs":{
                 "notification_banner_dismissed":{"t":"b","v":true},
                 "planted":{"t":"b","v":true}
               },
               "foreign_prefs":{"x":{"t":"s","v":"y"}}
             }}
            """.trimIndent()
        )!!
        val checkpoints =
            parsed.settings["vibe_player_checkpoints"]!!
        assertEquals("TITLE", checkpoints["library_sort_audio"])
        assertEquals("a1", checkpoints["cp_trackId_pl1"])
        assertEquals(42L, checkpoints["cp_pos_pl1"])
        assertFalse(checkpoints.containsKey("planted_key"))
        assertFalse(checkpoints.containsKey("library_sort_video"))
        val banners = parsed.settings["aw_player_banners_prefs"]!!
        assertEquals(
            true, banners["notification_banner_dismissed"]
        )
        assertFalse(banners.containsKey("planted"))
        // فرز غير معروف + مفتاحان مزروعان + ملف غريب.
        assertEquals(4, parsed.skippedEntries)
    }

    @Test
    fun `playback settings round trip and old backup stays honest`() {
        val parsed = AppBackup.parse(
            json(
                settings = mapOf(
                    AppBackup.PLAYBACK_PREFS to mapOf(
                        "playback_speed" to 1.5f,
                        "keep_screen_on" to false,
                        "repeat_mode" to "ALL",
                        "subtitle_delay_ms" to 250L,
                        // الخلط لا يُصدَّر أبداً.
                        "shuffle" to true
                    )
                )
            )
        )!!
        assertTrue(parsed.hasPlaybackSettings)
        assertTrue(parsed.hasSubtitleSettings)
        val values = parsed.settings[AppBackup.PLAYBACK_PREFS]!!
        assertEquals(1.5f, values["playback_speed"])
        assertEquals(false, values["keep_screen_on"])
        assertEquals("ALL", values["repeat_mode"])
        assertFalse(values.containsKey("shuffle"))

        // نسخ قديم بلا إعدادات تشغيل: الملخص يقول إن
        // الحالية بقيت، ولا يدّعي استعادتها.
        val old = AppBackup.parse(json())!!
        assertFalse(old.hasPlaybackSettings)
        val report = AppBackup.reportFor(
            emptyList(), emptyList(), emptyList(), emptyList(), 0,
            playbackSettings = old.hasPlaybackSettings
        )
        assertTrue(
            report.summaryArabic(restored = true)
                .contains("لا يحمل إعدادات التشغيل")
        )
    }

    @Test
    fun `invalid playback setting values are rejected counted`() {
        val parsed = AppBackup.parse(
            """
            {"format":"aw-player-backup","formatVersion":1,
             "audios":[],"videos":[],"downloaded":[],
             "playlists":[],"history":[],
             "settings":{"vibe_player_playback":{
               "playback_speed":{"t":"s","v":"fast"},
               "keep_screen_on":{"t":"i","v":1},
               "repeat_mode":{"t":"s","v":"FOREVER"},
               "shuffle":{"t":"b","v":true}
             }}}
            """.trimIndent()
        )!!
        assertFalse(parsed.hasPlaybackSettings)
        assertEquals(4, parsed.skippedEntries)
    }

    @Test
    fun `collect and apply playback settings on device prefs`() {
        val prefs = app.getSharedPreferences(
            AppBackup.PLAYBACK_PREFS, Context.MODE_PRIVATE
        )
        prefs.edit()
            .putFloat("playback_speed", 0.75f)
            .putBoolean("keep_screen_on", false)
            .putString("repeat_mode", "ONE")
            .putBoolean("shuffle", true)
            .commit()
        val collected = AppBackup.collectSettings(app)
        val playback = collected[AppBackup.PLAYBACK_PREFS]!!
        assertEquals(0.75f, playback["playback_speed"])
        assertEquals(false, playback["keep_screen_on"])
        assertEquals("ONE", playback["repeat_mode"])
        assertFalse(playback.containsKey("shuffle"))

        AppBackup.applySettings(
            app,
            mapOf(
                AppBackup.PLAYBACK_PREFS to mapOf(
                    "playback_speed" to 2.0f,
                    "keep_screen_on" to true,
                    "repeat_mode" to "OFF"
                )
            )
        )
        assertEquals(2.0f, prefs.getFloat("playback_speed", 0f))
        assertTrue(prefs.getBoolean("keep_screen_on", false))
        assertEquals("OFF", prefs.getString("repeat_mode", null))
        // خلط الجهاز لا يُمسّ بالاستعادة.
        assertTrue(prefs.getBoolean("shuffle", false))
    }

    @Test
    fun `play count rows require strict numeric types`() {
        val parsed = AppBackup.parse(
            """
            {"format":"aw-player-backup","formatVersion":1,
             "audios":[],"videos":[],"downloaded":[],
             "playlists":[],"history":[],
             "playCounts":[
               {"itemId":"a1","mediaType":"AUDIO","count":3,
                "lastPlayedAtMs":10},
               {"itemId":"a2","mediaType":"AUDIO","count":"3",
                "lastPlayedAtMs":10},
               {"itemId":"a3","mediaType":"AUDIO","count":1.9,
                "lastPlayedAtMs":10},
               {"itemId":"a4","mediaType":"AUDIO","count":3,
                "lastPlayedAtMs":99999999999999}
             ]}
            """.trimIndent()
        )!!
        assertEquals(1, parsed.playCounts.size)
        assertEquals("a1", parsed.playCounts.single().itemId)
        assertEquals(3, parsed.skippedEntries)
    }

    @Test
    fun `export limit warning names what restore would reject`() {
        assertEquals(
            "",
            AppBackup.restoreLimitWarning(
                jsonBytes = 1024, audios = 10, videos = 10,
                downloaded = 0, playlists = 2,
                playlistItems = 20, manualArtwork = 3,
                externalSubtitles = 1, playCounts = 5
            )
        )
        val warning = AppBackup.restoreLimitWarning(
            jsonBytes = AppBackup.MAX_BACKUP_BYTES + 1,
            audios = 10, videos = 10, downloaded = 0,
            playlists = 2, playlistItems = 20,
            manualArtwork = 9999, externalSubtitles = 1,
            playCounts = 5
        )
        assertTrue(warning.contains("الاستعادة سترفضه"))
        assertTrue(warning.contains("الأغلفة اليدوية"))
    }

    @Test
    fun `backup file name carries its date`() {
        val name = AppBackup.backupFileName(1765660800000L)
        assertTrue(name.startsWith("aw-player-backup-20"))
        assertTrue(name.endsWith(".json"))
        assertNotNull(name)
    }

    @Test
    fun `builtin playlists resolve as after fresh start`() {
        val downloaded = listOf(item("d1"))
        val resolved = AppBackup.ensureBuiltinPlaylistsForRestore(
            playlists = listOf(
                Playlist(
                    id = "downloads_playlist",
                    name = "التحميلات (Downloads)",
                    items = listOf(item("old"))
                )
            ),
            downloaded = downloaded
        )
        assertEquals("fav_playlist", resolved.first().id)
        val downloads = resolved.first {
            it.id == "downloads_playlist"
        }
        assertEquals("التحميلات", downloads.name)
        assertEquals(
            listOf("d1", "old"), downloads.items.map { it.id }
        )
    }
}
