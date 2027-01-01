package com.example.media

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * مصدر واحد للحقيقة لتصنيف الوسائط (البندان 132 و146 و131، v1.0.8).
 *
 * المشكلة قبل هذا الملف: منطق تصنيف الوسائط كان مكرراً في ثلاثة أماكن
 * بثلاث نسخ مختلفة — قوائم الامتدادات في `FolderScan.kt`، وكشف الفيديو
 * في `MediaPlayerViewModel.importMultipleFilesAsPlaylist` (mp4/mkv/webm
 * فقط، فكان `.mov`/`.avi`/`.flv`/`.3gp` يُصنَّف صوتاً)، وخريطة MIME في
 * `DownloadWorker.resolveMimeType` (بلا flac/opus/mka/wma/aiff/mov/avi/
 * flv/3gp، فكان `.flac` يُسجَّل بنوع `audio/mpeg` الخاطئ). أي إضافة
 * صيغة جديدة كانت تتطلب تعديل ثلاثة أماكن، وكان أحدها يُنسى حتماً.
 *
 * القاعدة الآن: أي كود يحتاج امتداداً أو نوع MIME أو تصنيف وسائط
 * يستدعي الدوال هنا، ولا يعيد كتابة أي قائمة بنفسه. إضافة صيغة جديدة
 * تعني سطراً واحداً في القائمة/الخريطة أدناه، فيسري على المسح
 * والاستيراد والتنزيل معاً.
 *
 * الملف خالٍ تماماً من واجهات Android (لا `Uri` ولا `Context`)،
 * فيُختبر باختبارات وحدة عادية دون Robolectric — انظر
 * `MediaClassificationTest`. تحليل المضيف/السلطة يمرّ بـ
 * `HttpUrl` من OkHttp نفسه (مهمة 2025) فلا يختلف حكم
 * البوابة عن وجهة الطلب الفعلية.
 */

/**
 * امتدادات الصوت التي يشغّلها محرك Media3 الحالي فعلاً
 * (الجولة 22 حزمة E — قياس الصيغ النادرة): مستخرجات
 * `DefaultExtractorsFactory` في media3-extractor 1.5.1
 * كما هي في AAR المنشور (Mp4/Matroska/Ogg/Wav/Mp3/
 * Flac/Adts/Amr/Ac3/Ac4/Ps/Ts/Flv/Avi) بلا امتداد
 * FFmpeg وبلا وضع عارضات امتداد. `wma`/`aiff` خرجا من
 * هنا: لا مستخرج ASF ولا AIFF في المحرك، فبقاؤهما
 * «مقبولين» كان وعد تشغيل كاذباً ينتهي برسالة «محذوف
 * أو تالف». مكانهما الآن [UNSUPPORTED_AUDIO_EXTENSIONS]:
 * يبقيان مصنَّفين صوتاً وظاهرين في المكتبة (لا اختفاء
 * صامتاً من المسح) مع تحذير صريح قبل التنزيل ورسالة
 * صيغة صادقة عند فشل التشغيل. وانضم مدعوم فعلي كان
 * غائباً: `amr`/`awb` (AmrExtractor — تسجيلات صوتية
 * قديمة)، `m4b`/`3ga` (حاوية MP4)، `oga` (Ogg)،
 * `weba` (WebM صوتي).
 */
val MEDIA_AUDIO_EXTENSIONS: Set<String> = setOf(
    "mp3", "m4a", "wav", "aac", "flac", "ogg",
    "opus", "mka", "amr", "awb", "m4b", "oga",
    "weba", "3ga"
)

/**
 * امتدادات الفيديو التي يشغّلها المحرك فعلاً. `avi`
 * و`flv` مدعومتا حاوية في Media3 1.5.1 (AviExtractor/
 * FlvExtractor في الافتراضي) — الفشل فيهما عند حدوثه
 * ترميز داخلي قديم (DivX/Sorenson) لا حاوية، ورسالة
 * الخطأ تفرّق بينهما الآن. وانضم `m4v` (MP4) و
 * `ts`/`m2ts` (MPEG-TS) و`vob` (MPEG-PS).
 */
val MEDIA_VIDEO_EXTENSIONS: Set<String> = setOf(
    "mp4", "mkv", "mov", "webm",
    "avi", "flv", "3gp", "mpg", "mpeg",
    "m4v", "ts", "m2ts", "vob"
)

/**
 * صيغ صوت معروفة النوع بلا مستخرج في محرك Media3
 * الحالي (لا FFmpeg): ASF/WMA وRealAudio وAIFF وAPE
 * وDSD وMusepack وWavPack وTTA وCAF وMIDI (لا تبعية
 * midi) وSpeex. تُصنَّف صوتاً وتظهر في المكتبة، لكن
 * لا تُوعَد بالتشغيل: تحذير قبل التنزيل ورسالة صيغة
 * عند المحاولة. ملف مموّه الاسم (MP3 بامتداد .wma)
 * قد يعمل بشمّ المحتوى — لذلك لا منع من المحاولة.
 */
val UNSUPPORTED_AUDIO_EXTENSIONS: Set<String> = setOf(
    "wma", "aiff", "aif", "ape", "dsf", "dff",
    "mpc", "wv", "tta", "shn", "tak", "caf",
    "mid", "midi", "ra", "ram", "spx", "ofr",
    "dts"
)

/** صيغ فيديو معروفة النوع بلا مستخرج: ASF/WMV وRealVideo. */
val UNSUPPORTED_VIDEO_EXTENSIONS: Set<String> = setOf(
    "wmv", "asf", "rm", "rv"
)

/** كل امتداد صيغة معروفة غير مدعومة، صوتاً وفيديو. */
val UNSUPPORTED_MEDIA_EXTENSIONS: Set<String> =
    UNSUPPORTED_AUDIO_EXTENSIONS + UNSUPPORTED_VIDEO_EXTENSIONS

/** أنواع MIME لصيغ غير مدعومة ← تسمية الصيغة للتحذير. */
private val UNSUPPORTED_MIME_LABELS: Map<String, String> = mapOf(
    "audio/x-ms-wma" to "WMA",
    "video/x-ms-wmv" to "WMV",
    "video/x-ms-asf" to "ASF",
    "audio/x-ms-asf" to "ASF",
    "audio/vnd.rn-realaudio" to "RealAudio",
    "audio/x-pn-realaudio" to "RealAudio",
    "video/vnd.rn-realvideo" to "RealVideo",
    "application/vnd.rn-realmedia" to "RealMedia",
    "audio/aiff" to "AIFF",
    "audio/x-aiff" to "AIFF",
    "audio/x-ape" to "APE",
    "audio/x-dsf" to "DSF",
    "audio/midi" to "MIDI",
    "audio/x-midi" to "MIDI"
)

/**
 * تسمية صيغة غير مدعومة من اسم/رابط أو نوع MIME، أو
 * null إن لم تكن معروفة غير مدعومة. نوع MIME أولاً
 * (رابط بلا امتداد من خادم يعلن WMA يُحذَّر منه)، ثم
 * امتداد المسار بعد تجريد الاستعلام.
 */
fun unsupportedFormatLabel(
    fileNameOrUrl: String?,
    mimeType: String? = null
): String? {
    val mime = mimeType?.substringBefore(';')?.trim()?.lowercase()
    if (mime != null) {
        UNSUPPORTED_MIME_LABELS[mime]?.let { return it }
    }
    val name = fileNameOrUrl.orEmpty()
        .substringBefore('?').substringBefore('#')
        .substringAfterLast('/')
    val extension = mediaExtensionOf(name)
    return if (extension in UNSUPPORTED_MEDIA_EXTENSIONS) {
        extension.uppercase()
    } else {
        null
    }
}

