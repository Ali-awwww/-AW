package com.example.media

enum class MediaType {
    VIDEO,
    AUDIO
}

data class MediaItemData(
    val id: String,
    val title: String,
    val artistOrDesc: String,
    val mediaUri: String,
    val artworkUri: String,
    val durationMs: Long = 0L,
    val mediaType: MediaType = MediaType.AUDIO,
    val category: String = "General",
    val isFavorite: Boolean = false,
    val isLocal: Boolean = false,
    val subtitleUri: String? = null,
    /**
     * v1.0.19 (528) — الفنان وحده، بلا ألبوم (الألبوم يبقى
     * في `artistOrDesc` «فنان — ألبوم» للعرض). للفيديو ""
     * دائماً — وصفه وصفٌ لا فنان. فارغ إن غاب الفنان.
     */
    val artist: String = "",
    /**
     * v1.0.19 (528) — وقت أول ظهور للعنصر في المكتبة
     * (مللي ثانية منذ الحقبة) — أساس فرز «الأحدث»
     * (تعريف Poweramp: تاريخ الإضافة إلى المكتبة، لا
     * `mtime` الملف). 0 = غير مسجّل (عنصر من مكتبة ما
     * قبل الترقية) فيُفرَز أخيراً تحت «الأحدث».
     */
    val addedAtMs: Long = 0L,
    /**
     * v1.0.20 (557) — الألبوم وحده (كان مطوياً في
     * `artistOrDesc` «فنان — ألبوم» للعرض). للفيديو ""
     * دائماً — الفيديو بلا ألبوم ولا تجميع. فارغ إن غاب
     * الألبوم، فيُستبعَد العنصر من عرض الألبومات.
     */
    val album: String = "",
    /**
     * v1.0.20 (557) — رقم المقطع في ألبومه (1…n)؛ 0 =
     * غير معروف (بلا وسم، أو عمود TRACK صفر) فيُفرَز
     * أخيراً داخل الألبوم. من عمود MediaStore TRACK أو
     * من وسم الملف عند الاستيراد.
     */
    val trackNumber: Int = 0,
    /**
     * v1.0.20 (557) — رقم القرص في الألبوم متعدد
     * الأقراص (1…n)؛ 0 = غير معروف — وهو الافتراضي
     * قصداً (اتفاق الشفرة «0 = غير معروف» في كل مكان:
     * `addedAtMs` و`durationMs`)، لا 1: فكّ ترميز
     * TRACK الخام 5 يعطي قرص 0، فتخزين 1 في الترحيل
     * كان سيجعل الصفوف القديمة تخالف مسحها الجديد.
     * الفرز يعامل 0 كقرص 1 (`sortAlbumTracks`).
     */
    val discNumber: Int = 0,
    /**
     * مجلد الشخص — اسم قناة/صفحة/حساب المصدر كما عرفته
     * المنصة عند التنزيل (فيسبوك/إنستغرام/تيك توك)؛ "" إن
     * لم يُعرَف (ملف محلي، تنزيل قديم، رابط مباشر). إشارة
     * تجميع في «مجلد الشخص» — لا يُخترَع أبداً.
     */
    val sourceChannel: String = "",
    /**
     * مجلد الشخص — المسار النسبي لمجلد الملف كما قرأه مسح
     * MediaStore (`RELATIVE_PATH`، مثل
     * `Download/الشيخ سمير مصطفى/`)؛ "" إن لم يُعرَف.
     * بدونه كان مقطع المسح (`content://media/...`) بلا
     * مجلد أصلاً فتضيع إشارة المجلد كلها.
     */
    val folderPath: String = "",
    /**
     * الجولة 13 (حزمة B) — الرابط الأصلي القابل لإعادة
     * الفحص لعنصر محمَّل (صفحة المنصة، أو رابط الملف
     * المباشر)؛ "" لملف محلي أو تنزيل قديم لم يُحفَظ أصله.
     * أساس «إعادة التحميل بصيغة أخرى»: يبقى مع عنصر
     * المكتبة بعد خروج صف التنزيل من قائمة الـ 50.
     */
    val sourceUrl: String = "",
    /**
     * الجولة 21 (حزمة D) — وسوم معدّلة يدوياً داخل
     * التطبيق، حقلاً حقلاً: null = لم يُحرَّر هذا
     * الحقل فيتبع مصدره (مسح MediaStore يعيد كتابته)،
     * وقيمة (ولو فارغة للفنان/الألبوم/الوصف) = تحرير
     * صريح يصمد بعد إعادة المسح — المصالحة تطبّقه فوق
     * وسوم المسح الجديد. العنوان اليدوي لا يكون فارغاً
     * أبداً (التحرير يرفضه). تعبر Room (v11) وJSON
     * القوائم/السجل/النسخ الاحتياطي كما تعبر بقية
     * الحقول، فلا يضيع تحرير عند تغيير الهاتف.
     */
    val manualTitle: String? = null,
    val manualArtist: String? = null,
    val manualAlbum: String? = null,
    val manualDescription: String? = null
)

