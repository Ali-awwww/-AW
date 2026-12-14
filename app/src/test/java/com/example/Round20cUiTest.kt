package com.example

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import com.example.media.MediaItemData
import com.example.media.MediaPlayerViewModel
import com.example.media.MediaType
import com.example.media.PlaybackManager
import com.example.ui.components.TrackAndSubtitleDialog
import com.example.ui.screens.VideoPlayerScreen
import com.example.ui.theme.MyApplicationTheme
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * الجولة 20 (حزمة C) — واجهة: منزلق فيديو بمدة
 * مجهولة معطّل فلا بحث إلى الصفر، وورقة الترجمة
 * تعلن .ass ضمن المدعوم.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ar-rSY-w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Round20cUiTest {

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

    private fun video(id: String) = MediaItemData(
        id = id,
        title = "فيديو $id",
        artistOrDesc = "قناة الدروس",
        mediaUri = "content://media/external/media/$id",
        artworkUri = "",
        durationMs = 1_800_000L,
        mediaType = MediaType.VIDEO,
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

    @Test
    fun videoSliderDisabledWhenDurationUnknown() {
        val vm = viewModel()
        val videos = (1..3).map { video("r20_v$it") }
        val queueFlow = playbackFlow("_queue")
        val indexFlow = playbackFlow("_queueIndex")
        val currentFlow = playbackFlow("_currentMediaItem")
        val durationFlow = playbackFlow("_durationMs")
        val oldQueue = queueFlow.value
        val oldIndex = indexFlow.value
        val oldCurrent = currentFlow.value
        val oldDuration = durationFlow.value
        try {
            queueFlow.value = videos
            indexFlow.value = 1
            currentFlow.value = videos[1]
            // مدة مجهولة قبل الجاهزية.
            durationFlow.value = 0L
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
            composeRule.onNodeWithTag("video_progress_slider")
                .assertIsNotEnabled()
        } finally {
            queueFlow.value = oldQueue
            indexFlow.value = oldIndex
            currentFlow.value = oldCurrent
            durationFlow.value = oldDuration
        }
    }

    @Test
    fun subtitleDialogAnnouncesAssSupport() {
        composeRule.setContent {
            CompositionLocalProvider(
                LocalLayoutDirection provides LayoutDirection.Rtl
            ) {
                MyApplicationTheme {
                    TrackAndSubtitleDialog(
                        videoId = "r20_v1",
                        onAttachSubtitle = { _, _ -> },
                        onDismiss = {}
                    )
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(
            "إضافة ملف ترجمة (.srt / .vtt / .ass / .ttml)"
        ).assertIsDisplayed()
    }
}