/**
 * تحذير صريح قبل تنزيل صيغة لا يعملها المشغّل، أو
 * null لغيرها. التنزيل نفسه يبقى متاحاً (الملف قد
 * يُشغَّل بتطبيق آخر أو يُحوَّل) — الممنوع هو الوعد
 * الكاذب بأنه سيعمل هنا.
 */
fun unsupportedFormatWarning(
    fileNameOrUrl: String?,
    mimeType: String? = null
): String? = unsupportedFormatLabel(fileNameOrUrl, mimeType)?.let { label ->
    "تنبيه: صيغة $label لا يعملها مشغّل التطبيق — " +
        "سيُنزَّل الملف لكن تشغيله يحتاج تطبيقاً آخر أو تحويله"
}

/**
 * نوع MIME لكل امتداد معروف. هذه الخريطة هي المرجع الوحيد الذي
 * يستخدمه `DownloadWorker` عند تسجيل ملف منزَّل في MediaStore.
 * لا توجد خريطة ثانية في أي مكان آخر.
 * النطاق هنا خريطة التصنيف (امتداد ← نوع MIME) فقط؛ أما تسمية الملف
 * من نوع MIME في `extractFileName` فتفوَّض إلى [extensionForMimeType]
 * أدناه (البند 156)، فلا تعيش خريطة MIME→امتداد ثانية في أي مكان.
 */
val EXTENSION_MIME_TYPES: Map<String, String> = mapOf(
    // صوت
    "mp3" to "audio/mpeg",
    "m4a" to "audio/mp4",
    "aac" to "audio/aac",
    "wav" to "audio/wav",
    "ogg" to "audio/ogg",
    "flac" to "audio/flac",
    "opus" to "audio/opus",
    "mka" to "audio/x-matroska",
    // الجولة 22: مدعوم فعلي انضم، وغير مدعوم يبقى
    // بنوعه الصحيح حتى يُسجَّل في MediaStore بصدق
    // لا بنوع MP3/MP4 كاذب.
    "amr" to "audio/amr",
    "awb" to "audio/amr-wb",
    "m4b" to "audio/x-m4b",
    "oga" to "audio/ogg",
    "weba" to "audio/webm",
    "3ga" to "audio/3gpp",
    "wma" to "audio/x-ms-wma",
    "aiff" to "audio/aiff",
    "aif" to "audio/aiff",
    "ape" to "audio/x-ape",
    "dsf" to "audio/x-dsf",
    "mid" to "audio/midi",
    "midi" to "audio/midi",
    "ra" to "audio/vnd.rn-realaudio",
    "ram" to "audio/x-pn-realaudio",
    // فيديو
    "mp4" to "video/mp4",
    "mkv" to "video/x-matroska",
    "mov" to "video/quicktime",
    "webm" to "video/webm",
    "avi" to "video/x-msvideo",
    "flv" to "video/x-flv",
    "3gp" to "video/3gpp",
    // v1.0.12 (F4): `mpg`/`mpeg` صيغة MPEG-1/2 القياسية
    // (video/mpeg) — ExoPlayer يدعم حاوية MPEG-PS، فلا سبب
    // يمنعها من المكتبة بعد اليوم؛ بانضمامها هنا يسري الدعم
    // على المسح والاستيراد والتنزيل معاً (القاعدة الواحدة
    // أعلاه)، وresolveMimeTypeForFile لم يعد يسقط على
    // video/mp4 لملف .mpg بلا نوع من الخادم. قد يكون التقديم
    // (seek) في MPEG-PS تقريبياً لا دقيقاً — قيد الحاوية
    // نفسها، لا قيد التطبيق.
    "mpg" to "video/mpeg",
    "mpeg" to "video/mpeg",
    "m4v" to "video/x-m4v",
    "ts" to "video/mp2t",
    "m2ts" to "video/mp2t",
    "vob" to "video/x-ms-vob",
    "wmv" to "video/x-ms-wmv",
    "asf" to "video/x-ms-asf",
    "rm" to "video/vnd.rn-realvideo",
    "rv" to "video/vnd.rn-realvideo"
)

/** امتداد اسم ملف بصيغة صغيرة، أو "" إن لم يكن له امتداد. */
fun mediaExtensionOf(fileName: String): String =
    fileName.substringAfterLast('.', "").lowercase()

/**
 * الجولة 13 (تدقيق P1) — امتداد ملف خيار محلول من رابط
 * الخيار نفسه إن كان امتداد وسائط معروفاً (webm/flac/mp3
 * من Archive/Bandcamp/Drive لا تُسمّى mp4/m4a كذباً)،
 * وإلا الافتراضي بنوع الخيار.
 */
fun resolvedMediaExtension(url: String, isAudio: Boolean): String {
    val extension = mediaExtensionOf(
        extractUrlPath(url).split('/').lastOrNull { it.isNotEmpty() }
            .orEmpty()
    )
    return if (extension in MEDIA_AUDIO_EXTENSIONS ||
        extension in MEDIA_VIDEO_EXTENSIONS ||
        // صيغة غير مدعومة تُسمّى بامتدادها الصادق
        // (wma/rm) لا m4a/mp4 كاذبة.
        extension in UNSUPPORTED_MEDIA_EXTENSIONS
    ) {
        extension
    } else if (isAudio) {
        "m4a"
    } else {
        "mp4"
    }
}

/** نوع MIME المقابل لامتداد ما، أو null إن كان الامتداد غير معروف. */
fun mimeTypeForExtension(extension: String): String? =
    EXTENSION_MIME_TYPES[extension.lowercase()]

/**
 * البند 156 — الخريطة العكسية (نوع MIME ← امتداد)، مشتقة من
 * [EXTENSION_MIME_TYPES] نفسها فلا تنحرف نسختان أبداً، مع أسماء
 * بديلة شائعة لا امتداد مقابل لها في الخريطة الأمامية
 * (`audio/webm` و`audio/x-wav` و`video/mpeg` و`audio/mp3`)
 * حتى لا يتراجع سلوك قديم كان يطابقهما بالسلسلة النصية. يعيد null لنوع غير معروف.
 * يزيل معاملات النوع (`audio/flac; charset=…`) ويقارن دون حساسية
 * لحالة الأحرف. يستخدمه `extractFileName` عند تسمية رابط بلا اسم
 * ملف، فلا يُسمَّى رابط `audio/flac` بامتداد `.mp4` بعد اليوم.
 */
private val MIME_EXTENSION_TYPES: Map<String, String> =
    EXTENSION_MIME_TYPES.entries.associate { (ext, mime) -> mime to ext } + mapOf(
        "audio/webm" to "webm",
        "audio/x-wav" to "wav",
        // v1.0.11 (N2): نوعا MIME شائعان بلا امتداد مقابل في الخريطة
        // الأمامية. `video/mpeg` هو نوع MPEG-1/2 القياسي وامتداده
        // الصحيح `mpg` — كان قبل هذا يعود null فيسقط على الاحتياطي
        // `mp4` في `extractFileName` فيُسمَّى الملف بامتداد حاوية
        // خاطئ؛ و`audio/mp3` هو النوع الشائع الفعلي لملفات MP3 لدى
        // كثير من الخوادم (القياسي `audio/mpeg` موجود أصلاً أعلاه).
        // ملاحظة: لا يُضاف `mpg`/`mpeg` إلى قوائم امتدادات المكتبة
        // هنا — هذا الإصلاح يصحّح تسمية التنزيل فقط، ودعم صيغة
        // جديدة في المكتبة قرار منفصل لم يُتخذ بعد.
        // v1.0.12 (F4): اتُّخذ القرار — أُضيف `mpg`/`mpeg` إلى
        // MEDIA_VIDEO_EXTENSIONS وEXTENSION_MIME_TYPES أعلاه
        // (ExoPlayer يدعم MPEG-PS)، فالتعليق أعلاه صار تاريخياً
        // ويبقى شاهداً على أن الإضافة كانت قراراً لا سهواً.
        "video/mpeg" to "mpg",
        "audio/mp3" to "mp3",
        // الجولة 22: أنواع مشتركة بين امتدادين — التسمية
        // من MIME تعود للامتداد الأصلي لا للمنضم لاحقاً
        // (oga/m2ts/aif/midi/rv لا تسرق تسمية ogg/ts/
        // aiff/mid/rm).
        "audio/ogg" to "ogg",
        "video/mp2t" to "ts",
        "audio/aiff" to "aiff",
        "audio/midi" to "mid",
        "video/vnd.rn-realvideo" to "rm"
    )

