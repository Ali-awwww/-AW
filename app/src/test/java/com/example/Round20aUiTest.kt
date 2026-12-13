package com.example

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.unit.dp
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
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import com.example.media.ArtistNameSource
import com.example.media.MediaItemData
import com.example.media.MediaType
import com.example.media.PersonFolderConfidence
import com.example.media.PersonFolderGroup
import com.example.media.PersonFolderResult
import com.example.media.PersonMergeSuggestion
import com.example.media.PersonSignal
import com.example.media.groupAlbums
import com.example.ui.screens.AlbumsScreen
import com.example.ui.screens.PersonFolderScreen
import com.example.ui.screens.personPickerItems
import com.example.ui.theme.MyApplicationTheme
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * الجولة 20 (حزمة A) — واجهة: توسيع عرض الألبومات
 * مرفوع خارج الشاشة فيبقى عند مغادرة العرض والعودة
 * داخل الجلسة (باقي الجولة 19، كعرض مجلد الشخص)،
 * ومنتقي الشخص قائمة كسولة فلا يُركّب مئات الأشخاص
 * دفعة واحدة عند فتح الحوار.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ar-rSY-w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Round20aUiTest {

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
        artist = "سمير مصطفى",
        album = "شرح التوحيد"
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
    fun albumExpansionSurvivesLeavingAndReturning() {
        val albums = groupAlbums(
            listOf(
                track("a", "المقدمة"),
                track("b", "الأصول")
            ),
            includeUnknown = true
        )
        // المضيف يحمل الحالة كما الـViewModel في
        // التطبيق: مغادرة العرض تفكّ تركيب الشاشة
        // والحالة باقية عنده.
        var expanded by mutableStateOf<Set<String>>(emptySet())
        var showAlbums by mutableStateOf(true)
        setRtlContent {
            if (showAlbums) {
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
                    onExcludeFolder = {},
                    expandedAlbums = expanded,
                    onExpandedAlbumsChange = { expanded = it }
                )
            } else {
                Text("عرض آخر")
            }
        }
        composeRule.onNodeWithText("شرح التوحيد").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("المقدمة").assertIsDisplayed()
        // مغادرة العرض والعودة داخل الجلسة: ما زال موسّعاً.
        showAlbums = false
        composeRule.waitForIdle()
        composeRule.onNodeWithText("المقدمة").assertDoesNotExist()
        showAlbums = true
        composeRule.waitForIdle()
        composeRule.onNodeWithText("المقدمة").assertIsDisplayed()
        // والطيّ يبقى مطوياً بعد مغادرة وعودة أيضاً.
        composeRule.onNodeWithText("شرح التوحيد").performClick()
        composeRule.waitForIdle()
        showAlbums = false
        composeRule.waitForIdle()
        showAlbums = true
        composeRule.waitForIdle()
        composeRule.onNodeWithText("المقدمة").assertDoesNotExist()
    }

    @Test
    fun personPickerIsLazyWithManyPersons() {
        val persons = (0 until 100).map { "شخص $it" }
        var picked = ""
        // عناصر المنتقي كما في حواره، بلا نافذة حوار:
        // فتح الحوار نفسه تحت Robolectric لا يهدأ
        // (AppNotIdle عند setContent) فلا يُقاس هنا،
        // والكسولة في العناصر نفسها.
        var newName by mutableStateOf("")
        setRtlContent {
            LazyColumn(modifier = Modifier.height(420.dp)) {
                personPickerItems(
                    explanation = "اختر الشخص الهدف",
                    persons = persons,
                    newPersonName = newName,
                    onNewPersonNameChange = { newName = it },
                    onPick = { picked = it }
                )
            }
        }
        // أول شخص ظاهر، والأخير غير مركّب بعد — القائمة
        // كسولة لا عمود يُركّب المئة كلهم عند الفتح.
        composeRule.onNodeWithTag("person_picker_شخص 0")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("person_picker_شخص 99")
            .assertDoesNotExist()
        // التمرير إليه يركّبه ونقرته تختاره.
        composeRule.onNode(hasScrollAction())
            .performScrollToNode(hasTestTag("person_picker_شخص 99"))
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("person_picker_شخص 99")
            .performClick()
        composeRule.waitForIdle()
        org.junit.Assert.assertEquals("شخص 99", picked)
    }

    @Test
    fun duplicateGroupKeysAndSuggestionsDoNotCrashLazyList() {
        // مجموعتان بمفتاح التجميع نفسه واقتراحان
        // بالاسمين نفسيهما: مفاتيح كسولة مكررة كانت
        // تنهار، وتوسيع واحدة يوسّع الأخرى.
        fun group(trackId: String, title: String) = PersonFolderGroup(
            key = "samir",
            name = "سمير مصطفى",
            channelName = "سمير مصطفى",
            tracks = listOf(track(trackId, title)),
            signals = setOf(PersonSignal.NAME),
            confidence = PersonFolderConfidence.MEDIUM,
            nameSource = ArtistNameSource.METADATA,
            mediaType = MediaType.AUDIO
        )
        val suggestion = PersonMergeSuggestion(
            fromName = "العفاسي",
            fromTrackKeys = listOf("k1"),
            intoName = "مشاري العفاسي",
            reason = "الاسم جزء من اسم أطول"
        )
        val result = PersonFolderResult(
            groups = listOf(
                group("a", "محاضرة أولى"),
                group("b", "محاضرة ثانية")
            ),
            suggestions = listOf(
                suggestion,
                suggestion.copy(fromTrackKeys = listOf("k2"))
            )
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
                onMoveTrackToPerson = { _, _ -> },
                mediaType = MediaType.AUDIO
            )
        }
        val cards = composeRule
            .onAllNodesWithTag("person_folder_card_سمير مصطفى")
        org.junit.Assert.assertEquals(
            2, cards.fetchSemanticsNodes().size
        )
        // توسيع الثانية وحدها: مقطعها يظهر ومقطع
        // الأولى لا.
        cards[1].performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("محاضرة ثانية")
            .assertIsDisplayed()
        composeRule.onNodeWithText("محاضرة أولى")
            .assertDoesNotExist()
    }
}
