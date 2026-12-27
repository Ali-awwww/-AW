package com.example.media

import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * البند 154 — حارس الاستئناف عند نهاية المقطع (درز نقي قابل للاختبار):
 * إن كان الموضع المحفوظ ضمن آخر ثانيتين من المدة يبدأ التشغيل من 0،
 * فلا يستأنف مقطع مكتمل لينتهي فوراً. مدة غير معروفة (<= 0) تعني
 * لا حارس — يُعاد الموضع كما هو (مقيّداً بـ 0 على الأقل).
 */
internal fun resolveResumePosition(positionMs: Long, durationMs: Long): Long {
    val safePosition = positionMs.coerceAtLeast(0L)
    if (durationMs <= 0L) return safePosition
    return if (safePosition >= durationMs - 2000L) 0L else safePosition
}

/**
 * الجولة 26 (حزمة C) — مدى السرعة 0.25x–3.0x بدل
 * 0.5x–2.0x: محاضرة سريعة تُختصر بـ2.5x/3x ودراسة
 * بطيئة بـ0.25x. حدّان واحدان لكل نقاط القصّ:
 * القائمة (ثلاث شاشات تقرأ [PLAYBACK_SPEED_OPTIONS])،
 * الضبط، استعادة الإقلاع، استعادة النسخ الاحتياطي،
 * والعودة بعد الضغط المطوّل — فلا تُقصّ سرعة اختارها
 * المستخدم في شاشة عند قراءتها في أخرى.
 */
internal const val MIN_PLAYBACK_SPEED: Float = 0.25f
internal const val MAX_PLAYBACK_SPEED: Float = 3.0f

/** سرعة فاسدة (NaN/لانهاية) تعود 1x لا تسمّم المشغّل. */
internal fun resolvePlaybackSpeed(speed: Float?): Float =
    speed?.takeIf { it.isFinite() }
        ?.coerceIn(MIN_PLAYBACK_SPEED, MAX_PLAYBACK_SPEED)
        ?: 1.0f

/**
 * v1.0.12 (191) — سرعة الضغط المطوّل المؤقتة: الضغط مطولاً على
 * الفيديو يرفع السرعة إلى 2x على الأقل، وعند الرفع تعود
 * السرعة السابقة. الجولة 26: من يشاهد بـ2.5x/3x أصلاً لا
 * يُبطئه الضغط المطوّل إلى 2x — المؤقتة هي الأعلى من
 * الحالية و2x. [restoreSpeedAfterLongPress] يقيّد سرعة
 * العودة بمدى القائمة، فسرعة خارج النطاق لا تُعاد كما هي.
 */
internal const val LONG_PRESS_TEMP_SPEED: Float = 2.0f

internal fun longPressTempSpeed(currentSpeed: Float): Float =
    maxOf(LONG_PRESS_TEMP_SPEED, resolvePlaybackSpeed(currentSpeed))

internal fun restoreSpeedAfterLongPress(previousSpeed: Float): Float =
    resolvePlaybackSpeed(previousSpeed)

/**
 * الجولة 27 (حزمة C) — طابور معروض ومشغّل فارغ:
 * إنهاء النشاط أثناء الإيقاف يحرّر المشغّل
 * (MainActivity.onDestroy) وتبقى حالة الطابور
 * والجاري في التدفقات، وإعادة الفتح في العملية
 * نفسها تنشئ مشغّلاً جديداً فارغاً (init) فوق
 * الطابور المعروض نفسه. عندها كان زر التشغيل ميتاً
 * (play على خط زمني فارغ)، ونقر صف في الطابور
 * seekTo على فارغ، و«شغّله تالياً» يضيف عنصراً
 * وحيداً للمشغّل فينفصل عدده عن الطابور المعروض
 * نهائياً، وحذف/نقل صف عملية على مؤشرات لا وجود
 * لها في المشغّل. القرار درز نقي: طابور غير فارغ
 * وعدد عناصر المشغّل يخالفه = إعادة مزامنة من
 * الطابور قبل أي عملية.
 *
 * الجولة 28 (حزمة C) — أُغلق حدّ الجولة 27: الكشف
 * بالهوية لا العدد. معرّفات عناصر المشغّل
 * (mediaId = معرّف العنصر في toMedia3Item) تُقارن
 * بمعرّفات الطابور المعروض بالترتيب نفسه، فانفصال
 * بعدد متساوٍ وعناصر مختلفة أو بترتيب مختلف يُكشف
 * أيضاً — كان يمرّ فيشغّل «التالي» عنصراً غير
 * المعروض ويستبدل إرفاق الترجمة صفاً غير صفّه.
 * التكرار بالمعرّف نفسه يُقارن موضعاً بموضع.
 * حدّ صادق باقٍ: معرّفات متطابقة وبيانات عنصر
 * مختلفة (ترجمة/غلاف) لا يكشفها هذا الفحص —
 * مسارا الإرفاق/الفصل يعالجانها صراحة.
 */
internal fun shouldResyncQueueToPlayer(
    queueIds: List<String>,
    playerIds: List<String>
): Boolean = queueIds.isNotEmpty() && queueIds != playerIds

/**
 * موضع إعادة المزامنة: موضع المشغّل الحي أدقّ من
 * المحفوظ (نبضة 250ms) لكنه لا يخصّ الجاري المعروض
 * إلا إن كان عنصر المشغّل الجاري هو نفسه؛ عند
 * الانفصال يُستأنف من المحفوظ لا من موضع غريب.
 */
internal fun resolveResyncPositionMs(
    playerCurrentId: String?,
    queueCurrentId: String?,
    playerPositionMs: Long,
    savedPositionMs: Long
): Long =
    if (playerCurrentId != null &&
        playerCurrentId == queueCurrentId
    ) {
        playerPositionMs.coerceAtLeast(0L)
    } else {
        savedPositionMs.coerceAtLeast(0L)
    }

/**
 * نية التشغيل عند إعادة المزامنة: انفصال يُكشف
 * أثناء التشغيل (نقرة «شغّله تالياً» مثلاً) لا
 * يوقف ما يسمعه المستخدم؛ ومشغّل فارغ موقوف يبقى
 * موقوفاً فلا تشغيل مفاجئ، ومنتهٍ لا يُبعث وحده.
 */
internal fun shouldKeepPlayingAfterResync(
    playWhenReady: Boolean,
    playbackEnded: Boolean
): Boolean = playWhenReady && !playbackEnded

/**
 * مؤقّت «نهاية المقطع» مسلَّح ومشغّل يُنشأ من جديد
 * (بعد release): pauseAtEndOfMediaItems كان يُضبط
 * على المشغّل القديم وحده فيضيع معه، ولا يبقى إلا
 * مستمع الانتقال الاحتياطي. يُعاد ضبطه عند الإنشاء.
 */
internal fun shouldPauseAtEndOfTrackOnCreate(
    mode: SleepTimerMode
): Boolean = mode == SleepTimerMode.END_OF_TRACK

/**
 * v1.0.12 (181) — ترتيب مخلوط لطابور: يُبقي المقاطع حتى الحالي
 * (بما فيه) في مواضعها ويخلط ما بعد الحالي فقط، فالمقطع الجاري
 * لا يقفز والطابور المعروض هو ترتيب التشغيل الفعلي. طابور فارغ
 * أو فهرس خارج النطاق يعيد الطابور كما هو. `random` قابل للحقن
 * حتى يُختبَر الخلط ببذرة ثابتة.
 */
internal fun shuffledQueue(
    queue: List<MediaItemData>,
    currentIndex: Int,
    random: kotlin.random.Random = kotlin.random.Random.Default
): List<MediaItemData> {
    if (queue.isEmpty() || currentIndex !in queue.indices) return queue
    if (currentIndex >= queue.lastIndex) return queue
    val head = queue.subList(0, currentIndex + 1)
    val tail = queue.subList(currentIndex + 1, queue.size).shuffled(random)
    return head + tail
}

/**
 * v1.0.13 (D2) — درز نقي: هل يصفّر `play()` علامة الخلط؟
 * نعم فقط عندما يختلف الطابور الجديد عن القديم (معرّفات
 * مختلفة أو ترتيب مختلف) — فالترتيب الأصلي المحفوظ من خلط
 * سابق لا ينطبق على طابور جديد. استدعاء `play()` على
 * الطابور نفسه (مثل `next()` عند نهاية القائمة) يُبقي
 * الترتيب المحفوظ والعلامة حتى يعيد إيقاف الخلط الترتيب
 * الأصلي فعلاً.
 */
internal fun shouldResetShuffleOnNewQueue(
    newQueueIds: List<String>,
    oldQueueIds: List<String>
): Boolean = newQueueIds != oldQueueIds


/**
 * الجولة 10 — درز نقي: هل يكفي القفز داخل الطابور نفسه
 * بدل إعادة بناء عناصر المشغّل كلها؟ الطابور قد يكون
 * المكتبة كلها (آلاف المقاطع)، وكل نقرة كانت تعيد
 * setMediaItems بالكل فتقطع التخزين المؤقت وتبطئ بدء
 * التشغيل. القفز آمن فقط إن تطابقت المعرّفات بالترتيب،
 * وعدد عناصر المشغّل يساوي الطابور، وبيانات المقطع
 * المطلوب لم تتغيّر (ترجمة/غلاف جديدان يحتاجان إعادة
 * بناء عنصره).
 */
internal fun shouldSeekSameQueue(
    newQueueIds: List<String>,
    oldQueueIds: List<String>,
    playerIds: List<String>,
    targetItemUnchanged: Boolean
): Boolean =
    targetItemUnchanged &&
        newQueueIds.isNotEmpty() &&
        newQueueIds == oldQueueIds &&
        // الجولة 28: هوية عناصر المشغّل نفسها لا عددها —
        // عدد متساوٍ وعناصر مختلفة كان يقفز لعنصر غريب.
        playerIds == newQueueIds

/**
 * الجولة 15 (حزمة B، تدقيق P2 بند 27) — خيارات سرعة
 * واحدة للصوت والفيديو والإعدادات. الجولة 26: المدى
 * 0.25x–3.0x (انظر [MIN_PLAYBACK_SPEED]).
 */
internal val PLAYBACK_SPEED_OPTIONS: List<Float> =
    listOf(
        0.25f, 0.5f, 0.75f, 1.0f, 1.25f,
        1.5f, 1.75f, 2.0f, 2.5f, 3.0f
    )

/**
 * الجولة 17 (حزمة C، تدقيق P3 بند 51) — حجم خط الترجمة:
 * مضاعفات لحجم Media3 الافتراضي
 * (SubtitleView.DEFAULT_TEXT_SIZE_FRACTION = 0.0533 من
 * ارتفاع الفيديو). 1.0 هو السلوك الحالي حرفياً، وأي
 * اختيار آخر يفرض الحجم على الترجمة المدمجة والخارجية
 * معاً (setFractionalTextSize + إيقاف أحجام الخط
 * المدمجة في ملف الترجمة نفسه).
 */
internal val SUBTITLE_TEXT_SIZE_OPTIONS: List<Float> =
    listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

internal const val SUBTITLE_DEFAULT_TEXT_SIZE_FRACTION: Float = 0.0533f

/**
 * قيمة محفوظة فاسدة/خارج النطاق لا تُستعاد كما هي.
 * الجولة 30: NaN كان يمرّ من coerceIn كما هو
 * (مقارناته كلها خاطئة) فيصل SubtitleView حجماً
 * NaN يخفي الترجمة؛ يعود للافتراضي كالسرعة.
 */
internal fun resolveSubtitleTextSizeScale(stored: Float?): Float =
    (stored?.takeUnless { it.isNaN() } ?: 1.0f).coerceIn(
        SUBTITLE_TEXT_SIZE_OPTIONS.first(),
        SUBTITLE_TEXT_SIZE_OPTIONS.last()
    )

/** الكسر الفعلي الذي يُمرَّر إلى SubtitleView. */
internal fun subtitleFractionalTextSize(scale: Float): Float =
    SUBTITLE_DEFAULT_TEXT_SIZE_FRACTION *
        resolveSubtitleTextSizeScale(scale)

/**
 * الجولة 18 (حزمة C) — تأخير الترجمة: موجب يؤخّر ظهورها
 * عن الصوت وسالب يقدّمها، بخطوات ربع ثانية حتى ±10
 * ثوانٍ. التطبيق بإزاحة موضع العرض الذي يراه عارض
 * النص وحده (انظر [SubtitleDelayRenderersFactory])،
 * فلا يتحرك الصوت/الفيديو ولا موضع التشغيل، ويعمل
 * الاتجاهان معاً لأن العارض يقرأ الجمل من المسار
 * نفسه ويعرضها بحسب الموضع المزاح.
 */
internal const val SUBTITLE_DELAY_STEP_MS: Long = 250L

internal const val SUBTITLE_DELAY_MAX_MS: Long = 10_000L

/** قيمة محفوظة فاسدة/خارج النطاق لا تُستعاد كما هي. */
internal fun resolveSubtitleDelayMs(stored: Long?): Long =
    (stored ?: 0L).coerceIn(
        -SUBTITLE_DELAY_MAX_MS, SUBTITLE_DELAY_MAX_MS
    )

/** خطوة واحدة من واجهة الضبط، مقيّدة بالنطاق نفسه. */
internal fun steppedSubtitleDelayMs(
    currentMs: Long,
    steps: Int
): Long = resolveSubtitleDelayMs(
    currentMs + steps * SUBTITLE_DELAY_STEP_MS
)

/**
 * موضع العرض الذي يراه عارض الترجمة: تأخير موجب يعني
 * أن العارض يظن نفسه أبكر من الموضع الحقيقي فتظهر
 * الجملة متأخرة، وسالب بالعكس. بلا تقييد عند الصفر:
 * موضع سالب في أول المقطع مع تأخير موجب يعني «لا
 * جملة بعد» وهو الصحيح، وتقييده بصفر كان سيُظهر
 * جملة البداية فوراً خلافاً للتأخير المطلوب.
 */
internal fun subtitleRenderPositionUs(
    positionUs: Long,
    delayMs: Long
): Long = positionUs - resolveSubtitleDelayMs(delayMs) * 1000L

/** نص التأخير للمستخدم: صفر يعني بلا تأخير صراحة. */
internal fun formatSubtitleDelayMs(delayMs: Long): String {
    val resolved = resolveSubtitleDelayMs(delayMs)
    if (resolved == 0L) return "بدون تأخير"
    val sign = if (resolved > 0) "+" else "-"
    val seconds = kotlin.math.abs(resolved) / 1000.0
    val trimmed = String.format(
        java.util.Locale.US, "%.2f", seconds
    ).trimEnd('0').trimEnd('.')
    return "$sign$trimmed ث"
}

/**
 * الجولة 18 (حزمة C) — لون الترجمة: «افتراضي» يبقي
 * سلوك Media3 كما كان (ألوان ملف الترجمة المدمجة
 * تُحترم)، وأي لون آخر يفرض لون المستخدم على
 * المدمجة والخارجية معاً (CaptionStyleCompat +
 * إيقاف أنماط الخط المدمجة). الألوان فاتحة مقروءة
 * على فيديو داكن/فاتح مع حدّ أسود حول الحرف.
 */
internal data class SubtitleColorOption(
    val id: String,
    val label: String,
    /** ARGB مفروض، أو null للافتراضي المحترِم للمدمج. */
    val argb: Int?
)

internal val SUBTITLE_COLOR_OPTIONS: List<SubtitleColorOption> =
    listOf(
        SubtitleColorOption("default", "افتراضي", null),
        SubtitleColorOption("white", "أبيض", 0xFFFFFFFF.toInt()),
        SubtitleColorOption("yellow", "أصفر", 0xFFFFEB3B.toInt()),
        SubtitleColorOption("cyan", "سماوي", 0xFF80DEEA.toInt()),
        SubtitleColorOption("green", "أخضر", 0xFFA5D6A7.toInt()),
        SubtitleColorOption("orange", "برتقالي", 0xFFFFCC80.toInt())
    )

/** معرّف محفوظ مجهول لا يُستعاد كما هو. */
internal fun resolveSubtitleColorId(stored: String?): String =
    SUBTITLE_COLOR_OPTIONS.firstOrNull { it.id == stored }?.id
        ?: SUBTITLE_COLOR_OPTIONS.first().id

internal fun subtitleColorOption(id: String): SubtitleColorOption =
    SUBTITLE_COLOR_OPTIONS.first {
        it.id == resolveSubtitleColorId(id)
    }

/**
 * عارض نص يزيح موضع العرض بمقدار تأخير الترجمة
 * المحفوظ ويمرّر كل شيء آخر للعارض الأصلي حرفياً
 * (تفويض واجهة كامل) — لا مسار ترجمة ثانٍ ولا
 * إعادة فكّ ترميز.
 */
