package com.example.media

/**
 * الجولة 13 (حزمة B) — «إعادة التحميل بصيغة أخرى» (أمر علي
 * 2026-12-12 21:36): لكل عنصر محمَّل خيار يُعيد فحص رابطه
 * الأصلي ويعرض الصيغ المتاحة (فيديو/صوت/جودة أخرى)،
 * والاختيار يُنشئ نسخة إضافية مستقلة بجانب الأصلية —
 * الأصلية لا تُستبدَل ولا تُمسّ ملفاً ولا صفاً.
 *
 * هذا الملف دروز نقية فقط (لا شبكة ولا Android): اختيار
 * الرابط القابل لإعادة الفحص، بناء خيارات الصيغة من نتيجة
 * الفحص القائمة (`LinkInspectionResult`)، اسم ملف النسخة
 * الجديدة المميَّز عن الأصلية، ورسائل التعذّر الصادقة.
 * الفحص نفسه والتنزيل نفسه يمران بآليتي التطبيق القائمتين
 * (`setDownloadUrl`/`requestDownload`) فلا مسار ثانٍ.
 */

/** رسالة صادقة: العنصر المحمَّل بلا رابط أصلي محفوظ أصلاً. */
const val REDOWNLOAD_NO_SOURCE_NOTE: String =
    "لا يوجد رابط أصلي محفوظ لهذا العنصر — تعذّرت إعادة التحميل بصيغة أخرى. النسخة الحالية كما هي."

/**
 * البند 107 — رابط إعادة التحميل من عنصر مكتبة: رابط
 * العنصر المحفوظ إن كان http(s)، وإلا أصل صف تنزيله
 * ثم رابطه المباشر. تمرير رابط العنصر خاماً كان يعلّق
 * الحوار على «جارٍ الفحص» إن لم يكن http(s).
 */
fun redownloadSourceForItem(
    itemSourceUrl: String,
    downloadOriginUrl: String?,
    downloadUrl: String?
): String? = redownloadableSourceUrl(itemSourceUrl, "")
    ?: redownloadableSourceUrl(
        downloadOriginUrl.orEmpty(), downloadUrl.orEmpty()
    )

/** حالة حوار إعادة التحميل — درز نقي (البند 107). */
enum class RedownloadDialogState {
    FAILURE_NOTE,
    INSPECTING,
    /** انتهى الفحص بلا نتيجة مطابقة: فشل صريح لا تعليق. */
    INSPECTION_FAILED,
    OPTIONS
}

fun resolveRedownloadDialogState(
    failureNote: String?,
    isInspecting: Boolean,
    hasMatchingInspection: Boolean
): RedownloadDialogState = when {
    !failureNote.isNullOrBlank() ->
        RedownloadDialogState.FAILURE_NOTE
    isInspecting -> RedownloadDialogState.INSPECTING
    !hasMatchingInspection ->
        RedownloadDialogState.INSPECTION_FAILED
    else -> RedownloadDialogState.OPTIONS
}

/** رسالة صادقة: فُحص الرابط لكن لا صيغة قابلة للتحميل فيه. */
const val REDOWNLOAD_NO_FORMAT_NOTE: String =
    "لا توجد صيغة أخرى قابلة للتحميل في الرابط الأصلي الآن — النسخة الحالية كما هي."

/**
 * الرابط الذي يُعاد فحصه لإعادة التحميل: رابط صفحة المنصة
 * الأصلي أولاً (يُعاد الاستخراج منه فتتجدد الروابط
 * الموقَّعة)، وإلا رابط التنزيل نفسه (رابط ملف مباشر —
 * إعادة فحصه تعطي خيارات نوعه). لا http(s) → null فيُعلَن
 * التعذّر بصدق بدل فحص رابط ميت الشكل. رابط موقَّع منتهٍ
 * بلا أصل يُفحَص فيفشل الفحص نفسه برسائله الصادقة القائمة.
 */
fun redownloadableSourceUrl(originUrl: String, downloadUrl: String): String? {
    val origin = originUrl.trim()
    if (origin.startsWith("http://", true) ||
        origin.startsWith("https://", true)
    ) {
        return origin
    }
    val direct = downloadUrl.trim()
    if (direct.startsWith("http://", true) ||
        direct.startsWith("https://", true)
    ) {
        return direct
    }
    return null
}

/**
 * هل عنصر المكتبة هذا محمَّل من التطبيق (فيُعرض له خيار
 * إعادة التحميل)؟ معرّف `dl_<id>` أو فئة «التحميلات» أو
 * رابط مصدر محفوظ. ملف محلي ممسوح وبث مضاف يدوياً لا
 * يُعرض لهما الخيار — ليسا «عنصراً محمَّلاً».
 */
fun isDownloadedLibraryItem(item: MediaItemData): Boolean =
    item.id.startsWith("dl_") ||
        item.category == "التحميلات" ||
        item.sourceUrl.isNotBlank()

