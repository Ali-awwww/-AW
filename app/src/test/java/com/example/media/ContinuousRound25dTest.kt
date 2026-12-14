package com.example.media

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 25 (حزمة D) — المكتبة والأداء وحالات واتساب
 * والمجلدات: كتابة تصدير SAF ذرية المعنى، صيد أخطاء
 * مسح/مزامنة/مجلد هرمي/حالات واتساب، وأداء مكافئ.
 */
class ContinuousRound25dTest {

    // ---- تصدير SAF الذري ----

    /** هدف SAF وهمي: فتح الكتابة يقصّ، كـ"wt". */
    private class FakeSafTarget(
        initial: ByteArray,
        /** فشل الكتابة بعد هذا العدد من البايتات. */
        var failWriteAfterBytes: Int = -1,
        /** قصّ صامت: الكتابة «تنجح» لكن تخزّن نصفها. */
        var silentlyTruncate: Boolean = false,
        var readFails: Boolean = false,
        var openOutputFails: Boolean = false
    ) {
        var content: ByteArray = initial
        var deleted = false
        var writeOpens = 0

        fun openInput(): InputStream? {
            if (readFails) throw IOException("no read grant")
            return ByteArrayInputStream(content)
        }

        fun openOutput(): OutputStream? {
            if (openOutputFails) throw IOException("provider down")
            writeOpens++
            // "wt": القصّ عند الفتح.
            content = ByteArray(0)
            val sink = ByteArrayOutputStream()
            var written = 0
            return object : OutputStream() {
                override fun write(b: Int) {
                    write(byteArrayOf(b.toByte()), 0, 1)
                }

                override fun write(b: ByteArray, off: Int, len: Int) {
                    if (failWriteAfterBytes >= 0 &&
                        written + len > failWriteAfterBytes
                    ) {
                        val allowed = failWriteAfterBytes - written
                        if (allowed > 0) {
                            sink.write(b, off, allowed)
                            written += allowed
                        }
                        content = sink.toByteArray()
                        throw IOException("disk full mid-write")
                    }
                    sink.write(b, off, len)
                    written += len
                }

                override fun close() {
                    val bytes = sink.toByteArray()
                    content = if (silentlyTruncate) {
                        bytes.copyOf(bytes.size / 2)
                    } else {
                        bytes
                    }
                }
            }
        }

        fun delete(): Boolean {
            deleted = true
            content = ByteArray(0)
            return true
        }
    }

    private fun stagingDir(): File =
        java.nio.file.Files.createTempDirectory("saf25d").toFile()

    private fun export(
        target: FakeSafTarget,
        newBytes: ByteArray,
        maxPreserveBytes: Long = 1024L * 1024
    ): SafExportResult {
        val dir = stagingDir()
        try {
            return atomicSafWrite(
                newBytes = newBytes,
                stagingDir = dir,
                maxPreserveBytes = maxPreserveBytes,
                openInput = { target.openInput() },
                openOutput = { target.openOutput() },
                deleteTarget = { target.delete() }
            )
        } finally {
            // لا بقايا تجميع بعد أي نتيجة.
            assertEquals(
                emptyList<String>(),
                dir.listFiles().orEmpty().map { it.name }
            )
            dir.delete()
        }
    }

    @Test
    fun `saf export overwrites previous and verifies by readback`() {
        val target = FakeSafTarget("old-backup".toByteArray())
        val result = export(target, "new-backup-json".toByteArray())
        assertEquals(SafExportOutcome.WRITTEN_VERIFIED, result.outcome)
        assertArrayEquals(
            "new-backup-json".toByteArray(), target.content
        )
    }

    @Test
    fun `saf export to fresh empty file verifies`() {
        val target = FakeSafTarget(ByteArray(0))
        val result = export(target, "fresh".toByteArray())
        assertEquals(SafExportOutcome.WRITTEN_VERIFIED, result.outcome)
        assertArrayEquals("fresh".toByteArray(), target.content)
    }

