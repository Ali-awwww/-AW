package com.example.media

/**
 * منطق مسح MediaStore النقي (البند 89) — خالٍ تماماً من واجهات Android،
 * فيُختبر باختبارات وحدة عادية دون Robolectric، على نمط FolderScan.kt.
 * الطبقة النحيفة التي تستعلم ContentResolver فعلاً تعيش في
 * MediaStoreScanner.kt وتستدعي [MediaStoreRow.toMediaItem] و[mergeScannedTracks].
 *
 * لماذا MediaStore أصلاً: التطبيق حتى v1.0.5 لا يمسح الجهاز إطلاقاً —
 * المكتبة تُبنى بالاستيراد اليدوي فقط (ملف واحد أو مجلد SAF)، بينما
 * VLC وMusicolet وBlackPlayer يمسحون تلقائياً.
 */

/** حدّ أمان لعدد الصفوف التي يجمعها مسح واحد، حتى لا ينفجر في مكتبة ضخمة. */
const val MAX_MEDIASTORE_SCAN_ITEMS = 10000

/**
 * فلتر استعلام الصوت: موسيقى فقط (عمود IS_MUSIC = 1) — يستبعد نغمات
 * الرنين والمنبّهات والإشعارات والتسجيلات الصوتية من قائمة الموسيقى (F2).
 * لماذا IS_MUSIC لا قائمة استبعاد: الاستبعاد وحده كان سيُبقي التسجيلات
 * الصوتية وتسجيلات واتساب؛ وIS_MUSIC هو التصنيف الذي يضعه ماسح النظام
 * نفسه على الموسيقى. الثمن الصادق: صوت مشروع غير مصنّف موسيقى
 * (تسجيل صوتي مثلاً) لن يظهر بالمسح، والاستيراد اليدوي يبقى بديله.
 * الفيديو بلا فلتر — لا مقابل لـ IS_MUSIC فيه.
 */
const val AUDIO_MUSIC_ONLY_SELECTION = "is_music = 1"

/** تصنيف العناصر الممسوحة — يميّزها عن الاستيراد اليدوي في القائمة. */
const val MEDIASTORE_CATEGORY = "مكتبة الجهاز"

/**
 * صف واحد من MediaStore كما يُقرأ من المؤشر — بيانات فقط، دون أي نوع
 * من Android. `dataPath` هو عمود DATA (قد يكون null في API 29+ حيث
 * أُهمل العمود)؛ `contentUri` هو رابط المحتوى المبني من نوع الوسائط
 * والمعرّف (انظر [contentUriFor]) وهو المعرّف الأساسي للعنصر.
 * `isMusic` هو عمود IS_MUSIC (صوت مصنّف موسيقى أم لا)؛ الافتراضي
 * true للصفوف التي لا تحمل المعلومة. يقرأه `queryOne` في
 * MediaStoreScanner.kt من العمود نفسه بحارس (إن غاب العمود يبقى
 * true)، فهو مرآة الـ selection القابلة للاختبار وشبكة أمان موصولة
 * فعلاً إن تجاهل مزوّد ما الـ selection — لا حقل افتراضي بلا قراءة.
 */
data class MediaStoreRow(
    val mediaId: Long,
    val displayName: String,
    val title: String?,
    val artist: String?,
    val album: String?,
    val durationMs: Long,
    val sizeBytes: Long,
    val dateAddedSecs: Long,
    val dataPath: String?,
    val mimeType: String,
    val mediaType: MediaType,
    val isMusic: Boolean = true
)

/** رابط المحتوى لصف MediaStore: content://media/external/<audio|video>/media/<id>. */
fun contentUriFor(mediaType: MediaType, mediaId: Long): String {
    val kind = if (mediaType == MediaType.VIDEO) "video" else "audio"
    return "content://media/external/$kind/media/$mediaId"
}

/**
 * يحوّل صف MediaStore إلى عنصر مكتبة التطبيق.
 *
 * - العنوان من عمود TITLE، والاحتياط اسم الملف (DISPLAY_NAME) إن كان
 *   فارغاً. هذا يغطّي أيضاً البند 83 (بيانات وصفية للملفات الممسوحة):
 *   العنوان والفنّان والألبوم والمدة تأتي كلها من أعمدة MediaStore نفسها،
 *   لا من اسم الملف.
 * - المعرّف `mediastore_<audio|video>_<id>` ثابت عبر المسحات، فإعادة
 *   المسح تنتج العنصر نفسه لا نسخة جديدة.
 * - `artistOrDesc`: الفنّان، وإن وُجد ألبوم مختلف عنه يُلحَق به
 *   («فنّان — ألبوم»)؛ الاحتياط «صوت من الجهاز» / «فيديو من الجهاز»
 *   على نمط الاستيراد اليدوي.
 */