/**
 * خيار صيغة واحد في حوار إعادة التحميل: كل ما يحتاجه
 * `requestDownload` لبدء نسخة جديدة مستقلة، واسم الملف
 * المميَّز يُبنى بـ [redownloadFileName].
 */
data class RedownloadFormatOption(
    /** وصف الصيغة للمستخدم («جودة عالية (HD)»، «صوت فقط»…). */
    val label: String,
    val mediaType: MediaType,
    val url: String,
    val sizeBytes: Long = -1L,
    val audioUrl: String? = null,
    val needsAudioMux: Boolean = false,
    val needsAudioSplit: Boolean = false,
    val expiresAtMs: Long = 0L,
    /** جودة الصيغة — هدف درجة HLS عند العامل. */
    val quality: FacebookVideoQuality? = null,
    /** امتداد ملف النسخة الجديدة بصدق حسب محتواها الفعلي. */
    val fileExtension: String,
    /**
     * الجولة 17 — هوية الوسيط من وسائط متعددة (تسميته؛
     * "" لوسيط وحيد) تُحفَظ في النسخة الجديدة فيستأنف
     * نفس الوسيط لا الأول.
     */
    val mediaLabel: String = ""
)

/**
 * خيارات الصيغة من نتيجة فحص الرابط الأصلي:
 * - خيارات محلولة (منصة): كل جودة فيديو خياراً، وخيار
 *   صوت واحد (صريح/منفصل/فصل — [audioDownloadChoice])
 *   إن وُجد فعلاً. خيار الصوت الصريح لا يتكرر مرتين.
 * - رابط مباشر: فيديو و/أو صوت حسب
 *   [directDownloadKindAvailability] — صوتي لا يُعرض
 *   فيديو أبداً، وفيديو غير قابل للفصل لا يُعرض صوتاً.
 * - فحص فاشل/مرفوض → لا خيارات (الرسالة في
 *   [redownloadFailureMessage]).
 */
fun redownloadFormatOptions(
    inspection: LinkInspectionResult
): List<RedownloadFormatOption> {
    if (!inspection.errorNote.isNullOrBlank() ||
        !inspection.refusalReason.isNullOrBlank() ||
        inspection.isSupportedPlatformPage &&
        inspection.resolvedOptions.isEmpty()
    ) {
        return emptyList()
    }
    if (inspection.resolvedOptions.isNotEmpty()) {
        val options = mutableListOf<RedownloadFormatOption>()
        for (option in inspection.resolvedOptions) {
            if (option.quality == FacebookVideoQuality.AUDIO_ONLY ||
                isImageMediaUrl(option.url)
            ) {
                continue
            }
            options += RedownloadFormatOption(
                // الجولة 17: اسم الوسيط في الوصف عند التعدد
                // فلا تتشابه صيغ وسيطين في الحوار.
                label = listOfNotNull(
                    option.label?.takeIf { it.isNotBlank() },
                    "فيديو — ${resolvedOptionQualityLabel(option)}"
                ).joinToString(" — "),
                mediaType = MediaType.VIDEO,
                url = option.url,
                sizeBytes = option.sizeBytes,
                audioUrl = option.audioUrl,
                needsAudioMux = option.needsAudioMux,
                expiresAtMs = option.expiresAtMs,
                quality = option.quality,
                // الجولة 22: امتداد الخيار نفسه بصدق —
                // webm من Archive/Drive كان يُسمّى mp4
                // كاذباً في نسخة إعادة التحميل.
                fileExtension = resolvedMediaExtension(
                    option.url, isAudio = false
                ),
                mediaLabel = option.label.orEmpty()
            )
        }
        val audio = audioDownloadChoice(inspection.resolvedOptions)
        if (audio is DownloadKindChoice.Available) {
            options += RedownloadFormatOption(
                label = "صوت فقط",
                mediaType = MediaType.AUDIO,
                url = audio.url,
                sizeBytes = audio.sizeBytes,
                needsAudioSplit = audio.needsAudioSplit,
                expiresAtMs = audio.expiresAtMs,
                quality = audio.quality,
                // فصلٌ فعلي ينتج m4a، وصوت صريح يبقى
                // بامتداده (flac/opus/mp3 لا m4a كاذبة).
                fileExtension = if (audio.needsAudioSplit) {
                    "m4a"
                } else {
                    resolvedMediaExtension(
                        audio.url, isAudio = true
                    )
                },
                mediaLabel = audio.label.orEmpty()
            )
        }
        return options
    }
    val kinds = directDownloadKindAvailability(
        inspection.url,
        inspection.detectedMediaType,
        inspection.mimeType
    )
    val options = mutableListOf<RedownloadFormatOption>()
    if (kinds.video) {
        options += RedownloadFormatOption(
            label = "فيديو",
            mediaType = MediaType.VIDEO,
            url = inspection.url,
            sizeBytes = inspection.contentLengthBytes,
            fileExtension = directExtension(inspection, "mp4")
        )
    }
    if (kinds.audio) {
        options += RedownloadFormatOption(
            label = "صوت فقط",
            mediaType = MediaType.AUDIO,
            url = inspection.url,
            sizeBytes = if (kinds.audioNeedsSplit) {
                -1L
            } else {
                inspection.contentLengthBytes
            },
            needsAudioSplit = kinds.audioNeedsSplit,
            fileExtension = if (kinds.audioNeedsSplit) {
                "m4a"
            } else {
                directExtension(inspection, "mp3")
            }
        )
    }
    return options
}

