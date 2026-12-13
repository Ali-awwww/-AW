package com.example

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import com.example.media.MediaItemData
import com.example.media.MediaPlayerViewModel
import com.example.media.MediaType
import com.example.media.PlaybackManager
import com.example.media.Playlist
import com.example.media.PlaylistCheckpoint
import com.example.media.groupAlbums
import com.example.ui.components.QueueSheetDialog
import com.example.ui.screens.AlbumsScreen
import com.example.ui.screens.PlaylistDetailView
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.flow.MutableStateFlow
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
 * الجولة 15 (حزمة C) — واجهة: «بدون ألبوم» وبطاقتا اسم
 * واحد لفنانين، «تشغيل الكل» مع نقطة توقف، ورقة طابور
 * تفتح على الجاري بأهداف لمس 48dp، وإنشاء قائمة يقصّ
 * المسافات كإعادة التسمية.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ar-rSY-w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Round15cUiTest {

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

    private fun viewModel(): MediaPlayerViewModel =
        MediaPlayerViewModel(
            ApplicationProvider.getApplicationContext<Application>()
        )

    private fun track(
        id: String,
        title: String,
        artist: String = "",
        album: String = "",
        trackNumber: Int = 0
    ) = MediaItemData(
        id = id,
        title = title,
        artistOrDesc = artist,
        mediaUri = "content://media/external/audio/media/$id",
        artworkUri = "",
        durationMs = 1_800_000L,
        mediaType = MediaType.AUDIO,
        isLocal = true,
        artist = artist,
        album = album,
        trackNumber = trackNumber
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
    fun albumsShowUnknownAndSplitSameNameArtists() {
        val items = listOf(
            track("a1", "المقدمة", "سمير مصطفى", "شرح التوحيد", 1),
            track("a2", "الأصول", "سمير مصطفى", "شرح التوحيد", 2),
            track("b1", "المقدمة", "صالح الفوزان", "شرح التوحيد", 1),
            track("b2", "الأصول", "صالح الفوزان", "شرح التوحيد", 2),
            track("c1", "محاضرة بلا وسم", "سمير مصطفى")
        )
        val albums = groupAlbums(items, includeUnknown = true)
        setRtlContent {
            AlbumsScreen(
                albums = albums,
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
                onExcludeFolder = {}
            )
        }
        // بطاقتان بالاسم نفسه، و«بدون ألبوم» لا تختفي.
        assertEquals(
            2,
            composeRule.onAllNodesWithText("شرح التوحيد")
                .fetchSemanticsNodes().size
        )
        composeRule.onNodeWithText("بدون ألبوم").assertIsDisplayed()
    }

    @Test
    fun playlistDetailWithCheckpointStillOffersPlayAll() {
        val vm = viewModel()
        val items = (1..4).map { i ->
            track("p$i", "محاضرة الصبر — الجزء $i", "سمير مصطفى")
        }
        var playFromStartCount = 0
        var resumeCount = 0
        setRtlContent {
            PlaylistDetailView(
                playlist = Playlist(
                    id = "r15_playlist",
                    name = "دروس الصبر",
                    items = items,
                    checkpoint = PlaylistCheckpoint(
                        playlistId = "r15_playlist",
                        trackId = items[1].id,
                        trackTitle = items[1].title,
                        positionMs = 754_000L,
                        durationMs = items[1].durationMs
                    )
                ),
                viewModel = vm,
                libraryItems = items,
                onBack = {},
                onResume = { resumeCount++ },
                onPlayFromStart = { playFromStartCount++ },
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
        composeRule.onNodeWithTag("playlist_resume").assertIsDisplayed()
        composeRule.onNodeWithTag("playlist_play_all")
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        assertEquals(1, playFromStartCount)
        assertEquals(0, resumeCount)
        composeRule.onNodeWithText("تشغيل الكل").assertIsDisplayed()
    }

    @Test
    fun queueSheetOpensOnCurrentWith48dpTouchTargets() {
        val vm = viewModel()
        val items = (1..30).map { i ->
            track("q$i", "مقطع الطابور رقم $i", "سمير مصطفى")
        }

        @Suppress("UNCHECKED_CAST")
        fun playbackField(name: String) =
            PlaybackManager::class.java.getDeclaredField(name)
                .apply { isAccessible = true }
                .get(PlaybackManager) as MutableStateFlow<Any>
        val queueFlow = playbackField("_queue")
        val indexFlow = playbackField("_queueIndex")
        val oldQueue = queueFlow.value
        val oldIndex = indexFlow.value
        try {
            queueFlow.value = items
            indexFlow.value = 24
            setRtlContent {
                QueueSheetDialog(viewModel = vm, onDismiss = {})
            }
            composeRule.mainClock.advanceTimeBy(1_000)
            composeRule.waitForIdle()
            // الجاري (25 من 30) ظاهر عند الفتح بلا تمرير يدوي.
            composeRule.onNodeWithTag("queue_current_item")
                .assertIsDisplayed()
            composeRule.onNodeWithText("مقطع الطابور رقم 25")
                .assertIsDisplayed()
            // أهداف لمس 48dp: أزرار علوية ونقل/حذف الصف.
            val density = composeRule.density.density
            for (tag in listOf(
                "queue_save_playlist",
                "queue_shuffle",
                "queue_clear_upcoming",
                "queue_move_up_24",
                "queue_move_down_24"
            )) {
                val bounds = composeRule.onNodeWithTag(tag)
                    .fetchSemanticsNode().boundsInRoot
                assertTrue(
                    "$tag height ${bounds.height}px < 48dp",
                    bounds.height >= 48f * density - 1f
                )
                assertTrue(
                    "$tag width ${bounds.width}px < 48dp",
                    bounds.width >= 48f * density - 1f
                )
            }
        } finally {
            queueFlow.value = oldQueue
            indexFlow.value = oldIndex
        }
    }

    @Test
    fun createPlaylistTrimsNameAndDescriptionLikeRename() {
        val vm = viewModel()
        val created = vm.createPlaylist("  دروس الصبر  ", "  وصف القائمة  ")
        assertEquals("دروس الصبر", created?.name)
        assertEquals("وصف القائمة", created?.description)
        vm.renamePlaylist(created!!.id, "  دروس الثبات ")
        assertEquals(
            "دروس الثبات",
            vm.playlists.value.first { it.id == created.id }.name
        )
        assertEquals(null, vm.createPlaylist("   ", "وصف"))
    }
}
