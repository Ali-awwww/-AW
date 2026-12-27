package com.example

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import com.example.media.MediaItemData
import com.example.media.MediaPlayerViewModel
import com.example.media.MediaType
import com.example.media.PlaybackManager
import com.example.ui.components.QueueSheetDialog
import com.example.ui.components.TrackAndSubtitleDialog
import com.example.ui.screens.BottomMiniPlayer
import com.example.ui.screens.FullScreenAudioPlayer
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * الجولة 23 (حزمة D) — واجهة المشغّل: ترجيع 10ث من
 * المصغّر، «شغّله تالياً» بنقرة في الطابور، تأخير
 * ترجمة ±1ث، سرعة ظاهرة ووقت متبقٍّ في الصوت.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ar-rSY-w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Round23dUiTest {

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

    @After
    fun restorePlaybackState() {
        PlaybackManager.setPlaybackSpeed(1.0f, persist = false)
        PlaybackManager.setSubtitleDelayMs(0L)
        flow("_queue").value = emptyList<MediaItemData>()
        flow("_queueIndex").value = 0
        flow("_currentMediaItem").value = null
    }

    @Suppress("UNCHECKED_CAST")
    private fun flow(name: String): MutableStateFlow<Any?> =
        PlaybackManager::class.java.getDeclaredField(name)
            .apply { isAccessible = true }
            .get(PlaybackManager) as MutableStateFlow<Any?>

    private fun track(id: String, title: String) = MediaItemData(
        id = id,
        title = title,
        artistOrDesc = "سمير مصطفى",
        mediaUri = "content://media/external/audio/media/$id",
        artworkUri = "",
        durationMs = 1_980_000L,
        mediaType = MediaType.AUDIO,
        isLocal = true,
        artist = "سمير مصطفى"
    )

    private fun seedQueue(count: Int, index: Int) {
        val items = (1..count).map { track("r23_$it", "مقطع $it") }
        flow("_queue").value = items
        flow("_queueIndex").value = index
        flow("_currentMediaItem").value = items[index]
        flow("_currentPositionMs").value = 600_000L
        flow("_durationMs").value = items[index].durationMs
        flow("_isBuffering").value = false
    }

    private fun viewModel() = MediaPlayerViewModel(
        ApplicationProvider.getApplicationContext<Application>()
    )

    private fun setRtl(content: @androidx.compose.runtime.Composable () -> Unit) {
        composeRule.setContent {
            CompositionLocalProvider(
                LocalLayoutDirection provides LayoutDirection.Rtl
            ) {
                MyApplicationTheme {
                    Box(Modifier.fillMaxSize()) { content() }
                }
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun miniPlayerHasRewind10() {
        seedQueue(6, 2)
        val vm = viewModel()
        setRtl { BottomMiniPlayer(viewModel = vm) }
        composeRule.onNodeWithTag("mini_player_rewind10")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("mini_player_play_pause")
            .assertIsDisplayed()
    }

    @Test
    fun queuePlayNextMovesFarItemAfterCurrent() {
        seedQueue(10, 1)
        val vm = viewModel()
        setRtl {
            QueueSheetDialog(viewModel = vm, onDismiss = {})
        }
        composeRule.onNodeWithText("المقطع 2 من 10 • إعادة الترتيب أو التشغيل الفوري")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("queue_play_next_5")
            .performClick()
        composeRule.waitForIdle()
        val queue = PlaybackManager.queue.value
        assertEquals("r23_6", queue[2].id)
        assertEquals("r23_2", queue[1].id)
        assertEquals(1, PlaybackManager.queueIndex.value)
    }

    @Test
    fun subtitleSecondStepButtonsAdjustByOneSecond() {
        PlaybackManager.setSubtitleDelayMs(0L)
        setRtl {
            TrackAndSubtitleDialog(
                videoId = "r23_video",
                onAttachSubtitle = { _, _ -> },
                onDismiss = {}
            )
        }
        composeRule.onNodeWithTag("subtitle_delay_plus_second")
            .performClick()
        composeRule.waitForIdle()
        assertEquals(1_000L, PlaybackManager.subtitleDelayMs.value)
        composeRule.onNodeWithTag("subtitle_delay_minus_second")
            .performClick()
        composeRule.onNodeWithTag("subtitle_delay_minus_second")
            .performClick()
        composeRule.waitForIdle()
        assertEquals(-1_000L, PlaybackManager.subtitleDelayMs.value)
    }

    @Test
    fun audioPlayerShowsSpeedAndRemainingToggle() {
        seedQueue(30, 2)
        PlaybackManager.setPlaybackSpeed(1.5f, persist = false)
        val vm = viewModel()
        setRtl {
            FullScreenAudioPlayer(viewModel = vm, onDismiss = {})
        }
        composeRule.onNodeWithText("1.5x").assertIsDisplayed()
        // الترتيب الجديد في الشريط العلوي: موضع
        // الطابور أولاً ثم الفئة.
        composeRule.onNodeWithText("3 من 30 • General")
            .assertIsDisplayed()
        // المدة 33:00 والموضع 10:00 فالمتبقي -23:00.
        composeRule.onNodeWithTag("audio_duration_toggle")
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("-23:00").assertIsDisplayed()
    }
}
