package com.example

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.media.WhatsAppStatusItem
import com.example.media.WhatsAppStatusKind
import com.example.media.WhatsAppThumbnailCache
import com.example.ui.screens.WhatsAppStatusCard
import com.example.ui.screens.WhatsAppVideoThumbnailPlaceholder
import com.example.ui.theme.MyApplicationTheme
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * دفعة 5 — واجهة مصغّرات حالات واتساب: شبكة كبيرة
 * مختلطة (60 = أكبر من 15 في لقطة علي)، إطار حقيقي
 * مخزّن يظهر، وفشل الإطار بديل واضح لا فراغ، مع
 * بقاء التشغيل والمدة والحفظ.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ar-rSY-w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Batch5WhatsAppThumbsUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun clearCache() = WhatsAppThumbnailCache.clear()

    @After
    fun clearCacheAfter() = WhatsAppThumbnailCache.clear()

    private fun frameBitmap(color: Int): Bitmap =
        Bitmap.createBitmap(360, 400, Bitmap.Config.ARGB_8888)
            .apply { eraseColor(color) }

    private fun mixedItems(count: Int): List<WhatsAppStatusItem> =
        (0 until count).map { index ->
            val kind = when (index % 3) {
                0 -> WhatsAppStatusKind.VIDEO
                1 -> WhatsAppStatusKind.IMAGE
                else -> WhatsAppStatusKind.AUDIO
            }
            WhatsAppStatusItem(
                uri = "file:///statuses/item_$index",
                name = "item_$index",
                kind = kind,
                durationMs = 21_000L
            )
        }

    private fun seedVideoStates(items: List<WhatsAppStatusItem>) {
        items.filter { it.kind == WhatsAppStatusKind.VIDEO }
            .forEachIndexed { videoIndex, item ->
                if (videoIndex % 2 == 0) {
                    WhatsAppThumbnailCache.put(
                        item.uri, frameBitmap(Color.rgb(30, 120, 70))
                    )
                } else {
                    WhatsAppThumbnailCache.markFailed(item.uri)
                }
            }
    }

    private fun setGrid(items: List<WhatsAppStatusItem>) {
        composeRule.setContent {
            CompositionLocalProvider(
                LocalLayoutDirection provides LayoutDirection.Rtl
            ) {
                MyApplicationTheme(darkTheme = true) {
                    Box(Modifier.fillMaxSize()) {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(96.dp),
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("batch5_grid"),
                            contentPadding = PaddingValues(12.dp),
                            horizontalArrangement =
                                Arrangement.spacedBy(8.dp),
                            verticalArrangement =
                                Arrangement.spacedBy(8.dp)
                        ) {
                            items(items, key = { it.uri }) { item ->
                                WhatsAppStatusCard(
                                    item = item,
                                    saved = false,
                                    saving = false,
                                    onOpen = {},
                                    onSave = {},
                                    onSaveAgain = {}
                                )
                            }
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun largeMixedGridShowsFramesFallbackDurationAndSave() {
        val items = mixedItems(60)
        seedVideoStates(items)
        setGrid(items)

        // أول فيديو بإطار مخزّن، وثاني فيديو فشل إطاره
        // فبديله ظاهر بنصّه — لا فراغ خلف زر التشغيل.
        // حدود داخل الشبكة وحجم حقيقي: assertIsDisplayed
        // في Robolectric يفشل أحياناً رغم حدود صحيحة،
        // فالحدود المتقاطعة مع الشبكة هي دليل الظهور.
        composeRule.waitUntil(5_000) {
            val grid = composeRule.onNodeWithTag("batch5_grid", useUnmergedTree = true)
                .fetchSemanticsNode().boundsInRoot
            listOf(
                "whatsapp_status_thumb_item_0",
                "whatsapp_status_thumb_fallback_item_3"
            ).all { tag ->
                val b = composeRule.onNodeWithTag(tag, useUnmergedTree = true)
                    .fetchSemanticsNode().boundsInRoot
                b.width > 0f && b.height > 0f &&
                    b.left < grid.right && b.right > grid.left &&
                    b.top < grid.bottom && b.bottom > grid.top
            }
        }
        assertTrue(
            composeRule.onAllNodesWithContentDescription(
                "فيديو تعذّرت مصغّرته", useUnmergedTree = true
            ).fetchSemanticsNodes().isNotEmpty()
        )
        assertTrue(
            composeRule.onAllNodesWithText("تعذّرت المصغّرة")
                .fetchSemanticsNodes().isNotEmpty()
        )
        // التشغيل والمدة والحفظ كما هي على البطاقة.
        assertTrue(
            composeRule.onAllNodesWithText("⁦0:21⁩")
                .fetchSemanticsNodes().isNotEmpty()
        )
        composeRule.onNodeWithTag("whatsapp_status_save_item_0")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("whatsapp_status_save_item_3")
            .assertIsDisplayed()

        // آخر الشبكة يصل بالتمرير ويُعرض.
        composeRule.onNodeWithTag("batch5_grid", useUnmergedTree = true)
            .performScrollToIndex(59)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("whatsapp_status_item_item_59")
            .assertIsDisplayed()
    }

    @Test
    fun loadingPlaceholderIsNotBlank() {
        composeRule.setContent {
            CompositionLocalProvider(
                LocalLayoutDirection provides LayoutDirection.Rtl
            ) {
                MyApplicationTheme(darkTheme = true) {
                    Box(
                        Modifier
                            .width(120.dp)
                            .height(140.dp)
                    ) {
                        WhatsAppVideoThumbnailPlaceholder(
                            failed = false,
                            itemName = "loading.mp4"
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(
            "whatsapp_status_thumb_loading_loading.mp4"
        ).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(
            "جارٍ توليد مصغّرة الفيديو"
        ).assertIsDisplayed()
    }

    /**
     * لقطة Robolectric (مفعّلة بـ -Dscreenshots=true
     * كنمط ScreenshotTest): 15 حالة كاللقطة، فيديوهات
     * بإطارات ملوّنة مخزّنة وواحد فاشل ببديله وصوت.
     * حدودها: إطارات اصطناعية لا حالات علي الفعلية —
     * حكم هاتفه هو الفصل فيها.
     */
    @Test
    fun screenshotFifteenStatuses() {
        assumeTrue(
            "screenshots gated",
            System.getProperty("screenshots") == "true"
        )
        val app = ApplicationProvider
            .getApplicationContext<Application>()
        val imageFile = File(app.cacheDir, "batch5-status.jpg")
        FileOutputStream(imageFile).use { out ->
            frameBitmap(Color.rgb(190, 60, 40)).compress(
                Bitmap.CompressFormat.JPEG, 90, out
            )
        }
        val items = (0 until 15).map { index ->
            val kind = when {
                index % 5 == 4 -> WhatsAppStatusKind.AUDIO
                index % 2 == 0 -> WhatsAppStatusKind.VIDEO
                else -> WhatsAppStatusKind.IMAGE
            }
            WhatsAppStatusItem(
                uri = if (kind == WhatsAppStatusKind.IMAGE) {
                    "file://${imageFile.absolutePath}?$index"
                } else {
                    "file:///statuses/shot_$index"
                },
                name = "shot_$index",
                kind = kind,
                durationMs = 24_000L
            )
        }
        items.filter { it.kind == WhatsAppStatusKind.VIDEO }
            .forEachIndexed { videoIndex, item ->
                if (videoIndex == 1) {
                    WhatsAppThumbnailCache.markFailed(item.uri)
                } else {
                    WhatsAppThumbnailCache.put(
                        item.uri,
                        frameBitmap(
                            Color.rgb(
                                40 + videoIndex * 30,
                                130,
                                90 + videoIndex * 20
                            )
                        )
                    )
                }
            }
        setGrid(items)
        composeRule.waitForIdle()
        Thread.sleep(500)
        composeRule.waitForIdle()

        val root = composeRule.activity.window.decorView
            .findViewById<android.view.View>(android.R.id.content)
        fun findComposeView(view: android.view.View): android.view.View? {
            if (view.javaClass.name.contains("AndroidComposeView")) {
                return view
            }
            if (view is android.view.ViewGroup) {
                for (i in 0 until view.childCount) {
                    findComposeView(view.getChildAt(i))?.let {
                        return it
                    }
                }
            }
            return null
        }
        val captureView = findComposeView(root) ?: root
        val bitmap = Bitmap.createBitmap(
            maxOf(1, captureView.width),
            maxOf(1, captureView.height),
            Bitmap.Config.ARGB_8888
        )
        captureView.draw(android.graphics.Canvas(bitmap))
        val outDir = File("screenshots-out").apply { mkdirs() }
        FileOutputStream(
            File(outDir, "batch5-wathumbs.png")
        ).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
    }
}
