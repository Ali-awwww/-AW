package com.example.media

/**
 * الجولة 12 (حزمة A، P0) — دروز نقية لأربعة كسور:
 *
 * 1. بوابة `startDownload` كانت ترفض رابط الوسائط المستخرَج
 *    نفسه لخمس منصات (Drive/Dropbox/Archive.org/Streamable/
 *    Reddit) لأن مضيفه مصنَّف منصة، فلا يبدأ تحميلها أبداً
 *    رغم نجاح الاستخراج. [isExtractedPlatformMediaUrl] يقبل
 *    شكل رابط الملف المستخرَج حصراً (https + مضيف المنصة
 *    الدقيق + مسار ملف)، ويرفض صفحة المنصة كما كانت.
 * 2. زرّا «تحميل فيديو/صوت» كانا يصنّفان خطأً: صوتٌ ينزّل
 *    فيديو كاملاً في مكتبة الصوت، وفيديوٌ لخيارات صوت فقط
 *    يُصنَّف فيديو. [videoDownloadChoice]/[audioDownloadChoice]
 *    يختاران خياراً من النوع المطلوب فعلاً — صوت فقط صريح،
 *    أو صوت DASH المنفصل، أو فيديو قابل لفصل صوته إلى
 *    .m4a — وغياب الخيار نتيجة [DownloadKindChoice.Unavailable]
 *    صادقة تُعطِّل الزر بدل تصنيف كاذب.
 * 3. استئناف منصة عامة لعنصر صوتي كان يختار خيار فيديو
 *    افتراضياً عند إعادة البدء؛ [resumeChoiceForMediaType]
 *    يختار من مرشحي نوع العنصر نفسه.
 * 4. تسجيل فصل/دمج الصوت المعلَّق كان يستدعي نفسه لا نهائياً؛
 *    [PendingAudioWorkRegistry] هو التسجيل الفعلي في الخريطة.
 *
 * لا شبكة ولا Android هنا — اختبارات وحدة عادية.
 */

// ---------------------------------------------------------------------
// 1) بوابة رابط الوسائط المستخرَج للمنصات الخمس
// ---------------------------------------------------------------------

private fun downloadQueryParam(url: String, name: String): String? {
    val query = url.trim().substringAfter('?', "").substringBefore('#')
    if (query.isEmpty()) return null
    for (pair in query.split('&')) {
        if (pair.startsWith("$name=")) {
            return pair.substringAfter('=').takeIf { it.isNotEmpty() }
        }
    }
    return null
}

private val ARCHIVE_MEDIA_EXTENSIONS = setOf(
    "mp4", "m4v", "webm", "mov",
    "mp3", "m4a", "ogg", "opus", "flac", "wav"
)

/**
 * هل هذا رابط ملف وسائط مستخرَج فعلاً من إحدى المنصات
 * الخمس التي يقع رابط ملفها على مضيف مصنَّف منصة؟
 *
 * القبول بالشكل الصارم وحده، لا بمجرد المضيف:
 * - Drive: نقطة التنزيل نفسها (`drive.usercontent.google.com`
 *   + `/download` + معرّف ملف صالح + `export=download`) —
 *   صفحة `/file/d/…/view` تبقى مرفوضة.
 * - Dropbox: ملف مشاركة بـ `dl=1` صراحة (صفحة المشاركة
 *   `dl=0` مرفوضة)، أو مضيف المحتوى المباشر
 *   `dl.dropboxusercontent.com`.
 * - Archive.org: `/download/<id>/<ملف بامتداد وسائط>` —
 *   صفحة `/details/…` مرفوضة.
 * - Streamable: نطاق CDN فرعي (لا `www`/`api`/الصفحة)
 *   ومسار `.mp4`.
 * - Reddit: `v.redd.it/<id>/<ملف>.mp4` حصراً — صفحة
 *   المنشور و`redd.it` مرفوضتان.
 *
 * https شرط في الكل، والمضيف يُطابَق كاملاً فلا يمرّ
 * `….evil.com` ولا حيلة معلومات المستخدم (`host@evil`).
 * رابط ملف مباشر بهذا الشكل ملصوق يدوياً يُقبَل أيضاً —
 * هو ملف وسائط عام على مضيف المنصة، لا صفحة، والعامل
 * يشمّ HTML قبل الحفظ كما في كل تنزيل مباشر.
 */
