package com.example.media

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri

/**
 * بيانات وصفية مقروءة من ملف وسائط عند الاستيراد (البند 83) — كلها
 * قابلة للغياب: ملف بلا وسوم يعيد nulls، فيقع الاستيراد على اسم
 * الملف والاحتياطات القديمة.
 *
 * v1.0.16 (P2 الشريحة 2): `embeddedPicture` بايتات صورة الغلاف
 * المضمّنة في الملف نفسه (غلاف MP3 مثلاً). مصفوفة بايتات في
 * data class تكسر مساواة القيم افتراضياً (مقارنة مرجعية)،
 * فـ equals/hashCode أدناه يقارنان بالمحتوى لا بالمرجع.
 */
data class ImportMetadata(
    val title: String?,
    val artist: String?,
    val album: String?,
    val durationMs: Long?,
    val embeddedPicture: ByteArray? = null,
    /**
     * v1.0.20 (557) — رقم المقطع في ألبومه (من
     * `METADATA_KEY_CD_TRACK_NUMBER`)؛ null = الوسم غائب
     * (فيصير 0 = غير معروف عند بناء العنصر). قد يأتي
     * «3/12» فيُحلَّل إلى 3 (انظر [parseTrackNumber]).
     */
    val trackNumber: Int? = null,
    /**
     * v1.0.20 (557) — رقم القرص (من
     * `METADATA_KEY_DISC_NUMBER`)؛ null = الوسم غائب
     * (فيصير 0 = غير معروف، لا 1 — انظر
     * `MediaItemData.discNumber`).
     */
    val discNumber: Int? = null
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ImportMetadata) return false
        return title == other.title &&
            artist == other.artist &&
            album == other.album &&
            durationMs == other.durationMs &&
            trackNumber == other.trackNumber &&
            discNumber == other.discNumber &&
            (embeddedPicture contentEquals other.embeddedPicture)
    }

    override fun hashCode(): Int {
        var result = title.hashCode()
        result = 31 * result + artist.hashCode()
        result = 31 * result + album.hashCode()
        result = 31 * result + durationMs.hashCode()
        result = 31 * result + trackNumber.hashCode()
        result = 31 * result + discNumber.hashCode()
        result = 31 * result + (embeddedPicture?.contentHashCode() ?: 0)
        return result
    }
}

/**
 * v1.0.20 (557) — يحلّل رقم مقطع من وسم نصي: «3» → 3،
 * و«3/12» (مقطع 3 من 12) → 3؛ فارغ أو غير رقمي أو ≤ 0
 * → 0 = غير معروف. لا يرمي استثناءً أبداً.
 */
fun parseTrackNumber(raw: String?): Int =
    raw?.substringBefore("/")?.trim()?.toIntOrNull()?.takeIf { it > 0 } ?: 0

/**
 * v1.0.20 (557) — يحلّل رقم قرص من وسم نصي: «2» → 2،
 * و«2/3» (قرص 2 من 3) → 2؛ فارغ أو غير رقمي أو ≤ 0
 * → 0 = غير معروف (لا 1 — انظر `MediaItemData.discNumber`).
 */
fun parseDiscNumber(raw: String?): Int =
    raw?.substringBefore("/")?.trim()?.toIntOrNull()?.takeIf { it > 0 } ?: 0

/**
 * v1.0.16 (P2 الشريحة 2) — قاعدة «لا شيء إطلاقاً» كدرز نقي
 * قابل للاختبار: البيانات null فقط عندما تكون الوسوم الأربعة
 * والصورة المضمّنة كلها null؛ ملف بلا وسوم لكن بصورة مضمّنة
 * يحافظ على صورته بدل فقدانها.
 * v1.0.20 (557): رقم المقطع/القرص وحده معلومة أيضاً —
 * ملف بلا عنوان لكن برقم مقطع لا يُسقَط.
 */
/**
 * البند 859 — سقف بايتات الصورة المضمّنة كالغلاف المجاور
 * (20MB): وسم APIC ضخم يُتجاهل كأنه بلا غلاف بدل أن
 * يبتلع الذاكرة وينهار به الاستيراد/المسح.
 */
const val MAX_EMBEDDED_PICTURE_BYTES: Int = 20 * 1024 * 1024

/** الصورة إن لم تتجاوز السقف، وإلا null — درز نقي. */
fun cappedEmbeddedPicture(bytes: ByteArray?): ByteArray? =
    bytes?.takeIf { it.size <= MAX_EMBEDDED_PICTURE_BYTES }

/**
 * نسخة بالصورة مقيّدة بالسقف وبقية الوسوم كما هي —
 * تجاوز السقف يفقد الغلاف وحده لا العنوان/الفنان/المدة.
 */
