package com.example

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import com.example.media.MediaItemData
import com.example.media.MediaPlayerViewModel
import com.example.media.MediaType
import com.example.media.PlaybackManager
import com.example.ui.components.libraryHeaderCountText
import com.example.ui.screens.AddFromLibrarySheet
import com.example.ui.screens.MusicScreen
import com.example.ui.screens.renamePlaylistConfirmEnabled
import com.example.ui.screens.VideosScreen
import com.example.ui.screens.whatsAppSaveAllLabel
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * الجولة 31 (حزمة E): باقيا الجولة 30 — عدّاد الترويسة
 * يعرض المُرشَّح وحده أثناء بحث فارغ («0 مقطع» والمكتبة
 * ممتلئة) ونص بحث يُقتطع بجانب زر الفرز؛ وزر حفظ واتساب
 * يقول «الكل محفوظ» وهو مرشّح، وحفظ إعادة تسمية قائمة
 * باسم فارغ زر ميت، وبحث «إضافة من المكتبة» بلا مسح.
 * لقطات 822×1782 عربي RTL بخط 1.3، محروسة
 * بـ -Dscreenshots=true.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ar-rSY-w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Round31eTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @org.junit.Before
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

    @After
    fun restorePlaybackState() {
        @Suppress("UNCHECKED_CAST")
        fun flow(name: String) =
            PlaybackManager::class.java.getDeclaredField(name)
                .apply { isAccessible = true }
                .get(PlaybackManager) as MutableStateFlow<Any?>
        flow("_queue").value = emptyList<MediaItemData>()
        flow("_queueIndex").value = 0
        flow("_currentMediaItem").value = null
    }

    private fun setContent(
        content: @androidx.compose.runtime.Composable () -> Unit
    ) {
        composeRule.setContent {
            CompositionLocalProvider(
                LocalLayoutDirection provides LayoutDirection.Rtl,
                LocalDensity provides Density(
                    density = 2.0f, fontScale = 1.3f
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
        org.junit.Assume.assumeTrue(
            "screenshots gated",
            System.getProperty("screenshots") == "true"
        )
        setContent(content)
        val root = composeRule.activity.window.decorView
            .findViewById<android.view.View>(android.R.id.content)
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
        val composeView = find(root) ?: root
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

    private fun suffix() =
        System.getProperty("screenshotSuffix") ?: "after"

    private fun viewModel() = MediaPlayerViewModel(
        ApplicationProvider.getApplicationContext<Application>()
    )

    @Suppress("UNCHECKED_CAST")
    private fun seed(
        vm: MediaPlayerViewModel, field: String, value: Any
    ) {
        val f = MediaPlayerViewModel::class.java
            .getDeclaredField(field)
        f.isAccessible = true
        (f.get(vm) as MutableStateFlow<Any>).value = value
    }

    private fun audio(id: String, title: String) = MediaItemData(
        id = id,
        title = title,
        artistOrDesc = "سمير مصطفى",
        mediaUri = "content://media/external/audio/media/$id",
        artworkUri = "",
        durationMs = 1_800_000L,
        mediaType = MediaType.AUDIO,
        category = "General",
        isLocal = true,
        artist = "سمير مصطفى"
    )

    private fun video(id: String, title: String) = MediaItemData(
        id = id,
        title = title,
        artistOrDesc = "قناة الدروس",
        mediaUri = "content://media/external/video/media/$id",
        artworkUri = "",
        durationMs = 2_400_000L,
        mediaType = MediaType.VIDEO,
        category = "General",
        isLocal = true
    )

    private fun searchEmptyMusicVm(): MediaPlayerViewModel {
        val vm = viewModel()
        seed(
            vm, "_allAudios",
            listOf(
                audio("a1", "محاضرة في الصبر"),
                audio("a2", "محاضرة في الشكر")
            )
        )
        vm.setAudioSearchQuery("zzz-no-match")
        return vm
    }

    private fun searchEmptyVideosVm(): MediaPlayerViewModel {
        val vm = viewModel()
        seed(
            vm, "_allVideos",
            listOf(video("v1", "درس في التفسير"))
        )
        vm.setVideoSearchQuery("zzz-no-match")
        return vm
    }

    @Test
    fun screenshotListenSearchEmpty() {
        val vm = searchEmptyMusicVm()
        capture("round31e-listen-search-empty-${suffix()}") {
            MusicScreen(viewModel = vm)
        }
    }

    @Test
    fun screenshotPlaySearchEmpty() {
        val vm = searchEmptyVideosVm()
        capture("round31e-play-search-empty-${suffix()}") {
            VideosScreen(viewModel = vm)
        }
    }

    @Test
    fun screenshotListenPlaceholder() {
        val vm = viewModel()
        seed(
            vm, "_allAudios",
            listOf(audio("a1", "محاضرة في الصبر"))
        )
        capture("round31e-listen-placeholder-${suffix()}") {
            MusicScreen(viewModel = vm)
        }
    }

    // عدّاد الترويسة: ترشيح يخفي شيئاً يقول «من الكل»،
    // وبلا ترشيح أو بلا إخفاء النص القديم حرفياً.
    @Test
    fun headerCountTextIsHonestWhenFiltered() {
        assertEquals(
            "0 من 2 مقطع صوتي",
            libraryHeaderCountText(0, 2, "مقطع صوتي", true)
        )
        assertEquals(
            "1 من 5 فيديو",
            libraryHeaderCountText(1, 5, "فيديو", true)
        )
        assertEquals(
            "2 مقطع صوتي",
            libraryHeaderCountText(2, 2, "مقطع صوتي", true)
        )
        assertEquals(
            "0 مقطع صوتي",
            libraryHeaderCountText(0, 0, "مقطع صوتي", false)
        )
        assertEquals(
            "3 فيديو",
            libraryHeaderCountText(3, 3, "فيديو", false)
        )
    }

    // بحث فارغ والمكتبة ممتلئة: الترويسة «0 من 2» لا «0».
    @Test
    fun musicHeaderShowsFilteredOfTotal() {
        val vm = searchEmptyMusicVm()
        setContent { MusicScreen(viewModel = vm) }
        composeRule.onNodeWithText("0 من 2 مقطع صوتي")
            .assertIsDisplayed()
    }

    @Test
    fun videosHeaderShowsFilteredOfTotal() {
        val vm = searchEmptyVideosVm()
        setContent { VideosScreen(viewModel = vm) }
        composeRule.onNodeWithText("0 من 1 فيديو")
            .assertIsDisplayed()
    }

    // نص البحث التوضيحي قصير لا يُقتطع بجانب الفرز.
    @Test
    fun searchPlaceholdersAreShort() {
        val vm = viewModel()
        seed(
            vm, "_allAudios",
            listOf(audio("a1", "محاضرة في الصبر"))
        )
        setContent { MusicScreen(viewModel = vm) }
        // حقل البحث صار يُفتح بزر البحث في الشريط
        // العلوي، ونصه التوضيحي الجديد المقصود
        // «ابحث في الصوتيات…» قصير لا يُقتطع.
        composeRule.onNodeWithTag("music_search_toggle")
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("ابحث في الصوتيات…")
            .assertIsDisplayed()
        composeRule.onNodeWithText(
            "ابحث في المقاطع الصوتية..."
        ).assertDoesNotExist()
    }

    // زر حفظ واتساب: لا «الكل محفوظ» والترشيح يخفي
    // غير المحفوظ أو لا معروضة أصلاً.
    @Test
    fun whatsAppSaveAllLabelIsHonest() {
        assertEquals(
            "لا حالات معروضة",
            whatsAppSaveAllLabel(0, 0, filtered = true)
        )
        assertEquals(
            "المعروضة محفوظة",
            whatsAppSaveAllLabel(3, 0, filtered = true)
        )
        assertEquals(
            "الكل محفوظ",
            whatsAppSaveAllLabel(3, 0, filtered = false)
        )
        assertEquals(
            "حفظ المعروضة (2)",
            whatsAppSaveAllLabel(3, 2, filtered = true)
        )
        assertEquals(
            "حفظ كل الحالات (2)",
            whatsAppSaveAllLabel(3, 2, filtered = false)
        )
    }

    // إعادة تسمية باسم فارغ: الحفظ معطَّل لا ميت.
    // (حوار AlertDialog بحقل نص لا يهدأ تحت
    // Robolectric — AppNotIdle — فالدرز النقي هنا،
    // وتوصيل enabled به سطر واحد مراجَع.)
    @Test
    fun renamePlaylistConfirmDisabledWhenBlank() {
        assertTrue(renamePlaylistConfirmEnabled("قائمتي"))
        assertTrue(!renamePlaylistConfirmEnabled(""))
        assertTrue(!renamePlaylistConfirmEnabled("   "))
    }

    // بحث «إضافة من المكتبة» بلا نتائج: زر مسح صريح
    // يعيد المقاطع، وزر مسح في الحقل نفسه.
    @Test
    fun addFromLibrarySearchEmptyOffersClear() {
        setContent {
            AddFromLibrarySheet(
                availableItems = listOf(
                    audio("a1", "محاضرة في الصبر")
                ),
                onDismiss = {},
                onConfirm = {}
            )
        }
        composeRule.onNodeWithText("محاضرة في الصبر")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("add_from_library_search")
            .performTextInput("zzz-no-match")
        // الفلترة على Dispatchers.Default (خيط خلفي حقيقي):
        // waitForIdle لا ينتظرها، فانتظر ظهور حالة الفراغ
        // نفسها بمهلة — كان سباقاً يفشل أحياناً في CI.
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule
                .onAllNodesWithText("لا نتائج مطابقة لبحثك")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.onNodeWithText("لا نتائج مطابقة لبحثك")
            .assertIsDisplayed()
        val clear = composeRule
            .onNodeWithTag("add_from_library_empty_clear")
            .fetchSemanticsNode()
        assertTrue(
            "clear height ${clear.size.height / 2.0f}dp < 48dp",
            clear.size.height / 2.0f >= 47.5f
        )
        composeRule.onNodeWithTag("add_from_library_empty_clear")
            .performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule
                .onAllNodesWithText("محاضرة في الصبر")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.onNodeWithText("محاضرة في الصبر")
            .assertIsDisplayed()
    }
}
