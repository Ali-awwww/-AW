package com.example

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.media.MediaItemData
import com.example.media.MediaPlayerViewModel
import com.example.media.MediaType
import com.example.media.PlaybackManager
import com.example.media.SleepTimerMode
import com.example.ui.components.SleepTimerDialog
import com.example.ui.components.TrackAndSubtitleDialog
import com.example.ui.screens.AlbumsScreen
import com.example.ui.screens.AudioTrackRowItem
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.theme.OutlineStrong
import com.example.ui.theme.OutlineSubtle
import com.example.ui.theme.SurfaceContainer
import com.example.ui.theme.SurfaceContainerHigh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * الجولة 33 (حزمة E): وميض «لا توجد ألبومات بعد»
 * أثناء أول تجميع (حدّ موثق من الجولة 32)، صفّا مفتاح
 * بهدفين بلا حالة لقارئ الشاشة، اختيار مسار/حجم ولون
 * ترجمة بلون فقط، وحدود مكوّنات دون WCAG 1.4.11.
 * لقطات 822×1782 عربي RTL بخط 1.3، محروسة
 * بـ -Dscreenshots=true.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ar-rSY-w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Round33eTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @org.junit.Before
    fun stubPlaybackServiceBind() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val component = android.content.ComponentName(
            app, com.example.media.PlaybackService::class.java
        )
        org.robolectric.Shadows.shadowOf(app)
            .setComponentNameAndServiceForBindService(
                component, android.os.Binder()
            )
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
        prepare: () -> Unit = {},
        content: @androidx.compose.runtime.Composable () -> Unit
    ) {
        org.junit.Assume.assumeTrue(
            "screenshots gated",
            System.getProperty("screenshots") == "true"
        )
        setContent(content)
        prepare()
        composeRule.waitForIdle()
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

    @androidx.compose.runtime.Composable
    private fun AlbumsLoading() {
        Column(Modifier.padding(16.dp)) {
            AlbumsScreen(
                albums = null,
                currentPlayingItem = null,
                isPlaying = false,
                onPlayTrack = { _, _, _ -> },
                onToggleFavorite = {},
                onPlayNext = {},
                onAddToQueue = {},
                onAddToPlaylist = {},
                onShare = {},
                onPickManualArtwork = {},
                onRemoveManualArtwork = {},
                onExcludeTrack = {},
                onExcludeFolder = {},
                onImportAudio = {}
            )
        }
    }

    @Test
    fun screenshotAlbumsLoading() {
        capture("round33e-albums-loading-${suffix()}") {
            AlbumsLoading()
        }
    }

    @Test
    fun screenshotSettingsPlayback() {
        val vm = MediaPlayerViewModel(
            ApplicationProvider.getApplicationContext<Application>()
        )
        capture(
            "round33e-settings-playback-${suffix()}",
            prepare = {
                composeRule.onNodeWithTag("playback_settings_section")
                    .performScrollTo()
            }
        ) {
            SettingsScreen(viewModel = vm)
        }
    }

    // أول تجميع لم يجهز: «جارٍ التجميع» لا «لا ألبومات».
    @Test
    fun albumsLoadingIsNotEmptyClaim() {
        setContent { AlbumsLoading() }
        composeRule.onNodeWithTag("albums_loading")
            .assertIsDisplayed()
        composeRule.onNodeWithText("جارٍ تجميع الألبومات…")
            .assertIsDisplayed()
        assertEquals(
            0,
            composeRule
                .onAllNodesWithText("لا توجد ألبومات بعد")
                .fetchSemanticsNodes().size
        )
    }

    // تجميع جهز فارغاً فعلاً: بطاقة الفراغ وزرها كما هي.
    @Test
    fun albumsEmptyAfterGroupingStillHonest() {
        setContent {
            Column(Modifier.padding(16.dp)) {
                AlbumsScreen(
                    albums = emptyList(),
                    currentPlayingItem = null,
                    isPlaying = false,
                    onPlayTrack = { _, _, _ -> },
                    onToggleFavorite = {},
                    onPlayNext = {},
                    onAddToQueue = {},
                    onAddToPlaylist = {},
                    onShare = {},
                    onPickManualArtwork = {},
                    onRemoveManualArtwork = {},
                    onExcludeTrack = {},
                    onExcludeFolder = {},
                    onImportAudio = {}
                )
            }
        }
        composeRule.onNodeWithText("لا توجد ألبومات بعد")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("albums_empty_action")
            .assertIsDisplayed()
    }

    // صف إبقاء الشاشة مفتاح واحد بحالة، ونقره يبدّل.
    @Test
    fun keepScreenOnRowIsOneSwitch() {
        val vm = MediaPlayerViewModel(
            ApplicationProvider.getApplicationContext<Application>()
        )
        val before = PlaybackManager.keepScreenOn.value
        try {
            setContent { SettingsScreen(viewModel = vm) }
            composeRule.onNodeWithTag("keep_screen_on_row")
                .performScrollTo()
            composeRule.waitForIdle()
            val row = composeRule.onNodeWithTag("keep_screen_on_row")
            if (before) row.assertIsOn() else row.assertIsOff()
            row.performClick()
            composeRule.waitForIdle()
            assertEquals(!before, PlaybackManager.keepScreenOn.value)
            if (before) row.assertIsOff() else row.assertIsOn()
        } finally {
            PlaybackManager.setKeepScreenOn(before)
        }
    }

    // صف تلاشي مؤقت النوم مفتاح واحد بحالة.
    @Test
    fun sleepFadeRowIsOneSwitch() {
        var toggles = 0
        setContent {
            SleepTimerDialog(
                timerMode = SleepTimerMode.DURATION,
                currentRemainingSeconds = 600,
                isFadeOut = false,
                currentTrackTitle = "درس",
                onDismiss = {},
                onSetDuration = { _, _ -> },
                onSetEndOfTrack = {},
                onCancelTimer = {},
                onAddFiveMinutes = {},
                onToggleFadeOut = { toggles++ }
            )
        }
        val row = composeRule.onNodeWithTag("sleep_fade_row")
        row.performScrollTo()
        composeRule.waitForIdle()
        row.assertIsOff()
        row.performClick()
        composeRule.waitForIdle()
        row.assertIsOn()
        assertEquals(1, toggles)
    }

    // اختيار «بدون ترجمة» وحجم/لون الترجمة المختاران
    // يصلان قارئ الشاشة حالةً لا لوناً فقط.
    @Test
    fun subtitleChoicesExposeSelectedState() {
        setContent {
            TrackAndSubtitleDialog(
                videoId = "v1",
                onAttachSubtitle = { _, _ -> },
                onDismiss = {}
            )
        }
        composeRule.onNodeWithText("بدون ترجمة")
            .assertIsSelected()
        val sizeTag = "subtitle_text_size_" +
            PlaybackManager.subtitleTextSizeScale.value
                .toString().replace(".", "_")
        composeRule.onNodeWithTag(sizeTag)
            .performScrollTo()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(sizeTag).assertIsSelected()
        val colorTag = "subtitle_color_" +
            PlaybackManager.subtitleColorId.value
        composeRule.onNodeWithTag(colorTag)
            .performScrollTo()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(colorTag).assertIsSelected()
        // خيار غير مختار يقول ذلك أيضاً.
        val otherColor = if (
            PlaybackManager.subtitleColorId.value == "white"
        ) {
            "subtitle_color_yellow"
        } else {
            "subtitle_color_white"
        }
        composeRule.onNodeWithTag(otherColor)
            .assertIsNotSelected()
    }

    // حدود المكوّنات فوق WCAG 1.4.11 (3:1) على أسطح
    // البطاقات التي تجلس عليها فعلاً.
    @Test
    fun outlineContrastPassesNonTextAa() {
        fun lum(c: Color): Double {
            fun ch(v: Float): Double {
                val d = v.toDouble()
                return if (d <= 0.03928) d / 12.92
                else Math.pow((d + 0.055) / 1.055, 2.4)
            }
            return 0.2126 * ch(c.red) + 0.7152 * ch(c.green) +
                0.0722 * ch(c.blue)
        }
        fun contrast(fg: Color, bg: Color): Double {
            val a = lum(fg)
            val b = lum(bg)
            return (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)
        }
        for (bg in listOf(SurfaceContainer, SurfaceContainerHigh)) {
            assertTrue(
                "outlineVariant on $bg: " +
                    contrast(OutlineSubtle, bg),
                contrast(OutlineSubtle, bg) >= 3.0
            )
            assertTrue(
                "outline on $bg: " + contrast(OutlineStrong, bg),
                contrast(OutlineStrong, bg) >= 3.0
            )
        }
    }

    // هدف لمس قائمة صف المقطع المشترك ≥48dp فعلاً
    // (قياس العقدة لا افتراض الحجم البصري).
    @Test
    fun audioRowMenuTouchTargetAtLeast48dp() {
        val audio = MediaItemData(
            id = "a1",
            title = "محاضرة في الصبر",
            artistOrDesc = "سمير مصطفى",
            mediaUri = "content://media/external/audio/media/a1",
            artworkUri = "",
            durationMs = 1_800_000L,
            mediaType = MediaType.AUDIO,
            category = "General",
            isLocal = true,
            artist = "سمير مصطفى"
        )
        setContent {
            Column(Modifier.padding(16.dp)) {
                AudioTrackRowItem(
                    audio = audio,
                    isCurrentPlaying = false,
                    isSelected = false,
                    onClick = {},
                    onToggleFavorite = {},
                    onPlayNext = {},
                    onAddToQueue = {},
                    onAddToPlaylist = {},
                    onShare = {},
                    onPickManualArtwork = {},
                    onRemoveManualArtwork = {},
                    onExcludeTrack = {},
                    onExcludeFolder = {}
                )
            }
        }
        val node = composeRule.onNodeWithTag("audio_menu_a1")
            .fetchSemanticsNode()
        val widthDp = node.size.width / 2.0f
        val heightDp = node.size.height / 2.0f
        assertTrue(
            "menu target ${widthDp}x${heightDp}dp < 48dp",
            widthDp >= 47.5f && heightDp >= 47.5f
        )
    }
}
