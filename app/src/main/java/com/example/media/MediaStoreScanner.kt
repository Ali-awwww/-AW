package com.example.media

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat

/**
 * طبقة MediaStore النحيفة (البند 89): تستعلم ContentResolver فقط،
 * والمنطق كله (التعيين والدمج والأذونات) في MediaStoreScanLogic.kt.
 *
 * حدود صادقة (تظهر أيضاً في الواجهة وفي ملاحظات الإصدار، ولا نُخفيها):
 * MediaStore لا يعيد إلا ما فهرسه ماسح النظام — ملفات داخل مجلدات
 * ‎.nomedia‎ وصيغ لا يتعرّف عليها ماسح النظام (مثل بعض wma) لن تظهر.
 * الاستيراد اليدوي (ملف/SAF) يبقى البديل لتلك الملفات.
 */

/**
 * أي نوعي الوسائط ممنوح إذنه (F4 — المنح الجزئي): الأول للصوت والثاني
 * للفيديو. قبل API 33 إذن واحد واسع يمنحهما معاً أو يمنعهما معاً.
 */
fun mediaStoreGrantedKinds(context: Context): Pair<Boolean, Boolean> {
    val access = mediaStoreAccess(context)
    return access.audio to access.video
}

/**
 * الجولة 20 (حزمة D) — وصول المسح مع تمييز المنح
 * البصري الجزئي أندرويد 14+: فيديو مختار فقط، يُمسح
 * ولا يُحذف غائبه. أسماء الأذونات نصوص حرفية على نمط
 * mediaStorePermissionsForSdk — بلا استيراد
 * android.Manifest، فيبقى الملف قابلاً للتجميع مع stubs.
 */
fun mediaStoreAccess(context: Context): MediaStoreAccess {
    fun granted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) ==
            PackageManager.PERMISSION_GRANTED
    return resolveMediaStoreAccess(
        sdkInt = Build.VERSION.SDK_INT,
        audioGranted = granted(
            "android.permission.READ_MEDIA_AUDIO"
        ),
        videoGranted = granted(
            "android.permission.READ_MEDIA_VIDEO"
        ),
        visualSelectedGranted = granted(
            "android.permission.READ_MEDIA_VISUAL_USER_SELECTED"
        ),
        legacyGranted = granted(
            "android.permission.READ_EXTERNAL_STORAGE"
        )
    )
}

/** هل مُنح إذن وسائط واحد على الأقل (يكفي لمسح جزئي)؟ */
fun hasAnyMediaStorePermission(context: Context): Boolean {
    val (audioGranted, videoGranted) = mediaStoreGrantedKinds(context)
    return audioGranted || videoGranted
}

/**
 * نتيجة مسح واحد: العناصر المعيّنة + عدد الصفوف التي تحوّلت إلى عناصر
 * (`scannedTotal`: بعد فلتر الموسيقى وبعد إسقاط الصفوف البالية)
 * + عدد الصفوف التي قرأها الاستعلام أصلاً قبل الفلتر والإسقاط
 * (`rawScannedTotal` — ما يعرضه سطر النتيجة «من أصل X ملفاً»)
 * + خريطة رابط المحتوى ← مسار DATA (لإزالة التكرار مع عناصر SAF).
 * + معرّفات العناصر المستبعَدة (`excludedItemIds` — v1.0.18، 527)
 *   ليزيلها ViewModel من المكتبة الحالية إن كانت فيها.
 */
data class MediaStoreScanOutcome(
    val items: List<MediaItemData>,
    val scannedTotal: Int,
    val rawScannedTotal: Int = scannedTotal,
    val dataPaths: Map<String, String> = emptyMap(),
    val excludedItemIds: List<String> = emptyList(),
    /** نجح استعلام النوع فعلاً (لا استثناء ولا مؤشر فارغ). */
    val audioQueryOk: Boolean = true,
    val videoQueryOk: Boolean = true,
    /** تجاوز نوعٌ حدّ العشرة آلاف فاقتُطع جمعه. */
    val audioTruncated: Boolean = false,
    val videoTruncated: Boolean = false,
    /** الجولة 16 (15): كم بقي خارج الجمع لبلوغ الحدّ، لكل نوع. */
    val audioOmittedByLimit: Int = 0,
    val videoOmittedByLimit: Int = 0
)

