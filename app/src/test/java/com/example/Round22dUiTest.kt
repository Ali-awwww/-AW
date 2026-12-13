package com.example

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import com.example.media.MediaItemData
import com.example.media.MediaType
import com.example.media.buildFolderTree
import com.example.ui.screens.FolderBrowserScreen
import com.example.ui.theme.MyApplicationTheme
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
 * الجولة 22 (حزمة D) — واجهة تصفح المجلد الهرمي:
 * تنقّل بمستويات ومسار تنقّل، نطاق تشغيل صريح
 * بعدّاداته (المجلد وفروعه/المستوى فقط) يطابق حجم
 * الطابور المشغَّل فعلاً، «بلا مسار معروف» صادقة،
 * وحالة فارغة لمن لا مسارات لهم.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ar-rSY-w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Round22dUiTest {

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

    private fun track(
        id: String,
        title: String,
        folderPath: String = ""
    ) = MediaItemData(
        id = id,
        title = title,
        artistOrDesc = "",
        mediaUri = "content://media/external/audio/media/$id",
        artworkUri = "",
        durationMs = 1_800_000L,
        mediaType = MediaType.AUDIO,
        isLocal = true,
        folderPath = folderPath
    )

    private fun setBrowser(
        items: List<MediaItemData>,
        played: MutableList<List<String>>,
        shuffled: MutableList<List<String>> = mutableListOf()
    ) {
        var path by mutableStateOf<List<String>>(emptyList())
        var includeSub by mutableStateOf(true)
        var showUnknown by mutableStateOf(false)
        composeRule.setContent {
            CompositionLocalProvider(
                LocalLayoutDirection provides LayoutDirection.Rtl
            ) {
                MyApplicationTheme {
                    Box(Modifier.fillMaxSize()) {
                        FolderBrowserScreen(
                            tree = buildFolderTree(items),
                            currentPath = path,
                            onPathChange = { path = it },
                            includeSubfolders = includeSub,
                            onIncludeSubfoldersChange = {
                                includeSub = it
                            },
                            showUnknown = showUnknown,
                            onShowUnknownChange = {
                                showUnknown = it
                            },
                            currentPlayingItem = null,
                            isPlaying = false,
                            onPlayTrack = { _, queue, index ->
                                played.add(
                                    queue.map { it.id } +
                                        "@$index"
                                )
                            },
                            onPlayQueue = { queue ->
                                played.add(queue.map { it.id })
                            },
                            onShuffleQueue = { queue ->
                                shuffled.add(queue.map { it.id })
                            },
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
            }
        }
        composeRule.waitForIdle()
    }

    private val library = listOf(
        track("1", "المقدمة", "Music/الشيخ/"),
        track("2", "الأصول", "Music/الشيخ/سلسلة/"),
        track("3", "الفروع", "Music/"),
        track("4", "تنزيل قديم")
    )

    @Test
    fun navigateLevelsBreadcrumbAndScopeCounts() {
        val played = mutableListOf<List<String>>()
        val shuffled = mutableListOf<List<String>>()
        setBrowser(library, played, shuffled)

        // الجذر: Music وبطاقة بلا مسار بعدّادها الصادق.
        composeRule.onNodeWithTag("folder_card_Music")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("folder_unknown_card")
            .assertIsDisplayed()
        composeRule.onNodeWithText("1 مقطع صوتي • 30 دقيقة")
            .assertIsDisplayed()

        // نزول مستوى: مسار التنقّل يظهر والمجلد الفرعي.
        composeRule.onNodeWithTag("folder_card_Music").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("folder_crumb_0").assertIsDisplayed()
        composeRule.onNodeWithTag("folder_card_Music/الشيخ")
            .assertIsDisplayed()
        // نطاقا Music: وفروعه 3، المستوى فقط 1.
        composeRule.onNodeWithText("المجلد وفروعه (3)")
            .assertIsDisplayed()
        composeRule.onNodeWithText("هذا المستوى فقط (1)")
            .assertIsDisplayed()
        composeRule.onNodeWithText("تشغيل الكل • 3")
            .assertIsDisplayed()

        // تشغيل الكل بالنطاق الشامل: المستوى ثم الفروع.
        composeRule.onNodeWithTag("folder_play_all").performClick()
        assertEquals(listOf(listOf("3", "1", "2")), played)

        // المستوى فقط: العدد والطابور يتغيران معاً.
        composeRule.onNodeWithTag("folder_scope_level").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("تشغيل الكل • 1")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("folder_shuffle").performClick()
        assertEquals(listOf(listOf("3")), shuffled)

        // قفزة بمسار التنقّل إلى الجذر.
        composeRule.onNodeWithTag("folder_crumb_root").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("folder_card_Music")
            .assertIsDisplayed()
    }

    @Test
    fun unknownBucketOpensWithItsTracks() {
        val played = mutableListOf<List<String>>()
        setBrowser(library, played)
        composeRule.onNodeWithTag("folder_unknown_card").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("folder_crumb_unknown")
            .assertIsDisplayed()
        composeRule.onNodeWithText("تنزيل قديم").assertIsDisplayed()
        composeRule.onNodeWithText("تشغيل الكل • 1")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("folder_play_all").performClick()
        assertEquals(listOf(listOf("4")), played)
    }

    @Test
    fun noKnownPathsHonestEmptyState() {
        val played = mutableListOf<List<String>>()
        setBrowser(
            listOf(track("1", "أ"), track("2", "ب")),
            played
        )
        composeRule.onNodeWithTag("folder_no_known_paths")
            .assertIsDisplayed()
        composeRule.onNodeWithText("لا مسارات معروفة لمقاطعك بعد")
            .assertIsDisplayed()
        // المقاطع لا تختفي: بطاقة المجهول بعدّادها.
        composeRule.onNodeWithTag("folder_unknown_card")
            .assertIsDisplayed()
        composeRule.onNodeWithText("2 مقطع صوتي • ساعة واحدة")
            .assertIsDisplayed()
    }

    @Test
    fun levelOnlyWithNoDirectTracksDisablesPlayHonestly() {
        val played = mutableListOf<List<String>>()
        setBrowser(
            listOf(track("1", "أ", "Music/فرع/")),
            played
        )
        composeRule.onNodeWithTag("folder_card_Music").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("folder_scope_level").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("تشغيل الكل • 0")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("folder_play_all")
            .assertIsNotEnabled()
        composeRule.onNodeWithTag("folder_shuffle")
            .assertIsNotEnabled()
        composeRule.onNodeWithText(
            "لا مقاطع في هذا المستوى — المقاطع في المجلدات الفرعية"
        ).assertIsDisplayed()
        // العودة للنطاق الشامل تفعّل التشغيل بعدّاده.
        composeRule.onNodeWithTag("folder_scope_recursive")
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("folder_play_all").assertIsEnabled()
    }
}