fun isExtractedPlatformMediaUrl(url: String): Boolean {
    val trimmed = url.trim()
    if (!trimmed.startsWith("https://", ignoreCase = true)) return false
    val host = extractUrlHost(trimmed) ?: return false
    val path = extractUrlPath(trimmed)
    val segments = path.split('/').filter { it.isNotEmpty() }
    val extension = mediaExtensionOf(segments.lastOrNull().orEmpty())
    return when {
        host == "drive.usercontent.google.com" ->
            path == "/download" &&
                extractGoogleDriveFileId(trimmed) != null &&
                downloadQueryParam(trimmed, "export") == "download"
        isHostOrSubdomain(host, "dropbox.com") ->
            isDropboxFileUrl(trimmed) &&
                downloadQueryParam(trimmed, "dl") == "1"
        host == "dl.dropboxusercontent.com" ||
            host.endsWith(".dl.dropboxusercontent.com") ->
            segments.isNotEmpty()
        isHostOrSubdomain(host, "archive.org") ->
            segments.size >= 3 && segments[0] == "download" &&
                extension in ARCHIVE_MEDIA_EXTENSIONS
        host.endsWith(".streamable.com") ->
            host != "www.streamable.com" &&
                host != "api.streamable.com" &&
                extension == "mp4"
        host == "v.redd.it" ->
            segments.size >= 2 && extension == "mp4"
        else -> false
    }
}

// ---------------------------------------------------------------------
// 2) اختيار خيار الفيديو/الصوت بصدق
// ---------------------------------------------------------------------

/** ملاحظة صادقة عند غياب خيار فيديو (المتاح صوت فقط). */
const val NO_VIDEO_OPTION_NOTE: String =
    "لا يوجد خيار فيديو في هذا الرابط — المتاح صوت فقط"

/** ملاحظة صادقة عند غياب خيار صوت قابل للتنزيل/الفصل. */
const val NO_AUDIO_OPTION_NOTE: String =
    "لا يوجد خيار صوت في هذا الرابط — المتاح فيديو فقط"

/**
 * نتيجة اختيار زر الفيديو/الصوت: خيار فعلي من النوع
 * المطلوب، أو غياب صادق بسبب يُعرَض ويُعطِّل الزر.
 */
sealed interface DownloadKindChoice {
    data class Available(
        val url: String,
        val sizeBytes: Long = -1L,
        /** مصدر فيديو يُفصَل صوته إلى .m4a بعد الاكتمال. */
        val needsAudioSplit: Boolean = false,
        /** صوت DASH المنفصل المصاحب لخيار فيديو (للدمج). */
        val audioUrl: String? = null,
        val needsAudioMux: Boolean = false,
        val expiresAtMs: Long = 0L,
        /** جودة الخيار المختار — هدف درجة HLS عند العامل. */
        val quality: FacebookVideoQuality? = null,
        /**
         * الجولة 17 — هوية الوسيط المختار من وسائط متعددة
         * (تسميته «فيديو 2»/اسم مقطع Archive)؛ تُحفَظ في
         * عنصر التنزيل فيعود الاستئناف لنفس الوسيط لا
         * الأول. null لوسيط وحيد بلا تسمية.
         */
        val label: String? = null
    ) : DownloadKindChoice

    data class Unavailable(val reason: String) : DownloadKindChoice
}

/** امتدادات لا يفصل `MediaExtractor`+`MediaMuxer` صوتها إلى m4a بثقة. */
private val UNSPLITTABLE_EXTENSIONS = setOf(
    "m3u8", "webm", "mkv", "avi", "flv", "mpg", "mpeg",
    "ts", "m2ts", "vob"
)

private val IMAGE_EXTENSIONS = setOf(
    "jpg", "jpeg", "png", "webp", "gif", "avif", "bmp"
)

private fun urlPathExtension(url: String): String =
    mediaExtensionOf(
        extractUrlPath(url).split('/').lastOrNull { it.isNotEmpty() }
            .orEmpty()
    )

/** هل رابط الخيار صورة (منشور صورة إنستغرام مثلاً) لا فيديو ولا صوت؟ */
fun isImageMediaUrl(url: String): Boolean =
    urlPathExtension(url) in IMAGE_EXTENSIONS

