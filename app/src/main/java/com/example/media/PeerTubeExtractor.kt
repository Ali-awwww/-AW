package com.example.media

import org.json.JSONArray
import org.json.JSONObject

/**
 * الجولة 23 (حزمة B) — توسعة المنصات: PeerTube (المنصة 26).
 * تحقق حي 2026-12-13 بطلب يحاكي الهاتف (gzip فقط، بلا
 * كوكيز/تسجيل، لا Accept-Encoding يدوي — درس Brotli) على
 * ثماني نسخ معروفة (video.blender.org وtilvids.com
 * وframatube.org وmakertube.net وdiode.zone وspectra.video
 * وtube.tchncs.de وpeertube.tv): واجهة الفيديو العامة بلا
 * مصادقة — `GET /api/v1/videos/<uuid|shortUUID>` على مضيف
 * النسخة نفسه يعيد `privacy` و`channel` و`files` (mp4
 * تقدمي بدرجات وحجم فعلي وأبعاد مقاسة، وملف «صوت فقط»
 * بدرجة 0) و/أو `streamingPlaylists` بملفات HLS مجزأة
 * (fMP4 واحد لكل درجة يدعم Range — 206 مثبت حياً على
 * tilvids وblender وframatube). نسخ كثيرة HLS فقط بلا
 * ملفات تقدمية عدا الصوت، فخياراتها ملفات HLS المجزأة
 * نفسها لا قائمة master وحدها — درجة وحجم حقيقيان لكل
 * خيار كسائر المنصات.
 *
 * النسخ فدرالية بلا مضيف واحد: الكشف على نسخ معروفة
 * مثبتة حياً، أو أي مضيف آخر بصيغة مميزة
 * (`/w/<shortUUID 22 محرفاً base58>` أو
 * `/videos/watch|embed/<uuid>`) — والتحقق الحاسم من رد
 * الواجهة (مطابقة uuid/shortUUID المطلوب) قبل أي حلّ،
 * فلا يُنزَّل محتوى غير المطلوب. محتوى عام فقط: الخصوصية
 * Public/Unlisted وحدها تُحلّ، والخاص/الداخلي/بكلمة سر
 * يُرفض بصدق، والبث الجاري بلا ملفات رسالته LIVE_STREAM.
 * بديلان فُحصا حياً واستُبعدا في الجولة نفسها: VK
 * (`vk.com/video` يحوّل إلى vkvideo.ru الذي انتهت مهلته
 * بلا رد بطلب الهاتف) وLikee (صفحته هيكل JS بلا
 * og:video، ورابطه القصير التجريبي يحوّل للرئيسية، ولم
 * يُعثر على رابط مشاركة عام حي للتحقق منه).
 */

/** نسخ PeerTube المثبتة حياً في الجولة 23. */
internal val PEERTUBE_KNOWN_HOSTS = setOf(
    "video.blender.org", "tilvids.com", "framatube.org",
    "makertube.net", "diode.zone", "spectra.video",
    "tube.tchncs.de", "peertube.tv"
)

/** مرجع فيديو PeerTube: سلطة النسخة (مضيف+منفذ/IPv6) ومعرّف الفيديو. */
data class PeerTubeVideoRef(val host: String, val videoId: String)

private val PEERTUBE_UUID = Regex(
    "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-" +
        "[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"
)

/** shortUUID: ‏22 محرفاً من أبجدية base58 (بلا 0 وO وI وl). */
private val PEERTUBE_SHORT_UUID =
    Regex("[1-9A-HJ-NP-Za-km-z]{22}")

/**
 * مرجع الفيديو من `/w/<id>` أو `/videos/watch/<id>` أو
 * `/videos/embed/<id>`. على نسخة معروفة يكفي معرّف
 * بصيغة uuid أو shortUUID؛ وعلى مضيف غريب الصيغتان
 * الصارمتان نفسيهما شرطاً حتى لا تُصنَّف صفحات أخرى
 * بصيغة مشابهة منصةً خطأً — فلا فرق عملياً، والتحقق
 * الحاسم من رد الواجهة على أي حال.
 */
