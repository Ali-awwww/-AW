package com.example.media

import java.util.Locale

/**
 * منطق أدوات منظّم الوسائط النقي (طلب علي 2026-12-27: تطوير
 * search_media وsort_audio_by_speaker ونقل جماعي): بحث بفلترة
 * مدة وتصفح ثابت الترتيب دون تحميل المكتبة كلها في سياق
 * النموذج، اختيار عناصر الفرز بمدة/معرّفات محددة، نقل جماعي
 * بنتيجة لكل عنصر وتراجع، وأخطاء عربية قابلة للتصرف بدل
 * «Something unexpected happened» العام الذي كان يصل خاماً
 * من استثناء Firebase إلى المستخدم.
 */

// --------------------------------------------------------------------
// بحث وتصفح
// --------------------------------------------------------------------

enum class MediaSearchSort { RECENT, TITLE, DURATION_DESC, DURATION_ASC }

data class MediaSearchPage(
    val items: List<MediaItemData>,
    val total: Int,
    val offset: Int,
    val limit: Int
) {
    val hasMore: Boolean get() = offset + items.size < total
    val nextOffset: Int? get() = if (hasMore) offset + items.size else null
}

const val SEARCH_MEDIA_DEFAULT_LIMIT = 20
const val SEARCH_MEDIA_MAX_LIMIT = 100

/**
 * بحث مكتبة كبيرة بصفحة واحدة: فلترة نوع ومدة (ثوانٍ، شاملة
 * الحدين) وكلمة، وترتيب ثابت حتمي (مفتاح أخير المعرّف) فلا
 * تكرار ولا فقد بين الصفحات. يعيد [total] و[MediaSearchPage.hasMore]
 * ليعرف النموذج أن هناك المزيد دون رؤية الكل.
 */
fun searchMediaPage(
    audios: List<MediaItemData>,
    videos: List<MediaItemData>,
    query: String = "",
    mediaType: String = "ALL",
    minDurationSec: Long? = null,
    maxDurationSec: Long? = null,
    limit: Int = SEARCH_MEDIA_DEFAULT_LIMIT,
    offset: Int = 0,
    sort: MediaSearchSort = MediaSearchSort.RECENT,
    artist: String = ""
): MediaSearchPage {
    val safeLimit = limit.coerceIn(1, SEARCH_MEDIA_MAX_LIMIT)
    val safeOffset = offset.coerceAtLeast(0)
    val q = query.trim().lowercase(Locale.ROOT)
    val qNormalized = normalizePersonName(query)
    // فلترة فنان/شيخ مستقلة عن كلمة البحث: تطابق موحّداً
    // (ألقاب وهمزات) على الفنان والقناة والألبوم وحدهما،
    // فتجمع «أطول من 15 دقيقة لسمير مصطفى» في طلب واحد.
    val artistRaw = artist.trim().lowercase(Locale.ROOT)
    val artistNormalized = normalizePersonName(artist)
    fun matchesArtist(item: MediaItemData): Boolean {
        if (artistRaw.isBlank()) return true
        val fields = listOf(
            item.manualArtist ?: item.artist,
            item.sourceChannel,
            item.album
        )
        return fields.any { field ->
            field.lowercase(Locale.ROOT).contains(artistRaw) ||
                (artistNormalized.isNotBlank() &&
                    normalizePersonName(field).contains(artistNormalized))
        }
    }
    fun matches(item: MediaItemData): Boolean {
        val durationSec = item.durationMs / 1000L
        if (minDurationSec != null && durationSec < minDurationSec) return false
        if (maxDurationSec != null && durationSec > maxDurationSec) return false
        if (!matchesArtist(item)) return false
        if (q.isBlank()) return true
        val fields = listOf(
            item.manualTitle ?: item.title,
            item.manualArtist ?: item.artist,
            item.album,
            item.artistOrDesc,
            item.sourceChannel,
            item.folderPath
        )
        return fields.any { field ->
            field.lowercase(Locale.ROOT).contains(q) ||
                (qNormalized.isNotBlank() &&
                    normalizePersonName(field).contains(qNormalized))
        }
    }
    val pool = when (mediaType.uppercase(Locale.ROOT)) {
        "AUDIO" -> audios
        "VIDEO" -> videos
        else -> audios + videos
    }
    val filtered = pool.filter(::matches)
    val sorted = when (sort) {
        MediaSearchSort.RECENT -> filtered.sortedWith(
            compareByDescending<MediaItemData> { it.addedAtMs }
                .thenBy { it.id }
        )
        MediaSearchSort.TITLE -> filtered.sortedWith(
            compareBy<MediaItemData> {
                (it.manualTitle ?: it.title).lowercase(Locale.ROOT)
            }.thenBy { it.id }
        )
        MediaSearchSort.DURATION_DESC -> filtered.sortedWith(
            compareByDescending<MediaItemData> { it.durationMs }
                .thenBy { it.id }
        )
        MediaSearchSort.DURATION_ASC -> filtered.sortedWith(
            compareBy<MediaItemData> { it.durationMs }.thenBy { it.id }
        )
    }
    return MediaSearchPage(
        items = sorted.drop(safeOffset).take(safeLimit),
        total = sorted.size,
        offset = safeOffset,
        limit = safeLimit
    )
}

