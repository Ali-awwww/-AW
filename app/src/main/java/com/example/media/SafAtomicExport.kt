package com.example.media

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/**
 * الجولة 25 (حزمة D) — كتابة تصدير SAF ذرية المعنى
 * (باقٍ موثّق من الجولة 24: «كتابة تصدير SAF ليست
 * ذرية»).
 *
 * المشكلة: `openOutputStream(uri, "wt")` يقصّ الملف
 * الهدف فور فتحه؛ فشلٌ في منتصف الكتابة (امتلاء،
 * مزوّد سحابي انقطع، موت العملية) كان يترك ملفاً
 * ناقصاً يبدو نسخاً احتياطياً ويدمّر النسخ السابق
 * إن اختار المستخدم الكتابة فوقه — ولا يُكتشف إلا
 * عند الاستعادة بعد أشهر.
 *
 * SAF لا يمنح إعادة تسمية فوق ملف قائم بضمان
 * (CreateDocument يعطي رابط ملف واحد بلا مجلد أبٍ
 * ممنوح لصنع جارٍ مؤقت ثم تبديله)، فالذرية هنا
 * بأقوى معنى متاح وبصدق:
 * 1. البايتات الجديدة تُجمَّع أولاً في ملف داخلي
 *    مؤقت وتُزامَن (`fd.sync`) ويُتحقق من بصمتها —
 *    لا يُمسّ الهدف قبل اكتمال الجديد محلياً.
 * 2. محتوى الهدف السابق يُحفَظ داخلياً (بسقف حجم)
 *    قبل أي قصّ.
 * 3. يُكتب الجديد إلى الهدف ويُقرأ راجعاً وتُقارَن
 *    بصمته؛ عدم تطابق = فشل مؤكد لا نجاح مدّعى.
 * 4. عند أي فشل يُستعاد السابق كما كان (أو يُفرَّغ
 *    الملف الجديد الذي صنعه المنتقي) فيبقى الهدف
 *    إما الجديد الكامل أو السابق الكامل — لا ناقصاً
 *    متنكراً. إن تعذّرت الاستعادة نفسها يُقال ذلك
 *    صراحة في النتيجة فلا رسالة مطمئنة كاذبة.
 * 5. موت العملية في منتصف النسخ إلى الهدف: سجل
 *    الاستئناف الخلفي يعيد التصدير كاملاً عند
 *    الإقلاع التالي فيكتمل الملف؛ بين الموت
 *    والإقلاع قد يكون الهدف ناقصاً — حدّ صادق
 *    لما يتيحه SAF، لا ادّعاء ذرية نظام ملفات.
 *
 * قراءة راجعة متعذرة (مزوّد لا يتيح القراءة على
 * منحة الكتابة) مع كتابة اكتملت بلا استثناء:
 * نجاح غير مُتحقق منه يُعلَن كما هو
 * ([SafExportOutcome.WRITTEN_UNVERIFIED]) بدل
 * التراجع عن كتابة سليمة ظاهرياً أو ادّعاء تحقق
 * لم يحدث.
 */
enum class SafExportOutcome {
    /** كُتب وقُرئ راجعاً وبصمته مطابقة. */
    WRITTEN_VERIFIED,

    /** كُتب بلا استثناء لكن القراءة الراجعة تعذّرت. */
    WRITTEN_UNVERIFIED,

    /** فشل، والسابق أُعيد كما كان (أو فُرّغ الجديد). */
    FAILED_PREVIOUS_RESTORED,

    /**
     * فشل ولم يمكن إثبات سلامة السابق: كان أكبر من
     * سقف الحفظ أو غير قابل للقراءة قبل الكتابة،
     * أو فشلت استعادته. الهدف قد يكون ناقصاً.
     */
    FAILED_PREVIOUS_AT_RISK
}

data class SafExportResult(
    val outcome: SafExportOutcome,
    /** بايتات الجديد المكتوبة (عند النجاح). */
    val writtenBytes: Long = 0L
) {
    val succeeded: Boolean
        get() = outcome == SafExportOutcome.WRITTEN_VERIFIED ||
            outcome == SafExportOutcome.WRITTEN_UNVERIFIED
}

/** بصمة SHA-256 لتدفق، مع عدّ البايتات — بلا تحميله كله. */
internal fun sha256AndLength(input: InputStream): Pair<String, Long> {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    var total = 0L
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        if (read == 0) continue
        digest.update(buffer, 0, read)
        total += read
    }
    val hex = digest.digest().joinToString("") { "%02x".format(it) }
    return hex to total
}