fun MediaStoreRow.toMediaItem(): MediaItemData {
    val kind = if (mediaType == MediaType.VIDEO) "video" else "audio"
    val resolvedTitle = title?.trim().takeUnless { it.isNullOrBlank() }
        ?: displayName.trim().ifBlank { "ملف وسائط" }
    val artistText = artist?.trim().orEmpty()
    val albumText = album?.trim().orEmpty()
    val desc = when {
        artistText.isNotEmpty() && albumText.isNotEmpty() && albumText != artistText ->
            "$artistText — $albumText"
        artistText.isNotEmpty() -> artistText
        else -> if (mediaType == MediaType.VIDEO) "فيديو من الجهاز" else "صوت من الجهاز"
    }
    return MediaItemData(
        id = "mediastore_${kind}_$mediaId",
        title = resolvedTitle,
        artistOrDesc = desc,
        mediaUri = contentUriFor(mediaType, mediaId),
        artworkUri = "",
        durationMs = durationMs.coerceAtLeast(0L),
        mediaType = mediaType,
        category = MEDIASTORE_CATEGORY,
        isLocal = true
    )
}

/** نتيجة دمج عناصر ممسوحة في المكتبة الموجودة. */
data class MediaStoreMergeResult(
    /** العناصر الجديدة فعلاً — تُلحَق بالمكتبة. */
    val newItems: List<MediaItemData>,
    /** عدد العناصر الممسوحة التي كانت موجودة أصلاً وتُخطّيت. */
    val alreadyPresentCount: Int
)

/**
 * يستخرج مسار ملف عادياً من رابط وسائط، لمقارنة عناصر من مصادر مختلفة
 * (استيراد SAF مقابل مسح MediaStore) تشير إلى الملف نفسه بروابط مختلفة:
 *
 * - `file:///storage/emulated/0/Music/song.mp3` → المسار نفسه.
 * - رابط شجرة/مستند SAF مثل
 *   `content://com.android.externalstorage.documents/tree/primary%3AMusic/document/primary%3AMusic%2Fsong.mp3`
 *   → `‎/storage/emulated/0/Music/song.mp3` (المجلد `primary:` هو التخزين
 *   الداخلي؛ أي مجلد آخر `‎<id>:‎` يصير `‎/storage/<id>/‎`).
 * - روابط `content://media/...` وhttp(s) وغيرها → null (لا مسار فيها،
 *   وتُقارَن برابطها نفسه).
 */
fun extractMediaPath(mediaUri: String): String? {
    val uri = mediaUri.trim()
    if (uri.startsWith("file://")) {
        return uri.removePrefix("file://").trim().takeIf { it.startsWith("/") }
    }
    if (!uri.startsWith("content://com.android.externalstorage.documents/")) return null
    // معرّف المستند بعد «/document/» (أو بعد «/tree/» إن لم يوجد مستند).
    val encodedDocId = uri.substringAfter("/document/", "")
        .ifBlank { uri.substringAfter("/tree/", "") }
        .substringBefore("/")
        .ifBlank { return null }
    val docId = runCatching {
        java.net.URLDecoder.decode(encodedDocId, "UTF-8")
    }.getOrDefault(encodedDocId)
    val volume = docId.substringBefore(":")
    val relPath = docId.substringAfter(":", "")
    if (relPath.isBlank()) return null
    val root = if (volume == "primary") "/storage/emulated/0" else "/storage/$volume"
    return "$root/$relPath"
}

/** مفاتيح إزالة التكرار لعنصر مكتبة: رابطه نفسه + مسار ملفه إن استُخرج. */
internal fun dedupeKeys(item: MediaItemData): Set<String> {
    val keys = mutableSetOf(item.mediaUri.trim())
    extractMediaPath(item.mediaUri)?.let { keys.add("path:$it") }
    return keys
}

/**
 * يُسقط صفوف الصوت غير المصنّفة موسيقى (F2: رنّة، منبّه، إشعار،
 * تسجيل صوتي) ويُبقي صفوف الفيديو كلها كما هي — لا مقابل لـ IS_MUSIC
 * في الفيديو. البوابة الحقيقية على الجهاز هي selection الاستعلام
 * ([AUDIO_MUSIC_ONLY_SELECTION])؛ هذه الدالة شبكة الأمان الثانية
 * والصيغة القابلة لاختبار الوحدة من القاعدة نفسها — وهي موصولة
 * فعلاً: `queryOne` يقرأ عمود IS_MUSIC ويملأ `isMusic` (R2)،
 * فالصف غير الموسيقي يُسقَط هنا حتى لو تجاهل المزوّد الـ selection.
 */
fun filterMusicRows(rows: List<MediaStoreRow>): List<MediaStoreRow> =
    rows.filter { it.mediaType != MediaType.AUDIO || it.isMusic }