// --------------------------------------------------------------------
// اختيار عناصر الفرز
// --------------------------------------------------------------------

data class SpeakerSortSelection(
    val items: List<MediaItemData>,
    val missingIds: List<String>,
    val excludedByDuration: Int,
    val totalConsidered: Int
)

/**
 * عناصر فرز المتحدث: معرّفات محددة وحدها إن أُعطيت، وإلا
 * المكتبة كلها؛ وفلترة مدة (مثلاً أطول من 15 دقيقة فقط)
 * تطبق في الحالتين ويُبلَّغ عن المستبعد والمفقود بصراحة.
 */
fun selectSpeakerSortItems(
    audios: List<MediaItemData>,
    videos: List<MediaItemData>,
    minDurationSec: Long? = null,
    maxDurationSec: Long? = null,
    audioIds: List<String> = emptyList()
): SpeakerSortSelection {
    val byId = (audios + videos).associateBy { it.id }
    val requested = audioIds.map { it.trim() }.filter { it.isNotBlank() }.distinct()
    val base: List<MediaItemData>
    val missing: List<String>
    if (requested.isNotEmpty()) {
        base = requested.mapNotNull { byId[it] }
        missing = requested.filter { it !in byId }
    } else {
        base = (audios + videos).distinctBy { it.id }
        missing = emptyList()
    }
    val selected = base.filter { item ->
        val durationSec = item.durationMs / 1000L
        (minDurationSec == null || durationSec >= minDurationSec) &&
            (maxDurationSec == null || durationSec <= maxDurationSec)
    }
    return SpeakerSortSelection(
        items = selected,
        missingIds = missing,
        excludedByDuration = base.size - selected.size,
        totalConsidered = base.size
    )
}

// --------------------------------------------------------------------
// نقل جماعي
// --------------------------------------------------------------------

enum class BulkMoveItemStatus { MOVED, ALREADY_THERE, NOT_FOUND, DUPLICATE }

data class BulkMoveItemOutcome(
    val itemId: String,
    val status: BulkMoveItemStatus
)

data class BulkMoveOutcome(
    val outcomes: List<BulkMoveItemOutcome>,
    val foldersBefore: List<AiPersonFolder>,
    val foldersAfter: List<AiPersonFolder>
) {
    val movedCount: Int
        get() = outcomes.count { it.status == BulkMoveItemStatus.MOVED }
    val alreadyThereCount: Int
        get() = outcomes.count { it.status == BulkMoveItemStatus.ALREADY_THERE }
    val notFoundCount: Int
        get() = outcomes.count { it.status == BulkMoveItemStatus.NOT_FOUND }
    val duplicateCount: Int
        get() = outcomes.count { it.status == BulkMoveItemStatus.DUPLICATE }
}

