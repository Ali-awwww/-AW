package com.example.media

import android.content.Context
import androidx.room.Room
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * الجولة 27 (حزمة D) — قراءة لقطة بجيل كتابة ثابت:
 * إن تغيّر جيل كتابات المكتبة أثناء القراءة فاللقطة
 * قد تكون ممزقة بين قائمتين كتبهما كاتب واحد تباعاً
 * (مسح يكتب الصوت ثم الفيديو)، فتُعاد القراءة حتى
 * تستقر أو تنفد المحاولات فيُقال ذلك بصدق للمستدعي
 * ([Pair.second] = false) بدل ادّعاء اتساق لم يحدث.
 * دالة نقية بالحقن لتُختبر حتمياً دون خيوط.
 */
internal fun <T> readWithStableGeneration(
    generation: () -> Long,
    maxAttempts: Int,
    read: () -> T
): Pair<T, Boolean> {
    require(maxAttempts >= 1)
    var last: T? = null
    repeat(maxAttempts) {
        val before = generation()
        val value = read()
        last = value
        if (generation() == before) return value to true
    }
    @Suppress("UNCHECKED_CAST")
    return (last as T) to false
}

/** نوع وسائط باسمه الحرفي، أو null لغير المعروف. */
internal fun mediaTypeOrNull(name: String): MediaType? =
    MediaType.entries.firstOrNull { it.name == name }

/**
 * الجولة 31 (حزمة D): صفوف عدّادات التشغيل إلى خريطة
 * بمفتاح النوع+المعرّف — صف بنوع تالف كان يقع على
 * AUDIO فيندمج عدّاد فيديو في عدّاد صوت بالمعرّف
 * نفسه أو يخترع عدّاد صوت لم يوجد. التالف يُسقَط
 * وحده، والسليم كما كان حرفياً.
 */
internal fun List<PlayCountEntity>.toPlayCountMap():
    Map<String, PlayCount> =
    mapNotNull { row ->
        val type = mediaTypeOrNull(row.mediaType)
            ?: return@mapNotNull null
        playCountKey(type, row.itemId) to PlayCount(
            itemId = row.itemId,
            mediaType = type,
            count = row.count,
            lastPlayedAtMs = row.lastPlayedAtMs
        )
    }.toMap()

/**
 * تحويل JSON → كائن، عنصراً واحداً، مع تحمّل الفساد: أي حقل مفقود
 * يأخذ قيمته الافتراضية. الجولة 31 (حزمة D، فصل صارم):
 * نوع وسائط حاضر غير معروف (فساد/ملف معدَّل) كان يقع
 * على AUDIO صامتاً — فيديو في قائمة تشغيل/سجل/نسخ
 * يصير صوتاً، وعنصر «audios» بنوع غريب يُقبل صوتاً
 * بينما توأمه في «videos» يُرفض. الآن رمي يلتقطه
 * محلل القائمة فيُتخطى العنصر ويُعدّ؛ الغياب/الفراغ
 * وحده (JSON قديم قبل الحقل) يبقى AUDIO كما كان.
 */
internal fun JSONObject.toMediaItemData(): MediaItemData = MediaItemData(
    id = optString("id"),
    title = optString("title"),
    artistOrDesc = optString("artistOrDesc"),
    mediaUri = optString("mediaUri"),
    artworkUri = optString("artworkUri"),
    durationMs = optLong("durationMs", 0L),
    mediaType = optString("mediaType").let { raw ->
        if (raw.isBlank()) {
            MediaType.AUDIO
        } else {
            mediaTypeOrNull(raw)
                ?: throw IllegalArgumentException(
                    "unknown mediaType: $raw"
                )
        }
    },
    category = optString("category", "General"),
    isFavorite = optBoolean("isFavorite", false),
    isLocal = optBoolean("isLocal", false),
    subtitleUri = optString("subtitleUri").takeIf { it.isNotBlank() },
    // v1.0.19 (528): JSON قديم بلا المفتاحين → الافتراضيان
    // ("" / 0) — فقوائم التشغيل والسجل المحفوظان قبل
    // الترقية يُقرآن بلا فقدان.
    artist = optString("artist", ""),
    addedAtMs = optLong("addedAtMs", 0L),
    // v1.0.20 (557): JSON قديم بلا هذه المفاتيح →
    // الافتراضيات ("" / 0 / 0) — كالمفتاحين أعلاه.
    album = optString("album", ""),
    trackNumber = optLong("trackNumber", 0L).toInt(),
    discNumber = optLong("discNumber", 0L).toInt(),
    // مجلد الشخص: JSON قديم بلا المفتاحين → "".
    sourceChannel = optString("sourceChannel", ""),
    folderPath = optString("folderPath", ""),
    // الجولة 13 (حزمة B): JSON قديم بلا المفتاح → "".
    sourceUrl = optString("sourceUrl", ""),
    // الجولة 21 (حزمة D): غياب المفتاح = لم يُحرَّر
    // (null)، وحضوره ولو فارغاً = تحرير صريح — فالفحص
    // بـ has لا بـ optString وحده، وإلا ضاع مسح فنان
    // قصداً عند أول قراءة JSON (قائمة/سجل/نسخ احتياطي).
    manualTitle = if (has("manualTitle")) optString("manualTitle") else null,
    manualArtist = if (has("manualArtist")) optString("manualArtist") else null,
    manualAlbum = if (has("manualAlbum")) optString("manualAlbum") else null,
    manualDescription = if (has("manualDescription")) optString("manualDescription") else null
)

internal fun MediaItemData.toJsonObject(): JSONObject = JSONObject().apply {
    put("id", id)
    put("title", title)
    put("artistOrDesc", artistOrDesc)
    put("mediaUri", mediaUri)
    put("artworkUri", artworkUri)
    put("durationMs", durationMs)
    put("mediaType", mediaType.name)
    put("category", category)
    put("isFavorite", isFavorite)
    put("isLocal", isLocal)
    put("subtitleUri", subtitleUri ?: "")
    // v1.0.19 (528): الحقلان الجديدان في JSON — فتعبُر
    // قوائم التشغيل والسجل (مخزَّنتان JSON في الصف) دون
    // فقدان، ويعبر ترحيل JSON→Room بهما.
    put("artist", artist)
    put("addedAtMs", addedAtMs)
    // v1.0.20 (557): الحقول الثلاثة الجديدة في JSON —
    // كالمفتاحين أعلاه.
    put("album", album)
    put("trackNumber", trackNumber)
    put("discNumber", discNumber)
    put("sourceChannel", sourceChannel)
    put("folderPath", folderPath)
    // الجولة 13 (حزمة B): الرابط الأصلي يعبر JSON
    // (قوائم/سجل/نسخ احتياطي) كما يعبر Room.
    put("sourceUrl", sourceUrl)
    // الجولة 21 (حزمة D): الوسوم اليدوية تعبر JSON
    // (قوائم/سجل/نسخ احتياطي)؛ null لا يُكتب مفتاحه
    // أصلاً فيبقى غيابه = لا تحرير عند القراءة.
    manualTitle?.let { put("manualTitle", it) }
    manualArtist?.let { put("manualArtist", it) }
    manualAlbum?.let { put("manualAlbum", it) }
    manualDescription?.let { put("manualDescription", it) }
}

/**
 * تحليل متحمّل (F7): مصفوفة JSON إلى عناصر + عدد المتخطّى. عنصر
 * تالف واحد يُتخطّى ويُعَدّ، والباقي يُحفَظ — لا `catch → emptyList()`
 * على القائمة كلها بعد اليوم. مصفوفة عليا غير قابلة للتحليل أصلاً
 * (ليست JSON صالحاً) تعيد قائمة فارغة ومتخطّى 0 — موثّقة هنا.
 */
fun parseMediaItemJsonArray(raw: String): Pair<List<MediaItemData>, Int> {
    val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList<MediaItemData>() to 0
    val items = mutableListOf<MediaItemData>()
    var skipped = 0
    for (i in 0 until arr.length()) {
        try {
            items.add(arr.getJSONObject(i).toMediaItemData())
        } catch (_: Exception) {
            skipped++
        }
    }
    return items to skipped
}

