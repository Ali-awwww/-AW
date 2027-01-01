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

/** حدّ أمان لعدد الصفوف التي يجمعها استعلام واحد لنوع واحد (صوت أو
 *  فيديو)، حتى لا ينفجر في مكتبة ضخمة — الحدّ لكل نوع، لا لكل مسح:
 *  المسح الواحد يجمع حتى 20,000 (10,000 صوت + 10,000 فيديو) بالتصميم،
 *  لأن حدّاً إجمالياً واحداً كان سيقتطع الفيديو إلى 0 في المكتبات
 *  الكبيرة. (F3: الاسم والتعليق القديم «مسح واحد» كانا مضلّلين.) */
const val MAX_MEDIASTORE_SCAN_ITEMS_PER_KIND = 10000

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
 * `albumId` هو عمود ALBUM_ID (صوت فقط)؛ إن وُجد يُبنى منه رابط
 * الغلاف [albumArtUriFor]، وإلا يبقى الغلاف فارغاً فينطبق احتياط
 * أيقونة الموسيقى (v1.0.15 — عيب الأيقونة/الصورة، P2 الشريحة 1).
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
    val isMusic: Boolean = true,
    val albumId: Long? = null,
    // v1.0.18 (527): عمود RELATIVE_PATH (API 29+) — أساس
    // مطابقة المجلدات المستبعَدة؛ قد يكون null (مزود قديم
    // أو ملف في الجذر)، فيسقط حارس المجلد ويبقى حارس المقطع.
    val relativePath: String? = null,
    // v1.0.20 (557): عمود TRACK الخام كما يعيده MediaStore
    // (يرقّم القرص والمقطع معاً — انظر
    // [decodeMediaStoreTrack])؛ 0 = بلا معلومة. يقرأه
    // `queryOne` في MediaStoreScanner.kt من العمود نفسه
    // بحارس (إن غاب العمود يبقى 0).
    val track: Int = 0
)

/**
 * مجلد صف المسح النسبي بصيغة `RELATIVE_PATH` نفسها
 * (`Music/Rock/` بشرطة أخيرة، و«/» لملف في جذر
 * التخزين): قيمة العمود إن وُجدت، وإلا مشتقّ من عمود
 * DATA. الاشتقاق هو طريق Android 7–9 (API 24–28):
 * عمود `RELATIVE_PATH` وُلد في API 29، فإسقاطه في
 * الاستعلام قبلها يُفشل الاستعلام كله (101) — لذلك لا
 * يُسقَط هناك أصلاً (انظر MediaStoreScanner) ويُشتقّ
 * المجلد من DATA الذي يعمل في كل الإصدارات. مسار
 * خارج جذور التخزين المعروفة → null (لا مجلد مخترَع).
 */
fun scanRowRelativeFolder(
    relativePath: String?,
    dataPath: String?
): String? {
    relativePath?.trim()?.takeIf { it.isNotBlank() }
        ?.let { return it }
    val path = dataPath?.trim()?.takeIf { it.isNotBlank() }
        ?: return null
    folderRelativePathOfMediaPath(path)?.let { return "$it/" }
    // ملف في جذر التخزين نفسه: لا مجلد أب نسبي،
    // وصيغة RELATIVE_PATH له «/» صراحة.
    val atStorageRoot =
        Regex("^/storage/(emulated/\\d+|[^/]+)/[^/]+$")
            .matches(path)
    return if (atStorageRoot) "/" else null
}

/** رابط المحتوى لصف MediaStore: content://media/external/<audio|video>/media/<id>. */
fun contentUriFor(mediaType: MediaType, mediaId: Long): String {
    val kind = if (mediaType == MediaType.VIDEO) "video" else "audio"
    return "content://media/external/$kind/media/$mediaId"
}

/**
 * v1.0.15 (عيب الأيقونة/الصورة — P2 الشريحة 1) — رابط غلاف ألبوم
 * صوتي من معرّف الألبوم: `content://media/external/audio/albumart/
 * <id>`، وهو الرابط الذي يقرأه ماسح النظام نفسه؛ Coil يحمّله
 * كصورة حقيقية بلا إذن جديد وبلا ملف مؤقت. سلسلة نصية عمداً —
 * هذا الملف خالٍ من واجهات Android، على نمط [contentUriFor].
 */
fun albumArtUriFor(albumId: Long): String =
    "content://media/external/audio/albumart/$albumId"

/**
 * v1.0.20 (557) — يفكّ ترميز عمود MediaStore TRACK الخام
 * إلى (رقم القرص، رقم المقطع): وثائق Android — «This
 * number encodes both the track number and the disc
 * number. For multi-disc sets, this number will be 1xxx
 * for tracks on the first disc, 2xxx for tracks on the
 * second disc, etc.» — فالقرص في خانة الألوف: قرص =
 * الخام / 1000، ومقطع = الخام % 1000. خام ≤ 0 يعني بلا
 * معلومة إطلاقاً → (0، 0)؛ وخام دون 1000 (مقطع منفرد
 * بلا قرص، مثل 5) → قرص 0 لا 1 — فالقرص 0 هو «غير
 * معروف» في الشفرة كلها، والفرز يعامله كقرص 1
 * (`sortAlbumTracks`). لا عمود قرص منفصل يُقرأ:
 * `MediaColumns.DISC_NUMBER` / `CD_TRACK_NUMBER`
 * عمودان نصيان («1/2») لا مصدراً عددياً معيارياً.
 */
