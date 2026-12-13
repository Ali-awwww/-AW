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
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import com.example.media.ArtistNameSource
import com.example.media.LibrarySort
import com.example.media.MediaItemData
import com.example.media.MediaType
import com.example.media.PersonFolderConfidence
import com.example.media.PersonFolderGroup
import com.example.media.PersonFolderResult
import com.example.media.PersonSignal
import com.example.ui.components.LibrarySortMenu
import com.example.ui.screens.PersonFolderScreen
import com.example.ui.theme.MyApplicationTheme
import org.junit.Assert.assertEquals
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
 * الجولة 16 (حزمة B) — واجهة: مجلد الشخص قائمة كسولة
 * (تدقيق 22: مقاطع الموسّع عناصر مستقلة لا تُركَّب كلها
 * دفعة واحدة، وحالة التوسيع بمفتاح المجموعة)، وقائمة
 * فرز بالألبوم/المجلد وقلب الاتجاه (تدقيق 49).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ar-rSY-w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Round16bUiTest {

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

    private fun track(id: String, title: String) = MediaItemData(
        id = id,
        title = title,
        artistOrDesc = "سمير مصطفى",
        mediaUri = "content://media/external/audio/media/$id",
        artworkUri = "",
        durationMs = 1_800_000L,
        mediaType = MediaType.AUDIO,
        isLocal = true,
        artist = "سمير مصطفى"
    )

    private fun group(
        key: String,
        name: String,
        tracks: List<MediaItemData>
    ) = PersonFolderGroup(
        key = key,
        name = name,
        channelName = name,
        tracks = tracks,
        signals = setOf(PersonSignal.NAME, PersonSignal.CHANNEL),
        confidence = PersonFolderConfidence.HIGH,
        nameSource = ArtistNameSource.METADATA
    )

    private fun setRtlContent(
        content: @androidx.compose.runtime.Composable () -> Unit
    ) {
        composeRule.setContent {
            CompositionLocalProvider(
                LocalLayoutDirection provides LayoutDirection.Rtl
            ) {
                MyApplicationTheme {
                    Box(Modifier.fillMaxSize()) { content() }
                }
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun personFolderExpandedTracksAreLazy() {
        val tracks = (1..60).map { track("p$it", "محاضرة رقم $it") }
        val result = PersonFolderResult(
            groups = listOf(group("samir", "سمير مصطفى", tracks)),
            suggestions = emptyList()
        )
        setRtlContent {
            PersonFolderScreen(
                result = result,
                currentPlayingItem = null,
                isPlaying = false,
                onPlayTrack = { _, _, _ -> },
                onShufflePlay = {},
                onToggleFavorite = {},
                onShare = {},
                onAcceptSuggestion = {},
                onMergeGroup = { _, _ -> },
                onMoveTrackToPerson = { _, _ -> }
            )
        }
        composeRule.onNodeWithTag("person_folder_card_سمير مصطفى")
            .performClick()
        composeRule.waitForIdle()
        // أول مقطع ظاهر، والأخير غير مركَّب أصلاً حتى
        // التمرير إليه — هذا هو معنى القائمة الكسولة.
        composeRule.onNodeWithTag("person_folder_track_p1")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("person_folder_track_p60")
            .assertDoesNotExist()
        composeRule.onNode(
            androidx.compose.ui.test.hasScrollAction()
        ).performScrollToNode(hasTestTag("person_folder_track_p60"))
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("person_folder_track_p60")
            .assertIsDisplayed()
    }

    @Test
    fun expandedStateFollowsGroupKeyNotPosition() {
        val first = group(
            "first", "الأول", listOf(track("a1", "مقطع الأول"))
        )
        val second = group(
            "second", "الثاني", listOf(track("b1", "مقطع الثاني"))
        )
        var groups by mutableStateOf(listOf(first, second))
        setRtlContent {
            PersonFolderScreen(
                result = PersonFolderResult(groups, emptyList()),
                currentPlayingItem = null,
                isPlaying = false,
                onPlayTrack = { _, _, _ -> },
                onShufflePlay = {},
                onToggleFavorite = {},
                onShare = {},
                onAcceptSuggestion = {},
                onMergeGroup = { _, _ -> },
                onMoveTrackToPerson = { _, _ -> }
            )
        }
        composeRule.onNodeWithTag("person_folder_card_الثاني")
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("person_folder_track_b1")
            .assertIsDisplayed()
        // إعادة تجميع تعكس الترتيب: الموسّع يبقى «الثاني»
        // بمفتاحه، لا من صار في موضعه.
        composeRule.runOnIdle { groups = listOf(second, first) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("person_folder_track_b1")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("person_folder_track_a1")
            .assertDoesNotExist()
    }

    @Test
    fun sortMenuOffersAlbumFolderAndDirectionFlip() {
        var selected: LibrarySort? = null
        var direction: Boolean? = null
        setRtlContent {
            LibrarySortMenu(
                currentSort = LibrarySort.TITLE,
                onSortSelected = { selected = it },
                ascending = true,
                onDirectionSelected = { direction = it }
            )
        }
        composeRule.onNodeWithTag("library_sort_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_sort_option_ALBUM")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("library_sort_option_FOLDER")
            .assertIsDisplayed()
        composeRule.onNodeWithText("الاتجاه: تصاعدي — اقلب")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("library_sort_direction")
            .performClick()
        composeRule.waitForIdle()
        assertEquals(false, direction)
        assertEquals(null, selected)

        composeRule.onNodeWithTag("library_sort_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_sort_option_ALBUM")
            .performClick()
        composeRule.waitForIdle()
        assertEquals(LibrarySort.ALBUM, selected)
        assertTrue(true)
    }
}