fun parsePlaylistJsonArray(raw: String): Pair<List<Playlist>, Int> {
    val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList<Playlist>() to 0
    val playlists = mutableListOf<Playlist>()
    var skipped = 0
    for (i in 0 until arr.length()) {
        try {
            val obj = arr.getJSONObject(i)
            // الجولة 33 (حزمة D، صيد أخطاء): حقل
            // items غائب/تالف النوع كان يصير قائمة
            // فارغة صامتة — ملخص الاستعادة يدّعي
            // سلامة كاملة وعناصر قائمة سقطت،
            // وترحيل المكتبة يحذف خامها كأن شيئاً
            // لم يُفقد. يُعدّ متخطّى كعنصر تالف.
            val itemsArr = obj.optJSONArray("items")
            if (itemsArr == null) skipped++
            val safeItemsArr = itemsArr ?: JSONArray()
            val items = mutableListOf<MediaItemData>()
            for (j in 0 until safeItemsArr.length()) {
                try {
                    items.add(safeItemsArr.getJSONObject(j).toMediaItemData())
                } catch (_: Exception) {
                    // عنصر تالف داخل قائمة يُتخطّى وحده،
                    // والقائمة تبقى — الجولة 32 (حزمة D):
                    // ويُعدّ في المتخطّى، فملخص استعادة
                    // النسخ كان يدّعي سلامة كاملة وعناصر
                    // قوائم سقطت صامتة، وترحيل المكتبة
                    // يحذف خامها كأن شيئاً لم يُفقد.
                    skipped++
                }
            }
            // الجولة 33: نقطة استئناف حاضرة تالفة
            // النوع تُعدّ متخطّاة كذلك لا تختفي.
            if (obj.has("checkpoint") &&
                !obj.isNull("checkpoint") &&
                obj.optJSONObject("checkpoint") == null
            ) {
                skipped++
            }
            val cpObj = obj.optJSONObject("checkpoint")
            val checkpoint = cpObj?.let {
                PlaylistCheckpoint(
                    playlistId = it.optString("playlistId"),
                    trackId = it.optString("trackId"),
                    trackTitle = it.optString("trackTitle"),
                    positionMs = it.optLong("positionMs", 0L),
                    durationMs = it.optLong("durationMs", 0L),
                    updatedAt = it.optLong("updatedAt", 0L)
                )
            }
            playlists.add(
                Playlist(
                    id = obj.optString("id"),
                    name = obj.optString("name"),
                    description = obj.optString("description", ""),
                    items = items,
                    checkpoint = checkpoint,
                    sourceTreeUri = obj.optString("sourceTreeUri").takeIf { it.isNotBlank() }
                )
            )
        } catch (_: Exception) {
            skipped++
        }
    }
    return playlists to skipped
}

fun parseHistoryJsonArray(raw: String): Pair<List<PlaybackHistoryEntry>, Int> {
    val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList<PlaybackHistoryEntry>() to 0
    val entries = mutableListOf<PlaybackHistoryEntry>()
    var skipped = 0
    for (i in 0 until arr.length()) {
        try {
            val obj = arr.getJSONObject(i)
            val itemObj = obj.getJSONObject("item")
            entries.add(
                PlaybackHistoryEntry(
                    item = itemObj.toMediaItemData(),
                    lastPositionMs = obj.optLong("lastPositionMs", 0L),
                    durationMs = obj.optLong("durationMs", 0L),
                    playedAt = obj.optLong("playedAt", 0L)
                )
            )
        } catch (_: Exception) {
            skipped++
        }
    }
    return entries to skipped
}

fun parseDownloadJsonArray(raw: String): Pair<List<DownloadItem>, Int> {
    val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList<DownloadItem>() to 0
    val items = mutableListOf<DownloadItem>()
    var skipped = 0
    for (i in 0 until arr.length()) {
        try {
            val obj = arr.getJSONObject(i)
            val savedStatus = runCatching {
                DownloadStatus.valueOf(obj.optString("status"))
            }.getOrDefault(DownloadStatus.FAILED)
            // الجولة 12 (حزمة B): الحالة المحفوظة تبقى كما
            // هي — DOWNLOADING/QUEUED لا تتحول PAUSED عند
            // القراءة، وإلا صار مسار إعادة الربط بعامل
            // WorkManager الجاري ميتاً (يبحث عنهما فلا
            // يجدهما). إعادة الربط عند الإقلاع تحكم: عامل
            // جارٍ يُراقَب حتى اكتماله، وبلا عمل أصلاً
            // يتحول العنصر PAUSED هناك بصدق.
            val restoredStatus = savedStatus
            items.add(
                DownloadItem(
                    id = obj.optString("id"),
                    url = obj.optString("url"),
                    fileName = obj.optString("fileName"),
                    progress = obj.optDouble("progress", 0.0).toFloat(),
                    bytesDownloaded = obj.optLong("bytesDownloaded", 0L),
                    totalBytes = obj.optLong("totalBytes", -1L),
                    speedBytesPerSec = 0L,
                    status = restoredStatus,
                    // الجولة 31: نوع حاضر غير معروف
                    // يُتخطى ويُعدّ (رمي يلتقطه محلل
                    // القائمة) بدل تحويل تنزيل صوتي
                    // فيديو صامتاً؛ الغائب قديماً VIDEO.
                    mediaType = obj.optString("mediaType")
                        .let { raw ->
                            if (raw.isBlank()) {
                                MediaType.VIDEO
                            } else {
                                mediaTypeOrNull(raw)
                                    ?: throw IllegalArgumentException(
                                        "unknown mediaType: $raw"
                                    )
                            }
                        },
                    savedUri = obj.optString("savedUri").takeIf { it.isNotBlank() },
                    errorMessage = obj.optString("errorMessage").takeIf { it.isNotBlank() },
                    supportsResume = obj.optBoolean("supportsResume", true),
                    // v1.0.23 (580) — JSON قديم بلا المفتاح يُعطي ""
                    // (لا يعطّل الاستعادة ولا يُسقِط العنصر).
                    originUrl = obj.optString("originUrl"),
                    sourceChannel = obj.optString("sourceChannel"),
                    // الجولة 3: JSON قديم بلا المفتاح → "".
                    thumbnailUrl = obj.optString("thumbnailUrl"),
                    timestamp = obj.optLong("timestamp", System.currentTimeMillis())
                )
            )
        } catch (_: Exception) {
            skipped++
        }
    }
    return items to skipped
}

/**
 * استمرارية المكتبة (البند 84، v1.0.7): الواجهة العامة نفسها تماماً
 * كما في v1.0.6 (load/save الستة)، فلا يتغير أي متصل؛ والخلفية
 * Room بدل JSON في SharedPreferences.
 *
 * - الترحيل لمرة واحدة [migrateFromJsonIfNeeded]: عند أول وصول إلى
 *   Room، تُنسخ سلاسل JSON الست الخام تحت مفاتيح `<key>.bak_v1`
 *   أولاً (قبل أي كتابة Room)، ثم تُحلَّل بالمحللات المتحملة وتُدرج،
 *   ثم يُرفع علم `room_migrated_v1`. الجولة 17 (تدقيق P3 بند 54):
 *   بعد تأكيد الترحيل بقراءة راجعة تطابق الأعداد، تُحذف مفاتيح
 *   JSON القديمة ونسخها `.bak_v1` — كانت تبقى للأبد حجماً
 *   وخصوصية. عند أي شك (قراءة راجعة لا تطابق، أو Room لا
 *   يُقرأ) تبقى النسخ كما هي ولا يُحذف شيء.
 * - الواجهة متزامنة كما كانت، عبر `runBlocking(Dispatchers.IO)`
 *   داخل كل دالة: المكتبة صغيرة (مئات الصفوف)، والتحميلات عند
 *   البدء/بعد المسح. TODO: الانتقال إلى suspend/Flow في إصدار لاحق.
 * - `databaseOverride` درز اختبار فقط (قاعدة في الذاكرة في اختبارات
 *   Robolectric)؛ الإنتاج يبني قاعدة الملف دائماً.
 */

/**
 * v1.0.21 (الشريحة 5.3) — درز نقي: كم عنصراً يُسقِط قصّ
 * `saveDownloads` عند حدّ [LibraryPersistence.MAX_DOWNLOADS]؟
 * 0 عند الحدّ أو دونه — فالجلوس «عند السقف» وحده لا يُشعِل
 * الملاحظة؛ القصّ الفعلي وحده يفعل.
 */
/**
 * الجولة 17 (بند 54) — هل تحمل سلسلة JSON القديمة
 * عناصر فعلاً؟ فارغ/غياب/`[]` = لا. ما عداها يُعامل
 * كبيانات لا تُحذف عند أي شك في الترحيل.
 */
internal fun legacyRawHasEntries(raw: String?): Boolean {
    val trimmed = raw?.trim().orEmpty()
    return trimmed.isNotEmpty() && trimmed != "[]"
}

/**
 * الجولة 31 (حزمة D، صيد أخطاء): اختيار خام الترحيل
 * أو نسخته الاحتياطية — خام حاضر تالف (ليس مصفوفة
 * JSON أصلاً) كان يغلب `.bak_v1` الصالحة فيُرحَّل
 * فراغٌ فوق مكتبة حقيقية، ثم تُدهس النسخة الصالحة
 * بالخام التالف عند كتابة الاحتياط. الخام القابل
 * للتحليل (ولو `[]` فارغاً بقرار المستخدم) يغلب
 * دائماً؛ التالف وحده يسقط للنسخة إن صلحت.
 */
internal fun legacyRawOrBackup(
    raw: String?,
    backup: String?
): String? {
    fun parseable(value: String?): Boolean =
        value != null && runCatching {
            JSONArray(value.trim())
        }.isSuccess
    return when {
        parseable(raw) -> raw
        parseable(backup) -> backup
        else -> raw ?: backup
    }
}

internal fun countDownloadsTrimmed(
    incomingSize: Int,
    maxDownloads: Int = LibraryPersistence.MAX_DOWNLOADS
): Int = maxOf(0, incomingSize - maxDownloads)