/**
 * أعمدة إسقاط استعلام الصوت (101): `RELATIVE_PATH`
 * عمود API 29+، وإسقاطه على Android 7–9
 * (minSdk 24) يُفشل الاستعلام كله فلا يُمسح شيء —
 * يُضاف فقط من SDK 29، وقبلها يُشتقّ المجلد من عمود
 * DATA ([scanRowRelativeFolder]). أسماء الأعمدة من
 * ثوابت SDK نفسها (§7c) لا نصوص حرفية: كل المشترك
 * من MediaStore.MediaColumns، وIS_MUSIC/ALBUM_ID/
 * TRACK صوتية فقط فتبقى من MediaStore.Audio.Media.
 */
internal fun audioScanColumns(sdkInt: Int): Array<String> =
    buildList {
        add(MediaStore.MediaColumns._ID)
        add(MediaStore.MediaColumns.TITLE)
        add(MediaStore.MediaColumns.ARTIST)
        add(MediaStore.MediaColumns.ALBUM)
        add(MediaStore.MediaColumns.DURATION)
        add(MediaStore.MediaColumns.SIZE)
        add(MediaStore.MediaColumns.DATE_ADDED)
        add(MediaStore.MediaColumns.DATA)
        add(MediaStore.MediaColumns.MIME_TYPE)
        add(MediaStore.Audio.Media.IS_MUSIC)
        add(MediaStore.MediaColumns.DISPLAY_NAME)
        // v1.0.15 (P2 الشريحة 1): معرّف الألبوم لرابط الغلاف.
        add(MediaStore.Audio.Media.ALBUM_ID)
        // v1.0.20 (557): عمود TRACK — يرقّم القرص والمقطع
        // معاً (انظر decodeMediaStoreTrack)؛ صوت فقط.
        add(MediaStore.Audio.Media.TRACK)
        if (sdkInt >= 29) {
            // v1.0.18 (527): المسار النسبي لمطابقة
            // المجلدات المستبعَدة (لا عمود DATA —
            // غالباً null في API 29+).
            add(MediaStore.MediaColumns.RELATIVE_PATH)
        }
    }.toTypedArray()

/** أعمدة إسقاط استعلام الفيديو — حارس 101 نفسه. */
internal fun videoScanColumns(sdkInt: Int): Array<String> =
    buildList {
        add(MediaStore.MediaColumns._ID)
        add(MediaStore.MediaColumns.TITLE)
        add(MediaStore.MediaColumns.ARTIST)
        add(MediaStore.MediaColumns.ALBUM)
        add(MediaStore.MediaColumns.DURATION)
        add(MediaStore.MediaColumns.SIZE)
        add(MediaStore.MediaColumns.DATE_ADDED)
        add(MediaStore.MediaColumns.DATA)
        add(MediaStore.MediaColumns.MIME_TYPE)
        add(MediaStore.MediaColumns.DISPLAY_NAME)
        if (sdkInt >= 29) {
            // v1.0.18 (527): كما في الصوت — المسار النسبي.
            add(MediaStore.MediaColumns.RELATIVE_PATH)
        }
    }.toTypedArray()

