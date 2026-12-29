package com.example.media

import com.example.ui.components.queueRowStateDescription
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

/**
 * دفعة batch7-library (مهام كونان 2048، 2074، 2156،
 * 2166، 2295، 2349، 2368) — اختبار انحدار لكل عيب.
 */
class Batch7LibraryTest {

    private fun repoFile(relative: String): String {
        var dir: File? =
            File(System.getProperty("user.dir")).absoluteFile
        repeat(6) {
            val base = dir ?: return@repeat
            for (candidate in listOf(
                File(base, relative),
                File(base, "app/$relative")
            )) {
                if (candidate.isFile) {
                    return candidate.readText()
                }
            }
            dir = base.parentFile
        }
        error("file not found: $relative")
    }

    // ---- 2048: استعادتان متتاليتان لا تبتلعان الحفظ ----

    @Test
    fun `deferred persist survives second restore starting first`() {
        val dispatcher = StandardTestDispatcher()
        val gate = RestoreGate()
        var saved = 0
        lateinit var scheduler: DeferredPersistScheduler
        scheduler = DeferredPersistScheduler(
            gate,
            CoroutineScope(dispatcher),
            dispatcher
        ) {
            // كما persist* في ViewModel: البوابة ترفض
            // أثناء استعادة فيُعاد التأجيل.
            if (!gate.runIfNotRestoring { saved++ }) {
                scheduler.schedule()
            }
        }

        assertTrue(gate.beginRestore())
        scheduler.schedule()
        scheduler.schedule()
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(0, saved)

        // انتهت الأولى وبدأت الثانية قبل تنفيذ بلوك
        // الحفظ المؤجل — العيب كان يبتلع إعادة الجدولة
        // هنا فيضيع الحفظ نهائياً.
        gate.endRestore()
        assertTrue(gate.beginRestore())
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(0, saved)

        gate.endRestore()
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(1, saved)
    }

    // ---- 2074: رابط منصة يوجّه لملف مباشر ----

    @Test
    fun `platform redirect inspection matches redownload source`() {
        val source = "https://platform.example/watch/42"
        val inspection = LinkInspectionResult(
            url = "https://cdn.example/file.mp4",
            isSupportedPlatformPage = false,
            platformName = "رابط مباشر",
            suggestedFileName = "file.mp4",
            mimeType = "video/mp4",
            contentLengthBytes = 1234L,
            supportsRange = true,
            detectedMediaType = MediaType.VIDEO,
            originUrl = source
        )
        assertTrue(
            redownloadInspectionMatches(source, inspection)
        )
        assertEquals(
            RedownloadDialogState.OPTIONS,
            resolveRedownloadDialogState(
                null,
                isInspecting = false,
                hasMatchingInspection = true
            )
        )
        assertTrue(
            redownloadFormatOptions(inspection).isNotEmpty()
        )
        // التوصيل في ViewModel: أصل الرابط يُمرَّر فعلاً
        // عند فحص الرابط المحلول، لا يبقى فارغاً.
        val vm = repoFile(
            "src/main/java/com/example/media/" +
                "MediaPlayerViewModel.kt"
        )
        assertTrue(
            vm.contains("originUrl = url,\n                cacheKey = url")
        )
    }

    // ---- 2156: دلالات صف الطابور ----

    @Test
    fun `queue row description carries position and current state`() {
        assertEquals(
            "المقطع 2 من 5، الجاري الآن، يُشغَّل",
            queueRowStateDescription(1, 5, true, true)
        )
        assertEquals(
            "المقطع 2 من 5، الجاري الآن، متوقف",
            queueRowStateDescription(1, 5, true, false)
        )
        // بقية الصفوف بلا حالة جارٍ.
        assertEquals(
            "المقطع 4 من 5",
            queueRowStateDescription(3, 5, false, true)
        )
        val sheet = repoFile(
            "src/main/java/com/example/ui/components/" +
                "QueueSheetDialog.kt"
        )
        assertTrue(sheet.contains("stateDescription ="))
        assertTrue(
            sheet.contains("نقل «\${item.title}» لأعلى")
        )
        assertTrue(
            sheet.contains(
                "إزالة «\${item.title}» من الطابور"
            )
        )
    }

    // ---- 2166: مسح SAF بلا عمود نوع/اسم ----