internal class SubtitleDelayTextRenderer(
    private val delegate: Renderer,
    private val delayMsProvider: () -> Long
) : Renderer by delegate {
    override fun render(
        positionUs: Long,
        elapsedRealtimeUs: Long
    ) {
        delegate.render(
            subtitleRenderPositionUs(
                positionUs, delayMsProvider()
            ),
            elapsedRealtimeUs
        )
    }
}

/**
 * مصنع عارضات الافتراضي نفسه، إلا أن عارض النص
 * يُغلَّف بإزاحة التأخير. بقية العارضات (فيديو/صوت/
 * بيانات) كما يبنيها الافتراضي تماماً.
 */
internal class SubtitleDelayRenderersFactory(
    context: Context,
    private val delayMsProvider: () -> Long
) : DefaultRenderersFactory(context) {
    override fun buildTextRenderers(
        context: Context,
        output: TextOutput,
        outputLooper: Looper,
        extensionRendererMode: Int,
        out: ArrayList<Renderer>
    ) {
        val built = ArrayList<Renderer>()
        super.buildTextRenderers(
            context, output, outputLooper,
            extensionRendererMode, built
        )
        built.mapTo(out) { renderer ->
            if (renderer.trackType == C.TRACK_TYPE_TEXT) {
                SubtitleDelayTextRenderer(
                    renderer, delayMsProvider
                )
            } else {
                renderer
            }
        }
    }
}

/** سرعة/تكرار/خلط محفوظة تُستعاد عند إقلاع التطبيق. */
internal data class PersistedPlaybackSettings(
    val speed: Float,
    val repeat: RepeatState,
    val shuffle: Boolean
)

/**
 * درز نقي: قيم محفوظة فاسدة/خارج النطاق لا تُستعاد كما
 * هي — السرعة تُقيَّد بنطاق القائمة، واسم تكرار مجهول
 * يعود OFF، وغياب أي قيمة يعني الافتراضي الطبيعي.
 */
internal fun resolvePersistedPlaybackSettings(
    speed: Float?,
    repeatName: String?,
    shuffle: Boolean
): PersistedPlaybackSettings = PersistedPlaybackSettings(
    speed = resolvePlaybackSpeed(speed),
    repeat = RepeatState.entries.firstOrNull { it.name == repeatName }
        ?: RepeatState.OFF,
    shuffle = shuffle
)

/**
 * الجولة 15 (بند 24) — تبديل خلط لم يغيّر ترتيب
 * المعرّفات فعلاً (مقطع واحد، الجاري آخر الطابور، ذيل
 * من مقطع واحد، أو استعادة أصلية مطابقة) لا يعيد بناء
 * عناصر المشغّل: setMediaItems+prepare فجوة بلا سبب.
 */
internal fun shuffleToggleNeedsResync(
    oldQueueIds: List<String>,
    newQueueIds: List<String>
): Boolean = oldQueueIds != newQueueIds

/**
 * الجولة 15 (بند 25) — إيقاف الخلط بعد إضافة/حذف أثناءه:
 * المشترك بين الأصلي والجاري يعود بترتيبه الأصلي،
 * والمضاف أثناء الخلط يبقى ملحقاً بترتيبه الجاري،
 * والمحذوف يغيب. التكرارات تُطابَق بالعدد لا بالمجموعة:
 * نسختان من مقطع في الأصلي ونسخة واحدة جارية تعنيان
 * ظهوراً واحداً في النتيجة. بيانات العنصر من الجاري
 * (مفضلة محدّثة مثلاً) لا من نسخة الأصلي البالية.
 */
internal fun <T> restoreOriginalOrder(
    original: List<T>,
    current: List<T>,
    idOf: (T) -> String
): List<T> {
    val remainingById = HashMap<String, ArrayDeque<T>>()
    for (item in current) {
        remainingById.getOrPut(idOf(item)) { ArrayDeque() }.addLast(item)
    }
    val restored = ArrayList<T>(current.size)
    for (item in original) {
        val bucket = remainingById[idOf(item)]
        if (bucket != null && bucket.isNotEmpty()) {
            restored.add(bucket.removeFirst())
        }
    }
    // المضاف أثناء الخلط: آخر ظهورات كل معرّف زائدة عن
    // عدد الأصلي، بترتيبها النسبي في الجاري.
    val seenFromEnd = HashMap<String, Int>()
    val added = ArrayList<T>()
    for (item in current.asReversed()) {
        val id = idOf(item)
        val totalLeft = remainingById[id]?.size ?: 0
        val seen = seenFromEnd[id] ?: 0
        if (seen < totalLeft) {
            added.add(item)
            seenFromEnd[id] = seen + 1
        }
    }
    restored.addAll(added.asReversed())
    return restored
}

/**
 * مهمة 111 — نقل يدوي أثناء الخلط يُحدّث الترتيب
 * الأصلي المحفوظ بنفس النقل، فلا ينساه إيقاف الخلط:
 * العنصر المنقول (بظهوره بين مكررات معرّفه) يُرفع من
 * الأصلي ويُزرع بجوار جاره الجديد في الطابور بعد
 * النقل (قبل التالي، أو بعد السابق إن صار أخيراً)،
 * وبقية العناصر تعود عند إيقاف الخلط لترتيبها قبل
 * الخلط كما كانت. عنصر أُضيف أثناء الخلط (غير موجود
 * في الأصلي) يُزرع في الأصلي بجوار جاره أيضاً فيثبت
 * موضعه اليدوي بدل إلحاقه بالذيل؛ وجار أُضيف أثناء
 * الخلط لا موضع له في الأصلي فيُلحق المنقول بالذيل
 * حيث سيظهر جاره عند الاستعادة.
 */
internal fun <T> applyManualQueueMoveToOriginalOrder(
    original: List<T>,
    queueBeforeMove: List<T>,
    fromIndex: Int,
    toIndex: Int,
    idOf: (T) -> String
): List<T> {
    if (fromIndex !in queueBeforeMove.indices ||
        toIndex !in queueBeforeMove.indices ||
        fromIndex == toIndex
    ) {
        return original
    }
    val moved = queueBeforeMove[fromIndex]
    val movedId = idOf(moved)
    val movedOrdinal = queueBeforeMove
        .subList(0, fromIndex).count { idOf(it) == movedId }
    val queueAfterMove = queueBeforeMove.toMutableList()
        .apply { add(toIndex, removeAt(fromIndex)) }
    // الأصلي بلا ظهور المنقول نفسه (إن وُجد فيه).
    val base = original.toMutableList()
    var seen = 0
    val baseIterator = base.listIterator()
    while (baseIterator.hasNext()) {
        if (idOf(baseIterator.next()) == movedId) {
            if (seen == movedOrdinal) {
                baseIterator.remove()
                break
            }
            seen++
        }
    }
    // الجار الذي يُزرع المنقول بجواره وجانبه منه.
    val anchorAfter = queueAfterMove.getOrNull(toIndex + 1)
    val anchor = anchorAfter
        ?: queueAfterMove.getOrNull(toIndex - 1)
        ?: return base + moved
    val insertBeforeAnchor = anchorAfter != null
    val anchorId = idOf(anchor)
    // ظهور الجار بين مكرراته في الطابور بعد النقل
    // بلا المنقول، حتى يُطابَق ظهوره في الأصلي.
    val anchorIndex =
        if (insertBeforeAnchor) toIndex + 1 else toIndex - 1
    val anchorOrdinal = queueAfterMove
        .subList(0, anchorIndex)
        .filterIndexed { index, item ->
            index != toIndex && idOf(item) == anchorId
        }.size
    var anchorSeen = 0
    for (index in base.indices) {
        if (idOf(base[index]) == anchorId) {
            if (anchorSeen == anchorOrdinal) {
                base.add(
                    if (insertBeforeAnchor) index else index + 1,
                    moved
                )
                return base
            }
            anchorSeen++
        }
    }
    // جار مضاف أثناء الخلط: موضعه عند الاستعادة
    // الذيل، فيُلحق المنقول به.
    base.add(moved)
    return base
}

/** رقم ظهور العنصر عند [index] بين مكررات معرّفه (0 للأول). */
internal fun occurrenceOrdinalAt(ids: List<String>, index: Int): Int {
    if (index !in ids.indices) return 0
    return ids.subList(0, index).count { it == ids[index] }
}

/** مؤشر الظهور رقم [occurrence] لمعرّف، أو -1 إن غاب. */
internal fun indexOfOccurrence(
    ids: List<String>,
    id: String,
    occurrence: Int
): Int {
    var seen = 0
    for ((index, candidate) in ids.withIndex()) {
        if (candidate == id) {
            if (seen == occurrence) return index
            seen++
        }
    }
    return -1
}

/**
 * الجولة 15 (بند 26) — موضع التشغيل داخل طابور فيه
 * نسخ مكررة: موضع صريح من المتصل (نقرة صف بعينه) يفوز
 * إن طابق معرّفه، ثم تطابق العنصر الكامل (نسخ تختلف
 * ببياناتها)، ثم أول ظهور أخيراً.
 */
internal fun resolvePlayIndex(
    queue: List<MediaItemData>,
    item: MediaItemData,
    startIndex: Int?
): Int {
    if (startIndex != null && startIndex in queue.indices &&
        queue[startIndex].id == item.id
    ) {
        return startIndex
    }
    val exact = queue.indexOf(item)
    if (exact >= 0) return exact
    return queue.indexOfFirst { it.id == item.id }.coerceAtLeast(0)
}

/**
 * الجولة 15 (بند 41) — بحث قبل الجاهزية: مدة مجهولة
 * (<= 0) لا تقيّد الموضع بـ 1ms فيضيع موضع السحب؛
 * يُمرَّر كما هو (مقيّداً بـ 0) والمشغّل يطبّقه عند
 * الجاهزية ويقيّده بمدته الحقيقية.
 */
internal fun resolveSeekTarget(positionMs: Long, durationMs: Long): Long {
    val safe = positionMs.coerceAtLeast(0L)
    return if (durationMs > 0L) safe.coerceAtMost(durationMs) else safe
}

/**
 * الجولة 15 (بند 42) — وجهة تخطي خطأ تشغيل: التالي إن
 * وُجد، ومع تكرار الكل يلتف آخر الطابور إلى بدايته
 * صراحة (لا اعتماداً على وضع تكرار المشغّل الداخلي
 * الذي قد لا يكون مضبوطاً بعد إعادة إنشائه). مقطع
 * وحيد تالف لا يُعاد محاولته ولو مع تكرار الكل.
 */
internal fun errorSkipTargetIndex(
    currentIndex: Int,
    queueSize: Int,
    repeat: RepeatState
): Int? {
    if (queueSize <= 1 || currentIndex !in 0 until queueSize) return null
    if (currentIndex < queueSize - 1) return currentIndex + 1
    return if (repeat == RepeatState.ALL) 0 else null
}

/**
 * الجولة 29 (حزمة C) — معالج خطأ التشغيل كان خارج
 * مزامنة الطابور: يقرأ مؤشر الطابور المعروض ويقفز
 * به في المشغّل، فانفصال هوية/عدد (مشغّل بعناصر
 * أخرى أو أقصر) كان يقفز لعنصر غير التالي الفعلي
 * أو لمؤشر خارج عناصر المشغّل فيرمي
 * IllegalSeekPositionException داخل المستمع نفسه،
 * ويسمّي في الرسالة مقطعاً غير الذي فشل. الخطة
 * درز نقي: وجهة القفز تُحسب دائماً في فضاء عناصر
 * المشغّل (حدودها آمنة بالبناء)، والمقطع الفاشل
 * يُترجم لموضعه في الطابور المعروض بالهوية ورقم
 * الظهور عند الانفصال، فيبقى ما يسمعه المستخدم
 * هو ما يتقدم ولا انهيار.
 */
internal data class PlaybackErrorSkipPlan(
    /** موضع الفاشل في الطابور المعروض، أو null إن غاب. */
    val failedQueueIndex: Int?,
    /** وجهة القفز في عناصر المشغّل، أو null إن لا تخطي. */
    val playerTargetIndex: Int?
)

internal fun resolvePlaybackErrorSkip(
    queueIds: List<String>,
    playerIds: List<String>,
    playerIndex: Int,
    queueIndex: Int,
    repeat: RepeatState,
    // الجولة 30: مؤقّت نوم «نهاية المقطع» مسلَّح
    // للفاشل نفسه — تخطّيه للتالي كان يشغّل مقطعاً
    // جديداً طوال الليل ويهزم المؤقّت؛ الفشل نهاية
    // المقطع فعلياً فيقف التشغيل عنده.
    endOfTrackArmedForFailed: Boolean = false
): PlaybackErrorSkipPlan {
    val target = if (endOfTrackArmedForFailed) {
        null
    } else {
        errorSkipTargetIndex(
            playerIndex, playerIds.size, repeat
        )
    }
    val failedQueueIndex = when {
        playerIndex in playerIds.indices &&
            queueIds == playerIds -> playerIndex
        playerIndex in playerIds.indices -> {
            val id = playerIds[playerIndex]
            val occurrence =
                occurrenceOrdinalAt(playerIds, playerIndex)
            indexOfOccurrence(queueIds, id, occurrence)
                .takeIf { it >= 0 }
                ?: queueIds.indexOfFirst { it == id }
                    .takeIf { it >= 0 }
        }
        queueIndex in queueIds.indices -> queueIndex
        else -> null
    }
    return PlaybackErrorSkipPlan(failedQueueIndex, target)
}

/**
 * الجولة 15 (بند 40) — ضغط B بلا A لا يبدأ حلقة من 0
 * صامتاً، وB ليست بعد A بفارق كافٍ تُرفض أيضاً؛
 * null تعني رفضاً يُعلَن للمستخدم لا ابتلاعاً.
 */
internal fun resolveABLoopOnB(current: ABLoopState, positionMs: Long): ABLoopState? {
    val start = current.pointAMs ?: return null
    if (positionMs <= start + 300L) return null
    return ABLoopState(pointAMs = start, pointBMs = positionMs, isActive = true)
}

/** رسالة رفض B الصادقة بحسب السبب. */
internal fun abLoopRejectionMessage(current: ABLoopState): String =
    if (current.pointAMs == null) {
        "حدّد نقطة A أولاً ثم نقطة B"
    } else {
        "نقطة B يجب أن تكون بعد نقطة A"
    }

/**
 * الجولة 19 (حزمة C) — نبضة تقدم المشغّل: كانت
 * 250ms فتوقظ الحلقة وتعيد تركيب كل شاشة تجمع
 * الموضع (المصغّر/الصوت/الفيديو) وتفحص نقطة
 * الاستئناف والسجل 4 مرات/ثانية. صارت 500ms:
 * نصف الإيقاظات وإعادة التركيب، ونص الوقت بدقة
 * ثانية أصلاً وخطوة المنزلق نصف ثانية لا تُرى.
 * دقة الاستئناف لا تتدهور: كتابات الإيقاف/البحث/
 * تبدّل المقطع حدثية فورية لا نبضية، والكتابة
 * الدورية عتبتها 4.5 ثوانٍ (shouldPersistCheckpoint)
 * فأسوأ قِدم لنقطة محفوظة عند قتل العملية
 * 4.5+0.5=5.0 ثوانٍ، أقل من 5.0+0.25 قبلها.
 * حلقة A-B وحدها تبقى بسقف 250ms أدناه لأن
 * تجاوز B مسموع.
 */
internal const val PROGRESS_TICK_MS: Long = 500L

/**
 * الجولة 15 (بند 40) — فحص حلقة A-B أدق من نبضة
 * ثابتة تتجاوز B: النوم حتى B نفسه (مقسوماً
 * على السرعة) بسقف 250ms وأرضية 25ms حتى لا يدور
 * الفحص بلا نوم.
 */
internal fun abLoopCheckDelayMs(
    positionMs: Long,
    pointBMs: Long,
    speed: Float
): Long {
    val remainingMs = pointBMs - positionMs
    if (remainingMs <= 0L) return 25L
    val safeSpeed = speed.takeIf { it > 0f } ?: 1.0f
    return (remainingMs / safeSpeed).toLong().coerceIn(25L, 250L)
}