data class PlaylistCheckpoint(
    val playlistId: String,
    val trackId: String,
    val trackTitle: String,
    val positionMs: Long,
    val durationMs: Long = 0L,
    val updatedAt: Long = System.currentTimeMillis()
)

data class Playlist(
    val id: String,
    val name: String,
    val description: String = "",
    val items: List<MediaItemData> = emptyList(),
    val checkpoint: PlaylistCheckpoint? = null,
    val sourceTreeUri: String? = null
)

data class PlaybackHistoryEntry(
    val item: MediaItemData,
    val lastPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playedAt: Long = System.currentTimeMillis()
)

data class ABLoopState(
    val pointAMs: Long? = null,
    val pointBMs: Long? = null,
    val isActive: Boolean = false
)

data class TrackOption(
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val language: String,
    val isSelected: Boolean
)

enum class RepeatState {
    OFF,
    ALL,
    ONE
}

enum class SleepTimerMode {
    OFF,
    DURATION,
    END_OF_TRACK
}

enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    PAUSED,
    /**
     * الجولة 14 (تدقيق P1): التنزيل وصل لكن معالجة
     * الصوت (دمج DASH/فصل AAC) لم تنتهِ — لا اكتمال
     * ولا مكتبة ولا إشعار قبلها، فلا فيديو صامت
     * يُشغَّل أو يُحذف أثناء الدمج.
     */
    PROCESSING,
    COMPLETED,
    FAILED
}

data class DownloadItem(
    val id: String,
    val url: String,
    val fileName: String,
    val progress: Float = 0f,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = -1L,
    val speedBytesPerSec: Long = 0L,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val mediaType: MediaType = MediaType.VIDEO,
    val savedUri: String? = null,
    val errorMessage: String? = null,
    val supportsResume: Boolean = true,
    /**
     * v1.0.23 (580) — رابط صفحة فيسبوك الأصلي (القانوني
     * المطبَّع) الذي استُخرج منه الرابط الموقَّع؛ "" لغير
     * فيسبوك ولعناصر ما قبل v1.0.23. يُعاد الاستخراج منه
     * عند الاستئناف بعد انتهاء الصلاحية — الرابط الموقَّع
     * نفسه لا يُحفَظ في أي مكان جديد.
     */
    val originUrl: String = "",
    /**
     * v1.0.24 (خطة §8 خطوتا 5 و6) — رابط الصوت المنفصل
     * لخيار DASH ("" بلا صوت منفصل)، وانتهاء صلاحية الرابط
     * الموقَّع (مللي ثانية منذ الحقبة؛ 0 = غير معروف).
     * يُعاد الاستخراج قبل الاستئناف عند انتهائه.
     */
    val audioUrl: String = "",
    val expiresAtMs: Long = 0L,
    /**
     * مجلد الشخص — اسم قناة/صفحة/حساب المصدر عند التنزيل
     * ("" إن لم يُعرَف)؛ يعبر إلى عنصر المكتبة عند
     * الاكتمال فيُجمَع به في «مجلد الشخص».
     */
    val sourceChannel: String = "",
    /**
     * الجولة المستمرة 3 — رابط غلاف المنصة المستخرج
     * ("" إن لم يُعرَف). يُجلَب مبكراً عند بدء التنزيل إلى
     * ذاكرة الأغلفة (رابط موقّع قد ينتهي) ويظهر في
     * المكتبة ومجلد الشخص عند الاكتمال. الجولة 14: له
     * عمود Room (v9) فينجو من موت العملية ولا يعتمد
     * على التفضيل الجانبي وحده.
     */
    val thumbnailUrl: String = "",
    val timestamp: Long = System.currentTimeMillis(),
    /**
     * الجولة 17 — هوية الوسيط المختار من وسائط متعددة
     * (تسميته «فيديو 2»/«صورة 3»/اسم مقطع Archive؛ ""
     * لوسيط وحيد أو عنصر قبل الجولة 17). عند إعادة
     * الاستخراج للاستئناف تُطابَق فلا يعود التنزيل
     * للوسيط الأول، وغيابها رفض صادق لا بديل صامت.
     */
    val mediaLabel: String = ""
)