fun decodeMediaStoreTrack(rawTrack: Int): Pair<Int, Int> {
    if (rawTrack <= 0) return 0 to 0
    if (rawTrack < 1000) return 0 to rawTrack
    return (rawTrack / 1000) to (rawTrack % 1000)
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
 * - `artistOrDesc`: القاعدة المشتركة [formatArtistAlbumDesc] — الفنّان،
 *   وإن وُجد ألبوم مختلف عنه يُلحَق به («فنّان — ألبوم»)؛ والألبوم
 *   وحده يُعرض وحده إن غاب الفنّان (البند 4)؛ الاحتياط
 *   «صوت من الجهاز» / «فيديو من الجهاز» على نمط الاستيراد اليدوي.
 * - v1.0.19 (528): `artist` حقل منفصل — للصوت فنّان الصف
 *   مقصوصاً، وللفيديو "" دائماً (وصفه وصفٌ لا فنان)؛
 *   و`addedAtMs` يبقى 0 هنا قصداً — المُحوِّل نقي بلا ساعة
 *   (فلا اختبار يهتز)، والختم عند الدمج ([mergeScannedTracks]).
 * - v1.0.20 (557): `album` حقل منفصل هو الآخر — للصوت ألبوم
 *   الصف مقصوصاً، وللفيديو "" دائماً (الفيديو بلا ألبوم
 *   ولا تجميع)؛ ورقم المقطع/القرص من فكّ [decodeMediaStoreTrack]
 *   (للفيديو 0/0 — بلا TRACK).
 */
fun MediaStoreRow.toMediaItem(): MediaItemData {
    val kind = if (mediaType == MediaType.VIDEO) "video" else "audio"
    val resolvedTitle = title?.trim().takeUnless { it.isNullOrBlank() }
        ?: displayName.trim().ifBlank { "ملف وسائط" }
    val desc = formatArtistAlbumDesc(artist, album, mediaType == MediaType.VIDEO)
    val (discNumber, trackNumber) =
        if (mediaType == MediaType.VIDEO) 0 to 0 else decodeMediaStoreTrack(track)
    return MediaItemData(
        id = "mediastore_${kind}_$mediaId",
        title = resolvedTitle,
        artistOrDesc = desc,
        artist = if (mediaType == MediaType.VIDEO) "" else artist?.trim().orEmpty(),
        addedAtMs = if (dateAddedSecs > 0L) dateAddedSecs * 1000L else 0L,
        album = if (mediaType == MediaType.VIDEO) "" else album?.trim().orEmpty(),
        trackNumber = trackNumber,
        discNumber = discNumber,
        mediaUri = contentUriFor(mediaType, mediaId),
        // v1.0.15 (P2 الشريحة 1): صوت بمعرّف ألبوم → رابط الغلاف
        // الحقيقي؛ بلا معرّف (أو فيديو، فلا ALBUM_ID له) يبقى ""
        // فينطبق احتياط أيقونة الموسيقى/الفيديو.
        // الجولة 25: معرّف ألبوم 0/سالب (صف تالف)
        // لا يصنع رابط غلاف وهمياً albumart/0.
        artworkUri = if (mediaType == MediaType.AUDIO) {
            albumId?.takeIf { it > 0L }?.let { albumArtUriFor(it) } ?: ""
        } else {
            ""
        },
        durationMs = durationMs.coerceAtLeast(0L),
        mediaType = mediaType,
        category = MEDIASTORE_CATEGORY,
        isLocal = true,
        // مجلد الشخص: RELATIVE_PATH هو إشارة المجلد الوحيدة
        // لمقطع مسح بلا مسار ملف — يُحفَظ كما هو؛ وقبل
        // API 29 (101) لا عمود أصلاً فيُشتقّ من DATA.
        folderPath = scanRowRelativeFolder(
            relativePath, dataPath
        ).orEmpty()
    )
}

/**
 * قاعدة الوصف المشتركة (البند 83 + البند 4): فنّان وألبوم معاً ومختلفان
 * → «فنّان — ألبوم»؛ فنّان وحده → الفنّان؛ ألبوم وحده → الألبوم
 * (لا يُسقَط الألبوم لغياب الفنّان)؛ لا هذا ولا ذاك → الاحتياط
 * «صوت من الجهاز» / «فيديو من الجهاز». بيت واحد للقاعدة يستخدمه
 * مسح MediaStore والاستيراد اليدوي معاً.
 */
fun formatArtistAlbumDesc(artist: String?, album: String?, isVideo: Boolean): String {
    val artistText = artist?.trim().orEmpty()
    val albumText = album?.trim().orEmpty()
    return when {
        artistText.isNotEmpty() && albumText.isNotEmpty() && albumText != artistText ->
            "$artistText — $albumText"
        artistText.isNotEmpty() -> artistText
        albumText.isNotEmpty() -> albumText
        else -> if (isVideo) "فيديو من الجهاز" else "صوت من الجهاز"
    }
}

/**
 * v1.0.17 (519/A6) — درز نقي: المعرّفات الحية لملفات الغلاف
 * عند الكنس بعد المسح — اتحاد قوائم المعرّفات الست، بلا
 * تكرار. سجل التشغيل (`historyIds`) مشمول قصداً: عنصر حُذف
 * من المكتبة لكنه ما زال في «متابعة التشغيل الأخيرة» يبقى
 * ملف غلافه حياً، وإلا ظهر بالأيقونة في الشريط الأخير.
 */
fun collectLiveArtworkIds(
    libraryAudioIds: List<String>,
    libraryVideoIds: List<String>,
    scannedIds: List<String>,
    playlistItemIds: List<String>,
    downloadedIds: List<String>,
    historyIds: List<String>
): Set<String> =
    (libraryAudioIds + libraryVideoIds + scannedIds +
        playlistItemIds + downloadedIds + historyIds).toSet()

/**
 * يُسقط الصفوف البالية (F8) — صفّاً يشير إلى ملف لم يعد موجوداً —
 * فقط عندما يكون الحذف قابلاً للإثبات: مسار DATA غير فارغ، والمجلد
 * الأب قابل للسرد (فإن لم يكن قابلاً للسرد فلا نعرف شيئاً عن الملف
 * ونُبقي الصف)، والملف غير موجود فعلاً. على أجهزة التخزين المقيّد
 * (scoped storage) يكون الأب عادةً غير قابل للسرد، فيبقى كل شيء —
 * الدالة لا تحذف أبداً عند الشك. `fileExists` و`parentListable`
 * محقونان كدالتين ليُختبَرا بملفات مؤقتة حقيقية؛ الماسح الحقيقي
 * يمرّر `File(path).exists()` و`File(parent).list() != null`.
 */
/**
 * غلاف تخزين مؤقت لـ parentListable (F1 — قياس فاحص الجودة):
 * سرد المجلد مكلف — `File.list()` يسرد المجلد كاملاً في كل
 * استدعاء — فتمريره خاماً إلى [dropStaleRows] كان O(صفوف × ملفات
 * المجلد): 10k صف في مجلد فيه 5,000 ملف أخذ 33.9 / 52.8 ثانية.
 * هنا كل أب مميّز يُسرَد مرة واحدة فقط مهما كثرت صفوفه؛ والقيمة
 * نفسها لنفس الأب، فلا تغيير في السلوك إطلاقاً.
 */
fun memoizedParentListable(listDir: (String) -> Boolean): (String) -> Boolean {
    val cache = mutableMapOf<String, Boolean>()
    return { parent -> cache.getOrPut(parent) { listDir(parent) } }
}

fun dropStaleRows(
    rows: List<MediaStoreRow>,
    fileExists: (String) -> Boolean,
    parentListable: (String) -> Boolean
): List<MediaStoreRow> {
    return rows.filter { row ->
        val path = row.dataPath?.trim()?.takeIf { it.isNotBlank() } ?: return@filter true
        val parent = java.io.File(path).parent ?: return@filter true
        if (!parentListable(parent)) return@filter true
        fileExists(path)
    }
}
data class MediaStoreMergeResult(
    /** العناصر الجديدة فعلاً — تُلحَق بالمكتبة. */
    val newItems: List<MediaItemData>,
    /** عدد العناصر الممسوحة التي كانت موجودة أصلاً وتُخطّيت. */
    val alreadyPresentCount: Int
)

/**
 * الجولة 25 (حزمة D) — فكّ ترميز مئوي UTF-8 لجزء
 * مسار/معرّف مستند: `%XX` بايتات تُفكّ مجمّعة،
 * و«+» تبقى حرفية (اسم ملف لا نموذج ويب)، والمحارف
 * خارج BMP (رمز تعبيري في اسم مجلد) تمرّ سليمة —
 * ترميز كل محرف UTF-16 وحده كان يشوّه أزواج
 * الوكلاء إلى محارف استبدال. تسلسل % تالف يبقى
 * حرفياً فلا يضيع الاسم.
 */
internal fun percentDecodeUtf8(text: String): String {
    if ('%' !in text) return text
    val bytes = java.io.ByteArrayOutputStream(text.length)
    var i = 0
    while (i < text.length) {
        val c = text[i]
        if (c == '%' && i + 2 < text.length) {
            val hex = text.substring(i + 1, i + 3).toIntOrNull(16)
            if (hex != null) {
                bytes.write(hex)
                i += 3
                continue
            }
        }
        // نقطة شفرة كاملة: زوج الوكلاء يُرمَّز معاً.
        val codePoint = Character.codePointAt(text, i)
        bytes.write(
            String(Character.toChars(codePoint))
                .toByteArray(Charsets.UTF_8)
        )
        i += Character.charCount(codePoint)
    }
    return String(bytes.toByteArray(), Charsets.UTF_8)
}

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
        // الجولة 25 (حزمة D، صيد أخطاء): مسار file://
        // مرمّز مئوياً (%20 للمسافة) كان يبقى مرمّزاً
        // فلا يطابق مسار SAF المفكوك للملف نفسه
        // فيتكرر العنصر؛ وfile://localhost/… كان
        // يُرفض. الفكّ مئوي صرف: «+» في اسم ملف
        // تبقى «+» لا مسافة (URLDecoder نموذجي
        // يحوّلها مسافة فيشوّه الاسم والمجلد).
        var path = uri.removePrefix("file://").trim()
        if (path.startsWith("localhost/")) {
            path = path.removePrefix("localhost")
        }
        return percentDecodeUtf8(path).takeIf { it.startsWith("/") }
    }
    if (!uri.startsWith("content://com.android.externalstorage.documents/")) return null
    // معرّف المستند بعد «/document/» (أو بعد «/tree/» إن لم يوجد مستند).
    val encodedDocId = uri.substringAfter("/document/", "")
        .ifBlank { uri.substringAfter("/tree/", "") }
        .substringBefore("/")
        .ifBlank { return null }
    val docId = percentDecodeUtf8(encodedDocId)
    val volume = docId.substringBefore(":")
    val relPath = docId.substringAfter(":", "")
    if (relPath.isBlank()) return null
    val root = if (volume == "primary") "/storage/emulated/0" else "/storage/$volume"
    return "$root/$relPath"
}