/** امتداد نوع MIME ما، أو null إن كان النوع غير معروف. */
fun extensionForMimeType(mimeType: String): String? {
    val clean = mimeType.substringBefore(';').trim().lowercase()
    if (clean.isEmpty()) return null
    return MIME_EXTENSION_TYPES[clean]
}

/**
 * البند 203 (v1.0.13) — امتداد احتياطي يحترم نوع الوسائط:
 * نوع MIME معروف أولاً (كما كان)، أما عند جهله فالامتداد من
 * نوع الوسائط نفسه لا من «mp4» دائماً — صوت بلا MIME معروف
 * يُسمَّى `.mp3` (حاوية الصوت التي يستخدمها التطبيق)، وفيديو
 * أو نوع غير معروف يُسمَّى `.mp4` كما كان. لا يُسمَّى ملف
 * صوتي أبداً بامتداد حاوية فيديو من هذا الاحتياطي.
 */
fun fallbackExtensionForMediaType(mimeType: String?, mediaType: MediaType?): String =
    mimeType?.let { extensionForMimeType(it) }
        ?: if (mediaType == MediaType.AUDIO) "mp3" else "mp4"

/**
 * البند 152 (v1.0.13) — المدة الإجمالية لقائمة بصياغة عربية:
 * «5 دقائق»، «ساعة واحدة 30 دقيقة»، «3 ساعات 20 دقيقة».
 * الثواني تُهمَل (أرضية الدقائق)؛ مدة صفر أو سالبة تعني
 * «0 دقيقة»، ومدة موجبة دون دقيقة تعني «أقل من دقيقة».
 * صيغ الجمع العربية: 1 «ساعة واحدة/دقيقة واحدة»، 2 «ساعتان/
 * دقيقتان»، 3–10 «ساعات/دقائق»، 11+ «ساعة/دقيقة» مع العدد.
 */
fun formatTotalDurationArabic(totalMs: Long): String {
    if (totalMs <= 0L) return "0 دقيقة"
    val totalMinutes = totalMs / 60000L
    if (totalMinutes <= 0L) return "أقل من دقيقة"
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    fun hourPart(h: Long): String = when (h) {
        1L -> "ساعة واحدة"
        2L -> "ساعتان"
        in 3L..10L -> "$h ساعات"
        else -> "$h ساعة"
    }
    fun minutePart(m: Long): String = when (m) {
        1L -> "دقيقة واحدة"
        2L -> "دقيقتان"
        in 3L..10L -> "$m دقائق"
        else -> "$m دقيقة"
    }
    return when {
        hours == 0L -> minutePart(minutes)
        minutes == 0L -> hourPart(hours)
        else -> "${hourPart(hours)} ${minutePart(minutes)}"
    }
}

/**
 * البند 231 (v1.0.15) — لاحقة المدة الإجمالية لقائمة تشغيل:
 * مدة صفر أو سالبة (كل المقاطع بلا مدة معروفة) تعني لا لاحقة
 * أصلاً — فلا يظهر «0 دقيقة» في بطاقة القائمة ولا في رأس
 * تفاصيلها؛ أي مدة موجبة تعني « • <صياغة `formatTotalDurationArabic`>».
 * الدرز الواحد المشترك لموقعي قوائم التشغيل؛ رؤوس الموسيقى
 * والفيديوهات خارج النطاق وتحتفظ بصياغتها كما هي.
 */
fun formatTotalDurationSuffix(totalMs: Long): String =
    if (totalMs <= 0L) "" else " • ${formatTotalDurationArabic(totalMs)}"

/**
 * البند 245 (v1.0.16) — رأس المكتبة: «<نص العدد>» + لاحقة
 * المدة، أو نص العدد وحده عندما تكون المدة الإجمالية مجهولة
 * (صفر/سالبة) — فلا يظهر «0 دقيقة» في رأسي الموسيقى
 * والفيديوهات. تركيب من سطر واحد فوق الدرز الموجود؛
 * `formatTotalDurationArabic` نفسه بلا مساس، فحالة الصفر
 * «0 دقيقة» في `TotalDurationFormatTest` تبقى كما هي.
 */
fun formatCountWithDurationSuffix(countText: String, totalMs: Long): String =
    countText + formatTotalDurationSuffix(totalMs)

/**
 * البند 234 (v1.0.15) — اسم نوع الوسائط بالعربية لبطاقة فحص
 * الرابط: «فيديو» أو «صوت» بدل الاسم الخام `VIDEO`/`AUDIO`،
 * سواء غاب MIME أم حضر.
 */
fun mediaTypeArabicLabel(mediaType: MediaType): String =
    if (mediaType == MediaType.AUDIO) "صوت" else "فيديو"

/**
 * يصنّف ملفاً من امتداده فقط. يعيد null لغير ملفات الوسائط.
 * الامتداد يُقارَن دون حساسية لحالة الأحرف.
 */
fun classifyMediaByExtension(fileName: String): MediaType? {
    return when (mediaExtensionOf(fileName)) {
        // غير المدعومة معروفة النوع: تُصنَّف وتظهر
        // (wma صوتاً وrm فيديو) بدل اختفاء صامت من
        // المسح أو تصنيف .ra فيديو افتراضياً في فحص
        // الرابط — والتحذير/رسالة الصيغة يمنعان وعد
        // التشغيل الكاذب.
        in MEDIA_AUDIO_EXTENSIONS,
        in UNSUPPORTED_AUDIO_EXTENSIONS -> MediaType.AUDIO
        in MEDIA_VIDEO_EXTENSIONS,
        in UNSUPPORTED_VIDEO_EXTENSIONS -> MediaType.VIDEO
        else -> null
    }
}

/**
 * الجولة 8 (ملاحظة كونان 2026-12-12 — cleartext العالمي):
 * كل المنصات المعروفة أعلاه تعمل https فقط، فلا سبب أن
 * يسافر رابط منصة ملصوق بصيغة http مكشوفاً — وخصوصاً رابط
 * فيسبوك الذي تُرفق به كوكيز جلسة المتصفح الداخلي. يُرقَّى
 * http إلى https للمنصات المعروفة فقط؛ رابط http مباشر
 * لملف أو HLS من مضيف لا نعرفه يبقى كما لصقه المستخدم،
 * لأن إلغاء cleartext عالمياً يكسر تنزيله ومتصفحه الداخلي
 * (لا توجد في Network Security Config صيغة «أي مضيف
 * يختاره المستخدم»). بلا مساس بأي رابط https.
 */
fun upgradeKnownPlatformToHttps(url: String): String {
    val trimmed = url.trim()
    if (!trimmed.startsWith("http://", ignoreCase = true)) return url
    if (detectExternalPlatform(trimmed) == null) return url
    return "https://" + trimmed.substring("http://".length)
}

/**
 * يصنّف ملفاً من اسمه ونوع MIME. نوع MIME أولاً (أدق عند توفّره)،
 * والامتداد احتياط عند غيابه أو عموميته (مثل application/octet-stream).
 * يعيد null لغير ملفات الوسائط.
 *
 * البند 146: مقارنة نوع MIME غير حساسة لحالة الأحرف — فـ `AUDIO/MPEG`
 * تُصنَّف صوتاً كما تُصنَّف `audio/mpeg`.
 */
