package com.example.media

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID

/**
 * دفعة 6: تنفيذ فيزيائي آمن لاقتراحات علي — سلة
 * مؤقتة بدل الحذف النهائي، بصمة محتوى للمكررات،
 * ونسخ خطة التنظيم على القرص.
 *
 * سياسة معلنة:
 * - لا حذف نهائي فوري أبداً: الزائد ينتقل إلى سلة
 *   التطبيق مع بيان (manifest) يتيح التراجع الكامل.
 * - لا كتابة فوق موجود: وجهة مشغولة = اسم فريد جديد
 *   في السلة، وفشل صريح عند الاستعادة إن عاد الأصل.
 * - مسارات نظام خطيرة مرفوضة، وروابط الشبكة لا تُمسّ.
 * - ملف content:// يُنسخ للسلة أولاً ويُتحقق حجمه،
 *   ثم يُحذف من MediaStore؛ فشل الحذف يزيل نسخة
 *   السلة ويُبلَّغ — لا نسختان ولا ضياع.
 */


/**
 * سلة التطبيق الواحدة: أدوات الملفات الفيزيائية
 * (batch5) و«أصلح كل شيء» (batch6) يتشاركان الجذر
 * نفسه حتى لا تتفرق ملفات المستخدم بين سلتين.
 * على التخزين الخارجي الخاص بالتطبيق ليبقى النقل
 * إعادة تسمية على الحجم نفسه للملفات الكبيرة،
 * مع رجوع للتخزين الداخلي عند غيابه.
 */
fun organizerTrashDir(context: Context): File = File(
    context.getExternalFilesDir(null) ?: context.filesDir,
    "organizer-trash"
)

/** سجل عنصر في السلة: كل ما يلزم للتراجع الصادق. */
data class TrashEntry(
    val id: String,
    val batchId: String,
    val itemId: String,
    val title: String,
    val mediaType: MediaType,
    val originalUri: String,
    /** مسار فيزيائي أصلي لملف file://؛ فارغ لغيره. */
    val originalPath: String,
    val folderPath: String,
    val trashPath: String,
    val sizeBytes: Long,
    val trashedAtMs: Long
)

/** مسارات لا تُلمس فيزيائياً أبداً مهما طلبت الخطة. */
internal fun isDangerousPhysicalPath(path: String): Boolean {
    val clean = path.trim().trimEnd('/')
    if (clean.isBlank() || clean == "/") return true
    val blocked = listOf(
        "/system", "/proc", "/sys", "/dev", "/vendor",
        "/product", "/apex", "/boot", "/recovery"
    )
    return blocked.any { clean == it || clean.startsWith("$it/") }
}

/** اسم ملف آمن فريد داخل مجلد: لا كتابة فوق موجود. */
internal fun uniqueFileIn(dir: File, desiredName: String): File {
    val safe = desiredName
        .replace(Regex("[\\\\/:*?\"<>|]"), "_")
        .trim()
        .ifBlank { "ملف" }
    var candidate = File(dir, safe)
    if (!candidate.exists()) return candidate
    val dot = safe.lastIndexOf('.')
    val base = if (dot > 0) safe.substring(0, dot) else safe
    val ext = if (dot > 0) safe.substring(dot) else ""
    var counter = 2
    while (candidate.exists()) {
        candidate = File(dir, "$base ($counter)$ext")
        counter++
    }
    return candidate
}

/**
 * نواة السلة على ملفات عادية (قابلة للاختبار بلا
 * أندرويد): نقل/استعادة + بيان JSON محفوظ.
 */
class OrganizerTrashCore(private val trashRoot: File) {

    private val manifestFile: File get() = File(trashRoot, "manifest.json")

