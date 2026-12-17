package com.example

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import com.example.media.ArtistNameSource
import com.example.media.MediaItemData
import com.example.media.MediaPlayerViewModel
import com.example.media.MediaType
import com.example.media.PersonFolderConfidence
import com.example.media.PersonFolderGroup
import com.example.media.PersonFolderResult
import com.example.ui.screens.PersonFolderScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.WhatsAppStatusScreen
import com.example.ui.theme.MyApplicationTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * الجولة 34 (حزمة أ) — انهيارات فيجيتا على Revyl
 * (Pixel 7 أندرويد 14، مكتبة شبه فارغة) في v1.0.68:
 * الإعدادات تنهار خلال ثوانٍ قبل التمرير، «مجلد
 * الشخص» يظهر «غير معروف» لحظياً ثم خروج، «حالات
 * واتساب» تنهار بعد «جارٍ قراءة الحالات المشاهدة…»،
 * وانهيار عند اكتمال التحميل بمؤشر 0% و0B.
 * هذه الاختبارات تعرض الشاشات الثلاث بمكتبة
 * فارغة/بيانات قليلة كما على جهاز التجربة.
 */
@RunWith(RobolectricTestRunner::class)
// sdk 35 هو المتاح في ذاكرة Robolectric المحلية؛
// الشاشات نفسها على أندرويد 14 جهاز التجربة.
@Config(sdk = [35], qualifiers = "ar-rSY-w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Round34aTest {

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
                LocalLayoutDirection provides LayoutDirection.Rtl
            ) {
                MyApplicationTheme {
                    Box(Modifier.fillMaxSize()) { content() }
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun viewModel(): MediaPlayerViewModel =
        MediaPlayerViewModel(
            ApplicationProvider.getApplicationContext<Application>()
        )

    // إعدادات بمكتبة فارغة: تُفتح ويُمرَّر فيها لآخرها.
    @Test
    fun settingsEmptyLibraryOpensAndScrolls() {
        val vm = viewModel()
        setContent { SettingsScreen(viewModel = vm) }
        composeRule.onNodeWithText("الإعدادات").assertIsDisplayed()
        composeRule.onNodeWithTag("voiceprint_section")
            .performScrollTo()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("our_apps_button")
            .performScrollTo()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("our_apps_button")
            .assertIsDisplayed()
    }

    // مجلد شخص فارغ تماماً.
    @Test
    fun personFolderEmptyLibraryRenders() {
        setContent {
            PersonFolderScreen(
                result = PersonFolderResult(emptyList(), emptyList()),
                currentPlayingItem = null,
                isPlaying = false,
                onPlayTrack = { _, _, _ -> },
                onShufflePlay = {},
                onToggleFavorite = {},
                onShare = {},
                onAcceptSuggestion = {},
                onMergeGroup = { _, _ -> },
                onMoveTrackToPerson = { _, _ -> },
                modifier = Modifier.fillMaxSize()
            )
        }
        composeRule.onNodeWithText("لا توجد مقاطع بعد")
            .assertIsDisplayed()
    }

    // مجموعة «غير معروف» واحدة بمقطع واحد كما ظهرت
    // لحظياً قبل الخروج على جهاز التجربة.
    @Test
    fun personFolderUnknownGroupRenders() {
        val track = MediaItemData(
            id = "t1",
            title = "مقطع",
            artistOrDesc = "",
            mediaUri = "content://media/external/audio/media/1",
            artworkUri = "",
            mediaType = MediaType.AUDIO
        )
        val group = PersonFolderGroup(
            key = "",
            name = "",
            channelName = "",
            tracks = listOf(track),
            signals = emptySet(),
            confidence = PersonFolderConfidence.UNKNOWN,
            nameSource = ArtistNameSource.UNKNOWN,
            mediaType = MediaType.AUDIO
        )
        setContent {
            PersonFolderScreen(
                result = PersonFolderResult(listOf(group), emptyList()),
                currentPlayingItem = null,
                isPlaying = false,
                onPlayTrack = { _, _, _ -> },
                onShufflePlay = {},
                onToggleFavorite = {},
                onShare = {},
                onAcceptSuggestion = {},
                onMergeGroup = { _, _ -> },
                onMoveTrackToPerson = { _, _ -> },
                modifier = Modifier.fillMaxSize()
            )
        }
        composeRule.onNodeWithTag("person_folder_intro")
            .assertIsDisplayed()
    }

    // حالات واتساب بلا منح وبلا حالات: قراءة ثم حالة
    // صادقة (لا منح/فارغ) بلا خروج.
    @Test
    fun whatsAppStatusEmptyRenders() {
        val vm = viewModel()
        setContent {
            WhatsAppStatusScreen(viewModel = vm, onBack = {})
        }
        composeRule.onNodeWithText("حالات واتساب")
            .assertIsDisplayed()
        // القراءة الخلفية تنتهي لحالة صادقة لا انهيار.
        composeRule.waitUntil(timeoutMillis = 10_000) {
            vm.whatsAppStatusState.value !is
                com.example.media.WhatsAppStatusState.Loading &&
                vm.whatsAppStatusState.value !is
                com.example.media.WhatsAppStatusState.Idle
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("حالات واتساب")
            .assertIsDisplayed()
    }

    // فحص محرك البصمة بمعمارية الجهاز الأولى وحدها
    // بلا تحميل مكتبة أصلية عند فتح الشاشات.
    @Test
    fun voiceprintNativeSupportedByPrimaryAbiOnly() {
        org.junit.Assert.assertTrue(
            com.example.media.voiceprintNativeSupported("arm64-v8a")
        )
        org.junit.Assert.assertTrue(
            com.example.media.voiceprintNativeSupported("armeabi-v7a")
        )
        // جهاز x86_64 بترجمة ARM: لا تحميل أبداً.
        org.junit.Assert.assertFalse(
            com.example.media.voiceprintNativeSupported("x86_64")
        )
        org.junit.Assert.assertFalse(
            com.example.media.voiceprintNativeSupported("x86")
        )
        org.junit.Assert.assertFalse(
            com.example.media.voiceprintNativeSupported(null)
        )
        org.junit.Assert.assertFalse(
            com.example.media.voiceprintNativeSupported("")
        )
    }

    // مهمة خلفية ترمي Error تُحتوى فشلاً ولا تسقط
    // العملية (قراءة واتساب/بصمات أغلفة/معالجة).
    @Test
    fun backgroundTaskErrorIsContained() {
        val app =
            ApplicationProvider.getApplicationContext<Application>()
        val job = com.example.media.BackgroundTasks.launch(
            context = app,
            id = "round34a_error_probe",
            title = "فحص"
        ) { throw AssertionError("probe") }
        kotlinx.coroutines.runBlocking {
            kotlinx.coroutines.withTimeout(10_000) { job.join() }
        }
        org.junit.Assert.assertTrue(job.isCompleted)
        org.junit.Assert.assertTrue(
            com.example.media.BackgroundTasks.tasks.value
                .none { it.id == "round34a_error_probe" }
        )
    }

    // مؤشر التحميل صادق: HLS نسبة بلا حجم كلي
    // تُقال مع البايتات، وchunked بايتات بلا 0%.
    @Test
    fun downloadProgressTextIsHonest() {
        fun item(
            progress: Float,
            bytes: Long,
            total: Long,
            status: com.example.media.DownloadStatus =
                com.example.media.DownloadStatus.DOWNLOADING
        ) = com.example.media.DownloadItem(
            id = "d1",
            url = "https://example.com/a.mp4",
            fileName = "a.mp4",
            progress = progress,
            bytesDownloaded = bytes,
            totalBytes = total,
            status = status
        )
        val hls = com.example.ui.screens
            .downloadCardProgressText(item(0.5f, 5_242_880L, -1L))
        org.junit.Assert.assertTrue(hls, hls.startsWith("50%"))
        org.junit.Assert.assertTrue(hls, hls.contains("5.00 MB"))
        val chunked = com.example.ui.screens
            .downloadCardProgressText(item(0f, 5_242_880L, -1L))
        org.junit.Assert.assertTrue(
            chunked, chunked.contains("5.00 MB")
        )
        org.junit.Assert.assertFalse(chunked, chunked.contains("%"))
        org.junit.Assert.assertEquals(
            "25%",
            com.example.ui.screens.downloadCardProgressText(
                item(0.25f, 1024L, 4096L)
            )
        )
        org.junit.Assert.assertEquals(
            "100%",
            com.example.ui.screens.downloadCardProgressText(
                item(
                    1f, 4096L, -1L,
                    com.example.media.DownloadStatus.COMPLETED
                )
            )
        )
    }

    // بطاقة تحميل HLS جارٍ: النسبة والبايتات
    // ظاهرتان معاً لا 0% و0B.
    @Test
    fun downloadCardHlsProgressRenders() {
        val download = com.example.media.DownloadItem(
            id = "hls1",
            url = "https://example.com/a.m3u8",
            fileName = "a.mp4",
            progress = 0.5f,
            bytesDownloaded = 5_242_880L,
            totalBytes = -1L,
            status = com.example.media.DownloadStatus.DOWNLOADING
        )
        setContent {
            com.example.ui.screens.DownloadCard(
                download = download,
                onPause = {},
                onResume = {},
                onPlay = {},
                onShare = {},
                onDelete = {}
            )
        }
        composeRule.onNodeWithText("50%", substring = true)
            .assertIsDisplayed()
    }
}