class LibraryPersistence(
    context: Context,
    databaseOverride: AWLibraryDatabase? = null
) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("media_player_storage", Context.MODE_PRIVATE)

    private val db: AWLibraryDatabase by lazy {
        databaseOverride ?: Room.databaseBuilder(
            appContext,
            AWLibraryDatabase::class.java,
            DATABASE_NAME
        ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11).build()
    }

    companion object {
        private const val DATABASE_NAME = "aw_library.db"
        private const val KEY_HISTORY = "playback_history_json"
        private const val KEY_DOWNLOADED_ITEMS = "downloaded_media_json"
        private const val KEY_VIDEOS = "library_videos_json"
        private const val KEY_AUDIOS = "library_audios_json"
        private const val KEY_PLAYLISTS = "playlists_json"
        private const val KEY_DOWNLOAD_TASKS = "download_tasks_json"
        private const val KEY_MIGRATED = "room_migrated_v1"
        // الجولة 32 (حزمة D): ترحيل لم يتأكد (عناصر
        // تُخطّيت/خام فُقد عند التحليل/أعداد لا
        // تطابق) يُبقي الخام ونسخته للاسترداد
        // اليدوي — وتنظيف الإقلاع التالي كان يحذفهما
        // لمجرد أن Room مقروء، فيلغي قرار الإبقاء.
        // العلامة تفرّق «بقايا ترحيل مؤكد قديم» من
        // «نسخة وحيدة محفوظة عمداً».
        private const val KEY_LEGACY_KEPT =
            "room_legacy_kept_v1"
        // البند 145: الحدّ المسمّى الواحد لسجل التشغيل — يستخدمه
        // MediaPlayerViewModel بدل رقم مكرر (كان take(30)).
        internal const val MAX_HISTORY = 30
        // v1.0.21 (الشريحة 5.3): كان private — صار internal
        // ليشترك فيه `persistDownloads` في ViewModel (قاعدة
        // «تبقى الملاحظة حتى تنكمش القائمة دون 50»).
        internal const val MAX_DOWNLOADS = 50

        // v1.0.18 (A2): أسماء القوائم `internal` — يستعملها
        // MediaPlayerViewModel عند تحديث صف واحد بالاسم.
        internal const val LIST_AUDIOS = "audios"
        internal const val LIST_VIDEOS = "videos"
        internal const val LIST_DOWNLOADED = "downloaded"
    }

    @Volatile
    private var migrationAttempted = false

    /**
     * الجولة 27 (حزمة D) — جيل كتابات المكتبة الداخلة
     * في النسخ الاحتياطي (قوائم الوسائط/التشغيل/السجل/
     * عدّادات التشغيل وتحديثات الغلاف الصفّية): يرتفع
     * عند كل كتابة فعلية، فيكشف تصدير النسخ أن كاتباً
     * (مسحاً غالباً) كتب أثناء لقطته فيعيدها بدل نسخ
     * ممزق بين حالة قبل المسح وبعده. مهام التنزيل
     * والبصمات ليست في النسخ فلا ترفعه.
     */
    private val libraryWriteGeneration = AtomicLong(0L)

    fun libraryWriteGeneration(): Long =
        libraryWriteGeneration.get()

    private fun bumpLibraryWriteGeneration() {
        libraryWriteGeneration.incrementAndGet()
    }

    /** مفاتيح JSON الستة القديمة قبل Room. */
    private val legacyJsonKeys = listOf(
        KEY_HISTORY, KEY_DOWNLOADED_ITEMS, KEY_VIDEOS,
        KEY_AUDIOS, KEY_PLAYLISTS, KEY_DOWNLOAD_TASKS
    )

    /**
     * الجولة 17 (تدقيق P3 بند 54) — حذف JSON القديم
     * ونسخه `.bak_v1` بعد ترحيل مؤكد، بحذر لا يفقد
     * بيانات: لا حذف إلا وRoom مقروء فعلاً الآن
     * (استعلامات الجداول الستة تنجح). علم الترحيل
     * وحده لا يكفي إن كان Room تالفاً — النسخ تبقى
     * عندها نسخة الطوارئ الوحيدة. يُستدعى مرة في
     * العملية من [migrateFromJsonIfNeeded].
     */
    private fun cleanupLegacyJsonAfterConfirmedMigration() {
        if (prefs.getBoolean(KEY_LEGACY_KEPT, false)) return
        val hasLegacy = legacyJsonKeys.any { key ->
            prefs.contains(key) || prefs.contains("$key.bak_v1")
        }
        if (!hasLegacy) return
        val roomRowCount = runCatching {
            db.historyDao().getAll().size +
                db.mediaItemDao().getByList(LIST_DOWNLOADED).size +
                db.mediaItemDao().getByList(LIST_VIDEOS).size +
                db.mediaItemDao().getByList(LIST_AUDIOS).size +
                db.playlistDao().getAll().size +
                db.downloadTaskDao().getAll().size
        }.getOrNull() ?: return
        // حارس إضافي: Room فارغ تماماً وبقايا JSON
        // تحمل عناصر — قد يكون ملف القاعدة حُذف
        // وبقيت التفضيلات، فالبقايا عندها النسخة
        // الوحيدة ولا تُحذف. (مكتبة أفرغها المستخدم
        // فعلاً تبقي بقاياها — ثمن أمان مقصود.)
        val legacyHasEntries = legacyJsonKeys.any { key ->
            legacyRawHasEntries(prefs.getString(key, null)) ||
                legacyRawHasEntries(
                    prefs.getString("$key.bak_v1", null)
                )
        }
        if (roomRowCount == 0 && legacyHasEntries) return
        val edit = prefs.edit()
        legacyJsonKeys.forEach { key ->
            edit.remove(key)
            edit.remove("$key.bak_v1")
        }
        edit.commit()
    }

    /**
     * ترحيل لمرة واحدة من JSON إلى Room. آمن لإعادة التشغيل: الجداول
     * تُمسح قبل الإدراج، فإعادة التشغيل بعد فشل جزئي لا تكرر صفوفاً.
     * الجولة 17 (بند 54): بعد الإدراج قراءة راجعة تقارن أعداد
     * الصفوف بالمُحلَّل (بمفاتيحه الفريدة — التكرار بالمعرّف
     * ينهار بـ REPLACE كما كان)؛ التطابق وحده يحذف JSON
     * القديم و`.bak_v1` مع رفع العلم في commit واحد، وعدم
     * التطابق يرفع العلم (Room صار المرجع، فلا إعادة ترحيل
     * تمسح تعديلات لاحقة) ويُبقي النسخ للاسترداد اليدوي.
     * تُستدعى من داخل `runBlocking(Dispatchers.IO)`
     * فقط — لا تستدعِها من الخيط الرئيسي.
     */
    @Synchronized
    fun migrateFromJsonIfNeeded() {
        if (migrationAttempted) return
        migrationAttempted = true
        try {
            migrateFromJsonInternal()
        } catch (e: Exception) {
            // الجولة 33 (حزمة D، صيد أخطاء): فشل
            // الترحيل منتصفه (Room مغلق/قرص) كان
            // يبقي علم المحاولة مرفوعاً طوال
            // العملية، فكل قراءة تالية تثق بقاعدة
            // نصف مرحّلة وحفظ لاحق يكتب فوقها —
            // رغم أن علم الترحيل الدائم لم يُرفع
            // والخام باقٍ. إعادة المحاولة عند
            // الوصول التالي (الجداول تُمسح قبل
            // الإدراج فهي آمنة) بدل ثقة كاذبة.
            migrationAttempted = false
            throw e
        }
    }

    private fun migrateFromJsonInternal() {
        if (prefs.getBoolean(KEY_MIGRATED, false)) {
            // ترحيل قديم مؤكد بالعلم منذ نسخة سابقة:
            // تنظيف البقايا إن كان Room مقروءاً الآن.
            cleanupLegacyJsonAfterConfirmedMigration()
            return
        }

        // الخام أولاً، و`.bak_v1` سقوطاً إن غاب الخام
        // (حذف يدوي/فساد جزئي) — النسخة الاحتياطية
        // لا تُهمل وهي تحمل البيانات وحدها.
        val rawByKey = legacyJsonKeys.associateWith { key ->
            legacyRawOrBackup(
                prefs.getString(key, null),
                prefs.getString("$key.bak_v1", null)
            )
        }
        if (rawByKey.values.all { it == null }) {
            prefs.edit().putBoolean(KEY_MIGRATED, true).commit()
            return
        }

        // 1. النسخة الاحتياطية أولاً — قبل أي كتابة Room.
        val backupEdit = prefs.edit()
        rawByKey.forEach { (key, raw) ->
            // الجولة 31: خام تالف لا يدهس نسخة قائمة
            // (قد تكون الصالحة الوحيدة) — الاحتياط
            // يُكتب من مصدر قابل للتحليل فقط.
            if (raw != null && runCatching {
                    JSONArray(raw.trim())
                }.isSuccess
            ) {
                backupEdit.putString("$key.bak_v1", raw)
            }
        }
        backupEdit.commit()

        // 2. تحليل متحمّل + إدراج (الجداول تُمسح أولاً لإعادة آمنة).
        val (history, historySkipped) = rawByKey[KEY_HISTORY]?.let { parseHistoryJsonArray(it) }
            ?: (emptyList<PlaybackHistoryEntry>() to 0)
        val (downloaded, downloadedSkipped) = rawByKey[KEY_DOWNLOADED_ITEMS]?.let { parseMediaItemJsonArray(it) }
            ?: (emptyList<MediaItemData>() to 0)
        val (videos, videosSkipped) = rawByKey[KEY_VIDEOS]?.let { parseMediaItemJsonArray(it) }
            ?: (emptyList<MediaItemData>() to 0)
        val (audios, audiosSkipped) = rawByKey[KEY_AUDIOS]?.let { parseMediaItemJsonArray(it) }
            ?: (emptyList<MediaItemData>() to 0)
        val (playlists, playlistsSkipped) = rawByKey[KEY_PLAYLISTS]?.let { parsePlaylistJsonArray(it) }
            ?: (emptyList<Playlist>() to 0)
        val (downloads, downloadsSkipped) = rawByKey[KEY_DOWNLOAD_TASKS]?.let { parseDownloadJsonArray(it) }
            ?: (emptyList<DownloadItem>() to 0)
        // الجولة 32 (حزمة D، صيد أخطاء): أي عنصر
        // تُخطّي عند التحليل (تالف/نوع مجهول بعد
        // صرامة الجولة 31) كان يُبتلع عدّه فيُعدّ
        // الترحيل مؤكداً ويُحذف الخام ونسخته
        // `.bak_v1` — النسخة الوحيدة الباقية من
        // العنصر الساقط. التخطي وحده يمنع التأكيد:
        // العلم يُرفع وRoom مرجع، والخام يبقى
        // للاسترداد اليدوي كحالة عدم التطابق.
        val parseSkipped = historySkipped + downloadedSkipped +
            videosSkipped + audiosSkipped + playlistsSkipped +
            downloadsSkipped

        db.historyDao().replaceAll(history.map { it.toEntity() })
        db.mediaItemDao().replaceList(LIST_DOWNLOADED, downloaded.map { it.toEntity(LIST_DOWNLOADED) })
        db.mediaItemDao().replaceList(LIST_VIDEOS, videos.map { it.toEntity(LIST_VIDEOS) })
        db.mediaItemDao().replaceList(LIST_AUDIOS, audios.map { it.toEntity(LIST_AUDIOS) })
        db.playlistDao().replaceAll(playlists.map { it.toEntity() })
        db.downloadTaskDao().replaceAll(downloads.map { it.toEntity() })

        // 3. تأكيد بقراءة راجعة: الأعداد بالمفاتيح
        // الفريدة (تكرار المعرّف ينهار بـ REPLACE).
        // خام غير فارغ حُلِّل إلى صفر عناصر (JSON
        // علوي تالف) ليس تأكيداً — نسخته تبقى.
        val rawLostInParse =
            (legacyRawHasEntries(rawByKey[KEY_HISTORY]) &&
                history.isEmpty()) ||
                (legacyRawHasEntries(rawByKey[KEY_DOWNLOADED_ITEMS]) &&
                    downloaded.isEmpty()) ||
                (legacyRawHasEntries(rawByKey[KEY_VIDEOS]) &&
                    videos.isEmpty()) ||
                (legacyRawHasEntries(rawByKey[KEY_AUDIOS]) &&
                    audios.isEmpty()) ||
                (legacyRawHasEntries(rawByKey[KEY_PLAYLISTS]) &&
                    playlists.isEmpty()) ||
                (legacyRawHasEntries(rawByKey[KEY_DOWNLOAD_TASKS]) &&
                    downloads.isEmpty())
        val confirmed = !rawLostInParse && parseSkipped == 0 &&
            runCatching {
            db.historyDao().getAll().size == history.size &&
                db.mediaItemDao().getByList(LIST_DOWNLOADED).size ==
                downloaded.distinctBy { it.id }.size &&
                db.mediaItemDao().getByList(LIST_VIDEOS).size ==
                videos.distinctBy { it.id }.size &&
                db.mediaItemDao().getByList(LIST_AUDIOS).size ==
                audios.distinctBy { it.id }.size &&
                db.playlistDao().getAll().size ==
                playlists.distinctBy { it.id }.size &&
                db.downloadTaskDao().getAll().size ==
                downloads.distinctBy { it.id }.size
        }.getOrDefault(false)

        // 4. العلم — ومع التأكيد حذف القديم في commit
        // واحد؛ بلا تأكيد تبقى النسخ ولا تُمسّ.
        val edit = prefs.edit().putBoolean(KEY_MIGRATED, true)
        if (confirmed) {
            legacyJsonKeys.forEach { key ->
                edit.remove(key)
                edit.remove("$key.bak_v1")
            }
            edit.remove(KEY_LEGACY_KEPT)
        } else {
            // الجولة 32: الإبقاء قرار معلَّم لا بقايا
            // عابرة — تنظيف الإقلاع التالي يحترمه.
            edit.putBoolean(KEY_LEGACY_KEPT, true)
        }
        edit.commit()
    }

    private fun ensureMigrated() = migrateFromJsonIfNeeded()

    /** لقطة إقلاع واحدة: كل قوائم المكتبة بقراءة متوازية. */
    data class StartupSnapshot(
        val downloaded: List<MediaItemData>,
        val videos: List<MediaItemData>,
        val audios: List<MediaItemData>,
        val history: List<PlaybackHistoryEntry>,
        val downloads: List<DownloadItem>,
        val playlists: List<Playlist>,
        // الجولة 17: عدّادات التشغيل بمفتاح playCountKey.
        val playCounts: Map<String, PlayCount> = emptyMap()
    )

    /**
     * الجولة 6 — إقلاع محجوب: كان ViewModel يقرأ ست قوائم
     * بستة runBlocking متتالية على الخيط الرئيسي، فيدفع
     * مجموع أزمنتها قبل أول إطار. الآن runBlocking واحد
     * واستعلامات متوازية على IO — الزمن أطول استعلام لا
     * مجموعها، والدلالة متزامنة كما كانت حرفياً.
     */
    fun loadStartupSnapshot(): StartupSnapshot {
        // حفظ معلّق من نسخة سابقة يُفرَّغ قبل القراءة فلا
        // تُقرأ حالة أقدم من آخر تعديل.
        flushPendingSaves()
        return runBlocking(Dispatchers.IO) {
            ensureMigrated()
            coroutineScope {
                val downloaded = async {
                    db.mediaItemDao().getByList(LIST_DOWNLOADED)
                        .map { it.toMediaItem() }
                }
                val videos = async {
                    db.mediaItemDao().getByList(LIST_VIDEOS)
                        .map { it.toMediaItem() }
                }
                val audios = async {
                    db.mediaItemDao().getByList(LIST_AUDIOS)
                        .map { it.toMediaItem() }
                }
                val history = async {
                    db.historyDao().getAll().mapNotNull { it.toEntry() }
                }
                val downloads = async {
                    db.downloadTaskDao().getAll()
                        .map { it.toDownloadItem() }
                }
                val playlists = async {
                    db.playlistDao().getAll().map { it.toPlaylist() }
                }
                val playCounts = async {
                    db.playCountDao().getAll().toPlayCountMap()
                }
                StartupSnapshot(
                    downloaded = downloaded.await(),
                    videos = videos.await(),
                    audios = audios.await(),
                    history = history.await(),
                    downloads = downloads.await(),
                    playlists = playlists.await(),
                    playCounts = playCounts.await()
                )
            }
        }
    }

    /**
     * الجولة 27 (حزمة D) — لقطة تصدير متسقة: قراءة
     * متسلسلة داخل معاملة قراءة واحدة (لقطة SQLite
     * واحدة لكل الجداول، لا استعلامات متوازية قد ترى
     * كتابات مختلفة)، مع إعادة إن كتب كاتب مكتبة
     * أثناءها (جيل الكتابة تغيّر). يعيد اللقطة وهل
     * استقرت فعلاً — false تعني أن الكتابة لم تهدأ
     * خلال [maxAttempts] فيُعلَن ذلك في ملخص التصدير
     * بدل ادّعاء اتساق. الحفظ المعلّق يُفرَّغ قبل كل
     * محاولة فلا تُقرأ حالة أقدم من آخر تعديل.
     */
    fun loadConsistentSnapshot(
        maxAttempts: Int = 3
    ): Pair<StartupSnapshot, Boolean> {
        ensureMigrated()
        var flushed = true
        val (snapshot, stable) = readWithStableGeneration(
            generation = { libraryWriteGeneration() },
            maxAttempts = maxAttempts
        ) {
            flushed = flushPendingSaves()
            runBlocking(Dispatchers.IO) {
                db.runInTransaction(Callable {
                    StartupSnapshot(
                        downloaded = db.mediaItemDao()
                            .getByList(LIST_DOWNLOADED)
                            .map { it.toMediaItem() },
                        videos = db.mediaItemDao()
                            .getByList(LIST_VIDEOS)
                            .map { it.toMediaItem() },
                        audios = db.mediaItemDao()
                            .getByList(LIST_AUDIOS)
                            .map { it.toMediaItem() },
                        history = db.historyDao().getAll()
                            .mapNotNull { it.toEntry() },
                        downloads = db.downloadTaskDao().getAll()
                            .map { it.toDownloadItem() },
                        playlists = db.playlistDao().getAll()
                            .map { it.toPlaylist() },
                        playCounts = db.playCountDao().getAll()
                            .toPlayCountMap()
                    )
                })
            }
        }
        return snapshot to (stable && flushed)
    }

    /**
     * الجولة 27 (حزمة D) — كتابة الاستعادة كلها بمعاملة
     * Room واحدة: القوائم الثلاث وقوائم التشغيل والسجل
     * وعدّادات التشغيل (إن حملها النسخ) تُستبدل معاً
     * أو لا يُستبدل شيء. موت العملية أو فشل منتصف
     * الاستعادة كان يترك مكتبة ممزقة (صوت مستعاد
     * وفيديو/قوائم قديمة) حتى يعيد الاستئناف المحاولة؛
     * الآن نافذة الموت قبل الالتزام تبقي المكتبة
     * القديمة كاملة، وبعده الجديدة كاملة. الحفظ
     * المعلّق الأقدم يُلغى لكل قائمة فلا يكتب فوقها.
     * الإعدادات والأغلفة/الترجمات ملفات وتفضيلات خارج
     * المعاملة — حدّها موثق عند المستدعي.
     */
    fun replaceLibraryForRestore(
        audios: List<MediaItemData>,
        videos: List<MediaItemData>,
        downloaded: List<MediaItemData>,
        playlists: List<Playlist>,
        history: List<PlaybackHistoryEntry>,
        playCounts: Collection<PlayCount>?
    ) = runBlocking(Dispatchers.IO) {
        ensureMigrated()
        cancelPendingSave(LIST_AUDIOS)
        cancelPendingSave(LIST_VIDEOS)
        cancelPendingSave(LIST_DOWNLOADED)
        cancelPendingSave("playlists")
        cancelPendingSave("history")
        synchronized(saveWriteLock) {
            db.runInTransaction {
                db.mediaItemDao().replaceList(
                    LIST_AUDIOS, audios.map { it.toEntity(LIST_AUDIOS) }
                )
                db.mediaItemDao().replaceList(
                    LIST_VIDEOS, videos.map { it.toEntity(LIST_VIDEOS) }
                )
                db.mediaItemDao().replaceList(
                    LIST_DOWNLOADED,
                    downloaded.map { it.toEntity(LIST_DOWNLOADED) }
                )
                db.playlistDao().replaceAll(
                    playlists.map { it.toEntity() }
                )
                db.historyDao().replaceAll(
                    history.take(MAX_HISTORY).map { it.toEntity() }
                )
                if (playCounts != null) {
                    db.playCountDao().replaceAll(
                        playCounts
                            .filter {
                                it.itemId.isNotBlank() && it.count > 0
                            }
                            .map {
                                PlayCountEntity(
                                    mediaType = it.mediaType.name,
                                    itemId = it.itemId,
                                    count = it.count,
                                    lastPlayedAtMs = it.lastPlayedAtMs
                                )
                            }
                    )
                }
            }
            bumpLibraryWriteGeneration()
        }
    }

    fun loadHistory(): List<PlaybackHistoryEntry> {
        flushPendingSaves()
        return runBlocking(Dispatchers.IO) {
            ensureMigrated()
            db.historyDao().getAll().mapNotNull { it.toEntry() }
        }
    }

    fun saveHistory(entries: List<PlaybackHistoryEntry>) = runBlocking(Dispatchers.IO) {
        ensureMigrated()
        cancelPendingSave("history")
        // الجولة 26: تحت قفل الكتابة نفسه كتحديث غلاف
        // السجل الصفّي — قراءة/تعديل/كتابة صف لا تتخللها
        // إعادة كتابة كاملة فتدهسها أو تدهسها هي.
        synchronized(saveWriteLock) {
            db.historyDao().replaceAll(entries.take(MAX_HISTORY).map { it.toEntity() })
            bumpLibraryWriteGeneration()
        }
    }

    fun loadDownloadedMedia(): List<MediaItemData> = loadMediaList(LIST_DOWNLOADED)

    fun saveDownloadedMedia(items: List<MediaItemData>) = saveMediaList(LIST_DOWNLOADED, items)

    fun loadVideos(): List<MediaItemData> = loadMediaList(LIST_VIDEOS)

    fun saveVideos(items: List<MediaItemData>) = saveMediaList(LIST_VIDEOS, items)

    fun loadAudios(): List<MediaItemData> = loadMediaList(LIST_AUDIOS)

    fun saveAudios(items: List<MediaItemData>) = saveMediaList(LIST_AUDIOS, items)

    fun loadPlaylists(): List<Playlist> {
        flushPendingSaves()
        return runBlocking(Dispatchers.IO) {
            ensureMigrated()
            db.playlistDao().getAll().map { it.toPlaylist() }
        }
    }

    fun savePlaylists(playlists: List<Playlist>) = runBlocking(Dispatchers.IO) {
        ensureMigrated()
        cancelPendingSave("playlists")
        // الجولة 26: كالسجل — قفل واحد مع تحديث غلاف
        // عضو القائمة الصفّي (قراءة JSON الصف وتعديله).
        synchronized(saveWriteLock) {
            db.playlistDao().replaceAll(playlists.map { it.toEntity() })
            bumpLibraryWriteGeneration()
        }
    }

    fun loadDownloads(): List<DownloadItem> {
        flushPendingSaves()
        return runBlocking(Dispatchers.IO) {
            ensureMigrated()
            db.downloadTaskDao().getAll().map { it.toDownloadItem() }
        }
    }

    fun saveDownloads(items: List<DownloadItem>): Int = runBlocking(Dispatchers.IO) {
        ensureMigrated()
        cancelPendingSave("downloads")
        // v1.0.21 (الشريحة 5.3): يعيد كم أقدم عنصر أُسقِط
        // بالقصّ (0 إن لم يُقصَّ شيء) — فتُبنى عليه ملاحظة
        // السقف في الواجهة بدل الاختفاء الصامت.
        val dropped = countDownloadsTrimmed(items.size)
        db.downloadTaskDao().replaceAll(items.take(MAX_DOWNLOADS).map { it.toEntity() })
        dropped
    }

    /**
     * الجولة 13 (حزمة A) — بصمات صوت المتحدث: جدول Room
     * محلي فقط، مستثنى من النسخ الاحتياطي (AppBackup لا
     * يقرأه). الواجهة متزامنة كسائر هذا الملف؛ المتصلون
     * على خيوط خلفية (عامل المسح/تدفق ViewModel).
     */
    fun loadVoiceprints(): List<VoiceprintEntity> = runBlocking(Dispatchers.IO) {
        ensureMigrated()
        db.voiceprintDao().getAll()
    }

    fun loadVoiceprint(trackKey: String): VoiceprintEntity? =
        runBlocking(Dispatchers.IO) {
            ensureMigrated()
            db.voiceprintDao().get(trackKey)
        }

    fun saveVoiceprint(entity: VoiceprintEntity) = runBlocking(Dispatchers.IO) {
        ensureMigrated()
        db.voiceprintDao().insert(entity)
    }

    /** حذف كل بصمات الصوت (زر الإعدادات) — لا يمسّ المكتبة. */
    fun clearVoiceprints() = runBlocking(Dispatchers.IO) {
        ensureMigrated()
        db.voiceprintDao().deleteAll()
    }

    /**
     * الجولة 17 (بند 50) — عدّادات التشغيل كلها
     * بمفتاح [playCountKey]، لقائمة «الأكثر تشغيلاً».
     */
    fun loadPlayCounts(): Map<String, PlayCount> =
        runBlocking(Dispatchers.IO) {
            ensureMigrated()
            db.playCountDao().getAll().toPlayCountMap()
        }

    /**
     * الجولة 20 — استبدال عدّادات التشغيل كلها من نسخ
     * احتياطي مستعاد، بمعاملة واحدة فلا حالة نصفية.
     */
    fun savePlayCounts(counts: Collection<PlayCount>) =
        runBlocking(Dispatchers.IO) {
            ensureMigrated()
            db.playCountDao().replaceAll(
                counts
                    .filter { it.itemId.isNotBlank() && it.count > 0 }
                    .map {
                        PlayCountEntity(
                            mediaType = it.mediaType.name,
                            itemId = it.itemId,
                            count = it.count,
                            lastPlayedAtMs = it.lastPlayedAtMs
                        )
                    }
            )
            bumpLibraryWriteGeneration()
        }

    /**
     * زيادة عدّاد مقطع بدأ تشغيله الآن — يعيد العدّاد
     * الجديد. العدّ يبدأ من هذه الجولة؛ لا تاريخ سابق.
     */
    fun incrementPlayCount(
        item: MediaItemData,
        nowMs: Long = System.currentTimeMillis()
    ): PlayCount = runBlocking(Dispatchers.IO) {
        ensureMigrated()
        val row = db.playCountDao().increment(
            mediaType = item.mediaType.name,
            itemId = item.id,
            nowMs = nowMs
        )
        bumpLibraryWriteGeneration()
        PlayCount(
            itemId = row.itemId,
            mediaType = item.mediaType,
            count = row.count,
            lastPlayedAtMs = row.lastPlayedAtMs
        )
    }

    private fun loadMediaList(list: String): List<MediaItemData> = runBlocking(Dispatchers.IO) {
        ensureMigrated()
        db.mediaItemDao().getByList(list).map { it.toMediaItem() }
    }

    private fun saveMediaList(list: String, items: List<MediaItemData>) = runBlocking(Dispatchers.IO) {
        ensureMigrated()
        cancelPendingSave(list)
        synchronized(saveWriteLock) {
            db.mediaItemDao().replaceList(list, items.map { it.toEntity(list) })
            bumpLibraryWriteGeneration()
        }
    }

    // الجولة 7 — حفظ غير متزامن مجمّع: replaceList لقائمة
    // كبيرة كان يحجب الخيط الرئيسي runBlocking عند كل
    // تعديل/دمج. الآن آخر حالة لكل قائمة تُكتب على خيط
    // واحد بالترتيب، وطلبات متتالية تنهار لكتابة واحدة
    // بأحدث حالة. الحفظ المتزامن يلغي المعلّق لقائمته
    // فلا تكتب حالة قديمة فوق أحدث، وflushPendingSaves
    // يفرّغ الكل متزامناً عند الحاجة.
    private val saveExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "aw-library-save").apply { isDaemon = true }
    }
    // الجولة 26: المعلّق بيانات لا لامبدا مغلقة — حتى
    // يرقّعه تحديث غلاف صفّي أحدث منه بدل أن تدهسه
    // كتابة القائمة الكاملة عند تنفيذها (انظر
    // updateMediaItemArtwork).
    private val pendingSaves =
        mutableMapOf<String, List<MediaItemData>>()
    // الجولة 27 (دمج): دفعة التقطها المنفّذ ومسح
    // المعلّق قبل كتابتها — تحديث غلاف صفّي أثناءها
    // لم يجد معلّقاً يرقّعه فكتبت الدفعة الغلاف
    // القديم فوقه. الدفعة الجارية تُرقَّع أيضاً
    // والمنفّذ يقرأ نسختها الحالية تحت قفل الكتابة.
    private val inFlightSaves =
        mutableMapOf<String, List<MediaItemData>>()
    private val saveGenerations = mutableMapOf<String, Long>()
    // الجولة 33 (حزمة D): محاولات إعادة كتابة حفظ
    // معلّق فشل (قاعدة مقفلة/قرص عابر) — كان
    // الفشل يُبتلع والحالة في الذاكرة وحدها حتى
    // الإقلاع التالي فيضيع التعديل صامتاً.
    private val saveAttempts = mutableMapOf<String, Int>()
    // دفعة ANR (2026-12-28): قوائم التشغيل والسجل
    // والتنزيلات كانت تُحفظ runBlocking من الخيط
    // الرئيسي عند كل تعديل (إعادة كتابة جدول كامل
    // وJSON عناصر قائمة التنزيلات التي قد تحمل مئات
    // العناصر) فينتظر الخيط الرئيسي الكتابة كلها.
    // الآن معلّقة مجمّعة على منفّذ الحفظ نفسه كقوائم
    // الوسائط: آخر حالة لكل مفتاح وحدها تُكتب،
    // وflushPendingSaves يفرّغها قبل أي قراءة/لقطة.
    private val pendingTypedSaves = mutableMapOf<String, Any>()
    private val inFlightTypedSaves = mutableMapOf<String, Any>()
    private val saveWriteLock = Any()
    private var saveScheduled = false

    @Synchronized
    private fun cancelPendingSave(key: String) {
        pendingSaves.remove(key)
        inFlightSaves.remove(key)
        pendingTypedSaves.remove(key)
        inFlightTypedSaves.remove(key)
        saveAttempts.remove(key)
        // جيل جديد: كتابة معلّقة التقطها المنفّذ قبل الإلغاء
        // لا تكتب فوق الحفظ المتزامن الأحدث.
        saveGenerations[key] = (saveGenerations[key] ?: 0L) + 1L
    }

    @Synchronized
    private fun scheduleSave(key: String, items: List<MediaItemData>) {
        val generation = (saveGenerations[key] ?: 0L) + 1L
        saveGenerations[key] = generation
        saveAttempts.remove(key)
        pendingSaves[key] = items
        ensureSaveDrainScheduledLocked()
    }

    /** يبدأ حلقة تصريف الحفظ إن لم تكن جارية — تحت قفل this. */
    private fun ensureSaveDrainScheduledLocked() {
        if (saveScheduled) return
        saveScheduled = true
        saveExecutor.execute {
            while (true) {
                val (batch, typedBatch) = synchronized(this) {
                    if (pendingSaves.isEmpty() &&
                        pendingTypedSaves.isEmpty()
                    ) {
                        saveScheduled = false
                        return@execute
                    }
                    val copy = pendingSaves.entries.map {
                        Triple(
                            it.key, it.value,
                            saveGenerations[it.key] ?: 0L
                        )
                    }
                    pendingSaves.clear()
                    copy.forEach { (key, items, _) ->
                        inFlightSaves[key] = items
                    }
                    val typedCopy =
                        pendingTypedSaves.entries.map {
                            Triple(
                                it.key, it.value,
                                saveGenerations[it.key] ?: 0L
                            )
                        }
                    pendingTypedSaves.clear()
                    typedCopy.forEach { (key, value, _) ->
                        inFlightTypedSaves[key] = value
                    }
                    copy to typedCopy
                }
                batch.forEach { (key, items, generation) ->
                    var settled = false
                    runCatching {
                        // قفل الكتابة: فحص الجيل والكتابة
                        // ذرّيان، فلا تنتهي كتابة قديمة
                        // بعد حفظ متزامن أحدث.
                        synchronized(saveWriteLock) {
                            val current = synchronized(this) {
                                saveGenerations[key]
                            }
                            if (current == generation) {
                                ensureMigrated()
                                val latest = synchronized(this) {
                                    inFlightSaves[key]
                                } ?: items
                                db.mediaItemDao().replaceList(
                                    key,
                                    latest.map { it.toEntity(key) }
                                )
                                bumpLibraryWriteGeneration()
                            }
                            synchronized(this) {
                                if (inFlightSaves[key] === items ||
                                    current == generation
                                ) {
                                    inFlightSaves.remove(key)
                                }
                                if (current == generation) {
                                    saveAttempts.remove(key)
                                }
                            }
                            settled = true
                        }
                    }
                    if (!settled) {
                        // الجولة 33: إعادة إدراج محدودة
                        // (3 محاولات) ما دام الجيل هو
                        // الحالي ولا حالة أحدث معلّقة
                        // تدهسها — الفشل العابر لا يضيّع
                        // تعديلاً صامتاً، والدائم لا
                        // يدور للأبد.
                        synchronized(this) {
                            val attempts =
                                saveAttempts[key] ?: 0
                            if (saveGenerations[key] ==
                                generation &&
                                key !in pendingSaves &&
                                attempts < 2
                            ) {
                                saveAttempts[key] =
                                    attempts + 1
                                pendingSaves[key] =
                                    inFlightSaves[key]
                                        ?: items
                            }
                            inFlightSaves.remove(key)
                        }
                    }
                }
                typedBatch.forEach { (key, value, generation) ->
                    var settled = false
                    runCatching {
                        synchronized(saveWriteLock) {
                            val current = synchronized(this) {
                                saveGenerations[key]
                            }
                            if (current == generation) {
                                ensureMigrated()
                                val latest = synchronized(this) {
                                    inFlightTypedSaves[key]
                                } ?: value
                                writeTypedSave(key, latest)
                            }
                            synchronized(this) {
                                if (inFlightTypedSaves[key] === value ||
                                    current == generation
                                ) {
                                    inFlightTypedSaves.remove(key)
                                }
                                if (current == generation) {
                                    saveAttempts.remove(key)
                                }
                            }
                            settled = true
                        }
                    }
                    if (!settled) {
                        synchronized(this) {
                            val attempts =
                                saveAttempts[key] ?: 0
                            if (saveGenerations[key] ==
                                generation &&
                                key !in pendingTypedSaves &&
                                attempts < 2
                            ) {
                                saveAttempts[key] =
                                    attempts + 1
                                pendingTypedSaves[key] =
                                    inFlightTypedSaves[key]
                                        ?: value
                            }
                            inFlightTypedSaves.remove(key)
                        }
                    }
                }
            }
        }
    }

    /** كتابة حفظ مكتوب النوع — تحت قفل الكتابة حصراً. */
    private fun writeTypedSave(key: String, value: Any) {
        when (key) {
            "playlists" -> {
                @Suppress("UNCHECKED_CAST")
                val playlists = value as List<Playlist>
                db.playlistDao().replaceAll(
                    playlists.map { it.toEntity() }
                )
                bumpLibraryWriteGeneration()
            }
            "history" -> {
                @Suppress("UNCHECKED_CAST")
                val entries =
                    value as List<PlaybackHistoryEntry>
                db.historyDao().replaceAll(
                    entries.take(MAX_HISTORY).map { it.toEntity() }
                )
                bumpLibraryWriteGeneration()
            }
            "downloads" -> {
                @Suppress("UNCHECKED_CAST")
                val items = value as List<DownloadItem>
                db.downloadTaskDao().replaceAll(
                    items.take(MAX_DOWNLOADS).map { it.toEntity() }
                )
            }
        }
    }

    @Synchronized
    private fun scheduleTypedSave(key: String, value: Any) {
        val generation = (saveGenerations[key] ?: 0L) + 1L
        saveGenerations[key] = generation
        saveAttempts.remove(key)
        pendingTypedSaves[key] = value
        ensureSaveDrainScheduledLocked()
    }

    /**
     * يفرّغ كل الحفظ المعلّق الآن (اختبارات/إغلاق
     * نظيف). الجولة 33: يعيد هل فرغ فعلاً خلال
     * المهلة — انتهاؤها كان يُبتلع فتقرأ لقطة
     * التصدير حالة أقدم من حفظ معلّق بطيء وتدّعي
     * الاتساق.
     */
    fun flushPendingSaves(): Boolean {
        val latch = java.util.concurrent.CountDownLatch(1)
        saveExecutor.execute { latch.countDown() }
        return latch.await(
            10, java.util.concurrent.TimeUnit.SECONDS
        )
    }

    fun saveVideosAsync(items: List<MediaItemData>) =
        scheduleSave(LIST_VIDEOS, items)

    fun saveAudiosAsync(items: List<MediaItemData>) =
        scheduleSave(LIST_AUDIOS, items)

    fun saveDownloadedMediaAsync(items: List<MediaItemData>) =
        scheduleSave(LIST_DOWNLOADED, items)

    /** حفظ قوائم غير حاجب للخيط الرئيسي (انظر pendingTypedSaves). */
    fun savePlaylistsAsync(playlists: List<Playlist>) =
        scheduleTypedSave("playlists", playlists)

    fun saveHistoryAsync(entries: List<PlaybackHistoryEntry>) =
        scheduleTypedSave("history", entries)

    /**
     * حفظ تنزيلات غير حاجب؛ عدد المقصوص بالسقف حساب
     * نقي من الحجم وحده فيُعاد فوراً كما المتزامن.
     */
    fun saveDownloadsAsync(items: List<DownloadItem>): Int {
        scheduleTypedSave("downloads", items)
        return countDownloadsTrimmed(items.size)
    }

    /**
     * v1.0.18 (A2 — 515 remainder) — تحديث صف واحد: غلاف
     * عنصر واحد في قائمة واحدة (`videos` / `audios` /
     * `downloaded`) بـ UPDATE موجَّه — يعيد عدد الصفوف
     * المتأثرة (1 عند وجود الصف، 0 عند غيابه)، بلا
     * `replaceList` للقائمة كلها. يستعمله `updateItemArtwork`
     * في MediaPlayerViewModel؛ المسار الدفعي
     * (`applyArtworkUpdates`) يبقى على الحفظ مرة لكل قائمة
     * متغيرة — وهو التصميم المثبَّت أصلاً لتمريرات تصل إلى
     * 500 عنصر.
     */
    fun updateMediaItemArtwork(list: String, id: String, artworkUri: String): Int =
        runBlocking(Dispatchers.IO) {
            ensureMigrated()
            // الجولة 26 (حزمة D، سباق تزامن): حفظ قائمة
            // كاملة معلّق التقط حالة قبل هذا الغلاف كان
            // ينفَّذ بعده فيدهس الصف المحدَّث ويرجع الغلاف
            // القديم على القرص (الذاكرة بالجديد حتى
            // الإقلاع التالي). الآن تحت قفل الكتابة:
            // المعلّق يُرقَّع بالغلاف الجديد إن حمل
            // العنصر، والتحديث الصفّي ينتظر كتابة جارية
            // فيقع فوقها لا تحتها. عنصر غائب عن المعلّق
            // لا يُبعث — حذفه في القائمة الأحدث يغلب.
            synchronized(saveWriteLock) {
                synchronized(this@LibraryPersistence) {
                    inFlightSaves[list]?.let { pending ->
                        if (pending.any { it.id == id }) {
                            inFlightSaves[list] = pending.map {
                                if (it.id == id) {
                                    it.copy(artworkUri = artworkUri)
                                } else {
                                    it
                                }
                            }
                        }
                    }
                    pendingSaves[list]?.let { pending ->
                        if (pending.any { it.id == id }) {
                            pendingSaves[list] = pending.map {
                                if (it.id == id) {
                                    it.copy(artworkUri = artworkUri)
                                } else {
                                    it
                                }
                            }
                        }
                    }
                }
                val rows = db.mediaItemDao()
                    .updateArtworkUri(list, id, artworkUri)
                if (rows > 0) bumpLibraryWriteGeneration()
                rows
            }
        }

    /**
     * v1.0.18 (A2) — تحديث غلاف عضو في قائمة تشغيل واحدة:
     * عناصر القائمة JSON في الصف نفسه، فيُقرأ الصف بالمعرّف
     * ويُحدَّث عضوه ويُكتب الصف وحده بـ UPDATE — لا
     * `replaceAll` لكل القوائم. يعيد false إن لم توجد القائمة
     * أو لم يحتوِ العضو.
     */
    fun updatePlaylistItemArtwork(playlistId: String, itemId: String, artworkUri: String): Boolean =
        runBlocking(Dispatchers.IO) {
            ensureMigrated()
            // الجولة 26: قراءة الصف وتعديله وكتابته تحت
            // قفل الكتابة — حفظ قوائم كامل متزامن بين
            // القراءة والكتابة كان يُدهس بJSON أقدم.
            synchronized(saveWriteLock) {
                // حفظ قوائم معلّق التقط حالة قبل الغلاف:
                // يُرقَّع كقوائم الوسائط فلا يدهس الصف.
                synchronized(this@LibraryPersistence) {
                    fun patch(value: Any?): Any? {
                        @Suppress("UNCHECKED_CAST")
                        val playlists =
                            value as? List<Playlist> ?: return value
                        return playlists.map { playlist ->
                            if (playlist.id != playlistId) {
                                playlist
                            } else {
                                playlist.copy(
                                    items = playlist.items.map {
                                        if (it.id == itemId) {
                                            it.copy(
                                                artworkUri = artworkUri
                                            )
                                        } else {
                                            it
                                        }
                                    }
                                )
                            }
                        }
                    }
                    pendingTypedSaves["playlists"]?.let {
                        pendingTypedSaves["playlists"] =
                            patch(it)!!
                    }
                    inFlightTypedSaves["playlists"]?.let {
                        inFlightTypedSaves["playlists"] =
                            patch(it)!!
                    }
                }
                val row = db.playlistDao().getById(playlistId)
                    ?: return@runBlocking false
                val (items, skipped) =
                    parseMediaItemJsonArray(row.itemsJson)
                // الجولة 31: إعادة كتابة JSON القائمة
                // بعناصر متخطاة (تالفة/نوع مجهول) كانت
                // تحذفها نهائياً بمناسبة تحديث غلاف —
                // الصف يبقى كما هو ويُقال الفشل.
                if (skipped > 0) return@runBlocking false
                if (items.none { it.id == itemId }) {
                    return@runBlocking false
                }
                val updated = items.map {
                    if (it.id == itemId) it.copy(artworkUri = artworkUri) else it
                }
                val itemsArr = JSONArray().apply {
                    updated.forEach { put(it.toJsonObject()) }
                }
                db.playlistDao().updateItemsJson(
                    playlistId, itemsArr.toString()
                )
                bumpLibraryWriteGeneration()
                true
            }
        }

    /**
     * v1.0.18 (A2/O1) — تحديث غلاف مدخل سجل واحد (العنصر
     * نفسه) بـ UPDATE موجَّه على صفه (`rowId`) — يعيد عدد
     * الصفوف المتأثرة. الدفعي [updateHistoryArtwork] للمزامنة
     * مع خريطة مسح/جلب.
     */
    fun updateHistoryItemArtwork(itemId: String, artworkUri: String): Int =
        updateHistoryArtwork(mapOf(itemId to artworkUri))

    /**
     * v1.0.18 (A2/O1) — تحديث دفعي لغلاف مدخلات السجل:
     * كل مدخل يطابق معرّفاً في الخريطة يُكتب صفه وحده بـ
     * UPDATE (برابطه الجديد) — يعيد عدد الصفوف المتغيرة.
     * مدخل رابطه مساوٍ أصلاً للجديد لا يُكتب (بلا UPDATE).
     */
    fun updateHistoryArtwork(updates: Map<String, String>): Int =
        runBlocking(Dispatchers.IO) {
            ensureMigrated()
            if (updates.isEmpty()) return@runBlocking 0
            // الجولة 26: كالقوائم — قراءة/تعديل/كتابة
            // صفوف السجل تحت قفل الكتابة ضد حفظ كامل.
            synchronized(saveWriteLock) {
            synchronized(this@LibraryPersistence) {
                fun patch(value: Any?): Any? {
                    @Suppress("UNCHECKED_CAST")
                    val entries =
                        value as? List<PlaybackHistoryEntry>
                            ?: return value
                    return entries.map { entry ->
                        val uri = updates[entry.item.id]
                        if (uri == null ||
                            entry.item.artworkUri == uri
                        ) {
                            entry
                        } else {
                            entry.copy(
                                item = entry.item.copy(
                                    artworkUri = uri
                                )
                            )
                        }
                    }
                }
                pendingTypedSaves["history"]?.let {
                    pendingTypedSaves["history"] = patch(it)!!
                }
                inFlightTypedSaves["history"]?.let {
                    inFlightTypedSaves["history"] = patch(it)!!
                }
            }
            var changed = 0
            for (entity in db.historyDao().getAll()) {
                val item = runCatching {
                    JSONObject(entity.itemJson).toMediaItemData()
                }.getOrNull() ?: continue
                val uri = updates[item.id] ?: continue
                if (item.artworkUri == uri) continue
                val newJson = item.copy(artworkUri = uri).toJsonObject().toString()
                changed += db.historyDao().updateItemJson(entity.rowId, newJson)
            }
            if (changed > 0) bumpLibraryWriteGeneration()
            changed
            }
        }

    // --- تحويلات كيان ↔ نموذج ---

    private fun MediaItemData.toEntity(list: String) = MediaItemEntity(
        id = id,
        title = title,
        artistOrDesc = artistOrDesc,
        artist = artist,
        addedAtMs = addedAtMs,
        album = album,
        trackNumber = trackNumber,
        discNumber = discNumber,
        mediaUri = mediaUri,
        artworkUri = artworkUri,
        durationMs = durationMs,
        mediaType = mediaType.name,
        category = category,
        isFavorite = isFavorite,
        isLocal = isLocal,
        subtitleUri = subtitleUri,
        list = list,
        sourceChannel = sourceChannel,
        folderPath = folderPath,
        sourceUrl = sourceUrl,
        manualTitle = manualTitle,
        manualArtist = manualArtist,
        manualAlbum = manualAlbum,
        manualDescription = manualDescription
    )

    private fun MediaItemEntity.toMediaItem() = MediaItemData(
        id = id,
        title = title,
        artistOrDesc = artistOrDesc,
        artist = artist,
        addedAtMs = addedAtMs,
        album = album,
        trackNumber = trackNumber,
        discNumber = discNumber,
        mediaUri = mediaUri,
        artworkUri = artworkUri,
        durationMs = durationMs,
        // الجولة 31: نوع صف تالف يستمد من قائمته
        // (فيديو في «videos» لا يصير صوتاً)؛ المنزّلة
        // مختلطة فيُستدل بامتداد رابطها ثم AUDIO.
        mediaType = mediaTypeOrNull(mediaType) ?: when (list) {
            LIST_VIDEOS -> MediaType.VIDEO
            LIST_AUDIOS -> MediaType.AUDIO
            else -> classifyMedia(mediaUri, "")
                ?: MediaType.AUDIO
        },
        category = category,
        isFavorite = isFavorite,
        isLocal = isLocal,
        subtitleUri = subtitleUri,
        sourceChannel = sourceChannel,
        folderPath = folderPath,
        sourceUrl = sourceUrl,
        manualTitle = manualTitle,
        manualArtist = manualArtist,
        manualAlbum = manualAlbum,
        manualDescription = manualDescription
    )

    private fun Playlist.toEntity(): PlaylistEntity {
        val itemsArr = JSONArray().apply { items.forEach { put(it.toJsonObject()) } }
        val checkpointJson = checkpoint?.let { cp ->
            JSONObject().apply {
                put("playlistId", cp.playlistId)
                put("trackId", cp.trackId)
                put("trackTitle", cp.trackTitle)
                put("positionMs", cp.positionMs)
                put("durationMs", cp.durationMs)
                put("updatedAt", cp.updatedAt)
            }.toString()
        }
        return PlaylistEntity(
            id = id,
            name = name,
            description = description,
            itemsJson = itemsArr.toString(),
            checkpointJson = checkpointJson,
            sourceTreeUri = sourceTreeUri
        )
    }

    private fun PlaylistEntity.toPlaylist(): Playlist {
        val (items, _) = parseMediaItemJsonArray(itemsJson)
        val checkpoint = checkpointJson?.let { raw ->
            runCatching {
                val cpObj = JSONObject(raw)
                PlaylistCheckpoint(
                    playlistId = cpObj.optString("playlistId"),
                    trackId = cpObj.optString("trackId"),
                    trackTitle = cpObj.optString("trackTitle"),
                    positionMs = cpObj.optLong("positionMs", 0L),
                    durationMs = cpObj.optLong("durationMs", 0L),
                    updatedAt = cpObj.optLong("updatedAt", 0L)
                )
            }.getOrNull()
        }
        return Playlist(
            id = id,
            name = name,
            description = description,
            items = items,
            checkpoint = checkpoint,
            sourceTreeUri = sourceTreeUri
        )
    }

    private fun PlaybackHistoryEntry.toEntity() = HistoryEntity(
        itemJson = item.toJsonObject().toString(),
        lastPositionMs = lastPositionMs,
        durationMs = durationMs,
        playedAt = playedAt
    )

    private fun HistoryEntity.toEntry(): PlaybackHistoryEntry? {
        // الجولة 32 (حزمة D، صيد أخطاء): صف سجل
        // تالف (JSON ممزق/نوع مجهول بعد صرامة
        // الجولة 31/معرّف أو رابط فارغ) كان يصير
        // مدخلاً شبحاً بلا عنوان ولا رابط يُعرض في
        // «متابعة التشغيل» ويُصدَّر في النسخ ثم
        // يُكتب فوق أصله عند أول حفظ سجل فيضيع
        // الأصل نهائياً. التالف يُسقَط من العرض
        // وحده؛ صفّه في Room لا يُمسّ هنا.
        val item = runCatching {
            JSONObject(itemJson).toMediaItemData()
        }.getOrNull()?.takeIf {
            it.id.isNotBlank() && it.mediaUri.isNotBlank()
        } ?: return null
        return PlaybackHistoryEntry(
            item = item,
            lastPositionMs = lastPositionMs,
            durationMs = durationMs,
            playedAt = playedAt
        )
    }

    // v1.0.23 (580): التعيينان `toEntity` / `toDownloadItem`
    // دوال عليا `internal` في آخر الملف (لا عضوان خاصان) —
    // ليختبر الحارس الذهاب والإياب مباشرةً، على نمط درز
    // `extractFileName` الداخلي في ViewModel.
}