/**
 * الجولة 17 (حزمة B، تدقيق P3 بند 50) — درز نقي:
 * هل انتقال المشغّل هذا بدءُ تشغيل يُعَدّ في
 * «الأكثر تشغيلاً»؟ نعم عند تقدّم تلقائي (AUTO)
 * أو تكرار (REPEAT) أو قفز لمقطع آخر (SEEK:
 * التالي/السابق/نقرة صف/طابور) — وبشرط نية
 * التشغيل (`playWhenReady`)، فقفز أثناء الإيقاف
 * المؤقت لا يُعَدّ. PLAYLIST_CHANGED (إعادة بناء
 * الطابور: خلط/تعديل) لا يُعَدّ هنا — بدء `play()`
 * الصريح بطابور جديد يُبثّ من `play()` نفسه،
 * فلا عدّ مزدوج ولا عدّ لإعادة بناء.
 */
internal fun shouldCountPlayStart(
    transitionReason: Int,
    playWhenReady: Boolean
): Boolean = playWhenReady && (
    transitionReason ==
        Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
        transitionReason ==
        Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT ||
        transitionReason ==
        Player.MEDIA_ITEM_TRANSITION_REASON_SEEK
    )

/**
 * الجولة 23 (حزمة D) — وجهة التالي/السابق اليدوي:
 * التفاف عند الطرفين كما كان، لكن القرار درز نقي.
 * الأهم سلوكياً أدناه: التخطي اليدوي أثناء الإيقاف
 * المؤقت يبقى موقوفاً (قمة الفئة: Poweramp وMusicolet
 * يحفظان حالة الإيقاف) — كان «التالي» أثناء الإيقاف
 * يشغّل من تلقائه، و«السابق» بعد 3 ثوانٍ يبقى موقوفاً
 * بينما قبلها يشغّل، تناقض في الزر نفسه.
 */
internal fun manualSkipTargetIndex(
    currentIndex: Int,
    queueSize: Int,
    forward: Boolean
): Int? {
    if (queueSize <= 0 || currentIndex !in 0 until queueSize) {
        return null
    }
    return if (forward) {
        (currentIndex + 1) % queueSize
    } else {
        (currentIndex - 1 + queueSize) % queueSize
    }
}

/** هل يشغّل التخطي اليدوي بعد القفز؟ فقط إن كان مشغّلاً. */
internal fun shouldPlayAfterManualSkip(
    wasPlayWhenReady: Boolean
): Boolean = wasPlayWhenReady

/**
 * الجولة 30 (حزمة C) — «التالي/السابق» مع تكرار
 * المقطع الواحد: قفز المشغّل الداخلي
 * (seekToNext/PreviousMediaItem) يتبع وضع التكرار
 * فيعيد الجاري نفسه بدل الانتقال لجاره، فلا سبيل
 * لتخطي مقطع ما دام التكرار الواحد مفعّلاً إلا
 * نقر صف الطابور. عندها يُقفز لمؤشر صريح من
 * [manualSkipTargetIndex]؛ وبقية الأوضاع تبقى
 * على قفز المشغّل (تكرار الكل يلتف به أصلاً).
 */
internal fun manualSkipUsesPlayerItemSkip(
    repeat: RepeatState,
    playerHasItem: Boolean
): Boolean = playerHasItem && repeat != RepeatState.ONE

/**
 * الجولة 31 (حزمة C) + إصلاح أزرار التقليب
 * 2026-12-15 — «التالي/السابق» من الإشعار/
 * البلوتوث/أي متحكم خارجي يصل MediaSession.
 * كان يُعترض مع تكرار الواحد فقط (قفز المشغّل
 * يعيد الجاري) وبقية الأوضاع على قفز المشغّل
 * حرفياً، لكن قفز المشغّل عند آخر الطابور بلا
 * تكرار لا يلتفّ لأوله وعند أوله لا يلتفّ
 * لآخره، بينما أزرار التطبيق تلتفّ دائماً —
 * والآن صار الزرّان معلنين دائماً في الإشعار
 * (انظر SessionPlayer.getAvailableCommands)
 * فوجب أن يعملا كأزرار التطبيق في كل وضع:
 * كل قفز خارجي مع طابور معروض يمرّ
 * بـnext()/previous() نفسيهما (التفاف، تكرار
 * واحد صريح، خلط بترتيب الطابور، حفظ نية
 * الإيقاف، إعادة من البداية بعد 3 ثوانٍ
 * للسابق، مزامنة الطابور). التكرار التلقائي
 * عند نهاية المقطع انتقال داخلي في المشغّل لا
 * يمرّ بأي seek فلا يُمسّ. طابور فارغ (مشغّل
 * محمَّل بلا طابور معروض) يُفوَّض للمشغّل فلا
 * يصير الزر ميتاً. معامل التكرار باقٍ لتوثيق
 * أن القرار لم يعد يفرّق بين الأوضاع.
 */
internal fun externalSkipUsesManager(
    repeat: RepeatState,
    queueSize: Int
): Boolean = queueSize > 0

/**
 * الجولة 31: متحكم خارجي يضبط وضع التكرار على
 * المشغّل مباشرة كان يفصله عن حالة التطبيق
 * المحفوظة (الواجهة تعرض وضعاً والمشغّل على آخر،
 * وnext/handleTrackEnded يقرآن حالة التطبيق).
 * يُترجم ل RepeatState ويمرّ بـsetRepeatMode
 * فيتزامن المشغّل والحالة والحفظ معاً. قيمة
 * غريبة null = تُفوَّض للمشغّل كما كانت.
 */
internal fun repeatStateFromPlayerRepeatMode(
    mode: Int
): RepeatState? = when (mode) {
    Player.REPEAT_MODE_OFF -> RepeatState.OFF
    Player.REPEAT_MODE_ONE -> RepeatState.ONE
    Player.REPEAT_MODE_ALL -> RepeatState.ALL
    else -> null
}

/** ما يفعله «تشغيل» خارجي (إشعار/بلوتوث) بحسب حالة المشغّل. */
internal enum class ExternalPlayAction {
    /** منتهٍ: أعد الجاري من بدايته ثم شغّل. */
    RESTART_ENDED,

    /** خامل وطابور معروض: جهّز ثم شغّل. */
    PREPARE_AND_PLAY,

    /** غير ذلك: تشغيل عادي. */
    PLAY
}

/**
 * الجولة 31: «تشغيل» من الإشعار/البلوتوث بعد انتهاء
 * الطابور كان play() على مشغّل منتهٍ فلا صوت (زر
 * التطبيق يعيد من البداية)، وبعد stop() خارجي كان
 * play() على مشغّل خامل غير مجهَّز فلا صوت أيضاً.
 */
internal fun resolveExternalPlayAction(
    playbackState: Int,
    hasQueue: Boolean
): ExternalPlayAction = when {
    playbackState == Player.STATE_ENDED ->
        ExternalPlayAction.RESTART_ENDED
    playbackState == Player.STATE_IDLE && hasQueue ->
        ExternalPlayAction.PREPARE_AND_PLAY
    else -> ExternalPlayAction.PLAY
}

/**
 * الجولة 31: حدّة صوت من متحكم خارجي فاسدة
 * (NaN/لانهاية/غير موجبة) تعود 1 بدل أن يرمي
 * PlaybackParameters في خيط الجلسة أو يسمّم الصوت.
 */
internal fun resolveExternalPitch(pitch: Float): Float =
    pitch.takeIf { it.isFinite() && it > 0f } ?: 1.0f

/**
 * الجولة 32 (حزمة C) — قفز داخلي (التالي/السابق/
 * نقرة صف طابور) على مشغّل خامل (stop() خارجي أو
 * خطأ تشغيل أبقى نية التشغيل) كان seek ثم play()
 * على غير مجهَّز فلا صوت — زر التبديل و«تشغيل»
 * الخارجي عولجا في الجولة 31 وبقيت مسارات القفز.
 * الخامل وحده يحتاج prepare قبل التشغيل؛ المنتهي
 * يكفيه القفز، والجاهز/المخزِّن لا يُعاد تجهيزهما.
 */
internal fun needsPrepareBeforePlay(
    playbackState: Int
): Boolean = playbackState == Player.STATE_IDLE

/**
 * مستوى صوت المشغّل (تلاشي مؤقّت النوم): قيمة
 * فاسدة (NaN/لانهاية) تُتجاهل بدل أن تسمّم صوت
 * المشغّل، والصالحة تُقصّ لنطاقها. null = تجاهل.
 */
internal fun resolvePlayerVolume(volume: Float): Float? =
    volume.takeIf { it.isFinite() }?.coerceIn(0f, 1f)

/**
 * الجولة 30: خيار مسار من حوار فُتح قبل تقدّم
 * الطابور أو تحرير المشغّل قد يشير لمجموعة لم تعد
 * في المسارات الحالية أو لنوع آخر — تطبيقه كما
 * هو تجاوزٌ لمجموعة غريبة. يُتحقق من النوع
 * وحدود المؤشر قبل أي تجاوز.
 */
internal fun isTrackOptionValid(
    option: TrackOption,
    groupType: Int,
    groupLength: Int,
    expectedType: Int
): Boolean =
    groupType == expectedType &&
        option.trackIndex in 0 until groupLength

/**
 * الجولة 32 (حزمة C) — خيار مسار قديم لمجموعة
 * من النوع والطول نفسيهما لكن بلغة أخرى (تقدّم
 * الطابور لحظة النقر): فحص النوع/الحدود وحده
 * كان يطبّق مساراً غير الذي نقره المستخدم
 * (دبلجة عربية بدل إنجليزية مثلاً). الخيار
 * صالح فقط إن طابق اسمه ولغته المسار الجاري
 * عند موضعه نفسه؛ isSelected لا يدخل المقارنة
 * فاختياره هو المقصود أصلاً.
 */
internal fun isTrackOptionCurrent(
    option: TrackOption,
    current: TrackOption?
): Boolean =
    current != null &&
        current.groupIndex == option.groupIndex &&
        current.trackIndex == option.trackIndex &&
        current.label == option.label &&
        current.language == option.language

/**
 * الجولة 33 (حزمة C) — موضع المشغّل يُزامَن لحالة
 * التطبيق فقط إن كان لعنصر الجاري المعروض نفسه:
 * بحث خارجي أثناء الإيقاف (شريط الإشعار/البلوتوث)
 * لا نبضة تقدم بعده (الحلقة تقف مع الإيقاف) فكان
 * المنزلق ونقطة الاستئناف على الموضع القديم،
 * وإيقاف بين نبضتين كان يحفظ موضعاً أقدم بنصف
 * ثانية. وانفصال هوية (عنصر غريب في المشغّل أو
 * خط زمني فارغ) لا يدهس موضع استئناف المعروض
 * بصفر أو بموضع غيره — null تعني لا مزامنة.
 */
internal fun resolveSyncedPositionMs(
    currentItemId: String?,
    playerItemId: String?,
    playerPositionMs: Long
): Long? =
    if (currentItemId != null &&
        currentItemId == playerItemId
    ) {
        playerPositionMs.coerceAtLeast(0L)
    } else {
        null
    }

/**
 * الجولة 23 (حزمة D) — «شغّله تالياً» من ورقة الطابور
 * بنقرة واحدة: وجهة نقل عنصر قادم ليصير بعد الجاري
 * مباشرة، بدل نقرات سهم لأعلى بعدد مواضعه. null إن
 * كان جارياً/سابقاً/التالي أصلاً/خارج الطابور.
 */
internal fun queueMoveToNextTarget(
    index: Int,
    currentIndex: Int,
    queueSize: Int
): Int? {
    if (index !in 0 until queueSize ||
        currentIndex !in 0 until queueSize
    ) {
        return null
    }
    val target = currentIndex + 1
    return if (index > target) target else null
}

object PlaybackManager {

    private var exoPlayer: ExoPlayer? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null
    private var appContext: Context? = null
    var equalizerManager: AudioEqualizerManager? = null
        private set
    private val scope = CoroutineScope(Dispatchers.Main + Job())
    private var progressJob: Job? = null

    private val _currentMediaItem = MutableStateFlow<MediaItemData?>(null)
    val currentMediaItem: StateFlow<MediaItemData?> = _currentMediaItem.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    /**
     * الجولة 17 (بند 50) — بدء تشغيل مقطع (انظر
     * [shouldCountPlayStart] وبدء `play()` الصريح):
     * يجمعه ViewModel فيزيد عدّاد «الأكثر تشغيلاً»
     * المحفوظ. إيقاف/استئناف المقطع نفسه لا يبثّ —
     * الاستئناف ليس تشغيلاً جديداً.
     */
    private val _playStarted =
        MutableSharedFlow<MediaItemData>(extraBufferCapacity = 64)
    val playStarted: SharedFlow<MediaItemData> =
        _playStarted.asSharedFlow()

    // الجولة 13 (تدقيق P1): حالة التخزين المؤقت لم تكن
    // معروضة في أي مشغّل — بث بطيء يبدو زراً ميتاً.
    private val _isBuffering = MutableStateFlow(false)
    val isBuffering: StateFlow<Boolean> = _isBuffering.asStateFlow()

    private val _currentPositionMs = MutableStateFlow(0L)
    val currentPositionMs: StateFlow<Long> = _currentPositionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    private val _bufferedPositionMs = MutableStateFlow(0L)
    val bufferedPositionMs: StateFlow<Long> = _bufferedPositionMs.asStateFlow()

    private val _playbackSpeed = MutableStateFlow(1.0f)
    val playbackSpeed: StateFlow<Float> = _playbackSpeed.asStateFlow()

    private val _repeatMode = MutableStateFlow(RepeatState.OFF)
    val repeatMode: StateFlow<RepeatState> = _repeatMode.asStateFlow()

    private val _isShuffle = MutableStateFlow(false)
    val isShuffle: StateFlow<Boolean> = _isShuffle.asStateFlow()

    /**
     * الجولة 16 (حزمة C، تدقيق 52): إبقاء الشاشة مضيئة
     * أثناء تشغيل فيديو — إعداد تشغيل في الإعدادات،
     * افتراضياً مفعّل (سلوك مشغّلات الفيديو المعتاد؛
     * بلا علم كانت الشاشة تنطفئ وسط الفيديو)، ويُحفَظ
     * مع بقية إعدادات التشغيل ويُستعاد عند الإقلاع.
     */
    private val _keepScreenOn = MutableStateFlow(true)
    val keepScreenOn: StateFlow<Boolean> = _keepScreenOn.asStateFlow()

    /**
     * الجولة 17 (حزمة C، بند 51): مضاعف حجم خط الترجمة،
     * يُحفَظ مع بقية إعدادات التشغيل ويُطبَّق على
     * SubtitleView في شاشة الفيديو.
     */
    private val _subtitleTextSizeScale = MutableStateFlow(1.0f)
    val subtitleTextSizeScale: StateFlow<Float> =
        _subtitleTextSizeScale.asStateFlow()

    /**
     * الجولة 18 (حزمة C): تأخير الترجمة بالميلي ثانية
     * (موجب = تظهر متأخرة) ولونها، يُحفَظان مع بقية
     * إعدادات التشغيل ويُطبَّقان فوراً — التأخير عبر
     * عارض النص المزاح، واللون على SubtitleView في
     * شاشة الفيديو.
     */
    private val _subtitleDelayMs = MutableStateFlow(0L)
    val subtitleDelayMs: StateFlow<Long> =
        _subtitleDelayMs.asStateFlow()

    private val _subtitleColorId =
        MutableStateFlow(SUBTITLE_COLOR_OPTIONS.first().id)
    val subtitleColorId: StateFlow<String> =
        _subtitleColorId.asStateFlow()

    private val _queue = MutableStateFlow<List<MediaItemData>>(emptyList())
    val queue: StateFlow<List<MediaItemData>> = _queue.asStateFlow()

    /**
     * v1.0.12 (181) — الترتيب الأصلي للطابور قبل تفعيل الخلط،
     * ليُستعاد عند إيقافه. null تعني لا خلط مفعّل على الطابور
     * الحالي (أو أن طابوراً جديداً بدأ بعد الخلط فصار هو الأساس).
     */
    private var queueOriginalOrder: List<MediaItemData>? = null

    /**
     * الجولة 15 (بند 27) — سرعة/تكرار/خلط محفوظة في
     * تفضيلات خاصة بالتشغيل وتُستعاد عند أول سياق.
     * ضبط قبل وجود مشغّل/سياق لا يُبتلع: الحالة تتحدث
     * فوراً، وإن لم تكن التفضيلات محمّلة بعد تُكتب
     * الحالة الجارية عند تحميلها بدل أن تُدهس بها.
     */
    private var playbackPrefs: SharedPreferences? = null
    private var playbackSettingsLoaded = false
    // كل ضبط على حدة: ضبط سرعة قبل التحميل لا يدهس
    // تكراراً/خلطاً محفوظين من جلسة سابقة.
    private var speedChangedBeforeLoad = false
    private var repeatChangedBeforeLoad = false
    private var shuffleChangedBeforeLoad = false
    private var keepScreenOnChangedBeforeLoad = false
    private var subtitleSizeChangedBeforeLoad = false
    private var subtitleDelayChangedBeforeLoad = false
    private var subtitleColorChangedBeforeLoad = false

