package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * عيب كونان 2026-12-22: حفظ حالات واتساب جماعياً إذا
 * بدأت استعادة نسخة احتياطية منتصف الدفعة، كان يُعاد
 * فحص أول حالة متبقية فقط على سجل «محفوظة» والمكتبة
 * المستعادين ثم يُحدَّث جيل الاستعادة، فالحالات
 * التالية في خطة ما قبل الاستعادة تُنسخ دون إعادة
 * فحص ولو صارت محفوظة في الحالة المستعادة — نسخة
 * مكررة «(1)» رغم منع التكرار.
 *
 * المطلوب مثبتاً هنا: دفعة من 3 حالات واستعادة
 * منتصفها (بعد نسخ الأولى) تجعل الثانية والثالثة
 * محفوظتين مستعاداً — واحدة بسجل «محفوظة» والأخرى
 * بعنصر مكتبة — فلا تُنسخ أيٌّ منهما. وحارس مصدر
 * يثبت أن حلقة الحفظ نفسها تعيد تخطيط كل المتبقي
 * لا العنصر التالي وحده.
 */
class KonanWhatsAppRestoreRecheck20261222Test {

    private fun item(name: String, kind: WhatsAppStatusKind) =
        WhatsAppStatusItem(
            uri = "content://tree/$name",
            name = name,
            kind = kind,
            sizeBytes = 1_000L,
            modifiedMs = 1_700_000_000_000L,
            sourceLabel = "واتساب"
        )

    @Test
    fun restoreMidBatchRechecksEveryRemainingStatus() {
        val first = item("VID-1.mp4", WhatsAppStatusKind.VIDEO)
        val second = item("IMG-2.jpg", WhatsAppStatusKind.IMAGE)
        val third = item("VID-3.mp4", WhatsAppStatusKind.VIDEO)

        // خطة ما قبل الاستعادة: لا شيء محفوظ، الثلاثة تُنسخ.
        val plan = planWhatsAppStatusSave(
            items = listOf(first, second, third),
            savedKeys = emptySet(),
            libraryItemIds = emptySet()
        )
        assertEquals(listOf(first, second, third), plan.toSave)

        // نُسخت الأولى، ثم بدأت استعادة منتصف الدفعة
        // وانتهت: الثانية صارت في سجل «محفوظة»
        // المستعاد والثالثة في المكتبة المستعادة.
        val remaining = plan.toSave.drop(1)
        val replanned = replanWhatsAppStatusSaveAfterRestore(
            remaining = remaining,
            savedKeys = setOf(whatsAppStatusIdentityKey(second)),
            libraryItemIds = setOf(whatsAppStatusLibraryItemId(third))
        )
        assertEquals(
            "لا نسخة مكررة لأي متبقٍّ صار محفوظاً مستعاداً",
            emptyList<WhatsAppStatusItem>(), replanned.toSave
        )
        assertEquals(listOf(second, third), replanned.alreadySaved)
    }

    @Test
    fun restoreMidBatchStillCopiesRemainingNotSaved() {
        val first = item("VID-1.mp4", WhatsAppStatusKind.VIDEO)
        val second = item("IMG-2.jpg", WhatsAppStatusKind.IMAGE)
        val third = item("VID-3.mp4", WhatsAppStatusKind.VIDEO)

        // الاستعادة جعلت الثالثة وحدها محفوظة: الثانية
        // ما زالت تُنسخ، والثالثة وحدها تُستبعد — إعادة
        // الفحص لكل المتبقي لا إلغاء للدفعة كلها.
        val replanned = replanWhatsAppStatusSaveAfterRestore(
            remaining = listOf(second, third),
            savedKeys = setOf(whatsAppStatusIdentityKey(third)),
            libraryItemIds = emptySet()
        )
        assertEquals(listOf(second), replanned.toSave)
        assertEquals(listOf(third), replanned.alreadySaved)
        assertTrue(first.name.isNotEmpty())
    }

    @Test
    fun forcedSaveAfterRestoreStillCopiesAllRemaining() {
        val second = item("IMG-2.jpg", WhatsAppStatusKind.IMAGE)
        val third = item("VID-3.mp4", WhatsAppStatusKind.VIDEO)

        // الإجبار قرار المستخدم الصريح بإعادة النسخ:
        // إعادة التخطيط لا تلغيه.
        val replanned = replanWhatsAppStatusSaveAfterRestore(
            remaining = listOf(second, third),
            savedKeys = setOf(
                whatsAppStatusIdentityKey(second),
                whatsAppStatusIdentityKey(third)
            ),
            libraryItemIds = emptySet(),
            force = true
        )
        assertEquals(listOf(second, third), replanned.toSave)
        assertEquals(
            emptyList<WhatsAppStatusItem>(), replanned.alreadySaved
        )
    }

    @Test
    fun batchLoopReplansAllRemainingAfterRestore() {
        // حارس مصدر: حلقة الحفظ تعيد تخطيط الطابور
        // المتبقي كله عند اكتشاف استعادة، لا فحص عنصر
        // واحد ثم تحديث الجيل كما كان العيب.
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        var sourceFile: File? = null
        repeat(5) {
            val base = dir ?: return@repeat
            for (candidate in listOf(
                File(base, "src/main/java/com/example/media/MediaPlayerViewModel.kt"),
                File(base, "app/src/main/java/com/example/media/MediaPlayerViewModel.kt")
            )) {
                if (candidate.isFile) sourceFile = candidate
            }
            dir = base.parentFile
        }
        val source = sourceFile!!.readText()
        val batch = source.substringAfter(
            "private suspend fun saveWhatsAppStatusBatch"
        ).substringBefore("private fun recordWhatsAppStatusSaved")
        assertTrue(
            "الحلقة تعيد تخطيط كل المتبقي بعد الاستعادة",
            batch.contains(
                "replanWhatsAppStatusSaveAfterRestore(\n" +
                    "                        remaining,"
            )
        )
        assertTrue(
            "المتبقي يُستبدل بخطة ما بعد الاستعادة",
            batch.contains("remaining = replanned.toSave")
        )
    }
}
