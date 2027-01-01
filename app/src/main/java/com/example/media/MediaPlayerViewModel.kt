package com.example.media

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

enum class AppTab {
    VIDEOS,
    MUSIC,
    SMART,
    DOWNLOADER,
    SETTINGS
}

/**
 * البند 145 — درز نقي قابل للاختبار: يضيف مدخل سجل في المقدمة
 * (مزيلاً أي مدخل قديم للمقطع نفسه) ويقصّ القائمة على الحدّ
 * المسمّى الواحد [LibraryPersistence.MAX_HISTORY] بدل رقم مكرر.
 */
internal fun prependHistoryEntry(
    current: List<PlaybackHistoryEntry>,
    entry: PlaybackHistoryEntry,
    limit: Int = LibraryPersistence.MAX_HISTORY
): List<PlaybackHistoryEntry> {
    val updated = current.filterNot { it.item.id == entry.item.id }.toMutableList()
    updated.add(0, entry)
    return updated.take(limit)
}

/**
 * البند 232 (v1.0.15) — درز نقي قابل للاختبار: يمسح من السجل
 * مدخلات نوع واحد فقط ويبقي النوع الآخر كما هو وبالترتيب
 * نفسه؛ null تعني السجل كاملاً كما كان `clearHistory()` من قبل.
 */
internal fun clearHistoryEntries(
    current: List<PlaybackHistoryEntry>,
    type: MediaType?
): List<PlaybackHistoryEntry> {
    if (type == null) return emptyList()
    return current.filterNot { it.item.mediaType == type }
}

/**
 * v1.0.18 (O1 — QA-1.0.17 §4) — درز نقي: خريطة مسح روابط
 * الغلاف لأي قائمة عناصر (مكتبة + قوائم تشغيل + تنزيلات +
 * سجل تشغيل): كل عنصر كان رابطه ملف ذاكرة لنا
 * (`isArtworkCacheFileUri`) يُمسح إلى ""؛ روابط غلاف الألبوم
 * من MediaStore والروابط الفارغة وغير الذاكرة لا تُمس أبداً.
 * معرّفات مكررة تنهار في مدخل واحد. المتصل يمرّر كل الأماكن
 * التي يعيش فيها العنصر — ومنها عناصر `_playbackHistory`،
 * فعنصر محذوف من المكتبة لكنه ما زال في «متابعة التشغيل
 * الأخيرة» لا يبقى برابط بالٍ بعد «مسح ذاكرة الغلاف».
 */
internal fun clearArtworkUpdates(items: List<MediaItemData>): Map<String, String> {
    val updates = mutableMapOf<String, String>()
    for (item in items) {
        // الجولة 21: اليدوي تخزين دائم لا ذاكرة مؤقتة —
        // مسح الذاكرة لا يمسّ ملفه ولا رابطه.
        if (isArtworkCacheFileUri(item.artworkUri) &&
            !isManualArtworkUri(item.artworkUri)
        ) {
            updates[item.id] = ""
        }
    }
    return updates
}

/**
 * v1.0.19 (F1) — درز نقي: هل هذا الملف مستورد أصلاً في
 * المكتبة؟ المطابقة بمفاتيح إزالة التكرار نفسها المستعملة
 * في دمج المسح ([dedupeKeysForUri]) — الرابط نفسه، أو مسار
 * الملف نفسه تحت صيغة رابط أخرى (مستند SAF مقابل
 * `file://`). رابط فارغ لا يطابق أبداً. يعيد العنصر
 * الموجود أو null.
 * v1.0.20 (L1): `resolvedMediaStoreUri` — رابط MediaStore
 * المحلول للملف نفسه (استعلام DATA بالمسار عند الاستيراد):
 * عنصر ممسوح أصلاً برابط `content://media/...` لا يطابقه
 * رابط SAF للملف نفسه، فيُضاف الرابط المحلول إلى مفاتيح
 * المطابقة. فارغ أو null → لا أثر.
 */
internal fun findSingleFileReimportTarget(
    existing: List<MediaItemData>,
    mediaUri: String,
    resolvedMediaStoreUri: String? = null,
    // الجولة 30 (حزمة D، فصل صارم): نوع الاستيراد
    // الحالي — ملف موجود صوتاً يُستورد فيديو كان
    // يطابق عنصر الصوت فيُكتب فوقه ويُشغَّل صوتاً
    // خلاف ما اختاره المستخدم. null = أي نوع
    // (المستدعون القدامى/الاختبارات).
    mediaType: MediaType? = null
): MediaItemData? {
    val uri = mediaUri.trim()
    if (uri.isBlank()) return null
    val keys = dedupeKeysForUri(uri).toMutableSet()
    resolvedMediaStoreUri
        ?.trim()
        ?.takeIf { it.isNotBlank() }
        ?.let { keys += dedupeKeysForUri(it) }
    return existing.firstOrNull { item ->
        (mediaType == null || item.mediaType == mediaType) &&
            dedupeKeys(item).any { it in keys }
    }
}

/**
 * v1.0.19 (F1) — دمج إعادة استيراد ملف واحد في عنصره
 * الموجود: المعرّف يُحفَظ (فيبقى الغلاف اليدوي ومراجع
 * السجل وقوائم التشغيل)، ووقت الإضافة الأول يُحفَظ (إلا
 * أن يكون مجهولاً 0 فيؤخذ ختم الاستيراد الجديد)، وتُؤخذ
 * من الاستيراد الجديد: العنوان والوصف والفنان والمدة
 * والرابط والغلاف المحسوب. المفضلة والفئة والترجمة تبقى
 * كما كانت (نسخة `copy`).
 * v1.0.20 (557): وتُؤخذ أيضاً الألبوم ورقم المقطع
 * والقرص من الاستيراد الجديد — إعادة الوسم تُحدِثها
 * كما تُحدِث العنوان والفنان.
 */
internal fun reimportedItem(
    existing: MediaItemData,
    incoming: MediaItemData,
    artworkUri: String
): MediaItemData = existing.copy(
    title = incoming.title,
    artistOrDesc = incoming.artistOrDesc,
    artist = incoming.artist,
    album = incoming.album,
    trackNumber = incoming.trackNumber,
    discNumber = incoming.discNumber,
    durationMs = incoming.durationMs,
    mediaUri = incoming.mediaUri,
    artworkUri = artworkUri,
    addedAtMs = if (existing.addedAtMs != 0L) existing.addedAtMs else incoming.addedAtMs
)

/**
 * v1.0.19 (F2 / البند 514) — درز نقي: خريطة مسح للروابط
 * المعلّقة — عنصر رابطه ملف ذاكرة لنا (`art_` / `vthumb_` /
 * `manual_`) وملفه غير موجود فعلاً (أُخلي لبلوغ الحدّ، أو
 * مسحه النظام من `cacheDir`) → "". روابط غير الذاكرة
 * (غلاف ألبوم MediaStore) والفارغ لا تُمسّ أبداً.
 * لا ردّ نداء من المُخلي هنا قصداً: الإخلاء يشتعل داخل
 * الكتابة على IO من مسارات كثيرة بلا ViewModel في النطاق،
 * وتمرير ردّ عبرها كلها غازٍ ومُتسابق؛ فالمصالحة عند نقطة
 * التوحيد الموجودة أصلاً (بعد المسح، جوار الكنس) — انظر
 * BUILD §7. العرض يعود للأيقونة أصلاً (Coil `error =
 * fallbackPainter`)، والجلب يعدّ المفقود مرشحاً أصلاً —
 * فهذا الدرز يصلح الحالة المخزّنة الكاذبة.
 */
internal fun danglingArtworkUpdates(
    items: List<MediaItemData>,
    manualArtworkDirPath: String? = null
): Map<String, String> {
    val updates = mutableMapOf<String, String>()
    for (item in items) {
        // الجولة 21: رابط يدوي قديم في الذاكرة المؤقتة
        // ونسخته الدائمة موجودة (رُحّلت) → يُعاد توجيهه
        // للدائم بدل مسحه إن طُهّرت الذاكرة، وبدل بقائه
        // رهنها إن لم تُطهَّر بعد.
        if (isManualArtworkUri(item.artworkUri) &&
            manualArtworkDirPath != null
        ) {
            val name = item.artworkUri.substringAfterLast('/')
            val durable = java.io.File(manualArtworkDirPath, name)
            if (durable.isFile) {
                val durableUri = Uri.fromFile(durable).toString()
                if (durableUri != item.artworkUri) {
                    updates[item.id] = durableUri
                }
                continue
            }
        }
        if (artworkCacheFileMissing(item.artworkUri)) updates[item.id] = ""
    }
    return updates
}

/**
 * البند 130 + 175 — درز نقي قابل للاختبار: يزيل مدخل تنزيل مكتمل
 * (`dl_<downloadId>`) من كل قوائم المكتبة الأربع — الفيديوهات
 * والصوتيات وقائمة «الملفات المحمّلة» المخزّنة وقائمة التحميلات —
 * ويعيد القوائم الجديدة دون تعديل القوائم الأصلية.
 */
internal data class DownloadLibraryRemoval(
    val videos: List<MediaItemData>,
    val audios: List<MediaItemData>,
    val downloadedMedia: List<MediaItemData>,
    val playlists: List<Playlist>
)

internal fun removeDownloadFromLibraryLists(
    videos: List<MediaItemData>,
    audios: List<MediaItemData>,
    downloadedMedia: List<MediaItemData>,
    playlists: List<Playlist>,
    downloadId: String
): DownloadLibraryRemoval {
    val mediaId = "dl_$downloadId"
    return DownloadLibraryRemoval(
        videos = videos.filterNot { it.id == mediaId },
        audios = audios.filterNot { it.id == mediaId },
        downloadedMedia = downloadedMedia.filterNot { it.id == mediaId },
        playlists = playlists.map { pl ->
            if (pl.id == "downloads_playlist") {
                pl.copy(items = pl.items.filterNot { it.id == mediaId })
            } else pl
        }
    )
}

/**
 * v1.0.11 (N4) — درز نقي قابل للاختبار: هل فشل حذف ملف من
 * MediaStore؟ `ContentResolver.delete` يعيد عدد الصفوف المحذوفة:
 * 0 تعني لم يُحذف شيء (الملف غير موجود أصلاً — حُذف من خارج
 * التطبيق مثلاً)، وnull تعني رُمي استثناء أثناء الحذف — كلاهما
 * فشل يجب تسجيله وإبلاغ المستخدم به بدل ابتلاعه بصمت. أي عدد
 * موجب يعني حُذف الملف فعلاً.
 * v1.0.12 (QA §7 obs 2): `<= 0` بدل `== 0` — عدد سالب افتراضي
 * (−1) كان يُصنَّف نجاحاً؛ العقد يقول إن السالب مستحيل عملياً،
 * لكن التشديد لا يغيّر أي سلوك على مدخلات ممكنة.
 */
internal fun mediaStoreDeleteFailed(rowsDeleted: Int?): Boolean = (rowsDeleted ?: 0) <= 0

/**
 * مهمة 835: نسخ ملف إلى مجلد تنزيلات ما قبل أندرويد
 * 10 دون دهس ملف سابق بنفس الاسم — الاسم الفريد
 * يُحجز ذرياً بـ`createNewFile` (لاحقة «(2)» فصاعداً
 * كمسار حالات واتساب)، وفشل النسخ يحذف الناقص
 * المحجوز ويعيد null فلا يبقى ملف مقتطع متنكراً.
 */
internal fun copyToUniqueDownloadsFile(
    destDir: File,
    fileName: String,
    sourceFile: File
): File? {
    val base = fileName.substringBeforeLast('.', "")
    val ext = fileName.substringAfterLast('.', "")
    var dest = File(destDir, fileName)
    var suffix = 2
    try {
        while (!dest.createNewFile()) {
            dest = File(
                destDir,
                when {
                    base.isEmpty() -> "$fileName ($suffix)"
                    ext.isEmpty() -> "$base ($suffix)"
                    else -> "$base ($suffix).$ext"
                }
            )
            suffix++
        }
    } catch (_: Exception) {
        return null
    }
    return try {
        FileInputStream(sourceFile).use { input ->
            dest.outputStream().use { out -> input.copyTo(out) }
        }
        dest
    } catch (_: Exception) {
        runCatching { dest.delete() }
        null
    }
}

/**
 * مهمة 826: حفظ دفعة بصمات أغلفة عبر بوابة
 * الاستعادة — جيل التقطته المهمة قبل بدء استعادة
 * صار بالياً فلا كتابة فوق البصمات المستعادة ولا
 * خلط ببصمات ما قبلها، ويعيد null فيعيد المستدعي
 * الحساب بعد الاستعادة على حالتها. وإلا تُدمج
 * الدفعة فوق الحالة الجارية وتُكتب ذرياً ضد بدء
 * استعادة ([RestoreGate.runIfNotStale]).
 */
internal fun flushCoverHashBatch(
    gate: RestoreGate,
    generation: Int,
    current: Map<String, Long>,
    batch: Map<String, Long>,
    write: (Map<String, Long>) -> Unit
): Map<String, Long>? {
    var merged: Map<String, Long>? = null
    val applied = gate.runIfNotStale(generation) {
        merged = current + batch
        write(merged!!)
    }
    return if (applied) merged else null
}

/**
 * v1.0.12 (F2) — أي تنبيه يُعرض بعد محاولة حذف ملف تنزيل؟
 * كان تنبيه v1.0.11 واحداً عاماً يُطلق أيضاً عندما كان الملف
 * غير موجود أصلاً — فلا يميّز المستخدم بين «الملف كان غائباً»
 * و«تعذّر الحذف». الآن يميّز فحص وجود سابق (قبل محاولة الحذف)
 * الحالتين: غائب قبل الحذف → تنبيه صادق بذلك؛ موجود وفشل
 * الحذف → تنبيه التعذّر؛ نُجح الحذف → لا تنبيه. وجود غير
 * معروف (تعذّر الفحص نفسه) يُعامَل كموجود — فلا يُقال «غائب»
 * إلا بيقين. null تعني لا تنبيه.
 */
internal fun resolveDownloadDeleteNotice(
    rowsDeleted: Int?,
    existedBeforeDelete: Boolean?
): String? {
    if (!mediaStoreDeleteFailed(rowsDeleted)) return null
    return if (existedBeforeDelete == false) {
        "الملف غير موجود على الجهاز أصلاً — أُزيل من المكتبة فقط."
    } else {
        "تعذّرت إزالة الملف من مجلد التنزيلات — أُزيل من المكتبة فقط."
    }
}

/**
 * v1.0.12 (180) — درز نقي: إيجاد تنزيل منزَّل من رابطه
 * المحفوظ (savedUri) الذي يمرّره إشعار اكتمال التحميل.
 * مطابقة نصية دقيقة؛ رابط فارغ أو null أو غير موجود يعيد null
 * فيعود المتصل إلى تبويب التنزيلات (السلوك القديم) بدل
 * محاولة تشغيل لا شيء.
 */
internal fun findDownloadBySavedUri(
    downloads: List<DownloadItem>,
    savedUri: String?
): DownloadItem? {
    if (savedUri.isNullOrBlank()) return null
    return downloads.find { it.savedUri == savedUri }
}

/**
 * v1.0.13 (D1) — درز نقي: قرار تشغيل التنزيل من رابطه المحفوظ،
 * منفصلاً عن ViewModel (فحص الوجود يحتاج ContentResolver فلا
 * يعيش في JVM عادٍ). `exists` هو نتيجة `downloadUriExists`:
 * false تعني الغياب بيقين فيُرفَض التشغيل قبل أي بحث؛ null
 * تعني الفحص نفسه تعذّر فلا يُدَّعى الغياب ويُتابَع البحث كما
 * كان. البحث في التنزيلات النشطة أولاً ثم في المكتبة، كما
 * في `playDownloadBySavedUri` الذي يمرّر قرار هذا الدرز
 * إلى التشغيل الفعلي دون إعادة أي منطق.
 */
internal sealed interface DownloadPlayTarget {
    data class Download(val item: DownloadItem) : DownloadPlayTarget
    data class Library(val item: MediaItemData) : DownloadPlayTarget
}

internal fun resolveDownloadPlayTarget(
    savedUri: String?,
    exists: Boolean?,
    downloads: List<DownloadItem>,
    library: List<MediaItemData>
): DownloadPlayTarget? {
    if (savedUri.isNullOrBlank()) return null
    if (exists == false) return null
    findDownloadBySavedUri(downloads, savedUri)?.let { return DownloadPlayTarget.Download(it) }
    library.find { it.mediaUri == savedUri }?.let { return DownloadPlayTarget.Library(it) }
    return null
}

/**
 * v1.0.13 (205) — درز نقي: قرار استيراد مجلد كقائمة تشغيل.
 * إعادة استيراد المجلد نفسه (نفس `sourceTreeUri`) تعيد
 * استخدام القائمة الموجودة وتزامن محتوياتها — بمعرّفها
 * وموضعها كما هي، واسمها يتبع اسم المجلد الحالي — فلا تُصنَع قائمة مكررة أبداً
 * (Musicolet 6.14: دمج/استبدال عند الاسم المكرر؛ وهنا
 * المزامنة هي السلوك الواحد المختار: تحديث الموجود).
 * مسح فارغ غير مكتمل لقائمة فيها عناصر يُبقي عناصرها
 * (المجلد قد يكون غير مقروء لحظياً)؛ أما المكتمل
 * الفارغ فالمجلد أُفرغ فعلاً فتُفرَّغ القائمة معه
 * (الجولة 30 — الحارس نفسه في syncFolderPlaylist)؛
 * أما أول استيراد لمجلد فارغ فيُنشئ قائمة فارغة كما كان.
 */
internal sealed interface FolderPlaylistImport {
    data class Reused(val playlist: Playlist) : FolderPlaylistImport
    data class Created(val playlist: Playlist) : FolderPlaylistImport
}

/**
 * v1.0.19 (528) — يحفظ وقت الإضافة الأول عند إعادة
 * استيراد/مزامنة مجلد: العناصر الجديدة تستبدل القديمة
 * جملةً بمسح جديد يختم كل عنصر بـ «الآن»؛ هنا يُعاد ختم
 * كل عنصر كان له ختم غير صفري من القائمة القديمة إلى
 * نظيره الجديد بالمعرّف نفسه. ختم قديم صفري (غير مسجّل)
 * يبقي ختم المسح الجديد (فأول ظهور حقيقي له هو هذا
 * الاستيراد). يعيد قائمة جديدة بلا تعديل للمدخلات؛ بلا
 * عناصر قديمة يعيد الجديدة نفسها.
 */
internal fun preserveAddedAtMs(
    oldItems: List<MediaItemData>,
    newItems: List<MediaItemData>
): List<MediaItemData> {
    if (oldItems.isEmpty()) return newItems
    val stamped = oldItems.filter { it.addedAtMs != 0L }
    val oldStamps = stamped.associateBy { it.id }
    // الجولة 24 (حزمة D): مطابقة احتياطية برابط
    // الوسائط عند تغيّر المعرّف (ترقية معرّف المجلد).
    val oldByUri = stamped
        .filter { it.mediaUri.isNotBlank() }
        .associateBy { it.mediaUri }
    if (oldStamps.isEmpty()) return newItems
    return newItems.map { newItem ->
        val old = oldStamps[newItem.id] ?: oldByUri[newItem.mediaUri]
        if (old != null) newItem.copy(addedAtMs = old.addedAtMs) else newItem
    }
}

/**
 * v1.0.20 (557) — تعبئة رجعية لصفوف ممسوحة قديمة: الدمج
 * إضافي فقط، فصف دخل المكتبة قبل v1.0.20 يبقى بلا ألبوم
 * وبلا أرقام إلى الأبد، وعرض الألبومات يبقى فارغاً
 * لمكتبة قائمة — فيُعبَّأ هنا من المسح الجديد بالمعرّف
 * نفسه. الشكل نفسه كـ [preserveAddedAtMs]: خريطة
 * بالمعرّف + نسخة `copy`.
 *
 * القاعدة محافظة قصداً: يُملأ الخانة المجهولة فقط
 * (ألبوم/فنان فارغ، رقم 0) — فلا قيمة مخزَّنة تُمحى
 * ولا تُستبدَل أبداً؛ ومسحٌ بقيمة مجهولة لا يمحو قيمة
 * معروفة. لهذا ملف أُعيد وسمه لا تنتقل وسومه الجديدة
 * إلى صف موجود — كما العنوان اليوم (الدمج لا يحدِّثه
 * أصلاً). يعيد قائمة جديدة بلا تعديل للمدخلات؛ بلا
 * تطابق يعيد القائمة نفسها.
 *
 * والفنان هنا أيضاً (v1.0.19): صفوف ما قبل v1.0.19 تحمل
 * فناناً فارغاً بالثغرة نفسها — إصلاح مجاني بالدرز
 * نفسه والصفوف نفسها.
 */
/**
 * الجولة 14 — قرار كتابة نقطة استئناف القائمة: كانت
 * تُكتب في التفضيلات مع كل نبضة موضع. الآن: عند
 * تغيّر المقطع/القائمة، أو الإيقاف المؤقت، أو قفزة
 * موضع كبيرة (بحث)، أو دورياً — فلا كتابة بلا معنى
 * ولا فقدان موضع عند الإيقاف.
 * الجولة 19: النبضة صارت 500ms فالعتبة الدورية
 * 4.5 ثوانٍ — أسوأ قِدم لنقطة محفوظة عند قتل
 * العملية أثناء التشغيل 5.0 ثوانٍ، لا أسوأ مما
 * كان (5.25) رغم نصف النبضات.
 */
internal fun shouldPersistCheckpoint(
    lastKey: String?,
    key: String,
    lastPersistMs: Long,
    nowMs: Long,
    lastPosMs: Long,
    posMs: Long,
    isPlaying: Boolean
): Boolean {
    if (lastKey != key) return true
    // الجولة 16 (حزمة C): إيقاف مؤقت بموضع لم يتغير منذ
    // آخر كتابة لا يعيد كتابة التفضيلات واستبدال قائمة
    // القوائم مع كل نبضة/تغيّر مخزن مؤقت — الهدر كان
    // مثبتاً في القرار نفسه (true دائماً عند الإيقاف).
    // إيقاف بموضع جديد يُكتب فوراً كما كان.
    if (!isPlaying) return posMs != lastPosMs
    if (kotlin.math.abs(posMs - lastPosMs) > 10_000L) return true
    return nowMs - lastPersistMs >= 4_500L
}

/**
 * الجولة 23 (حزمة D) — حفظ سجل الاستئناف فوراً عند
 * الإيقاف أو قفزة بحث، كما نقطة القائمة أصلاً
 * (shouldPersistCheckpoint): السجل كان يُحفظ كل
 * 5 ثوانٍ فقط، فبحثٌ أثناء الإيقاف إلى موضع بعيد
 * ثم قتل العملية يستأنف من الموضع القديم — عيب
 * استئناف موثق عند VLC وتفوقنا المعلن ضده.
 */
internal fun shouldFlushHistoryEntry(
    sameItem: Boolean,
    isPlaying: Boolean,
    lastPersistedPosMs: Long,
    posMs: Long,
    lastPersistMs: Long,
    nowMs: Long
): Boolean =
    !sameItem ||
        (!isPlaying && posMs != lastPersistedPosMs) ||
        kotlin.math.abs(posMs - lastPersistedPosMs) > 10_000L ||
        nowMs - lastPersistMs >= 5_000L

internal fun backfillScannedFields(
    existing: List<MediaItemData>,
    scanned: List<MediaItemData>
): List<MediaItemData> {
    if (existing.isEmpty() || scanned.isEmpty()) return existing
    val byId = scanned.associateBy { it.id }
    return existing.map { old ->
        val fresh = byId[old.id] ?: return@map old
        // الجولة 21: فنان/ألبوم مُسحا قصداً بالتحرير
        // اليدوي (قيمة فارغة صريحة) لا تعبّئهما التعبئة
        // الرجعية من المسح — الفراغ هنا قرار لا جهل.
        val album = if (old.manualAlbum != null) old.album
            else old.album.ifBlank { fresh.album.trim() }
        val artist = if (old.manualArtist != null) old.artist
            else old.artist.ifBlank { fresh.artist.trim() }
        val trackNumber = if (old.trackNumber == 0) fresh.trackNumber else old.trackNumber
        val discNumber = if (old.discNumber == 0) fresh.discNumber else old.discNumber
        // مجلد الشخص: مسار مجلد الملف من المسح نفسه.
        val folderPath = old.folderPath.ifBlank { fresh.folderPath.trim() }
        // وقت الملف على الهاتف (DATE_ADDED) يصحّح ختم
        // أول فحص القديم — ترتيب الأحدث من الهاتف لا
        // من تثبيت التطبيق (علي 2027-01-01).
        val addedAtMs = if (fresh.addedAtMs > 0L) fresh.addedAtMs else old.addedAtMs
        if (album == old.album && artist == old.artist &&
            trackNumber == old.trackNumber && discNumber == old.discNumber &&
            folderPath == old.folderPath && addedAtMs == old.addedAtMs
        ) {
            old
        } else {
            old.copy(
                album = album,
                artist = artist,
                trackNumber = trackNumber,
                discNumber = discNumber,
                folderPath = folderPath,
                addedAtMs = addedAtMs
            )
        }
    }
}

/**
 * الجولة 15 (تدقيق 39): اسم قائمة مقصوص المسافات أو
 * null إن لم يبقَ اسم — قاعدة واحدة للإنشاء وإعادة
 * التسمية وحفظ الطابور والاستيراد، فلا قائمة باسم
 * «  دروس  » وأخرى «دروس» تبدوان مختلفتين وهما واحد.
 */
internal fun normalizedPlaylistName(name: String): String? =
    name.trim().takeIf { it.isNotEmpty() }

internal fun resolveFolderPlaylistImport(
    playlists: List<Playlist>,
    treeUriString: String,
    folderName: String,
    items: List<MediaItemData>,
    // الجولة 30 (حزمة D، صيد أخطاء): اكتمال المسح
    // صريح — الحارس القديم «مسح فارغ يُبقي العناصر»
    // وُلد قبل علم الاكتمال (الجولات 24/25/29)، فصار
    // حذف كل ملفات المجلد وحده لا يُزامَن أبداً:
    // حذف 99 من 100 يزيلها وحذف المئة كلها يُبقي
    // المئة الميتة في القائمة للأبد. مسح مكتمل فارغ
    // يعني المجلد أُفرغ فعلاً (فشل القراءة/سحب المنح
    // مسح جزئي لا مكتمل) فيُفرَّغ كأي حذف آخر؛
    // ومسح غير مكتمل/مجهول الاكتمال يُبقي الحارس.
    scanComplete: Boolean = false
): FolderPlaylistImport {
    val existing = playlists.find { it.sourceTreeUri == treeUriString }
    if (existing != null) {
        // v1.0.18 (521): إعادة الاستيراد تستبدل العناصر بمسح
        // جديد — الأغلفة اليدوية تُحفَظ من القائمة القديمة
        // (المسح الجديد يعيد تشغيل سلسلة الغلاف التلقائية
        // فيمسحها لولا هذا).
        // v1.0.19 (528): كما الأغلفة — وقت الإضافة الأول
        // يُحفَظ هو الآخر (المسح الجديد يختم عناصره كلها
        // بـ «الآن» فيصير كل شيء «الأحدث» لولا هذا).
        val syncedItems = if (items.isEmpty() &&
            existing.items.isNotEmpty() && !scanComplete
        ) existing.items
        else preserveManualTags(existing.items, preserveAddedAtMs(existing.items, preserveManualArtwork(existing.items, items)))
        return FolderPlaylistImport.Reused(
            existing.copy(
                name = "مجلد: ${folderName.trim()}",
                items = syncedItems,
                description = "${syncedItems.size} ملفات وسائط متزامنة"
            )
        )
    }
    return FolderPlaylistImport.Created(
        Playlist(
            id = UUID.randomUUID().toString(),
            name = "مجلد: ${folderName.trim()}",
            description = "${items.size} ملفات وسائط مستوردة",
            items = items,
            checkpoint = null,
            sourceTreeUri = treeUriString
        )
    )
}

/**
 * v1.0.13 (109) — أسماء القوائم المدمجة عربية فقط، من مصدر
 * واحد: «المفضلة» و«التحميلات» بلا أي لاحقة إنجليزية. تُستخدَم
 * عند إنشاء القائمتين وعند تحميل قوائم محفوظة قديمة ما زالت
 * تحمل الاسم الثنائي «المفضلة (Favorites)» فتُصحَّح عند القراءة.
 */
internal fun builtinPlaylistName(playlistId: String): String = when (playlistId) {
    "fav_playlist" -> "المفضلة"
    "downloads_playlist" -> "التحميلات"
    else -> playlistId
}

/**
 * v1.0.14 (203 — بقية) — هل هذا الاسم هو الاسم الاحتياطي
 * المخترَع من `extractFileName` نفسه (`media_<أرقام>.mp3|mp4`)،
 * لا اسماً من الخادم ولا من المستخدم؟ النمط نفسه الذي
 * يستخدمه [retypeInventedFallbackName] أدناه — مصدر واحد
 * للنمط، فلا تنحرف نسختان. تستخدمه بطاقة الفحص لإخفاء
 * الاسم الملفَّق حتى يختار المستخدم النوع (انظر
 * `DownloaderScreen.kt`)؛ فالاسم المحفوظ كان صحيحاً
 * أصلاً منذ v1.0.13، والخطأ الظاهري في البطاقة وحدها.
 */
internal fun isInventedFallbackName(name: String): Boolean =
    Regex("\\Amedia_\\d+\\.(mp4|mp3)\\z").matches(name)

/**
 * v1.0.13 (203) — إعادة تنميط اسم مخترَع: اسم الملف الاحتياطي
 * الذي اخترعه `extractFileName` نفسه (`media_<أرقام>.<امتداد>`)
 * لا يحمل أي معلومة من الخادم، فإن اختار المستخدم صراحةً نوعاً
 * آخر عند التنزيل أُعيد تنميط الامتداد حسب اختياره (صوت → mp3،
 * فيديو → mp4). اسم من الخادم أو من المستخدم يُترَك كما هو
 * تماماً ولا يُمسّ. بلا أثر عندما يوافق الامتداد النوع أصلاً.
 */
internal fun retypeInventedFallbackName(name: String, mediaType: MediaType): String {
    if (!isInventedFallbackName(name)) return name
    val wanted = if (mediaType == MediaType.AUDIO) "mp3" else "mp4"
    return name.substringBeforeLast('.') + ".$wanted"
}

/**
 * v1.0.14 (206 — بقية) — يحوّل صف تنزيل إلى عنصر وسائط
 * كامل (المعرّف `dl_<id>` والاسم ونوع الوسائط ورابط الملف
 * المحفوظ)، أو null إن لم يكن للتنزيل ملف محفوظ يُستخدَم
 * (بلا رابط محفوظ أو رابط فارغ). التعيين نفسه الذي كان
 * مبنياً داخل `playDownloadedItem` — أُخرج إلى درز واحد
 * فيستعمله التشغيل والمشاركة معاً بلا نسختين.
 */
internal fun downloadItemToMediaItem(
    download: DownloadItem,
    artworkUri: String = ""
): MediaItemData? {
    val uri = download.savedUri?.takeIf { it.isNotBlank() } ?: return null
    return MediaItemData(
        id = "dl_${download.id}",
        title = download.fileName,
        artistOrDesc = "محمّل على الجهاز",
        mediaUri = uri,
        // الجولة 4: الغلاف المحفوظ في ذاكرة الأغلفة
        // بمفتاح dl_<id> (منصة/مضمّن/مصغّر/يدوي) يمرّره
        // المتصل الذي يملك Context — الدالة نقية كما كانت،
        // والتشغيل من قائمة التنزيلات لم يعد بلا غلاف رغم
        // وجوده في المكتبة (باقي الجولة 3 الموثق).
        artworkUri = artworkUri,
        durationMs = 0L,
        mediaType = download.mediaType,
        category = "التحميلات",
        isLocal = true,
        sourceChannel = download.sourceChannel,
        // الجولة 13 (حزمة B): الرابط الأصلي القابل لإعادة
        // الفحص يعبر إلى عنصر المكتبة («إعادة التحميل
        // بصيغة أخرى») فيبقى بعد خروج صف التنزيل من
        // قائمة الـ 50.
        sourceUrl = redownloadableSourceUrl(
            download.originUrl,
            download.url
        ).orEmpty()
    )
}

/**
 * الجولة المستمرة 3 — درزا غلاف التحميل النقيان: رابط
 * غلاف مقبول http(s) فقط (لا file/content من صفحة
 * منصة)، ونوع محتوى صورة أو غائب (بعض CDN لا يرسله —
 * فكّ الترميز في writeArtworkBytes هو الحكم الأخير).
 */
internal fun isPlausibleCoverUrl(url: String): Boolean {
    val clean = url.trim()
    return clean.startsWith("https://", ignoreCase = true) ||
        clean.startsWith("http://", ignoreCase = true)
}

internal fun isCoverContentType(contentType: String?): Boolean {
    val mime = contentType?.substringBefore(';')?.trim()?.lowercase()
    return mime.isNullOrBlank() || mime.startsWith("image/")
}

/**
 * الجولة 8 (تضييق cleartext): غلاف http يُجرَّب https أولاً
 * فإن نجح لم يسافر مكشوفاً، وإن فشل يُرجَع إلى http كما
 * أعطته المنصة — ترقية حيث تنجح بلا كسر غلاف لا يدعمها.
 */
internal fun coverUrlAttempts(url: String): List<String> {
    val clean = url.trim()
    if (!clean.startsWith("http://", ignoreCase = true)) return listOf(clean)
    return listOf("https://" + clean.substring("http://".length), clean)
}

/** مفتاح تفضيلات رابط غلاف تنزيل (ينجو من موت العملية بلا عمود Room). */
internal fun downloadCoverUrlPrefKey(downloadId: String): String =
    "cover_url_$downloadId"

/** مفتاح تفضيلات هدف ارتفاع HLS لتنزيل (بلا عمود Room). */
internal fun hlsTargetHeightPrefKey(downloadId: String): String =
    "hls_height_$downloadId"

/**
 * v1.0.12 (192) — حدّ «التنزيل الكبير» لتحذير الاتصال
 * المقيد: 50 ميغابايت. عتبة اختيارية من التطبيق نفسه (لا
 * رقم رسمي من VLC) — ملف أصغر منها على بيانات الهاتف لا
 * يستحق مقاطعة المستخدم، وملف أكبر يستحق تأكيداً واحداً.
 */
internal const val METERED_DOWNLOAD_WARN_BYTES: Long = 50L * 1024L * 1024L

/**
 * v1.0.12 (192) — درز نقي: هل يُطلب تأكيد قبل هذا التنزيل؟
 * نعم فقط عندما تكون الشبكة مقيدة (بيانات هاتف) والحجم
 * معروف وكبير (≥ الحدّ أعلاه) ولم يُحذَّر لهذا الرابط بعد
 * في هذه الجلسة. حجم غير معروف (−1 أو 0) لا يُحذَّر له —
 * لا يُخترَع حجم. اتصال غير مقيد (واي فاي) لا يُحذَّر له أبداً.
 */
internal fun shouldWarnMeteredDownload(
    isMetered: Boolean,
    totalBytes: Long,
    alreadyWarnedForUrl: Boolean
): Boolean = isMetered && totalBytes >= METERED_DOWNLOAD_WARN_BYTES && !alreadyWarnedForUrl

/**
 * v1.0.21 (الشريحة 2) — درز نقي: نتيجة فحص فشل قبل الوصول
 * إلى الخادم أصلاً (بلا شبكة، فشل DNS، مهلة). الأزرار
 * تتعطل (`errorNote != null`) بدل أن تبقى مفعّلة كأن الرابط
 * موثَّق — والرسالة نص عربي ثابت واحد، لا نص استثناء خام.
 */
internal fun probeFailureResult(
    url: String,
    suggestedFileName: String,
    mediaType: MediaType
): LinkInspectionResult = LinkInspectionResult(
    url = url,
    isSupportedPlatformPage = false,
    platformName = "رابط مباشر",
    suggestedFileName = suggestedFileName,
    mimeType = null,
    contentLengthBytes = -1L,
    supportsRange = false,
    detectedMediaType = mediaType,
    errorNote = PROBE_FAILURE_NOTE
)

/**
 * v1.0.21 — تسمية ملف التنزيل كدالة نقية قابلة للاختبار
 * (كان المنطق نفسه عضواً private في ViewModel لا يصل إليه
 * اختبار، ويستخدم `Uri.lastPathSegment` الذي لا يعمل في JVM).
 * الأولوية كما كانت: `Content-Disposition` ثم آخر مقطع مسار
 * ثم اسم مخترَع `media_<زمن>.<امتداد>` من المصدر الواحد.
 * تحليل المسار نصي خالص ([extractUrlPath]) — مع اختلاف
 * واحد موثَّق (جولة إصلاح v1.0.21): رابط ينتهي بـ `/` بعد
 * مقطع منقّط (`…/b.mp4/`) يُخترَع له اسم، بينما القديم
 * (`Uri.lastPathSegment`، الذي يتجاهل المقطع الفارغ
 * الأخير) كان يعيد `b.mp4`. رابط ينتهي بـ `/` بعد مقطع
 * بلا نقطة كان مخترَعاً في القديم والجديد معاً.
 */
internal fun extractDownloadFileName(
    url: String,
    contentDisposition: String?,
    mime: String?,
    mediaType: MediaType? = null
): String {
    val fromDisposition = contentDisposition
        ?.let { Regex("filename\\*?=(?:UTF-8'')?\"?([^\";]+)\"?").find(it)?.groupValues?.getOrNull(1) }
        ?.trim()
    if (!fromDisposition.isNullOrBlank()) return fromDisposition

    val pathName = extractUrlPath(url).substringAfterLast('/').trim()
    if (!pathName.isNullOrBlank() && pathName.contains(".")) return pathName

    val ext = fallbackExtensionForMediaType(mime, mediaType)
    return "media_${System.currentTimeMillis() % 10000}.$ext"
}

/**
 * v1.0.21 (الشريحة 4) — درز نقي: قيود عمل التنزيل — لا يعمل
 * العامل إلا باتصال شبكة. بلا قيد كان الإدراج دون اتصال
 * يشغّل العامل فوراً فيفشل العنصر؛ أما الآن فيبقى QUEUED
 * حتى يعود الاتصال.
 */
internal fun downloadConstraints(): Constraints =
    Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

/**
 * v1.0.21 (الشريحة 4) — درز نقي: هل تُعرض ملاحظة «بانتظار
 * الاتصال بالإنترنت» على صف التنزيل؟ نعم فقط لعنصر QUEUED
 * وجهاز بلا شبكة صالحة. تُشتق حياً عند كل عرض من حالة
 * الاتصال — لا تُحفَظ أبداً، فلا تكذب بعد إعادة التشغيل.
 * (لا إشارة في WorkInfo تميّز «ينتظر قيداً»: المراقب يطوي
 * ENQUEUED/BLOCKED معاً إلى QUEUED.)
 */
internal fun shouldShowWaitingForNetwork(
    status: DownloadStatus,
    hasNetwork: Boolean
): Boolean = status == DownloadStatus.QUEUED && !hasNetwork

/**
 * v1.0.21 (الشريحة 5.3) — نص ملاحظة سقف الـ 50: null بلا
 * قصّ فعلي، وإلا النص المثبَّت بعدد الأقدم المحذوفة.
 */
internal fun capTrimNoteText(droppedCount: Int): String? =
    if (droppedCount > 0) {
        "حُذفت أقدم $droppedCount عملية تنزيل من القائمة لأنها تتسع لـ ${LibraryPersistence.MAX_DOWNLOADS} فقط — الملفات نفسها ما زالت في مكتبتك"
    } else {
        null
    }

/**
 * v1.0.12 (187) — درز نقي: هل يُطلب إذن الإشعارات الآن؟
 * نعم مرة واحدة فقط: عند أول مقطع يُشغَّل بعد التثبيت،
 * ما دام الإذن غير ممنوح وما دام لم يُطلَب من قبل في هذه
 * الجلسة المحفوظة. طلب سابق (حتى لو رُفض) لا يُعاد عند
 * كل مقطع جديد — كان LaunchedEffect(currentItem) يطلبه
 * مع كل مقطع ما دام مرفوضاً.
 */
internal fun shouldRequestNotificationPermission(
    alreadyAsked: Boolean,
    hasPermission: Boolean,
    isTiramisuOrLater: Boolean,
    hasCurrentItem: Boolean
): Boolean = !alreadyAsked && !hasPermission && isTiramisuOrLater && hasCurrentItem

/**
 * الجولة 13 (تدقيق P1) — فئة مختفية من المكتبة (استُبعد
 * آخر مقاطعها) كانت تحبس العرض في فراغ وصف الفئات نفسه
 * مختفٍ فلا عودة إلى «الكل». الفئة الفعالة تسقط إلى
 * «All» إن لم يعد لها أي مقطع.
 */
internal fun effectiveLibraryCategory(
    selected: String,
    items: List<MediaItemData>
): String =
    if (selected == "All" ||
        items.any { it.category.equals(selected, ignoreCase = true) }
    ) {
        selected
    } else {
        "All"
}

/** v1.0.12 (192): تنزيل كبير بانتظار تأكيد المستخدم على اتصال مقيد. عامة لا داخلية لأنها نوع خاصية عامة في ViewModel. */
data class PendingMeteredDownload(
    val url: String,
    val mediaType: MediaType,
    val customFileName: String?,
    val totalBytes: Long,
    // v1.0.23 (580) — أصل فيسبوك يُمرَّر كما هو عند التأكيد،
    // فلا يبدأ تنزيل مؤكَّد بلا أصل فيفقد الاستئناف التلقائي.
    val originUrl: String = "",
    // v1.0.24 (خطة §8 خطوة 5) — خيار DASH بصوت منفصل
    // وانتهاء صلاحية الرابط: يُمرَّران كما هما عند التأكيد،
    // فلا يبدأ تنزيل مؤكَّد بلا دمج ولا انتهاء معروف.
    val audioUrl: String? = null,
    val needsAudioMux: Boolean = false,
    val expiresAtMs: Long = 0L,
    // مجلد الشخص — اسم قناة المصدر يُمرَّر عند التأكيد.
    val sourceChannel: String = "",
    // الجولة 3 — رابط الغلاف يُمرَّر عند التأكيد أيضاً.
    val thumbnailUrl: String = "",
    // الجولة 12 (P0): مصدر فيديو لطلب صوت يُفصَل صوته
    // عند الاكتمال — يُمرَّر عند التأكيد فلا يبقى فيديو
    // كاملاً في مكتبة الصوت.
    val needsAudioSplit: Boolean = false,
    // الجولة 14 (تدقيق P1): هدف ارتفاع درجة HLS من
    // جودة المستخدم — يُمرَّر عند التأكيد كغيره.
    val hlsTargetHeight: Int = 0,
    // الجولة 17: هوية الوسيط المختار من وسائط متعددة —
    // تُمرَّر عند التأكيد فلا يبدأ تنزيل مؤكَّد بلا هوية
    // فيستأنف الأول بدل المختار.
    val mediaLabel: String = "",
    // دفعة 5: نسخة إضافية مقصودة (إعادة تحميل بصيغة
    // أخرى) تمرّ عند التأكيد فلا يدمجها منع التكرار.
    val allowDuplicateCopy: Boolean = false
)

/**
 * الجولة 13 (حزمة B) — طلب «إعادة التحميل بصيغة أخرى»
 * الجاري: عنوان العنصر المحمَّل ورابطه الأصلي القابل
 * لإعادة الفحص. [failureNote] غير فارغة = لا رابط أصلي
 * محفوظ أصلاً فيعرض الحوار الرسالة الصادقة فوراً بلا
 * فحص. وإلا يمرّ الفحص بآلية فحص الروابط القائمة
 * (`setDownloadUrl` → `linkInspection`) ويعرض الحوار
 * خيارات [redownloadFormatOptions] منه — فلا مسار فحص
 * ثانٍ. الاختيار يبدأ تنزيلاً جديداً بمعرّف جديد
 * (`requestDownload`) فتبقى النسخة الأصلية كما هي.
 */
data class RedownloadRequest(
    val title: String,
    val sourceUrl: String,
    val sourceChannel: String = "",
    val failureNote: String? = null
)

/**
 * v1.0.17 (253) — حالة تمريرة «جلب الأغلفة المفقودة»
 * اليدوية: `Done(fetched, examined, remaining)` — كم غلافاً
 * جُلب، وكم عنصراً فُحص، وكم مرشحاً بقي فوق الحدّ (0 عادةً).
 */
sealed interface ArtworkFetchState {
    data object Idle : ArtworkFetchState
    data object Running : ArtworkFetchState
    data class Done(val fetched: Int, val examined: Int, val remaining: Int) : ArtworkFetchState

    /** الجولة 25 (حزمة E): فشل غير متوقع يُقال، لا عودة صامتة لـIdle. */
    data object Failed : ArtworkFetchState
}

/** تنزيل اكتمل أثناء استعادة نسخ احتياطي — يُنهى بعدها لا قبلها. */
internal data class PendingDownloadFinalization(
    val downloadId: String,
    val fileName: String,
    val mediaType: MediaType,
    val savedUri: String,
    val announce: Boolean
)

/**
 * الجولة 25 (حزمة E) — بوابة إكمال التنزيل أثناء
 * الاستعادة (حدّ الجولة 24 الصريح): إكمال تنزيل أثناء
 * استعادة كان يضيع من المكتبة (الاستعادة تدهس قوائمه)
 * أو يدهس هو المستعادة بحالة ما قبلها. الآن يُصفّ
 * الإكمال ويُنفَّذ بعد تبديل حالة الاستعادة، فيدخل
 * فوق المكتبة المستعادة كما لو اكتمل بعدها.
 */
internal class DownloadFinalizationGate {
    private var restoring = false
    private val queue = mutableListOf<PendingDownloadFinalization>()

    @Synchronized
    fun beginRestore() {
        restoring = true
    }

    /** true = صُفّ للتنفيذ بعد الاستعادة. */
    @Synchronized
    fun offer(item: PendingDownloadFinalization): Boolean {
        if (!restoring) return false
        queue += item
        return true
    }

    /** يفتح البوابة ويعيد المصفوف بترتيب اكتماله. */
    @Synchronized
    fun endRestore(): List<PendingDownloadFinalization> {
        restoring = false
        val drained = queue.toList()
        queue.clear()
        return drained
    }
}

/**
 * v1.0.17 (253) — الحد الأقصى لمرشحي تمريرة جلب الأغلفة
 * المفقودة في التشغيل الواحد: التمريرة يدوية ومحدودة
 * بالتصميم (لا فتح 10,000 ملف)؛ مكتبة أكبر تحتاج نقرة
 * ثانية، ونص النتيجة يقول كم بقي.
 */
const val MAX_MISSING_ARTWORK_FETCH_ITEMS = 500

/**
 * v1.0.18 (528) — مفتاحا فرز المكتبة المحفوظين في
 * SharedPreferences (`vibe_player_checkpoints`): واحد لكل
 * شاشة (فيديو/صوت)، والقيمة اسم `LibrarySort`؛ غياب المفتاح
 * أو اسم غير معروف → الافتراضي (ترتيب الإدخال).
 */
private const val KEY_VIDEO_SORT = "library_sort_video"
private const val KEY_AUDIO_SORT = "library_sort_audio"

/**
 * الجولة 16 (49) — مفتاحا اتجاه الفرز (تصاعدي؟) لكل
 * شاشة. غياب المفتاح (مستخدم قبل الجولة 16) يعني
 * الاتجاه الطبيعي لخياره المحفوظ — سلوكه القديم حرفياً،
 * لا قلب صامت لمدّته/أحدثه.
 */
private const val KEY_VIDEO_SORT_ASCENDING =
    "library_sort_video_ascending"
private const val KEY_AUDIO_SORT_ASCENDING =
    "library_sort_audio_ascending"

/**
 * v1.0.21 (الشريحة 5.3) — مفتاح عدد عناصر السقف المحذوفة
 * في SharedPreferences التنزيلات: تُستعاد منه ملاحظة السقف
 * عند البدء (إن كانت القائمة ما زالت عند الحدّ)، ويُمسح
 * عند إغلاق المستخدم للملاحظة أو انكماش القائمة دون 50.
 */
private const val KEY_CAP_TRIM_COUNT = "download_cap_trimmed_count"

/**
 * دفعة 5 (كشف الروابط عند الدخول): ملف تفضيلات الكشف
 * ومفاتيحه — إعداد الفحص التلقائي (مفعَّل افتراضياً
 * بطلب علي) وبصمات المعروض/المتجاهَل مرمّزة سطراً
 * واحداً ([encodeSeenFingerprints]).
 */
private const val PREFS_LINK_DETECT = "aw_link_detect_prefs"
private const val KEY_LINK_AUTO_DETECT = "link_auto_detect_enabled"
private const val KEY_LINK_SEEN_FINGERPRINTS = "link_seen_fingerprints"

/**
 * v1.0.18 (527) — مفتاح قائمة الاستبعاد في SharedPreferences
 * نفسها: مجموعة نصية من مفاتيح `folder:` / `track:` (انظر
 * LibraryExclusions.kt).
 */
private const val KEY_LIBRARY_EXCLUSIONS = "library_exclusions"

/**
 * فرز الأشخاص (2026-12-11): مفتاح قرارات الدمج/النقل
 * اليدوية في SharedPreferences نفسها: مجموعة نصية
 * مرمّزة بـ [encodePersonOverrides]، تبقى بعد إعادة
 * التشغيل ويحترمها تجميع مجلد الشخص قبل أي تخمين.
 */
private const val KEY_PERSON_OVERRIDES = "person_overrides"

/**
 * مجلد الشخص — مفتاح بصمات أغلفة المقاطع في
 * SharedPreferences نفسها: مجموعة نصية «مفتاح مقطع\tبصمة»
 * (البصمة وحدها تُخزَّن لا الصورة — انظر PersonFolder.kt).
 */
private const val KEY_COVER_HASHES = "person_cover_hashes"

/**
 * الجولة 13 (حزمة A) — مفتاح حالة ألبومات بصمة الصوت
 * في SharedPreferences نفسها: قرارات المستخدم فقط
 * (أسماء ألبومات/نقولات/رفض اقتراحات، مرمّزة بـ
 * [encodeSpeakerAlbumState]) — البصمات نفسها في جدول
 * Room محلي مستثنى من النسخ الاحتياطي، لا هنا أبداً.
 */
private const val KEY_SPEAKER_ALBUM_STATE = "speaker_album_state"

/** أنواع العمليات الطويلة القابلة للاستئناف (حزمة F). */
private const val PENDING_MEDIASTORE_SCAN = "mediastore_scan"
private const val PENDING_ARTWORK_FETCH = "artwork_fetch"
private const val PENDING_ARTWORK_CLEAR = "artwork_clear"
private const val PENDING_BACKUP_EXPORT = "backup_export"
private const val PENDING_BACKUP_IMPORT = "backup_import"
private const val PENDING_IMPORT_FOLDER = "import_folder"
private const val PENDING_IMPORT_LOCAL = "import_local"
private const val PENDING_IMPORT_FILES = "import_files"
private const val PENDING_BULK_TAG_EDIT = "bulk_tag_edit"
private const val PENDING_BULK_TAG_RESET = "bulk_tag_reset"
private const val PENDING_WHATSAPP_STATUS_SAVE = "whatsapp_status_save"

/**
 * الجولة 27 (حزمة D): أقصى انتظار تصدير النسخ لانتهاء
 * كاتب مكتبة خلفي (مسح/استيراد…) قبل لقطته — بعده
 * يمضي التصدير ويعلن في ملخصه أن الكتابة لم تهدأ.
 */
private const val EXPORT_WRITER_WAIT_MS = 5 * 60 * 1000L

/** مفاتيح تفضيلات حالات واتساب ومعرّفا مهمتيها الخلفيتين. */
private const val KEY_WHATSAPP_TREE_URIS = "tree_uris"
private const val KEY_WHATSAPP_SAVED_KEYS = "saved_keys"
private const val WHATSAPP_STATUS_SCAN_ID = "whatsapp_status_scan"
private const val WHATSAPP_STATUS_SAVE_ID = "whatsapp_status_save_task"
private const val WHATSAPP_FORCE_SAVE_MARKER = "force_save"

class MediaPlayerViewModel(application: Application) : AndroidViewModel(application) {

    // الجولة 28 (حزمة D): حسم سجلّ استعادة ماتت
    // عمليتها في المنتصف قبل قراءة أي تفضيلات أو
    // مكتبة — «staged» يُرمى فتبقى الحالة القديمة
    // كاملة، و«committed» يُنهى (ملفات + إعدادات)
    // فتصل الحالة المستعادة كاملة. انظر AppBackup.
    private val restoreJournalRecovered = runCatching {
        AppBackup.recoverRestoreJournal(application)
    }.isSuccess

    val playback = PlaybackManager
    private val prefs = application.getSharedPreferences("vibe_player_checkpoints", Context.MODE_PRIVATE)
    private val downloadPrefs = application.getSharedPreferences(DownloadWorker.PREFS_DOWNLOADS, Context.MODE_PRIVATE)
    // دفعة 5 (كشف الروابط عند الدخول): ملف تفضيلات خاص
    // به وحده — إعداد الفحص التلقائي وبصمات الروابط
    // المعروضة/المتجاهَلة (بصمات SHA-256 لا الروابط
    // نفسها). غير مدرج في قوائم النسخ الاحتياطي عمداً:
    // ذاكرة التجاهل لا تسافر مع النسخ.
    private val linkDetectPrefs = application.getSharedPreferences(
        PREFS_LINK_DETECT, Context.MODE_PRIVATE
    )
    private val storage = LibraryPersistence(application)
    private val workManager: WorkManager? by lazy {
        runCatching { WorkManager.getInstance(application) }.getOrNull()
    }

    /**
     * الجولة 21 (حزمة F، قاعدة علي 2026-12-13): إطلاق
     * عملية طويلة في الخلفية المضمونة — نطاق التطبيق +
     * خدمة أمامية بإشعار تقدم + سجل استئناف بعد موت
     * العملية ([BackgroundTasks])، بدل `viewModelScope`
     * الذي يموت بإغلاق التطبيق. العمليات القصيرة
     * التفاعلية (فحص رابط، حفظ نقطة) تبقى كما هي.
     */
    private fun launchLongTask(
        id: String,
        title: String,
        pending: PendingBackgroundTask? = null,
        dispatcher: kotlinx.coroutines.CoroutineDispatcher =
            Dispatchers.IO,
        // الجولة 26 (عيب كونان): استئناف مستنفد لا
        // ينفّذ البلوك — من ضبط حالة «جارٍ» قبل
        // الإطلاق يصفّرها هنا لا في finally البلوك.
        onExhausted: (() -> Unit)? = null,
        block: suspend kotlinx.coroutines.CoroutineScope.(report: (done: Int, total: Int) -> Unit) -> Unit
    ): Job = BackgroundTasks.launch(
        context = getApplication<Application>(),
        id = id,
        title = title,
        pending = pending,
        dispatcher = dispatcher,
        onExhausted = onExhausted,
        block = block
    )

    /**
     * إعادة إطلاق عمليات طويلة سُجّلت ولم تنتهِ (ماتت
     * العملية أثناءها رغم الخدمة الأمامية): كل نوع
     * idempotent فإعادة تنفيذه من البداية آمنة بلا
     * تكرار. يُستدعى مرة عند الإقلاع بعد تحميل المكتبة.
     */
    private fun resumePendingLongTasks() {
        val app = getApplication<Application>()
        // الجولة 25: قراءة الإقلاع تعلّم المهام مستأنفة
        // فيُحسب إطلاقها على عدّاد محاولاتها — مهمة
        // تفشل دائماً تتوقف معلنة بعد السقف لا تُعاد
        // عند كل إقلاع بلا نهاية.
        for (task in BackgroundTasks.takePendingForResume(app)) {
            // الجولة 24 (حزمة D): سجل تالف المعاملات أو
            // نوع مجهول يُمحى بدل البقاء للأبد يُفحص
            // عند كل إقلاع ولا يُنفَّذ أبداً.
            fun dropInvalid() =
                BackgroundTasks.clearPendingTask(app, task)
            when (task.kind) {
                PENDING_MEDIASTORE_SCAN -> runMediaStoreScan(app)
                PENDING_ARTWORK_FETCH -> fetchMissingArtwork(app)
                PENDING_ARTWORK_CLEAR -> clearArtworkCache(app)
                PENDING_BACKUP_EXPORT -> {
                    val param = task.params.firstOrNull()
                    if (param.isNullOrBlank()) dropInvalid()
                    else exportBackup(Uri.parse(param), app)
                }
                PENDING_BACKUP_IMPORT -> {
                    val param = task.params.firstOrNull()
                    if (param.isNullOrBlank()) dropInvalid()
                    else importBackup(Uri.parse(param), app)
                }
                PENDING_IMPORT_FOLDER -> {
                    val param = task.params.firstOrNull()
                    if (param.isNullOrBlank()) dropInvalid()
                    else importFolderAsPlaylist(Uri.parse(param), app)
                }
                PENDING_IMPORT_LOCAL -> {
                    val uri = task.params.getOrNull(0)
                    val isVideo = task.params.getOrNull(1) == "video"
                    if (uri.isNullOrBlank()) {
                        dropInvalid()
                    } else {
                        // استئناف صامت: لا تشغيل مفاجئ عند
                        // الإقلاع لملف استُورد في جلسة سابقة.
                        importLocalMedia(
                            Uri.parse(uri), app, isVideo,
                            autoPlay = false
                        )
                    }
                }
                PENDING_IMPORT_FILES -> {
                    val customName = task.params.firstOrNull()
                        ?.takeIf { it.isNotEmpty() }
                    val uris = task.params.drop(1)
                        .map { Uri.parse(it) }
                    if (uris.isEmpty()) {
                        dropInvalid()
                    } else {
                        importMultipleFilesAsPlaylist(
                            uris, app, customName
                        )
                    }
                }
                // الجولة 22 (حزمة C): عملية وسوم جماعية
                // ماتت العملية أثناءها — التطبيق والإعادة
                // idempotent فإعادة تنفيذهما آمنة.
                PENDING_BULK_TAG_EDIT -> {
                    val decoded = decodeBulkTagPending(task.params)
                    val edit = decoded?.third
                    if (decoded != null && edit != null &&
                        !edit.isEmpty
                    ) {
                        applyBulkLibraryTags(
                            decoded.first, decoded.second, edit
                        )
                    } else {
                        dropInvalid()
                    }
                }
                PENDING_BULK_TAG_RESET -> {
                    val decoded = decodeBulkTagPending(task.params)
                    if (decoded != null) {
                        resetLibraryTagsToOriginal(
                            decoded.first, decoded.second
                        )
                    } else {
                        dropInvalid()
                    }
                }
                PENDING_WHATSAPP_STATUS_SAVE -> {
                    // حفظ حالات ماتت العملية أثناءه:
                    // إعادة التنفيذ آمنة (المحفوظ لا
                    // يُنسخ ثانية — خطة منع التكرار).
                    // علامة حفظ صريح مجدداً تسبق العناصر
                    // إن وُجدت (سجل قديم بلا علامة = عادي).
                    val force = task.params.firstOrNull() ==
                        WHATSAPP_FORCE_SAVE_MARKER
                    val items = task.params
                        .drop(if (force) 1 else 0)
                        .mapNotNull { decodeWhatsAppStatusParam(it) }
                    if (items.isEmpty()) {
                        dropInvalid()
                    } else {
                        saveWhatsAppStatuses(items, force = force)
                    }
                }
                else -> dropInvalid()
            }
        }
    }

    /**
     * الجولة 22 (حزمة C) — عملية وسوم جماعية جارية
     * ونتيجة آخر عملية (بأعدادها الصادقة وزر تراجع).
     * تُعلن قبل `init` لأن استئناف عملية معلقة عند
     * الإقلاع يلمسها. لقطة التراجع في الذاكرة وحدها:
     * موت العملية بعد عملية منتهية يفقد التراجع —
     * العملية نفسها محفوظة ومستأنفة، والتراجع رفاه
     * جلسة لا وعد دائم.
     */
    private val _bulkTagBusy = MutableStateFlow(false)
    val bulkTagBusy: StateFlow<Boolean> = _bulkTagBusy.asStateFlow()
    private val _bulkTagOutcome =
        MutableStateFlow<BulkTagOutcome?>(null)
    val bulkTagOutcome: StateFlow<BulkTagOutcome?> =
        _bulkTagOutcome.asStateFlow()
    private var bulkTagUndoSnapshot:
        Map<LibraryItemKey, MediaItemData>? = null
    private var bulkTagUndoType: MediaType? = null

    private val _currentTab = MutableStateFlow(AppTab.VIDEOS)
    val currentTab: StateFlow<AppTab> = _currentTab.asStateFlow()

    private val _allVideos = MutableStateFlow<List<MediaItemData>>(emptyList())
    val allVideos: StateFlow<List<MediaItemData>> = _allVideos.asStateFlow()

    private val _allAudios = MutableStateFlow<List<MediaItemData>>(emptyList())
    val allAudios: StateFlow<List<MediaItemData>> = _allAudios.asStateFlow()

    private val _playlists = MutableStateFlow<List<Playlist>>(emptyList())
    val playlists: StateFlow<List<Playlist>> = _playlists.asStateFlow()

    private val _playbackHistory = MutableStateFlow<List<PlaybackHistoryEntry>>(emptyList())
    val playbackHistory: StateFlow<List<PlaybackHistoryEntry>> = _playbackHistory.asStateFlow()

    /**
     * الجولة 17 (حزمة B، تدقيق P3 بند 50) — عدّادات
     * التشغيل بمفتاح [playCountKey] لقائمة «الأكثر
     * تشغيلاً». العدّ يبدأ من أول تشغيل بعد هذه
     * الجولة (جدول `play_counts`)؛ ما قبلها غير معروف
     * ولا يُدَّعى. إحصاء محلي: لا يدخل النسخ
     * الاحتياطي (كبصمات الصوت).
     */
    private val _playCounts =
        MutableStateFlow<Map<String, PlayCount>>(emptyMap())
    val playCounts: StateFlow<Map<String, PlayCount>> =
        _playCounts.asStateFlow()

    /**
     * القائمتان الذكيتان («الأكثر تشغيلاً»/«المضافة
     * حديثاً») مشتقتان من المكتبة كلها والعدّادات —
     * افتراضيتان لا تُحفَظان في جدول القوائم.
     */
    val smartPlaylists: StateFlow<List<Playlist>> = combine(
        _allAudios, _allVideos, _playCounts
    ) { audios, videos, counts ->
        buildSmartPlaylists(audios + videos, counts)
    }.flowOn(Dispatchers.Default).catch {
        emit(buildSmartPlaylists(emptyList(), emptyMap()))
    }.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000),
        buildSmartPlaylists(emptyList(), emptyMap())
    )

    /**
     * v1.0.17 (253/254) — حالة تمريرة «جلب الأغلفة المفقودة»
     * وعدد ملفات «مسح ذاكرة الغلاف»: يقرأهما قسم «ذاكرة الغلاف»
     * في الإعدادات لعرض النتيجة. `artworkCacheClearedCount`
     * null تعني «لم يُشغَّل المسح في هذه الجلسة».
     */
    private val _artworkFetchState = MutableStateFlow<ArtworkFetchState>(ArtworkFetchState.Idle)
    val artworkFetchState: StateFlow<ArtworkFetchState> = _artworkFetchState.asStateFlow()

    // v1.0.20 (F3-clear): حارس إعادة دخول «مسح ذاكرة
    // الغلاف» — على نمط حارس `fetchMissingArtwork`
    // (`Running` أعلاه) لكن بمزلاج قابل لإعادة الاكتساب
    // بعد انتهاء المسح؛ لا `OneShotGuard` (دورة حياة
    // الحوار لا المهمة).
    private val artworkClearGuard = ArtworkClearGuard()

    private val _artworkCacheClearedCount = MutableStateFlow<Int?>(null)
    val artworkCacheClearedCount: StateFlow<Int?> = _artworkCacheClearedCount.asStateFlow()

    // الجولة 25 (حزمة E): مسح ذاكرة الغلاف جارٍ — يمنع
    // جلب الأغلفة المتزامن معه (كانا يعملان معاً فيحذف
    // المسح ملفات كتبها الجلب للتو أو يربط الجلب ملفات
    // محذوفة)، وتقرأه الواجهة لتعطيل الزرين بصدق.
    private val _artworkCacheClearing = MutableStateFlow(false)
    val artworkCacheClearing: StateFlow<Boolean> =
        _artworkCacheClearing.asStateFlow()

    // الجولة 26 (حزمة E): فشل مسح ذاكرة الغلاف يُقال
    // صراحة — كان الاستثناء يُبتلع فيبقى عدد مسح سابق
    // معروضاً كأنه نتيجة هذه المحاولة.
    private val _artworkCacheClearFailed =
        MutableStateFlow(false)
    val artworkCacheClearFailed: StateFlow<Boolean> =
        _artworkCacheClearFailed.asStateFlow()

    /**
     * الجولة 12 (P0-9) — حالة النسخ الاحتياطي داخل
     * التطبيق: نص نتيجة آخر تصدير/استعادة (ملخص صادق
     * بالأعداد وتنبيه SAF) أو رسالة فشل؛ null = لم يُشغَّل
     * في هذه الجلسة. تقرأه الإعدادات.
     */
    private val _backupResultText = MutableStateFlow<String?>(null)
    val backupResultText: StateFlow<String?> = _backupResultText.asStateFlow()

    private val _backupBusy = MutableStateFlow(false)
    val backupBusy: StateFlow<Boolean> = _backupBusy.asStateFlow()

    // الجولة 25 (حزمة E): تقدم النسخ الاحتياطي 0..1 —
    // كان مؤشراً غير محدد رغم أن مهمة الخلفية تقبل
    // إبلاغ تقدم ولم يُستعمل أبداً في التصدير/الاستعادة.
    private val _backupProgress = MutableStateFlow<Float?>(null)
    val backupProgress: StateFlow<Float?> =
        _backupProgress.asStateFlow()

    // الجولة 26 (حزمة E): إخفاء ملخص النسخ الاحتياطي
    // بعد قراءته — كان يبقى معروضاً طوال الجلسة فيُقرأ
    // كأنه نتيجة عملية جديدة.
    fun clearBackupResultText() {
        _backupResultText.value = null
    }

    private val downloadFinalizationGate =
        DownloadFinalizationGate()

    // الجولة 26 (حزمة D): بوابة الاستعادة ضد المسح/
    // الاستيراد/المزامنة/حفظ واتساب — انظر RestoreGate.
    private val restoreGate = RestoreGate()

    private val _selectedVideo = MutableStateFlow<MediaItemData?>(null)
    val selectedVideo: StateFlow<MediaItemData?> = _selectedVideo.asStateFlow()

    private val _isAudioPlayerExpanded = MutableStateFlow(false)
    val isAudioPlayerExpanded: StateFlow<Boolean> = _isAudioPlayerExpanded.asStateFlow()

    // v1.0.15 (233): بحث مستقل لكل تبويب — سابقة فئات
    // الفيديو/الصوت المنفصلة نفسها (`_selectedVideoCategory` /
    // `_selectedAudioCategory`)؛ نص بحث الفيديوهات لا يظهر
    // في الموسيقى ولا العكس، ويبقى كل نص عند العودة إلى تبويبه.
    private val _videoSearchQuery = MutableStateFlow("")
    val videoSearchQuery: StateFlow<String> = _videoSearchQuery.asStateFlow()

    private val _audioSearchQuery = MutableStateFlow("")
    val audioSearchQuery: StateFlow<String> = _audioSearchQuery.asStateFlow()

    private val _selectedVideoCategory = MutableStateFlow("All")
    val selectedVideoCategory: StateFlow<String> = _selectedVideoCategory.asStateFlow()

    private val _selectedAudioCategory = MutableStateFlow("All")
    val selectedAudioCategory: StateFlow<String> = _selectedAudioCategory.asStateFlow()

    // v1.0.18 (528): فرز المكتبة لكل شاشة — محفوظ (انظر
    // KEY_VIDEO_SORT / KEY_AUDIO_SORT)، ويُقرأ عند البناء
    // فيبقى اختيار المستخدم بعد إعادة التشغيل. الفرز عرضي
    // فقط (`sortLibraryItems` على نسخة معروضة) فلا يمسّ
    // ترتيب القوائم المخزّنة ولا ترتيب التشغيل.
    private val _videoSort = MutableStateFlow(
        LibrarySort.fromName(prefs.getString(KEY_VIDEO_SORT, null))
    )
    val videoSort: StateFlow<LibrarySort> = _videoSort.asStateFlow()

    private val _audioSort = MutableStateFlow(
        LibrarySort.fromName(prefs.getString(KEY_AUDIO_SORT, null))
    )
    val audioSort: StateFlow<LibrarySort> = _audioSort.asStateFlow()

    // الجولة 16 (49): اتجاه الفرز لكل شاشة — محفوظ،
    // وغيابه يعني الطبيعي للخيار المحفوظ (انظر المفتاحين).
    private val _videoSortAscending = MutableStateFlow(
        if (prefs.contains(KEY_VIDEO_SORT_ASCENDING)) {
            prefs.getBoolean(KEY_VIDEO_SORT_ASCENDING, true)
        } else {
            librarySortNaturalAscending(_videoSort.value)
        }
    )
    val videoSortAscending: StateFlow<Boolean> =
        _videoSortAscending.asStateFlow()

    private val _audioSortAscending = MutableStateFlow(
        if (prefs.contains(KEY_AUDIO_SORT_ASCENDING)) {
            prefs.getBoolean(KEY_AUDIO_SORT_ASCENDING, true)
        } else {
            librarySortNaturalAscending(_audioSort.value)
        }
    )
    val audioSortAscending: StateFlow<Boolean> =
        _audioSortAscending.asStateFlow()

    // v1.0.18 (527): قائمة الاستبعاد — محفوظة (انظر
    // KEY_LIBRARY_EXCLUSIONS)، تُقرأ عند البناء وتبقى عبر
    // إعادة التشغيل؛ رفع قيد لا يعيد العنصر تلقائياً —
    // المسح التالي يعيده.
    private val _exclusions = MutableStateFlow(
        prefs.getStringSet(KEY_LIBRARY_EXCLUSIONS, null)?.toSet() ?: emptySet()
    )
    val exclusions: StateFlow<Set<String>> = _exclusions.asStateFlow()

    // فرز الأشخاص: قرارات دمج/نقل يدوية محفوظة (انظر
    // KEY_PERSON_OVERRIDES)، تُقرأ عند البناء.
    private val _personOverrides = MutableStateFlow(
        decodePersonOverrides(
            prefs.getStringSet(KEY_PERSON_OVERRIDES, null)?.toSet() ?: emptySet()
        )
    )
    val personOverrides: StateFlow<PersonOverrides> = _personOverrides.asStateFlow()

    // مجلد الشخص: بصمات أغلفة محفوظة (مفتاح مقطع ← dHash)،
    // تُقرأ عند البناء وتُستكمل عند فتح القسم
    // (ensureCoverHashes) — لا فكّ صور عند بدء التطبيق.
    private val _coverHashes = MutableStateFlow(
        (prefs.getStringSet(KEY_COVER_HASHES, null) ?: emptySet())
            .mapNotNull { line ->
                val parts = line.split('\t', limit = 2)
                val hash = parts.getOrNull(1)?.toLongOrNull()
                if (parts.size == 2 && hash != null && hash != 0L) {
                    parts[0] to hash
                } else {
                    null
                }
            }.toMap()
    )
    val coverHashes: StateFlow<Map<String, Long>> = _coverHashes.asStateFlow()

    /**
     * مجلد الشخص: تجميع بالإشارات الثلاث، مشتق لحظة
     * تغيّر أي مدخل — بلا قائمة مخزَّنة ثانية، ومن
     * القوائم الكاملة لا المفلترة ببحث/فئة (الفرز
     * السابق كان على قائمة مفلترة فيختفي أشخاص).
     */
    // الجولة 14 (ملاحظة علي): مجلد الشخص منفصل بالنوع
    // — مجموعات الصوت في تبويب الاستماع ومجموعات
    // الفيديو في تبويب التشغيل، لا مجموعة تخلطهما.
    // الجولة 19: النوع يُمرَّر للتجميع نفسه فيُصفّي له،
    // فعنصر من النوع الآخر في قائمة التبويب لا يدخل
    // مجلداته ولو تسلّل للقائمة المحفوظة.
    val personFoldersAudio: StateFlow<PersonFolderResult> = combine(
        _allAudios, _personOverrides, _coverHashes
    ) { audios, overrides, hashes ->
        groupPersonFolders(
            audios, overrides, hashes, mediaType = MediaType.AUDIO
        )
    }.flowOn(Dispatchers.Default).catch {
        emit(PersonFolderResult(emptyList(), emptyList()))
    }.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000),
        PersonFolderResult(emptyList(), emptyList())
    )

    val personFoldersVideo: StateFlow<PersonFolderResult> = combine(
        _allVideos, _personOverrides, _coverHashes
    ) { videos, overrides, hashes ->
        groupPersonFolders(
            videos, overrides, hashes, mediaType = MediaType.VIDEO
        )
    }.flowOn(Dispatchers.Default).catch {
        emit(PersonFolderResult(emptyList(), emptyList()))
    }.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000),
        PersonFolderResult(emptyList(), emptyList())
    )

    // الجولة 19 (باقي الجولة 18): حالة توسيع مجلد
    // الشخص تعيش هنا طوال الجلسة لكل نوع على حدة،
    // فتبقى عند مغادرة العرض (تبديل عرض/تبويب يفكّ
    // تركيب الشاشة) والعودة إليه داخل الجلسة.
    private val _personFolderExpansion = MutableStateFlow(
        mapOf(
            MediaType.AUDIO to PersonFolderExpansion(),
            MediaType.VIDEO to PersonFolderExpansion()
        )
    )
    val personFolderExpansion:
        StateFlow<Map<MediaType, PersonFolderExpansion>> =
        _personFolderExpansion.asStateFlow()

    fun updatePersonFolderExpansion(
        mediaType: MediaType,
        expansion: PersonFolderExpansion
    ) {
        _personFolderExpansion.value =
            _personFolderExpansion.value + (mediaType to expansion)
    }

    // الجولة 20 (باقي الجولة 19): حالة توسيع عرض
    // الألبومات تعيش هنا طوال الجلسة بمفاتيح
    // مجموعاتها، فتبقى عند مغادرة العرض (تبديل
    // عرض/تبويب يفكّ تركيب الشاشة) والعودة إليه —
    // كحالة مجلد الشخص أعلاه، وكانت تُنسى.
    private val _albumsExpansion =
        MutableStateFlow<Set<String>>(emptySet())
    val albumsExpansion: StateFlow<Set<String>> =
        _albumsExpansion.asStateFlow()

    fun updateAlbumsExpansion(expanded: Set<String>) {
        _albumsExpansion.value = expanded
    }

    // الجولة 22 (حزمة D): حالة تصفح المجلد الهرمي داخل
    // الاستماع تعيش هنا طوال الجلسة — المسار الحالي
    // ونطاق التشغيل (المجلد وفروعه/المستوى فقط) وعرض
    // «بلا مسار معروف» — فتبقى عند مغادرة العرض والعودة
    // كتوسيع الألبومات أعلاه.
    private val _folderBrowserPath =
        MutableStateFlow<List<String>>(emptyList())
    val folderBrowserPath: StateFlow<List<String>> =
        _folderBrowserPath.asStateFlow()

    fun updateFolderBrowserPath(path: List<String>) {
        _folderBrowserPath.value = path
    }

    private val _folderBrowserIncludeSubfolders =
        MutableStateFlow(true)
    val folderBrowserIncludeSubfolders: StateFlow<Boolean> =
        _folderBrowserIncludeSubfolders.asStateFlow()

    fun updateFolderBrowserIncludeSubfolders(include: Boolean) {
        _folderBrowserIncludeSubfolders.value = include
    }

    private val _folderBrowserShowUnknown =
        MutableStateFlow(false)
    val folderBrowserShowUnknown: StateFlow<Boolean> =
        _folderBrowserShowUnknown.asStateFlow()

    fun updateFolderBrowserShowUnknown(show: Boolean) {
        _folderBrowserShowUnknown.value = show
    }

    // ---- الجولة 13 (حزمة A): مجلد الشخص ببصمة صوت المتحدث ----

    // حالة الألبومات (قرارات المستخدم) تُقرأ عند البناء.
    private val _speakerAlbumState = MutableStateFlow(
        decodeSpeakerAlbumState(
            prefs.getStringSet(KEY_SPEAKER_ALBUM_STATE, null)?.toSet()
                ?: emptySet()
        )
    )
    val speakerAlbumState: StateFlow<SpeakerAlbumState> =
        _speakerAlbumState.asStateFlow()

    // بصمات الصوت المحمّلة من Room (مفتاح مقطع ← بصمة)؛
    // تُحمَّل عند فتح القسم وبعد كل مسح، لا عند بدء
    // التطبيق. null = لم تُحمَّل بعد في هذه الجلسة.
    // الجولة 26 (حزمة E): فشل حذف بصمات الصوت يُقال
    // في الإعدادات — كان يُبتلع وتُعرض القائمة فارغة
    // كأن الحذف نجح ثم تعود البصمات عند الإقلاع.
    private val _voiceprintDeleteFailed =
        MutableStateFlow(false)
    val voiceprintDeleteFailed: StateFlow<Boolean> =
        _voiceprintDeleteFailed.asStateFlow()

    private val _voiceprints =
        MutableStateFlow<Map<String, TrackVoiceprint>?>(null)
    val voiceprints: StateFlow<Map<String, TrackVoiceprint>?> =
        _voiceprints.asStateFlow()

    // جيل البصمات: يزداد عند حذفها كلها، فإعادة تحميل
    // بدأت قبل الحذف لا تُطبَّق بعده وتعيد المحذوف للواجهة.
    @Volatile
    private var voiceprintsGeneration: Int = 0

    private val _voiceprintScanState =
        MutableStateFlow(VoiceprintScanUiState())
    val voiceprintScanState: StateFlow<VoiceprintScanUiState> =
        _voiceprintScanState.asStateFlow()

    // هل محرك البصمة الأصلي متاح على هذا الجهاز؟ null =
    // لم يُفحص بعد. جهاز بلا مكتبة يبقى على الفرز النصي.
    private val _voiceprintEngineAvailable = MutableStateFlow<Boolean?>(null)
    val voiceprintEngineAvailable: StateFlow<Boolean?> =
        _voiceprintEngineAvailable.asStateFlow()

    // معايرة عتبة مخزّنة مؤقتاً بمفتاح البصمات حتى لا
    // تُعاد حسابات الأزواج مع كل تغيّر مكتبة.
    // الجولة 24: تدفقا الصوت والفيديو يحسبان على
    // Dispatchers.Default معاً — كتابة المفتاح قبل
    // القيمة كانت تتيح لقارئ متزامن مفتاحاً جديداً
    // مع عتبة قديمة. القيمة أولاً ثم المفتاح،
    // وكلاهما volatile لترتيب الرؤية بين الخيوط.
    @Volatile
    private var calibrationCacheKeyValue: Int = Int.MIN_VALUE
    @Volatile
    private var calibrationCache: VoiceThresholds = VoiceThresholds()

    /**
     * ألبومات الصوت مشتقة لحظة تغيّر أي مدخل: إسناد
     * بثلاث مناطق ([assignSpeakerAlbums]) بعتبة معايَرة
     * ذاتياً من إشارات النص. بلا بصمات محمّلة النتيجة
     * null فتعرض الواجهة الفرز النصي سقوطاً.
     */
    // الجولة 14 (ملاحظة علي): ألبومات بصمة الصوت
    // منفصلة بالنوع — تدفق للصوت وتدفق للفيديو،
    // والإسناد والاقتراحات ضمن النوع نفسه فقط.
    val speakerAlbumsAudio: StateFlow<SpeakerAlbumsResult?> = combine(
        _allAudios, _allVideos, _voiceprints, _speakerAlbumState
    ) { audios, videos, voiceprints, albumState ->
        if (voiceprints == null) {
            null
        } else {
            // الجولة 19: التمييز بالمفتاح والنوع معاً —
            // نسختا ملف واحد بنوعين لا تحجب إحداهما الأخرى.
            val items = (audios + videos).distinctBy {
                personTrackKey(it) to it.mediaType
            }
            val thresholds = calibratedThresholds(items, voiceprints, albumState)
            assignSpeakerAlbums(
                items, voiceprints, albumState, thresholds,
                mediaType = MediaType.AUDIO
            )
        }
    }.flowOn(Dispatchers.Default).catch {
        emit(null)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val speakerAlbumsVideo: StateFlow<SpeakerAlbumsResult?> = combine(
        _allAudios, _allVideos, _voiceprints, _speakerAlbumState
    ) { audios, videos, voiceprints, albumState ->
        if (voiceprints == null) {
            null
        } else {
            // الجولة 19: التمييز بالمفتاح والنوع معاً —
            // نسختا ملف واحد بنوعين لا تحجب إحداهما الأخرى.
            val items = (audios + videos).distinctBy {
                personTrackKey(it) to it.mediaType
            }
            val thresholds = calibratedThresholds(items, voiceprints, albumState)
            assignSpeakerAlbums(
                items, voiceprints, albumState, thresholds,
                mediaType = MediaType.VIDEO
            )
        }
    }.flowOn(Dispatchers.Default).catch {
        emit(null)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /**
     * عتبة معايَرة من أزواج نفس الاسم+القناة/أسماء
     * مختلفة، مضافاً إليها أزواج قرارات المستخدم
     * المؤكدة/المرفوضة (الجولة 23). مفتاح الذاكرة
     * يرى الوسوم والبصمات والقرارات فلا تبقى عتبة
     * قديمة بعد تحرير وسوم أو إعادة مسح أو نقل.
     */
    private fun calibratedThresholds(
        items: List<MediaItemData>,
        voiceprints: Map<String, TrackVoiceprint>,
        albumState: SpeakerAlbumState
    ): VoiceThresholds {
        val itemByKey = items.associateBy { personTrackKey(it) }
        fun nameKey(trackKey: String): String {
            val item = itemByKey[trackKey] ?: return ""
            val (rawName, _) = resolveArtistName(item)
            // الجولة 32: لقب/عام وحده لا أزواج
            // «نفس الشخص» في المعايرة.
            return personNameKey(rawName)
        }
        fun channelKey(trackKey: String): String =
            // الجولة 29 (حزمة D): «حالات واتساب» قناة
            // عامة — أزواجها ليست «نفس الشخص» للمعايرة.
            personChannelKey(
                itemByKey[trackKey]?.sourceChannel ?: ""
            )
        // الجولة 21: مفتاح بنسختين لا نوع واحد له —
        // تصنيفه صوتاً (أول نسخة) كان يستبعد أزواج
        // معايرة صالحة لنسخته الفيديو؛ مجهول النوع هنا
        // فلا يُستبعد زوج بسببه.
        val typesByKey = items.groupBy(
            { personTrackKey(it) }, { it.mediaType }
        )
        fun typeOfKey(key: String): MediaType? =
            typesByKey[key]?.distinct()?.singleOrNull()
        val cacheKey = calibrationCacheKey(
            voiceprints, ::nameKey, ::channelKey, ::typeOfKey, albumState
        )
        if (cacheKey == calibrationCacheKeyValue) return calibrationCache
        val embedded = voiceprints.values.filter { it.embedding != null }
        val (textSame, textDifferent) = calibrationPairScores(
            embedded, ::nameKey, ::channelKey,
            typeOfKey = ::typeOfKey
        )
        val (decisionSame, decisionDifferent) =
            decisionPairScores(voiceprints, albumState)
        val thresholds = calibrateVoiceThresholds(
            textSame + decisionSame,
            textDifferent + decisionDifferent
        )
        calibrationCache = thresholds
        calibrationCacheKeyValue = cacheKey
        return thresholds
    }

    // Sleep Timer — الحالة والعدّاد يعيشان في SleepTimerManager (خدمة التشغيل)
    // حتى لا يموت المؤقّت بسحب الواجهة من قائمة التطبيقات (البند 80).
    // الـ ViewModel يمرّر فقط؛ الواجهة تقرأ هذه التدفقات نفسها كما قبل.
    val sleepTimerMode: StateFlow<SleepTimerMode> = SleepTimerManager.mode
    val sleepTimerSeconds: StateFlow<Int> = SleepTimerManager.remainingSeconds
    val isFadeOutEnabled: StateFlow<Boolean> = SleepTimerManager.fadeOutEnabled

        // MediaStore Scan (البند 89) — حالة المسح التي تعرضها شاشتا الموسيقى 
        // والفيديوهات (زر «مسح الجهاز» + تقدّم + نتيجة). المسح نفسه في
        // MediaStoreScanner.kt، والدمج الإضافي فقط في mergeScannedTracks.
        private val _mediaStoreScanState =
            MutableStateFlow<MediaStoreScanState>(MediaStoreScanState.Idle)
                val mediaStoreScanState: StateFlow<MediaStoreScanState> =
            _mediaStoreScanState.asStateFlow()

    // الجولة 22 (حزمة F) — حالات واتساب: حالة القراءة،
    // مفاتيح المحفوظة (علامة صادقة تصمد بعد إعادة
    // التشغيل)، وملاحظة نتيجة الحفظ. روابط مجلدات SAF
    // الممنوحة في التفضيلات نفسها.
    private val whatsAppPrefs = application.getSharedPreferences(
        "whatsapp_status_prefs", Context.MODE_PRIVATE
    )
    private val _whatsAppStatusState =
        MutableStateFlow<WhatsAppStatusState>(WhatsAppStatusState.Idle)
    val whatsAppStatusState: StateFlow<WhatsAppStatusState> =
        _whatsAppStatusState.asStateFlow()
    private val _whatsAppSavedKeys = MutableStateFlow(
        whatsAppPrefs.getStringSet(KEY_WHATSAPP_SAVED_KEYS, emptySet())
            .orEmpty().toSet()
    )
    val whatsAppSavedKeys: StateFlow<Set<String>> =
        _whatsAppSavedKeys.asStateFlow()
    private val _whatsAppStatusNotice = MutableStateFlow<String?>(null)
    val whatsAppStatusNotice: StateFlow<String?> =
        _whatsAppStatusNotice.asStateFlow()

    // الجولة 23 (حزمة A): مؤشرا قراءة/حفظ جاريين
    // للواجهة (كانت القائمة صامتة أثناء التحديث فوقها
    // وأزرار الحفظ بلا أي إشارة)، ومفاتيح حالات تُحفظ
    // الآن فلا تُضغط مرتين، وتقدم الدفعة الحالية.
    private val _whatsAppRefreshing = MutableStateFlow(false)
    val whatsAppRefreshing: StateFlow<Boolean> =
        _whatsAppRefreshing.asStateFlow()
    // الوصول التلقائي لحالات واتساب (2026-12-22): هل
    // يستطيع التطبيق تحديد مجلدي .Statuses وقراءتهما
    // بنفسه الآن (إذن جميع الملفات في 11+، أو إذن
    // التخزين القديم قبلها)؟ الواجهة تعرض زر التفعيل
    // أو «مفعّل» بحسبه، ويُحدَّث عند كل قراءة.
    private val _whatsAppAutoAccess = MutableStateFlow(false)
    val whatsAppAutoAccess: StateFlow<Boolean> =
        _whatsAppAutoAccess.asStateFlow()
    private val _whatsAppSavingKeys =
        MutableStateFlow<Set<String>>(emptySet())
    // الجولة 24: عدّاد مرجعي لمفاتيح الحفظ الجارية
    // (دفعتان متداخلتان على الحالة نفسها).
    private val whatsAppSavingKeysTracker = WhatsAppSavingKeys()
    val whatsAppSavingKeys: StateFlow<Set<String>> =
        _whatsAppSavingKeys.asStateFlow()
    private val _whatsAppSaveProgress =
        MutableStateFlow<Pair<Int, Int>?>(null)
    val whatsAppSaveProgress: StateFlow<Pair<Int, Int>?> =
        _whatsAppSaveProgress.asStateFlow()

    // تسلسل دفعات الحفظ: دفعة ثانية أثناء الأولى كانت
    // تُبتلع صامتة لاشتراكهما معرّف المهمة (BackgroundTasks
    // يعيد الجارية ويتجاهل الجديدة) — الآن لكل دفعة
    // معرّفها وسجل استئنافها، والمزلاج يرتّب تنفيذها
    // فلا نسختين ولا مفاتيح محفوظة ضائعة بالتزامن.
    private val whatsAppSaveMutex = Mutex()
    // الجولة 24 (حزمة D): مزامنات مجلدات متعددة عند
    // الإقلاع كانت تنطلق متوازية بلا حدّ فتتنافس على
    // استخراج البيانات الوصفية والقرص؛ تُسلسَل الآن.
    private val folderSyncMutex = Mutex()
    private val whatsAppSaveBatchCounter = AtomicLong(0)
    private val whatsAppActiveSaveBatches = AtomicInteger(0)
    // طلب إعادة قراءة وصل أثناء قراءة جارية (منح مجلد
    // جديد مثلاً): يُنفَّذ بعدها بدل ابتلاعه. مهمة
    // 831: المنسّق يحسم الفحص والانتهاء بقفل واحد.
    private val whatsAppRescan = WhatsAppRescanCoordinator()
    @Volatile
    private var whatsAppLastScanFinishedMs = 0L
    // ذاكرة مدد الحالات بهويتها: استخراج مدة كل فيديو/
    // صوت عند كل تحديث كان يطيل القراءة بلا داعٍ.
    private val whatsAppDurationCache =
        ConcurrentHashMap<String, Long>()
            
    // Downloader State
    private val _activeDownloads = MutableStateFlow<List<DownloadItem>>(emptyList())
    val activeDownloads: StateFlow<List<DownloadItem>> = _activeDownloads.asStateFlow()

    private val _downloadUrl = MutableStateFlow("")
    val downloadUrl: StateFlow<String> = _downloadUrl.asStateFlow()

    private val _isInspectingLink = MutableStateFlow(false)
    val isInspectingLink: StateFlow<Boolean> = _isInspectingLink.asStateFlow()

    // v1.0.86 (طلب علي: «اعرض الخطوات لا احب ان انتظر
    // شيئ لا اعرف ماهو») — خطوة فحص الرابط الجارية
    // فعلاً الآن، تُحدَّث عند كل مرحلة تنفيذ حقيقية
    // وتُعرض في بطاقة الفحص بدل عبارة انتظار عامة.
    private val _inspectionStep = MutableStateFlow<String?>(null)
    val inspectionStep: StateFlow<String?> = _inspectionStep.asStateFlow()

    private val _linkInspection = MutableStateFlow<LinkInspectionResult?>(null)
    val linkInspection: StateFlow<LinkInspectionResult?> = _linkInspection.asStateFlow()

    // دفعة 5 (كشف الروابط عند الدخول): بطاقة الرابط
    // المكتشَف المعروضة الآن (null = صمت)، وإعداد الفحص
    // التلقائي للحافظة. الذاكرة بصمات فقط، تُقرأ عند
    // الإنشاء وتُكتب عند كل عرض/تجاهل/تحميل.
    private val _detectedLinkCard = MutableStateFlow<DetectedLink?>(null)
    val detectedLinkCard: StateFlow<DetectedLink?> =
        _detectedLinkCard.asStateFlow()

    private val _linkAutoDetectEnabled = MutableStateFlow(
        linkDetectPrefs.getBoolean(KEY_LINK_AUTO_DETECT, true)
    )
    val linkAutoDetectEnabled: StateFlow<Boolean> =
        _linkAutoDetectEnabled.asStateFlow()

    private var seenLinkFingerprints: List<String> =
        decodeSeenFingerprints(
            linkDetectPrefs.getString(KEY_LINK_SEEN_FINGERPRINTS, null)
        )

    // الجولة 13 (حزمة B): طلب إعادة التحميل بصيغة أخرى
    // الجاري (حوار اختيار الصيغة يقرأه مع linkInspection).
    private val _redownloadRequest =
        MutableStateFlow<RedownloadRequest?>(null)
    val redownloadRequest: StateFlow<RedownloadRequest?> =
        _redownloadRequest.asStateFlow()

    /**
     * v1.0.21 (الشريحة 5.3) — ملاحظة قصّ سقف الـ 50: نصها من
     * [capTrimNoteText] بعدد الأقدم المحذوفة؛ تظهر تحت رأس
     * قائمة التنزيلات وتبقى حتى إغلاقها أو انكماش القائمة
     * دون 50. العدد نفسه محفوظ في SharedPreferences فيُستعاد
     * عند البدء.
     */
    private val _downloadCapTrimNote = MutableStateFlow<String?>(null)
    val downloadCapTrimNote: StateFlow<String?> = _downloadCapTrimNote.asStateFlow()

    fun dismissDownloadCapNote() {
        _downloadCapTrimNote.value = null
        downloadPrefs.edit().remove(KEY_CAP_TRIM_COUNT).apply()
    }

    /**
     * v1.0.21 (الشريحة 4) — هل للجهاز شبكة صالحة الآن؟
     * تُقرأ عند البناء ثم تُحدَّث بمستمع شبكة (أدناه) — فتُشتق
     * منها ملاحظة «بانتظار الاتصال بالإنترنت» حياً عند كل عرض.
     */
    private val _isNetworkAvailable = MutableStateFlow(isNetworkAvailableNow(application))
    val isNetworkAvailable: StateFlow<Boolean> = _isNetworkAvailable.asStateFlow()

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            _isNetworkAvailable.value = true
        }

        override fun onLost(network: Network) {
            _isNetworkAvailable.value = isNetworkAvailableNow(application)
        }
    }

    /**
     * v1.0.11 (N4): تنبيه لمرة واحدة يُعرض في شاشة التنزيلات عندما
     * يتعذّر حذف ملف تنزيل مكتمل من الجهاز نفسه (رغم إزالة مدخله
     * من المكتبة). null تعني لا تنبيه معلّق.
     */
    private val _downloadDeleteNotice = MutableStateFlow<String?>(null)
    val downloadDeleteNotice: StateFlow<String?> = _downloadDeleteNotice.asStateFlow()

    fun clearDownloadDeleteNotice() {
        _downloadDeleteNotice.value = null
    }

    // v1.0.12 (192): تنزيل كبير معلّق بانتظار تأكيد المستخدم
    // على اتصال مقيد، وروابط حُذِّر لها في هذه الجلسة فلا
    // يُعاد التحذير لها عند كل تنزيل. المجموعة في الذاكرة
    // فقط (تُنسى بإغلاق التطبيق) — تحذير واحد لكل رابط في
    // الجلسة، لا تحذير عند كل ضغطة زر.
    private val _pendingMeteredDownload = MutableStateFlow<PendingMeteredDownload?>(null)
    val pendingMeteredDownload: StateFlow<PendingMeteredDownload?> = _pendingMeteredDownload.asStateFlow()

    private val meteredWarnedUrls = mutableSetOf<String>()

    /**
     * فصل الصوت المعلَّق ودمج صوت DASH المعلَّق (معرّف
     * التنزيل → اسم .m4a الهدف / رابط الصوت). يُستهلَكان
     * عند SUCCEEDED، ومحفوظان في تفضيلات التنزيل أيضاً
     * فينجوان من موت العملية.
     * الجولة 12 (P0): التسجيل كان يستدعي نفسه لا نهائياً
     * (`registerFacebookAudioSplit` تنادي نفسها بدل
     * الكتابة في الخريطة) فينهار أي تنزيل يحتاج فصلاً أو
     * دمجاً بـ StackOverflow — الآن في
     * [PendingAudioWorkRegistry] كتابة فعلية مختبَرة.
     */
    private val pendingAudioWork = PendingAudioWorkRegistry()

    private fun registerFacebookAudioSplit(id: String, m4aName: String) {
        pendingAudioWork.registerSplit(id, m4aName)
        downloadPrefs.edit().putString("fb_split_$id", m4aName).apply()
    }

    private fun registerFacebookAudioMux(id: String, audioUrl: String) {
        pendingAudioWork.registerMux(id, audioUrl)
        downloadPrefs.edit().putString("fb_mux_$id", audioUrl).apply()
    }

    private fun consumeFacebookAudioSplit(id: String): String? =
        pendingAudioWork.consumeSplit(
            id,
            persisted = { downloadPrefs.getString("fb_split_$id", null) },
            clearPersisted = {
                downloadPrefs.edit().remove("fb_split_$id").apply()
            }
        )

    private fun consumeFacebookAudioMux(id: String): String? =
        pendingAudioWork.consumeMux(
            id,
            persisted = { downloadPrefs.getString("fb_mux_$id", null) },
            clearPersisted = {
                downloadPrefs.edit().remove("fb_mux_$id").apply()
            }
        )

    // الجولة 14: قراءة العمل المعلّق بلا استهلاك —
    // الاستهلاك عند إنهاء المعالجة فقط، فموت العملية
    // أثناء الدمج/الفصل يعيد تشغيله عند الإقلاع بدل
    // ضياعه وإعلان فيديو صامت مكتملاً.
    private fun peekFacebookAudioSplit(id: String): String? =
        pendingAudioWork.peekSplit(id) {
            downloadPrefs.getString("fb_split_$id", null)
        }

    private fun peekFacebookAudioMux(id: String): String? =
        pendingAudioWork.peekMux(id) {
            downloadPrefs.getString("fb_mux_$id", null)
        }

    /**
     * v1.0.24 (خطة §8 خطوة 9) — كوكيز جلسة المتصفح
     * الداخلي، يضعها المتصفح نفسه بعد زيارة المستخدم
     * فيسبوك فيه (لا تُبنى من لا شيء ولا يكتبها
     * التطبيق على القرص — تعيش في ذاكرة العملية فقط،
     * وكوكيز WebView نفسها تُمسَح من القرص عند إغلاق
     * المتصفح)؛ تُرفَق بطلبات استخراج فيسبوك فقط، فتفتح
     * روابط عامة تردّ بجدار تسجيل على طلب بلا جلسة.
     * null = بلا جلسة (السلوك كما كان).
     */
    private var inAppBrowserCookies: String? = null

    /** يضع المتصفح الداخلي كوكيز جلسته لاستخراج فيسبوك؛ null لمسحها. */
    fun setInAppBrowserCookies(cookies: String?) {
        inAppBrowserCookies = cookies?.takeIf { it.isNotBlank() }
    }

    /**
     * دفعة 5 (طلب علي: «يعرف روابط الفيديوهات او الاصوات
     * بمجرد الدخول له») — نص حافظة قُرئ في الواجهة فقط
     * (MainActivity عند الاستئناف/تركيز النافذة؛ لا قراءة
     * خلفية أبداً). إن فيه رابط مدعوم لم يُعرَض/يُتجاهَل
     * من قبل ظهرت بطاقته — بلا لصق صامت وبلا أي شبكة:
     * السلوك القديم (لصق + فحص شبكي عند دخول مركز
     * التحميل) أُلغي. غير المدعوم/بلا رابط: صمت تام.
     */
    /** يعيد false فقط إن بطاقة معروضة أصلاً فلم يُفحَص النص بعد. */
    fun offerClipboardTextForLinkDetect(text: String?): Boolean {
        if (_detectedLinkCard.value != null) return false
        val detected = decideDetectedLinkCard(
            text = text,
            source = DetectedLinkSource.CLIPBOARD,
            autoDetectEnabled = _linkAutoDetectEnabled.value,
            seenFingerprints = seenLinkFingerprints.toSet(),
            currentDownloadUrl = _downloadUrl.value
        ) ?: return true
        showDetectedLinkCard(detected)
        return true
    }

    /**
     * دفعة 5 — مشاركة واردة (`ACTION_SEND`): فعل صريح من
     * المستخدم فيُعرَض رابطها المدعوم ببطاقة تحميل/تجاهل
     * ولو أُوقف الفحص التلقائي أو سبق تجاهل الرابط من
     * الحافظة — لا لصق وفحص صامت كما كان. العنوان من
     * موضوع المشاركة المحلي فقط، بلا شبكة قبل «تحميل».
     */
    fun offerSharedTextForLinkDetect(text: String?, subject: String?) {
        // مشاركة صريحة إلى المشغل (علي 2027-01-01: شارك
        // Threads واختار المشغل فلم يحدث شيء): تفتح شاشة
        // التحميل ويبدأ فحص الرابط وعرض الجودات مباشرة،
        // لا بطاقة صامتة ولا صمت. رابط غير مدعوم يُفحص
        // أيضاً فيظهر سبب الرفض الصادق في الشاشة نفسها.
        val combined = listOfNotNull(text, subject).joinToString("\n")
        val detected = decideDetectedLinkCard(
            text = combined,
            source = DetectedLinkSource.SHARE,
            autoDetectEnabled = _linkAutoDetectEnabled.value,
            seenFingerprints = seenLinkFingerprints.toSet(),
            currentDownloadUrl = "",
            sharedTitle = subject
        )
        val url = detected?.url
            ?: extractAllHttpUrls(combined).firstOrNull()
            ?: return
        detected?.let { rememberLinkFingerprint(it.fingerprint) }
        _detectedLinkCard.value = null
        setTab(AppTab.DOWNLOADER)
        setDownloadUrl(url)
    }

    /** عرض البطاقة وتسجيل بصمتها معروضةً فوراً فلا تعود كل دخول. */
    private fun showDetectedLinkCard(detected: DetectedLink) {
        rememberLinkFingerprint(detected.fingerprint)
        _detectedLinkCard.value = detected
    }

    private fun rememberLinkFingerprint(fingerprint: String) {
        seenLinkFingerprints =
            rememberSeenFingerprint(seenLinkFingerprints, fingerprint)
        linkDetectPrefs.edit()
            .putString(
                KEY_LINK_SEEN_FINGERPRINTS,
                encodeSeenFingerprints(seenLinkFingerprints)
            )
            .apply()
    }

    /**
     * زر «تحميل» في البطاقة: موافقة المستخدم الصريحة —
     * الآن فقط ينتقل الرابط لحقل التحميل ويُفحَص شبكياً
     * بتدفق مركز التحميل القائم (اختيار فيديو/صوت
     * والجودة ثم بدء التحميل هناك). لا تحميل صامت.
     */
    fun acceptDetectedLinkCard() {
        val detected = _detectedLinkCard.value ?: return
        _detectedLinkCard.value = null
        rememberLinkFingerprint(detected.fingerprint)
        setTab(AppTab.DOWNLOADER)
        setDownloadUrl(detected.url)
    }

    /** زر «تجاهل»: تُغلَق البطاقة وتبقى بصمتها فلا تعود من الحافظة. */
    fun dismissDetectedLinkCard() {
        val detected = _detectedLinkCard.value ?: return
        _detectedLinkCard.value = null
        rememberLinkFingerprint(detected.fingerprint)
    }

    /** إعداد إيقاف/تفعيل فحص الحافظة التلقائي عند الدخول. */
    fun setLinkAutoDetectEnabled(enabled: Boolean) {
        _linkAutoDetectEnabled.value = enabled
        linkDetectPrefs.edit()
            .putBoolean(KEY_LINK_AUTO_DETECT, enabled)
            .apply()
        if (!enabled &&
            _detectedLinkCard.value?.source == DetectedLinkSource.CLIPBOARD
        ) {
            _detectedLinkCard.value = null
        }
    }
    private fun isActiveNetworkMetered(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        return try {
            cm?.isActiveNetworkMetered() ?: false
        } catch (_: Exception) {
            false
        }
    }

    /**
     * v1.0.21 (الشريحة 4) — هل للجهاز شبكة صالحة (متصلة
     * ومُتحقَّق منها) الآن؟ عبر نظام Android نفسه: شبكة نشطة
     * بقدرتي INTERNET وVALIDATED. أي فشل في القراءة يُعامَل
     * كانعدام شبكة — فالملاحظة تظهر بدل أن يُوهَم المستخدم
     * بأن التنزيل يسير.
     */
    private fun isNetworkAvailableNow(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        return try {
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } catch (_: Exception) {
            false
        }
    }

    /**
     * v1.0.12 (192) — نقطة دخول زر التحميل: إن كان تنزيلاً
     * كبيراً على اتصال مقيد يُعلَّق بانتظار تأكيد المستخدم
     * (تعرضه شاشة التنزيلات بحوار) ولا يبدأ؛ وإلا يبدأ فوراً
     * كما كان. روابط المنصات الخارجية المرفوضة تبقى مرفوضة
     * داخل startDownload نفسه.
     */
    fun requestDownload(
        context: Context,
        url: String,
        mediaType: MediaType,
        customFileName: String? = null,
        // v1.0.22 (الشريحة B) — حجم الخيار المختار المفحوص
        // (لخيار فيسبوك غير الافتراضي: البحث عن الفحص بمطابقة
        // الرابط يُفوِّت رابط HD المختار، فيُمرَّر حجمه هنا
        // ليُحذَّر على الاتصال المقيد قبل أن يبدأ). -1 = غير معروف.
        knownTotalBytes: Long = -1L,
        // v1.0.23 (580) — أصل فيسبوك ("" لغيره): يُمرَّر
        // صراحةً (لا يُقرَأ من الفحص هنا — فهو يُفوِّت HD
        // بالسبب نفسه المذكور أعلاه).
        originUrl: String = "",
        // v1.0.24 (خطة §8 خطوة 5) — خيار DASH بصوت منفصل
        // وانتهاء صلاحية الرابط الموقَّع (0 = غير معروف).
        audioUrl: String? = null,
        needsAudioMux: Boolean = false,
        expiresAtMs: Long = 0L,
        // مجلد الشخص — اسم قناة المصدر ("" إن لم يُعرَف).
        sourceChannel: String = "",
        // الجولة 3 — رابط غلاف المنصة ("" إن لم يُعرَف).
        thumbnailUrl: String = "",
        // الجولة 12 (P0): طلب صوت مصدره فيديو قابل للفصل.
        needsAudioSplit: Boolean = false,
        // الجولة 14 (تدقيق P1): هدف ارتفاع HLS (0 = سقف
        // افتراضي عند العامل، لا الأعلى دائماً).
        hlsTargetHeight: Int = 0,
        // الجولة 17: هوية الوسيط المختار من وسائط متعددة
        // (تسميته؛ "" لوسيط وحيد) — تُحفَظ في العنصر.
        mediaLabel: String = "",
        // دفعة 5: نسخة إضافية مقصودة (إعادة التحميل
        // بصيغة أخرى) لا يدمجها منع التكرار.
        allowDuplicateCopy: Boolean = false
    ) {
        val cleanUrl = url.trim()
        val inspection = _linkInspection.value?.takeIf { it.url == cleanUrl }
        val totalBytes = knownTotalBytes.takeIf { it > 0 }
            ?: inspection?.contentLengthBytes ?: -1L
        if (shouldWarnMeteredDownload(
                isMetered = isActiveNetworkMetered(context),
                totalBytes = totalBytes,
                alreadyWarnedForUrl = cleanUrl in meteredWarnedUrls
            )
        ) {
            _pendingMeteredDownload.value = PendingMeteredDownload(
                url = cleanUrl,
                mediaType = mediaType,
                customFileName = customFileName,
                totalBytes = totalBytes,
                originUrl = originUrl,
                audioUrl = audioUrl,
                needsAudioMux = needsAudioMux,
                expiresAtMs = expiresAtMs,
                sourceChannel = sourceChannel,
                thumbnailUrl = thumbnailUrl,
                needsAudioSplit = needsAudioSplit,
                hlsTargetHeight = hlsTargetHeight,
                mediaLabel = mediaLabel,
                allowDuplicateCopy = allowDuplicateCopy
            )
            return
        }
        startDownload(cleanUrl, mediaType, customFileName, knownTotalBytes = totalBytes, originUrl = originUrl, audioUrl = audioUrl, needsAudioMux = needsAudioMux, expiresAtMs = expiresAtMs, sourceChannel = sourceChannel, thumbnailUrl = thumbnailUrl, needsAudioSplit = needsAudioSplit, hlsTargetHeight = hlsTargetHeight, mediaLabel = mediaLabel, allowDuplicateCopy = allowDuplicateCopy)
    }

    /** تأكيد المستخدم على التحذير: يُسجَّل الرابط كمحذَّر له ثم يبدأ التنزيل. */
    fun confirmPendingMeteredDownload() {
        val pending = _pendingMeteredDownload.value ?: return
        _pendingMeteredDownload.value = null
        meteredWarnedUrls.add(pending.url)
        startDownload(pending.url, pending.mediaType, pending.customFileName, knownTotalBytes = pending.totalBytes, originUrl = pending.originUrl, audioUrl = pending.audioUrl, needsAudioMux = pending.needsAudioMux, expiresAtMs = pending.expiresAtMs, sourceChannel = pending.sourceChannel, thumbnailUrl = pending.thumbnailUrl, needsAudioSplit = pending.needsAudioSplit, hlsTargetHeight = pending.hlsTargetHeight, mediaLabel = pending.mediaLabel, allowDuplicateCopy = pending.allowDuplicateCopy)
    }

    /** إلغاء المستخدم للتحذير: يُلغى التنزيل المعلَّق فقط، ولا يُسجَّل تحذير. */
    fun dismissPendingMeteredDownload() {
        _pendingMeteredDownload.value = null
    }

    /**
     * الجولة 13 (حزمة B) — بدء «إعادة التحميل بصيغة
     * أخرى» لعنصر محمَّل مكتمل من بطاقته في قائمة
     * التنزيلات: يُعاد فحص رابطه الأصلي (صفحة المنصة،
     * وإلا رابط الملف المباشر) بآلية الفحص القائمة،
     * ويعرض حوار الصيغة الخيارات منه. بلا رابط قابل
     * للفحص → رسالة صادقة فوراً. الأصلية لا تُمسّ هنا
     * ولا عند الاختيار (تنزيل جديد بمعرّف جديد).
     */
    fun beginRedownload(download: DownloadItem) {
        beginRedownload(
            title = download.fileName,
            sourceUrl = redownloadableSourceUrl(
                download.originUrl,
                download.url
            ),
            sourceChannel = download.sourceChannel
        )
    }

    /**
     * الجولة 13 (حزمة B) — البدء نفسه من قائمة عنصر
     * محمَّل في المكتبة (فيديو/صوت): الرابط الأصلي
     * المحفوظ مع العنصر، وإلا صف تنزيله إن بقي في
     * القائمة (عناصر ما قبل حفظ الرابط مع العنصر).
     */
    fun beginRedownload(item: MediaItemData) {
        val download = _activeDownloads.value.firstOrNull {
            "dl_${it.id}" == item.id
        }
        beginRedownload(
            title = item.title,
            // البند 107: رابط العنصر عبر فحص http(s) نفسه
            // مع سقوط لأصل صف التنزيل ورابطه، فلا يعلّق
            // الحوار على فحص لن يبدأ.
            sourceUrl = redownloadSourceForItem(
                item.sourceUrl, download?.originUrl, download?.url
            ),
            sourceChannel = item.sourceChannel.ifBlank {
                download?.sourceChannel.orEmpty()
            }
        )
    }

    private fun beginRedownload(
        title: String,
        sourceUrl: String?,
        sourceChannel: String
    ) {
        if (sourceUrl.isNullOrBlank()) {
            _redownloadRequest.value = RedownloadRequest(
                title = title,
                sourceUrl = "",
                sourceChannel = sourceChannel,
                failureNote = REDOWNLOAD_NO_SOURCE_NOTE
            )
            return
        }
        _redownloadRequest.value = RedownloadRequest(
            title = title,
            sourceUrl = sourceUrl,
            sourceChannel = sourceChannel
        )
        // فحص جديد نظيف: نتيجة فحص سابق لا تظهر في الحوار
        // لحظةً قبل وصول نتيجة هذا الرابط. setDownloadUrl
        // نفسها تملأ خانة الرابط في مركز التحميل بالرابط
        // الأصلي — ظاهر للمستخدم بصدق لا مخفي.
        _linkInspection.value = null
        _isInspectingLink.value = true
        setDownloadUrl(sourceUrl)
    }

    /** إعادة فحص الرابط الأصلي بعد فشل فحصه (زر الحوار). */
    fun retryRedownloadInspection() {
        val request = _redownloadRequest.value ?: return
        if (request.sourceUrl.isBlank()) return
        _linkInspection.value = null
        _isInspectingLink.value = true
        setDownloadUrl(request.sourceUrl)
    }

    /** إغلاق حوار إعادة التحميل بلا بدء شيء — الأصلية كما هي. */
    fun dismissRedownload() {
        _redownloadRequest.value = null
    }

    /**
     * الجولة 13 (حزمة B) — اختيار صيغة: يبدأ تنزيلاً
     * جديداً مستقلاً (معرّف جديد واسم ملف مميَّز بالصيغة)
     * بجانب الأصلية دون استبدالها، ثم ينتقل لمركز
     * التحميل ليرى المستخدم النسخة الجديدة تبدأ (وحوار
     * الاتصال المقيد إن لزم). أصل المنصة والقناة والغلاف
     * من فحص الرابط الأصلي نفسه.
     */
    fun confirmRedownload(
        context: Context,
        option: RedownloadFormatOption
    ) {
        val request = _redownloadRequest.value ?: return
        val inspection = _linkInspection.value
        _redownloadRequest.value = null
        requestDownload(
            context = context,
            url = option.url,
            mediaType = option.mediaType,
            customFileName = redownloadFileName(request.title, option),
            knownTotalBytes = option.sizeBytes,
            originUrl = inspection?.originUrl?.takeIf {
                it.isNotBlank()
            } ?: request.sourceUrl.takeIf {
                detectExternalPlatform(it) != null
            }.orEmpty(),
            audioUrl = option.audioUrl,
            needsAudioMux = option.needsAudioMux,
            expiresAtMs = option.expiresAtMs,
            sourceChannel = inspection?.sourceChannel
                ?.takeIf { it.isNotBlank() }
                ?: request.sourceChannel,
            thumbnailUrl = inspection?.thumbnailUrl.orEmpty(),
            needsAudioSplit = option.needsAudioSplit,
            hlsTargetHeight = hlsTargetHeightForQuality(option.quality),
            mediaLabel = option.mediaLabel,
            // دفعة 5: نسخة إضافية مقصودة بنص الحوار —
            // منع التكرار لا يمسّها ولو طابقت صيغة قائمة.
            allowDuplicateCopy = true
        )
        setTab(AppTab.DOWNLOADER)
    }

    /**
     * v1.0.12 (180) — تشغيل ملف منزَّل من رابطه المحفوظ، كما
     * يمرّره إشعار اكتمال التحميل. يبحث أولاً في التنزيلات
     * النشطة (ومنها المحفوظة بعد إعادة التشغيل)، ثم في
     * المكتبة برابط الوسائط؛ فإن لم يوجد عاد false فيعود
     * المتصل إلى تبويب التنزيلات بدل محاولة تشغيل لا شيء.
     * إصلاح جولة المراجعة (QA D1): قبل التشغيل يُفحَص وجود
     * الملف — مدخل مكتمل قد يبقى في التنزيلات النشطة بعد
     * حذف ملفه خارج التطبيق، فتشغيله بلا فحص يحاول تشغيل
     * رابط ميت. الغائب بيقين (downloadUriExists == false)
     * يعيد false فيعود المتصل إلى تبويب التنزيلات؛ أما غير
     * المعروف (null) فلا يُدَّعى غيابه، كما في F2.
     */
    fun playDownloadBySavedUri(savedUri: String?): Boolean {
        if (savedUri.isNullOrBlank()) return false
        // v1.0.13 (D1): القرار نفسه في resolveDownloadPlayTarget
        // (درز نقي مختبَر) — هنا التنفيذ فقط: فحص الوجود عبر
        // ContentResolver ثم تشغيل ما قرّره الدرز.
        return when (
            val target = resolveDownloadPlayTarget(
                savedUri = savedUri,
                exists = downloadUriExists(savedUri),
                downloads = _activeDownloads.value,
                library = _allVideos.value + _allAudios.value
            )
        ) {
            is DownloadPlayTarget.Download -> {
                playDownloadedItem(target.item)
                true
            }
            is DownloadPlayTarget.Library -> {
                if (target.item.mediaType == MediaType.VIDEO) playVideo(target.item) else playAudio(target.item)
                true
            }
            null -> false
        }
    }

    private var inspectJob: Job? = null

    // الجولة 9: ذاكرة نتائج فحص مؤقتة (5 دقائق) — لصق
    // الرابط نفسه ثانية يعرض البطاقة فوراً بلا شبكة.
    private val inspectionCache = InspectionCache()
    private val activeWorkJobs = mutableMapOf<String, Job>()

    /**
     * v1.0.23 (580) — مهمات إعادة الاستخراج الجارية على
     * الاستئناف (معرّف التنزيل → المهمة): خريطة مستقلة عن
     * `activeWorkJobs` قصداً — فمهمة الاستخراج تُنهي نفسها
     * بإدراج العامل، وإدراجه يلغي ما في `activeWorkJobs`
     * فلو سُجِّلت فيه لألغت نفسها. يلغيها الإيقاف والحذف
     * و`onCleared` مع مهمات العامل.
     */
    private val resumeExtractJobs = mutableMapOf<String, Job>()
    /**
     * دفعة 5 — عدّاد محاولات إعادة استخراج 403/410
     * التلقائية لكل تنزيل في التفضيلات (لا ذاكرة العملية:
     * موتها كان يصفّر الحارس فيتكرر الاستخراج وإشعار
     * الفشل بلا حدّ). الحدّ
     * [MAX_AUTO_403_REEXTRACT_ATTEMPTS] لكل بدء/استئناف
     * صريح؛ الاستئناف اليدوي يصفّره قصداً.
     */
    private fun auto403AttemptsUsed(id: String): Int =
        downloadPrefs.getInt(auto403AttemptsPrefKey(id), 0)

    private fun auto403AttemptsPrefKey(id: String): String =
        "auto403_attempts_$id"

    /**
     * هل لأصل هذا التنزيل مسار إعادة استخراج فعلي
     * (فيسبوك برابط محلول أو منصة مسجَّلة)؟ مرآة فروع
     * `resumeDownloadChecked` — بلا مسار لا وعد باسترداد
     * تلقائي ولا كتم لإشعار الفشل.
     */
    private fun canReextractOrigin(item: DownloadItem): Boolean {
        if (item.originUrl.isBlank()) return false
        val platform = detectExternalPlatform(item.originUrl)
            ?: return false
        return if (platform == "Facebook") {
            isResolvedMediaUrl(item.url)
        } else {
            hasRegisteredExtractor(platform)
        }
    }

    init {
        try {
            PlaybackManager.init(application)
        } catch (e: Exception) {
            android.util.Log.e("MediaPlayer", "Playback engine initialization failed", e)
        }
        // مستمع «نهاية المقطع» يعيش في PlaybackService (مع المؤقّت) لا هنا،
        // حتى يعمل مؤقّت نهاية المقطع أيضاً بعد سحب الواجهة (البند 80).
        loadPersistedLibrary()
        // الجولة 21 (باقي P0-9): أغلفة يدوية قديمة في
        // الذاكرة المؤقتة تُرحَّل للدائم عند الإقلاع
        // وتُعاد روابطها إليه، فلا تنتظر مسحاً قد لا
        // يأتي قبل تطهير النظام للذاكرة.
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            migrateLegacyManualArtwork(app)
            // الجولة 27: ترجمات أُرفقت قبل معالجة ASS
            // (26) وتطبيع الترميز (24) تُعالج في مكانها
            // عند الإقلاع بدل انتظار إعادة إرفاق يدوية.
            // خلفية وبوابة الاستعادة تحرس كتاباتها: إن
            // بدأت استعادة أثناءها توقفت الكتابة وأُعيد
            // الترحيل بعدها (المعالجة ثابتة عند التكرار
            // فالإعادة لا تعبث بما عولج).
            var subtitleMigrationAttempts = 0
            while (subtitleMigrationAttempts < 3) {
                val generation = restoreGate.captureGeneration()
                migrateStoredExternalSubtitlesInDir(
                    externalSubtitleDir(app)
                ) { !restoreGate.isStale(generation) }
                if (!restoreGate.isStale(generation)) break
                subtitleMigrationAttempts++
            }
            val updates = danglingArtworkUpdates(
                _allAudios.value + _allVideos.value +
                    _playlists.value.flatMap { it.items } +
                    _playbackHistory.value.map { it.item } +
                    storage.loadDownloadedMedia(),
                manualArtworkDir(app).absolutePath
            ).filterValues { it.isNotBlank() }
            if (updates.isNotEmpty()) {
                withContext(Dispatchers.Main) {
                    applyArtworkUpdates(updates)
                }
            }
        }
        rebindActiveDownloads()
        observePlaybackForCheckpointsAndHistory()
        observePlayStartsForCounts()
        syncAllFolderPlaylistsInBackground()
        resumePendingLongTasks()
        // v1.0.21 (الشريحة 4): مستمع الشبكة لملاحظة الانتظار —
        // يحدِّث حالة الاتصال حياً فتظهر الملاحظة وتختفي مع
        // الشبكة دون إعادة تشغيل. فشل التسجيل يبقي القراءة
        // الأولية فقط، ولا يسقط شيئاً.
        try {
            val cm = application.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            cm?.registerDefaultNetworkCallback(networkCallback)
        } catch (_: Exception) {
        }
    }

    private fun loadPersistedLibrary() {
        // الجولة 6: لقطة إقلاع واحدة متوازية بدل ست قراءات
        // runBlocking متتالية على الخيط الرئيسي.
        val snapshot = storage.loadStartupSnapshot()
        val savedDownloads = snapshot.downloaded
        val persistedVideos = snapshot.videos
        val persistedAudios = snapshot.audios

        val mergedVideos = (persistedVideos + savedDownloads.filter { it.mediaType == MediaType.VIDEO })
            .distinctBy { it.id }
        val mergedAudios = (persistedAudios + savedDownloads.filter { it.mediaType == MediaType.AUDIO })
            .distinctBy { it.id }

        _allVideos.value = mergedVideos
        _allAudios.value = mergedAudios
        _playbackHistory.value = snapshot.history
        _playCounts.value = snapshot.playCounts
        val dedupedDownloads = deduplicateInactiveDownloads(snapshot.downloads)
        _activeDownloads.value = dedupedDownloads
        if (dedupedDownloads.size != snapshot.downloads.size) {
            val removedIds = snapshot.downloads.map { it.id }.toSet() - dedupedDownloads.map { it.id }.toSet()
            cleanupRemovedDownloadArtifacts(removedIds)
            storage.saveDownloadsAsync(dedupedDownloads)
        }
        // مجلد الشخص: تعبئة رجعية لقناة عناصر منزّلة قبل
        // حفظ القناة — من عنصر التنزيل نفسه، وتيك توك من
        // رابط أصله المحفوظ (اسم المستخدم فيه). الجولة 13
        // (حزمة B): والتعبئة نفسها للرابط الأصلي القابل
        // لإعادة الفحص لعناصر نُزّلت قبل حفظه مع العنصر —
        // من صف تنزيلها إن بقي في القائمة. بلا تغيير لا
        // حفظ إضافي. القوائم الثلاث (فيديو/صوت/downloaded)
        // تُعبَّأ كلٌّ في صفّها — المفتاح المركّب (list,id)
        // يجعل لكل قائمة صفّها المستقل فلا سرقة بينها.
        val channelByDownloadId = _activeDownloads.value.mapNotNull { download ->
            val channel = download.sourceChannel.ifBlank {
                tikTokChannelFromUrl(download.originUrl).orEmpty()
            }
            if (channel.isBlank()) null else "dl_${download.id}" to channel
        }.toMap()
        val sourceByDownloadId = _activeDownloads.value.mapNotNull { download ->
            val source = redownloadableSourceUrl(
                download.originUrl,
                download.url
            )
            if (source.isNullOrBlank()) {
                null
            } else {
                "dl_${download.id}" to source
            }
        }.toMap()
        if (channelByDownloadId.isNotEmpty() ||
            sourceByDownloadId.isNotEmpty()
        ) {
            fun backfill(items: List<MediaItemData>): List<MediaItemData> =
                items.map { item ->
                    var updated = item
                    val channel = channelByDownloadId[item.id]
                    if (channel != null &&
                        updated.sourceChannel.isBlank()
                    ) {
                        updated = updated.copy(sourceChannel = channel)
                    }
                    val source = sourceByDownloadId[item.id]
                    if (source != null && updated.sourceUrl.isBlank()) {
                        updated = updated.copy(sourceUrl = source)
                    }
                    updated
                }
            val videos = backfill(_allVideos.value)
            if (videos != _allVideos.value) {
                _allVideos.value = videos
                persistVideos()
            }
            val audios = backfill(_allAudios.value)
            if (audios != _allAudios.value) {
                _allAudios.value = audios
                persistAudios()
            }
            val downloaded = backfill(savedDownloads)
            if (downloaded != savedDownloads) {
                // دفعة ANR: لا كتابة runBlocking على
                // الخيط الرئيسي أثناء الإقلاع.
                storage.saveDownloadedMediaAsync(downloaded)
            }
        }
        // v1.0.21 (الشريحة 5.3): استعادة ملاحظة السقف — فقط
        // إن كان القصّ مسجَّلاً وكانت القائمة ما زالت عند الحدّ؛
        // قائمة انكمشت دون 50 بعد إعادة التشغيل لا تستعيدها.
        val trimmedCount = downloadPrefs.getInt(KEY_CAP_TRIM_COUNT, 0)
        if (trimmedCount > 0 && _activeDownloads.value.size >= LibraryPersistence.MAX_DOWNLOADS) {
            _downloadCapTrimNote.value = capTrimNoteText(trimmedCount)
        }

        val savedPlaylists = snapshot.playlists
        val resolvedPlaylists = if (savedPlaylists.isNotEmpty()) {
            val hasFav = savedPlaylists.any { it.id == "fav_playlist" }
            val hasDl = savedPlaylists.any { it.id == "downloads_playlist" }
            val result = savedPlaylists.map { pl ->
                val cp = pl.checkpoint ?: loadSavedCheckpoint(pl.id)
                // v1.0.13 (109): قائمة مدمجة محفوظة باسم ثنائي قديم
                // تُصحَّح عند القراءة إلى الاسم العربي وحده.
                val fixedName = if (pl.id == "fav_playlist" || pl.id == "downloads_playlist") {
                    builtinPlaylistName(pl.id)
                } else {
                    pl.name
                }
                if (pl.id == "downloads_playlist") {
                    val mergedDlItems = (savedDownloads + pl.items).distinctBy { it.id }
                    pl.copy(name = fixedName, items = mergedDlItems, checkpoint = cp)
                } else {
                    pl.copy(name = fixedName, checkpoint = cp)
                }
            }.toMutableList()

            if (!hasFav) {
                result.add(
                    0,
                    Playlist(
                        id = "fav_playlist",
                        name = builtinPlaylistName("fav_playlist"),
                        description = "المقاطع الصوتية والفيديوهات المفضلة لديك",
                        items = emptyList(),
                        checkpoint = loadSavedCheckpoint("fav_playlist")
                    )
                )
            }
            if (!hasDl) {
                result.add(
                    Playlist(
                        id = "downloads_playlist",
                        name = builtinPlaylistName("downloads_playlist"),
                        description = "الملفات المحمّلة مباشرة على الجهاز",
                        items = savedDownloads,
                        checkpoint = loadSavedCheckpoint("downloads_playlist")
                    )
                )
            }
            result
        } else {
            listOf(
                Playlist(
                    id = "fav_playlist",
                    name = builtinPlaylistName("fav_playlist"),
                    description = "المقاطع الصوتية والفيديوهات المفضلة لديك",
                    items = emptyList(),
                    checkpoint = loadSavedCheckpoint("fav_playlist")
                ),
                Playlist(
                    id = "downloads_playlist",
                    name = builtinPlaylistName("downloads_playlist"),
                    description = "الملفات المحمّلة مباشرة على الجهاز",
                    items = savedDownloads,
                    checkpoint = loadSavedCheckpoint("downloads_playlist")
                )
            )
        }
        _playlists.value = resolvedPlaylists
        // الجولة 5: لا إعادة كتابة جدول القوائم كله عند كل
        // إقلاع إن لم يتغير شيء فعلياً (اسم مصحح/قائمة
        // مدمجة ناقصة/دمج تنزيلات).
        if (resolvedPlaylists != savedPlaylists) {
            persistPlaylists()
        }
    }

    // الجولة 27 (حزمة D): حفظ صغير متزامن أثناء استعادة
    // كان يكتب قوائم/إعدادات ما قبلها فوق المستعاد
    // (مفضلة تُقلب أو قائمة تُحذف بين معاملة الاستعادة
    // وتبديل الذاكرة). الآن بتصريح بوابة ذري، وإن كانت
    // استعادة جارية أُجّل الحفظ لبعدها فيكتب الحالة
    // المستعادة كما هي — فعل المستخدم أثناء ثواني
    // الاستعادة قد يضيع مع تبديل الذاكرة، لكنه لا
    // يدهس مكتبة مستعادة كاملة صامتاً.
    // البند 2048: المجدول يصفّر خانته قبل بلوك الحفظ،
    // فاستعادة ثانية تبدأ قبله لا تبتلع إعادة الجدولة.
    private val deferredPersistScheduler =
        DeferredPersistScheduler(restoreGate, viewModelScope) {
            withContext(Dispatchers.Main) {
                persistVideos()
                persistAudios()
                persistPlaylists()
                persistExclusions()
                persistPersonOverrides()
                persistSpeakerAlbumState()
                persistHistory(_playbackHistory.value)
            }
        }

    private fun deferPersistAfterRestore() {
        deferredPersistScheduler.schedule()
    }

    private fun persistVideos() {
        if (!restoreGate.runIfNotRestoring {
                storage.saveVideosAsync(_allVideos.value)
            }
        ) {
            deferPersistAfterRestore()
        }
    }

    private fun persistAudios() {
        if (!restoreGate.runIfNotRestoring {
                storage.saveAudiosAsync(_allAudios.value)
            }
        ) {
            deferPersistAfterRestore()
        }
    }

    private fun persistPlaylists() {
        if (!restoreGate.runIfNotRestoring {
                storage.savePlaylistsAsync(_playlists.value)
            }
        ) {
            deferPersistAfterRestore()
        }
    }

    private fun persistHistory(
        entries: List<PlaybackHistoryEntry>
    ) {
        if (!restoreGate.runIfNotRestoring {
                storage.saveHistoryAsync(entries)
            }
        ) {
            deferPersistAfterRestore()
        }
    }

    /**
     * الجولة 27: تعديل قائمة «المنزّلة» المحفوظة
     * بتحويل معرّفات (فصل ترجمة/وسوم/حذف تنزيل) —
     * أثناء استعادة يُؤجَّل التحويل لبعدها ويُعاد
     * تطبيقه على القائمة المستعادة الطازجة بدل كتابة
     * قائمة ما قبلها فوقها.
     */
    private fun updateDownloadedMedia(
        transform: (List<MediaItemData>) -> List<MediaItemData>
    ) {
        val applied = restoreGate.runIfNotRestoring {
            val current = storage.loadDownloadedMedia()
            val updated = transform(current)
            if (updated != current) {
                storage.saveDownloadedMedia(updated)
            }
        }
        if (!applied) {
            viewModelScope.launch(Dispatchers.IO) {
                restoreGate.awaitRestoreEnd()
                updateDownloadedMedia(transform)
            }
        }
    }

    /**
     * v1.0.21 (الشريحة 5.3): الحفظ نفسه كما كان، لكنه الآن
     * يقرأ عدد الأقدم المحذوفة بالقصّ — فإن قصّ شيئاً ظهرت
     * ملاحظة السقف (وحُفظ العدد)، وإن انكمشت القائمة دون 50
     * اختفت الملاحظة. الجلوس عند 50 وحده لا يُشعِل شيئاً.
     */
    private fun persistDownloads() {
        val dropped = storage.saveDownloadsAsync(_activeDownloads.value)
        if (dropped > 0) {
            downloadPrefs.edit().putInt(KEY_CAP_TRIM_COUNT, dropped).apply()
            _downloadCapTrimNote.value = capTrimNoteText(dropped)
        } else if (_activeDownloads.value.size < LibraryPersistence.MAX_DOWNLOADS) {
            if (_downloadCapTrimNote.value != null) {
                _downloadCapTrimNote.value = null
                downloadPrefs.edit().remove(KEY_CAP_TRIM_COUNT).apply()
            }
        }
    }

    private fun observePlaybackForCheckpointsAndHistory() {
        viewModelScope.launch {
            combine(
                playback.activePlaylistId,
                playback.currentMediaItem,
                playback.currentPositionMs,
                playback.durationMs,
                playback.isPlaying
            ) { activePlId, currentItem, posMs, durMs, playing ->
                if (currentItem != null) {
                    updateHistoryEntry(
                        currentItem, posMs, durMs, playing
                    )
                    if (activePlId != null && posMs > 0) {
                        saveCheckpoint(
                            playlistId = activePlId,
                            trackId = currentItem.id,
                            trackTitle = currentItem.title,
                            posMs = posMs,
                            durMs = durMs,
                            isPlaying = playing
                        )
                    }
                }
            }.collect {}
        }
    }

    /**
     * الجولة 17 (بند 50): كل بدء تشغيل يزيد عدّاد
     * مقطعه المحفوظ ويحدّث الحالة — الكتابة على IO،
     * والفشل لا يعطّل التشغيل (إحصاء لا مكتبة).
     */
    private fun observePlayStartsForCounts() {
        viewModelScope.launch {
            playback.playStarted.collect { item ->
                // الجولة 28 (حزمة D): عدّاد التشغيل كان
                // خارج بوابة الاستعادة — زيادة أثناءها
                // تُمسح بمعاملتها أو تهبط فوق المستعاد
                // بلا ترتيب، ودمجها في الذاكرة بعد تبديل
                // الاستعادة لعدّاداتها كان يدهس العدّاد
                // المستعاد بقيمة ما قبلها زائد واحد.
                // الآن ينتظر انتهاء استعادة جارية (مخزن
                // البث 64 فلا يضيع بدء تشغيل)، وإن بدأت
                // استعادة أثناء الزيادة لا يُدمج في
                // الذاكرة: الزيادة إما مُسحت بالمعاملة أو
                // هبطت بعدها في القاعدة، ودمج قيمة ما
                // قبلها هو الدهس الوحيد المؤكد.
                val generation = restoreGate.captureGeneration()
                val updated = withContext(Dispatchers.IO) {
                    runCatching {
                        storage.incrementPlayCount(item)
                    }.getOrNull()
                } ?: return@collect
                if (!restoreGate.isStale(generation)) {
                    _playCounts.update { current ->
                        current + (playCountKey(
                            item.mediaType, item.id
                        ) to updated)
                    }
                }
            }
        }
    }

    private var lastHistoryPersistMs = 0L
    private var lastHistoryPersistedPosMs = 0L
    private var lastCheckpointPersistMs = 0L
    private var lastCheckpointKey: String? = null
    private var lastCheckpointPosMs = 0L

    private fun updateHistoryEntry(
        item: MediaItemData,
        posMs: Long,
        durMs: Long,
        isPlaying: Boolean = true
    ) {
        // الجولة 5: نبضة الموضع كل 250ms كانت تستبدل قائمة
        // السجل 4 مرات/ثانية (إعادة تركيب كل شاشة تجمعها)
        // وتحفظ runBlocking على الخيط الرئيسي كل ثانيتين.
        // الآن: تحديث ذاكرة مرة/ثانية كحد أقصى (أو فوراً عند
        // مقطع جديد)، والحفظ على IO بلا حجب.
        val current = _playbackHistory.value
        val existingIdx = current.indexOfFirst { it.item.id == item.id }
        val now = System.currentTimeMillis()
        val flush = shouldFlushHistoryEntry(
            sameItem = existingIdx == 0,
            isPlaying = isPlaying,
            lastPersistedPosMs = lastHistoryPersistedPosMs,
            posMs = posMs,
            lastPersistMs = lastHistoryPersistMs,
            nowMs = now
        )
        // خنق الذاكرة أثناء التشغيل فقط: إيقاف/بحث
        // لا يُخنقان أبداً (الجولة 23).
        if (existingIdx == 0 && isPlaying && !flush &&
            now - lastHistoryPersistMs < 1000L
        ) {
            return
        }
        val updatedEntry = PlaybackHistoryEntry(
            item = item,
            lastPositionMs = posMs,
            durationMs = durMs,
            playedAt = now
        )
        val trimmed = prependHistoryEntry(current, updatedEntry)
        _playbackHistory.value = trimmed

        if (flush) {
            lastHistoryPersistMs = now
            lastHistoryPersistedPosMs = posMs
            viewModelScope.launch(Dispatchers.IO) {
                persistHistory(trimmed)
            }
        }
    }

    fun resumeFromHistory(entry: PlaybackHistoryEntry) {
        // البند 154: موضع نهاية يُعاد إلى البداية عبر resolveResumePosition.
        val startPosition = resolveResumePosition(entry.lastPositionMs, entry.durationMs)
        if (entry.item.mediaType == MediaType.VIDEO) {
            _selectedVideo.value = entry.item
            playback.play(
                item = entry.item,
                newQueue = _allVideos.value.ifEmpty { listOf(entry.item) },
                startPositionMs = startPosition
            )
        } else {
            playback.play(
                item = entry.item,
                newQueue = _allAudios.value.ifEmpty { listOf(entry.item) },
                startPositionMs = startPosition
            )
            _isAudioPlayerExpanded.value = true
        }
    }

    fun clearHistory(mediaType: MediaType? = null) {
        val remaining = clearHistoryEntries(_playbackHistory.value, mediaType)
        _playbackHistory.value = remaining
        persistHistory(remaining)
    }

    private fun saveCheckpoint(
        playlistId: String,
        trackId: String,
        trackTitle: String,
        posMs: Long,
        durMs: Long,
        isPlaying: Boolean = true
    ) {
        // نهاية آخر مقطع في القائمة: لا نقطة استئناف
        // تبقى معروضة لمقطع انتهى — تُمسح.
        val playlist = _playlists.value.firstOrNull { it.id == playlistId }
        if (durMs > 0 && posMs >= durMs - 1_500L &&
            playlist?.items?.lastOrNull()?.id == trackId
        ) {
            if (playlist.checkpoint != null) {
                _playlists.value = _playlists.value.map { pl ->
                    if (pl.id == playlistId) pl.copy(checkpoint = null) else pl
                }
                clearSavedCheckpoint(playlistId)
            }
            lastCheckpointKey = null
            return
        }
        val nowMs = System.currentTimeMillis()
        val key = "$playlistId\u0001$trackId"
        if (!shouldPersistCheckpoint(
                lastCheckpointKey, key, lastCheckpointPersistMs,
                nowMs, lastCheckpointPosMs, posMs, isPlaying
            )
        ) {
            return
        }
        lastCheckpointKey = key
        lastCheckpointPosMs = posMs
        val newCp = PlaylistCheckpoint(
            playlistId = playlistId,
            trackId = trackId,
            trackTitle = trackTitle,
            positionMs = posMs,
            durationMs = durMs
        )

        // الجولة 5: استبدال قائمة القوائم كل نبضة (250ms)
        // وإعادة كتابة جداولها كاملة runBlocking كل ثانيتين
        // كانا تقطيعاً دورياً أثناء الاستماع. نقطة الحفظ
        // محفوظة أصلاً في prefs أدناه وتُستعاد منها عند
        // الإقلاع (loadSavedCheckpoint) — فلا persistPlaylists
        // هنا، وتحديث الذاكرة مرة/ثانية كحد أقصى.
        lastCheckpointPersistMs = nowMs
        _playlists.value = _playlists.value.map { pl ->
            if (pl.id == playlistId) pl.copy(checkpoint = newCp) else pl
        }

        prefs.edit()
            .putString("cp_trackId_$playlistId", trackId)
            .putString("cp_trackTitle_$playlistId", trackTitle)
            .putLong("cp_pos_$playlistId", posMs)
            .putLong("cp_dur_$playlistId", durMs)
            .apply()
    }

    private fun loadSavedCheckpoint(playlistId: String): PlaylistCheckpoint? {
        val trackId = prefs.getString("cp_trackId_$playlistId", null) ?: return null
        val trackTitle = prefs.getString("cp_trackTitle_$playlistId", "") ?: ""
        val posMs = prefs.getLong("cp_pos_$playlistId", 0L)
        val durMs = prefs.getLong("cp_dur_$playlistId", 0L)
        return PlaylistCheckpoint(
            playlistId = playlistId,
            trackId = trackId,
            trackTitle = trackTitle,
            positionMs = posMs,
            durationMs = durMs
        )
    }

    // الجولة 3: البحث/الفرز على Default لا الرئيسي —
    // مكتبة آلاف المقاطع مع Collator عربي لكل ضغطة بحث
    // كانت على خيط الواجهة (نمط إصلاح ANR مجلد الشخص).
    // الجولة 23 (أداء بدء): فهرس بحث كسول — لا يُبنى
    // عند الإقلاع/تغيّر القائمة، بل عند أول بحث فعلي.
    private val videoSearchIndexCache = LibrarySearchIndexCache()
    private val audioSearchIndexCache = LibrarySearchIndexCache()

    val filteredVideos: StateFlow<List<MediaItemData>> = combine(
        _allVideos,
        _videoSearchQuery,
        _selectedVideoCategory,
        _videoSort,
        _videoSortAscending
    ) { videos, query, selectedCategory, sort, ascending ->
        val category = effectiveLibraryCategory(selectedCategory, videos)
        // الجولة 15 (تدقيق 36): بحث بتوحيد عربي يشمل
        // الألبوم/الفنان/القناة/المجلد لا العنوان والوصف
        // فقط؛ الكلمات توحَّد مرة لا لكل مقطع.
        val searchTokens = librarySearchTokens(query)
        val searched = videoSearchIndexCache.filter(videos, searchTokens)
        val filtered = if (category == "All") {
            searched
        } else {
            searched.filter { video ->
                video.category.equals(category, ignoreCase = true)
            }
        }
        // v1.0.18 (528): الفرز على النسخة المعروضة بعد
        // البحث والفئة — لا على القائمة المخزّنة.
        // الجولة 16 (49): باتجاهه المحفوظ.
        sortLibraryItems(filtered, sort, ascending)
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), _allVideos.value)

    val filteredAudios: StateFlow<List<MediaItemData>> = combine(
        _allAudios,
        _audioSearchQuery,
        _selectedAudioCategory,
        _audioSort,
        _audioSortAscending
    ) { audios, query, selectedCategory, sort, ascending ->
        val category = effectiveLibraryCategory(selectedCategory, audios)
        val searchTokens = librarySearchTokens(query)
        val searched = audioSearchIndexCache.filter(audios, searchTokens)
        val filtered = if (category == "All") {
            searched
        } else {
            searched.filter { audio ->
                audio.category.equals(category, ignoreCase = true)
            }
        }
        // v1.0.18 (528): كما في الفيديوهات — عرضي فقط.
        sortLibraryItems(filtered, sort, ascending)
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), _allAudios.value)

    fun setTab(tab: AppTab) {
        _currentTab.value = tab
    }

    fun setVideoSearchQuery(query: String) {
        _videoSearchQuery.value = query
    }

    fun setAudioSearchQuery(query: String) {
        _audioSearchQuery.value = query
    }

    fun setVideoCategory(category: String) {
        _selectedVideoCategory.value = category
    }

    fun setAudioCategory(category: String) {
        _selectedAudioCategory.value = category
    }

    // v1.0.18 (528): ضبط فرز شاشة وحفظه فوراً — يُقرأ عند
    // البناء فيبقى بعد إعادة التشغيل. الجولة 16 (49):
    // اختيار خيار جديد يعود لاتجاهه الطبيعي ويُحفَظ معه،
    // فلا يرث قلباً كان لخيار آخر؛ وقلب الاتجاه وحده
    // عبر set*SortAscending.
    fun setVideoSort(sort: LibrarySort) {
        _videoSort.value = sort
        _videoSortAscending.value = librarySortNaturalAscending(sort)
        prefs.edit()
            .putString(KEY_VIDEO_SORT, sort.name)
            .putBoolean(
                KEY_VIDEO_SORT_ASCENDING, _videoSortAscending.value
            )
            .apply()
    }

    fun setAudioSort(sort: LibrarySort) {
        _audioSort.value = sort
        _audioSortAscending.value = librarySortNaturalAscending(sort)
        prefs.edit()
            .putString(KEY_AUDIO_SORT, sort.name)
            .putBoolean(
                KEY_AUDIO_SORT_ASCENDING, _audioSortAscending.value
            )
            .apply()
    }

    /** الجولة 16 (49): قلب اتجاه فرز شاشة وحفظه فوراً. */
    fun setVideoSortAscending(ascending: Boolean) {
        _videoSortAscending.value = ascending
        prefs.edit()
            .putBoolean(KEY_VIDEO_SORT_ASCENDING, ascending)
            .apply()
    }

    fun setAudioSortAscending(ascending: Boolean) {
        _audioSortAscending.value = ascending
        prefs.edit()
            .putBoolean(KEY_AUDIO_SORT_ASCENDING, ascending)
            .apply()
    }

    // v1.0.18 (527): قائمة الاستبعاد — كلها هنا في مكان واحد.
    private fun persistExclusions() {
        // جولة 27: كحفظ القوائم — لا بعث لمجموعة
        // استبعادات ما قبل الاستعادة فوق المستعادة.
        if (!restoreGate.runIfNotRestoring {
                prefs.edit()
                    .putStringSet(
                        KEY_LIBRARY_EXCLUSIONS, _exclusions.value
                    )
                    .apply()
            }
        ) {
            deferPersistAfterRestore()
        }
    }

    // الجولة 14: تراجع عن آخر قرار مجلد شخص (دمج/نقل/
    // قبول/رفض) — لقطات قرارات سابقة في الذاكرة.
    private val personUndoStack = mutableListOf<PersonOverrides>()
    private val _canUndoPersonDecision = MutableStateFlow(false)
    val canUndoPersonDecision: StateFlow<Boolean> =
        _canUndoPersonDecision.asStateFlow()

    private fun applyPersonOverrides(updated: PersonOverrides) {
        if (updated == _personOverrides.value) return
        personUndoStack.add(_personOverrides.value)
        if (personUndoStack.size > 20) personUndoStack.removeAt(0)
        _canUndoPersonDecision.value = true
        _personOverrides.value = updated
        persistPersonOverrides()
    }

    /** تراجع عن آخر قرار في مجلد الشخص. */
    fun undoPersonDecision() {
        val previous = personUndoStack.removeLastOrNull() ?: return
        _canUndoPersonDecision.value = personUndoStack.isNotEmpty()
        _personOverrides.value = previous
        persistPersonOverrides()
    }

    /**
     * دفعة 6: استعادة قرارات مجلد الشخص من نسخة خطة
     * التنظيم الاحتياطية بضغطة واحدة (قابلة للتراجع
     * كأي قرار يدوي عبر مكدس التراجع).
     */
    fun restorePersonOverridesSnapshot(snapshot: PersonOverrides) {
        applyPersonOverrides(snapshot)
    }

    /** رفض اقتراح دمج («ليس الشخص نفسه») — لا يتكرر. */
    fun rejectPersonMergeSuggestion(suggestion: PersonMergeSuggestion) {
        applyPersonOverrides(
            rejectPersonSuggestion(
                _personOverrides.value,
                suggestion.fromName,
                suggestion.fromTrackKeys,
                suggestion.intoName
            )
        )
    }

    private fun persistPersonOverrides() {
        if (!restoreGate.runIfNotRestoring {
                prefs.edit()
                    .putStringSet(
                        KEY_PERSON_OVERRIDES,
                        encodePersonOverrides(_personOverrides.value)
                    )
                    .apply()
            }
        ) {
            deferPersistAfterRestore()
        }
    }

    /** دمج شخص في آخر من شاشة الأشخاص؛ يُحفَظ فوراً. */
    fun mergePersons(fromName: String, intoName: String) {
        applyPersonOverrides(
            mergePersonOverrides(_personOverrides.value, fromName, intoName)
        )
    }

    /** نقل مقطع واحد إلى شخص آخر؛ يُحفَظ فوراً. */
    fun moveTrackToPerson(item: MediaItemData, intoName: String) {
        applyPersonOverrides(
            assignTrackToPerson(
                _personOverrides.value, personTrackKey(item), intoName
            )
        )
    }

    /**
     * قبول اقتراح دمج في مجلد الشخص بضغطة واحدة: مجموعة
     * مسمّاة تُدمج بقرار الدمج اليدوي القائم، ومجموعة بلا
     * اسم (صورة/قناة) تُنقَل مقاطعها واحداً واحداً —
     * القراران محفوظان ويُحترمان قبل أي تخمين.
     */
    fun acceptPersonMergeSuggestion(suggestion: PersonMergeSuggestion) {
        var updated = _personOverrides.value
        if (suggestion.fromName.isNotBlank()) {
            updated = mergePersonOverrides(
                updated, suggestion.fromName, suggestion.intoName
            )
        }
        for (trackKey in suggestion.fromTrackKeys) {
            updated = assignTrackToPerson(updated, trackKey, suggestion.intoName)
        }
        applyPersonOverrides(updated)
    }

    /** دمج مجموعة مجلد شخص كاملة في شخص آخر (يدوي، محفوظ). */
    fun mergePersonFolderGroup(group: PersonFolderGroup, intoName: String) {
        acceptPersonMergeSuggestion(
            PersonMergeSuggestion(
                fromName = group.name,
                fromTrackKeys = group.tracks.map { personTrackKey(it) },
                intoName = intoName,
                reason = ""
            )
        )
    }

    /**
     * تشغيل مقطع من مجلد شخص بطابور المجلد نفسه (صوتاً
     * وفيديو مختلطين بترتيب المجلد)؛ الفيديو يفتح مشغّله.
     */
    fun playPersonFolderTrack(
        track: MediaItemData,
        folderTracks: List<MediaItemData>,
        // الجولة 18 (حزمة B): موضع الظهور المنقور —
        // نسخة مكررة متطابقة في مجلد الشخص كانت تقفز
        // لأول ظهور لأن الموضع لا يعبر من الصف (باقي
        // الجولة 15؛ resolvePlayIndex يتحقق من معرّفه).
        startIndex: Int? = null
    ) {
        if (folderTracks.isEmpty()) return
        if (track.mediaType == MediaType.VIDEO) {
            _selectedVideo.value = track
        }
        playback.play(
            item = track, newQueue = folderTracks,
            playlistId = null, startIndex = startIndex
        )
    }

    /** خلط مجلد شخص كاملاً — كخلط ألبوم الشخص تماماً. */
    fun shufflePersonFolder(folderTracks: List<MediaItemData>) {
        if (folderTracks.isEmpty()) return
        val shuffled = folderTracks.shuffled()
        if (shuffled.first().mediaType == MediaType.VIDEO) {
            _selectedVideo.value = shuffled.first()
        }
        playback.playShuffledQueue(
            item = shuffled.first(),
            shuffledQueue = shuffled,
            originalOrder = folderTracks,
            playlistId = null
        )
    }

    private var coverHashJob: Job? = null

    /**
     * مفاتيح أغلفة حُوولت في هذه الجلسة وخرجت عامة
     * أو متعذرة (الجولة 33، حزمة A): لا تُعاد عند
     * كل فتح للقسم بمهمة خلفية وإشعار بلا نتيجة
     * جديدة. للجلسة وحدها — غلاف تغيّر أو صلاحية
     * عادت يُلتقط عند إقلاع تالٍ. تُكتب من مهمة
     * الخلفية وتُقرأ من الواجهة فهي متزامنة.
     */
    private val coverHashAttemptedKeys: MutableSet<String> =
        ConcurrentHashMap.newKeySet()

    /**
     * استكمال بصمات أغلفة المقاطع عند فتح قسم مجلد الشخص:
     * غلاف محفوظ/مضمّن (artworkUri) يُفكّ مصغّراً على IO
     * وتُحسَب بصمته وتُحفَظ؛ فيديو بلا غلاف يُطلَب مصغّره
     * القائم فيُبصَم في فتح لاحق. تمريرة واحدة في المرة،
     * وفشل مقطع لا يسقط الباقي.
     */
    fun ensureCoverHashes() {
        if (coverHashJob?.isActive == true ||
            BackgroundTasks.isRunning("cover_hashes")
        ) return
        val items = _allAudios.value + _allVideos.value
        val missing = missingCoverHashItems(
            items, _coverHashes.value.keys, coverHashAttemptedKeys
        )
        items.filter {
            it.mediaType == MediaType.VIDEO && it.artworkUri.isBlank()
        }.forEach { ensureVideoThumbnail(it) }
        // مهمة 826: أثناء استعادة لا يُحسم الفراغ على
        // حالة ما قبلها — المهمة تنتظر البوابة ثم
        // تعيد الحساب على البصمات المستعادة.
        if (missing.isEmpty() && !restoreGate.isRestoring()) return
        // حزمة F: بصمات أغلفة مكتبة كبيرة عملية طويلة —
        // خلفية بإشعار تقدم، وتُحفَظ تزايدياً كل 50 غلافاً
        // فموت العملية لا يضيع ما حُسب (كان الحفظ في
        // النهاية فقط).
        coverHashJob = launchLongTask(
            id = "cover_hashes",
            title = "بصمات الأغلفة"
        ) { report ->
            val app = getApplication<Application>()
            // مهمة 826: كل تمريرة بجيل بوابة الاستعادة؛
            // استعادة تبدأ أثناءها تُبطل حفظها فلا كتابة
            // فوق المستعاد، وتُعاد التمريرة بعدها على
            // المكتبة والبصمات المستعادة.
            while (true) {
                val generation = restoreGate.captureGeneration()
                val itemsNow = _allAudios.value + _allVideos.value
                val missingNow = missingCoverHashItems(
                    itemsNow, _coverHashes.value.keys,
                    coverHashAttemptedKeys
                )
                if (missingNow.isEmpty()) break
                val computed = mutableMapOf<String, Long>()
                var stale = false
                suspend fun flushComputed(): Boolean {
                    if (computed.isEmpty()) return true
                    val batch = computed.toMap()
                    computed.clear()
                    return withContext(Dispatchers.Main) {
                        val merged = flushCoverHashBatch(
                            restoreGate, generation,
                            _coverHashes.value, batch
                        ) { hashes ->
                            _coverHashes.value = hashes
                            prefs.edit().putStringSet(
                                KEY_COVER_HASHES,
                                hashes.map { (key, hash) ->
                                    "$key\t$hash"
                                }.toSet()
                            ).apply()
                        }
                        merged != null
                    }
                }
                for ((index, item) in missingNow.withIndex()) {
                    ensureActive()
                    report(index, missingNow.size)
                    val hash = runCatching {
                        computeCoverHash(app, item.artworkUri)
                    }.getOrNull()
                    if (hash == null || isGenericCoverHash(hash)) {
                        // الجولة 33: عام/متعذّر يُذكَر
                        // للجلسة فلا يُعاد فكّه عند كل فتح.
                        coverHashAttemptedKeys.add(
                            personTrackKey(item)
                        )
                        continue
                    }
                    computed[personTrackKey(item)] = hash
                    if (computed.size >= 50 && !flushComputed()) {
                        stale = true
                        break
                    }
                }
                if (!stale) {
                    report(missingNow.size, missingNow.size)
                    stale = !flushComputed() ||
                        restoreGate.isStale(generation)
                }
                if (!stale) break
                // أغلفة ما قبل الاستعادة قد لا تصف
                // المستعادة — محاولاتها تُنسى وتُعاد
                // التمريرة بعد انتهاء الاستعادة.
                coverHashAttemptedKeys.clear()
            }
        }
    }

    /**
     * بصمة غلاف واحد من رابطه (ملف ذاكرة أو محتوى
     * ألبوم). كراش LMK: الفكّ كان inSampleSize=4
     * ثابتاً فغلاف ألبوم 4000×4000 يفكّ 4MB عابرة
     * لبصمة 9×8؛ الآن حدود أولاً ثم فكّ بأطول ضلع
     * ≤64px (coverHashSampleSize) — عشرات KB كحد
     * أقصى مهما كان المصدر. إعادة فتح الدفق بين
     * المرورين أرخص من احتجاز صورة عملاقة.
     */
    private fun computeCoverHash(context: Context, artworkUri: String): Long? {
        val uri = Uri.parse(artworkUri)
        val bounds = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        } ?: return null
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val sample = coverHashSampleSize(
            bounds.outWidth, bounds.outHeight
        )
        val bitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(
                stream, null,
                BitmapFactory.Options().apply { inSampleSize = sample }
            )
        } ?: return null
        val scaled = Bitmap.createScaledBitmap(bitmap, 9, 8, true)
        val gray = IntArray(72)
        for (y in 0 until 8) {
            for (x in 0 until 9) {
                val pixel = scaled.getPixel(x, y)
                val r = android.graphics.Color.red(pixel)
                val g = android.graphics.Color.green(pixel)
                val b = android.graphics.Color.blue(pixel)
                gray[y * 9 + x] = (r * 299 + g * 587 + b * 114) / 1000
            }
        }
        if (scaled !== bitmap) scaled.recycle()
        bitmap.recycle()
        return coverDifferenceHash(gray)
    }

    // ---- الجولة 13 (حزمة A): أفعال ألبومات بصمة الصوت ----

    private fun persistSpeakerAlbumState() {
        if (!restoreGate.runIfNotRestoring {
                prefs.edit()
                    .putStringSet(
                        KEY_SPEAKER_ALBUM_STATE,
                        encodeSpeakerAlbumState(
                            _speakerAlbumState.value
                        )
                    )
                    .apply()
            }
        ) {
            deferPersistAfterRestore()
        }
    }

    private fun updateSpeakerAlbumState(updated: SpeakerAlbumState) {
        if (updated == _speakerAlbumState.value) return
        _speakerAlbumState.value = updated
        persistSpeakerAlbumState()
    }

    /**
     * عند فتح قسم مجلد الشخص: فحص توفر المحرك مرة،
     * تحميل البصمات من Room، ومراقبة مسح جارٍ (من جلسة
     * سابقة أو بدأه تنزيل) فتظهر حالته بصدق.
     */
    fun ensureVoiceprintsLoaded() {
        if (_voiceprintEngineAvailable.value == null) {
            // الجولة 34: فحص معمارية فوري بلا تحميل
            // مكتبة أصلية وبلا كوروتين — كان التحميل
            // الفعلي بعد ثوانٍ من فتح الإعدادات/
            // مجلد الشخص يسقط العملية على جهاز
            // التجربة (انظر isNativeAvailable).
            _voiceprintEngineAvailable.value =
                SherpaSpeakerEngine.isNativeAvailable()
        }
        if (_voiceprints.value == null) {
            refreshVoiceprints()
        }
        observeVoiceprintScan()
    }

    /** إعادة تحميل البصمات من Room واقتراح ألبومات إن لزم. */
    fun refreshVoiceprints() {
        val generation = voiceprintsGeneration
        viewModelScope.launch(Dispatchers.IO) {
            val loaded = runCatching {
                storage.loadVoiceprints()
                    .filter { it.modelVersion == VOICEPRINT_MODEL_VERSION }
                    .associate { it.trackKey to it.toTrackVoiceprint() }
            }.getOrDefault(emptyMap())
            withContext(Dispatchers.Main) {
                // حذفٌ وقع أثناء التحميل: النتيجة قديمة، لا تُطبَّق.
                if (generation == voiceprintsGeneration) {
                    _voiceprints.value = loaded
                    // الجولة 34: فشل اقتراح الألبومات
                    // لا يسقط فتح الإعدادات/مجلد
                    // الشخص — البصمات محمّلة والفرز
                    // النصي قائم، والاقتراح يُعاد عند
                    // فتح تالٍ.
                    runCatching {
                        proposeSpeakerAlbumsIfNeeded(loaded)
                    }
                }
            }
        }
    }

    /** أنواع كل مفتاح مقطع في المكتبة كاملة (نسختاه). */
    private fun trackTypesByKey(): Map<String, Set<MediaType>> {
        val typesByKey = mutableMapOf<String, MutableSet<MediaType>>()
        for (item in _allAudios.value + _allVideos.value) {
            typesByKey.getOrPut(personTrackKey(item)) {
                mutableSetOf()
            }.add(item.mediaType)
        }
        return typesByKey
    }

    /**
     * الجولة 20 (حزمة A): تقسيم أي ألبوم مختلط الآن
     * بأنواع كل مفتاح في المكتبة كاملة — مفتاح بنسختي
     * صوت وفيديو يعيد النوعين معاً، فلا تغطي نسخةٌ
     * أختها في خريطة نوع واحد ويُختم ألبوم صوت نقي
     * «فيديو» (كسر الفصل الصارم). يُستدعى عند فتح
     * القسم وقبل/بعد أفعال قد تخلط ألبوماً غير مختوم،
     * فلا يختفي المقطع المنقول «غير مصنّف» داخل
     * الجلسة بانتظار فتح تالٍ.
     */
    private fun splitMixedNow(
        state: SpeakerAlbumState
    ): SpeakerAlbumState = splitMixedNowWithMap(state).state

    /**
     * تقسيم الآن مع خريطة توأم كل نوع (الجولة 21):
     * فعل جارٍ على مقطع (نقل/إخراج/رفض) يُوجَّه بعد
     * التقسيم إلى ألبوم نوع مقطعه، فلا يقع على الأصل
     * الذي صار توأم النوع الآخر ولا تُمسّ نسخته الأخت.
     */
    private fun splitMixedNowWithMap(
        state: SpeakerAlbumState
    ): SpeakerAlbumSplitResult {
        if (state.albums.isEmpty()) return SpeakerAlbumSplitResult(state)
        val typesByKey = trackTypesByKey()
        return splitMixedSpeakerAlbumsWithMap(state) { key ->
            typesByKey[key].orEmpty()
        }
    }

    /**
     * اقتراح البدء البارد مرة واحدة: تجميع هرمي لبصمات
     * المكتبة وأكبر ≤10 عناقيد ألبومات باسم مقترح من
     * النص، بعد ترحيل قرارات الدمج/النقل القائمة
     * (أسماؤها ألبومات ومقاطعها مؤكدة). لا اقتراح فوق
     * قرارات قائمة ولا إعادة اقتراح بعد أول مرة.
     */
    private fun proposeSpeakerAlbumsIfNeeded(
        voiceprints: Map<String, TrackVoiceprint>
    ) {
        // الجولة 19 (عيب علي): ألبوم قديم مختلط النوعين
        // يُقسَم ألبوم صوت وألبوم فيديو قبل أي فحص —
        // حتى لو الحالة مزروعة والألبومات قائمة، فالنوع
        // المطرود منه يأخذ ألبومه في تبويبه. ثابت عند
        // التكرار، ويُحفَظ إن تغيّر شيء.
        updateSpeakerAlbumState(
            splitMixedNow(_speakerAlbumState.value)
        )
        val state = _speakerAlbumState.value
        if (state.seeded && state.albums.isNotEmpty()) return
        val embedded = voiceprints.values.filter { it.embedding != null }
        if (embedded.size < MIN_ALBUM_CLUSTER_SIZE) return
        // الجولة 23: لا بذر من مسح جزئي موقوف — تجميع
        // أول المكتبة وختم seeded كانا يحرمان بقية
        // الأشخاص ألبوماتهم للأبد. المسح الخلفي يكمل،
        // وعند اكتماله (أو شبهه) يُقترح من الكل.
        val libraryKeys = (_allAudios.value + _allVideos.value)
            .map { personTrackKey(it) }.toSet()
        val scanned = voiceprints.keys.count { it in libraryKeys }
        if (!shouldSeedSpeakerAlbums(
                scannedTracks = scanned,
                totalTracks = libraryKeys.size,
                embeddedTracks = embedded.count {
                    it.trackKey in libraryKeys
                }
            )
        ) {
            return
        }
        // حزمة F: تجميع مجلدات الأشخاص عملية طويلة —
        // خلفية لا تموت بالخروج؛ نتيجتها تُحفَظ مرة
        // واحدة فإعادة حسابها بعد موت عملية آمنة.
        launchLongTask(
            id = "person_grouping",
            title = "تجميع مجلدات الأشخاص",
            dispatcher = Dispatchers.Default
        ) { report ->
            // الجولة 21: التمييز بالمفتاح والنوع معاً —
            // نسختا ملف واحد تدخلان تجميع نوعيهما معاً
            // وترحيل قراراته، لا نوع أول نسخة وحده.
            val items = (_allAudios.value + _allVideos.value)
                .distinctBy { personTrackKey(it) to it.mediaType }
            // نسخة كل نوع بمفتاحها: الاسم المقترح لألبوم
            // الصوت من نسخ الصوت لا من نسخة فيديو غطّتها.
            val itemByKeyAndType = items.associateBy {
                personTrackKey(it) to it.mediaType
            }
            val typesByKey = items.groupBy(
                { personTrackKey(it) }, { it.mediaType }
            ).mapValues { it.value.toSet() }
            fun dominantName(
                memberKeys: List<String>,
                type: MediaType
            ): String {
                val members = memberKeys.mapNotNull {
                    itemByKeyAndType[it to type]
                }
                // الجولة 32: الغالب وحيداً وغير عام
                // وحده يُقترح اسماً (انظر
                // [dominantSuggestedName]).
                return dominantSuggestedName(
                    names = members.map {
                        resolveArtistName(it).first
                    },
                    channels = members.map { it.sourceChannel }
                )
            }
            // تجميع كل نوع وحده: لا عنقود يخلط صوتاً
            // وفيديو (ملاحظة علي، الجولة 14).
            // الجولة 28 (حزمة A): مرحلتا التجميع
            // بالنوعين تُبلَّغان للإشعار — كان بلا أي
            // إبلاغ فيبقى غير محدد حتى الانتهاء.
            var clusteredTypes = 0
            val proposed = proposeSpeakerAlbumsByType(
                voiceprints = embedded,
                dominantNameOf = { members ->
                    dominantName(members, MediaType.AUDIO)
                },
                typesOfKey = { key -> typesByKey[key].orEmpty() },
                dominantNameOfType = ::dominantName,
                onTypeClustered = {
                    clusteredTypes++
                    report(clusteredTypes, 2)
                }
            )
            withContext(Dispatchers.Main) {
                val current = _speakerAlbumState.value
                if (current.seeded && current.albums.isNotEmpty()) {
                    return@withContext
                }
                var updated = seedAlbumsFromPersonOverrides(
                    current, _personOverrides.value,
                    typesOfKey = { key -> typesByKey[key].orEmpty() }
                )
                if (updated.albums.isEmpty()) {
                    updated = updated.copy(albums = proposed)
                } else {
                    // ألبومات قرارات سابقة موجودة: تُضاف
                    // المقترحة بلا تصادم معرّفات حتى سقف
                    // العشرة لكل نوع على حدة.
                    val existingIds = updated.albums.map { it.id }.toSet()
                    val additions = proposed
                        .filter { it.id !in existingIds }
                        .groupBy { it.mediaType }
                        .flatMap { (type, ofType) ->
                            val existingOfType = updated.albums
                                .count { it.mediaType == type }
                            ofType.take(
                                (MAX_AUTO_ALBUMS - existingOfType)
                                    .coerceAtLeast(0)
                            )
                        }
                    updated = updated.copy(albums = updated.albums + additions)
                }
                updateSpeakerAlbumState(updated.copy(seeded = true))
            }
        }
    }

    private var voiceprintScanJob: Job? = null

    private var voiceprintIncrementalJob: Job? = null

    /** مراقبة عمل المسح الفريد: تقدم/انتهاء/فشل محرك. */
    private fun observeVoiceprintScan() {
        val wm = workManager ?: return
        // الجولة 24 (عيب مؤكد): المسح التزايدي بعد
        // تنزيل لم يكن مراقَباً — بصمة المقطع الجديد
        // تُحسب في الخلفية ولا تصل الواجهة، فيبقى
        // «لم يُمسح صوته بعد» طوال الجلسة. انتهاؤه
        // يعيد تحميل البصمات إن كانت محمّلة أصلاً.
        if (voiceprintIncrementalJob?.isActive != true) {
            voiceprintIncrementalJob = viewModelScope.launch {
                var wasRunning = false
                wm.getWorkInfosForUniqueWorkFlow(
                    VoiceprintWorker.UNIQUE_INCREMENTAL_WORK
                // الجولة 34: فشل تدفق المراقبة لا
                // يسقط فتح الشاشة — ينتهي المراقب
                // ويُعاد عند الفتح التالي.
                ).catch { }.collect { infos ->
                    val running = infos.any { !it.state.isFinished }
                    if (wasRunning && !running &&
                        _voiceprints.value != null
                    ) {
                        refreshVoiceprints()
                    }
                    wasRunning = running
                }
            }
        }
        if (voiceprintScanJob?.isActive == true) return
        voiceprintScanJob = viewModelScope.launch {
            wm.getWorkInfosForUniqueWorkFlow(VoiceprintWorker.UNIQUE_SCAN_WORK)
                .catch { }
                .collect { infos ->
                    // الجولة 27: السلسلة قد تحمل عملاً
                    // منتهياً وتكملة خلفه — يُعرض الجاري/
                    // المنتظر لا أقدم منتهٍ.
                    val info = infos.getOrNull(
                        selectVoiceprintScanWorkIndex(
                            infos.map { it.state }
                        )
                    ) ?: return@collect
                    val progress = info.progress
                    val output = info.outputData
                    fun intOf(key: String): Int =
                        progress.getInt(key, output.getInt(key, 0))
                    when (info.state) {
                        WorkInfo.State.RUNNING,
                        WorkInfo.State.ENQUEUED,
                        WorkInfo.State.BLOCKED -> {
                            // بين إعادة محاولة بعد إيقاف نظام
                            // قد يفرغ تقدم العمل: العدّادات
                            // الأخيرة تبقى معروضة لا صفراً.
                            val total = intOf(VoiceprintWorker.KEY_TOTAL)
                            val previous = _voiceprintScanState.value
                            _voiceprintScanState.value = if (
                                total == 0 && previous.total > 0 &&
                                info.state != WorkInfo.State.RUNNING
                            ) {
                                previous.copy(running = true)
                            } else {
                                VoiceprintScanUiState(
                                    running = true,
                                    done = intOf(VoiceprintWorker.KEY_DONE),
                                    total = total,
                                    embedded = intOf(
                                        VoiceprintWorker.KEY_EMBEDDED
                                    ),
                                    failed = intOf(
                                        VoiceprintWorker.KEY_FAILED
                                    )
                                )
                            }
                        }
                        WorkInfo.State.SUCCEEDED -> {
                            val wasRunning =
                                _voiceprintScanState.value.running
                            _voiceprintScanState.value = VoiceprintScanUiState(
                                running = false,
                                done = intOf(VoiceprintWorker.KEY_DONE),
                                total = intOf(VoiceprintWorker.KEY_TOTAL),
                                embedded = intOf(VoiceprintWorker.KEY_EMBEDDED),
                                failed = intOf(VoiceprintWorker.KEY_FAILED),
                                finished = true
                            )
                            if (wasRunning) refreshVoiceprints()
                        }
                        WorkInfo.State.FAILED -> {
                            // الجولة 25: عدّادات الفشل
                            // تُعرض كما هي (استنفاد إعادة
                            // المحاولة يحملها) لا صفراً
                            // يوحي أن شيئاً لم يُمسح.
                            _voiceprintScanState.value = VoiceprintScanUiState(
                                running = false,
                                done = intOf(VoiceprintWorker.KEY_DONE),
                                total = intOf(VoiceprintWorker.KEY_TOTAL),
                                embedded = intOf(
                                    VoiceprintWorker.KEY_EMBEDDED
                                ),
                                failed = intOf(
                                    VoiceprintWorker.KEY_FAILED
                                ),
                                engineUnavailable = output.getString(
                                    VoiceprintWorker.KEY_ERROR
                                ) == VoiceprintWorker.ERROR_ENGINE_UNAVAILABLE,
                                retriesExhausted = output.getString(
                                    VoiceprintWorker.KEY_ERROR
                                ) == VoiceprintWorker.ERROR_RETRIES_EXHAUSTED,
                                finished = true
                            )
                            refreshVoiceprints()
                        }
                        WorkInfo.State.CANCELLED -> {
                            _voiceprintScanState.value =
                                _voiceprintScanState.value.copy(
                                    running = false, finished = true
                                )
                            refreshVoiceprints()
                        }
                    }
                }
        }
    }

    /** بدء مسح بصمات المكتبة بطلب المستخدم. */
    fun startVoiceprintScan() {
        val app = getApplication<Application>()
        _voiceprintScanState.value = VoiceprintScanUiState(running = true)
        VoiceprintWorker.enqueueScan(app)
        observeVoiceprintScan()
    }

    /** إيقاف المسح الجاري؛ ما حُسب يبقى ويُستأنف لاحقاً. */
    fun stopVoiceprintScan() {
        VoiceprintWorker.cancelScan(getApplication<Application>())
    }

    /** نقل مقطع لألبوم بضغطة — يتعلّم منه التطبيق. */
    fun moveTrackToSpeakerAlbum(
        item: MediaItemData,
        toAlbumId: String,
        fromAlbumId: String?
    ) {
        // الجولة 21: التقسيم قبل النقل وبعده — قبلُه
        // ليتفرع أي تأكيد قديم مزدوج ويُوجَّه النقل
        // لتوأم نوع المقطع (لا تُدهس نسخته الأخت ولا
        // تُزال بذرتها)، وبعده لأي خلط يحدثه النقل
        // نفسه في ألبوم غير مختوم.
        val split = splitMixedNowWithMap(_speakerAlbumState.value)
        updateSpeakerAlbumState(
            splitMixedNow(
                moveTrackToAlbum(
                    split.state,
                    personTrackKey(item),
                    split.albumIdFor(toAlbumId, item.mediaType),
                    fromAlbumId?.let {
                        split.albumIdFor(it, item.mediaType)
                    },
                    trackMediaType = item.mediaType
                )
            )
        )
    }

    /** قبول اقتراح «يبدو أنه X» بضغطة. */
    fun acceptSpeakerAlbumSuggestion(assignment: AlbumTrackAssignment) {
        val albumId = assignment.suggestedAlbumId ?: return
        moveTrackToSpeakerAlbum(assignment.track, albumId, null)
    }

    /** رفض اقتراح — لا يتكرر لهذه النسخة أبداً. */
    fun rejectSpeakerAlbumSuggestion(assignment: AlbumTrackAssignment) {
        val albumId = assignment.suggestedAlbumId ?: return
        val split = splitMixedNowWithMap(_speakerAlbumState.value)
        updateSpeakerAlbumState(
            rejectAlbumSuggestion(
                split.state,
                personTrackKey(assignment.track),
                split.albumIdFor(albumId, assignment.track.mediaType),
                trackMediaType = assignment.track.mediaType
            )
        )
    }

    /** إخراج مقطع من ألبوم نوعه إلى «غير مصنّف». */
    fun removeTrackFromSpeakerAlbum(item: MediaItemData, albumId: String) {
        // التقسيم أولاً: إخراج نسخة الصوت من ألبوم قديم
        // مزدوج لا يخرج نسخة الفيديو من توأمها.
        val split = splitMixedNowWithMap(_speakerAlbumState.value)
        updateSpeakerAlbumState(
            removeTrackFromAlbum(
                split.state, personTrackKey(item),
                split.albumIdFor(albumId, item.mediaType),
                trackMediaType = item.mediaType
            )
        )
    }

    /** تسمية ألبوم مرة واحدة أو تصحيح اسمه. */
    fun renameSpeakerAlbum(albumId: String, name: String) {
        // التقسيم أولاً: التسمية للألبوم المعروض (توأم
        // نوعه يحتفظ بالمعرّف) لا لتوأمه الآخر.
        updateSpeakerAlbumState(
            renameSpeakerAlbum(
                splitMixedNow(_speakerAlbumState.value), albumId, name
            )
        )
    }

    /** إنشاء ألبوم يدوي جديد؛ يعيد معرّفه أو null. */
    fun createSpeakerAlbum(
        name: String,
        mediaType: MediaType = MediaType.AUDIO
    ): String? {
        val (updated, id) = createSpeakerAlbum(
            _speakerAlbumState.value, name, mediaType = mediaType
        )
        updateSpeakerAlbumState(updated)
        return id
    }

    /** دمج ألبومين بقرار المستخدم. */
    fun mergeSpeakerAlbums(fromAlbumId: String, intoAlbumId: String) {
        // الجولة 21: التقسيم قبل الدمج وبعده — قبلُه
        // فلا يبتلع الدمج توأم النوع الآخر مع الألبوم
        // المعروض، وبعده لأي خلط باقٍ في الهدف.
        updateSpeakerAlbumState(
            splitMixedNow(
                mergeSpeakerAlbums(
                    splitMixedNow(_speakerAlbumState.value),
                    fromAlbumId, intoAlbumId
                )
            )
        )
    }

    /** رفض اقتراح دمج ألبومين — لا يتكرر لهما أبداً. */
    fun rejectSpeakerAlbumMergeSuggestion(
        firstAlbumId: String,
        secondAlbumId: String
    ) {
        updateSpeakerAlbumState(
            rejectSpeakerAlbumMerge(
                splitMixedNow(_speakerAlbumState.value),
                firstAlbumId, secondAlbumId
            )
        )
    }

    /** حذف ألبوم؛ مقاطعه تعود «غير مصنّف». */
    fun deleteSpeakerAlbum(albumId: String) {
        // التقسيم أولاً: حذف الألبوم المعروض لا يحذف
        // توأمه من النوع الآخر معه.
        updateSpeakerAlbumState(
            deleteSpeakerAlbum(
                splitMixedNow(_speakerAlbumState.value), albumId
            )
        )
    }

    /**
     * حذف كل بصمات الصوت (الإعدادات): جدول Room يُمسح،
     * وقرارات الألبومات (أسماء/نقولات) تبقى، واقتراح
     * البدء البارد يُفتح من جديد لمسح قادم إن لم توجد
     * ألبومات. المكتبة نفسها لا تُمسّ.
     */
    fun deleteAllVoiceprints() {
        voiceprintsGeneration++
        // حزمة F: انتظار توقف المسح ثم مسح الجدول عملية
        // لا يصح أن تموت في المنتصف بالخروج.
        launchLongTask(
            id = "voiceprint_delete",
            title = "حذف بصمات الصوت"
        ) { report ->
            // الجولة 28 (حزمة A): مراحل صادقة للإشعار
            // (انتظار توقف المسح، مسح الجدول، تحديث
            // الواجهة) — كان بلا أي إبلاغ وانتظار
            // توقف مسح جارٍ قد يطول فيبدو واقفاً.
            report(0, 3)
            // إلغاء المسح الكامل والتزايدي وانتظار توقفهما
            // فعلاً قبل مسح الجدول، وإلا أكملت الحلقة حفظ
            // بقية المقاطع بعد المسح وعادت بصمات محذوفة.
            runCatching {
                VoiceprintWorker.cancelAllAndAwaitStopped(
                    getApplication<Application>()
                )
            }
            report(1, 3)
            val cleared = runCatching {
                storage.clearVoiceprints()
            }.isSuccess
            report(2, 3)
            withContext(Dispatchers.Main) {
                _voiceprintDeleteFailed.value = !cleared
                if (!cleared) {
                    // لم يُحذف شيء فعلاً: أعد قراءة الواقع
                    // بدل عرض قائمة فارغة كاذبة.
                    refreshVoiceprints()
                    return@withContext
                }
                _voiceprints.value = emptyMap()
                calibrationCacheKeyValue = Int.MIN_VALUE
                val state = _speakerAlbumState.value
                if (state.albums.isEmpty() && state.seeded) {
                    updateSpeakerAlbumState(state.copy(seeded = false))
                }
                _voiceprintScanState.value = VoiceprintScanUiState()
            }
            report(3, 3)
        }
    }

    /** هل عنصر مكتبة مستبعَد بالقائمة الحالية؟ المجلد من
     *  مسار ملفه المستخرَج (file/SAF)؛ روابط content://media
     *  بلا مسار فلا يطابقها إلا قيد المقطع نفسه. */
    private fun isLibraryItemExcluded(item: MediaItemData): Boolean {
        val folder = extractMediaPath(item.mediaUri)
            ?.let { folderRelativePathOfMediaPath(it) }
        return isExcludedItem(item.mediaUri, folder, _exclusions.value)
    }

    private fun removeItemsFromLibraryLists(ids: Set<String>) {
        if (_allVideos.value.any { it.id in ids }) {
            _allVideos.value = _allVideos.value.filterNot { it.id in ids }
            persistVideos()
        }
        if (_allAudios.value.any { it.id in ids }) {
            _allAudios.value = _allAudios.value.filterNot { it.id in ids }
            persistAudios()
        }
    }

    /**
     * دفعة 6: إزالة عناصر من قوائم المكتبة بعد نقل
     * ملفاتها إلى سلة المنظّم (المكررات المؤكدة) —
     * الملفات محفوظة في السلة وقابلة للتراجع، وقوائم
     * التشغيل والسجل يبقيان كما في الاستبعاد.
     */
    fun removeItemsFromLibraryByIds(ids: Set<String>) {
        if (ids.isNotEmpty()) removeItemsFromLibraryLists(ids)
    }

    /**
     * حذف ملف عنصر مكتبة فعلياً (علي 2027-01-01: زر حذف
     * في قائمة العنصر) بعد تأكيد الواجهة: يُحذف من
     * MediaStore/المزوّد، ويزول من المكتبة وقوائم
     * التشغيل فوراً. الفشل يُبلَّغ بصدق ولا يزول العنصر.
     */
    fun deleteLibraryItem(item: MediaItemData, onResult: (Boolean) -> Unit) {
        BackgroundTasks.launchDetached {
            val deleted = try {
                val uri = Uri.parse(item.mediaUri)
                when (uri.scheme) {
                    "content" -> getApplication<Application>()
                        .contentResolver.delete(uri, null, null) > 0
                    "file" -> uri.path?.let { java.io.File(it).delete() } == true
                    else -> false
                }
            } catch (e: Exception) {
                Log.w("MediaPlayerViewModel", "تعذّر حذف ملف المكتبة", e)
                false
            }
            withContext(Dispatchers.Main) {
                if (deleted) {
                    removeItemsFromLibraryLists(setOf(item.id))
                    val playlists = _playlists.value.map { playlist ->
                        playlist.copy(
                            items = playlist.items.filterNot { it.id == item.id }
                        )
                    }
                    if (playlists != _playlists.value) {
                        _playlists.value = playlists
                        persistPlaylists()
                    }
                }
                onResult(deleted)
            }
        }
    }

    /** استبعاد مقطع واحد: يغادر المكتبة فوراً (قوائم التشغيل
     *  والسجل يبقيان) ويُحفَظ قيده؛ لا حذف ملفات أبداً. */
    fun excludeTrack(item: MediaItemData) {
        val key = trackExclusionKey(item.mediaUri)
        if (key in _exclusions.value) return
        _exclusions.value = _exclusions.value + key
        persistExclusions()
        removeItemsFromLibraryLists(setOf(item.id))
    }

    /** استبعاد مجلد كامل بمساره النسبي: يُحفَظ القيد وتُزال
     *  كل عناصر المجلد الحالية من المكتبة (ما أمكنت
     *  مطابقتها بمسار ملف)؛ الباقي يزيله المسح التالي.
     *  v1.0.20 (NB-2): مع `context` تُزال فوراً أيضاً
     *  عناصر المسح (روابط content://media بلا مسار) —
     *  باستعلام RELATIVE_PATH للإخوة في المجلد نفسه
     *  ومطابقتهم بمعرّف MediaStore؛ قبلها لم يكن يُزال
     *  شيء فوراً لعنصر ممسوح، ولا حتى المقطع المنقور.
     *  بلا `context` يبقى السلوك القديم (المسح التالي). */
    fun excludeFolder(relativePath: String, context: Context? = null) {
        val key = folderExclusionKey(relativePath)
        if (key in _exclusions.value) return
        _exclusions.value = _exclusions.value + key
        persistExclusions()
        val ids = (_allVideos.value + _allAudios.value)
            .filter { isLibraryItemExcluded(it) }
            .map { it.id }
            .toSet()
        if (ids.isNotEmpty()) removeItemsFromLibraryLists(ids)
        if (context != null) {
            BackgroundTasks.launchDetached {
                val siblingIds = findMediaStoreItemIdsForRelativePath(context, relativePath).toSet()
                if (siblingIds.isEmpty()) return@launchDetached
                val siblingLibraryIds = (_allVideos.value + _allAudios.value)
                    .filter { mediaStoreItemIdForContentUri(it.mediaUri) in siblingIds }
                    .map { it.id }
                    .toSet()
                if (siblingLibraryIds.isNotEmpty()) {
                    withContext(Dispatchers.Main) {
                        removeItemsFromLibraryLists(siblingLibraryIds)
                    }
                }
            }
        }
    }

    /** رفع قيد استبعاد (من الإعدادات): لا إعادة مسح
     *  تلقائية — المسح التالي يعيد العنصر. */
    fun removeExclusion(entry: String) {
        if (entry !in _exclusions.value) return
        _exclusions.value = _exclusions.value - entry
        persistExclusions()
    }

    /**
     * المسار النسبي لمجلد عنصر — لقائمة العنصر «استبعاد
     * المجلد». file/SAF: من المسار المستخرَج؛
     * content://media: استعلام RELATIVE_PATH بالمعرّف
     * (صف واحد محلي)؛ تعذّر التحديد → null والواجهة تنبّه.
     */
    fun resolveFolderRelativePath(context: Context, item: MediaItemData): String? {
        // 101: مجلد المسح المحفوظ أولاً — قبل API 29
        // اشتُقّ من DATA عند المسح وحُفظ في folderPath،
        // فلا استعلام RELATIVE_PATH يفشل هناك أصلاً.
        item.folderPath.trim().takeIf { it.isNotBlank() }
            ?.let { return it }
        extractMediaPath(item.mediaUri)?.let { path ->
            folderRelativePathOfMediaPath(path)?.let { return it }
        }
        if (!item.mediaUri.startsWith("content://media/external/")) return null
        item.mediaUri.substringAfterLast("/").toLongOrNull() ?: return null
        // 101: RELATIVE_PATH عمود API 29+؛ قبلها يُقرأ
        // DATA ويُشتقّ منه المجلد بالصيغة نفسها.
        val column = if (Build.VERSION.SDK_INT >= 29) {
            MediaStore.MediaColumns.RELATIVE_PATH
        } else {
            MediaStore.MediaColumns.DATA
        }
        return try {
            context.contentResolver.query(
                Uri.parse(item.mediaUri),
                arrayOf(column),
                null, null, null
            )?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val col = cursor.getColumnIndex(column)
                if (col < 0) {
                    null
                } else if (Build.VERSION.SDK_INT >= 29) {
                    cursor.getString(col)?.trim()
                        ?.takeIf { it.isNotBlank() }
                } else {
                    scanRowRelativeFolder(
                        relativePath = null,
                        dataPath = cursor.getString(col)
                    )
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    fun playVideo(video: MediaItemData) {
        _selectedVideo.value = video
        playback.play(item = video, newQueue = _allVideos.value, playlistId = null)
    }

    /**
     * الجولة 13 (تدقيق P1): تشغيل فيديو من العرض الحالي
     * (بحث/فئة/فرز) بطابور المعروض نفسه لا المكتبة كلها
     * بترتيب الإدخال الخام — نظير `playAudioList`.
     */
    fun playVideoList(videos: List<MediaItemData>, startIndex: Int) {
        if (videos.isEmpty()) return
        val index = startIndex.coerceIn(0, videos.lastIndex)
        _selectedVideo.value = videos[index]
        playback.play(item = videos[index], newQueue = videos, playlistId = null, startIndex = index)
    }

    fun closeVideoPlayer() {
        _selectedVideo.value = null
        if (playback.currentMediaItem.value?.mediaType == MediaType.VIDEO) {
            playback.getPlayer()?.pause()
        }
    }

    fun moveVideoToBackgroundAudio() {
        _selectedVideo.value = null
    }

    fun hasActiveBackgroundWork(): Boolean {
        val activeDl = _activeDownloads.value.any {
            it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED
        }
        // حزمة F: العمليات الطويلة الخلفية ومسح البصمة
        // عمل خلفي أيضاً — الرجوع ينقل التطبيق للخلفية
        // لا يغلقه أثناءها.
        return playback.hasActivePlayback() || activeDl ||
            BackgroundTasks.tasks.value.isNotEmpty() ||
            _voiceprintScanState.value.running
    }

    fun playAudio(audio: MediaItemData) {
        playback.play(item = audio, newQueue = _allAudios.value, playlistId = null)
    }

    /**
     * v1.0.20 (557) — تشغيل مقطع من قائمة بعينها (ألبوم /
     * فنان) بطابورها هي بترتيب المقطع، لا بمكتبة الصوت
     * كلها: `playAudio` يثبّت الطابور على `_allAudios`
     * كلها، فنقرة ألبوم به كانت تشغّل المكتبة كلها
     * بترتيب المكتبة. `startIndex` موضع المقطع المنقور
     * في القائمة (يُقيَّد داخلها)؛ قائمة فارغة لا تفعل
     * شيئاً. الغلاف نفسه — `PlaybackManager.play`
     * يقبل `newQueue` أصلاً، فهذه القشرة النحيفة فقط.
     */
    fun playAudioList(tracks: List<MediaItemData>, startIndex: Int) {
        if (tracks.isEmpty()) return
        val index = startIndex.coerceIn(0, tracks.lastIndex)
        playback.play(item = tracks[index], newQueue = tracks, playlistId = null, startIndex = index)
    }

    /**
     * خلط ألبوم شخص: طابور مخلوط بعلامة خلط متسقة
     * وترتيب أصلي محفوظ — كخلط قائمة التشغيل تماماً
     * ([shufflePlayPlaylist]) لكن لقائمة مقاطع جاهزة.
     */
    fun shufflePlayAudioList(tracks: List<MediaItemData>) {
        if (tracks.isEmpty()) return
        val shuffled = tracks.shuffled()
        playback.playShuffledQueue(
            item = shuffled.first(),
            shuffledQueue = shuffled,
            originalOrder = tracks,
            playlistId = null
        )
    }

    fun resumePlaylist(playlistId: String) {
        val playlist = _playlists.value.find { it.id == playlistId } ?: return
        if (playlist.items.isEmpty()) return

        val cp = playlist.checkpoint
        if (cp != null) {
            val targetItem = playlist.items.find { it.id == cp.trackId } ?: playlist.items.first()
            // البند 154: موضع نهاية يُعاد إلى البداية؛ أما مقطع غير
            // مقطع نقطة الحفظ فيبدأ من 0 أصلاً.
            val targetPos = if (targetItem.id == cp.trackId) {
                resolveResumePosition(cp.positionMs, cp.durationMs)
            } else 0L

            if (targetItem.mediaType == MediaType.VIDEO) {
                _selectedVideo.value = targetItem
            }
            playback.play(
                item = targetItem,
                newQueue = playlist.items,
                playlistId = playlist.id,
                startPositionMs = targetPos
            )
        } else {
            playPlaylistFromStart(playlistId)
        }
    }

    fun playPlaylistFromStart(playlistId: String) {
        val playlist = _playlists.value.find { it.id == playlistId } ?: return
        if (playlist.items.isEmpty()) return

        val first = playlist.items.first()
        if (first.mediaType == MediaType.VIDEO) {
            _selectedVideo.value = first
        }
        playback.play(
            item = first,
            newQueue = playlist.items,
            playlistId = playlist.id,
            startPositionMs = 0L
        )
    }

    fun shufflePlayPlaylist(playlistId: String) {
        val playlist = _playlists.value.find { it.id == playlistId } ?: return
        if (playlist.items.isEmpty()) return
        val shuffled = playlist.items.shuffled()
        val first = shuffled.first()
        if (first.mediaType == MediaType.VIDEO) {
            _selectedVideo.value = first
        }
        // v1.0.12 إصلاح جولة المراجعة (مراجع N2): لا play()
        // مباشرة — كان يمرّر طابوراً مخلوطاً بلا رفع علامة
        // الخلط ولا حفظ الترتيب الأصلي، فتظهر ورقة الطابور
        // «خلط: متوقف» على طابور مخلوط، ويعامل إيقاف الخلط
        // الترتيب المخلوط أصلياً.
        playback.playShuffledQueue(
            item = first,
            shuffledQueue = shuffled,
            originalOrder = playlist.items,
            playlistId = playlist.id
        )
    }

    fun playItemInPlaylist(playlistId: String, item: MediaItemData, itemIndex: Int? = null) {
        val playlist = _playlists.value.find { it.id == playlistId } ?: return
        if (item.mediaType == MediaType.VIDEO) {
            _selectedVideo.value = item
        }
        playback.play(
            item = item,
            newQueue = playlist.items,
            playlistId = playlist.id,
            startPositionMs = 0L,
            // موضع الصف المنقور: نسخة مكررة تُشغَّل من
            // ظهورها لا من أول ظهور (جولة 15 بند 26).
            startIndex = itemIndex
        )
    }

    /**
     * الجولة 17 (بند 50) — تشغيل قائمة ذكية افتراضية:
     * طابورها مقاطعها بترتيبها، وبلا `playlistId`
     * فلا نقطة استئناف تُحفَظ لقائمة مشتقة يتغير
     * محتواها. المقطع المطلوب بموضعه في القائمة.
     */
    fun playSmartPlaylistItem(
        playlist: Playlist,
        item: MediaItemData,
        itemIndex: Int? = null
    ) {
        if (playlist.items.isEmpty()) return
        if (item.mediaType == MediaType.VIDEO) {
            _selectedVideo.value = item
        }
        playback.play(
            item = item,
            newQueue = playlist.items,
            playlistId = null,
            startPositionMs = 0L,
            startIndex = itemIndex
        )
    }

    fun playSmartPlaylistFromStart(playlist: Playlist) {
        val first = playlist.items.firstOrNull() ?: return
        playSmartPlaylistItem(playlist, first, 0)
    }

    fun shufflePlaySmartPlaylist(playlist: Playlist) {
        if (playlist.items.isEmpty()) return
        val shuffled = playlist.items.shuffled()
        val first = shuffled.first()
        if (first.mediaType == MediaType.VIDEO) {
            _selectedVideo.value = first
        }
        playback.playShuffledQueue(
            item = first,
            shuffledQueue = shuffled,
            originalOrder = playlist.items,
            playlistId = null
        )
    }

    fun expandAudioPlayer(expand: Boolean) {
        _isAudioPlayerExpanded.value = expand
    }

    fun updateVideoSubtitleUri(videoId: String, subtitleUri: String, fileName: String? = null) {
        _allVideos.value = _allVideos.value.map {
            if (it.id == videoId) it.copy(subtitleUri = subtitleUri) else it
        }
        _playlists.value = _playlists.value.map { pl ->
            pl.copy(
                items = pl.items.map {
                    if (it.id == videoId) it.copy(subtitleUri = subtitleUri) else it
                }
            )
        }
        if (_selectedVideo.value?.id == videoId) {
            _selectedVideo.value = _selectedVideo.value?.copy(subtitleUri = subtitleUri)
        }
        persistVideos()
        persistPlaylists()
        // الجولة 20: الإرفاق الحي للهدف بعينه — إن تقدّم
        // الطابور لغيره أثناء اختيار الملف لا تُلصق
        // الترجمة بالجاري خطأً؛ المحفوظ في المكتبة
        // يُطبَّق عند تشغيل الهدف تالياً.
        playback.attachExternalSubtitle(
            subtitleUri, fileName, targetItemId = videoId
        )
    }

    /**
     * الجولة 25 (حزمة C): فصل ترجمة خارجية نهائياً —
     * الرابط يُمسح من كل نسخ العنصر (مكتبة وقوائم
     * ومحدد وجارٍ وطابور) ومن قائمة المنزّلة
     * المحفوظة، وملفها المخزّن داخل التطبيق يُحذف
     * فلا يبقى يتيماً يدخل النسخ الاحتياطي. بلا
     * ترجمة مرفقة لا عمل ولا ادعاء.
     */
    fun removeVideoSubtitle(videoId: String) {
        val hadSubtitle = (_allVideos.value + _allAudios.value)
            .any {
                it.id == videoId &&
                    !it.subtitleUri.isNullOrBlank()
            } || _playlists.value.any { pl ->
                pl.items.any {
                    it.id == videoId &&
                        !it.subtitleUri.isNullOrBlank()
                }
            }
        if (!hadSubtitle &&
            playback.currentMediaItem.value?.id != videoId
        ) {
            return
        }
        _allVideos.value = _allVideos.value.map {
            if (it.id == videoId) it.copy(subtitleUri = null)
            else it
        }
        _allAudios.value = _allAudios.value.map {
            if (it.id == videoId) it.copy(subtitleUri = null)
            else it
        }
        _playlists.value = _playlists.value.map { pl ->
            pl.copy(
                items = pl.items.map {
                    if (it.id == videoId) {
                        it.copy(subtitleUri = null)
                    } else it
                }
            )
        }
        if (_selectedVideo.value?.id == videoId) {
            _selectedVideo.value =
                _selectedVideo.value?.copy(subtitleUri = null)
        }
        persistVideos()
        persistAudios()
        persistPlaylists()
        // جولة 27: بتحويل معرّف محروس ببوابة الاستعادة.
        updateDownloadedMedia { savedDownloaded ->
            savedDownloaded.map {
                if (it.id == videoId) {
                    it.copy(subtitleUri = null)
                } else it
            }
        }
        playback.detachExternalSubtitle(videoId)
        // ملف الترجمة المخزّن بأي صيغة — حذف خلفي
        // لا يحجب النقرة.
        BackgroundTasks.launchDetached {
            val dir = externalSubtitleDir(
                getApplication<Application>()
            )
            for (format in ExternalSubtitleFormat.entries) {
                runCatching {
                    java.io.File(
                        dir,
                        externalSubtitleFileName(videoId, format)
                    ).delete()
                }
            }
        }
    }

    /**
     * الجولة 13 (تدقيق P1) — قلب المفضلة كان عالقاً:
     * القرار من نسخة المتصل القديمة، والتحديث للمكتبة
     * وقائمة المفضلة فقط، فقلب المشغّل/القوائم لا يتغير
     * والنقرة الثانية تكرر الاتجاه نفسه. الآن الحالة
     * الحالية من مصدر موثوق (نسخة المكتبة، وإلا عضوية
     * قائمة المفضلة، وإلا نسخة المتصل) والضبط صريح
     * يصل كل النسخ: المكتبة، كل القوائم، الفيديو المحدد،
     * والعنصر الجاري وطابوره.
     */
    fun toggleFavorite(item: MediaItemData) {
        val libraryCopy = (if (item.mediaType == MediaType.AUDIO) {
            _allAudios.value
        } else {
            _allVideos.value
        }).firstOrNull { sameMediaItem(it, item) }
        val inFavPlaylist = _playlists.value
            .firstOrNull { it.id == FAVORITES_PLAYLIST_ID }
            ?.items?.any { sameMediaItem(it, item) } == true
        val isCurrentlyFav = libraryCopy?.isFavorite
            ?: if (inFavPlaylist) true else item.isFavorite
        setFavorite(item, !isCurrentlyFav)
    }

    /** ضبط المفضلة صراحة في كل نسخ العنصر دفعة واحدة. */
    fun setFavorite(item: MediaItemData, isFavorite: Boolean) {
        _allVideos.value = _allVideos.value.map {
            if (sameMediaItem(it, item)) {
                it.copy(isFavorite = isFavorite)
            } else it
        }
        _allAudios.value = _allAudios.value.map {
            if (sameMediaItem(it, item)) {
                it.copy(isFavorite = isFavorite)
            } else it
        }
        if (_selectedVideo.value?.let { sameMediaItem(it, item) } == true) {
            _selectedVideo.value =
                _selectedVideo.value?.copy(isFavorite = isFavorite)
        }
        playback.updateFavoriteState(item.mediaType, item.id, isFavorite)
        val favItem = item.copy(isFavorite = isFavorite)
        _playlists.value = _playlists.value.map { pl ->
            when {
                pl.id == FAVORITES_PLAYLIST_ID -> {
                    val items = if (isFavorite) {
                        if (pl.items.any { sameMediaItem(it, item) }) {
                            pl.items.map {
                                if (sameMediaItem(it, item)) {
                                    it.copy(isFavorite = true)
                                } else it
                            }
                        } else {
                            pl.items + favItem
                        }
                    } else {
                        playlistItemsAfterRemoval(
                            pl.items, item.mediaType, item.id
                        )
                    }
                    pl.copy(items = items)
                }
                pl.items.any { sameMediaItem(it, item) } -> pl.copy(
                    items = pl.items.map {
                        if (sameMediaItem(it, item)) {
                            it.copy(isFavorite = isFavorite)
                        } else it
                    }
                )
                else -> pl
            }
        }
        persistVideos()
        persistAudios()
        persistPlaylists()
    }

    /**
     * الجولة 20 (حزمة D، تدقيق 48) — تحرير وسوم عنصر
     * وتطبيقه على كل نسخه (الجولة 21: الممسوح أيضاً، بوسوم يدوية تصمد بعد المسح): قائمتا المكتبة،
     * قوائم التشغيل (منها المفضلة والتحميلات المدمجة)،
     * سجل التشغيل، الفيديو المحدد، وملف التحميلات
     * المحفوظ. يعيد false إن رفضه المنطق النقي (عنوان
     * فارغ). نسخة
     * الطابور الجارية لا تُبدَّل وسط التشغيل — التحرير
     * يظهر من التشغيل التالي.
     */
    fun editLibraryItemTags(
        item: MediaItemData,
        edit: LibraryTagEdit
    ): Boolean {
        // رفض المنطق النقي (عنوان فارغ) قبل أي لمس.
        editedLibraryItem(item, edit) ?: return false
        fun List<MediaItemData>.replaced(): List<MediaItemData> =
            map { existing ->
                if (existing.id == item.id &&
                    existing.mediaType == item.mediaType
                ) {
                    // التحرير يُبنى على نسخة كل قائمة
                    // الحالية لا على لقطة القائمة، فلا
                    // يرجع حقل حُدّث منذ فتح الحوار
                    // (غلاف/مدة) إلى قيمته القديمة،
                    // ومفضلة كل نسخة تبقى كما هي.
                    editedLibraryItem(existing, edit)
                        ?.copy(isFavorite = existing.isFavorite)
                        ?: existing
                } else {
                    existing
                }
            }
        val newVideos = _allVideos.value.replaced()
        if (newVideos != _allVideos.value) {
            _allVideos.value = newVideos
            persistVideos()
        }
        val newAudios = _allAudios.value.replaced()
        if (newAudios != _allAudios.value) {
            _allAudios.value = newAudios
            persistAudios()
        }
        val newPlaylists = _playlists.value.map { pl ->
            if (pl.items.any { it.id == item.id }) {
                pl.copy(items = pl.items.replaced())
            } else {
                pl
            }
        }
        if (newPlaylists != _playlists.value) {
            _playlists.value = newPlaylists
            persistPlaylists()
        }
        val newHistory = _playbackHistory.value.map { entry ->
            if (entry.item.id == item.id &&
                entry.item.mediaType == item.mediaType
            ) {
                entry.copy(
                    item = editedLibraryItem(entry.item, edit)
                        ?.copy(
                            isFavorite = entry.item.isFavorite
                        )
                        ?: entry.item
                )
            } else {
                entry
            }
        }
        if (newHistory != _playbackHistory.value) {
            _playbackHistory.value = newHistory
            viewModelScope.launch(Dispatchers.IO) {
                persistHistory(newHistory)
            }
        }
        _selectedVideo.value?.let { selected ->
            if (selected.id == item.id &&
                selected.mediaType == item.mediaType
            ) {
                _selectedVideo.value =
                    editedLibraryItem(selected, edit)?.copy(
                        isFavorite = selected.isFavorite
                    ) ?: selected
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            updateDownloadedMedia { saved -> saved.replaced() }
        }
        return true
    }

    /**
     * الجولة 22 (حزمة C، خطة التفوق 4) — تطبيق جماعي
     * للشخص/الألبوم على محدد من المكتبة/الألبوم:
     * ختم يدوي في أعمدة v11 يصمد بعد المسح، على كل
     * نسخ العناصر (مكتبة/قوائم/سجل/تحميلات/محدد)
     * بمفتاح النوع+المعرّف فلا يعبر التحديد النوعين.
     * عملية خلفية مضمونة دائماً (قاعدة علي: كل عملية
     * طويلة خلفية) بسجل استئناف بعد موت العملية —
     * التطبيق idempotent. يعيد false إن لا محدد أو
     * لا حقل أو عملية وسوم جارية أصلاً.
     */
    fun applyBulkLibraryTags(
        mediaType: MediaType,
        ids: Collection<String>,
        edit: BulkLibraryTagEdit
    ): Boolean {
        if (edit.isEmpty) return false
        return runBulkTagOperation(
            BulkTagOperation.APPLY, mediaType, ids, edit, null
        )
    }

    /**
     * الجولة 22 (حزمة C) — «إعادة للوسوم الأصلية»
     * لعنصر أو جماعياً: يمسح اليدوي الأربعة فقط
     * ويعيد العرض لوسوم المصدر المقروءة الآن (مسح
     * MediaStore موجَّه أو وسوم الملف)؛ من لم يُعثر
     * على أصله يُمسح تحريره ويبقى عرضه حتى المسح
     * التالي ويُعدّ في النتيجة بصدق. خلفية مضمونة
     * ومستأنفة كالتطبيق الجماعي.
     */
    fun resetLibraryTagsToOriginal(
        mediaType: MediaType,
        ids: Collection<String>
    ): Boolean = runBulkTagOperation(
        BulkTagOperation.RESET, mediaType, ids, null, null
    )

    /**
     * تراجع آخر عملية وسوم جماعية من لقطتها: حقول
     * الوسوم وحدها تعود، فلا يلغي التراجع مفضلة أو
     * غلافاً بدّله المستخدم بعد العملية.
     */
    fun undoBulkTagEdit(): Boolean {
        val snapshot = bulkTagUndoSnapshot ?: return false
        val mediaType = bulkTagUndoType ?: return false
        return runBulkTagOperation(
            BulkTagOperation.UNDO,
            mediaType,
            snapshot.keys.map { it.id },
            null,
            snapshot
        )
    }

    fun dismissBulkTagOutcome() {
        _bulkTagOutcome.value = null
    }

    private fun runBulkTagOperation(
        operation: BulkTagOperation,
        mediaType: MediaType,
        ids: Collection<String>,
        edit: BulkLibraryTagEdit?,
        undoSnapshot: Map<LibraryItemKey, MediaItemData>?
    ): Boolean {
        val keys = ids.distinct()
            .map { LibraryItemKey(mediaType, it) }.toSet()
        if (keys.isEmpty() || _bulkTagBusy.value) return false
        _bulkTagBusy.value = true
        val pending = when (operation) {
            BulkTagOperation.APPLY -> PendingBackgroundTask(
                PENDING_BULK_TAG_EDIT,
                encodeBulkTagPending(mediaType, ids.distinct(), edit)
            )
            BulkTagOperation.RESET -> PendingBackgroundTask(
                PENDING_BULK_TAG_RESET,
                encodeBulkTagPending(mediaType, ids.distinct(), null)
            )
            // التراجع لقطته في الذاكرة وحدها — لا سجل
            // استئناف له، وحدّه معلن عند حالة التراجع.
            BulkTagOperation.UNDO -> null
        }
        launchLongTask(
            id = "bulk_tag_edit",
            title = when (operation) {
                BulkTagOperation.APPLY -> "تطبيق وسوم جماعي"
                BulkTagOperation.RESET -> "إعادة الوسوم الأصلية"
                BulkTagOperation.UNDO -> "التراجع عن الوسوم"
            },
            pending = pending,
            onExhausted = { _bulkTagBusy.value = false }
        ) { report ->
            try {
              // الجولة 27 (حزمة D): الوسوم الجماعية كاتب
              // قوائم كاملة لا «صغير بخرائط معرّفات» —
              // نشرها/حفظها بعد استعادة بدأت أثناءها
              // كان يدهس المستعاد. بجيل بوابة الاستعادة:
              // انتظارها عند البدء، وإعادة العملية كلها
              // بعدها إن بدأت أثناءها (الوسوم بالمعرّفات
              // نفسها على المكتبة المستعادة).
              while (true) {
                val restoreGeneration =
                    restoreGate.captureGeneration()
                val app = getApplication<Application>()
                // نسخ العنصر تعيش في المكتبة والقوائم
                // والسجل — العدّ واللقطة من اتحادها
                // (المكتبة أولاً) فعنصر قائمة فقط لا
                // يُعدّ غائباً وهو يُحرَّر فعلاً.
                val library = if (mediaType == MediaType.VIDEO) {
                    _allVideos.value
                } else {
                    _allAudios.value
                }
                val union = (library +
                    _playlists.value.flatMap { it.items } +
                    _playbackHistory.value.map { it.item })
                    .distinctBy { it.libraryKey() }
                val present = union.filter { it.libraryKey() in keys }
                val snapshot = undoSnapshot
                    ?: tagSnapshotOf(union, keys)
                val originals = if (
                    operation == BulkTagOperation.RESET
                ) {
                    // الجولة 28 (حزمة A): جلب الأصول نصف
                    // العملية الأول فقط — كان يبلغ 100%
                    // قبل النشر والحفظ، وAPPLY لا يبلغ
                    // شيئاً حتى 100% قبل الحفظ أيضاً،
                    // فعلامة الماء تشهد اكتمالاً لم يقع
                    // وموت العملية أثناء الحفظ بلا عفو.
                    fetchOriginalLibraryTags(app, present) { done, total ->
                        report(done, total * 2)
                    }
                } else {
                    emptyMap()
                }
                report(2, 4)
                val transform: (MediaItemData) -> MediaItemData =
                    when (operation) {
                        BulkTagOperation.APPLY -> { item ->
                            bulkEditedLibraryItem(item, edit!!)
                        }
                        BulkTagOperation.RESET -> { item ->
                            resetManualTags(
                                item,
                                originals[item.libraryKey()]?.item
                            )
                        }
                        BulkTagOperation.UNDO -> { item ->
                            snapshot[item.libraryKey()]
                                ?.let { restoreTagFields(item, it) }
                                ?: item
                        }
                    }
                var counts = countBulkTagTransform(
                    union, keys, transform
                )
                val notRestored = if (
                    operation == BulkTagOperation.RESET
                ) {
                    present.count { item ->
                        hasManualTags(item) &&
                            originals[item.libraryKey()]
                                ?.complete != true
                    }
                } else {
                    0
                }
                if (restoreGate.isStale(restoreGeneration)) {
                    continue
                }
                // النشر على الرئيسي من القوائم الحالية
                // لحظتها — لا لقطة قديمة تلغي تغييراً
                // جرى أثناء قراءة الأصول.
                lateinit var preAudios: List<MediaItemData>
                lateinit var preVideos: List<MediaItemData>
                lateinit var prePlaylists: List<Playlist>
                lateinit var preHistory:
                    List<PlaybackHistoryEntry>
                var preSelected: MediaItemData? = null
                lateinit var newAudios: List<MediaItemData>
                lateinit var newVideos: List<MediaItemData>
                lateinit var newPlaylists: List<Playlist>
                lateinit var newHistory:
                    List<PlaybackHistoryEntry>
                var newSelected: MediaItemData? = null
                var publishStale = false
                withContext(Dispatchers.Main) {
                    // استعادة بدأت وبدّلت الذاكرة قبل
                    // النشر: لا نشر فوق المستعاد.
                    if (restoreGate.isStale(restoreGeneration)) {
                        publishStale = true
                        return@withContext
                    }
                    preAudios = _allAudios.value
                    preVideos = _allVideos.value
                    prePlaylists = _playlists.value
                    preHistory = _playbackHistory.value
                    preSelected = _selectedVideo.value
                    newAudios = transformLibraryTagCopies(
                        preAudios, keys, transform
                    )
                    newVideos = transformLibraryTagCopies(
                        preVideos, keys, transform
                    )
                    newPlaylists = prePlaylists.map { pl ->
                        if (pl.items.any {
                                it.libraryKey() in keys
                            }
                        ) {
                            pl.copy(
                                items = transformLibraryTagCopies(
                                    pl.items, keys, transform
                                )
                            )
                        } else {
                            pl
                        }
                    }
                    newHistory = preHistory.map { entry ->
                        if (entry.item.libraryKey() in keys) {
                            entry.copy(item = transform(entry.item))
                        } else {
                            entry
                        }
                    }
                    newSelected = preSelected?.let { selected ->
                        if (selected.libraryKey() in keys) {
                            transform(selected)
                        } else {
                            selected
                        }
                    }
                    if (newAudios != preAudios) {
                        _allAudios.value = newAudios
                    }
                    if (newVideos != preVideos) {
                        _allVideos.value = newVideos
                    }
                    if (newPlaylists != prePlaylists) {
                        _playlists.value = newPlaylists
                    }
                    if (newHistory != preHistory) {
                        _playbackHistory.value = newHistory
                    }
                    if (newSelected != preSelected) {
                        _selectedVideo.value = newSelected
                    }
                    // العدّ من القوائم المنشورة فعلاً لا
                    // من لقطة بدء العملية.
                    val currentUnion = (
                        (if (mediaType == MediaType.VIDEO) {
                            preVideos
                        } else {
                            preAudios
                        }) +
                            prePlaylists.flatMap { it.items } +
                            preHistory.map { it.item }
                        ).distinctBy { it.libraryKey() }
                    counts = countBulkTagTransform(
                        currentUnion, keys, transform
                    )
                }
                if (publishStale) continue
                report(3, 4)
                // الحفظ متزامناً قائمة قائمة: فشل قائمة
                // لا يُدَّعى نجاحه — حالتها المنشورة
                // تُراجَع أدناه إن لم يمسّها أحد بعدنا،
                // وبقية القوائم تبقى مطبقة وتُعدّ النتيجة
                // جزئية بصدق.
                val failedKinds = mutableSetOf<String>()
                var persistedChanged = 0
                var persistStale = false
                fun persist(
                    kind: String,
                    changed: Boolean,
                    block: () -> Unit
                ) {
                    if (!changed || persistStale) return
                    try {
                        // تصريح ذري: فحص الجيل والحفظ تحت
                        // قفل البوابة فلا تبدأ استعادة
                        // بينهما وتُدهس كتابتها.
                        val applied = restoreGate.runIfNotStale(
                            restoreGeneration, block
                        )
                        if (applied) {
                            persistedChanged++
                        } else {
                            persistStale = true
                        }
                    } catch (_: Exception) {
                        failedKinds.add(kind)
                    }
                }
                persist("audios", newAudios != preAudios) {
                    storage.saveAudios(newAudios)
                }
                persist("videos", newVideos != preVideos) {
                    storage.saveVideos(newVideos)
                }
                persist(
                    "playlists", newPlaylists != prePlaylists
                ) {
                    storage.savePlaylists(newPlaylists)
                }
                persist("history", newHistory != preHistory) {
                    storage.saveHistory(newHistory)
                }
                if (!persistStale) {
                    try {
                        var downloadedChanged = false
                        val applied = restoreGate.runIfNotStale(
                            restoreGeneration
                        ) {
                            val downloaded =
                                storage.loadDownloadedMedia()
                            val newDownloaded =
                                transformLibraryTagCopies(
                                    downloaded, keys, transform
                                )
                            if (newDownloaded != downloaded) {
                                storage.saveDownloadedMedia(
                                    newDownloaded
                                )
                                downloadedChanged = true
                            }
                        }
                        if (!applied) {
                            persistStale = true
                        } else if (downloadedChanged) {
                            persistedChanged++
                        }
                    } catch (_: Exception) {
                        failedKinds.add("downloaded")
                    }
                }
                // استعادة بدأت أثناء الحفظ: ما حُفظ قبلها
                // تدهسه معاملتها، والعملية تُعاد كلها
                // بعدها على المكتبة المستعادة.
                if (persistStale) continue
                report(4, 4)
                if (failedKinds.isNotEmpty()) {
                    withContext(Dispatchers.Main) {
                        if ("audios" in failedKinds &&
                            _allAudios.value === newAudios
                        ) {
                            _allAudios.value = preAudios
                        }
                        if ("videos" in failedKinds &&
                            _allVideos.value === newVideos
                        ) {
                            _allVideos.value = preVideos
                            if (_selectedVideo.value ===
                                newSelected
                            ) {
                                _selectedVideo.value = preSelected
                            }
                        }
                        if ("playlists" in failedKinds &&
                            _playlists.value === newPlaylists
                        ) {
                            _playlists.value = prePlaylists
                        }
                        if ("history" in failedKinds &&
                            _playbackHistory.value === newHistory
                        ) {
                            _playbackHistory.value = preHistory
                        }
                    }
                }
                val canUndo = when (operation) {
                    BulkTagOperation.UNDO ->
                        failedKinds.isNotEmpty()
                    else -> counts.changed > 0 &&
                        persistedChanged > 0
                }
                if (canUndo) {
                    bulkTagUndoSnapshot = snapshot
                    bulkTagUndoType = mediaType
                } else {
                    bulkTagUndoSnapshot = null
                    bulkTagUndoType = null
                }
                _bulkTagOutcome.value = BulkTagOutcome(
                    operation = operation,
                    mediaType = mediaType,
                    requested = counts.requested,
                    changed = counts.changed,
                    unchanged = counts.unchanged,
                    missing = counts.missing,
                    notRestored = notRestored,
                    failedLists = failedKinds.size,
                    canUndo = canUndo
                )
                break
              }
            } catch (_: Exception) {
                // فشل غير متوقع قبل اكتمال النشر/الحفظ:
                // نتيجة فشل صريحة لا صمت، والعملية
                // idempotent فيعيدها المستخدم أو الاستئناف.
                _bulkTagOutcome.value = BulkTagOutcome(
                    operation = operation,
                    mediaType = mediaType,
                    requested = keys.size,
                    changed = 0,
                    unchanged = 0,
                    missing = 0,
                    failedLists = 1,
                    canUndo = bulkTagUndoSnapshot != null
                )
            } finally {
                _bulkTagBusy.value = false
            }
        }
        return true
    }

    fun addCustomMedia(
        title: String,
        artistOrDesc: String,
        uri: String,
        artworkUri: String,
        mediaType: MediaType
    ) {
        // البند 113: لا عنصر دائم مكسور — http(s) بمضيف فقط.
        if (!isValidStreamUrl(uri)) return
        val newItem = MediaItemData(
            id = UUID.randomUUID().toString(),
            title = title.ifBlank { "بث مباشر" },
            artistOrDesc = artistOrDesc.ifBlank { if (mediaType == MediaType.VIDEO) "بث فيديو مباشر" else "بث صوتي مباشر" },
            mediaUri = uri,
            artworkUri = artworkUri,
            durationMs = 0L,
            mediaType = mediaType,
            category = "روابط البث"
        )
        if (mediaType == MediaType.VIDEO) {
            _allVideos.value = listOf(newItem) + _allVideos.value
            persistVideos()
            playVideo(newItem)
        } else {
            _allAudios.value = listOf(newItem) + _allAudios.value
            persistAudios()
            playAudio(newItem)
        }
    }

    /**
     * v1.0.16 (P2 الشريحة 2) — معرّفات الفيديوهات التي يجري
     * توليد مصغّر لها الآن: نقرة/عرض ثانٍ للعنصر نفسه أثناء
     * التوليد يعود فوراً بلا توليد مكرر. مجموعة متزامنة لأن
     * الفحص والإضافة يجريان من الخيط الرئيسي (بطاقة الفيديو)
     * ومن خيوط IO (الاستيراد)، والإزالة في finally داخل
     * كوروتين IO.
     */
    private val thumbnailInFlight =
        java.util.Collections.synchronizedSet(mutableSetOf<String>())

    /**
     * v1.0.17 (515/A2) — حدّ تزامن توليد المصغّرات: تمرير
     * سريع عبر 100 فيديو كان يطلق 100 كوروتين IO متزامناً
     * (loadThumbnail + فكّ + ضغط JPEG لكل بطاقة). ثلاث
     * رخص فقط؛ التحديث على Main وإزالة الطيران خارج الرخصة
     * (رخصة لا تُحمَل عبر تبديل خيوط أبداً).
     */
    private val thumbnailSemaphore =
        Semaphore(VIDEO_THUMBNAIL_MAX_CONCURRENT)

    /**
     * v1.0.16 (P2 الشريحة 2) — يضمن مصغّراً حقيقياً لفيديو
     * بلا غلاف: لا شيء إلا `mediaType == VIDEO` و`artworkUri`
     * فارغ وعنصر ليس قيد توليد (الدرز النقي
     * `shouldStartThumbnailGeneration`). التوليد والكتابة على
     * `Dispatchers.IO`؛ التحديث على Main عبر
     * `updateItemArtwork` (المكتبة + قوائم التشغيل + ملف
     * التنزيلات — ففيديو مستورد من مجلد/ملفات متعددة يعيش
     * في قائمة تشغيل فقط لا في `_allVideos`). إن لم يعد العنصر
     * موجوداً في أي قائمة عند انتهاء التوليد يُحذف الملف
     * المكتوب (يتيم) ولا يبقى بلا صاحب.
     */
    fun ensureVideoThumbnail(item: MediaItemData) {
        val shouldStart = synchronized(thumbnailInFlight) {
            // v1.0.17 (514/A1): «رابط غير فارغ لكن ملفه مفقود»
            // يُعامل كفارغ — الإخلاء لا يترك `artworkUri`
            // معلّقاً بلا إعادة توليد.
            if (shouldStartThumbnailGeneration(
                    thumbnailInFlight, item.id, item.mediaType, item.artworkUri,
                    artworkFileMissing = artworkCacheFileMissing(item.artworkUri)
                )
            ) {
                thumbnailInFlight.add(item.id)
                true
            } else {
                false
            }
        }
        if (!shouldStart) return
        // حزمة F: توليد المصغّر بنطاق التطبيق — مغادرة
        // الشاشة لا تلغيه، وموته مع العملية يعيد توليده
        // كسولاً عند العرض (بلا إشعار لمصغّر واحد).
        BackgroundTasks.launchDetached {
            try {
                // الجولة 5: عناصر مسح المجلدات غلافها فارغ
                // دائماً فكان المصغّر يُعاد توليده (loadThumbnail
                // + ضغط JPEG) عند كل إقلاع ولو ملفه موجوداً.
                // الموجود يُعاد ربطه بلا توليد.
                val cachedUri = artworkFileUriIfExists(
                    getApplication<Application>(),
                    ArtworkKind.VIDEO_THUMB,
                    item.id
                )
                if (cachedUri != null) {
                    withContext(Dispatchers.Main) {
                        updateItemArtwork(item.id, cachedUri)
                    }
                    return@launchDetached
                }
                // v1.0.17 (515/A2): التوليد + الكتابة تحت رخصة
                // السيمافور (3)؛ التحديث على Main خارجها.
                val artUri = thumbnailSemaphore.withPermit {
                    val bitmap = generateVideoThumbnail(
                        getApplication<Application>(),
                        Uri.parse(item.mediaUri)
                    )
                    bitmap?.let {
                        writeArtworkBitmap(
                            getApplication<Application>(),
                            ArtworkKind.VIDEO_THUMB,
                            item.id,
                            it,
                            640
                        )
                    }
                }
                if (artUri != null) {
                    // التحديث على Main؛ حذف اليتيم (إن وُجد) يبقى
                    // على IO هنا — لا IO ملفات على الخيط الرئيسي.
                    val found = withContext(Dispatchers.Main) {
                        updateItemArtwork(item.id, artUri)
                    }
                    if (!found) {
                        deleteArtworkFile(
                            getApplication<Application>(),
                            ArtworkKind.VIDEO_THUMB,
                            item.id
                        )
                    }
                }
            } catch (_: Exception) {
                // توليد المصغّر لا يُسقط شيئاً: الفيديو يبقى
                // بأيقونة Videocam، والمحاولة اللاحقة ممكنة
                // لأن الإزالة في finally تحرر المعرّف.
            } finally {
                thumbnailInFlight.remove(item.id)
            }
        }
    }

    /**
     * v1.0.16 (P2 الشريحة 2) — يحدّث `artworkUri` لعنصر في
     * كل مكان يعيش فيه (قائمتا المكتبة + أي قائمة تشغيل تحويه
     * + ملف التنزيلات + سجل التشغيل) ويحفظ القوائم المتغيرة.
     * يعيد true إن وُجد العنصر في مكان
     * واحد على الأقل.
     *
     * v1.0.17 (NB-5/O4): الدالة `suspend` الآن — قراءة ملف
     * التنزيلات وكتابته (JSON) تجريان على `Dispatchers.IO`
     * لا على Main؛ تحديثات القوائم وحفظها تبقى على خيط
     * الاستدعاء (Main) كما كانت.
     *
     * v1.0.18 (O1): سجل التشغيل مشمول — عنصر حُذف من المكتبة
     * لكنه ما زال في السجل يُحدَّث غلافه هنا أيضاً، وإلا بقي
     * الشريط الأخير على الرابط القديم حتى التشغيل التالي.
     *
     * v1.0.18 (A2 — 515 remainder): كل حفظ هنا تحديث صف
     * واحد — `updateMediaItemArtwork` (قوائم المكتبة +
     * التنزيلات) و`updatePlaylistItemArtwork` (صف القائمة
     * الحاوية) و`updateHistoryItemArtwork` (مدخل السجل) —
     * بدل `persistVideos()` / `persistAudios()` /
     * `persistPlaylists()` (إعادة كتابة الجدول كاملاً) وجولة
     * تحميل/حفظ التنزيلات. عدد الصفوف المتأثرة من UPDATE
     * نفسه يحدّد `found` للتنزيلات والسجل — فصف موجود في
     * القاعدة دون الذاكرة لا يُحذف ملفه خطأً (مسار اليتيم
     * NB-2). التوقيع `found: Boolean` باقٍ كما هو — مسار
     * اكتمال التنزيل يعتمد عليه.
     */
    private suspend fun updateItemArtwork(itemId: String, artworkUri: String): Boolean {
        // الجولة 28 (حزمة D) — تحديث الغلاف الصفّي كان
        // آخر كاتب خارج بوابة الاستعادة، وتبيّن أنه ليس
        // صغيراً كما ظُنّ: يشتقّ قائمة من الذاكرة ثم يعلّق
        // على IO لكتابة صف، فاستعادة تبدأ أثناء التعليق
        // وتبدّل الذاكرة بالمستعاد ثم تعود الدالة فتكتب
        // قائمتها المشتقة من ما قبل الاستعادة فوق
        // المستعاد كاملاً في الذاكرة، وكتابات صفوفها
        // اللاحقة تلمس صفوفاً مستعادة برابط ما قبلها.
        // ومستدعيان (غلاف يدوي/إزالته) يعملان منفصلين
        // خارج Main أصلاً رغم توثيق «Main فقط» أعلاه.
        // الآن: جيل بوابة كالكتّاب الخلفيين — انتظار
        // استعادة جارية، تحديث ذاكرة ذري بـ`update`
        // يعيد الاشتقاق على القائمة الحالية دائماً فلا
        // يدهس تبديلاً متزامناً (استعادة أو مسح)، وكتابات
        // الصفوف بتصريح `runIfNotStale`؛ إن بدأت استعادة
        // أثناءه أُعيد التحديث كله بعدها على الحالة
        // المستعادة، و`found` من التمريرة الأخيرة وحدها
        // فيحذف المستدعي ملف غلاف عنصر لم يعد موجوداً.
        while (true) {
            val generation = restoreGate.captureGeneration()
            var found = false
            var foundInVideos = false
            _allVideos.update { current ->
                foundInVideos = current.any { it.id == itemId }
                if (foundInVideos) {
                    current.map {
                        if (it.id == itemId) {
                            it.copy(artworkUri = artworkUri)
                        } else it
                    }
                } else {
                    current
                }
            }
            if (foundInVideos) found = true
            var foundInAudios = false
            _allAudios.update { current ->
                foundInAudios = current.any { it.id == itemId }
                if (foundInAudios) {
                    current.map {
                        if (it.id == itemId) {
                            it.copy(artworkUri = artworkUri)
                        } else it
                    }
                } else {
                    current
                }
            }
            if (foundInAudios) found = true
            var containingPlaylistIds: List<String> = emptyList()
            _playlists.update { current ->
                containingPlaylistIds = current
                    .filter { pl -> pl.items.any { it.id == itemId } }
                    .map { it.id }
                if (containingPlaylistIds.isEmpty()) {
                    current
                } else {
                    current.map { pl ->
                        if (pl.id in containingPlaylistIds) {
                            pl.copy(items = pl.items.map {
                                if (it.id == itemId) {
                                    it.copy(artworkUri = artworkUri)
                                } else it
                            })
                        } else pl
                    }
                }
            }
            if (containingPlaylistIds.isNotEmpty()) found = true
            var foundInHistory = false
            _playbackHistory.update { current ->
                foundInHistory =
                    current.any { it.item.id == itemId }
                if (foundInHistory) {
                    current.map { entry ->
                        if (entry.item.id == itemId) {
                            entry.copy(
                                item = entry.item.copy(
                                    artworkUri = artworkUri
                                )
                            )
                        } else entry
                    }
                } else {
                    current
                }
            }
            if (foundInHistory) found = true
            // كتابات الصفوف: UPDATE موجَّه دائماً — حتى لو
            // غاب العنصر عن الذاكرة (ذاكرة قديمة) فالصف في
            // القاعدة يُحدَّث ويُحتسَب — لكن بتصريح جيل
            // ذري فلا تبدأ استعادة بين الفحص والكتابة.
            var stale = false
            suspend fun rowWrite(block: () -> Int) {
                var rows = 0
                val applied = withContext(Dispatchers.IO) {
                    restoreGate.runIfNotStale(generation) {
                        rows = block()
                    }
                }
                if (!applied) stale = true
                if (rows > 0) found = true
            }
            rowWrite {
                storage.updateMediaItemArtwork(
                    LibraryPersistence.LIST_VIDEOS, itemId, artworkUri
                )
            }
            rowWrite {
                storage.updateMediaItemArtwork(
                    LibraryPersistence.LIST_AUDIOS, itemId, artworkUri
                )
            }
            for (playlistId in containingPlaylistIds) {
                rowWrite {
                    if (storage.updatePlaylistItemArtwork(
                            playlistId, itemId, artworkUri
                        )
                    ) 1 else 0
                }
            }
            rowWrite {
                storage.updateHistoryItemArtwork(itemId, artworkUri)
            }
            rowWrite {
                storage.updateMediaItemArtwork(
                    LibraryPersistence.LIST_DOWNLOADED,
                    itemId,
                    artworkUri
                )
            }
            if (!stale) return found
            // بدأت استعادة أثناء التحديث: ذاكرة ما قبلها
            // التي لمسناها ستبدّلها الاستعادة، والصفوف
            // التي لم تُكتب تُعاد بعدها على المستعاد.
        }
    }

    /**
     * v1.0.18 (521) — غلاف يدوي لمقطع: قراءة الصورة المختارة
     * بسقف 8MiB (`MAX_SIBLING_COVER_BYTES` — حارس الصور
     * العملاقة نفسه)، كتابتها `manual_<id>.jpg` بضلع أقصى
     * 512، وضبط `artworkUri` عبر [updateItemArtwork] (صف
     * واحد — البند A2، فكل اختيار يدوي كان سيكلّف إعادة
     * كتابة جدول كامل قبله). النتيجة على Main عبر `onResult`:
     * true حُفظ، false تعذّر (ملف كبير/تالف/لا يُقرأ).
     * الأولوية بالبناء: الجلب لا يمسّ رابطاً غير فارغ وملفه
     * موجود، فاليدوي يبقى حتى يزيله المستخدم أو المسح الكلي.
     */
    fun setManualArtwork(
        item: MediaItemData,
        context: Context,
        imageUri: Uri,
        onResult: (Boolean) -> Unit
    ) {
        BackgroundTasks.launchDetached {
            val bytes = try {
                context.contentResolver.openInputStream(imageUri)?.use { stream ->
                    readCappedBytes(stream, MAX_SIBLING_COVER_BYTES)
                }
            } catch (_: Exception) {
                null
            }
            if (bytes == null) {
                withContext(Dispatchers.Main) { onResult(false) }
                return@launchDetached
            }
            // الجولة 28 (حزمة D): كتابة ملف الغلاف اليدوي
            // نفسها بجيل البوابة — كتابة أثناء استعادة
            // كان يدهسها ملف النسخ بالاسم نفسه صامتاً
            // (اختيار المستخدم يضيع والرابط لا يتغير
            // فيبدو ناجحاً)، أو تدهس هي المستعاد بلا
            // ترتيب. انتظار الاستعادة ثم كتابة، وإعادة
            // إن بدأت استعادة أثناء الكتابة.
            var uri: String? = null
            while (true) {
                val generation = restoreGate.captureGeneration()
                uri = writeArtworkBytes(
                    context, ArtworkKind.MANUAL, item.id, bytes, 512
                )
                // null = صورة تالفة/غير قابلة للفكّ: فشل
                // يُقال لا إعادة لا نهائية. الإعادة فقط
                // إن بدأت استعادة أثناء كتابة ناجحة.
                if (uri == null || !restoreGate.isStale(generation)) {
                    break
                }
            }
            if (uri == null) {
                withContext(Dispatchers.Main) { onResult(false) }
                return@launchDetached
            }
            updateItemArtwork(item.id, uri)
            withContext(Dispatchers.Main) { onResult(true) }
        }
    }

    /**
     * v1.0.18 (521) — إزالة غلاف يدوي: يُحذف ملف `manual_`
     * ثم يعود الغلاف القديم — ملف `art_` (مضمّن/مجاور) أو
     * `vthumb_` (مصغّر) ما زال على القرص فتعود إليه (الكتابة
     * اليدوية لم تمسّه)؛ وإلا للصوت سلسلة `cacheAudioArtwork`
     * (مجاور ثم "")، وللفيديو "" فيعيد التوليد الكسول عند
     * العرض. لا حذف لأي ملف آخر.
     */
    fun removeManualArtwork(
        item: MediaItemData,
        context: Context,
        onResult: (Boolean) -> Unit
    ) {
        BackgroundTasks.launchDetached {
            // الجولة 28 (حزمة D): حذف الملف اليدوي بجيل
            // البوابة ككتابته — حذف أثناء استعادة كان
            // يعيد ملف النسخ إحياءه بإعادة التسمية فيبقى
            // يتيماً، أو يحذف هو ملفاً مستعاداً للتو
            // فيبقى رابط العنصر المستعاد معلّقاً.
            while (true) {
                val generation = restoreGate.captureGeneration()
                deleteArtworkFile(context, ArtworkKind.MANUAL, item.id)
                val reverted = if (item.mediaType == MediaType.AUDIO) {
                    artworkFileUriIfExists(context, ArtworkKind.EMBEDDED, item.id)
                        ?: cacheAudioArtwork(context, item.id, null, item.mediaUri)
                } else {
                    artworkFileUriIfExists(context, ArtworkKind.VIDEO_THUMB, item.id) ?: ""
                }
                if (restoreGate.isStale(generation)) continue
                updateItemArtwork(item.id, reverted)
                break
            }
            withContext(Dispatchers.Main) { onResult(true) }
        }
    }

    /**
     * v1.0.17 (253/254) — تحديث دفعي لـ `artworkUri`:
     * الخريطة نفسها مطبَّقة على كل مكان يعيش فيه كل عنصر
     * (قائمتا المكتبة + قوائم التشغيل + سجل التشغيل + ملف
     * التنزيلات)، مع حفظ واحد لكل قائمة متغيرة — لا إعادة
     * كتابة جدول كامل لكل عنصر (تمريرة الجلب قد تحمل 500
     * عنصر، والمسح يمسح المكتبة كلها). قراءة/كتابة ملف
     * التنزيلات على IO كما في `updateItemArtwork`؛ تحديثات
     * القوائم على خيط الاستدعاء (Main). يعيد true إن وُجد
     * عنصر واحد على الأقل.
     *
     * v1.0.18 (O1): سجل التشغيل مشمول في الخريطة.
     */
    private suspend fun applyArtworkUpdates(updates: Map<String, String>): Boolean {
        if (updates.isEmpty()) return false
        // الجولة 27 (حزمة D): جلب/مسح الأغلفة كاتبا
        // قوائم كاملة عبر هذه الدالة — خريطة حُسبت قبل
        // استعادة وحُفظت قوائمها بعد معاملتها كانت
        // تدهس المستعاد. بجيل البوابة: انتظار استعادة
        // جارية، وإعادة التطبيق على القوائم الحالية
        // إن بدأت استعادة أثناءه، وغلاف يدوي قائم لا
        // يدهسه مستخرَج أقدم (artworkUpdateApplies).
        while (true) {
            val restoreGeneration =
                restoreGate.captureGeneration()
            var found = false
            fun List<MediaItemData>.updated():
                List<MediaItemData> = map { item ->
                val uri = updates[item.id]
                if (uri != null && artworkUpdateApplies(
                        currentUri = item.artworkUri,
                        updateUri = uri,
                        currentMissing = artworkCacheFileMissing(
                            item.artworkUri
                        )
                    )
                ) {
                    found = true
                    item.copy(artworkUri = uri)
                } else {
                    item
                }
            }
            val newVideos = _allVideos.value.updated()
            if (newVideos != _allVideos.value) {
                _allVideos.value = newVideos
                persistVideos()
            }
            val newAudios = _allAudios.value.updated()
            if (newAudios != _allAudios.value) {
                _allAudios.value = newAudios
                persistAudios()
            }
            val newPlaylists = _playlists.value.map { pl ->
                if (pl.items.any { it.id in updates }) {
                    pl.copy(items = pl.items.updated())
                } else {
                    pl
                }
            }
            if (newPlaylists != _playlists.value) {
                _playlists.value = newPlaylists
                persistPlaylists()
            }
            // v1.0.18 (O1/A2): سجل التشغيل — تحديث صف
            // واحد لكل مدخل متغير لا إعادة كتابة كاملة،
            // وبتصريح بوابة ذري كالمنزّلة أدناه.
            val newHistory = _playbackHistory.value.map { entry ->
                val uri = updates[entry.item.id]
                if (uri != null && artworkUpdateApplies(
                        currentUri = entry.item.artworkUri,
                        updateUri = uri,
                        currentMissing = artworkCacheFileMissing(
                            entry.item.artworkUri
                        )
                    )
                ) {
                    found = true
                    entry.copy(
                        item = entry.item.copy(artworkUri = uri)
                    )
                } else {
                    entry
                }
            }
            if (newHistory != _playbackHistory.value) {
                _playbackHistory.value = newHistory
            }
            var stale = false
            withContext(Dispatchers.IO) {
                val applied = restoreGate.runIfNotStale(
                    restoreGeneration
                ) {
                    storage.updateHistoryArtwork(updates)
                    val savedList = storage.loadDownloadedMedia()
                    val updated = savedList.updated()
                    if (updated != savedList) {
                        storage.saveDownloadedMedia(updated)
                    }
                }
                stale = !applied
            }
            if (!stale) return found
            // استعادة بدأت أثناء التطبيق: الخريطة تُعاد
            // على القوائم المستعادة بعد انتهائها.
        }
    }

    /**
     * v1.0.17 (253) — تمريرة خلفية محدودة يدوية: «جلب
     * الأغلفة المفقودة». صوت ممسوح غلافه مضمّن فقط (بلا
     * معرّف ألبوم) يبقى بالنوتة بعد المسح — المسح لا يفتح
     * الملفات أبداً بالتصميم، فهذه التمريرة تفتحها (ملف
     * واحد لكل عنصر، على IO) لمن يطلبها صراحةً من الإعدادات.
     *
     * - المرشحون: صوت محلي بلا غلاف، أو بملف غلاف مفقود
     *   (§3.1 — أُخلي أو مُسح)، من المكتبة وقوائم التشغيل
     *   والسجل والتنزيلات (v1.0.19، F2 — السجل والتنزيلات
     *   كانا خارج الجلب فلا يُستعاد غلافهما أبداً)، بلا
     *   تكرار، وبحدّ `MAX_MISSING_ARTWORK_FETCH_ITEMS` لكل
     *   تشغيل.
     * - البث مستثناة صراحةً (`isLocal`): لا ملف محلي
     *   يُفتح لها.
     * - السلسلة نفسها `cacheAudioArtwork` (مضمّن ثم
     *   folder.jpg/cover.jpg مجاور)؛ النتائج تُطبَّق دفعة
     *   واحدة عبر `applyArtworkUpdates` (حفظ واحد لكل
     *   قائمة، لا إعادة كتابة لكل عنصر).
     * - لا تشغيل تلقائي أبداً: لا عند المسح ولا عند بدء
     *   التطبيق — زر يدوي في الإعدادات فقط.
     */
    fun fetchMissingArtwork(context: Context) {
        if (_artworkFetchState.value == ArtworkFetchState.Running) return
        // لا جلب أثناء مسح الذاكرة (جولة 25 حزمة E).
        if (_artworkCacheClearing.value) return
        // الجولة 26 (حزمة E): نتيجة مسح سابقة لا تبقى
        // بجانب نتيجة الجلب كأنهما عملية واحدة.
        _artworkCacheClearedCount.value = null
        _artworkCacheClearFailed.value = false
        _artworkFetchState.value = ArtworkFetchState.Running
        // حزمة F: جلب أغلفة مكتبة كبيرة عملية طويلة —
        // خلفية بإشعار تقدم واستئناف بعد موت العملية.
        launchLongTask(
            id = "artwork_fetch",
            title = "جلب الأغلفة المفقودة",
            pending = PendingBackgroundTask(PENDING_ARTWORK_FETCH),
            onExhausted = {
                _artworkFetchState.value = ArtworkFetchState.Failed
            }
        ) { report ->
            try {
                // جولة 27: انتظار استعادة جارية قبل حساب
                // المرشحين (انظر applyArtworkUpdates).
                restoreGate.captureGeneration()
                val byId = mutableMapOf<String, MediaItemData>()
                // v1.0.19 (F2): السجل والتنزيلات مشمولان —
                // غلاف صوتي مُخلى في سجلٍ فقط أو تنزيلٍ فقط
                // كان لا يُستعاد أبداً؛ التكرار بالمعرّف يُدمج.
                val downloaded = storage.loadDownloadedMedia()
                (_allAudios.value + _playlists.value.flatMap { it.items } +
                    _playbackHistory.value.map { it.item } + downloaded)
                    .filter { it.mediaType == MediaType.AUDIO && it.isLocal }
                    .forEach { byId[it.id] = it }
                val candidates = byId.values.filter {
                    it.artworkUri.isBlank() || artworkCacheFileMissing(it.artworkUri)
                }
                val batch = candidates.take(MAX_MISSING_ARTWORK_FETCH_ITEMS)
                val remaining = (candidates.size - batch.size).coerceAtLeast(0)
                val updates = mutableMapOf<String, String>()
                for ((index, item) in batch.withIndex()) {
                    report(index, batch.size)
                    val artUri = try {
                        cacheAudioArtwork(
                            context,
                            item.id,
                            extractImportMetadata(
                                context, Uri.parse(item.mediaUri),
                                includeEmbeddedPicture = true
                            ),
                            item.mediaUri
                        )
                    } catch (_: Exception) {
                        ""
                    }
                    if (artUri.isNotBlank()) updates[item.id] = artUri
                }
                withContext(Dispatchers.Main) {
                    applyArtworkUpdates(updates)
                    _artworkFetchState.value = ArtworkFetchState.Done(
                        fetched = updates.size,
                        examined = batch.size,
                        remaining = remaining
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                // NonCancellable: بلا بها يرمي withContext
                // وتبقى الحالة Running عالقة (جولة 26).
                withContext(NonCancellable + Dispatchers.Main) {
                    _artworkFetchState.value = ArtworkFetchState.Idle
                }
                throw e
            } catch (_: Exception) {
                // جولة 25: فشل يُقال في الإعدادات، لا Idle
                // صامت يوحي أن لا شيء حدث.
                withContext(Dispatchers.Main) {
                    _artworkFetchState.value =
                        ArtworkFetchState.Failed
                }
            }
        }
    }

    /**
     * v1.0.17 (254) — «مسح ذاكرة الغلاف»: يحذف ملفات
     * `<cacheDir>/artwork/` فقط (العدد يُنشر في
     * `artworkCacheClearedCount`)، ويمسح `artworkUri` لكل
     * عنصر كان رابطه ملف ذاكرة لنا — دفعة واحدة عبر
     * `applyArtworkUpdates`. روابط غلاف الألبوم من MediaStore
     * (`content://…/albumart/…`) ليست ملفات ذاكرة فلا تُمس
     * أبداً؛ قوائم التشغيل والسجل والمكتبة نفسها لا تُمس —
     * خطأ VLC «Clear media library» الذي يحذف القوائم أيضاً
     * هو ما يتجنبه هذا الإجراء بالضبط.
     *
     * بعد المسح: مصغّرات الفيديو تُعاد توليدها كسولاً عند
     * العرض (514/A1 + المحفّز المعاد تقييده)، وأغلفة الصوت
     * تعود عبر «جلب الأغلفة المفقودة» (§253) أو إعادة
     * الاستيراد.
     */
    fun clearArtworkCache(context: Context) {
        // v1.0.20 (F3-clear): نقرة ثانية أثناء التشغيل
        // لا تشغّل مسحاً ثانياً — يُطلَق الحارس في
        // `finally` فيُتاح المسح مجدداً بعد انتهائه.
        // لا مسح أثناء جلب الأغلفة (جولة 25 حزمة E).
        if (_artworkFetchState.value ==
            ArtworkFetchState.Running
        ) {
            return
        }
        if (!artworkClearGuard.tryAcquire()) return
        _artworkCacheClearedCount.value = null
        _artworkCacheClearFailed.value = false
        _artworkCacheClearing.value = true
        launchLongTask(
            id = "artwork_clear",
            title = "مسح ذاكرة الأغلفة",
            pending = PendingBackgroundTask(PENDING_ARTWORK_CLEAR),
            onExhausted = {
                artworkClearGuard.release()
                _artworkCacheClearing.value = false
            }
        ) { report ->
            try {
                // جولة 27: انتظار استعادة جارية قبل حذف
                // ملفات الذاكرة وتطبيق خريطة المسح.
                restoreGate.captureGeneration()
                // الجولة 28 (حزمة A): الحذف نفسه يُبلَّغ
                // أثناءه بنسبة من نصفه الأول (0..50)
                // لا بعد انتهائه — موت عملية أثناء
                // حذف آلاف الملفات كان بلا دليل تقدم
                // فيستنفد البدءات. النصف الثاني تحديث
                // المكتبة (50 ثم 100).
                val deleted = clearArtworkCacheFiles(
                    context
                ) { examined, totalFiles ->
                    report(
                        artworkClearDeletePercent(
                            examined, totalFiles
                        ),
                        100
                    )
                }
                report(50, 100)
                // v1.0.18 (O1): عناصر السجل مشمولة في الخريطة —
                // عنصر محذوف من المكتبة لكنه في السجل كان يبقى
                // برابط بالٍ إلى الأبد. الدرز النقي
                // `clearArtworkUpdates` يبني الخريطة لكل الأماكن.
                val savedList = withContext(Dispatchers.IO) { storage.loadDownloadedMedia() }
                val allItems = _allAudios.value + _allVideos.value +
                    _playlists.value.flatMap { it.items } +
                    _playbackHistory.value.map { it.item } +
                    savedList
                val updates = clearArtworkUpdates(allItems)
                withContext(Dispatchers.Main) {
                    applyArtworkUpdates(updates)
                    _artworkCacheClearedCount.value = deleted
                }
                report(100, 100)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) {
                    throw e
                }
                withContext(Dispatchers.Main) {
                    _artworkCacheClearFailed.value = true
                }
            } finally {
                artworkClearGuard.release()
                withContext(NonCancellable + Dispatchers.Main) {
                    _artworkCacheClearing.value = false
                }
            }
        }
    }

    /**
     * الجولة 12 (P0-9) — تصدير نسخ احتياطي واحد إلى ملف
     * يختاره المستخدم (SAF CreateDocument من الإعدادات):
     * إعدادات + قوائم + مكتبة + سجل + أغلفة يدوية. يُقرأ
     * من التخزين الدائم لا من حالة الشاشة، فيشمل قائمة
     * «المنزّلة» كما هي محفوظة. النتيجة ملخص صادق بأعداد
     * ما نُسخ وتنبيه روابط SAF التي لا تنتقل منحتها.
     */
    fun exportBackup(uri: Uri, context: Context) {
        if (_backupBusy.value) return
        // جولة 25 (حزمة E): مهمة خلفية جارية من جلسة/
        // ViewModel سابق — إطلاق ثانٍ كان يُبتلع في dedup
        // مهمة الخلفية فيظن المستخدم أن ملفه الجديد
        // يُصدَّر بينما النتيجة للقديم. يُقال بصدق.
        if (BackgroundTasks.isRunning("backup_export") ||
            BackgroundTasks.isRunning("backup_import")
        ) {
            _backupResultText.value =
                "عملية نسخ احتياطي جارية بالفعل في الخلفية — " +
                    "انتظر اكتمالها ثم حاول مجدداً."
            return
        }
        _backupBusy.value = true
        _backupProgress.value = 0f
        // حزمة F: النسخ الاحتياطي عملية طويلة خلفية
        // بإشعار، ومنحة SAF دائمة إن أتاحها المنتقي
        // ليُستأنف بعد موت العملية على الملف نفسه.
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }
        // جولة 25 (حزمة D): منحة قراءة أيضاً إن أتاحها
        // المنتقي — الكتابة الذرية تحفظ السابق وتقرأ
        // راجعاً للتحقق؛ غيابها لا يمنع التصدير بل
        // يُعلَن «غير مُتحقق منه» بصدق.
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        launchLongTask(
            id = "backup_export",
            title = "تصدير النسخ الاحتياطي",
            pending = PendingBackgroundTask(
                PENDING_BACKUP_EXPORT, listOf(uri.toString())
            ),
            onExhausted = {
                _backupBusy.value = false
                _backupProgress.value = null
                _backupResultText.value =
                    backgroundTaskFailureText(
                        "تصدير النسخ الاحتياطي",
                        BackgroundTasks.MAX_PENDING_ATTEMPTS
                    )
            }
        ) { report ->
            // جولة 25: تقدم حقيقي للإشعار والواجهة معاً.
            fun progress(done: Int) {
                report(done, 100)
                _backupProgress.value = done / 100f
            }
            var destinationOpened = false
            try {
                progress(2)
                // الجولة 27 (حزمة D، باقي 26): تصدير أثناء
                // مسح كان يلقط حالة ممزقة (صوت بعد المسح
                // وفيديو/قوائم قبله، أو غلاف كُنس ملفه
                // بعد جمع رابطه). الآن: انتظار كتّاب
                // المكتبة الخلفيين داخل مهمة التصدير
                // نفسها (خلفية بإشعار كالعادة)، ثم لقطة
                // بمعاملة قراءة واحدة وجيل كتابة ثابت
                // يشمل جمع الأغلفة/الترجمات/الإعدادات —
                // أي كتابة أثناء الجمع تعيد المحاولة،
                // وإن لم تهدأ الكتابة يُقال في الملخص
                // بصدق بدل ادّعاء اتساق.
                lateinit var snapshot:
                    LibraryPersistence.StartupSnapshot
                lateinit var artworkCollected:
                    AppBackup.CollectedFiles
                lateinit var subtitlesCollected:
                    AppBackup.CollectedFiles
                lateinit var collectedSettings:
                    Map<String, Map<String, Any>>
                var exportConsistent = false
                var waitedForWriter = false
                for (attempt in 1..3) {
                    val generationBefore =
                        storage.libraryWriteGeneration()
                    // انتظار محدود: كاتب عالق لا يعلّق
                    // التصدير للأبد — بعده نمضي ونعلن.
                    var waitMs = 0L
                    while (BackgroundTasks.runningTaskIds()
                            .any { isLibraryWriterTask(it) } &&
                        waitMs < EXPORT_WRITER_WAIT_MS
                    ) {
                        waitedForWriter = true
                        delay(250)
                        waitMs += 250
                    }
                    val (snap, stable) =
                        storage.loadConsistentSnapshot()
                    snapshot = snap
                    artworkCollected =
                        AppBackup.collectManualArtworkWithSkipped(
                            context
                        )
                    subtitlesCollected =
                        AppBackup.collectExternalSubtitlesWithSkipped(
                            context
                        )
                    collectedSettings =
                        AppBackup.collectSettings(context)
                    exportConsistent = stable &&
                        storage.libraryWriteGeneration() ==
                        generationBefore &&
                        BackgroundTasks.runningTaskIds()
                            .none { isLibraryWriterTask(it) }
                    if (exportConsistent) break
                }
                val manualArtwork = artworkCollected.files
                val externalSubtitles = subtitlesCollected.files
                progress(15)
                val json = AppBackup.buildJson(
                    audios = snapshot.audios,
                    videos = snapshot.videos,
                    downloaded = snapshot.downloaded,
                    playlists = snapshot.playlists,
                    history = snapshot.history,
                    settings = collectedSettings,
                    manualArtwork = manualArtwork,
                    appVersion = com.example.BuildConfig.VERSION_NAME,
                    exportedAtMs = System.currentTimeMillis(),
                    playCounts = snapshot.playCounts.values.toList(),
                    externalSubtitles = externalSubtitles
                )
                val jsonBytes = json.toByteArray(Charsets.UTF_8)
                // جولة 25: تحقق كامل قبل فتح الوجهة (حزمة E)
                // ثم كتابة ذرية المعنى (حزمة D): تجميع
                // داخلي، حفظ السابق، كتابة، قراءة راجعة
                // ببصمة، واستعادة السابق عند الفشل.
                val verified = AppBackup.parse(json)
                    ?: throw IllegalStateException(
                        "export does not round-trip"
                    )
                progress(25)
                destinationOpened = true
                val exportResult = atomicSafWrite(
                    newBytes = jsonBytes,
                    stagingDir = context.cacheDir,
                    maxPreserveBytes = AppBackup.MAX_BACKUP_BYTES,
                    openInput = {
                        context.contentResolver.openInputStream(uri)
                    },
                    openOutput = {
                        context.contentResolver
                            .openOutputStream(uri, "wt")
                    },
                    deleteTarget = {
                        runCatching {
                            android.provider.DocumentsContract
                                .deleteDocument(
                                    context.contentResolver, uri
                                )
                        }.getOrDefault(false)
                    }
                )
                if (!exportResult.succeeded) {
                    withContext(Dispatchers.Main) {
                        _backupResultText.value = when (
                            exportResult.outcome
                        ) {
                            SafExportOutcome
                                .FAILED_PREVIOUS_RESTORED ->
                                "تعذّر إنشاء ملف النسخ الاحتياطي — " +
                                    "اختر مكاناً آخر وحاول مجدداً. " +
                                    "الملف السابق في المكان نفسه " +
                                    "بقي كما كان، ولم يتغير شيء " +
                                    "في مكتبتك."
                            else ->
                                "تعذّر إنشاء ملف النسخ الاحتياطي، " +
                                    "ولم نتمكن من التأكد أن الملف " +
                                    "السابق في المكان نفسه سليم — " +
                                    "افحصه قبل الاعتماد عليه، " +
                                    "وصدّر نسخة جديدة في مكان آخر. " +
                                    "مكتبتك نفسها لم تتغير."
                        }
                    }
                    return@launchLongTask
                }
                val reportSummary = AppBackup.reportFor(
                    audios = snapshot.audios,
                    videos = snapshot.videos,
                    downloaded = snapshot.downloaded,
                    playlists = snapshot.playlists,
                    manualArtworkCount = manualArtwork.size,
                    // collectSettings يحمل مفاتيح الترجمة
                    // دائماً (بافتراضياتها إن لم تُضبط).
                    subtitleSettings = true,
                    playbackSettings = true,
                    playCountEntries = snapshot.playCounts.size,
                    playCountsIncluded = true,
                    externalSubtitleCount = externalSubtitles.size,
                    // صدق الملخص من المجموع فعلاً لا افتراض.
                    eqOutputProfiles = hasEqOutputProfileSettings(
                        collectedSettings[AppBackup.EQ_PREFS]
                            ?: emptyMap()
                    ),
                    // جولة 23: سجل حالات واتساب المحفوظة
                    // من المجموع فعلاً، وعدد منح مجلداتها
                    // التي لا تنتقل لهاتف آخر.
                    whatsAppSavedStatuses = (
                        collectedSettings[AppBackup.WHATSAPP_PREFS]
                            ?.get(AppBackup.WHATSAPP_SAVED_KEYS_KEY)
                            as? Collection<*>
                        )?.size ?: 0,
                    whatsAppSavedIncluded = true,
                    whatsAppTreeGrants = whatsAppPrefs
                        .getStringSet(KEY_WHATSAPP_TREE_URIS, emptySet())
                        .orEmpty().size
                )
                // جولة 24: ملف فوق حدود الاستعادة يُقال
                // الآن لا عند محاولة الاستعادة بعد أشهر.
                val limitWarning = AppBackup.restoreLimitWarning(
                    jsonBytes = jsonBytes.size.toLong(),
                    audios = snapshot.audios.size,
                    videos = snapshot.videos.size,
                    downloaded = snapshot.downloaded.size,
                    playlists = snapshot.playlists.size,
                    playlistItems = snapshot.playlists
                        .sumOf { it.items.size },
                    manualArtwork = manualArtwork.size,
                    externalSubtitles = externalSubtitles.size,
                    playCounts = snapshot.playCounts.size
                )
                // جولة 25: ما لم يدخل النسخ يُقال بعدده.
                val skippedNote = buildString {
                    // الجولة 27: صدق اتساق اللقطة — انتظار
                    // كاتب يُقال، وعدم استقرار الكتابة
                    // يُقال ولا يُدَّعى نسخ متسق.
                    if (waitedForWriter && exportConsistent) {
                        append(
                            " انتظر التصدير انتهاء عملية" +
                                " مكتبة جارية (مسح/استيراد" +
                                " غالباً) فجاء النسخ من حالة" +
                                " واحدة متسقة."
                        )
                    }
                    if (!exportConsistent) {
                        append(
                            " تنبيه: كانت المكتبة تُكتب" +
                                " أثناء التصدير ولم تهدأ —" +
                                " قد لا تعكس أجزاء هذا النسخ" +
                                " لحظة واحدة، فصدّر نسخة" +
                                " أخرى حين تهدأ العمليات" +
                                " قبل الاعتماد عليه."
                        )
                    }
                    if (artworkCollected.skipped > 0) {
                        append(
                            " تنبيه: ${artworkCollected.skipped}" +
                                " غلاف يدوي لم يدخل النسخ" +
                                " (أكبر من الحد أو غير مقروء)."
                        )
                    }
                    if (subtitlesCollected.skipped > 0) {
                        append(
                            " تنبيه: ${subtitlesCollected.skipped}" +
                                " ترجمة خارجية لم تدخل النسخ" +
                                " (أكبر من الحد أو غير مقروءة)."
                        )
                    }
                    if (verified.skippedEntries > 0) {
                        append(
                            " تنبيه: ${verified.skippedEntries}" +
                                " مدخل في هذا الملف ستتخطاه" +
                                " الاستعادة (روابط/قيم غير صالحة)."
                        )
                    }
                    if (exportResult.outcome ==
                        SafExportOutcome.WRITTEN_UNVERIFIED
                    ) {
                        append(
                            " تنبيه: تعذّرت قراءة الملف راجعاً" +
                                " للتحقق منه عند مزوّد التخزين —" +
                                " جرّب استعادته للتأكد قبل" +
                                " الاعتماد عليه."
                        )
                    }
                }
                progress(100)
                withContext(Dispatchers.Main) {
                    _backupResultText.value =
                        reportSummary.summaryArabic(
                            restored = false
                        ) +
                            " ملفات الوسائط نفسها لا تُنسخ — بياناتها وروابطها فقط،" +
                            " وعلى هاتف جديد أعد مسح الجهاز لربطها." +
                            limitWarning + skippedNote
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                withContext(Dispatchers.Main) {
                    _backupResultText.value =
                        "أُلغي تصدير النسخ الاحتياطي." +
                            if (destinationOpened) {
                                " الملف في المكان المختار غير" +
                                    " مكتمل — لا تعتمد عليه."
                            } else {
                                " لم يُكتب شيء في المكان المختار."
                            }
                }
                throw e
            } catch (_: Exception) {
                withContext(Dispatchers.Main) {
                    _backupResultText.value =
                        "تعذّر إنشاء ملف النسخ الاحتياطي — اختر مكاناً آخر وحاول مجدداً. لم يتغير شيء في مكتبتك." +
                            if (destinationOpened) {
                                " لكن الملف في المكان المختار" +
                                    " قد يكون ناقصاً واستبدل ما" +
                                    " كان فيه — لا تعتمد عليه."
                            } else {
                                ""
                            }
                }
            } finally {
                // الجولة 26: NonCancellable كما في
                // الاستعادة — إلغاء التصدير لا يعلّق
                // _backupBusy فيُرفض كل نسخ لاحق صامتاً.
                // الجولة 28: تجهيز لم يلتزم يُرمى فوراً
                // (مؤقتات وسجلّ)؛ ملتزم لم يُنهَ يُنهى —
                // discardStagedRestore يميّز بنفسه.
                runCatching {
                    AppBackup.discardStagedRestore(context)
                }
                withContext(NonCancellable + Dispatchers.Main) {
                    _backupBusy.value = false
                    _backupProgress.value = null
                }
            }
        }
    }

    /**
     * الجولة 12 (P0-9) — استعادة نسخ احتياطي: يُقرأ الملف
     * بسقف حجم ويُتحقق منه كاملاً أولاً؛ ملف غريب/تالف =
     * رفض بلا لمس أي بيانات. الاستعادة تستبدل المكتبة
     * والقوائم والسجل والإعدادات بما في النسخ (أكّدها
     * المستخدم في حوار الإعدادات)، وتكتب الأغلفة اليدوية
     * وتعيد توجيه روابطها لمجلد هذا الجهاز، ثم تحدّث
     * حالة الواجهة فوراً. روابط SAF تبقى كما هي وتُعَدّ
     * في الملخص — منحتها لا تنتقل ولا تُحذف صامتاً.
     */
    fun importBackup(uri: Uri, context: Context) {
        if (_backupBusy.value) return
        // كالتصدير: مهمة جارية من جلسة سابقة تُقال ولا
        // تُبتلع في dedup (جولة 25 حزمة E).
        if (BackgroundTasks.isRunning("backup_export") ||
            BackgroundTasks.isRunning("backup_import")
        ) {
            _backupResultText.value =
                "عملية نسخ احتياطي جارية بالفعل في الخلفية — " +
                    "انتظر اكتمالها ثم حاول مجدداً."
            return
        }
        // الجولة 26 (حزمة D): البوابة تُفتح قبل اللقطة —
        // جيلها يرتفع الآن فيصير عمل أي مسح/استيراد سابق
        // بالياً يعيد نفسه بعد الاستعادة بدل الكتابة
        // فوقها، ومن يبدأ أثناءها ينتظر داخل مهمته.
        if (!restoreGate.beginRestore()) {
            _backupResultText.value =
                "عملية نسخ احتياطي جارية بالفعل في الخلفية — " +
                    "انتظر اكتمالها ثم حاول مجدداً."
            return
        }
        _backupBusy.value = true
        // الجولة 25 (حزمة C): لقطة ما كان موجوداً لحظة
        // بدء الاستعادة — ما يصل بعدها (تنزيل يكمل
        // أثناءها) يُحفظ ولا تمحوه الاستعادة (انظر
        // AppBackup.mergeArrivalsDuringRestore).
        val snapshotIds = (_allAudios.value + _allVideos.value)
            .mapTo(HashSet()) { it.id }
        _backupProgress.value = 0f
        // جولة 25: إكمال تنزيل أثناء الاستعادة يُصفّ
        // وينفَّذ بعدها (انظر DownloadFinalizationGate).
        downloadFinalizationGate.beginRestore()
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        launchLongTask(
            id = "backup_import",
            title = "استعادة النسخ الاحتياطي",
            pending = PendingBackgroundTask(
                PENDING_BACKUP_IMPORT, listOf(uri.toString())
            ),
            onExhausted = {
                // الجولة 26 (عيب كونان): البوابتان فُتحتا
                // قبل الإطلاق — تصريفهما هنا وإلا علقتا
                // وعلّقتا التنزيل والمسح/الاستيراد معهما.
                _backupBusy.value = false
                _backupProgress.value = null
                downloadFinalizationGate.endRestore()
                    .forEach { pendingDownload ->
                        finalizeCompletedDownload(
                            pendingDownload.downloadId,
                            pendingDownload.fileName,
                            pendingDownload.mediaType,
                            pendingDownload.savedUri,
                            pendingDownload.announce
                        )
                    }
                restoreGate.endRestore()
                _backupResultText.value =
                    backgroundTaskFailureText(
                        "استعادة النسخ الاحتياطي",
                        BackgroundTasks.MAX_PENDING_ATTEMPTS
                    )
            }
        ) { report ->
            fun progress(done: Int) {
                report(done, 100)
                _backupProgress.value = done / 100f
            }
            // جولة 25: مرحلة الفشل تحدد صدق الرسالة —
            // فشل بعد بدء الكتابة ليس «تعذّرت القراءة»
            // ولا «لم يتغير شيء».
            var restoreWritesStarted = false
            // الجولة 28: الالتزام هو الحدّ الصادق لرسائل
            // الفشل — قبله التجهيز مؤقتات فقط فلا شيء
            // تغيّر فعلاً، وبعده الإنهاء يُكمل ولو ماتت
            // العملية (سجلّ الاستعادة).
            var restoreCommitted = false
            // الجولة 29: تعليم السجلّ ملتزماً قد يفشل رغم
            // التزام المعاملة — عندها الإنهاء فوراً هنا
            // والرسائل لا تدّعي إكمالاً عند الإقلاع.
            var restoreJournalMarked = false
            var settingsCommitted = true
            try {
                progress(5)
                val input = context.contentResolver.openInputStream(uri)
                    ?: throw IllegalStateException("no input stream")
                val bytes = input.use {
                    readCappedBytes(it, AppBackup.MAX_BACKUP_BYTES)
                }
                if (bytes == null) {
                    withContext(Dispatchers.Main) {
                        _backupResultText.value =
                            "تعذّرت قراءة ملف النسخ الاحتياطي أو تجاوز " +
                                "حجمه حد الاستعادة " +
                                "(${AppBackup.MAX_BACKUP_BYTES / (1024 * 1024)} " +
                                "ميغابايت) — لم يتغير شيء في مكتبتك."
                    }
                    return@launchLongTask
                }
                val parsed = AppBackup.parse(bytes.toString(Charsets.UTF_8))
                if (parsed == null) {
                    withContext(Dispatchers.Main) {
                        _backupResultText.value =
                            "هذا الملف ليس نسخاً احتياطياً صالحاً لمشغل AW — لم يتغير شيء في مكتبتك."
                    }
                    return@launchLongTask
                }
                progress(30)
                restoreWritesStarted = true
                // الجولة 28 (حزمة D): الأغلفة والترجمات
                // والإعدادات تُجهَّز في سجلّ الاستعادة
                // (مؤقتات متزامنة بلا إعادة تسمية) قبل
                // معاملة المكتبة، وتُنهى بعد التزامها —
                // موت العملية قبل الالتزام يرمي التجهيز
                // عند الإقلاع فتبقى الحالة القديمة
                // كاملة، وبعده يكمله الإقلاع. إعادة
                // توجيه الروابط بصدق كما هي (جولة 21):
                // رابط ترجمة بلا ملف مجهّز يُمسح ويُعدّ
                // بدل رابط ميت.
                val staged = AppBackup.stageRestore(
                    context,
                    parsed.manualArtwork,
                    parsed.externalSubtitles,
                    parsed.settings
                )
                val stagedSubtitles = staged.subtitleNames
                val cacheDirPath = artworkDir(context).absolutePath
                val manualDirPath = manualArtworkDir(context).absolutePath
                val subtitleDirPath =
                    externalSubtitleDir(context).absolutePath
                var droppedManual = 0
                var droppedSubtitles = 0
                fun rewrite(items: List<MediaItemData>) =
                    items.map { item ->
                        val result = AppBackup.rewriteItemForRestore(
                            item = item,
                            artworkCacheDirPath = cacheDirPath,
                            manualArtworkDirPath = manualDirPath,
                            subtitleDirPath = subtitleDirPath,
                            // الجولة 33 (حزمة D، صيد
                            // أخطاء): المتاح هو ما جُهّز
                            // فعلاً لا ما في النسخ — غلاف
                            // فشل تجهيزه (قرص ممتلئ) كان
                            // يُعاد توجيه رابطه لملف غائب
                            // أو غلاف قديم بالاسم نفسه
                            // بلا عدّ إسقاط، كالترجمات
                            // المجهّزة تماماً.
                            availableManualArtwork =
                                staged.artworkNames,
                            availableSubtitles = stagedSubtitles
                        )
                        if (result.droppedManualArtwork) droppedManual++
                        if (result.droppedSubtitle) droppedSubtitles++
                        result.item
                    }
                val audios = rewrite(parsed.audios)
                val videos = rewrite(parsed.videos)
                val downloaded = rewrite(parsed.downloaded)
                val playlists = parsed.playlists.map { playlist ->
                    playlist.copy(items = rewrite(playlist.items))
                }
                val history = parsed.history.map { entry ->
                    entry.copy(item = rewrite(listOf(entry.item)).first())
                }
                progress(60)
                // الجولة 27 (حزمة D): كتابة الاستعادة
                // كلها بمعاملة Room واحدة متزامنة — موت
                // العملية أو فشل منتصفها لا يترك مكتبة
                // ممزقة بين مستعاد وقديم (قبلها: خمس
                // كتابات متتابعة). الجولة 20: عدّادات
                // التشغيل تُستبدل إن حملها النسخ؛ نسخ
                // قديم بلا بها يترك عدّادات الجهاز كما
                // هي (يقولها الملخص).
                storage.replaceLibraryForRestore(
                    audios = audios,
                    videos = videos,
                    downloaded = downloaded,
                    playlists = playlists,
                    history = history,
                    playCounts = if (parsed.hasPlayCounts) {
                        parsed.playCounts
                    } else {
                        null
                    }
                )
                // الجولة 28: تعليم السجلّ ملتزماً فور
                // التزام المعاملة ثم الإنهاء (إعادة
                // تسمية الملفات + الإعدادات) — موت بين
                // التعليم والإنهاء يكمله الإقلاع.
                restoreCommitted = true
                restoreJournalMarked =
                    AppBackup.markRestoreCommitted(context)
                // فشل التعليم لا يؤجل شيئاً للإقلاع (السجلّ
                // «staged» يُرمى هناك): الإنهاء فوراً في
                // العملية نفسها، ويُقال في الملخص أدناه.
                val finished =
                    AppBackup.finishStagedRestore(context)
                val writtenArtwork = finished.artworkWritten
                val writtenSubtitles = finished.subtitleNames
                progress(80)
                settingsCommitted = finished.settingsCommitted
                val report = AppBackup.reportFor(
                    audios = audios,
                    videos = videos,
                    downloaded = downloaded,
                    playlists = playlists,
                    manualArtworkCount = writtenArtwork,
                    skippedEntries = parsed.skippedEntries,
                    subtitleSettings = parsed.hasSubtitleSettings,
                    playbackSettings = parsed.hasPlaybackSettings,
                    playCountEntries = parsed.playCounts.size,
                    playCountsIncluded = parsed.hasPlayCounts,
                    externalSubtitleCount = writtenSubtitles.size,
                    eqOutputProfiles = parsed.hasEqOutputProfiles,
                    whatsAppSavedStatuses =
                        parsed.whatsAppSavedKeys.size,
                    whatsAppSavedIncluded =
                        parsed.hasWhatsAppSavedKeys
                )
                withContext(Dispatchers.Main) {
                    // حالة الواجهة كما بعد إقلاع جديد تماماً،
                    // مع حفظ ما وصل أثناء الاستعادة (تنزيل
                    // اكتمل بين كتابة التخزين وهذه اللحظة
                    // كان يُمحى صامتاً — جولة 25 حزمة C).
                    val arrivalMerge =
                        AppBackup.mergeArrivalsDuringRestore(
                            snapshotIds = snapshotIds,
                            currentAudios = _allAudios.value,
                            currentVideos = _allVideos.value,
                            restoredAudios = audios,
                            restoredVideos = videos,
                            restoredDownloaded = downloaded
                        )
                    _allVideos.value = arrivalMerge.videos
                    _allAudios.value = arrivalMerge.audios
                    _playbackHistory.value = history
                    if (parsed.hasPlayCounts) {
                        _playCounts.value = parsed.playCounts
                            .associateBy {
                                playCountKey(it.mediaType, it.itemId)
                            }
                    }
                    // جولة 24: كما بعد إقلاع جديد — أسماء
                    // المدمجتين مصححة، «التحميلات» مدمجة
                    // بالمنزّلة، ونقطة الاستئناف الأحدث
                    // من التفضيلات (cp_*) إن وُجدت لمقطع
                    // ما زال في القائمة.
                    _playlists.value =
                        AppBackup.ensureBuiltinPlaylistsForRestore(
                            playlists, arrivalMerge.downloaded
                        ).map { playlist ->
                            val saved = loadSavedCheckpoint(
                                playlist.id
                            )?.takeIf { cp ->
                                playlist.items.any {
                                    it.id == cp.trackId
                                } && cp.positionMs >= 0L
                            }
                            if (saved != null) {
                                playlist.copy(checkpoint = saved)
                            } else {
                                playlist
                            }
                        }
                    // جولة 25: الواصل أثناء الاستعادة أُعيد
                    // حفظه فوق كتابة الاستعادة نفسها —
                    // حفظه المؤجل الأصلي أُلغي بكتابتها
                    // المتزامنة أو قد يكتب فوقها، فالحالة
                    // المدموجة هي آخر كتابة دائماً (جيل
                    // الحفظ المؤجل الأحدث يغلب أي معلّق).
                    if (arrivalMerge.preservedCount > 0) {
                        persistVideos()
                        persistAudios()
                        persistPlaylists()
                        storage.saveDownloadedMedia(
                            arrivalMerge.downloaded
                        )
                    }
                    _videoSort.value = LibrarySort.fromName(
                        prefs.getString(KEY_VIDEO_SORT, null)
                    )
                    _audioSort.value = LibrarySort.fromName(
                        prefs.getString(KEY_AUDIO_SORT, null)
                    )
                    // الجولة 16 (49): اتجاه الفرز يُستعاد
                    // مع خياره (غيابه = الطبيعي).
                    _videoSortAscending.value =
                        if (prefs.contains(KEY_VIDEO_SORT_ASCENDING)) {
                            prefs.getBoolean(
                                KEY_VIDEO_SORT_ASCENDING, true
                            )
                        } else {
                            librarySortNaturalAscending(_videoSort.value)
                        }
                    _audioSortAscending.value =
                        if (prefs.contains(KEY_AUDIO_SORT_ASCENDING)) {
                            prefs.getBoolean(
                                KEY_AUDIO_SORT_ASCENDING, true
                            )
                        } else {
                            librarySortNaturalAscending(_audioSort.value)
                        }
                    _exclusions.value =
                        prefs.getStringSet(KEY_LIBRARY_EXCLUSIONS, null)?.toSet()
                            ?: emptySet()
                    _personOverrides.value = decodePersonOverrides(
                        prefs.getStringSet(KEY_PERSON_OVERRIDES, null)?.toSet()
                            ?: emptySet()
                    )
                    // الجولة 13: قرارات ألبومات الصوت
                    // تُستعاد مع الإعدادات؛ البصمات نفسها
                    // ليست في النسخ أصلاً (محلية فقط).
                    _speakerAlbumState.value = decodeSpeakerAlbumState(
                        prefs.getStringSet(KEY_SPEAKER_ALBUM_STATE, null)
                            ?.toSet() ?: emptySet()
                    )
                    _coverHashes.value =
                        (prefs.getStringSet(KEY_COVER_HASHES, null) ?: emptySet())
                            .mapNotNull { line ->
                                val parts = line.split('\t', limit = 2)
                                val hash = parts.getOrNull(1)?.toLongOrNull()
                                if (parts.size == 2 && hash != null && hash != 0L) {
                                    parts[0] to hash
                                } else {
                                    null
                                }
                            }.toMap()
                    playback.equalizerManager?.reloadFromPrefs()
                    // الجولة 19: إعدادات الترجمة المستعادة
                    // تدخل الحالة الجارية فوراً كالمعادل،
                    // فلا تدهسها قيم الذاكرة القديمة.
                    playback.reloadSubtitleSettingsFromPrefs(context)
                    // جولة 23: سجل حالات واتساب المحفوظة
                    // المستعاد (دمج اتحاد) يدخل الحالة
                    // الجارية فوراً فتظهر علامة «محفوظة»
                    // بلا إعادة تشغيل.
                    _whatsAppSavedKeys.value = whatsAppPrefs
                        .getStringSet(KEY_WHATSAPP_SAVED_KEYS, emptySet())
                        .orEmpty().toSet()
                    val artworkNote = buildString {
                        if (arrivalMerge.preservedCount > 0) {
                            append(
                                " حُفظ ${arrivalMerge.preservedCount}" +
                                    " عنصر وصل أثناء الاستعادة" +
                                    " (تنزيل اكتمل غالباً) فلم" +
                                    " تمحه الاستعادة."
                            )
                        }
                        if (writtenArtwork < parsed.manualArtwork.size) {
                            append(
                                " تعذّرت كتابة " +
                                    "${parsed.manualArtwork.size - writtenArtwork}" +
                                    " غلاف يدوي."
                            )
                        }
                        if (writtenSubtitles.size <
                            parsed.externalSubtitles.size
                        ) {
                            append(
                                " تعذّرت كتابة " +
                                    "${parsed.externalSubtitles.size - writtenSubtitles.size}" +
                                    " ترجمة خارجية."
                            )
                        }
                        if (droppedManual > 0) {
                            append(
                                " $droppedManual غلاف يدوي بلا ملف" +
                                    " في النسخ فأُزيل رابطه."
                            )
                        }
                        if (droppedSubtitles > 0) {
                            append(
                                " $droppedSubtitles ترجمة خارجية بلا" +
                                    " ملف في النسخ فأُزيل رابطها."
                            )
                        }
                        if (!settingsCommitted) {
                            append(
                                " تنبيه: تعذّر حفظ بعض" +
                                    " الإعدادات المستعادة على" +
                                    " هذا الجهاز."
                            )
                        }
                        if (!restoreJournalMarked) {
                            append(
                                " تنبيه: تعذّر تعليم سجل" +
                                    " الاستعادة ملتزماً،" +
                                    " فأُنهيت الأغلفة" +
                                    " والترجمات والإعدادات" +
                                    " فوراً في هذه الجلسة" +
                                    " بدل الاعتماد على" +
                                    " إكمالها عند إعادة فتح" +
                                    " التطبيق."
                            )
                        }
                        if (!finished.journalCleared) {
                            append(
                                " تنبيه: بقي سجل الاستعادة" +
                                    " على الجهاز، فقد تُعاد" +
                                    " إعداداتها عند إعادة فتح" +
                                    " التطبيق."
                            )
                        }
                    }
                    progress(100)
                    _backupResultText.value =
                        report.summaryArabic(restored = true) + artworkNote
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                withContext(Dispatchers.Main) {
                    _backupResultText.value =
                        if (restoreCommitted &&
                            !restoreJournalMarked
                        ) {
                            "أُلغيت الاستعادة بعد اعتماد" +
                                " مكتبتها، لكن تعذّر تعليم" +
                                " سجلها ملتزماً فقد لا" +
                                " يكتمل إنهاء الأغلفة" +
                                " والترجمات والإعدادات عند" +
                                " إعادة فتح التطبيق —" +
                                " تحقق منها وأعد الاستعادة" +
                                " إن نقص شيء."
                        } else if (restoreCommitted) {
                            "أُلغيت الاستعادة بعد اعتمادها —" +
                                " مكتبتك مستعادة وإنهاؤها" +
                                " يكتمل تلقائياً. تحقق من" +
                                " مكتبتك وإعداداتك."
                        } else {
                            "أُلغيت الاستعادة — لم يتغير شيء" +
                                " في مكتبتك."
                        }
                }
                throw e
            } catch (_: Exception) {
                withContext(Dispatchers.Main) {
                    _backupResultText.value =
                        if (restoreCommitted &&
                            !restoreJournalMarked
                        ) {
                            "توقفت الاستعادة بعد اعتماد" +
                                " مكتبتها، لكن تعذّر تعليم" +
                                " سجلها ملتزماً فقد لا" +
                                " يكتمل إنهاء الأغلفة" +
                                " والترجمات والإعدادات عند" +
                                " إعادة فتح التطبيق —" +
                                " تحقق منها وأعد الاستعادة" +
                                " إن نقص شيء."
                        } else if (restoreCommitted) {
                            "توقفت الاستعادة بعد اعتمادها —" +
                                " مكتبتك مستعادة وإنهاؤها" +
                                " يكتمل تلقائياً عند إعادة" +
                                " فتح التطبيق. تحقق من" +
                                " مكتبتك وإعداداتك."
                        } else if (restoreWritesStarted) {
                            // جولة 28: فشل قبل الالتزام —
                            // التجهيز مؤقتات تُرمى فلا شيء
                            // تغيّر فعلاً، ويُقال ذلك بصدق
                            // بدل «قد تكون تغيرت جزئياً».
                            "توقفت الاستعادة قبل اعتمادها —" +
                                " لم يتغير شيء في مكتبتك" +
                                " وإعداداتك. حاول مجدداً."
                        } else {
                            "تعذّرت قراءة ملف النسخ الاحتياطي — تأكد من الملف وحاول مجدداً. لم يتغير شيء في مكتبتك."
                        }
                }
            } finally {
                // الجولة 26: NonCancellable — إلغاء المهمة
                // كان يجعل withContext في finally يرمي
                // فتبقى البوابتان مغلقتين و_backupBusy
                // عالقاً للأبد؛ التنظيف يجب أن يحدث دائماً.
                withContext(NonCancellable + Dispatchers.Main) {
                    _backupBusy.value = false
                    _backupProgress.value = null
                    // تنزيلات اكتملت أثناء الاستعادة تدخل
                    // الآن فوق المكتبة المستعادة.
                    downloadFinalizationGate.endRestore()
                        .forEach { pending ->
                            finalizeCompletedDownload(
                                pending.downloadId,
                                pending.fileName,
                                pending.mediaType,
                                pending.savedUri,
                                pending.announce
                            )
                        }
                    // الجولة 26: إيقاظ مسح/استيراد انتظر
                    // الاستعادة — يعمل الآن على الحالة
                    // المستعادة لا على ما قبلها.
                    restoreGate.endRestore()
                }
            }
        }
    }

    fun importLocalMedia(
        uri: Uri,
        context: Context,
        isVideo: Boolean,
        autoPlay: Boolean = true
    ) {
        try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: Exception) {
        }

        var fileName = "ملف محلي"
        try {
            val cursor = context.contentResolver.query(uri, null, null, null, null)
            cursor?.use {
                if (it.moveToFirst()) {
                    val nameIndex = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIndex != -1) {
                        fileName = it.getString(nameIndex) ?: "ملف محلي"
                    }
                }
            }
        } catch (_: Exception) {
            fileName = uri.lastPathSegment ?: "ملف محلي"
        }

        // البند 83: البيانات الوصفية تُقرأ خارج الخيط الرئيسي —
        // الاستخراج قد يقرأ من التخزين، فلا يصح على خيط الاستدعاء.
        // حزمة F: الاستيراد خلفي بإشعار واستئناف بعد موت
        // العملية (بلا تشغيل مفاجئ عند الاستئناف).
        launchLongTask(
            id = "import_local_${uri.toString().hashCode()}",
            title = "استيراد ملف",
            pending = PendingBackgroundTask(
                PENDING_IMPORT_LOCAL,
                listOf(uri.toString(), if (isVideo) "video" else "audio")
            )
        ) { report ->
            // الجولة 26 (حزمة D): بوابة الاستعادة —
            // استيراد يبدأ أثناء استعادة ينتظرها داخل
            // مهمته، واستعادة تبدأ أثناءه تجعله يعيد
            // الاستيراد بعدها بدل الكتابة فوقها؛
            // والتشغيل التلقائي يُكبح بعد أي انتظار
            // فلا يبدأ صوت مفاجئ بعد دقائق.
            var waitedForRestore = false
            while (true) {
                if (restoreGate.isRestoring()) {
                    waitedForRestore = true
                }
                val restoreGeneration =
                    restoreGate.captureGeneration()
                // v1.0.20 (L1): رابط MediaStore المحلول للملف
                // نفسه (استعلام DATA بالمسار) — ليمطابَق عنصر
                // ممسوح أصلاً برابط content://media برابط SAF
                // المنتقي؛ null إن لم يُحلّ فيبقى سلوك F1.
                val mediaStoreUri = extractMediaPath(uri.toString())
                    ?.let { findMediaStoreUriForPath(context, it) }
                // v1.0.19 (F1): البحث عن نسخة موجودة أولاً — على
                // Main (القوائم هناك) قبل أي كتابة؛ الرابط معروف
                // قبل الاستخراج، فلا حاجة لانتظاره.
                val existing = withContext(Dispatchers.Main) {
                    findSingleFileReimportTarget(
                        _allAudios.value + _allVideos.value, uri.toString(),
                        resolvedMediaStoreUri = mediaStoreUri,
                        mediaType = if (isVideo) {
                            MediaType.VIDEO
                        } else {
                            MediaType.AUDIO
                        }
                    )
                }
                val metadata = extractImportMetadata(
                    context, uri, includeEmbeddedPicture = true
                )
                val (title, desc, durationMs) = applyImportMetadata(fileName, metadata, isVideo)
                // v1.0.16 (P2 الشريحة 2): المعرّف أولاً، فالصورة
                // المضمّنة تُكتب باسمه في ذاكرة الغلاف (صوت فقط —
                // الفيديو يغطيه المصغّر الكسول/الحماسي أدناه).
                // v1.0.17 (517/A4 + 255): السلسلة كاملة في
                // `cacheAudioArtwork` — مضمّن، ثم folder.jpg /
                // cover.jpg مجاور، ثم "".
                // v1.0.19 (F1): معرّف موجود يُعاد استخدامه (لا
                // UUID جديد) — فيبقى الغلاف اليدوي ومراجع السجل
                // وقوائم التشغيل؛ والجديد وحده يأخذ UUID.
                val itemId = existing?.id ?: UUID.randomUUID().toString()
                // الغلاف: فيديو يحتفظ بمصغّره (إعادة الوسم لا
                // تغيّر الإطارات)؛ وصوت بغلاف يدوي يحتفظ به بلا
                // إعادة حساب؛ وإلا تُعاد السلسلة بالمعرّف نفسه
                // (فالصورة المضمّنة بعد إعادة الوسم تُحدَّث)، وإن
                // عادت فارغة حُذف ملف `art_` القديم البالي (كان
                // صورة الوسم القديم) فلا يبقى ملف يتيم باسم معرّف
                // حي. رابط غير ذاكرة (غلاف ألبوم MediaStore) لا
                // يصل هنا أصلاً — عنصر ممسوح لا يطابقه استيراد
                // ملف (روابطه `content://media` بلا مسار).
                val artworkUri = if (isVideo) {
                    existing?.artworkUri ?: ""
                } else if (existing != null && isManualArtworkUri(existing.artworkUri)) {
                    existing.artworkUri
                } else {
                    val fresh = cacheAudioArtwork(context, itemId, metadata, uri.toString())
                    if (fresh.isBlank() && existing != null &&
                        isArtworkCacheFileUri(existing.artworkUri) &&
                        !isManualArtworkUri(existing.artworkUri)
                    ) {
                        deleteArtworkFile(context, ArtworkKind.EMBEDDED, existing.id)
                    }
                    fresh
                }
                // v1.0.19 (528): الفنان من الوسوم (صوت فقط)،
                // ووقت الإضافة الآن (أول ظهور لهذا العنصر).
                val artist = if (isVideo) "" else metadata?.artist?.trim().orEmpty()
                // v1.0.20 (557): الألبوم ورقم المقطع والقرص من
                // الوسوم (صوت فقط)؛ الفيديو بلا ألبوم ولا أرقام.
                val album = if (isVideo) "" else metadata?.album?.trim().orEmpty()
                val trackNumber = if (isVideo) 0 else metadata?.trackNumber ?: 0
                val discNumber = if (isVideo) 0 else metadata?.discNumber ?: 0
                val incoming = MediaItemData(
                    id = itemId,
                    title = title,
                    artistOrDesc = desc,
                    artist = artist,
                    addedAtMs = System.currentTimeMillis(),
                    album = album,
                    trackNumber = trackNumber,
                    discNumber = discNumber,
                    mediaUri = uri.toString(),
                    artworkUri = artworkUri,
                    durationMs = durationMs,
                    mediaType = if (isVideo) MediaType.VIDEO else MediaType.AUDIO,
                    category = "ملفات الجهاز",
                    isLocal = true
                )
                // v1.0.19 (F1): موجود → دمج في عنصره (المعرّف
                // ووقت الإضافة والمفضلة محفوظة)؛ جديد → كما كان.
                val newItem = if (existing != null) {
                    reimportedItem(existing, incoming, artworkUri)
                } else {
                    incoming
                }

                // الجولة 28 (حزمة A): مرحلتا الاستيراد
                // (استخراج وغلاف، ثم كتابة) تُبلَّغان —
                // كانت المهمة المعلقة بلا أي إبلاغ.
                report(1, 2)
                val importWritten = withContext(Dispatchers.Main) {
                    if (restoreGate.isStale(restoreGeneration)) {
                        // الجولة 26: استعادة بدأت أثناء
                        // الاستيراد — العنصر الموجود/الدمج
                        // محسوبان على ما قبلها؛ لا كتابة،
                        // والحلقة تعيد الاستيراد بعدها.
                        false
                    } else {
                        if (newItem.mediaType == MediaType.VIDEO) {
                            // إعادة الاستيراد تستبدل في موضعها (لا
                            // تُقدَّم) — ترتيب الإدخال (الافتراضي) يبقى.
                            if (existing != null) {
                                _allVideos.value = _allVideos.value.map {
                                    if (it.id == existing.id) newItem else it
                                }
                            } else {
                                _allVideos.value = listOf(newItem) + _allVideos.value
                            }
                            persistVideos()
                            if (autoPlay && !waitedForRestore) playVideo(newItem)
                        } else {
                            if (existing != null) {
                                _allAudios.value = _allAudios.value.map {
                                    if (it.id == existing.id) newItem else it
                                }
                            } else {
                                _allAudios.value = listOf(newItem) + _allAudios.value
                            }
                            persistAudios()
                            if (autoPlay && !waitedForRestore) playAudio(newItem)
                        }
                        true
                    }
                }
                if (!importWritten) {
                    waitedForRestore = true
                    continue
                }
                report(2, 2)
                // v1.0.16: فيديو واحد مستورد يُولَّد مصغّره حماسياً
                // فور إضافته إلى القائمة (لا انتظار لأول عرض).
                if (newItem.mediaType == MediaType.VIDEO) ensureVideoThumbnail(newItem)
                break
            }
        }
    }

    /**
     * يمسح مجلداً مستورداً بشكل متكرّر (البند 81) ويقبل الصيغ الجديدة (البند 82).
     * المنطق النقي (التنقّل والتصنيف والحدود) في FolderScan.kt ليسهل اختباره؛
     * هنا فقط محوّل SAF النحيف: يقرأ أبناء كل مجلد عبر ContentResolver.
     * السلوك المحفوظ من النسخة القديمة: اسم المجلد من آخر مقطع، ترتيب
     * النتائج بالعنوان، ومعرّف العنصر `tree_<hash>` نفسه.
     */
    /**
     * مسح مجلد SAF: (الاسم، العناصر، هل اكتمل المسح).
     * الجولة 24 (حزمة D): الاكتمال صريح — استثناء في
     * المنتصف كان يعيد قائمة جزئية كأنها كاملة فتستبدل
     * المزامنة قائمة التشغيل بها وتحذف بقية مقاطعها.
     * التقدم يُبلَّغ، والإلغاء يوقف المسح فوراً.
     */
    private suspend fun scanTreeFolderItems(
        treeUri: Uri,
        context: Context,
        report: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): Triple<String, List<MediaItemData>, Boolean> {
        val docId = DocumentsContract.getTreeDocumentId(treeUri)
        val items = mutableListOf<MediaItemData>()
        var folderName = "مجلد الهاتف"
        var complete = true
        val job = currentCoroutineContext()[Job]

        try {
            val docs = collectFolderMediaDocs(
                docId,
                // v1.0.18 (527): المجلدات الفرعية المستبعَدة
                // تُتخطّى (معرّف المستند مسار نسبي بعد `primary:`)؛
                // الجذر نفسه لا يُفحَص — الاستيراد الصريح تجاوز.
                isExcludedDir = { childDocId ->
                    isExcludedFolder(relativePathFromDocId(childDocId), _exclusions.value)
                },
                // جولة 25 (أداء): تقرير التقدم مخنّق —
                // كان كل ملف يحدّث حالة المهمة وإشعارها
                // (5000 تحديث لمجلد كبير بلا فائدة بصرية).
                onProgress = { found ->
                    if (found % 32 == 0) report(found, 0)
                },
                shouldStop = { job?.isActive == false },
                // جولة 25: فشل مجلد فرعي = مسح جزئي
                // صريح، فلا تستبدل المزامنة القائمة
                // بناقصة (كان يُبتلع كمجلد فارغ).
                onFolderFailure = { complete = false },
                // جولة 29 (حزمة D): قصّ عمق/عدد كفشل
                // مجلد — مسح جزئي لا يستبدل القائمة.
                onTruncated = { complete = false }
            ) { parentDocId ->
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
                val entries = mutableListOf<FolderDocEntry>()
                val cursor = context.contentResolver.query(
                    childrenUri,
                    arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_MIME_TYPE
                    ),
                    null,
                    null,
                    null
                )
                // جولة 25: مؤشر فارغ من المزوّد فشل
                // قراءة لا مجلد فارغ — كان يبدو مسحاً
                // كاملاً فارغاً فيمسح قائمة المجلد.
                ?: throw IllegalStateException(
                    "folder query returned no cursor"
                )
                cursor.use { cursor ->
                    val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    // البند 2166: غياب عمود الاسم/النوع
                    // كغياب المعرّف — فشل قراءة معلن
                    // (مسح جزئي) لا مسح كامل فارغ يفرّغ
                    // قائمة المجلد عند المزامنة.
                    requireFolderDocColumns(
                        idCol, nameCol, mimeCol
                    )
                    while (cursor.moveToNext()) {
                        entries.add(
                            folderDocEntry(
                                docId = cursor.getString(idCol),
                                name = cursor.getString(nameCol),
                                mimeType = cursor.getString(mimeCol)
                            )
                        )
                    }
                }
                entries
            }

            for ((index, doc) in docs.withIndex()) {
                currentCoroutineContext().ensureActive()
                // جولة 25 (أداء): تقرير مخنّق كما أعلاه؛
                // الأخير يُبلَّغ بعد الحلقة دائماً.
                if (index % 16 == 0) report(index, docs.size)
                val type = classifyFolderMedia(doc.name, doc.mimeType) ?: continue
                val fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, doc.docId)
                // البند 83: بيانات وصفية من الملف نفسه (يعمل هنا على
                // Dispatchers.IO أصلاً عبر importFolderAsPlaylist).
                val metadata = extractImportMetadata(
                    context, fileUri, includeEmbeddedPicture = true
                )
                val (title, desc, durationMs) =
                    applyImportMetadata(doc.name, metadata, type == MediaType.VIDEO)
                // v1.0.16 (P2 الشريحة 2): المعرّف الحتمي
                // `tree_<hash>` أولاً — إعادة استيراد المجلد نفسه
                // تكتب فوق ملف الغلاف نفسه فتحدَّث الصورة عند
                // إعادة الوسم؛ صوت فقط، والفيديو يغطيه المصغّر
                // الحماسي بعد إنشاء القائمة.
                // v1.0.17 (517/A4 + 255): السلسلة كاملة في
                // `cacheAudioArtwork` (مضمّن ثم مجاور).
                // الجولة 24: بصمة قوية بدل hashCode ‏32 بت
                // (تصادم ملفين في مجلد كبير يدمجهما).
                val itemId = stableIdFromKey("tree", fileUri.toString())
                val artworkUri = if (type != MediaType.VIDEO) {
                    cacheAudioArtwork(context, itemId, metadata, fileUri.toString())
                } else {
                    ""
                }
                // v1.0.19 (528): الفنان من الوسوم (صوت فقط)،
                // ووقت الإضافة الآن؛ إعادة الاستيراد تحفظ
                // الختم الأول عبر `preserveAddedAtMs`.
                val artist = if (type == MediaType.VIDEO) "" else metadata?.artist?.trim().orEmpty()
                // v1.0.20 (557): الألبوم ورقم المقطع والقرص
                // من الوسوم (صوت فقط)؛ إعادة الاستيراد
                // تستمدها من الملفات من جديد، فلا حفظ لها
                // — خلاف `addedAtMs` المختم «الآن».
                val album = if (type == MediaType.VIDEO) "" else metadata?.album?.trim().orEmpty()
                val trackNumber = if (type == MediaType.VIDEO) 0 else metadata?.trackNumber ?: 0
                val discNumber = if (type == MediaType.VIDEO) 0 else metadata?.discNumber ?: 0
                items.add(
                    MediaItemData(
                        id = itemId,
                        title = title,
                        artistOrDesc = desc,
                        artist = artist,
                        addedAtMs = System.currentTimeMillis(),
                        album = album,
                        trackNumber = trackNumber,
                        discNumber = discNumber,
                        mediaUri = fileUri.toString(),
                        artworkUri = artworkUri,
                        durationMs = durationMs,
                        mediaType = type,
                        category = "مجلدات محلية",
                        isLocal = true
                    )
                )
            }
            folderName = treeUri.lastPathSegment?.substringAfterLast(":") ?: "مجلد الهاتف"
            report(docs.size, docs.size)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            complete = false
        }
        // ترتيب طبيعي: «الدرس 2» قبل «الدرس 10».
        return Triple(
            folderName,
            items.sortedWith { a, b ->
                naturalTitleCompare(a.title, b.title)
            },
            complete
        )
    }

    /**
     * يدمج عناصر مستوردة في المكتبة (صوت/فيديو كلٌّ في
     * قائمته) ويعيد العناصر بمعرّفات المكتبة — على
     * Main فقط. الاستيراد لم يعد يعيش في قائمة فقط.
     */
    private fun mergeImportedToLibrary(
        items: List<MediaItemData>
    ): List<MediaItemData> {
        val resolved = resolveImportedItems(
            _allAudios.value + _allVideos.value, items
        )
        val audios = resolved.filter { it.mediaType == MediaType.AUDIO }
        val videos = resolved.filter { it.mediaType == MediaType.VIDEO }
        if (audios.isNotEmpty()) {
            val (merged, added) = mergeImportedIntoLibrary(
                _allAudios.value, audios
            )
            if (added > 0) {
                _allAudios.value = merged
                persistAudios()
            }
        }
        if (videos.isNotEmpty()) {
            val (merged, added) = mergeImportedIntoLibrary(
                _allVideos.value, videos
            )
            if (added > 0) {
                _allVideos.value = merged
                persistVideos()
            }
        }
        return resolved
    }

    fun importFolderAsPlaylist(treeUri: Uri, context: Context) {
        // حزمة F: مسح مجلد كبير عملية طويلة خلفية
        // بإشعار واستئناف (إعادة الاستيراد تزامن
        // القائمة نفسها بلا تكرار).
        launchLongTask(
            id = stableIdFromKey("import_folder", treeUri.toString()),
            title = "استيراد مجلد",
            pending = PendingBackgroundTask(
                PENDING_IMPORT_FOLDER, listOf(treeUri.toString())
            )
        ) { report ->
            // الجولة 26 (حزمة D): بوابة الاستعادة —
            // استيراد يبدأ أثناء استعادة ينتظرها داخل
            // مهمته، واستعادة تبدأ أثناء مسحه تجعله
            // يعيد المسح بعدها بدل الكتابة فوقها.
            while (true) {
                val restoreGeneration =
                    restoreGate.captureGeneration()
                try {
                    context.contentResolver.takePersistableUriPermission(
                        treeUri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (_: Exception) {
                }

                val (folderName, scannedItems, complete) =
                    scanTreeFolderItems(treeUri, context, report)
                // الجولة 24: مسح جزئي فارغ لا يصنع قائمة
                // فارغة ولا يمسّ قائمة قائمة.
                if (!complete && scannedItems.isEmpty()) {
                    return@launchLongTask
                }

                val importWritten = withContext(Dispatchers.Main) {
                    if (restoreGate.isStale(restoreGeneration)) {
                        // الجولة 26: استعادة بدأت أثناء مسح
                        // المجلد — الدمج/القائمة محسوبان على
                        // مكتبة ما قبلها؛ لا كتابة، وتعيد
                        // الحلقة الاستيراد بعدها.
                        false
                    } else {
                        val items = mergeImportedToLibrary(scannedItems)
                        // مسح جزئي لا يستبدل قائمة مجلد قائمة
                        // بنسخة ناقصة؛ الجديد دخل المكتبة أعلاه
                        // والمزامنة الكاملة التالية ترتّب القائمة.
                        if (!complete && _playlists.value.any {
                                it.sourceTreeUri == treeUri.toString()
                            }
                        ) {
                            return@withContext true
                        }
                        // v1.0.13 (205): القرار في resolveFolderPlaylistImport
                        // (درز نقي مختبَر) — إعادة الاستيراد تزامن القائمة
                        // الموجودة (نفس sourceTreeUri) بدل إنشاء مكررة.
                        when (val result = resolveFolderPlaylistImport(
                            playlists = _playlists.value,
                            treeUriString = treeUri.toString(),
                            folderName = folderName,
                            items = items,
                            scanComplete = complete
                        )) {
                            is FolderPlaylistImport.Reused -> {
                                _playlists.value = _playlists.value.map {
                                    if (it.id == result.playlist.id) result.playlist else it
                                }
                            }
                            is FolderPlaylistImport.Created -> {
                                _playlists.value = listOf(result.playlist) + _playlists.value
                            }
                        }
                        persistPlaylists()
                        true
                    }
                }
                if (!importWritten) continue
                // v1.0.16: فيديوهات المجلد تولَّد مصغّراتها حماسياً
                // بعد دخولها القائمة — العنصر يعيش في قائمة التشغيل
                // فقط، فيحدّثه `ensureVideoThumbnail` هناك عبر
                // `updateItemArtwork` لا في `_allVideos` وحدها.
                scannedItems.filter { it.mediaType == MediaType.VIDEO }
                    .forEach { ensureVideoThumbnail(it) }
                break
            }
        }
    }

    fun syncFolderPlaylist(playlistId: String) {
        val pl = _playlists.value.find { it.id == playlistId } ?: return
        // رابط الشجرة يُقرأ طازجاً داخل الحلقة (جولة 26)؛
        // هنا فحص وجوده فقط قبل إطلاق المهمة.
        pl.sourceTreeUri ?: return
        // حزمة F: مزامنة المجلد خلفية بإشعار — الخروج من
        // التطبيق لا يوقفها، وموت العملية يعيدها عند
        // الإقلاع (syncAllFolderPlaylistsInBackground).
        launchLongTask(
            id = "sync_folder_$playlistId",
            title = "مزامنة مجلد «${pl.name}»"
        ) { report ->
          folderSyncMutex.withLock {
            // الجولة 26 (حزمة D): بوابة الاستعادة —
            // مزامنة تبدأ أثناء استعادة تنتظرها داخل
            // مهمتها (والمزلاج يسلسل أخواتها خلفها)،
            // واستعادة تبدأ أثناءها تجعلها تعيد
            // المسح بعدها؛ والقائمة تُقرأ طازجة كل
            // مرة فالمستعادة بلا هذه القائمة لا تُزامَن
            // من العدم ولا تُبعث.
            while (true) {
                val current = _playlists.value
                    .find { it.id == playlistId }
                    ?: return@withLock
                val currentTreeStr = current.sourceTreeUri
                    ?: return@withLock
                val restoreGeneration =
                    restoreGate.captureGeneration()
                val (_, scanned, complete) = scanTreeFolderItems(
                    Uri.parse(currentTreeStr), getApplication(), report
                )
                // الجولة 30 (حزمة D): الفراغ المكتمل
                // إفراغ حقيقي للمجلد يُزامَن (تُفرَّغ
                // القائمة أدناه)؛ الحارس للجزئي وحده
                // فلا يمسح فشلُ قراءةٍ قائمةً قائمة.
                if (!complete && scanned.isEmpty() &&
                    current.items.isNotEmpty()
                ) {
                    if (restoreGate.isStale(restoreGeneration)) {
                        continue
                    }
                    return@withLock
                }
                // الجولة 24: مسح جزئي لا يستبدل القائمة
                // بنسخة ناقصة تحذف بقية مقاطعها؛ ما وُجد
                // يدخل المكتبة والقائمة تبقى كما هي.
                if (!complete) {
                    if (restoreGate.isStale(restoreGeneration)) {
                        continue
                    }
                    withContext(Dispatchers.Main) {
                        mergeImportedToLibrary(scanned)
                    }
                    return@withLock
                }
                val syncWritten = withContext(Dispatchers.Main) {
                    if (restoreGate.isStale(restoreGeneration)) {
                        // الجولة 26: استعادة بدأت أثناء
                        // المزامنة — استبدال القائمة بمسح
                        // ما قبلها يدهس المستعادة؛ لا كتابة،
                        // والحلقة تعيد المزامنة بعدها على
                        // القائمة كما استُعيدت (إن بقيت).
                        false
                    } else {
                        // ملفات جديدة في المجلد تدخل المكتبة أيضاً.
                        // الجولة 32 (حزمة D، صيد أخطاء):
                        // القائمة تأخذ العناصر المحلولة
                        // لمعرّفات المكتبة كما مسار
                        // الاستيراد — الخام بمعرّف `tree_`
                        // كان يعيش في القائمة بينما
                        // المكتبة تحمل الملف نفسه بمعرّف
                        // مسح/استيراد آخر، فالمفضلة
                        // والغلاف والسجل بمعرّف المكتبة
                        // لا تطابق نسخة القائمة.
                        val resolvedScanned =
                            mergeImportedToLibrary(scanned)
                        // الجولة 6: مزامنة بلا تغيير فعلي لا تكتب
                        // جدول القوائم كله runBlocking عند كل إقلاع.
                        var changed = false
                        _playlists.value = _playlists.value.map {
                            if (it.id == playlistId) {
                                val synced = it.copy(
                                    // v1.0.18 (521): كما في إعادة الاستيراد —
                                    // الأغلفة اليدوية تُحفَظ عبر المزامنة.
                                    // v1.0.19 (528): ووقت الإضافة الأول كذلك.
                                    items = preserveManualTags(
                                        it.items,
                                        preserveAddedAtMs(
                                            it.items,
                                            preserveManualArtwork(it.items, resolvedScanned)
                                        )
                                    ),
                                    description = "${resolvedScanned.size} ملفات وسائط متزامنة"
                                )
                                if (synced != it) changed = true
                                synced
                            } else it
                        }
                        if (changed) persistPlaylists()
                        true
                    }
                }
                if (!syncWritten) continue
                // v1.0.16: إعادة المزامنة تستبدل العناصر بمسح جديد
                // (فنانون بلا غلاف للفيديو) — توليد حماسي يعيد
                // المصغّرات، وإلا بقيت صفوف القائمة بأيقونة Videocam
                // بعد كل مزامنة رغم وجود ملفات المصغّرات.
                // الجولة 6: مصغّر موجود أصلاً لا يُعاد فحصه عند
                // كل إقلاع — الناقص وحده يُولَّد.
                scanned.filter {
                    it.mediaType == MediaType.VIDEO && it.artworkUri.isBlank()
                }.forEach { ensureVideoThumbnail(it) }
                break
            }
          }
        }
    }

    private fun syncAllFolderPlaylistsInBackground() {
        val folderPlaylists = _playlists.value.filter { !it.sourceTreeUri.isNullOrBlank() }
        folderPlaylists.forEach { syncFolderPlaylist(it.id) }
    }

    /**
     * يمسح الجهاز عبر MediaStore (البند 89) ويدمج النتائج في المكتبة.
     *
     * - بلا إذن وسائط: الحالة PermissionDenied (الواجهة تطلب الإذن أولاً؛
     *   هذه الدالة لا تطلب الإذن بنفسها لأن طلب الإذن عمل واجهة).
     * - مسحٌ جارٍ: الطلب الثاني يُتجاهل — مسح واحد في المرة.
     * - الدمج (mergeScannedTracks) يضيف الجديد فقط،
     *   والمصالحة بعده (reconcileScannedLibrary) تحدّث
     *   الوسوم وتزيل ما غاب ملفه من مسح موثوق — عدا
     *   المحمي بوجوده في قائمة/المفضلة/التحميلات
     *   (الجولة 19، حزمة D) — والمسح الثاني يضيف 0.
     * - الدمج يُحسب على Main بالقوائم الحالية لحظة الكتابة (F1):
     *   الاستعلام وحده على IO؛ أما الدمج فبعد عودته، لأن لقطة
     *   من وقت بدء المسح لا ترى ملفاً أُضيف أثناءه فتعيده مكرراً.
     * - المنح الجزئي (F4): يُمسح النوع الممنوح فقط؛ الرفض الكامل
     *   وحده يمنع المسح، وتخبر النتيجة أي نوع لم يُمسح.
     * - العناصر الجديدة تُلحَق في آخر كل قائمة وتُحفَظ فوراً عبر
     *   LibraryPersistence نفسها (saveVideos/saveAudios).
     */
    fun runMediaStoreScan(context: Context) {
        if (_mediaStoreScanState.value == MediaStoreScanState.Scanning) return
        // الجولة 20 (حزمة D): وصول يميّز المنح البصري
        // الجزئي — فيديو مختار فقط يُمسح ولا يُحذف غائبه.
        val access = mediaStoreAccess(context)
        val audioGranted = access.audio
        val videoGranted = access.video
        if (!audioGranted && !videoGranted) {
            _mediaStoreScanState.value = MediaStoreScanState.PermissionDenied
            return
        }
        _mediaStoreScanState.value = MediaStoreScanState.Scanning
        // حزمة F: مسح الجهاز عملية طويلة خلفية بإشعار
        // واستئناف بعد موت العملية (يضيف الجديد فقط).
        launchLongTask(
            id = "mediastore_scan",
            title = "مسح ملفات الجهاز",
            pending = PendingBackgroundTask(PENDING_MEDIASTORE_SCAN),
            onExhausted = {
                _mediaStoreScanState.value =
                    MediaStoreScanState.Failed(
                        backgroundTaskFailureText(
                            "مسح ملفات الجهاز",
                            BackgroundTasks.MAX_PENDING_ATTEMPTS
                        )
                    )
            }
        ) { report ->
            try {
                while (true) {
                    // الجولة 26 (حزمة D): بوابة الاستعادة —
                    // مسح يبدأ أثناء استعادة ينتظرها هنا داخل
                    // مهمته (الحالة Scanning صادقة: في الطابور)،
                    // واستعادة تبدأ أثناءه تجعل نتيجته بالية
                    // فيعيد المسح بعدها بدل الكتابة فوقها.
                    val restoreGeneration =
                        restoreGate.captureGeneration()
                    val outcome = scanMediaStore(
                        context,
                        includeAudio = audioGranted,
                        includeVideo = videoGranted,
                        // v1.0.18 (527): صفوف المستبعَدين تُسقَط هنا
                        // ومعرّفاتها في excludedItemIds للإزالة أدناه.
                        exclusions = _exclusions.value,
                        // الجولة 28 (حزمة A): عدّاد صفوف
                        // أثناء الاستعلام لعلامة الماء
                        // والإشعار — كان أول إبلاغ بعد
                        // انتهاء الاستعلام كله (1 من 2)
                        // فموت عملية أثناء قراءة مكتبة
                        // كبيرة يستنفد البدءات بلا دليل
                        // تقدم رغم أنه يتقدم فعلاً.
                        onProgress = { rowsRead ->
                            report(rowsRead, 0)
                        }
                    )
                    val audios = outcome.items.filter { it.mediaType == MediaType.AUDIO }
                    val videos = outcome.items.filter { it.mediaType == MediaType.VIDEO }
                    if (restoreGate.isStale(restoreGeneration)) {
                        continue
                    }
                    // v1.0.16 (P2 الشريحة 2): كنس ملفات الغلاف اليتيمة
                    // بعد كل مسح — على IO هنا قبل الدمج؛ المعرّفات
                    // الحية = المكتبة الحالية + عناصر المسح الجديدة +
                    // عناصر قوائم التشغيل (مجلدات/ملفات — تعيش فيها
                    // فقط) + ملف التنزيلات + عناصر سجل التشغيل
                    // (v1.0.17، 519/A6 — الدرز النقي
                    // `collectLiveArtworkIds`).
                    // الجولة 19 (حزمة D): معرّفات التحميلات
                    // المحفوظة تُقرأ مرة واحدة — للكنس هنا
                    // ولحماية المصالحة أدناه.
                    report(1, 2)
                    // الجولة 24: التحميلات تُقرأ مرة واحدة
                    // (كانت تُقرأ مرتين في المسح نفسه).
                    val downloadedItems = storage.loadDownloadedMedia()
                    val downloadedIds = downloadedItems.map { it.id }
                    val liveArtworkIds = collectLiveArtworkIds(
                        libraryAudioIds = _allAudios.value.map { it.id },
                        libraryVideoIds = _allVideos.value.map { it.id },
                        scannedIds = outcome.items.map { it.id },
                        playlistItemIds = _playlists.value.flatMap { pl -> pl.items.map { it.id } },
                        downloadedIds = downloadedIds,
                        historyIds = _playbackHistory.value.map { it.item.id }
                    )
                    sweepStaleArtworkFiles(
                        getApplication<Application>(), liveArtworkIds,
                        shouldContinue = {
                            !restoreGate.isStale(restoreGeneration)
                        }
                    )
                    if (restoreGate.isStale(restoreGeneration)) {
                        continue
                    }
                    // v1.0.19 (F2 / 514): مصالحة الروابط المعلّقة
                    // بعد الكنس — الإخلاء يحذف الملف دون إخبار
                    // ViewModel، فتُصفَّر هنا روابط ملفات الذاكرة
                    // المفقودة فعلاً (كل الأماكن الأربعة: مكتبة +
                    // قوائم + سجل + تنزيلات)؛ الفيديو يعيد توليده
                    // كسولاً عند العرض، والصوت يعود عبر الجلب.
                    // فحص الملفات على IO هنا، والتطبيق على Main
                    // أدناه عبر `applyArtworkUpdates`.
                    val danglingUpdates = danglingArtworkUpdates(
                        _allAudios.value + _allVideos.value +
                            _playlists.value.flatMap { it.items } +
                            _playbackHistory.value.map { it.item } +
                            downloadedItems,
                        manualArtworkDir(
                            getApplication<Application>()
                        ).absolutePath
                    )
                    val scanWritten = withContext(Dispatchers.Main) {
                        if (restoreGate.isStale(restoreGeneration)) {
                            // استعادة بدأت بعد الكنس: الدمج/
                            // المصالحة محسوبان على ما قبلها
                            // وحذفهما يطال المستعاد — لا كتابة،
                            // والحلقة تعيد المسح بعدها.
                            false
                        } else {
                            // v1.0.19 (528): ختم وقت أول ظهور — لحظة
                            // واحدة للمسح كله، يمرَّر لدمجي الصوت
                            // والفيديو؛ عناصر موجودة أصلاً لا تُعاد.
                            val scanAddedAtMs = System.currentTimeMillis()
                            // F1: الدمج هنا — يقرأ _allAudios/_allVideos الحاليتين
                            // لحظة الكتابة، فيرى أي تعديل جرى أثناء الاستعلام
                            // (قلب مفضلة، استيراد، إضافة بث) فلا يكرره ولا
                            // يشوّه عدّادات النتيجة. الإسناد والحفظ في الكتلة
                            // نفسها بلا تعليق، فلا يتخللها كاتب آخر على Main.
                            // v1.0.18 (527): إزالة عناصر مستبعَدة كانت
                            // في المكتبة من قبل (دخلت قبل الاستبعاد) —
                            // قوائم التشغيل والسجل لا تُمسّ.
                            if (outcome.excludedItemIds.isNotEmpty()) {
                                removeItemsFromLibraryLists(outcome.excludedItemIds.toSet())
                            }
                            val audioMerge = mergeScannedTracks(
                                _allAudios.value, audios, outcome.dataPaths,
                                // v1.0.18 (527): شبكة الأمان الثانية بعد
                                // فلتر الصفوف في الماسح.
                                exclusions = _exclusions.value,
                                // v1.0.19 (528): ختم واحد لكل المسح —
                                // وقت أول ظهور للعناصر الجديدة فعلاً.
                                addedAtMs = scanAddedAtMs
                            )
                            val videoMerge = mergeScannedTracks(
                                _allVideos.value, videos, outcome.dataPaths,
                                exclusions = _exclusions.value,
                                addedAtMs = scanAddedAtMs
                            )
                            if (audioMerge.newItems.isNotEmpty()) {
                                _allAudios.value = _allAudios.value + audioMerge.newItems
                                persistAudios()
                            }
                            if (videoMerge.newItems.isNotEmpty()) {
                                _allVideos.value = _allVideos.value + videoMerge.newItems
                                persistVideos()
                            }
                            // الجولة 14: مصالحة — المحذوف من الجهاز
                            // يغادر المكتبة والوسوم تتحدث، لا دمج
                            // إضافي فقط. الحذف فقط لمسح موثوق:
                            // إذن النوع ممنوح واستعلامه نجح ولم
                            // يُقتطع عند حدّ العشرة آلاف ولم يعد
                            // فارغاً بينما المكتبة مليئة بممسوحات
                            // (مسح فارغ مريب لا يمسح المكتبة).
                            fun authoritative(
                                granted: Boolean,
                                queryOk: Boolean,
                                truncated: Boolean,
                                scannedCount: Int,
                                existing: List<MediaItemData>
                            ): Boolean = granted && queryOk && !truncated &&
                                (scannedCount > 0 || existing.none {
                                    it.id.startsWith("mediastore_")
                                })
                            // الجولة 19 (حزمة D): حماية عناصر
                            // القوائم (منها المفضلة والتحميلات
                            // المدمجة) والتحميلات المحفوظة من
                            // حذف المصالحة — تُحسب لحظة الكتابة
                            // على Main كالدمج (F1).
                            val protectedIds = _playlists.value
                                .flatMap { pl -> pl.items.map { it.id } }
                                .toSet() + downloadedIds
                            val audioReconcile = reconcileScannedLibrary(
                                _allAudios.value, audios,
                                authoritative(
                                    audioGranted, outcome.audioQueryOk,
                                    outcome.audioTruncated, audios.size,
                                    _allAudios.value
                                ),
                                protectedIds = protectedIds
                            )
                            if (audioReconcile.items != _allAudios.value) {
                                _allAudios.value = audioReconcile.items
                                persistAudios()
                            }
                            val videoReconcile = reconcileScannedLibrary(
                                _allVideos.value, videos,
                                authoritative(
                                    // منح جزئي: الغائب قد يكون غير
                                    // مختار فقط — لا حذف أبداً.
                                    videoGranted && !access.videoPartial,
                                    outcome.videoQueryOk,
                                    outcome.videoTruncated, videos.size,
                                    _allVideos.value
                                ),
                                protectedIds = protectedIds
                            )
                            if (videoReconcile.items != _allVideos.value) {
                                _allVideos.value = videoReconcile.items
                                persistVideos()
                            }
                            // v1.0.19 (F2): تطبيق مصالحة الروابط المعلّقة
                            // (حُسبت على IO قبل الدمج — عناصر جديدة لا
                            // تكون معلّقة أصلاً، فملفاتها كُتبت للتو).
                            if (danglingUpdates.isNotEmpty()) {
                                applyArtworkUpdates(danglingUpdates)
                            }
                            _mediaStoreScanState.value = MediaStoreScanState.Done(
                                addedAudios = audioMerge.newItems.size,
                                addedVideos = videoMerge.newItems.size,
                                scannedTotal = outcome.scannedTotal,
                                alreadyPresent = audioMerge.alreadyPresentCount +
                                    videoMerge.alreadyPresentCount,
                                audioScanned = audioGranted,
                                videoScanned = videoGranted,
                                rawScannedTotal = outcome.rawScannedTotal,
                                removedMissing = audioReconcile.removedMissing +
                                    videoReconcile.removedMissing,
                                protectedMissing =
                                    audioReconcile.protectedMissing +
                                        videoReconcile.protectedMissing,
                                scanTruncated = outcome.audioTruncated ||
                                    outcome.videoTruncated,
                                audioOmittedByLimit =
                                    outcome.audioOmittedByLimit,
                                videoOmittedByLimit =
                                    outcome.videoOmittedByLimit,
                                videoPartial = access.videoPartial,
                                // جولة 25: فشل استعلام نوع ممنوح
                                // يُعلَن جزئياً لا «كل شيء موجود».
                                audioQueryFailed = audioGranted &&
                                    !outcome.audioQueryOk,
                                videoQueryFailed = videoGranted &&
                                    !outcome.videoQueryOk
                            )
                            true
                        }
                    }
                    if (!scanWritten) continue
                    report(2, 2)
                    break
                }
            } catch (e: CancellationException) {
                // الجولة 24 (حزمة D، صيد أخطاء): الإلغاء
                // كان يُبتلع كفشل أو يترك الحالة Scanning
                // للأبد فيُتجاهل كل مسح لاحق. الحالة تعود
                // خاملة والإلغاء ينتشر كما يجب.
                _mediaStoreScanState.value = MediaStoreScanState.Idle
                throw e
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    _mediaStoreScanState.value = MediaStoreScanState.Failed(
                        e.message ?: e.javaClass.simpleName
                    )
                }
            }
        }
    }

    /** سجّل رفض المستخدم لإذن الوسائط حتى تعرض الواجهة التفسير الصحيح. */
    fun onMediaStorePermissionDenied() {
        _mediaStoreScanState.value = MediaStoreScanState.PermissionDenied
    }

    /** يُخفي سطر نتيجة المسح (لا يعمل أثناء مسح جارٍ). */
    fun clearMediaStoreScanResult() {
        if (_mediaStoreScanState.value != MediaStoreScanState.Scanning) {
            _mediaStoreScanState.value = MediaStoreScanState.Idle
        }
    }
                                                                                         
    // ---- حالات واتساب ----
    // المنطق النقي في WhatsAppStatus.kt؛ هنا القراءة:
    // وصول تلقائي أساسي (التطبيق يحدّد مجلدي .Statuses
    // بنفسه بعد موافقة نظام واحدة، 2026-12-22) ومنح
    // مجلد SAF احتياطي ثانوي، قراءة خلفية، ونسخ محلي
    // إلى التنزيلات + المكتبة. لا حذف من مجلد واتساب
    // أبداً، لا رفع، لا مشاركة تلقائية.

    /**
     * هل الوصول التلقائي مفعّل الآن؟ أندرويد 11+:
     * موافقة النظام الواحدة على «الوصول إلى جميع
     * الملفات»؛ قبلها إذن التخزين القديم الممنوح أصلاً.
     * عندها يحدّد التطبيق مجلدي .Statuses لواتساب
     * وواتساب أعمال بنفسه ويقرأهما مباشرة.
     */
    @Suppress("DEPRECATION")
    fun isWhatsAppAutoAccessEnabled(): Boolean {
        val app = getApplication<Application>()
        val sdk = Build.VERSION.SDK_INT
        // البند 2295: على API 29 إذن التخزين القديم لا
        // يكفي وحده (تخزين مقيّد مع targetSdk 35) —
        // التفعيل يُدّعى فقط إن قُرئ أحد مجلدي
        // .Statuses فعلاً، وإلا ظهر بديل SAF.
        val anyStatusDirReadable = if (sdk == 29) {
            @Suppress("DEPRECATION")
            val root = Environment.getExternalStorageDirectory()
            WHATSAPP_STATUS_SOURCES.any { source ->
                runCatching {
                    val dir = File(root, source.relativePath)
                    dir.isDirectory && dir.listFiles() != null
                }.getOrDefault(false)
            }
        } else {
            false
        }
        return whatsAppAutoAccessEnabled(
            sdkInt = sdk,
            externalStorageManager = if (sdk >= 30) {
                runCatching {
                    Environment.isExternalStorageManager()
                }.getOrDefault(false)
            } else {
                false
            },
            legacyPermissionGranted =
                app.checkSelfPermission(
                    android.Manifest.permission
                        .READ_EXTERNAL_STORAGE
                ) == android.content.pm.PackageManager
                    .PERMISSION_GRANTED,
            anyStatusDirReadable = anyStatusDirReadable
        )
    }

    fun clearWhatsAppStatusNotice() {
        _whatsAppStatusNotice.value = null
    }

    /** روابط مجلدات الحالات الممنوحة وما زال إذنها قائماً. */
    private fun grantedWhatsAppTreeUris(context: Context): List<Uri> {
        val stored = whatsAppPrefs
            .getStringSet(KEY_WHATSAPP_TREE_URIS, emptySet())
            .orEmpty()
        if (stored.isEmpty()) return emptyList()
        // فشل قراءة الأذونات الدائمة نفسه لا يعني سحبها:
        // كان يُترجم مجموعة فارغة فيُنسى المنح نهائياً
        // بخطأ عابر واحد (الجولة 23). الفشل = إبقاء
        // الروابط كما هي والمحاولة بها.
        val persisted = runCatching {
            context.contentResolver.persistedUriPermissions
                .filter { it.isReadPermission }
                .map { it.uri.toString() }
                .toSet()
        }.getOrNull() ?: return stored.map { Uri.parse(it) }
        // إذن سُحب من إعدادات النظام: يُنسى الرابط بدل
        // ادعاء منحٍ لم يعد قائماً.
        val alive = stored.filter { it in persisted }
        if (alive.size != stored.size) {
            whatsAppPrefs.edit()
                .putStringSet(KEY_WHATSAPP_TREE_URIS, alive.toSet())
                .apply()
        }
        return alive.map { Uri.parse(it) }
    }

    /**
     * منح المستخدم مجلداً من منتقي SAF: إذن قراءة دائم
     * يُحفظ رابطه، ثم قراءة فورية. نقبل أي مجلد اختاره
     * بنفسه (قد يكون .Statuses أو أباه أو مجلداً آخر) —
     * القراءة تنزل إلى .Statuses إن وُجد وإلا تقرأ
     * المجلد نفسه، والنتيجة الصادقة تظهر في الواجهة.
     */
    fun onWhatsAppStatusFolderGranted(treeUri: Uri, context: Context) {
        try {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: SecurityException) {
            // حدّ الأذونات الدائمة للنظام ممتلئ غالباً
            // بمنح قديمة متراكمة — الرسالة تقول الحل
            // الصادق بدل «جرّب مرة أخرى» العبثية.
            _whatsAppStatusNotice.value =
                "تعذّر حفظ إذن المجلد — ربما امتلأ حدّ " +
                    "أذونات المجلدات الدائمة في النظام؛ " +
                    "ألغِ منح مجلد الحالات القديم ثم امنح من جديد"
            return
        } catch (_: Exception) {
            _whatsAppStatusNotice.value =
                "تعذّر حفظ إذن المجلد — جرّب المنح مرة أخرى"
            return
        }
        val stored = whatsAppPrefs
            .getStringSet(KEY_WHATSAPP_TREE_URIS, emptySet())
            .orEmpty().toMutableSet()
        stored.add(treeUri.toString())
        // commit: إذن دائم أُخذ من النظام للتو — موت
        // العملية قبل كتابة apply كان يتركه يتيماً
        // بلا رابط محفوظ يتراكم نحو حدّ النظام.
        whatsAppPrefs.edit()
            .putStringSet(KEY_WHATSAPP_TREE_URIS, stored)
            .commit()
        // مجلد لا علاقة معروفة له بواتساب: تنبيه صادق
        // قبل القراءة، فلا تُعرض وسائط مجلد آخر على
        // أنها حالات واتساب بلا بيان.
        val relativePath = runCatching {
            relativePathFromStatusDocId(
                DocumentsContract.getTreeDocumentId(treeUri)
            )
        }.getOrDefault("")
        if (whatsAppStatusSourceForPath(relativePath) == null &&
            !isStatusesDirPath(relativePath)
        ) {
            _whatsAppStatusNotice.value =
                "المجلد الممنوح ليس مجلد حالات واتساب " +
                    "معروفاً — ستُقرأ وسائطه كما هي بوسم " +
                    "«مجلد ممنوح»"
        }
        refreshWhatsAppStatuses()
    }

    /**
     * إلغاء منح مجلدات الحالات (الجولة 23): تحرير الإذن
     * الدائم من النظام ونسيان الروابط — لم يكن للمستخدم
     * أي طريق للتراجع عن منح خاطئ أو قديم داخل التطبيق،
     * والأذونات الدائمة تتراكم حتى حدّ النظام. الحالات
     * المحفوظة أصلاً في التنزيلات/المكتبة لا تُمسّ.
     */
    fun revokeWhatsAppStatusGrants(context: Context) {
        val stored = whatsAppPrefs
            .getStringSet(KEY_WHATSAPP_TREE_URIS, emptySet())
            .orEmpty()
        for (uriString in stored) {
            runCatching {
                context.contentResolver
                    .releasePersistableUriPermission(
                        Uri.parse(uriString),
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
            }
        }
        whatsAppPrefs.edit()
            .remove(KEY_WHATSAPP_TREE_URIS)
            .commit()
        _whatsAppStatusNotice.value =
            "أُلغي منح مجلد الحالات — المحفوظة أصلاً باقية " +
                "في التنزيلات والمكتبة"
        refreshWhatsAppStatuses()
    }

    /**
     * قراءة الحالات المشاهدة من كل مصدر متاح: مجلدات SAF
     * الممنوحة، وقراءة مباشرة بالمسار حيث يسمح النظام
     * (أندرويد قديم بإذن وسائط ممنوح أصلاً — بلا طلب
     * جديد). عملية خلفية مضمونة بإشعار تقدم؛ موت
     * العملية أثناءها لا يخسر شيئاً (قراءة فقط، تُعاد
     * عند الدخول التالي).
     *
     * الجولة 23: طلب قراءة أثناء قراءة جارية (منح مجلد
     * جديد، عودة من واتساب) لم يعد يُبتلع لاشتراك
     * معرّف المهمة — يُعلَّم ويُنفَّذ فور انتهاء الجارية.
     * وعودة الواجهة للواجهة ([fromResume]) تحدّث تلقائياً
     * إلا إن انتهت قراءة قبل ثوانٍ (عودة من منتقي
     * المجلدات مثلاً) فلا قراءتان متتاليتان عبثاً.
     */
    fun refreshWhatsAppStatuses(fromResume: Boolean = false) {
        // مهمة 831: الخنق لا يبتلع طلباً أثناء قراءة
        // جارية — عودة الواجهة قد تحمل منحاً/إلغاءً
        // جديداً فيُعلَّم لإعادة قراءة بعد الجارية.
        if (fromResume && !whatsAppRescan.isActive() &&
            System.currentTimeMillis() -
            whatsAppLastScanFinishedMs < 15_000L
        ) {
            return
        }
        if (whatsAppRescan.request()) {
            startWhatsAppStatusScan()
        }
    }

    private fun startWhatsAppStatusScan() {
        // إعادة قراءة فوق قائمة ظاهرة لا تُخفيها: تبقى
        // الحالات معروضة حتى تصل القراءة الجديدة،
        // ومؤشر التحديث يقول إن قراءة جارية.
        val current = _whatsAppStatusState.value
        if (current !is WhatsAppStatusState.Ready &&
            current !is WhatsAppStatusState.Empty
        ) {
            _whatsAppStatusState.value = WhatsAppStatusState.Loading
        }
        _whatsAppRefreshing.value = true
        val scanJob = launchLongTask(
            id = WHATSAPP_STATUS_SCAN_ID,
            title = "قراءة حالات واتساب"
        ) { report ->
            val app = getApplication<Application>()
            try {
                // مهمة 831: فحص الطلب المعلّم وتصفير
                // النشاط ذريان عند انتهاء كل قراءة —
                // طلب بعد الفحص يبدأ قراءة جديدة بنفسه،
                // وطلب أثناءها (أو قبل استثنائها) يعيدها.
                do {
                    try {
                        scanWhatsAppStatusesOnce(app, report)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        // الجولة 34: Error أيضاً حالة فشل
                        // صادقة لا خروج من التطبيق بعد
                        // «جارٍ قراءة الحالات المشاهدة…».
                        // رسالة عربية صادقة، والتفصيل التقني
                        // بعدها لا وحده (كان يظهر خاماً بالإنجليزية).
                        _whatsAppStatusState.value =
                            WhatsAppStatusState.Failed(
                                "تعذّرت قراءة مجلد الحالات — تأكد أن " +
                                    "المنح ما زال قائماً ثم حدّث" +
                                    (e.message?.let { " ($it)" } ?: "")
                            )
                    }
                } while (whatsAppRescan.finishScan())
            } catch (e: CancellationException) {
                whatsAppRescan.abort()
                throw e
            } finally {
                whatsAppLastScanFinishedMs =
                    System.currentTimeMillis()
                _whatsAppRefreshing.value = false
            }
        }
        // مهمة 831: طلب وصل بعد فحص الانتهاء وقبل
        // تحرير المهمة معرّفها يبدأ هنا لكن الإطلاق
        // يعيد المهمة المنتهية نفسها ولا ينفّذ بلوكه
        // — عند اكتمالها والمنسّق ما زال نشطاً يُعاد
        // الإطلاق فعلاً. اكتمال قراءتنا نحن يجد
        // النشاط مصفّراً فلا شيء.
        scanJob.invokeOnCompletion {
            if (whatsAppRescan.isActive()) {
                startWhatsAppStatusScan()
            }
        }
    }

    /** قراءة واحدة كاملة تنشر نتيجتها في الحالة. */
    private suspend fun scanWhatsAppStatusesOnce(
        app: Application,
        report: (done: Int, total: Int) -> Unit
    ) {
        // قصّ سجل المحفوظة القديم عند كل قراءة — تحت
        // قفل التسجيل نفسه (الجولة 24): قصّ بلا قفل
        // كان قد يمحو مفتاحاً سجّله حفظ متزامن للتو.
        synchronized(_whatsAppSavedKeys) {
            val prunedKeys = pruneWhatsAppSavedKeys(
                _whatsAppSavedKeys.value, System.currentTimeMillis()
            )
            if (prunedKeys.size != _whatsAppSavedKeys.value.size) {
                _whatsAppSavedKeys.value = prunedKeys
                whatsAppPrefs.edit()
                    .putStringSet(KEY_WHATSAPP_SAVED_KEYS, prunedKeys)
                    .apply()
            }
        }

        val items = mutableListOf<WhatsAppStatusItem>()
        val labels = mutableListOf<String>()

        // الوصول التلقائي: التطبيق يحدّد المجلدين بنفسه
        // ويقرأهما مباشرة أدناه؛ SAF الممنوح سابقاً يُقرأ
        // أيضاً ويُدمج بلا تكرار (مجلد مخصص مثلاً).
        val autoAccess = isWhatsAppAutoAccessEnabled()
        _whatsAppAutoAccess.value = autoAccess
        val trees = grantedWhatsAppTreeUris(app)
        // الجولة 29 (حزمة D): تقدم مرحلي حقيقي —
        // قراءة المجلدات نصف واستخراج المدد نصف،
        // فلا إشعار غير محدد طوال قراءة بطيئة.
        report(0, 100)
        // الجولة 24 (حزمة D، صيد أخطاء): فشل قراءة كل
        // المجلدات الممنوحة (إذن سُحب) كان يظهر «لا
        // حالات» كاذباً؛ الآن يُقال فشلاً باسمه.
        var failedTrees = 0
        var partialFailedTrees = 0
        for ((treeIndex, treeUri) in trees.withIndex()) {
            val (found, treeLabels, allFailed, partialFailed) =
                readWhatsAppStatusesFromTree(app, treeUri)
            if (allFailed) {
                failedTrees++
            } else {
                labels.addAll(treeLabels)
                if (partialFailed) partialFailedTrees++
            }
            items.addAll(found)
            report(
                whatsAppScanPercent(
                    treeIndex + 1, trees.size, 0, 1
                ),
                100
            )
        }

        // قراءة مباشرة لمجلدي .Statuses المعروفين
        // (واتساب وواتساب أعمال، حديثاً وقديماً): تعمل
        // عند تفعيل الوصول التلقائي، وقبلها canRead
        // كاذبة في الحديث فيُتخطّى بصمت. مصدر واحد
        // موجود يكفي ويُعرض وحده.
        @Suppress("DEPRECATION")
        val storageRoot = Environment.getExternalStorageDirectory()
        for (source in WHATSAPP_STATUS_SOURCES) {
            val dir = File(storageRoot, source.relativePath)
            val files = runCatching {
                if (dir.canRead()) dir.listFiles() else null
            }.getOrNull() ?: continue
            val direct = files.mapNotNull { file ->
                if (!file.isFile) return@mapNotNull null
                val kind = classifyWhatsAppStatus(file.name, "")
                    ?: return@mapNotNull null
                WhatsAppStatusItem(
                    uri = Uri.fromFile(file).toString(),
                    name = file.name,
                    kind = kind,
                    sizeBytes = file.length(),
                    modifiedMs = file.lastModified(),
                    sourceLabel = source.label
                )
            }
            // الجولة 31: مجلد مباشر قُرئ فارغاً مصدر
            // قائم بلا حالات — وسمه يدخل فلا تظهر
            // «لا منح» كاذبة على أندرويد قديم بلا SAF.
            labels.add(source.label)
            items.addAll(direct)
        }

        val unique = filterUsableWhatsAppStatuses(
            dedupeWhatsAppStatuses(sortWhatsAppStatuses(items))
        )
        // مدة الفيديو/الصوت من الملف نفسه، مخزّنة
        // بهوية الحالة فلا تُستخرج عند كل تحديث؛
        // فشلها يبقي 0 فلا تُعرض مدة مخترعة.
        // الجولة 24 (أداء): استخراج المدد متوازياً
        // بحدّ أربعة — كان تسلسلياً فقراءة عشرات
        // الحالات تنتظر مستخرجاً بعد مستخرج.
        val durationSemaphore = Semaphore(4)
        val doneCounter = AtomicInteger(0)
        val withDurations = coroutineScope {
            unique.map { item ->
                async(Dispatchers.IO) {
                    val result = if (
                        item.kind == WhatsAppStatusKind.IMAGE ||
                        item.durationMs > 0
                    ) {
                        item
                    } else {
                        val key = whatsAppStatusIdentityKey(item)
                        val cached = whatsAppDurationCache[key]
                        if (cached != null) {
                            item.copy(durationMs = cached)
                        } else {
                            val duration = durationSemaphore.withPermit {
                                runCatching {
                                    extractImportMetadata(
                                        app, Uri.parse(item.uri)
                                    )?.durationMs ?: 0L
                                }.getOrDefault(0L)
                            }
                            if (duration > 0) {
                                if (whatsAppDurationCache.size > 500) {
                                    whatsAppDurationCache.clear()
                                }
                                whatsAppDurationCache[key] = duration
                            }
                            item.copy(durationMs = duration)
                        }
                    }
                    report(
                        whatsAppScanPercent(
                            trees.size, trees.size,
                            doneCounter.incrementAndGet(),
                            unique.size
                        ),
                        100
                    )
                    result
                }
            }.awaitAll()
        }
        report(100, 100)

        // جولة 25: الحسم درز نقي — فشل بعض المجلدات
        // يُعلَن عدده جزئياً بدل ابتلاعه في «لا حالات».
        _whatsAppStatusState.value = whatsAppStatusStateFor(
            grantedTreeCount = trees.size,
            failedTreeCount = failedTrees,
            grantedLabels = labels,
            items = withDurations,
            partialFailedTreeCount = partialFailedTrees,
            autoAccess = autoAccess
        )
    }

    /**
     * أبناء مجلد ممنوح عبر مرشّحيه الصادقين
     * ([whatsAppStatusCandidatePaths]): أبٌ معروف يقرأ
     * كل `.Statuses` تحته (واتساب وأعمال معاً عند منح
     * `Android/media`) ولا يسقط لوسائط الأب نفسه،
     * ومجلد مخصص يجرّب `.Statuses` تحته ثم نفسه.
     * يعيد العناصر ووسوم المصادر الممنوحة فعلاً.
     */
    private fun readWhatsAppStatusesFromTree(
        context: Context,
        treeUri: Uri
    ): WhatsAppTreeRead {
        val treeDocId = runCatching {
            DocumentsContract.getTreeDocumentId(treeUri)
        }.getOrNull() ?: return WhatsAppTreeRead(
            emptyList(), listOf("مجلد ممنوح"), true, false
        )
        val volume = treeDocId.substringBefore(':', "primary")
        val relativePath = relativePathFromStatusDocId(treeDocId)
        val candidates = whatsAppStatusCandidatePaths(relativePath)
        val items = mutableListOf<WhatsAppStatusItem>()
        val outcomes = mutableListOf<WhatsAppCandidateOutcome>()
        val probeFlags = mutableListOf<Boolean>()
        for ((candidateIndex, candidate) in
            candidates.withIndex()
        ) {
            val (candidatePath, label) = candidate
            val (found, outcome) = queryWhatsAppStatusChildren(
                context, treeUri, "$volume:$candidatePath", label
            )
            outcomes.add(outcome)
            // مجسّ .Statuses تحت مجلد مخصص: فشله
            // متوقع بالتصميم فلا يُعلَن جزئياً.
            probeFlags.add(
                label == "مجلد ممنوح" &&
                    candidates.size > 1 && candidateIndex == 0
            )
            items.addAll(found)
            // مجلد مخصص: أول مرشح يعطي وسائط يفوز،
            // فلا تختلط وسائط المجلد بحالات تحته.
            if (found.isNotEmpty() &&
                label == "مجلد ممنوح" &&
                candidates.size > 1
            ) {
                break
            }
        }
        // الجولة 31: الحسم بالدرز النقي — غياب
        // مرشح (أعمال غير مثبّت) ليس فشلاً جزئياً
        // معلناً ولا كلياً؛ الفاشل وحده يُعلن،
        // وفشل الكل إذن/مجلد ميت لا «فارغ».
        val (allFailed, partialFailed) =
            resolveWhatsAppCandidateOutcomes(
                outcomes, probeFlags
            )
        return WhatsAppTreeRead(
            items,
            candidates.map { it.second }.distinct(),
            allFailed,
            partialFailed
        )
    }

    private fun queryWhatsAppStatusChildren(
        context: Context,
        treeUri: Uri,
        parentDocId: String,
        label: String
    ): Pair<List<WhatsAppStatusItem>, WhatsAppCandidateOutcome> {
        val childrenUri = DocumentsContract
            .buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val items = mutableListOf<WhatsAppStatusItem>()
        var queried = false
        try {
            context.contentResolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_SIZE,
                    DocumentsContract.Document.COLUMN_LAST_MODIFIED
                ),
                null,
                null,
                null
            )?.use { cursor ->
                queried = true
                val idCol = cursor.getColumnIndex(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID
                )
                val nameCol = cursor.getColumnIndex(
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME
                )
                val mimeCol = cursor.getColumnIndex(
                    DocumentsContract.Document.COLUMN_MIME_TYPE
                )
                val sizeCol = cursor.getColumnIndex(
                    DocumentsContract.Document.COLUMN_SIZE
                )
                val modifiedCol = cursor.getColumnIndex(
                    DocumentsContract.Document.COLUMN_LAST_MODIFIED
                )
                while (cursor.moveToNext()) {
                    val docId = if (idCol >= 0) {
                        cursor.getString(idCol)
                    } else {
                        null
                    } ?: continue
                    val name = if (nameCol >= 0) {
                        cursor.getString(nameCol)
                    } else {
                        null
                    } ?: continue
                    val mime = if (mimeCol >= 0) {
                        cursor.getString(mimeCol).orEmpty()
                    } else {
                        ""
                    }
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        continue
                    }
                    val kind = classifyWhatsAppStatus(name, mime)
                        ?: continue
                    items.add(
                        WhatsAppStatusItem(
                            uri = DocumentsContract
                                .buildDocumentUriUsingTree(treeUri, docId)
                                .toString(),
                            name = name,
                            kind = kind,
                            sizeBytes = if (sizeCol >= 0 &&
                                !cursor.isNull(sizeCol)
                            ) {
                                cursor.getLong(sizeCol)
                            } else {
                                -1L
                            },
                            modifiedMs = if (modifiedCol >= 0 &&
                                !cursor.isNull(modifiedCol)
                            ) {
                                cursor.getLong(modifiedCol)
                            } else {
                                0L
                            },
                            sourceLabel = label
                        )
                    )
                }
            }
        } catch (_: java.io.FileNotFoundException) {
            // الجولة 31: مجلد غير موجود أصلاً غياب
            // صادق لا فشل إذن (أعمال غير مثبّت).
            // ما قُرئ قبل الاستثناء يبقى كما كان.
            return items to WhatsAppCandidateOutcome.ABSENT
        } catch (_: Exception) {
            // إذن مسحوب/مزوّد ميت: مرشح فاشل يُعلَّم،
            // والحالة العامة تُحسم بصدق.
            // الجولة 30: ما قُرئ قبل الاستثناء يبقى —
            // رميه كان يخفي حالات مقروءة فعلاً خلف
            // فشل منتصف القراءة.
            return items to WhatsAppCandidateOutcome.FAILED
        }
        return items to if (queried) {
            WhatsAppCandidateOutcome.READ
        } else {
            WhatsAppCandidateOutcome.FAILED
        }
    }

    /**
     * حفظ حالة/حالات: نسخ محلي إلى
     * Download/MediaPlayer/حالات واتساب، وإدخال الصوت/
     * الفيديو إلى المكتبة بنوعه الصحيح (الصورة لا نوع
     * لها في المكتبة فتُحفظ في التنزيلات فقط ويُقال ذلك).
     * خلفي مضمون بإشعار تقدم وقابل للاستئناف بعد موت
     * العملية؛ المحفوظ أصلاً لا يُنسخ ثانية أبداً
     * (planWhatsAppStatusSave + معرّف مكتبة حتمي) إلا
     * بحفظ صريح مجدداً ([force] — حذف المستخدم نسخته).
     *
     * الجولة 23: لكل دفعة معرّف مهمة خاص وسجل استئناف
     * خاص — دفعة ثانية أثناء الأولى (حفظ فردي أثناء
     * حفظ الكل) كانت تُبتلع صامتة لاشتراك المعرّف،
     * فلا تُحفظ ولا يُقال شيء. التنفيذ متسلسل بمزلاج
     * فلا نسختان متزامنتان ولا مفاتيح ضائعة.
     */
    fun saveWhatsAppStatuses(
        items: List<WhatsAppStatusItem>,
        force: Boolean = false
    ) {
        if (items.isEmpty()) return
        val batchKeys = items
            .map { whatsAppStatusIdentityKey(it) }.toSet()
        _whatsAppSavingKeys.value =
            whatsAppSavingKeysTracker.acquire(batchKeys)
        whatsAppActiveSaveBatches.incrementAndGet()
        val batchId = WHATSAPP_STATUS_SAVE_ID + "_" +
            whatsAppSaveBatchCounter.incrementAndGet()
        launchLongTask(
            id = batchId,
            title = "حفظ حالات واتساب",
            pending = PendingBackgroundTask(
                PENDING_WHATSAPP_STATUS_SAVE,
                (if (force) {
                    listOf(WHATSAPP_FORCE_SAVE_MARKER)
                } else {
                    emptyList()
                }) + items.map { encodeWhatsAppStatusParam(it) }
            ),
            onExhausted = {
                // الجولة 26: مفاتيح «جارٍ الحفظ» وعدّاد
                // الدفعات ضُبطا قبل الإطلاق — تحريرهما
                // هنا وإلا علق مؤشر الحفظ للأبد.
                _whatsAppSavingKeys.value =
                    whatsAppSavingKeysTracker.release(batchKeys)
                if (whatsAppActiveSaveBatches
                        .decrementAndGet() <= 0
                ) {
                    _whatsAppSaveProgress.value = null
                }
                _whatsAppStatusNotice.value =
                    backgroundTaskFailureText(
                        "حفظ حالات واتساب",
                        BackgroundTasks.MAX_PENDING_ATTEMPTS
                    )
            }
        ) { report ->
            try {
                whatsAppSaveMutex.withLock {
                    saveWhatsAppStatusBatch(items, force, report)
                }
            } finally {
                _whatsAppSavingKeys.value =
                    whatsAppSavingKeysTracker.release(batchKeys)
                if (whatsAppActiveSaveBatches.decrementAndGet() <= 0) {
                    _whatsAppSaveProgress.value = null
                }
            }
        }
    }

    /** تنفيذ دفعة حفظ واحدة (تحت مزلاج التسلسل). */
    private suspend fun saveWhatsAppStatusBatch(
        items: List<WhatsAppStatusItem>,
        force: Boolean,
        report: (done: Int, total: Int) -> Unit
    ) {
        val app = getApplication<Application>()
        // الجولة 26 (حزمة D): بوابة الاستعادة — حفظ
        // يبدأ أثناء استعادة ينتظرها داخل مهمته (مؤشر
        // «جارٍ الحفظ» صادق: في الطابور)، فخطة الحفظ
        // تُحسب على مفاتيح/مكتبة ما بعدها لا قبلها.
        var restoreGeneration = restoreGate.captureGeneration()
        val libraryIds = (_allVideos.value + _allAudios.value)
            .map { it.id }.toSet()
        val plan = planWhatsAppStatusSave(
            items, _whatsAppSavedKeys.value, libraryIds,
            force = force
        )
        var alreadySavedCount = plan.alreadySaved.size
        if (plan.toSave.isEmpty()) {
            _whatsAppStatusNotice.value =
                whatsAppStatusSaveNotice(
                    saved = 0, savedToLibrary = 0,
                    alreadySaved = alreadySavedCount,
                    failedGone = 0, failedOther = 0
                )
            return
        }
        var saved = 0
        var savedToLibrary = 0
        var failedGone = 0
        var failedGrant = 0
        var failedOther = 0
        var failedRecord = 0
        // عيب كونان 2026-12-22: الفحص بعد الاستعادة
        // كان للعنصر التالي وحده ثم يُحدَّث الجيل،
        // فبقية خطة ما قبل الاستعادة تُنسخ دون إعادة
        // فحص ولو صارت محفوظة في الحالة المستعادة —
        // نسخة مكررة «(1)» رغم منع التكرار. الحلقة
        // طابور الآن: استعادة منتصف الدفعة تعيد
        // تخطيط كل المتبقي على سجل «محفوظة» والمكتبة
        // المستعادين قبل نسخ أي عنصر آخر.
        val totalToSave = plan.toSave.size
        var remaining = plan.toSave
        var processed = 0
        while (remaining.isNotEmpty()) {
            if (restoreGate.isStale(restoreGeneration)) {
                restoreGeneration =
                    restoreGate.captureGeneration()
                val freshLibraryIds =
                    (_allVideos.value + _allAudios.value)
                        .map { it.id }.toSet()
                val replanned =
                    replanWhatsAppStatusSaveAfterRestore(
                        remaining, _whatsAppSavedKeys.value,
                        freshLibraryIds, force = force
                    )
                alreadySavedCount += replanned.alreadySaved.size
                processed += replanned.alreadySaved.size
                remaining = replanned.toSave
                continue
            }
            val item = remaining.first()
            remaining = remaining.drop(1)
            val index = processed
            // الجولة 29 (حزمة D): تقدم الإشعار بنسبة
            // بايتات داخل الحالة الواحدة، وعدّاد
            // الواجهة يبقى حالات من حالات كما كان.
            report(
                whatsAppSavePercent(
                    index, totalToSave, 0L, item.sizeBytes
                ),
                100
            )
            _whatsAppSaveProgress.value =
                index to totalToSave
            val (savedUri, failure) =
                copyWhatsAppStatusToDownloads(app, item) { copied ->
                    report(
                        whatsAppSavePercent(
                            index, totalToSave,
                            copied, item.sizeBytes
                        ),
                        100
                    )
                }
            if (savedUri == null) {
                when (failure) {
                    WhatsAppCopyFailure.GONE -> failedGone++
                    WhatsAppCopyFailure.GRANT -> failedGrant++
                    else -> failedOther++
                }
            } else {
                saved++
                // الجولة 30 (حزمة D): المكتبة قبل سجل
                // المحفوظة — موت العملية بينهما كان
                // يترك علامة «محفوظة» بلا عنصر مكتبة
                // فلا يدخلها أبداً (الخطة تستبعده).
                // بالعكس: عنصر المكتبة نفسه علامة منع
                // تكرار، والسجل يلحقه فوراً.
                if (addWhatsAppStatusToLibrary(item, savedUri)) {
                    savedToLibrary++
                }
                if (!recordWhatsAppStatusSaved(item)) {
                    failedRecord++
                }
            }
            processed++
        }
        report(100, 100)
        _whatsAppSaveProgress.value =
            totalToSave to totalToSave
        _whatsAppStatusNotice.value = whatsAppStatusSaveNotice(
            saved = saved,
            savedToLibrary = savedToLibrary,
            alreadySaved = alreadySavedCount,
            failedGone = failedGone,
            failedOther = failedOther,
            failedGrant = failedGrant,
            failedRecord = failedRecord
        )
        // حالة انتهت أثناء الحفظ ما زالت في القائمة
        // المعروضة — تحديث يزيلها بصدق؛ وفشل الإذن
        // يحدّث أيضاً فيظهر طلب المنح من جديد.
        if (failedGone > 0 || failedGrant > 0) {
            refreshWhatsAppStatuses()
        }
    }

    /**
     * تسجيل مفتاح محفوظة فور نجاح النسخ (commit لا
     * apply). الجولة 33: يعيد نجاح الحفظ الدائم —
     * فشله كان صامتاً فتضيع العلامة عند إعادة
     * الفتح وتُنسخ الحالة ثانية بلا بيان. والسجل
     * مقصوص بالأحدث إلى سقف التصدير كدمج
     * الاستعادة.
     */
    private fun recordWhatsAppStatusSaved(
        item: WhatsAppStatusItem
    ): Boolean {
        val key = whatsAppStatusIdentityKey(item)
        synchronized(_whatsAppSavedKeys) {
            // جولة 23: تقليم ما انتهت حالته منذ زمن حتى
            // لا ينمو السجل بلا حدّ (انظر WhatsAppStatus).
            val updated = AppBackup.capWhatsAppSavedKeys(
                pruneWhatsAppSavedKeys(
                    _whatsAppSavedKeys.value + key,
                    System.currentTimeMillis()
                )
            )
            _whatsAppSavedKeys.value = updated
            return whatsAppPrefs.edit()
                .putStringSet(KEY_WHATSAPP_SAVED_KEYS, updated)
                .commit()
        }
    }

    /**
     * إدخال حالة صوت/فيديو محفوظة إلى المكتبة بمعرّفها
     * الحتمي؛ موجود أصلاً = لا إدخال ثانٍ. الصورة تعيد
     * false (لا نوع صورة في المكتبة — حفظها تنزيلات فقط).
     */
    private suspend fun addWhatsAppStatusToLibrary(
        item: WhatsAppStatusItem,
        savedUri: String
    ): Boolean {
        val mediaType = whatsAppStatusMediaType(item.kind)
            ?: return false
        val itemId = whatsAppStatusLibraryItemId(item)
        val mediaItem = MediaItemData(
            id = itemId,
            title = whatsAppStatusSaveFileName(item)
                .substringBeforeLast('.', whatsAppStatusSaveFileName(item)),
            artistOrDesc = "حالة واتساب • ${item.sourceLabel}",
            addedAtMs = System.currentTimeMillis(),
            mediaUri = savedUri,
            artworkUri = "",
            durationMs = item.durationMs,
            mediaType = mediaType,
            category = "حالات واتساب",
            isLocal = true,
            sourceChannel = "حالات واتساب",
            folderPath = "Download/MediaPlayer/حالات واتساب/"
        )
        val added = withContext(Dispatchers.Main) {
            // الجولة 30 (حزمة D، صيد أخطاء): حفظ قسري
            // مجدداً بعد حذف المستخدم نسخته كان ينسخ
            // ملفاً جديداً ويترك عنصر المكتبة برابطه
            // الميت القديم — «حُفظت» والمكتبة مكسورة.
            // الموجود يُحدَّث رابطه للنسخة الجديدة.
            // ونفس المعرّف في قائمة النوع الآخر (انقلب
            // تصنيف الحالة) يُزال منها: فصل صوت/فيديو
            // صارم فلا يعيش المعرّف في القائمتين.
            fun upsert(
                current: List<MediaItemData>
            ): Pair<List<MediaItemData>, Boolean> {
                val existing = current.find { it.id == itemId }
                    ?: return (listOf(mediaItem) + current) to true
                if (existing.mediaUri == savedUri) {
                    return current to false
                }
                return current.map {
                    if (it.id == itemId) {
                        it.copy(
                            mediaUri = savedUri,
                            durationMs = if (item.durationMs > 0) {
                                item.durationMs
                            } else {
                                it.durationMs
                            }
                        )
                    } else {
                        it
                    }
                } to true
            }
            if (mediaType == MediaType.VIDEO) {
                if (_allAudios.value.any { it.id == itemId }) {
                    _allAudios.value = _allAudios.value
                        .filterNot { it.id == itemId }
                    persistAudios()
                }
                val (updated, changed) = upsert(_allVideos.value)
                if (changed) {
                    _allVideos.value = updated
                    persistVideos()
                }
                changed
            } else {
                if (_allVideos.value.any { it.id == itemId }) {
                    _allVideos.value = _allVideos.value
                        .filterNot { it.id == itemId }
                    persistVideos()
                }
                val (updated, changed) = upsert(_allAudios.value)
                if (changed) {
                    _allAudios.value = updated
                    persistAudios()
                }
                changed
            }
        }
        if (added && mediaType == MediaType.VIDEO) {
            ensureVideoThumbnail(mediaItem)
        }
        return added
    }

    /**
     * نسخ حالة إلى التنزيلات (MediaStore في أندرويد 10+،
     * ملف مباشر قبلها). يتحقق من عدد البايتات المنسوخة
     * مقابل الحجم المعروف؛ نقصٌ أو نسخة فارغة = فشل
     * وحذف النسخة الناقصة — لا «محفوظة» كاذبة. الأصل
     * في مجلد واتساب لا يُمسّ أبداً.
     *
     * يعيد (رابط النسخة، تصنيف الفشل): انتهاء الحالة
     * بين القراءة والحفظ فشلٌ لا تنفع إعادة محاولته،
     * وسحب إذن المجلد علاجه إعادة المنح — كلٌّ يُقال
     * باسمه بدل «جرّب مرة أخرى» (الجولة 23 و24).
     * المصدر يُفتح قبل إنشاء الوجهة فلا تبقى نسخة
     * معلّقة يتيمة عند غيابه.
     */
    private fun copyWhatsAppStatusToDownloads(
        context: Context,
        item: WhatsAppStatusItem,
        // الجولة 29 (حزمة D): بايتات منسوخة لتقدم
        // إشعار حقيقي داخل نسخ حالة كبيرة واحدة.
        onCopiedBytes: (Long) -> Unit = {}
    ): Pair<String?, WhatsAppCopyFailure> {
        val fileName = whatsAppStatusSaveFileName(item)
        val mimeType = whatsAppStatusMimeType(item)
        val input = try {
            context.contentResolver.openInputStream(Uri.parse(item.uri))
        } catch (e: Exception) {
            // الجولة 33: تصنيف واحد لفتح المصدر
            // ومنتصف النسخ (انتهت/سُحب الإذن).
            return null to classifyWhatsAppCopyFailure(e)
        } ?: return null to WhatsAppCopyFailure.GONE
        return input.use { source ->
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val resolver = context.contentResolver
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                        put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                        put(
                            MediaStore.MediaColumns.RELATIVE_PATH,
                            "${Environment.DIRECTORY_DOWNLOADS}/" +
                                "MediaPlayer/حالات واتساب"
                        )
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    }
                    val uri = resolver.insert(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI, values
                    ) ?: return@use null to WhatsAppCopyFailure.OTHER
                    try {
                        val copied = resolver.openOutputStream(uri)
                            ?.use { output ->
                                copyWhatsAppStreamWithProgress(
                                    source, output, onCopiedBytes
                                )
                            }
                            ?: -1L
                        // الجولة 24: منسوخ أكبر من الحجم
                        // المسجل حالة اكتملت تنزيلها —
                        // نسخة كاملة لا تُحذف.
                        if (!whatsAppCopySizeAcceptable(
                                copied, item.sizeBytes
                            )
                        ) {
                            resolver.delete(uri, null, null)
                            return@use null to WhatsAppCopyFailure.OTHER
                        }
                        values.clear()
                        values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                        // فشل رفع التعليق يبقي النسخة
                        // خفية معلّقة — لا «محفوظة» كاذبة.
                        if (resolver.update(uri, values, null, null) <= 0) {
                            runCatching {
                                resolver.delete(uri, null, null)
                            }
                            return@use null to WhatsAppCopyFailure.OTHER
                        }
                        uri.toString() to WhatsAppCopyFailure.NONE
                    } catch (e: Exception) {
                        runCatching { resolver.delete(uri, null, null) }
                        null to classifyWhatsAppCopyFailure(e)
                    }
                } else {
                    @Suppress("DEPRECATION")
                    val publicDir = Environment
                        .getExternalStoragePublicDirectory(
                            Environment.DIRECTORY_DOWNLOADS
                        )
                    val targetDir = File(
                        File(publicDir, "MediaPlayer"), "حالات واتساب"
                    )
                    if (!targetDir.exists()) targetDir.mkdirs()
                    val destDir = if (targetDir.canWrite()) {
                        targetDir
                    } else {
                        context.getExternalFilesDir(
                            Environment.DIRECTORY_DOWNLOADS
                        ) ?: context.filesDir
                    }
                    var dest = File(destDir, fileName)
                    var suffix = 2
                    while (dest.exists()) {
                        val base = fileName.substringBeforeLast('.')
                        val ext = fileName.substringAfterLast('.', "")
                        dest = File(
                            destDir,
                            if (ext.isEmpty()) {
                                "$base ($suffix)"
                            } else {
                                "$base ($suffix).$ext"
                            }
                        )
                        suffix++
                    }
                    // الجولة 30: الدرز النقي يحذف الناقص
                    // عند الاستثناء أيضاً لا عند نقص
                    // الحجم وحده.
                    if (!copyWhatsAppStatusToFile(
                            dest, source, item.sizeBytes,
                            onCopiedBytes
                        )
                    ) {
                        null to WhatsAppCopyFailure.OTHER
                    } else {
                        Uri.fromFile(dest).toString() to
                            WhatsAppCopyFailure.NONE
                    }
                }
            } catch (e: Exception) {
                null to classifyWhatsAppCopyFailure(e)
            }
        }
    }

    /**
     * تشغيل حالة فيديو/صوت داخل التطبيق من مجلد واتساب
     * مباشرة (المنح يغطي القراءة)، بطابور حالات نوعها
     * نفسه بترتيب العرض. الصورة تُعرض في الواجهة لا هنا.
     */
    fun playWhatsAppStatus(
        item: WhatsAppStatusItem,
        siblings: List<WhatsAppStatusItem>
    ) {
        val mediaType = whatsAppStatusMediaType(item.kind) ?: return
        fun toMediaItem(status: WhatsAppStatusItem) = MediaItemData(
            id = whatsAppStatusLibraryItemId(status),
            title = whatsAppStatusSaveFileName(status)
                .substringBeforeLast(
                    '.', whatsAppStatusSaveFileName(status)
                ),
            artistOrDesc = "حالة واتساب • ${status.sourceLabel}",
            mediaUri = status.uri,
            artworkUri = "",
            durationMs = status.durationMs,
            mediaType = mediaType,
            category = "حالات واتساب",
            isLocal = true,
            sourceChannel = "حالات واتساب"
        )
        val queue = siblings
            .filter { it.kind == item.kind }
            .map { toMediaItem(it) }
        val index = queue.indexOfFirst {
            it.id == whatsAppStatusLibraryItemId(item)
        }.coerceAtLeast(0)
        if (queue.isEmpty()) return
        if (mediaType == MediaType.VIDEO) {
            playVideoList(queue, index)
        } else {
            playAudioList(queue, index)
        }
    }

    fun importMultipleFilesAsPlaylist(uris: List<Uri>, context: Context, customName: String? = null) {
        // حزمة F: استيراد ملفات كثيرة عملية طويلة خلفية
        // بإشعار تقدم واستئناف بعد موت العملية.
        launchLongTask(
            id = stableIdFromKey(
                "import_files",
                uris.joinToString("\u0001") { it.toString() }
            ),
            title = "استيراد ملفات",
            pending = PendingBackgroundTask(
                PENDING_IMPORT_FILES,
                listOf(customName.orEmpty()) +
                    uris.map { it.toString() }
            )
        ) { report ->
            // الجولة 26 (حزمة D): بوابة الاستعادة كما
            // في استيراد المجلد — انتظار داخل المهمة،
            // وإعادة بعد استعادة بدأت أثناء العمل.
            while (true) {
                val restoreGeneration =
                    restoreGate.captureGeneration()
                val items = mutableListOf<MediaItemData>()

                uris.forEachIndexed { index, uri ->
                    report(index, uris.size)
                    try {
                        context.contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                    } catch (_: Exception) {
                    }

                    var fileName = "ملف وسائط"
                    var mimeType: String? = null
                    try {
                        val cursor = context.contentResolver.query(uri, null, null, null, null)
                        cursor?.use {
                            if (it.moveToFirst()) {
                                val nameIdx = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                                if (nameIdx != -1) {
                                    fileName = it.getString(nameIdx) ?: "ملف وسائط"
                                }
                            }
                        }
                        mimeType = context.contentResolver.getType(uri)
                    } catch (_: Exception) {
                        fileName = uri.lastPathSegment ?: "ملف وسائط"
                    }

                    // البند 132 (v1.0.8): كشف الفيديو من المصدر الواحد
                    // (isVideoFile) — الامتدادات الكاملة لا الثلاثة القديمة،
                    // فـ .mov/.avi/.flv/.3gp فيديو لا صوت.
                    val isVideo = isVideoFile(fileName, mimeType)
                    val type = if (isVideo) MediaType.VIDEO else MediaType.AUDIO

                    // البند 83: بيانات وصفية من الملف نفسه (يعمل هنا على
                    // Dispatchers.IO أصلاً).
                    val metadata = extractImportMetadata(
                    context, uri, includeEmbeddedPicture = true
                )
                    val (title, desc, durationMs) =
                        applyImportMetadata(fileName, metadata, isVideo)
                    // v1.0.16 (P2 الشريحة 2): المعرّف أولاً، فالصورة
                    // المضمّنة تُكتب باسمه (صوت فقط — الفيديو يغطيه
                    // المصغّر الحماسي بعد إنشاء القائمة).
                    // v1.0.17 (517/A4 + 255): السلسلة كاملة في
                    // `cacheAudioArtwork` (مضمّن ثم مجاور).
                    val itemId = UUID.randomUUID().toString()
                    val artworkUri = if (!isVideo) {
                        cacheAudioArtwork(context, itemId, metadata, uri.toString())
                    } else {
                        ""
                    }
                    // v1.0.19 (528): الفنان من الوسوم (صوت فقط)،
                    // ووقت الإضافة الآن.
                    val artist = if (isVideo) "" else metadata?.artist?.trim().orEmpty()
                    // v1.0.20 (557): الألبوم ورقم المقطع والقرص
                    // من الوسوم (صوت فقط).
                    val album = if (isVideo) "" else metadata?.album?.trim().orEmpty()
                    val trackNumber = if (isVideo) 0 else metadata?.trackNumber ?: 0
                    val discNumber = if (isVideo) 0 else metadata?.discNumber ?: 0
                    items.add(
                        MediaItemData(
                            id = itemId,
                            title = title,
                            artistOrDesc = desc,
                            artist = artist,
                            addedAtMs = System.currentTimeMillis(),
                            album = album,
                            trackNumber = trackNumber,
                            discNumber = discNumber,
                            mediaUri = uri.toString(),
                            artworkUri = artworkUri,
                            durationMs = durationMs,
                            mediaType = type,
                            category = "ملفات محددة",
                            isLocal = true
                        )
                    )
                }

                val importWritten = withContext(Dispatchers.Main) {
                    if (restoreGate.isStale(restoreGeneration)) {
                        // الجولة 26: استعادة بدأت أثناء
                        // الاستيراد — الدمج/القائمة محسوبان
                        // على ما قبلها؛ لا كتابة، والحلقة
                        // تعيد الاستيراد بعدها.
                        false
                    } else {
                        val resolved = mergeImportedToLibrary(items)
                        // إعادة استيراد الملفات نفسها لا تنشئ
                        // قائمة مكررة بمعرّفات جديدة كل مرة.
                        if (findReusableImportedPlaylist(
                                _playlists.value, resolved
                            ) == null
                        ) {
                            val playlistName = customName
                                ?.let { normalizedPlaylistName(it) }
                                ?: "ملفات الجهاز (${resolved.size})"
                            val newPl = Playlist(
                                id = UUID.randomUUID().toString(),
                                name = playlistName,
                                description = "${resolved.size} ملفات تم اختيارها",
                                items = resolved,
                                checkpoint = null
                            )
                            _playlists.value = listOf(newPl) + _playlists.value
                            persistPlaylists()
                        }
                        true
                    }
                }
                if (!importWritten) continue
                // v1.0.16: فيديوهات الملفات المتعددة تولَّد مصغّراتها
                // حماسياً بعد دخولها القائمة (تعيش فيها فقط).
                items.filter { it.mediaType == MediaType.VIDEO }
                    .forEach { ensureVideoThumbnail(it) }
                break
            }
        }
    }

    /**
     * ينشئ قائمة ويعيدها (null لاسم فارغ) — حوار «إضافة
     * إلى قائمة» يحتاجها ليضيف المقطع إليها فوراً بدل
     * قائمة فارغة يبحث عنها المستخدم بنفسه (تدقيق P1).
     */
    fun createPlaylist(name: String, description: String): Playlist? {
        val trimmedName = normalizedPlaylistName(name) ?: return null
        val newPl = Playlist(
            id = UUID.randomUUID().toString(),
            name = trimmedName,
            description = description.trim(),
            items = emptyList(),
            checkpoint = null
        )
        _playlists.value = _playlists.value + newPl
        persistPlaylists()
        return newPl
    }

    /**
     * Creates real video playlists directly from validated Gemini sorting plans.
     */
    fun createSmartVideoPlaylists(plans: List<SmartVideoPlaylistPlan>): List<Playlist> {
        if (plans.isEmpty()) return emptyList()
        val videosById = _allVideos.value.associateBy { it.id }
        val created = mutableListOf<Playlist>()
        for (plan in plans) {
            val trimmedName = normalizedPlaylistName(plan.name) ?: continue
            val matchedItems = plan.videoIds.mapNotNull { videosById[it] }.distinctBy { it.id }
            if (matchedItems.isEmpty()) continue
            created.add(
                Playlist(
                    id = UUID.randomUUID().toString(),
                    name = trimmedName,
                    description = plan.description.trim(),
                    items = matchedItems,
                    checkpoint = null
                )
            )
        }
        if (created.isNotEmpty()) {
            _playlists.value = created + _playlists.value
            persistPlaylists()
        }
        return created
    }

    fun renamePlaylist(playlistId: String, newName: String) {
        val trimmedName = normalizedPlaylistName(newName) ?: return
        _playlists.value = _playlists.value.map { pl ->
            if (pl.id == playlistId) pl.copy(name = trimmedName) else pl
        }
        persistPlaylists()
    }

    fun deletePlaylist(playlistId: String) {
        if (playlistId == "fav_playlist" || playlistId == "downloads_playlist") return
        clearSavedCheckpoint(playlistId)
        _playlists.value = _playlists.value.filterNot { it.id == playlistId }
        persistPlaylists()
    }

    /**
     * إضافة يدوية لقائمة — يعيد عدد المضاف فعلاً حتى لا
     * يكذب Toast النجاح عند التكرار/الرفض. الجولة 13
     * (تدقيق P1): «التحميلات» والمجلد المتزامن يرفضان
     * (طبيعتهما)، و«المفضلة» تعني تفضيلاً بعلمه.
     */
    fun addItemsToPlaylist(
        playlistId: String,
        items: List<MediaItemData>
    ): Int {
        if (items.isEmpty()) return 0
        val target = _playlists.value.firstOrNull { it.id == playlistId }
            ?: return 0
        if (!canManuallyAddToPlaylist(target)) return 0
        if (playlistId == FAVORITES_PLAYLIST_ID) {
            var added = 0
            for (item in items) {
                val already = _playlists.value
                    .firstOrNull { it.id == FAVORITES_PLAYLIST_ID }
                    ?.items?.any { sameMediaItem(it, item) } == true
                setFavorite(item, true)
                if (!already) added++
            }
            return added
        }
        val toAdd = playlistItemsToAdd(target.items, items)
        if (toAdd.isEmpty()) return 0
        _playlists.value = _playlists.value.map { pl ->
            if (pl.id == playlistId) {
                pl.copy(items = pl.items + toAdd)
            } else pl
        }
        persistPlaylists()
        return toAdd.size
    }

    fun removeItemFromPlaylist(
        playlistId: String,
        mediaType: MediaType,
        itemId: String
    ) {
        val target = _playlists.value.firstOrNull { it.id == playlistId }
            ?: return
        // «التحميلات»/المتزامنة: الإزالة اليدوية يعيدها
        // الدمج/المزامنة — تُرفض بصدق (تدقيق P1).
        if (!canManuallyRemoveFromPlaylist(target)) return
        if (playlistId == FAVORITES_PLAYLIST_ID) {
            val item = target.items.firstOrNull {
                it.mediaType == mediaType && it.id == itemId
            } ?: return
            setFavorite(item, false)
            return
        }
        // نقطة توقف لمقطع مُزال تُمسح — لا تبقى معروضة
        // بعنوانه والاستئناف يبدأ من الأول (تدقيق P1).
        val remaining = playlistItemsAfterRemoval(
            target.items, mediaType, itemId
        )
        // نقطة التوقف تحمل المعرّف وحده بلا نوع؛ إن بقي
        // مقطع آخر بالمعرّف نفسه (النوع الآخر) فقد تكون
        // نقطته، فلا تُمسح إلا بزوال كل حاملي المعرّف.
        val checkpointGone = target.checkpoint?.trackId == itemId &&
            remaining.none { it.id == itemId }
        if (checkpointGone) {
            clearSavedCheckpoint(playlistId)
        }
        _playlists.value = _playlists.value.map { pl ->
            if (pl.id == playlistId) {
                pl.copy(
                    items = remaining,
                    checkpoint = if (checkpointGone) {
                        null
                    } else {
                        pl.checkpoint
                    }
                )
            } else pl
        }
        persistPlaylists()
    }

    private fun clearSavedCheckpoint(playlistId: String) {
        prefs.edit()
            .remove("cp_trackId_$playlistId")
            .remove("cp_trackTitle_$playlistId")
            .remove("cp_pos_$playlistId")
            .remove("cp_dur_$playlistId")
            .apply()
    }

    fun saveQueueAsPlaylist(name: String) {
        val currentQueue = playback.queue.value
        val trimmedName = normalizedPlaylistName(name) ?: return
        if (currentQueue.isEmpty()) return
        val newPl = Playlist(
            id = UUID.randomUUID().toString(),
            name = trimmedName,
            description = "محفوظة من طابور التشغيل (${currentQueue.size} مقاطع)",
            items = currentQueue
        )
        _playlists.value = _playlists.value + newPl
        persistPlaylists()
    }

    // Sleep Timer — يمرّر إلى SleepTimerManager الذي يعيش في خدمة التشغيل
    // (البند 80). واجهة هذه الدوال لم تتغيّر، فشاشة المشغّل تعمل كما هي.
    fun setSleepTimerDuration(minutes: Int, fadeOut: Boolean = SleepTimerManager.fadeOutEnabled.value) {
        SleepTimerManager.start(minutes, fadeOut)
    }

    fun setSleepTimerEndOfTrack(): Boolean =
        SleepTimerManager.setEndOfTrack(playback.currentMediaItem.value?.id)

    fun cancelSleepTimer() {
        SleepTimerManager.cancel()
    }

    fun addFiveMinutes() {
        SleepTimerManager.addFiveMinutes()
    }

    fun toggleFadeOut() {
        SleepTimerManager.setFadeOutEnabled(!SleepTimerManager.fadeOutEnabled.value)
    }

    // Equalizer controls
    val equalizerState: StateFlow<EqualizerState> by lazy {
        playback.equalizerManager?.equalizerState ?: MutableStateFlow(EqualizerState())
    }

    /** كشف مخرج الصوت الحالي عند فتح المعادل (جولة 22). */
    fun refreshEqualizerOutput() {
        playback.equalizerManager?.refreshOutputKind()
    }

    fun setEqualizerEnabled(enabled: Boolean) {
        playback.equalizerManager?.setEqualizerEnabled(enabled)
    }

    fun selectEqualizerPreset(presetId: String) {
        playback.equalizerManager?.selectPreset(presetId)
    }

    fun setEqualizerBandLevel(bandIndex: Int, levelDb: Int) {
        playback.equalizerManager?.setBandLevel(bandIndex, levelDb)
    }

    fun setBassBoost(percentage: Int) {
        playback.equalizerManager?.setBassBoost(percentage)
    }

    fun setPreampGain(percentage: Int) {
        playback.equalizerManager?.setPreampGain(percentage)
    }

    // Downloader Inspection & WorkManager Actions
    fun setDownloadUrl(url: String) {
        _downloadUrl.value = url
        inspectJob?.cancel()

        val trimmed = url.trim()
        if (trimmed.isBlank()) {
            _isInspectingLink.value = false
            _linkInspection.value = null
            return
        }

        if (!isHttpUrlText(trimmed)) {
            _isInspectingLink.value = false
            _linkInspection.value = null
            return
        }

        inspectionCache.get(trimmed, System.currentTimeMillis())?.let { cached ->
            _isInspectingLink.value = false
            _linkInspection.value = cached
            return
        }

        // الجولة 13 (تدقيق P1): بطاقة الفحص القديمة تُمسح
        // فور بدء فحص رابط مختلف — كانت أزرارها تبقى قابلة
        // للنقر وتنزّل الرابط القديم والحقل يعرض الجديد.
        _linkInspection.value = null
        _isInspectingLink.value = true

        if (detectExternalPlatform(trimmed) != null) {
            // v1.0.21 (الشريحة 5): لا رفض فوري قبل الحلّ — روابط
            // /share/ وfb.watch مبهمة الهوية (لا فيديو ولا صفحة
            // حتى تُحلّ)، والرفض قبل أي طلب شبكة كان سيبقي تدفق
            // علي نفسه يفشل. تُحلّ إعادة التوجيه أولاً في
            // inspectPlatformUrl فيُعرَض الرابط النهائي وسبب
            // الرفض الدقيق؛ بلا شبكة يسقط على تصنيف الملصوق.
            inspectJob = viewModelScope.launch {
                delay(150)
                // الجولة 8: رابط منصة http يُرقَّى https قبل أي طلب.
                inspectPlatformUrl(upgradeKnownPlatformToHttps(trimmed))
            }
            return
        }

        inspectJob = viewModelScope.launch {
            delay(150)
            inspectDirectUrl(trimmed)
        }
    }

    /**
     * الجولة 13 (تدقيق P1) — «إعادة فحص الرابط» فعلاً:
     * تُخلي ذاكرة الفحص بكل مفاتيح النتيجة الحالية ثم
     * تعيد الفحص، فتصل الشبكة حتماً بدل نتيجة مخزنة
     * عمرها حتى 5 دقائق برابط موقّع قديم.
     */
    fun recheckDownloadUrl() {
        val current = _linkInspection.value
        val url = _downloadUrl.value.trim()
            .ifBlank { current?.originUrl?.trim().orEmpty() }
            .ifBlank { current?.url?.trim().orEmpty() }
        if (url.isBlank()) return
        inspectionCache.remove(
            listOfNotNull(
                url,
                current?.url,
                current?.originUrl,
                current?.resolvedUrl
            )
        )
        _linkInspection.value = null
        setDownloadUrl(url)
    }

    // البند 131 (v1.0.8): كشف المنصات الخارجية يعيش الآن في
    // `MediaClassification.kt` (detectExternalPlatform) — مطابقة
    // المضيف لا السلسلة النصية، فيُختبَر دون Android. تستدعيه
    // inspectLink وstartDownload أدناه مباشرةً.

    /**
     * v1.0.21 (الشريحة 5) — فحص رابط منصة: حلّ إعادة التوجيه
     * خطوة صفر، ثم تصنيف الرابط *المحلول* لا الملصوق.
     * محلول إلى منصة → بطاقة رفض بالرابط النهائي وسبب دقيق؛
     * محلول إلى ملف مباشر → يفوز الحلّ ويُفحَص الرابط المحلول
     * كرابط مباشر؛ تعذّر الحلّ (بلا شبكة، DNS، مهلة) → تصنيف
     * الملصوق كما كان. لا تحليل صفحة، لا استخراج، لا كوكيز،
     * لا تسجيل دخول — ترويسات فقط.
     */
    private suspend fun inspectPlatformUrl(url: String) {
        _isInspectingLink.value = true
        _inspectionStep.value = "التعرف على المنصة…"
        try {
            // الجولة 9: رابط قانوني لمنصة مسجَّلة يُستخرَج
            // مباشرة — حلّ التوجيه رحلة شبكة زائدة على
            // شبكة علي الضعيفة ولا يغيّر النتيجة.
            val pastedPlatform = detectExternalPlatform(url)
            if (shouldSkipRedirectResolve(pastedPlatform, url)) {
                when (pastedPlatform) {
                    "Facebook" -> inspectFacebookVideoUrl(url, url)
                    "Instagram" -> inspectInstagramMediaUrl(url, url)
                    "TikTok" -> inspectTikTokVideoUrl(url, url)
                    else -> inspectGenericPlatformUrl(url, url, pastedPlatform!!)
                }
                return
            }
            _inspectionStep.value = "تتبع الرابط إلى وجهته…"
            val resolved = withContext(Dispatchers.IO) { resolveLinkRedirects(url) }
            // الجولة 8: حتى لو حوّل الرابط إلى http لمنصة معروفة يُرقَّى.
            val finalUrl = upgradeKnownPlatformToHttps(resolved.finalUrl)
            val finalPlatform = if (resolved.tooManyRedirects) null else detectExternalPlatform(finalUrl)
            if (finalPlatform == "Facebook") {
                // v1.0.22 (الشريحة B، البوابة A): فيديو فيسبوك
                // القانوني لا يُرفَض — يُستخرَج. أي نتيجة أخرى
                // (رفض التصنيف أو فشل الاستخراج) تملأ بطاقة
                // الرفض برسالة التصنيف الدقيقة، وتملأ
                // inspectFacebookVideoUrl البطاقة بنفسها.
                inspectFacebookVideoUrl(url, finalUrl)
                return
            }
            if (finalPlatform == "Instagram") {
                // v1.0.24 (خطة §8 خطوة 4): منشور إنستغرام
                // يُستخرَج من HTML الصفحة العامة (بلا تسجيل
                // دخول) — لا يُرفَض قبل المحاولة.
                inspectInstagramMediaUrl(url, finalUrl)
                return
            }
            if (finalPlatform == "TikTok") {
                // v1.0.24 (خطة §8 خطوة 4): فيديو تيك توك
                // يُستخرَج من HTML الصفحة العامة (بلا تسجيل
                // دخول) — لا يُرفَض قبل المحاولة.
                inspectTikTokVideoUrl(url, finalUrl)
                return
            }
            if (finalPlatform != null && hasRegisteredExtractor(finalPlatform)) {
                // دعم جميع المنصات العامة (أمر علي
                // 2026-12-12): يوتيوب وإكس وتيليغرام وريديت
                // وفيميو وديلي موشن وساوند كلاود وبنترست
                // وسناب شات وثريدز — استخراج عام بلا تسجيل
                // دخول، ورسالة صادقة عند التعذر.
                inspectGenericPlatformUrl(url, finalUrl, finalPlatform)
                return
            }
            if (finalPlatform != null) {
                _linkInspection.value = LinkInspectionResult(
                    url = url,
                    isSupportedPlatformPage = true,
                    platformName = finalPlatform,
                    suggestedFileName = "",
                    mimeType = null,
                    contentLengthBytes = -1L,
                    supportsRange = false,
                    detectedMediaType = MediaType.VIDEO,
                    resolvedUrl = finalUrl.takeIf { it != url },
                    refusalReason = selectPlatformRefusalReason(finalPlatform, finalUrl)
                )
                _isInspectingLink.value = false
                return
            }
            if (resolved.tooManyRedirects) {
                // سلسلة تجاوزت 5 قفزات: الرابط النهائي غير
                // مؤكَّد — يسقط على تصنيف الملصوق كحالة بلا شبكة.
                val pastedPlatform = detectExternalPlatform(url)
                if (pastedPlatform != null) {
                    _linkInspection.value = LinkInspectionResult(
                        url = url,
                        isSupportedPlatformPage = true,
                        platformName = pastedPlatform,
                        suggestedFileName = "",
                        mimeType = null,
                        contentLengthBytes = -1L,
                        supportsRange = false,
                        detectedMediaType = MediaType.VIDEO,
                        refusalReason = selectPlatformRefusalReason(pastedPlatform, url)
                    )
                    _isInspectingLink.value = false
                    return
                }
            }
            // إعادة التوجيه إلى ملف مباشر تفوز: يُفحَص الرابط
            // المحلول كرابط مباشر (inspectDirectUrl يملأ البطاقة
            // ويصفّر _isInspectingLink بنفسه).
            inspectDirectUrl(
                finalUrl,
                // البند 2074: أصل الرابط هو رابط المنصة
                // الملصوق — بدونه لا تطابق نتيجة الفحص
                // طلب إعادة التحميل فيعلق حوارها على
                // فشل/إعادة بلا خيارات أبداً.
                originUrl = url,
                cacheKey = url
            )
        } catch (e: CancellationException) {
            // الجولة 13 (تدقيق P1): إلغاء فحص قديم لا يُبتلَع
            // فيكتب نتيجة رفض/فشل فوق فحص أحدث ويطفئ مؤشره.
            throw e
        } catch (_: Exception) {
            // بلا شبكة (أو DNS/مهلة): الحلّ مستحيل — تصنيف
            // الملصوق كما كان، بالسبب الدقيق لرابطه.
            val pastedPlatform = detectExternalPlatform(url)
            if (pastedPlatform != null) {
                // v1.0.22 (حكم 13 — مضاف في الإكمال): فيديو
                // فيسبوك قانوني بلا شبكة — الحلّ مستحيل لا
                // الاستخراج مرفوض، فالرسالة الصادقة F-6 مع
                // إعادة فحص، لا نص v1.0.21 (i) «لا يستخرج
                // حالياً» الذي صار كاذباً بعد الشريحة B.
                // غير القانوني يبقى على سبب v1.0.21 الدقيق.
                val isOfflineCanonicalFacebookVideo =
                    hasRegisteredExtractor(pastedPlatform) &&
                        isCanonicalVideoUrl(pastedPlatform, url)
                _linkInspection.value = LinkInspectionResult(
                    url = url,
                    isSupportedPlatformPage = true,
                    platformName = pastedPlatform,
                    suggestedFileName = "",
                    mimeType = null,
                    contentLengthBytes = -1L,
                    supportsRange = false,
                    detectedMediaType = MediaType.VIDEO,
                    refusalReason = if (isOfflineCanonicalFacebookVideo) {
                        facebookFailureMessage(FacebookFailureKind.NETWORK_FAILURE)
                    } else {
                        selectPlatformRefusalReason(pastedPlatform, url)
                    },
                    showRecheck = isOfflineCanonicalFacebookVideo
                )
            } else {
                _linkInspection.value = probeFailureResult(
                    url,
                    extractFileName(url, null, null),
                    MediaType.VIDEO
                )
            }
            _isInspectingLink.value = false
        }
    }

    /**
     * v1.0.22 (الشريحة B، البوابة A) — فحص فيديو فيسبوك بعد
     * حلّه: التصنيف أولاً (الدرز `facebookGateOutcome`)، ثم
     * الاستخراج. نجاح الاستخراج → فحص أحجام الخيارين ثم
     * تغذية الافتراضي (SD) إلى `inspectDirectUrl` مع
     * الخيارات والعنوان؛ فشل الاستخراج → بطاقة رفض برسالة
     * التصنيف، مع زر إعادة فحص لـ V-1/F-5/F-6، وعدّاد F-4.
     * الاستخراج حاجب فيُستدعى من Dispatchers.IO. رفض
     * التصنيف (تسجيل دخول/ليس فيديو/مختصر) لا يستخرج أبداً.
     */
    private suspend fun inspectFacebookVideoUrl(pastedUrl: String, canonicalUrl: String) {
        when (val gate = facebookGateOutcome("Facebook", canonicalUrl)) {
            is FacebookGateOutcome.Refuse -> {
                _linkInspection.value = LinkInspectionResult(
                    url = pastedUrl,
                    isSupportedPlatformPage = true,
                    platformName = "Facebook",
                    suggestedFileName = "",
                    mimeType = null,
                    contentLengthBytes = -1L,
                    supportsRange = false,
                    detectedMediaType = MediaType.VIDEO,
                    resolvedUrl = canonicalUrl.takeIf { it != pastedUrl },
                    refusalReason = gate.reason
                )
                _isInspectingLink.value = false
                return
            }
            is FacebookGateOutcome.ResolveToDirect -> {
                // الجولة 14 (تدقيق P1): ميزانية زمنية واحدة
                // للاستخراج وفحص الأحجام معاً — لا دقائق
                // «جاري فحص الرابط» على شبكة ضعيفة.
                val deadlineMs = System.currentTimeMillis() +
                    FACEBOOK_INSPECT_BUDGET_MS
                val outcome = withContext(Dispatchers.IO) {
                    extractFacebookVideo(
                        gate.url, inAppBrowserCookies, deadlineMs
                    ) { step -> _inspectionStep.value = step }
                }
                when (outcome) {
                    is FacebookPageOutcome.Resolved -> {
                        // v1.0.86: البطاقة تظهر فور اكتمال
                        // الجودات — فحص الأحجام (HEAD لكل
                        // خيار) كان يحجبها ثوانيَ على شبكة
                        // ضعيفة. الأحجام تُجلب بالتوازي بعد
                        // العرض وتُملأ في البطاقة نفسها.
                        _inspectionStep.value = "ظهرت الجودات — جلب أحجامها…"
                        val sizedOptions = outcome.options
                        val defaultOption = selectDefaultQualityOption(sizedOptions)
                        if (defaultOption == null) {
                            // بلا خيار فيديو أصلاً (لا يحدث بعد
                            // Resolved — دفاع عمقي): N-2 صادقة.
                            _linkInspection.value = LinkInspectionResult(
                                url = pastedUrl,
                                isSupportedPlatformPage = true,
                                platformName = "Facebook",
                                suggestedFileName = "",
                                mimeType = null,
                                contentLengthBytes = -1L,
                                supportsRange = false,
                                detectedMediaType = MediaType.VIDEO,
                                resolvedUrl = canonicalUrl.takeIf { it != pastedUrl },
                                refusalReason = facebookFailureMessage(FacebookFailureKind.NO_VIDEO_FOUND)
                            )
                            _isInspectingLink.value = false
                            return
                        }
                        // تغذية الافتراضي إلى الفحص المباشر —
                        // هو يملأ البطاقة ويصفّر _isInspectingLink.
                        // v1.0.23 (580): الأصل (`gate.url`) يُمرَّر
                        // معه — هو ما يُحفَظ في العنصر عند التنزيل.
                        inspectDirectUrl(
                            defaultOption.url,
                            resolvedOptions = sizedOptions,
                            resolvedTitle = outcome.title,
                            originUrl = gate.url,
                            sourceChannel = outcome.channel.orEmpty(),
                            thumbnailUrl = outcome.thumbnailUrl.orEmpty(),
                            platformName = "Facebook",
                            cacheKey = pastedUrl
                        )
                        viewModelScope.launch {
                            val probed = withContext(Dispatchers.IO) {
                                probeFacebookOptionSizes(
                                    outcome.options,
                                    System.currentTimeMillis() +
                                        FACEBOOK_INSPECT_BUDGET_MS
                                )
                            }
                            val current = _linkInspection.value
                            if (current != null &&
                                current.resolvedOptions.map { it.url } ==
                                outcome.options.map { it.url }
                            ) {
                                val updated = current.copy(
                                    resolvedOptions = probed,
                                    contentLengthBytes = probed
                                        .firstOrNull { it.url == current.url }
                                        ?.sizeBytes
                                        ?: current.contentLengthBytes
                                )
                                _linkInspection.value = updated
                                inspectionCache.putAll(
                                    listOf(
                                        current.url, gate.url, pastedUrl
                                    ),
                                    updated,
                                    System.currentTimeMillis()
                                )
                            }
                        }
                    }
                    is FacebookPageOutcome.Failed -> {
                        // الجولة 16 (حزمة C): عدّاد فشل
                        // المحلّل يُقرأ أخيراً — عند التصعيد
                        // رسالة بإرشاد عملي لا وعد وحده.
                        val parserEscalated =
                            outcome.kind == FacebookFailureKind.PAGE_STRUCTURE_CHANGED &&
                                recordFacebookParserFailure(getApplication<Application>())
                        _linkInspection.value = LinkInspectionResult(
                            url = pastedUrl,
                            isSupportedPlatformPage = true,
                            platformName = "Facebook",
                            suggestedFileName = "",
                            mimeType = null,
                            contentLengthBytes = -1L,
                            supportsRange = false,
                            detectedMediaType = MediaType.VIDEO,
                            resolvedUrl = canonicalUrl.takeIf { it != pastedUrl },
                            refusalReason = if (parserEscalated) {
                                facebookParserFailureMessage(escalated = true)
                            } else {
                                facebookFailureMessage(outcome.kind)
                            },
                            showRecheck = facebookFailureShowsRecheck(outcome.kind)
                        )
                        _isInspectingLink.value = false
                    }
                }
            }
        }
    }

    /**
     * v1.0.24 (خطة §8 خطوة 4) — فحص منشور إنستغرام بعد
     * حلّه: رابط منشور قانوني (`/p/` أو `/reel/` أو
     * `/tv/`) يُستخرَج من HTML الصفحة العامة (بلا تسجيل
     * دخول)؛ غير القانوني → بطاقة رفض بالسبب الدقيق.
     * نجاح الاستخراج → تغذية الخيار الأول إلى
     * `inspectDirectUrl` مع العنوان والأصل (للاستئناف)؛
     * فشل الاستخراج → بطاقة رفض برسالة التصنيف، مع زر
     * إعادة فحص لشبكة/رفض فقط. الاستخراج حاجب فيُستدعى
     * من Dispatchers.IO.
     */
    private suspend fun inspectInstagramMediaUrl(pastedUrl: String, canonicalUrl: String) {
        if (!isCanonicalVideoUrl("Instagram", canonicalUrl)) {
            _linkInspection.value = LinkInspectionResult(
                url = pastedUrl,
                isSupportedPlatformPage = true,
                platformName = "Instagram",
                suggestedFileName = "",
                mimeType = null,
                contentLengthBytes = -1L,
                supportsRange = false,
                detectedMediaType = MediaType.VIDEO,
                resolvedUrl = canonicalUrl.takeIf { it != pastedUrl },
                refusalReason = instagramFailureMessage(InstagramFailureKind.NOT_SINGLE_MEDIA)
            )
            _isInspectingLink.value = false
            return
        }
        val outcome = withContext(Dispatchers.IO) { extractInstagramMedia(canonicalUrl) }
        when (outcome) {
            is InstagramPageOutcome.Resolved -> {
                val defaultOption = selectDefaultQualityOption(outcome.options)
                    ?: outcome.options.firstOrNull()
                if (defaultOption == null) {
                    _linkInspection.value = LinkInspectionResult(
                        url = pastedUrl,
                        isSupportedPlatformPage = true,
                        platformName = "Instagram",
                        suggestedFileName = "",
                        mimeType = null,
                        contentLengthBytes = -1L,
                        supportsRange = false,
                        detectedMediaType = MediaType.VIDEO,
                        resolvedUrl = canonicalUrl.takeIf { it != pastedUrl },
                        refusalReason = instagramFailureMessage(InstagramFailureKind.NO_MEDIA_FOUND)
                    )
                    _isInspectingLink.value = false
                    return
                }
                inspectDirectUrl(
                    defaultOption.url,
                    resolvedOptions = outcome.options,
                    resolvedTitle = outcome.title,
                    originUrl = canonicalUrl,
                    sourceChannel = outcome.channel.orEmpty(),
                    thumbnailUrl = outcome.thumbnailUrl.orEmpty(),
                    platformName = "Instagram",
                    cacheKey = pastedUrl
                )
            }
            is InstagramPageOutcome.Failed -> {
                _linkInspection.value = LinkInspectionResult(
                    url = pastedUrl,
                    isSupportedPlatformPage = true,
                    platformName = "Instagram",
                    suggestedFileName = "",
                    mimeType = null,
                    contentLengthBytes = -1L,
                    supportsRange = false,
                    detectedMediaType = MediaType.VIDEO,
                    resolvedUrl = canonicalUrl.takeIf { it != pastedUrl },
                    refusalReason = instagramFailureMessage(outcome.kind),
                    showRecheck = instagramFailureShowsRecheck(outcome.kind)
                )
                _isInspectingLink.value = false
            }
        }
    }

    /**
     * v1.0.24 (خطة §8 خطوة 4) — فحص فيديو تيك توك بعد
     * حلّه: رابط فيديو قانوني (`/@user/video/<id>`)
     * يُستخرَج من HTML الصفحة العامة (بلا تسجيل دخول)؛
     * غير القانوني → بطاقة رفض بالسبب الدقيق. نجاح
     * الاستخراج → تغذية الخيار الأول إلى `inspectDirectUrl`
     * مع العنوان والأصل (للاستئناف)؛ فشل الاستخراج →
     * بطاقة رفض برسالة التصنيف، مع زر إعادة فحص لشبكة/
     * رفض فقط. الاستخراج حاجب فيُستدعى من Dispatchers.IO.
     */
    private suspend fun inspectTikTokVideoUrl(pastedUrl: String, canonicalUrl: String) {
        if (!isCanonicalVideoUrl("TikTok", canonicalUrl)) {
            _linkInspection.value = LinkInspectionResult(
                url = pastedUrl,
                isSupportedPlatformPage = true,
                platformName = "TikTok",
                suggestedFileName = "",
                mimeType = null,
                contentLengthBytes = -1L,
                supportsRange = false,
                detectedMediaType = MediaType.VIDEO,
                resolvedUrl = canonicalUrl.takeIf { it != pastedUrl },
                refusalReason = tikTokFailureMessage(TikTokFailureKind.NOT_SINGLE_VIDEO)
            )
            _isInspectingLink.value = false
            return
        }
        val outcome = withContext(Dispatchers.IO) { extractTikTokVideo(canonicalUrl) }
        when (outcome) {
            is TikTokPageOutcome.Resolved -> {
                val defaultOption = selectDefaultQualityOption(outcome.options)
                    ?: outcome.options.firstOrNull()
                if (defaultOption == null) {
                    _linkInspection.value = LinkInspectionResult(
                        url = pastedUrl,
                        isSupportedPlatformPage = true,
                        platformName = "TikTok",
                        suggestedFileName = "",
                        mimeType = null,
                        contentLengthBytes = -1L,
                        supportsRange = false,
                        detectedMediaType = MediaType.VIDEO,
                        resolvedUrl = canonicalUrl.takeIf { it != pastedUrl },
                        refusalReason = tikTokFailureMessage(TikTokFailureKind.NO_VIDEO_FOUND)
                    )
                    _isInspectingLink.value = false
                    return
                }
                inspectDirectUrl(
                    defaultOption.url,
                    resolvedOptions = outcome.options,
                    resolvedTitle = outcome.title,
                    originUrl = canonicalUrl,
                    // اسم مستخدم تيك توك في الرابط نفسه إن
                    // لم تحمله الصفحة.
                    sourceChannel = outcome.channel
                        ?: tikTokChannelFromUrl(canonicalUrl).orEmpty(),
                    thumbnailUrl = outcome.thumbnailUrl.orEmpty(),
                    platformName = "TikTok",
                    cacheKey = pastedUrl
                )
            }
            is TikTokPageOutcome.Failed -> {
                _linkInspection.value = LinkInspectionResult(
                    url = pastedUrl,
                    isSupportedPlatformPage = true,
                    platformName = "TikTok",
                    suggestedFileName = "",
                    mimeType = null,
                    contentLengthBytes = -1L,
                    supportsRange = false,
                    detectedMediaType = MediaType.VIDEO,
                    resolvedUrl = canonicalUrl.takeIf { it != pastedUrl },
                    refusalReason = tikTokFailureMessage(outcome.kind),
                    showRecheck = tikTokFailureShowsRecheck(outcome.kind)
                )
                _isInspectingLink.value = false
            }
        }
    }


    /**
     * دعم جميع المنصات العامة (أمر علي 2026-12-12): فحص
     * رابط منصة عامة بعد حلّه. غير القانوني → رفض دقيق؛
     * نجاح الاستخراج → تغذية الافتراضي إلى
     * `inspectDirectUrl` باسم «القناة - العنوان» (يخدم
     * مجلد الشخص) والأصل للاستئناف؛ الفشل → بطاقة
     * برسالة التصنيف الصادقة.
     */
    private suspend fun inspectGenericPlatformUrl(
        pastedUrl: String,
        canonicalUrl: String,
        platform: String
    ) {
        _inspectionStep.value = "الاتصال بـ$platform وقراءة بيانات الفيديو…"
        if (!isCanonicalVideoUrl(platform, canonicalUrl)) {
            _linkInspection.value = LinkInspectionResult(
                url = pastedUrl,
                isSupportedPlatformPage = true,
                platformName = platform,
                suggestedFileName = "",
                mimeType = null,
                contentLengthBytes = -1L,
                supportsRange = false,
                detectedMediaType = MediaType.VIDEO,
                resolvedUrl = canonicalUrl.takeIf { it != pastedUrl },
                refusalReason = platformFailureMessage(
                    platform, PlatformFailureKind.NOT_SINGLE_VIDEO
                )
            )
            _isInspectingLink.value = false
            return
        }
        val outcome = withContext(Dispatchers.IO) {
            extractGenericPlatform(platform, canonicalUrl)
        }
        when (outcome) {
            is PlatformMediaOutcome.Resolved -> {
                val defaultOption = selectDefaultQualityOption(outcome.options)
                    ?: outcome.options.firstOrNull()
                if (defaultOption == null) {
                    _linkInspection.value = LinkInspectionResult(
                        url = pastedUrl,
                        isSupportedPlatformPage = true,
                        platformName = platform,
                        suggestedFileName = "",
                        mimeType = null,
                        contentLengthBytes = -1L,
                        supportsRange = false,
                        detectedMediaType = MediaType.VIDEO,
                        resolvedUrl = canonicalUrl.takeIf { it != pastedUrl },
                        refusalReason = platformFailureMessage(
                            platform, PlatformFailureKind.NO_VIDEO_FOUND
                        )
                    )
                    _isInspectingLink.value = false
                    return
                }
                inspectDirectUrl(
                    defaultOption.url,
                    resolvedOptions = outcome.options,
                    resolvedTitle = platformDownloadTitle(outcome.author, outcome.title),
                    originUrl = canonicalUrl,
                    // الجولة 14 (تدقيق P1): قناة المنصة العامة
                    // تصل sourceChannel فعلاً — كانت تضيع فلا
                    // مجلد شخص إلا فيسبوك/إنستغرام/تيك توك.
                    sourceChannel = cleanChannelName(outcome.author).orEmpty(),
                    resolvedExtension = if (
                        defaultOption.quality == FacebookVideoQuality.AUDIO_ONLY
                    ) "m4a" else "mp4",
                    thumbnailUrl = outcome.thumbnailUrl.orEmpty(),
                    platformName = platform,
                    cacheKey = pastedUrl
                )
            }
            is PlatformMediaOutcome.Failed -> {
                _linkInspection.value = LinkInspectionResult(
                    url = pastedUrl,
                    isSupportedPlatformPage = true,
                    platformName = platform,
                    suggestedFileName = "",
                    mimeType = null,
                    contentLengthBytes = -1L,
                    supportsRange = false,
                    detectedMediaType = MediaType.VIDEO,
                    resolvedUrl = canonicalUrl.takeIf { it != pastedUrl },
                    refusalReason = platformFailureMessage(platform, outcome.kind, outcome.detail),
                    showRecheck = platformFailureShowsRecheck(outcome.kind)
                )
                _isInspectingLink.value = false
            }
        }
    }

    /** v1.0.21 (الشريحة 5) — نتيجة حلّ إعادة التوجيه: الرابط النهائي وعدد القفزات وهل تجاوز الحدّ. */
    private data class RedirectResolution(
        val finalUrl: String,
        val redirectCount: Int,
        val tooManyRedirects: Boolean
    )

    /**
     * v1.0.21 (الشريحة 5) — حلّ إعادة التوجيه بترويسات فقط:
     * حلقة HEAD يدوية بلا followRedirects (لضبط حدّ 5 قفزات
     * بدقة — الافتراضي 20)، ثم محاولة GET واحدة — ترويسات
     * فقط والجسم يُغلَق دون قراءة — إن بقي الرابط رابط
     * مشاركة (قد لا يحرّك HEAD روابط /share/ لدى Meta).
     * مهلة إجمالية 10 ثوانٍ كسقف زمني حقيقي (جولة إصلاح
     * v1.0.21، QA شرط 3): كل قفزة تُبنى بعميل جديد مهلته
     * `callTimeout` مشتقة من الميزانية المتبقية حتى الموعد
     * النهائي (الدرز `redirectCallTimeoutMs`)، فلا قفزة
     * تتجاوز ما بقي من الـ 10 ثوانٍ — لا فحص بين القفزات
     * فقط. تجاوز الموعد يرمي IOException فيسقط المتصل على
     * تصنيف الملصوق.
     * لا يُقرأ أي جسم ولا يُحلَّل أي محتوى صفحة.
     */
    private fun resolveLinkRedirects(url: String): RedirectResolution {
        val deadlineMs = System.currentTimeMillis() + LINK_RESOLVE_TIMEOUT_MS
        val headResult = followRedirectsOnce(url, 0, deadlineMs, useGet = false)
        if (headResult.tooManyRedirects) return headResult
        if (isShareLinkUrl(headResult.finalUrl)) {
            return followRedirectsOnce(
                headResult.finalUrl,
                headResult.redirectCount,
                deadlineMs,
                useGet = true
            )
        }
        return headResult
    }

    private fun followRedirectsOnce(
        startUrl: String,
        startHops: Int,
        deadlineMs: Long,
        useGet: Boolean
    ): RedirectResolution {
        var current = startUrl
        var hops = startHops
        while (hops < MAX_LINK_REDIRECTS) {
            // v1.0.24 (خطة §8 خطوة 1) — فكّ تغليف الروابط
            // القصيرة/المغلَّفة قبل كل قفزة: `share/r` و`l.php`
            // وصفحة `/login` (معامل `next`) و`m.facebook.com` →
            // `www`. كل فكّ يغيّر الرابط يُحسَب قفزة (فلا حلقة
            // أبداً — الفكّ نفسه غير متكرر الأثر)، ثم يُعاد
            // الطلب على الرابط المفكوك.
            val unwrapped = preferDesktopFacebookHost(
                unwrapLoginNext(unwrapShareUrl(current))
            )
            if (unwrapped != current) {
                current = unwrapped
                hops++
                continue
            }
            // سقف زمني حقيقي: مهلة القفزة = ما بقي من الميزانية.
            // 0 أو أقل تعني انتهاء الميزانية — نرمي قبل بناء
            // العميل، لأن callTimeout(0) في OkHttp تعني «بلا مهلة».
            val nowMs = System.currentTimeMillis()
            val remainingMs = redirectCallTimeoutMs(deadlineMs, nowMs)
            if (remainingMs <= 0L) {
                throw java.io.IOException("redirect resolution timed out")
            }
            val hopClient = OkHttpClient.Builder()
                .connectTimeout(remainingMs, TimeUnit.MILLISECONDS)
                .readTimeout(remainingMs, TimeUnit.MILLISECONDS)
                .callTimeout(remainingMs, TimeUnit.MILLISECONDS)
                .followRedirects(false)
                .build()
            val requestBuilder = Request.Builder()
                .url(current)
            // v1.0.24 — طلب متصفح كامل لا «MediaPlayerAndroid»:
            // فيسبوك/إنستغرام/تيك توك تردّ على وكيل مجهول
            // بصفحة تسجيل أو رفض؛ وكيل سطح مكتب + sec-fetch
            // يعطي الصفحة العامة.
            for ((name, value) in browserRequestHeaders()) {
                requestBuilder.header(name, value)
            }
            if (useGet) requestBuilder.get() else requestBuilder.head()
            val response = hopClient.newCall(requestBuilder.build()).execute()
            val code = response.code
            val location = response.header("Location")
            // جسم GET لا يُقرأ أبداً — يُغلَق (يُهمَل) دون تحليل.
            response.close()
            if (code in 300..399 && !location.isNullOrBlank()) {
                current = resolveRedirectLocation(current, location)
                hops++
            } else {
                return RedirectResolution(current, hops, false)
            }
        }
        return RedirectResolution(current, hops, true)
    }

    /**
     * v1.0.22 (الشريحة B، حكم 2) — معاملان افتراضيان
     * للخيارات المحلولة والعنوان: البوابة A تمرّرهما فيغذي
     * الفحص المباشر البطاقة بهما؛ وكل موقع استدعاء قائم
     * يبقى بلا مساس. اسم الملف المقترَح لرابط محلول هو
     * العنوان المعقَّم + `.mp4` بدل اسم التجزئة في رابط fbcdn.
     */
    private suspend fun inspectDirectUrl(
        url: String,
        resolvedOptions: List<ResolvedMediaOption> = emptyList(),
        resolvedTitle: String? = null,
        // v1.0.23 (580) — أصل فيسبوك ("gate.url")؛ "" لغيره.
        originUrl: String = "",
        // امتداد اسم الملف المحلول: mp4 للفيديو، m4a
        // لصوت فقط (ساوند كلاود).
        resolvedExtension: String = "mp4",
        // مجلد الشخص — اسم قناة المصدر؛ "" إن لم يُعرَف.
        sourceChannel: String = "",
        // الجولة 3 — رابط غلاف المنصة؛ "" إن لم يُعرَف.
        thumbnailUrl: String = "",
        // الجولة 13 (تدقيق P1): اسم المنصة الحقيقي للبطاقة
        // (كان يضيع ويظهر «رابط مباشر» لكل منصة)، ومفتاح
        // ذاكرة إضافي هو الرابط الملصوق قبل حلّ توجيهه.
        platformName: String = "رابط مباشر",
        cacheKey: String = ""
    ) {
        _isInspectingLink.value = true
        if (resolvedOptions.isEmpty()) {
            _inspectionStep.value = "فحص الملف وحجمه…"
        }
        // الجولة 9: خيارات محلولة من الاستخراج تكفي لبناء
        // البطاقة — HEAD أخير على رابط الخيار رحلة شبكة
        // زائدة (الحجم والنوع معروفان من الاستخراج).
        if (resolvedOptions.isNotEmpty()) {
            val defaultOption = selectDefaultQualityOption(resolvedOptions)
                ?: resolvedOptions.first()
            val isAudio = defaultOption.quality ==
                FacebookVideoQuality.AUDIO_ONLY
            // الامتداد والميم من رابط الخيار نفسه لا مفروضان
            // mp4/m4a (تدقيق P1) — إلا إن مرّر المستدعي
            // امتداداً غير الافتراضي صراحة.
            val extension = if (resolvedExtension != "mp4") {
                resolvedExtension
            } else {
                resolvedMediaExtension(defaultOption.url, isAudio)
            }
            val result = LinkInspectionResult(
                url = url,
                isSupportedPlatformPage = false,
                platformName = platformName,
                suggestedFileName = resolvedTitle
                    ?.takeIf { it.isNotBlank() }
                    ?.let { "$it.$extension" }
                    ?: extractFileName(url, null, null),
                mimeType = mimeTypeForExtension(extension)
                    ?: if (isAudio) "audio/mp4" else "video/mp4",
                contentLengthBytes = defaultOption.sizeBytes,
                // لا ادعاء استئناف بلا فحص Range فعلي —
                // العامل يتحقق عند التحميل (تدقيق P1).
                supportsRange = false,
                detectedMediaType = if (isAudio) {
                    MediaType.AUDIO
                } else {
                    MediaType.VIDEO
                },
                resolvedOptions = resolvedOptions,
                resolvedTitle = resolvedTitle,
                originUrl = originUrl,
                sourceChannel = sourceChannel,
                thumbnailUrl = thumbnailUrl
            )
            _linkInspection.value = result
            inspectionCache.putAll(
                listOf(url, originUrl, cacheKey),
                result,
                System.currentTimeMillis()
            )
            _isInspectingLink.value = false
            return
        }
        val result = withContext(Dispatchers.IO) {
            try {
                val probe = probeDirectUrlHeaders(url)
                // البند 833: ردّ نهائي غير ناجح (404/410/500
                // ولو بترويسات فيديو) فشل فحص صادق — نتيجة
                // بـerrorNote فلا تُخزَّن في ذاكرة الفحص
                // (InspectionCache يرفضها) ولا زر تنزيل مفعّل.
                if (probe.failed) {
                    val fallbackName = resolvedTitle
                        ?.takeIf { it.isNotBlank() }
                        ?.let { "$it.$resolvedExtension" }
                        ?: extractFileName(url, null, null)
                    val failedIsAudio =
                        classifyMediaByExtension(fallbackName) ==
                            MediaType.AUDIO
                    return@withContext probeFailureResult(
                        url,
                        fallbackName,
                        if (failedIsAudio) {
                            MediaType.AUDIO
                        } else {
                            MediaType.VIDEO
                        }
                    ).copy(
                        originUrl = originUrl,
                        sourceChannel = sourceChannel,
                        thumbnailUrl = thumbnailUrl
                    )
                }
                val mime = probe.mimeType
                val length = probe.contentLengthBytes
                val acceptRanges = probe.acceptRanges
                val disposition = probe.contentDisposition

                val isHtml = mime?.startsWith("text/html", true) == true
                // v1.0.13 (203): نوع الوسائط من نوع MIME نفسه يُمرَّر
                // إلى التسمية، فصوت بلا امتداد معروف يُسمَّى mp3 لا mp4.
                val mimeMediaType = when {
                    mime?.startsWith("audio/", true) == true -> MediaType.AUDIO
                    mime?.startsWith("video/", true) == true -> MediaType.VIDEO
                    else -> null
                }
                val rawFileName =
                    extractFileName(url, disposition, mime, mimeMediaType)
                // الجولة 14: قائمة HLS (بلاحقة أو بنوعها)
                // محتواها الملصوق فيديو — اسمها .mp4 بصدق
                // لا .m3u8 لنص قائمة لن يُحفَظ.
                val fileName = if (
                    isHlsPlaylistUrl(url) || isHlsContentType(mime)
                ) {
                    hlsDownloadFileName(rawFileName)
                } else {
                    rawFileName
                }
                val isAudio = classifyMedia(fileName, mime ?: "") == MediaType.AUDIO

                LinkInspectionResult(
                    url = url,
                    isSupportedPlatformPage = false,
                    platformName = if (isHtml) "صفحة ويب" else "رابط مباشر",
                    // v1.0.22: لرابط محلول يُسمَّى الملف بالعنوان
                    // لا بتجزئة fbcdn؛ ولغيره كما كان.
                    suggestedFileName = resolvedTitle?.takeIf { it.isNotBlank() }?.let { "$it.$resolvedExtension" }
                        ?: fileName,
                    mimeType = mime,
                    contentLengthBytes = length,
                    supportsRange = acceptRanges,
                    detectedMediaType = if (isAudio) MediaType.AUDIO else MediaType.VIDEO,
                    errorNote = if (isHtml) "الرابط يشير إلى صفحة HTML وليس ملف فيديو أو صوت مباشر." else null,
                    resolvedOptions = resolvedOptions,
                    resolvedTitle = resolvedTitle,
                    originUrl = originUrl,
                    sourceChannel = sourceChannel,
                    thumbnailUrl = thumbnailUrl
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // v1.0.21 (الشريحة 2): الخادم لم يُبلَغ أصلاً —
                // الأزرار تتعطل مع ملاحظة صادقة (الدرز النقي
                // probeFailureResult)، بدل أن تبقى مفعّلة
                // كأن الرابط موثَّق ثم يفشل في العامل.
                // v1.0.22: لرابط محلول يبقى الاسم عنواناً لا
                // تجزئةً حتى في الفشل (الخيارات تسقط هنا —
                // إعادة الفحص تعيد الاستخراج كاملاً).
                val fallbackName = resolvedTitle?.takeIf { it.isNotBlank() }?.let { "$it.$resolvedExtension" }
                    ?: extractFileName(url, null, null)
                val isAudio = classifyMediaByExtension(fallbackName) == MediaType.AUDIO
                probeFailureResult(
                    url,
                    fallbackName,
                    if (isAudio) MediaType.AUDIO else MediaType.VIDEO
                    // v1.0.23 (580): الأصل يُحمَل حتى في الفشل —
                    // البطاقة نفسها لا تنزّل منه، لكنه لا يضيع بصمت.
                ).copy(originUrl = originUrl, sourceChannel = sourceChannel, thumbnailUrl = thumbnailUrl)
            }
        }
        _linkInspection.value = result
        inspectionCache.putAll(
            listOf(url, originUrl, cacheKey),
            result,
            System.currentTimeMillis()
        )
        _isInspectingLink.value = false
    }

    /**
     * v1.0.21 — صار internal ويُفوَّض إلى الدرز النقي
     * [extractDownloadFileName] (تحليل مسار نصي خالص بدل
     * `Uri.lastPathSegment`) — فيُختبر مباشرةً دون ViewModel.
     * مواقع الاستدعاء بلا مساس.
     */
    internal fun extractFileName(
        url: String,
        contentDisposition: String?,
        mime: String?,
        mediaType: MediaType? = null
    ): String = extractDownloadFileName(url, contentDisposition, mime, mediaType)

    fun startDownload(
        url: String,
        mediaType: MediaType,
        customFileName: String? = null,
        // v1.0.22 — حجم معروف من الفحص (خيار فيسبوك مختار):
        // البحث عن الفحص بمطابقة الرابط يُفوِّت رابط HD،
        // فيُمرَّر حجمه هنا ليُحفَظ في العنصر. -1 = غير معروف.
        knownTotalBytes: Long = -1L,
        // v1.0.23 (580) — أصل فيسبوك ("" لغيره): يُحفَظ في
        // العنصر ليُعاد الاستخراج منه عند الاستئناف.
        originUrl: String = "",
        // v1.0.24 (خطة §8 خطوة 5) — خيار DASH بصوت منفصل:
        // رابط الصوت وحاجة الدمج وانتهاء صلاحية الرابط
        // الموقَّع (0 = غير معروف). تُحفَظ في العنصر.
        audioUrl: String? = null,
        needsAudioMux: Boolean = false,
        expiresAtMs: Long = 0L,
        // مجلد الشخص — اسم قناة المصدر يُحفَظ في العنصر.
        sourceChannel: String = "",
        // الجولة 3 — رابط غلاف المنصة يُحفَظ في العنصر.
        thumbnailUrl: String = "",
        // الجولة 12 (P0): طلب صوت مصدره فيديو قابل للفصل
        // (خيار منصة غير فيسبوك أو رابط مباشر) — يُفصَل
        // صوته إلى .m4a عند الاكتمال بدل بقاء فيديو كامل
        // في مكتبة الصوت.
        needsAudioSplit: Boolean = false,
        // الجولة 14 (تدقيق P1): هدف ارتفاع درجة HLS.
        hlsTargetHeight: Int = 0,
        // الجولة 17: هوية الوسيط المختار من وسائط متعددة.
        mediaLabel: String = "",
        // دفعة 5: نسخة إضافية مقصودة لا تُدمج.
        allowDuplicateCopy: Boolean = false
    ) {
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("http://", true) && !cleanUrl.startsWith("https://", true)) return
        // البند 131 (v1.0.8): لا عودة صامتة عند رفض رابط منصة خارجية —
        // تُملأ نتيجة الفحص ببطاقة المنصة نفسها التي تعرضها شاشة
        // التنزيل (رابط منصة خارجية + سبب المنع + زر فتح في المتصفح)،
        // فيرى المستخدم لماذا لم يبدأ التحميل بدل أن يبدو الزر ميتاً.
        // v1.0.22 (البوابة B، حكم 3): رابط محلول (شكله
        // `https` + `*.xx.fbcdn.net` + `.mp4` + استعلام) لا
        // يُرفَض ثانيةً أبداً — فحص الشكل وحده، بلا حلّ هنا
        // لأن startDownload متزامنة والمحلِّل معلَّق (suspend).
        // الجولة 12 (P0): كذلك رابط ملف مستخرَج من Drive/
        // Dropbox/Archive.org/Streamable/Reddit — مضيفه
        // مصنَّف منصة فكانت البوابة ترفضه بعد استخراج ناجح
        // برسالة «تعذّر استخراجه» الكاذبة. القبول بشكل ملف
        // الوسائط الصارم وحده (isExtractedPlatformMediaUrl)؛
        // صفحة المنصة تبقى مرفوضة كما كانت.
        val rejectedPlatform = detectExternalPlatform(cleanUrl)
        if (rejectedPlatform != null && !isResolvedMediaUrl(cleanUrl) &&
            !isExtractedPlatformMediaUrl(cleanUrl)
        ) {
            _linkInspection.value = LinkInspectionResult(
                url = cleanUrl,
                isSupportedPlatformPage = true,
                platformName = rejectedPlatform,
                suggestedFileName = "",
                mimeType = null,
                contentLengthBytes = -1L,
                supportsRange = false,
                detectedMediaType = mediaType,
                // v1.0.21 (الشريحة 5): البوابة الثانية تعرض السبب
                // الدقيق نفسه (على الرابط كما وردها — بلا حلّ هنا
                // لأن startDownload متزامنة؛ الحلّ في بوابة
                // الفحص، وهذه عمق دفاعي).
                refusalReason = selectPlatformRefusalReason(rejectedPlatform, cleanUrl)
            )
            return
        }

        val inspection = _linkInspection.value?.takeIf { it.url == cleanUrl }
        val defaultExt = if (mediaType == MediaType.VIDEO) "mp4" else "mp3"
        val suggested = customFileName?.takeIf { it.isNotBlank() }
            ?: inspection?.suggestedFileName?.takeIf { it.isNotBlank() }
            ?: "download_${System.currentTimeMillis() % 10000}.$defaultExt"

        // v1.0.13 (203): اسم مقترَح مخترَع (media_<أرقام>.mp4 من
        // فحص بلا اسم وبلا MIME) يُعاد تنميطه حسب نوع التنزيل
        // الذي اختاره المستخدم صراحةً — فلا يُحفَظ ملف صوتي
        // بامتداد mp4. الاسم المخصَّص من المستخدم واسم الخادم
        // لا يُمسَّان؛ انظر retypeInventedFallbackName.
        val typedSuggested = if (customFileName.isNullOrBlank()) {
            retypeInventedFallbackName(suggested, mediaType)
        } else {
            suggested
        }
        // الجولة 12 (P0): صوت فقط بلا فصل (خيار صوت صريح أو
        // صوت DASH منفصل) لا يُحفَظ باسم .mp4 — عنوان
        // البطاقة بامتداد الفيديو الافتراضي. مصدر الفصل
        // يبقى .mp4 حتى يُفصَل ويُبدَّل إلى .m4a.
        val kindSuggested = if (
            mediaType == MediaType.AUDIO && !needsAudioSplit &&
            !isResolvedMediaUrl(cleanUrl)
        ) {
            audioOnlyFileName(typedSuggested)
        } else {
            typedSuggested
        }
        val finalName = if (kindSuggested.contains(".")) kindSuggested else "$kindSuggested.$defaultExt"

        // دفعة 5 — منع/دمج التحميل المكرر: طلب عادي
        // لنفس المحتوى (أصل مطبَّع/رابط وسائط/عنوان+حجم)
        // وبنفس الصيغة لا يُنشئ نسخة ثانية. النشط يُدمج
        // فيه، والفاشل/الموقوف يُستأنف بجزئيه (كان يُحذف
        // ويبدأ من الصفر)، والمكتمل يُبلَّغ أنه موجود.
        // صيغة أخرى مثبتة والنسخة الإضافية المقصودة
        // (إعادة تحميل بصيغة أخرى) تمرّان. انظر
        // decideDuplicateDownload.
        val (duplicateDecision, duplicateItem) =
            decideDuplicateDownload(
                request = DownloadIdentityDescriptor(
                    originUrl = originUrl,
                    url = cleanUrl,
                    mediaType = mediaType,
                    mediaLabel = mediaLabel,
                    totalBytes = knownTotalBytes.takeIf { it > 0 }
                        ?: inspection?.contentLengthBytes ?: -1L,
                    fileName = finalName,
                    hlsTargetHeight = hlsTargetHeight
                ),
                existing = _activeDownloads.value,
                existingHlsTargetHeight = { item ->
                    downloadPrefs.getInt(
                        hlsTargetHeightPrefKey(item.id), 0
                    )
                },
                allowDuplicateCopy = allowDuplicateCopy
            )
        if (duplicateDecision != DuplicateDownloadDecision.ALLOW &&
            duplicateItem != null
        ) {
            _downloadUrl.value = ""
            _linkInspection.value = null
            when (duplicateDecision) {
                DuplicateDownloadDecision.MERGE_ACTIVE ->
                    _downloadDeleteNotice.value =
                        "هذا التحميل جارٍ مسبقاً بنفس الصيغة — " +
                            "لم يُنشأ تحميل مكرر."
                DuplicateDownloadDecision.MERGE_RESUME_INACTIVE -> {
                    _downloadDeleteNotice.value =
                        "يوجد تحميل سابق لنفس المحتوى والصيغة — " +
                            "يُستأنف من حيث توقف بدل تحميل مكرر."
                    resumeDownload(duplicateItem.id)
                }
                DuplicateDownloadDecision.MERGE_COMPLETED ->
                    _downloadDeleteNotice.value =
                        "هذا المحتوى محمَّل مسبقاً بنفس الصيغة — " +
                            "لم يُحمَّل مكرراً. لنسخة بصيغة أخرى " +
                            "استخدم «إعادة التحميل بصيغة أخرى» " +
                            "من قائمة العنصر."
                DuplicateDownloadDecision.ALLOW -> Unit
            }
            return
        }

        val id = UUID.randomUUID().toString()

        val newItem = DownloadItem(
            id = id,
            url = cleanUrl,
            fileName = finalName,
            progress = 0f,
            bytesDownloaded = 0L,
            totalBytes = knownTotalBytes.takeIf { it > 0 }
                ?: inspection?.contentLengthBytes ?: -1L,
            speedBytesPerSec = 0L,
            status = DownloadStatus.QUEUED,
            mediaType = mediaType,
            supportsResume = inspection?.supportsRange ?: true,
            originUrl = originUrl,
            // v1.0.24 (خطة §8 خطوتا 5 و6): رابط الصوت
            // المنفصل وانتهاء صلاحية الرابط الموقَّع.
            audioUrl = audioUrl ?: "",
            expiresAtMs = expiresAtMs,
            sourceChannel = sourceChannel,
            // الجولة 3: الغلاف من المعامل الصريح، وإلا من
            // فحص مطابق للرابط (مسارات مباشرة قديمة).
            thumbnailUrl = thumbnailUrl.ifBlank {
                inspection?.thumbnailUrl.orEmpty()
            },
            mediaLabel = mediaLabel
        )

        _activeDownloads.value = listOf(newItem) + _activeDownloads.value
        persistDownloads()
        _downloadUrl.value = ""
        _linkInspection.value = null

        // v1.0.24 (خطة §8 خطوة 5): خيار DASH بصوت منفصل —
        // يُسجَّل رابط الصوت ليُدمَج بعد الاكتمال. (فصل
        // الصوت .m4a أدناه يبقى لطلب الصوت وحده.)
        if (mediaType == MediaType.VIDEO && needsAudioMux && !audioUrl.isNullOrBlank()) {
            registerFacebookAudioMux(id, audioUrl)
        }

        // v1.0.22 (الشريحة B، حكم 10): طلب صوت على رابط
        // محلول = تنزيل MP4 الـ SD ثم فصل مسار AAC إلى .m4a
        // عند الاكتمال. الجولة 12 (P0): عمِّم على كل مصدر
        // فيديو قابل للفصل اختاره زر الصوت صراحةً
        // (needsAudioSplit) لا فيسبوك وحده — وإلا نزل فيديو
        // كامل في مكتبة الصوت. التسجيل محفوظ في التفضيلات
        // فينجو من موت العملية قبل الاكتمال.
        if (mediaType == MediaType.AUDIO &&
            (needsAudioSplit || isResolvedMediaUrl(cleanUrl))
        ) {
            registerFacebookAudioSplit(id, audioSplitTargetName(finalName))
        }

        // الجولة 3 — غلاف المنصة يُجلَب الآن لا عند الاكتمال:
        // رابطه موقّع غالباً وينتهي قبل تنزيل كبير، والملف
        // المجلوب في ذاكرة الأغلفة يظهر في المكتبة ومجلد
        // الشخص عند الاكتمال. الرابط نفسه في تفضيلات
        // التنزيل فينجو من موت العملية (لا عمود Room له).
        if (isPlausibleCoverUrl(newItem.thumbnailUrl)) {
            downloadPrefs.edit()
                .putString(downloadCoverUrlPrefKey(id), newItem.thumbnailUrl)
                .apply()
            BackgroundTasks.launchDetached {
                fetchDownloadCover(id, newItem.thumbnailUrl)
            }
        }

        // هدف HLS في التفضيلات (لا عمود Room له) فينجو
        // من موت العملية ويقرأه كل إدراج/استئناف.
        if (hlsTargetHeight > 0) {
            downloadPrefs.edit()
                .putInt(hlsTargetHeightPrefKey(id), hlsTargetHeight)
                .apply()
        }
        enqueueDownloadWorker(id, cleanUrl, finalName, mediaType)
    }

    /**
     * الجولة 3 — يجلب غلاف منصة إلى ذاكرة الأغلفة بمفتاح
     * عنصر المكتبة المستقبلي (`dl_<id>`، نوع EMBEDDED
     * نفسه الذي يحذفه removeDownload). سقف 5MB، ترويسات
     * متصفح، وبلا Accept-Encoding يدوي (درس Brotli).
     * فشل أي خطوة → null ولا يسقط شيئاً. IO فقط.
     */
    private fun fetchDownloadCover(downloadId: String, thumbnailUrl: String): String? {
        if (!isPlausibleCoverUrl(thumbnailUrl)) return null
        val client = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
        // الجولة 8: https أولاً لغلاف http، ورجوع عند الفشل.
        for (attemptUrl in coverUrlAttempts(thumbnailUrl)) {
            val fetched = try {
                val requestBuilder = Request.Builder().url(attemptUrl)
                for ((name, value) in browserRequestHeaders()) {
                    requestBuilder.header(name, value)
                }
                client.newCall(requestBuilder.build()).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    if (!isCoverContentType(response.header("Content-Type"))) return@use null
                    val body = response.body ?: return@use null
                    val bytes = readCappedBytes(body.byteStream(), 5L * 1024 * 1024)
                        ?: return@use null
                    if (bytes.isEmpty()) return@use null
                    writeArtworkBytes(
                        getApplication<Application>(),
                        ArtworkKind.EMBEDDED,
                        "dl_$downloadId",
                        bytes,
                        640
                    )
                }
            } catch (_: Exception) {
                null
            }
            if (fetched != null) return fetched
        }
        return null
    }

    fun pauseDownload(id: String) {
        val item = _activeDownloads.value.find { it.id == id } ?: return
        if (item.status != DownloadStatus.DOWNLOADING && item.status != DownloadStatus.QUEUED) return
        downloadPrefs.edit().putBoolean("${DownloadWorker.PAUSED_FLAG_PREFIX}$id", true).apply()
        workManager?.cancelUniqueWork("dl_$id")
        activeWorkJobs.remove(id)?.cancel()
        // v1.0.23 (580): إيقاف أثناء إعادة الاستخراج يلغي
        // الجلب قبل أن يُدرِج — فلا يستأنف ما أُوقف.
        resumeExtractJobs.remove(id)?.cancel()
        _activeDownloads.value = _activeDownloads.value.map {
            if (it.id == id) it.copy(status = DownloadStatus.PAUSED, speedBytesPerSec = 0L) else it
        }
        persistDownloads()
    }

    /**
     * الجولة 12 (حزمة B) — الاستئناف لا يلغي عاملاً جارياً:
     * عنصر يظهر PAUSED/FAILED بينما عمله في WorkManager ما
     * زال جارياً (أعيد ربطه بعد موت العملية أو لم تصل
     * حالته بعد) يُعاد ربطه بمراقبه وتُصحَّح حالته بدل
     * إدراج REPLACE يلغي العامل الجاري. وعامل يُوقَف الآن
     * (علم إيقاف + عمل غير منتهٍ) يُنتظر انتهاؤه قبل
     * الإدراج فلا عاملان على `.part` واحد.
     */
    fun resumeDownload(id: String) {
        val item = _activeDownloads.value.find { it.id == id } ?: return
        if (item.status != DownloadStatus.PAUSED && item.status != DownloadStatus.FAILED) return
        // دفعة 5: استئناف صريح من المستخدم يصفّر عدّاد
        // محاولات 403 التلقائية — حدّ جديد لكل محاولة يدوية.
        downloadPrefs.edit().remove(auto403AttemptsPrefKey(id)).apply()
        val wm = workManager
        if (wm == null) {
            resumeDownloadChecked(item)
            return
        }
        BackgroundTasks.launchDetached {
            val infos = runCatching {
                wm.getWorkInfosForUniqueWork("dl_$id").get()
            }.getOrNull().orEmpty()
            val active = infos.filter { !it.state.isFinished }
            if (active.isEmpty()) {
                withContext(Dispatchers.Main) {
                    val current = _activeDownloads.value.find { it.id == id }
                    if (current != null &&
                        (current.status == DownloadStatus.PAUSED ||
                            current.status == DownloadStatus.FAILED)
                    ) {
                        resumeDownloadChecked(current)
                    }
                }
                return@launchDetached
            }
            val pausedFlag = downloadPrefs.getBoolean(
                "${DownloadWorker.PAUSED_FLAG_PREFIX}$id", false
            )
            if (!pausedFlag) {
                // عامل جارٍ فعلاً: إعادة ربط لا إلغاء.
                withContext(Dispatchers.Main) {
                    val current = _activeDownloads.value.find { it.id == id }
                        ?: return@withContext
                    val running = active.any { it.state == WorkInfo.State.RUNNING }
                    updateDownloadItem(id) {
                        it.copy(
                            status = if (running) {
                                DownloadStatus.DOWNLOADING
                            } else {
                                DownloadStatus.QUEUED
                            },
                            errorMessage = null
                        )
                    }
                    persistDownloads()
                    observeDownloadWork(
                        id, current.fileName, current.mediaType,
                        wm.getWorkInfosForUniqueWorkFlow("dl_$id")
                            .map { list -> selectRebindWorkInfo(list) }
                    )
                }
                return@launchDetached
            }
            // إيقاف جارٍ التوقف: انتظر انتهاء العمل (حتى
            // 60 ثانية؛ قفل `.part` يحمي الملف بعدها على
            // أي حال) ثم استأنف من حالة نظيفة.
            val deadlineMs = System.currentTimeMillis() + 60_000L
            while (System.currentTimeMillis() < deadlineMs) {
                val stillActive = runCatching {
                    wm.getWorkInfosForUniqueWork("dl_$id").get()
                }.getOrNull().orEmpty().any { !it.state.isFinished }
                if (!stillActive) break
                kotlinx.coroutines.delay(250L)
            }
            withContext(Dispatchers.Main) {
                val current = _activeDownloads.value.find { it.id == id }
                if (current != null &&
                    (current.status == DownloadStatus.PAUSED ||
                        current.status == DownloadStatus.FAILED)
                ) {
                    resumeDownloadChecked(current)
                }
            }
        }
    }

    /**
     * إعادة محاولة من زر إشعار فشل التحميل (دفعة 5):
     * الإشعار يصل وقد لا يكون مراقب العمل طبّق حالة
     * FAILED بعد (العنصر ما زال DOWNLOADING ظاهرياً)
     * فـ[resumeDownload] وحده كان يبتلع الطلب. هنا
     * انتظار قصير حتى تستقر الحالة فاشلة/موقوفة ثم
     * الاستئناف الكامل نفسه (إعادة استخراج الرابط
     * المنتهي عند 403)، وإلغاء إشعار الفشل فوراً.
     */
    fun retryDownloadFromNotification(id: String) {
        cancelDownloadTerminalNotification(
            getApplication<Application>(), id
        )
        val item = _activeDownloads.value.find { it.id == id }
            ?: return
        if (item.status == DownloadStatus.PAUSED ||
            item.status == DownloadStatus.FAILED
        ) {
            resumeDownload(id)
            return
        }
        BackgroundTasks.launchDetached {
            val deadlineMs = System.currentTimeMillis() + 15_000L
            while (System.currentTimeMillis() < deadlineMs) {
                val current = _activeDownloads.value
                    .find { it.id == id } ?: return@launchDetached
                if (current.status == DownloadStatus.PAUSED ||
                    current.status == DownloadStatus.FAILED
                ) {
                    withContext(Dispatchers.Main) {
                        resumeDownload(id)
                    }
                    return@launchDetached
                }
                if (current.status == DownloadStatus.COMPLETED) {
                    return@launchDetached
                }
                kotlinx.coroutines.delay(250L)
            }
        }
    }

    private fun resumeDownloadChecked(item: DownloadItem) {
        val id = item.id
        // دفعة 5: إعادة المحاولة من أي طريق تزيل إشعار
        // فشل التحميل نفسه — لا يبقى بجانب تقدم جديد.
        cancelDownloadTerminalNotification(
            getApplication<Application>(), id
        )
        downloadPrefs.edit().remove("${DownloadWorker.PAUSED_FLAG_PREFIX}$id").apply()
        _activeDownloads.value = _activeDownloads.value.map {
            if (it.id == id) it.copy(status = DownloadStatus.QUEUED, errorMessage = null) else it
        }
        persistDownloads()
        // الجولة 14 (تدقيق P3): `expiresAtMs` يُقارَن فعلاً
        // — رابط موقَّع لم ينتهِ بعد (بهامش أمان) يُستأنَف
        // مباشرة بلا إعادة استخراج: أسرع، وفشل استخراج
        // عابر لا يقتل تنزيلاً رابطه سليم. الدمج/الفصل
        // يُعاد تسجيلهما من العنصر المخزَّن (موت العملية
        // يمسح الذاكرة والتفضيلات تحفظهما أصلاً).
        if (item.originUrl.isNotBlank() &&
            signedUrlStillValid(
                item.expiresAtMs, System.currentTimeMillis()
            )
        ) {
            enqueueStoredDownload(item)
            return
        }
        // v1.0.23 (580): بلا أصل مخزَّن، أو رابط غير محلول
        // (رابط مباشر) — المسار نفسه كما في v1.0.22: يُعاد
        // إدراج الرابط المخزَّن كما هو.
        // منصات عامة (يوتيوب وغيرها، 2026-12-12): أصل
        // مخزَّن يعني إعادة استخراج قبل الاستئناف.
        val originPlatform = detectExternalPlatform(item.originUrl)
        if (item.originUrl.isNotBlank() && originPlatform != null &&
            originPlatform != "Facebook" && hasRegisteredExtractor(originPlatform)
        ) {
            resumeExtractJobs.remove(item.id)?.cancel()
            resumeExtractJobs[item.id] = launchLongTask(
                id = "resume_extract_${item.id}",
                title = "استئناف التحميل"
            ) {
                val outcome = extractGenericPlatform(originPlatform, item.originUrl)
                ensureActive()
                withContext(Dispatchers.Main) {
                    applyGenericResumeExtraction(item, originPlatform, outcome)
                }
            }
            return
        }
        if (item.originUrl.isBlank() || !isResolvedMediaUrl(item.url)) {
            enqueueDownloadWorker(item.id, item.url, item.fileName, item.mediaType)
            return
        }
        // فيسبوك بأصل مخزَّن: إعادة استخراج أولاً ثم الاستئناف.
        // المهمة في خريطة مستقلة (`resumeExtractJobs`) لا في
        // `activeWorkJobs` — فالإدراج اللاحق لا يلغي المهمة
        // الجارية نفسها؛ والإيقاف/الحذف يلغيها من هناك.
        // `extractFacebookVideo` يعيد مرة واحدة بالصيغة البديلة
        // ولا يعيد على F-6/L-1/V-1 — بلا حلقة إعادة ثانية فوقه.
        // قُتل التطبيق أثناء الجلب يعود العنصر PAUSED فيعيد
        // الاستخراج من جديد — متماثلة بالبناء، ولا حالة جزئية
        // تُحفَظ أبداً أثناء الاستخراج.
        resumeExtractJobs.remove(item.id)?.cancel()
        resumeExtractJobs[item.id] = launchLongTask(
                id = "resume_extract_${item.id}",
                title = "استئناف التحميل"
            ) {
            // v1.0.24 (خطة §8 خطوة 6): انتهاء صلاحية الرابط
            // الموقَّع (`oe`) يُعاد الاستخراج عندها دائماً
            // قبل الاستئناف — رابط منتهٍ يفشل حتماً بـ 4xx
            // فلا معنى لإعادة إدراجه كما هو. الرابط بلا
            // انتهاء معروف يُعامَل كما كان (إعادة استخراج
            // لأنه فيسبوك بأصل مخزَّن).
            val outcome = extractFacebookVideo(item.originUrl, inAppBrowserCookies)
            // أُلغيت أثناء الجلب (إيقاف/حذف) → إجهاض قبل أي
            // تغيير حالة.
            ensureActive()
            withContext(Dispatchers.Main) {
                applyResumeExtraction(item, outcome)
            }
        }
    }

    /**
     * v1.0.24 (خطة §8 خطوة 5) — إعادة تسجيل دمج الصوت عند
     * الاستئناف: الاشتقاق نفسه في `startDownload` — من
     * الخيار المختار نفسه (رابط صوته و`needsAudioMux`)،
     * عند النقطة التي يُعرَف فيها الرابط الجديد.
     */
    private fun registerFacebookAudioMuxIfNeeded(item: DownloadItem, chosenOption: ResolvedMediaOption?) {
        if (item.mediaType != MediaType.VIDEO) return
        val audio = chosenOption?.audioUrl
        if (chosenOption?.needsAudioMux == true && !audio.isNullOrBlank()) {
            registerFacebookAudioMux(item.id, audio)
        }
    }

    /**
     * v1.0.24 (خطة §8 خطوة 6) — تطبيق نتيجة إعادة الاستخراج على Main
     * (بعد `ensureActive`): الملف نفسه → إعادة كتابة الرابط
     * وإدراج العامل (الاستئناف من `.part` كما هو)؛ ملف آخر
     * → حذف `.part` وتصفير العدّادات وإدراج من الصفر مع
     * تنبيه واحد (إعادة صامتة ممنوعة)؛ بلا خيار / فشل →
     * FAILED بالرسالة القابلة للفعل، و`.part` يبقى.
     * انتهاء صلاحية الرابط (`expiresAtMs`) يُحدَّث من الخيار
     * المختار عند الاستئناف — فالاستئناف التالي يعرف متى
     * يُعاد الاستخراج ثانيةً.
     */

    /**
     * إدراج العامل على الرابط المخزَّن نفسه مع إعادة تسجيل
     * الدمج/الفصل من العنصر: للرابط غير المنتهي (استئناف
     * مباشر بلا إعادة استخراج) وللرجوع عند فشل استخراج
     * عابر ورابط غير منتهٍ بيقين (الجولة 17).
     */
    private fun enqueueStoredDownload(item: DownloadItem) {
        if (item.mediaType == MediaType.VIDEO &&
            item.audioUrl.isNotBlank()
        ) {
            registerFacebookAudioMux(item.id, item.audioUrl)
        }
        registerFacebookAudioSplitIfNeeded(item, item.url)
        if (item.mediaType == MediaType.AUDIO &&
            isAudioSplitSourceUrl(item.url)
        ) {
            registerFacebookAudioSplit(
                item.id, audioSplitTargetName(item.fileName)
            )
        }
        enqueueDownloadWorker(
            item.id, item.url, item.fileName, item.mediaType
        )
    }

    /**
     * الجولة 17 — فشل إعادة استخراج عابر (شبكة/رفض مؤقت/
     * تغيّر صفحة) ورابط مخزَّن غير منتهٍ بيقين: يُجرَّب
     * الرابط المخزَّن مباشرة بدل قتل الاستئناف؛ العامل
     * يفشل بصدق إن كان ميتاً. فشل دلالي (محذوف/خاص/لا
     * فيديو) أو انتهاء معروف مضى → لا رجوع، الرسالة
     * الصادقة كما كانت.
     */
    private fun resumeStoredUrlAfterTransientFailure(
        item: DownloadItem,
        transient: Boolean
    ): Boolean {
        if (!transient) return false
        if (signedUrlKnownExpired(
                item.expiresAtMs, System.currentTimeMillis()
            )
        ) {
            return false
        }
        enqueueStoredDownload(item)
        return true
    }

    /**
     * تطبيق إعادة استخراج منصة عامة على الاستئناف: خيار
     * جديد يُنزَّل من الصفر (حذف `.part` وتنبيه واحد)؛
     * فشل → FAILED برسالة المنصة الصادقة و`.part` يبقى.
     */
    private fun applyGenericResumeExtraction(
        item: DownloadItem,
        platform: String,
        outcome: PlatformMediaOutcome
    ) {
        resumeExtractJobs.remove(item.id)
        when (outcome) {
            is PlatformMediaOutcome.Resolved -> {
                // الجولة 17: الاستئناف للوسيط نفسه الذي بدأ
                // التنزيل (هويته المحفوظة) لا الأول من وسائط
                // متعددة؛ غيابه من النتيجة رفض صادق باسمه
                // و`.part` يبقى — لا بديل صامت أبداً.
                val identityOptions = optionsForResumeIdentity(
                    outcome.options, item.mediaLabel
                )
                if (identityOptions == null) {
                    updateDownloadItem(item.id) {
                        it.copy(
                            status = DownloadStatus.FAILED,
                            errorMessage = resumeIdentityMissingMessage(
                                item.mediaLabel
                            )
                        )
                    }
                    persistDownloads()
                    return
                }
                // الجولة 9: الملف نفسه بحجم مطابق يُستأنَف من
                // الجزئي — لا حذف ولا بدء من الصفر لمجرد
                // تغيّر الرابط الموقّع.
                // الجولة 12 (P0): الاختيار بنوع العنصر — عنصر
                // صوتي لا يستأنف خيار فيديو مصنَّفاً صوتاً،
                // وعنصر فيديو لا يستأنف صوتاً فقط.
                when (val choice = resumeChoiceForMediaType(
                    identityOptions, item.mediaType,
                    item.totalBytes, item.bytesDownloaded
                )) {
                    null -> {
                        updateDownloadItem(item.id) {
                            it.copy(
                                status = DownloadStatus.FAILED,
                                errorMessage = platformFailureMessage(
                                    platform, PlatformFailureKind.NO_VIDEO_FOUND
                                )
                            )
                        }
                        persistDownloads()
                    }
                    is GenericResumeChoice.SameFile -> {
                        registerFacebookAudioMuxIfNeeded(item, choice.option)
                        registerAudioSplitIfNeeded(item, choice.option)
                        updateDownloadItem(item.id) {
                            it.copy(
                                url = choice.option.url,
                                totalBytes = choice.option.sizeBytes
                                    .takeIf { s -> s > 0 } ?: it.totalBytes,
                                audioUrl = choice.option.audioUrl ?: "",
                                // الجولة 14: قناة فارغة تُعبَّأ من
                                // إعادة الاستخراج (عناصر ما قبل
                                // تمرير sourceChannel للعامة).
                                sourceChannel = it.sourceChannel.ifBlank {
                                    cleanChannelName(outcome.author).orEmpty()
                                },
                                expiresAtMs = choice.option.expiresAtMs
                            )
                        }
                        persistDownloads()
                        enqueueDownloadWorker(
                            item.id, choice.option.url,
                            item.fileName, item.mediaType
                        )
                    }
                    is GenericResumeChoice.Restart -> {
                        registerFacebookAudioMuxIfNeeded(item, choice.option)
                        registerAudioSplitIfNeeded(item, choice.option)
                        updateDownloadItem(item.id) {
                            it.copy(
                                url = choice.option.url,
                                bytesDownloaded = 0L,
                                progress = 0f,
                                totalBytes = choice.option.sizeBytes
                                    .takeIf { s -> s > 0 } ?: -1L,
                                audioUrl = choice.option.audioUrl ?: "",
                                // الجولة 14: قناة فارغة تُعبَّأ من
                                // إعادة الاستخراج (عناصر ما قبل
                                // تمرير sourceChannel للعامة).
                                sourceChannel = it.sourceChannel.ifBlank {
                                    cleanChannelName(outcome.author).orEmpty()
                                },
                                expiresAtMs = choice.option.expiresAtMs
                            )
                        }
                        persistDownloads()
                        // البند 1273: التنبيه يشمل التباس
                        // الحجم (درجتان متساويتان) لا تغيّر
                        // الرابط وحده — بصدق في الحالتين.
                        _downloadDeleteNotice.value =
                            "تعذّر التأكد أن الرابط الجديد هو الملف نفسه — سيبدأ التنزيل من جديد من الصفر حتى لا يفسد الملف."
                        // حذف الجزئي وحالتيه تحت القفل قبل
                        // الإدراج (الجولة 12 حزمة B).
                        deletePartialsThen(item.id) {
                            // إيقاف أثناء انتظار الحذف يلغي الإدراج.
                            if (_activeDownloads.value.find { it.id == item.id }
                                    ?.status == DownloadStatus.QUEUED
                            ) {
                                enqueueDownloadWorker(
                                    item.id, choice.option.url,
                                    item.fileName, item.mediaType
                                )
                            }
                        }
                    }
                }
            }
            is PlatformMediaOutcome.Failed -> {
                // الجولة 17: فشل عابر ورابط غير منتهٍ بيقين
                // → تجربة الرابط المخزَّن (نفس الوسيط
                // بيقين، فهو رابط بدئه) بدل قتل الاستئناف.
                val transient = outcome.kind ==
                    PlatformFailureKind.NETWORK_FAILURE ||
                    outcome.kind == PlatformFailureKind.PLATFORM_BLOCKED ||
                    outcome.kind ==
                    PlatformFailureKind.PAGE_STRUCTURE_CHANGED
                if (!resumeStoredUrlAfterTransientFailure(item, transient)) {
                    updateDownloadItem(item.id) {
                        it.copy(
                            status = DownloadStatus.FAILED,
                            errorMessage = platformFailureMessage(platform, outcome.kind, outcome.detail)
                        )
                    }
                    persistDownloads()
                }
            }
        }
    }

    private fun applyResumeExtraction(item: DownloadItem, outcome: FacebookPageOutcome) {
        resumeExtractJobs.remove(item.id)
        when (outcome) {
            is FacebookPageOutcome.Resolved -> {
                when (val choice = selectResumeOption(outcome.options, item.url, item.mediaType)) {
                    is ResumeChoice.SameFile -> {
                        val chosenOption = outcome.options.firstOrNull { it.url == choice.url }
                        registerFacebookAudioSplitIfNeeded(item, choice.url)
                        registerFacebookAudioMuxIfNeeded(item, chosenOption)
                        updateDownloadItem(item.id) {
                            it.copy(
                                url = choice.url,
                                audioUrl = chosenOption?.audioUrl ?: "",
                                sourceChannel = it.sourceChannel.ifBlank {
                                    outcome.channel.orEmpty()
                                },
                                expiresAtMs = chosenOption?.expiresAtMs ?: 0L
                            )
                        }
                        persistDownloads()
                        enqueueDownloadWorker(item.id, choice.url, item.fileName, item.mediaType)
                    }
                    is ResumeChoice.DifferentFile -> {
                        val chosenOption = outcome.options.firstOrNull { it.url == choice.url }
                        val freshSize = chosenOption
                            ?.sizeBytes?.takeIf { it > 0 } ?: -1L
                        registerFacebookAudioSplitIfNeeded(item, choice.url)
                        registerFacebookAudioMuxIfNeeded(item, chosenOption)
                        updateDownloadItem(item.id) {
                            it.copy(
                                url = choice.url,
                                bytesDownloaded = 0L,
                                progress = 0f,
                                totalBytes = freshSize,
                                audioUrl = chosenOption?.audioUrl ?: "",
                                sourceChannel = it.sourceChannel.ifBlank {
                                    outcome.channel.orEmpty()
                                },
                                expiresAtMs = chosenOption?.expiresAtMs ?: 0L
                            )
                        }
                        persistDownloads()
                        _downloadDeleteNotice.value = FACEBOOK_RESUME_RESTART_NOTICE
                        // حذف `.part` وحالتيه تحت القفل قبل
                        // الإدراج — إعادة من الصفر، لا إلحاق
                        // بايتات ملف آخر أبداً (الجولة 12 حزمة B).
                        deletePartialsThen(item.id) {
                            if (_activeDownloads.value.find { it.id == item.id }
                                    ?.status == DownloadStatus.QUEUED
                            ) {
                                enqueueDownloadWorker(item.id, choice.url, item.fileName, item.mediaType)
                            }
                        }
                    }
                    is ResumeChoice.NoOption -> {
                        updateDownloadItem(item.id) {
                            it.copy(
                                status = DownloadStatus.FAILED,
                                errorMessage = mapResumeFailure(FacebookFailureKind.NO_VIDEO_FOUND)
                            )
                        }
                        persistDownloads()
                    }
                }
            }
            is FacebookPageOutcome.Failed -> {
                // الجولة 17: الرجوع العابر نفسه للمنصات
                // العامة — رابط fbcdn غير منتهٍ بيقين يُجرَّب
                // مباشرة عند فشل شبكة/رفض مؤقت/تغيّر صفحة.
                val transient = outcome.kind ==
                    FacebookFailureKind.NETWORK_FAILURE ||
                    outcome.kind == FacebookFailureKind.FACEBOOK_BLOCKED ||
                    outcome.kind ==
                    FacebookFailureKind.PAGE_STRUCTURE_CHANGED
                if (!resumeStoredUrlAfterTransientFailure(item, transient)) {
                    updateDownloadItem(item.id) {
                        it.copy(
                            status = DownloadStatus.FAILED,
                            errorMessage = mapResumeFailure(outcome.kind)
                        )
                    }
                    persistDownloads()
                }
            }
        }
    }

    /**
     * v1.0.23 (580) — إعادة تسجيل فصل الصوت عند الاستئناف:
     * الاشتقاق نفسه في `startDownload` (اسم .m4a من اسم
     * الملف، وفحص الرابط المحلول) — عند النقطة التي يُعرَف
     * فيها الرابط الجديد. نصف القتل-بين-الاكتمال-والفصل
     * يبقى حداً مفتوحاً معروفاً (BUILD §8) ولا يُغلَق هنا.
     */
    private fun registerFacebookAudioSplitIfNeeded(item: DownloadItem, freshUrl: String) {
        if (item.mediaType != MediaType.AUDIO || !isResolvedMediaUrl(freshUrl)) return
        registerFacebookAudioSplit(item.id, audioSplitTargetName(item.fileName))
    }

    /**
     * الجولة 12 (P0) — إعادة تسجيل فصل الصوت عند استئناف
     * منصة عامة: عنصر صوتي خياره المستأنَف فيديو قابل
     * للفصل يُفصَل عند الاكتمال؛ خيار صوت فقط صريح لا فصل.
     */
    private fun registerAudioSplitIfNeeded(
        item: DownloadItem,
        chosenOption: ResolvedMediaOption
    ) {
        if (item.mediaType != MediaType.AUDIO) return
        if (chosenOption.quality == FacebookVideoQuality.AUDIO_ONLY) return
        if (!isAudioSplitSourceUrl(chosenOption.url)) return
        registerFacebookAudioSplit(item.id, audioSplitTargetName(item.fileName))
    }

    /**
     * دفعة 5 — إزالة مكرر فاشل/موقوف عند تحميل القائمة
     * بقرار الدمج نفسه (أصل مطبَّع وصيغة): نسخة بصيغة
     * أخرى مقصودة لا تُسقَط، والمكرر الحقيقي وحده ينهار
     * في الأقدم المحفوظ قبله.
     */
    private fun deduplicateInactiveDownloads(
        items: List<DownloadItem>
    ): List<DownloadItem> {
        val kept = mutableListOf<DownloadItem>()
        for (item in items) {
            val isInactive =
                item.status == DownloadStatus.FAILED ||
                    item.status == DownloadStatus.PAUSED
            val descriptor = DownloadIdentityDescriptor(
                originUrl = item.originUrl,
                url = item.url,
                mediaType = item.mediaType,
                mediaLabel = item.mediaLabel,
                totalBytes = item.totalBytes,
                fileName = item.fileName,
                hlsTargetHeight = downloadPrefs.getInt(
                    hlsTargetHeightPrefKey(item.id), 0
                )
            )
            val isDuplicate = isInactive && kept.any { earlier ->
                duplicateDecisionFor(
                    descriptor, earlier,
                    downloadPrefs.getInt(
                        hlsTargetHeightPrefKey(earlier.id), 0
                    )
                ) != null
            }
            if (!isDuplicate) kept.add(item)
        }
        return kept
    }

    private fun cleanupRemovedDownloadArtifacts(ids: Set<String>) {
        if (ids.isEmpty()) return
        val editor = downloadPrefs.edit()
        for (id in ids) {
            editor
                .remove("${DownloadWorker.PAUSED_FLAG_PREFIX}$id")
                .remove(downloadCoverUrlPrefKey(id))
                .remove(hlsTargetHeightPrefKey(id))
                .remove("fb_mux_$id")
                .remove("fb_split_$id")
                .remove(auto403AttemptsPrefKey(id))
            DownloadPartGuard.markDeleted(id)
            workManager?.cancelUniqueWork("dl_$id")
            activeWorkJobs.remove(id)?.cancel()
            resumeExtractJobs.remove(id)?.cancel()
        }
        editor.apply()
        val partialDir = File(
            getApplication<Application>().cacheDir, "partial_downloads"
        )
        BackgroundTasks.launchDetached {
            for (id in ids) {
                val lock = DownloadPartGuard.lockFor(id)
                lock.lock()
                try {
                    if (DownloadPartGuard.isDeleted(id)) {
                        DownloadPartGuard.deletePartialFiles(partialDir, id)
                    }
                } finally {
                    lock.unlock()
                }
            }
        }
    }

    fun removeDownload(id: String) {
        // الإلغاء الصريح من المستخدم — مسار حذف ملف .part الوحيد في
        // التطبيق (البند 86): DownloadWorker لا يحذف أي .part أبداً.
        // يبقى كما هو تماماً: .part يُحذف عند الإلغاء الصريح فقط.
        val item = _activeDownloads.value.find { it.id == id }
        downloadPrefs.edit()
            .remove("${DownloadWorker.PAUSED_FLAG_PREFIX}$id")
            .remove(downloadCoverUrlPrefKey(id))
            .remove(hlsTargetHeightPrefKey(id))
            .remove("fb_mux_$id")
            .remove("fb_split_$id")
            .remove(auto403AttemptsPrefKey(id))
            .apply()
        // الجولة 12 (حزمة B): شاهد حذف أولاً — عامل جارٍ
        // لا يحفظ ملفاً نهائياً لتنزيل محذوف، وحذف الجزئي
        // ينتظر قفل `.part` على IO فلا حذف من تحت عامل
        // يكتب ولا حجب للواجهة. الشاهد يُفحص ثانية تحت
        // القفل فلا يمسّ الحذف المؤجل جزئي بدء جديد.
        DownloadPartGuard.markDeleted(id)
        workManager?.cancelUniqueWork("dl_$id")
        activeWorkJobs.remove(id)?.cancel()
        // v1.0.23 (580): حذف أثناء إعادة الاستخراج يلغي الجلب.
        resumeExtractJobs.remove(id)?.cancel()
        val partialDir = File(
            getApplication<Application>().cacheDir, "partial_downloads"
        )
        BackgroundTasks.launchDetached {
            val lock = DownloadPartGuard.lockFor(id)
            lock.lock()
            try {
                if (DownloadPartGuard.isDeleted(id)) {
                    DownloadPartGuard.deletePartialFiles(partialDir, id)
                }
            } finally {
                lock.unlock()
            }
        }
        // البند 130 + 175: التنزيل المكتمل يُحذف فعلاً — الملف النهائي
        // من MediaStore عبر savedUri (Scoped Storage، لا مسار ملف)،
        // ومدخل dl_<id> من المكتبة ومن قائمة التحميلات. تنزيل غير
        // مكتمل بلا ملف نهائي: يُزال المدخل فقط إن وُجد.
        // v1.0.11 (N4): نتيجة الحذف تُفحص الآن — 0 صفوف أو استثناء
        // تعني فشلاً يُسجَّل ويُبلَّغ به المستخدم، بدل ابتلاعه بصمت.
        // ويبقى مدخل المكتبة يُزال في كل الأحوال: 0 صفوف تعني غالباً
        // أن الملف غير موجود أصلاً (حُذف من خارج التطبيق) فإزالة
        // المدخل صحيحة؛ وإن بقي الملف يتيماً في مجلد التنزيلات
        // فالتنبيه أدناه يقول ذلك بصراحة بدل إيهام المستخدم بحذفه.
        // v1.0.12 (F2): فحص الوجود قبل الحذف (downloadUriExists)
        // يميّز الحالتين في التنبيه نفسه — «غائب أصلاً» مقابل
        // «تعذّر الحذف» — بعد أن كان تنبيه واحد يغطيهما معاً.
        // PROCESSING له ملف محفوظ أيضاً (قبل الدمج) —
        // حذفه يحذف ملفه وإلا بقي يتيماً (الجولة 14).
        if (item?.status == DownloadStatus.COMPLETED ||
            item?.status == DownloadStatus.PROCESSING
        ) {
            item.savedUri?.takeIf { it.isNotBlank() }?.let { uriString ->
                val existed = downloadUriExists(uriString)
                val rowsDeleted: Int? = if (existed == false) {
                    // غائب أصلاً: لا محاولة حذف، و0 صفوف هنا
                    // تعني الغياب لا فشل الحذف.
                    0
                } else {
                    try {
                        getApplication<Application>().contentResolver.delete(
                            Uri.parse(uriString), null, null
                        )
                    } catch (e: Exception) {
                        Log.w("MediaPlayerViewModel", "تعذّر حذف ملف التنزيل من MediaStore: $uriString", e)
                        null
                    }
                }
                val notice = resolveDownloadDeleteNotice(rowsDeleted, existed)
                if (notice != null) {
                    Log.w(
                        "MediaPlayerViewModel",
                        "لم يُحذف ملف التنزيل من الجهاز (rowsDeleted=$rowsDeleted, existed=$existed): $uriString"
                    )
                    _downloadDeleteNotice.value = notice
                }
            }
        }
        val savedDownloads = storage.loadDownloadedMedia()
        val removal = removeDownloadFromLibraryLists(
            videos = _allVideos.value,
            audios = _allAudios.value,
            downloadedMedia = savedDownloads,
            playlists = _playlists.value,
            downloadId = id
        )
        // v1.0.16 (P2 الشريحة 2): ملفا غلاف التنزيل (صورة مضمّنة
        // / مصغّر فيديو) يُحذفان معه — فلا يبقى يتيم في الذاكرة.
        deleteArtworkFile(getApplication<Application>(), ArtworkKind.EMBEDDED, "dl_$id")
        deleteArtworkFile(getApplication<Application>(), ArtworkKind.VIDEO_THUMB, "dl_$id")
        if (removal.videos != _allVideos.value) {
            _allVideos.value = removal.videos
            persistVideos()
        }
        if (removal.audios != _allAudios.value) {
            _allAudios.value = removal.audios
            persistAudios()
        }
        if (removal.downloadedMedia != savedDownloads) {
            // جولة 27: حذف بالمعرّف محروس بالبوابة —
            // أثناء استعادة يُعاد على القائمة المستعادة.
            updateDownloadedMedia { current ->
                current.filterNot { it.id == "dl_$id" }
            }
        }
        if (removal.playlists != _playlists.value) {
            _playlists.value = removal.playlists
            persistPlaylists()
        }
        _activeDownloads.value = _activeDownloads.value.filterNot { it.id == id }
        persistDownloads()
    }

    /**
     * v1.0.12 (F2): هل ملف التنزيل موجود قبل محاولة حذفه؟
     * فتح للقراءة: نجح → موجود (true)؛ FileNotFoundException
     * → غائب (false)؛ تدفق null → غائب؛ أي استثناء آخر
     * (صلاحية مثلاً) → غير معروف (null) فلا يُدَّعى الغياب
     * أبداً. يعيد Boolean? لا Boolean — والثلاثي هو ما يجعل
     * التمييز في resolveDownloadDeleteNotice صادقاً.
     */
    private fun downloadUriExists(uriString: String): Boolean? {
        return try {
            val stream = getApplication<Application>().contentResolver.openInputStream(Uri.parse(uriString))
                ?: return false
            stream.close()
            true
        } catch (_: java.io.FileNotFoundException) {
            false
        } catch (_: Exception) {
            null
        }
    }

    /**
     * الجولة 4 — غلاف تنزيل من ذاكرة الأغلفة بمفتاح
     * `dl_<id>` إن وُجد ملفه: اليدوي أولاً (اختيار
     * المستخدم) ثم المضمّن/غلاف المنصة ثم مصغّر الفيديو
     * — الأولوية نفسها التي يعرضها عنصر المكتبة. فحص
     * وجود ملف واحد عند الطلب (نقرة/تغيّر حالة) لا مسح.
     */
    fun downloadArtworkUri(downloadId: String): String {
        val context = getApplication<Application>()
        val itemId = "dl_$downloadId"
        return artworkFileUriIfExists(context, ArtworkKind.MANUAL, itemId)
            ?: artworkFileUriIfExists(context, ArtworkKind.EMBEDDED, itemId)
            ?: artworkFileUriIfExists(context, ArtworkKind.VIDEO_THUMB, itemId)
            ?: ""
    }

    fun playDownloadedItem(item: DownloadItem) {
        // v1.0.14 (206 — بقية): التحويل من الدرز المشترك
        // downloadItemToMediaItem — التعيين نفسه الذي كان
        // هنا، فيستعمله التشغيل والمشاركة معاً.
        // الجولة 4: مع الغلاف المحفوظ فلا يخلو المشغّل
        // المصغّر/الإشعار منه عند التشغيل من التنزيلات.
        val mediaItem = downloadItemToMediaItem(
            item, artworkUri = downloadArtworkUri(item.id)
        ) ?: return
        if (item.mediaType == MediaType.VIDEO) {
            _selectedVideo.value = mediaItem
            playback.play(mediaItem, _allVideos.value.ifEmpty { listOf(mediaItem) })
        } else {
            playback.play(mediaItem, _allAudios.value.ifEmpty { listOf(mediaItem) })
            _isAudioPlayerExpanded.value = true
        }
    }

    private fun enqueueDownloadWorker(
        downloadId: String,
        url: String,
        fileName: String,
        mediaType: MediaType
    ) {
        // عنصر حُذف أثناء انتظار حذف جزئيه لا يُبعث عاملاً.
        val item = _activeDownloads.value.find { it.id == downloadId } ?: return
        // بدء/استئناف صريح يمسح شاهد حذف سابق للمعرّف نفسه.
        DownloadPartGuard.clearDeleted(downloadId)
        val workRequest = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(
                workDataOf(
                    DownloadWorker.KEY_DOWNLOAD_ID to downloadId,
                    DownloadWorker.KEY_URL to url,
                    DownloadWorker.KEY_FILE_NAME to fileName,
                    DownloadWorker.KEY_MEDIA_TYPE to mediaType.name,
                    // هوية حجم عند الاستئناف: Content-Range
                    // بحجم كلي مخالف = ملف آخر، لا إلحاق.
                    DownloadWorker.KEY_EXPECTED_TOTAL_BYTES to item.totalBytes,
                    // الجولة 14: هدف درجة HLS من جودة
                    // المستخدم (0 = سقف افتراضي).
                    DownloadWorker.KEY_HLS_TARGET_HEIGHT to
                        downloadPrefs.getInt(
                            hlsTargetHeightPrefKey(downloadId), 0
                        ),
                    // الجولة 14: دمج/فصل صوت معلّق يعني
                    // الاكتمال لا يُعلَن قبل المعالجة —
                    // العامل يكتم إشعاره والواجهة تعلنه بعدها.
                    DownloadWorker.KEY_DEFER_COMPLETION_NOTIFICATION to
                        (downloadPrefs.contains("fb_mux_$downloadId") ||
                            downloadPrefs.contains("fb_split_$downloadId")),
                    // دفعة 5: الأصل Referer تجديد 403، وكتم
                    // إشعار الفشل ما دامت إعادة استخراج
                    // تلقائية قادمة ضمن حدّها.
                    DownloadWorker.KEY_ORIGIN_URL to item.originUrl,
                    DownloadWorker.KEY_403_RECOVERY_WILL_RETRY to
                        (canReextractOrigin(item) &&
                            auto403AttemptsUsed(downloadId) <
                            MAX_AUTO_403_REEXTRACT_ATTEMPTS),
                    DownloadWorker.KEY_403_ATTEMPTS_USED to
                        auto403AttemptsUsed(downloadId)
                )
            )
            .addTag(downloadId)
            // v1.0.21 (الشريحة 4): لا يعمل العامل إلا باتصال
            // شبكة — إدراج دون اتصال يبقى QUEUED (مع ملاحظة
            // «بانتظار الاتصال بالإنترنت») بدل أن يفشل فوراً.
            // رابط سيئ حقاً ما زال يفشل برسالته عند عودة الاتصال
            // (القيد يبوّب البدء لا النتيجة)؛ والإيقاف/الاستئناف/
            // الإلغاء بلا مساس (الاستئناف يعيد الإدراج بالقيد نفسه).
            .setConstraints(downloadConstraints())
            // الجولة 9 (أمر علي): التحميل يعمل في الخلفية
            // ولا يتوقف بالخروج من التطبيق أو إغلاق الشاشة
            // — عمل معجَّل بخدمة أمامية وإشعار تقدم، وإعادة
            // محاولة متباعدة عند انقطاع الشبكة.
            .setExpedited(
                androidx.work.OutOfQuotaPolicy
                    .RUN_AS_NON_EXPEDITED_WORK_REQUEST
            )
            .setBackoffCriteria(
                androidx.work.BackoffPolicy.EXPONENTIAL,
                30, java.util.concurrent.TimeUnit.SECONDS
            )
            .build()

        val wm = workManager ?: return
        wm.enqueueUniqueWork(
            "dl_$downloadId",
            ExistingWorkPolicy.REPLACE,
            workRequest
        )

        observeDownloadWork(
            downloadId, fileName, mediaType,
            wm.getWorkInfoByIdFlow(workRequest.id),
            expectedWorkId = workRequest.id
        )
    }

    /**
     * الجولة 12 (حزمة B) — حذف ملفات الجزئي تحت قفل
     * `.part` ثم تنفيذ [after] (إدراج عامل من الصفر):
     * عامل قديم ما زال يتوقف لا يُحذف جزئيه من تحته،
     * والعامل الجديد لا يبدأ قبل اكتمال الحذف فيستأنف
     * ملفاً آخر. القفل الحر يحذف فوراً على الخيط نفسه.
     */
    private fun deletePartialsThen(id: String, after: () -> Unit) {
        val partialDir = File(
            getApplication<Application>().cacheDir, "partial_downloads"
        )
        val lock = DownloadPartGuard.lockFor(id)
        if (lock.tryLock()) {
            try {
                DownloadPartGuard.deletePartialFiles(partialDir, id)
            } finally {
                lock.unlock()
            }
            after()
            return
        }
        BackgroundTasks.launchDetached {
            lock.lock()
            try {
                DownloadPartGuard.deletePartialFiles(partialDir, id)
            } finally {
                lock.unlock()
            }
            withContext(Dispatchers.Main) { after() }
        }
    }

    /**
     * مراقبة عمل تحميل واحد — للإدراج الجديد ولإعادة الربط
     * بعد موت العملية (الجولة 5) بالجسم نفسه حرفياً.
     */
    private fun observeDownloadWork(
        downloadId: String,
        fileName: String,
        mediaType: MediaType,
        workInfoFlow: kotlinx.coroutines.flow.Flow<WorkInfo?>,
        expectedWorkId: UUID? = null
    ) {
        activeWorkJobs.remove(downloadId)?.cancel()
        activeWorkJobs[downloadId] = viewModelScope.launch {
            workInfoFlow.collect { workInfo ->
                if (workInfo == null) return@collect
                // انبعاث عمل قديم استُبدل (REPLACE) لا يحكم
                // على العامل الجديد.
                if (expectedWorkId != null && workInfo.id != expectedWorkId) {
                    return@collect
                }

                val progressValue = workInfo.progress.getInt(DownloadWorker.PROGRESS, -1)
                val bytesRead = workInfo.progress.getLong(DownloadWorker.KEY_BYTES_READ, -1L)
                val totalBytes = workInfo.progress.getLong(DownloadWorker.KEY_TOTAL_BYTES, -1L)
                val speedBps = workInfo.progress.getLong(DownloadWorker.KEY_SPEED_BPS, 0L)

                val currentItem = _activeDownloads.value.find { it.id == downloadId } ?: return@collect

                when (workInfo.state) {
                    WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> {
                        if (currentItem.status != DownloadStatus.PAUSED) {
                            updateDownloadItem(downloadId) {
                                it.copy(status = DownloadStatus.QUEUED)
                            }
                        }
                    }
                    WorkInfo.State.RUNNING -> {
                        updateDownloadItem(downloadId) {
                            it.copy(
                                status = DownloadStatus.DOWNLOADING,
                                progress = if (progressValue >= 0) progressValue / 100f else it.progress,
                                bytesDownloaded = if (bytesRead >= 0) bytesRead else it.bytesDownloaded,
                                totalBytes = if (totalBytes > 0) totalBytes else it.totalBytes,
                                speedBytesPerSec = speedBps,
                                errorMessage = null
                            )
                        }
                    }
                    WorkInfo.State.SUCCEEDED -> {
                        // دفعة 5: نجاح يصفّر عدّاد 403.
                        downloadPrefs.edit()
                            .remove(auto403AttemptsPrefKey(downloadId))
                            .apply()
                        val savedUri = workInfo.outputData.getString(DownloadWorker.KEY_SAVED_URI)
                        val finalBytes = workInfo.outputData.getLong(DownloadWorker.KEY_BYTES_READ, currentItem.bytesDownloaded)
                        // الجولة 14 (تدقيق P1): الدمج/الفصل
                        // قبل إعلان الاكتمال — كان العنصر
                        // COMPLETED وفي المكتبة وإشعاره منشوراً
                        // ثم يُدمَج، فيُشغَّل فيديو صامت أو
                        // يُحذف أثناء الدمج فيبقى المدموج
                        // يتيماً. الآن PROCESSING حتى تنتهي
                        // المعالجة، والإنهاء وحده يعلن.
                        val m4aName = peekFacebookAudioSplit(downloadId)
                        val muxAudioUrl = peekFacebookAudioMux(downloadId)
                        val needsProcessing = !savedUri.isNullOrBlank() &&
                            (m4aName != null || muxAudioUrl != null)
                        updateDownloadItem(downloadId) {
                            it.copy(
                                status = if (needsProcessing) {
                                    DownloadStatus.PROCESSING
                                } else {
                                    DownloadStatus.COMPLETED
                                },
                                progress = 1f,
                                bytesDownloaded = finalBytes,
                                totalBytes = if (finalBytes > 0) finalBytes else it.totalBytes,
                                speedBytesPerSec = 0L,
                                savedUri = savedUri,
                                errorMessage = null
                            )
                        }
                        persistDownloads()
                        if (needsProcessing) {
                            processDownloadAudioThenFinalize(
                                downloadId, fileName, mediaType,
                                savedUri!!, finalBytes,
                                m4aName, muxAudioUrl
                            )
                        } else {
                            // بلا معالجة: إشعار العامل أُعلن
                            // أصلاً، والإنهاء للمكتبة فقط.
                            // عمل معلّق بلا ملف محفوظ يُستهلَك
                            // فلا يبقى يتيماً في التفضيلات.
                            consumeFacebookAudioSplit(downloadId)
                            consumeFacebookAudioMux(downloadId)
                            if (!savedUri.isNullOrBlank()) {
                                finalizeCompletedDownload(
                                    downloadId, fileName, mediaType,
                                    savedUri, announce = false
                                )
                            }
                        }
                    }
                    WorkInfo.State.FAILED -> {
                        val err = workInfo.outputData.getString(DownloadWorker.KEY_ERROR_MESSAGE)
                        if (err == "PAUSED" || downloadPrefs.getBoolean("${DownloadWorker.PAUSED_FLAG_PREFIX}$downloadId", false)) {
                            updateDownloadItem(downloadId) {
                                it.copy(status = DownloadStatus.PAUSED, speedBytesPerSec = 0L)
                            }
                            persistDownloads()
                        } else if (
                            decideDownload403Recovery(
                                err,
                                canReextractOrigin(currentItem),
                                auto403AttemptsUsed(downloadId)
                            ) == Download403Recovery.REEXTRACT_ORIGIN
                        ) {
                            // دفعة 5: انتهى الرابط الموقّع أو
                            // رُفض 403/410 حتى بعد تجديد
                            // ترويسات العامل — إعادة استخراج
                            // الأصل تلقائياً بحدّ
                            // MAX_AUTO_403_REEXTRACT_ATTEMPTS
                            // (عدّاد محفوظ) واستئناف من
                            // الجزئي المحفوظ.
                            downloadPrefs.edit().putInt(
                                auto403AttemptsPrefKey(downloadId),
                                auto403AttemptsUsed(downloadId) + 1
                            ).apply()
                            cancelDownloadTerminalNotification(
                                getApplication<Application>(),
                                downloadId
                            )
                            val refreshed = currentItem.copy(
                                expiresAtMs = 0L,
                                status = DownloadStatus.QUEUED,
                                speedBytesPerSec = 0L,
                                errorMessage = null
                            )
                            updateDownloadItem(downloadId) { refreshed }
                            persistDownloads()
                            resumeDownloadChecked(refreshed)
                        } else {
                            updateDownloadItem(downloadId) {
                                val httpCode =
                                    httpStatusCodeFromDownloadError(
                                        err
                                    )
                                it.copy(
                                    status = DownloadStatus.FAILED,
                                    speedBytesPerSec = 0L,
                                    errorMessage = if (
                                        httpCode == 403 ||
                                        httpCode == 410
                                    ) {
                                        // فشل صادق محدد بما
                                        // جُرّب؛ زر إعادة
                                        // المحاولة في البطاقة
                                        // والإشعار قائم.
                                        download403HonestMessage(
                                            httpCode,
                                            hasOrigin =
                                                it.originUrl
                                                    .isNotBlank(),
                                            attemptsUsed =
                                                auto403AttemptsUsed(
                                                    downloadId
                                                )
                                        )
                                    } else {
                                        mapExpiredResumeError(
                                            err, it.url, it.originUrl
                                        ) ?: err
                                            ?: "تعذر إكمال التحميل"
                                    }
                                )
                            }
                            persistDownloads()
                        }
                    }
                    WorkInfo.State.CANCELLED -> {
                        // إلغاء بعلم إيقاف أو بدونه (زر إشعار
                        // التقدم، أو أُلغي أثناء موت العملية):
                        // العنصر PAUSED قابل للاستئناف والجزئي
                        // محفوظ — لا «يُحمَّل» عالقاً للأبد.
                        // حذف المستخدم يلغي المراقب نفسه قبلاً
                        // فلا يُبعث العنصر المحذوف.
                        if (currentItem.status == DownloadStatus.DOWNLOADING ||
                            currentItem.status == DownloadStatus.QUEUED
                        ) {
                            updateDownloadItem(downloadId) {
                                it.copy(status = DownloadStatus.PAUSED, speedBytesPerSec = 0L)
                            }
                            persistDownloads()
                        }
                    }
                }
            }
        }
    }

    /**
     * الجولة 5 — إعادة ربط التحميلات الجارية بعد موت
     * العملية: المراقبة الوحيدة كانت عند الإدراج، فعامل
     * يكمل بعد قتل النظام للعملية كان ينهي الملف في
     * التنزيلات بينما العنصر يبقى «يُحمَّل» للأبد ولا يدخل
     * المكتبة. الآن عند الإقلاع: كل تحميل DOWNLOADING/QUEUED
     * يُعاد ربطه بعمله الفريد (نتيجته النهائية تُطبَّق إن
     * انتهى)، وإن لم يوجد عمل أصلاً يُحوَّل PAUSED قابلاً
     * للاستئناف بصدق بدل عالق. الجولة 12 (حزمة B): القراءة
     * من Room لم تعد تحوّل الحالتين PAUSED قبل هذا البحث
     * (كان مساراً ميتاً)، والعمل المختار أحدث جيل لا أول
     * القائمة.
     */
    /** العمل المختار لإعادة الربط من أعمال الاسم الفريد. */
    private fun selectRebindWorkInfo(infos: List<WorkInfo>): WorkInfo? {
        val index = selectRebindWorkIndex(
            infos.map { it.state to it.generation }
        )
        return infos.getOrNull(index)
    }

    private fun rebindActiveDownloads() {
        // الجولة 14: عنصر ماتت العملية أثناء دمج/فصل
        // صوته (PROCESSING) يُستأنف معالجته من العمل
        // المعلّق المحفوظ ثم يُنهى ويُعلَن — لا عالقاً
        // ولا مكتملاً صامتاً. بلا عمل معلّق أو بلا ملف:
        // إنهاء بالمحفوظ إن وُجد، وإلا FAILED بصدق.
        for (item in _activeDownloads.value.filter {
            it.status == DownloadStatus.PROCESSING
        }) {
            val savedUri = item.savedUri
            val m4aName = peekFacebookAudioSplit(item.id)
            val muxAudioUrl = peekFacebookAudioMux(item.id)
            when {
                savedUri.isNullOrBlank() -> {
                    consumeFacebookAudioSplit(item.id)
                    consumeFacebookAudioMux(item.id)
                    updateDownloadItem(item.id) {
                        it.copy(
                            status = DownloadStatus.FAILED,
                            speedBytesPerSec = 0L,
                            errorMessage = "تعذر إكمال التحميل"
                        )
                    }
                    persistDownloads()
                }
                m4aName != null || muxAudioUrl != null ->
                    processDownloadAudioThenFinalize(
                        item.id, item.fileName, item.mediaType,
                        savedUri, item.bytesDownloaded,
                        m4aName, muxAudioUrl
                    )
                else -> finalizeCompletedDownload(
                    item.id, item.fileName, item.mediaType,
                    savedUri, announce = true
                )
            }
        }
        val active = _activeDownloads.value.filter {
            it.status == DownloadStatus.DOWNLOADING ||
                it.status == DownloadStatus.QUEUED
        }
        if (active.isEmpty()) return
        val wm = workManager
        if (wm == null) {
            // بلا WorkManager لا عامل يُربط: PAUSED بصدق
            // بدل «يُحمَّل» عالقاً.
            _activeDownloads.value = _activeDownloads.value.map {
                if (it.status == DownloadStatus.DOWNLOADING ||
                    it.status == DownloadStatus.QUEUED
                ) {
                    it.copy(status = DownloadStatus.PAUSED, speedBytesPerSec = 0L)
                } else it
            }
            persistDownloads()
            return
        }
        for (item in active) {
            observeDownloadWork(
                item.id, item.fileName, item.mediaType,
                wm.getWorkInfosForUniqueWorkFlow("dl_${item.id}")
                    .map { infos -> selectRebindWorkInfo(infos) }
            )
            // لا عمل مسجلاً إطلاقاً (مات قبل الإدراج أو نُظّف):
            // PAUSED بدل «يُحمَّل» للأبد. الفحص مرة واحدة؛
            // إن وُجد عمل فالمراقب أعلاه يحكم وحده — جارياً
            // كان (يُحدَّث ويدخل المكتبة عند اكتماله) أو
            // منتهياً أثناء موت العملية (تُطبَّق نتيجته).
            BackgroundTasks.launchDetached {
                val infos = try {
                    wm.getWorkInfosForUniqueWork("dl_${item.id}").get()
                } catch (_: Exception) {
                    null
                }
                if (infos != null && infos.isEmpty()) {
                    withContext(Dispatchers.Main) {
                        val current = _activeDownloads.value
                            .find { it.id == item.id }
                        if (current != null &&
                            (current.status == DownloadStatus.DOWNLOADING ||
                                current.status == DownloadStatus.QUEUED)
                        ) {
                            updateDownloadItem(item.id) {
                                it.copy(
                                    status = DownloadStatus.PAUSED,
                                    speedBytesPerSec = 0L
                                )
                            }
                            persistDownloads()
                        }
                    }
                }
            }
        }
    }

    private fun updateDownloadItem(id: String, transform: (DownloadItem) -> DownloadItem) {
        _activeDownloads.value = _activeDownloads.value.map { item ->
            if (item.id == id) transform(item) else item
        }
    }

    /**
     * v1.0.24 (خطة §8 خطوة 5) — دمج صوت DASH بعد الاكتمال:
     * تنزيل الصوت المنفصل إلى ملف مؤقت (طلب متصفح كامل)،
     * ثم دمج الفيديو (بلا صوت) معه في MP4 واحد
     * (`muxVideoAudioToMp4`)، ثم إدخال المدموج في مجلد
     * التنزيلات بالنمط نفسه في `DownloadWorker`
     * (IS_PENDING ثم 0)، ثم حذف الفيديو بلا صوت من
     * MediaStore وتبديل العنصر والمكتبة إلى المدموج.
     * أي فشل → يُبقي الفيديو بلا صوت ويُظهر تنبيه الدمج
     * (قناة `downloadDeleteNotice` نفسها)، ولا يُسقِط
     * التنزيل أبداً بسبب الدمج. تُستدعى من Dispatchers.IO.
     */
    /**
     * الجولة 14 (تدقيق P1): معالجة صوت تنزيل مكتمل
     * التنزيل (دمج DASH أو فصل AAC) ثم إنهاؤه — العنصر
     * PROCESSING طوالها، فلا مكتبة ولا إشعار ولا تشغيل
     * لفيديو صامت قبل الدمج. فشل المعالجة يُبقي الملف
     * الأصلي مع تنبيهه القائم ويُنهى به بصدق. حذف
     * العنصر أثناء المعالجة لا يُبعثه ولا يترك مدموجاً
     * يتيماً.
     */
    private fun processDownloadAudioThenFinalize(
        downloadId: String,
        fileName: String,
        mediaType: MediaType,
        savedUri: String,
        finalBytes: Long,
        m4aName: String?,
        muxAudioUrl: String?
    ) {
        // حزمة F: دمج/فصل الصوت بعد التحميل عملية طويلة
        // خلفية بإشعار — كانت تموت بالخروج فيبقى فيديو
        // صامتاً بلا إعلان اكتمال.
        launchLongTask(
            id = "download_process_$downloadId",
            title = "معالجة التحميل"
        ) { report ->
            // الجولة 29 (حزمة C): نسبة حقيقية لدمج/
            // فصل الصوت (زمن عيّنة/مدة، وتنزيل صوت
            // الدمج بحجمه إن عُرف) بدل مهمة بلا نسبة.
            val onProgress: (Int) -> Unit = { percent ->
                report(percent.coerceIn(0, 99), 100)
            }
            val processed: Pair<String, Long>? = when {
                mediaType == MediaType.AUDIO && m4aName != null ->
                    runFacebookAudioSplit(
                        downloadId, savedUri, m4aName, onProgress
                    )
                mediaType == MediaType.VIDEO && muxAudioUrl != null ->
                    runFacebookAudioMux(
                        downloadId, savedUri, muxAudioUrl, onProgress
                    )
                m4aName != null ->
                    runFacebookAudioSplit(
                        downloadId, savedUri, m4aName, onProgress
                    )
                muxAudioUrl != null ->
                    runFacebookAudioMux(
                        downloadId, savedUri, muxAudioUrl, onProgress
                    )
                else -> null
            }
            withContext(Dispatchers.Main) {
                val item = _activeDownloads.value
                    .find { it.id == downloadId }
                if (item == null) {
                    // حُذف أثناء المعالجة: الملف المعالج
                    // الجديد يُزال بدل أن يبقى يتيماً.
                    if (processed != null &&
                        processed.first != savedUri
                    ) {
                        runCatching {
                            getApplication<Application>()
                                .contentResolver.delete(
                                    Uri.parse(processed.first), null, null
                                )
                        }
                    }
                    consumeFacebookAudioSplit(downloadId)
                    consumeFacebookAudioMux(downloadId)
                    return@withContext
                }
                val finalUri = processed?.first ?: savedUri
                val finalName = if (
                    processed != null && m4aName != null &&
                    mediaType == MediaType.AUDIO
                ) {
                    m4aName
                } else {
                    fileName
                }
                val bytes = processed?.second
                    ?.takeIf { it > 0 } ?: finalBytes
                updateDownloadItem(downloadId) {
                    it.copy(
                        fileName = finalName,
                        savedUri = finalUri,
                        bytesDownloaded = bytes,
                        totalBytes = if (bytes > 0) {
                            bytes
                        } else {
                            it.totalBytes
                        }
                    )
                }
                finalizeCompletedDownload(
                    downloadId, finalName, mediaType,
                    finalUri, announce = true
                )
            }
        }
    }

    /**
     * إنهاء تنزيل اكتمل فعلاً (بعد معالجته إن لزمت):
     * استهلاك العمل المعلّق، حالة COMPLETED، دخول
     * المكتبة، بصمة الصوت التزايدية، وإشعار الاكتمال
     * إن كان مؤجلاً لما بعد المعالجة.
     */
    private fun finalizeCompletedDownload(
        downloadId: String,
        fileName: String,
        mediaType: MediaType,
        savedUri: String,
        announce: Boolean
    ) {
        // جولة 25 (حزمة E): استعادة جارية — الإكمال
        // يُصفّ وينفَّذ بعد تبديل حالتها، فلا يضيع من
        // المكتبة ولا يدهس المستعادة بحالة سابقة.
        if (downloadFinalizationGate.offer(
                PendingDownloadFinalization(
                    downloadId, fileName, mediaType,
                    savedUri, announce
                )
            )
        ) {
            return
        }
        consumeFacebookAudioSplit(downloadId)
        consumeFacebookAudioMux(downloadId)
        updateDownloadItem(downloadId) {
            it.copy(
                status = DownloadStatus.COMPLETED,
                progress = 1f,
                speedBytesPerSec = 0L,
                savedUri = savedUri,
                errorMessage = null
            )
        }
        persistDownloads()
        // الجولة 34 (انهيار اكتمال التحميل): الملف
        // محفوظ والعنصر COMPLETED محفوظ قبل هذا —
        // فشل دخول المكتبة (Room/غلاف) كان يخرج
        // من مراقب العمل فيسقط التطبيق عند
        // الاكتمال. يُحتوى ويُعلَن بتنبيه صادق،
        // والملف في التنزيلات كما هو.
        runCatching {
            addCompletedDownloadToLibrary(
                downloadId, fileName, savedUri, mediaType
            )
        }.onFailure {
            _downloadDeleteNotice.value =
                "اكتمل التحميل وحُفظ الملف في التنزيلات، " +
                    "لكن تعذّر إدخاله إلى المكتبة — " +
                    "امسح جهازك من الإعدادات لإظهاره"
        }
        // بصمة صوت المقطع المنزَّل تزايدياً في الخلفية
        // إن كان المحرك متاحاً — فشلها لا يمسّ التنزيل.
        // الجولة 34: لا أول تحميل للمكتبة الأصلية
        // عند اكتمال تحميل لمستخدم لم يفتح «مجلد
        // الشخص»/الإعدادات في هذه الجلسة — انهيار
        // التهيئة الأصلي كان يظهر انهيارَ اكتمال.
        // من فتح القسم (بصماته محمّلة) يبقى
        // التزايدي له كما كان، وغيره يُمسح مقطعه
        // مع أول مسح يطلبه بصدق معروض في القسم.
        runCatching {
            if (SherpaSpeakerEngine.isNativeAvailable() &&
                _voiceprints.value != null
            ) {
                VoiceprintWorker.enqueueTrack(
                    getApplication<Application>(), savedUri
                )
            }
        }
        if (announce) {
            runCatching {
                showDownloadCompletionNotification(
                    downloadId, fileName, savedUri
                )
            }
        }
    }

    /**
     * إشعار اكتمال مؤجل لما بعد دمج/فصل الصوت —
     * بهوية نتيجة التحميل الثابتة (دفعة 5) فيحلّ
     * محل إشعار فشل سابق للتحميل نفسه.
     */
    private fun showDownloadCompletionNotification(
        downloadId: String,
        fileName: String,
        savedUri: String
    ) {
        postDownloadCompletionNotification(
            getApplication<Application>(),
            downloadId, fileName, savedUri
        )
    }

    /**
     * دمج صوت DASH: يعيد (رابط المدموج، حجمه) عند
     * النجاح وnull عند الفشل مع تنبيهه — الإنهاء
     * والإعلان عند المستدعي بعد المعالجة (الجولة 14).
     */
    private fun runFacebookAudioMux(
        downloadId: String,
        videoUri: String,
        audioUrl: String,
        onProgress: ((Int) -> Unit)? = null
    ): Pair<String, Long>? {
        val app = getApplication<Application>()
        val audioFile = File(app.cacheDir, "fb_mux_audio_$downloadId.m4a")
        val mergedFile = File(app.cacheDir, "fb_mux_merged_$downloadId.mp4")
        try {
            audioFile.delete()
            mergedFile.delete()
            val audioOk = try {
                // تنزيل الصوت النصف الأول إن عُرف حجمه،
                // والدمج نفسه النصف الثاني.
                downloadAudioToFile(audioUrl, audioFile) { percent ->
                    onProgress?.invoke(percent / 2)
                }
            } catch (_: Exception) {
                false
            }
            if (!audioOk || !audioFile.exists() || audioFile.length() <= 0L) {
                _downloadDeleteNotice.value = FACEBOOK_AUDIO_MUX_FAILED_NOTICE
                return null
            }
            val muxOk = try {
                muxVideoAudioToMp4(
                    app, Uri.parse(videoUri), audioFile, mergedFile
                ) { percent ->
                    onProgress?.invoke(50 + percent / 2)
                }
            } catch (_: Exception) {
                false
            }
            if (!muxOk || !mergedFile.exists() || mergedFile.length() <= 0L) {
                _downloadDeleteNotice.value = FACEBOOK_AUDIO_MUX_FAILED_NOTICE
                return null
            }
            // حُذف العنصر أثناء الدمج: لا إدخال مدموج يتيم.
            val item = _activeDownloads.value.find { it.id == downloadId }
                ?: return null
            val mergedUri = insertMergedVideoIntoDownloads(app, mergedFile, item.fileName)
            if (mergedUri == null) {
                _downloadDeleteNotice.value = FACEBOOK_AUDIO_MUX_FAILED_NOTICE
                return null
            }
            if (_activeDownloads.value.none { it.id == downloadId }) {
                runCatching {
                    app.contentResolver.delete(
                        Uri.parse(mergedUri), null, null
                    )
                }
                return null
            }
            // الفيديو بلا صوت يُحذَف من MediaStore بعد نجاح الإدخال.
            try {
                app.contentResolver.delete(Uri.parse(videoUri), null, null)
            } catch (_: Exception) {
            }
            return mergedUri to mergedFile.length()
        } finally {
            try {
                audioFile.delete()
            } catch (_: Exception) {
            }
            try {
                mergedFile.delete()
            } catch (_: Exception) {
            }
        }
    }

    /**
     * تنزيل ملف صوت منفصل (DASH) إلى ملف مؤقت — طلب
     * متصفح كامل. الجولة 14 (تدقيق P1): لا سقف إجمالي
     * 60 ثانية كان يفشل حتماً لصوت فيديو طويل على شبكة
     * ضعيفة فيبقى الفيديو صامتاً؛ مهلة قراءة فقط
     * (توقف فعلي) بلا سقف لمدة التنزيل الكلية.
     */
    private fun downloadAudioToFile(
        url: String,
        destFile: File,
        onProgress: ((Int) -> Unit)? = null
    ): Boolean {
        val client = DownloadWorker.sharedDownloadClient
        val resolvedUa = mediaUserAgentForUrl(url)
        repeat(2) { attempt ->
            try {
                val requestBuilder = Request.Builder().url(url)
                for ((name, value) in browserRequestHeaders()) {
                    requestBuilder.header(name, value)
                }
                if (resolvedUa != null) {
                    requestBuilder.header("User-Agent", resolvedUa)
                }
                mediaRefererForUrl(url)?.let { requestBuilder.header("Referer", it) }
                val response = client.newCall(requestBuilder.get().build()).execute()
                try {
                    if (!response.isSuccessful) {
                        if ((response.code == 429 || response.code >= 500) && attempt == 0) {
                            Thread.sleep(1_000L)
                            return@repeat
                        }
                        return false
                    }
                    val body = response.body ?: return false
                    val totalBytes = body.contentLength()
                    body.byteStream().use { input ->
                        destFile.outputStream().use { out ->
                            val buffer = ByteArray(64 * 1024)
                            var copied = 0L
                            var lastPercent = -1
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                out.write(buffer, 0, read)
                                copied += read
                                if (totalBytes > 0L) {
                                    val percent = (
                                        copied.coerceAtMost(totalBytes) *
                                            100 / totalBytes
                                        ).toInt().coerceAtMost(99)
                                    if (percent != lastPercent) {
                                        lastPercent = percent
                                        onProgress?.invoke(percent)
                                    }
                                }
                            }
                        }
                    }
                    if (destFile.exists() && destFile.length() > 0L) return true
                } finally {
                    response.close()
                }
            } catch (_: Exception) {
                if (attempt == 0) {
                    runCatching { Thread.sleep(1_000L) }
                }
            }
        }
        return false
    }

    /**
     * v1.0.24 — إدخال الفيديو المدموج في مجلد التنزيلات،
     * بالنمط نفسه في `insertAudioM4aIntoDownloads` لكن
     * بنوع MIME فيديو. ما قبل Q: المسار العام القديم.
     */
    private fun insertMergedVideoIntoDownloads(context: Context, sourceFile: File, fileName: String): String? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/MediaPlayer")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return null
                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        FileInputStream(sourceFile).use { input -> input.copyTo(out) }
                    } ?: run {
                        resolver.delete(uri, null, null)
                        return null
                    }
                    values.clear()
                    values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    uri.toString()
                } catch (_: Exception) {
                    resolver.delete(uri, null, null)
                    null
                }
            } else {
                @Suppress("DEPRECATION")
                val publicDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                val targetDir = File(publicDir, "MediaPlayer")
                try {
                    if (!targetDir.exists()) targetDir.mkdirs()
                    val destDir = if (targetDir.canWrite()) targetDir
                    else context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
                    // مهمة 835: اسم فريد عند التصادم
                    // وحذف الناقص عند فشل النسخ.
                    val dest = copyToUniqueDownloadsFile(
                        destDir, fileName, sourceFile
                    ) ?: return null
                    Uri.fromFile(dest).toString()
                } catch (_: Exception) {
                    null
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * v1.0.22 (الشريحة B، E2 + حكم 10) — فصل صوت فيسبوك بعد
     * الاكتمال: نسخ AAC الأصلي من MP4 إلى ملف مؤقت
     * (`extractAacToM4a`)، ثم إدخاله في مجلد التنزيلات
     * بالنمط نفسه في `DownloadWorker.saveFileToDownloads`
     * (IS_PENDING ثم 0)، ثم حذف MP4 الوسيط من MediaStore
     * وتبديل العنصر والمكتبة إلى .m4a. أي فشل → يُبقي MP4
     * ويُظهر A-1 كتنبيه (قناة `downloadDeleteNotice` نفسها).
     * تُستدعى من Dispatchers.IO؛ وتحديثات الحالة على Main.
     */
    /**
     * فصل AAC إلى .m4a: يعيد (رابط الصوت، حجمه) عند
     * النجاح وnull عند الفشل مع تنبيهه — الإنهاء عند
     * المستدعي بعد المعالجة (الجولة 14).
     */
    private fun runFacebookAudioSplit(
        downloadId: String,
        mp4Uri: String,
        m4aFileName: String,
        onProgress: ((Int) -> Unit)? = null
    ): Pair<String, Long>? {
        val app = getApplication<Application>()
        val tmpFile = File(app.cacheDir, "fb_audio_$downloadId.m4a")
        try {
            tmpFile.delete()
            val splitOk = try {
                extractAacToM4a(
                    app, Uri.parse(mp4Uri), tmpFile, onProgress
                )
            } catch (_: Exception) {
                false
            }
            if (!splitOk || !tmpFile.exists() || tmpFile.length() <= 0L) {
                _downloadDeleteNotice.value =
                    facebookFailureMessage(FacebookFailureKind.AUDIO_SPLIT_FAILED)
                return null
            }
            // حُذف العنصر أثناء الفصل: لا إدخال صوت يتيم.
            if (_activeDownloads.value.none { it.id == downloadId }) {
                return null
            }
            val m4aUri = insertAudioM4aIntoDownloads(app, tmpFile, m4aFileName)
            if (m4aUri == null) {
                _downloadDeleteNotice.value =
                    facebookFailureMessage(FacebookFailureKind.AUDIO_SPLIT_FAILED)
                return null
            }
            if (_activeDownloads.value.none { it.id == downloadId }) {
                runCatching {
                    app.contentResolver.delete(
                        Uri.parse(m4aUri), null, null
                    )
                }
                return null
            }
            // الوسيط MP4 يُحذَف من MediaStore بعد نجاح الإدخال.
            try {
                app.contentResolver.delete(Uri.parse(mp4Uri), null, null)
            } catch (_: Exception) {
            }
            return m4aUri to tmpFile.length()
        } finally {
            try {
                tmpFile.delete()
            } catch (_: Exception) {
            }
        }
    }

    /**
     * v1.0.22 — إدخال ملف .m4a في مجلد التنزيلات، بالنمط نفسه
     * في `DownloadWorker.saveFileToDownloads`: قيد IS_PENDING
     * أثناء النسخ ثم 0؛ وأي فشل يحذف المدخل ويعيد null.
     * ما قبل Q: المسار العام القديم (مرآة العامل).
     */
    private fun insertAudioM4aIntoDownloads(context: Context, sourceFile: File, fileName: String): String? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "audio/mp4")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/MediaPlayer")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return null
                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        FileInputStream(sourceFile).use { input -> input.copyTo(out) }
                    } ?: run {
                        resolver.delete(uri, null, null)
                        return null
                    }
                    values.clear()
                    values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    uri.toString()
                } catch (_: Exception) {
                    resolver.delete(uri, null, null)
                    null
                }
            } else {
                @Suppress("DEPRECATION")
                val publicDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                val targetDir = File(publicDir, "MediaPlayer")
                try {
                    if (!targetDir.exists()) targetDir.mkdirs()
                    val destDir = if (targetDir.canWrite()) targetDir
                    else context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
                    // مهمة 835: اسم فريد عند التصادم
                    // وحذف الناقص عند فشل النسخ.
                    val dest = copyToUniqueDownloadsFile(
                        destDir, fileName, sourceFile
                    ) ?: return null
                    Uri.fromFile(dest).toString()
                } catch (_: Exception) {
                    null
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun addCompletedDownloadToLibrary(
        downloadId: String,
        fileName: String,
        savedUri: String,
        mediaType: MediaType
    ) {
        val mediaId = "dl_$downloadId"
        val newItem = MediaItemData(
            id = mediaId,
            title = fileName,
            artistOrDesc = "محمّل • مجلد التنزيلات",
            // v1.0.19 (528): وقت الإضافة الآن (أول ظهور
            // للتنزيل في المكتبة)؛ الفنان "" (بلا وسوم هنا).
            addedAtMs = System.currentTimeMillis(),
            mediaUri = savedUri,
            // الجولة 3: غلاف المنصة المجلوب مبكراً إن وصل —
            // يظهر فوراً في المكتبة ومجلد الشخص (coverTrack
            // يقرأ artworkUri وبصمته تُحسب منه).
            artworkUri = artworkFileUriIfExists(
                getApplication<Application>(), ArtworkKind.EMBEDDED, mediaId
            ).orEmpty(),
            durationMs = 0L,
            mediaType = mediaType,
            category = "التحميلات",
            isLocal = true,
            // الجولة 22 (حزمة D): مسار الحفظ الحقيقي —
            // حفظ MediaStore (رابط محتوى) بـRELATIVE_PATH
            // Download/MediaPlayer دائماً، وملف ما قبل Q
            // هناك أيضاً إلا احتياط مجلد التطبيق عند تعذر
            // الكتابة — فلا ادّعاء مسار إلا حيث ثبت،
            // والباقي يشتقّ من رابط ملفه أو يبقى مجهولاً.
            folderPath = if (
                savedUri.startsWith("content://") ||
                savedUri.contains("Download/MediaPlayer")
            ) {
                "Download/MediaPlayer/"
            } else {
                ""
            },
            // مجلد الشخص: قناة المصدر من عنصر التنزيل نفسه.
            sourceChannel = _activeDownloads.value
                .firstOrNull { it.id == downloadId }?.sourceChannel.orEmpty(),
            // الجولة 13 (حزمة B): الرابط الأصلي القابل
            // لإعادة الفحص من عنصر التنزيل نفسه — أساس
            // «إعادة التحميل بصيغة أخرى» من قائمة العنصر
            // في المكتبة بعد خروج صف التنزيل من القائمة.
            sourceUrl = _activeDownloads.value
                .firstOrNull { it.id == downloadId }
                ?.let {
                    redownloadableSourceUrl(it.originUrl, it.url)
                }.orEmpty()
        )

        if (mediaType == MediaType.VIDEO) {
            if (_allVideos.value.none { it.id == mediaId }) {
                _allVideos.value = listOf(newItem) + _allVideos.value
                persistVideos()
            }
        } else {
            if (_allAudios.value.none { it.id == mediaId }) {
                _allAudios.value = listOf(newItem) + _allAudios.value
                persistAudios()
            }
        }

        _playlists.value = _playlists.value.map { pl ->
            if (pl.id == "downloads_playlist" && pl.items.none { it.id == mediaId }) {
                pl.copy(items = listOf(newItem) + pl.items)
            } else pl
        }
        persistPlaylists()

        val savedList = storage.loadDownloadedMedia()
        if (savedList.none { it.id == mediaId }) {
            storage.saveDownloadedMedia(listOf(newItem) + savedList)
        }

        // v1.0.16 (P2 الشريحة 2): الغلاف عند اكتمال التنزيل.
        // صوت: الصورة المضمّنة من الملف المحفوظ نفسه — تُقرأ
        // على IO (الاستخراج يفتح الملف) ثم يُحدَّث العنصر على
        // Main؛ فشلها يبقي `""` ولا يسقط شيئاً. فيديو: المصغّر
        // الحماسي نفسه (يغطيه المسار الكسول عند العرض أيضاً).
        // ملاحظة: `downloadItemToMediaItem` دالة نقية بلا
        // Context/IO؛ الغلاف يُضبط هنا عند الاكتمال، ومن
        // الجولة 4 يمرّره متصل التشغيل من ذاكرة الأغلفة
        // نفسها فلا يخلو تشغيل قائمة التنزيلات منه.
        // الجولة 3: غلاف منصة وصل مبكراً يسبق الكل؛ وإن لم
        // يصل بعد (تنزيل سريع/قتل عملية) محاولة أخيرة من
        // الرابط المحفوظ، وفشلها يعود للمسار القديم نفسه.
        fun fallbackArtwork() {
        if (mediaType == MediaType.VIDEO) {
            ensureVideoThumbnail(newItem)
        } else {
            BackgroundTasks.launchDetached {
                // v1.0.17 (517/A4 + 255): السلسلة كاملة في
                // `cacheAudioArtwork` (مضمّن ثم مجاور).
                val artUri = cacheAudioArtwork(
                    getApplication<Application>(),
                    mediaId,
                    extractImportMetadata(
                        getApplication<Application>(), Uri.parse(savedUri),
                        includeEmbeddedPicture = true
                    ),
                    savedUri
                )
                if (artUri.isNotBlank()) {
                    // v1.0.17 (NB-2): مرآة مسار الفيديو — إن
                    // لم يعد العنصر موجوداً عند انتهاء الكتابة
                    // يُحذف الملف اليتيم ولا يبقى بلا صاحب حتى
                    // الكنس/الإخلاء.
                    val found = withContext(Dispatchers.Main) {
                        updateItemArtwork(mediaId, artUri)
                    }
                    if (!found) {
                        deleteArtworkFile(
                            getApplication<Application>(),
                            ArtworkKind.EMBEDDED,
                            mediaId
                        )
                    }
                }
            }
        }
        }
        val coverUrl = _activeDownloads.value
            .firstOrNull { it.id == downloadId }?.thumbnailUrl
            ?.takeIf { it.isNotBlank() }
            ?: downloadPrefs.getString(downloadCoverUrlPrefKey(downloadId), null)
        when {
            newItem.artworkUri.isNotBlank() -> {
                downloadPrefs.edit()
                    .remove(downloadCoverUrlPrefKey(downloadId)).apply()
            }
            isPlausibleCoverUrl(coverUrl.orEmpty()) -> {
                BackgroundTasks.launchDetached {
                    val artUri = fetchDownloadCover(downloadId, coverUrl.orEmpty())
                    downloadPrefs.edit()
                        .remove(downloadCoverUrlPrefKey(downloadId)).apply()
                    if (artUri != null) {
                        val found = withContext(Dispatchers.Main) {
                            updateItemArtwork(mediaId, artUri)
                        }
                        if (!found) {
                            deleteArtworkFile(
                                getApplication<Application>(),
                                ArtworkKind.EMBEDDED,
                                mediaId
                            )
                        }
                    } else {
                        withContext(Dispatchers.Main) { fallbackArtwork() }
                    }
                }
            }
            else -> fallbackArtwork()
        }
    }

    override fun onCleared() {
        super.onCleared()
        inspectJob?.cancel()
        activeWorkJobs.values.forEach { it.cancel() }
        // حزمة F: مهمات إعادة الاستخراج خلفية الآن —
        // موت الـViewModel لا يلغيها (الإيقاف/الحذف
        // الصريحان وحدهما يلغياها).
        // v1.0.21 (الشريحة 4): إلغاء مستمع الشبكة مع ViewModel.
        try {
            val cm = getApplication<Application>()
                .getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            cm?.unregisterNetworkCallback(networkCallback)
        } catch (_: Exception) {
        }
    }
}