    /**
     * خلط مستعاد من جلسة سابقة ينتظر أول طابور جديد
     * ليُطبَّق على ذيله (الطابور فارغ عند الإقلاع فلا
     * معنى لعلم خلط وحده).
     */
    private var pendingRestoredShuffle = false

    private fun loadPlaybackSettings(context: Context) {
        if (playbackSettingsLoaded) return
        playbackSettingsLoaded = true
        val prefs = context.getSharedPreferences(
            "vibe_player_playback", Context.MODE_PRIVATE
        )
        playbackPrefs = prefs
        val restored = resolvePersistedPlaybackSettings(
            speed = if (prefs.contains("playback_speed")) {
                prefs.getFloat("playback_speed", 1.0f)
            } else {
                null
            },
            repeatName = prefs.getString("repeat_mode", null),
            shuffle = prefs.getBoolean("shuffle", false)
        )
        if (!speedChangedBeforeLoad) {
            _playbackSpeed.value = restored.speed
        }
        if (!repeatChangedBeforeLoad) {
            _repeatMode.value = restored.repeat
        }
        if (!shuffleChangedBeforeLoad) {
            _isShuffle.value = restored.shuffle
            pendingRestoredShuffle = restored.shuffle
        }
        if (!keepScreenOnChangedBeforeLoad) {
            _keepScreenOn.value =
                prefs.getBoolean("keep_screen_on", true)
        }
        if (!subtitleSizeChangedBeforeLoad) {
            _subtitleTextSizeScale.value =
                resolveSubtitleTextSizeScale(
                    if (prefs.contains("subtitle_text_size_scale")) {
                        prefs.getFloat("subtitle_text_size_scale", 1.0f)
                    } else {
                        null
                    }
                )
        }
        if (!subtitleDelayChangedBeforeLoad) {
            _subtitleDelayMs.value =
                resolveSubtitleDelayMs(
                    if (prefs.contains("subtitle_delay_ms")) {
                        prefs.getLong("subtitle_delay_ms", 0L)
                    } else {
                        null
                    }
                )
        }
        if (!subtitleColorChangedBeforeLoad) {
            _subtitleColorId.value =
                resolveSubtitleColorId(
                    prefs.getString("subtitle_color_id", null)
                )
        }
        if (speedChangedBeforeLoad || repeatChangedBeforeLoad ||
            shuffleChangedBeforeLoad || keepScreenOnChangedBeforeLoad ||
            subtitleSizeChangedBeforeLoad ||
            subtitleDelayChangedBeforeLoad ||
            subtitleColorChangedBeforeLoad
        ) {
            speedChangedBeforeLoad = false
            repeatChangedBeforeLoad = false
            shuffleChangedBeforeLoad = false
            keepScreenOnChangedBeforeLoad = false
            subtitleSizeChangedBeforeLoad = false
            subtitleDelayChangedBeforeLoad = false
            subtitleColorChangedBeforeLoad = false
            persistPlaybackSettings()
        }
    }

    private enum class PlaybackSetting {
        SPEED, REPEAT, SHUFFLE, KEEP_SCREEN_ON, SUBTITLE_SIZE,
        SUBTITLE_DELAY, SUBTITLE_COLOR
    }

    private fun persistPlaybackSettings(
        changed: PlaybackSetting? = null
    ) {
        val prefs = playbackPrefs
        if (prefs == null) {
            when (changed) {
                PlaybackSetting.SPEED -> speedChangedBeforeLoad = true
                PlaybackSetting.REPEAT -> repeatChangedBeforeLoad = true
                PlaybackSetting.SHUFFLE -> shuffleChangedBeforeLoad = true
                PlaybackSetting.KEEP_SCREEN_ON ->
                    keepScreenOnChangedBeforeLoad = true
                PlaybackSetting.SUBTITLE_SIZE ->
                    subtitleSizeChangedBeforeLoad = true
                PlaybackSetting.SUBTITLE_DELAY ->
                    subtitleDelayChangedBeforeLoad = true
                PlaybackSetting.SUBTITLE_COLOR ->
                    subtitleColorChangedBeforeLoad = true
                null -> {
                    speedChangedBeforeLoad = true
                    repeatChangedBeforeLoad = true
                    shuffleChangedBeforeLoad = true
                    keepScreenOnChangedBeforeLoad = true
                    subtitleSizeChangedBeforeLoad = true
                    subtitleDelayChangedBeforeLoad = true
                    subtitleColorChangedBeforeLoad = true
                }
            }
            return
        }
        prefs.edit()
            .putFloat("playback_speed", _playbackSpeed.value)
            .putString("repeat_mode", _repeatMode.value.name)
            .putBoolean("shuffle", _isShuffle.value)
            .putBoolean("keep_screen_on", _keepScreenOn.value)
            .putFloat(
                "subtitle_text_size_scale",
                _subtitleTextSizeScale.value
            )
            .putLong("subtitle_delay_ms", _subtitleDelayMs.value)
            .putString("subtitle_color_id", _subtitleColorId.value)
            .apply()
    }

    private val _queueIndex = MutableStateFlow(-1)
    val queueIndex: StateFlow<Int> = _queueIndex.asStateFlow()

    private val _abLoopState = MutableStateFlow(ABLoopState())
    val abLoopState: StateFlow<ABLoopState> = _abLoopState.asStateFlow()

    private val _audioTracks = MutableStateFlow<List<TrackOption>>(emptyList())
    val audioTracks: StateFlow<List<TrackOption>> = _audioTracks.asStateFlow()

    private val _subtitleTracks = MutableStateFlow<List<TrackOption>>(emptyList())
    val subtitleTracks: StateFlow<List<TrackOption>> = _subtitleTracks.asStateFlow()

    private var latestTracks: Tracks = Tracks.EMPTY

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _activePlaylistId = MutableStateFlow<String?>(null)
    val activePlaylistId: StateFlow<String?> = _activePlaylistId.asStateFlow()

    var onTrackEndedListener: (() -> Boolean)? = null

    /** أخطاء تشغيل متتالية — تُصفَّر عند أول تشغيل ناجح. */
    private var consecutivePlaybackErrors = 0

    private const val MAX_ERROR_SKIPS = 5

    /**
     * الجولة 5 — مؤقّت «نهاية المقطع»: إيقاف المشغّل عند
     * نهاية المقطع الحالي نفسه (لا نهاية الطابور) ولو كان
     * التكرار مفعّلاً. يُضبط عند تسليح المؤقّت ويُرفع عند
     * إلغائه أو إطلاقه.
     */
    fun setPauseAtEndOfTrack(enabled: Boolean) {
        try {
            exoPlayer?.setPauseAtEndOfMediaItems(enabled)
        } catch (_: Exception) {
        }
    }

    fun init(context: Context) {
        val application = context.applicationContext
        appContext = application
        getOrCreatePlayer(application)
        ensureMediaControllerConnected(application)
    }

    @Synchronized
    fun getOrCreatePlayer(context: Context): ExoPlayer? {
        val application = context.applicationContext
        appContext = application
        loadPlaybackSettings(application)
        if (equalizerManager == null) {
            equalizerManager = AudioEqualizerManager(application)
        }
        if (exoPlayer != null) return exoPlayer

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        // الجولة 18 (حزمة C): مصنع العارضات الافتراضي
        // نفسه مع تغليف عارض النص بإزاحة تأخير الترجمة
        // المحفوظ — يُقرأ حياً عند كل عرض فلا إعادة
        // إنشاء مشغّل عند تغيير التأخير.
        exoPlayer = ExoPlayer.Builder(
            application,
            SubtitleDelayRenderersFactory(application) {
                _subtitleDelayMs.value
            }
        )
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
            .apply {
                addListener(object : Player.Listener {
                    override fun onAudioSessionIdChanged(audioSessionId: Int) {
                        equalizerManager?.attachToSession(audioSessionId)
                    }

                    override fun onIsPlayingChanged(playing: Boolean) {
                        _isPlaying.value = playing
                        if (playing) {
                            startProgressUpdates()
                        } else {
                            stopProgressUpdates()
                            // الجولة 33: موضع لحظة الإيقاف
                            // نفسه لنقطة الاستئناف والمنزلق،
                            // لا آخر نبضة قبلها (انظر الدرز).
                            resolveSyncedPositionMs(
                                _currentMediaItem.value?.id,
                                currentMediaItem?.mediaId,
                                currentPosition
                            )?.let {
                                _currentPositionMs.value = it
                            }
                        }
                    }

                    override fun onPositionDiscontinuity(
                        oldPosition: Player.PositionInfo,
                        newPosition: Player.PositionInfo,
                        reason: Int
                    ) {
                        // الجولة 33: بحث بلا انتقال مقطع
                        // (شريط إشعار أثناء الإيقاف، حلقة
                        // A-B، تخطي خطأ) لم يكن يحدّث
                        // الموضع المعروض/المحفوظ — نبضة
                        // التقدم وحدها كانت، وهي واقفة
                        // مع الإيقاف. انتقال لمقطع جديد
                        // يعالجه مستمع الانتقال، وحارس
                        // الهوية يمنع دهس موضع المعروض
                        // بموضع عنصر غريب أو خط فارغ.
                        resolveSyncedPositionMs(
                            _currentMediaItem.value?.id,
                            newPosition.mediaItem?.mediaId,
                            newPosition.positionMs
                        )?.let {
                            _currentPositionMs.value = it
                        }
                    }

                    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                        // الجولة 5: مؤقّت «نهاية المقطع» — انتقال
                        // تلقائي/تكرار يعني المقطع السابق انتهى
                        // طبيعياً؛ STATE_ENDED وحده لا يصل مع
                        // التكرار ولا وسط الطابور فكان المؤقّت
                        // لا يعمل أبداً. الحارس الأساسي
                        // pauseAtEndOfMediaItems (انظر
                        // setPauseAtEndOfTrack) وهذا احتياطه.
                        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                            reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
                        ) {
                            if (onTrackEndedListener?.invoke() == true) {
                                pause()
                                _isPlaying.value = false
                                stopProgressUpdates()
                            }
                        }
                        val id = mediaItem?.mediaId ?: return
                        // الجولة 14: انتقال يدوي لمقطع غير
                        // المسلَّح له مؤقّت «نهاية المقطع»
                        // يلغيه — لا يبقى مسلحاً لنهاية
                        // مقطع لم يقصده المستخدم.
                        if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_AUTO &&
                            reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
                        ) {
                            SleepTimerManager.onManualTrackChanged(id)
                        }
                        val q = _queue.value
                        // المؤشر من المشغّل نفسه لا بحث بالمعرّف:
                        // المقطع نفسه مرتين في الطابور كان يقفز
                        // المؤشر لأول ظهور دائماً.
                        val playerIdx = currentMediaItemIndex
                        val idx = if (playerIdx in q.indices &&
                            q[playerIdx].id == id
                        ) {
                            playerIdx
                        } else {
                            q.indexOfFirst { it.id == id }
                        }
                        if (idx >= 0) {
                            _queueIndex.value = idx
                            _currentMediaItem.value = q[idx]
                            // الجولة 17 (بند 50): بدء تشغيل
                            // يُعَدّ — تقدّم/تكرار/قفز بنية
                            // تشغيل فقط.
                            if (shouldCountPlayStart(
                                    reason, playWhenReady
                                )
                            ) {
                                _playStarted.tryEmit(q[idx])
                            }
                        }
                        if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) {
                            clearABLoop()
                        }
                        _durationMs.value = duration.coerceAtLeast(0L)
                        _currentPositionMs.value = currentPosition.coerceAtLeast(0L)
                    }

