package com.example

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import com.example.media.MediaItemData
import com.example.media.MediaType
import com.example.media.PlaybackManager
import com.example.ui.components.TrackAndSubtitleDialog
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * الجولة 25 (حزمة C) — زر فصل الترجمة الخارجية في
 * ورقة الترجمة: يظهر فقط إن كانت مرفقة بهذا الفيديو،
 * ونقرته تفصل وتغلق. قبل الجولة لم يكن للفصل سبيل
 * فلا زر أصلاً.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ar-rSY-w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Round25cUiTest {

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
    }

    @Suppress("UNCHECKED_CAST")
    private fun flow(name: String): MutableStateFlow<Any?> =
        PlaybackManager::class.java.getDeclaredField(name)
            .apply { isAccessible = true }
            .get(PlaybackManager) as MutableStateFlow<Any?>

    private fun video(subtitleUri: String?) = MediaItemData(
        id = "r25_video",
        title = "محاضرة",
        artistOrDesc = "",
        mediaUri = "content://media/external/video/media/1",
        artworkUri = "",
        durationMs = 3_600_000L,
        mediaType = MediaType.VIDEO,
        isLocal = true,
        subtitleUri = subtitleUri
    )

    private fun setDialog(
        onDetach: () -> Unit = {},
        onDismiss: () -> Unit = {}
    ) {
        composeRule.setContent {
            CompositionLocalProvider(
                LocalLayoutDirection provides LayoutDirection.Rtl
            ) {
                MyApplicationTheme {
                    Box(Modifier.fillMaxSize()) {
                        TrackAndSubtitleDialog(
                            videoId = "r25_video",
                            onAttachSubtitle = { _, _ -> },
                            onDismiss = onDismiss,
                            onDetachSubtitle = onDetach
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun detachButtonShowsOnlyWithAttachedSubtitleAndDetaches() {
        flow("_currentMediaItem").value =
            video("file:///subtitles/sub_r25_video.srt")
        var detached = 0
        var dismissed = 0
        setDialog(
            onDetach = { detached++ },
            onDismiss = { dismissed++ }
        )
        composeRule.onNodeWithTag("detach_external_subtitle_button")
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        assertEquals(1, detached)
        assertEquals(1, dismissed)
    }

    @Test
    fun detachButtonHiddenWithoutSubtitle() {
        flow("_currentMediaItem").value = video(null)
        setDialog()
        composeRule.onNodeWithTag("detach_external_subtitle_button")
            .assertDoesNotExist()
    }

    @Test
    fun subtitleSheetScreenshotAfter() {
        assumeTrue(
            "screenshots gated",
            System.getProperty("screenshots") == "true"
        )
        flow("_currentMediaItem").value =
            video("file:///subtitles/sub_r25_video.srt")
        setDialog()
        val dialogView = org.robolectric.shadows.ShadowDialog
            .getLatestDialog()
            ?.takeIf { it.isShowing }
            ?.window?.decorView
        if (dialogView != null) {
            composeRule.mainClock.advanceTimeBy(1000)
            composeRule.waitForIdle()
        }
        val captureView = dialogView
            ?.takeIf { it.width > 0 && it.height > 0 }
            ?: composeRule.activity.window.decorView
        val bitmap = android.graphics.Bitmap.createBitmap(
            maxOf(1, captureView.width),
            maxOf(1, captureView.height),
            android.graphics.Bitmap.Config.ARGB_8888
        )
        captureView.draw(android.graphics.Canvas(bitmap))
        val outDir = File("screenshots-out").apply { mkdirs() }
        FileOutputStream(
            File(outDir, "round25c-subtitle-detach-after.png")
        ).use { out ->
            bitmap.compress(
                android.graphics.Bitmap.CompressFormat.PNG, 100, out
            )
        }
    }
}
