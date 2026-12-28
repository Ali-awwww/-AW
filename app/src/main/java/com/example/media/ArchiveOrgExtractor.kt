package com.example.media

import org.json.JSONObject
import java.net.URLEncoder

/**
 * الجولة 5 — توسعة المنصات: Archive.org (الأرشيف).
 * تحقق حي 2026-12-12 بطلب يحاكي الهاتف (gzip فقط، بلا
 * كوكيز/تسجيل): واجهة البيانات العامة
 * `archive.org/metadata/<identifier>` تعيد ملفات العنصر
 * بأحجامها وأبعادها، وروابط `archive.org/download/...`
 * تدعم Range. محتوى عام فقط كما في كل المستخرجات.
 */

/** معرّف عنصر الأرشيف من رابط details/download/embed. */
fun extractArchiveOrgIdentifier(url: String): String? {
    val segments = extractUrlPath(url).split('/').filter { it.isNotEmpty() }
    if (segments.size < 2) return null
    if (segments[0] !in setOf("details", "download", "embed", "stream")) {
        return null
    }
    val id = segments[1].trim()
    return id.takeIf { it.isNotBlank() }
}

private fun archiveQualityForHeight(height: Int): FacebookVideoQuality =
    qualityForMeasuredHeight(height)

private val ARCHIVE_VIDEO_EXTENSIONS = setOf("mp4", "m4v", "webm", "mov")
private val ARCHIVE_AUDIO_EXTENSIONS = setOf("mp3", "m4a", "ogg", "opus", "flac", "wav")

/**
 * تحليل بيانات عنصر الأرشيف (درز نقي): خيارات فيديو
 * مرتبة بالارتفاع تنازلياً ثم صوت فقط، مع العنوان
 * والصاحب والغلاف. ملفات المصغرات/النصوص تُستبعد
 * بالامتداد وحده.
 *
 * الجولة 15 (تدقيق P2): كان `distinctBy(quality)` يطوي
 * ألبوماً/حلقات كاملة إلى خيار صوت واحد أكبرها حجماً
 * صامتاً. الآن التجميع بجذع اسم الملف (العمل الواحد):
 * مشتقات العمل نفسه (mp4/ogv، flac/mp3) درجات له،
 * والأعمال المختلفة (مقاطع/حلقات) خيارات مميزة كلٌّ
 * بتسميته (`label`: عنوان الملف أو جذعه) وحجمه — لا
 * يُطوى ألبوم لخيار واحد. [requestedFile] من رابط
 * `/download/<id>/<file>` يثبّت على ذلك الملف وحده.
 * عنصر مقيّد الوصول (`access-restricted-item`) يُرفَض
 * بصدق هنا بدل فشل التنزيل لاحقاً.
 */
