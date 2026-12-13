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
 * الجولة 22 (حزمة A، بند خطة التفوق 2): ملف معادل
 * لكل مخرج صوت — تصنيف بلا تخمين، حفظ منفصل،
 * تبديل تلقائي، ترحيل الضبط القديم بلا فقدان،
 * ونسخ احتياطي متحقق صادق مع النسخ القديمة.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EqualizerOutputProfilesRound22aTest {

    private lateinit var app: Application

    private fun eqPrefs() = app.getSharedPreferences(
        "vibe_player_eq", Context.MODE_PRIVATE
    )

    @Before
    fun setup() {
        app = ApplicationProvider.getApplicationContext()
        eqPrefs().edit().clear().commit()
    }

    // --- التصنيف ---

    @Test
    fun `device types classify to their output kinds`() {
        // AudioDeviceInfo.TYPE_* بقيمها الثابتة.
        assertEquals(EqOutputKind.SPEAKER, classifyEqOutputDeviceType(2))
        assertEquals(EqOutputKind.SPEAKER, classifyEqOutputDeviceType(1))
        assertEquals(EqOutputKind.WIRED, classifyEqOutputDeviceType(3))
        assertEquals(EqOutputKind.WIRED, classifyEqOutputDeviceType(4))
        assertEquals(EqOutputKind.USB, classifyEqOutputDeviceType(11))
        assertEquals(EqOutputKind.USB, classifyEqOutputDeviceType(22))
        assertEquals(
            EqOutputKind.BLUETOOTH, classifyEqOutputDeviceType(8)
        )
        assertEquals(
            EqOutputKind.BLUETOOTH, classifyEqOutputDeviceType(26)
        )
        // HDMI وسماعة طبية: حقيقيان بلا صنف واثق — عام.
        assertEquals(EqOutputKind.GENERIC, classifyEqOutputDeviceType(9))
        assertEquals(EqOutputKind.GENERIC, classifyEqOutputDeviceType(23))
        // افتراضية: تُستبعد من الحكم.
        assertNull(classifyEqOutputDeviceType(0))
        assertNull(classifyEqOutputDeviceType(25))
        assertNull(classifyEqOutputDeviceType(18))
    }

    @Test
    fun `routed device wins and empty routing is generic`() {
        assertEquals(
            EqOutputKind.BLUETOOTH,
            resolveRoutedEqOutputKind(listOf(8, 2))
        )
        assertEquals(
            EqOutputKind.SPEAKER,
            resolveRoutedEqOutputKind(listOf(25, 2))
        )
        assertEquals(
            EqOutputKind.GENERIC, resolveRoutedEqOutputKind(emptyList())
        )
        assertEquals(
            EqOutputKind.GENERIC, resolveRoutedEqOutputKind(listOf(25))
        )
    }

    @Test
    fun `connected fallback never guesses between externals`() {
        // سماعة وحدها (مع افتراضي) = سماعة الجهاز.
        assertEquals(
            EqOutputKind.SPEAKER,
            resolveConnectedEqOutputKind(listOf(2, 25))
        )
        // خارجي واحد مع السماعة = الخارجي.
        assertEquals(
            EqOutputKind.WIRED,
            resolveConnectedEqOutputKind(listOf(2, 4))
        )
        assertEquals(
            EqOutputKind.BLUETOOTH,
            resolveConnectedEqOutputKind(listOf(2, 8, 7))
        )
        assertEquals(
            EqOutputKind.USB,
            resolveConnectedEqOutputKind(listOf(2, 22))
        )
        // بلوتوث وسلكي معاً: غامض — عام لا تخمين.
        assertEquals(
            EqOutputKind.GENERIC,
            resolveConnectedEqOutputKind(listOf(2, 8, 4))
        )
        assertEquals(
            EqOutputKind.GENERIC,
            resolveConnectedEqOutputKind(emptyList())
        )
    }

    // --- الترحيل ---

    @Test
    fun `legacy settings migrate to current output profile intact`() {
        eqPrefs().edit()
            .putBoolean("eq_enabled", true)
            .putString("eq_preset", "custom")
            .putInt("eq_bass_boost", 40)
            .putInt("eq_preamp_gain", 25)
            .putInt("eq_band_0", 6)
            .putInt("eq_band_4", -3)
            .commit()
        val manager = AudioEqualizerManager(app) {
            EqOutputKind.BLUETOOTH
        }
        val state = manager.equalizerState.value
        assertEquals(EqOutputKind.BLUETOOTH, state.outputKind)
        assertTrue(state.isEnabled)
        assertEquals("custom", state.currentPresetId)
        assertEquals(40, state.bassBoostStrength)
        assertEquals(25, state.preampGainPercent)
        assertEquals(6, state.bands[0].levelDb)
        assertEquals(-3, state.bands[4].levelDb)
        // كُتب ملف المخرج فعلاً، والقديم باقٍ مرآة.
        assertEquals(
            6, eqPrefs().getInt("eqp_bluetooth_band_0", 99)
        )
        assertEquals(6, eqPrefs().getInt("eq_band_0", 99))
    }

    @Test
    fun `migration never overwrites existing profiles`() {
        eqPrefs().edit()
            .putBoolean("eq_enabled", true)
            .putInt("eq_band_0", 9)
            .putBoolean("eqp_speaker_enabled", false)
            .putInt("eqp_speaker_band_0", 2)
            .putBoolean(EQ_PROFILES_MIGRATED_KEY, true)
            .commit()
        val manager = AudioEqualizerManager(app) {
            EqOutputKind.SPEAKER
        }
        val state = manager.equalizerState.value
        assertFalse(state.isEnabled)
        assertEquals(2, state.bands[0].levelDb)
    }

    @Test
    fun `fresh install profile is off with flat sound`() {
        val manager = AudioEqualizerManager(app) {
            EqOutputKind.SPEAKER
        }
        val state = manager.equalizerState.value
        assertFalse(state.isEnabled)
        assertEquals(0, state.bassBoostStrength)
        assertTrue(state.bands.all { it.levelDb == 0 })
    }

    // --- الحفظ المنفصل والتبديل ---

    @Test
    fun `each output keeps its own settings across switches`() {
        var kind = EqOutputKind.SPEAKER
        val manager = AudioEqualizerManager(app) { kind }
        manager.setEqualizerEnabled(true)
        manager.setBandLevel(0, 5)
        manager.setBassBoost(30)

        // مخرج جديد لم يُضبط: مطفأ ومسطّح، لا يرث السماعة.
        kind = EqOutputKind.BLUETOOTH
        manager.refreshOutputKind()
        var state = manager.equalizerState.value
        assertEquals(EqOutputKind.BLUETOOTH, state.outputKind)
        assertFalse(state.isEnabled)
        assertEquals(0, state.bands[0].levelDb)
        assertEquals(0, state.bassBoostStrength)

        manager.setEqualizerEnabled(true)
        manager.selectPreset("vocal")
        manager.setPreampGain(60)

        // عودة للسماعة: ضبطها كما تُرك تماماً.
        kind = EqOutputKind.SPEAKER
        manager.refreshOutputKind()
        state = manager.equalizerState.value
        assertTrue(state.isEnabled)
        assertEquals("custom", state.currentPresetId)
        assertEquals(5, state.bands[0].levelDb)
        assertEquals(30, state.bassBoostStrength)
        assertEquals(0, state.preampGainPercent)

        // والبلوتوث يحتفظ بضبطه هو.
        kind = EqOutputKind.BLUETOOTH
        manager.refreshOutputKind()
        state = manager.equalizerState.value
        assertEquals("vocal", state.currentPresetId)
        assertEquals(60, state.preampGainPercent)
        assertEquals(-2, state.bands[0].levelDb)
    }

    @Test
    fun `refresh with same output changes nothing`() {
        var kind = EqOutputKind.WIRED
        val manager = AudioEqualizerManager(app) { kind }
        manager.setEqualizerEnabled(true)
        manager.setBandLevel(1, 4)
        manager.refreshOutputKind()
        val state = manager.equalizerState.value
        assertEquals(EqOutputKind.WIRED, state.outputKind)
        assertEquals(4, state.bands[1].levelDb)
        kind = EqOutputKind.WIRED
        manager.refreshOutputKind()
        assertEquals(4, manager.equalizerState.value.bands[1].levelDb)
    }

    @Test
    fun `profiles persist across manager instances`() {
        var kind = EqOutputKind.USB
        val first = AudioEqualizerManager(app) { kind }
        first.setEqualizerEnabled(true)
        first.setBassBoost(45)
        first.setBandLevel(2, -4)

        kind = EqOutputKind.SPEAKER
        val second = AudioEqualizerManager(app) { kind }
        assertFalse(second.equalizerState.value.isEnabled)

        kind = EqOutputKind.USB
        second.refreshOutputKind()
        val state = second.equalizerState.value
        assertTrue(state.isEnabled)
        assertEquals(45, state.bassBoostStrength)
        assertEquals(-4, state.bands[2].levelDb)
    }

    @Test
    fun `restoring old backup migrates its single settings`() {
        // ملفات مخارج حالية تُستبدل بنسخ قديم (مفاتيح
        // eq_* وحدها) كما يفعل applySettings، ثم إعادة
        // القراءة ترحّله لملف المخرج الحالي.
        var kind = EqOutputKind.WIRED
        val manager = AudioEqualizerManager(app) { kind }
        manager.setEqualizerEnabled(true)
        manager.setBandLevel(0, 8)

        eqPrefs().edit().clear()
            .putBoolean("eq_enabled", true)
            .putString("eq_preset", "bass_boost")
            .putInt("eq_bass_boost", 55)
            .putInt("eq_band_0", 7)
            .commit()
        manager.reloadFromPrefs()
        val state = manager.equalizerState.value
        assertEquals(EqOutputKind.WIRED, state.outputKind)
        assertEquals("bass_boost", state.currentPresetId)
        assertEquals(55, state.bassBoostStrength)
        assertEquals(7, state.bands[0].levelDb)
        assertEquals(7, eqPrefs().getInt("eqp_wired_band_0", 99))
    }

    // --- النسخ الاحتياطي ---

    private fun backupJson(
        eqSettings: Map<String, Any>
    ): String = AppBackup.buildJson(
        audios = emptyList(),
        videos = emptyList(),
        downloaded = emptyList(),
        playlists = emptyList(),
        history = emptyList(),
        settings = mapOf(AppBackup.EQ_PREFS to eqSettings),
        manualArtwork = emptyMap(),
        appVersion = "1.0.54",
        exportedAtMs = 1L
    )

    @Test
    fun `backup round trip carries every output profile`() {
        val json = backupJson(
            mapOf(
                "eq_enabled" to true,
                "eqp_speaker_enabled" to true,
                "eqp_speaker_band_0" to 3,
                "eqp_bluetooth_enabled" to false,
                "eqp_bluetooth_preset" to "vocal",
                "eqp_bluetooth_bass" to 20,
                "eqp_usb_preamp" to 70,
                "eqp_migrated_v1" to true
            )
        )
        val parsed = AppBackup.parse(json)
        assertNotNull(parsed)
        parsed!!
        assertTrue(parsed.hasEqOutputProfiles)
        val eq = parsed.settings[AppBackup.EQ_PREFS]!!
        assertEquals(3, eq["eqp_speaker_band_0"])
        assertEquals("vocal", eq["eqp_bluetooth_preset"])
        assertEquals(70, eq["eqp_usb_preamp"])
        assertEquals(0, parsed.skippedEntries)
    }

    @Test
    fun `old backup without profiles parses and says so`() {
        val json = backupJson(
            mapOf("eq_enabled" to true, "eq_band_0" to 4)
        )
        val parsed = AppBackup.parse(json)
        assertNotNull(parsed)
        parsed!!
        assertFalse(parsed.hasEqOutputProfiles)
        assertEquals(
            4, parsed.settings[AppBackup.EQ_PREFS]!!["eq_band_0"]
        )
        val summary = AppBackup.reportFor(
            audios = emptyList(), videos = emptyList(),
            downloaded = emptyList(), playlists = emptyList(),
            manualArtworkCount = 0,
            eqOutputProfiles = parsed.hasEqOutputProfiles
        ).summaryArabic(restored = true)
        assertTrue(summary.contains("لا يحمل ملفات معادل لكل مخرج"))
    }

    @Test
    fun `foreign eq keys and bad values are rejected and counted`() {
        // بناء يدوي: buildJson نفسه يصفّي عند التصدير،
        // فالفحص هنا على تحليل ملف غريب/معدّل.
        val json = """
            {"format":"aw-player-backup","formatVersion":1,
             "audios":[],"videos":[],"downloaded":[],
             "playlists":[],"history":[],
             "settings":{"vibe_player_eq":{
               "eq_enabled":{"t":"b","v":true},
               "eqp_bluetooth_band_0":{"t":"i","v":5},
               "eqp_bluetooth_band_99":{"t":"i","v":5},
               "eqp_mars_enabled":{"t":"b","v":true},
               "eq_preset":{"t":"s","v":"not_a_preset"},
               "eqp_usb_bass":{"t":"s","v":"loud"},
               "secret_key":{"t":"s","v":"x"}
             }}}
        """.trimIndent()
        val parsed = AppBackup.parse(json)
        assertNotNull(parsed)
        parsed!!
        val eq = parsed.settings[AppBackup.EQ_PREFS]!!
        assertEquals(true, eq["eq_enabled"])
        assertEquals(5, eq["eqp_bluetooth_band_0"])
        assertFalse(eq.containsKey("eqp_bluetooth_band_99"))
        assertFalse(eq.containsKey("eqp_mars_enabled"))
        assertFalse(eq.containsKey("eq_preset"))
        assertFalse(eq.containsKey("eqp_usb_bass"))
        assertFalse(eq.containsKey("secret_key"))
        assertEquals(5, parsed.skippedEntries)
        assertTrue(parsed.hasEqOutputProfiles)
    }

    @Test
    fun `export drops foreign eq keys and clamps values`() {
        val json = backupJson(
            mapOf(
                "eqp_wired_bass" to 250,
                "eqp_wired_band_1" to 99,
                "unknown_key" to "x"
            )
        )
        val parsed = AppBackup.parse(json)
        assertNotNull(parsed)
        val eq = parsed!!.settings[AppBackup.EQ_PREFS]!!
        assertEquals(100, eq["eqp_wired_bass"])
        assertEquals(EQ_BAND_LEVEL_LIMIT_DB, eq["eqp_wired_band_1"])
        assertFalse(eq.containsKey("unknown_key"))
    }

    @Test
    fun `sanitize eq setting strictness`() {
        assertEquals(true, sanitizeEqSetting("eq_enabled", true))
        assertNull(sanitizeEqSetting("eq_enabled", 1))
        assertEquals(
            "flat", sanitizeEqSetting("eqp_generic_preset", "flat")
        )
        assertNull(sanitizeEqSetting("eqp_generic_preset", "bogus"))
        assertNull(sanitizeEqSetting("eq_band_32", 1))
        assertEquals(-30, sanitizeEqSetting("eq_band_0", -99))
        assertTrue(isEqProfileSettingKey("eqp_usb_band_31"))
        assertFalse(isEqProfileSettingKey("eqp_usb_band_32"))
        assertFalse(isEqProfileSettingKey("eq_band_0"))
    }
}
