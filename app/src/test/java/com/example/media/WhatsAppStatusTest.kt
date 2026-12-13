package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 22 (حزمة F) — منطق «حالات واتساب» النقي:
 * تصنيف فيديو/صورة/صوت، كشف مسارات .Statuses المعروفة
 * وأبائها، ترتيب الأحدث أولاً، ومنع تكرار الحفظ.
 */
class WhatsAppStatusTest {

    private fun item(
        name: String,
        kind: WhatsAppStatusKind,
        size: Long = 1_000L,
        modified: Long = 1_700_000_000_000L,
        uri: String = "content://tree/$name",
        source: String = "واتساب"
    ) = WhatsAppStatusItem(
        uri = uri,
        name = name,
        kind = kind,
        sizeBytes = size,
        modifiedMs = modified,
        sourceLabel = source
    )

    // ---- التصنيف ----

    @Test
    fun classifyByMimeFirst() {
        assertEquals(
            WhatsAppStatusKind.VIDEO,
            classifyWhatsAppStatus("VID-1", "video/mp4")
        )
        assertEquals(
            WhatsAppStatusKind.IMAGE,
            classifyWhatsAppStatus("IMG-1", "image/jpeg")
        )
        assertEquals(
            WhatsAppStatusKind.AUDIO,
            classifyWhatsAppStatus("AUD-1", "audio/ogg; codecs=opus")
        )
        // MIME يسبق الامتداد المضلّل.
        assertEquals(
            WhatsAppStatusKind.VIDEO,
            classifyWhatsAppStatus("x.jpg", "video/mp4")
        )
    }

    @Test
    fun classifyByExtensionWhenMimeMissingOrGeneric() {
        assertEquals(
            WhatsAppStatusKind.VIDEO,
            classifyWhatsAppStatus("VID-20261213-WA0001.mp4", "")
        )
        assertEquals(
            WhatsAppStatusKind.IMAGE,
            classifyWhatsAppStatus("IMG-20261213-WA0002.JPG", "application/octet-stream")
        )
        assertEquals(
            WhatsAppStatusKind.IMAGE,
            classifyWhatsAppStatus("sticker.webp", "")
        )
        // opus صيغة صوت واتساب، وليست في قائمة المكتبة أصلاً.
        assertEquals(
            WhatsAppStatusKind.AUDIO,
            classifyWhatsAppStatus("AUD-20261213-WA0003.opus", "")
        )
        assertEquals(
            WhatsAppStatusKind.AUDIO,
            classifyWhatsAppStatus("voice.m4a", "")
        )
    }

    @Test
    fun classifyRejectsNonMediaAndHidden() {
        assertNull(classifyWhatsAppStatus(".nomedia", ""))
        assertNull(classifyWhatsAppStatus(".hidden.mp4", "video/mp4"))
        assertNull(classifyWhatsAppStatus("notes.txt", "text/plain"))
        assertNull(classifyWhatsAppStatus("", ""))
        assertNull(classifyWhatsAppStatus("   ", "video/mp4"))
    }

    // ---- كشف المسارات ----

    @Test
    fun knownStatusPathsResolveToTheirSource() {
        assertEquals(
            "واتساب",
            whatsAppStatusSourceForPath(
                "Android/media/com.whatsapp/WhatsApp/Media/.Statuses"
            )?.label
        )
        assertEquals(
            "واتساب أعمال",
            whatsAppStatusSourceForPath(
                "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/.Statuses"
            )?.label
        )
        assertEquals(
            "واتساب",
            whatsAppStatusSourceForPath("WhatsApp/Media/.Statuses")?.label
        )
        assertEquals(
            "واتساب أعمال",
            whatsAppStatusSourceForPath(
                "WhatsApp Business/Media/.Statuses"
            )?.label
        )
        assertNull(whatsAppStatusSourceForPath("Download"))
        assertNull(whatsAppStatusSourceForPath(""))
        assertNull(
            whatsAppStatusSourceForPath("Android/media/com.other/Media/.Statuses")
        )
    }

    @Test
    fun parentGrantResolvesDownToStatusesDir() {
        // منح مجلد Media أو WhatsApp بدل .Statuses نفسه.
        assertEquals(
            "واتساب",
            whatsAppStatusSourceForPath(
                "Android/media/com.whatsapp/WhatsApp/Media"
            )?.label
        )
        assertEquals(
            "Android/media/com.whatsapp/WhatsApp/Media/.Statuses",
            statusesDirPathUnder(
                "Android/media/com.whatsapp/WhatsApp/Media"
            )
        )
        assertEquals(
            "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/.Statuses",
            statusesDirPathUnder(
                "Android/media/com.whatsapp.w4b/WhatsApp Business"
            )
        )
        // الممنوح هو .Statuses نفسه: يبقى كما هو.
        assertEquals(
            "WhatsApp/Media/.Statuses",
            statusesDirPathUnder("WhatsApp/Media/.Statuses")
        )
        // مجلد مخصص: محاولة .Statuses تحته.
        assertEquals(
            "MyFolder/.Statuses",
            statusesDirPathUnder("MyFolder")
        )
    }

