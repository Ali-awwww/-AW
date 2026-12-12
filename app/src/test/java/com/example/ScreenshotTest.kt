package com.example

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import com.example.media.MediaPlayerViewModel
import com.example.ui.screens.DownloaderScreen
import com.example.ui.screens.MusicScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.VideosScreen
import com.example.ui.theme.MyApplicationTheme
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * أداة لقطات الشاشات (أعيدت الجولة 2): Robolectric برسوم
 * أصلية، عربي RTL، خط 1.3 — بلا محاكي. لا تعمل في
 * الاختبارات العادية؛ تُفعَّل بـ -Dscreenshots=true وتكتب
 * PNG في مجلد screenshots-out بجانب المشروع.
 * حدود صادقة: بلا أشرطة نظام ولا حركة، وبيانات فارغة.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ar-rSY-w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenshotTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @org.junit.Before
    fun stubPlaybackServiceBind() {
        // MediaController يربط PlaybackService عند إنشاء
        // ViewModel؛ Robolectric يعيد مكوّناً فارغاً فينهار.
        val app = ApplicationProvider.getApplicationContext<Application>()
        val component = android.content.ComponentName(
            app, com.example.media.PlaybackService::class.java
        )
        org.robolectric.Shadows.shadowOf(app)
            .setComponentNameAndServiceForBindService(
                component, android.os.Binder()
            )
    }

    private fun capture(
        name: String,
        interact: () -> Unit = {},
        content: @androidx.compose.runtime.Composable () -> Unit
    ) {
        assumeTrue(
            "screenshots gated",
            System.getProperty("screenshots") == "true"
        )
        composeRule.setContent {
            CompositionLocalProvider(
                LocalLayoutDirection provides LayoutDirection.Rtl,
                LocalDensity provides Density(
                    density = 2.625f, fontScale = 1.3f
                )
            ) {
                MyApplicationTheme {
                    Box(Modifier.fillMaxSize()) { content() }
                }
            }
        }
        composeRule.waitForIdle()
        interact()
        composeRule.waitForIdle()
        // التقاط النافذة لا يعمل تحت Robolectric؛ نرسم
        // AndroidComposeView يدوياً على Canvas.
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
        val width = maxOf(1, composeView.width)
        val height = maxOf(1, composeView.height)
        val bitmap = android.graphics.Bitmap.createBitmap(
            width, height, android.graphics.Bitmap.Config.ARGB_8888
        )
        composeView.draw(android.graphics.Canvas(bitmap))
        val outDir = File("screenshots-out").apply { mkdirs() }
        FileOutputStream(File(outDir, "$name.png")).use { out ->
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
        }
    }

    private fun viewModel(): MediaPlayerViewModel =
        MediaPlayerViewModel(ApplicationProvider.getApplicationContext<Application>())

    @Test
    fun downloadScreen() {
        val vm = viewModel()
        capture("download") { DownloaderScreen(viewModel = vm) }
    }

    @Test
    fun listenScreen() {
        val vm = viewModel()
        capture("listen") { MusicScreen(viewModel = vm) }
    }

    @Test
    fun playScreen() {
        val vm = viewModel()
        capture("play") { VideosScreen(viewModel = vm) }
    }

    @Test
    fun settingsScreen() {
        val vm = viewModel()
        capture("settings") { SettingsScreen(viewModel = vm) }
    }

    // ---- الجولة 3: لقطات مبذورة (بيانات حقيقية الشكل) ----
    // بلا بذر كانت اللقطات فارغة فلا يظهر حجب الزر العائم
    // ولا طبقات الترويسة فوق أول مقطع. البذر بانعكاس على
    // تدفقات ViewModel الخاصة — أداة لقطات فقط، لا إنتاج.

    @Suppress("UNCHECKED_CAST")
    private fun seed(vm: MediaPlayerViewModel, field: String, value: Any) {
        val f = MediaPlayerViewModel::class.java.getDeclaredField(field)
        f.isAccessible = true
        (f.get(vm) as kotlinx.coroutines.flow.MutableStateFlow<Any>).value = value
    }

    private fun seededAudios(count: Int) = (1..count).map { i ->
        com.example.media.MediaItemData(
            id = "seed_audio_$i",
            title = "محاضرة في الصبر والثبات — الجزء $i",
            artistOrDesc = "الشيخ سمير مصطفى",
            mediaUri = "content://media/external/audio/media/$i",
            artworkUri = "",
            durationMs = 1_800_000L + i * 60_000L,
            mediaType = com.example.media.MediaType.AUDIO,
            category = "General",
            isLocal = true,
            artist = "سمير مصطفى"
        )
    }

    private fun seededVideos(count: Int) = (1..count).map { i ->
        com.example.media.MediaItemData(
            id = "seed_video_$i",
            title = "درس في التفسير — الحلقة $i",
            artistOrDesc = "قناة الدروس",
            mediaUri = "content://media/external/video/media/$i",
            artworkUri = "",
            durationMs = 2_400_000L + i * 60_000L,
            mediaType = com.example.media.MediaType.VIDEO,
            category = "General",
            isLocal = true
        )
    }

    private fun swipeListUp() {
        val node = composeRule.onAllNodes(
            androidx.compose.ui.test.hasScrollAction()
        )[0]
        node.performTouchInput {
            swipeUp(startY = height * 0.85f, endY = height * 0.25f, durationMillis = 400)
        }
        composeRule.waitForIdle()
        node.performTouchInput {
            swipeUp(startY = height * 0.85f, endY = height * 0.25f, durationMillis = 400)
        }
    }

    @Test
    fun listenSeededScreen() {
        val vm = viewModel()
        val audios = seededAudios(30)
        seed(vm, "_allAudios", audios)
        seed(
            vm, "_playbackHistory",
            audios.take(3).map {
                com.example.media.PlaybackHistoryEntry(it, 600_000L, it.durationMs)
            }
        )
        capture("listen-seeded") { MusicScreen(viewModel = vm) }
    }

    @Test
    fun listenSeededScrolledScreen() {
        val vm = viewModel()
        seed(vm, "_allAudios", seededAudios(30))
        capture("listen-seeded-scrolled", interact = { swipeListUp() }) {
            MusicScreen(viewModel = vm)
        }
    }

    @Test
    fun playSeededScrolledScreen() {
        val vm = viewModel()
        seed(vm, "_allVideos", seededVideos(30))
        capture("play-seeded-scrolled", interact = { swipeListUp() }) {
            VideosScreen(viewModel = vm)
        }
    }
}
