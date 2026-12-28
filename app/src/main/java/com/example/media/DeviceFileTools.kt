package com.example.media

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * محرك أدوات الملفات الفيزيائية (طلب علي 2026-12-27):
 * مجلدات حقيقية تظهر في مدير ملفات الهاتف، نقل/نسخ/إعادة
 * تسمية فعلية من المسار الأصلي، وتحديث MediaStore بعد كل
 * عملية. الحذف الافتراضي إلى سلة التطبيق (قابل للتراجع
 * [FILE_TRASH_RETENTION_DAYS] أيام) والحذف النهائي خيار
 * صريح في بطاقة التأكيد يبين العدد. كل عملية ناجحة تُسجَّل
 * في سجل عمليات بتراجع حيث يمكن.
 *
 * الصلاحيات: بوصول «جميع الملفات» القائم تعمل العمليات
 * مباشرة على التخزين؛ وبدونه يُجرَّب احتياط MediaStore
 * (نقل/إعادة تسمية بRELATIVE_PATH وDISPLAY_NAME للملفات
 * التي يملكها التطبيق، ونسخ بإدراج جديد)، وإلا خطأ عربي
 * مصنف بخطوة تالية — لا نجاح كاذب أبداً.
 */

/** احتياط MediaStore عند غياب وصول جميع الملفات. */
interface MediaStoreFileFallback {
    fun move(item: MediaItemData, destRelativeDir: String, newName: String): Boolean
    fun copy(item: MediaItemData, destRelativeDir: String, newName: String): Boolean
    fun rename(item: MediaItemData, newName: String): Boolean
}

data class DeviceFolderInspection(
    val relativePath: String,
    val exists: Boolean,
    val isDirectory: Boolean,
    val fileCount: Int,
    val totalBytes: Long,
    val truncated: Boolean = false
)

