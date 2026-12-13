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
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import com.example.media.MediaItemData
import com.example.media.MediaPlayerViewModel
import com.example.media.MediaType
import com.example.media.PlayCount
import com.example.media.Playlist
import com.example.media.groupAlbums
import com.example.media.playCountKey
import com.example.ui.screens.AlbumsScreen
import com.example.ui.screens.PlaylistsScreen
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * الجولة 17 (حزمة B) — واجهة: الألبومات قائمة كسولة
 * داخلية (تدقيق بند 22: مقاطع الموسّع عناصر مستقلة
 * لا تُركَّب كلها دفعة واحدة، وحالة التوسيع بمفتاح
 * المجموعة تتبع الألبوم لا الموضع)، والقائمتان
 * الذكيتان (بند 50) ببطاقتين وتفاصيل بلا إضافة
 * يدوية ووصف صادق لحدّ عدّ التشغيل.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ar-rSY-w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Round17bUiTest {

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
        album: String = "",
        trackNumber: Int = 0,
        addedAtMs: Long = 0L
    ) = MediaItemData(
        id = id,
        title = title,
        artistOrDesc = "سمير مصطفى",
        mediaUri = "content://media/external/audio/media/$id",
        artworkUri = "",
        durationMs = 1_800_000L,
        mediaType = MediaType.AUDIO,
        isLocal = true,
        artist = "سمير مصطفى",
        addedAtMs = addedAtMs,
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
    fun albumsExpandedTracksAreLazy() {
        val items = (1..60).map {
            track("a$it", "درس التوحيد $it", "شرح التوحيد", it)
        }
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
        composeRule.onNodeWithText("شرح التوحيد").performClick()
        composeRule.waitForIdle()
        // أول مقطع ظاهر، والأخير غير مركَّب أصلاً حتى
        // التمرير إليه — هذا هو معنى القائمة الكسولة.
        composeRule.onNodeWithTag("audio_track_a1")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("audio_track_a60")
            .assertDoesNotExist()
    }

    @Test
    fun albumExpansionFollowsAlbumNotPosition() {
        val items = (1..3).map {
            track("a$it", "درس التوحيد $it", "شرح التوحيد", it)
        } + (1..3).map {
            track("b$it", "درس الصبر $it", "دروس الصبر", it)
        }
        var albums by mutableStateOf(
            groupAlbums(items, includeUnknown = true)
        )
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
        composeRule.onNodeWithText("شرح التوحيد").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("audio_track_a1")
            .assertIsDisplayed()
        // إعادة ترتيب الألبومات: التوسيع يبقى مع
        // «شرح التوحيد» لا ينتقل لمن حلّ في موضعه.
        albums = albums.reversed()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("audio_track_a1")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("audio_track_b1")
            .assertDoesNotExist()
    }

    @Suppress("UNCHECKED_CAST")
    private fun seed(
        vm: MediaPlayerViewModel,
        field: String,
        value: Any
    ) {
        val f = MediaPlayerViewModel::class.java
            .getDeclaredField(field)
        f.isAccessible = true
        (f.get(vm) as MutableStateFlow<Any>).value = value
    }

    @Test
    fun smartPlaylistsShowCardsAndHonestDetail() {
        val vm = MediaPlayerViewModel(
            ApplicationProvider.getApplicationContext<Application>()
        )
        val now = System.currentTimeMillis()
        val audios = (1..4).map {
            track(
                "s$it", "محاضرة الصبر — الجزء $it",
                addedAtMs = now - it * 86_400_000L
            )
        }
        seed(vm, "_allAudios", audios)
        seed(
            vm, "_playlists",
            listOf(
                Playlist(
                    id = "mine",
                    name = "قائمتي",
                    items = audios.take(2)
                )
            )
        )
        seed(
            vm, "_playCounts",
            mapOf(
                playCountKey(MediaType.AUDIO, "s2") to PlayCount(
                    itemId = "s2",
                    mediaType = MediaType.AUDIO,
                    count = 7,
                    lastPlayedAtMs = now
                )
            )
        )
        setRtlContent { PlaylistsScreen(viewModel = vm) }
        // البطاقتان الذكيتان فوق القوائم العادية.
        composeRule.onNodeWithTag("playlist_card_smart_most_played")
            .assertIsDisplayed()
        composeRule.onNodeWithTag(
            "playlist_card_smart_recently_added"
        ).assertIsDisplayed()
        composeRule.onNodeWithText(
            "عدّ التشغيل يبدأ من الآن، بلا تاريخ سابق"
        ).assertIsDisplayed()
        // الأكثر تشغيلاً فيها مقطع معدود فقائمتها
        // موجودة (خلط)؛ الفارغة بلا زر قائمة خالٍ
        // يُختبر بصرياً في لقطة playlists-smart.
        composeRule.onNodeWithTag("playlist_menu_smart_most_played")
            .assertIsDisplayed()

        // تفاصيل الأكثر تشغيلاً: المقطع المعدود وحده،
        // وبلا زر إضافة يدوية يخالف طبيعتها.
        composeRule.onNodeWithTag("playlist_card_smart_most_played")
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("محاضرة الصبر — الجزء 2")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("playlist_add_from_library_button")
            .assertDoesNotExist()
        composeRule.onNodeWithTag("playlist_play_all")
            .assertIsDisplayed()
    }
}