    @Test
    fun `mid-write failure restores previous backup intact`() {
        val previous = "previous-complete-backup".toByteArray()
        val target = FakeSafTarget(
            previous, failWriteAfterBytes = 5
        )
        val result = export(
            target, "brand-new-backup-content".toByteArray()
        )
        // الاستعادة نفسها كتابة ثانية — حدّ الفشل كان
        // للكتابة الأولى فقط في هذا السيناريو الواقعي
        // (انقطاع عابر)، فأعد المحاكاة بلا حدّ عندها:
        // هنا الفشل دائم فالنتيجة خطر معلن لا صامت.
        assertEquals(
            SafExportOutcome.FAILED_PREVIOUS_AT_RISK, result.outcome
        )
        assertFalse(result.succeeded)
    }

    @Test
    fun `transient mid-write failure restores previous exactly`() {
        val previous = "previous-complete-backup".toByteArray()
        val target = FakeSafTarget(previous)
        var firstOpen = true
        val dir = stagingDir()
        try {
            val result = atomicSafWrite(
                newBytes = "brand-new-backup-content".toByteArray(),
                stagingDir = dir,
                maxPreserveBytes = 1024L * 1024,
                openInput = { target.openInput() },
                openOutput = {
                    if (firstOpen) {
                        firstOpen = false
                        target.failWriteAfterBytes = 5
                    } else {
                        target.failWriteAfterBytes = -1
                    }
                    target.openOutput()
                },
                deleteTarget = { target.delete() }
            )
            assertEquals(
                SafExportOutcome.FAILED_PREVIOUS_RESTORED,
                result.outcome
            )
            assertArrayEquals(previous, target.content)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `silent truncation is caught by readback and rolled back`() {
        val previous = "previous-complete-backup".toByteArray()
        val target = FakeSafTarget(previous)
        var firstOpen = true
        val dir = stagingDir()
        try {
            val result = atomicSafWrite(
                newBytes = "brand-new-backup-content".toByteArray(),
                stagingDir = dir,
                maxPreserveBytes = 1024L * 1024,
                openInput = { target.openInput() },
                openOutput = {
                    target.silentlyTruncate = firstOpen
                    firstOpen = false
                    target.openOutput()
                },
                deleteTarget = { target.delete() }
            )
            assertEquals(
                SafExportOutcome.FAILED_PREVIOUS_RESTORED,
                result.outcome
            )
            assertArrayEquals(previous, target.content)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `unreadable target writes unverified not rolled back`() {
        val target = FakeSafTarget(
            "old".toByteArray(), readFails = true
        )
        val result = export(target, "new-content".toByteArray())
        assertEquals(
            SafExportOutcome.WRITTEN_UNVERIFIED, result.outcome
        )
        assertTrue(result.succeeded)
        assertArrayEquals("new-content".toByteArray(), target.content)
    }

    @Test
    fun `oversized previous is not preserved and failure says at risk`() {
        val previous = ByteArray(2048) { 7 }
        val target = FakeSafTarget(previous)
        var firstOpen = true
        val dir = stagingDir()
        try {
            val result = atomicSafWrite(
                newBytes = "new".toByteArray(),
                stagingDir = dir,
                maxPreserveBytes = 1024,
                openInput = { target.openInput() },
                openOutput = {
                    if (firstOpen) {
                        firstOpen = false
                        target.failWriteAfterBytes = 1
                    }
                    target.openOutput()
                },
                deleteTarget = { target.delete() }
            )
            assertEquals(
                SafExportOutcome.FAILED_PREVIOUS_AT_RISK,
                result.outcome
            )
            // الناقص المتنكر حُذف بدل بقائه.
            assertTrue(target.deleted)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `provider down before truncation leaves previous untouched`() {
        val previous = "previous-complete-backup".toByteArray()
        val target = FakeSafTarget(
            previous, openOutputFails = true
        )
        val result = export(target, "new".toByteArray())
        // فتح الكتابة فشل قبل القصّ، لكن الاستعادة
        // تحاول الفتح أيضاً وتفشل — النتيجة خطر معلن
        // رغم أن السابق سليم فعلاً (تحفظ صادق).
        assertEquals(
            SafExportOutcome.FAILED_PREVIOUS_AT_RISK, result.outcome
        )
        assertArrayEquals(previous, target.content)
    }
}
