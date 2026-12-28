package com.example

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import com.example.media.MediaItemData
import com.example.media.MediaPlayerViewModel
import com.example.media.MediaType
import com.example.media.PlaybackManager
import com.example.ui.components.QueueSheetDialog
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * البند 2156 — ورقة الطابور تعلن لقارئ الشاشة موضع
 * كل صف وأيّها الجاري وحالة تشغيله، وأزرار الإجراءات
 * موسومة باسم المقطع.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ar-rSY-w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Batch7LibraryUiTest {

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
        flow("_queue").value = emptyList<MediaItemData>()
        flow("_queueIndex").value = 0
        flow("_currentMediaItem").value = null
        flow("_isPlaying").value = false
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

    private fun stateDescriptionOf(tag: String): String =
        composeRule.onNodeWithTag(tag)
            .fetchSemanticsNode()
            .config[SemanticsProperties.StateDescription]

    @Test
    fun queueRowsAnnouncePositionAndCurrent() {
        val items = (1..5).map { track("b7_$it", "مقطع $it") }
        flow("_queue").value = items
        flow("_queueIndex").value = 1
        flow("_currentMediaItem").value = items[1]
        flow("_isPlaying").value = true
        val vm = MediaPlayerViewModel(
            ApplicationProvider.getApplicationContext<Application>()
        )
        composeRule.setContent {
            CompositionLocalProvider(
                LocalLayoutDirection provides LayoutDirection.Rtl
            ) {
                MyApplicationTheme {
                    Box(Modifier.fillMaxSize()) {
                        QueueSheetDialog(
                            viewModel = vm,
                            onDismiss = {}
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        // الجاري يعلن موضعه وحالته.
        val current = stateDescriptionOf("queue_current_item")
        assertTrue(current, current.contains("المقطع 2 من 5"))
        assertTrue(current, current.contains("الجاري الآن"))
        assertTrue(current, current.contains("يُشغَّل"))

        // بقية الصفوف تعلن موضعها بلا حالة جارٍ.
        for (index in listOf(0, 2, 3)) {
            val description =
                stateDescriptionOf("queue_item_$index")
            assertEquals(
                "المقطع ${index + 1} من 5",
                description
            )
            assertFalse(description.contains("الجاري"))
        }

        // أزرار الإجراءات موسومة باسم مقطعها.
        composeRule
            .onNodeWithContentDescription("نقل «مقطع 3» لأعلى")
            .assertIsDisplayed()
        composeRule
            .onNodeWithContentDescription(
                "إزالة «مقطع 3» من الطابور"
            )
            .assertIsDisplayed()
    }
}
