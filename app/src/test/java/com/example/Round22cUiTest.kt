package com.example

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.LayoutDirection
import com.example.media.BulkLibraryTagEdit
import com.example.media.BulkTagOperation
import com.example.media.BulkTagOutcome
import com.example.media.MediaType
import com.example.ui.components.BulkSelectionBar
import com.example.media.bulkEditFromFields
import com.example.ui.components.BulkTagEditFields
import com.example.ui.components.BulkTagOutcomeBar
import com.example.ui.theme.MyApplicationTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * الجولة 22 (حزمة C) — واجهة الوسوم الجماعية:
 * التأكيد يعرض العدد، حقل غير مفعَّل لا يُرسَل،
 * شريط التحديد بعدّاده، وشريط النتيجة بتراجعه.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ar-rSY-w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Round22cUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    // حقول الحوار تُختبر وحدها: نافذة AlertDialog بحقل
    // نص مركَّز لا تبلغ الخمول في Robolectric (وميض
    // المؤشر) — الحقول هي المنطق، والنافذة غلاف.
    @Test
    fun `bulk fields show count and send only enabled`() {
        var applied: BulkLibraryTagEdit? = null
        composeRule.setContent {
            CompositionLocalProvider(
                LocalLayoutDirection provides LayoutDirection.Rtl
            ) {
                MyApplicationTheme {
                    var setArtist by remember {
                        mutableStateOf(true)
                    }
                    var artist by remember { mutableStateOf("") }
                    var setAlbum by remember {
                        mutableStateOf(false)
                    }
                    var album by remember { mutableStateOf("") }
                    BulkTagEditFields(
                        count = 12,
                        mediaType = MediaType.AUDIO,
                        setArtist = setArtist,
                        onSetArtist = { setArtist = it },
                        artist = artist,
                        onArtist = { artist = it },
                        setAlbum = setAlbum,
                        onSetAlbum = { setAlbum = it },
                        album = album,
                        onAlbum = { album = it }
                    )
                    androidx.compose.material3.TextButton(
                        onClick = {
                            applied = bulkEditFromFields(
                                setArtist, artist,
                                setAlbum, album, MediaType.AUDIO
                            )
                        }
                    ) {
                        androidx.compose.material3.Text(
                            "تطبيق على 12"
                        )
                    }
                }
            }
        }
        composeRule.onNodeWithText("سيُطبَّق على 12 مقطع محدد")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("bulk_tags_artist")
            .performTextInput("سمير مصطفى")
        // الألبوم غير مفعَّل: لا يُرسَل ولا يمسّ المحدد.
        composeRule.onNodeWithText("تطبيق على 12")
            .assertIsDisplayed()
            .performClick()
        assertEquals("سمير مصطفى", applied!!.artist)
        assertNull(applied!!.album)
    }

    @Test
    fun `video bulk fields have no album field`() {
        composeRule.setContent {
            CompositionLocalProvider(
                LocalLayoutDirection provides LayoutDirection.Rtl
            ) {
                MyApplicationTheme {
                    BulkTagEditFields(
                        count = 3,
                        mediaType = MediaType.VIDEO,
                        setArtist = true,
                        onSetArtist = {},
                        artist = "",
                        onArtist = {},
                        setAlbum = false,
                        onSetAlbum = {},
                        album = "",
                        onAlbum = {}
                    )
                }
            }
        }
        composeRule.onNodeWithText("سيُطبَّق على 3 مقطع محدد")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("bulk_tags_album")
            .assertDoesNotExist()
        composeRule.onNodeWithTag("bulk_tags_artist")
            .assertIsDisplayed()
    }

    @Test
    fun `selection bar shows count and disables while busy`() {
        composeRule.setContent {
            CompositionLocalProvider(
                LocalLayoutDirection provides LayoutDirection.Rtl
            ) {
                MyApplicationTheme {
                    BulkSelectionBar(
                        selectedCount = 5,
                        busy = true,
                        onSelectAll = {},
                        onBulkEdit = {},
                        onResetOriginal = {},
                        onCancel = {}
                    )
                }
            }
        }
        composeRule.onNodeWithTag("bulk_selection_bar")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("bulk_selection_edit")
            .assertIsNotEnabled()
        composeRule.onNodeWithTag("bulk_selection_reset")
            .assertIsNotEnabled()
    }

    @Test
    fun `outcome bar shows honest counts and undo`() {
        var undone = false
        composeRule.setContent {
            CompositionLocalProvider(
                LocalLayoutDirection provides LayoutDirection.Rtl
            ) {
                MyApplicationTheme {
                    BulkTagOutcomeBar(
                        outcome = BulkTagOutcome(
                            operation = BulkTagOperation.APPLY,
                            mediaType = MediaType.AUDIO,
                            requested = 10,
                            changed = 8,
                            unchanged = 1,
                            missing = 1,
                            canUndo = true
                        ),
                        busy = false,
                        onUndo = { undone = true },
                        onDismiss = {}
                    )
                }
            }
        }
        composeRule.onNodeWithTag("bulk_tag_outcome_text")
            .assertIsDisplayed()
        composeRule.onNodeWithText(
            "طُبّقت الوسوم على 8 من 10 " +
                "(1 بلا تغيير، 1 لم يعد في المكتبة)"
        ).assertIsDisplayed()
        composeRule.onNodeWithTag("bulk_tag_undo").performClick()
        assertEquals(true, undone)
    }
}
