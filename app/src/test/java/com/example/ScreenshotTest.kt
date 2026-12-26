package com.example

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import com.example.media.MediaPlayerViewModel
import com.example.ui.screens.DownloaderScreen
import com.example.ui.screens.MusicScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.VideosScreen
import com.example.ui.screens.WhatsAppStatusScreen
import com.example.ui.theme.MyApplicationTheme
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
 * أداة لقطات الشاشات (أعيدت الجولة 2): Robolectric برسوم
 * أصلية، عربي RTL، خط 1.3 — بلا محاكي. لا تعمل في
 * الاختبارات العادية؛ تُفعَّل بـ -Dscreenshots=true وتكتب
 * PNG في مجلد screenshots-out بجانب المشروع.
 * حدود صادقة: بلا أشرطة نظام ولا حركة، وبيانات فارغة.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ar-rSY-w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenshotTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @org.junit.Before
    fun stubPlaybackServiceBind() {
        // MediaController يربط PlaybackService عند إنشاء
        // ViewModel؛ Robolectric يعيد مكوّناً فارغاً فينهار.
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
        interact: () -> Unit = {},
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
                // داكن صراحة مع خلفية Aurora كما في
                // الإنتاج (MainActivity) — الافتراضي تحت
                // Robolectric فاتح فلا يمثل هاتف علي.
                MyApplicationTheme(darkTheme = true) {
                    com.example.ui.components.GeometricBackground(
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Box(Modifier.fillMaxSize()) { content() }
                    }
                }
            }
        }
        composeRule.waitForIdle()
        interact()
        composeRule.waitForIdle()
        // الجولة 17 (حزمة C): الحوارات والأوراق السفلية
        // تعيش في نافذة منفصلة عن نافذة النشاط، فكانت
        // لقطاتها فارغة. إن وُجد حوار ظاهر نرسم نافذته
        // هو، بعد تقدّم ساعة الرسوم لإنهاء حركة الورقة.
        val dialogView = org.robolectric.shadows.ShadowDialog
            .getLatestDialog()
            ?.takeIf { it.isShowing }
            ?.window?.decorView
        if (dialogView != null) {
            composeRule.mainClock.advanceTimeBy(1000)
            composeRule.waitForIdle()
        }
        // التقاط النافذة لا يعمل تحت Robolectric؛ نرسم
        // AndroidComposeView يدوياً على Canvas.
        val activity = composeRule.activity
        val composeView = activity.window.decorView
            .findViewById<android.view.View>(android.R.id.content)
            .let { root ->
                fun find(v: android.view.View): android.view.View? {
                    if (v.javaClass.name.contains("AndroidComposeView")) return v
                    if (v is android.view.ViewGroup) {
                        for (i in 0 until v.childCount) {
                            find(v.getChildAt(i))?.let { return it }
                        }
                    }
                    return null
                }
                find(root) ?: root
            }
        val captureView = dialogView
            ?.takeIf { it.width > 0 && it.height > 0 }
            ?: composeView
        val width = maxOf(1, captureView.width)
        val height = maxOf(1, captureView.height)
        val bitmap = android.graphics.Bitmap.createBitmap(
            width, height, android.graphics.Bitmap.Config.ARGB_8888
        )
        captureView.draw(android.graphics.Canvas(bitmap))
        val outDir = File("screenshots-out").apply { mkdirs() }
        FileOutputStream(File(outDir, "$name.png")).use { out ->
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
        }
    }

    private fun viewModel(): MediaPlayerViewModel =
        MediaPlayerViewModel(ApplicationProvider.getApplicationContext<Application>())

    @Test
    fun downloadScreen() {
        val vm = viewModel()
        capture("download") { DownloaderScreen(viewModel = vm) }
    }

    @Test
    fun listenScreen() {
        val vm = viewModel()
        capture("listen") { MusicScreen(viewModel = vm) }
    }

    @Test
    fun playScreen() {
        val vm = viewModel()
        capture("play") { VideosScreen(viewModel = vm) }
    }

    @Test
    fun settingsScreen() {
        val vm = viewModel()
        capture("settings") { SettingsScreen(viewModel = vm) }
    }

    // الجولة 24 (حزمة E): قسم النسخ الاحتياطي أسفل
    // الإعدادات — لقطة بعد تمريرين للتحقق من أزراره
    // ووصفه وأهداف لمسه.
    @Test
    fun settingsBackupSection() {
        val vm = viewModel()
        capture(
            "settings-backup",
            interact = {
                // تمريرة واحدة: قسم النسخ في منتصف الشاشة،
                // تمريرتان تتجاوزانه لإعدادات التشغيل.
                val node = composeRule.onAllNodes(
                    androidx.compose.ui.test.hasScrollAction()
                )[0]
                node.performTouchInput {
                    swipeUp(
                        startY = height * 0.85f,
                        endY = height * 0.35f,
                        durationMillis = 400
                    )
                }
            }
        ) { SettingsScreen(viewModel = vm) }
    }

    // ---- الجولة 3: لقطات مبذورة (بيانات حقيقية الشكل) ----
    // بلا بذر كانت اللقطات فارغة فلا يظهر حجب الزر العائم
    // ولا طبقات الترويسة فوق أول مقطع. البذر بانعكاس على
    // تدفقات ViewModel الخاصة — أداة لقطات فقط، لا إنتاج.

    @Suppress("UNCHECKED_CAST")
    private fun seed(vm: MediaPlayerViewModel, field: String, value: Any) {
        val f = MediaPlayerViewModel::class.java.getDeclaredField(field)
        f.isAccessible = true
        (f.get(vm) as kotlinx.coroutines.flow.MutableStateFlow<Any>).value = value
    }

    private fun seededAudios(count: Int) = (1..count).map { i ->
        com.example.media.MediaItemData(
            id = "seed_audio_$i",
            title = "محاضرة في الصبر والثبات — الجزء $i",
            artistOrDesc = "الشيخ سمير مصطفى",
            mediaUri = "content://media/external/audio/media/$i",
            artworkUri = "",
            durationMs = 1_800_000L + i * 60_000L,
            mediaType = com.example.media.MediaType.AUDIO,
            category = "General",
            isLocal = true,
            artist = "سمير مصطفى"
        )
    }

    private fun seededVideos(count: Int) = (1..count).map { i ->
        com.example.media.MediaItemData(
            id = "seed_video_$i",
            title = "درس في التفسير — الحلقة $i",
            artistOrDesc = "قناة الدروس",
            mediaUri = "content://media/external/video/media/$i",
            artworkUri = "",
            durationMs = 2_400_000L + i * 60_000L,
            mediaType = com.example.media.MediaType.VIDEO,
            category = "General",
            isLocal = true
        )
    }

    private fun swipeListUp() {
        val node = composeRule.onAllNodes(
            androidx.compose.ui.test.hasScrollAction()
        )[0]
        node.performTouchInput {
            swipeUp(startY = height * 0.85f, endY = height * 0.25f, durationMillis = 400)
        }
        composeRule.waitForIdle()
        node.performTouchInput {
            swipeUp(startY = height * 0.85f, endY = height * 0.25f, durationMillis = 400)
        }
    }

    @Test
    fun listenSeededScreen() {
        val vm = viewModel()
        val audios = seededAudios(30)
        seed(vm, "_allAudios", audios)
        seed(
            vm, "_playbackHistory",
            audios.take(3).map {
                com.example.media.PlaybackHistoryEntry(it, 600_000L, it.durationMs)
            }
        )
        capture("listen-seeded") { MusicScreen(viewModel = vm) }
    }

    // علي 2026-12-26: مجلد الشخص بالواجهة الهادئة
    // وفرز صوت تلقائي بلا بطاقات تأكيد.
    @Test
    fun personFolderCalmScreen() {
        val vm = viewModel()
        val audios = seededAudios(24).mapIndexed { index, item ->
            item.copy(
                category = if (index % 3 == 0) {
                    "التحميلات"
                } else if (index % 3 == 1) {
                    "مكتبة الجهاز"
                } else {
                    "General"
                }
            )
        }
        seed(vm, "_allAudios", audios)
        fun vec(axis: Int): FloatArray {
            val v = FloatArray(192); v[axis] = 1f; return v
        }
        val prints = audios.associate { item ->
            val key = com.example.media.personTrackKey(item)
            key to com.example.media.TrackVoiceprint(
                key,
                if (item.id.removePrefix("seed_audio_")
                        .toInt() % 5 == 0
                ) {
                    vec(90)
                } else {
                    vec(0)
                },
                quality = 0.9f
            )
        }
        seed(vm, "_voiceprints", prints)
        seed(
            vm, "_speakerAlbumState",
            com.example.media.SpeakerAlbumState(
                albums = listOf(
                    com.example.media.SpeakerAlbumDef(
                        id = "album_1",
                        name = "سمير مصطفى",
                        seedTrackKeys = audios.take(6).map {
                            com.example.media.personTrackKey(it)
                        },
                        mediaType = com.example.media.MediaType.AUDIO
                    )
                ),
                seeded = true
            )
        )
        capture(
            "person-folder-calm",
            interact = {
                composeRule.onNodeWithTag(
                    "music_view_person_folder"
                ).performClick()
            }
        ) { MusicScreen(viewModel = vm) }
    }

    @Test
    fun listenSeededScrolledScreen() {
        val vm = viewModel()
        seed(vm, "_allAudios", seededAudios(30))
        capture("listen-seeded-scrolled", interact = { swipeListUp() }) {
            MusicScreen(viewModel = vm)
        }
    }

    // ---- الجولة 4: تنزيلات مبذورة بأغلفة محفوظة ----
    // الغلاف يُكتب في ذاكرة الأغلفة الحقيقية بمفتاح
    // dl_<id> كما يفعل جلب غلاف المنصة، فتظهر البطاقة
    // بمصغّره (قبل الجولة 4: أيقونة نوع فقط رغم حفظه).

    @Test
    fun downloadSeededScreen() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val colors = listOf(
            android.graphics.Color.rgb(38, 92, 140),
            android.graphics.Color.rgb(140, 84, 38),
            android.graphics.Color.rgb(52, 120, 84)
        )
        val downloads = colors.mapIndexed { index, color ->
            val bitmap = android.graphics.Bitmap.createBitmap(
                240, 240, android.graphics.Bitmap.Config.ARGB_8888
            )
            bitmap.eraseColor(color)
            val canvas = android.graphics.Canvas(bitmap)
            val paint = android.graphics.Paint().apply {
                this.color = android.graphics.Color.WHITE
                alpha = 90
            }
            canvas.drawCircle(120f, 120f, 62f, paint)
            val bytes = java.io.ByteArrayOutputStream().also { out ->
                bitmap.compress(
                    android.graphics.Bitmap.CompressFormat.PNG, 100, out
                )
            }.toByteArray()
            com.example.media.writeArtworkBytes(
                app, com.example.media.ArtworkKind.EMBEDDED,
                "dl_seed_dl_${index + 1}", bytes, 512
            )
            com.example.media.DownloadItem(
                id = "seed_dl_${index + 1}",
                url = "https://example.com/lecture${index + 1}.mp3",
                fileName = "محاضرة الصبر والثبات — الجزء ${index + 1}.mp3",
                progress = 1f,
                bytesDownloaded = 24_000_000L,
                totalBytes = 24_000_000L,
                status = com.example.media.DownloadStatus.COMPLETED,
                mediaType = com.example.media.MediaType.AUDIO,
                savedUri = "content://media/external/audio/media/${index + 1}"
            )
        } + com.example.media.DownloadItem(
            id = "seed_dl_4",
            url = "https://example.com/lecture4.mp4",
            fileName = "درس التفسير — الحلقة 4.mp4",
            progress = 0.42f,
            bytesDownloaded = 18_000_000L,
            totalBytes = 43_000_000L,
            speedBytesPerSec = 1_200_000L,
            status = com.example.media.DownloadStatus.DOWNLOADING,
            mediaType = com.example.media.MediaType.VIDEO
        )
        val vm = viewModel()
        seed(vm, "_activeDownloads", downloads)
        // Coil يحمّل الغلاف على IO حقيقي — انتظار قصير
        // حتى يظهر المصغّر لا أيقونة الاحتياط.
        capture(
            "download-seeded",
            interact = {
                Thread.sleep(3000)
                composeRule.mainClock.advanceTimeBy(5000)
            }
        ) { DownloaderScreen(viewModel = vm) }
    }

    @Test
    fun playSeededScreen() {
        val vm = viewModel()
        seed(vm, "_allVideos", seededVideos(12))
        capture("play-seeded") { VideosScreen(viewModel = vm) }
    }

    @Test
    fun playSeededScrolledScreen() {
        val vm = viewModel()
        seed(vm, "_allVideos", seededVideos(30))
        capture("play-seeded-scrolled", interact = { swipeListUp() }) {
            VideosScreen(viewModel = vm)
        }
    }

    // ---- الجولة 15 (حزمة C): ألبومات/تفاصيل قائمة/طابور ----

    private fun round15Track(
        id: String,
        title: String,
        artist: String = "",
        album: String = "",
        trackNumber: Int = 0
    ) = com.example.media.MediaItemData(
        id = id,
        title = title,
        artistOrDesc = artist,
        mediaUri = "content://media/external/audio/media/$id",
        artworkUri = "",
        durationMs = 1_800_000L,
        mediaType = com.example.media.MediaType.AUDIO,
        category = "General",
        isLocal = true,
        artist = artist,
        album = album,
        trackNumber = trackNumber
    )

    @Test
    fun albumsSeededScreen() {
        assumeTrue(
            "screenshots gated",
            System.getProperty("screenshots") == "true"
        )
        val vm = viewModel()
        seed(
            vm, "_allAudios",
            listOf(
                round15Track("r15_a1", "المقدمة", "سمير مصطفى", "شرح التوحيد", 1),
                round15Track("r15_a2", "الأصول", "سمير مصطفى", "شرح التوحيد", 2),
                round15Track("r15_b1", "المقدمة", "صالح الفوزان", "شرح التوحيد", 1),
                round15Track("r15_b2", "الأصول", "صالح الفوزان", "شرح التوحيد", 2),
                round15Track("r15_c1", "محاضرة بلا وسم ألبوم", "سمير مصطفى"),
                round15Track("r15_c2", "درس بلا وسم ألبوم", "صالح الفوزان")
            )
        )
        capture(
            "albums-seeded",
            interact = {
                composeRule.onNode(
                    androidx.compose.ui.test.hasTestTag("music_view_albums")
                ).performClick()
                // تجميع الألبومات على Dispatchers.Default —
                // waitForIdle لا ينتظره، والمعالج مشترك
                // بطيء أثناء البناءات المتوازية.
                val deadline = System.currentTimeMillis() + 30_000
                while (System.currentTimeMillis() < deadline &&
                    composeRule.onAllNodes(
                        androidx.compose.ui.test.hasText("لا توجد ألبومات بعد")
                    ).fetchSemanticsNodes().isNotEmpty()
                ) {
                    Thread.sleep(500)
                    composeRule.mainClock.advanceTimeBy(500)
                }
                composeRule.waitForIdle()
            }
        ) { MusicScreen(viewModel = vm) }
    }

    @Test
    fun playlistDetailCheckpointScreen() {
        assumeTrue(
            "screenshots gated",
            System.getProperty("screenshots") == "true"
        )
        val vm = viewModel()
        val items = (1..6).map { i ->
            round15Track("r15_p$i", "محاضرة الصبر — الجزء $i", "سمير مصطفى")
        }
        val playlist = com.example.media.Playlist(
            id = "r15_playlist",
            name = "دروس الصبر",
            items = items,
            checkpoint = com.example.media.PlaylistCheckpoint(
                playlistId = "r15_playlist",
                trackId = items[2].id,
                trackTitle = items[2].title,
                positionMs = 754_000L,
                durationMs = items[2].durationMs
            )
        )
        capture("playlist-detail-checkpoint") {
            com.example.ui.screens.PlaylistDetailView(
                playlist = playlist,
                viewModel = vm,
                libraryItems = items,
                onBack = {},
                onResume = {},
                onPlayFromStart = {},
                onShufflePlay = {},
                onSyncFolder = {},
                onAddItems = {},
                onRemoveItem = {},
                onPlayItem = { _, _ -> },
                onAddToQueueNext = {},
                onToggleFavorite = {},
                onShare = {}
            )
        }
    }

    @Test
    fun queueSheetSeededScreen() {
        assumeTrue(
            "screenshots gated",
            System.getProperty("screenshots") == "true"
        )
        val vm = viewModel()
        val items = (1..30).map { i ->
            round15Track("r15_q$i", "مقطع الطابور رقم $i", "سمير مصطفى")
        }
        @Suppress("UNCHECKED_CAST")
        fun playbackField(name: String) =
            com.example.media.PlaybackManager::class.java
                .getDeclaredField(name)
                .apply { isAccessible = true }
                .get(com.example.media.PlaybackManager)
                as kotlinx.coroutines.flow.MutableStateFlow<Any>
        val queueFlow = playbackField("_queue")
        val indexFlow = playbackField("_queueIndex")
        val oldQueue = queueFlow.value
        val oldIndex = indexFlow.value
        try {
            queueFlow.value = items
            indexFlow.value = 24
            capture("queue-sheet-seeded") {
                com.example.ui.components.QueueSheetDialog(
                    viewModel = vm,
                    onDismiss = {}
                )
            }
        } finally {
            queueFlow.value = oldQueue
            indexFlow.value = oldIndex
        }
    }

    // الجولة 16 (حزمة B): مجلد شخص موسّع بمقاطع كثيرة —
    // قبل: كلها مركّبة دفعة واحدة؛ بعد: قائمة كسولة.
    @Test
    fun personFolderExpandedScreen() {
        assumeTrue(
            "screenshots gated",
            System.getProperty("screenshots") == "true"
        )
        val tracks = (1..60).map { i ->
            round15Track("r16_p$i", "محاضرة رقم $i", "سمير مصطفى")
        }
        val result = com.example.media.PersonFolderResult(
            groups = listOf(
                com.example.media.PersonFolderGroup(
                    key = "samir",
                    name = "سمير مصطفى",
                    channelName = "سمير مصطفى",
                    tracks = tracks,
                    signals = setOf(
                        com.example.media.PersonSignal.NAME,
                        com.example.media.PersonSignal.CHANNEL
                    ),
                    confidence =
                        com.example.media.PersonFolderConfidence.HIGH,
                    nameSource =
                        com.example.media.ArtistNameSource.METADATA
                )
            ),
            suggestions = emptyList()
        )
        capture(
            "person-folder-expanded",
            interact = {
                composeRule.onNode(
                    androidx.compose.ui.test
                        .hasTestTag("person_folder_card_سمير مصطفى")
                ).performClick()
                composeRule.waitForIdle()
            }
        ) {
            com.example.ui.screens.PersonFolderScreen(
                result = result,
                currentPlayingItem = null,
                isPlaying = false,
                onPlayTrack = { _, _, _ -> },
                onShufflePlay = {},
                onToggleFavorite = {},
                onShare = {},
                onAcceptSuggestion = {},
                onMergeGroup = { _, _ -> },
                onMoveTrackToPerson = { _, _ -> }
            )
        }
    }

    // الجولة 18 (حزمة B): مجلد شخص موسّع فيه نسخة
    // مكررة متطابقة (نفس المعرّف والبيانات) في موضعين —
    // قبل: نقرة النسخة الثانية تقفز لأول ظهور؛ بعد:
    // تُشغَّل من ظهورها المنقور. الشكل واحد، الفرق سلوك.
    @Test
    fun personFolderDuplicateScreen() {
        assumeTrue(
            "screenshots gated",
            System.getProperty("screenshots") == "true"
        )
        val duplicate = round15Track(
            "r18_dup", "محاضرة الصبر — نسخة مكررة", "سمير مصطفى"
        )
        val tracks = buildList {
            add(round15Track("r18_p1", "محاضرة رقم 1", "سمير مصطفى"))
            add(duplicate)
            add(round15Track("r18_p3", "محاضرة رقم 3", "سمير مصطفى"))
            add(round15Track("r18_p4", "محاضرة رقم 4", "سمير مصطفى"))
            add(duplicate)
            addAll(
                (6..60).map { i ->
                    round15Track("r18_p$i", "محاضرة رقم $i", "سمير مصطفى")
                }
            )
        }
        val result = com.example.media.PersonFolderResult(
            groups = listOf(
                com.example.media.PersonFolderGroup(
                    key = "samir",
                    name = "سمير مصطفى",
                    channelName = "سمير مصطفى",
                    tracks = tracks,
                    signals = setOf(
                        com.example.media.PersonSignal.NAME,
                        com.example.media.PersonSignal.CHANNEL
                    ),
                    confidence =
                        com.example.media.PersonFolderConfidence.HIGH,
                    nameSource =
                        com.example.media.ArtistNameSource.METADATA
                )
            ),
            suggestions = emptyList()
        )
        capture(
            "person-folder-duplicate",
            interact = {
                composeRule.onNode(
                    androidx.compose.ui.test
                        .hasTestTag("person_folder_card_سمير مصطفى")
                ).performClick()
                composeRule.waitForIdle()
            }
        ) {
            com.example.ui.screens.PersonFolderScreen(
                result = result,
                currentPlayingItem = null,
                isPlaying = false,
                onPlayTrack = { _, _, _ -> },
                onShufflePlay = {},
                onToggleFavorite = {},
                onShare = {},
                onAcceptSuggestion = {},
                onMergeGroup = { _, _ -> },
                onMoveTrackToPerson = { _, _ -> }
            )
        }
    }

    // الجولة 16 (حزمة B): قائمة الفرز مفتوحة — بعد:
    // ألبوم/مجلد واتجاهان.
    @Test
    fun sortMenuOpenScreen() {
        assumeTrue(
            "screenshots gated",
            System.getProperty("screenshots") == "true"
        )
        capture(
            "sort-menu-open",
            interact = {
                composeRule.onNode(
                    androidx.compose.ui.test
                        .hasTestTag("library_sort_button")
                ).performClick()
                composeRule.waitForIdle()
            }
        ) {
            Box(
                Modifier.fillMaxSize(),
                contentAlignment =
                    androidx.compose.ui.Alignment.TopCenter
            ) {
                com.example.ui.components.LibrarySortMenu(
                    currentSort = com.example.media.LibrarySort.TITLE,
                    onSortSelected = {}
                )
            }
        }
    }

    // الجولة 16 (حزمة B): نتيجة مسح بلغت حدّ 10,000 —
    // بعد: إعلان صادق بالنوع والعدد الباقي.
    @Test
    fun scanTruncatedScreen() {
        assumeTrue(
            "screenshots gated",
            System.getProperty("screenshots") == "true"
        )
        val vm = viewModel()
        seed(
            vm, "_mediaStoreScanState",
            com.example.media.MediaStoreScanState.Done(
                addedAudios = 0,
                addedVideos = 0,
                scannedTotal = 10003,
                alreadyPresent = 10003,
                rawScannedTotal = 12503,
                scanTruncated = true,
                audioOmittedByLimit = 2500
            )
        )
        capture("scan-truncated") {
            com.example.ui.components.MediaStoreScanSection(
                viewModel = vm
            )
        }
    }

    // الجولة 17 (حزمة B): ألبوم موسّع بمقاطع كثيرة —
    // قبل: كلها مركّبة دفعة واحدة داخل عنصر المضيف؛
    // بعد: قائمة كسولة داخلية بمفاتيح ثابتة.
    @Test
    fun albumsExpandedScreen() {
        assumeTrue(
            "screenshots gated",
            System.getProperty("screenshots") == "true"
        )
        val vm = viewModel()
        seed(
            vm, "_allAudios",
            (1..60).map { i ->
                round15Track(
                    "r17_a$i", "شرح التوحيد — الدرس $i",
                    "سمير مصطفى", "شرح التوحيد", i
                )
            } + (1..3).map { i ->
                round15Track(
                    "r17_b$i", "درس الصبر $i",
                    "صالح الفوزان", "دروس الصبر", i
                )
            }
        )
        capture(
            "albums-expanded",
            interact = {
                composeRule.onNode(
                    androidx.compose.ui.test
                        .hasTestTag("music_view_albums")
                ).performClick()
                val deadline = System.currentTimeMillis() + 30_000
                while (System.currentTimeMillis() < deadline &&
                    composeRule.onAllNodes(
                        androidx.compose.ui.test
                            .hasText("لا توجد ألبومات بعد")
                    ).fetchSemanticsNodes().isNotEmpty()
                ) {
                    Thread.sleep(500)
                    composeRule.mainClock.advanceTimeBy(500)
                }
                composeRule.waitForIdle()
                composeRule.onAllNodes(
                    androidx.compose.ui.test.hasText("شرح التوحيد")
                )[0].performClick()
                composeRule.waitForIdle()
            }
        ) { MusicScreen(viewModel = vm) }
    }

    // الجولة 17 (حزمة B): قوائم التشغيل — بعد: قائمتا
    // «الأكثر تشغيلاً» و«المضافة حديثاً» الذكيتان فوقها.
    @Test
    fun playlistsSmartScreen() {
        assumeTrue(
            "screenshots gated",
            System.getProperty("screenshots") == "true"
        )
        val vm = viewModel()
        val now = System.currentTimeMillis()
        seed(
            vm, "_allAudios",
            (1..8).map { i ->
                round15Track(
                    "r17_s$i", "محاضرة الصبر — الجزء $i",
                    "سمير مصطفى"
                ).copy(addedAtMs = now - i * 86_400_000L)
            }
        )
        seed(
            vm, "_playlists",
            listOf(
                com.example.media.Playlist(
                    id = "r17_playlist",
                    name = "دروس الصبر",
                    description = "قائمة مخصصة",
                    items = (1..4).map { i ->
                        round15Track(
                            "r17_s$i", "محاضرة الصبر — الجزء $i",
                            "سمير مصطفى"
                        )
                    }
                )
            )
        )
        capture(
            "playlists-smart",
            interact = {
                composeRule.onNode(
                    androidx.compose.ui.test
                        .hasTestTag("music_view_playlists")
                ).performClick()
                composeRule.waitForIdle()
            }
        ) { MusicScreen(viewModel = vm) }
    }

    // الجولة 17 (حزمة C): مشغّلا الفيديو والصوت وحوار
    // الترجمة — لقطات قبل/بعد لإضافة تالي/سابق/خلط/
    // تكرار/طابور/مؤقت نوم للفيديو، وتخطي ±10 للصوت،
    // وحجم خط الترجمة.
    @Suppress("UNCHECKED_CAST")
    private fun playbackFlow(name: String) =
        com.example.media.PlaybackManager::class.java
            .getDeclaredField(name)
            .apply { isAccessible = true }
            .get(com.example.media.PlaybackManager)
            as kotlinx.coroutines.flow.MutableStateFlow<Any?>

    private fun withSeededQueue(
        items: List<com.example.media.MediaItemData>,
        index: Int,
        block: () -> Unit
    ) {
        val queueFlow = playbackFlow("_queue")
        val indexFlow = playbackFlow("_queueIndex")
        val currentFlow = playbackFlow("_currentMediaItem")
        // موضع/مدة/تخزين من اختبارات سابقة في العملية
        // نفسها لا يلوّث اللقطة (ظهر 0:10 و«جاري التحميل»).
        val positionFlow = playbackFlow("_currentPositionMs")
        val durationFlow = playbackFlow("_durationMs")
        val bufferingFlow = playbackFlow("_isBuffering")
        val oldQueue = queueFlow.value
        val oldIndex = indexFlow.value
        val oldCurrent = currentFlow.value
        val oldPosition = positionFlow.value
        val oldDuration = durationFlow.value
        val oldBuffering = bufferingFlow.value
        try {
            queueFlow.value = items
            indexFlow.value = index
            currentFlow.value = items.getOrNull(index)
            positionFlow.value = 0L
            durationFlow.value =
                items.getOrNull(index)?.durationMs ?: 0L
            bufferingFlow.value = false
            block()
        } finally {
            queueFlow.value = oldQueue
            indexFlow.value = oldIndex
            currentFlow.value = oldCurrent
            positionFlow.value = oldPosition
            durationFlow.value = oldDuration
            bufferingFlow.value = oldBuffering
        }
    }

    @Test
    fun videoPlayerRound17Screen() {
        assumeTrue(
            "screenshots gated",
            System.getProperty("screenshots") == "true"
        )
        val vm = viewModel()
        val videos = seededVideos(6)
        withSeededQueue(videos, 2) {
            capture("video-player-round17") {
                com.example.ui.screens.VideoPlayerScreen(
                    video = videos[2],
                    onClose = {},
                    viewModel = vm
                )
            }
        }
    }

    @Test
    fun audioPlayerRound17Screen() {
        assumeTrue(
            "screenshots gated",
            System.getProperty("screenshots") == "true"
        )
        val vm = viewModel()
        val audios = seededAudios(6)
        withSeededQueue(audios, 2) {
            capture("audio-player-round17") {
                com.example.ui.screens.FullScreenAudioPlayer(
                    viewModel = vm,
                    onDismiss = {}
                )
            }
        }
    }

    @Test
    fun subtitleDialogRound17Screen() {
        assumeTrue(
            "screenshots gated",
            System.getProperty("screenshots") == "true"
        )
        capture("subtitle-dialog-round17") {
            com.example.ui.components.TrackAndSubtitleDialog(
                videoId = "seed_video_1",
                onAttachSubtitle = { _, _ -> },
                onDismiss = {}
            )
        }
    }

    // الجولة 18 (حزمة C): معادل صوتي في مشغّل الفيديو
    // وتأخير/لون ترجمة في ورقة الترجمة — لقطات قبل/بعد.
    // زر المعادل غائب قبل الجولة، فالنقر مشروط بوجوده
    // حتى تعمل اللقطة نفسها على النسختين.
    @Test
    fun videoPlayerRound18Screen() {
        assumeTrue(
            "screenshots gated",
            System.getProperty("screenshots") == "true"
        )
        val vm = viewModel()
        val videos = seededVideos(6)
        withSeededQueue(videos, 2) {
            capture("video-player-round18") {
                com.example.ui.screens.VideoPlayerScreen(
                    video = videos[2],
                    onClose = {},
                    viewModel = vm
                )
            }
        }
    }

    @Test
    fun videoEqualizerRound18Screen() {
        assumeTrue(
            "screenshots gated",
            System.getProperty("screenshots") == "true"
        )
        val vm = viewModel()
        val videos = seededVideos(6)
        withSeededQueue(videos, 2) {
            capture(
                "video-equalizer-round18",
                interact = {
                    val eqButtons = composeRule.onAllNodes(
                        androidx.compose.ui.test.hasTestTag(
                            "video_equalizer_button"
                        )
                    ).fetchSemanticsNodes()
                    if (eqButtons.isNotEmpty()) {
                        composeRule.onNode(
                            androidx.compose.ui.test.hasTestTag(
                                "video_equalizer_button"
                            )
                        ).performClick()
                    }
                }
            ) {
                com.example.ui.screens.VideoPlayerScreen(
                    video = videos[2],
                    onClose = {},
                    viewModel = vm
                )
            }
        }
    }

    @Test
    fun subtitleDialogRound18Screen() {
        assumeTrue(
            "screenshots gated",
            System.getProperty("screenshots") == "true"
        )
        capture("subtitle-dialog-round18") {
            com.example.ui.components.TrackAndSubtitleDialog(
                videoId = "seed_video_1",
                onAttachSubtitle = { _, _ -> },
                onDismiss = {}
            )
        }
    }

    // الجولة 19 (حزمة C): أهداف لمس المشغّل (رقائق
    // A-B ومؤقت النوم) وورقة طابور تفتح على الجاري
    // بسياق قبله — لقطات قبل/بعد بالأسماء نفسها.
    @Test
    fun audioPlayerRound19Screen() {
        assumeTrue(
            "screenshots gated",
            System.getProperty("screenshots") == "true"
        )
        val vm = viewModel()
        val audios = seededAudios(6)
        withSeededQueue(audios, 2) {
            capture("audio-player-round19") {
                com.example.ui.screens.FullScreenAudioPlayer(
                    viewModel = vm,
                    onDismiss = {}
                )
            }
        }
    }

    @Test
    fun videoPlayerRound19Screen() {
        assumeTrue(
            "screenshots gated",
            System.getProperty("screenshots") == "true"
        )
        val vm = viewModel()
        val videos = seededVideos(6)
        withSeededQueue(videos, 2) {
            capture("video-player-round19") {
                com.example.ui.screens.VideoPlayerScreen(
                    video = videos[2],
                    onClose = {},
                    viewModel = vm
                )
            }
        }
    }

    @Test
    fun queueSheetRound19Screen() {
        assumeTrue(
            "screenshots gated",
            System.getProperty("screenshots") == "true"
        )
        val vm = viewModel()
        val items = (1..30).map { i ->
            round15Track("r19_q$i", "مقطع الطابور رقم $i", "سمير مصطفى")
        }
        @Suppress("UNCHECKED_CAST")
        fun playbackField(name: String) =
            com.example.media.PlaybackManager::class.java
                .getDeclaredField(name)
                .apply { isAccessible = true }
                .get(com.example.media.PlaybackManager)
                as kotlinx.coroutines.flow.MutableStateFlow<Any>
        val queueFlow = playbackField("_queue")
        val indexFlow = playbackField("_queueIndex")
        val oldQueue = queueFlow.value
        val oldIndex = indexFlow.value
        try {
            queueFlow.value = items
            indexFlow.value = 24
            capture("queue-sheet-round19") {
                com.example.ui.components.QueueSheetDialog(
                    viewModel = vm,
                    onDismiss = {}
                )
            }
        } finally {
            queueFlow.value = oldQueue
            indexFlow.value = oldIndex
        }
    }

    // الجولة 20 (حزمة C): منزلق فيديو بمدة مجهولة
    // معطّل، وورقة ترجمة تقبل .ass صراحة — قبل/بعد.
    @Test
    fun videoPlayerRound20Screen() {
        assumeTrue(
            "screenshots gated",
            System.getProperty("screenshots") == "true"
        )
        val vm = viewModel()
        val videos = seededVideos(6)
        withSeededQueue(videos, 2) {
            capture("video-player-round20") {
                com.example.ui.screens.VideoPlayerScreen(
                    video = videos[2],
                    onClose = {},
                    viewModel = vm
                )
            }
        }
    }

    @Test
    fun subtitleDialogRound20Screen() {
        assumeTrue(
            "screenshots gated",
            System.getProperty("screenshots") == "true"
        )
        capture("subtitle-dialog-round20") {
            com.example.ui.components.TrackAndSubtitleDialog(
                videoId = "seed_video_1",
                onAttachSubtitle = { _, _ -> },
                onDismiss = {}
            )
        }
    }

    // الجولة 21 (حزمة D): قائمة خيارات فيديو ممسوح —
    // قبل: لا بند «تحرير العنوان والوسوم» للممسوح
    // أصلاً؛ بعد: البند حاضر وتحريره وسوم يدوية تصمد
    // بعد إعادة المسح. رسم الحوار مباشرة علّق Compose
    // بلا خمول تحت Robolectric (AppNotIdle) في ثلاث
    // محاولات، فاللقطة للقائمة التي تفتحه.
    @Test
    fun scannedVideoEditTagsRound21Screen() {
        assumeTrue(
            "screenshots gated",
            System.getProperty("screenshots") == "true"
        )
        val vm = viewModel()
        seed(
            vm, "_allVideos",
            listOf(
                com.example.media.MediaItemData(
                    id = "mediastore_video_9",
                    title = "درس مصور من الجهاز",
                    artistOrDesc = "فيديو من الجهاز",
                    mediaUri =
                        "content://media/external/video/media/9",
                    artworkUri = "",
                    durationMs = 2_400_000L,
                    mediaType = com.example.media.MediaType.VIDEO,
                    category = "مكتبة الجهاز",
                    isLocal = true
                )
            ) + seededVideos(3)
        )
        capture(
            "scanned-video-menu-round21",
            interact = {
                composeRule.onAllNodes(
                    androidx.compose.ui.test
                        .hasContentDescription("خيارات الفيديو")
                )[0].performClick()
                composeRule.waitForIdle()
                // البند حاضر للممسوح (قبل الجولة 21 غائب)؛
                // نافذة القائمة المنبثقة لا تُرسم في لقطة
                // النشاط (حدّ الأداة المعروف، كلقطة الفرز)،
                // فالحضور يُثبَت بالعقدة لا بالصورة.
                composeRule.onNode(
                    androidx.compose.ui.test
                        .hasText("تحرير العنوان والوسوم")
                ).assertExists()
            }
        ) { VideosScreen(viewModel = vm) }
    }

    // ---- الجولة 22 (حزمة F): حالات واتساب مبذورة ----
    // حالة جاهزة بأنواعها الثلاثة وعلامة «محفوظة» واحدة،
    // وحالة المنح — بذر بانعكاس على تدفقات ViewModel
    // كما بقية لقطات الأداة.
    @Test
    fun whatsAppStatusSeededScreen() {
        val vm = viewModel()
        val now = System.currentTimeMillis()
        // صور حقيقية مولّدة لتظهر مصغرات الشبكة كما على
        // الهاتف (2026-12-23) لا أيقونات احتياط.
        val app = ApplicationProvider.getApplicationContext<Application>()
        fun seededImage(name: String, top: Int, bottom: Int): String {
            val bitmap = android.graphics.Bitmap.createBitmap(
                360, 400, android.graphics.Bitmap.Config.ARGB_8888
            )
            val canvas = android.graphics.Canvas(bitmap)
            val paint = android.graphics.Paint().apply {
                shader = android.graphics.LinearGradient(
                    0f, 0f, 360f, 400f, top, bottom,
                    android.graphics.Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, 360f, 400f, paint)
            val circle = android.graphics.Paint().apply {
                color = android.graphics.Color.WHITE
                alpha = 110
            }
            canvas.drawCircle(180f, 170f, 84f, circle)
            val file = java.io.File(app.cacheDir, name)
            java.io.FileOutputStream(file).use { out ->
                bitmap.compress(
                    android.graphics.Bitmap.CompressFormat.JPEG, 90, out
                )
            }
            return android.net.Uri.fromFile(file).toString()
        }
        val imageUri1 = seededImage(
            "wa_seed_1.jpg",
            android.graphics.Color.rgb(14, 116, 144),
            android.graphics.Color.rgb(124, 58, 237)
        )
        val imageUri2 = seededImage(
            "wa_seed_2.jpg",
            android.graphics.Color.rgb(190, 24, 93),
            android.graphics.Color.rgb(245, 158, 11)
        )
        val items = listOf(
            com.example.media.WhatsAppStatusItem(
                uri = "content://tree/VID-20261213-WA0007.mp4",
                name = "VID-20261213-WA0007.mp4",
                kind = com.example.media.WhatsAppStatusKind.VIDEO,
                sizeBytes = 4_200_000L,
                modifiedMs = now - 12 * 60_000L,
                sourceLabel = "واتساب",
                durationMs = 30_000L
            ),
            com.example.media.WhatsAppStatusItem(
                uri = imageUri1,
                name = "IMG-20261213-WA0006.jpg",
                kind = com.example.media.WhatsAppStatusKind.IMAGE,
                sizeBytes = 380_000L,
                modifiedMs = now - 65 * 60_000L,
                sourceLabel = "واتساب"
            ),
            com.example.media.WhatsAppStatusItem(
                uri = "content://tree/AUD-20261213-WA0005.opus",
                name = "AUD-20261213-WA0005.opus",
                kind = com.example.media.WhatsAppStatusKind.AUDIO,
                sizeBytes = 96_000L,
                modifiedMs = now - 3 * 60 * 60_000L,
                sourceLabel = "واتساب أعمال",
                durationMs = 45_000L
            ),
            com.example.media.WhatsAppStatusItem(
                uri = "content://tree/VID-20261213-WA0004.mp4",
                name = "VID-20261213-WA0004.mp4",
                kind = com.example.media.WhatsAppStatusKind.VIDEO,
                sizeBytes = 8_900_000L,
                modifiedMs = now - 5 * 60 * 60_000L,
                sourceLabel = "واتساب",
                durationMs = 58_000L
            ),
            com.example.media.WhatsAppStatusItem(
                uri = imageUri2,
                name = "IMG-20261213-WA0003.jpg",
                kind = com.example.media.WhatsAppStatusKind.IMAGE,
                sizeBytes = 512_000L,
                modifiedMs = now - 6 * 60 * 60_000L,
                sourceLabel = "واتساب أعمال"
            )
        )
        seed(
            vm, "_whatsAppStatusState",
            com.example.media.WhatsAppStatusState.Ready(
                items, listOf("واتساب", "واتساب أعمال")
            )
        )
        seed(vm, "_whatsAppAutoAccess", true)
        seed(
            vm, "_whatsAppSavedKeys",
            setOf(
                com.example.media.whatsAppStatusIdentityKey(items[3])
            )
        )
        capture(
            "whatsapp-status",
            interact = {
                // Coil يحمّل المصغرات على IO حقيقي.
                Thread.sleep(3000)
                composeRule.mainClock.advanceTimeBy(5000)
            }
        ) {
            WhatsAppStatusScreen(viewModel = vm, onBack = {})
        }
    }

    @Test
    fun whatsAppStatusGrantScreen() {
        val vm = viewModel()
        seed(
            vm, "_whatsAppStatusState",
            com.example.media.WhatsAppStatusState.NoGrant
        )
        capture("whatsapp-status-grant") {
            WhatsAppStatusScreen(viewModel = vm, onBack = {})
        }
    }

    // ---- الجولة 23 (حزمة D): مشغّل وواجهة ضد قمة
    // الفئة — لقطات قبل/بعد بالأسماء نفسها: مصغّر
    // بترجيع 10ث، سرعة ظاهرة ووقت متبقٍّ وموضع
    // طابور، «التالي» بنقرة في الطابور، تأخير ترجمة
    // ±1ث، ومنحنى معادل بمدى الجهاز.
    @Test
    fun miniPlayerRound23Screen() {
        assumeTrue(
            "screenshots gated",
            System.getProperty("screenshots") == "true"
        )
        val vm = viewModel()
        val audios = seededAudios(6)
        withSeededQueue(audios, 2) {
            capture("mini-player-round23") {
                Box(
                    Modifier.fillMaxSize(),
                    contentAlignment =
                        androidx.compose.ui.Alignment.BottomCenter
                ) {
                    com.example.ui.screens.BottomMiniPlayer(
                        viewModel = vm
                    )
                }
            }
        }
    }

    @Test
    fun audioPlayerRound23Screen() {
        assumeTrue(
            "screenshots gated",
            System.getProperty("screenshots") == "true"
        )
        val vm = viewModel()
        val audios = seededAudios(30)
        com.example.media.PlaybackManager
            .setPlaybackSpeed(1.5f, persist = false)
        try {
            withSeededQueue(audios, 2) {
                capture("audio-player-round23") {
                    com.example.ui.screens.FullScreenAudioPlayer(
                        viewModel = vm,
                        onDismiss = {}
                    )
                }
            }
        } finally {
            com.example.media.PlaybackManager
                .setPlaybackSpeed(1.0f, persist = false)
        }
    }

    @Test
    fun videoPlayerRound23Screen() {
        assumeTrue(
            "screenshots gated",
            System.getProperty("screenshots") == "true"
        )
        val vm = viewModel()
        val videos = seededVideos(6)
        com.example.media.PlaybackManager
            .setPlaybackSpeed(1.5f, persist = false)
        try {
            withSeededQueue(videos, 2) {
                capture("video-player-round23") {
                    com.example.ui.screens.VideoPlayerScreen(
                        video = videos[2],
                        onClose = {},
                        viewModel = vm
                    )
                }
            }
        } finally {
            com.example.media.PlaybackManager
                .setPlaybackSpeed(1.0f, persist = false)
        }
    }

    @Test
    fun queueSheetRound23Screen() {
        assumeTrue(
            "screenshots gated",
            System.getProperty("screenshots") == "true"
        )
        val vm = viewModel()
        val items = (1..30).map { i ->
            round15Track("r23_q$i", "مقطع الطابور رقم $i", "سمير مصطفى")
        }
        withSeededQueue(items, 2) {
            capture("queue-sheet-round23") {
                com.example.ui.components.QueueSheetDialog(
                    viewModel = vm,
                    onDismiss = {}
                )
            }
        }
    }

    @Test
    fun subtitleDialogRound23Screen() {
        assumeTrue(
            "screenshots gated",
            System.getProperty("screenshots") == "true"
        )
        capture("subtitle-dialog-round23") {
            com.example.ui.components.TrackAndSubtitleDialog(
                videoId = "seed_video_1",
                onAttachSubtitle = { _, _ -> },
                onDismiss = {}
            )
        }
    }

    @Test
    fun equalizerRound23Screen() {
        assumeTrue(
            "screenshots gated",
            System.getProperty("screenshots") == "true"
        )
        val vm = viewModel()
        capture("equalizer-round23") {
            com.example.ui.components.EqualizerDialog(
                viewModel = vm,
                onDismiss = {}
            )
        }
    }
    // إعادة تصميم أزرار شاشة التشغيل 2026-12-26 بطلب
    // علي: أعلى رجوع/عنوان/مزيد، وسط متناظر، أسفل
    // أدوات صغيرة وسطر تقدم واحد — ظاهرة ومخفية.
    @Test
    fun videoPlayerRedesignPortraitScreen() {
        assumeTrue(
            "screenshots gated",
            System.getProperty("screenshots") == "true"
        )
        val vm = viewModel()
        val videos = seededVideos(6)
        withSeededQueue(videos, 2) {
            capture("video-player-redesign-portrait") {
                com.example.ui.screens.VideoPlayerScreen(
                    video = videos[2],
                    onClose = {},
                    viewModel = vm
                )
            }
        }
    }

    @Test
    fun videoPlayerRedesignHiddenScreen() {
        assumeTrue(
            "screenshots gated",
            System.getProperty("screenshots") == "true"
        )
        val vm = viewModel()
        val videos = seededVideos(6)
        withSeededQueue(videos, 2) {
            capture(
                "video-player-redesign-hidden",
                interact = {
                    // لمس منطقة خالية من الفيديو يخفي
                    // كل العناصر كما على الهاتف.
                    composeRule.onRoot().performTouchInput {
                        click(
                            androidx.compose.ui.geometry.Offset(
                                width * 0.5f, height * 0.3f
                            )
                        )
                    }
                    composeRule.mainClock.advanceTimeBy(600)
                }
            ) {
                com.example.ui.screens.VideoPlayerScreen(
                    video = videos[2],
                    onClose = {},
                    viewModel = vm
                )
            }
        }
    }
}