/**
 * يمسح مكتبة الوسائط عبر MediaStore: صوت ثم فيديو، كل منهما في
 * استعلام واحد. فشل أحد الاستعلامين (مثلاً رفض الإذن في منتصف المسح)
 * لا يُسقط الآخر — يعيد ما نجح جمعه.
 *
 * - استعلام الصوت موسيقى فقط (`IS_MUSIC = 1`، انظر
 *   [AUDIO_MUSIC_ONLY_SELECTION]) — نغمات الرنين والمنبّهات
 *   والإشعارات والتسجيلات لا تدخل قائمة الموسيقى (F2). الفيديو
 *   بلا فلتر — لا مقابل لـ IS_MUSIC فيه.
 * - `includeAudio` / `includeVideo` للمنح الجزئي (F4): النوع الذي
 *   لم يُمنح إذنه لا يُستعلَم أصلاً.
 * - v1.0.18 (527): `exclusions` — قائمة الاستبعاد: صفوف
 *   المجلدات/المقاطع المستبعَدة تُسقَط قبل التحويل
 *   ([filterExcludedRows])، ومعرّفاتها في `excludedItemIds`
 *   ليزيلها ViewModel من المكتبة الحالية.
 */
fun scanMediaStore(
    context: Context,
    includeAudio: Boolean = true,
    includeVideo: Boolean = true,
    exclusions: Set<String> = emptySet(),
    // الجولة 28 (حزمة A): عدّاد صفوف مقروءة تراكمي
    // عبر النوعين أثناء الاستعلام نفسه — كان المسح
    // لا يُبلغ شيئاً حتى ينتهي الاستعلام كله، فموت
    // عملية أثناء قراءة مكتبة كبيرة بلا دليل تقدم
    // ويستنفد بدءات الاستئناف رغم أنه يتقدم. يُستدعى
    // مخنّقاً كل 256 صفاً فلا كلفة على الحلقة.
    onProgress: (rowsRead: Int) -> Unit = {}
): MediaStoreScanOutcome {
    var cumulativeRowsRead = 0
    val items = mutableListOf<MediaItemData>()
    val resolver = context.contentResolver

    // 101: الإسقاطان بحارس SDK — RELATIVE_PATH من
    // API 29 فقط، وقبلها المجلد من DATA.
    val audioColumns = audioScanColumns(Build.VERSION.SDK_INT)
    val videoColumns = videoScanColumns(Build.VERSION.SDK_INT)

    /**
     * يستعلم نوعاً واحداً ويعيد صفوفه (مقتصرة على الحدّ لكل نوع) مع
     * عدد الصفوف التي قرأها المؤشر أصلاً (totalRead) — العدد
     * الكامل بلا اقتصار. إصلاح hotfix3 (CI run #78): الحدّ كان
     * يوقف الحلقة فيقتصِر rawScannedTotal نفسه على 10,000 لكل
     * نوع، فيعرض سطر النتيجة 10,003 لمكتبة فيها 10,005 ملفات صوت
     * بدل 10,008؛ فالحدّ يقيّد العناصر المجمّعة لا العدّاد الخام.
     */
    fun queryOne(
        uri: android.net.Uri,
        columns: Array<String>,
        mediaType: MediaType,
        selection: String? = null,
        selectionArgs: Array<String>? = null
    ): Triple<List<MediaStoreRow>, Int, Boolean> {
        val rows = mutableListOf<MediaStoreRow>()
        var totalRead = 0
        var queryOk = false
        try {
            resolver.query(
                uri,
                columns,
                selection,
                selectionArgs,
                MediaStore.MediaColumns.TITLE + " COLLATE NOCASE ASC"
            )?.use { cursor ->
                queryOk = true
                val idCol = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                val nameCol = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val titleCol = cursor.getColumnIndex(MediaStore.MediaColumns.TITLE)
                val artistCol = cursor.getColumnIndex(MediaStore.MediaColumns.ARTIST)
                val albumCol = cursor.getColumnIndex(MediaStore.MediaColumns.ALBUM)
                val durCol = cursor.getColumnIndex(MediaStore.MediaColumns.DURATION)
                val sizeCol = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val addedCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_ADDED)
                val dataCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                val mimeCol = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
                val musicCol = cursor.getColumnIndex(MediaStore.Audio.Media.IS_MUSIC)
                val albumIdCol = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM_ID)
                // v1.0.20 (557): عمود TRACK بحارس — إن غاب
                // (فيديو، أو مزود قديم) يبقى 0 فلا رقم مقطع.
                val trackCol = cursor.getColumnIndex(MediaStore.Audio.Media.TRACK)
                // v1.0.18 (527): عمود RELATIVE_PATH بحارس —
                // إن غاب (مزود قديم) يبقى null فلا يطابق مجلداً.
                // 101: قبل API 29 لا يُسقَط العمود أصلاً
                // ولا يُبحَث عنه — المجلد يُشتقّ من DATA.
                val relativePathCol =
                    if (Build.VERSION.SDK_INT >= 29) {
                        cursor.getColumnIndex(
                            MediaStore.MediaColumns.RELATIVE_PATH
                        )
                    } else {
                        -1
                    }
                while (cursor.moveToNext()) {
                    totalRead++
                    cumulativeRowsRead++
                    if (cumulativeRowsRead % 256 == 0) {
                        onProgress(cumulativeRowsRead)
                    }
                    if (rows.size >= MAX_MEDIASTORE_SCAN_ITEMS_PER_KIND) continue
                    if (idCol < 0) continue
                    val id = cursor.getLong(idCol)
                    val dataPath =
                        if (dataCol >= 0) cursor.getString(dataCol)
                        else null
                    rows.add(
                        MediaStoreRow(
                            mediaId = id,
                            displayName = if (nameCol >= 0) cursor.getString(nameCol).orEmpty() else "",
                            title = if (titleCol >= 0) cursor.getString(titleCol) else null,
                            artist = if (artistCol >= 0) cursor.getString(artistCol) else null,
                            album = if (albumCol >= 0) cursor.getString(albumCol) else null,
                            durationMs = if (durCol >= 0) cursor.getLong(durCol) else 0L,
                            sizeBytes = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L,
                            dateAddedSecs = if (addedCol >= 0) cursor.getLong(addedCol) else 0L,
                            dataPath = dataPath,
                            mimeType = if (mimeCol >= 0) cursor.getString(mimeCol).orEmpty() else "",
                            mediaType = mediaType,
                            // R2: يقرأ عمود IS_MUSIC فعلاً بحارس — إن غاب العمود
                            // (فيديو، أو مزوّد قديم) يبقى الافتراضي true فلا
                            // يُسقَط شيء؛ وبهذا تصير filterMusicRows شبكة
                            // أمان حقيقية لا ادّعاءً.
                            isMusic = if (musicCol >= 0) cursor.getLong(musicCol) != 0L else true,
                            // v1.0.15 (P2 الشريحة 1): ALBUM_ID بحارس —
                            // إن غاب العمود (فيديو) أو كان 0/سالباً فلا
                            // ألبوم، فيبقى null وينطبق احتياط الأيقونة.
                            albumId = if (albumIdCol >= 0) cursor.getLong(albumIdCol).takeIf { it > 0L } else null,
                            // v1.0.20 (557): TRACK بحارس — إن غاب
                            // العمود (فيديو) أو كان 0/سالباً فلا
                            // رقم، فيبقى 0 ويفكّه toMediaItem إلى
                            // (قرص 0، مقطع 0) — مجهول لا مخترَع.
                            track = if (trackCol >= 0) cursor.getInt(trackCol).coerceAtLeast(0) else 0,
                            // v1.0.18 (527): RELATIVE_PATH بحارس.
                            // 101: غيابه (قبل API 29) لا يعني
                            // بلا مجلد — يُشتقّ من DATA فيعمل
                            // الاستبعاد وشجرة المجلدات هناك.
                            relativePath = scanRowRelativeFolder(
                                relativePath = if (relativePathCol >= 0) {
                                    cursor.getString(relativePathCol)
                                } else {
                                    null
                                },
                                dataPath = dataPath
                            )
                        )
                    )
                }
            }
        } catch (_: Exception) {
            // استعلام واحد فاشل لا يُسقط المسح كله، لكنه
            // ليس مصدراً لحذف المفقود (queryOk=false).
            queryOk = false
        }
        return Triple(rows, totalRead, queryOk)
    }

    val (audioRowsRaw, audioTotalRead, audioQueryOk) = if (includeAudio) {
        queryOne(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            audioColumns,
            MediaType.AUDIO,
            selection = AUDIO_MUSIC_ONLY_SELECTION
        )
    } else {
        Triple(emptyList<MediaStoreRow>(), 0, false)
    }
    val (videoRowsRaw, videoTotalRead, videoQueryOk) = if (includeVideo) {
        queryOne(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            videoColumns,
            MediaType.VIDEO
        )
    } else {
        Triple(emptyList<MediaStoreRow>(), 0, false)
    }
    // الصفوف المقروءة أصلاً قبل أي فلتر (§7b) — ما يعرضه سطر النتيجة.
    // العدد الكامل من queryOne لا حجم القائمة المقتصرة: الحدّ لكل
    // نوع يقيّد العناصر المجمّعة فقط (انظر queryOne).
    val rawScannedTotal = audioTotalRead + videoTotalRead
    // فلتر الموسيقى ثم إسقاط الصفوف البالية (F8: فقط عندما يكون
    // الحذف قابلاً للإثبات — الأب قابل للسرد والملف غير موجود)،
    // ثم إسقاط الصفوف المستبعَدة (v1.0.18، 527 — على
    // RELATIVE_PATH لا DATA)، قبل التحويل إلى عناصر.
    val fileExists: (String) -> Boolean = { path -> java.io.File(path).exists() }
    // F1: سرد الأب مكلف (File.list()‎ يسرد المجلد كاملاً) — يُخزَّن
    // مؤقتاً لكل أب مميّز (انظر memoizedParentListable)، فلا يُسرَد
    // المجلد نفسه مرة لكل صف.
    val parentListable = memoizedParentListable { parent -> java.io.File(parent).list() != null }
    val audioRowsFiltered = dropStaleRows(filterMusicRows(audioRowsRaw), fileExists, parentListable)
    val videoRowsFiltered = dropStaleRows(videoRowsRaw, fileExists, parentListable)
    val (audioRows, audioExcludedIds) = filterExcludedRows(audioRowsFiltered, exclusions)
    val (videoRows, videoExcludedIds) = filterExcludedRows(videoRowsFiltered, exclusions)
    val excludedItemIds = audioExcludedIds + videoExcludedIds
    val scannedTotal = audioRows.size + videoRows.size
    val dataPaths = (audioRows + videoRows)
        .mapNotNull { row ->
            row.dataPath?.trim()?.takeIf { it.isNotBlank() }
                ?.let { contentUriFor(row.mediaType, row.mediaId) to it }
        }
        .toMap()
    (audioRows + videoRows).forEach { items.add(it.toMediaItem()) }
    return MediaStoreScanOutcome(
        items = items,
        scannedTotal = scannedTotal,
        rawScannedTotal = rawScannedTotal,
        dataPaths = dataPaths,
        excludedItemIds = excludedItemIds,
        audioQueryOk = audioQueryOk,
        videoQueryOk = videoQueryOk,
        audioTruncated = audioTotalRead > MAX_MEDIASTORE_SCAN_ITEMS_PER_KIND,
        videoTruncated = videoTotalRead > MAX_MEDIASTORE_SCAN_ITEMS_PER_KIND,
        audioOmittedByLimit =
            (audioTotalRead - MAX_MEDIASTORE_SCAN_ITEMS_PER_KIND)
                .coerceAtLeast(0),
        videoOmittedByLimit =
            (videoTotalRead - MAX_MEDIASTORE_SCAN_ITEMS_PER_KIND)
                .coerceAtLeast(0)
    )
}

