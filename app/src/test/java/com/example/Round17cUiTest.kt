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
import com.example.media.RepeatState
import com.example.ui.components.TrackAndSubtitleDialog
import com.example.ui.screens.FullScreenAudioPlayer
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
 * الجولة 17 (حزمة C، تدقيق P3 بندا 48 و51) — واجهة:
 * مشغّل الفيديو بمستوى الصوت (سابق/التالي/خلط/تكرار/
 * طابور/مؤقت نوم موصولة فعلياً)، تخطي ±10 في الصوت،
 * وحجم خط ترجمة محفوظ من ورقة الترجمة والمسارات.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ar-rSY-w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Round17cUiTest {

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
    fun videoPlayerHasAudioLevelControlsWired() {
        val shuffleBefore = PlaybackManager.isShuffle.value
        val repeatBefore = PlaybackManager.repeatMode.value
        try {
            val vm = viewModel()
            val videos = (1..6).map { item("r17_v$it", MediaType.VIDEO) }
            withSeededQueue(videos, 2) {
                composeRule.setContent {
                    CompositionLocalProvider(
                        LocalLayoutDirection provides LayoutDirection.Rtl
                    ) {
                        MyApplicationTheme {
                            Box(Modifier.fillMaxSize()) {
                                VideoPlayerScreen(
                                    video = videos[2],
                                    onClose = {},
                                    viewModel = vm
                                )
                            }
                        }
                    }
                }
                composeRule.waitForIdle()

                fun assert48(tag: String) {
                    val node = composeRule.onNodeWithTag(tag)
                    node.assertIsDisplayed()
                    val bounds = node.getBoundsInRoot()
                    assertTrue(
                        "$tag height ${bounds.bottom - bounds.top} < 48dp",
                        bounds.bottom - bounds.top >= 48.dp
                    )
                }
                fun openMoreMenu() {
                    composeRule.onNodeWithTag("video_more_button")
                        .performClick()
                    composeRule.waitForIdle()
                }

                // السابق/التالي ظاهران في وسط الشاشة،
                // وبقية أدوات مستوى الصوت انتقلت لقائمة
                // «المزيد» بتصميم v1.0.78 المعتمد — نفتحها
                // ونتحقق من كل عنصر وهدف لمسه فيها.
                assert48("video_previous_button")
                assert48("video_next_button")
                openMoreMenu()
                listOf(
                    "video_shuffle_button",
                    "video_repeat_button",
                    "video_queue_button",
                    "video_sleep_timer_button"
                ).forEach { assert48(it) }

                // الخلط موصول فعلاً لا زراً شكلياً.
                composeRule.onNodeWithTag("video_shuffle_button")
                    .performClick()
                composeRule.waitForIdle()
                assertEquals(
                    !shuffleBefore,
                    PlaybackManager.isShuffle.value
                )

                // التكرار يدور OFF -> ALL -> ONE -> OFF.
                // (نقر الخلط أغلق القائمة — نعيد فتحها.)
                openMoreMenu()
                composeRule.onNodeWithTag("video_repeat_button")
                    .performClick()
                composeRule.waitForIdle()
                val expectedRepeat = when (repeatBefore) {
                    RepeatState.OFF -> RepeatState.ALL
                    RepeatState.ALL -> RepeatState.ONE
                    RepeatState.ONE -> RepeatState.OFF
                }
                assertEquals(
                    expectedRepeat,
                    PlaybackManager.repeatMode.value
                )

                // ورقة الطابور تفتح وتعرض الطابور الجاري.
                openMoreMenu()
                composeRule.onNodeWithTag("video_queue_button")
                    .performClick()
                composeRule.waitForIdle()
                composeRule.onNode(
                    hasText("طابور التشغيل (6)", substring = true)
                ).assertIsDisplayed()
            }
        } finally {
            if (PlaybackManager.isShuffle.value != shuffleBefore) {
                PlaybackManager.toggleShuffle()
            }
            while (PlaybackManager.repeatMode.value != repeatBefore) {
                PlaybackManager.cycleRepeatMode()
            }
        }
    }

    @Test
    fun videoSleepTimerButtonOpensSleepDialog() {
        val vm = viewModel()
        val videos = (1..3).map { item("r17_s$it", MediaType.VIDEO) }
        withSeededQueue(videos, 0) {
            composeRule.setContent {
                CompositionLocalProvider(
                    LocalLayoutDirection provides LayoutDirection.Rtl
                ) {
                    MyApplicationTheme {
                        Box(Modifier.fillMaxSize()) {
                            VideoPlayerScreen(
                                video = videos[0],
                                onClose = {},
                                viewModel = vm
                            )
                        }
                    }
                }
            }
            composeRule.waitForIdle()
            // مؤقت النوم في قائمة «المزيد» منذ تصميم
            // v1.0.78 — نفتحها ثم ننقره.
            composeRule.onNodeWithTag("video_more_button")
                .performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("video_sleep_timer_button")
                .performClick()
            composeRule.waitForIdle()
            composeRule.onNode(hasText("مؤقت النوم"))
                .assertIsDisplayed()
        }
    }

    @Test
    fun audioPlayerHasSkip10Buttons() {
        val vm = viewModel()
        val audios = (1..4).map { item("r17_a$it", MediaType.AUDIO) }
        withSeededQueue(audios, 1) {
            composeRule.setContent {
                CompositionLocalProvider(
                    LocalLayoutDirection provides LayoutDirection.Rtl
                ) {
                    MyApplicationTheme {
                        FullScreenAudioPlayer(
                            viewModel = vm,
                            onDismiss = {}
                        )
                    }
                }
            }
            composeRule.waitForIdle()
            listOf(
                "audio_rewind10_button",
                "audio_forward10_button"
            ).forEach { tag ->
                val node = composeRule.onNodeWithTag(tag)
                node.assertIsDisplayed()
                val bounds = node.getBoundsInRoot()
                assertTrue(
                    "$tag height ${bounds.bottom - bounds.top} < 48dp",
                    bounds.bottom - bounds.top >= 48.dp
                )
                // بلا مشغّل فعلي النقر لا ينهار (skip* تعود
                // مبكراً) — التوصيل نفسه بـ skipBackward/
                // skipForward كما في الفيديو.
                node.performClick()
                composeRule.waitForIdle()
            }
        }
    }

    @Test
    fun subtitleSizeChipsSetPersistedScale() {
        val scaleBefore = PlaybackManager.subtitleTextSizeScale.value
        try {
            composeRule.setContent {
                CompositionLocalProvider(
                    LocalLayoutDirection provides LayoutDirection.Rtl
                ) {
                    MyApplicationTheme {
                        TrackAndSubtitleDialog(
                            videoId = "r17_v1",
                            onAttachSubtitle = { _, _ -> },
                            onDismiss = {}
                        )
                    }
                }
            }
            composeRule.waitForIdle()
            composeRule.onNode(hasText("حجم خط الترجمة"))
                .assertIsDisplayed()

            composeRule.onNodeWithTag("subtitle_text_size_1_5")
                .performClick()
            composeRule.waitForIdle()
            assertEquals(
                1.5f,
                PlaybackManager.subtitleTextSizeScale.value,
                0f
            )

            composeRule.onNodeWithTag("subtitle_text_size_0_75")
                .performClick()
            composeRule.waitForIdle()
            assertEquals(
                0.75f,
                PlaybackManager.subtitleTextSizeScale.value,
                0f
            )
        } finally {
            PlaybackManager.setSubtitleTextSizeScale(scaleBefore)
        }
    }
}
