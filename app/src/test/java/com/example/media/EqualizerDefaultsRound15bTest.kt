package com.example.media

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * الجولة 15 (حزمة B، تدقيق P2 بند 29): معادل جديد لم
 * يطلبه المستخدم لا يُفعَّل ولا باس افتراضياً، وأي
 * ضبط محفوظ صراحة يبقى كما اختاره صاحبه.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EqualizerDefaultsRound15bTest {

    private lateinit var app: Application

    @Before
    fun setup() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences("vibe_player_eq", Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @Test
    fun `fresh equalizer is off with no bass boost`() {
        val state = AudioEqualizerManager(app).equalizerState.value
        assertFalse(state.isEnabled)
        assertEquals(0, state.bassBoostStrength)
        assertEquals(0, state.preampGainPercent)
        assertTrue(state.bands.all { it.levelDb == 0 })
    }

    @Test
    fun `explicitly saved equalizer settings are preserved`() {
        app.getSharedPreferences("vibe_player_eq", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("eq_enabled", true)
            .putInt("eq_bass_boost", 20)
            .commit()
        val state = AudioEqualizerManager(app).equalizerState.value
        assertTrue(state.isEnabled)
        assertEquals(20, state.bassBoostStrength)
    }

    @Test
    fun `user enabling equalizer persists across managers`() {
        val manager = AudioEqualizerManager(app)
        manager.setEqualizerEnabled(true)
        manager.setBassBoost(35)
        val restored = AudioEqualizerManager(app).equalizerState.value
        assertTrue(restored.isEnabled)
        assertEquals(35, restored.bassBoostStrength)
    }
}