    @Test
    fun docIdRelativePathStripsVolume() {
        assertEquals(
            "Android/media/com.whatsapp/WhatsApp/Media/.Statuses",
            relativePathFromStatusDocId(
                "primary:Android/media/com.whatsapp/WhatsApp/Media/.Statuses"
            )
        )
        assertEquals(
            "WhatsApp/Media/.Statuses",
            relativePathFromStatusDocId("primary:WhatsApp/Media/.Statuses/")
        )
        assertTrue(isStatusesDirPath("WhatsApp/Media/.Statuses"))
        assertFalse(isStatusesDirPath("WhatsApp/Media"))
    }

    // ---- الترتيب والتصفية ----

    @Test
    fun sortNewestFirstWithStableTieBreak() {
        val old = item("b.mp4", WhatsAppStatusKind.VIDEO, modified = 100)
        val newest = item("z.mp4", WhatsAppStatusKind.VIDEO, modified = 300)
        val tieA = item("a.mp4", WhatsAppStatusKind.VIDEO, modified = 200)
        val tieB = item("c.mp4", WhatsAppStatusKind.VIDEO, modified = 200)
        assertEquals(
            listOf(newest, tieA, tieB, old),
            sortWhatsAppStatuses(listOf(old, tieB, newest, tieA))
        )
    }

    @Test
    fun filterByKindKeepsOrderAndNullMeansAll() {
        val video = item("v.mp4", WhatsAppStatusKind.VIDEO, modified = 3)
        val image = item("i.jpg", WhatsAppStatusKind.IMAGE, modified = 2)
        val audio = item("a.opus", WhatsAppStatusKind.AUDIO, modified = 1)
        val all = listOf(video, image, audio)
        assertEquals(all, filterWhatsAppStatuses(all, null))
        assertEquals(
            listOf(image),
            filterWhatsAppStatuses(all, WhatsAppStatusKind.IMAGE)
        )
        assertTrue(
            filterWhatsAppStatuses(
                listOf(video), WhatsAppStatusKind.AUDIO
            ).isEmpty()
        )
    }

    // ---- منع التكرار ----

    @Test
    fun identityKeyStableAcrossRescanAndSources() {
        val fromWhatsApp = item("VID-1.mp4", WhatsAppStatusKind.VIDEO)
        val fromBusiness = item(
            "VID-1.mp4", WhatsAppStatusKind.VIDEO,
            uri = "content://other-tree/VID-1.mp4",
            source = "واتساب أعمال"
        )
        assertEquals(
            whatsAppStatusIdentityKey(fromWhatsApp),
            whatsAppStatusIdentityKey(fromBusiness)
        )
        // حجم أو وقت مختلف = حالة مختلفة ولو تشابه الاسم.
        assertNotEquals(
            whatsAppStatusIdentityKey(fromWhatsApp),
            whatsAppStatusIdentityKey(
                fromWhatsApp.copy(sizeBytes = 2_000L)
            )
        )
        assertNotEquals(
            whatsAppStatusIdentityKey(fromWhatsApp),
            whatsAppStatusIdentityKey(
                fromWhatsApp.copy(modifiedMs = 42L)
            )
        )
    }

    @Test
    fun dedupeKeepsFirstOccurrence() {
        val first = item("VID-1.mp4", WhatsAppStatusKind.VIDEO)
        val duplicate = item(
            "VID-1.mp4", WhatsAppStatusKind.VIDEO,
            uri = "content://other/VID-1.mp4",
            source = "واتساب أعمال"
        )
        val other = item("IMG-1.jpg", WhatsAppStatusKind.IMAGE)
        assertEquals(
            listOf(first, other),
            dedupeWhatsAppStatuses(listOf(first, duplicate, other))
        )
    }

    @Test
    fun libraryItemIdIsDeterministicPerStatus() {
        val status = item("VID-1.mp4", WhatsAppStatusKind.VIDEO)
        assertEquals(
            whatsAppStatusLibraryItemId(status),
            whatsAppStatusLibraryItemId(
                status.copy(uri = "content://elsewhere/VID-1.mp4")
            )
        )
        assertTrue(whatsAppStatusLibraryItemId(status).startsWith("wa_"))
        assertNotEquals(
            whatsAppStatusLibraryItemId(status),
            whatsAppStatusLibraryItemId(
                item("VID-2.mp4", WhatsAppStatusKind.VIDEO)
            )
        )
    }