fun classifyMedia(fileName: String, mimeType: String): MediaType? {
    // الجولة 25: قصّ فراغات/معاملات نوع MIME كما في
    // تصنيف حالات واتساب — « audio/mpeg» من مزوّد
    // كان يسقط للامتداد فيُصنَّف بغير نوعه المعلن.
    val lowerMime = mimeType.substringBefore(';').trim().lowercase()
    if (lowerMime.startsWith("audio/")) return MediaType.AUDIO
    if (lowerMime.startsWith("video/")) return MediaType.VIDEO
    return classifyMediaByExtension(fileName)
}

/**
 * هل هذا الملف فيديو؟ نوع MIME (غير حساس لحالة الأحرف) أولاً،
 * ثم الامتداد. يستخدمه الاستيراد المتعدد للملفات بدل قائمة
 * الامتدادات الثلاثة القديمة (mp4/mkv/webm) التي كانت تُسقط
 * `.mov`/`.avi`/`.flv`/`.3gp` إلى الصوت.
 * نوع MIME صوتي صريح يغلب الامتداد — ملف `.mpg` صوتي المحتوى
 * كان يُستورَد فيديو لأن الاحتياطي بالامتداد تجاهل نوع MIME
 * (إصلاح جولة المراجعة، QA §7 obs 1)؛ القاعدة هنا MIME-أولاً
 * كما في [classifyMedia]. نوع عام (`application/octet-stream`)
 * أو غائب يسقط على الامتداد كالسابق.
 */
fun isVideoFile(fileName: String, mimeType: String?): Boolean {
    val lowerMime = mimeType?.lowercase()
    if (lowerMime?.startsWith("video/") == true) return true
    if (lowerMime?.startsWith("audio/") == true) return false
    val extension = mediaExtensionOf(fileName)
    return extension in MEDIA_VIDEO_EXTENSIONS ||
        extension in UNSUPPORTED_VIDEO_EXTENSIONS
}

/**
 * يحلّ نوع MIME لملف منزَّل: نوع الخادم أولاً إن كان حقيقياً
 * (غير فارغ وغير `application/octet-stream`)، وإلا نوع الامتداد
 * من [EXTENSION_MIME_TYPES]، وإلا نوع احتياطي حسب نوع الوسائط
 * (صوت → `audio/mpeg`، فيديو → `video/mp4` — كما كان سلوك
 * `DownloadWorker` القديم).
 */
fun resolveMimeTypeForFile(
    fileName: String,
    serverMime: String?,
    mediaType: MediaType
): String {
    val server = serverMime?.trim()
    if (!server.isNullOrBlank() && !server.equals("application/octet-stream", ignoreCase = true)) {
        return server
    }
    mimeTypeForExtension(mediaExtensionOf(fileName))?.let { return it }
    return if (mediaType == MediaType.AUDIO) "audio/mpeg" else "video/mp4"
}

// ---------------------------------------------------------------------
// كشف صفحات المنصات الخارجية (البند 131)
// ---------------------------------------------------------------------

/**
 * مهمة 2025 (أمنية) — تحليل الرابط بمحلِّل OkHttp نفسه
 * (`HttpUrl`)، لا بتقطيع نصي يدوي. التقطيع القديم لم يُنهِ
 * السلطة عند الشرطة الخلفية، فصيغة
 * `https://attacker.example\@www.facebook.com/reel/123`
 * كانت تُقرأ مضيفها فيسبوك (معلومات مستخدم تنتهي عند `@`)
 * بينما OkHttp ينهي السلطة عند `\` ويرسل الطلب — مع
 * كوكيز الجلسة — إلى مضيف المهاجم. بالمثل اختلف الحكم
 * عند `@` متعددة ومنفذ غير صالح وتبويبات داخل الرابط.
 * الآن المضيف الذي تراه البوابات هو المضيف الذي يصله
 * الطلب حرفياً، ورابط لا يقبله OkHttp لا مضيف له هنا.
 * http/https فقط كما يقبل OkHttp؛ غيرهما null.
 */
private fun parseHttpUrl(url: String): HttpUrl? =
    url.trim().toHttpUrlOrNull()

/**
 * يستخرج مضيف (host) رابط ما دون الاعتماد على
 * `android.net.Uri`، ليبقى الكشف خالصاً وقابلاً لاختبار
 * الوحدة. يزيل المخطط ومعلومات المستخدم والمنفذ، ويعيد
 * المضيف بصيغة صغيرة (IPv6 بلا أقواس، IDN بصيغة
 * punycode كما يرسلها OkHttp)، أو null إن لم يكن للرابط
 * مضيف صالح عند OkHttp.
 */
fun extractUrlHost(url: String): String? =
    // مهمة 1977: النقطة الأخيرة في المضيف (youtube.com.)
    // هي المضيف نفسه عند DNS وOkHttp، لكنها تكسر مطابقة
    // النطاق حرفياً فلا يُكشف كمنصة ولا يُرقّى http منه.
    parseHttpUrl(url)?.host?.removeSuffix(".")?.ifBlank { null }

/**
 * الجولة 34 (حزمة B) — سلطة الرابط كاملة كما تُكتب في
 * URL: المضيف مع منفذه غير الافتراضي إن وُجد، وأقواس
 * IPv6 محفوظة (`example.org:8443`،
 * `[2001:db8::1]:8443`). منصات فدرالية
 * (Mastodon/PeerTube) تعيد بناء رابط واجهتها من مضيف
 * النسخة، وحذف المنفذ/الأقواس في [extractUrlHost] كان
 * يوجّه الطلب لمنفذ 443 أو يصنع URL غير صالح. منفذ غير
 * رقمي/خارج 1..65535 → null (يرفضه OkHttp أصلاً).
 * معلومات المستخدم تُحذف كما في [extractUrlHost]،
 * والمنفذ الافتراضي الصريح (`:443` لـ https) يُحذف
 * لأنه مكافئ تماماً لغيابه عند إعادة البناء.
 */
fun extractUrlAuthority(url: String): String? {
    val parsed = parseHttpUrl(url) ?: return null
    val host = parsed.host.removeSuffix(".").ifBlank { return null }
    val hostPart = if (':' in host) "[$host]" else host
    return if (parsed.port == HttpUrl.defaultPort(parsed.scheme)) {
        hostPart
    } else {
        "$hostPart:${parsed.port}"
    }
}

/**
 * مهمات 1550/1554/1555 — رابط https صالح عند OkHttp
 * نفسه (`HttpUrl`: مخطط ومضيف ومنفذ ومعلومات مستخدم
 * كما سيصلها الطلب حرفياً)، لا بادئة `https://` وحدها.
 * البادئة وحدها كانت تقبل أي مضيف غريب (ومضيفاً مخفياً
 * خلف `@` أو شرطة خلفية) في ردّ منصة مثبَّت على محتوى
 * آخر. معلومات مستخدم في الرابط مرفوضة أيضاً: روابط
 * الوسائط المشروعة من المنصات لا تحملها، ووجودها
 * تمويه مضيف كلاسيكي. يعيد الرابط المحلَّل أو null.
 */
internal fun parseHttpsUrl(url: String): HttpUrl? {
    // مهام 1658/2247: OkHttp يطوي الشرطات الزائدة،
    // فـhttps:///x.mp4 عنده مضيفه x.mp4 — سلطة خام
    // فارغة بعد https:// رابط بلا مضيف ويُرفض صراحة.
    val authority = url.trim()
        .substringAfter("://", "")
        .takeWhile { it != '/' && it != '?' && it != '#' && it != '\\' }
    if (authority.isEmpty()) return null
    val parsed = parseHttpUrl(url) ?: return null
    if (parsed.scheme != "https" ||
        parsed.username.isNotEmpty() ||
        parsed.password.isNotEmpty() ||
        parsed.host.isBlank()
    ) {
        return null
    }
    // مهمة 1977: نقطة أخيرة في المضيف (rutube.ru.) هي
    // المضيف نفسه؛ تُطبَّع في الرابط المعاد حتى لا تكسر
    // مطابقة النطاق عند المستدعين (Rutube/Spreaker/سلطة).
    return if (parsed.host.endsWith(".")) {
        parsed.newBuilder()
            .host(parsed.host.removeSuffix("."))
            .build()
    } else {
        parsed
    }
}