                    override fun onTracksChanged(tracks: Tracks) {
                        latestTracks = tracks
                        parseTracks(tracks)
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        _isBuffering.value =
                            playbackState == Player.STATE_BUFFERING
                        when (playbackState) {
                            Player.STATE_READY -> {
                                consecutivePlaybackErrors = 0
                                _durationMs.value = duration.coerceAtLeast(0L)
                                _bufferedPositionMs.value = bufferedPosition.coerceAtLeast(0L)
                                equalizerManager?.attachToSession(audioSessionId)
                            }
                            Player.STATE_ENDED -> {
                                handleTrackEnded()
                            }
                            else -> Unit
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        // الجولة 5: ملف محذوف/تالف وسط قائمة كان
                        // يوقف التشغيل نهائياً (في الخلفية: صمت
                        // بلا تفسير). تخطٍّ للتالي بحدّ محاولات
                        // متتالية حتى لا يدور على قائمة كلها تالفة.
                        consecutivePlaybackErrors++
                        _isBuffering.value = false
                        val q = _queue.value
                        // الجولة 22: نية التشغيل قبل الخطأ —
                        // تخطٍّ بعد خطأ أثناء الإيقاف كان
                        // يشغّل التالي من تلقائه بلا طلب.
                        val wasPlayWhenReady = playWhenReady
                        // الجولة 15 (بند 42): وجهة التخطي
                        // صريحة بالمؤشر — آخر مقطع مع تكرار
                        // الكل يلتف للبداية حتى لو لم يكن
                        // وضع تكرار المشغّل الداخلي مضبوطاً
                        // (مشغّل أُعيد إنشاؤه مثلاً)، فلا
                        // seekToNextMediaItem صامت بلا حركة.
                        // الجولة 29: الوجهة في فضاء المشغّل
                        // لا المعروض (انظر الدرز النقي) —
                        // انفصال كان يقفز لغير التالي أو
                        // خارج الحدود فينهار المستمع.
                        val playerIds = exoPlayer?.let {
                            playerMediaIds(it)
                        } ?: emptyList()
                        // الجولة 30: فشل المقطع المسلَّح له
                        // مؤقّت «نهاية المقطع» نهايته
                        // فعلياً — لا تخطٍّ لمقطع جديد
                        // يلعب طوال الليل (انظر الدرز).
                        val armedTrackId =
                            SleepTimerManager
                                .endOfTrackArmedTrackId
                        val endOfTrackArmedForFailed =
                            SleepTimerManager.mode.value ==
                                SleepTimerMode.END_OF_TRACK &&
                                armedTrackId != null &&
                                armedTrackId ==
                                playerIds.getOrNull(
                                    currentMediaItemIndex
                                )
                        val plan = resolvePlaybackErrorSkip(
                            queueIds = q.map { it.id },
                            playerIds = playerIds,
                            playerIndex = currentMediaItemIndex,
                            queueIndex = _queueIndex.value,
                            repeat = _repeatMode.value,
                            endOfTrackArmedForFailed =
                                endOfTrackArmedForFailed
                        )
                        val failedItem = plan.failedQueueIndex
                            ?.let { q.getOrNull(it) }
                        val skipTarget = plan.playerTargetIndex
                        if (consecutivePlaybackErrors <= MAX_ERROR_SKIPS &&
                            skipTarget != null
                        ) {
                            _errorMessage.value =
                                playbackErrorMessage(
                                    skipped = true,
                                    errorCode = error.errorCode,
                                    itemTitle = failedItem?.title,
                                    itemUri = failedItem?.mediaUri
                                )
                            seekTo(skipTarget, 0L)
                            prepare()
                            if (shouldPlayAfterErrorSkip(
                                    wasPlayWhenReady
                                )
                            ) {
                                play()
                            } else {
                                pause()
                                _isPlaying.value = false
                            }
                        } else {
                            // لا نص استثناء إنجليزي خام للمستخدم.
                            _errorMessage.value =
                                playbackErrorMessage(
                                    skipped = false,
                                    errorCode = error.errorCode,
                                    itemTitle = failedItem?.title,
                                    itemUri = failedItem?.mediaUri
                                )
                            if (endOfTrackArmedForFailed) {
                                // المؤقّت أطلق بفشل مقطعه:
                                // يُلغى ويُوقَف صراحة فلا
                                // يبقى مسلَّحاً معلّقاً ولا
                                // نية تشغيل تنطلق وحدها.
                                SleepTimerManager.cancel()
                                pause()
                            }
                            _isPlaying.value = false
                        }
                    }
                })
            }

        exoPlayer?.let { player ->
            equalizerManager?.attachToSession(player.audioSessionId)
            // الجولة 15 (بند 27): سرعة/تكرار مضبوطان قبل
            // وجود المشغّل أو مستعادان من جلسة سابقة أو
            // باقيان بعد release() — يُطبَّقان على كل
            // مشغّل جديد لا يُتركان حالة واجهة فقط.
            player.playbackParameters =
                PlaybackParameters(_playbackSpeed.value)
            player.repeatMode = when (_repeatMode.value) {
                RepeatState.OFF -> Player.REPEAT_MODE_OFF
                RepeatState.ALL -> Player.REPEAT_MODE_ALL
                RepeatState.ONE -> Player.REPEAT_MODE_ONE
            }
            // الجولة 27: مؤقّت نهاية مقطع مسلَّح قبل موت
            // المشغّل القديم يُعاد ضبطه على الجديد.
            if (shouldPauseAtEndOfTrackOnCreate(
                    SleepTimerManager.mode.value
                )
            ) {
                runCatching {
                    player.setPauseAtEndOfMediaItems(true)
                }
            }
        }
        return exoPlayer
    }

    private fun parseTracks(tracks: Tracks) {
        val audioList = mutableListOf<TrackOption>()
        val subList = mutableListOf<TrackOption>()

        tracks.groups.forEachIndexed { groupIdx, group ->
            if (group.type == C.TRACK_TYPE_AUDIO) {
                for (i in 0 until group.length) {
                    val format = group.getTrackFormat(i)
                    val lang = format.language?.takeIf { it.isNotBlank() && it != "und" } ?: "افتراضي"
                    val label = format.label?.takeIf { it.isNotBlank() } ?: "صوت ${audioList.size + 1} ($lang)"
                    audioList.add(
                        TrackOption(
                            groupIndex = groupIdx,
                            trackIndex = i,
                            label = label,
                            language = lang,
                            isSelected = group.isTrackSelected(i)
                        )
                    )
                }
            } else if (group.type == C.TRACK_TYPE_TEXT) {
                for (i in 0 until group.length) {
                    val format = group.getTrackFormat(i)
                    val lang = format.language?.takeIf { it.isNotBlank() && it != "und" } ?: "خارجي"
                    val label = format.label?.takeIf { it.isNotBlank() } ?: "ترجمة ${subList.size + 1} ($lang)"
                    subList.add(
                        TrackOption(
                            groupIndex = groupIdx,
                            trackIndex = i,
                            label = label,
                            language = lang,
                            isSelected = group.isTrackSelected(i)
                        )
                    )
                }
            }
        }
        _audioTracks.value = audioList
        _subtitleTracks.value = subList
    }

    private fun ensureMediaControllerConnected(context: Context) {
        if (mediaController != null || controllerFuture != null) return
        try {
            val sessionToken = SessionToken(
                context,
                ComponentName(context, PlaybackService::class.java)
            )
            val future = MediaController.Builder(context, sessionToken).buildAsync()
            controllerFuture = future
            future.addListener(
                {
                    try {
                        mediaController = future.get()
                    } catch (_: Exception) {
                        controllerFuture = null
                    }
                },
                ContextCompat.getMainExecutor(context)
            )
        } catch (_: Exception) {
            controllerFuture = null
        }
    }

    fun getPlayer(): ExoPlayer? = exoPlayer

    fun hasActivePlayback(): Boolean {
        val player = exoPlayer ?: return false
        return (player.isPlaying || player.playWhenReady) && _currentMediaItem.value != null
    }

    fun play(
        item: MediaItemData,
        newQueue: List<MediaItemData>? = null,
        playlistId: String? = null,
        startPositionMs: Long = 0L,
        // الجولة 15 (بند 26): موضع الظهور المقصود عند
        // تكرار المقطع نفسه في القائمة — بلا موضع كان
        // التشغيل يقفز لأول ظهور دائماً.
        startIndex: Int? = null,
        // الجولة 29: التفاف التالي/السابق أثناء
        // الإيقاف كان play() ثم pause() — نبضة صوت
        // وعدّ «بدء تشغيل» كاذب لمقطع لم يُسمَع.
        // false يبنيه موقوفاً من الأصل بلا بثّ عدّ.
        autoPlay: Boolean = true
    ) {
        val ctx = appContext
        val player = exoPlayer ?: (ctx?.let { getOrCreatePlayer(it) }) ?: return
        ctx?.let { ensureMediaControllerConnected(it) }

        val currentQueue = when {
            newQueue != null && newQueue.isNotEmpty() -> {
                if (newQueue.any { it.id == item.id }) newQueue else listOf(item) + newQueue
            }
            _queue.value.isNotEmpty() && _queue.value.any { it.id == item.id } -> _queue.value
            else -> listOf(item)
        }

        val oldQueue = _queue.value
        val oldQueueIds = oldQueue.map { it.id }
        val index = resolvePlayIndex(currentQueue, item, startIndex)
        // الجولة 15 (بند 27): خلط مستعاد يُطبَّق على ذيل
        // أول طابور جديد بعد الإقلاع ويُحفَظ ترتيبه
        // الأصلي، فإيقافه يعيد ترتيب القائمة فعلاً.
        val isNewQueue = shouldResetShuffleOnNewQueue(
            currentQueue.map { it.id }, oldQueueIds
        )
        val effectiveQueue = if (isNewQueue && pendingRestoredShuffle &&
            currentQueue.size > 1
        ) {
            queueOriginalOrder = currentQueue
            _isShuffle.value = true
            pendingRestoredShuffle = false
            shuffledQueue(currentQueue, index)
        } else {
            currentQueue
        }
        _queue.value = effectiveQueue
        _queueIndex.value = index
        _currentMediaItem.value = item
        _activePlaylistId.value = playlistId
        _errorMessage.value = null
        clearABLoop()
        // v1.0.12 (181) + إصلاح جولة المراجعة (QA D2) + درز v1.0.13:
        // طابور جديد (مقاطع مختلفة) يبدأ من جديد — الترتيب الأصلي
        // المحفوظ من خلط سابق لا ينطبق عليه، فالطابور الجديد
        // هو الأساس، وعلامة الخلط تُصفَّر معه: الطابور الجديد
        // يُشغَّل بترتيبه الطبيعي، فبقاء «مخلوط» مرفوعة كان
        // يعرض ترتيباً مخلوطاً كاذباً في ورقة الطابور. أما
        // استدعاء play() على الطابور نفسه (مثل next() عند
        // نهاية القائمة) فيُبقي الترتيب المحفوظ والعلامة حتى
        // يعيد إيقاف الخلط الترتيب الأصلي فعلاً.
        if (isNewQueue && effectiveQueue === currentQueue) {
            if (pendingRestoredShuffle && currentQueue.size <= 1) {
                // خلط مستعاد وطابور مقطع واحد: يبقى
                // الخلط معلّقاً لأول طابور أكبر، ولا
                // يُدهس المحفوظ بتشغيل عابر.
                queueOriginalOrder = null
                _isShuffle.value = true
            } else {
                queueOriginalOrder = null
                _isShuffle.value = false
                pendingRestoredShuffle = false
                persistPlaybackSettings(PlaybackSetting.SHUFFLE)
            }
        }

        // البند 154 — حارس احتياطي: حتى لو وصل موضع نهاية من مسار لم
        // يمرّ بالحارس في ViewModel، يُصحَّح هنا قبل التمرير للمشغّل.
        // بلا أثر عندما تكون مدة العنصر غير معروفة (0).
        val safeStartPositionMs = resolveResumePosition(startPositionMs, item.durationMs)
        // v1.0.12 (181): الخلط مصدره الوحيد ترتيب _queue — لا
        // خلط ثانٍ في ExoPlayer يبدّل ترتيب التشغيل خلف ظهره.
        player.shuffleModeEnabled = false
        // الجولة 10: الطابور نفسه (قد يكون المكتبة كلها) —
        // قفز داخلي بدل إعادة بناء آلاف العناصر وقطع
        // التخزين المؤقت عند كل نقرة.
        val oldTarget = oldQueue.getOrNull(index)
        if (shouldSeekSameQueue(
                newQueueIds = effectiveQueue.map { it.id },
                oldQueueIds = oldQueueIds,
                playerIds = playerMediaIds(player),
                targetItemUnchanged = oldTarget == item
            )
        ) {
            player.seekTo(index, safeStartPositionMs)
            if (player.playbackState == Player.STATE_IDLE ||
                player.playbackState == Player.STATE_ENDED
            ) {
                player.prepare()
            }
            if (autoPlay) {
                player.play()
            } else {
                player.pause()
                _isPlaying.value = false
            }
            return
        }
        val mediaItems = effectiveQueue.map { toMedia3Item(it) }
        player.setMediaItems(mediaItems, index, safeStartPositionMs)
        player.prepare()
        player.playWhenReady = autoPlay
        if (!autoPlay) _isPlaying.value = false
        // الجولة 17 (بند 50): بدء صريح بطابور جديد —
        // انتقاله PLAYLIST_CHANGED لا يُعَدّ في المستمع،
        // فالبثّ هنا وحده. مسار القفز داخل الطابور
        // نفسه أعلاه يمرّ بانتقال SEEK فيُعَدّ هناك
        // بشرط نية التشغيل، فالموقوف لا يُعَدّ في أيٍّ.
        if (autoPlay) _playStarted.tryEmit(item)
    }

    /**
     * v1.0.12 إصلاح جولة المراجعة (مراجع N2): تشغيل قائمة
     * مخلوطة مع حالة خلط متسقة. play() وحده على طابور جديد
     * يصفّر الخلط (QA D2)، لكن هنا التشغيل مخلوط فعلاً،
     * فبعد play() تُرفَع علامة الخلط ويُحفَظ الترتيب الأصلي
     * للقائمة — وإلا أظهرت ورقة الطابور «خلط: متوقف» على
     * طابور مخلوط فعلاً، وعامل إيقاف الخلط الترتيبَ المخلوط
     * أصلياً. الترتيب المخلوط نفسه يبقى كما مرّره المتصل
     * (أول مقطع فيه مختار عشوائياً كما كان).
     */
    fun playShuffledQueue(
        item: MediaItemData,
        shuffledQueue: List<MediaItemData>,
        originalOrder: List<MediaItemData>,
        playlistId: String? = null
    ) {
        play(
            item = item, newQueue = shuffledQueue,
            playlistId = playlistId, startPositionMs = 0L,
            // أول المخلوط هو المقصود ولو تكرر لاحقاً.
            startIndex = 0
        )
        queueOriginalOrder = originalOrder
        _isShuffle.value = true
        pendingRestoredShuffle = false
        persistPlaybackSettings(PlaybackSetting.SHUFFLE)
    }

    /** معرّفات عناصر المشغّل بترتيبها (mediaId). */
    private fun playerMediaIds(player: ExoPlayer): List<String> =
        (0 until player.mediaItemCount).map {
            player.getMediaItemAt(it).mediaId
        }

    /** هل عناصر المشغّل هي الطابور المعروض هوية وترتيباً؟ */
    private fun playerMatchesQueue(player: ExoPlayer): Boolean =
        !shouldResyncQueueToPlayer(
            _queue.value.map { it.id }, playerMediaIds(player)
        ) && _queue.value.isNotEmpty()

    /**
     * الجولة 27+28: مشغّل موجود ومتزامن مع الطابور
     * المعروض هوية وترتيباً قبل أي عملية عليه (انظر
     * [shouldResyncQueueToPlayer]). إعادة المزامنة
     * تبقي الجاري وموضعه ونية التشغيل: موقوف يبقى
     * موقوفاً (لا تشغيل مفاجئ) ومشغِّل يكمل الجاري
     * المعروض بدل أن توقفه نقرة طابور أو تنقلب
     * نقرة إيقافه تشغيلاً. null فقط إن لا سياق
     * لإنشاء مشغّل أصلاً.
     */
    private fun ensurePlayerSyncedToQueue(): ExoPlayer? {
        val player = exoPlayer
            ?: appContext?.let { getOrCreatePlayer(it) }
            ?: return null
        val q = _queue.value
        if (shouldResyncQueueToPlayer(
                q.map { it.id }, playerMediaIds(player)
            )
        ) {
            val idx = _queueIndex.value.coerceIn(0, q.lastIndex)
            _queueIndex.value = idx
            val keepPlaying = shouldKeepPlayingAfterResync(
                player.playWhenReady,
                player.playbackState == Player.STATE_ENDED
            )
            val position = resolveResyncPositionMs(
                playerCurrentId =
                    player.currentMediaItem?.mediaId,
                queueCurrentId = q[idx].id,
                playerPositionMs = player.currentPosition,
                savedPositionMs = _currentPositionMs.value
            )
            player.setMediaItems(
                q.map { toMedia3Item(it) }, idx, position
            )
            player.prepare()
            player.playWhenReady = keepPlaying
            if (!keepPlaying) _isPlaying.value = false
            _currentPositionMs.value = position
        }
        return player
    }

    // Dynamic Queue Operations (Musicolet / Poweramp style)
    /** يعيد true إن أُضيف للطابور، false إن شُغِّل فوراً لفراغه. */
    fun addToQueueNext(item: MediaItemData): Boolean {
        val currentQueue = _queue.value.toMutableList()
        // طابور معروض ومشغّل فارغ/محذوف: يُزامَن أولاً
        // فتُضاف النسخة لطابورها لا تُستبدل به وحيدة.
        val player = if (currentQueue.isEmpty()) {
            null
        } else {
            ensurePlayerSyncedToQueue()
        }
        if (currentQueue.isEmpty() || player == null) {
            play(item)
            return false
        }
        val insertIdx = (_queueIndex.value + 1).coerceIn(0, currentQueue.size)
        currentQueue.add(insertIdx, item)
        _queue.value = currentQueue
        player.addMediaItem(insertIdx, toMedia3Item(item))
        return true
    }

    /** يعيد true إن أُضيف للطابور، false إن شُغِّل فوراً لفراغه. */
    fun addToQueueEnd(item: MediaItemData): Boolean {
        val currentQueue = _queue.value.toMutableList()
        val player = if (currentQueue.isEmpty()) {
            null
        } else {
            ensurePlayerSyncedToQueue()
        }
        if (currentQueue.isEmpty() || player == null) {
            play(item)
            return false
        }
        currentQueue.add(item)
        _queue.value = currentQueue
        player.addMediaItem(toMedia3Item(item))
        return true
    }

    fun playQueueItemAt(index: Int) {
        val q = _queue.value
        if (index !in q.indices) return
        // الجولة 20 (تدقيق L5): نقر الجاري نفسه كان
        // يعيده من الصفر بلا دلالة — نقرة عرضية في
        // محاضرة طويلة تفقد الموضع. الآن يبدّل
        // التشغيل/الإيقاف كزر التشغيل نفسه.
        if (queueTapTogglesCurrent(index, _queueIndex.value)) {
            togglePlayPause()
            return
        }
        // مشغّل فارغ بعد إعادة فتح: يُزامَن من الطابور
        // المعروض فلا يكون النقر seekTo على خط فارغ.
        val player = ensurePlayerSyncedToQueue() ?: return
        _queueIndex.value = index
        _currentMediaItem.value = q[index]
        player.seekTo(index, 0L)
        // الجولة 32: خامل (stop خارجي/خطأ) لا يشغّله
        // play() وحده — يُجهَّز أولاً كزر التبديل.
        if (needsPrepareBeforePlay(player.playbackState)) {
            player.prepare()
        }
        player.play()
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        val queueBeforeMove = _queue.value
        val q = queueBeforeMove.toMutableList()
        if (fromIndex !in q.indices || toIndex !in q.indices || fromIndex == toIndex) return
        ensurePlayerSyncedToQueue()
        val item = q.removeAt(fromIndex)
        q.add(toIndex, item)
        _queue.value = q
        // مهمة 111: نقل يدوي أثناء الخلط كان يُنسى عند
        // إيقافه لأن الاستعادة من الأصلي المحفوظ وحده —
        // يُحدَّث الأصلي بنفس النقل فيثبت الموضع اليدوي.
        queueOriginalOrder?.let { original ->
            queueOriginalOrder =
                applyManualQueueMoveToOriginalOrder(
                    original, queueBeforeMove,
                    fromIndex, toIndex
                ) { it.id }
        }

        val curIdx = _queueIndex.value
        _queueIndex.value = when {
            curIdx == fromIndex -> toIndex
            fromIndex < curIdx && toIndex >= curIdx -> curIdx - 1
            fromIndex > curIdx && toIndex <= curIdx -> curIdx + 1
            else -> curIdx
        }
        exoPlayer?.moveMediaItem(fromIndex, toIndex)
    }

    /** ينقل عنصراً قادماً ليكون التالي بعد الجاري بنقرة. */
    fun moveQueueItemToNext(index: Int): Boolean {
        val target = queueMoveToNextTarget(
            index, _queueIndex.value, _queue.value.size
        ) ?: return false
        moveQueueItem(index, target)
        return true
    }

    fun removeFromQueue(index: Int) {
        val q = _queue.value.toMutableList()
        if (index !in q.indices || q.size <= 1) return
        ensurePlayerSyncedToQueue()
        q.removeAt(index)
        _queue.value = q

        val curIdx = _queueIndex.value
        if (index < curIdx) {
            _queueIndex.value = curIdx - 1
        } else if (index == curIdx) {
            // الجولة 23 (حزمة D): إزالة الجاري تنقل
            // المشغّل للتالي بسبب PLAYLIST_CHANGED الذي
            // لا يمسح حلقة A-B في المستمع (حتى لا تُمسح
            // عند إعادة بناء الطابور نفسه) — فكانت نقاط
            // A-B من المقطع المزال تُطبَّق على خليفته.
            clearABLoop()
            val safeIdx = curIdx.coerceAtMost(q.lastIndex)
            _queueIndex.value = safeIdx
            _currentMediaItem.value = q[safeIdx]
        }
        exoPlayer?.removeMediaItem(index)
    }

    fun clearUpcomingQueue() {
        val q = _queue.value
        val curIdx = _queueIndex.value
        if (curIdx !in q.indices) return
        // الجولة 13 (تدقيق P1): الحوار يعد بمسح «القادم بعد
        // الجاري» فقط — التنفيذ كان يمسح السابق أيضاً خلافاً
        // للوعد وبلا تراجع. الآن يُمسح ما بعد الجاري حصراً،
        // ويبقى السابق والجاري ومؤشره كما هي.
        val remaining = queueAfterClearUpcoming(q, curIdx)
        if (remaining.size == q.size) return
        ensurePlayerSyncedToQueue()
        exoPlayer?.removeMediaItems(curIdx + 1, q.size)
        _queue.value = remaining
        // الترتيب الأصلي قبل الخلط صار بالياً (يحوي مقاطع
        // مُزالة) وعلامة الخلط معه: الباقي بترتيبه الحالي
        // هو الأساس، فلا «مخلوط» على طابور مقصوص.
        queueOriginalOrder = null
        _isShuffle.value = false
        pendingRestoredShuffle = false
        persistPlaybackSettings(PlaybackSetting.SHUFFLE)
    }
    // A-B Repeat Loop
    fun togglePointA() {
        // الجولة 28: نقطة A من موضع الجاري المعروض —
        // مشغّل فارغ بعد إعادة فتح كان يضعها عند 0.
        if (_queue.value.isNotEmpty()) {
            ensurePlayerSyncedToQueue()
        }
        val pos = exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: _currentPositionMs.value
        val cur = _abLoopState.value
        if (cur.pointAMs != null && cur.isActive) {
            clearABLoop()
        } else {
            _abLoopState.value = ABLoopState(pointAMs = pos, pointBMs = null, isActive = false)
        }
    }

    fun togglePointB() {
        if (_queue.value.isNotEmpty()) {
            ensurePlayerSyncedToQueue()
        }
        val pos = exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: _currentPositionMs.value
        val cur = _abLoopState.value
        // الجولة 15 (بند 40): B بلا A كانت تبدأ حلقة
        // من 0 صامتاً — الآن تُرفض برسالة معلنة ولا
        // حلقة، وB قبل A أو قريبة منها كذلك.
        val loop = resolveABLoopOnB(cur, pos)
        if (loop == null) {
            _errorMessage.value = abLoopRejectionMessage(cur)
            return
        }
        _abLoopState.value = loop
        exoPlayer?.seekTo(loop.pointAMs ?: pos)
    }

    fun clearABLoop() {
        _abLoopState.value = ABLoopState()
    }

    // Subtitles & Audio Tracks
    fun selectAudioTrack(option: TrackOption) {
        val player = exoPlayer ?: return
        val group = latestTracks.groups.getOrNull(option.groupIndex) ?: return
        // الجولة 30: خيار قديم لمجموعة تغيّرت (تقدّم
        // الطابور والحوار مفتوح) لا يُطبَّق على غيرها.
        if (!isTrackOptionValid(
                option, group.type, group.length,
                C.TRACK_TYPE_AUDIO
            )
        ) {
            return
        }
        // الجولة 32: الاسم/اللغة يطابقان الجاري عند
        // الموضع نفسه لا النوع والحدود وحدهما.
        parseTracks(latestTracks)
        if (!isTrackOptionCurrent(
                option,
                _audioTracks.value.firstOrNull {
                    it.groupIndex == option.groupIndex &&
                        it.trackIndex == option.trackIndex
                }
            )
        ) {
            return
        }
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
            .build()
    }

    fun selectSubtitleTrack(option: TrackOption?) {
        val player = exoPlayer ?: return
        if (option == null) {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .build()
            return
        }
        val group = latestTracks.groups.getOrNull(option.groupIndex) ?: return
        if (!isTrackOptionValid(
                option, group.type, group.length,
                C.TRACK_TYPE_TEXT
            )
        ) {
            return
        }
        parseTracks(latestTracks)
        if (!isTrackOptionCurrent(
                option,
                _subtitleTracks.value.firstOrNull {
                    it.groupIndex == option.groupIndex &&
                        it.trackIndex == option.trackIndex
                }
            )
        ) {
            return
        }
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
            .build()
    }

    /**
     * يرفق ترجمة خارجية بالجاري ويعيد هل طُبّقت حياً.
     * [targetItemId] إن مُرّر واختلف عن الجاري (تقدّم
     * الطابور أثناء اختيار الملف) لا يُلمس الجاري ولا
     * طابوره — الترجمة محفوظة لهدفها في المكتبة.
     */
    fun attachExternalSubtitle(
        subtitleUri: String,
        fileName: String? = null,
        targetItemId: String? = null
    ): Boolean {
        val player = exoPlayer ?: return false
        val item = _currentMediaItem.value ?: return false
        if (targetItemId != null && item.id != targetItemId) {
            return false
        }
        val updatedItem = item.copy(subtitleUri = subtitleUri)
        _currentMediaItem.value = updatedItem

        val idx = _queueIndex.value
        // الجولة 24: كل نسخ المقطع في الطابور تأخذ
        // الترجمة لا الجارية وحدها (انظر الدرز النقي).
        _queue.value = queueWithSubtitleAttached(
            _queue.value, item.id, subtitleUri
        )

        // الجولة 28: موضع/نية من الجاري المعروض — مشغّل
        // فارغ أو منفصل بعدد متساوٍ موضعه 0 أو لعنصر
        // غريب، فالإرفاق كان يعيد الجاري لبدايته.
        val currentPos = resolveResyncPositionMs(
            playerCurrentId = player.currentMediaItem?.mediaId,
            queueCurrentId = item.id,
            playerPositionMs = player.currentPosition,
            savedPositionMs = _currentPositionMs.value
        )
        val wasPlaying = shouldKeepPlayingAfterResync(
            player.playWhenReady,
            player.playbackState == Player.STATE_ENDED
        )
        // الجولة 20: تجاوز مسار ترجمة مدمج مختار سابقاً
        // كان يبقى مثبّتاً فيحجب الخارجية المرفقة رغم
        // نجاح الإرفاق ظاهرياً — يُمسح التجاوز فيُختار
        // الافتراضي (الخارجية) فعلاً.
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .build()
        val mediaItem = toMedia3Item(updatedItem, fileName)
        // الجولة 28: التزامن بالهوية لا العدد — منفصل
        // بعدد متساوٍ كان يستبدل صفوفاً غير صفوفها
        // ويبقي بقية عناصره الغريبة في المشغّل.
        if (playerMatchesQueue(player) &&
            idx in _queue.value.indices
        ) {
            // كل نسخ المقطع في عناصر المشغّل أيضاً،
            // ببيانات كل نسخة كما هي في الطابور.
            _queue.value.forEachIndexed { qIdx, qItem ->
                if (qItem.id == item.id) {
                    player.replaceMediaItem(
                        qIdx, toMedia3Item(qItem, fileName)
                    )
                }
            }
        } else {
            // الجولة 21+28: مؤشر خارج عناصر المشغّل أو
            // انفصال هوية — تزامن كامل من الطابور
            // المعروض بدل استبدال صف واحد أو مسحه.
            val queueItems = _queue.value.map {
                if (it.id == updatedItem.id) mediaItem
                else toMedia3Item(it)
            }
            if (queueItems.isEmpty()) {
                player.setMediaItem(mediaItem, currentPos)
            } else {
                player.setMediaItems(
                    queueItems,
                    idx.coerceIn(0, queueItems.lastIndex),
                    currentPos
                )
            }
        }
        player.seekTo(currentPos)
        player.prepare()
        if (wasPlaying) player.play()
        return true
    }

    /**
     * الجولة 25 (حزمة C): فصل ترجمة خارجية أُرفقت
     * خطأً — لم يكن له سبيل: «بدون ترجمة» يعطّل
     * مسار النص لجلسة التشغيل وحدها، والرابط
     * المحفوظ يعيدها عند كل تشغيل تالٍ. الفصل
     * يمسح الرابط من الجاري وكل نسخ الطابور
     * ويعيد بناء عناصرها بلا ترجمة مع حفظ الموضع
     * وحالة التشغيل؛ هدف ليس الجاري تُمسح نسخ
     * طابوره فقط فلا تظهر ترجمته عند وصوله.
     * يعيد هل كان للهدف ترجمة أصلاً.
     */
    fun detachExternalSubtitle(targetItemId: String): Boolean {
        val hadSubtitle = _queue.value.any {
            it.id == targetItemId &&
                !it.subtitleUri.isNullOrBlank()
        } || (_currentMediaItem.value?.id == targetItemId &&
            !_currentMediaItem.value?.subtitleUri.isNullOrBlank())
        if (!hadSubtitle) return false
        _queue.value = queueWithSubtitleAttached(
            _queue.value, targetItemId, null
        )
        val item = _currentMediaItem.value
        val isCurrent = item?.id == targetItemId
        if (isCurrent) {
            _currentMediaItem.value =
                item.copy(subtitleUri = null)
        }
        val player = exoPlayer ?: return true
        val currentPos = resolveResyncPositionMs(
            playerCurrentId = player.currentMediaItem?.mediaId,
            queueCurrentId =
                _queue.value.getOrNull(_queueIndex.value)?.id
                    ?: item?.id,
            playerPositionMs = player.currentPosition,
            savedPositionMs = _currentPositionMs.value
        )
        val wasPlaying = shouldKeepPlayingAfterResync(
            player.playWhenReady,
            player.playbackState == Player.STATE_ENDED
        )
        // الجولة 28: بالهوية لا العدد (انظر الإرفاق).
        val synced = playerMatchesQueue(player)
        var replacedCurrent = false
        _queue.value.forEachIndexed { qIdx, qItem ->
            if (qItem.id == targetItemId &&
                synced &&
                qIdx in 0 until player.mediaItemCount
            ) {
                player.replaceMediaItem(
                    qIdx, toMedia3Item(qItem)
                )
                if (qIdx == _queueIndex.value) {
                    replacedCurrent = true
                }
            }
        }
        if (isCurrent && !replacedCurrent) {
            // طابور مشغّل غير متزامن مع الواجهة: تزامن
            // كامل كمسار الإرفاق بدل عنصر وحيد يمسح
            // الطابور.
            val queueItems = _queue.value.map { toMedia3Item(it) }
            if (queueItems.isEmpty()) {
                _currentMediaItem.value?.let {
                    player.setMediaItem(
                        toMedia3Item(it), currentPos
                    )
                }
            } else {
                player.setMediaItems(
                    queueItems,
                    _queueIndex.value
                        .coerceIn(0, queueItems.lastIndex),
                    currentPos
                )
            }
            replacedCurrent = true
        }
        if (replacedCurrent) {
            player.seekTo(currentPos)
            player.prepare()
            if (wasPlaying) player.play()
        }
        return true
    }

    private fun toMedia3Item(item: MediaItemData, subtitleLabel: String? = null): MediaItem {
        val artworkParsed = item.artworkUri.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
        val metadata = MediaMetadata.Builder()
            .setTitle(item.title)
            .setArtist(item.artistOrDesc)
            .setDisplayTitle(item.title)
            .setSubtitle(item.category)
            .setArtworkUri(artworkParsed)
            .setMediaType(
                if (item.mediaType == MediaType.VIDEO) MediaMetadata.MEDIA_TYPE_VIDEO
                else MediaMetadata.MEDIA_TYPE_MUSIC
            )
            .build()

        val builder = MediaItem.Builder()
            .setUri(Uri.parse(item.mediaUri))
            .setMediaId(item.id)
            .setMediaMetadata(metadata)

        val subUriStr = item.subtitleUri
        if (!subUriStr.isNullOrBlank()) {
            // الجولة 21: النوع من امتداد الملف نفسه لا
            // «يحتوي» في المسار (مجلد اسمه x.vtt كان
            // يقلب SRT إلى VTT)، والاسم المعروض احتياط
            // لرابط بلا امتداد — ومنه .ass الذي كان غائباً.
            val format = externalSubtitleFormatOfName(subUriStr)
                ?: externalSubtitleFormatOfName(subtitleLabel)
            // الجولة 33: نوع MIME من الصيغة المفحوصة
            // بدرز واحد (TTML صارت مدعومة كغيرها).
            val mime = externalSubtitleMimeType(format)
            val subConfig = MediaItem.SubtitleConfiguration.Builder(Uri.parse(subUriStr))
                .setMimeType(mime)
                .setLabel(subtitleLabel ?: "ترجمة خارجية")
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                .build()
            builder.setSubtitleConfigurations(listOf(subConfig))
        }

        return builder.build()
    }

    fun togglePlayPause() {
        // الجولة 27: جارٍ معروض ومشغّل فارغ/محذوف بعد
        // إعادة فتح — يُزامَن الطابور بموضعه المحفوظ
        // فيستأنف الزر من حيث وقف بدل play على فارغ.
        val player = ensurePlayerSyncedToQueue() ?: return
        // الجولة 28: الحكم بنية التشغيل لا isPlaying —
        // نقرة إيقاف أثناء التخزين المؤقت (أو بعد
        // مزامنة حفظت النية) كانت تُقرأ «شغّل» فلا
        // توقف شيئاً. المنتهي وحده يُعاد من بدايته.
        when {
            player.playbackState == Player.STATE_ENDED -> {
                player.seekTo(0)
                player.play()
            }
            player.playWhenReady -> player.pause()
            // الجولة 31: خامل بعناصر متزامنة (stop()
            // من متحكم خارجي أو خطأ) — play() وحده
            // على غير مجهَّز زر ميت، يُجهَّز أولاً.
            player.playbackState == Player.STATE_IDLE &&
                player.mediaItemCount > 0 -> {
                player.prepare()
                player.play()
            }
            else -> player.play()
        }
    }

    fun seekTo(positionMs: Long) {
        // الجولة 28: بحث/تخطٍّ قبل أول تشغيل بعد إعادة
        // فتح كان على مشغّل فارغ/منفصل — يُزامَن أولاً
        // فيقع على الجاري المعروض وموضعه المحفوظ.
        val player = if (_queue.value.isEmpty()) {
            exoPlayer ?: return
        } else {
            ensurePlayerSyncedToQueue() ?: return
        }
        // الجولة 15 (بند 41): مدة مجهولة قبل الجاهزية
        // لا تقيّد البحث بـ 1ms — الموضع يُمرَّر كما هو
        // والمشغّل يطبّقه عند الجاهزية.
        val knownDuration = player.duration.takeIf { it > 0L }
            ?: _durationMs.value
        val safePos = resolveSeekTarget(positionMs, knownDuration)
        player.seekTo(safePos)
        _currentPositionMs.value = safePos
    }

    fun skipForward(seconds: Long = 10) {
        // بلا مزامنة: موضع مشغّل فارغ 0 فـ«+10» بعد
        // إعادة فتح عند 30:00 كانت تقفز إلى 0:10.
        val player = if (_queue.value.isEmpty()) {
            exoPlayer ?: return
        } else {
            ensurePlayerSyncedToQueue() ?: return
        }
        val dur = player.duration.takeIf { it > 0 } ?: _durationMs.value
        val maxTarget = if (dur > 0) dur else Long.MAX_VALUE
        val newPos = (player.currentPosition + seconds * 1000).coerceAtMost(maxTarget)
        player.seekTo(newPos)
        _currentPositionMs.value = newPos
    }

    fun skipBackward(seconds: Long = 10) {
        val player = if (_queue.value.isEmpty()) {
            exoPlayer ?: return
        } else {
            ensurePlayerSyncedToQueue() ?: return
        }
        val newPos = (player.currentPosition - seconds * 1000).coerceAtLeast(0L)
        player.seekTo(newPos)
        _currentPositionMs.value = newPos
    }

    fun next() {
        val q = _queue.value
        if (q.isEmpty()) return
        // الجولة 29: النية قبل المزامنة — مزامنة
        // منتهٍ منفصل تصفّر playWhenReady فكان
        // «التالي» بعد انتهاء الطابور يبقى موقوفاً،
        // ومشغّل فارغ معروض موقوفاً نيته false فلا
        // ينطلق وحده (جولة 28).
        val wasPlayWhenReady = exoPlayer?.playWhenReady
            ?: _isPlaying.value
        // الجولة 28: مزامنة هوية أولاً — «التالي» على
        // مشغّل منفصل بعدد متساوٍ كان يشغّل عنصراً
        // غير التالي المعروض.
        val player = ensurePlayerSyncedToQueue()
        // الجولة 23 (حزمة D): حفظ حالة الإيقاف — تخطٍّ
        // يدوي أثناء الإيقاف لا يشغّل من تلقائه.
        // الجولة 30: تكرار المقطع الواحد يستثنى من
        // قفز المشغّل الداخلي (يعيد الجاري) إلى قفز
        // صريح أدناه (انظر manualSkipUsesPlayerItemSkip).
        if (player != null && manualSkipUsesPlayerItemSkip(
                _repeatMode.value, player.hasNextMediaItem()
            )
        ) {
            player.seekToNextMediaItem()
            if (shouldPlayAfterManualSkip(wasPlayWhenReady)) {
                // الجولة 32: قفز على خامل (خطأ أبقى
                // النية) يحتاج تجهيزاً قبل التشغيل.
                if (needsPrepareBeforePlay(
                        player.playbackState
                    )
                ) {
                    player.prepare()
                }
                player.play()
            } else {
                player.pause()
            }
            return
        }
        if (player != null &&
            _repeatMode.value == RepeatState.ONE
        ) {
            val targetIdx = manualSkipTargetIndex(
                _queueIndex.value, q.size, forward = true
            )
            if (targetIdx != null &&
                targetIdx in 0 until player.mediaItemCount
            ) {
                player.seekTo(targetIdx, 0L)
                _queueIndex.value = targetIdx
                _currentMediaItem.value = q[targetIdx]
                _currentPositionMs.value = 0L
                if (shouldPlayAfterManualSkip(
                        wasPlayWhenReady
                    )
                ) {
                    if (needsPrepareBeforePlay(
                            player.playbackState
                        )
                    ) {
                        player.prepare()
                    }
                    player.play()
                } else {
                    player.pause()
                    _isPlaying.value = false
                }
                return
            }
        }
        // v1.0.12 (181): لا اختيار عشوائي هنا بعد اليوم — الخلط
        // يعيش في ترتيب _queue نفسه (toggleShuffle)، وnext()
        // تتقدم تسلسلياً في ذلك الترتيب، فيتطابق ما يُعرض في
        // ورقة الطابور مع ما سيُشغَّل فعلاً.
        val nextIdx = manualSkipTargetIndex(
            _queueIndex.value, q.size, forward = true
        ) ?: return
        play(
            q[nextIdx], playlistId = _activePlaylistId.value,
            startIndex = nextIdx,
            autoPlay = shouldPlayAfterManualSkip(wasPlayWhenReady)
        )
    }

    fun previous() {
        val q = _queue.value
        if (q.isEmpty()) return
        // الجولة 29: النية قبل المزامنة كـnext.
        val wasPlayWhenReady = exoPlayer?.playWhenReady
            ?: _isPlaying.value
        // الجولة 28: كـnext — موضع/سابق المشغّل لا
        // يُقرآن قبل مزامنة هويته مع المعروض، فموضع
        // عنصر غريب لا يقرر «أعد من البداية».
        val player = ensurePlayerSyncedToQueue()
        if (player != null && player.currentPosition > 3000L) {
            seekTo(0L)
            // الجولة 32: إعادة من البداية على خامل
            // بنية تشغيل باقية (خطأ) كانت بحثاً على
            // غير مجهَّز فلا صوت؛ الموقوف يبقى موقوفاً.
            if (wasPlayWhenReady &&
                needsPrepareBeforePlay(player.playbackState)
            ) {
                player.prepare()
                player.play()
            }
            return
        }
        if (player != null && manualSkipUsesPlayerItemSkip(
                _repeatMode.value,
                player.hasPreviousMediaItem()
            )
        ) {
            player.seekToPreviousMediaItem()
            if (shouldPlayAfterManualSkip(wasPlayWhenReady)) {
                // الجولة 32: قفز على خامل (خطأ أبقى
                // النية) يحتاج تجهيزاً قبل التشغيل.
                if (needsPrepareBeforePlay(
                        player.playbackState
                    )
                ) {
                    player.prepare()
                }
                player.play()
            } else {
                player.pause()
            }
            return
        }
        // الجولة 30: كـnext — تكرار الواحد يقفز
        // صراحة للسابق بدل إعادة الجاري.
        if (player != null &&
            _repeatMode.value == RepeatState.ONE
        ) {
            val targetIdx = manualSkipTargetIndex(
                _queueIndex.value, q.size, forward = false
            )
            if (targetIdx != null &&
                targetIdx in 0 until player.mediaItemCount
            ) {
                player.seekTo(targetIdx, 0L)
                _queueIndex.value = targetIdx
                _currentMediaItem.value = q[targetIdx]
                _currentPositionMs.value = 0L
                if (shouldPlayAfterManualSkip(
                        wasPlayWhenReady
                    )
                ) {
                    if (needsPrepareBeforePlay(
                            player.playbackState
                        )
                    ) {
                        player.prepare()
                    }
                    player.play()
                } else {
                    player.pause()
                    _isPlaying.value = false
                }
                return
            }
        }
        val prevIdx = manualSkipTargetIndex(
            _queueIndex.value, q.size, forward = false
        ) ?: return
        play(
            q[prevIdx], playlistId = _activePlaylistId.value,
            startIndex = prevIdx,
            autoPlay = shouldPlayAfterManualSkip(wasPlayWhenReady)
        )
    }

    /**
     * الجولة 31 (حزمة C) — معالجات المتحكم الخارجي
     * (إشعار/بلوتوث/ساعة/سيارة عبر MediaSession):
     * الجلسة تلفّ المشغّل بـSessionPlayer فيحوّل هذه
     * الأوامر هنا بدل المشغّل الخام، فلا تتجاوز
     * حالة التطبيق (طابور/تكرار/خلط/سرعة محفوظة).
     * يعيد true إن عولج الأمر هنا، وfalse تعني
     * فوّضه للمشغّل كما كان حرفياً.
     */
    fun handleExternalSkip(forward: Boolean): Boolean {
        if (!externalSkipUsesManager(
                _repeatMode.value, _queue.value.size
            )
        ) {
            return false
        }
        if (forward) next() else previous()
        return true
    }

    /** «تشغيل» خارجي صريح — لا يوقف أبداً كالتبديل. */
    fun handleExternalPlay(): Boolean {
        if (exoPlayer == null) return false
        val player = if (_queue.value.isEmpty()) {
            exoPlayer ?: return false
        } else {
            ensurePlayerSyncedToQueue() ?: return false
        }
        when (resolveExternalPlayAction(
            player.playbackState,
            _queue.value.isNotEmpty()
        )) {
            ExternalPlayAction.RESTART_ENDED -> {
                player.seekTo(0)
                player.play()
            }
            ExternalPlayAction.PREPARE_AND_PLAY -> {
                player.prepare()
                player.play()
            }
            ExternalPlayAction.PLAY -> player.play()
        }
        return true
    }

    /**
     * الجولة 33 (حزمة C) — بحث خارجي لمؤشر وموضع
     * (متحكم يختار مقطعاً من الطابور المعروض له):
     * كان يصل المشغّل الخام، فانفصال هوية يقفز
     * لعنصر غير المعروض عند المؤشر نفسه، وبحث
     * للمؤشر الجاري نفسه أثناء الإيقاف لا انتقال
     * بعده فيبقى الموضع المعروض قديماً. يُزامَن
     * الطابور أولاً ويُحدَّث المؤشر/الجاري/الموضع
     * صراحة، ونية التشغيل لا تُمسّ (بحث الموقوف
     * يبقى موقوفاً كالخام). مؤشر خارج الطابور
     * يُتجاهل بدل أن يرمي المشغّل في خيط الجلسة،
     * وطابور فارغ يُفوَّض للخام (عناصر بلا طابور
     * معروض). يعيد هل عولج هنا.
     */
    fun handleExternalSeekToIndex(
        index: Int,
        positionMs: Long
    ): Boolean {
        val q = _queue.value
        if (q.isEmpty()) return false
        if (index !in q.indices) return true
        val player = ensurePlayerSyncedToQueue()
            ?: return true
        val safePos = resolveSeekTarget(
            positionMs, q[index].durationMs
        )
        if (index != _queueIndex.value) {
            _queueIndex.value = index
            _currentMediaItem.value = q[index]
        }
        player.seekTo(index, safePos)
        _currentPositionMs.value = safePos
        return true
    }

    fun handleExternalSetRepeatMode(mode: Int): Boolean {
        val state = repeatStateFromPlayerRepeatMode(mode)
            ?: return false
        setRepeatMode(state)
        return true
    }

    /**
     * خلط خارجي: الخلط يعيش في ترتيب الطابور نفسه
     * والمشغّل بلا خلط دائماً — تفعيل
     * shuffleModeEnabled على المشغّل الخام كان
     * يكسر تطابق ورقة الطابور مع ما يُشغَّل.
     * يُوجَّه لtoggleShuffle عند اختلافه عن الحالي.
     */
    fun handleExternalSetShuffle(enabled: Boolean) {
        if (enabled != _isShuffle.value) toggleShuffle()
    }

    /**
     * سرعة/حدة من متحكم خارجي: السرعة تُقصّ لمدى
     * التطبيق وتُحفَظ كضبطها من الواجهة (وإلا بقيت
     * حالة السرعة المعروضة والمحفوظة على القديمة)،
     * والحدة تُحفَظ على المشغّل كما أرسلها المتحكم
     * بعد تنقيتها — لا ميزة تُحذف.
     */
    fun handleExternalPlaybackParameters(
        speed: Float,
        pitch: Float
    ) {
        val resolvedSpeed = resolvePlaybackSpeed(speed)
        _playbackSpeed.value = resolvedSpeed
        exoPlayer?.playbackParameters = PlaybackParameters(
            resolvedSpeed, resolveExternalPitch(pitch)
        )
        persistPlaybackSettings(PlaybackSetting.SPEED)
    }

    /**
     * الجولة 15 (بند 27): ضبط السرعة قبل وجود مشغّل لا
     * يُبتلع — الحالة تُحفظ وتُطبَّق عند إنشاء المشغّل.
     * [persist] false لسرعة الضغط المطوّل المؤقتة حتى
     * لا تُحفظ 2x إن ماتت العملية وسط الضغط.
     */
    fun setPlaybackSpeed(speed: Float, persist: Boolean = true) {
        val clamped = resolvePlaybackSpeed(speed)
        _playbackSpeed.value = clamped
        exoPlayer?.playbackParameters = PlaybackParameters(clamped)
        if (persist) persistPlaybackSettings(PlaybackSetting.SPEED)
    }

    /** إبقاء الشاشة مضيئة أثناء الفيديو — يُحفَظ فوراً. */
    fun setKeepScreenOn(enabled: Boolean) {
        _keepScreenOn.value = enabled
        persistPlaybackSettings(PlaybackSetting.KEEP_SCREEN_ON)
    }

    /** حجم خط الترجمة — يُحفَظ فوراً ويُطبَّق في شاشة الفيديو. */
    fun setSubtitleTextSizeScale(scale: Float) {
        _subtitleTextSizeScale.value =
            resolveSubtitleTextSizeScale(scale)
        persistPlaybackSettings(PlaybackSetting.SUBTITLE_SIZE)
    }

    /**
     * تأخير الترجمة — يُحفَظ فوراً ويُطبَّق على الجملة
     * الجارية نفسها لا التالية فقط: عارض النص يحتفظ
     * بجملته الحالية حتى موعدها، فبحثٌ عند الموضع
     * نفسه يعيد قراءة الترجمة بالموضع المزاح الجديد.
     * بلا مشغّل جاهز لا بحث — التأخير المحفوظ يطبّقه
     * العارض عند أول عرض.
     */
    fun setSubtitleDelayMs(delayMs: Long) {
        val resolved = resolveSubtitleDelayMs(delayMs)
        if (resolved == _subtitleDelayMs.value) return
        _subtitleDelayMs.value = resolved
        persistPlaybackSettings(PlaybackSetting.SUBTITLE_DELAY)
        exoPlayer?.let { player ->
            if (player.playbackState == Player.STATE_READY ||
                player.playbackState == Player.STATE_BUFFERING
            ) {
                player.seekTo(player.currentPosition)
            }
        }
    }

    /** خطوة تأخير واحدة من واجهة الضبط (± ربع ثانية). */
    fun stepSubtitleDelay(steps: Int) {
        setSubtitleDelayMs(
            steppedSubtitleDelayMs(_subtitleDelayMs.value, steps)
        )
    }

    /** لون الترجمة — يُحفَظ فوراً ويُطبَّق في شاشة الفيديو. */
    fun setSubtitleColorId(colorId: String) {
        _subtitleColorId.value = resolveSubtitleColorId(colorId)
        persistPlaybackSettings(PlaybackSetting.SUBTITLE_COLOR)
    }

    /**
     * الجولة 19 (حزمة C) + 24 (حزمة E): بعد استعادة
     * نسخ احتياطي كتب إعدادات الترجمة والتشغيل
     * (سرعة/شاشة/تكرار) في التفضيلات، تُعاد قراءتها
     * إلى الحالة الجارية فوراً (كالمعادل) — بلا هذا
     * تبقى القيم القديمة في الذاكرة وتدهس المستعادة
     * عند أول ضبط لاحق. مفتاح غائب (نسخ قديم جزئي)
     * يبقي قيمته الجارية كما هي: قيمته في التفضيلات
     * هي الحالية أصلاً فإعادة ضبطها لا تغيّر شيئاً.
     */
    fun reloadSubtitleSettingsFromPrefs(context: Context) {
        val prefs = context.getSharedPreferences(
            AppBackup.PLAYBACK_PREFS, Context.MODE_PRIVATE
        )
        // تُقرأ القيم كلها قبل أي ضبط: كل ضبط يحفظ
        // الحالة الجارية كاملة، فقراءة لاحقة كانت
        // ستقرأ القيمة القديمة المدهوسة لا المستعادة.
        val all = prefs.all
        val size = AppBackup.sanitizeSubtitleSetting(
            "subtitle_text_size_scale",
            all["subtitle_text_size_scale"]
        ) as? Float
        val delay = AppBackup.sanitizeSubtitleSetting(
            "subtitle_delay_ms", all["subtitle_delay_ms"]
        ) as? Long
        val color = AppBackup.sanitizeSubtitleSetting(
            "subtitle_color_id", all["subtitle_color_id"]
        ) as? String
        val speed = AppBackup.sanitizeSubtitleSetting(
            "playback_speed", all["playback_speed"]
        ) as? Float
        val keepScreenOn = AppBackup.sanitizeSubtitleSetting(
            "keep_screen_on", all["keep_screen_on"]
        ) as? Boolean
        val repeat = (AppBackup.sanitizeSubtitleSetting(
            "repeat_mode", all["repeat_mode"]
        ) as? String)?.let { name ->
            RepeatState.entries.firstOrNull { it.name == name }
        }
        size?.let { setSubtitleTextSizeScale(it) }
        delay?.let { setSubtitleDelayMs(it) }
        color?.let { setSubtitleColorId(it) }
        speed?.let { setPlaybackSpeed(it) }
        keepScreenOn?.let { setKeepScreenOn(it) }
        repeat?.let { setRepeatMode(it) }
    }

    /** وضع تكرار محدد (استعادة نسخ) — يُحفَظ ويُطبَّق فوراً. */
    fun setRepeatMode(mode: RepeatState) {
        _repeatMode.value = mode
        exoPlayer?.repeatMode = when (mode) {
            RepeatState.OFF -> Player.REPEAT_MODE_OFF
            RepeatState.ALL -> Player.REPEAT_MODE_ALL
            RepeatState.ONE -> Player.REPEAT_MODE_ONE
        }
        persistPlaybackSettings(PlaybackSetting.REPEAT)
    }

    /** كالسرعة: التكرار قبل وجود مشغّل يُحفظ لا يُبتلع. */
    fun cycleRepeatMode() {
        setRepeatMode(
            when (_repeatMode.value) {
                RepeatState.OFF -> RepeatState.ALL
                RepeatState.ALL -> RepeatState.ONE
                RepeatState.ONE -> RepeatState.OFF
            }
        )
    }

    /**
     * v1.0.12 (181) — الخلط مصدر واحد: ترتيب _queue نفسه.
     * كان قبل هذا يفعّل `player.shuffleModeEnabled` بينما بقي
     * _queue بترتيبه الأصلي، فكانت ورقة الطابور تعرض ترتيباً
     * وExoPlayer يشغّل ترتيباً آخر، وكان next() يختار عشوائياً
     * بنفسه — آليتا خلط متوازيتان. الآن: التفعيل يحفظ الترتيب
     * الأصلي ويخلط ما بعد المقطع الجاري فقط (المقطع الجاري لا
     * يقفز)، والإيقاف يعيد الترتيب الأصلي؛ وExoPlayer يبقى
     * بلا خلط دائماً (انظر play) فيتبع _queue حرفياً. يُعاد
     * مزامنة عناصر المشغّل مع الطابور الجديد مع الحفاظ على
     * الموضع وحالة التشغيل/الإيقاف.
     */
    fun toggleShuffle() {
        val shuffle = !_isShuffle.value
        _isShuffle.value = shuffle
        val q = _queue.value
        if (q.isEmpty()) {
            // بلا طابور بعد: الخلط تفضيل محفوظ يُطبَّق
            // على أول طابور، لا علم يُبتلع.
            pendingRestoredShuffle = shuffle
            queueOriginalOrder = null
            persistPlaybackSettings(PlaybackSetting.SHUFFLE)
            return
        }
        pendingRestoredShuffle = false
        val currentIdx = _queueIndex.value
        val currentId = q.getOrNull(currentIdx)?.id
            ?: _currentMediaItem.value?.id
        val currentOccurrence = occurrenceOrdinalAt(
            q.map { it.id }, currentIdx
        )
        val newQueue = if (shuffle) {
            if (queueOriginalOrder == null) queueOriginalOrder = q
            shuffledQueue(q, currentIdx)
        } else {
            val original = queueOriginalOrder
            queueOriginalOrder = null
            // الجولة 15 (بند 25): إضافة/حذف أثناء الخلط
            // لا ينسى الأصلي — المشترك يعود بترتيبه
            // الأصلي والمضاف يبقى ملحقاً والمحذوف يغيب،
            // بالمطابقة بالعدد لا بالمجموعة.
            if (original != null) {
                restoreOriginalOrder(original, q) { it.id }
            } else {
                q
            }
        }
        // الجولة 15 (بند 24): ترتيب لم يتغير فعلاً لا
        // يعيد بناء عناصر المشغّل بلا سبب.
        if (shuffleToggleNeedsResync(
                q.map { it.id }, newQueue.map { it.id }
            )
        ) {
            _queue.value = newQueue
            if (!shuffle && currentId != null) {
                val idx = indexOfOccurrence(
                    newQueue.map { it.id }, currentId,
                    currentOccurrence
                ).takeIf { it >= 0 }
                    ?: newQueue.indexOfFirst { it.id == currentId }
                if (idx >= 0) _queueIndex.value = idx
            }
            resyncPlayerToQueue()
        }
        persistPlaybackSettings(PlaybackSetting.SHUFFLE)
    }

    /** يعيد بناء عناصر ExoPlayer من _queue مع الحفاظ على الموضع وحالة التشغيل. */
    private fun resyncPlayerToQueue() {
        val player = exoPlayer ?: return
        val q = _queue.value
        if (q.isEmpty()) return
        val idx = _queueIndex.value.coerceIn(0, q.lastIndex)
        // الجولة 29: موضع/نية الجاري المعروض لا موضع
        // المشغّل الخام — تبديل خلط بعد إعادة فتح
        // (مشغّل فارغ، موضع 0) كان يفقد موضع استئناف
        // 30:00، وانفصال هوية كان يطبّق موضع عنصر
        // غريب على الجاري، ومنتهٍ بنية تشغيل باقية
        // كان يُبعث وحده عند تبديل الخلط.
        val wasPlaying = shouldKeepPlayingAfterResync(
            player.playWhenReady,
            player.playbackState == Player.STATE_ENDED
        )
        val position = resolveResyncPositionMs(
            playerCurrentId = player.currentMediaItem?.mediaId,
            queueCurrentId = q[idx].id,
            playerPositionMs = player.currentPosition,
            savedPositionMs = _currentPositionMs.value
        )
        player.shuffleModeEnabled = false
        player.setMediaItems(q.map { toMedia3Item(it) }, idx, position)
        player.prepare()
        player.playWhenReady = wasPlaying
        if (!wasPlaying) _isPlaying.value = false
        _currentPositionMs.value = position
    }

    fun setVolume(volume: Float) {
        // الجولة 30: NaN كان يمرّ من coerceIn فيسمّم
        // صوت المشغّل؛ الفاسد يُتجاهل (انظر الدرز).
        resolvePlayerVolume(volume)?.let {
            exoPlayer?.volume = it
        }
    }

    /** مستوى الصوت الحالي (1.0f إن لم يكن هناك مشغّل بعد) — البند 155. */
    fun getVolume(): Float = exoPlayer?.volume ?: 1.0f

    fun clearError() {
        _errorMessage.value = null
    }

    /**
     * الجولة 13 (تدقيق P1): قلب المفضلة كان عالقاً في
     * المشغّل — نسخة العنصر الجاري ونسخ الطابور لا تُحدَّث
     * عند التبديل من أي مكان. تُضبط هنا صراحة (لا قلباً
     * أعمى) فتتفق كل النسخ على القيمة نفسها.
     */
    fun updateFavoriteState(
        mediaType: MediaType,
        itemId: String,
        isFavorite: Boolean
    ) {
        // الجولة 34: الهوية النوع+المعرّف — مكرر المعرّف
        // من النوع الآخر في الطابور لا يُمسّ.
        fun matches(it: MediaItemData): Boolean =
            it.mediaType == mediaType && it.id == itemId
        _currentMediaItem.value = _currentMediaItem.value?.let {
            if (matches(it)) it.copy(isFavorite = isFavorite) else it
        }
        if (_queue.value.any { matches(it) }) {
            _queue.value = _queue.value.map {
                if (matches(it)) it.copy(isFavorite = isFavorite)
                else it
            }
        }
    }

    private fun handleTrackEnded() {
        if (onTrackEndedListener?.invoke() == true) {
            _isPlaying.value = false
            stopProgressUpdates()
            return
        }
        when (_repeatMode.value) {
            RepeatState.ONE -> {
                seekTo(0L)
                exoPlayer?.play()
            }
            RepeatState.ALL -> {
                next()
            }
            RepeatState.OFF -> {
                val q = _queue.value
                val idx = _queueIndex.value
                if (idx < q.size - 1) {
                    next()
                } else {
                    _isPlaying.value = false
                    stopProgressUpdates()
                }
            }
        }
    }

    private fun startProgressUpdates() {
        stopProgressUpdates()
        progressJob = scope.launch {
            while (isActive) {
                var nextDelayMs = PROGRESS_TICK_MS
                exoPlayer?.let { player ->
                    val pos = player.currentPosition.coerceAtLeast(0L)
                    _currentPositionMs.value = pos
                    // مدة/مخزن مؤقت لا يتغيران كل نبضة:
                    // لا كتابة حالة بلا تغيّر فعلي.
                    val dur = player.duration.coerceAtLeast(0L)
                    if (_durationMs.value != dur) {
                        _durationMs.value = dur
                    }
                    val buffered =
                        player.bufferedPosition.coerceAtLeast(0L)
                    if (_bufferedPositionMs.value != buffered) {
                        _bufferedPositionMs.value = buffered
                    }

                    val loop = _abLoopState.value
                    if (loop.isActive && loop.pointAMs != null && loop.pointBMs != null) {
                        if (pos >= loop.pointBMs) {
                            player.seekTo(loop.pointAMs)
                            _currentPositionMs.value = loop.pointAMs
                        } else {
                            // الجولة 15 (بند 40): النوم حتى
                            // B نفسه لا نبضة 250ms تتجاوزه.
                            nextDelayMs = abLoopCheckDelayMs(
                                pos, loop.pointBMs,
                                _playbackSpeed.value
                            )
                        }
                    }
                }
                delay(nextDelayMs)
            }
        }
    }

    private fun stopProgressUpdates() {
        progressJob?.cancel()
        progressJob = null
    }

    fun release() {
        stopProgressUpdates()
        // الجولة 29: حالة معروضة صادقة بعد التحرير —
        // isPlaying/buffering باقيان كانا يظهران
        // تشغيلاً لا وجود له عند إعادة الفتح.
        _isPlaying.value = false
        _isBuffering.value = false
        // الجولة 30: مسارات المقطع السابق لا تبقى
        // معروضة بعد التحرير — حوار يُفتح عند إعادة
        // الفتح قبل تحميل مسارات الجديد كان يعرض
        // صوت/ترجمة مقطع لم يعد جارياً ويطبّق
        // تجاوزها على المشغّل الجديد.
        _audioTracks.value = emptyList()
        _subtitleTracks.value = emptyList()
        latestTracks = Tracks.EMPTY
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        mediaController = null
        equalizerManager?.release()
        equalizerManager = null
        exoPlayer?.release()
        exoPlayer = null
    }
}