    @Test
    fun savedDetectionByRegistryOrLibrary() {
        val status = item("IMG-1.jpg", WhatsAppStatusKind.IMAGE)
        assertFalse(isWhatsAppStatusSaved(status, emptySet(), emptySet()))
        assertTrue(
            isWhatsAppStatusSaved(
                status,
                setOf(whatsAppStatusIdentityKey(status)),
                emptySet()
            )
        )
        assertTrue(
            isWhatsAppStatusSaved(
                status,
                emptySet(),
                setOf(whatsAppStatusLibraryItemId(status))
            )
        )
    }

    @Test
    fun savePlanExcludesSavedAndBatchDuplicates() {
        val fresh = item("VID-1.mp4", WhatsAppStatusKind.VIDEO)
        val freshDuplicate = fresh.copy(
            uri = "content://other/VID-1.mp4",
            sourceLabel = "واتساب أعمال"
        )
        val savedImage = item("IMG-1.jpg", WhatsAppStatusKind.IMAGE)
        val savedVideo = item("VID-2.mp4", WhatsAppStatusKind.VIDEO)
        val plan = planWhatsAppStatusSave(
            items = listOf(fresh, freshDuplicate, savedImage, savedVideo),
            savedKeys = setOf(whatsAppStatusIdentityKey(savedImage)),
            libraryItemIds = setOf(
                whatsAppStatusLibraryItemId(savedVideo)
            )
        )
        assertEquals(listOf(fresh), plan.toSave)
        assertEquals(
            listOf(savedImage, savedVideo), plan.alreadySaved
        )
    }

    // ---- اسم/نوع النسخة المحفوظة ----

    @Test
    fun saveFileNameSanitizesAndCompletesExtension() {
        assertEquals(
            "VID-1.mp4",
            whatsAppStatusSaveFileName(
                item("VID-1.mp4", WhatsAppStatusKind.VIDEO)
            )
        )
        assertEquals(
            "حالة_خاصة.jpg",
            whatsAppStatusSaveFileName(
                item("حالة/خاصة", WhatsAppStatusKind.IMAGE)
            )
        )
        assertEquals(
            "voice.opus",
            whatsAppStatusSaveFileName(
                item("voice", WhatsAppStatusKind.AUDIO)
            )
        )
    }

    @Test
    fun mimeTypeAndLibraryTypePerKind() {
        assertEquals(
            "video/mp4",
            whatsAppStatusMimeType(
                item("v.mp4", WhatsAppStatusKind.VIDEO)
            )
        )
        assertEquals(
            "image/jpeg",
            whatsAppStatusMimeType(
                item("i.jpg", WhatsAppStatusKind.IMAGE)
            )
        )
        assertEquals(
            "audio/opus",
            whatsAppStatusMimeType(
                item("a.opus", WhatsAppStatusKind.AUDIO)
            )
        )
        assertEquals(
            MediaType.VIDEO,
            whatsAppStatusMediaType(WhatsAppStatusKind.VIDEO)
        )
        assertEquals(
            MediaType.AUDIO,
            whatsAppStatusMediaType(WhatsAppStatusKind.AUDIO)
        )
        // الصورة لا نوع لها في المكتبة — حفظها تنزيلات فقط.
        assertNull(whatsAppStatusMediaType(WhatsAppStatusKind.IMAGE))
    }

    // ---- عمر الحالة وترميز الاستئناف ----

    @Test
    fun ageLabelHonest() {
        val now = 1_700_000_000_000L
        assertEquals("الآن", whatsAppStatusAgeLabel(now, now - 30_000))
        assertEquals(
            "قبل 5 دقيقة",
            whatsAppStatusAgeLabel(now, now - 5 * 60_000)
        )
        assertEquals(
            "قبل ساعة",
            whatsAppStatusAgeLabel(now, now - 60 * 60_000)
        )
        assertEquals(
            "قبل 3 ساعة",
            whatsAppStatusAgeLabel(now, now - 3 * 60 * 60_000)
        )
        assertEquals(
            "قبل يوم",
            whatsAppStatusAgeLabel(now, now - 25 * 60 * 60_000)
        )
        assertEquals("", whatsAppStatusAgeLabel(now, 0))
        assertEquals("", whatsAppStatusAgeLabel(now, now + 60_000))
    }

    @Test
    fun pendingParamRoundTrip() {
        val status = item(
            "VID-1.mp4", WhatsAppStatusKind.VIDEO
        ).copy(durationMs = 30_000L)
        assertEquals(
            status,
            decodeWhatsAppStatusParam(encodeWhatsAppStatusParam(status))
        )
        assertNull(decodeWhatsAppStatusParam("garbage"))
        assertNull(decodeWhatsAppStatusParam(""))
    }
}