const val BULK_MOVE_MAX_ITEMS = 500

/**
 * نقل جماعي نقي: منع تكرار داخل الطلب، نتيجة لكل عنصر،
 * ولقطة ما قبل النقل للتراجع عن الدفعة كاملة. لا ينقل عنصراً
 * غير موجود ولا يكرر عنصراً في مجلدين.
 */
fun planBulkMove(
    folders: List<AiPersonFolder>,
    itemIds: List<String>,
    targetFolderId: String,
    validItemIds: Set<String>
): BulkMoveOutcome {
    val target = folders.firstOrNull { it.id == targetFolderId }
    val seen = mutableSetOf<String>()
    val outcomes = mutableListOf<BulkMoveItemOutcome>()
    val toMove = mutableListOf<String>()
    for (rawId in itemIds.take(BULK_MOVE_MAX_ITEMS)) {
        val itemId = rawId.trim()
        when {
            itemId.isBlank() -> Unit
            !seen.add(itemId) ->
                outcomes += BulkMoveItemOutcome(itemId, BulkMoveItemStatus.DUPLICATE)
            target == null || itemId !in validItemIds ->
                outcomes += BulkMoveItemOutcome(itemId, BulkMoveItemStatus.NOT_FOUND)
            itemId in target.itemIds ->
                outcomes += BulkMoveItemOutcome(itemId, BulkMoveItemStatus.ALREADY_THERE)
            else -> {
                outcomes += BulkMoveItemOutcome(itemId, BulkMoveItemStatus.MOVED)
                toMove += itemId
            }
        }
    }
    val moveSet = toMove.toSet()
    val after = folders.map { folder ->
        if (folder.id == targetFolderId) {
            folder.copy(itemIds = (folder.itemIds + toMove).distinct())
        } else {
            folder.copy(itemIds = folder.itemIds.filterNot { it in moveSet })
        }
    }.filter {
        it.itemIds.isNotEmpty() ||
            it.matchSource == AiAudioMatchSource.MANUAL ||
            it.id == targetFolderId
    }
    return BulkMoveOutcome(
        outcomes = outcomes,
        foldersBefore = folders,
        foldersAfter = after
    )
}

// --------------------------------------------------------------------
// أخطاء واضحة قابلة للتصرف
// --------------------------------------------------------------------

data class OrganizerErrorInfo(
    val code: String,
    val arabicMessage: String,
    val retryable: Boolean,
    val hint: String
)

/**
 * ترجمة استثناءات Firebase/الشبكة إلى سبب عربي محدد وخطوة
 * تالية. التشخيص: رسالة «Something unexpected happened» هي
 * رسالة ServerException الافتراضية في Firebase AI وكانت تمر
 * خاماً عبر summary.error إلى بطاقة الخطأ؛ هنا تُصنَّف ولا
 * تصل المستخدم أبداً بصيغتها العامة.
 */
