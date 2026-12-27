package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * دفعة batch2-scan (2026-12-27): 101 مسح Android 7–9
 * (RELATIVE_PATH في الإسقاط بلا حارس SDK)، 112 فشل
 * استعلام نوع يُعلَن في النتيجة وصفّه، 116 خصوصية
 * إغلاق المتصفح الداخلي (WebStorage/كاش/سجلّ)،
 * 2997 كراش موت عملية عرض WebView.
 */
class Batch2ScanBrowserTest {

    private fun mainSource(relative: String): String {
        var dir: File? =
            File(System.getProperty("user.dir")).absoluteFile
        repeat(5) {
            val base = dir ?: return@repeat
            for (candidate in listOf(
                File(base, "src/main/java/$relative"),
                File(base, "app/src/main/java/$relative")
            )) {
                if (candidate.isFile) return candidate.readText()
            }
            dir = base.parentFile
        }
        error("source not found: $relative")
    }

    // ---- 101: الإسقاط بحارس SDK ----

    @Test
    fun `scan projection omits relative path before api 29`() {
        for (sdk in listOf(24, 26, 28)) {
            assertFalse(
                "audio sdk=$sdk",
                audioScanColumns(sdk).contains("relative_path")
            )
            assertFalse(
                "video sdk=$sdk",
                videoScanColumns(sdk).contains("relative_path")
            )
            // DATA حاضر دائماً — منه يُشتقّ المجلد قبل 29.
            assertTrue(audioScanColumns(sdk).contains("_data"))
            assertTrue(videoScanColumns(sdk).contains("_data"))
        }
        for (sdk in listOf(29, 33, 35)) {
            assertTrue(audioScanColumns(sdk).contains("relative_path"))
            assertTrue(videoScanColumns(sdk).contains("relative_path"))
        }
    }

    @Test
    fun `folder derived from data path when relative path absent`() {
        assertEquals(
            "Music/Rock/",
            scanRowRelativeFolder(
                null, "/storage/emulated/0/Music/Rock/song.mp3"
            )
        )
        assertEquals(
            "Movies/",
            scanRowRelativeFolder(
                null, "/storage/1234-5678/Movies/clip.mp4"
            )
        )
        // ملف في جذر التخزين: صيغة RELATIVE_PATH «/».
        assertEquals(
            "/",
            scanRowRelativeFolder(
                null, "/storage/emulated/0/song.mp3"
            )
        )
        // قيمة العمود نفسها تُفضَّل على الاشتقاق.
        assertEquals(
            "Music/",
            scanRowRelativeFolder(
                "Music/", "/storage/emulated/0/Other/song.mp3"
            )
        )
        // خارج جذور التخزين: لا مجلد مخترَع.
        assertNull(scanRowRelativeFolder(null, "/mnt/elsewhere/song.mp3"))
        assertNull(scanRowRelativeFolder(null, null))
        assertNull(scanRowRelativeFolder("  ", ""))
    }

    @Test
    fun `scanned item folder and exclusion work from data alone`() {
        val row = MediaStoreRow(
            mediaId = 7,
            displayName = "song.mp3",
            title = "song",
            artist = null,
            album = null,
            durationMs = 0,
            sizeBytes = 0,
            dateAddedSecs = 0,
            dataPath = "/storage/emulated/0/Music/Ringtones/song.mp3",
            mimeType = "audio/mpeg",
            mediaType = MediaType.AUDIO,
            relativePath = scanRowRelativeFolder(
                null,
                "/storage/emulated/0/Music/Ringtones/song.mp3"
            )
        )
        assertEquals("Music/Ringtones/", row.toMediaItem().folderPath)
        val (kept, excludedIds) = filterExcludedRows(
            listOf(row),
            setOf(folderExclusionKey("Music/Ringtones/"))
        )
        assertTrue(kept.isEmpty())
        assertEquals(listOf("mediastore_audio_7"), excludedIds)
    }

