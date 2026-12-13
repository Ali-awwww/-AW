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
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import com.example.media.AlbumAssignReason
import com.example.media.AlbumTrackAssignment
import com.example.media.ArtistNameSource
import com.example.media.MediaItemData
import com.example.media.MediaType
import com.example.media.PersonFolderConfidence
import com.example.media.PersonFolderGroup
import com.example.media.PersonFolderResult
import com.example.media.PersonSignal
import com.example.media.SpeakerAlbumDef
import com.example.media.SpeakerAlbumView
import com.example.media.SpeakerAlbumsResult
import com.example.media.SpeakerDiagnostics
import com.example.media.VoiceThresholds
import com.example.ui.screens.PersonFolderScreen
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
 * الجولة 18 (حزمة B) — واجهة مجلد الشخص: نسخة مكررة
 * متطابقة تُشغَّل من ظهورها المنقور في أقسامه الثلاثة
 * (فرز نصي/ألبوم بصمة/غير مصنّف) لا من أول ظهور (باقي
 * الجولة 15)، وشخص بآلاف المقاطع يبقى
 * كسولاً. التوسيع محفوظ عبر إعادة إنشاء النشاط
 * (rememberSaveable) لا عبر مغادرة العرض والعودة.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ar-rSY-w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Round18bUiTest {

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

    private fun group(tracks: List<MediaItemData>) = PersonFolderGroup(
        key = "samir",
        name = "سمير مصطفى",
        channelName = "سمير مصطفى",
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
    fun duplicateInTextGroupPlaysFromClickedOccurrence() {
        val dup = track("dup", "محاضرة الصبر — نسخة مكررة")
        val tracks = listOf(
            track("a", "محاضرة 1"), dup,
            track("b", "محاضرة 3"), track("c", "محاضرة 4"), dup
        )
        var playedIndex = -1
        var playedId = ""
        setRtlContent {
            PersonFolderScreen(
                result = PersonFolderResult(
                    listOf(group(tracks)), emptyList()
                ),
                currentPlayingItem = null,
                isPlaying = false,
                onPlayTrack = { track, _, index ->
                    playedId = track.id
                    playedIndex = index
                },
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
        // الظهور الثاني وسمه مميز ونقرته تحمل موضعه 4 —
        // قبل الجولة كان التشغيل يقفز لموضع 1 دائماً.
        composeRule.onNodeWithTag("person_folder_track_dup_occ1")
            .performClick()
        composeRule.waitForIdle()
        assertEquals("dup", playedId)
        assertEquals(4, playedIndex)
        composeRule.onNodeWithTag("person_folder_track_dup")
            .performClick()
        composeRule.waitForIdle()
        assertEquals(1, playedIndex)
    }

    @Test
    fun duplicateInSpeakerAlbumAndUnclassifiedPlaysFromClickedOccurrence() {
        val dup = track("dup", "محاضرة الصبر — نسخة مكررة")
        val other = track("x", "محاضرة أخرى")
        val album = SpeakerAlbumView(
            def = SpeakerAlbumDef(id = "alb1", name = "سمير مصطفى"),
            assignments = listOf(dup, other, dup).map {
                AlbumTrackAssignment(it, "alb1", AlbumAssignReason.VOICE)
            }
        )
        val unclassifiedDup = track("udup", "درس مكرر غير مصنّف")
        val speakerAlbums = SpeakerAlbumsResult(
            albums = listOf(album),
            unclassified = listOf(
                unclassifiedDup, track("y", "درس آخر"), unclassifiedDup
            ).map {
                AlbumTrackAssignment(
                    it, null, AlbumAssignReason.UNCLASSIFIED
                )
            },
            diagnostics = SpeakerDiagnostics(
                totalTracks = 6, voiceprintedTracks = 6,
                failedTracks = 0, notScannedTracks = 0,
                classifiedTracks = 3, unclassifiedTracks = 3,
                suggestedTracks = 0, albumCount = 1,
                thresholdsCalibrated = false
            ),
            thresholds = VoiceThresholds()
        )
        var playedIndex = -1
        setRtlContent {
            PersonFolderScreen(
                result = PersonFolderResult(emptyList(), emptyList()),
                currentPlayingItem = null,
                isPlaying = false,
                onPlayTrack = { _, _, index -> playedIndex = index },
                onShufflePlay = {},
                onToggleFavorite = {},
                onShare = {},
                onAcceptSuggestion = {},
                onMergeGroup = { _, _ -> },
                onMoveTrackToPerson = { _, _ -> },
                speakerAlbums = speakerAlbums
            )
        }
        composeRule.onNodeWithTag("speaker_album_card_alb1")
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("person_folder_track_dup_occ1")
            .performClick()
        composeRule.waitForIdle()
        assertEquals(2, playedIndex)

        composeRule.onNode(hasScrollAction())
            .performScrollToNode(hasTestTag("speaker_album_unclassified"))
        composeRule.onNodeWithTag("speaker_album_unclassified")
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasScrollAction())
            .performScrollToNode(
                hasTestTag("person_folder_track_udup_occ1")
            )
        composeRule.onNodeWithTag("person_folder_track_udup_occ1")
            .performClick()
        composeRule.waitForIdle()
        assertEquals(2, playedIndex)
    }

    @Test
    fun personWithThousandsOfTracksStaysLazy() {
        val tracks = (1..2000).map { track("p$it", "محاضرة رقم $it") }
        setRtlContent {
            PersonFolderScreen(
                result = PersonFolderResult(
                    listOf(group(tracks)), emptyList()
                ),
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
        composeRule.onNodeWithTag("person_folder_track_p1")
            .assertIsDisplayed()
        // الأخير من ألفين غير مركَّب حتى التمرير إليه.
        composeRule.onNodeWithTag("person_folder_track_p2000")
            .assertDoesNotExist()
        composeRule.onNode(hasScrollAction())
            .performScrollToNode(hasTestTag("person_folder_track_p2000"))
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("person_folder_track_p2000")
            .assertIsDisplayed()
    }
}
