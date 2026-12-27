package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * قياس ذاكرة ببيانات مكررة بحجم مكتبة علي
 * (670 صوتاً + 857 فيديو) لكراش LMK: حدود
 * بايتات الكاشات مثبتة بالأرقام قبل/بعد، لا
 * وصفاً. حدود LMK الصادقة: لا جهاز هنا — هذه
 * أرقام تخصيص/احتفاظ محسوبة ومقاسة على JVM،
 * ولا تثبت وحدهما أن قتل النظام لن يتكرر على
 * هاتف علي (PSS الفعلي وسياسة LMK عنده).
 */
class MemoryBudgetTest {

    @Test
    fun `whatsapp thumbnail cache byte cap at 857 videos`() {
        val thumbBytes = bitmapBytesEstimate(
            WHATSAPP_THUMBNAIL_WIDTH_PX,
            WHATSAPP_THUMBNAIL_HEIGHT_PX
        )
        assertEquals(576_000L, thumbBytes)
        // قبل: 90 بالعدد × 576,000 = 51,840,000 بايت.
        val beforeBytes = 90L * thumbBytes
        assertEquals(51_840_000L, beforeBytes)

        val cache = ByteBoundedLruCache<String, Long>(
            WHATSAPP_THUMBNAIL_CACHE_BYTES
        ) { it }
        repeat(857) { index ->
            assertTrue(cache.put("wa_$index", thumbBytes))
            assertTrue(
                cache.currentBytes() <=
                    WHATSAPP_THUMBNAIL_CACHE_BYTES
            )
        }
        // بعد: 14 مصغّرة × 576,000 = 8,064,000 ≤ 8MiB.
        assertEquals(14, cache.size())
        assertEquals(8_064_000L, cache.currentBytes())
        println(
            "LMK whatsappCache before=$beforeBytes " +
                "after=${cache.currentBytes()} " +
                "cap=$WHATSAPP_THUMBNAIL_CACHE_BYTES"
        )
        assertTrue(cache.currentBytes() * 6 < beforeBytes)
        // الأحدث باقٍ والأقدم أُخلي.
        assertEquals(thumbBytes, cache.get("wa_856"))
        assertNull(cache.get("wa_0"))
    }

    @Test
    fun `byte bounded cache evicts least recently used`() {
        val cache = ByteBoundedLruCache<String, Long>(100L) { it }
        cache.put("a", 40L)
        cache.put("b", 40L)
        assertEquals(40L, cache.get("a")) // a الأحدث الآن
        cache.put("c", 40L) // يُخلي b لا a
        assertNull(cache.get("b"))
        assertEquals(40L, cache.get("a"))
        assertEquals(80L, cache.currentBytes())
        // عنصر وحده فوق السقف لا يُخزَّن.
        assertFalse(cache.put("huge", 101L))
        assertNull(cache.get("huge"))
        // استبدال مفتاح لا يضاعف الحساب.
        cache.put("a", 10L)
        assertEquals(50L, cache.currentBytes())
        cache.clear()
        assertEquals(0L, cache.currentBytes())
        assertEquals(0, cache.size())
    }

    @Test
    fun `image cache caps are explicit bytes`() {
        assertEquals(16L * 1024 * 1024, COIL_MEMORY_CACHE_BYTES)
        assertEquals(
            8L * 1024 * 1024, WHATSAPP_THUMBNAIL_CACHE_BYTES
        )
        // مجموع كاشي الصور المحتجزين ≤ 24MiB؛ قبلها
        // كاش الحالات وحده ~49MiB وكاش Coil افتراضي
        // 25% من الـheap بلا سقف مكتوب في التطبيق.
        assertEquals(
            24L * 1024 * 1024,
            COIL_MEMORY_CACHE_BYTES +
                WHATSAPP_THUMBNAIL_CACHE_BYTES
        )
        assertEquals(2, WHATSAPP_THUMBNAIL_MAX_CONCURRENT)
        assertEquals(3, VIDEO_THUMBNAIL_MAX_CONCURRENT)
    }

    @Test
    fun `trim levels clear image caches only under pressure`() {
        assertFalse(shouldClearImageCaches(5)) // RUNNING_MODERATE
        assertFalse(shouldClearImageCaches(10)) // RUNNING_LOW
        assertTrue(shouldClearImageCaches(15)) // RUNNING_CRITICAL
        assertTrue(shouldClearImageCaches(20)) // UI_HIDDEN
        assertTrue(shouldClearImageCaches(40)) // BACKGROUND
        assertTrue(shouldClearImageCaches(80)) // COMPLETE
    }

    @Test
    fun `video thumbnail queue admits 24 of 857 requests`() {
        val inFlight = mutableSetOf<String>()
        var admitted = 0
        repeat(857) { index ->
            val id = "mediastore_video_$index"
            if (shouldStartThumbnailGeneration(
                    inFlightIds = inFlight,
                    itemId = id,
                    mediaType = MediaType.VIDEO,
                    artworkUri = ""
                )
            ) {
                inFlight.add(id)
                admitted++
            }
        }
        // قبل: 857 كوروتين منتظرة؛ بعد: 24 والباقي
        // يُطلب كسولاً عند عرض بطاقته.
        assertEquals(VIDEO_THUMBNAIL_MAX_QUEUED, admitted)
        assertEquals(24, admitted)
        println("LMK thumbnailQueue before=857 after=$admitted")
    }