/**
 * v1.0.20 (L1) — رابط MediaStore لملف بمساره المطلق:
 * استعلام عمود DATA (`DATA = ?`)، صوتاً ثم فيديو،
 * ويعيد رابط المحتوى ([contentUriFor]) أو null إن لم
 * يُعثر عليه. الغرض: ملف ممسوح أصلاً (رابط
 * `content://media/...`) يعاد استيراده عبر منتقي
 * الملفات برابط SAF — رابط SAF لا يطابق رابط المسح،
 * فهذا الاستعلام يربطهما قبل بحث إعادة الاستيراد
 * ([findSingleFileReimportTarget]).
 *
 * حدّ صادق: عمود DATA مقيّد منذ API 29 وقد يعيد
 * الاستعلام لا شيء على أجهزة حديثة — عندها يعيد null
 * ويبقى سلوك F1 القديم (لا تدهور). يحتاج اختبار هاتف
 * عليّ لإثباته على جهازه.
 */
fun findMediaStoreUriForPath(context: Context, filePath: String): String? {
    val path = filePath.trim()
    if (path.isBlank()) return null
    val resolver = context.contentResolver
    val projection = arrayOf(MediaStore.MediaColumns._ID)
    val selection = "${MediaStore.MediaColumns.DATA} = ?"
    val args = arrayOf(path)
    for ((collection, mediaType) in listOf(
        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI to MediaType.AUDIO,
        MediaStore.Video.Media.EXTERNAL_CONTENT_URI to MediaType.VIDEO
    )) {
        try {
            resolver.query(collection, projection, selection, args, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val col = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                    if (col >= 0) {
                        return contentUriFor(mediaType, cursor.getLong(col))
                    }
                }
            }
        } catch (_: Exception) {
            // استعلام واحد فاشل لا يُسقط المحاولة الأخرى.
        }
    }
    return null
}

