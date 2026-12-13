package com.example

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.media.MediaPlayerViewModel
import com.example.media.PlaybackManager
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.MyApplicationTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * الجولة 16 (حزمة C) — واجهة: قسم إعدادات التشغيل في
 * الإعدادات (سرعة برقائق هدف لمسها 48dp ومفتاح إبقاء
 * الشاشة) موصول فعلياً بـ PlaybackManager.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ar-rSY-w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Round16cUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun stubPlaybackServiceBind() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val component = android.content.ComponentName(
            app, com.example.media.PlaybackService::class.java
        )
        Shadows.shadowOf(app)
            .setComponentNameAndServiceForBindService(
                component, android.os.Binder()
            )
    }

    @Test
    fun playbackSettingsSectionControlsSpeedAndKeepScreenOn() {
        val speedBefore = PlaybackManager.playbackSpeed.value
        val keepBefore = PlaybackManager.keepScreenOn.value
        try {
            val vm = MediaPlayerViewModel(
                ApplicationProvider.getApplicationContext<Application>()
            )
            composeRule.setContent {
                CompositionLocalProvider(
                    LocalLayoutDirection provides LayoutDirection.Rtl
                ) {
                    MyApplicationTheme {
                        Box(Modifier.fillMaxSize()) {
                            SettingsScreen(viewModel = vm)
                        }
                    }
                }
            }
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("playback_settings_section")
                .performScrollTo()
                .assertIsDisplayed()

            val chip = composeRule.onNodeWithTag("playback_speed_1.5")
            chip.performScrollTo().assertIsDisplayed()
            val bounds = chip.getBoundsInRoot()
            val chipHeight = bounds.bottom - bounds.top
            assertTrue(
                "speed chip height $chipHeight < 48dp",
                chipHeight >= 48.dp
            )
            chip.performClick()
            composeRule.waitForIdle()
            assertEquals(1.5f, PlaybackManager.playbackSpeed.value)

            val switch = composeRule.onNodeWithTag("keep_screen_on_switch")
            switch.performScrollTo().assertIsDisplayed()
            switch.performClick()
            composeRule.waitForIdle()
            assertEquals(!keepBefore, PlaybackManager.keepScreenOn.value)
        } finally {
            PlaybackManager.setPlaybackSpeed(speedBefore)
            PlaybackManager.setKeepScreenOn(keepBefore)
        }
    }
}