/** مفاتيح إزالة التكرار لعنصر مكتبة: رابطه نفسه + مسار ملفه إن استُخرج. */
internal fun dedupeKeys(item: MediaItemData): Set<String> =
    dedupeKeysForUri(item.mediaUri)

/**
 * v1.0.20 (NB-2) — معرّف MediaStore من رابط محتوى
 * عنصر ممسوح: `content://media/external/audio/media/42`
 * → 42 (وفيديو بالشكل نفسه). غير رابط عنصر (ملف،
 * مستند SAF، `albumart/…`، ذيل غير رقمي) → null.
 * يُستخدَم لمطابقة عناصر المكتبة الحالية بإخوة المجلد
 * المستبعَد عند استبعاده — فالعنصر الممسوح لا مسار
 * ملف له يُطابَق به.
 */
fun mediaStoreItemIdForContentUri(mediaUri: String): Long? {
    val uri = mediaUri.trim()
    if (!uri.startsWith("content://media/external/")) return null
    val parts = uri.removePrefix("content://media/external/").split("/")
    if (parts.size != 3) return null
    if (parts[0] != "audio" && parts[0] != "video") return null
    if (parts[1] != "media") return null
    // الجولة 25: معرّف 0/سالب ليس عنصراً حقيقياً.
    return parts[2].toLongOrNull()?.takeIf { it > 0L }
}

