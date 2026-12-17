package com.example.media

import okhttp3.Request

/**
 * الجولة 10 — منصة Google Drive (روابط ملفات عامة).
 * تحقق حي 2026-12-12 بطلب يحاكي الهاتف (gzip فقط، بلا
 * كوكيز/تسجيل، لا Accept-Encoding يدوي — درس Brotli):
 * - صفحة /file/d/<id>/view تعيد 200 وog:title اسم الملف.
 * - نقطة التنزيل drive.usercontent.google.com/download
 *   ?id=<id>&export=download تعيد 206 مع
 *   Range: bytes=0-0، وContent-Range بالحجم الكامل،
 *   وContent-Disposition باسم الملف، ونوع الوسائط
 *   (أُعيد التحقق حياً 2026-12-13 بلا `confirm=t`).
 * - الجولة 15 (تدقيق P2): `confirm=t` كان يتجاوز تأكيد
 *   فحص الفيروسات للملفات الكبيرة صامتاً نيابة عن
 *   المستخدم — حُذف. ملف كبير يعيد صفحة التحذير HTML
 *   فيُصنَّف `VIRUS_SCAN_CONFIRMATION` برسالة صادقة
 *   توجّه لمتصفح التطبيق، لا تجاوز صامتاً.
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

/**
 * الجولة 34 (حزمة B) — مفتاح مورد Drive من رابط
 * المشاركة (`resourcekey`): ملف عام بمفتاح مورد يفشل
 * فحصه/تنزيله كأنه خاص إن سقط المفتاح من رابطي
 * التنزيل والغلاف (Dropbox يحفظ rlkey أصلاً). يُقبل
 * بشكل متحقق منه فقط (أبجدية المفاتيح نفسها) بعد فكّ
 * ترميز مئوي، وغيره يُسقط فلا يُحقن معامل غريب.
 */
fun extractGoogleDriveResourceKey(url: String): String? {
    val query = url.substringAfter('?', "").substringBefore('#')
    for (pair in query.split('&')) {
        if (pair.startsWith("resourcekey=")) {
            val decoded = percentDecodeUtf8(
                pair.substringAfter('=')
            )
            return decoded.takeIf {
                it.length in 5..200 && it.all { c ->
                    c.isLetterOrDigit() || c == '-' || c == '_'
                }
            }
        }
    }
    return null
}

/**
 * رابط التنزيل المباشر لملف Drive عام — بلا `confirm=t`
 * قصداً (الجولة 15): لا نتجاوز تأكيد فحص الفيروسات
 * للملفات الكبيرة نيابة عن المستخدم.
 */
fun googleDriveDownloadUrl(
    fileId: String,
    resourceKey: String? = null
): String =
    "https://drive.usercontent.google.com/download" +
        "?id=$fileId&export=download" +
        (resourceKey?.let { "&resourcekey=$it" } ?: "")

/** هل صفحة HTML هذه صفحة تحذير فحص الفيروسات؟ (درز نقي) */
fun isDriveVirusScanPage(html: String): Boolean {
    val lower = html.lowercase()
    return lower.contains("can't scan this file for viruses") ||
        lower.contains("cannot scan this file for viruses") ||
        lower.contains("virus scan") && lower.contains("download anyway") ||
        lower.contains("id=\"download-form\"") ||
        lower.contains("uc-download-link")
}

/** غلاف ملف Drive العام (فيديو). */
fun googleDriveThumbnailUrl(
    fileId: String,
    resourceKey: String? = null
): String =
    "https://drive.google.com/thumbnail?id=$fileId&sz=w640" +
        (resourceKey?.let { "&resourcekey=$it" } ?: "")

/** اسم الملف من Content-Disposition (درز نقي). */
fun driveFileNameFromDisposition(disposition: String?): String? {
    if (disposition.isNullOrBlank()) return null
    val star = Regex("""filename\*=UTF-8''([^;]+)""", RegexOption.IGNORE_CASE)
        .find(disposition)?.groupValues?.get(1)
    val plain = Regex("""filename="([^"]+)"""")
        .find(disposition)?.groupValues?.get(1)
        ?: Regex("""filename=([^;]+)""").find(disposition)
            ?.groupValues?.get(1)?.trim()
    // الجولة 34 (حزمة B): filename* مرمَّز مئوياً
    // (RFC 5987) فيُفكّ مئوياً فقط و«+» فيه حرفية؛
    // والاسم العادي لا يُفكّ أصلاً — فكّ النماذج كان
    // يحوّل «a+b.mp4» إلى «a b.mp4».
    val decoded = when {
        star != null -> percentDecodeUtf8(star)
        plain != null -> plain
        else -> return null
    }
    return decoded.trim().takeIf { it.isNotBlank() }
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
    contentRange: String?,
    htmlBody: String? = null,
    contentLength: Long = -1L,
    resourceKey: String? = null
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
        // صفحة بدل الملف: تحذير فحص فيروسات لملف كبير
        // (لا نتجاوزه) أو خاص/يحتاج دخولاً.
        if (htmlBody != null && isDriveVirusScanPage(htmlBody)) {
            return PlatformMediaOutcome.Failed(
                PlatformFailureKind.VIRUS_SCAN_CONFIRMATION
            )
        }
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE
        )
    }
    if (!isVideo && !isAudio) {
        // PDF/ZIP وغيرهما: ليس وسائط — لا «محذوفاً» كذباً.
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NOT_MEDIA_FILE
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
                url = googleDriveDownloadUrl(fileId, resourceKey),
                // الجولة 19: ردّ 200 (تجاهل Range) بلا
                // Content-Range — الحجم الفعلي من
                // Content-Length بدل مجهول، وهو طول الملف
                // كله لأن النوع وسائط مؤكد أعلاه.
                sizeBytes = driveTotalSizeFromContentRange(contentRange)
                    .takeIf { it > 0 }
                    ?: contentLength.takeIf { code == 200 && it > 0 }
                    ?: -1L
            )
        ),
        title = title,
        author = null,
        thumbnailUrl = if (isVideo) {
            googleDriveThumbnailUrl(fileId, resourceKey)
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
    val resourceKey = extractGoogleDriveResourceKey(url)
    return try {
        val builder = Request.Builder()
            .url(googleDriveDownloadUrl(fileId, resourceKey))
            .header("Range", "bytes=0-0")
        for ((name, value) in browserRequestHeaders()) {
            builder.header(name, value)
        }
        val response = platformHttpClient().newCall(builder.get().build())
            .execute()
        try {
            val contentType = response.header("Content-Type")
            // صفحة HTML تُقرأ (مقيَّدة) لتمييز تحذير فحص
            // الفيروسات من جدار الدخول بصدق.
            val htmlBody = if (contentType
                    ?.startsWith("text/html", ignoreCase = true) == true
            ) {
                response.body?.byteStream()?.use { stream ->
                    String(
                        readCappedBytes(stream, 256 * 1024),
                        Charsets.UTF_8
                    )
                }
            } else {
                null
            }
            parseGoogleDriveProbe(
                fileId = fileId,
                code = response.code,
                contentType = contentType,
                contentDisposition = response.header("Content-Disposition"),
                contentRange = response.header("Content-Range"),
                htmlBody = htmlBody,
                contentLength = response.header("Content-Length")
                    ?.toLongOrNull() ?: -1L,
                resourceKey = resourceKey
            )
        } finally {
            response.close()
        }
    } catch (_: Exception) {
        PlatformMediaOutcome.Failed(PlatformFailureKind.NETWORK_FAILURE)
    }
}