/**
 * v1.0.23 (580) — عنصر تنزيل → صف Room (يحمل `originUrl`).
 * دالة عليا `internal` لا عضوة خاصة: الحارس يختبر الذهاب
 * والإياب مباشرةً بلا Context ولا قاعدة.
 */
internal fun DownloadItem.toEntity() = DownloadTaskEntity(
    id = id,
    url = url,
    fileName = fileName,
    progress = progress,
    bytesDownloaded = bytesDownloaded,
    totalBytes = totalBytes,
    status = status.name,
    mediaType = mediaType.name,
    savedUri = savedUri,
    errorMessage = errorMessage,
    supportsResume = supportsResume,
    timestamp = timestamp,
    originUrl = originUrl,
    audioUrl = audioUrl,
    expiresAtMs = expiresAtMs,
    sourceChannel = sourceChannel,
    thumbnailUrl = thumbnailUrl,
    mediaLabel = mediaLabel
)

/** v1.0.23 (580) — صف Room → عنصر تنزيل (يحمل `originUrl`). v1.0.24 — يحمل أيضاً `audioUrl` و`expiresAtMs`. */
internal fun DownloadTaskEntity.toDownloadItem(): DownloadItem {
    val savedStatus = runCatching { DownloadStatus.valueOf(status) }.getOrDefault(DownloadStatus.FAILED)
    // الجولة 12 (حزمة B): لا تحويل إلى PAUSED عند القراءة
    // — انظر parseDownloadJsonArray: إعادة الربط عند
    // الإقلاع تربط العامل الجاري أو تحوّل PAUSED إن لم
    // يوجد عمل أصلاً.
    val restoredStatus = savedStatus
    return DownloadItem(
        id = id,
        url = url,
        fileName = fileName,
        progress = progress,
        bytesDownloaded = bytesDownloaded,
        totalBytes = totalBytes,
        speedBytesPerSec = 0L,
        status = restoredStatus,
        // الجولة 31: نوع تالف يُستدل بامتداد اسم
        // الملف (تنزيل صوتي لا يصير فيديو صامتاً)،
        // وبلا دليل يبقى VIDEO الافتراضي القديم.
        mediaType = mediaTypeOrNull(mediaType)
            ?: classifyMedia(fileName, "")
            ?: MediaType.VIDEO,
        savedUri = savedUri,
        errorMessage = errorMessage,
        supportsResume = supportsResume,
        originUrl = originUrl,
        audioUrl = audioUrl,
        expiresAtMs = expiresAtMs,
        sourceChannel = sourceChannel,
        thumbnailUrl = thumbnailUrl,
        mediaLabel = mediaLabel,
        timestamp = timestamp
    )
}
