package com.example

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.LayoutDirection
import com.example.media.LocalLyrics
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
 * مهمة 1247: ورقة الكلمات مفتوحة ويتبدّل المقطع —
 * الكلمات الجديدة تبدأ من أولها لا بموضع تمرير
 * السابق، لغير المتزامنة وللمتزامنة قبل أول سطر موقوت.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ar-rSY-w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Batch4Misc3UiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun plainLyrics(prefix: String): LocalLyrics =
        parseLyricsText(
            (1..40).joinToString("\n") { "$prefix سطر $it" },
            LyricsSource.EMBEDDED
        )!!

    @Test
    fun `switching track while sheet open starts at top`() {
        val lyricsState = mutableStateOf<LocalLyrics?>(
            plainLyrics("أول")
        )
        composeRule.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(
                    LocalLayoutDirection provides LayoutDirection.Rtl
                ) {
                    LyricsSheet(
                        trackTitle = "محاضرة",
                        lyrics = lyricsState.value,
                        isLoading = false,
                        onDismiss = {}
                    )
                }
            }
        }
        composeRule.onNodeWithText("أول سطر 1").assertIsDisplayed()
        composeRule.onNodeWithTag("lyrics_lines", useUnmergedTree = true)
            .performScrollToIndex(30)
        composeRule.onNodeWithText("أول سطر 31").assertIsDisplayed()

        // كلمات جديدة غير متزامنة: من الأعلى.
        composeRule.runOnIdle {
            lyricsState.value = plainLyrics("ثانٍ")
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("ثانٍ سطر 1").assertIsDisplayed()

        // مرّر مجدداً ثم كلمات متزامنة قبل أول سطر موقوت
        // (الموضع صفر وأول سطر عند الدقيقة): من الأعلى.
        composeRule.onNodeWithTag("lyrics_lines", useUnmergedTree = true)
            .performScrollToIndex(30)
        composeRule.runOnIdle {
            lyricsState.value = parseLyricsText(
                (1..40).joinToString("\n") {
                    "[01:%02d.00]موقوت سطر %d".format(
                        java.util.Locale.ROOT, it, it
                    )
                },
                LyricsSource.SIBLING_LRC
            )!!
        }
        composeRule.waitForIdle()
        // السطر الأول عند قمة قائمة الكلمات نفسها:
        // حدوده تبدأ من حدّ القائمة العلوي. (assertIsDisplayed
        // داخل نافذة الورقة المنفصلة في Robolectric يفشل
        // رغم حدود صحيحة داخل الشاشة، فالحدود هي الدليل.)
        composeRule.waitUntil(5_000) {
            val list = composeRule.onNodeWithTag("lyrics_lines", useUnmergedTree = true)
                .fetchSemanticsNode()
            val first = composeRule.onNodeWithTag("lyrics_line_0", useUnmergedTree = true)
                .fetchSemanticsNode()
            first.boundsInRoot.top <= list.boundsInRoot.top + 1f &&
                first.boundsInRoot.bottom > list.boundsInRoot.top
        }
        val firstLineText = composeRule
            .onNodeWithTag("lyrics_line_0", useUnmergedTree = true)
            .fetchSemanticsNode().config
            .getOrNull(
                androidx.compose.ui.semantics.SemanticsProperties.Text
            )?.joinToString("") { it.text }
        org.junit.Assert.assertEquals(
            "موقوت سطر 1", firstLineText
        )
    }
}