/**
 * يدمج عناصر ممسوحة في المكتبة الموجودة — إضافي فقط، بلا حذف ولا تعديل:
 *
 * - يُتخطّى أي عنصر ممسوح يطابق عنصراً موجوداً برابطه نفسه، أو بمسار
 *   ملفه. مسار العنصر الموجود يُستخرج من رابطه (رابط `file://` أو رابط
 *   مستند SAF الذي يحمل المسار بعد `primary:`)، ومسار العنصر الممسوح
 *   يأتي من عمود DATA عبر [scannedDataPathByUri] (يربط رابط المحتوى
 *   بالمسار الذي أعاده MediaStore). بهذا لا يتكرر ملف استُورد عبر
 *   مجلد SAF ثم ظهر في المسح — ما دام النظام أعاد عمود DATA؛
 *   وإن كان null (ممكن في API 29+) يبقى التطابق بالرابط نفسه،
 *   فالمسح الثاني يضيف 0 حتماً لأن روابط المحتوى ثابتة.
 * - العناصر الموجودة تُعاد كما هي وبالترتيب نفسه؛ العناصر الجديدة تُلحَق
 *   في آخر القائمة. مسحٌ ثانٍ بالمدخلات نفسها يضيف 0 (خامل).
 * - مهم (F1): يجب أن يُستدعى `existing` بالقائمة الحالية لحظة الكتابة
 *   (على Main)، لا بلقطة من وقت بدء المسح — لقطة قديمة لا ترى ملفاً
 *   أُضيف أثناء المسح فتعيده نسخة مكررة، وتجعل عدّادات النتيجة قديمة.
 */
fun mergeScannedTracks(
    existing: List<MediaItemData>,
    scanned: List<MediaItemData>,
    scannedDataPathByUri: Map<String, String?> = emptyMap()
): MediaStoreMergeResult {
    val knownKeys = existing.flatMapTo(mutableSetOf()) { dedupeKeys(it) }
    val newItems = mutableListOf<MediaItemData>()
    var alreadyPresent = 0
    for (item in scanned) {
        val keys = dedupeKeys(item).toMutableSet()
        scannedDataPathByUri[item.mediaUri]?.trim()?.takeIf { it.isNotBlank() }?.let {
            keys.add("path:$it")
        }
        if (keys.any { it in knownKeys }) {
            alreadyPresent++
            continue
        }
        newItems.add(item)
        knownKeys.addAll(keys)
    }
    return MediaStoreMergeResult(newItems = newItems, alreadyPresentCount = alreadyPresent)
}

/**
 * الأذونات التي يحتاجها المسح حسب إصدار النظام — دالة نقية قابلة للاختبار:
 *
 * - API 33+ (TIRAMISU): إذنان دقيقان، READ_MEDIA_AUDIO + READ_MEDIA_VIDEO.
 * - ما دون 33: READ_EXTERNAL_STORAGE الواسع (القديم).
 */
fun mediaStorePermissionsForSdk(sdkInt: Int): Array<String> {
    return if (sdkInt >= 33) {
        arrayOf(
            "android.permission.READ_MEDIA_AUDIO",
            "android.permission.READ_MEDIA_VIDEO"
        )
    } else {
        arrayOf("android.permission.READ_EXTERNAL_STORAGE")
    }
}

/**
 * حالة مسح MediaStore التي تعرضها الواجهة. تعيش هنا (لا في ViewModel)
 * لأنها بيانات نقية لا تعتمد على Android.
 */
sealed interface MediaStoreScanState {
    /** لم يُطلَب مسح بعد (أو أُخفيت نتيجته). */
    data object Idle : MediaStoreScanState

    /** المسح جارٍ الآن. */
    data object Scanning : MediaStoreScanState

    /** انتهى المسح: كم أُضيف جديداً من كل نوع، وكم فُحص أصلاً.
     *  `audioScanned` / `videoScanned` للمنح الجزئي (F4): النوع الذي
     *  لم يُمنح إذنه لم يُمسح أصلاً، فعدّاده 0 لا لعدم وجود ملفات. */
    data class Done(
        val addedAudios: Int,
        val addedVideos: Int,
        val scannedTotal: Int,
        val alreadyPresent: Int,
        val audioScanned: Boolean = true,
        val videoScanned: Boolean = true
    ) : MediaStoreScanState

    /** رفض المستخدم إذن الوسائط — لا يمكن المسح بدونه. */
    data object PermissionDenied : MediaStoreScanState

    /** فشل المسح بخطأ (رسالة تقنية مختصرة للتشخيص، لا تُعرض حرفياً كلها). */
    data class Failed(val reason: String) : MediaStoreScanState
}
