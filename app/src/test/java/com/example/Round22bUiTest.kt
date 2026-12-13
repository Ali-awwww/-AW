package com.example

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.LayoutDirection
import com.example.media.LyricsSource
import com.example.media.parseLyricsText
import com.example.ui.components.LyricsSheet
import com.example.ui.theme.MyApplicationTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * الجولة 22 (حزمة B) — واجهة ورقة الكلمات المحلية:
 * أسطر متزامنة معروضة بمصدرها، نقر سطر لا ينهار،
 * ونص عادي وغياب صادق بلا اختلاق.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ar-rSY-w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Round22bUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `synced lyrics sheet shows lines and source`() {
        val lyrics = parseLyricsText(
            "[00:05.00]السطر الأول\n[00:10.00]السطر الثاني\n" +
                "[00:15.00]السطر الثالث",
            LyricsSource.SIBLING_LRC
        )
        composeRule.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(
                    LocalLayoutDirection provides LayoutDirection.Rtl
                ) {
                    LyricsSheet(
                        trackTitle = "محاضرة",
                        lyrics = lyrics,
                        isLoading = false,
                        onDismiss = {}
                    )
                }
            }
        }
        composeRule.onNodeWithTag("lyrics_sheet").assertIsDisplayed()
        composeRule.onNodeWithText("السطر الأول").assertIsDisplayed()
        composeRule.onNodeWithText("السطر الثاني").assertIsDisplayed()
        composeRule.onNodeWithTag("lyrics_source_label")
            .assertIsDisplayed()
        // نقر سطر موقوت: قفز عبر PlaybackManager
        // (بلا مشغّل في الاختبار فلا أثر، ولا انهيار).
        composeRule.onNodeWithTag("lyrics_line_1").performClick()
        composeRule.onNodeWithText("السطر الثالث").assertIsDisplayed()
    }

    @Test
    fun `plain embedded text shows without sync claim`() {
        val lyrics = parseLyricsText(
            "نص مضمّن\nسطر آخر",
            LyricsSource.EMBEDDED
        )
        composeRule.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(
                    LocalLayoutDirection provides LayoutDirection.Rtl
                ) {
                    LyricsSheet(
                        trackTitle = "محاضرة",
                        lyrics = lyrics,
                        isLoading = false,
                        onDismiss = {}
                    )
                }
            }
        }
        composeRule.onNodeWithText("نص مضمّن").assertIsDisplayed()
        composeRule.onNodeWithText(
            "مضمّنة في وسوم الملف • نص عادي بلا توقيت"
        ).assertIsDisplayed()
    }

    @Test
    fun `missing lyrics message is honest`() {
        composeRule.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(
                    LocalLayoutDirection provides LayoutDirection.Rtl
                ) {
                    LyricsSheet(
                        trackTitle = "محاضرة",
                        lyrics = null,
                        isLoading = false,
                        onDismiss = {}
                    )
                }
            }
        }
        composeRule.onNodeWithTag("lyrics_empty_message")
            .assertIsDisplayed()
    }
}