    @Test
    fun `cover hash decode is bounded regardless of source`() {
        // قبل: inSampleSize=4 لغلاف 4000×4000 =
        // 1000×1000×4 = 4,000,000 بايت عابرة.
        assertEquals(
            4_000_000L, bitmapBytesEstimate(1000, 1000)
        )
        val sample = coverHashSampleSize(4000, 4000)
        assertEquals(64, sample)
        val decodedBytes = bitmapBytesEstimate(
            4000 / sample, 4000 / sample
        )
        assertEquals(15_376L, decodedBytes)
        // أسوأ تقريب قوة 2: مصدر 8191 → 127px.
        val worstSample = coverHashSampleSize(8191, 8191)
        assertTrue(8191 / worstSample <= 127)
        assertTrue(
            bitmapBytesEstimate(
                8191 / worstSample, 8191 / worstSample
            ) <= 127L * 127L * 4L
        )
        assertEquals(1, coverHashSampleSize(64, 64))
        assertEquals(1, coverHashSampleSize(0, 0))
        println(
            "LMK coverHash before=4000000 after=$decodedBytes"
        )
    }

    @Test
    fun `artwork source bytes cap`() {
        assertTrue(artworkSourceBytesAcceptable(1L))
        assertTrue(
            artworkSourceBytesAcceptable(MAX_ARTWORK_SOURCE_BYTES)
        )
        assertFalse(
            artworkSourceBytesAcceptable(
                MAX_ARTWORK_SOURCE_BYTES + 1
            )
        )
        // سقف المجاور/اليدوي القديم 20MB مرفوض الآن.
        assertFalse(
            artworkSourceBytesAcceptable(20L * 1024 * 1024)
        )
        assertEquals(
            MAX_ARTWORK_SOURCE_BYTES, MAX_SIBLING_COVER_BYTES
        )
        assertFalse(artworkSourceBytesAcceptable(0L))
    }

    @Test
    fun `670 voiceprints clustering memory and coverage`() {
        // 10 متحدثين × 67 مقطعاً مكرر النمط = 670.
        val random = Random(42)
        val prints = (0 until 670).map { index ->
            val speaker = index % 10
            val vector = FloatArray(VOICEPRINT_DIM) { dim ->
                val base = if (dim == speaker) 1f else 0f
                base + (random.nextFloat() - 0.5f) * 0.02f
            }
            val norm = sqrt(
                vector.sumOf { (it * it).toDouble() }
            ).toFloat()
            for (i in vector.indices) vector[i] /= norm
            TrackVoiceprint(
                "audio_$index", vector, quality = 0.9f
            )
        }
        // أرقام الاحتفاظ المحسوبة لمكتبة 670:
        // بصمات float ‏670×192×4، ومصفوفة المسار
        // الدقيق ‏670×670×4 (670 ≤ سقف 700).
        assertEquals(
            514_560L, 670L * VOICEPRINT_DIM * 4L
        )
        assertEquals(1_795_600L, 670L * 670L * 4L)
        assertTrue(670 <= EXACT_CLUSTER_LIMIT)

        val start = System.nanoTime()
        val clusters = clusterVoiceprints(prints)
        val elapsedMs = (System.nanoTime() - start) / 1_000_000
        println(
            "LMK cluster670 elapsedMs=$elapsedMs " +
                "clusters=${clusters.size} " +
                "matrixBytes=${670L * 670L * 4L}"
        )
        assertEquals(670, clusters.sumOf { it.size })
        assertEquals(
            670, clusters.flatten().distinct().size
        )
        val big = clusters.filter {
            it.size >= MIN_ALBUM_CLUSTER_SIZE
        }
        assertEquals(10, big.size)
    }

    @Test
    fun `857 video artwork disk cache stays capped`() {
        // كاش الأغلفة على القرص كان مقيداً أصلاً
        // ويبقى: 2000 ملف و50MiB كحد أقصى مهما
        // تولّد من مصغّرات 857 فيديو.
        assertEquals(2000, MAX_ARTWORK_CACHE_FILES)
        assertEquals(
            50L * 1024 * 1024, MAX_ARTWORK_CACHE_BYTES
        )
        val files = (0 until 857).map { index ->
            ArtworkCacheFile(
                name = "vthumb_video_$index.jpg",
                sizeBytes = 100_000L,
                lastModifiedMs = index.toLong()
            )
        }
        val evictions = selectArtworkEvictions(
            files, MAX_ARTWORK_CACHE_FILES,
            MAX_ARTWORK_CACHE_BYTES
        )
        val remainingBytes = files.sumOf { it.sizeBytes } -
            evictions.sumOf { it.sizeBytes }
        assertTrue(remainingBytes <= MAX_ARTWORK_CACHE_BYTES)
        println(
            "LMK artworkDisk files=857 " +
                "remainingBytes=$remainingBytes " +
                "cap=$MAX_ARTWORK_CACHE_BYTES"
        )
    }
}