    fun loadEntries(): List<TrashEntry> {
        if (!manifestFile.isFile) return emptyList()
        return runCatching {
            val array = JSONArray(manifestFile.readText())
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val id = obj.optString("id").takeIf { it.isNotBlank() }
                        ?: continue
                    add(
                        TrashEntry(
                            id = id,
                            batchId = obj.optString("batchId", ""),
                            itemId = obj.optString("itemId", ""),
                            title = obj.optString("title", ""),
                            mediaType = runCatching {
                                MediaType.valueOf(obj.optString("mediaType"))
                            }.getOrDefault(MediaType.AUDIO),
                            originalUri = obj.optString("originalUri", ""),
                            originalPath = obj.optString("originalPath", ""),
                            folderPath = obj.optString("folderPath", ""),
                            trashPath = obj.optString("trashPath", ""),
                            sizeBytes = obj.optLong("sizeBytes", -1L),
                            trashedAtMs = obj.optLong("trashedAtMs", 0L)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveEntries(entries: List<TrashEntry>) {
        trashRoot.mkdirs()
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(
                JSONObject()
                    .put("id", entry.id)
                    .put("batchId", entry.batchId)
                    .put("itemId", entry.itemId)
                    .put("title", entry.title)
                    .put("mediaType", entry.mediaType.name)
                    .put("originalUri", entry.originalUri)
                    .put("originalPath", entry.originalPath)
                    .put("folderPath", entry.folderPath)
                    .put("trashPath", entry.trashPath)
                    .put("sizeBytes", entry.sizeBytes)
                    .put("trashedAtMs", entry.trashedAtMs)
            )
        }
        manifestFile.writeText(array.toString())
    }

    fun addEntry(entry: TrashEntry) {
        saveEntries(loadEntries().filterNot { it.id == entry.id } + entry)
    }

    fun removeEntry(entryId: String) {
        saveEntries(loadEntries().filterNot { it.id == entryId })
    }

    /**
     * نقل ملف فيزيائي إلى السلة. يرفض: غير موجود،
     * مسار نظام، أو داخل السلة نفسها. إعادة تسمية أولاً
     * (نفس الحجم) وإلا نسخ متحقق الحجم ثم حذف الأصل.
     */
    fun trashPhysicalFile(
        source: File,
        batchId: String,
        item: MediaItemData
    ): Result<TrashEntry> {
        val sourcePath = runCatching { source.canonicalPath }
            .getOrElse { source.absolutePath }
        if (isDangerousPhysicalPath(sourcePath)) {
            return Result.failure(
                IllegalStateException("مسار نظام محمي لا يُنقل: $sourcePath")
            )
        }
        if (!source.isFile) {
            return Result.failure(
                IllegalStateException("الملف غير موجود على الجهاز: «${item.title}»")
            )
        }
        val trashCanonical = runCatching { trashRoot.canonicalPath }
            .getOrElse { trashRoot.absolutePath }
        if (sourcePath == trashCanonical ||
            sourcePath.startsWith("$trashCanonical/")
        ) {
            return Result.failure(
                IllegalStateException("الملف داخل السلة أصلاً: «${item.title}»")
            )
        }
        val batchDir = File(trashRoot, batchId).apply { mkdirs() }
        val dest = uniqueFileIn(batchDir, source.name)
        val size = source.length()
        val moved = source.renameTo(dest) || runCatching {
            source.inputStream().use { input ->
                dest.outputStream().use { input.copyTo(it) }
            }
            if (dest.length() != size) {
                dest.delete()
                error("حجم النسخة في السلة لا يطابق الأصل")
            }
            if (!source.delete()) {
                dest.delete()
                error("تعذّر حذف الأصل بعد نسخه إلى السلة")
            }
            true
        }.getOrDefault(false)
        if (!moved || !dest.isFile) {
            return Result.failure(
                IllegalStateException("تعذّر نقل «${item.title}» إلى السلة")
            )
        }
        val entry = TrashEntry(
            id = UUID.randomUUID().toString(),
            batchId = batchId,
            itemId = item.id,
            title = item.title,
            mediaType = item.mediaType,
            originalUri = item.mediaUri,
            originalPath = sourcePath,
            folderPath = item.folderPath,
            trashPath = dest.absolutePath,
            sizeBytes = size,
            trashedAtMs = System.currentTimeMillis()
        )
        addEntry(entry)
        return Result.success(entry)
    }

    /**
     * استعادة ملف فيزيائي إلى مساره الأصلي. وجهة عادت
     * مشغولة = فشل صريح بلا كتابة فوقها، ويبقى في السلة.
     */
    fun restorePhysicalFile(entry: TrashEntry): Result<File> {
        val trashed = File(entry.trashPath)
        if (!trashed.isFile) {
            return Result.failure(
                IllegalStateException("نسخة السلة مفقودة: «${entry.title}»")
            )
        }
        if (entry.originalPath.isBlank() ||
            isDangerousPhysicalPath(entry.originalPath)
        ) {
            return Result.failure(
                IllegalStateException("مسار أصلي غير صالح للاستعادة: «${entry.title}»")
            )
        }
        val dest = File(entry.originalPath)
        if (dest.exists()) {
            return Result.failure(
                IllegalStateException(
                    "يوجد ملف الآن في المسار الأصلي فلم يُكتب فوقه: «${entry.title}»"
                )
            )
        }
        dest.parentFile?.mkdirs()
        val moved = trashed.renameTo(dest) || runCatching {
            trashed.inputStream().use { input ->
                dest.outputStream().use { input.copyTo(it) }
            }
            if (entry.sizeBytes > 0 && dest.length() != entry.sizeBytes) {
                dest.delete()
                error("حجم المستعاد لا يطابق السجل")
            }
            trashed.delete()
            true
        }.getOrDefault(false)
        if (!moved || !dest.isFile) {
            return Result.failure(
                IllegalStateException("تعذّرت استعادة «${entry.title}» من السلة")
            )
        }
        removeEntry(entry.id)
        return Result.success(dest)
    }
}

/**
 * مسار نسبي آمن لـMediaStore RELATIVE_PATH: يقبل
 * النسبي كما هو، يجرّد بادئة التخزين الأساسي من
 * المطلق القديم، وما عداه يعود لمجلد التطبيق.
 */
internal fun sanitizeRelativeFolder(folderPath: String): String {
    var clean = folderPath.trim().replace('\\', '/').trim('/')
    for (prefix in listOf(
        "storage/emulated/0", "storage/self/primary", "sdcard"
    )) {
        if (clean == prefix) {
            clean = ""
            break
        }
        if (clean.startsWith("$prefix/")) {
            clean = clean.removePrefix("$prefix/")
            break
        }
    }
    return clean.takeIf {
        it.isNotBlank() && !it.contains("..") && !it.startsWith("/")
    } ?: "Download/AWPlayer"
}

/** اسم عرض بامتداد: يستعيره من العنوان/الرابط إن غاب. */
internal fun ensureFileExtension(name: String, vararg hints: String): String {
    if (name.substringAfterLast('.', "").length in 2..5 &&
        !name.endsWith(".")
    ) {
        return name
    }
    val ext = hints.firstNotNullOfOrNull { hint ->
        val filePart = hint.substringBefore('?').substringAfterLast('/')
        if ('.' !in filePart) {
            null
        } else {
            filePart.substringAfterLast('.')
                .takeIf { it.length in 2..5 && it.all(Char::isLetterOrDigit) }
        }
    }
    return if (ext != null) "$name.$ext" else name
}

/** SHA-256 لتيار ملف (بصمة المحتوى الحاسمة للمكررات). */
internal fun sha256OfStream(input: InputStream): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val read = input.read(buffer)
        if (read <= 0) break
        digest.update(buffer, 0, read)
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

/**
 * طبقة أندرويد: أحجام وبصمات من MediaStore/الملفات،
 * نقل للسلة واستعادة، ونسخ خطة التنظيم على القرص.
 */
class OrganizerFixAllStore(context: Context) {

    private val appContext = context.applicationContext
    private val trashRoot = organizerTrashDir(appContext)
    private val trashCore = OrganizerTrashCore(trashRoot)
    private val backupDir = File(appContext.filesDir, "organizer-backups")

    // ---- حجم وبصمة -------------------------------------------------

    fun sizeOf(item: MediaItemData): Long {
        val uri = runCatching { Uri.parse(item.mediaUri) }.getOrNull()
            ?: return -1L
        if (uri.scheme == "file") {
            val file = uri.path?.let(::File) ?: return -1L
            return if (file.isFile) file.length() else -1L
        }
        if (uri.scheme != "content") return -1L
        return runCatching {
            appContext.contentResolver.query(
                uri, arrayOf(OpenableColumns.SIZE), null, null, null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (index >= 0 && !cursor.isNull(index)) {
                        cursor.getLong(index)
                    } else {
                        -1L
                    }
                } else {
                    -1L
                }
            } ?: -1L
        }.getOrDefault(-1L)
    }

    /** بصمة محتوى؛ null لشبكة/تعذّر فتح — لا تُخترع. */
    fun contentHashOf(item: MediaItemData): String? {
        val uri = runCatching { Uri.parse(item.mediaUri) }.getOrNull()
            ?: return null
        return runCatching {
            when (uri.scheme) {
                "file" -> uri.path?.let(::File)
                    ?.takeIf { it.isFile }
                    ?.inputStream()?.use(::sha256OfStream)
                "content" -> appContext.contentResolver
                    .openInputStream(uri)?.use(::sha256OfStream)
                else -> null
            }
        }.getOrNull()
    }

    // ---- السلة ------------------------------------------------------

    fun trashEntries(): List<TrashEntry> = trashCore.loadEntries()

    /**
     * نقل عنصر إلى السلة حسب نوع رابطه. شبكة/مجهول =
     * رفض صريح. content://: نسخ متحقق ثم حذف MediaStore،
     * وفشل الحذف يلغي نسخة السلة.
     */
    fun trashItem(item: MediaItemData, batchId: String): Result<TrashEntry> {
        val uri = runCatching { Uri.parse(item.mediaUri) }.getOrNull()
            ?: return Result.failure(
                IllegalStateException("رابط غير صالح: «${item.title}»")
            )
        return when (uri.scheme) {
            "file" -> {
                val path = uri.path ?: return Result.failure(
                    IllegalStateException("مسار ملف فارغ: «${item.title}»")
                )
                trashCore.trashPhysicalFile(File(path), batchId, item)
            }
            "content" -> trashContentItem(item, uri, batchId)
            else -> Result.failure(
                IllegalStateException(
                    "عنصر شبكي/بعيد لا يُنقل إلى السلة: «${item.title}»"
                )
            )
        }
    }

    private fun trashContentItem(
        item: MediaItemData,
        uri: Uri,
        batchId: String
    ): Result<TrashEntry> {
        val batchDir = File(trashRoot, batchId)
            .apply { mkdirs() }
        val displayName = ensureFileExtension(
            queryDisplayName(uri) ?: item.title.ifBlank { item.id },
            item.title, item.mediaUri
        )
        val dest = uniqueFileIn(batchDir, displayName)
        val copied = runCatching {
            appContext.contentResolver.openInputStream(uri)?.use { input ->
                dest.outputStream().use { input.copyTo(it) }
            } ?: error("تعذّر فتح الملف")
            dest.length()
        }.getOrElse {
            dest.delete()
            return Result.failure(
                IllegalStateException("تعذّر نسخ «${item.title}» إلى السلة")
            )
        }
        val expected = sizeOf(item)
        if (expected > 0 && copied != expected) {
            dest.delete()
            return Result.failure(
                IllegalStateException(
                    "حجم نسخة السلة لا يطابق الأصل فأُلغي النقل: «${item.title}»"
                )
            )
        }
        val rows = runCatching {
            appContext.contentResolver.delete(uri, null, null)
        }.getOrNull()
        if (mediaStoreDeleteFailed(rows)) {
            dest.delete()
            return Result.failure(
                IllegalStateException(
                    "تعذّر حذف «${item.title}» من الجهاز (صلاحية) فبقي كما هو"
                )
            )
        }
        val entry = TrashEntry(
            id = UUID.randomUUID().toString(),
            batchId = batchId,
            itemId = item.id,
            title = item.title,
            mediaType = item.mediaType,
            originalUri = item.mediaUri,
            originalPath = "",
            folderPath = item.folderPath,
            trashPath = dest.absolutePath,
            sizeBytes = copied,
            trashedAtMs = System.currentTimeMillis()
        )
        trashCore.addEntry(entry)
        return Result.success(entry)
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        appContext.contentResolver.query(
            uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0 && !cursor.isNull(index)) {
                    cursor.getString(index)?.takeIf { it.isNotBlank() }
                } else {
                    null
                }
            } else {
                null
            }
        }
    }.getOrNull()

