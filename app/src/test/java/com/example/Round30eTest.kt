package com.example

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import com.example.media.LyricsSource
import com.example.media.MediaItemData
import com.example.media.MediaPlayerViewModel
import com.example.media.MediaType
import com.example.media.PlaybackManager
import com.example.media.parseLyricsText
import com.example.ui.components.LyricsSheet
import com.example.ui.screens.DownloaderScreen
import com.example.ui.screens.FullScreenAudioPlayer
import com.example.ui.screens.MusicScreen
import com.example.ui.screens.VideosScreen
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowToast
import java.io.File
import java.io.FileOutputStream

/**
 * الجولة 30 (حزمة E): فراغ البحث/الفئة كان يقول «لا
 * مقاطع بعد، استورد» والمكتبة ممتلئة (رسالة غير صادقة
 * وطريق خروج مخفي)، رقائق مبدّل العرض وسطر الكلمات
 * وتبديل المدة دون 48dp، ولصق حافظة فارغة صامت.
 * لقطات 822×1782 عربي RTL بخط 1.3، محروسة
 * بـ -Dscreenshots=true.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ar-rSY-w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Round30eTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @org.junit.Before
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
        @Suppress("UNCHECKED_CAST")
        fun flow(name: String) =
            PlaybackManager::class.java.getDeclaredField(name)
                .apply { isAccessible = true }
                .get(PlaybackManager) as MutableStateFlow<Any?>
        flow("_queue").value = emptyList<MediaItemData>()
        flow("_queueIndex").value = 0
        flow("_currentMediaItem").value = null
    }

    private fun setContent(
        content: @androidx.compose.runtime.Composable () -> Unit
    ) {
        composeRule.setContent {
            CompositionLocalProvider(
                LocalLayoutDirection provides LayoutDirection.Rtl,
                LocalDensity provides Density(
                    density = 2.0f, fontScale = 1.3f
                )
            ) {
                MyApplicationTheme {
                    Box(Modifier.fillMaxSize()) { content() }
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun capture(
        name: String,
        content: @androidx.compose.runtime.Composable () -> Unit
    ) {
        org.junit.Assume.assumeTrue(
            "screenshots gated",
            System.getProperty("screenshots") == "true"
        )
        setContent(content)
        val root = composeRule.activity.window.decorView
            .findViewById<android.view.View>(android.R.id.content)
        fun find(v: android.view.View): android.view.View? {
            if (v.javaClass.name.contains("AndroidComposeView")) {
                return v
            }
            if (v is android.view.ViewGroup) {
                for (i in 0 until v.childCount) {
                    find(v.getChildAt(i))?.let { return it }
                }
            }
            return null
        }
        val composeView = find(root) ?: root
        val bitmap = android.graphics.Bitmap.createBitmap(
            maxOf(1, composeView.width),
            maxOf(1, composeView.height),
            android.graphics.Bitmap.Config.ARGB_8888
        )
        composeView.draw(android.graphics.Canvas(bitmap))
        val outDir = File("screenshots-out").apply { mkdirs() }
        FileOutputStream(File(outDir, "$name.png")).use { out ->
            bitmap.compress(
                android.graphics.Bitmap.CompressFormat.PNG, 100, out
            )
        }
    }

    private fun suffix() =
        System.getProperty("screenshotSuffix") ?: "after"

    private fun assertHeightAtLeast48(tag: String) {
        val node = composeRule.onNodeWithTag(tag)
            .fetchSemanticsNode()
        val heightDp = node.size.height / 2.0f
        assertTrue(
            "$tag height ${heightDp}dp < 48dp",
            heightDp >= 47.5f
        )
    }

    private fun viewModel() = MediaPlayerViewModel(
        ApplicationProvider.getApplicationContext<Application>()
    )

    @Suppress("UNCHECKED_CAST")
    private fun seed(
        vm: MediaPlayerViewModel, field: String, value: Any
    ) {
        val f = MediaPlayerViewModel::class.java
            .getDeclaredField(field)
        f.isAccessible = true
        (f.get(vm) as MutableStateFlow<Any>).value = value
    }

    private fun audio(id: String, title: String) = MediaItemData(
        id = id,
        title = title,
        artistOrDesc = "سمير مصطفى",
        mediaUri = "content://media/external/audio/media/$id",
        artworkUri = "",
        durationMs = 1_800_000L,
        mediaType = MediaType.AUDIO,
        category = "General",
        isLocal = true,
        artist = "سمير مصطفى"
    )

    private fun video(id: String, title: String) = MediaItemData(
        id = id,
        title = title,
        artistOrDesc = "قناة الدروس",
        mediaUri = "content://media/external/video/media/$id",
        artworkUri = "",
        durationMs = 2_400_000L,
        mediaType = MediaType.VIDEO,
        category = "General",
        isLocal = true
    )

    private fun searchEmptyMusicVm(): MediaPlayerViewModel {
        val vm = viewModel()
        seed(
            vm, "_allAudios",
            listOf(audio("a1", "محاضرة في الصبر"))
        )
        vm.setAudioSearchQuery("zzz-no-match")
        return vm
    }

    private fun searchEmptyVideosVm(): MediaPlayerViewModel {
        val vm = viewModel()
        seed(
            vm, "_allVideos",
            listOf(video("v1", "درس في التفسير"))
        )
        vm.setVideoSearchQuery("zzz-no-match")
        return vm
    }

    @Test
    fun screenshotListenSearchEmpty() {
        val vm = searchEmptyMusicVm()
        capture("round30e-listen-search-empty-${suffix()}") {
            MusicScreen(viewModel = vm)
        }
    }

    @Test
    fun screenshotPlaySearchEmpty() {
        val vm = searchEmptyVideosVm()
        capture("round30e-play-search-empty-${suffix()}") {
            VideosScreen(viewModel = vm)
        }
    }

    @Test
    fun screenshotListenTrueEmpty() {
        val vm = viewModel()
        capture("round30e-listen-empty-${suffix()}") {
            MusicScreen(viewModel = vm)
        }
    }

    // بحث بلا نتائج والمكتبة ممتلئة: الرسالة تقول ذلك
    // وزر واحد يمسح البحث فيعود المقطع — لا «استورد».
    @Test
    fun musicSearchEmptyIsHonestAndClears() {
        val vm = searchEmptyMusicVm()
        setContent { MusicScreen(viewModel = vm) }
        composeRule.onNodeWithText("لا نتائج مطابقة")
            .assertIsDisplayed()
        composeRule.onNodeWithText("لا توجد مقاطع صوتية بعد")
            .assertDoesNotExist()
        assertHeightAtLeast48("music_empty_action")
        composeRule.onNodeWithTag("music_empty_action")
            .performClick()
        composeRule.waitForIdle()
        assertEquals("", vm.audioSearchQuery.value)
        composeRule.onNodeWithText("محاضرة في الصبر")
            .assertIsDisplayed()
    }

    @Test
    fun videosSearchEmptyIsHonestAndClears() {
        val vm = searchEmptyVideosVm()
        setContent { VideosScreen(viewModel = vm) }
        composeRule.onNodeWithText("لا نتائج مطابقة")
            .assertIsDisplayed()
        composeRule.onNodeWithText("لا توجد فيديوهات بعد")
            .assertDoesNotExist()
        assertHeightAtLeast48("videos_empty_action")
        composeRule.onNodeWithTag("videos_empty_action")
            .performClick()
        composeRule.waitForIdle()
        assertEquals("", vm.videoSearchQuery.value)
    }

    // مكتبة فارغة فعلاً: زر استيراد صريح في البطاقة
    // نفسها بدل نص يصف فعلاً بلا زر.
    @Test
    fun musicTrueEmptyOffersImport() {
        val vm = viewModel()
        setContent { MusicScreen(viewModel = vm) }
        composeRule.onNodeWithText("لا توجد مقاطع صوتية بعد")
            .assertIsDisplayed()
        composeRule.onNodeWithText("استيراد من الهاتف")
            .assertIsDisplayed()
        assertHeightAtLeast48("music_empty_action")
    }

    @Test
    fun videosTrueEmptyOffersImport() {
        val vm = viewModel()
        setContent { VideosScreen(viewModel = vm) }
        composeRule.onNodeWithText("لا توجد فيديوهات بعد")
            .assertIsDisplayed()
        composeRule.onNodeWithText("استيراد من الهاتف")
            .assertIsDisplayed()
        assertHeightAtLeast48("videos_empty_action")
    }

    // رقائق مبدّل عرض الاستماع الخمس ≥48dp كسائر الرقائق.
    @Test
    fun musicViewSwitchChipsAre48dp() {
        val vm = viewModel()
        setContent { MusicScreen(viewModel = vm) }
        for (tag in listOf(
            "music_view_songs", "music_view_albums",
            "music_view_person_folder", "music_view_playlists",
            "music_view_folders"
        )) {
            assertHeightAtLeast48(tag)
        }
    }

    // سطر كلمات موقوت قابل للنقر للقفز: ≥48dp.
    @Test
    fun lyricsLineIs48dp() {
        val lyrics = parseLyricsText(
            "[00:05.00]السطر الأول\n[00:10.00]السطر الثاني",
            LyricsSource.SIBLING_LRC
        )
        setContent {
            LyricsSheet(
                trackTitle = "محاضرة",
                lyrics = lyrics,
                isLoading = false,
                onDismiss = {}
            )
        }
        assertHeightAtLeast48("lyrics_line_0")
        assertHeightAtLeast48("lyrics_line_1")
    }

    // تبديل المدة الكلي/المتبقي في المشغّل الصوتي ≥48dp.
    @Test
    fun audioDurationToggleIs48dp() {
        @Suppress("UNCHECKED_CAST")
        fun flow(name: String) =
            PlaybackManager::class.java.getDeclaredField(name)
                .apply { isAccessible = true }
                .get(PlaybackManager) as MutableStateFlow<Any?>
        val items = listOf(audio("d1", "محاضرة"))
        flow("_queue").value = items
        flow("_queueIndex").value = 0
        flow("_currentMediaItem").value = items[0]
        flow("_currentPositionMs").value = 600_000L
        flow("_durationMs").value = items[0].durationMs
        flow("_isBuffering").value = false
        val vm = viewModel()
        setContent {
            FullScreenAudioPlayer(viewModel = vm, onDismiss = {})
        }
        assertHeightAtLeast48("audio_duration_toggle")
    }

    // زر «تحديد متعدد» بقائمة فارغة طريق مسدود،
    // وبارتفاعه في الاستماع كان دون 48dp.
    @Test
    fun bulkSelectButtonHiddenWhenEmptyAnd48dpWhenShown() {
        val emptyVm = viewModel()
        setContent { MusicScreen(viewModel = emptyVm) }
        // التحديد المتعدد صار داخل ورقة الأدوات —
        // نفتحها حتى يكون غيابه بقائمة فارغة مثبتاً
        // فعلاً لا لمجرد إغلاق الورقة.
        composeRule.onNodeWithTag("music_options_sheet_button")
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("music_bulk_select_button")
            .assertDoesNotExist()
    }

    @Test
    fun bulkSelectButton48dpWithItems() {
        val vm = viewModel()
        seed(
            vm, "_allAudios",
            listOf(audio("a1", "محاضرة في الصبر"))
        )
        setContent { MusicScreen(viewModel = vm) }
        // نفتح ورقة الأدوات حيث انتقل التحديد
        // المتعدد، ثم نتحقق من هدف لمس صفه.
        composeRule.onNodeWithTag("music_options_sheet_button")
            .performClick()
        composeRule.waitForIdle()
        assertHeightAtLeast48("music_bulk_select_button")
    }

    // حدود الحقول/الرقائق (outlineVariant) على أدنى
    // سطح بطاقة: كانت 1.47 فتكاد تختفي.
    @Test
    fun outlineVariantContrastOnCardSurface() {
        fun lum(c: androidx.compose.ui.graphics.Color): Double {
            fun ch(v: Float): Double {
                val d = v.toDouble()
                return if (d <= 0.03928) d / 12.92
                else Math.pow((d + 0.055) / 1.055, 2.4)
            }
            return 0.2126 * ch(c.red) + 0.7152 * ch(c.green) +
                0.0722 * ch(c.blue)
        }
        val a = lum(
            com.example.ui.theme.OutlineSubtle
        )
        val b = lum(
            com.example.ui.theme.SurfaceContainerLow
        )
        val ratio = (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)
        assertTrue("outlineVariant contrast $ratio", ratio >= 2.8)
    }

    // لصق وحافظة فارغة: رسالة صادقة لا نقرة صامتة.
    @Test
    fun pasteEmptyClipboardExplains() {
        val vm = viewModel()
        setContent { DownloaderScreen(viewModel = vm) }
        composeRule.onNodeWithContentDescription("لصق الرابط")
            .performClick()
        composeRule.waitForIdle()
        assertEquals(
            "الحافظة فارغة — انسخ رابطاً أولاً",
            ShadowToast.getTextOfLatestToast()
        )
    }
}