fun parseArchiveOrgMetadata(
    identifier: String,
    jsonText: String,
    requestedFile: String? = null
): PlatformMediaOutcome {
    val root = try {
        JSONObject(jsonText)
    } catch (_: Exception) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    }
    val metadata = root.optJSONObject("metadata")
    if (metadata?.optString("access-restricted-item")
            ?.equals("true", ignoreCase = true) == true
    ) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
        )
    }
    val files = root.optJSONArray("files")
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NO_VIDEO_FOUND
        )
    data class Candidate(
        val option: ResolvedMediaOption,
        val height: Int,
        val isAudio: Boolean,
        val stem: String,
        val track: Int,
        val extension: String
    )
    val candidates = mutableListOf<Candidate>()
    for (i in 0 until files.length()) {
        val file = files.optJSONObject(i) ?: continue
        val name = file.optString("name")
        if (name.isBlank()) continue
        val extension = name.substringAfterLast('.', "").lowercase()
        val isVideo = extension in ARCHIVE_VIDEO_EXTENSIONS
        val isAudio = extension in ARCHIVE_AUDIO_EXTENSIONS
        if (!isVideo && !isAudio) continue
        if (requestedFile != null && name != requestedFile) continue
        val height = file.optString("height").toIntOrNull() ?: 0
        val encodedPath = name.split('/').joinToString("/") { segment ->
            URLEncoder.encode(segment, "UTF-8").replace("+", "%20")
        }
        // الجولة 34 (حزمة B): الجذع بالمسار الكامل
        // (المجلد+الاسم) مفتاح تجميع — إسقاط المجلد كان
        // يدمج disc1/01 وdisc2/01 عملاً واحداً فيختفي
        // قرص كامل، والتسمية بالمسار تميّزهما أيضاً.
        val stem = name.substringBeforeLast('.')
        val label = file.optString("title").takeIf { it.isNotBlank() }
            ?: stem
        candidates += Candidate(
            option = ResolvedMediaOption(
                quality = if (isAudio) {
                    FacebookVideoQuality.AUDIO_ONLY
                } else {
                    archiveQualityForHeight(height)
                },
                url = "https://archive.org/download/$identifier/$encodedPath",
                sizeBytes = file.optString("size").toLongOrNull() ?: -1L,
                label = label
            ),
            height = height,
            isAudio = isAudio,
            stem = stem.lowercase(),
            track = file.optString("track")
                .substringBefore('/').toIntOrNull() ?: Int.MAX_VALUE,
            extension = extension
        )
    }
    if (candidates.isEmpty()) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NO_VIDEO_FOUND
        )
    }
    // تفضيل صيغة الصوت عند اختيار ملف العمل الواحد:
    // مشتق mp3/m4a العملي قبل flac/wav الضخم.
    val audioPreference = listOf("mp3", "m4a", "ogg", "opus", "flac", "wav")
    fun bestOfWork(work: List<Candidate>): Candidate {
        val videos = work.filter { !it.isAudio }
        if (videos.isNotEmpty()) {
            return videos.maxWithOrNull(
                compareBy<Candidate> { it.height }
                    .thenBy { it.option.sizeBytes }
            )!!
        }
        return work.minWithOrNull(
            compareBy<Candidate> {
                audioPreference.indexOf(it.extension)
                    .takeIf { index -> index >= 0 } ?: Int.MAX_VALUE
            }.thenByDescending { it.option.sizeBytes }
        )!!
    }
    val works = candidates.groupBy { it.stem }
    val options = if (works.size == 1) {
        // عمل واحد: سلّم درجاته كما كان (فيديو بالأعلى
        // ارتفاعاً ثم الصوت، خيار لكل درجة).
        candidates
            .sortedWith(
                compareBy<Candidate> { it.isAudio }
                    .thenByDescending { it.height }
                    // مهمة 2193: تفضيل mp3/m4a على flac/wav
                    // في العمل الواحد أيضاً؛ الفرز بالحجم
                    // وحده كان يبقي flac الضخم ويحذف mp3
                    // عند distinctBy(quality).
                    .thenBy {
                        if (it.isAudio) {
                            audioPreference.indexOf(it.extension)
                                .takeIf { index -> index >= 0 }
                                ?: Int.MAX_VALUE
                        } else {
                            0
                        }
                    }
                    .thenByDescending { it.option.sizeBytes }
            )
            .distinctBy { it.option.quality }
            .map { it.option }
    } else {
        // ألبوم/حلقات: خيار مميز لكل عمل بتسميته، بترتيب
        // رقم المقطع ثم الفيديو قبل الصوت ثم الاسم. سقف
        // 100 خيار حتى لا تغرق الواجهة بعنصر ضخم.
        works.values.map { bestOfWork(it) }
            .sortedWith(
                compareBy<Candidate> { it.track }
                    .thenBy { it.isAudio }
                    .thenByDescending { it.height }
                    .thenBy { it.stem }
            )
            .take(100)
            .map { it.option }
    }
    val title = metadata?.optString("title")?.takeIf { it.isNotBlank() }
    val author = metadata?.optString("creator")?.takeIf { it.isNotBlank() }
    return PlatformMediaOutcome.Resolved(
        options = options,
        title = title,
        author = author,
        thumbnailUrl = "https://archive.org/services/img/$identifier"
    )
}

/** الملف المطلوب بعينه من رابط `/download/<id>/<file>`. */
fun archiveOrgRequestedFile(url: String): String? {
    val segments = extractUrlPath(url).split('/').filter { it.isNotEmpty() }
    if (segments.size < 3 || segments[0] != "download") return null
    val joined = segments.drop(2).joinToString("/")
    // الجولة 34: فكّ مئوي فقط — «+» في مسار الرابط
    // حرفية، وفكّ النماذج (URLDecoder) كان يحوّلها
    // مسافة فيُرفض ملف موجود اسمه a+b.mp4.
    return percentDecodeUtf8(joined).takeIf { it.isNotBlank() }
}

/** استخراج عنصر Archive.org من واجهة بياناته العامة. */
fun extractArchiveOrgMedia(url: String): PlatformMediaOutcome {
    val identifier = extractArchiveOrgIdentifier(url)
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NOT_SINGLE_VIDEO
        )
    return when (
        val fetch = fetchPlatformPage(
            "https://archive.org/metadata/$identifier"
        )
    ) {
        is PlatformFetch.NetworkError -> PlatformMediaOutcome.Failed(
            PlatformFailureKind.NETWORK_FAILURE
        )
        is PlatformFetch.Body -> when {
            fetch.code == 404 -> PlatformMediaOutcome.Failed(
                PlatformFailureKind.NO_VIDEO_FOUND
            )
            fetch.code == 401 || fetch.code == 403 ->
                PlatformMediaOutcome.Failed(
                    PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
                )
            fetch.code !in 200..299 -> PlatformMediaOutcome.Failed(
                PlatformFailureKind.PLATFORM_BLOCKED
            )
            else -> parseArchiveOrgMetadata(
                identifier, fetch.text, archiveOrgRequestedFile(url)
            )
        }
    }
}
