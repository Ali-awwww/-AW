package com.example.media

import android.graphics.Bitmap
import android.net.Uri
import android.util.Size
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.FileNotFoundException
import java.util.concurrent.atomic.AtomicInteger

/**
 * دفعة 5 — مصغّرات فيديو حالات واتساب (لقطة علي
 * 2026-12-27: 15 حالة، الصور بمصغّرات والفيديوهات
 * زر تشغيل على فراغ). السبب: الوصول التلقائي يبني
 * `file://` و`loadThumbnail` خدمة مزوّد محتوى فكان
 * يرمي ويُبتلع إلى null بلا احتياط مستخرج.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Batch5WhatsAppThumbsTest {

    @Before
    fun clearCache() = WhatsAppThumbnailCache.clear()

    @After
    fun clearCacheAfter() = WhatsAppThumbnailCache.clear()

    private fun thumbBitmap(): Bitmap = Bitmap.createBitmap(
        WHATSAPP_THUMBNAIL_WIDTH_PX,
        WHATSAPP_THUMBNAIL_HEIGHT_PX,
        Bitmap.Config.ARGB_8888
    )

    @Test
    fun `route sends file uri to retriever on modern android`() {
        assertEquals(
            VideoThumbnailRoute.RETRIEVER,
            videoThumbnailRoute("file", 35)
        )
        assertEquals(
            VideoThumbnailRoute.RETRIEVER,
            videoThumbnailRoute("file", 28)
        )
        assertEquals(
            VideoThumbnailRoute.PROVIDER_THEN_RETRIEVER,
            videoThumbnailRoute("content", 35)
        )
        assertEquals(
            VideoThumbnailRoute.RETRIEVER,
            videoThumbnailRoute("content", 28)
        )
        assertEquals(
            VideoThumbnailRoute.REJECT,
            videoThumbnailRoute("https", 35)
        )
        assertEquals(
            VideoThumbnailRoute.REJECT,
            videoThumbnailRoute(null, 35)
        )
    }

    @Test
    fun `file status frame never asks a content provider`() {
        val expected = thumbBitmap()
        val result = generateVideoThumbnail(
            uri = Uri.parse(
                "file:///storage/emulated/0/Android/media/" +
                    "com.whatsapp/WhatsApp/Media/.Statuses/v.mp4"
            ),
            size = Size(360, 400),
            sdkInt = 35,
            providerLoader = {
                fail("loadThumbnail لا يعمل لـ file://")
                null
            },
            retrieverLoader = { expected }
        )
        assertEquals(expected, result)
    }

    @Test
    fun `provider failure falls back to retriever frame`() {
        val expected = thumbBitmap()
        var retrieverCalls = 0
        val result = generateVideoThumbnail(
            uri = Uri.parse(
                "content://com.android.externalstorage.documents/" +
                    "tree/primary%3AAndroid%2Fmedia/document/v.mp4"
            ),
            size = Size(360, 400),
            sdkInt = 35,
            providerLoader = {
                throw FileNotFoundException("no thumbnail")
            },
            retrieverLoader = {
                retrieverCalls++
                expected
            }
        )
        assertEquals(expected, result)
        assertEquals(1, retrieverCalls)
    }

    @Test
    fun `provider success skips retriever and total failure is null`() {
        val expected = thumbBitmap()
        val ok = generateVideoThumbnail(
            uri = Uri.parse("content://media/external/video/1"),
            size = Size(360, 400),
            sdkInt = 35,
            providerLoader = { expected },
            retrieverLoader = {
                fail("لا مستخرج عند نجاح المزوّد")
                null
            }
        )
        assertEquals(expected, ok)
        assertNull(
            generateVideoThumbnail(
                uri = Uri.parse("file:///x/v.mp4"),
                size = Size(360, 400),
                sdkInt = 35,
                providerLoader = { expected },
                retrieverLoader = { null }
            )
        )
        assertNull(
            generateVideoThumbnail(
                uri = Uri.parse("https://example.com/v.mp4"),
                size = Size(360, 400),
                sdkInt = 35,
                providerLoader = { expected },
                retrieverLoader = { expected }
            )
        )
    }

    @Test
    fun `frame times and scaled target stay inside the box`() {
        assertEquals(
            listOf(1_000_000L, 0L),
            videoThumbnailFrameTimesUs(21_000L)
        )
        assertEquals(
            listOf(200_000L, 0L),
            videoThumbnailFrameTimesUs(400L)
        )
        assertEquals(
            listOf(1_000_000L, 0L),
            videoThumbnailFrameTimesUs(null)
        )
        // فيديو حالة عمودي 1080×1920 في صندوق 360×400.
        assertEquals(
            225 to 400,
            videoThumbnailTargetSize(1080, 1920, 0, 360, 400)
        )
        // مدوَّر 90: الأبعاد الفعالة عمودية أيضاً.
        assertEquals(
            225 to 400,
            videoThumbnailTargetSize(1920, 1080, 90, 360, 400)
        )
        // بلا تكبير أبداً، وأبعاد مجهولة بلا هدف مصغّر.
        assertEquals(
            320 to 240,
            videoThumbnailTargetSize(320, 240, 0, 360, 400)
        )
        assertNull(videoThumbnailTargetSize(0, 0, 0, 360, 400))
        // التخصيص العابر لإطار مصغّر واحد وبالتزامن 2.
        val oneFrame = bitmapBytesEstimate(360, 400)
        assertEquals(576_000L, oneFrame)
        assertEquals(
            1_152_000L,
            oneFrame * WHATSAPP_THUMBNAIL_MAX_CONCURRENT
        )
        // قبل الإطار المصغّر: إطار كامل 1080×1920×2.
        assertEquals(
            16_588_800L,
            bitmapBytesEstimate(1080, 1920) * 2
        )
        println(
            "WATHUMBS transientScaledMax=" +
                "${oneFrame * WHATSAPP_THUMBNAIL_MAX_CONCURRENT} " +
                "fullFramePair=${bitmapBytesEstimate(1080, 1920) * 2} " +
                "cacheCap=$WHATSAPP_THUMBNAIL_CACHE_BYTES"
        )
    }

    @Test
    fun `large mixed grid loads videos within byte and concurrency caps`() =
        runBlocking {
            // 60 حالة مختلطة (أكبر من 15 في اللقطة):
            // 20 فيديو + 20 صورة + 20 صوت؛ التوليد
            // للفيديو فقط وبسقفي v1.0.81 كما هما.
            val items = (0 until 60).map { index ->
                WhatsAppStatusItem(
                    uri = "file:///statuses/item_$index",
                    name = "item_$index",
                    kind = when (index % 3) {
                        0 -> WhatsAppStatusKind.VIDEO
                        1 -> WhatsAppStatusKind.IMAGE
                        else -> WhatsAppStatusKind.AUDIO
                    },
                    durationMs = 21_000L
                )
            }
            assertEquals(
                20,
                filterWhatsAppStatuses(
                    items, WhatsAppStatusKind.VIDEO
                ).size
            )
            val inFlight = AtomicInteger(0)
            val maxInFlight = AtomicInteger(0)
            val videos = filterWhatsAppStatuses(
                items, WhatsAppStatusKind.VIDEO
            )
            val states = videos.map { item ->
                async {
                    loadWhatsAppThumbnail(item.uri) {
                        val now = inFlight.incrementAndGet()
                        maxInFlight.updateAndGet {
                            maxOf(it, now)
                        }
                        try {
                            delay(10)
                            thumbBitmap()
                        } finally {
                            inFlight.decrementAndGet()
                        }
                    }
                }
            }.map { it.await() }
            assertTrue(
                states.all {
                    it is WhatsAppThumbnailState.Ready
                }
            )
            assertTrue(
                "تزامن ${maxInFlight.get()} فوق 2",
                maxInFlight.get() <=
                    WHATSAPP_THUMBNAIL_MAX_CONCURRENT
            )
            assertTrue(
                WhatsAppThumbnailCache.currentBytes() <=
                    WHATSAPP_THUMBNAIL_CACHE_BYTES
            )
            println(
                "WATHUMBS grid=60 videos=20 " +
                    "maxConcurrent=${maxInFlight.get()} " +
                    "cacheBytes=" +
                    "${WhatsAppThumbnailCache.currentBytes()} " +
                    "cacheSize=${WhatsAppThumbnailCache.size()}"
            )
            // 40 فيديو آخر: الكاش يبقى تحت السقف ويُخلي
            // الأقدم بدل النمو بلا حد.
            repeat(40) { index ->
                val state = loadWhatsAppThumbnail(
                    "file:///statuses/extra_$index.mp4"
                ) { thumbBitmap() }
                assertTrue(
                    state is WhatsAppThumbnailState.Ready
                )
                assertTrue(
                    WhatsAppThumbnailCache.currentBytes() <=
                        WHATSAPP_THUMBNAIL_CACHE_BYTES
                )
            }
            assertEquals(
                8L * 1024 * 1024,
                WHATSAPP_THUMBNAIL_CACHE_BYTES
            )
            assertEquals(2, WHATSAPP_THUMBNAIL_MAX_CONCURRENT)
        }

    @Test
    fun `failed frame is remembered and not decoded again`() =
        runBlocking {
            var calls = 0
            val first = loadWhatsAppThumbnail(
                "file:///statuses/corrupt.mp4"
            ) {
                calls++
                null
            }
            assertEquals(WhatsAppThumbnailState.Failed, first)
            val second = loadWhatsAppThumbnail(
                "file:///statuses/corrupt.mp4"
            ) {
                calls++
                thumbBitmap()
            }
            assertEquals(WhatsAppThumbnailState.Failed, second)
            assertEquals(1, calls)
            assertEquals(
                WhatsAppThumbnailState.Failed,
                whatsAppThumbnailInitialState(
                    "file:///statuses/corrupt.mp4"
                )
            )
        }

    @Test
    fun `cancelling while queued never starts generation`() =
        runBlocking {
            // احجز الرخصتين كما تفعل بطاقتان ظاهرتان.
            WhatsAppThumbnailCache.generationSemaphore.acquire()
            WhatsAppThumbnailCache.generationSemaphore.acquire()
            try {
                var calls = 0
                val job = async {
                    loadWhatsAppThumbnail(
                        "file:///statuses/queued.mp4"
                    ) {
                        calls++
                        thumbBitmap()
                    }
                }
                delay(50)
                job.cancel()
                runCatching { job.await() }
                assertTrue(job.isCancelled)
                assertEquals(0, calls)
                assertNull(
                    WhatsAppThumbnailCache.get(
                        "file:///statuses/queued.mp4"
                    )
                )
            } finally {
                WhatsAppThumbnailCache.generationSemaphore.release()
                WhatsAppThumbnailCache.generationSemaphore.release()
            }
        }

    @Test
    fun `cancelling during generation discards the frame`() =
        runBlocking {
            val job = async {
                loadWhatsAppThumbnail(
                    "file:///statuses/leaving.mp4"
                ) {
                    delay(200)
                    thumbBitmap()
                }
            }
            delay(50)
            job.cancel()
            runCatching { job.await() }
            assertTrue(job.isCancelled)
            assertNull(
                WhatsAppThumbnailCache.get(
                    "file:///statuses/leaving.mp4"
                )
            )
            assertTrue(
                !WhatsAppThumbnailCache.isFailed(
                    "file:///statuses/leaving.mp4"
                )
            )
        }
}