/**
 * v1.0.20 (NB-2) — معرّفات MediaStore لكل عناصر مجلد
 * بمساره النسبي (المجلد نفسه ومجلداته الفرعية):
 * استعلام RELATIVE_PATH (مساواة أو بادئة `LIKE`)،
 * صوتاً ثم فيديو. المسار يُطبَّع إلى صيغة MediaStore
 * (`Music/Rock/` — بشرطة أخيرة)؛ محارف البدل `%` و `_`
 * في اسم المجلد نفسه تُهرَّب. فارغ → قائمة فارغة بلا
 * استعلام. يُستخدَم لإزالة عناصر المجلد المستبعَد من
 * المكتبة فوراً ([MediaPlayerViewModel.excludeFolder])
 * — بما فيها عناصر المسح التي لا مسار ملف لها.
 */
fun findMediaStoreItemIdsForRelativePath(context: Context, relativePath: String): List<Long> {
    val normalized = relativePath.trim().replace('\\', '/').trim('/').takeIf { it.isNotBlank() }
        ?: return emptyList()
    val folder = "$normalized/"
    val likeArg = folder.replace("%", "\\%").replace("_", "\\_") + "%"
    val resolver = context.contentResolver
    val projection = arrayOf(MediaStore.MediaColumns._ID)
    val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} = ? OR " +
        "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? ESCAPE '\\'"
    val selectionArgs = arrayOf(folder, likeArg)
    val ids = mutableListOf<Long>()
    for (collection in listOf(
        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
        MediaStore.Video.Media.EXTERNAL_CONTENT_URI
    )) {
        try {
            resolver.query(collection, projection, selection, selectionArgs, null)?.use { cursor ->
                val col = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                if (col < 0) return@use
                while (cursor.moveToNext()) {
                    ids.add(cursor.getLong(col))
                }
            }
        } catch (_: Exception) {
            // استعلام واحد فاشل لا يُسقط الآخر.
        }
    }
    return ids
}