class DeviceFileEngine(
    private val storageRoot: File,
    private val trashDir: File,
    private val logFile: File,
    private val scanner: (List<String>) -> Unit = {},
    private val resolveItemFile: (MediaItemData) -> File? = ::defaultResolveItemFile,
    private val mediaStoreFallback: MediaStoreFileFallback? = null,
    private val extraAllowedSourceRoots: List<File> = emptyList()
) {
    // --------------------------------------------------------------
    // مسارات آمنة
    // --------------------------------------------------------------

    private fun fileFor(relativePath: String): File =
        File(storageRoot, relativePath)

    private fun relativeOf(file: File): String? {
        val root = storageRoot.canonicalFile
        val canonical = file.canonicalFile
        if (canonical == root) return ""
        val prefix = root.path + File.separator
        if (!canonical.path.startsWith(prefix)) return null
        return canonical.path.removePrefix(prefix).replace(File.separatorChar, '/')
    }

    /** مصدر آمن: داخل التخزين (لا نظام/بيانات تطبيقات) أو مجلد التطبيق. */
    private fun isSafeSource(file: File): Boolean {
        val canonical = file.canonicalFile
        if (extraAllowedSourceRoots.any {
                canonical.path.startsWith(it.canonicalFile.path + File.separator)
            }
        ) return true
        val relative = relativeOf(canonical) ?: return false
        if (relative.isEmpty()) return false
        val segments = relative.split('/')
        if (segments.any { it.startsWith(".") }) return false
        return validateDeviceRelativePath(relative) is DevicePathResult.Ok ||
            // ملف في جذر مسموح أو مجلد فرعي منه بأي عمق معقول:
            segments.first() in DEVICE_FILE_ALLOWED_ROOTS &&
            segments.none {
                it.lowercase() in setOf("android", "data", "obb", "system")
            }
    }

    private fun collectMediaPaths(dir: File, cap: Int = 2000): List<String> {
        if (!dir.exists()) return emptyList()
        if (dir.isFile) return listOf(dir.absolutePath)
        val out = mutableListOf<String>()
        dir.walkTopDown().forEach { f ->
            if (f.isFile && out.size < cap) out += f.absolutePath
        }
        return out
    }

    /**
     * اسم وجهة خالٍ فعلاً على القرص: قائمة المجلد أولاً ثم
     * تحقق وجود مباشر، فلا كتابة فوق موجود ولو اختلف ترميز
     * أسماء عربية بين قائمة المجلد ومسار المصدر.
     */
    private fun collisionFreeName(
        dir: File,
        desired: String,
        excludeName: String? = null
    ): String {
        val existing = dir.list()?.toList().orEmpty()
            .filterNot { it.equals(excludeName, ignoreCase = true) }
        var candidate = resolveCollisionName(existing, desired)
        var guard = 0
        while (File(dir, candidate).exists() &&
            !candidate.equals(excludeName, ignoreCase = true) &&
            guard++ < 1000
        ) {
            candidate = resolveCollisionName(existing + candidate, desired)
        }
        return candidate
    }

    fun inspectFolder(relativePath: String): DeviceFolderInspection {
        val dir = fileFor(relativePath)
        if (!dir.exists()) {
            return DeviceFolderInspection(relativePath, false, false, 0, 0)
        }
        if (!dir.isDirectory) {
            return DeviceFolderInspection(
                relativePath, true, false, 1, dir.length()
            )
        }
        var count = 0
        var bytes = 0L
        var truncated = false
        dir.walkTopDown().forEach { f ->
            if (f.isFile) {
                count++
                bytes += f.length()
                if (count >= 100_000) truncated = true
            }
        }
        return DeviceFolderInspection(
            relativePath, true, true, count, bytes, truncated
        )
    }

    // --------------------------------------------------------------
    // إنشاء/حذف/إعادة تسمية مجلد
    // --------------------------------------------------------------

    fun createFolder(relativePath: String): DeviceFileOutcome {
        val dir = fileFor(relativePath)
        if (dir.isDirectory) {
            return DeviceFileOutcome(
                relativePath, true, "المجلد موجود أصلاً: $relativePath"
            )
        }
        if (dir.exists()) {
            return deviceFileFailure(relativePath, "already_exists")
        }
        val created = runCatching { dir.mkdirs() }.getOrDefault(false)
        if (!created || !dir.isDirectory) {
            return deviceFileFailure(relativePath, "permission_all_files")
        }
        appendLog(
            DeviceFileOpKind.CREATE_FOLDER,
            "إنشاء مجلد $relativePath",
            listOf(FileUndoStep.RemoveCreatedFolder(relativePath))
        )
        return DeviceFileOutcome(
            relativePath, true, "أُنشئ المجلد الحقيقي $relativePath ويظهر في مدير الملفات"
        )
    }

    fun deleteFolder(relativePath: String, permanent: Boolean): DeviceFileOutcome {
        val dir = fileFor(relativePath)
        if (!dir.exists()) return deviceFileFailure(relativePath, "not_found")
        if (!dir.isDirectory) return deviceFileFailure(relativePath, "not_found")
        val inspection = inspectFolder(relativePath)
        val mediaPaths = collectMediaPaths(dir)
        return if (permanent) {
            val deleted = runCatching { dir.deleteRecursively() }.getOrDefault(false)
            if (!deleted || dir.exists()) {
                deviceFileFailure(relativePath, "permission_all_files")
            } else {
                scanner(mediaPaths)
                appendLog(
                    DeviceFileOpKind.DELETE_FOLDER,
                    "حذف نهائي لمجلد $relativePath (${inspection.fileCount} ملف)",
                    emptyList()
                )
                DeviceFileOutcome(
                    relativePath, true,
                    "حُذف المجلد نهائياً مع ${inspection.fileCount} ملفاً، وحُدّث MediaStore"
                )
            }
        } else {
            val stamp = System.currentTimeMillis().toString()
            val trashTarget = File(trashDir, "$stamp/$relativePath")
            val moved = moveFilePhysically(dir, trashTarget)
            if (!moved) {
                deviceFileFailure(relativePath, "permission_all_files")
            } else {
                scanner(mediaPaths)
                appendLog(
                    DeviceFileOpKind.DELETE_FOLDER,
                    "حذف مجلد $relativePath (${inspection.fileCount} ملف) إلى سلة التطبيق",
                    listOf(
                        FileUndoStep.RestoreFromTrash(
                            "$stamp/$relativePath", relativePath
                        )
                    )
                )
                DeviceFileOutcome(
                    relativePath, true,
                    "نُقل المجلد (${inspection.fileCount} ملف) إلى سلة التطبيق؛ " +
                        "يمكن التراجع، ويُحذف نهائياً بعد $FILE_TRASH_RETENTION_DAYS أيام"
                )
            }
        }
    }

    fun renameFolder(relativePath: String, newName: String): DeviceFileOutcome {
        val dir = fileFor(relativePath)
        if (!dir.isDirectory) return deviceFileFailure(relativePath, "not_found")
        val parentRel = relativePath.substringBeforeLast('/', "")
        val actualName = collisionFreeName(
            dir.parentFile ?: dir, newName, excludeName = dir.name
        )
        val destRel = if (parentRel.isEmpty()) actualName else "$parentRel/$actualName"
        if (destRel == relativePath) {
            return DeviceFileOutcome(relativePath, true, "الاسم نفسه أصلاً: $relativePath")
        }
        val oldMedia = collectMediaPaths(dir)
        val dest = fileFor(destRel)
        if (!moveFilePhysically(dir, dest)) {
            return deviceFileFailure(relativePath, "permission_all_files")
        }
        scanner(oldMedia + collectMediaPaths(dest))
        appendLog(
            DeviceFileOpKind.RENAME_FOLDER,
            "إعادة تسمية مجلد $relativePath إلى $destRel",
            listOf(FileUndoStep.MoveBack(destRel, relativePath))
        )
        val note = if (actualName != newName) {
            " (الاسم المطلوب مشغول فأخذ «$actualName» دون كتابة فوق موجود)"
        } else ""
        return DeviceFileOutcome(
            relativePath, true, "أُعيدت تسمية المجلد إلى $destRel$note وحُدّث MediaStore"
        )
    }

    // --------------------------------------------------------------
    // نقل/نسخ/إعادة تسمية ملف عنصر مكتبة
    // --------------------------------------------------------------

    fun moveOrCopyFile(
        item: MediaItemData,
        destRelativeDir: String,
        copy: Boolean
    ): DeviceFileOutcome {
        val label = item.title.ifBlank { item.id }
        val source = resolveItemFile(item)
            ?: return deviceFileFailure(label, "no_physical_path")
        if (!source.isFile) return deviceFileFailure(label, "not_found")
        if (!isSafeSource(source)) {
            return DeviceFileOutcome(
                label, false,
                "مسار الملف الأصلي خارج مكتبة المستخدم المسموحة فلم يُلمس",
                "path_root_not_allowed",
                "اختر ملفاً داخل Music/Download/Movies ونحوها."
            )
        }
        val sourceRel = relativeOf(source)
        if (!copy && sourceRel != null &&
            sourceRel.substringBeforeLast('/', "") == destRelativeDir
        ) {
            return deviceFileFailure(label, "same_location")
        }
        val destDir = fileFor(destRelativeDir)
        if (!destDir.isDirectory) {
            // إنشاء الوجهة ضمن العملية المؤكدة نفسها.
            val created = runCatching { destDir.mkdirs() }.getOrDefault(false)
            if (!created && !destDir.isDirectory && mediaStoreFallback == null) {
                return deviceFileFailure(label, "permission_all_files")
            }
        }
        val actualName = collisionFreeName(destDir, source.name)
        val dest = File(destDir, actualName)
        val destRel = "$destRelativeDir/$actualName"
        val physicalOk = if (copy) {
            if (dest.exists()) {
                return deviceFileFailure(label, "already_exists")
            }
            runCatching {
                source.inputStream().use { input ->
                    dest.outputStream().use { output -> input.copyTo(output) }
                }
                dest.isFile && dest.length() == source.length()
            }.getOrDefault(false).also { ok ->
                if (!ok) runCatching { dest.delete() }
            }
        } else {
            moveFilePhysically(source, dest)
        }
        if (!physicalOk) {
            // احتياط MediaStore لملفات يملكها التطبيق بلا وصول شامل.
            val fallbackOk = mediaStoreFallback?.let { fb ->
                runCatching {
                    if (copy) fb.copy(item, destRelativeDir, actualName)
                    else fb.move(item, destRelativeDir, actualName)
                }.getOrDefault(false)
            } ?: false
            if (!fallbackOk) {
                return deviceFileFailure(label, "mediastore_rejected")
            }
        }
        scanner(listOfNotNull(source.absolutePath, dest.absolutePath))
        val undo = when {
            copy -> listOf(FileUndoStep.RemoveCopy(destRel))
            sourceRel != null -> listOf(FileUndoStep.MoveBack(destRel, sourceRel))
            else -> emptyList()
        }
        appendLog(
            if (copy) DeviceFileOpKind.COPY_FILE else DeviceFileOpKind.MOVE_FILE,
            "${if (copy) "نسخ" else "نقل"} «$label» إلى $destRel",
            undo
        )
        val note = if (actualName != source.name) {
            " باسم «$actualName» لأن الاسم الأصلي مشغول في الوجهة (لا كتابة فوق موجود)"
        } else ""
        return DeviceFileOutcome(
            label, true,
            "${if (copy) "نُسخ" else "نُقل"} الملف فعلياً إلى $destRel$note وحُدّث MediaStore"
        )
    }

    fun renameFile(item: MediaItemData, newNameRaw: String): DeviceFileOutcome {
        val label = item.title.ifBlank { item.id }
        val source = resolveItemFile(item)
            ?: return deviceFileFailure(label, "no_physical_path")
        if (!source.isFile) return deviceFileFailure(label, "not_found")
        if (!isSafeSource(source)) {
            return DeviceFileOutcome(
                label, false,
                "مسار الملف الأصلي خارج مكتبة المستخدم المسموحة فلم يُلمس",
                "path_root_not_allowed",
                "اختر ملفاً داخل Music/Download/Movies ونحوها."
            )
        }
        // بلا امتداد في الاسم الجديد: يُحفظ امتداد الملف الأصلي.
        val ext = source.extension
        val desired = if (ext.isNotBlank() && !newNameRaw.contains('.')) {
            "$newNameRaw.$ext"
        } else {
            newNameRaw
        }
        val parent = source.parentFile ?: return deviceFileFailure(label, "io_error")
        val actualName = collisionFreeName(
            parent, desired, excludeName = source.name
        )
        if (actualName == source.name) {
            return DeviceFileOutcome(label, true, "الاسم نفسه أصلاً: ${source.name}")
        }
        val dest = File(parent, actualName)
        val sourceRel = relativeOf(source)
        val parentRel = relativeOf(parent)
        val physicalOk = moveFilePhysically(source, dest)
        if (!physicalOk) {
            val fallbackOk = mediaStoreFallback?.let { fb ->
                runCatching { fb.rename(item, actualName) }.getOrDefault(false)
            } ?: false
            if (!fallbackOk) return deviceFileFailure(label, "mediastore_rejected")
        }
        scanner(listOf(source.absolutePath, dest.absolutePath))
        if (sourceRel != null && parentRel != null) {
            appendLog(
                DeviceFileOpKind.RENAME_FILE,
                "إعادة تسمية ملف «$label» إلى $actualName",
                listOf(FileUndoStep.MoveBack("$parentRel/$actualName", sourceRel))
            )
        }
        val note = if (actualName != desired) {
            " (الاسم المطلوب مشغول فأخذ «$actualName» دون كتابة فوق موجود)"
        } else ""
        return DeviceFileOutcome(
            label, true, "أُعيدت تسمية الملف إلى «$actualName»$note وحُدّث MediaStore"
        )
    }

    /** نقل فيزيائي: rename داخل الحجم نفسه، وإلا نسخ متحقق ثم حذف الأصل. */
    private fun moveFilePhysically(source: File, dest: File): Boolean {
        if (dest.exists()) return false
        dest.parentFile?.let { parent ->
            if (!parent.isDirectory) runCatching { parent.mkdirs() }
        }
        if (runCatching { source.renameTo(dest) }.getOrDefault(false) &&
            dest.exists() && !source.exists()
        ) return true
        // نسخ شجرة/ملف مع تحقق الحجم قبل حذف الأصل.
        val copied = runCatching {
            if (source.isDirectory) {
                source.walkTopDown().forEach { f ->
                    val rel = f.relativeTo(source).path
                    val target = File(dest, rel)
                    if (f.isDirectory) {
                        target.mkdirs()
                    } else {
                        target.parentFile?.mkdirs()
                        f.inputStream().use { input ->
                            target.outputStream().use { output ->
                                input.copyTo(output)
                            }
                        }
                        if (target.length() != f.length()) throw IOException("size")
                    }
                }
                dest.isDirectory
            } else {
                source.inputStream().use { input ->
                    dest.outputStream().use { output -> input.copyTo(output) }
                }
                dest.isFile && dest.length() == source.length()
            }
        }.getOrDefault(false)
        if (!copied) {
            runCatching { dest.deleteRecursively() }
            return false
        }
        val removed = runCatching { source.deleteRecursively() }.getOrDefault(false)
        return removed && !source.exists()
    }

    // --------------------------------------------------------------
    // سجل العمليات والتراجع والسلة
    // --------------------------------------------------------------

    fun loadLog(): List<FileOpLogEntry> {
        if (!logFile.isFile) return emptyList()
        return runCatching {
            val arr = JSONArray(logFile.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    decodeEntry(arr.getJSONObject(i))?.let { add(it) }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveLog(entries: List<FileOpLogEntry>) {
        runCatching {
            logFile.parentFile?.mkdirs()
            val arr = JSONArray()
            entries.takeLast(FILE_OP_LOG_MAX_ENTRIES)
                .forEach { arr.put(encodeEntry(it)) }
            logFile.writeText(arr.toString())
        }
    }

    private fun appendLog(
        kind: DeviceFileOpKind,
        descriptionArabic: String,
        undoSteps: List<FileUndoStep>
    ) {
        saveLog(
            loadLog() + FileOpLogEntry(
                id = UUID.randomUUID().toString(),
                timestampMs = System.currentTimeMillis(),
                kind = kind,
                descriptionArabic = descriptionArabic,
                undoSteps = undoSteps
            )
        )
    }

    fun lastUndoable(): FileOpLogEntry? = loadLog().lastOrNull { it.undoable }

    /** تراجع عن آخر عملية ملفات قابلة للتراجع، بنتيجة لكل خطوة. */
    fun undoLast(): DeviceFileBatchResult {
        val entry = lastUndoable()
            ?: return DeviceFileBatchResult(
                listOf(
                    DeviceFileOutcome(
                        "التراجع", false,
                        "لا عملية ملفات قابلة للتراجع في السجل",
                        "nothing_to_undo",
                        "الحذف النهائي وحده لا يُستعاد."
                    )
                )
            )
        val outcomes = entry.undoSteps.map { step -> executeUndoStep(step) }
        if (outcomes.all { it.ok }) {
            saveLog(loadLog().map {
                if (it.id == entry.id) it.copy(undone = true) else it
            })
        }
        return DeviceFileBatchResult(outcomes)
    }

    private fun executeUndoStep(step: FileUndoStep): DeviceFileOutcome =
        when (step) {
            is FileUndoStep.RemoveCreatedFolder -> {
                val dir = fileFor(step.relativePath)
                when {
                    !dir.exists() -> DeviceFileOutcome(
                        step.relativePath, true, "المجلد غير موجود أصلاً"
                    )
                    dir.list()?.isNotEmpty() == true -> DeviceFileOutcome(
                        step.relativePath, false,
                        "المجلد لم يعد فارغاً فلم يُحذف حفاظاً على محتوياته",
                        "folder_not_empty",
                        "انقل محتوياته أولاً ثم احذفه صراحة."
                    )
                    dir.delete() -> DeviceFileOutcome(
                        step.relativePath, true, "حُذف المجلد المنشأ ${step.relativePath}"
                    )
                    else -> deviceFileFailure(step.relativePath, "permission_all_files")
                }
            }
            is FileUndoStep.MoveBack -> {
                val current = fileFor(step.currentRelativePath)
                val original = fileFor(step.originalRelativePath)
                when {
                    !current.exists() ->
                        deviceFileFailure(step.currentRelativePath, "not_found")
                    original.exists() ->
                        deviceFileFailure(step.originalRelativePath, "already_exists")
                    moveFilePhysically(current, original) -> {
                        scanner(
                            collectMediaPaths(original) +
                                listOf(current.absolutePath)
                        )
                        DeviceFileOutcome(
                            step.currentRelativePath, true,
                            "أُعيد إلى ${step.originalRelativePath} وحُدّث MediaStore"
                        )
                    }
                    else -> deviceFileFailure(
                        step.currentRelativePath, "permission_all_files"
                    )
                }
            }
            is FileUndoStep.RemoveCopy -> {
                val copy = fileFor(step.relativePath)
                if (!copy.exists()) {
                    DeviceFileOutcome(step.relativePath, true, "النسخة غير موجودة أصلاً")
                } else {
                    val stamp = System.currentTimeMillis().toString()
                    val target = File(trashDir, "$stamp/${step.relativePath}")
                    if (moveFilePhysically(copy, target)) {
                        scanner(listOf(copy.absolutePath))
                        DeviceFileOutcome(
                            step.relativePath, true,
                            "أُزيلت النسخة إلى سلة التطبيق"
                        )
                    } else {
                        deviceFileFailure(step.relativePath, "permission_all_files")
                    }
                }
            }
            is FileUndoStep.RestoreFromTrash -> {
                val trashed = File(trashDir, step.trashRelativePath)
                val original = fileFor(step.originalRelativePath)
                when {
                    !trashed.exists() -> DeviceFileOutcome(
                        step.originalRelativePath, false,
                        "المحذوف لم يعد في سلة التطبيق (ربما انقضت مدة الاحتفاظ)",
                        "trash_expired",
                        "لا استعادة بعد الحذف النهائي من السلة."
                    )
                    original.exists() ->
                        deviceFileFailure(step.originalRelativePath, "already_exists")
                    moveFilePhysically(trashed, original) -> {
                        scanner(collectMediaPaths(original))
                        DeviceFileOutcome(
                            step.originalRelativePath, true,
                            "استُعيد ${step.originalRelativePath} من السلة وحُدّث MediaStore"
                        )
                    }
                    else -> deviceFileFailure(
                        step.originalRelativePath, "permission_all_files"
                    )
                }
            }
        }

    /** حذف نهائي لما انقضت مدة احتفاظه في السلة. يعيد عدد المجلدات. */
    fun purgeExpiredTrash(nowMs: Long = System.currentTimeMillis()): Int {
        if (!trashDir.isDirectory) return 0
        val cutoff = nowMs - FILE_TRASH_RETENTION_DAYS * 24 * 60 * 60 * 1000
        var purged = 0
        trashDir.listFiles()?.forEach { stampDir ->
            val stamp = stampDir.name.toLongOrNull()
            if (stamp != null && stamp < cutoff) {
                if (runCatching { stampDir.deleteRecursively() }
                        .getOrDefault(false)
                ) purged++
            }
        }
        return purged
    }

    private fun encodeEntry(e: FileOpLogEntry): JSONObject = JSONObject()
        .put("id", e.id)
        .put("ts", e.timestampMs)
        .put("kind", e.kind.name)
        .put("desc", e.descriptionArabic)
        .put("undone", e.undone)
        .put("undo", JSONArray().also { arr ->
            e.undoSteps.forEach { step ->
                arr.put(
                    when (step) {
                        is FileUndoStep.RemoveCreatedFolder -> JSONObject()
                            .put("t", "remove_created").put("a", step.relativePath)
                        is FileUndoStep.MoveBack -> JSONObject()
                            .put("t", "move_back")
                            .put("a", step.currentRelativePath)
                            .put("b", step.originalRelativePath)
                        is FileUndoStep.RemoveCopy -> JSONObject()
                            .put("t", "remove_copy").put("a", step.relativePath)
                        is FileUndoStep.RestoreFromTrash -> JSONObject()
                            .put("t", "restore_trash")
                            .put("a", step.trashRelativePath)
                            .put("b", step.originalRelativePath)
                    }
                )
            }
        })

    private fun decodeEntry(obj: JSONObject): FileOpLogEntry? = runCatching {
        val steps = mutableListOf<FileUndoStep>()
        val arr = obj.optJSONArray("undo") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val s = arr.getJSONObject(i)
            when (s.optString("t")) {
                "remove_created" ->
                    steps += FileUndoStep.RemoveCreatedFolder(s.optString("a"))
                "move_back" -> steps += FileUndoStep.MoveBack(
                    s.optString("a"), s.optString("b")
                )
                "remove_copy" ->
                    steps += FileUndoStep.RemoveCopy(s.optString("a"))
                "restore_trash" -> steps += FileUndoStep.RestoreFromTrash(
                    s.optString("a"), s.optString("b")
                )
            }
        }
        FileOpLogEntry(
            id = obj.optString("id"),
            timestampMs = obj.optLong("ts"),
            kind = runCatching {
                DeviceFileOpKind.valueOf(obj.optString("kind"))
            }.getOrDefault(DeviceFileOpKind.UNDO),
            descriptionArabic = obj.optString("desc"),
            undoSteps = steps,
            undone = obj.optBoolean("undone", false)
        )
    }.getOrNull()

    companion object {
        /** محرك حقيقي على تخزين الهاتف مع مسح MediaStore. */
        fun create(context: Context): DeviceFileEngine {
            val appContext = context.applicationContext
            val trash = File(
                appContext.getExternalFilesDir(null) ?: appContext.filesDir,
                "aw-trash"
            )
            return DeviceFileEngine(
                storageRoot = Environment.getExternalStorageDirectory(),
                trashDir = trash,
                logFile = File(appContext.filesDir, "device_file_op_log.json"),
                scanner = { paths ->
                    if (paths.isNotEmpty()) {
                        runCatching {
                            MediaScannerConnection.scanFile(
                                appContext, paths.toTypedArray(), null, null
                            )
                        }
                    }
                },
                resolveItemFile = { item -> resolveItemFileAndroid(appContext, item) },
                mediaStoreFallback = AndroidMediaStoreFileFallback(appContext),
                extraAllowedSourceRoots = listOfNotNull(
                    appContext.getExternalFilesDir(null)
                )
            )
        }

        /** هل وصول «جميع الملفات» مفعّل؟ (أندرويد 11+؛ قبله إذن كتابة). */
        fun hasAllFilesAccess(context: Context): Boolean =
            if (Build.VERSION.SDK_INT >= 30) {
                runCatching { Environment.isExternalStorageManager() }
                    .getOrDefault(false)
            } else {
                context.checkSelfPermission(
                    android.Manifest.permission.WRITE_EXTERNAL_STORAGE
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            }
    }
}

private fun defaultResolveItemFile(item: MediaItemData): File? {
    val uri = item.mediaUri
    return when {
        uri.startsWith("file://") -> File(
            java.net.URLDecoder.decode(
                uri.removePrefix("file://"), Charsets.UTF_8.name()
            )
        )
        uri.startsWith("/") -> File(uri)
        else -> null
    }
}

/** مسار الملف الفيزيائي من MediaStore (DATA) أو file:// مباشرة. */
private fun resolveItemFileAndroid(context: Context, item: MediaItemData): File? {
    defaultResolveItemFile(item)?.let { return it }
    val uri = runCatching { Uri.parse(item.mediaUri) }.getOrNull() ?: return null
    if (uri.scheme != "content") return null
    return runCatching {
        context.contentResolver.query(
            uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                cursor.getString(0)?.takeIf { it.isNotBlank() }?.let { File(it) }
            } else {
                null
            }
        }
    }.getOrNull()
}

/**
 * احتياط MediaStore: نقل/إعادة تسمية بتحديث RELATIVE_PATH
 * وDISPLAY_NAME (ينجح لملفات التطبيق)، ونسخ بإدراج صف
 * جديد وبث المحتوى (ينجح بلا صلاحية خاصة منذ API 29).
 */
private class AndroidMediaStoreFileFallback(
    private val context: Context
) : MediaStoreFileFallback {

    private fun collection(item: MediaItemData): Uri =
        if (item.mediaType == MediaType.VIDEO) {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }

    private fun itemUri(item: MediaItemData): Uri? {
        val uri = runCatching { Uri.parse(item.mediaUri) }.getOrNull()
            ?: return null
        return uri.takeIf { it.scheme == "content" }
    }

    override fun move(
        item: MediaItemData,
        destRelativeDir: String,
        newName: String
    ): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        val uri = itemUri(item) ?: return false
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$destRelativeDir/")
            put(MediaStore.MediaColumns.DISPLAY_NAME, newName)
        }
        return runCatching {
            context.contentResolver.update(uri, values, null, null) > 0
        }.getOrDefault(false)
    }

    override fun rename(item: MediaItemData, newName: String): Boolean {
        val uri = itemUri(item) ?: return false
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, newName)
        }
        return runCatching {
            context.contentResolver.update(uri, values, null, null) > 0
        }.getOrDefault(false)
    }

    override fun copy(
        item: MediaItemData,
        destRelativeDir: String,
        newName: String
    ): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        val sourceUri = itemUri(item) ?: return false
        val resolver = context.contentResolver
        val mime = runCatching { resolver.getType(sourceUri) }.getOrNull()
            ?: if (item.mediaType == MediaType.VIDEO) "video/*" else "audio/*"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, newName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$destRelativeDir/")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val newUri = runCatching {
            resolver.insert(collection(item), values)
        }.getOrNull() ?: return false
        val copied = runCatching {
            resolver.openInputStream(sourceUri)?.use { input ->
                resolver.openOutputStream(newUri)?.use { output ->
                    input.copyTo(output)
                } ?: throw IOException("output")
            } ?: throw IOException("input")
            true
        }.getOrDefault(false)
        if (!copied) {
            runCatching { resolver.delete(newUri, null, null) }
            return false
        }
        val publish = ContentValues().apply {
            put(MediaStore.MediaColumns.IS_PENDING, 0)
        }
        return runCatching {
            resolver.update(newUri, publish, null, null) > 0
        }.getOrDefault(false)
    }
}
