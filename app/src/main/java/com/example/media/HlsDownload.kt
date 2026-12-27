package com.example.media

import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * تنزيل HLS (دعم جميع المنصات 2026-12-12): ديلي موشن
 * وساوند كلاود يعطيان بث HLS فقط. القائمة تُقرأ،
 * والمقاطع (مع خريطة التهيئة fMP4 إن وُجدت) تُنزَّل
 * بالترتيب وتُلصَق في ملف واحد — fMP4 وTS كلاهما
 * قابل للتشغيل ملصوقاً. المشفَّر (EXT-X-KEY) يُرفَض
 * بصدق: لا فكّ تشفير DRM هنا.
 *
 * الجولة 14 (تدقيق P1) أغلقت ثغرات القائمة:
 * - الكشف لم يعد باللاحقة وحدها: نوع MIME
 *   (`application/vnd.apple.mpegurl` وأخوه) ومحتوى
 *   `#EXTM3U` نفسه يكشفان قائمة موقّعة بلا لاحقة —
 *   كانت تُنزَّل نصاً باسم mp4.
 * - اختيار الدرجة يحترم جودة المستخدم
 *   ([selectHlsVariant]) ولا يأخذ الأعلى دائماً؛ بلا
 *   اختيار صريح سقف 720p حفظاً لبياناته.
 * - `EXT-X-BYTERANGE` يُنزَّل بنطاقه فعلاً (كان المقطع
 *   النطاقي يُنزَّل كاملاً مكرراً)، وغياب
 *   `EXT-X-ENDLIST` بثٌّ مباشر يُرفَض بصدق بدل إعلان
 *   اكتمال كاذب، ومسار صوت منفصل (`EXT-X-MEDIA`)
 *   ترتبط به الدرجة يُرفَض بصدق بدل فيديو صامت.
 *
 * التحليل خالص للاختبار؛ التنزيل في DownloadWorker.
 */

data class HlsVariant(
    val url: String,
    val height: Int,
    val bandwidth: Long,
    /** مجموعة الصوت المرتبطة (`AUDIO="…"`)؛ null = صوت مضمّن. */
    val audioGroup: String? = null
)

/** مقطع واحد: رابط ونطاق بايتات اختياري (EXT-X-BYTERANGE). */
data class HlsSegment(
    val url: String,
    /** طول النطاق؛ -1 = المقطع كاملاً. */
    val byteRangeLength: Long = -1L,
    /** بداية النطاق؛ -1 = تابع لنهاية النطاق السابق. */
    val byteRangeOffset: Long = -1L
)

data class HlsPlaylist(
    val variants: List<HlsVariant>,
    val initSegmentUrl: String?,
    val segments: List<HlsSegment>,
    val encrypted: Boolean,
    /** هل تحمل القائمة EXT-X-ENDLIST؟ غيابه = بث مباشر. */
    val hasEndList: Boolean = false,
    /** مجموعات صوت منفصلة لها رابطها (`EXT-X-MEDIA`). */
    val separateAudioGroups: Set<String> = emptySet(),
    /**
     * مقطع التهيئة بنطاق بايتاته إن حملته الخريطة
     * (`EXT-X-MAP:BYTERANGE`) — الجولة 34: النطاق
     * كان يُهمل فيُنزَّل ملف fMP4 الأحادي كاملاً
     * أولاً ثم تُلصق نطاقات مقاطعه مكررة فيخرج
     * ملف فاسد مضخّم يُعلن مكتملاً.
     */
    val initSegment: HlsSegment? =
        initSegmentUrl?.let { HlsSegment(it) },
    /** نطاق خريطة حاضر لكنه فاسد الصيغة: رفض صادق. */
    val initRangeMalformed: Boolean = false
) {
    /** روابط المقاطع وحدها (توافق/هوية القائمة). */
    val segmentUrls: List<String> get() = segments.map { it.url }
}

/** ردّ HTTP غير ناجح عند جلب قائمة HLS، بكوده. */
internal class HlsPlaylistHttpException(val code: Int) :
    java.io.IOException("HTTP $code")