/**
 * هل يصلح رابط فيديو مصدراً لفصل الصوت إلى .m4a؟
 * حاويات MP4 العائلة (mp4/m4v/mov/3gp) ورابط بلا امتداد
 * معروف (تيك توك/Drive — المحتوى MP4 تقدّمي بطبيعته)
 * تصلح؛ HLS وwebm/mkv وأمثالها والصورة والصوت الصريح لا.
 * فشل الفصل نفسه يبقى مُعلَناً بتنبيه ولا يُخفى.
 */
fun isAudioSplitSourceUrl(url: String): Boolean {
    val extension = urlPathExtension(url)
    return extension !in UNSPLITTABLE_EXTENSIONS &&
        extension !in IMAGE_EXTENSIONS &&
        extension !in MEDIA_AUDIO_EXTENSIONS &&
        // الجولة 22: صيغة بلا مستخرج (wmv/rm/wma) لا
        // يفصلها MediaExtractor أيضاً — ادعاء قابلية
        // الفصل كان وعداً كاذباً ينتهي بفشل بعد التنزيل.
        extension !in UNSUPPORTED_MEDIA_EXTENSIONS
}

private fun ResolvedMediaOption.toChoice(
    needsAudioSplit: Boolean = false
): DownloadKindChoice.Available = DownloadKindChoice.Available(
    url = url,
    sizeBytes = sizeBytes,
    needsAudioSplit = needsAudioSplit,
    audioUrl = audioUrl,
    needsAudioMux = needsAudioMux,
    expiresAtMs = expiresAtMs,
    quality = quality,
    label = label
)

/**
 * حصر الخيارات بوسيط واحد من وسائط متعددة مميزة بتسمية
 * (فيديوهات تغريدة/ألبوم Telegram/كاروسيل/مقاطع Archive):
 * المختار إن وُجد، وإلا أول وسيط — لا خلط درجات وسيطين
 * في اختيار واحد. تسمية واحدة أو لا تسميات → كما هي.
 */
private fun scopedToOneMedia(
    options: List<ResolvedMediaOption>,
    selected: ResolvedMediaOption?
): List<ResolvedMediaOption> {
    val scopedLabel = selected?.label?.takeIf { label ->
        options.any { it.label == label }
    } ?: options.firstOrNull { !it.label.isNullOrBlank() }?.label
    return if (scopedLabel != null &&
        options.any { it.label != null && it.label != scopedLabel }
    ) {
        options.filter { it.label == scopedLabel }
    } else {
        options
    }
}

/**
 * خيار زر «تحميل فيديو»: المختار إن كان فيديو فعلاً، وإلا
 * الافتراضي من خيارات الفيديو وحدها. خيارات صوت فقط
 * (SoundCloud/Bandcamp/ملف صوتي) أو صورة → غياب صادق،
 * لا تنزيل صوت مصنَّفاً فيديو أبداً. الجولة 17: الحصر
 * بوسيط واحد كزر الصوت — افتراضي بلا اختيار من أول
 * وسيط لا أعلى درجة في وسيط آخر.
 */
fun videoDownloadChoice(
    options: List<ResolvedMediaOption>,
    selected: ResolvedMediaOption? = null
): DownloadKindChoice {
    val options = scopedToOneMedia(options, selected)
    val video = options.filter {
        it.quality != FacebookVideoQuality.AUDIO_ONLY &&
            !isImageMediaUrl(it.url)
    }
    if (video.isEmpty()) {
        return DownloadKindChoice.Unavailable(NO_VIDEO_OPTION_NOTE)
    }
    val chosen = video.firstOrNull { it.url == selected?.url }
        ?: selectDefaultQualityOption(video)
        ?: video.first()
    return chosen.toChoice()
}

/**
 * خيار زر «تحميل صوت» بالأفضلية: خيار صوت فقط صريح، ثم
 * صوت DASH المنفصل المصاحب لخيار فيديو (ريديت/فيسبوك —
 * يُنزَّل وحده بلا فيديو)، ثم أصغر فيديو قابل لفصل صوته
 * إلى .m4a عند الاكتمال (فيُحذَف الفيديو الوسيط ولا يبقى
 * في مكتبة الصوت). لا شيء من ذلك (HLS/webm وحده، صورة)
 * → غياب صادق.
 */
