package com.example

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import com.example.media.MediaPlayerViewModel
import com.example.ui.components.UpdateAvailableCard
import com.example.ui.components.shouldShowUpdateDismiss
import com.example.util.UpdateDownloader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.util.UpdateChecker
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
 * الجولة 26 (حزمة E): واجهة/إعدادات/تحديث داخلي.
 * لقطات قبل/بعد محروسة بـ -Dscreenshots=true.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ar-rSY-w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Round26eTest {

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
    }

    private fun capture(
        name: String,
        content: @androidx.compose.runtime.Composable () -> Unit
    ) {
        assumeTrue(
            "screenshots gated",
            System.getProperty("screenshots") == "true"
        )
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

    @Test
    fun screenshotUpdateCard() {
        val suffix =
            System.getProperty("screenshotSuffix") ?: "after"
        capture("round26e-update-card-$suffix") {
            UpdateAvailableCard(
                update = UpdateChecker.UpdateInfo(
                    version = "1.0.59",
                    tag = "v1.0.59",
                    apkUrl = "https://example.invalid/app.apk",
                    body = "تحسينات عامة وإصلاحات"
                ),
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
        capture("round26e-settings-$suffix") {
            SettingsScreen(viewModel = vm)
        }
    }

    // الجولة 26 (حزمة E): «لا تذكرني اليوم» لا يقطع
    // طريق تثبيت إصدار اختاره المستخدم فعلاً.
    @Test
    fun dismissHiddenWhileDownloadingOrReadyForThisVersion() {
        assertFalse(
            shouldShowUpdateDismiss(
                UpdateDownloader.State.Downloading(1L, 10L, "1.0.59"),
                "1.0.59"
            )
        )
        assertFalse(
            shouldShowUpdateDismiss(
                UpdateDownloader.State.ReadyToInstall(
                    File("x.apk"), "1.0.59"
                ),
                "1.0.59"
            )
        )
    }

    @Test
    fun dismissShownWhenIdleFailedOrOtherVersion() {
        assertTrue(
            shouldShowUpdateDismiss(
                UpdateDownloader.State.Idle, "1.0.59"
            )
        )
        assertTrue(
            shouldShowUpdateDismiss(
                UpdateDownloader.State.Failed("فشل", "1.0.59"),
                "1.0.59"
            )
        )
        assertTrue(
            shouldShowUpdateDismiss(
                UpdateDownloader.State.Downloading(1L, 10L, "1.0.58"),
                "1.0.59"
            )
        )
    }

    // حالات الفشل الصريحة تبدأ نظيفة، وإخفاء ملخص
    // النسخ الاحتياطي لا يخترع نتيجة.
    @Test
    fun honestFailureStatesStartClean() {
        val vm = MediaPlayerViewModel(
            ApplicationProvider.getApplicationContext<Application>()
        )
        assertFalse(vm.artworkCacheClearFailed.value)
        assertFalse(vm.voiceprintDeleteFailed.value)
        assertNull(vm.artworkCacheClearedCount.value)
        vm.clearBackupResultText()
        assertNull(vm.backupResultText.value)
        assertEquals(false, vm.backupBusy.value)
    }
}