/**
 * الجولة 22 (حزمة C) — وسوم أصلية مقروءة الآن من
 * مصدرها لـ«إعادة للوسوم الأصلية»: [item] حقول عرضه
 * هي الأصل، و[complete] false إن بقي حقل محرَّر
 * يدوياً أصله غير معروف (وصف فيديو محرَّر — لا وصف
 * في وسوم ملف — أو عنوان محرَّر وملفه بلا وسم عنوان)
 * فيُقال في النتيجة بدل ادّعاء إعادة كاملة.
 */
data class OriginalLibraryTags(
    val item: MediaItemData,
    val complete: Boolean
)

/**
 * يقرأ الوسوم الأصلية لعناصر محرَّرة يدوياً من
 * مصدرها، بمفتاح النوع+المعرّف:
 * - عنصر مسح (`mediastore_<نوع>_<id>` ونوعه مطابق):
 *   استعلام موجَّه بمعرّفاته (دفعات 400 تحت حدّ
 *   متغيرات SQLite) وتحويل الصف نفسه الذي يبنيه
 *   المسح ([MediaStoreRow.toMediaItem]) — فالعودة
 *   لوسوم المسح حرفياً، بلا فلتر IS_MUSIC: العنصر
 *   في المكتبة أصلاً ولو تغيّر تصنيفه.
 * - عنصر محلي آخر (استيراد/تنزيل): وسوم ملفه عبر
 *   [extractImportMetadata] — غياب وسم الفنان/الألبوم
 *   أصله فارغ كما بناه الاستيراد.
 * - بث/رابط بعيد أو ملف غاب أو استعلام فشل: لا
 *   مدخل له في النتيجة — المتصل يمسح اليدوي وحده
 *   ويقول إن الأصل لم يُعثر عليه.
 * يُستدعى خارج الخيط الرئيسي (استعلام وفتح ملفات).
 */