fun audioDownloadChoice(
    options: List<ResolvedMediaOption>,
    selected: ResolvedMediaOption? = null
): DownloadKindChoice {
    // الجولة 16: أعمال مميزة بتسمية (فيديوهات متعددة/
    // ألبوم) — زر الصوت من العمل المختار، وإلا الأول،
    // لا أول صوت في القائمة من عمل آخر.
    val options = scopedToOneMedia(options, selected)
    options.firstOrNull {
        it.quality == FacebookVideoQuality.AUDIO_ONLY
    }?.let { return it.toChoice() }
    options.firstOrNull { !it.audioUrl.isNullOrBlank() }?.let { option ->
        return DownloadKindChoice.Available(
            url = option.audioUrl!!,
            // حجم خيار الفيديو ليس حجم صوته — غير معروف بصدق.
            sizeBytes = -1L,
            expiresAtMs = option.expiresAtMs,
            label = option.label
        )
    }
    val splittable = options.filter {
        it.quality != FacebookVideoQuality.AUDIO_ONLY &&
            isAudioSplitSourceUrl(it.url)
    }
    val source = audioSourceOption(splittable)
        ?: return DownloadKindChoice.Unavailable(NO_AUDIO_OPTION_NOTE)
    return source.toChoice(needsAudioSplit = true)
}

/** توفر زرّي الفيديو/الصوت لرابط مباشر مفحوص (بلا خيارات محلولة). */
data class DirectKindAvailability(
    val video: Boolean,
    val audio: Boolean,
    val audioNeedsSplit: Boolean,
    val note: String?
)

/**
 * رابط مباشر نوعه مكتشَف من الفحص: الصوتي لا يُنزَّل فيديو
 * أبداً، والفيديو يُنزَّل صوتاً فقط إن كان قابلاً للفصل
 * (نوع MIME أولاً، ثم امتداد الرابط).
 */
fun directDownloadKindAvailability(
    url: String,
    detectedMediaType: MediaType,
    mimeType: String?
): DirectKindAvailability {
    // الجولة 22: تحذير صيغة غير مدعومة يسبق ملاحظة
    // النوع — التنزيل يبقى متاحاً، والوعد الكاذب
    // بالتشغيل داخل التطبيق وحده يُمنع.
    val formatWarning = unsupportedFormatWarning(url, mimeType)
    if (detectedMediaType == MediaType.AUDIO) {
        return DirectKindAvailability(
            video = false,
            audio = true,
            audioNeedsSplit = false,
            note = listOfNotNull(
                formatWarning, NO_VIDEO_OPTION_NOTE
            ).joinToString(" • ")
        )
    }
    val mime = mimeType?.substringBefore(';')?.trim()?.lowercase()
    val splittable = when (mime) {
        "video/mp4", "video/quicktime", "video/3gpp", "video/x-m4v" ->
            true
        "video/webm", "video/x-matroska", "video/mpeg",
        "application/x-mpegurl", "application/vnd.apple.mpegurl" ->
            false
        else -> isAudioSplitSourceUrl(url)
    }
    return DirectKindAvailability(
        video = true,
        audio = splittable,
        audioNeedsSplit = splittable,
        note = listOfNotNull(
            formatWarning,
            if (splittable) null else NO_AUDIO_OPTION_NOTE
        ).joinToString(" • ").ifBlank { null }
    )
}

/**
 * توفر الزرين لرابط غير مفحوص بعد (أزرار الاحتياط): الحكم
 * من امتداد المسار وحده؛ المجهول يبقى متاحاً للزرين لأن
 * الفحص/بوابة المنصة يحسمانه، والمعروف نوعه لا يُصنَّف عكسه.
 */
fun uninspectedKindAvailability(url: String): DirectKindAvailability {
    val extension = urlPathExtension(url)
    return when {
        extension in IMAGE_EXTENSIONS -> DirectKindAvailability(
            video = false,
            audio = false,
            audioNeedsSplit = false,
            note = "هذا الرابط صورة — لا فيديو ولا صوت فيه"
        )
        extension in MEDIA_AUDIO_EXTENSIONS -> DirectKindAvailability(
            video = false,
            audio = true,
            audioNeedsSplit = false,
            note = NO_VIDEO_OPTION_NOTE
        )
        // الجولة 22: معروف النوع غير مدعوم — زرّ نوعه
        // وحده مع تحذير الصيغة، لا زرّان وادعاء فصل.
        extension in UNSUPPORTED_AUDIO_EXTENSIONS ->
            DirectKindAvailability(
                video = false,
                audio = true,
                audioNeedsSplit = false,
                note = listOfNotNull(
                    unsupportedFormatWarning(url),
                    NO_VIDEO_OPTION_NOTE
                ).joinToString(" • ")
            )
        extension in UNSUPPORTED_VIDEO_EXTENSIONS ->
            DirectKindAvailability(
                video = true,
                audio = false,
                audioNeedsSplit = false,
                note = listOfNotNull(
                    unsupportedFormatWarning(url),
                    NO_AUDIO_OPTION_NOTE
                ).joinToString(" • ")
            )
        extension in UNSPLITTABLE_EXTENSIONS -> DirectKindAvailability(
            video = true,
            audio = false,
            audioNeedsSplit = false,
            note = NO_AUDIO_OPTION_NOTE
        )
        else -> DirectKindAvailability(
            video = true,
            audio = true,
            audioNeedsSplit = isAudioSplitSourceUrl(url),
            note = null
        )
    }
}

