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
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.media.MediaItemData
import com.example.media.MediaPlayerViewModel
import com.example.media.MediaType
import com.example.media.PlaybackManager
import com.example.ui.components.QueueSheetDialog
import com.example.ui.components.TrackAndSubtitleDialog
import com.example.ui.screens.FullScreenAudioPlayer
import com.example.ui.screens.VideoPlayerScreen
import com.example.ui.theme.MyApplicationTheme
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
 * الجولة 19 (حزمة C) — واجهة: ورقة الطابور تفتح على
 * المقطع الجاري بسياق قبله حتى في طابور عميق،
 * وأهداف لمس المشغّل الصغيرة المثبتة (رقائق A-B في
 * الصوت والفيديو، مؤقت نوم الصوت، تصفير تأخير
 * الترجمة) بحد 48dp.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ar-rSY-w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Round19cUiTest {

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

    private fun item(id: String, title: String, type: MediaType) =
        MediaItemData(
            id = id,
            title = title,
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

    private fun assertTouchTarget(tag: String) {
        val bounds = composeRule.onNodeWithTag(tag).getBoundsInRoot()
        assertTrue(
            "$tag height ${bounds.bottom - bounds.top} < 48dp",
            bounds.bottom - bounds.top >= 48.dp
        )
        assertTrue(
            "$tag width ${bounds.right - bounds.left} < 48dp",
            bounds.right - bounds.left >= 48.dp
        )
    }

    @Test
    fun queueSheetOpensOnCurrentWithContextInDeepQueue() {
        val vm = viewModel()
        val items = (1..500).map { i ->
            item("r19_q$i", "مقطع الطابور رقم $i", MediaType.AUDIO)
        }
        withSeededQueue(items, 400) {
            composeRule.setContent {
                CompositionLocalProvider(
                    LocalLayoutDirection provides LayoutDirection.Rtl
                ) {
                    MyApplicationTheme {
                        QueueSheetDialog(
                            viewModel = vm,
                            onDismiss = {}
                        )
                    }
                }
            }
            composeRule.mainClock.advanceTimeBy(1_000)
            composeRule.waitForIdle()
            // الجاري (401 من 500) ظاهر عند الفتح بلا
            // تمرير يدوي، ومعه سياق ما قبله.
            composeRule.onNodeWithTag("queue_current_item")
                .assertIsDisplayed()
            composeRule.onNodeWithText("مقطع الطابور رقم 401")
                .assertIsDisplayed()
            composeRule.onNodeWithText("مقطع الطابور رقم 399")
                .assertIsDisplayed()
        }
    }

    @Test
    fun audioPlayerSmallChipsAre48dp() {
        val vm = viewModel()
        val audios = (1..4).map {
            item("r19_a$it", "مقطع صوت $it", MediaType.AUDIO)
        }
        withSeededQueue(audios, 1) {
            composeRule.setContent {
                CompositionLocalProvider(
                    LocalLayoutDirection provides LayoutDirection.Rtl
                ) {
                    MyApplicationTheme {
                        Box(Modifier.fillMaxSize()) {
                            FullScreenAudioPlayer(
                                viewModel = vm,
                                onDismiss = {}
                            )
                        }
                    }
                }
            }
            composeRule.waitForIdle()
            // مؤقت النوم انتقل لقائمة «المزيد» ورقائق
            // A/B لا تظهر إلا بعد تفعيل تكرار المقطع
            // منها (تصميم v1.0.78) — نفتح القائمة،
            // نتحقق من هدف لمس المؤقت، نفعّل A-B
            // منها ثم نتحقق من الرقائق وننظّف بعدها.
            composeRule.onNodeWithTag("audio_player_more_button")
                .performClick()
            composeRule.waitForIdle()
            assertTouchTarget("open_sleep_timer_button")
            composeRule.onNodeWithTag("audio_ab_toggle")
                .performClick()
            composeRule.waitForIdle()
            try {
                assertTouchTarget("audio_ab_point_a")
                assertTouchTarget("audio_ab_point_b")
            } finally {
                PlaybackManager.clearABLoop()
            }
        }
    }

    @Test
    fun videoPlayerAbChipsAre48dp() {
        val vm = viewModel()
        val videos = (1..4).map {
            item("r19_v$it", "مقطع فيديو $it", MediaType.VIDEO)
        }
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
            // إعادة تصميم شاشة التشغيل 2026-12-26:
            // رقائق A/B لا تظهر إلا بعد تفعيل تكرار
            // المقطع من «المزيد» — نفعّله هنا مباشرة
            // ثم نتحقق من هدف اللمس وننظّف بعده.
            PlaybackManager.togglePointA()
            composeRule.waitForIdle()
            try {
                assertTouchTarget("video_ab_point_a")
                assertTouchTarget("video_ab_point_b")
            } finally {
                PlaybackManager.clearABLoop()
            }
        }
    }

    @Test
    fun subtitleDelayResetChipIs48dp() {
        val delayBefore = PlaybackManager.subtitleDelayMs.value
        try {
            PlaybackManager.setSubtitleDelayMs(500L)
            composeRule.setContent {
                CompositionLocalProvider(
                    LocalLayoutDirection provides LayoutDirection.Rtl
                ) {
                    MyApplicationTheme {
                        TrackAndSubtitleDialog(
                            videoId = "r19_v1",
                            onAttachSubtitle = { _, _ -> },
                            onDismiss = {}
                        )
                    }
                }
            }
            composeRule.waitForIdle()
            assertTouchTarget("subtitle_delay_reset")
        } finally {
            PlaybackManager.setSubtitleDelayMs(delayBefore)
        }
    }
}