/**
 * البند 502 — جلب قائمة HLS مع رابطها النهائي بعد إعادة
 * التوجيه: الروابط النسبية (درجات/مقاطع/خريطة تهيئة)
 * تُحلّ ضد الرابط النهائي لا الأصلي، فقائمة مختصرة
 * تُوجَّه لمجلد CDN آخر لا تُنزّل مقاطعها من المسار
 * القديم. يعيد (النص، الرابط النهائي).
 */
internal fun fetchHlsPlaylistText(
    client: OkHttpClient,
    target: String,
    headers: Map<String, String>
): Pair<String, String> {
    val builder = Request.Builder().url(target)
    for ((name, value) in headers) builder.header(name, value)
    val response = client.newCall(builder.get().build()).execute()
    response.use { resp ->
        if (!resp.isSuccessful) {
            throw HlsPlaylistHttpException(resp.code)
        }
        val stream = resp.body?.byteStream()
            ?: throw IllegalStateException("لا توجد بيانات في الاستجابة")
        val text = String(
            stream.use { readCappedBytes(it, 4 * 1024 * 1024) },
            Charsets.UTF_8
        )
        return text to resp.request.url.toString()
    }
}

/** حلّ رابط نسبي ضد رابط القائمة. */
fun resolveHlsUrl(baseUrl: String, reference: String): String {
    val ref = reference.trim()
    if (ref.startsWith("http://") || ref.startsWith("https://")) return ref
    if (ref.startsWith("//")) {
        return baseUrl.substringBefore("://") + ":" + ref
    }
    val baseNoQuery = baseUrl.substringBefore('?')
    if (ref.startsWith("/")) {
        val host = baseNoQuery.substringAfter("://").substringBefore('/')
        return baseNoQuery.substringBefore("://") + "://" + host + ref
    }
    val directory = baseNoQuery.substringBeforeLast('/', baseNoQuery)
    return "$directory/$ref"
}

