package com.example

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.example.media.MediaItemData
import com.example.media.MediaType
import com.example.ui.screens.AddFromLibrarySheet
import com.example.ui.theme.MyApplicationTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * مهمة 1565 — هوية ورقة «إضافة من المكتبة» مركّبة
 * (نوع+معرّف) لا المعرّف وحده.
 *
 * قبل الإصلاح: صوت وفيديو بنفس المعرّف يتشاركان مفتاح
 * `LazyColumn` (انهيار/خلط صفوف) والتحديد والعدّ،
 * فتحديد أحدهما يضيف الاثنين والعدّ يقول «إضافة (1)».
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ar-rSY-w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AddFromLibrarySheetIdentity1565Test {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun item(
        title: String,
        mediaType: MediaType
    ) = MediaItemData(
        // المعرّف نفسه عمداً للنوعين — قلب العيب.
        id = "42",
        title = title,
        artistOrDesc = "وصف",
        mediaUri = "content://media/external/" +
            if (mediaType == MediaType.AUDIO) {
                "audio/media/42"
            } else {
                "video/media/42"
            },
        artworkUri = "",
        durationMs = 60_000L,
        mediaType = mediaType,
        category = "General",
        isLocal = true
    )

    @Test
    fun `audio and video with same id select count and confirm separately`() {
        val audio = item("محاضرة الصبر", MediaType.AUDIO)
        val video = item("درس مرئي", MediaType.VIDEO)
        var chosen: List<MediaItemData>? = null
        composeRule.setContent {
            CompositionLocalProvider(
                LocalLayoutDirection provides LayoutDirection.Rtl,
                LocalDensity provides Density(
                    density = 2.0f, fontScale = 1.3f
                )
            ) {
                MyApplicationTheme {
                    Box(Modifier.fillMaxSize()) {
                        AddFromLibrarySheet(
                            availableItems = listOf(audio, video),
                            onDismiss = {},
                            onConfirm = { chosen = it }
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        // الصفان معاً بلا انهيار مفتاح مكرر.
        composeRule.onNodeWithText("محاضرة الصبر").assertIsDisplayed()
        composeRule.onNodeWithText("درس مرئي").assertIsDisplayed()

        // تحديد الصوت وحده: العدّ 1 لا 2، والفيديو غير محدد.
        composeRule.onNodeWithText("محاضرة الصبر").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("إضافة (1)").assertIsDisplayed()

        // تحديد الفيديو أيضاً: العدّ 2 (كان يبقى 1).
        composeRule.onNodeWithText("درس مرئي").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("إضافة (2)").assertIsDisplayed()

        // إلغاء الصوت وحده يبقي الفيديو محدداً.
        composeRule.onNodeWithText("محاضرة الصبر").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("إضافة (1)").performClick()
        composeRule.waitForIdle()

        // التأكيد يسلّم الفيديو وحده لا الاثنين.
        assertEquals(listOf(video), chosen)
    }
}