fun fetchOriginalLibraryTags(
    context: Context,
    items: List<MediaItemData>,
    onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
): Map<LibraryItemKey, OriginalLibraryTags> {
    val result = mutableMapOf<LibraryItemKey, OriginalLibraryTags>()
    val scanItems = mutableListOf<Pair<MediaItemData, Long>>()
    val localItems = mutableListOf<MediaItemData>()
    for (item in items) {
        if (!hasManualTags(item)) continue
        val scanId = parseMediaStoreItemId(item)
        when {
            scanId != null -> scanItems.add(item to scanId)
            item.mediaUri.startsWith("content://") ||
                item.mediaUri.startsWith("file://") ||
                item.mediaUri.startsWith("/") -> localItems.add(item)
            else -> Unit
        }
    }
    val total = scanItems.size + localItems.size
    var done = 0
    // استعلام موجَّه لكل نوع على حدة — فصل النوعين:
    // معرّف صوت لا يُستعلَم في مجموعة الفيديو أبداً.
    for (mediaType in listOf(MediaType.AUDIO, MediaType.VIDEO)) {
        val typed = scanItems.filter { it.first.mediaType == mediaType }
        if (typed.isEmpty()) continue
        val collection = if (mediaType == MediaType.VIDEO) {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }
        val byScanId = typed.associateBy { it.second }
        for (chunk in typed.chunked(400)) {
            val placeholders = chunk.joinToString(",") { "?" }
            try {
                context.contentResolver.query(
                    collection,
                    arrayOf(
                        MediaStore.MediaColumns._ID,
                        MediaStore.MediaColumns.TITLE,
                        MediaStore.MediaColumns.ARTIST,
                        MediaStore.MediaColumns.ALBUM,
                        MediaStore.MediaColumns.DISPLAY_NAME
                    ),
                    "${MediaStore.MediaColumns._ID} IN ($placeholders)",
                    chunk.map { it.second.toString() }.toTypedArray(),
                    null
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndex(
                        MediaStore.MediaColumns._ID
                    )
                    val titleCol = cursor.getColumnIndex(
                        MediaStore.MediaColumns.TITLE
                    )
                    val artistCol = cursor.getColumnIndex(
                        MediaStore.MediaColumns.ARTIST
                    )
                    val albumCol = cursor.getColumnIndex(
                        MediaStore.MediaColumns.ALBUM
                    )
                    val nameCol = cursor.getColumnIndex(
                        MediaStore.MediaColumns.DISPLAY_NAME
                    )
                    while (cursor.moveToNext()) {
                        if (idCol < 0) continue
                        val scanId = cursor.getLong(idCol)
                        val item = byScanId[scanId]?.first ?: continue
                        val fresh = MediaStoreRow(
                            mediaId = scanId,
                            displayName = if (nameCol >= 0) {
                                cursor.getString(nameCol).orEmpty()
                            } else {
                                ""
                            },
                            title = if (titleCol >= 0) {
                                cursor.getString(titleCol)
                            } else {
                                null
                            },
                            artist = if (artistCol >= 0) {
                                cursor.getString(artistCol)
                            } else {
                                null
                            },
                            album = if (albumCol >= 0) {
                                cursor.getString(albumCol)
                            } else {
                                null
                            },
                            durationMs = 0L,
                            sizeBytes = 0L,
                            dateAddedSecs = 0L,
                            dataPath = null,
                            mimeType = "",
                            mediaType = mediaType
                        ).toMediaItem()
                        result[item.libraryKey()] =
                            OriginalLibraryTags(fresh, complete = true)
                    }
                }
            } catch (_: Exception) {
                // دفعة فاشلة (إذن سُحب مثلاً) لا تُسقط
                // الباقي — عناصرها بلا أصل في النتيجة.
            }
            done += chunk.size
            onProgress(done, total)
        }
    }
    for (item in localItems) {
        val metadata = try {
            extractImportMetadata(
                context, android.net.Uri.parse(item.mediaUri),
                includeEmbeddedPicture = false
            )
        } catch (_: Exception) {
            null
        }
        if (metadata != null) {
            val metaTitle = metadata.title?.trim()
                ?.takeIf { it.isNotBlank() }
            val isVideo = item.mediaType == MediaType.VIDEO
            val artist = if (isVideo) {
                ""
            } else {
                metadata.artist?.trim().orEmpty()
            }
            val album = if (isVideo) {
                ""
            } else {
                metadata.album?.trim().orEmpty()
            }
            // وصف فيديو محرَّر لا أصل له في وسوم ملف،
            // وعنوان محرَّر وملف بلا وسم عنوان أصله
            // مجهول — إعادة ناقصة تُقال ولا تُدَّعى.
            val complete =
                !(isVideo && item.manualDescription != null) &&
                    !(item.manualTitle != null && metaTitle == null)
            val fresh = item.copy(
                title = metaTitle ?: item.title,
                artist = artist,
                album = album,
                artistOrDesc = if (isVideo) {
                    item.artistOrDesc
                } else {
                    formatArtistAlbumDesc(
                        artist, album, isVideo = false
                    )
                }
            )
            result[item.libraryKey()] =
                OriginalLibraryTags(fresh, complete)
        }
        done++
        onProgress(done, total)
    }
    return result
}

/**
 * معرّف MediaStore الرقمي لعنصر مسح، أو null لغيره
 * أو لنوع لا يطابق بادئة معرّفه (فصل النوعين: عنصر
 * فيديو بمعرّف `mediastore_audio_…` تالف لا يُستعلَم
 * في الصوت).
 */
internal fun parseMediaStoreItemId(item: MediaItemData): Long? {
    val kind = if (item.mediaType == MediaType.VIDEO) {
        "video"
    } else {
        "audio"
    }
    val prefix = "mediastore_${kind}_"
    if (!item.id.startsWith(prefix)) return null
    return item.id.removePrefix(prefix).toLongOrNull()
        ?.takeIf { it > 0L }
}
