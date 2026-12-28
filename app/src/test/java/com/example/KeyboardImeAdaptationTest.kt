package com.example

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.example.ui.components.ImeWindowTracker
import com.example.ui.components.adaptiveBottomReservePx
import com.example.ui.components.adaptiveImeBottomPadding
import com.example.ui.theme.MyApplicationTheme
import java.io.File
import java.io.FileOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * تأقلم خانة الكتابة مع ارتفاع الكيبورد (طلب علي
 * 2026-12-27). وحدة: حساب الحجز السفلي في كل أوضاع النظام.
 * تخطيط/لقطات: هيكل يحاكي جذر Scaffold (محتوى + خانة كتابة
 * سفلية + شريط سفلي + كيبورد مرسوم بارتفاعات مختلفة) ويقيس
 * موضع خانة الكتابة فعلياً — لا فجوة فوق الكيبورد.
 * اللقطات تُكتب فقط مع -Dscreenshots=true كما في ScreenshotTest.
 */
class KeyboardImeReserveUnitTest {

    private val bottomBar = 150

    @Test
    fun closedKeyboardReservesBottomBarOnly() {
        assertEquals(bottomBar, adaptiveBottomReservePx(0, bottomBar, 0, 0))
    }

    @Test
    fun openKeyboardReservesItsExactHeight() {
        // كيبورد عادي/إيموجي أطول/صوتي أقصر: الحجز = الارتفاع
        // الفعلي، فتجلس خانة الكتابة فوق الكيبورد مباشرة.
        assertEquals(300, adaptiveBottomReservePx(300, bottomBar, 0, 0))
        assertEquals(380, adaptiveBottomReservePx(380, bottomBar, 0, 0))
        assertEquals(180, adaptiveBottomReservePx(180, bottomBar, 0, 0))
    }

    @Test
    fun keyboardShorterThanBottomBarDoesNotJumpDown() {
        assertEquals(bottomBar, adaptiveBottomReservePx(100, bottomBar, 0, 0))
        // أثناء حركة الفتح: الحجز ثابت حتى يتجاوز الكيبورد
        // الشريط السفلي ثم يصعد معه — بلا قفزة.
        val duringOpen = listOf(0, 40, 90, 150, 210, 300)
            .map { adaptiveBottomReservePx(it, bottomBar, 0, 0) }
        assertEquals(listOf(150, 150, 150, 150, 210, 300), duringOpen)
    }

    @Test
    fun systemResizeIsNotCountedTwice() {
        // النظام صغّر النافذة بمقدار الكيبورد: لا حجز إضافي
        // فوق الشريط السفلي الظاهر فوق الكيبورد.
        assertEquals(bottomBar, adaptiveBottomReservePx(300, bottomBar, 300, 0))
        // انكماش جزئي (شريط نظام يبقى): يُطرح ما طُبّق فقط.
        assertEquals(220, adaptiveBottomReservePx(300, bottomBar, 80, 0))
    }

    @Test
    fun systemPanIsNotCountedTwice() {
        assertEquals(bottomBar, adaptiveBottomReservePx(300, bottomBar, 0, 300))
    }

    @Test
    fun systemAppliedNeverExceedsKeyboard() {
        assertEquals(bottomBar, adaptiveBottomReservePx(200, bottomBar, 500, 500))
        assertEquals(0, adaptiveBottomReservePx(-10, -5, -1, -1))
    }