    // ---- 112: فشل استعلام نوع يُعلَن صراحة ----

    @Test
    fun `result text announces each failed kind and never completeness`() {
        val both = mediaStoreScanResultText(
            MediaStoreScanState.Done(
                addedAudios = 0,
                addedVideos = 0,
                scannedTotal = 0,
                alreadyPresent = 0,
                rawScannedTotal = 0,
                audioQueryFailed = true,
                videoQueryFailed = true
            )
        )
        assertTrue(both.contains("تعذّر استعلام الصوت والفيديو"))
        assertFalse(both.contains("كل ما في الجهاز موجود"))

        val videoOnly = mediaStoreScanResultText(
            MediaStoreScanState.Done(
                addedAudios = 2,
                addedVideos = 0,
                scannedTotal = 2,
                alreadyPresent = 0,
                rawScannedTotal = 2,
                videoQueryFailed = true
            )
        )
        assertTrue(videoOnly.contains("تعذّر استعلام الفيديو"))
        assertFalse(videoOnly.contains("تعذّر استعلام الصوت"))
    }

    @Test
    fun `scan section has explicit failed kind row with rescan`() {
        val source = mainSource(
            "com/example/ui/components/MediaStoreScanSection.kt"
        )
        assertTrue(source.contains("media_store_query_failed_row"))
        assertTrue(source.contains("state.audioQueryFailed"))
        assertTrue(source.contains("state.videoQueryFailed"))
        assertTrue(source.contains("media_store_rescan_button"))
    }

    // ---- 116 + 2997: مصدر المتصفح الداخلي ----
    // سلوك المسح نفسه يُختبر Robolectric أدناه؛ هنا
    // حارس مصدر للتجاوز الذي لا يُقاد إلا بعملية عرض
    // حقيقية تموت (لا محاكاة صادقة له في وحدة).

    @Test
    fun `browser clears storage cache history and survives renderer death`() {
        val source = mainSource(
            "com/example/ui/screens/InAppBrowserScreen.kt"
        )
        // 116: WebStorage + كاش + سجلّ عند الإغلاق.
        assertTrue(source.contains("WebStorage.getInstance()"))
        assertTrue(source.contains("deleteAllData()"))
        assertTrue(source.contains("clearCache(true)"))
        assertTrue(source.contains("clearHistory()"))
        assertTrue(source.contains("clearWebViewSessionData("))
        // 2997: التجاوز يعيد true ويدمّر النسخة الميتة
        // ويصفّر المرجع ويعرض خطأ عربياً.
        assertTrue(source.contains("override fun onRenderProcessGone("))
        val goneBody = source.substringAfter(
            "override fun onRenderProcessGone("
        ).substringBefore("override fun onPageFinished")
        assertTrue(goneBody.contains("return true"))
        assertTrue(goneBody.contains("webViewRef = null"))
        assertTrue(goneBody.contains("view.destroy()"))
        assertTrue(goneBody.contains("clearWebViewSessionData("))
        assertTrue(goneBody.contains("توقّف عرض الصفحة"))
    }
}

/** 116 سلوكياً: مسح الجلسة يزيل الكوكيز المخزَّنة فعلاً. */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35])
class Batch2BrowserSessionRobolectricTest {

    @Test
    fun `clearing session data removes stored cookies`() {
        val app = androidx.test.core.app.ApplicationProvider
            .getApplicationContext<android.app.Application>()
        val manager = android.webkit.CookieManager.getInstance()
        manager.setCookie(
            "https://www.facebook.com",
            "c_user=456; Path=/"
        )
        manager.flush()
        assertTrue(
            manager.getCookie("https://www.facebook.com")
                ?.contains("c_user=456") == true
        )
        com.example.ui.screens.clearWebViewSessionData(
            android.webkit.WebView(app),
            manager,
            android.webkit.WebStorage.getInstance()
        )
        val after = manager.getCookie("https://www.facebook.com")
        assertTrue(after.isNullOrBlank())
    }
}
