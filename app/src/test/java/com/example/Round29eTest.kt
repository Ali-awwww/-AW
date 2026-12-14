package com.example

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import com.example.media.BulkTagOutcome
import com.example.media.MediaItemData
import com.example.media.MediaPlayerViewModel
import com.example.media.MediaType
import com.example.media.PlaybackHistoryEntry
import com.example.media.Playlist
import com.example.media.SleepTimerMode
import com.example.ui.components.BulkSelectionBar
import com.example.ui.components.BulkTagEditFields
import com.example.ui.components.BulkTagOutcomeBar
import com.example.ui.components.SleepTimerDialog
import com.example.ui.screens.PlaylistDetailView
import com.example.ui.screens.RecentPlaybackStrip
import com.example.ui.screens.displayedPlaylistsCount
import com.example.ui.theme.ErrorMonochrome
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.theme.SurfaceContainerHigh
import com.example.ui.theme.SurfaceContainerHighest
import com.example.ui.theme.TertiarySubtle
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
 * الجولة 29 (حزمة E): الأزرار الباقية دون 48dp (افتراضي
 * Material ~40dp وأصغر بحشوات صغيرة)، تباين error/tertiary
 * على الأسطح المرتفعة، وبطاقة القائمة الفارغة بلا طريق
 * إضافة. لقطات قبل/بعد محروسة بـ -Dscreenshots=true.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ar-rSY-w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Round29eTest {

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

    private fun assertHeightAtLeast48(tag: String) {
        // بلا assertIsDisplayed: زر في صف تمرير أفقي قد
        // يكون خارج الشاشة وارتفاعه قابل للقياس مع ذلك.
        val node = composeRule.onNodeWithTag(tag)
            .fetchSemanticsNode()
        val heightDp = node.boundsInRoot.height / 2.625f
        assertTrue(
            "$tag height ${heightDp}dp < 48dp",
            heightDp >= 47.5f
        )
    }

    private fun track(id: String, title: String) = MediaItemData(
        id = id,
        title = title,
        artistOrDesc = "",
        mediaUri = "content://media/external/video/media/$id",
        artworkUri = "",
        durationMs = 1_800_000L,
        mediaType = MediaType.VIDEO,
        isLocal = true,
        folderPath = "Movies/"
    )

    @androidx.compose.runtime.Composable
    private fun EmptyPlaylist() {
        val vm = MediaPlayerViewModel(
            ApplicationProvider.getApplicationContext<Application>()
        )
        PlaylistDetailView(
            playlist = Playlist(
                id = "custom_1",
                name = "محاضرات",
                items = emptyList()
            ),
            viewModel = vm,
            libraryItems = listOf(track("1", "مقطع المكتبة")),
            onBack = {},
            onResume = {},
            onPlayFromStart = {},
            onShufflePlay = {},
            onSyncFolder = {},
            onAddItems = {},
            onRemoveItem = {},
            onPlayItem = { _, _ -> },
            onAddToQueueNext = {},
            onToggleFavorite = {},
            onShare = {}
        )
    }

    @Test
    fun screenshotEmptyPlaylist() {
        capture("round29e-empty-playlist-${suffix()}") {
            EmptyPlaylist()
        }
    }

    @Test
    fun screenshotBulkAndRecentBars() {
        capture("round29e-bars-${suffix()}") {
            Column {
                BulkSelectionBar(
                    selectedCount = 3,
                    busy = false,
                    onSelectAll = {},
                    onBulkEdit = {},
                    onResetOriginal = {},
                    onCancel = {}
                )
                RecentPlaybackStrip(
                    entries = listOf(
                        PlaybackHistoryEntry(
                            item = track("2", "درس الأمس"),
                            lastPositionMs = 60_000L,
                            durationMs = 1_800_000L,
                            playedAt = 1L
                        )
                    ),
                    accentColor = Color.White,
                    onResume = {},
                    onClear = {},
                    clearTypeLabel = "الفيديو",
                    otherTypeLabel = "الصوت"
                )
            }
        }
    }

    // بطاقة القائمة الفارغة: زر إضافة من المكتبة داخلها
    // (كان الطريق أيقونة ترويسة فقط) ويفتح منتقي الإضافة.
    @Test
    fun emptyPlaylistCardOffersAddFromLibrary() {
        setContent { EmptyPlaylist() }
        assertHeightAtLeast48("playlist_empty_add_button")
        composeRule.onNodeWithTag("playlist_empty_add_button")
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("مقطع المكتبة")
            .assertIsDisplayed()
    }

    // قائمة لا تقبل إضافة يدوية (التحميلات): سبب صادق في
    // البطاقة الفارغة بدل صمت، وبلا زر إضافة وهمي.
    @Test
    fun emptyDownloadsPlaylistExplainsItself() {
        val vm = MediaPlayerViewModel(
            ApplicationProvider.getApplicationContext<Application>()
        )
        setContent {
            PlaylistDetailView(
                playlist = Playlist(
                    id = "downloads_playlist",
                    name = "التحميلات",
                    items = emptyList()
                ),
                viewModel = vm,
                libraryItems = emptyList(),
                onBack = {},
                onResume = {},
                onPlayFromStart = {},
                onShufflePlay = {},
                onSyncFolder = {},
                onAddItems = {},
                onRemoveItem = {},
                onPlayItem = { _, _ -> },
                onAddToQueueNext = {},
                onToggleFavorite = {},
                onShare = {}
            )
        }
        composeRule.onNodeWithText(
            "قائمة التحميلات للتنزيلات الفعلية فقط"
        ).assertIsDisplayed()
        composeRule.onNodeWithTag("playlist_empty_add_button")
            .assertDoesNotExist()
    }

    // شريطا التحديد والنتيجة: كل أزرارهما ≥48dp.
    @Test
    fun bulkBarsButtonsAre48dp() {
        setContent {
            Column {
                BulkSelectionBar(
                    selectedCount = 3,
                    busy = false,
                    onSelectAll = {},
                    onBulkEdit = {},
                    onResetOriginal = {},
                    onCancel = {}
                )
                BulkTagOutcomeBar(
                    outcome = BulkTagOutcome(
                        operation =
                            com.example.media.BulkTagOperation.APPLY,
                        mediaType = MediaType.VIDEO,
                        requested = 2,
                        changed = 2,
                        unchanged = 0,
                        missing = 0,
                        canUndo = true
                    ),
                    busy = false,
                    onUndo = {},
                    onDismiss = {}
                )
            }
        }
        assertHeightAtLeast48("bulk_selection_edit")
        assertHeightAtLeast48("bulk_selection_reset")
        assertHeightAtLeast48("bulk_selection_all")
        assertHeightAtLeast48("bulk_selection_cancel")
        assertHeightAtLeast48("bulk_tag_undo")
        assertHeightAtLeast48("bulk_tag_outcome_dismiss")
    }

    // «مسح السجل» كان ~20dp (حشوة 2dp وlabelSmall).
    @Test
    fun recentStripClearButtonIs48dp() {
        setContent {
            RecentPlaybackStrip(
                entries = listOf(
                    PlaybackHistoryEntry(
                        item = track("2", "درس الأمس"),
                        lastPositionMs = 60_000L,
                        durationMs = 1_800_000L,
                        playedAt = 1L
                    )
                ),
                accentColor = Color.White,
                onResume = {},
                onClear = {},
                clearTypeLabel = "الفيديو",
                otherTypeLabel = "الصوت"
            )
        }
        assertHeightAtLeast48("recent_clear_history_button")
    }

    // حوار مؤقت النوم: إلغاء المؤقت و«+5 دقائق» ≥48dp.
    @Test
    fun sleepTimerButtonsAre48dp() {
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
                onToggleFadeOut = {}
            )
        }
        assertHeightAtLeast48("cancel_sleep_timer_button")
        assertHeightAtLeast48("sleep_add_five_button")
    }

    // صف «تعيين الشخص» كله يبدّل: نقر النص لا المربع وحده.
    @Test
    fun bulkTagCheckboxRowTogglesFromLabel() {
        var setArtist by androidx.compose.runtime.mutableStateOf(false)
        setContent {
            BulkTagEditFields(
                count = 3,
                mediaType = MediaType.VIDEO,
                setArtist = setArtist,
                onSetArtist = { setArtist = it },
                artist = "",
                onArtist = {},
                setAlbum = false,
                onSetAlbum = {},
                album = "",
                onAlbum = {}
            )
        }
        composeRule.onNodeWithText("تعيين الشخص / الفنان")
            .performClick()
        composeRule.waitForIdle()
        assertTrue(setArtist)
    }

    private fun contrast(a: Color, b: Color): Double {
        val la = a.luminance().toDouble()
        val lb = b.luminance().toDouble()
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    // نص الخطأ bodySmall على بطاقات surfaceVariant
    // (#2A2A2A) كان 4.498 وtertiary على أعلى سطح 4.377 —
    // دون WCAG AA 4.5 للنصوص.
    @Test
    fun errorAndTertiaryContrastOnElevatedSurfaces() {
        for (surface in listOf(
            SurfaceContainerHigh, SurfaceContainerHighest
        )) {
            assertTrue(
                "error on $surface = " +
                    contrast(ErrorMonochrome, surface),
                contrast(ErrorMonochrome, surface) >= 4.5
            )
            assertTrue(
                "tertiary on $surface = " +
                    contrast(TertiarySubtle, surface),
                contrast(TertiarySubtle, surface) >= 4.5
            )
        }
    }

    // عدّاد ترويسة القوائم يشمل الذكيتين المعروضتين.
    @Test
    fun playlistsHeaderCountIncludesSmart() {
        assertEquals(5, displayedPlaylistsCount(3, 2))
        assertEquals(2, displayedPlaylistsCount(0, 2))
    }
}