/**
 * هل رابط https على السلطة المتوقعة نفسها (مضيف+منفذ،
 * IPv6 بأقواسه)؟ للمنصات الفدرالية التي خادمها هو
 * نسخة المستخدم نفسها (PeerTube — مهمة 1550): ملف من
 * مضيف آخر، ولو https سليم الشكل، ليس ملف النسخة.
 * المنفذ الافتراضي الصريح (`:443`) مكافئ لغيابه عند
 * `HttpUrl` فلا يرفض رابطاً مشروعاً.
 */
internal fun isHttpsUrlOnAuthority(
    url: String,
    authority: String
): Boolean {
    val parsed = parseHttpsUrl(url) ?: return false
    val expected = parseHttpUrl("https://$authority/")
        ?: return false
    return parsed.host == expected.host.removeSuffix(".") &&
        parsed.port == expected.port
}

/** هل المضيف هو النطاق نفسه أو نطاق فرعي منه؟ (`x.com` أو `sub.x.com`). */
fun isHostOrSubdomain(host: String?, domain: String): Boolean {
    // مهمة 1977: نقطة أخيرة لا تصنع مضيفاً آخر.
    val lowerHost = host?.lowercase()?.removeSuffix(".") ?: return false
    return lowerHost == domain || lowerHost.endsWith(".$domain")
}

/**
 * يكشف رابط صفحة منصة خارجية (لا تدعم التحميل المباشر) من مضيفه،
 * لا من سلسلة نصية — البند 131.
 *
 * الخطأ القديم: `lower.contains("x.com")` كان يطابق أي سلسلة تحوي
 * `x.com`، فكانت روابط `box.com` و`firefox.com` (وأي مسار يحوي
 * `x.com`) تُرفض خطأً كصفحات X/Twitter. الآن يُطابَق المضيف فقط:
 * `x.com` أو `*.x.com` (وكذلك `twitter.com` / `*.twitter.com`
 * لأنهما المنصة نفسها)، ونفس القاعدة لبقية المنصات — فـ
 * `notyoutube.com` مثلاً لا تُحسب YouTube.
 *
 * التعيين نفسه كما كان: YouTube وInstagram وTikTok وFacebook
 * وX / Twitter — تغيّرت المطابقة فقط، لا المنصات.
 *
 * v1.0.21 (الشريحة 1): النطاقات المختصرة/البديلة — `fb.com`
 * فيسبوك، و`instagr.am` إنستغرام، و`youtube-nocookie.com`
 * يوتيوب — فتصل إلى بطاقة المنصة بدل بطاقة HTML العامة.
 * `t.co` لا يُصنَّف عمداً (C-8): يغلّف كل رابط خارجي من X
 * بما فيه ملف وسائط مباشر — يُحلّ أولاً (الشريحة 5) ثم
 * يُصنَّف المضيف المحلول.
 */
/**
 * الجولة 13 (تدقيق P1): مضيف Pinterest الحقيقي — نطاقات
 * الدول المعروفة حصراً. `host.startsWith("pinterest.")`
 * القديم كان يصنّف `pinterest.evil.com` منصة فيُجلَب منه
 * بترويسات متصفح. النطاق الفرعي اللغوي (`ar.pinterest.com`)
 * يمرّ عبر قاعدة النطاق الفرعي.
 */
fun isPinterestHost(host: String?): Boolean {
    val lower = host?.lowercase() ?: return false
    if (isHostOrSubdomain(lower, "pinterest.com")) return true
    val bare = lower.removePrefix("www.")
    return bare in PINTEREST_COUNTRY_HOSTS
}

private val PINTEREST_COUNTRY_HOSTS = setOf(
    "pinterest.co.uk", "pinterest.ca", "pinterest.com.au",
    "pinterest.de", "pinterest.fr", "pinterest.es",
    "pinterest.it", "pinterest.nl", "pinterest.se",
    "pinterest.dk", "pinterest.no", "pinterest.fi",
    "pinterest.pl", "pinterest.pt", "pinterest.com.br",
    "pinterest.com.mx", "pinterest.co.jp", "pinterest.co.kr",
    "pinterest.in", "pinterest.ie", "pinterest.nz",
    "pinterest.co.za", "pinterest.ch", "pinterest.at",
    "pinterest.be", "pinterest.cz", "pinterest.gr",
    "pinterest.hu", "pinterest.ro", "pinterest.cl",
    "pinterest.co", "pinterest.ph", "pinterest.id"
)

/** هل النص رابط http/https فعلاً؟ غيره ليس رابطاً يُنزَّل. */
fun isHttpUrlText(text: String): Boolean {
    val trimmed = text.trim()
    return trimmed.startsWith("http://", ignoreCase = true) ||
        trimmed.startsWith("https://", ignoreCase = true)
}

/**
 * البند 113 — رابط بث يُحفَظ في المكتبة: http(s) بمضيف
 * فعلي. نص حر أو file:// أو مخطط ناقص أو «https://»
 * بلا مضيف كان يصير عنصراً دائماً مكسوراً؛ يُرفَض في
 * الحوار قبل الحفظ، ويحرسه `addCustomMedia` أيضاً.
 */
fun isValidStreamUrl(text: String): Boolean =
    isHttpUrlText(text) && extractUrlHost(text.trim()) != null