private fun hlsAttribute(line: String, name: String): String? =
    Regex("""${Regex.escape(name)}="([^"]+)"""").find(line)?.groupValues?.getOrNull(1)

/** تحليل قائمة HLS (رئيسية أو وسائط) — خالص. */
fun parseHlsPlaylist(playlistUrl: String, text: String): HlsPlaylist {
    val variants = mutableListOf<HlsVariant>()
    val segments = mutableListOf<HlsSegment>()
    val audioGroups = mutableSetOf<String>()
    var initSegment: String? = null
    var initSegmentRange: HlsSegment? = null
    var initRangeMalformed = false
    var encrypted = false
    var hasEndList = false
    var pendingVariant: Triple<Int, Long, String?>? = null
    var pendingByteRange: Pair<Long, Long>? = null
    for (rawLine in text.lineSequence()) {
        val line = rawLine.trim()
        when {
            line.startsWith("#EXT-X-STREAM-INF:") -> {
                val height = Regex("""RESOLUTION=\d+x(\d+)""").find(line)
                    ?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                val bandwidth = Regex("""BANDWIDTH=(\d+)""").find(line)
                    ?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
                pendingVariant = Triple(
                    height, bandwidth, hlsAttribute(line, "AUDIO")
                )
            }
            line.startsWith("#EXT-X-MEDIA:") -> {
                // مسار صوت منفصل له رابطه: درجة ترتبط
                // بمجموعته وحدها بلا صوت — تُرفَض بصدق
                // عند الاختيار بدل تنزيل صامت.
                // TYPE قيمة تعدادية بلا اقتباس في المواصفة.
                if (line.contains("TYPE=AUDIO") &&
                    hlsAttribute(line, "URI") != null
                ) {
                    hlsAttribute(line, "GROUP-ID")?.let { audioGroups += it }
                }
            }
            line.startsWith("#EXT-X-MAP:") -> {
                val uri = hlsAttribute(line, "URI")
                if (uri != null) {
                    initSegment = resolveHlsUrl(playlistUrl, uri)
                    val range = hlsAttribute(line, "BYTERANGE")
                    if (range == null) {
                        initSegmentRange = HlsSegment(initSegment!!)
                        initRangeMalformed = false
                    } else {
                        val length = range.substringBefore('@')
                            .trim().toLongOrNull()
                        // RFC 8216: الصيغة <n>[@<o>] والإزاحة
                        // اختيارية؛ غياب @ يعني بداية الملف
                        // (التهيئة أول مقطع)، أما «720@» ففاسدة.
                        val offset = if ('@' in range) {
                            range.substringAfter('@')
                                .trim().toLongOrNull()
                        } else {
                            0L
                        }
                        if (length != null && length > 0 &&
                            offset != null && offset >= 0
                        ) {
                            initSegmentRange = HlsSegment(
                                initSegment!!, length, offset
                            )
                            initRangeMalformed = false
                        } else {
                            // نطاق فاسد: تنزيل الكامل
                            // يفسد الملف، فرفض صادق عند
                            // العامل بدل إكمال كاذب.
                            initSegmentRange = null
                            initRangeMalformed = true
                        }
                    }
                }
            }
            line.startsWith("#EXT-X-BYTERANGE:") -> {
                val value = line.removePrefix("#EXT-X-BYTERANGE:")
                val length = value.substringBefore('@').trim().toLongOrNull()
                val offset = value.substringAfter('@', "").trim()
                    .toLongOrNull() ?: -1L
                pendingByteRange = length?.takeIf { it > 0 }?.let { it to offset }
            }
            line.startsWith("#EXT-X-KEY:") -> {
                if (!line.contains("METHOD=NONE")) encrypted = true
            }
            line.startsWith("#EXT-X-ENDLIST") -> hasEndList = true
            line.isEmpty() || line.startsWith("#") -> Unit
            else -> {
                val resolved = resolveHlsUrl(playlistUrl, line)
                val variant = pendingVariant
                if (variant != null) {
                    variants.add(
                        HlsVariant(
                            resolved, variant.first, variant.second,
                            variant.third
                        )
                    )
                    pendingVariant = null
                } else {
                    val range = pendingByteRange
                    segments.add(
                        if (range != null) {
                            HlsSegment(resolved, range.first, range.second)
                        } else {
                            HlsSegment(resolved)
                        }
                    )
                    pendingByteRange = null
                }
            }
        }
    }
    return HlsPlaylist(
        variants, initSegment, segments, encrypted,
        hasEndList, audioGroups,
        initSegment = initSegmentRange,
        initRangeMalformed = initRangeMalformed
    )
}

/** هل الرابط قائمة HLS بشكلها؟ */
fun isHlsPlaylistUrl(url: String): Boolean =
    url.substringBefore('?').endsWith(".m3u8", ignoreCase = true)

/** هل نوع MIME هذا قائمة HLS؟ (رابط موقّع بلا لاحقة.) */
fun isHlsContentType(contentType: String?): Boolean {
    val mime = contentType?.substringBefore(';')?.trim()?.lowercase()
        ?: return false
    return mime == "application/vnd.apple.mpegurl" ||
        mime == "application/x-mpegurl" ||
        mime == "application/mpegurl" ||
        mime == "audio/mpegurl" ||
        mime == "audio/x-mpegurl"
}

/** هل تبدأ هذه البايتات بقائمة HLS (`#EXTM3U`)؟ */
fun looksLikeHlsPlaylist(bytes: ByteArray): Boolean {
    var i = 0
    if (bytes.size >= 3 &&
        bytes[0] == 0xEF.toByte() &&
        bytes[1] == 0xBB.toByte() &&
        bytes[2] == 0xBF.toByte()
    ) {
        i = 3
    }
    while (i < bytes.size && bytes[i].toInt().toChar() in " \t\r\n") i++
    val marker = "#EXTM3U"
    if (bytes.size - i < marker.length) return false
    return marker.indices.all { bytes[i + it] == marker[it].code.toByte() }
}

/**
 * سقف الارتفاع الافتراضي لدرجة HLS بلا اختيار صريح:
 * 720p — الأعلى دائماً كان يحرق بيانات المستخدم على
 * شبكة ضعيفة بلا أن يطلبها (تدقيق P1).
 */
const val HLS_DEFAULT_MAX_HEIGHT: Int = 720

/**
 * اختيار درجة HLS باحترام جودة المستخدم: أعلى درجة لا
 * تتجاوز الهدف، فإن لم توجد فأدنى درجة فوقه (لا قفز
 * للأعلى). هدف 0 = بلا اختيار صريح فيُطبَّق سقف
 * [HLS_DEFAULT_MAX_HEIGHT]. درجات بلا ارتفاع (صوت)
 * تُختار بأعلى عرض نطاق — الصوت صغير أصلاً.
 */
fun selectHlsVariant(
    variants: List<HlsVariant>,
    targetHeight: Int,
    separateAudioGroups: Set<String> = emptySet()
): HlsVariant? {
    if (variants.isEmpty()) return null
    // الجولة 34 (عيب كونان): درجة بصوت منفصل كانت
    // تُختار بالارتفاع وحده ثم يرفضها العامل فينتهي
    // التنزيل كله رغم درجة أدنى بصوت مضمّن قابلة
    // للتنزيل. المنفصلة تُستثنى متى وُجدت مضمّنة،
    // والرفض الصادق فقط إن كانت كلها منفصلة.
    val embedded = variants.filter {
        it.audioGroup == null ||
            it.audioGroup !in separateAudioGroups
    }
    val pool = if (embedded.isNotEmpty()) embedded else variants
    val withHeight = pool.filter { it.height > 0 }
    if (withHeight.isEmpty()) {
        return pool.maxByOrNull { it.bandwidth }
    }
    val cap = if (targetHeight > 0) targetHeight else HLS_DEFAULT_MAX_HEIGHT
    val atOrBelow = withHeight.filter { it.height <= cap }
    return if (atOrBelow.isNotEmpty()) {
        atOrBelow.maxWithOrNull(compareBy({ it.height }, { it.bandwidth }))
    } else {
        withHeight.minWithOrNull(compareBy({ it.height }, { it.bandwidth }))
    }
}

/**
 * ارتفاع هدف HLS من جودة الخيار التي اختارها
 * المستخدم؛ 0 = بلا هدف صريح (سقف افتراضي). SD
 * هدفها 360 وHD هدفها 720 بصدق التسمية.
 */
fun hlsTargetHeightForQuality(quality: FacebookVideoQuality?): Int =
    when (quality) {
        FacebookVideoQuality.P360, FacebookVideoQuality.SD -> 360
        FacebookVideoQuality.P480 -> 480
        FacebookVideoQuality.P720, FacebookVideoQuality.HD -> 720
        FacebookVideoQuality.P1080 -> 1080
        FacebookVideoQuality.AUDIO_ONLY, FacebookVideoQuality.UNKNOWN, null -> 0
    }

/**
 * هل الدرجة المختارة بلا صوت مضمّن (ترتبط بمسار صوت
 * منفصل له رابطه)؟ تنزيلها وحدها فيديو صامت — يُرفَض
 * بصدق بدل إعلانه مكتملاً.
 */
fun hlsVariantNeedsSeparateAudio(
    playlist: HlsPlaylist,
    variant: HlsVariant
): Boolean {
    val group = variant.audioGroup ?: return false
    return group in playlist.separateAudioGroups
}

/**
 * اسم ملف تنزيل HLS: محتواه الملصوق فيديو فامتداده
 * .mp4 — اسم قائمة `.m3u8` أو بلا امتداد يُصحَّح، واسم
 * بامتداد وسائط حقيقي يبقى كما هو.
 */
fun hlsDownloadFileName(fileName: String): String {
    val clean = fileName.trim()
    if (clean.isBlank()) return "download.mp4"
    val extension = clean.substringAfterLast('.', "")
        .lowercase()
    return when {
        extension == "m3u8" -> clean.dropLast(extension.length) + "mp4"
        extension.isEmpty() || clean == extension -> "$clean.mp4"
        else -> clean
    }
}