fun extractPeerTubeVideoRef(url: String): PeerTubeVideoRef? {
    // الجولة 34: السلطة كاملة (منفذ/أقواس IPv6) حتى
    // يصل طلب الواجهة والغلاف إلى النسخة نفسها.
    val host = extractUrlAuthority(url) ?: return null
    val segments = extractUrlPath(url).split('/')
        .filter { it.isNotEmpty() }
    val id = when {
        segments.size == 2 && segments[0] == "w" -> segments[1]
        segments.size == 3 && segments[0] == "videos" &&
            segments[1] in setOf("watch", "embed") -> segments[2]
        else -> return null
    }
    if (!PEERTUBE_UUID.matches(id) &&
        !PEERTUBE_SHORT_UUID.matches(id)
    ) {
        return null
    }
    // مضيف غريب بمسار /w/ وحده أضعف دلالة: يُشترط أن
    // يكون المعرّف shortUUID كاملاً (22) وهو متحقق أعلاه
    // أصلاً؛ وuuid على /w/ مقبول أيضاً (صيغة النسخ نفسها).
    return PeerTubeVideoRef(host, id)
}

/** هل الرابط فيديو PeerTube واحد؟ */
fun isPeerTubeVideoUrl(url: String): Boolean =
    extractPeerTubeVideoRef(url) != null

/**
 * خيار واحد من كائن ملف PeerTube؛ null لغير الصالح.
 * مهمة 1550: رابط الملف يُفحص مخططاً ومضيفاً عبر
 * `HttpUrl` ويُشترط على سلطة النسخة نفسها (مضيف+منفذ
 * [ref]) — بادئة https وحدها كانت تقبل ملف أي مضيف
 * غريب في ردّ مثبَّت على فيديو النسخة. ملفات النسخة
 * المشروعة على مضيفها نفسه (مثبت حياً: blender
 * ‏object-storage وtilvids static — الجولة 23).
 */
private fun peerTubeFileOption(
    item: JSONObject,
    ref: PeerTubeVideoRef
): Pair<Int, ResolvedMediaOption>? {
    val fileUrl = item.optString("fileUrl")
        .takeIf { isHttpsUrlOnAuthority(it, ref.host) }
        ?: return null
    val resolution = item.optJSONObject("resolution")
        ?.optInt("id", -1) ?: -1
    if (resolution < 0) return null
    val width = item.optInt("width", 0).takeIf { it in 16..16384 } ?: 0
    val height = item.optInt("height", 0).takeIf { it in 16..16384 } ?: 0
    val quality = when {
        resolution == 0 -> FacebookVideoQuality.AUDIO_ONLY
        width > 0 && height > 0 -> qualityForMeasuredDimensions(
            MeasuredDimensions(width, height)
        )
        else -> qualityForMeasuredHeight(resolution)
    }
    return resolution to ResolvedMediaOption(
        quality = quality,
        url = fileUrl,
        sizeBytes = item.optLong("size", -1L).takeIf { it > 0 } ?: -1L,
        width = if (resolution == 0) 0 else width,
        height = if (resolution == 0) 0 else height
    )
}

private fun peerTubeOptionsFrom(
    files: JSONArray?,
    ref: PeerTubeVideoRef,
    into: MutableMap<Int, ResolvedMediaOption>
) {
    if (files == null) return
    for (i in 0 until files.length()) {
        val item = files.optJSONObject(i) ?: continue
        val (resolution, option) =
            peerTubeFileOption(item, ref) ?: continue
        // التقدمي يسبق HLS عند الدرجة نفسها: أول فائز يبقى.
        if (resolution !in into) into[resolution] = option
    }
}

/**
 * تحليل ردّ فيديو PeerTube — درز نقي. التثبيت أولاً:
 * uuid أو shortUUID في الرد يطابق المطلوب. الخصوصية
 * Public ‏(1) وUnlisted ‏(2) وحدهما؛ Private ‏(3)
 * وInternal ‏(4) وPassword ‏(5) جدار صادق. الخيارات:
 * الملفات التقدمية أولاً ثم ملفات HLS المجزأة للدرجات
 * الغائبة، مرتبة تنازلياً والصوت أخيراً. بلا خيارات:
 * بث جارٍ = LIVE_STREAM، وغيره NO_VIDEO_FOUND بصدق
 * (قيد التحويل/محذوف الملفات).
 */
