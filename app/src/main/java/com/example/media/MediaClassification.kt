package com.example.media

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
 * `MediaClassificationTest`.
 */

/** امتدادات الصوت المقبولة (كانت في `FolderScan.kt:21-38`). */
val MEDIA_AUDIO_EXTENSIONS: Set<String> = setOf(
    "mp3", "m4a", "wav", "aac", "flac", "ogg",
    "opus", "mka", "wma", "aiff"
)

/** امتدادات الفيديو المقبولة (كانت في `FolderScan.kt:21-38`). */
val MEDIA_VIDEO_EXTENSIONS: Set<String> = setOf(
    "mp4", "mkv", "mov", "webm",
    "avi", "flv", "3gp", "mpg", "mpeg"
)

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
    "wma" to "audio/x-ms-wma",
    "aiff" to "audio/aiff",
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
    "mpeg" to "video/mpeg"
)

/** امتداد اسم ملف بصيغة صغيرة، أو "" إن لم يكن له امتداد. */
fun mediaExtensionOf(fileName: String): String =
    fileName.substringAfterLast('.', "").lowercase()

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
        "audio/mp3" to "mp3"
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
        in MEDIA_AUDIO_EXTENSIONS -> MediaType.AUDIO
        in MEDIA_VIDEO_EXTENSIONS -> MediaType.VIDEO
        else -> null
    }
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
    val lowerMime = mimeType.lowercase()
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
    return mediaExtensionOf(fileName) in MEDIA_VIDEO_EXTENSIONS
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
 * يستخرج مضيف (host) رابط ما دون الاعتماد على `android.net.Uri`،
 * ليبقى الكشف خالصاً وقابلاً لاختبار الوحدة. يزيل المخطط ومعلومات
 * المستخدم والمنفذ، ويعيد المضيف بصيغة صغيرة، أو null إن لم يكن
 * للرابط مضيف صالح.
 */
fun extractUrlHost(url: String): String? {
    val afterScheme = url.trim().substringAfter("://", "")
    if (afterScheme.isEmpty()) return null
    val authority = afterScheme
        .substringBefore('/')
        .substringBefore('?')
        .substringBefore('#')
    if (authority.isBlank()) return null
    // أزل معلومات المستخدم (user@host) ثم المنفذ (host:port).
    val hostPort = authority.substringAfter('@', authority)
    val host = if (hostPort.startsWith("[")) {
        hostPort.substringBefore(']')
            .removePrefix("[")
            .ifBlank { return null }
    } else {
        hostPort.substringBefore(':')
    }
    return host.lowercase().ifBlank { null }
}

/** هل المضيف هو النطاق نفسه أو نطاق فرعي منه؟ (`x.com` أو `sub.x.com`). */
fun isHostOrSubdomain(host: String?, domain: String): Boolean {
    val lowerHost = host?.lowercase() ?: return false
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
 */
fun detectExternalPlatform(url: String): String? {
    val host = extractUrlHost(url) ?: return null
    return when {
        isHostOrSubdomain(host, "youtube.com") || isHostOrSubdomain(host, "youtu.be") -> "YouTube"
        isHostOrSubdomain(host, "instagram.com") -> "Instagram"
        isHostOrSubdomain(host, "tiktok.com") -> "TikTok"
        isHostOrSubdomain(host, "facebook.com") || isHostOrSubdomain(host, "fb.watch") -> "Facebook"
        isHostOrSubdomain(host, "twitter.com") || isHostOrSubdomain(host, "x.com") -> "X / Twitter"
        else -> null
    }
}
