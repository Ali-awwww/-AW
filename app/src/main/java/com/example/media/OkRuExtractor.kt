package com.example.media

import org.json.JSONObject

/**
 * الجولة 7 — توسعة المنصات: OK.ru (Odnoklassniki).
 * تحقق حي 2026-12-12 بطلب يحاكي الهاتف (gzip فقط، بلا
 * كوكيز/تسجيل): صفحة التضمين `ok.ru/videoembed/<id>`
 * تحمل data-options فيها flashvars.metadata بقائمة
 * videos (mobile/lowest/low/sd/hd/full…) وروابط okcdn
 * تدعم Range (206 مثبت)، مع العنوان والغلاف. محتوى
 * عام فقط؛ الخاص/المقيّد يفشل مصنَّفاً بصدق.
 */

/** معرّف فيديو OK.ru من /video/<id> أو /videoembed/<id>. */
fun extractOkRuVideoId(url: String): String? {
    val segments = extractUrlPath(url).split('/').filter { it.isNotEmpty() }
    if (segments.size >= 2 && segments[0] in setOf("video", "videoembed")) {
        val id = segments[1]
        if (id.length in 6..20 && id.all { it.isDigit() }) return id
    }
    return null
}

private fun okRuQualityForName(name: String): FacebookVideoQuality? =
    when (name.lowercase()) {
        "mobile", "lowest" -> FacebookVideoQuality.SD
        "low" -> FacebookVideoQuality.P360
        "sd" -> FacebookVideoQuality.P480
        "hd" -> FacebookVideoQuality.P720
        "full", "quad", "ultra" -> FacebookVideoQuality.P1080
        else -> null
    }

/**
 * رتبة اسم درجة OK.ru تصاعدياً (الجولة 16): mobile و
 * lowest كلاهما SD وكان يبقى الأول في القائمة لا الأفضل
 * — عند تكرار الدرجة يبقى الأعلى رتبة (lowest قبل
 * mobile، وultra قبل full).
 */
private fun okRuNameRank(name: String): Int = when (name.lowercase()) {
    "mobile" -> 0
    "lowest" -> 1
    "low" -> 2
    "sd" -> 3
    "hd" -> 4
    "full" -> 5
    "quad" -> 6
    "ultra" -> 7
    else -> -1
}

private fun htmlUnescape(text: String): String = text
    .replace("&quot;", "\"")
    .replace("&#39;", "'")
    .replace("&lt;", "<")
    .replace("&gt;", ">")
    .replace("&amp;", "&")

/**
 * تحليل صفحة تضمين OK.ru (درز نقي): خيارات مرتبة
 * بالجودة تنازلياً، والعنوان والغلاف والقناة إن وجدت.
 */
fun parseOkRuEmbedPage(html: String): PlatformMediaOutcome {
    val attr = Regex("""data-options="([^"]+)"""").find(html)
        ?.groupValues?.get(1)
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NO_VIDEO_FOUND
        )
    val root = try {
        JSONObject(htmlUnescape(attr))
    } catch (_: Exception) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED
        )
    }
    val flashvars = root.optJSONObject("flashvars")
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NO_VIDEO_FOUND
        )
    val metadata = when (val raw = flashvars.opt("metadata")) {
        is JSONObject -> raw
        is String -> try {
            JSONObject(raw)
        } catch (_: Exception) {
            return PlatformMediaOutcome.Failed(
                PlatformFailureKind.PAGE_STRUCTURE_CHANGED
            )
        }
        else -> return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NO_VIDEO_FOUND
        )
    }
    val videos = metadata.optJSONArray("videos")
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NO_VIDEO_FOUND
        )
    val ranked = mutableListOf<Pair<Int, ResolvedMediaOption>>()
    for (i in 0 until videos.length()) {
        val video = videos.optJSONObject(i) ?: continue
        val name = video.optString("name")
        val quality = okRuQualityForName(name) ?: continue
        val videoUrl = video.optString("url").takeIf { it.isNotBlank() }
            ?: continue
        // الجولة 21 (حزمة B): فيديو مضمّن من مزود خارجي
        // (provider=OPEN_GRAPH، روابطه صفحات تضمين مثل
        // coub.com/embed) ليس ملف وسائط — كان يُعرض
        // خيارات جودة وينزّل HTML. ملفات OK.ru على
        // okcdn.ru حصراً؛ غيرها يُستبعد ويفشل بصدق.
        val mediaHost = extractUrlHost(videoUrl)
        if (mediaHost == null ||
            !(mediaHost == "okcdn.ru" || mediaHost.endsWith(".okcdn.ru"))
        ) {
            continue
        }
        ranked += okRuNameRank(name) to ResolvedMediaOption(
            quality = quality,
            url = videoUrl,
            sizeBytes = -1L
        )
    }
    if (ranked.isEmpty()) {
        return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NO_VIDEO_FOUND
        )
    }
    val sorted = ranked
        .sortedByDescending { it.first }
        .map { it.second }
        .distinctBy { it.quality }
        .sortedByDescending { it.quality.ordinal }
    val movie = metadata.optJSONObject("movie")
    val title = movie?.optString("title")?.takeIf { it.isNotBlank() }
    val thumbnail = movie?.optString("poster")?.takeIf { it.isNotBlank() }
    val author = metadata.optJSONObject("author")
        ?.optString("name")?.takeIf { it.isNotBlank() }
    return PlatformMediaOutcome.Resolved(
        options = sorted,
        title = title,
        author = author,
        thumbnailUrl = thumbnail
    )
}

/** استخراج فيديو OK.ru من صفحة تضمينه العامة. */
fun extractOkRuVideo(url: String): PlatformMediaOutcome {
    val id = extractOkRuVideoId(url)
        ?: return PlatformMediaOutcome.Failed(
            PlatformFailureKind.NOT_SINGLE_VIDEO
        )
    return when (
        val fetch = fetchPlatformPage("https://ok.ru/videoembed/$id")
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
            else -> parseOkRuEmbedPage(fetch.text)
        }
    }
}