data class LinkInspectionResult(
    val url: String,
    val isSupportedPlatformPage: Boolean,
    val platformName: String,
    val suggestedFileName: String,
    val mimeType: String?,
    val contentLengthBytes: Long,
    val supportsRange: Boolean,
    val detectedMediaType: MediaType,
    val errorNote: String? = null,
    /**
     * v1.0.21 (الشريحة 5) — الرابط النهائي بعد حلّ إعادة
     * التوجيه (null إن لم يُحلّ أو إن طابق الملصوق)، وسبب
     * الرفض العربي الدقيق لروابط المنصات (null لغيرها).
     */
    val resolvedUrl: String? = null,
    val refusalReason: String? = null,
    /**
     * v1.0.22 (الشريحة B) — خيارات الوسائط المحلولة لفيديو
     * فيسبوك (SD/HD بأحجامها المفحوصة)؛ فارغة لغيره. تُملأ
     * عبر `inspectDirectUrl` بمعاملَيه الافتراضيين، فيبقى كل
     * موقع إنشاء قائم بلا مساس.
     */
    val resolvedOptions: List<ResolvedMediaOption> = emptyList(),
    /**
     * v1.0.22 (الشريحة B) — عنوان الفيديو المحلول (P4)؛
     * null لغير فيديو فيسبوك المحلول. يُستخدَم اسم ملف
     * («العنوان.mp4») بدل اسم التجزئة في رابط fbcdn.
     */
    val resolvedTitle: String? = null,
    /**
     * v1.0.22 (الشريحة B) — هل تُعرض «إعادة فحص الرابط»
     * على بطاقة الرفض؟ V-1 وF-5 وF-6 فقط (التصنيف §6).
     * false افتراضياً فلا يتغير أي رفض قائم.
     */
    val showRecheck: Boolean = false,
    /**
     * v1.0.23 (580) — رابط صفحة فيسبوك الأصلي (القانوني
     * المطبَّع، `gate.url` من `inspectFacebookVideoUrl`)؛
     * "" لغير فيديو فيسبوك المحلول. يُمرَّر صراحةً إلى
     * `requestDownload` → `startDownload` (لا يُقرَأ من
     * الفحص داخل `startDownload` — فهو يُفوِّت اختيار HD).
     */
    val originUrl: String = "",
    /**
     * مجلد الشخص — اسم قناة/صفحة/حساب المصدر كما استُخرج
     * من صفحة المنصة ("" إن لم يُعرَف)؛ يُمرَّر صراحةً إلى
     * `requestDownload` كالأصل تماماً.
     */
    val sourceChannel: String = "",
    /**
     * الجولة المستمرة 3 — رابط غلاف المنصة المستخرج
     * ("" إن لم يُعرَف)؛ يُمرَّر صراحةً إلى
     * `requestDownload` كالقناة تماماً.
     */
    val thumbnailUrl: String = ""
)