fun detectExternalPlatform(url: String): String? {
    val host = extractUrlHost(url) ?: return null
    return when {
        isHostOrSubdomain(host, "youtube.com") || isHostOrSubdomain(host, "youtu.be") -> "YouTube"
        isHostOrSubdomain(host, "youtube-nocookie.com") -> "YouTube"
        isHostOrSubdomain(host, "instagram.com") || isHostOrSubdomain(host, "instagr.am") ||
            isHostOrSubdomain(host, "ig.me") -> "Instagram"
        isHostOrSubdomain(host, "tiktok.com") -> "TikTok"
        isHostOrSubdomain(host, "facebook.com") || isHostOrSubdomain(host, "fb.watch") ||
            isHostOrSubdomain(host, "fb.com") -> "Facebook"
        isHostOrSubdomain(host, "twitter.com") || isHostOrSubdomain(host, "x.com") -> "X / Twitter"
        // دعم جميع المنصات العامة (أمر علي 2026-12-12).
        isHostOrSubdomain(host, "t.me") || isHostOrSubdomain(host, "telegram.me") -> "Telegram"
        isHostOrSubdomain(host, "reddit.com") || isHostOrSubdomain(host, "redd.it") -> "Reddit"
        isHostOrSubdomain(host, "vimeo.com") -> "Vimeo"
        isHostOrSubdomain(host, "dailymotion.com") || isHostOrSubdomain(host, "dai.ly") -> "Dailymotion"
        isHostOrSubdomain(host, "soundcloud.com") -> "SoundCloud"
        isHostOrSubdomain(host, "pin.it") ||
            isPinterestHost(host) -> "Pinterest"
        isHostOrSubdomain(host, "snapchat.com") -> "Snapchat"
        isHostOrSubdomain(host, "threads.net") || isHostOrSubdomain(host, "threads.com") -> "Threads"
        // الجولة 5: توسعة المنصات — Archive.org.
        isHostOrSubdomain(host, "archive.org") -> "Archive.org"
        // الجولة 6: توسعة المنصات — Streamable.
        isHostOrSubdomain(host, "streamable.com") -> "Streamable"
        // الجولة 7: توسعة المنصات — Rumble وOK.ru.
        isHostOrSubdomain(host, "rumble.com") -> "Rumble"
        isHostOrSubdomain(host, "ok.ru") -> "OK.ru"
        // الجولة 8: توسعة المنصات — Imgur وKwai.
        // i.imgur.com رابط وسائط مباشر لا صفحة، فلا يُصنَّف.
        host == "imgur.com" || host == "www.imgur.com" -> "Imgur"
        isHostOrSubdomain(host, "kwai.com") ||
            isHostOrSubdomain(host, "kw.ai") -> "Kwai"
        // الجولة 9: توسعة المنصات — LinkedIn وBandcamp.
        isHostOrSubdomain(host, "linkedin.com") ||
            isHostOrSubdomain(host, "lnkd.in") -> "LinkedIn"
        isHostOrSubdomain(host, "bandcamp.com") -> "Bandcamp"
        // الجولة 10: توسعة المنصات — Google Drive (ملف عام).
        host == "drive.google.com" ||
            host == "drive.usercontent.google.com" ||
            host == "docs.google.com" -> "Google Drive"
        // الجولة 11: توسعة المنصات — Dropbox (ملف عام).
        isHostOrSubdomain(host, "dropbox.com") ||
            host == "dl.dropboxusercontent.com" ||
            host.endsWith(".dl.dropboxusercontent.com") -> "Dropbox"
        // الجولة 20 (حزمة B): توسعة المنصات — Bluesky.
        // مضيف الصفحة نفسه حصراً: video.bsky.app مضيف
        // وسائط مستخرَجة فلا يُصنَّف صفحة منصة فيرفضه
        // بدء التحميل (درس Imgur/الجولة 12).
        host == "bsky.app" || host == "www.bsky.app" -> "Bluesky"
        // الجولة 21 (حزمة B): توسعة المنصات — Mastodon.
        // نسخ فدرالية: نسخة معروفة أو صيغة حالة بمعرّف
        // ثلجي طويل على أي مضيف، والتحقق من واجهة
        // النسخة نفسها قبل الحلّ (MastodonExtractor).
        extractMastodonStatusRef(url) != null -> "Mastodon"
        // الجولة 23 (حزمة B): توسعة المنصات — PeerTube.
        // نسخ فدرالية: صيغة /w/<shortUUID> أو
        // /videos/watch/<uuid> على أي مضيف، والتحقق من
        // واجهة النسخة نفسها قبل الحلّ (PeerTubeExtractor).
        extractPeerTubeVideoRef(url) != null -> "PeerTube"
        // الجولة 24 (حزمة B): توسعة المنصات — Rutube.
        // مضيفه نفسه حصراً؛ الخاص يُكشف ليُرفض جداراً
        // صادقاً لا «ليس فيديو واحداً» (RutubeExtractor).
        host == "rutube.ru" || host == "www.rutube.ru" -> "Rutube"
        // الجولة 25 (حزمة B): توسعة المنصات — Coub.
        // مضيفه نفسه حصراً (CoubExtractor).
        host == "coub.com" || host == "www.coub.com" -> "Coub"
        // الجولة 26 (حزمة B): توسعة المنصات — HearThis
        // وBitChute وDTube، مضيفاتها نفسها حصراً
        // (HearThisBitChuteDTubeExtractors). نطاقات
        // وسائطها الفرعية (seed*.bitchute.com و
        // nas*.d.tube وstream*.hearthis.at) ملفات
        // مستخرَجة لا صفحات فلا تُصنَّف.
        host == "hearthis.at" || host == "www.hearthis.at" -> "HearThis"
        host == "bitchute.com" || host == "www.bitchute.com" -> "BitChute"
        host == "d.tube" || host == "www.d.tube" ||
            host == "play.d.tube" -> "DTube"
        // الجولة 27 (حزمة B): توسعة المنصات — VK Video
        // وVocaroo وiFunny، مضيفاتها نفسها حصراً
        // (VkVocarooIFunnyExtractors). نطاقات وسائطها
        // وواجهاتها (vkvd*.okcdn.ru وapi.vkvideo.ru
        // وmedia.vocaroo.com وimg.getfn.io) ملفات
        // مستخرَجة لا صفحات فلا تُصنَّف.
        host == "vk.com" || host == "www.vk.com" ||
            host == "m.vk.com" || host == "vk.ru" ||
            host == "www.vk.ru" || host == "vkvideo.ru" ||
            host == "www.vkvideo.ru" ||
            host == "m.vkvideo.ru" -> "VK Video"
        host == "vocaroo.com" || host == "www.vocaroo.com" ||
            host == "voca.ro" || host == "www.voca.ro" -> "Vocaroo"
        host == "ifunny.co" || host == "www.ifunny.co" -> "iFunny"
        // الجولة 28 (حزمة B): توسعة المنصات — Tenor
        // وAparat، مضيفاتها نفسها حصراً
        // (TenorAparatExtractors). نطاقات وسائطهما
        // (media*.tenor.com و*.asset.aparat.com)
        // ملفات مستخرَجة لا صفحات فلا تُصنَّف.
        host == "tenor.com" || host == "www.tenor.com" -> "Tenor"
        host == "aparat.com" || host == "www.aparat.com" -> "Aparat"
        // الجولة 29 (حزمة B): توسعة المنصات — Bilibili.
        // مضيف صفحته نفسه حصراً وb23.tv المختصر يُحلّ
        // توجيهه (ليس قانونياً)؛ نطاقات وسائطه
        // (*.bilivideo.com وhdslb.com) ملفات مستخرَجة
        // لا صفحات فلا تُصنَّف (BilibiliExtractor).
        host == "bilibili.com" || host == "www.bilibili.com" ||
            host == "m.bilibili.com" || host == "b23.tv" -> "Bilibili"
        // الجولة 30 (حزمة B): توسعة المنصات — Kick.
        // مضيفه نفسه حصراً؛ نطاق وسائطه
        // (clips.kick.com) ملفات مستخرَجة لا صفحات
        // فلا يُصنَّف (KickExtractor).
        host == "kick.com" || host == "www.kick.com" -> "Kick"
        // الجولة 31 (حزمة B): توسعة المنصات — Apple
        // Podcasts. مضيفها نفسه حصراً (وitunes القديم
        // بصيغة podcast)؛ مضيفات الناشرين التي تحمل
        // ملفات الحلقات ملفات مستخرَجة لا صفحات فلا
        // تُصنَّف (ApplePodcastsExtractor).
        host == "podcasts.apple.com" ||
            (host == "itunes.apple.com" &&
                extractUrlPath(url).contains("/podcast/")) ->
            "Apple Podcasts"
        // الجولة 32 (حزمة B): توسعة المنصات — Spreaker.
        // مضيف صفحتها ونطاقات لغتها حصراً؛ واجهتها
        // (api.spreaker.com) ووسائطها ملفات مستخرَجة
        // لا صفحات فلا تُصنَّف (SpreakerExtractor).
        isSpreakerPageHost(host) -> "Spreaker"
        // الجولة 33 (حزمة B): توسعة المنصات — Podbean.
        // مضيف برنامجها الفرعي وwww حصراً؛ وسائطها
        // (mcdn وs<رقم>) وfeed/ms/admin ملفات/خدمات
        // مستخرَجة لا صفحات فلا تُصنَّف
        // (PodbeanExtractor).
        isPodbeanPageHost(host) -> "Podbean"
        else -> null
    }
}

// ---------------------------------------------------------------------
// مركز التحميل v1.0.21 — دروز نقية (الشرائح 1–5 و7)
// ---------------------------------------------------------------------

/**
 * v1.0.21 (الشريحة 5) — حدود حلّ إعادة التوجيه المثبَّتة:
 * 5 قفزات كحد أقصى و10 ثوانٍ إجمالاً (مطابقةً لمهلة الفحص).
 */
