package com.example

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.media.DownloadItem
import com.example.media.DownloadStatus
import com.example.media.MediaPlayerViewModel
import com.example.media.MediaType
import com.example.media.TrackVoiceprint
import com.example.ui.components.UPDATE_CHECK_FAILED_TEXT
import com.example.ui.screens.DownloadCard
import com.example.ui.screens.formatSize
import com.example.ui.screens.unclassifiedHeaderText
import com.example.ui.screens.voiceprintSectionText
import com.example.ui.theme.HighlightContainerAlpha
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * الجولة 32 (حزمة E): بطاقة تحميل بانتظار الشبكة كانت
 * تقول «بانتظار الاتصال بالإنترنت» مرتين (تحت الاسم وفي
 * سطر الحالة)، وقسم بصمات الصوت بسجلات فشل فقط كان
 * يقول «لا بصمات بعد» ويخفي زر الحذف فلا طريق لمسحها.
 * لقطات 822×1782 عربي RTL بخط 1.3، محروسة
 * بـ -Dscreenshots=true.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ar-rSY-w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Round32eTest {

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
        prepare: () -> Unit = {},
        content: @androidx.compose.runtime.Composable () -> Unit
    ) {
        org.junit.Assume.assumeTrue(
            "screenshots gated",
            System.getProperty("screenshots") == "true"
        )
        setContent(content)
        prepare()
        composeRule.waitForIdle()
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

    private fun waitingDownload() = DownloadItem(
        id = "d1",
        url = "https://example.com/lecture",
        fileName = "محاضرة في الصبر.mp3",
        status = DownloadStatus.QUEUED,
        mediaType = MediaType.AUDIO
    )

    @androidx.compose.runtime.Composable
    private fun WaitingCard() {
        Column(Modifier.padding(16.dp)) {
            DownloadCard(
                download = waitingDownload(),
                onPause = {},
                onResume = {},
                onPlay = {},
                onShare = {},
                onDelete = {},
                isWaitingForNetwork = true
            )
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun failedVoiceprintsVm(): MediaPlayerViewModel {
        val vm = MediaPlayerViewModel(
            ApplicationProvider.getApplicationContext<Application>()
        )
        fun seed(field: String, value: Any) {
            val f = MediaPlayerViewModel::class.java
                .getDeclaredField(field)
            f.isAccessible = true
            (f.get(vm) as MutableStateFlow<Any>).value = value
        }
        seed(
            "_voiceprints",
            mapOf(
                "a" to TrackVoiceprint(
                    trackKey = "a",
                    embedding = null,
                    failureReason = "تعذّر فكّ الصوت"
                ),
                "b" to TrackVoiceprint(
                    trackKey = "b",
                    embedding = null,
                    failureReason = "تعذّر فكّ الصوت"
                )
            )
        )
        seed("_voiceprintEngineAvailable", true)
        return vm
    }

    @Test
    fun screenshotDownloadWaiting() {
        capture("round32e-download-waiting-${suffix()}") {
            WaitingCard()
        }
    }

    @Test
    fun screenshotSettingsVoiceprintFailed() {
        val vm = failedVoiceprintsVm()
        capture(
            "round32e-settings-voiceprint-failed-${suffix()}",
            prepare = {
                composeRule.onNodeWithTag("voiceprint_section")
                    .performScrollTo()
            }
        ) {
            SettingsScreen(viewModel = vm)
        }
    }

    // «بانتظار الاتصال» مرة واحدة لا مرتين.
    @Test
    fun waitingForNetworkSaidOnce() {
        setContent { WaitingCard() }
        assertEquals(
            1,
            composeRule
                .onAllNodesWithText("بانتظار الاتصال بالإنترنت")
                .fetchSemanticsNodes().size
        )
    }

    // سجلات فشل فقط: النص يقولها وزر الحذف ظاهر لمسحها.
    @Test
    fun voiceprintFailedOnlyIsHonestAndDeletable() {
        val vm = failedVoiceprintsVm()
        setContent { SettingsScreen(viewModel = vm) }
        composeRule.onNodeWithTag("voiceprint_section")
            .performScrollTo()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(
            "لا بصمات صوت ناجحة بعد — 2 محاولة فشلت " +
                "(تعذّر فكّ الصوت ونحوه). امسح مكتبتك من قسم " +
                "«مجلد الشخص» لإعادة المحاولة، أو احذف " +
                "سجلات الفشل من هنا.",
            substring = false
        ).assertIsDisplayed()
        val delete = composeRule
            .onNodeWithTag("delete_voiceprints_button")
            .fetchSemanticsNode()
        assertTrue(
            "delete height ${delete.size.height / 2.0f}dp < 48dp",
            delete.size.height / 2.0f >= 47.5f
        )
    }

    // نص البصمات: فشل فقط، ناجح مع فشل، وباقي الحالات
    // كما كانت حرفياً.
    @Test
    fun voiceprintSectionTextIsHonest() {
        assertTrue(
            voiceprintSectionText(0, 2, true)
                .startsWith("لا بصمات صوت ناجحة بعد — 2 محاولة فشلت")
        )
        assertTrue(
            voiceprintSectionText(5, 3, true)
                .contains("و3 محاولة فشلت لا تدخل الفرز")
        )
        assertTrue(
            voiceprintSectionText(5, 0, true)
                .startsWith("5 بصمة صوت محفوظة")
        )
        assertTrue(
            voiceprintSectionText(0, 0, true)
                .startsWith("لا بصمات صوت بعد")
        )
        assertTrue(
            voiceprintSectionText(null, 0, true)
                .contains("تُحسب على جهازك فقط")
        )
        assertTrue(
            voiceprintSectionText(0, 4, false)
                .contains("غير متاح على هذا الجهاز")
        )
    }

    // رأس «غير مصنّف» لا يدّعي سبباً واحداً لكل المقاطع.
    @Test
    fun unclassifiedHeaderDoesNotClaimOneReason() {
        val text = unclassifiedHeaderText(7)
        assertTrue(text.startsWith("7 مقطعاً بلا ألبوم مؤكد"))
        assertTrue(!text.contains("لم يقترب صوته"))
    }

    // فشل التحقق من التحديث لا يلوم اتصال المستخدم وحده.
    @Test
    fun updateCheckFailedTextIsHonest() {
        assertTrue(UPDATE_CHECK_FAILED_TEXT.contains("أو الخادم"))
        assertTrue(
            !UPDATE_CHECK_FAILED_TEXT.contains("تحقق من اتصالك")
        )
    }

    // تباين بطاقة التمييز (زجاج ملون حيوي 2026-12-23):
    // حاوية التمييز الفعلية بألفا الثابت مركّبة فوق أسطح
    // البطاقات الفعلية — النصان الأساسي والثانوي فوق AA.
    @Test
    fun highlightContainerContrastPassesAa() {
        fun contrast(a: androidx.compose.ui.graphics.Color,
                     b: androidx.compose.ui.graphics.Color): Double {
            val la = a.luminance().toDouble()
            val lb = b.luminance().toDouble()
            return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
        }
        val highlight = com.example.ui.theme.PrimaryContainer
            .copy(alpha = HighlightContainerAlpha)
        for (base in listOf(
            com.example.ui.theme.SurfaceContainer,
            com.example.ui.theme.SurfaceContainerHigh
        )) {
            val bg = highlight.compositeOver(base)
            assertTrue(
                "secondary on $base",
                contrast(
                    com.example.ui.theme.OnSurfaceSecondary, bg
                ) >= 4.5
            )
            assertTrue(
                "primary text on $base",
                contrast(
                    com.example.ui.theme.OnSurfacePrimary, bg
                ) >= 4.5
            )
        }
    }

    // الحجم معزول ثنائي الاتجاه فلا يُعرض «B 0».
    @Test
    fun formatSizeIsBidiIsolated() {
        assertEquals("\u20660 B\u2069", formatSize(0))
        assertEquals(
            "\u20661.50 MB\u2069",
            formatSize(1_572_864)
        )
    }
}
