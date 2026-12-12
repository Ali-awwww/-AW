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
    when {
        height >= 1000 -> FacebookVideoQuality.P1080
        height >= 700 -> FacebookVideoQuality.P720
        height >= 460 -> FacebookVideoQuality.P480
        height > 0 -> FacebookVideoQuality.P360
        else -> FacebookVideoQuality.SD
    }

private val ARCHIVE_VIDEO_EXTENSIONS = setOf("mp4", "m4v", "webm", "mov")
private val ARCHIVE_AUDIO_EXTENSIONS = setOf("mp3", "m4a", "ogg", "opus", "flac", "wav")

/**
 * تحليل بيانات عنصر الأرشيف (درز نقي): خيارات فيديو
 * مرتبة بالارتفاع تنازلياً ثم صوت فقط، مع العنوان
 * والصاحب والغلاف. ملفات المصغرات/النصوص تُستبعد
 * بالامتداد وحده.
 */
fun parseArchiveOrgMetadata(
    identifier: String,
    jsonText: String
): PlatformMediaOutcome {
    val root = try {
        JSONObject(jsonText)
    } catch (_: Exception) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    }
    val files = root.optJSONArray("files")
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NO_VIDEO_FOUND
        )
    data class Candidate(
        val option: ResolvedMediaOption,
        val height: Int,
        val isAudio: Boolean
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
        val height = file.optString("height").toIntOrNull() ?: 0
        val encodedPath = name.split('/').joinToString("/") { segment ->
            URLEncoder.encode(segment, "UTF-8").replace("+", "%20")
        }
        candidates += Candidate(
            option = ResolvedMediaOption(
                quality = if (isAudio) {
                    FacebookVideoQuality.AUDIO_ONLY
                } else {
                    archiveQualityForHeight(height)
                },
                url = "https://archive.org/download/$identifier/$encodedPath",
                sizeBytes = file.optString("size").toLongOrNull() ?: -1L
            ),
            height = height,
            isAudio = isAudio
        )
    }
    if (candidates.isEmpty()) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NO_VIDEO_FOUND
        )
    }
    // فيديو أولاً بالأعلى ارتفاعاً، ثم الصوت؛ خيار واحد
    // لكل درجة جودة حتى لا تتكرر الدرجة بملفات كثيرة.
    val options = candidates
        .sortedWith(
            compareBy<Candidate> { it.isAudio }
                .thenByDescending { it.height }
                .thenByDescending { it.option.sizeBytes }
        )
        .distinctBy { it.option.quality }
        .map { it.option }
    val metadata = root.optJSONObject("metadata")
    val title = metadata?.optString("title")?.takeIf { it.isNotBlank() }
    val author = metadata?.optString("creator")?.takeIf { it.isNotBlank() }
    return PlatformMediaOutcome.Resolved(
        options = options,
        title = title,
        author = author,
        thumbnailUrl = "https://archive.org/services/img/$identifier"
    )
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
            else -> parseArchiveOrgMetadata(identifier, fetch.text)
        }
    }
}