const val MAX_LINK_REDIRECTS: Int = 5
const val LINK_RESOLVE_TIMEOUT_MS: Long = 10_000L

/**
 * v1.0.21 جولة إصلاح (QA شرط 3) — مهلة قفزة إعادة التوجيه
 * الواحدة من الميزانية المتبقية حتى الموعد النهائي: الفرق
 * بين الموعد والآن، مقيَّداً بصفر من الأسفل. 0 تعني «انتهت
 * الميزانية» — والمتصل يرمي قبل بناء العميل، لأن callTimeout
 * بقيمة 0 في OkHttp تعني «بلا مهلة» لا «مهلة صفر».
 */
internal fun redirectCallTimeoutMs(deadlineMs: Long, nowMs: Long): Long =
    (deadlineMs - nowMs).coerceAtLeast(0L)

/** v1.0.21 (الشريحة 2) — نص فشل الفحص الوحيد؛ لا يتسرب نص استثناء خام إلى الواجهة. */
const val PROBE_FAILURE_NOTE: String = "تعذّر الوصول إلى الرابط — تحقق من الاتصال وحاول مجدداً"

/**
 * v1.0.21 — يستخرج مسار رابط ما (من أول '/' بعد المضيف إلى
 * قبل '?' أو '#')، أو "" إن لم يكن له مسار. تحليل نصي خالص
 * (بلا Uri) ليبقى قابلاً لاختبار الوحدة.
 */
fun extractUrlPath(url: String): String {
    // مهمة 2025: السلطة تنتهي عند الشرطة الخلفية أيضاً
    // كما عند OkHttp، والشرطة الخلفية في المسار نفسه
    // فاصل مقاطع عنده — فمسار البوابة هو مسار الطلب.
    // العقد القديم محفوظ: "" بلا مسار، و"/" لمسار جذري
    // صريح، والنص الخام بلا فكّ ترميز.
    val afterScheme = url.trim().substringAfter("://", "")
    if (afterScheme.isEmpty()) return ""
    val slash = afterScheme.indexOfFirst {
        it == '/' || it == '\\' || it == '?' || it == '#'
    }
    if (slash < 0) return ""
    if (afterScheme[slash] == '?' || afterScheme[slash] == '#') return ""
    return afterScheme.substring(slash)
        .substringBefore('?').substringBefore('#')
        .replace('\\', '/')
}

/** v1.0.21 — سلسلة الاستعلام في رابط ما (بعد '?' وقبل '#')، أو "" إن غابت. */
private fun extractUrlQuery(url: String): String {
    // الاستعلام بعد '?' وقبل '#': '?' داخل الجزء
    // (fragment) ليس استعلاماً عند OkHttp فلا يُقرأ هنا.
    val afterScheme = url.trim().substringAfter("://", "")
        .substringBefore('#')
    return afterScheme.substringAfter('?', "")
}

/** v1.0.21 — هل يحمل استعلام الرابط معاملاً باسم ما بقيمة غير فارغة؟ */
private fun hasQueryParam(url: String, name: String): Boolean =
    extractUrlQuery(url).split('&').any {
        it == name || (it.startsWith("$name=") && it.substringAfter('=').isNotEmpty())
    }

/**
 * v1.0.21 (الشريحة 5) — مطابِق جدار تسجيل الدخول المثبَّت:
 * مضيف facebook.com (أو نطاق فرعي) ومساره /login.php أو
 * /login أو /login/… أو /checkpoint/… (و/login وحده
 * و/checkpoint وحده — نقطة النهاية نفسها بلا شرطة أخيرة).
 * يغطي أيضاً حالة عدم إعادة التوجيه (سلسلة تنتهي على رابط
 * تسجيل دخول) لأن الفحص يجري على الرابط النهائي نفسه.
 */
fun isFacebookLoginWallUrl(url: String): Boolean {
    val host = extractUrlHost(url) ?: return false
    if (!isHostOrSubdomain(host, "facebook.com")) return false
    val path = extractUrlPath(url)
    return path == "/login.php" || path == "/login" || path.startsWith("/login/") ||
        path == "/checkpoint" || path.startsWith("/checkpoint/")
}

/**
 * v1.0.21 (الشريحة 5) — هل الرابط رابط مشاركة مبهم الهوية
 * (facebook.com/share/… أو fb.watch/…)؟ هويته مخفية خلف
 * الرمز، لا منفية — فهو رابط فيديو حتى يُحلّ، لا «ليس فيديو
 * واحداً». يستخدمه حلّ إعادة التوجيه ليقرر تجربة GET عندما
 * لا يحرّك HEAD الرابط.
 */
fun isShareLinkUrl(url: String): Boolean {
    val host = extractUrlHost(url) ?: return false
    if (isHostOrSubdomain(host, "fb.watch")) return true
    if (!isHostOrSubdomain(host, "facebook.com")) return false
    return extractUrlPath(url).startsWith("/share/")
}

/**
 * v1.0.21 (الشريحة 5) — هل الرابط — بعد حلّه — فيديو واحد؟
 * المجموعة الموجبة المثبَّتة (RESEARCH §6.2) لفيسبوك:
 * /watch/ مع معامل v، أو /<صفحة>/videos/<id>، أو /reel/<id>،
 * أو رابط مشاركة/‎fb.watch (فيديو مبهم الهوية، انظر أعلاه).
 * لتيك توك: /@مستخدم/video/<id>؛ لإنستغرام: /p/ أو /reel/ أو
 * /reels/ أو /tv/؛ لـ X: /status/ أو /i/status/. أي شيء آخر
 * على مضيف منصة — صفحة ملف، ومجموعة، وقصة، وسوق — ليس
 * فيديو واحداً. يوتيوب لا يدخل هنا أبداً (رفضه (iii) يسبق
 * هذا الفحص)، وبلا منصة لا فيديو أصلاً.
 */
/**
 * هل يجوز إرفاق كوكيز جلسة فيسبوك بهذا الرابط؟ https ومضيف
 * `facebook.com` أو نطاق فرعي منه حصراً. أي مضيف آخر — ولو
 * حمل مساراً يشبه مسار فيديو فيسبوك — لا يستلم الكوكيز أبداً
 * (ثغرة كونان 2026-12-12: `next` خبيث كان يمرّر مضيف المهاجم).
 */
fun isFacebookCookieHost(url: String): Boolean {
    if (!url.trim().startsWith("https://", ignoreCase = true)) return false
    return isHostOrSubdomain(extractUrlHost(url), "facebook.com")
}

