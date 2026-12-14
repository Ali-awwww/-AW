package com.example

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import com.example.media.MediaItemData
import com.example.media.MediaType
import com.example.media.MediaPlayerViewModel
import com.example.media.buildFolderTree
import com.example.ui.components.EqualizerDialog
import com.example.ui.components.UpdateAvailableCard
import com.example.ui.components.updateButtonColorsOnLight
import com.example.ui.components.updateOutlinedColorsOnLight
import com.example.ui.screens.FolderBrowserScreen
import com.example.ui.screens.VideosViewChips
import com.example.ui.screens.WhatsAppStatusFilterChip
import com.example.ui.screens.excludeFolderToastText
import com.example.ui.theme.MyApplicationTheme
import com.example.util.UpdateChecker
import com.example.util.UpdateDownloader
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
import kotlin.math.max
import kotlin.math.min

/**
 * الجولة 28 (حزمة E): إكمال حدّي الجولة 27 — رقائق
 * FilterChip الباقية لأهداف لمس ≥48dp، ونص أزرار بطاقة
 * التحديث الفاتح على بطاقتها الفاتحة. لقطات قبل/بعد
 * محروسة بـ -Dscreenshots=true و-DscreenshotSuffix.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ar-rSY-w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Round28eTest {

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
        UpdateDownloader.reset()
    }

    @org.junit.After
    fun resetUpdateState() {
        UpdateDownloader.reset()
    }

    private fun seedUpdateState(state: UpdateDownloader.State) {
        val field = UpdateDownloader::class.java
            .getDeclaredField("_state")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        (field.get(UpdateDownloader) as
            kotlinx.coroutines.flow.MutableStateFlow<UpdateDownloader.State>)
            .value = state
    }

    private fun setContent(
        content: @androidx.compose.runtime.Composable () -> Unit
    ) {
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
        val activity = composeRule.activity
        val root = activity.window.decorView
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

    private fun updateInfo() = UpdateChecker.UpdateInfo(
        version = "1.0.61",
        tag = "v1.0.61",
        apkUrl = "https://example.invalid/app.apk",
        body = "تحسينات عامة وإصلاحات"
    )

    private fun assertHeightAtLeast48(tag: String) {
        val node = composeRule.onNodeWithTag(tag)
            .assertIsDisplayed()
            .fetchSemanticsNode()
        val heightDp = node.boundsInRoot.height / 2.625f
        assertTrue(
            "$tag height ${heightDp}dp < 48dp",
            heightDp >= 47.5f
        )
    }

    @Test
    fun screenshotUpdateCard() {
        capture("round28e-update-card-${suffix()}") {
            UpdateAvailableCard(
                update = updateInfo(),
                onDismissToday = {}
            )
        }
    }

    @Test
    fun screenshotUpdateCardDownloading() {
        seedUpdateState(
            UpdateDownloader.State.Downloading(40L, 100L, "1.0.61")
        )
        capture("round28e-update-downloading-${suffix()}") {
            UpdateAvailableCard(
                update = updateInfo(),
                onDismissToday = {}
            )
        }
    }

    @Test
    fun screenshotChips() {
        capture("round28e-chips-${suffix()}") {
            Column {
                VideosViewChips(
                    showPersonFolder = false,
                    onSelect = {}
                )
                WhatsAppStatusFilterChip(
                    label = "الكل (12)",
                    selected = true,
                    onClick = {}
                )
            }
        }
    }

    // رقاقتا الفيديو ورقاقة حالات واتساب: 48dp.
    @Test
    fun videoAndWhatsAppChipsAre48dp() {
        setContent {
            Column {
                VideosViewChips(
                    showPersonFolder = false,
                    onSelect = {}
                )
                WhatsAppStatusFilterChip(
                    label = "الكل (12)",
                    selected = true,
                    onClick = {}
                )
            }
        }
        assertHeightAtLeast48("videos_view_list")
        assertHeightAtLeast48("videos_view_person_folder")
        assertHeightAtLeast48("whatsapp_status_filter_chip")
    }

    private fun track(id: String, title: String, folder: String) =
        MediaItemData(
            id = id,
            title = title,
            artistOrDesc = "",
            mediaUri = "content://media/external/audio/media/$id",
            artworkUri = "",
            durationMs = 1_800_000L,
            mediaType = MediaType.AUDIO,
            isLocal = true,
            folderPath = folder
        )

    // رقائق المجلدات: مسار التنقّل والنطاق وزر تشغيل الكل.
    @Test
    fun folderChipsAndPlayAllAre48dp() {
        var path by mutableStateOf<List<String>>(emptyList())
        var includeSub by mutableStateOf(true)
        var showUnknown by mutableStateOf(false)
        val items = listOf(
            track("1", "المقدمة", "Music/الشيخ/"),
            track("3", "الفروع", "Music/")
        )
        setContent {
            FolderBrowserScreen(
                tree = buildFolderTree(items),
                currentPath = path,
                onPathChange = { path = it },
                includeSubfolders = includeSub,
                onIncludeSubfoldersChange = { includeSub = it },
                showUnknown = showUnknown,
                onShowUnknownChange = { showUnknown = it },
                currentPlayingItem = null,
                isPlaying = false,
                onPlayTrack = { _, _, _ -> },
                onPlayQueue = {},
                onShuffleQueue = {},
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
        composeRule.onNodeWithTag("folder_card_Music")
            .performClick()
        composeRule.waitForIdle()
        assertHeightAtLeast48("folder_crumb_root")
        assertHeightAtLeast48("folder_crumb_0")
        assertHeightAtLeast48("folder_scope_recursive")
        assertHeightAtLeast48("folder_scope_level")
        assertHeightAtLeast48("folder_play_all")
    }

    // رقائق أنماط المعادل وزر «تم»: 48dp.
    @Test
    fun equalizerPresetChipsAre48dp() {
        val vm = MediaPlayerViewModel(
            ApplicationProvider.getApplicationContext<Application>()
        )
        setContent {
            EqualizerDialog(viewModel = vm, onDismiss = {})
        }
        composeRule.onNodeWithTag("preset_chip_flat")
            .assertIsDisplayed()
        assertHeightAtLeast48("preset_chip_flat")
        assertHeightAtLeast48("equalizer_done_button")
    }

    private fun contrast(a: Color, b: Color): Double {
        val la = a.luminance().toDouble()
        val lb = b.luminance().toDouble()
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    // بطاقة التحديث فاتحة (primaryContainer #E0E0E0):
    // نص الزر المحدد كان primary الأبيض — تباين ~1.3.
    // ألوان البطاقة الآن داكنة بتباين ≥4.5 (WCAG AA).
    @Test
    fun updateCardButtonTextContrastsOnLightCard() {
        val card = Color(0xFFE0E0E0)
        val outlined = updateOutlinedColorsOnLight(
            onLightContainer = true,
            primary = Color.White,
            onPrimaryContainer = Color(0xFF0D0D0D)
        )
        assertTrue(
            "outlined ${outlined.contentColor} on card " +
                contrast(outlined.contentColor, card),
            contrast(outlined.contentColor, card) >= 4.5
        )
        val filled = updateButtonColorsOnLight(
            onLightContainer = true,
            primary = Color.White,
            onPrimary = Color.Black,
            primaryContainer = card,
            onPrimaryContainer = Color(0xFF0D0D0D)
        )
        assertTrue(
            contrast(filled.contentColor, filled.containerColor) >= 4.5
        )
        // الزر الممتلئ ينفصل عن البطاقة نفسها لا يذوب فيها.
        assertTrue(
            contrast(filled.containerColor, card) >= 3.0
        )
        // على السطح الداكن (الإعدادات) تبقى ألوان الثيم.
        val darkOutlined = updateOutlinedColorsOnLight(
            onLightContainer = false,
            primary = Color.White,
            onPrimaryContainer = Color(0xFF0D0D0D)
        )
        assertEquals(Color.White, darkOutlined.contentColor)
        val darkFilled = updateButtonColorsOnLight(
            onLightContainer = false,
            primary = Color.White,
            onPrimary = Color.Black,
            primaryContainer = card,
            onPrimaryContainer = Color(0xFF0D0D0D)
        )
        assertEquals(Color.White, darkFilled.containerColor)
        assertEquals(Color.Black, darkFilled.contentColor)
    }

    // استبعاد مجلد مستبعَد أصلاً كان يقول «تم استبعاد
    // المجلد» رغم أن excludeFolder يعود بلا فعل.
    @Test
    fun excludeAlreadyExcludedFolderSaysSo() {
        assertEquals(
            "هذا المجلد مستبعَد أصلاً",
            excludeFolderToastText(alreadyExcluded = true)
        )
        assertEquals(
            "تم استبعاد المجلد من المكتبة",
            excludeFolderToastText(alreadyExcluded = false)
        )
    }
}