/**
 * v1.0.19 (F1) — مفاتيح إزالة التكرار لرابط وحده (بلا عنصر):
 * الرابط نفسه + مسار ملفه إن استُخرج — ليعرف استيراد ملف
 * واحد إن كان الملف مستورداً أصلاً قبل بناء عنصر جديد له.
 */
internal fun dedupeKeysForUri(mediaUri: String): Set<String> {
    val keys = mutableSetOf(mediaUri.trim())
    extractMediaPath(mediaUri)?.let { keys.add("path:$it") }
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
 * v1.0.18 (527) — يسقط صفوف المسح المستبعَدة (مجلد أو مقطع)
 * ويعيد مع الصفوف الباقية معرّفات العناصر المستبعَدة
 * (`mediastore_<kind>_<id>`) — ليزيلها ViewModel من المكتبة
 * الحالية إن كانت فيها (عنصر دخل قبل الاستبعاد). المطابقة
 * على `RELATIVE_PATH` (الصف) + رابط المحتوى (المقطع)، لا
 * على عمود DATA (غالباً null في API 29+).
 */
fun filterExcludedRows(
    rows: List<MediaStoreRow>,
    exclusions: Set<String>
): Pair<List<MediaStoreRow>, List<String>> {
    if (exclusions.isEmpty()) return rows to emptyList()
    // الجولة 24 (أداء): تحضير مرة واحدة لكل الصفوف.
    val prepared = PreparedExclusions(exclusions)
    val kept = mutableListOf<MediaStoreRow>()
    val excludedIds = mutableListOf<String>()
    for (row in rows) {
        if (prepared.isExcluded(contentUriFor(row.mediaType, row.mediaId), row.relativePath)) {
            excludedIds.add(row.toMediaItem().id)
        } else {
            kept.add(row)
        }
    }
    return kept to excludedIds
}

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
 * - v1.0.18 (527): `exclusions` — شبكة الأمان الثانية بعد فلتر
 *   الصفوف في الماسح: عنصر ممسوح مستبعَد (كمقطع برابطه، أو
 *   بمجلده من مسار ملفه المستخرَج) يُتخطّى هنا أيضاً؛ المستبعَد
 *   لا يُحسَب «موجوداً أصلاً» — بل يُسقَط صامتاً.
 * - v1.0.19 (528): `addedAtMs` — ختم وقت أول ظهور للعناصر
 *   الجديدة فعلاً (> 0 يُختم به، و0 يبقي المجهول)؛ عنصر
 *   موجود أصلاً لا يُعاد ختمه أبداً — الدمج إضافي فقط،
 *   فالختم الأول يبقى. المتصل (`runMediaStoreScan`) يمرّر
 *   `System.currentTimeMillis()` مرة واحدة لكل مسح.
 * - v1.0.20 (557): العناصر الجديدة تحمل `album` /
 *   `trackNumber` / `discNumber` من `toMediaItem()` تلقائياً
 *   (لا معامل جديد هنا)؛ والموجودة أصلاً لا تُحدَّث أبداً
 *   — تعبئتها مهمة [backfillScannedFields] عند المسح،
 *   لا هذا الدمج.
 * - مهم (F1): يجب أن يُستدعى `existing` بالقائمة الحالية لحظة الكتابة
 *   (على Main)، لا بلقطة من وقت بدء المسح — لقطة قديمة لا ترى ملفاً
 *   أُضيف أثناء المسح فتعيده نسخة مكررة، وتجعل عدّادات النتيجة قديمة.
 */
fun mergeScannedTracks(
    existing: List<MediaItemData>,
    scanned: List<MediaItemData>,
    scannedDataPathByUri: Map<String, String?> = emptyMap(),
    exclusions: Set<String> = emptySet(),
    addedAtMs: Long = 0L
): MediaStoreMergeResult {
    val knownKeys = existing.flatMapTo(mutableSetOf()) { dedupeKeys(it) }
    val newItems = mutableListOf<MediaItemData>()
    var alreadyPresent = 0
    // الجولة 24 (أداء): تحضير الاستبعادات مرة واحدة.
    val preparedExclusions =
        if (exclusions.isEmpty()) null
        else PreparedExclusions(exclusions)
    for (item in scanned) {
        if (preparedExclusions != null) {
            val folder = extractMediaPath(item.mediaUri)
                ?.let { folderRelativePathOfMediaPath(it) }
            if (preparedExclusions.isExcluded(item.mediaUri, folder)) continue
        }
        val keys = dedupeKeys(item).toMutableSet()
        scannedDataPathByUri[item.mediaUri]?.trim()?.takeIf { it.isNotBlank() }?.let {
            keys.add("path:$it")
        }
        if (keys.any { it in knownKeys }) {
            alreadyPresent++
            continue
        }
        newItems.add(if (item.addedAtMs > 0L) item else if (addedAtMs > 0L) item.copy(addedAtMs = addedAtMs) else item)
        knownKeys.addAll(keys)
    }
    return MediaStoreMergeResult(newItems = newItems, alreadyPresentCount = alreadyPresent)
}

/** نتيجة مصالحة مكتبة مع مسح جديد. */
data class ScanReconcileResult(
    val items: List<MediaItemData>,
    val removedMissing: Int,
    val updatedCount: Int,
    /**
     * الجولة 19 (حزمة D): عناصر ممسوحة غاب ملفها لكنها
     * بقيت في المكتبة لأنها محمية — موجودة في قائمة
     * تشغيل (منها المفضلة) أو في التحميلات. إزالتها من
     * المكتبة كانت تفقد مفضلتها ووقت إضافتها وغلافها
     * اليدوي وتترك نسخة القائمة يتيمة بلا أصل؛ وحين
     * يزيلها المستخدم من قائمتها يزيلها المسح التالي.
     */
    val protectedMissing: Int = 0
)

/**
 * الجولة 14 — مصالحة المسح مع المكتبة (كان الدمج
 * إضافياً فقط: المحذوف من الجهاز يبقى للأبد وأعيد
 * وسمه يبقى بعنوانه القديم):
 *
 * - عنصر ممسوح (`mediastore_…`) غاب عن مسح
 *   [authoritative] يُحذف من المكتبة — ملفه حُذف أو
 *   نُقل خارج التطبيق. عناصر الاستيراد/التنزيل لا
 *   تُمسّ أبداً.
 * - عنصر ممسوح حاضر تُحدَّث وسومه من المسح الجديد
 *   (عنوان/فنان/ألبوم/مدة/مجلد/غلاف ألبوم) مع حفظ
 *   المفضلة ووقت الإضافة والغلاف اليدوي والترجمة.
 * - الجولة 21 (حزمة D): وسم محرَّر يدوياً
 *   (`manualTitle` وأخواتها) يغلب وسم المسح الجديد
 *   حقلاً حقلاً — تحرير المستخدم لا يمحوه مسح،
 *   وما لم يحرّره يبقى تابعاً للمسح.
 * - [authoritative] false (إذن جزئي لهذا النوع، أو
 *   استعلام فاشل، أو اقتطاع عند حدّ العشرة آلاف، أو
 *   مسح فارغ مريب) = لا حذف إطلاقاً، تحديث فقط.
 * - الجولة 19 (حزمة D): [protectedIds] — معرّفات
 *   عناصر في قوائم التشغيل (منها المفضلة والتحميلات)
 *   أو قائمة التحميلات المحفوظة: غياب ملفها لا يزيلها
 *   من المكتبة (حماية تنسيق المستخدم)، وتُعَدّ في
 *   [ScanReconcileResult.protectedMissing] لتُقال في
 *   رسالة النتيجة بدل بقاء صامت يبدو «لم يُحذف شيء».
 */
fun reconcileScannedLibrary(
    existing: List<MediaItemData>,
    scanned: List<MediaItemData>,
    authoritative: Boolean,
    protectedIds: Set<String> = emptySet()
): ScanReconcileResult {
    val scannedById = scanned.associateBy { it.id }
    var removed = 0
    var updated = 0
    var protectedMissing = 0
    val items = existing.mapNotNull { old ->
        val fresh = scannedById[old.id]
        when {
            fresh != null && old.id.startsWith("mediastore_") -> {
                // الجولة 21: اليدوي فوق المسح حقلاً حقلاً.
                val withManual = applyManualTags(fresh, old)
                val merged = old.copy(
                    title = withManual.title,
                    artistOrDesc = withManual.artistOrDesc,
                    artist = withManual.artist,
                    album = withManual.album,
                    trackNumber = fresh.trackNumber,
                    discNumber = fresh.discNumber,
                    durationMs = fresh.durationMs,
                    folderPath = fresh.folderPath,
                    category = fresh.category,
                    artworkUri = if (isManualArtworkUri(old.artworkUri)) {
                        old.artworkUri
                    } else {
                        fresh.artworkUri.ifBlank { old.artworkUri }
                    }
                )
                if (merged != old) updated++
                merged
            }
            authoritative && old.id.startsWith("mediastore_") &&
                old.id in protectedIds -> {
                protectedMissing++
                old
            }
            authoritative && old.id.startsWith("mediastore_") -> {
                removed++
                null
            }
            else -> old
        }
    }
    return ScanReconcileResult(items, removed, updated, protectedMissing)
}

/**
 * الجولة 14 — استيراد (ملفات متعددة/مجلد) كان يعيش
 * في قائمة فقط: لا يظهر في الأغاني/الفيديوهات/مجلد
 * الشخص/البحث. الآن يُدمج في المكتبة أيضاً: عنصر
 * موجود أصلاً برابطه أو مسار ملفه يُعاد استعماله
 * بمعرّفه ومفضلته ووقت إضافته (لا نسخة مكررة)،
 * والجديد يُلحَق. يعيد القائمة المدمجة وعدد المضاف.
 */
fun mergeImportedIntoLibrary(
    existing: List<MediaItemData>,
    imported: List<MediaItemData>
): Pair<List<MediaItemData>, Int> {
    val knownKeys = existing.flatMapTo(mutableSetOf()) { dedupeKeys(it) }
    val fresh = mutableListOf<MediaItemData>()
    for (item in imported) {
        val keys = dedupeKeys(item)
        if (keys.any { it in knownKeys }) continue
        fresh.add(item)
        knownKeys.addAll(keys)
    }
    return (existing + fresh) to fresh.size
}

/**
 * عناصر استيراد بمعرّفات المكتبة القائمة عند تطابق
 * الرابط/المسار — فالقائمة والمكتبة تشيران للعنصر
 * نفسه لا لنسختين بمعرّفين. الجولة 21: وسوم العنصر
 * القائم اليدوية تغلب وسوم الاستيراد، فلا ترجع نسخة
 * القائمة لوسوم الملف بينما المكتبة محرَّرة.
 */
fun resolveImportedItems(
    existingLibrary: List<MediaItemData>,
    imported: List<MediaItemData>
): List<MediaItemData> {
    // الجولة 30 (حزمة D، فصل صارم): المطابقة بنوع
    // الوسائط نفسه حصراً — ملف صُنّف صوتاً في
    // المكتبة ثم جاء فيديو من مسح مجلد (اختلاف
    // MIME عند المزوّد) كان يأخذ معرّف عنصر الصوت
    // فيعيش المعرّف نفسه في قائمتي الصوت والفيديو
    // وتختلط مراجعه (غلاف/سجل/قوائم).
    val byKey = mutableMapOf<Pair<MediaType, String>, MediaItemData>()
    for (item in existingLibrary) {
        for (key in dedupeKeys(item)) {
            byKey.putIfAbsent(item.mediaType to key, item)
        }
    }
    return imported.map { item ->
        val match = dedupeKeys(item).firstNotNullOfOrNull {
            byKey[item.mediaType to it]
        }
        if (match == null) {
            item
        } else {
            applyManualTags(
                item.copy(
                    id = match.id,
                    isFavorite = match.isFavorite,
                    addedAtMs = if (item.addedAtMs > 0L) {
                        item.addedAtMs
                    } else {
                        match.addedAtMs
                    },
                    artworkUri = item.artworkUri
                        .ifBlank { match.artworkUri }
                ),
                match
            )
        }
    }
}

/**
 * قائمة استيراد ملفات قائمة بنفس مجموعة الروابط —
 * إعادة استيراد الملفات نفسها تعيد استعمالها بدل
 * إنشاء قائمة مكررة كل مرة. قوائم المجلدات المتزامنة
 * والمدمجة (مفضلة/تحميلات) ليست مرشحة.
 */
fun findReusableImportedPlaylist(
    playlists: List<Playlist>,
    items: List<MediaItemData>
): Playlist? {
    if (items.isEmpty()) return null
    val uris = items.map { it.mediaUri }.toSet()
    return playlists.firstOrNull { playlist ->
        playlist.sourceTreeUri.isNullOrBlank() &&
            playlist.id != "fav_playlist" &&
            playlist.id != "downloads_playlist" &&
            playlist.items.map { it.mediaUri }.toSet() == uris
    }
}

/**
 * الأذونات التي يحتاجها المسح حسب إصدار النظام — دالة نقية قابلة للاختبار:
 *
 * - API 33+ (TIRAMISU): إذنان دقيقان، READ_MEDIA_AUDIO + READ_MEDIA_VIDEO.
 * - ما دون 33: READ_EXTERNAL_STORAGE الواسع (القديم).
 */
fun mediaStorePermissionsForSdk(sdkInt: Int): Array<String> {
    return when {
        // الجولة 20 (حزمة D): أندرويد 14+ يضيف المنح
        // البصري الجزئي إلى الطلب نفسه، فيعرض النظام
        // خيار «اختيار فيديوهات» بدل الكل أو لا شيء.
        sdkInt >= 34 -> arrayOf(
            "android.permission.READ_MEDIA_AUDIO",
            "android.permission.READ_MEDIA_VIDEO",
            "android.permission.READ_MEDIA_VISUAL_USER_SELECTED"
        )
        sdkInt >= 33 -> arrayOf(
            "android.permission.READ_MEDIA_AUDIO",
            "android.permission.READ_MEDIA_VIDEO"
        )
        else -> arrayOf("android.permission.READ_EXTERNAL_STORAGE")
    }
}

/**
 * الجولة 20 (حزمة D) — وصول المسح الفعلي لكل نوع.
 * [videoPartial] = منح بصري جزئي أندرويد 14+
 * (`READ_MEDIA_VISUAL_USER_SELECTED` دون
 * `READ_MEDIA_VIDEO`): الاستعلام يعيد المختار فقط،
 * فالمسح يضيف ويحدّث ولا يحذف غائباً أبداً — غياب
 * فيديو قد يعني ببساطة أنه غير مختار.
 */
data class MediaStoreAccess(
    val audio: Boolean,
    val video: Boolean,
    val videoPartial: Boolean = false
)

/** يحسم الوصول من حالات الأذونات — نقي قابل للاختبار. */
fun resolveMediaStoreAccess(
    sdkInt: Int,
    audioGranted: Boolean,
    videoGranted: Boolean,
    visualSelectedGranted: Boolean,
    legacyGranted: Boolean = false
): MediaStoreAccess = when {
    sdkInt >= 34 -> MediaStoreAccess(
        audio = audioGranted,
        video = videoGranted || visualSelectedGranted,
        videoPartial = !videoGranted && visualSelectedGranted
    )
    sdkInt >= 33 -> MediaStoreAccess(
        audio = audioGranted,
        video = videoGranted
    )
    else -> MediaStoreAccess(
        audio = legacyGranted,
        video = legacyGranted
    )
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
     *  لم يُمنح إذنه لم يُمسح أصلاً، فعدّاده 0 لا لعدم وجود ملفات.
     *  `scannedTotal` = الصفوف التي تحوّلت إلى عناصر (بعد فلتر
     *  الموسيقى وبعد إسقاط الصفوف البالية)؛ أما `rawScannedTotal`
     *  فهو الصفوف التي قرأها الاستعلام أصلاً قبل الفلتر والإسقاط —
     *  وهو ما يعرضه سطر النتيجة («من أصل X ملفاً»). */
    data class Done(
        val addedAudios: Int,
        val addedVideos: Int,
        val scannedTotal: Int,
        val alreadyPresent: Int,
        val audioScanned: Boolean = true,
        val videoScanned: Boolean = true,
        val rawScannedTotal: Int = scannedTotal,
        /** عناصر ممسوحة حُذفت من المكتبة لأن ملفاتها غابت. */
        val removedMissing: Int = 0,
        /**
         * الجولة 19 (حزمة D): عناصر غاب ملفها وبقيت
         * محمية لوجودها في قائمة/المفضلة/التحميلات —
         * تُعلَن في النتيجة فلا يبدو بقاؤها عطل مسح.
         */
        val protectedMissing: Int = 0,
        /**
         * تجاوز المسح حدّ [MAX_MEDIASTORE_SCAN_ITEMS_PER_KIND]
         * لنوع ما فلم تُجمع بقية ملفاته في هذا المسح —
         * يُقال بصدق، ولا يُحذف مفقود عندها لأن الغائب
         * قد يكون وراء الحد.
         */
        val scanTruncated: Boolean = false,
        /**
         * الجولة 16 (تدقيق 15): كم ملف صوت/فيديو بقي
         * خارج جمع هذا المسح لبلوغ الحدّ (المقروء أصلاً
         * ناقص الحدّ) — الإعلان بالنوع والعدد، لا تنبيه
         * عام. 0 = لم يُقتطع النوع.
         */
        val audioOmittedByLimit: Int = 0,
        val videoOmittedByLimit: Int = 0,
        /**
         * الجولة 20 (حزمة D): الفيديو مُسح بمنح بصري
         * جزئي (المختار فقط) — لا حذف غائب، ولا ادّعاء
         * «كل ما في الجهاز» في نص النتيجة.
         */
        val videoPartial: Boolean = false,
        /**
         * الجولة 25 (حزمة D، صيد أخطاء): استعلام
         * النوع فشل (إذن سُحب منتصف المسح/مزود
         * مات) رغم منح إذنه — كان يُعرض «لا جديد،
         * كل ما في الجهاز موجود» كاذباً. يُعلَن
         * باسمه ولا حذف مفقود عندها أصلاً.
         */
        val audioQueryFailed: Boolean = false,
        val videoQueryFailed: Boolean = false
    ) : MediaStoreScanState

    /** رفض المستخدم إذن الوسائط — لا يمكن المسح بدونه. */
    data object PermissionDenied : MediaStoreScanState

    /** فشل المسح بخطأ (رسالة تقنية مختصرة للتشخيص، لا تُعرض حرفياً كلها). */
    data class Failed(val reason: String) : MediaStoreScanState
}

/**
 * الجولة 16 (تدقيق 15) — نص نتيجة المسح كما يعرضه
 * المستخدم، نقي قابل للاختبار. بلوغ حدّ
 * [MAX_MEDIASTORE_SCAN_ITEMS_PER_KIND] يُعلَن بالنوع
 * والعدد الباقي وسبب البقاء (الجمع بأول الحدّ بترتيب
 * العنوان، فالباقي آخره أبجدياً) — لا صمت ولا تنبيه
 * عام. و«كل ما في الجهاز موجود» لا تُقال عند الاقتطاع:
 * ما وراء الحدّ لم يُفحص أصلاً فلا ادّعاء عنه. الباقي
 * «خارج جمع هذا المسح» لا «محذوف من مكتبتك»: ما دخل
 * مكتبته من قبل يبقى فيها، والاستيراد اليدوي بديله.
 */
fun mediaStoreScanResultText(
    state: MediaStoreScanState.Done
): String = buildString {
    val added = state.addedAudios + state.addedVideos
    if (added > 0) {
        append(
            "أُضيف $added جديداً " +
                "(${state.addedAudios} صوت، ${state.addedVideos} فيديو) " +
                "من أصل ${state.rawScannedTotal} ملفاً ممسوحاً"
        )
    } else if (state.scanTruncated) {
        append(
            "لا جديد فيما جُمع " +
                "(${state.rawScannedTotal} ملفاً على الجهاز)"
        )
    } else if (!state.audioScanned || !state.videoScanned ||
        state.videoPartial || state.audioQueryFailed ||
        state.videoQueryFailed
    ) {
        // الجولة 20 (حزمة D): نوع لم يُمسح أو فيديو جزئي
        // — «كل ما في الجهاز» ادّعاء كاذب هنا؛ الصادق
        // «لا جديد فيما مُسح» فقط.
        append(
            "لا جديد فيما مُسح " +
                "(${state.rawScannedTotal} ملفاً ممسوحاً)"
        )
    } else {
        append(
            "لا جديد — كل ما في الجهاز موجود في مكتبتك " +
                "(${state.rawScannedTotal} ملفاً ممسوحاً)"
        )
    }
    if (state.videoPartial) {
        append(
            " — الفيديو بمنح جزئي: مُسح ما اخترته فقط، " +
                "وما لم تختره لم يُفحص ولم يُحذف من مكتبتك"
        )
    }
    // الجولة 25: فشل استعلام نوع يُقال باسمه —
    // نتيجته جزئية ولا حذف غائب بسببه.
    val failedKinds = listOfNotNull(
        "الصوت".takeIf { state.audioQueryFailed },
        "الفيديو".takeIf { state.videoQueryFailed }
    )
    if (failedKinds.isNotEmpty()) {
        append(
            " — تنبيه: تعذّر استعلام " +
                failedKinds.joinToString(" و") +
                " في هذا المسح فالنتيجة جزئية؛ " +
                "أعد المسح، ولم يُحذف شيء من مكتبتك بسببه"
        )
    }
    if (state.removedMissing > 0) {
        append(
            " — وحُذف ${state.removedMissing} " +
                "لم يعد ملفه على الجهاز"
        )
    }
    if (state.protectedMissing > 0) {
        append(
            " — وبقي ${state.protectedMissing} " +
                "غاب ملفه لكنه في قائمة أو المفضلة أو " +
                "التحميلات فلم يُحذف؛ أزِله من قائمته " +
                "ثم أعد المسح إن أردت حذفه من المكتبة"
        )
    }
    val omitted = listOfNotNull(
        state.audioOmittedByLimit.takeIf { it > 0 }
            ?.let { "$it صوت" },
        state.videoOmittedByLimit.takeIf { it > 0 }
            ?.let { "$it فيديو" }
    )
    if (omitted.isNotEmpty()) {
        append(
            " — تنبيه: بلغ المسح حدّه " +
                "(10,000 لكل نوع، بأولها بترتيب العنوان) " +
                "فبقي ${omitted.joinToString(" و")} " +
                "خارج جمع هذا المسح ولم يُفحص؛ " +
                "ما كان في مكتبتك من قبل يبقى، " +
                "والباقي يُستورَد يدوياً إن احتجته"
        )
    } else if (state.scanTruncated) {
        // علم اقتطاع بلا أعداد (حالة قديمة/مبذورة) —
        // يُعلَن أيضاً، بلا عدد مخترَع.
        append(
            " — تنبيه: مكتبتك أكبر من حدّ " +
                "المسح (10,000 لكل نوع) فبقية " +
                "الملفات لم تُجمع في هذا المسح"
        )
    }
}
