package com.example.media

import okhttp3.Request

/**
 * الجولة 10 — منصة Google Drive (روابط ملفات عامة).
 * تحقق حي 2026-12-12 بطلب يحاكي الهاتف (gzip فقط، بلا
 * كوكيز/تسجيل، لا Accept-Encoding يدوي — درس Brotli):
 * - صفحة /file/d/<id>/view تعيد 200 وog:title اسم الملف.
 * - نقطة التنزيل drive.usercontent.google.com/download
 *   ?id=<id>&export=download&confirm=t تعيد 206 مع
 *   Range: bytes=0-0، وContent-Range بالحجم الكامل،
 *   وContent-Disposition باسم الملف، ونوع الوسائط.
 * - الغلاف drive.google.com/thumbnail?id=<id>&sz=w640
 *   يعيد image/jpeg للفيديو العام.
 * ملف خاص/محذوف يعيد صفحة HTML بدل الوسائط — يُصنَّف
 * بصدق ولا يُطلب تسجيل دخول. مجلدات Drive ليست ملفاً
 * واحداً. محتوى عام فقط.
 */

/** معرّف ملف Drive من أشكال رابطه العامة؛ null لغيره. */
fun extractGoogleDriveFileId(url: String): String? {
    val host = extractUrlHost(url) ?: return null
    if (!isHostOrSubdomain(host, "drive.google.com") &&
        !isHostOrSubdomain(host, "drive.usercontent.google.com") &&
        host != "docs.google.com"
    ) return null
    val segments = extractUrlPath(url).split('/').filter { it.isNotEmpty() }
    // /file/d/<id>/view وأمثالها — المجلد /drive/folders/ مرفوض.
    if (segments.size >= 3 && segments[0] == "file" && segments[1] == "d") {
        return segments[2].takeIf { isDriveFileId(it) }
    }
    // /open?id=<id> و/uc?id=<id> ونقطة التنزيل نفسها.
    if (segments.firstOrNull() in setOf("open", "uc", "download")) {
        val query = url.substringAfter('?', "").substringBefore('#')
        for (pair in query.split('&')) {
            if (pair.startsWith("id=")) {
                return pair.substringAfter('=')
                    .takeIf { isDriveFileId(it) }
            }
        }
    }
    return null
}

private fun isDriveFileId(value: String): Boolean =
    value.length >= 10 && value.all {
        it.isLetterOrDigit() || it == '-' || it == '_'
    }

/** رابط التنزيل المباشر لملف Drive عام. */
fun googleDriveDownloadUrl(fileId: String): String =
    "https://drive.usercontent.google.com/download" +
        "?id=$fileId&export=download&confirm=t"

/** غلاف ملف Drive العام (فيديو). */
fun googleDriveThumbnailUrl(fileId: String): String =
    "https://drive.google.com/thumbnail?id=$fileId&sz=w640"

/** اسم الملف من Content-Disposition (درز نقي). */
fun driveFileNameFromDisposition(disposition: String?): String? {
    if (disposition.isNullOrBlank()) return null
    val star = Regex("""filename\*=UTF-8''([^;]+)""", RegexOption.IGNORE_CASE)
        .find(disposition)?.groupValues?.get(1)
    val plain = Regex("""filename="([^"]+)"""")
        .find(disposition)?.groupValues?.get(1)
        ?: Regex("""filename=([^;]+)""").find(disposition)
            ?.groupValues?.get(1)?.trim()
    val raw = star ?: plain ?: return null
    return try {
        java.net.URLDecoder.decode(raw, "UTF-8")
    } catch (_: Exception) {
        raw
    }.trim().takeIf { it.isNotBlank() }
}

/** الحجم الكامل من Content-Range: bytes 0-0/<total> (درز نقي). */
fun driveTotalSizeFromContentRange(contentRange: String?): Long {
    val total = contentRange?.substringAfterLast('/', "")
        ?.trim()?.toLongOrNull() ?: return -1L
    return if (total > 0) total else -1L
}

/**
 * تحويل ردّ فحص نقطة التنزيل إلى نتيجة (درز نقي):
 * وسائط صوت/فيديو بخيار واحد بالحجم الفعلي، وHTML
 * يعني خاصاً/جدار دخول، وغير الوسائط لا فيديو فيه.
 */
fun parseGoogleDriveProbe(
    fileId: String,
    code: Int,
    contentType: String?,
    contentDisposition: String?,
    contentRange: String?
): PlatformMediaOutcome {
    if (code == 404) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NO_VIDEO_FOUND
        )
    }
    if (code == 401 || code == 403) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
        )
    }
    if (code !in 200..299) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.PLATFORM_BLOCKED
        )
    }
    val type = contentType?.substringBefore(';')?.trim()?.lowercase()
        .orEmpty()
    val isVideo = type.startsWith("video/")
    val isAudio = type.startsWith("audio/")
    if (type.startsWith("text/html")) {
        // صفحة بدل الملف: خاص أو يحتاج دخولاً.
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
        )
    }
    if (!isVideo && !isAudio) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NO_VIDEO_FOUND
        )
    }
    val fileName = driveFileNameFromDisposition(contentDisposition)
    val title = fileName?.substringBeforeLast('.', fileName)
        ?.trim()?.takeIf { it.isNotBlank() }
    return PlatformMediaOutcome.Resolved(
        options = listOf(
            ResolvedMediaOption(
                // الجولة 14: ملف أصلي بأي دقة — لا SD مدّعاة.
                quality = if (isAudio) {
                    FacebookVideoQuality.AUDIO_ONLY
                } else {
                    FacebookVideoQuality.UNKNOWN
                },
                url = googleDriveDownloadUrl(fileId),
                sizeBytes = driveTotalSizeFromContentRange(contentRange)
            )
        ),
        title = title,
        author = null,
        thumbnailUrl = if (isVideo) {
            googleDriveThumbnailUrl(fileId)
        } else {
            null
        }
    )
}

/** استخراج ملف Drive العام بفحص Range ببايت واحد. */
fun extractGoogleDriveMedia(url: String): PlatformMediaOutcome {
    val fileId = extractGoogleDriveFileId(url)
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NOT_SINGLE_VIDEO
        )
    return try {
        val builder = Request.Builder()
            .url(googleDriveDownloadUrl(fileId))
            .header("Range", "bytes=0-0")
        for ((name, value) in browserRequestHeaders()) {
            builder.header(name, value)
        }
        val response = platformHttpClient().newCall(builder.get().build())
            .execute()
        try {
            parseGoogleDriveProbe(
                fileId = fileId,
                code = response.code,
                contentType = response.header("Content-Type"),
                contentDisposition = response.header("Content-Disposition"),
                contentRange = response.header("Content-Range")
            )
        } finally {
            response.close()
        }
    } catch (_: Exception) {
        PlatformMediaOutcome.Failed(PlatformFailureKind.NETWORK_FAILURE)
    }
}