    /**
     * استعادة عنصر سلة. file:// يعود لمساره حرفياً؛
     * content:// يُعاد إدخاله في MediaStore بمجلده
     * الأصلي (معرّف جديد — المسح التالي يلتقطه).
     */
    fun restoreTrashEntry(entry: TrashEntry): Result<String> {
        if (entry.originalPath.isNotBlank()) {
            return trashCore.restorePhysicalFile(entry)
                .map { "استُعيد «${entry.title}» إلى مساره الأصلي." }
        }
        val trashed = File(entry.trashPath)
        if (!trashed.isFile) {
            return Result.failure(
                IllegalStateException("نسخة السلة مفقودة: «${entry.title}»")
            )
        }
        val restored = runCatching { insertIntoMediaStore(entry, trashed) }
            .getOrNull()
        if (restored == null) {
            return Result.failure(
                IllegalStateException(
                    "تعذّرت إعادة «${entry.title}» إلى مكتبة الجهاز؛ يبقى في السلة"
                )
            )
        }
        trashed.delete()
        trashCore.removeEntry(entry.id)
        return Result.success(
            "استُعيد «${entry.title}» إلى مجلده (معرّف جديد؛ يظهر بعد المسح)."
        )
    }

    private fun insertIntoMediaStore(entry: TrashEntry, file: File): Uri? {
        val isVideo = entry.mediaType == MediaType.VIDEO
        val fileName = file.name
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = if (isVideo) {
                MediaStore.Video.Media.getContentUri(
                    MediaStore.VOLUME_EXTERNAL_PRIMARY
                )
            } else {
                MediaStore.Audio.Media.getContentUri(
                    MediaStore.VOLUME_EXTERNAL_PRIMARY
                )
            }
            val relative = sanitizeRelativeFolder(entry.folderPath)
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relative)
                android.webkit.MimeTypeMap.getSingleton()
                    .getMimeTypeFromExtension(
                        fileName.substringAfterLast('.', "")
                            .lowercase(java.util.Locale.ROOT)
                    )?.let { put(MediaStore.MediaColumns.MIME_TYPE, it) }
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = appContext.contentResolver.insert(collection, values)
                ?: return null
            val written = runCatching {
                appContext.contentResolver.openOutputStream(uri)?.use { out ->
                    file.inputStream().use { it.copyTo(out) }
                } ?: error("لا مخرج")
                true
            }.getOrDefault(false)
            if (!written) {
                runCatching { appContext.contentResolver.delete(uri, null, null) }
                return null
            }
            val done = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            appContext.contentResolver.update(uri, done, null, null)
            return uri
        }
        @Suppress("DEPRECATION")
        val downloads = Environment.getExternalStoragePublicDirectory(
            Environment.DIRECTORY_DOWNLOADS
        )
        val dir = File(downloads, "AWPlayer").apply { mkdirs() }
        val dest = uniqueFileIn(dir, fileName)
        file.inputStream().use { input ->
            dest.outputStream().use { input.copyTo(it) }
        }
        MediaScannerConnection.scanFile(
            appContext, arrayOf(dest.absolutePath), null, null
        )
        return Uri.fromFile(dest)
    }

    // ---- نسخ خطة التنظيم -------------------------------------------

    /** حفظ نسخة؛ يُبقي أحدث [MAX_BACKUPS] فقط. */
    fun saveBackup(backup: OrganizerPlanBackup): Result<File> =
        runCatching {
            backupDir.mkdirs()
            val file = File(backupDir, "backup-${backup.id}.json")
            file.writeText(encodeOrganizerPlanBackup(backup))
            backupDir.listFiles { f -> f.name.startsWith("backup-") }
                ?.sortedByDescending { it.lastModified() }
                ?.drop(MAX_BACKUPS)
                ?.forEach { it.delete() }
            file
        }

    fun loadBackups(): List<OrganizerPlanBackup> {
        if (!backupDir.isDirectory) return emptyList()
        return backupDir.listFiles { f -> f.name.startsWith("backup-") }
            .orEmpty()
            .mapNotNull { file ->
                runCatching { decodeOrganizerPlanBackup(file.readText()) }
                    .getOrNull()
            }
            .sortedByDescending { it.createdAtMs }
    }

    companion object {
        const val MAX_BACKUPS = 5
    }
}
