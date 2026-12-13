package com.example

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import com.example.media.AlbumAssignReason
import com.example.media.AlbumTrackAssignment
import com.example.media.ArtistNameSource
import com.example.media.MediaItemData
import com.example.media.MediaType
import com.example.media.PersonFolderConfidence
import com.example.media.PersonFolderExpansion
import com.example.media.PersonFolderGroup
import com.example.media.PersonFolderResult
import com.example.media.PersonSignal
import com.example.media.SpeakerAlbumDef
import com.example.media.SpeakerAlbumView
import com.example.media.SpeakerAlbumsResult
import com.example.media.SpeakerDiagnostics
import com.example.media.VoiceThresholds
import com.example.media.groupAlbums
import com.example.ui.screens.AlbumsScreen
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
 * الجولة 19 (حزمة A) — واجهة: حالة توسيع مجلد الشخص
 * مرفوعة خارج الشاشة فتبقى عند مغادرة العرض والعودة
 * داخل الجلسة (باقي الجولة 18)، وسم نوع صريح على
 * بطاقة المجلد/الألبوم (عيب علي: دمج الصوت والفيديو)،
 * ونسخة مكررة متطابقة في عرض الألبومات تُشغَّل من
 * ظهورها المنقور لا أول ظهور.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ar-rSY-w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Round19aUiTest {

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
        type: MediaType = MediaType.AUDIO,
        album: String = "",
        trackNumber: Int = 0
    ) = MediaItemData(
        id = id,
        title = title,
        artistOrDesc = "سمير مصطفى",
        mediaUri = "content://media/external/audio/media/$id",
        artworkUri = "",
        durationMs = 1_800_000L,
        mediaType = type,
        isLocal = true,
        artist = "سمير مصطفى",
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
    fun personGroupExpansionSurvivesLeavingAndReturning() {
        val tracks = listOf(
            track("a", "محاضرة الصبر"),
            track("b", "محاضرة التوحيد")
        )
        val result = PersonFolderResult(
            groups = listOf(
                PersonFolderGroup(
                    key = "samir",
                    name = "سمير مصطفى",
                    channelName = "سمير مصطفى",
                    tracks = tracks,
                    signals = setOf(
                        PersonSignal.NAME, PersonSignal.CHANNEL
                    ),
                    confidence = PersonFolderConfidence.HIGH,
                    nameSource = ArtistNameSource.METADATA,
                    mediaType = MediaType.AUDIO
                )
            ),
            suggestions = emptyList()
        )
        // المضيف يحمل الحالة كما الـViewModel في
        // التطبيق: مغادرة العرض تفكّ تركيب الشاشة
        // والحالة باقية عنده.
        var expansion by mutableStateOf(PersonFolderExpansion())
        var showPerson by mutableStateOf(true)
        setRtlContent {
            if (showPerson) {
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
                    onMoveTrackToPerson = { _, _ -> },
                    mediaType = MediaType.AUDIO,
                    expansion = expansion,
                    onExpansionChange = { expansion = it }
                )
            } else {
                Text("عرض آخر")
            }
        }
        // وسم النوع صريح على البطاقة.
        composeRule.onNodeWithText("مجلد صوت", substring = true)
            .assertIsDisplayed()
        composeRule.onNodeWithTag("person_folder_card_سمير مصطفى")
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("محاضرة الصبر")
            .assertIsDisplayed()
        // مغادرة العرض والعودة داخل الجلسة: ما زال موسّعاً.
        showPerson = false
        composeRule.waitForIdle()
        composeRule.onNodeWithText("محاضرة الصبر")
            .assertDoesNotExist()
        showPerson = true
        composeRule.waitForIdle()
        composeRule.onNodeWithText("محاضرة الصبر")
            .assertIsDisplayed()
    }

    @Test
    fun speakerAlbumExpansionSurvivesLeavingAndReturning() {
        val videoTracks = listOf(
            track("v1", "درس فيديو أول", MediaType.VIDEO),
            track("v2", "درس فيديو ثانٍ", MediaType.VIDEO)
        )
        val albumsResult = SpeakerAlbumsResult(
            albums = listOf(
                SpeakerAlbumView(
                    def = SpeakerAlbumDef(
                        id = "album_video_1",
                        name = "سمير مصطفى",
                        mediaType = MediaType.VIDEO
                    ),
                    assignments = videoTracks.map {
                        AlbumTrackAssignment(
                            track = it,
                            albumId = "album_video_1",
                            reason = AlbumAssignReason.VOICE,
                            score = 0.9f
                        )
                    },
                    mediaType = MediaType.VIDEO
                )
            ),
            unclassified = emptyList(),
            diagnostics = SpeakerDiagnostics(
                totalTracks = 2,
                voiceprintedTracks = 2,
                failedTracks = 0,
                notScannedTracks = 0,
                classifiedTracks = 2,
                unclassifiedTracks = 0,
                suggestedTracks = 0,
                albumCount = 1,
                thresholdsCalibrated = false
            ),
            thresholds = VoiceThresholds()
        )
        var expansion by mutableStateOf(PersonFolderExpansion())
        var showPerson by mutableStateOf(true)
        setRtlContent {
            if (showPerson) {
                PersonFolderScreen(
                    result = PersonFolderResult(emptyList(), emptyList()),
                    currentPlayingItem = null,
                    isPlaying = false,
                    onPlayTrack = { _, _, _ -> },
                    onShufflePlay = {},
                    onToggleFavorite = {},
                    onShare = {},
                    onAcceptSuggestion = {},
                    onMergeGroup = { _, _ -> },
                    onMoveTrackToPerson = { _, _ -> },
                    speakerAlbums = albumsResult,
                    mediaType = MediaType.VIDEO,
                    expansion = expansion,
                    onExpansionChange = { expansion = it }
                )
            } else {
                Text("عرض آخر")
            }
        }
        // ألبوم فيديو موسوم بنوعه صراحة.
        composeRule.onNodeWithText("ألبوم فيديو", substring = true)
            .assertIsDisplayed()
        composeRule.onNodeWithTag("speaker_album_card_album_video_1")
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("درس فيديو أول")
            .assertIsDisplayed()
        showPerson = false
        composeRule.waitForIdle()
        showPerson = true
        composeRule.waitForIdle()
        composeRule.onNodeWithText("درس فيديو أول")
            .assertIsDisplayed()
    }

    @Test
    fun albumDuplicatePlaysFromClickedOccurrence() {
        val dup = track(
            "dup", "محاضرة الصبر — نسخة مكررة",
            album = "شرح التوحيد", trackNumber = 2
        )
        val items = listOf(
            track("a", "المقدمة", album = "شرح التوحيد", trackNumber = 1),
            dup,
            track("b", "الأصول", album = "شرح التوحيد", trackNumber = 3),
            dup.copy(trackNumber = 4)
        )
        val albums = groupAlbums(items, includeUnknown = true)
        var playedIndex = -1
        setRtlContent {
            AlbumsScreen(
                albums = albums,
                currentPlayingItem = null,
                isPlaying = false,
                onPlayTrack = { _, _, index -> playedIndex = index },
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
        val dupRows = composeRule.onAllNodesWithTag("audio_track_dup")
        assertEquals(2, dupRows.fetchSemanticsNodes().size)
        // نقرة الظهور الثاني تمرّر موضعه هو (3) لا الأول (1).
        dupRows[1].performClick()
        composeRule.waitForIdle()
        assertEquals(3, playedIndex)
    }
}