fun organizerErrorInfo(error: Throwable): OrganizerErrorInfo {
    val type = error.javaClass.simpleName
    val message = error.message.orEmpty()
    val lower = message.lowercase(Locale.ROOT)
    return when {
        // App Check قبل كل شيء: رسالته قد تحمل 403 أيضاً،
        // وسببه المحدد أهم من تصنيف صلاحية عام.
        isAppCheckInvalidTokenError(error) ->
            OrganizerErrorInfo(
                code = "app_check_invalid_token",
                arabicMessage = APP_CHECK_INVALID_TOKEN_ARABIC_MESSAGE,
                retryable = false,
                hint = "أكمل تسجيل Play Integrity ببصمة توقيع الإصدار في Firebase Console ثم أعد المحاولة."
            )
        isAppCheckError(error) ->
            OrganizerErrorInfo(
                code = "app_check",
                arabicMessage = APP_CHECK_ARABIC_MESSAGE,
                retryable = false,
                hint = "أعد المحاولة؛ إن تكرر فأكمل إعداد Play Integrity في Firebase Console أولاً."
            )
        type == "QuotaExceededException" ||
            "429" in message || "quota" in lower ||
            "resource exhausted" in lower || "resource_exhausted" in lower ||
            "rate limit" in lower || "too many requests" in lower ->
            OrganizerErrorInfo(
                code = "quota_exceeded",
                arabicMessage = "بلغت حصة Gemini أو حد المعدل مؤقتاً، فتوقف الطلب.",
                retryable = true,
                hint = "انتظر قليلاً ثم استأنف الفرز؛ المنجز محفوظ ولن يُعاد."
            )
        type == "RequestTimeoutException" || "timeout" in lower ||
            "deadline exceeded" in lower || "timed out" in lower ->
            OrganizerErrorInfo(
                code = "timeout",
                arabicMessage = "انتهت مهلة الاتصال بـ Gemini قبل اكتمال الرد.",
                retryable = true,
                hint = "تحقق من الشبكة ثم استأنف؛ الدفعات المنجزة محفوظة."
            )
        "401" in message || "403" in message ||
            "permission" in lower || "unauthorized" in lower ||
            "api key" in lower ->
            OrganizerErrorInfo(
                code = "auth_rejected",
                arabicMessage = "رفض Gemini الطلب لسبب صلاحية أو مفتاح (401/403).",
                retryable = false,
                hint = "تحقق من ربط Firebase بالتطبيق ثم أعد المحاولة."
            )
        "400" in message || "invalid argument" in lower ->
            OrganizerErrorInfo(
                code = "bad_request",
                arabicMessage = "رفض Gemini صيغة الطلب (400) — غالباً دفعة أكبر مما يقبله النموذج.",
                retryable = true,
                hint = "أعد المحاولة؛ الفرز الجديد يرسل ممثلي عناقيد فقط بدفعات أصغر."
            )
        "unknownhost" in lower || "unable to resolve host" in lower ||
            "connect" in lower || "socket" in lower ||
            "network" in lower || type == "UnknownHostException" ->
            OrganizerErrorInfo(
                code = "network",
                arabicMessage = "تعذّر الوصول إلى Gemini بسبب الشبكة.",
                retryable = true,
                hint = "تحقق من الإنترنت ثم استأنف الفرز من حيث توقف."
            )
        "استجابة فارغة" in message || "تعذّر قراءة" in message ->
            OrganizerErrorInfo(
                code = "empty_response",
                arabicMessage = "أعاد النموذج رداً فارغاً أو غير قابل للقراءة لهذه الدفعة.",
                retryable = true,
                hint = "استأنف الفرز؛ الدفعة الفاشلة وحدها ستُعاد."
            )
        "503" in message || "504" in message || "500" in message ||
            "unavailable" in lower || "overloaded" in lower ||
            "high demand" in lower ||
            "something unexpected" in lower ||
            type == "ServerException" ->
            OrganizerErrorInfo(
                code = "server_error",
                arabicMessage = "خطأ مؤقت من خادم Gemini أثناء معالجة الدفعة.",
                retryable = true,
                hint = "استأنف الفرز بعد لحظات؛ المنجز محفوظ والدفعة الفاشلة تُعاد وحدها."
            )
        message.isNotBlank() && message.any { it in '\u0600'..'\u06FF' } ->
            OrganizerErrorInfo(
                code = "organizer_error",
                arabicMessage = message,
                retryable = true,
                hint = "يمكن إعادة المحاولة أو استئناف الفرز من حيث توقف."
            )
        else ->
            OrganizerErrorInfo(
                code = "unknown",
                arabicMessage = "تعذّر إتمام العملية لسبب غير متوقع في المنظّم.",
                retryable = true,
                hint = "أعد المحاولة؛ إن تكرر الخطأ فجرّب فرز مجموعة أصغر بمعرّفات محددة."
            )
    }
}