fun isCanonicalVideoUrl(platform: String?, url: String): Boolean {
    if (platform == null) return false
    val segments = extractUrlPath(url).split('/').filter { it.isNotEmpty() }
    return when (platform) {
        // المضيف شرط لا المسار وحده: رابط مهاجم بمسار /reel/
        // ليس فيديو فيسبوك (ثغرة كونان 2026-12-12).
        "Facebook" -> isShareLinkUrl(url) ||
            ((isHostOrSubdomain(extractUrlHost(url), "facebook.com") ||
                isHostOrSubdomain(extractUrlHost(url), "fb.com")) &&
                ((segments.firstOrNull() == "watch" && hasQueryParam(url, "v")) ||
                    (segments.size >= 3 && segments[1] == "videos") ||
                    (segments.size >= 2 && segments[0] == "reel")))
        "TikTok" -> segments.size >= 3 && segments[1] == "video"
        // اسم المستخدم قد يسبق نوع المنشور:
        // /<user>/reel/<code>/ كما يدعمه المستخرج.
        "Instagram" -> (segments.size >= 2 &&
            segments[0] in setOf("p", "reel", "reels", "tv")) ||
            (segments.size >= 3 &&
                segments[1] in setOf("p", "reel", "reels", "tv"))
        "X / Twitter" -> segments.size >= 3 && segments[1] == "status"
        // دعم جميع المنصات العامة (2026-12-12).
        // رابط Clip قانوني الشكل ليصل رسالة المقطع
        // الصادقة من المستخرج بدل رفض «ليس فيديو واحداً».
        "YouTube" -> extractYouTubeVideoId(url) != null ||
            isYouTubeClipUrl(url)
        "Telegram" -> telegramPostRef(url) != null ||
            isTelegramPrivatePostUrl(url)
        // الجولة 13 (تدقيق P1): `redd.it/<id>` معرّف منشور
        // لا فيديو — ليس قانونياً فيُحلّ توجيهه أولاً إلى
        // رابط المنشور، ولا يُبنى منه رابط DASH ميت.
        "Reddit" -> segments.contains("comments")
        "Vimeo" -> segments.any { it.all { c -> c.isDigit() } && it.length >= 6 }
        "Dailymotion" -> segments.firstOrNull() == "video" && segments.size >= 2 ||
            isHostOrSubdomain(extractUrlHost(url), "dai.ly")
        "SoundCloud" -> segments.size >= 2
        "Pinterest" -> segments.firstOrNull() == "pin" && segments.size >= 2 ||
            isHostOrSubdomain(extractUrlHost(url), "pin.it")
        "Snapchat" -> isSnapchatVideoUrl(url)
        "Threads" -> (segments.size >= 3 && segments[1] == "post") ||
            (segments.size >= 2 && segments[0] in setOf("share", "t"))
        "Archive.org" -> extractArchiveOrgIdentifier(url) != null
        "Streamable" -> extractStreamableId(url) != null
        "Rumble" -> isRumbleVideoUrl(url)
        "OK.ru" -> extractOkRuVideoId(url) != null
        "Imgur" -> extractImgurId(url) != null
        "Kwai" -> extractKwaiVideoId(url) != null
        "LinkedIn" -> isLinkedInPostUrl(url)
        "Bandcamp" -> isBandcampTrackUrl(url)
        "Google Drive" -> extractGoogleDriveFileId(url) != null
        "Dropbox" -> isDropboxFileUrl(url)
        "Bluesky" -> isBlueskyPostUrl(url)
        "Mastodon" -> isMastodonStatusUrl(url)
        "PeerTube" -> isPeerTubeVideoUrl(url)
        "Rutube" -> isRutubeVideoUrl(url)
        "Coub" -> isCoubVideoUrl(url)
        "HearThis" -> isHearThisTrackUrl(url)
        "BitChute" -> isBitChuteVideoUrl(url)
        "DTube" -> isDTubeVideoUrl(url)
        "VK Video" -> isVkVideoUrl(url)
        "Vocaroo" -> isVocarooRecordingUrl(url)
        "iFunny" -> isIFunnyPostUrl(url)
        "Tenor" -> isTenorGifUrl(url)
        "Aparat" -> isAparatVideoUrl(url)
        "Bilibili" -> isBilibiliVideoUrl(url)
        "Kick" -> isKickClipUrl(url)
        "Apple Podcasts" -> isApplePodcastsEpisodeUrl(url)
        "Spreaker" -> isSpreakerEpisodeUrl(url)
        "Podbean" -> isPodbeanEpisodeUrl(url)
        else -> false
    }
}

/**
 * v1.0.21 (الشريحة 5) — اختيار سبب الرفض من (المنصة، الرابط
 * المحلول) إلى النص العربي الدقيق. الترتيب مثبَّت: يوتيوب
 * أولاً (iii)، ثم جدار تسجيل الدخول، ثم «ليس فيديو واحداً»
 * (ii) لما خرج عن المجموعة الموجبة، ثم صفحة فيديو المنصة (i)
 * مع اسم المنصة. تُستدعى دائماً على الرابط المحلول لا
 * الملصوق — فإعادة توجيه عبر المنصات تعرض سبب المنصة
 * المحلولة (A7(iii)).
 */
fun selectPlatformRefusalReason(platform: String?, canonicalUrl: String): String {
    // يوتيوب لم يعد مرفوضاً (أمر علي 2026-12-12).
    if (isFacebookLoginWallUrl(canonicalUrl)) {
        return "هذا الرابط يحتاج تسجيل دخول في فيسبوك — التطبيق لا يطلب كلمة مرورك أبداً"
    }
    if (platform != null && !isCanonicalVideoUrl(platform, canonicalUrl)) {
        return "هذا الرابط ليس فيديو واحداً — الصق رابط الفيديو نفسه"
    }
    if (platform != null) {
        return "هذا رابط صفحة فيديو على $platform — تعذّر استخراجه الآن، أعد فحص الرابط بعد قليل."
    }
    return "هذا رابط صفحة فيديو على منصة خارجية — تعذّر استخراجه الآن، أعد فحص الرابط بعد قليل."
}

/**
 * v1.0.21 (الشريحة 7) — هل تبدو أول البايتات HTML؟ فحص
 * بادئة غير حساس لحالة الأحرف بعد تجاهل فراغات البداية
 * وعلامة BOM: '<' متبوعة بحرف (وسم: html/head/body/…) أو
 * بـ '!' (إعلان: <!doctype/…) تعني HTML؛ '<' وحيدة (قطعة
 * أولى من بايت واحد) تعني وسماً أيضاً — فلا صيغة وسائط
 * تبدأ بـ '<'. أي شيء آخر — بايتات MP4/MP3، وفراغ، و'<' متبوعة
 * بغير حرف ('<3') — ليس HTML.
 */
fun looksLikeHtml(bytes: ByteArray): Boolean {
    var i = 0
    if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
        i = 3
    }
    while (i < bytes.size) {
        val b = bytes[i]
        if (b == ' '.code.toByte() || b == '\t'.code.toByte() || b == '\r'.code.toByte() || b == '\n'.code.toByte()) {
            i++
        } else {
            break
        }
    }
    if (i >= bytes.size || bytes[i] != '<'.code.toByte()) return false
    if (i + 1 >= bytes.size) return true
    val next = bytes[i + 1]
    if (next == '!'.code.toByte()) return true
    return (next in 'A'.code.toByte()..'Z'.code.toByte()) ||
        (next in 'a'.code.toByte()..'z'.code.toByte())
}

/**
 * v1.0.21 (الشريحة 3) — تقاطع مجموعتي الحزم: معالِجو الرابط
 * المحدد الذين هم أيضاً معالِجو رابط http عام (أي المتصفحات)،
 * بترتيب الاستعلام المحدد وبلا تكرار. CATEGORY_BROWSABLE
 * وحدها لا تستبعد تطبيق فيسبوك — هذا التقاطع هو ما يفعل.
 */
fun selectBrowserPackages(
    genericPackages: List<String>,
    specificPackages: List<String>
): List<String> {
    val generic = genericPackages.toSet()
    return specificPackages.filter { it in generic }.distinct()
}

/**
 * v1.0.21 (الشريحة 5) — حلّ موقع إعادة توجيه (Location)
 * بالنسبة لرابط الأساس: مطلق كما هو، أو نسبي للمضيف ('/…')،
 * أو نسبي للمخطط ('//…')، أو نسبي لمسار الأساس ('reel/5').
 */
fun resolveRedirectLocation(baseUrl: String, location: String): String {
    // مهمة 2025: الحلّ بمحلِّل OkHttp نفسه — السلطة
    // اليدوية القديمة لم تنهِ عند الشرطة الخلفية ولم
    // تحسم النقاط (`../`) كما يفعل الطلب الفعلي، وكل
    // قفزة تُفحص بوابة الكوكيز بعدها على ناتج هذا الحلّ.
    val trimmed = location.trim()
    val resolved = parseHttpUrl(baseUrl)?.resolve(trimmed)
    return resolved?.toString() ?: trimmed
}
