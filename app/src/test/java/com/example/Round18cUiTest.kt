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
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.media.MediaItemData
import com.example.media.MediaPlayerViewModel
import com.example.media.MediaType
import com.example.media.PlaybackManager
import com.example.ui.components.TrackAndSubtitleDialog
import com.example.ui.screens.VideoPlayerScreen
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
 * الجولة 18 (حزمة C) — واجهة: معادل صوتي في مشغّل
 * الفيديو بنفس ورقة الصوت ومصدره (التبديل فيها يبدّل
 * حالة ViewModel نفسها)، وتأخير/لون ترجمة محفوظان من
 * ورقة الترجمة والمسارات يُطبَّقان فوراً.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ar-rSY-w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Round18cUiTest {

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

    private fun viewModel() = MediaPlayerViewModel(
        ApplicationProvider.getApplicationContext<Application>()
    )

    private fun item(id: String, type: MediaType) = MediaItemData(
        id = id,
        title = "مقطع $id",
        artistOrDesc = "قناة الدروس",
        mediaUri = "content://media/external/media/$id",
        artworkUri = "",
        durationMs = 1_800_000L,
        mediaType = type,
        category = "General",
        isLocal = true
    )

    @Suppress("UNCHECKED_CAST")
    private fun playbackFlow(name: String) =
        PlaybackManager::class.java
            .getDeclaredField(name)
            .apply { isAccessible = true }
            .get(PlaybackManager)
            as kotlinx.coroutines.flow.MutableStateFlow<Any?>

    private fun withSeededQueue(
        items: List<MediaItemData>,
        index: Int,
        block: () -> Unit
    ) {
        val queueFlow = playbackFlow("_queue")
        val indexFlow = playbackFlow("_queueIndex")
        val currentFlow = playbackFlow("_currentMediaItem")
        val oldQueue = queueFlow.value
        val oldIndex = indexFlow.value
        val oldCurrent = currentFlow.value
        try {
            queueFlow.value = items
            indexFlow.value = index
            currentFlow.value = items.getOrNull(index)
            block()
        } finally {
            queueFlow.value = oldQueue
            indexFlow.value = oldIndex
            currentFlow.value = oldCurrent
        }
    }

    @Test
    fun videoEqualizerButtonOpensSameEqualizerSheet() {
        val vm = viewModel()
        val enabledBefore = vm.equalizerState.value.isEnabled
        try {
            val videos = (1..4).map { item("r18_v$it", MediaType.VIDEO) }
            withSeededQueue(videos, 1) {
                composeRule.setContent {
                    CompositionLocalProvider(
                        LocalLayoutDirection provides LayoutDirection.Rtl
                    ) {
                        MyApplicationTheme {
                            Box(Modifier.fillMaxSize()) {
                                VideoPlayerScreen(
                                    video = videos[1],
                                    onClose = {},
                                    viewModel = vm
                                )
                            }
                        }
                    }
                }
                composeRule.waitForIdle()

                // المعادل في قائمة «المزيد» منذ تصميم
                // v1.0.78 — نفتحها ثم نتحقق منه وننقره.
                composeRule.onNodeWithTag("video_more_button")
                    .performClick()
                composeRule.waitForIdle()
                val node = composeRule
                    .onNodeWithTag("video_equalizer_button")
                node.assertIsDisplayed()
                val bounds = node.getBoundsInRoot()
                assertTrue(
                    "video_equalizer_button height " +
                        "${bounds.bottom - bounds.top} < 48dp",
                    bounds.bottom - bounds.top >= 48.dp
                )

                // الورقة نفسها كما في الصوت، وتبديلها يبدّل
                // حالة المصدر الواحد نفسه لا نسخة فيديو.
                node.performClick()
                composeRule.waitForIdle()
                composeRule.onNode(hasText("معادل الصوت"))
                    .assertIsDisplayed()
                composeRule
                    .onNodeWithTag("equalizer_master_switch")
                    .performClick()
                composeRule.waitForIdle()
                assertEquals(
                    !enabledBefore,
                    vm.equalizerState.value.isEnabled
                )
            }
        } finally {
            if (vm.equalizerState.value.isEnabled != enabledBefore) {
                vm.setEqualizerEnabled(enabledBefore)
            }
        }
    }

    @Test
    fun subtitleDelayAndColorChipsSetPersistedState() {
        val delayBefore = PlaybackManager.subtitleDelayMs.value
        val colorBefore = PlaybackManager.subtitleColorId.value
        try {
            PlaybackManager.setSubtitleDelayMs(0L)
            composeRule.setContent {
                CompositionLocalProvider(
                    LocalLayoutDirection provides LayoutDirection.Rtl
                ) {
                    MyApplicationTheme {
                        TrackAndSubtitleDialog(
                            videoId = "r18_v1",
                            onAttachSubtitle = { _, _ -> },
                            onDismiss = {}
                        )
                    }
                }
            }
            composeRule.waitForIdle()
            composeRule.onNode(hasText("تأخير الترجمة"))
                .assertIsDisplayed()
            composeRule.onNode(hasText("لون الترجمة"))
                .assertIsDisplayed()

            // خطوتان موجباً = نصف ثانية تأخير.
            composeRule.onNodeWithTag("subtitle_delay_plus")
                .performClick()
            composeRule.onNodeWithTag("subtitle_delay_plus")
                .performClick()
            composeRule.waitForIdle()
            assertEquals(
                500L, PlaybackManager.subtitleDelayMs.value
            )
            composeRule.onNode(hasText("+0.5 ث"))
                .assertIsDisplayed()

            // خطوة سالباً تعيد ربعاً، والتصفير يعيد صفراً.
            composeRule.onNodeWithTag("subtitle_delay_minus")
                .performClick()
            composeRule.waitForIdle()
            assertEquals(
                250L, PlaybackManager.subtitleDelayMs.value
            )
            composeRule.onNodeWithTag("subtitle_delay_reset")
                .performClick()
            composeRule.waitForIdle()
            assertEquals(
                0L, PlaybackManager.subtitleDelayMs.value
            )

            // اللون يُحفَظ فوراً، والافتراضي يعيده.
            composeRule.onNodeWithTag("subtitle_color_yellow")
                .performClick()
            composeRule.waitForIdle()
            assertEquals(
                "yellow", PlaybackManager.subtitleColorId.value
            )
            composeRule.onNodeWithTag("subtitle_color_default")
                .performClick()
            composeRule.waitForIdle()
            assertEquals(
                "default", PlaybackManager.subtitleColorId.value
            )
        } finally {
            PlaybackManager.setSubtitleDelayMs(delayBefore)
            PlaybackManager.setSubtitleColorId(colorBefore)
        }
    }
}