/**
 * v1.0.14 (214) — عدد المقاطع القادمة بعد المقطع الجاري في
 * طابور حجمه `queueSize` ومؤشره الجاري `currentIndex`:
 * كل ما بعد المؤشر، لا الطابور كله — فالمقطع الجاري يبقى
 * دائماً بعد «مسح القادم». صفر إن كان الجاري آخر الطابور
 * أو كان المؤشر خارج النطاق (طابور فارغ مثلاً). درز نقي
 * يقرره حوار التأكيد (يخفي الزر عند صفر) ونصّه.
 */
fun upcomingQueueCount(queueSize: Int, currentIndex: Int): Int {
    if (queueSize <= 0) return 0
    if (currentIndex !in 0 until queueSize) return 0
    return queueSize - currentIndex - 1
}

/**
 * الجولة 13 (تدقيق P1) — الطابور بعد «مسح القادم»: السابق
 * والجاري يبقيان، وما بعد الجاري وحده يُمسح كما يعد
 * الحوار. مؤشر خارج النطاق يعيد الطابور كما هو.
 */
fun <T> queueAfterClearUpcoming(queue: List<T>, currentIndex: Int): List<T> {
    if (currentIndex !in queue.indices) return queue
    return queue.take(currentIndex + 1)
}

/** رسالة خطأ تشغيل عربية واحدة — لا نص استثناء خام أبداً. */
fun playbackErrorMessage(skipped: Boolean): String =
    playbackErrorMessage(skipped, null, null, null)