fun parsePeerTubeVideo(
    jsonText: String,
    ref: PeerTubeVideoRef
): PlatformMediaOutcome {
    val root = try {
        JSONObject(jsonText)
    } catch (_: Exception) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    }
    val uuid = root.optString("uuid")
    val shortUuid = root.optString("shortUUID")
    if (!uuid.equals(ref.videoId, ignoreCase = true) &&
        shortUuid != ref.videoId
    ) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    }
    when (root.optJSONObject("privacy")?.optInt("id", -1)) {
        1, 2 -> Unit
        3, 4, 5 -> return PlatformMediaOutcome.Failed(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
        )
        else -> return PlatformMediaOutcome.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    }
    val byResolution = mutableMapOf<Int, ResolvedMediaOption>()
    peerTubeOptionsFrom(root.optJSONArray("files"), ref, byResolution)
    val playlists = root.optJSONArray("streamingPlaylists")
    if (playlists != null) {
        for (i in 0 until playlists.length()) {
            peerTubeOptionsFrom(
                playlists.optJSONObject(i)?.optJSONArray("files"),
                ref,
                byResolution
            )
        }
    }
    if (byResolution.isEmpty()) {
        return PlatformMediaOutcome.Failed(
            if (root.optBoolean("isLive", false)) {
                PlatformFailureKind.LIVE_STREAM
            } else {
                PlatformFailureKind.NO_VIDEO_FOUND
            }
        )
    }
    val options = byResolution.entries
        .sortedWith(
            compareByDescending<Map.Entry<Int, ResolvedMediaOption>> {
                if (it.key == 0) -1 else it.key
            }
        )
        .map { it.value }
    val author = root.optJSONObject("channel")
        ?.optString("displayName")?.takeIf { it.isNotBlank() }
        ?: root.optJSONObject("account")
            ?.optString("displayName")?.takeIf { it.isNotBlank() }
    val previewPath = root.optString("previewPath")
        .takeIf { it.startsWith("/") }
        ?: root.optString("thumbnailPath").takeIf { it.startsWith("/") }
    return PlatformMediaOutcome.Resolved(
        options = options,
        title = root.optString("name").takeIf { it.isNotBlank() },
        author = author?.let { cleanChannelName(it) },
        thumbnailUrl = previewPath?.let { "https://${ref.host}$it" }
    )
}

/**
 * تصنيف حالة HTTP من واجهة PeerTube — درز نقي.
 * الجولة 33 (حزمة B): معرّف قصير مشوّه البنية
 * (22 محرفاً base58 لا يفكّ uuid) يردّ حياً 400
 * «Should have a valid video id» فهو غياب بصدق
 * لا حجب منصة؛ والوهمي بصيغة سليمة 404.
 */
internal fun peerTubeFailureKindForCode(
    code: Int
): PlatformFailureKind = when (code) {
    400, 404 -> PlatformFailureKind.NO_VIDEO_FOUND
    401, 403 -> PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
    else -> PlatformFailureKind.PLATFORM_BLOCKED
}

/** استخراج فيديو PeerTube العام من واجهة نسخته. */
fun extractPeerTubeVideo(url: String): PlatformMediaOutcome {
    val ref = extractPeerTubeVideoRef(url)
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NOT_SINGLE_VIDEO
        )
    return when (
        val fetch = fetchPlatformPage(
            "https://${ref.host}/api/v1/videos/${ref.videoId}"
        )
    ) {
        is PlatformFetch.NetworkError -> PlatformMediaOutcome.Failed(
            PlatformFailureKind.NETWORK_FAILURE
        )
        is PlatformFetch.Body -> when {
            fetch.code !in 200..299 -> PlatformMediaOutcome.Failed(
                peerTubeFailureKindForCode(fetch.code)
            )
            else -> parsePeerTubeVideo(fetch.text, ref)
        }
    }
}