    @Test
    fun `missing saf columns or mime is partial failure`() {
        // غياب عمود النوع أو الاسم كغياب المعرّف.
        for ((id, name, mime) in listOf(
            Triple(-1, 1, 2),
            Triple(0, -1, 2),
            Triple(0, 1, -1)
        )) {
            try {
                requireFolderDocColumns(id, name, mime)
                fail("columns $id/$name/$mime must throw")
            } catch (_: IllegalStateException) {
                // متوقع: فشل قراءة معلن
            }
        }
        requireFolderDocColumns(0, 1, 2)

        // صف بلا معرّف، ومجلد/ملف بلا نوع وبلا اسم
        // قابل للتصنيف: فشل لا تخطٍّ صامت.
        for (entry in listOf(
            Triple(null, "song.mp3", "audio/mpeg"),
            Triple("d1", "album", ""),
            Triple("d2", "album", null),
            Triple("d3", "", FOLDER_DOC_MIME_DIR)
        )) {
            try {
                folderDocEntry(entry.first, entry.second, entry.third)
                fail("entry $entry must throw")
            } catch (_: IllegalStateException) {
                // متوقع
            }
        }

        // بلا نوع لكن باسم وسائط: يُجمَع بالامتداد.
        val byName = folderDocEntry("d4", "song.mp3", "")
        assertFalse(byName.isDirectory)
        assertEquals(
            MediaType.AUDIO,
            classifyFolderMedia(byName.name, byName.mimeType)
        )
        // مجلد سليم وملف غير وسائط بنوعه: بلا فشل.
        assertTrue(
            folderDocEntry(
                "d5", "album", FOLDER_DOC_MIME_DIR
            ).isDirectory
        )
        assertFalse(
            folderDocEntry("d6", "notes.txt", "text/plain")
                .isDirectory
        )

        // تكامل: مزوّد بلا نوع للمجلد الفرعي يجعل
        // المسح جزئياً معلناً (onFolderFailure) فلا
        // تُفرَّغ القائمة عند المزامنة.
        var failures = 0
        val found = collectFolderMediaDocs(
            "root",
            onFolderFailure = { failures++ }
        ) { parent ->
            if (parent == "root") {
                listOf(folderDocEntry("sub", "album", ""))
            } else {
                emptyList()
            }
        }
        assertTrue(found.isEmpty())
        assertEquals(1, failures)
    }

    // ---- 2295: واتساب على API 29 ----

    @Test
    fun `api29 legacy permission alone is not auto access`() {
        // إذن ممنوح ومجلد غير مقروء: لا تفعيل كاذب،
        // وزر منح SAF يظهر.
        val enabled = whatsAppAutoAccessEnabled(
            sdkInt = 29,
            externalStorageManager = false,
            legacyPermissionGranted = true,
            anyStatusDirReadable = false
        )
        assertFalse(enabled)
        val ui = whatsAppAccessUi(
            autoAccess = enabled,
            hasSafGrant = false
        )
        assertTrue(ui.showSeparateGrant)
        assertFalse(ui.showAutoEnabled)

        // مقروء فعلاً على 29: تفعيل صادق.
        assertTrue(
            whatsAppAutoAccessEnabled(29, false, true, true)
        )
        // قبل 29 الإذن القديم يكفي كما كان.
        assertTrue(
            whatsAppAutoAccessEnabled(28, false, true, false)
        )
        // 30+ بموافقة جميع الملفات وحدها.
        assertFalse(
            whatsAppAutoAccessEnabled(30, false, true, true)
        )
        assertTrue(
            whatsAppAutoAccessEnabled(35, true, false, false)
        )
    }

    // ---- 2349 + 2368: سير الدلتا ----

    @Test
    fun `delta workflow waits for apk and fails explicitly`() {
        val yml = repoFile(".github/workflows/delta-release.yml")
        // 2349: انتظار إرفاق APK الجديد بحدّ، لا تنزيل
        // فوري يفشل بسباق النشر.
        assertTrue(yml.contains("APK_READY"))
        assertTrue(yml.contains("seq 1 90"))
        // 2368: اختيار السابق بسكربت مستقر أقدم، وفشل
        // صريح عند غياب APK السابق لا exit 0 صامت.
        assertTrue(yml.contains("scripts/delta-prev-tag.py"))
        assertTrue(
            yml.contains("تعذّر توليد الفرق")
        )
        assertFalse(
            yml.contains("لا APK سابق بنفس الاسم")
        )
        // بوابة gzip وإعادة البناء من الرقعة باقية في
        // make-delta.py كما هي.
        val makeDelta = repoFile("scripts/make-delta.py")
        assertTrue(makeDelta.contains("transcode_gzip"))
        assertTrue(
            makeDelta.contains(
                "assert reconstruct(old, patch) == new"
            )
        )
    }
}