/**
 * الجولة 22 (حزمة E) — رسالة خطأ تشغيل صادقة بالسبب:
 * كان كل فشل يُقال عنه «قد يكون الملف محذوفاً أو
 * تالفاً» ولو كان WMA/RM سليماً بصيغة لا مستخرج لها،
 * فيبحث المستخدم عن حذف لم يحدث. الآن رمز
 * PlaybackException يفرّق: حاوية غير مدعومة (باسم
 * الصيغة إن عُرفت من الامتداد)، ترميز غير مدعوم على
 * الجهاز (DivX داخل AVI مثلاً — الحاوية مدعومة)،
 * ملف غير موجود، إذن، شبكة، حاوية تالفة/مقطوعة،
 * وحماية DRM. التخطي يسمّي المقطع وسببه باختصار.
 */
fun playbackErrorMessage(
    skipped: Boolean,
    errorCode: Int?,
    itemTitle: String?,
    itemUri: String?
): String {
    val formatLabel = unsupportedFormatLabel(itemUri)
        ?: unsupportedFormatLabel(itemTitle)
    val reason = when (errorCode) {
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED ->
            if (formatLabel != null) {
                "صيغة $formatLabel غير مدعومة في مشغّل التطبيق"
            } else {
                "صيغة هذا الملف غير مدعومة في مشغّل التطبيق"
            }
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ->
            "ترميز الصوت أو الفيديو في هذا الملف غير مدعوم على هذا الجهاز"
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES ->
            "دقة هذا الملف أو معدله أعلى مما يدعمه هذا الجهاز"
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ->
            "الملف غير موجود — ربما حُذف أو نُقل من مكانه"
        PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
        PlaybackException.ERROR_CODE_PERMISSION_DENIED ->
            "لا إذن للوصول إلى هذا الملف — أعد استيراده من مكانه"
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        PlaybackException.ERROR_CODE_TIMEOUT ->
            "انقطع الاتصال أثناء التشغيل — تحقق من الشبكة وحاول مجدداً"
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
        PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE ->
            "رفض الخادم تشغيل هذا الرابط — ربما انتهت صلاحيته"
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED ->
            "الملف تالف أو غير مكتمل التحميل"
        PlaybackException.ERROR_CODE_DRM_SCHEME_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DRM_UNSPECIFIED ->
            "هذا الملف محمي بنظام حماية لا يدعمه التطبيق"
        else -> null
    }
    if (skipped) {
        val title = itemTitle?.trim()?.takeIf { it.isNotEmpty() }
        return when {
            title != null && reason != null ->
                "تعذر تشغيل «$title» — $reason، تم تخطيه"
            reason != null ->
                "تعذر تشغيل مقطع — $reason، تم تخطيه"
            title != null ->
                "تعذر تشغيل «$title» — تم تخطيه"
            else -> "تعذر تشغيل مقطع — تم تخطيه"
        }
    }
    if (reason == null) {
        return "تعذر تشغيل المقطع — قد يكون الملف محذوفاً أو تالفاً"
    }
    val advice = when (errorCode) {
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ->
            " — حوّله إلى MP3 أو MP4 أو شغّله بتطبيق آخر"
        else -> ""
    }
    return "$reason$advice"
}