/** حالة محتوى الهدف قبل الكتابة. */
private enum class PreviousState {
    /** حُفظ داخلياً كاملاً (قد يكون فارغاً: ملف جديد). */
    PRESERVED,

    /** أكبر من سقف الحفظ — لا نسخة منه عندنا. */
    TOO_LARGE,

    /** تعذّرت قراءته قبل الكتابة أصلاً. */
    UNREADABLE
}

/**
 * ينفّذ الكتابة الذرية المعنى كما في توثيق الملف.
 * الدوال المحقونة هي طبقة SAF النحيفة عند المستدعي
 * (فتح قراءة/كتابة للهدف وحذفه)، فيُختبر المنطق
 * كله بتدفقات وهمية دون Android.
 *
 * [openOutput] يجب أن يقصّ الهدف عند الفتح
 * (`"wt"` في SAF) — الاستعادة تعتمد ذلك لتفريغ
 * ملف جديد فشلت كتابته.
 */
fun atomicSafWrite(
    newBytes: ByteArray,
    stagingDir: File,
    maxPreserveBytes: Long,
    openInput: () -> InputStream?,
    openOutput: () -> OutputStream?,
    deleteTarget: () -> Boolean = { false }
): SafExportResult {
    // الجولة 27 (حزمة D): موت العملية منتصف تصدير
    // سابق يترك ملفي تجميع يتيمين في الذاكرة المؤقتة
    // (أحدهما نسخة من النسخ الاحتياطي السابق كاملة) —
    // يُكنسان عند بدء التصدير التالي؛ تصدير واحد فقط
    // يجري في أي وقت (حارسا _backupBusy والمهمة
    // الخلفية) فلا ملف تجميع حي يُحذف.
    stagingDir.listFiles()?.forEach { orphan ->
        if (orphan.isFile &&
            orphan.name.startsWith("saf-export-") &&
            orphan.name.endsWith(".tmp")
        ) {
            runCatching { orphan.delete() }
        }
    }
    val stamp = System.nanoTime().toString()
    val stagedNew = File(stagingDir, "saf-export-new-$stamp.tmp")
    val stagedPrevious = File(stagingDir, "saf-export-prev-$stamp.tmp")
    try {
        // 1) تجميع الجديد داخلياً والتحقق منه قبل
        //    مسّ الهدف إطلاقاً.
        val newHash = MessageDigest.getInstance("SHA-256")
            .digest(newBytes)
            .joinToString("") { "%02x".format(it) }
        FileOutputStream(stagedNew).use { out ->
            out.write(newBytes)
            out.flush()
            runCatching { out.fd.sync() }
        }
        val (stagedHash, stagedLength) =
            FileInputStream(stagedNew).use { sha256AndLength(it) }
        if (stagedHash != newHash ||
            stagedLength != newBytes.size.toLong()
        ) {
            // الجديد نفسه لم يُجمَع سليماً محلياً —
            // الهدف لم يُمسّ فالسابق سليم يقيناً.
            return SafExportResult(
                SafExportOutcome.FAILED_PREVIOUS_RESTORED
            )
        }

        // 2) حفظ السابق قبل القصّ.
        val previousState = preservePrevious(
            stagedPrevious, maxPreserveBytes, openInput
        )

        // 3) الكتابة إلى الهدف ثم القراءة الراجعة.
        // الجولة 34 (حزمة ج، عيب كونان): هل فُتح
        // الإخراج فعلاً فقُصّ الهدف؟ فشل الفتح نفسه
        // (مزوّد رفض/منحة ماتت) لا يمسّ الهدف، فحذف
        // «الناقص» بعده كان يحذف سابقاً سليماً كاملاً
        // لم يُقصّ أصلاً حين كان أكبر من سقف الحفظ أو
        // غير مقروء.
        var targetOpened = false
        val writeOk = runCatching {
            val output = openOutput()
                ?: throw IllegalStateException("no output stream")
            targetOpened = true
            output.use { out ->
                FileInputStream(stagedNew).use { input ->
                    input.copyTo(out)
                }
                out.flush()
                if (out is FileOutputStream) {
                    runCatching { out.fd.sync() }
                }
            }
        }.isSuccess
        if (writeOk) {
            val readBack = runCatching {
                val input = openInput() ?: return@runCatching null
                input.use { sha256AndLength(it) }
            }.getOrNull()
            when {
                readBack == null -> return SafExportResult(
                    SafExportOutcome.WRITTEN_UNVERIFIED,
                    writtenBytes = newBytes.size.toLong()
                )
                readBack.first == newHash &&
                    readBack.second == newBytes.size.toLong() ->
                    return SafExportResult(
                        SafExportOutcome.WRITTEN_VERIFIED,
                        writtenBytes = newBytes.size.toLong()
                    )
                // قراءة راجعة بمحتوى مختلف: فشل مؤكد
                // (قصّ صامت عند المزوّد) — استعادة.
                else -> Unit
            }
        }

        // 4) فشل: إن لم يُفتح الإخراج أصلاً فالهدف لم
        // يُمسّ والسابق باقٍ كما كان يقيناً — لا حذف
        // ولا استعادة ولا خطر معلن.
        if (!targetOpened) {
            return SafExportResult(
                SafExportOutcome.FAILED_PREVIOUS_RESTORED
            )
        }
        // استعادة السابق إن كان محفوظاً.
        if (previousState == PreviousState.PRESERVED) {
            val restored = runCatching {
                val output = openOutput()
                    ?: throw IllegalStateException("no output stream")
                output.use { out ->
                    FileInputStream(stagedPrevious).use { input ->
                        input.copyTo(out)
                    }
                    out.flush()
                    if (out is FileOutputStream) {
                        runCatching { out.fd.sync() }
                    }
                }
            }.isSuccess
            // الجولة 30 (حزمة D، صيد أخطاء): نجاح كتابة
            // الاستعادة بلا استثناء كان يُعلَن «السابق
            // بقي كما كان» — والمزوّد الذي قصّ الكتابة
            // الأولى صامتاً يقصّ كتابة الاستعادة صامتاً
            // أيضاً فيبقى السابق ناقصاً متنكراً بنجاح.
            // الاستعادة تُتحقق بقراءة راجعة وبصمة
            // السابق المحفوظ كالكتابة الجديدة تماماً؛
            // تعذّر القراءة/عدم التطابق = خطر معلن لا
            // اطمئنان كاذب (القراءة نجحت قبل الكتابة
            // فهي متاحة عند هذا المزوّد أصلاً).
            val previousHash = FileInputStream(stagedPrevious)
                .use { sha256AndLength(it) }
            val restoredVerified = restored && runCatching {
                val input = openInput()
                    ?: return@runCatching false
                input.use { sha256AndLength(it) } == previousHash
            }.getOrDefault(false)
            if (restoredVerified) {
                return SafExportResult(
                    SafExportOutcome.FAILED_PREVIOUS_RESTORED
                )
            }
        } else {
            // لا سابق محفوظ عندنا: حذف الناقص المتنكر
            // أفضل من بقائه، وإن تعذّر يُقال الخطر.
            runCatching { deleteTarget() }
        }
        return SafExportResult(
            SafExportOutcome.FAILED_PREVIOUS_AT_RISK
        )
    } finally {
        runCatching { stagedNew.delete() }
        runCatching { stagedPrevious.delete() }
    }
}

/** ينسخ محتوى الهدف الحالي إلى [stagedPrevious] بسقف. */
private fun preservePrevious(
    stagedPrevious: File,
    maxPreserveBytes: Long,
    openInput: () -> InputStream?
): PreviousState {
    val input = runCatching { openInput() }.getOrNull()
        ?: return PreviousState.UNREADABLE
    return try {
        var total = 0L
        var tooLarge = false
        FileOutputStream(stagedPrevious).use { out ->
            input.use { source ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = source.read(buffer)
                    if (read < 0) break
                    if (read == 0) continue
                    total += read
                    if (total > maxPreserveBytes) {
                        tooLarge = true
                        break
                    }
                    out.write(buffer, 0, read)
                }
            }
            out.flush()
            runCatching { out.fd.sync() }
        }
        if (tooLarge) {
            runCatching { stagedPrevious.delete() }
            PreviousState.TOO_LARGE
        } else {
            PreviousState.PRESERVED
        }
    } catch (_: Exception) {
        runCatching { stagedPrevious.delete() }
        PreviousState.UNREADABLE
    }
}