/**
 * اسم ملف تنزيل صوتي بلا فصل: عنوان البطاقة ينتهي .mp4
 * (امتداد الفيديو الافتراضي) بينما الملف صوت فقط — يُسمَّى
 * .m4a بصدق. غير .mp4 يبقى كما هو.
 */
fun audioOnlyFileName(fileName: String): String =
    if (fileName.endsWith(".mp4", ignoreCase = true)) {
        fileName.dropLast(4) + ".m4a"
    } else {
        fileName
    }

/** اسم ملف .m4a الهدف لفصل الصوت: يُستبدَل امتداد الفيديو، وإلا يُلحَق. */
fun audioSplitTargetName(fileName: String): String {
    val extension = mediaExtensionOf(fileName)
    return if (extension in MEDIA_VIDEO_EXTENSIONS ||
        extension in UNSUPPORTED_VIDEO_EXTENSIONS
    ) {
        fileName.dropLast(extension.length + 1) + ".m4a"
    } else {
        "$fileName.m4a"
    }
}

// ---------------------------------------------------------------------
// 3) مرشحو الاستئناف حسب نوع العنصر
// ---------------------------------------------------------------------

/**
 * خيارات إعادة الاستخراج المرشحة لعنصر بنوعه: فيديو من
 * خيارات الفيديو وحدها؛ صوت من صوت فقط صريح، أو صوت
 * DASH المنفصل (محوَّلاً خيار صوت)، أو فيديو قابل للفصل.
 * بلا مرشح → null فيُعلَن الفشل بصدق ولا يُستأنَف بنوع آخر.
 */
fun resumeCandidateOptions(
    options: List<ResolvedMediaOption>,
    mediaType: MediaType
): List<ResolvedMediaOption> {
    if (mediaType == MediaType.VIDEO) {
        return options.filter {
            it.quality != FacebookVideoQuality.AUDIO_ONLY &&
                !isImageMediaUrl(it.url)
        }
    }
    val candidates = mutableListOf<ResolvedMediaOption>()
    for (option in options) {
        when {
            option.quality == FacebookVideoQuality.AUDIO_ONLY ->
                candidates += option
            !option.audioUrl.isNullOrBlank() -> candidates += option.copy(
                quality = FacebookVideoQuality.AUDIO_ONLY,
                url = option.audioUrl,
                sizeBytes = -1L,
                audioUrl = null,
                needsAudioMux = false
            )
            isAudioSplitSourceUrl(option.url) -> candidates += option
        }
    }
    return candidates.distinctBy { it.url }
}

/**
 * الجولة 17 — خيارات إعادة الاستخراج للوسيط نفسه الذي
 * بدأ التنزيل منه: هوية محفوظة (تسمية «فيديو 2»/اسم
 * مقطع) تُطابَق حرفياً فلا يعود الاستئناف للأول صامتاً؛
 * غيابها من النتيجة الجديدة (حُذف الوسيط أو تغيّر ترتيب
 * الألبوم) → null رفضٌ صادق عند المستدعي، لا بديل آخر.
 * بلا هوية محفوظة (وسيط وحيد أو عنصر قبل الجولة 17)
 * الخيارات كما هي.
 */
fun optionsForResumeIdentity(
    options: List<ResolvedMediaOption>,
    mediaLabel: String
): List<ResolvedMediaOption>? {
    val identity = mediaLabel.trim()
    if (identity.isEmpty()) return options
    val matched = options.filter { it.label?.trim() == identity }
    return matched.ifEmpty { null }
}

