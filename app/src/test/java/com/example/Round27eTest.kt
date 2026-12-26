package com.example

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import com.example.media.LibrarySort
import com.example.media.MediaPlayerViewModel
import com.example.ui.components.CategorySourceMenu
import com.example.ui.components.LibrarySortMenu
import com.example.ui.components.UpdateAvailableCard
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.artworkFetchDoneText
import com.example.ui.screens.BACKUP_RESTORE_CONFIRM_TEXT
import com.example.ui.theme.MyApplicationTheme
import com.example.util.UpdateChecker
import com.example.util.UpdateDownloader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * الجولة 27 (حزمة E): واجهة/إعدادات/تحديث داخلي.
 * لقطات قبل/بعد محروسة بـ -Dscreenshots=true.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ar-rSY-w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Round27eTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @org.junit.Before
    fun stubPlaybackServiceBind() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val component = android.content.ComponentName(
            app, com.example.media.PlaybackService::class.java
        )
        org.robolectric.Shadows.shadowOf(app)
            .setComponentNameAndServiceForBindService(
                component, android.os.Binder()
            )
        UpdateDownloader.reset()
    }

    @org.junit.After
    fun resetUpdateState() {
        UpdateDownloader.reset()
    }

    private fun seedUpdateState(state: UpdateDownloader.State) {
        val field = UpdateDownloader::class.java
            .getDeclaredField("_state")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        (field.get(UpdateDownloader) as
            kotlinx.coroutines.flow.MutableStateFlow<UpdateDownloader.State>)
            .value = state
    }

    private fun setContent(
        content: @androidx.compose.runtime.Composable () -> Unit
    ) {
        composeRule.setContent {
            CompositionLocalProvider(
                LocalLayoutDirection provides LayoutDirection.Rtl,
                LocalDensity provides Density(
                    density = 2.625f, fontScale = 1.3f
                )
            ) {
                MyApplicationTheme {
                    Box(Modifier.fillMaxSize()) { content() }
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun capture(
        name: String,
        content: @androidx.compose.runtime.Composable () -> Unit
    ) {
        assumeTrue(
            "screenshots gated",
            System.getProperty("screenshots") == "true"
        )
        setContent(content)
        val activity = composeRule.activity
        val composeView = activity.window.decorView
            .findViewById<android.view.View>(android.R.id.content)
            .let { root ->
                fun find(v: android.view.View): android.view.View? {
                    if (v.javaClass.name.contains("AndroidComposeView")) {
                        return v
                    }
                    if (v is android.view.ViewGroup) {
                        for (i in 0 until v.childCount) {
                            find(v.getChildAt(i))?.let { return it }
                        }
                    }
                    return null
                }
                find(root) ?: root
            }
        val bitmap = android.graphics.Bitmap.createBitmap(
            maxOf(1, composeView.width),
            maxOf(1, composeView.height),
            android.graphics.Bitmap.Config.ARGB_8888
        )
        composeView.draw(android.graphics.Canvas(bitmap))
        val outDir = File("screenshots-out").apply { mkdirs() }
        FileOutputStream(File(outDir, "$name.png")).use { out ->
            bitmap.compress(
                android.graphics.Bitmap.CompressFormat.PNG, 100, out
            )
        }
    }

    private fun updateInfo() = UpdateChecker.UpdateInfo(
        version = "1.0.60",
        tag = "v1.0.60",
        apkUrl = "https://example.invalid/app.apk",
        body = "تحسينات عامة وإصلاحات"
    )

    @Test
    fun screenshotUpdateCardOtherVersionDownloading() {
        val suffix =
            System.getProperty("screenshotSuffix") ?: "after"
        seedUpdateState(
            UpdateDownloader.State.Downloading(40L, 100L, "1.0.59")
        )
        capture("round27e-update-card-$suffix") {
            UpdateAvailableCard(
                update = updateInfo(),
                onDismissToday = {}
            )
        }
    }

    @Test
    fun screenshotSettings() {
        val suffix =
            System.getProperty("screenshotSuffix") ?: "after"
        val vm = MediaPlayerViewModel(
            ApplicationProvider.getApplicationContext<Application>()
        )
        capture("round27e-settings-$suffix") {
            SettingsScreen(viewModel = vm)
        }
    }

    @Test
    fun screenshotSortAndCategories() {
        val suffix =
            System.getProperty("screenshotSuffix") ?: "after"
        capture("round27e-sort-categories-$suffix") {
            Column {
                CategorySourceMenu(
                    categories = listOf("All", "General", "محاضرات"),
                    selectedCategory = "All",
                    onCategorySelected = {}
                )
                LibrarySortMenu(
                    currentSort = LibrarySort.TITLE,
                    onSortSelected = {}
                )
            }
        }
    }

    // الجولة 27: تنزيل تحديث جارٍ (لهذا الإصدار أو
    // لإصدار سابق) كان طريقاً مسدوداً — لا زر إيقاف في
    // أي مكان، والإصدار الأحدث لا يبدأ حتى ينتهي السابق
    // أو يفشل. الإيقاف يعيد الحالة للخمول فوراً.
    @Test
    fun cancelOtherVersionDownloadFromCard() {
        seedUpdateState(
            UpdateDownloader.State.Downloading(40L, 100L, "1.0.59")
        )
        setContent {
            UpdateAvailableCard(
                update = updateInfo(),
                onDismissToday = {}
            )
        }
        composeRule.onNodeWithTag("update_cancel_button")
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        assertEquals(
            UpdateDownloader.State.Idle,
            UpdateDownloader.state.value
        )
        // بعد الإيقاف يعود زر «تحديث» للإصدار الأحدث.
        composeRule.onNodeWithTag("update_card_update_button")
            .assertIsDisplayed()
    }

    @Test
    fun cancelSameVersionDownloadFromCard() {
        seedUpdateState(
            UpdateDownloader.State.Downloading(40L, 100L, "1.0.60")
        )
        setContent {
            UpdateAvailableCard(
                update = updateInfo(),
                onDismissToday = {}
            )
        }
        composeRule.onNodeWithTag("update_cancel_button")
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        assertEquals(
            UpdateDownloader.State.Idle,
            UpdateDownloader.state.value
        )
    }

    // أهداف لمس ≥48dp: زر الفرز ورقائق الفئات.
    @Test
    fun sortButtonAndCategoryChipTouchTargets() {
        setContent {
            Column {
                CategorySourceMenu(
                    categories = listOf("All", "General"),
                    selectedCategory = "All",
                    onCategorySelected = {}
                )
                LibrarySortMenu(
                    currentSort = LibrarySort.TITLE,
                    onSortSelected = {}
                )
            }
        }
        val density = 2.625f
        val chipHeight = composeRule
            .onNodeWithTag("category_source_button")
            .fetchSemanticsNode().boundsInRoot.height / density
        val sortHeight = composeRule
            .onNodeWithTag("library_sort_button")
            .fetchSemanticsNode().boundsInRoot.height / density
        assertTrue("chip height ${chipHeight}dp < 48", chipHeight >= 48f)
        assertTrue("sort height ${sortHeight}dp < 48", sortHeight >= 48f)
    }

    // علي 2026-12-26: عنصر فرز واحد فقط بلا أيقونة
    // منفصلة تبدو تكراراً؛ قلب الاتجاه داخل قائمته.
    @Test
    fun sortIsOneElementAndDirectionFlipsInMenu() {
        var flippedTo: Boolean? = null
        setContent {
            LibrarySortMenu(
                currentSort = LibrarySort.TITLE,
                onSortSelected = {},
                ascending = true,
                onDirectionSelected = { flippedTo = it }
            )
        }
        composeRule.onNodeWithTag("library_sort_direction_button")
            .assertDoesNotExist()
        composeRule.onNodeWithTag("library_sort_button")
            .assertIsDisplayed()
            .performClick()
        composeRule.onNodeWithTag("library_sort_direction")
            .assertIsDisplayed()
            .performClick()
        assertEquals(false, flippedTo)
    }

    // صدق نصوص الإعدادات: تأكيد الاستعادة لا يعد بأن
    // «لن يتغير شيء إطلاقاً» (فشل منتصف الكتابة قد يغيّر
    // جزئياً — جولة 25)، وملخص جلب الأغلفة بلا مرشحين
    // لا يدّعي أن كل المقاطع بغلاف.
    @Test
    fun honestSettingsTexts() {
        assertFalse(
            BACKUP_RESTORE_CONFIRM_TEXT.contains("لن يتغير شيء إطلاقاً")
        )
        assertTrue(BACKUP_RESTORE_CONFIRM_TEXT.contains("جزئياً"))
        assertTrue(
            artworkFetchDoneText(
                fetched = 0, examined = 0, remaining = 0
            ).contains("لا مقاطع صوتية مرشحة")
        )
        assertTrue(
            artworkFetchDoneText(
                fetched = 3, examined = 5, remaining = 0
            ).contains("تم جلب 3")
        )
        assertTrue(
            artworkFetchDoneText(
                fetched = 0, examined = 5, remaining = 0
            ).contains("لا أغلفة مفقودة")
        )
    }
}