fun withCappedEmbeddedPicture(metadata: ImportMetadata): ImportMetadata =
    if (metadata.embeddedPicture == null ||
        metadata.embeddedPicture.size <= MAX_EMBEDDED_PICTURE_BYTES
    ) {
        metadata
    } else {
        metadata.copy(embeddedPicture = null)
    }

fun importMetadataOrNull(metadata: ImportMetadata): ImportMetadata? =
    if (metadata.title == null && metadata.artist == null &&
        metadata.album == null && metadata.durationMs == null &&
        metadata.trackNumber == null && metadata.discNumber == null &&
        metadata.embeddedPicture == null
    ) {
        null
    } else {
        metadata
    }

/**
 * يقرأ البيانات الوصفية (العنوان، الفنّان، الألبوم، المدة،
 * والصورة المضمّنة v1.0.16) من ملف عبر [MediaMetadataRetriever].
 * أي استثناء — رابط غير صالح، ملف تالف، صيغة لا يفهمها النظام —
 * يعيد null، فيستخدم المتصل الاحتياطات (اسم الملف،
 * «صوت/فيديو من الجهاز»، مدة 0).
 *
 * v1.0.20 (557): يقرأ أيضاً رقم المقطع والقرص
 * (`METADATA_KEY_CD_TRACK_NUMBER` / `METADATA_KEY_DISC_NUMBER`)
 * — نص «3/12» يُحلَّل إلى 3؛ غياب الوسم يبقي null فيصير
 * 0 = غير معروف عند بناء العنصر.
 *
 * يجب أن يُستدعى خارج الخيط الرئيسي: الاستخراج يفتح الملف وقد
 * يقرأ رأسه من التخزين؛ مواقع الاستدعاء الثلاثة في
 * MediaPlayerViewModel تعمل على Dispatchers.IO (أو تنقل الاستخراج
 * إليه داخل importLocalMedia).
 */
fun extractImportMetadata(
    context: Context,
    uri: Uri,
    // كراش LMK: الصورة المضمّنة أكبر تخصيص في
    // الاستخراج وكانت تُقرأ حتى حيث تُرمى فوراً
    // (مدة حالات واتساب ×4 متزامنة، الوسوم
    // الأصلية). تُقرأ فقط حيث تُكتب غلافاً فعلاً.
    includeEmbeddedPicture: Boolean = false
): ImportMetadata? {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, uri)
        val metadata = ImportMetadata(
            title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE),
            artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST),
            album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM),
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull(),
            // v1.0.16 (P2 الشريحة 2): صورة الغلاف المضمّنة —
            // تُكتب في ذاكرة الغلاف عند الاستيراد (ArtworkCache).
            embeddedPicture = if (includeEmbeddedPicture) {
                try {
                    retriever.embeddedPicture?.takeIf {
                        artworkSourceBytesAcceptable(it.size.toLong())
                    }
                } catch (_: OutOfMemoryError) {
                    null
                }
            } else {
                null
            },
            // v1.0.20 (557): رقم المقطع والقرص من الوسوم.
            trackNumber = parseTrackNumber(
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)
            ).takeIf { it > 0 },
            discNumber = parseDiscNumber(
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER)
            ).takeIf { it > 0 }
        )
        // لا شيء إطلاقاً (رابط غير صالح، أو ملف بلا أي بيانات
        // ولا صورة مضمّنة) → null، فيستخدم المتصل الاحتياطات
        // نفسها كما في حالة الاستثناء.
        importMetadataOrNull(withCappedEmbeddedPicture(metadata))
    } catch (_: OutOfMemoryError) {
        null
    } catch (_: Exception) {
        null
    } finally {
        runCatching { retriever.release() }
    }
}

/**
 * يطبّق البيانات الوصفية على عنصر مستورد: العنوان من الوسوم إن وُجد
 * وإلا اسم الملف، والوصف بالقاعدة المشتركة [formatArtistAlbumDesc]،
 * والمدة من الوسوم إن وُجدت وإلا 0. الغلاف لا يمرّ من هنا — الصورة
 * المضمّنة يكتبها المتصل في ذاكرة الغلاف (ArtworkCache) ويربط
 * رابطها بالعنصر (v1.0.16، P2 الشريحة 2).
 */
fun applyImportMetadata(
    fileName: String,
    metadata: ImportMetadata?,
    isVideo: Boolean
): Triple<String, String, Long> {
    val title = metadata?.title?.trim().takeIf { !it.isNullOrBlank() } ?: fileName
    val desc = formatArtistAlbumDesc(metadata?.artist, metadata?.album, isVideo)
    val durationMs = metadata?.durationMs?.coerceAtLeast(0L) ?: 0L
    return Triple(title, desc, durationMs)
}
