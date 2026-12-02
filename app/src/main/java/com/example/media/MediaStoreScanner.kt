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

/** هل مُنحت كل أذونات الوسائط التي يحتاجها المسح على هذا الجهاز؟ */
fun hasMediaStorePermission(context: Context): Boolean {
    return mediaStorePermissionsForSdk(Build.VERSION.SDK_INT).all { permission ->
        ContextCompat.checkSelfPermission(context, permission) ==
            PackageManager.PERMISSION_GRANTED
    }
}

/**
 * أي نوعي الوسائط ممنوح إذنه (F4 — المنح الجزئي): الأول للصوت والثاني
 * للفيديو. قبل API 33 إذن واحد واسع يمنحهما معاً أو يمنعهما معاً.
 */
fun mediaStoreGrantedKinds(context: Context): Pair<Boolean, Boolean> {
    // أسماء الأذونات نصوص حرفية على نمط mediaStorePermissionsForSdk —
    // بلا استيراد android.Manifest، فيبقى الملف قابلاً للتجميع مع stubs.
    return if (Build.VERSION.SDK_INT >= 33) {
        val audioGranted = ContextCompat.checkSelfPermission(
            context, "android.permission.READ_MEDIA_AUDIO"
        ) == PackageManager.PERMISSION_GRANTED
        val videoGranted = ContextCompat.checkSelfPermission(
            context, "android.permission.READ_MEDIA_VIDEO"
        ) == PackageManager.PERMISSION_GRANTED
        audioGranted to videoGranted
    } else {
        val granted = ContextCompat.checkSelfPermission(
            context, "android.permission.READ_EXTERNAL_STORAGE"
        ) == PackageManager.PERMISSION_GRANTED
        granted to granted
    }
}

/** هل مُنح إذن وسائط واحد على الأقل (يكفي لمسح جزئي)؟ */
fun hasAnyMediaStorePermission(context: Context): Boolean {
    val (audioGranted, videoGranted) = mediaStoreGrantedKinds(context)
    return audioGranted || videoGranted
}

/** نتيجة مسح واحد: العناصر المعيّنة + عدد الصفوف التي قرأها المسح أصلاً
 *  + خريطة رابط المحتوى ← مسار DATA (لإزالة التكرار مع عناصر SAF). */
data class MediaStoreScanOutcome(
    val items: List<MediaItemData>,
    val scannedTotal: Int,
    val dataPaths: Map<String, String> = emptyMap()
)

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
 */
fun scanMediaStore(
    context: Context,
    includeAudio: Boolean = true,
    includeVideo: Boolean = true
): MediaStoreScanOutcome {
    val items = mutableListOf<MediaItemData>()
    var scannedTotal = 0
    val resolver = context.contentResolver

    val audioColumns = arrayOf(
        MediaStore.Audio.Media._ID,
        MediaStore.Audio.Media.DISPLAY_NAME,
        MediaStore.Audio.Media.TITLE,
        MediaStore.Audio.Media.ARTIST,
        MediaStore.Audio.Media.ALBUM,
        MediaStore.Audio.Media.DURATION,
        MediaStore.Audio.Media.SIZE,
        MediaStore.Audio.Media.DATE_ADDED,
        MediaStore.Audio.Media.DATA,
        MediaStore.Audio.Media.MIME_TYPE,
        MediaStore.Audio.Media.IS_MUSIC
    )
    val videoColumns = arrayOf(
        MediaStore.Video.Media._ID,
        MediaStore.Video.Media.DISPLAY_NAME,
        MediaStore.Video.Media.TITLE,
        MediaStore.Video.Media.ARTIST,
        MediaStore.Video.Media.ALBUM,
        MediaStore.Video.Media.DURATION,
        MediaStore.Video.Media.SIZE,
        MediaStore.Video.Media.DATE_ADDED,
        MediaStore.Video.Media.DATA,
        MediaStore.Video.Media.MIME_TYPE
    )

    fun queryOne(
        uri: android.net.Uri,
        columns: Array<String>,
        mediaType: MediaType,
        selection: String? = null,
        selectionArgs: Array<String>? = null
    ): List<MediaStoreRow> {
        val rows = mutableListOf<MediaStoreRow>()
        try {
            resolver.query(
                uri,
                columns,
                selection,
                selectionArgs,
                MediaStore.Audio.Media.TITLE + " COLLATE NOCASE ASC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndex(MediaStore.Audio.Media._ID)
                val nameCol = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                val titleCol = cursor.getColumnIndex(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM)
                val durCol = cursor.getColumnIndex(MediaStore.Audio.Media.DURATION)
                val sizeCol = cursor.getColumnIndex(MediaStore.Audio.Media.SIZE)
                val addedCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATE_ADDED)
                val dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
                val mimeCol = cursor.getColumnIndex(MediaStore.Audio.Media.MIME_TYPE)
                val musicCol = cursor.getColumnIndex(MediaStore.Audio.Media.IS_MUSIC)
                while (cursor.moveToNext() && rows.size < MAX_MEDIASTORE_SCAN_ITEMS) {
                    if (idCol < 0) continue
                    val id = cursor.getLong(idCol)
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
                            dataPath = if (dataCol >= 0) cursor.getString(dataCol) else null,
                            mimeType = if (mimeCol >= 0) cursor.getString(mimeCol).orEmpty() else "",
                            mediaType = mediaType,
                            // R2: يقرأ عمود IS_MUSIC فعلاً بحارس — إن غاب العمود
                            // (فيديو، أو مزوّد قديم) يبقى الافتراضي true فلا
                            // يُسقَط شيء؛ وبهذا تصير filterMusicRows شبكة
                            // أمان حقيقية لا ادّعاءً.
                            isMusic = if (musicCol >= 0) cursor.getLong(musicCol) != 0L else true
                        )
                    )
                }
            }
        } catch (_: Exception) {
            // استعلام واحد فاشل لا يُسقط المسح كله.
        }
        return rows
    }

    val audioRows = if (includeAudio) {
        filterMusicRows(
            queryOne(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                audioColumns,
                MediaType.AUDIO,
                selection = AUDIO_MUSIC_ONLY_SELECTION
            )
        )
    } else {
        emptyList()
    }
    val videoRows = if (includeVideo) {
        queryOne(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            videoColumns,
            MediaType.VIDEO
        )
    } else {
        emptyList()
    }
    scannedTotal = audioRows.size + videoRows.size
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
        dataPaths = dataPaths
    )
}