/** رسالة صادقة: الوسيط الذي بدأ التنزيل لم يعد في الرابط. */
fun resumeIdentityMissingMessage(mediaLabel: String): String =
    "لم يعد «${mediaLabel.trim()}» موجوداً في هذا الرابط — " +
        "لن يُستأنَف التنزيل بوسيط آخر. احذف التنزيل أو أعد فحص الرابط لاختيار وسيط من جديد."

/**
 * قرار استئناف واعٍ بنوع العنصر: الملف نفسه بتطابق
 * حجم وحيد لا لبس فيه يُستأنَف من الجزئي، وإلا اختيار
 * الزر نفسه لنوعه ويبدأ من الصفر بتنبيه (كما في
 * [genericResumeChoice] لكن بلا اختيار فيديو لعنصر
 * صوتي أو صوت لعنصر فيديو). البند 1273: درجتان
 * بالحجم الأصلي نفسه التباس لا دليل نفس ملف.
 */
fun resumeChoiceForMediaType(
    options: List<ResolvedMediaOption>,
    mediaType: MediaType,
    totalBytes: Long,
    bytesDownloaded: Long
): GenericResumeChoice? {
    val candidates = resumeCandidateOptions(options, mediaType)
    if (candidates.isEmpty()) return null
    if (bytesDownloaded > 0L) {
        uniqueSameSizeResumeOption(candidates, totalBytes)
            ?.let { return GenericResumeChoice.SameFile(it) }
    }
    val choice = if (mediaType == MediaType.VIDEO) {
        videoDownloadChoice(options)
    } else {
        audioDownloadChoice(options)
    }
    val chosen = when (choice) {
        is DownloadKindChoice.Available ->
            candidates.firstOrNull { it.url == choice.url }
                ?: ResolvedMediaOption(
                    quality = if (mediaType == MediaType.AUDIO) {
                        FacebookVideoQuality.AUDIO_ONLY
                    } else {
                        // جودة غير مقاسة — لا SD مدّعاة.
                        FacebookVideoQuality.UNKNOWN
                    },
                    url = choice.url,
                    sizeBytes = choice.sizeBytes,
                    audioUrl = choice.audioUrl,
                    needsAudioMux = choice.needsAudioMux,
                    expiresAtMs = choice.expiresAtMs,
                    label = choice.label
                )
        is DownloadKindChoice.Unavailable -> return null
    }
    return if (bytesDownloaded > 0L) {
        GenericResumeChoice.Restart(chosen)
    } else {
        GenericResumeChoice.SameFile(chosen)
    }
}

// ---------------------------------------------------------------------
// 4) سجل فصل/دمج الصوت المعلَّق (بلا استدعاء ذاتي)
// ---------------------------------------------------------------------

/**
 * فصل الصوت المعلَّق (معرّف التنزيل → اسم .m4a الهدف) ودمج
 * صوت DASH المعلَّق (المعرّف → رابط الصوت) في الذاكرة؛
 * الحفظ في التفضيلات عند المستدعي فينجوان من موت العملية،
 * والاستهلاك يقرأ الذاكرة أولاً ثم المحفوظ ويمسحه.
 * التسجيل كتابة في الخريطة فعلاً — كان في ViewModel يستدعي
 * نفسه لا نهائياً فينهار أي تنزيل يحتاج فصلاً/دمجاً.
 */
class PendingAudioWorkRegistry {
    private val splits = mutableMapOf<String, String>()
    private val muxes = mutableMapOf<String, String>()

    fun registerSplit(id: String, m4aName: String) {
        splits[id] = m4aName
    }

    fun registerMux(id: String, audioUrl: String) {
        muxes[id] = audioUrl
    }

    /** قراءة بلا استهلاك — المعالجة تُستهلَك عند الإنهاء فقط. */
    fun peekSplit(id: String, persisted: () -> String?): String? =
        splits[id] ?: persisted()

    fun peekMux(id: String, persisted: () -> String?): String? =
        muxes[id] ?: persisted()

    fun consumeSplit(
        id: String,
        persisted: () -> String?,
        clearPersisted: () -> Unit
    ): String? {
        val value = splits.remove(id) ?: persisted()
        clearPersisted()
        return value
    }

    fun consumeMux(
        id: String,
        persisted: () -> String?,
        clearPersisted: () -> Unit
    ): String? {
        val value = muxes.remove(id) ?: persisted()
        clearPersisted()
        return value
    }
}