/** امتداد الرابط المباشر نفسه إن عُرف، وإلا الافتراضي لنوعه. */
private fun directExtension(
    inspection: LinkInspectionResult,
    fallback: String
): String {
    val fromName = mediaExtensionOf(inspection.suggestedFileName)
    if (fromName.isNotBlank() && fromName.length <= 5) return fromName
    val path = extractUrlPath(inspection.url)
    val fromUrl = mediaExtensionOf(
        path.split('/').lastOrNull { it.isNotEmpty() }.orEmpty()
    )
    return fromUrl.takeIf { it.isNotBlank() && it.length <= 5 } ?: fallback
}

/**
 * رسالة تعذّر إعادة التحميل من نتيجة الفحص، أو null إن
 * وُجدت صيغ فعلاً. سبب الرفض الدقيق وملاحظة خطأ الفحص
 * يُعرضان كما هما (رسائل التطبيق الصادقة القائمة)، وغياب
 * أي صيغة بلا سبب آخر → [REDOWNLOAD_NO_FORMAT_NOTE].
 */
fun redownloadFailureMessage(
    inspection: LinkInspectionResult
): String? {
    if (redownloadFormatOptions(inspection).isNotEmpty()) return null
    return inspection.refusalReason?.takeIf { it.isNotBlank() }
        ?: inspection.errorNote?.takeIf { it.isNotBlank() }
        ?: REDOWNLOAD_NO_FORMAT_NOTE
}

/**
 * هل نتيجة الفحص هذه لطلب إعادة التحميل نفسه؟ الفحص
 * يمرّ بحالة `linkInspection` المشتركة، فلو لصق
 * المستخدم رابطاً آخر أثناء فتح الحوار لا تُعرض خيارات
 * رابطه تحت عنوان العنصر المحمَّل. المطابقة على رابط
 * الفحص أو أصله أو رابطه المحلول، مع تجاهل ترقية
 * http→https التي يجريها الفحص لروابط المنصات.
 */
fun redownloadInspectionMatches(
    sourceUrl: String,
    inspection: LinkInspectionResult
): Boolean {
    fun normalize(url: String): String = url.trim()
        .replaceFirst("http://", "https://", ignoreCase = true)
        .trimEnd('/')
    val source = normalize(sourceUrl)
    return listOf(
        inspection.url,
        inspection.originUrl,
        inspection.resolvedUrl.orEmpty()
    ).any { it.isNotBlank() && normalize(it) == source }
}

/**
 * اسم ملف النسخة الجديدة: عنوان الأصلية بلا امتداد +
 * وصف الصيغة بين قوسين + امتداد الصيغة — فتتميز النسختان
 * في المكتبة ومجلد التنزيلات ولا يصطدم اسم الجديد باسم
 * الأصلية فيُستبدَل ملفها. عنوان فارغ/مخترَع → «تحميل».
 */
fun redownloadFileName(
    originalTitle: String,
    option: RedownloadFormatOption
): String {
    val trimmed = originalTitle.trim()
    val extension = mediaExtensionOf(trimmed)
    var base = if (extension.isNotBlank() && extension.length <= 5) {
        trimmed.dropLast(extension.length + 1).trim()
    } else {
        trimmed
    }
    // إعادة تحميل نسخة سبق تمييزها بصيغة («العنوان (صوت
    // فقط)») لا تراكم الأقواس: تُنزَع لاحقة صيغة معروفة
    // واحدة من آخر الاسم قبل إضافة الصيغة الجديدة. قوس
    // أصلي في العنوان («محاضرة (الجزء الأول)») لا يُمسّ.
    val suffixStart = base.lastIndexOf(" (")
    if (suffixStart > 0 && base.endsWith(")")) {
        val suffix = base.substring(suffixStart + 2, base.length - 1)
        if (suffix == "صوت فقط" || suffix == "فيديو" ||
            suffix.startsWith("فيديو —")
        ) {
            base = base.substring(0, suffixStart).trim()
        }
    }
    return "${base.ifBlank { "تحميل" }} (${option.label}).${option.fileExtension}"
}
