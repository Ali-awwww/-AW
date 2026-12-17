package com.example.media

import okhttp3.Request

/**
 * الجولة 11 — منصة Dropbox (روابط ملفات عامة).
 * تحقق حي 2026-12-12 بطلب يحاكي الهاتف (gzip فقط، بلا
 * كوكيز/تسجيل، لا Accept-Encoding يدوي — درس Brotli):
 * - رابط المشاركة /scl/fi/<id>/<name>?rlkey=.. مع dl=1
 *   يعيد 302 إلى dl.dropboxusercontent.com ثم 206 مع
 *   Range: bytes=0-0، وContent-Range بالحجم الكامل
 *   (44,791,188 بايت للعيّنة)، وContent-Disposition
 *   باسم الملف، وAccept-Ranges: bytes.
 * - نوع المحتوى application/binary دائماً، فالنوع من
 *   امتداد اسم الملف لا من الترويسة.
 * - المجلد /scl/fo/ يعيد صفحة HTML — ليس ملفاً واحداً.
 * ملف خاص/محذوف يعيد صفحة HTML بدل الوسائط — يُصنَّف
 * بصدق ولا يُطلب تسجيل دخول. محتوى عام فقط.
 */

/** هل الرابط ملف Dropbox عام واحد؟ المجلدات مرفوضة. */
fun isDropboxFileUrl(url: String): Boolean {
    val host = extractUrlHost(url) ?: return false
    val segments = extractUrlPath(url).split('/').filter { it.isNotEmpty() }
    if (host == "dl.dropboxusercontent.com" ||
        host.endsWith(".dl.dropboxusercontent.com")
    ) {
        return segments.isNotEmpty()
    }
    if (!isHostOrSubdomain(host, "dropbox.com")) return false
    // /scl/fi/<id>/<name> ملف، و/scl/fo/ مجلد مرفوض.
    if (segments.size >= 3 && segments[0] == "scl" && segments[1] == "fi") {
        return true
    }
    // الشكل القديم /s/<id>/<name>؛ و/sh/ مجلد مرفوض.
    if (segments.size >= 2 && segments[0] == "s") return true
    return false
}

/**
 * رابط التنزيل المباشر: dl=1 بدل dl=0/raw، مع حفظ rlkey
 * وبقية المعاملات (درز نقي).
 */
fun dropboxDirectUrl(url: String): String {
    val base = url.substringBefore('#')
    val path = base.substringBefore('?')
    val query = base.substringAfter('?', "")
    val params = query.split('&').filter { it.isNotEmpty() }
        .filterNot {
            it.startsWith("dl=") || it.startsWith("raw=")
        } + "dl=1"
    return path + "?" + params.joinToString("&")
}

/** اسم الملف من مسار الرابط (درز نقي). */
fun dropboxFileNameFromUrl(url: String): String? {
    val last = extractUrlPath(url).split('/')
        .lastOrNull { it.isNotEmpty() } ?: return null
    // الجولة 34 (حزمة B): فكّ مئوي فقط — «+» في مسار
    // الرابط حرفية لا مسافة نموذج.
    val decoded = percentDecodeUtf8(last)
    return decoded.trim().takeIf { it.contains('.') }
}

private val DROPBOX_VIDEO_EXTS = setOf(
    "mp4", "m4v", "mov", "webm", "mkv", "avi", "3gp"
)
private val DROPBOX_AUDIO_EXTS = setOf(
    "mp3", "m4a", "aac", "ogg", "opus", "wav", "flac"
)

/**
 * تحويل ردّ فحص رابط Dropbox المباشر إلى نتيجة (درز نقي):
 * النوع من امتداد اسم الملف لأن الترويسة binary دائماً،
 * وHTML يعني خاصاً/جدار دخول، وغير الوسائط لا فيديو فيه.
 */
fun parseDropboxProbe(
    directUrl: String,
    code: Int,
    contentType: String?,
    contentDisposition: String?,
    contentRange: String?,
    contentLength: Long = -1L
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
    if (type.startsWith("text/html")) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
        )
    }
    val fileName = driveFileNameFromDisposition(contentDisposition)
        ?: dropboxFileNameFromUrl(directUrl)
    val ext = fileName?.substringAfterLast('.', "")
        ?.lowercase().orEmpty()
    val isVideo = type.startsWith("video/") || ext in DROPBOX_VIDEO_EXTS
    val isAudio = !isVideo &&
        (type.startsWith("audio/") || ext in DROPBOX_AUDIO_EXTS)
    if (!isVideo && !isAudio) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NOT_MEDIA_FILE
        )
    }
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
                url = directUrl,
                // الجولة 19: كما Drive — 200 بلا
                // Content-Range حجمه من Content-Length
                // (200 حصراً؛ طول 206 طول النطاق لا الملف).
                sizeBytes = driveTotalSizeFromContentRange(contentRange)
                    .takeIf { it > 0 }
                    ?: contentLength.takeIf { code == 200 && it > 0 }
                    ?: -1L
            )
        ),
        title = title,
        author = null,
        thumbnailUrl = null
    )
}

/** استخراج ملف Dropbox العام بفحص Range ببايت واحد. */
fun extractDropboxMedia(url: String): PlatformMediaOutcome {
    if (!isDropboxFileUrl(url)) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NOT_SINGLE_VIDEO
        )
    }
    val direct = dropboxDirectUrl(url)
    return try {
        val builder = Request.Builder()
            .url(direct)
            .header("Range", "bytes=0-0")
        for ((name, value) in browserRequestHeaders()) {
            builder.header(name, value)
        }
        val response = platformHttpClient().newCall(builder.get().build())
            .execute()
        try {
            parseDropboxProbe(
                directUrl = direct,
                code = response.code,
                contentType = response.header("Content-Type"),
                contentDisposition = response.header("Content-Disposition"),
                contentRange = response.header("Content-Range"),
                contentLength = response.header("Content-Length")
                    ?.toLongOrNull() ?: -1L
            )
        } finally {
            response.close()
        }
    } catch (_: Exception) {
        PlatformMediaOutcome.Failed(PlatformFailureKind.NETWORK_FAILURE)
    }
}