    @Test
    fun trackerMeasuresShrinkAndPanFromBaseline() {
        val tracker = ImeWindowTracker()
        tracker.onRootPositioned(heightPx = 2400, topOnScreenPx = 0)
        assertEquals(0, tracker.windowShrinkPx)
        assertEquals(0, tracker.windowPanPx)
        // فتح الكيبورد مع تغيير حجم النافذة بمقداره.
        tracker.onRootPositioned(heightPx = 1500, topOnScreenPx = 0)
        assertEquals(900, tracker.windowShrinkPx)
        // إغلاقه: عودة للأساس بلا أثر باقٍ.
        tracker.onRootPositioned(heightPx = 2400, topOnScreenPx = 0)
        assertEquals(0, tracker.windowShrinkPx)
        // إزاحة pan بدل الانكماش.
        tracker.onRootPositioned(heightPx = 2400, topOnScreenPx = -900)
        assertEquals(900, tracker.windowPanPx)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ar-rSY-w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KeyboardImeLayoutTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val screenHeightDp = 891f
    private val bottomBarDp = 150

    /**
     * هيكل جذر Scaffold: محتوى بحجز سفلي متأقلم (نفس حساب
     * الإنتاج وقراءته في مرحلة التخطيط) فيه خانة كتابة
     * سفلية، وخلفه شريط سفلي وكيبورد مرسوم بارتفاع معطى.
     * [windowHeightDp] أقل من الشاشة يحاكي انكماش النافذة.
     */
    @Composable
    private fun Harness(
        imeDp: Int,
        windowHeightDp: Int = screenHeightDp.toInt(),
        shrinkDp: Int = 0,
        panDp: Int = 0
    ) {
        val tracker = androidx.compose.runtime.remember {
            ImeWindowTracker().also {
                // عامل كبير حتى يتجاوز الانكماش/الإزاحة
                // المحاكاة أي كثافة شاشة في الاختبار.
                it.onRootPositioned(100_000, 0)
                it.onRootPositioned(
                    100_000 - shrinkDp * 10, -panDp * 10
                )
            }
        }
        MyApplicationTheme(darkTheme = true) {
          Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(windowHeightDp.dp)
                    .background(Color(0xFF111826))
            ) {
                // الشريط السفلي (مشغّل مصغّر + تنقّل) خلف الكيبورد.
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(bottomBarDp.dp)
                        .background(Color(0xFF1D2A3D))
                ) { Text("الشريط السفلي") }
                // الكيبورد المرسوم بارتفاعه الفعلي.
                if (imeDp > 0) {
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(imeDp.dp)
                            .background(Color(0xFF000000))
                            .testTag("fake_keyboard")
                    ) { Text("كيبورد ${imeDp}dp", color = Color.White) }
                }
                Column(
                    Modifier
                        .fillMaxSize()
                        .adaptiveImeBottomPadding(
                            imeBottomPx = { (imeDp * density).toInt() },
                            bottomBarHeightPx = {
                                (bottomBarDp * density).toInt()
                            },
                            tracker = tracker
                        )
                ) {
                    Spacer(Modifier.weight(1f))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(60.dp)
                            .background(Color(0xFF14313F))
                            .testTag("composer")
                    ) { Text("اكتب أمراً لتنظيم مكتبتك…") }
                }
            }
          }
        }
    }

    private fun composerBottomDp(): Float =
        composeRule.onNodeWithTag("composer").getBoundsInRoot().bottom.value

    private fun assertComposerBottom(expectedDp: Float, label: String) {
        composeRule.waitForIdle()
        val actual = composerBottomDp()
        assertTrue(
            "$label: composer bottom=$actual expected=$expectedDp",
            kotlin.math.abs(actual - expectedDp) <= 1.5f
        )
        captureIfRequested(label)
    }

    private fun captureIfRequested(name: String) {
        if (System.getProperty("screenshots") != "true") return
        val decor = composeRule.activity.window.decorView
        val bitmap = android.graphics.Bitmap.createBitmap(
            maxOf(1, decor.width), maxOf(1, decor.height),
            android.graphics.Bitmap.Config.ARGB_8888
        )
        decor.draw(android.graphics.Canvas(bitmap))
        val outDir = File("screenshots-out").apply { mkdirs() }
        FileOutputStream(File(outDir, "keyboard-$name.png")).use { out ->
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
        }
    }

    @Test
    fun closedKeyboardComposerSitsAboveBottomBar() {
        composeRule.setContent { Harness(imeDp = 0) }
        assertComposerBottom(screenHeightDp - bottomBarDp, "closed")
    }

    @Test
    fun openKeyboardComposerTouchesKeyboardTopNoGap() {
        composeRule.setContent { Harness(imeDp = 300) }
        // أسفل خانة الكتابة = أعلى الكيبورد تماماً: فجوة صفر.
        assertComposerBottom(screenHeightDp - 300, "open-300")
    }

    @Test
    fun tallerEmojiKeyboardComposerFollowsHeight() {
        composeRule.setContent { Harness(imeDp = 380) }
        assertComposerBottom(screenHeightDp - 380, "emoji-380")
    }

    @Test
    fun shorterVoiceKeyboardComposerFollowsHeight() {
        composeRule.setContent { Harness(imeDp = 180) }
        assertComposerBottom(screenHeightDp - 180, "voice-180")
    }

    @Test
    fun resizedWindowDoesNotDoubleCountKeyboard() {
        // النافذة انكمشت 300dp بفعل النظام: خانة الكتابة فوق
        // الشريط السفلي الظاهر فوق الكيبورد، بلا فجوة إضافية
        // تساوي ارتفاع الكيبورد كما في لقطة علي.
        composeRule.setContent {
            Harness(
                imeDp = 300,
                windowHeightDp = screenHeightDp.toInt() - 300,
                shrinkDp = 300
            )
        }
        assertComposerBottom(
            screenHeightDp - 300 - bottomBarDp, "resized-300"
        )
    }
}