/**
 * الجولة 22 — تخطي خطأ التشغيل يحفظ نية المستخدم:
 * كان مشغّلاً فيكمل التالي، كان موقوفاً فيبقى التالي
 * موقوفاً عند بدايته لا ينطلق وحده.
 */
internal fun shouldPlayAfterErrorSkip(
    wasPlayWhenReady: Boolean
): Boolean = wasPlayWhenReady

/**
 * الجولة 13 (تدقيق P1) — عنصر شاشة الفيديو الفعلي: الجاري
 * إن كان فيديو (الطابور تقدّم لغير الأول)، وإلا المحدد
 * الذي فُتحت به الشاشة. العنوان والترجمة يتبعان هذا.
 */
fun videoScreenItem(
    selected: MediaItemData?,
    current: MediaItemData?
): MediaItemData? =
    current?.takeIf { it.mediaType == MediaType.VIDEO } ?: selected

/**
 * هل تُغلَق شاشة الفيديو لأن الطابور تقدّم لمقطع صوتي؟
 * بقاؤها شاشة سوداء تتحكم بصوت؛ الإغلاق يترك الصوت
 * للمشغّل المصغّر. بلا محدد أو بلا جارٍ لا إغلاق.
 */
fun shouldCloseVideoScreen(
    selected: MediaItemData?,
    current: MediaItemData?
): Boolean =
    selected != null && current != null &&
        current.mediaType == MediaType.AUDIO

/**
 * الجولة 24 (حزمة C) — إرفاق ترجمة بمقطع مكرر في
 * الطابور: النسخة الجارية وحدها كانت تُحدَّث، فإذا
 * وصل التشغيل لنسخة أخرى من المقطع نفسه ظهر بلا
 * ترجمة رغم إرفاقها وحفظها في المكتبة. كل نسخ
 * المعرّف تأخذ الترجمة (كسلوك تحديث المفضلة).
 */
internal fun queueWithSubtitleAttached(
    queue: List<MediaItemData>,
    itemId: String,
    subtitleUri: String?
): List<MediaItemData> = queue.map { item ->
    if (item.id == itemId) item.copy(subtitleUri = subtitleUri)
    else item
}

/**
 * نص Toast إضافة الطابور بصدق: طابور فارغ يعني تشغيلاً
 * فورياً لا «سيتم تشغيله تالياً» (تدقيق P1).
 */
/** نقر صف الجاري في ورقة الطابور يبدّل التشغيل لا يعيد من الصفر. */
internal fun queueTapTogglesCurrent(
    tappedIndex: Int,
    currentIndex: Int
): Boolean = tappedIndex >= 0 && tappedIndex == currentIndex

fun queueAddToast(queued: Boolean, playNext: Boolean): String = when {
    !queued -> "يُشغَّل الآن"
    playNext -> "سيتم تشغيله تالياً"
    else -> "تمت الإضافة للطابور"
}
