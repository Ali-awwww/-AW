package com.example

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import com.example.media.MediaItemData
import com.example.media.MediaPlayerViewModel
import com.example.media.MediaType
import com.example.media.PlaybackManager
import com.example.ui.screens.VideoPlayerScreen
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.flow.MutableStateFlow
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
 * لقطة شاشة التشغيل أفقياً بعد إعادة تصميم الأزرار
 * 2026-12-26 — مقاس هاتف أفقي، RTL، خط 1.3، داكن.
 * مبوّبة بـ -Dscreenshots=true كسائر اللقطات.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ar-rSY-w891dp-h411dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VideoPlayerLandscapeScreenshotTest {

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

    @Suppress("UNCHECKED_CAST")
    private fun playbackFlow(name: String) =
        PlaybackManager::class.java
            .getDeclaredField(name)
            .apply { isAccessible = true }
            .get(PlaybackManager) as MutableStateFlow<Any?>

    @Test
    fun videoPlayerRedesignLandscapeScreen() {
        assumeTrue(
            "screenshots gated",
            System.getProperty("screenshots") == "true"
        )
        val vm = MediaPlayerViewModel(
            ApplicationProvider.getApplicationContext<Application>()
        )
        val videos = (1..6).map { i ->
            MediaItemData(
                id = "seed_video_$i",
                title = "درس في التفسير — الحلقة $i",
                artistOrDesc = "قناة الدروس",
                mediaUri = "content://media/external/video/media/$i",
                artworkUri = "",
                durationMs = 2_400_000L + i * 60_000L,
                mediaType = MediaType.VIDEO,
                category = "General",
                isLocal = true
            )
        }
        val queueFlow = playbackFlow("_queue")
        val indexFlow = playbackFlow("_queueIndex")
        val currentFlow = playbackFlow("_currentMediaItem")
        val positionFlow = playbackFlow("_currentPositionMs")
        val durationFlow = playbackFlow("_durationMs")
        val bufferingFlow = playbackFlow("_isBuffering")
        val old = listOf(
            queueFlow.value, indexFlow.value, currentFlow.value,
            positionFlow.value, durationFlow.value, bufferingFlow.value
        )
        try {
            queueFlow.value = videos
            indexFlow.value = 2
            currentFlow.value = videos[2]
            positionFlow.value = 600_000L
            durationFlow.value = videos[2].durationMs
            bufferingFlow.value = false
            composeRule.setContent {
                CompositionLocalProvider(
                    LocalLayoutDirection provides LayoutDirection.Rtl,
                    LocalDensity provides Density(
                        density = 2.625f, fontScale = 1.3f
                    )
                ) {
                    MyApplicationTheme(darkTheme = true) {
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
            val activity = composeRule.activity
            val composeView = activity.window.decorView
                .findViewById<android.view.View>(android.R.id.content)
                .let { root ->
                    fun find(v: android.view.View): android.view.View? {
                        if (v.javaClass.name.contains("AndroidComposeView")) return v
                        if (v is android.view.ViewGroup) {
                            for (i in 0 until v.childCount) {
                                find(v.getChildAt(i))?.let { return it }
                            }
                        }
                        return null
                    }
                    find(root) ?: root
                }
            val bitmap = android.graphics.Bitmap.createBitmap(
                maxOf(1, composeView.width),
                maxOf(1, composeView.height),
                android.graphics.Bitmap.Config.ARGB_8888
            )
            composeView.draw(android.graphics.Canvas(bitmap))
            val outDir = File("screenshots-out").apply { mkdirs() }
            FileOutputStream(
                File(outDir, "video-player-redesign-landscape.png")
            ).use { out ->
                bitmap.compress(
                    android.graphics.Bitmap.CompressFormat.PNG, 100, out
                )
            }
        } finally {
            queueFlow.value = old[0]
            indexFlow.value = old[1]
            currentFlow.value = old[2]
            positionFlow.value = old[3]
            durationFlow.value = old[4]
            bufferingFlow.value = old[5]
        }
    }
}
