package com.example.media

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * الجولة 19 (حزمة C) — إعدادات الترجمة (تأخير/لون/
 * حجم خط) داخل النسخ الاحتياطي تصديراً واستعادة
 * بتحقق وصدق مع النسخ القديمة، وتخفيف نبضة تقدم
 * المشغّل دون تدهور دقة نقطة الاستئناف.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ContinuousRound19cTest {

    private lateinit var app: Application

    @Before
    fun setup() {
        app = ApplicationProvider.getApplicationContext()
    }

    private fun playbackPrefs() = app.getSharedPreferences(
        AppBackup.PLAYBACK_PREFS, Context.MODE_PRIVATE
    )

    private fun backupJson(
        settings: Map<String, Map<String, Any>>
    ): String = AppBackup.buildJson(
        audios = emptyList(),
        videos = emptyList(),
        downloaded = emptyList(),
        playlists = emptyList(),
        history = emptyList(),
        settings = settings,
        manualArtwork = emptyMap(),
        appVersion = "1.0.51",
        exportedAtMs = 789L
    )

    @Test
    fun `subtitle settings round trip and other playback keys stay out`() {
        val json = backupJson(
            mapOf(
                AppBackup.PLAYBACK_PREFS to mapOf(
                    "subtitle_delay_ms" to 1_500L,
                    "subtitle_color_id" to "yellow",
                    "subtitle_text_size_scale" to 1.5f,
                    // جولة 24: سرعة/تكرار/شاشة تُصدَّر،
                    // الخلط وحده لا (مربوط بالطابور).
                    "playback_speed" to 1.5f,
                    "repeat_mode" to "ALL",
                    "shuffle" to true,
                    "keep_screen_on" to false
                )
            )
        )
        assertTrue(json.contains("playback_speed"))
        assertTrue(json.contains("repeat_mode"))
        assertTrue(json.contains("keep_screen_on"))
        assertFalse(json.contains("\"shuffle\""))
        val parsed = AppBackup.parse(json)
        assertNotNull(parsed)
        parsed!!
        assertTrue(parsed.hasSubtitleSettings)
        val values = parsed.settings[AppBackup.PLAYBACK_PREFS]!!
        assertEquals(1_500L, values["subtitle_delay_ms"])
        assertEquals("yellow", values["subtitle_color_id"])
        assertEquals(1.5f, values["subtitle_text_size_scale"])
        assertEquals(1.5f, values["playback_speed"])
        assertEquals("ALL", values["repeat_mode"])
        assertEquals(false, values["keep_screen_on"])
        assertEquals(6, values.size)
        assertEquals(0, parsed.skippedEntries)
    }

    @Test
    fun `old backup without subtitle settings parses and keeps device values`() {
        // نسخ قبل الجولة 19: لا ملف تشغيل أصلاً.
        val json = backupJson(
            mapOf(
                "vibe_player_eq" to mapOf("eq_enabled" to true)
            )
        )
        val parsed = AppBackup.parse(json)!!
        assertFalse(parsed.hasSubtitleSettings)
        assertFalse(
            parsed.settings.containsKey(AppBackup.PLAYBACK_PREFS)
        )
        assertEquals(0, parsed.skippedEntries)

        // إعدادات الجهاز الحالية لا تُلمس عند الاستعادة.
        playbackPrefs().edit().clear()
            .putLong("subtitle_delay_ms", -750L)
            .putString("subtitle_color_id", "cyan")
            .putFloat("subtitle_text_size_scale", 1.25f)
            .putFloat("playback_speed", 2.0f)
            .commit()
        AppBackup.applySettings(app, parsed.settings)
        val prefs = playbackPrefs()
        assertEquals(-750L, prefs.getLong("subtitle_delay_ms", 0L))
        assertEquals("cyan", prefs.getString("subtitle_color_id", null))
        assertEquals(
            1.25f, prefs.getFloat("subtitle_text_size_scale", 0f)
        )
        assertEquals(2.0f, prefs.getFloat("playback_speed", 0f))

        // الملخص يقول بصدق إنها بقيت كما هي.
        val summary = AppBackup.reportFor(
            audios = emptyList(),
            videos = emptyList(),
            downloaded = emptyList(),
            playlists = emptyList(),
            manualArtworkCount = 0,
            subtitleSettings = parsed.hasSubtitleSettings
        ).summaryArabic(restored = true)
        assertTrue(summary.contains("بقيت إعداداتك الحالية"))
    }

    @Test
    fun `restore merges subtitle keys without wiping playback settings`() {
        playbackPrefs().edit().clear()
            .putFloat("playback_speed", 0.75f)
            .putString("repeat_mode", "ONE")
            .putBoolean("shuffle", true)
            .putLong("subtitle_delay_ms", 0L)
            .commit()
        AppBackup.applySettings(
            app,
            mapOf(
                AppBackup.PLAYBACK_PREFS to mapOf(
                    "subtitle_delay_ms" to 2_000L,
                    "subtitle_color_id" to "green",
                    "subtitle_text_size_scale" to 2.0f,
                    // الخلط لا يُستعاد من ملف أبداً.
                    "shuffle" to false
                )
            )
        )
        val prefs = playbackPrefs()
        assertEquals(2_000L, prefs.getLong("subtitle_delay_ms", 0L))
        assertEquals("green", prefs.getString("subtitle_color_id", null))
        assertEquals(
            2.0f, prefs.getFloat("subtitle_text_size_scale", 0f)
        )
        // سرعة/تكرار/خلط الجهاز كما كانت — دمج لا مسح،
        // والخلط في الخريطة لا يُكتب.
        assertEquals(0.75f, prefs.getFloat("playback_speed", 0f))
        assertEquals("ONE", prefs.getString("repeat_mode", null))
        assertTrue(prefs.getBoolean("shuffle", false))
    }

    @Test
    fun `invalid subtitle values are rejected counted and clamped`() {
        // ملف مصنوع يدوياً: قيم خارج النطاق تُقصّ كنطاق
        // الإقلاع، ولون مجهول ومفتاح غريب يُرفضان ويُعدّان.
        val json = """
            {"format":"aw-player-backup","formatVersion":1,
             "audios":[],"videos":[],"downloaded":[],
             "playlists":[],"history":[],
             "settings":{"vibe_player_playback":{
               "subtitle_delay_ms":{"t":"l","v":999999},
               "subtitle_color_id":{"t":"s","v":"pink"},
               "subtitle_text_size_scale":{"t":"f","v":99.0},
               "playback_speed":{"t":"f","v":1.5}
             }},
             "manualArtwork":{}}
        """.trimIndent()
        val parsed = AppBackup.parse(json)!!
        val values = parsed.settings[AppBackup.PLAYBACK_PREFS]!!
        assertEquals(10_000L, values["subtitle_delay_ms"])
        assertEquals(2.0f, values["subtitle_text_size_scale"])
        assertFalse(values.containsKey("subtitle_color_id"))
        // جولة 24: السرعة إعداد منسوخ صالح.
        assertEquals(1.5f, values["playback_speed"])
        assertEquals(1, parsed.skippedEntries)
        assertTrue(parsed.hasSubtitleSettings)

        // نوع فاسد (نص بدل رقم) يُرفض ولا يدهس الجهاز.
        val badType = """
            {"format":"aw-player-backup","formatVersion":1,
             "audios":[],"videos":[],"downloaded":[],
             "playlists":[],"history":[],
             "settings":{"vibe_player_playback":{
               "subtitle_delay_ms":{"t":"s","v":"fast"}
             }}}
        """.trimIndent()
        val parsedBad = AppBackup.parse(badType)!!
        assertFalse(parsedBad.hasSubtitleSettings)
        assertEquals(1, parsedBad.skippedEntries)
    }

    @Test
    fun `collect always carries subtitle defaults and sanitizes corrupt prefs`() {
        playbackPrefs().edit().clear().commit()
        val collected = AppBackup.collectSettings(app)
        val values = collected[AppBackup.PLAYBACK_PREFS]!!
        assertEquals(0L, values["subtitle_delay_ms"])
        assertEquals("default", values["subtitle_color_id"])
        assertEquals(1.0f, values["subtitle_text_size_scale"])
        // جولة 24: إعدادات التشغيل بافتراضياتها أيضاً،
        // والخلط وحده لا يُجمع.
        assertEquals(1.0f, values["playback_speed"])
        assertEquals(true, values["keep_screen_on"])
        assertEquals("OFF", values["repeat_mode"])
        assertFalse(values.containsKey("shuffle"))
        assertEquals(6, values.size)

        // قيمة فاسدة النوع في التفضيلات: افتراضي صادق
        // بدل انهيار أو تصدير فاسد.
        playbackPrefs().edit()
            .putString("subtitle_delay_ms", "corrupt")
            .putString("subtitle_color_id", "pink")
            .putFloat("subtitle_text_size_scale", 0.1f)
            .commit()
        val recollected = AppBackup.collectSettings(app)
        val revalues = recollected[AppBackup.PLAYBACK_PREFS]!!
        assertEquals(0L, revalues["subtitle_delay_ms"])
        assertEquals("default", revalues["subtitle_color_id"])
        assertEquals(0.75f, revalues["subtitle_text_size_scale"])
    }

    @Test
    fun `reload subtitle settings from prefs updates live state`() {
        val delayBefore = PlaybackManager.subtitleDelayMs.value
        val colorBefore = PlaybackManager.subtitleColorId.value
        val sizeBefore = PlaybackManager.subtitleTextSizeScale.value
        try {
            playbackPrefs().edit()
                .putLong("subtitle_delay_ms", -1_250L)
                .putString("subtitle_color_id", "orange")
                .putFloat("subtitle_text_size_scale", 1.5f)
                .commit()
            PlaybackManager.reloadSubtitleSettingsFromPrefs(app)
            assertEquals(-1_250L, PlaybackManager.subtitleDelayMs.value)
            assertEquals("orange", PlaybackManager.subtitleColorId.value)
            assertEquals(
                1.5f, PlaybackManager.subtitleTextSizeScale.value
            )
        } finally {
            PlaybackManager.setSubtitleDelayMs(delayBefore)
            PlaybackManager.setSubtitleColorId(colorBefore)
            PlaybackManager.setSubtitleTextSizeScale(sizeBefore)
        }
    }

    @Test
    fun `progress tick halved but checkpoint staleness not worse`() {
        // النبضة 500ms والعتبة الدورية 4.5 ثوانٍ:
        // أسوأ قِدم = 5.0 ثوانٍ < 5.25 قبل التخفيف.
        assertEquals(500L, PROGRESS_TICK_MS)
        assertFalse(
            shouldPersistCheckpoint(
                "plt1", "plt1", 1_000L, 5_499L,
                10_000L, 14_499L, isPlaying = true
            )
        )
        assertTrue(
            shouldPersistCheckpoint(
                "plt1", "plt1", 1_000L, 5_500L,
                10_000L, 14_500L, isPlaying = true
            )
        )
        // الإيقاف والبحث وتبدّل المقطع كتابات حدثية
        // فورية كما كانت — لا تنتظر النبضة.
        assertTrue(
            shouldPersistCheckpoint(
                "plt1", "plt1", 1_000L, 1_100L,
                10_000L, 10_100L, isPlaying = false
            )
        )
        assertTrue(
            shouldPersistCheckpoint(
                "plt1", "plt1", 1_000L, 1_100L,
                10_000L, 60_000L, isPlaying = true
            )
        )
        assertTrue(
            shouldPersistCheckpoint(
                "plt1", "plt2", 1_000L, 1_100L,
                10_000L, 0L, isPlaying = true
            )
        )
    }
}
