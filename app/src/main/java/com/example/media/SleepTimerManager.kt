package com.example.media

import kotlin.coroutines.ContinuationInterceptor
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * الجولة 15 (حزمة B، تدقيق P2 بند 47) — درز نقي:
 * المتبقي من موعد انتهاء بساعة الحائط، لا عدّ نبضات
 * delay يتراكم انحرافه مع كل تأخير جدولة أو نوم جهاز.
 * سقف الثواني حتى لا يعرض 0 والمؤقّت لم ينتهِ بعد.
 */
/** موعد الانتهاء بعد تمديد +5: من الأبعد بين الموعد والآن. */
internal fun sleepTimerExtendedDeadlineMs(
    deadlineMs: Long,
    nowMs: Long
): Long = maxOf(deadlineMs, nowMs) + 300_000L

internal fun sleepTimerRemainingSeconds(
    deadlineMs: Long,
    nowMs: Long
): Int {
    val remainingMs = deadlineMs - nowMs
    if (remainingMs <= 0L) return 0
    return ((remainingMs + 999L) / 1000L).toInt()
}

/**
 * مؤقّت النوم — يعيش مع خدمة التشغيل (PlaybackService) لا مع واجهة المستخدم.
 *
 * المشكلة (البند 80): كان المؤقّت حلقة `delay(1000)` في `viewModelScope`،
 * فإذا سُحبت الواجهة من قائمة التطبيقات الأخيرة مات الـ ViewModel ومات
 * المؤقّت معه، بينما يستمر الصوت يعمل في الخدمة الأمامية.
 *
 * التصميم:
 * - الحالة (الوضع والثواني المتبقية) في StateFlow داخل هذا الكائن الوحيد،
 *   فيراها أي ViewModel جديد عند إعادة فتح التطبيق ما دام الصوت يعمل.
 * - العدّ التنازلي يعمل في نطاق (scope) تملكه الخدمة: تمرّر PlaybackService
 *   نطاقها في onCreate عبر attach()‎، وتلغيه في onDestroy عبر detach()‎،
 *   فالعدّاد يعيش ما عاشت الخدمة ويموت معها. سحب الواجهة من قائمة
 *   التطبيقات لا يقتل الخدمة الأمامية (انظر PlaybackService.onTaskRemoved)،
 *   فيبقى العدّاد يعدّ ويوقف التشغيل عند انتهاء الوقت.
 * - قبل ربط الخدمة (اختبارات الوحدة، أو لحظة ضبط المؤقّت قبل إنشاء
 *   الخدمة) يعمل العدّاد في نطاق داخلي احتياطي، وردّا الإيقاف وخفض الصوت
 *   يناديان PlaybackManager مباشرةً افتراضياً، فلا يفشل المؤقّت بصمت أبداً.
 * - الردّان قابلان للحقن عبر attach()‎ حتى يُختبَر انتهاء المؤقّت بوقت
 *   افتراضي دون مشغّل حقيقي.
 */
object SleepTimerManager {

    private val _mode = MutableStateFlow(SleepTimerMode.OFF)
    val mode: StateFlow<SleepTimerMode> = _mode.asStateFlow()

    private val _remainingSeconds = MutableStateFlow(0)
    val remainingSeconds: StateFlow<Int> = _remainingSeconds.asStateFlow()

    private val _fadeOutEnabled = MutableStateFlow(true)
    val fadeOutEnabled: StateFlow<Boolean> = _fadeOutEnabled.asStateFlow()

    /** نطاق داخلي احتياطي يُستخدم فقط قبل ربط خدمة التشغيل. */
    private val fallbackScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var countdownScope: CoroutineScope? = null

    /**
     * إصلاح كراش 2026-12-26 (مهمة 2970): عدّاد المؤقّت كان
     * يعمل على نطاق الخدمة بـDispatchers.Default، وخطوة
     * التلاشي الأولى عند متبقٍّ ≤20 ثانية تنادي
     * exoPlayer.volume قراءةً وضبطاً من خيط خلفي، فيرمي
     * Media3 استثناء «accessed on the wrong thread» وينهي
     * العملية صامتاً — مؤكد بسجل FATAL في ثلاث دورات.
     * العدّاد نفسه يعمل الآن على خيط التطبيق الرئيسي
     * (Dispatchers.Main.immediate افتراضياً) فكل لمس
     * للمشغّل منه — تلاشٍ وقراءة صوت واستعادة وإيقاف
     * انتهاء — على الخيط الصحيح، بلا ابتلاع استثناء.
     * null تعني الرئيسي؛ يُحقن في الاختبارات بموزّع
     * اختبار حتى لا يحتاج JVM خيط أندرويد الرئيسي.
     */
    @Volatile
    private var playerDispatcher: CoroutineDispatcher? = null

    /** افتراضياً: أوقف التشغيل وأعد الصوت المحفوظ قبل التلاشي عبر PlaybackManager مباشرةً. */
    private var onExpire: () -> Unit = { defaultOnExpire() }

    /**
     * v1.0.11 (N3): إيقاف التشغيل عند انتهاء المؤقّت، قابل للحقن
     * منفصلاً عن `onExpire` — فالمسار الافتراضي كله (إيقاف +
     * استعادة الصوت) يُختبَر الآن في JVM برَدٍّ مزيف دون لمس
     * PlaybackManager الحقيقي، بدل أن يبقى غير منفَّذ في الاختبار.
     */
    private var onExpirePause: () -> Unit = { PlaybackManager.getPlayer()?.pause() }

    /** افتراضياً: خفض الصوت عبر PlaybackManager مباشرةً. */
    private var onFadeVolume: (Float) -> Unit = { PlaybackManager.setVolume(it) }

    /** افتراضياً: مستوى الصوت الحالي عبر PlaybackManager مباشرةً. */
    private var getCurrentVolume: () -> Float = { PlaybackManager.getVolume() }

    /**
     * البند 155 — مستوى الصوت كما كان قبل بدء التلاشي، يُلتقط عند
     * أول خطوة تلاشي ويُعاد هو (لا 1.0f) عند الإلغاء أو التمديد أو
     * انتهاء المؤقّت. null تعني لم يبدأ أي تلاشي بعد.
     */
    @Volatile
    private var volumeBeforeFade: Float? = null

    /**
     * يعيد مستوى الصوت المحفوظ قبل التلاشي إن وُجد، ثم
     * ينساه. ذري تحت timerLock مع خطوة التلاشي نفسها:
     * إلغاء/تمديد/إطفاء تلاشٍ بين فحص جيل الحلقة وخطوتها
     * كان قد يعيد الصوت ثم تخفضه الخطوة المتأخرة (عيب
     * 2958). القفل قابل لإعادة الدخول فنداء التمديد من
     * داخل قفله آمن.
     */
    private fun restoreSavedVolume() {
        synchronized(timerLock) {
            volumeBeforeFade?.let { onFadeVolume(it) }
            volumeBeforeFade = null
        }
    }

    /** مسار انتهاء المؤقّت الافتراضي: أوقف التشغيل وأعد الصوت المحفوظ. */
    private fun defaultOnExpire() {
        onExpirePause()
        restoreSavedVolume()
    }

    private var timerJob: Job? = null

    /**
     * الجولة 33 (حزمة C) — جيل المؤقّت: بدء/إلغاء/
     * فكّ ربط يرفعه، وحلقة العدّ وانتهاؤها لا
     * يمسّان الحالة إلا إن بقي جيلهما هو الجاري.
     * بلا هذا، مؤقّت جديد يُبدأ لحظة انتهاء سابقه
     * (نقرة أثناء كتلة الانتهاء أو ردّ انتهاء يعيد
     * البدء) كان يُدهس وضعه بـOFF ومتبقيه بصفر من
     * كتلة سابقه رغم أن عدّاده يعمل وسيوقف
     * التشغيل — مؤقّت شبح لا يراه المستخدم ولا
     * يمدّده، وإلغاء في اللحظة نفسها لم يكن يمنع
     * إيقاف انتهاءٍ خرج من حلقته أصلاً.
     */
    @Volatile
    private var timerGeneration = 0

    /**
     * الجولة 34 (حزمة ج، عيب كونان): قفل حسم
     * التمديد/الانتهاء — تمديد +5 لحظة الانتهاء كان
     * يحرّك الموعد ويعرض متبقياً جديداً، ثم تكمل
     * كتلة انتهاء خرجت من حلقتها أصلاً فتصفّر
     * الموعد وتنادي onExpire وتفرض OFF لأن الجيل
     * لم يتغير. الآن التمديد وحسم الانتهاء ذريان
     * تحت قفل واحد: تمديد سبق الحسم يُعاد فحص
     * موعده فيستمر العدّ، وتمديد بعد الحسم لا
     * يعرض متبقياً كاذباً (الوضع صار OFF أصلاً).
     */
    private val timerLock = Any()

    /** ضبط إيقاف نهاية المقطع، قابل للحقن للاختبار. */
    private var onSetPauseAtEndOfTrack: (Boolean) -> Unit = {
        PlaybackManager.setPauseAtEndOfTrack(it)
    }

    /**
     * درز اختبار: يُنادى بعد خروج حلقة العدّ وقبل
     * حسم الانتهاء، لمحاكاة نقرة +5 في تلك اللحظة.
     */
    @Volatile
    internal var beforeExpireClaimForTest: (() -> Unit)? = null

    /**
     * الجولة 15 (بند 47): موعد الانتهاء بساعة الحائط
     * (epoch ms) — المتبقي يُحسَب منه عند كل استيقاظ
     * فلا انحراف متراكم من نبضات delay، ونوم الجهاز
     * أو تأخير الجدولة لا يمدّ المؤقّت. الساعة قابلة
     * للحقن عبر attach() للاختبار بوقت افتراضي.
     */
    @Volatile
    private var deadlineMs: Long? = null
    private var nowMs: () -> Long = { System.currentTimeMillis() }

    /**
     * الجولة 14: مقطع تسليح «نهاية المقطع» — المؤقّت
     * مربوط بهذا المقطع بعينه، فتغيير المقطع يدوياً
     * يلغيه بدل أن يفاجئ المستخدم عند نهاية مقطع لاحق.
     */
    @Volatile
    var endOfTrackArmedTrackId: String? = null
        private set

    /**
     * تربط المؤقّت بخدمة التشغيل. تستدعيها PlaybackService في onCreate،
     * وتفكّ الربط في onDestroy عبر detach(). الردّان اختياريان: إن لم
     * يُمرَّرا بقي الردّان الافتراضيان (PlaybackManager مباشرةً).
     * وقارئ الصوت اختياري كذلك — يُحقن في الاختبارات ليبقى المؤقّت
     * خالصاً من المشغّل الحقيقي. وإيقاف التشغيل عند الانتهاء اختياري
     * هو الآخر (`onExpirePause`): إن لم يُمرَّر بقي إيقاف المشغّل
     * الحقيقي، وإن حُقن رَدٌّ مزيف صار المسار الافتراضي كله قابلاً
     * للاختبار (N3) دون تمرير `onExpire` كاملاً.
     */
    fun attach(
        scope: CoroutineScope,
        onExpire: (() -> Unit)? = null,
        onFadeVolume: ((Float) -> Unit)? = null,
        getCurrentVolume: (() -> Float)? = null,
        onExpirePause: (() -> Unit)? = null,
        nowMs: (() -> Long)? = null,
        onSetPauseAtEndOfTrack: ((Boolean) -> Unit)? = null,
        playerDispatcher: CoroutineDispatcher? = null
    ) {
        countdownScope = scope
        // موزّع صريح يفوز. بلا موزّع: نطاق خلفي
        // (Default/IO كنطاق الخدمة) لا يصلح للمشغّل
        // فيبقى الرئيسي الافتراضي، وأي موزّع آخر في
        // النطاق (رئيسي أو موزّع اختبار بوقت افتراضي)
        // يُستخدم كما هو حتى تبقى اختبارات الوقت
        // الافتراضي تعمل بنطاقها.
        val scopeDispatcher = scope.coroutineContext[
            ContinuationInterceptor
        ] as? CoroutineDispatcher
        this.playerDispatcher = playerDispatcher
            ?: scopeDispatcher?.takeUnless {
                it == Dispatchers.Default || it == Dispatchers.IO
            }
        if (onExpire != null) this.onExpire = onExpire
        if (onFadeVolume != null) this.onFadeVolume = onFadeVolume
        if (getCurrentVolume != null) this.getCurrentVolume = getCurrentVolume
        if (onExpirePause != null) this.onExpirePause = onExpirePause
        if (nowMs != null) this.nowMs = nowMs
        if (onSetPauseAtEndOfTrack != null) {
            this.onSetPauseAtEndOfTrack = onSetPauseAtEndOfTrack
        }
    }

    /**
     * تفكّ الربط عند موت الخدمة: توقف أي عدّاد جارٍ وتصفّر الحالة وتعيد
     * الردّين الافتراضيين، دون مناداة أي ردّ أثناء تفكيك الخدمة.
     */
    fun detach() {
        synchronized(timerLock) { timerGeneration++ }
        // الجولة 34 (عيب كونان): فك الربط كان يصفّر
        // الوضع والمقطع المسلّح دون رفع علم إيقاف
        // نهاية المقطع في المشغّل الأحادي الباقي بعد
        // موت الخدمة، فيقف عند نهاية أول مقطع بعد
        // إعادة التشغيل والمؤقّت OFF. يُرفع هنا كما
        // في cancel تماماً، قبل إعادة الردّ الافتراضي.
        onSetPauseAtEndOfTrack(false)
        onSetPauseAtEndOfTrack = {
            PlaybackManager.setPauseAtEndOfTrack(it)
        }
        countdownScope = null
        playerDispatcher = null
        // الجولة 32: فك الربط وسط تلاشي كان ينسى
        // مستوى ما قبل التلاشي بلا إعادة، فيبقى
        // صوت المشغّل (الحي بعد موت الخدمة) منخفضاً
        // عند كل تشغيل تالٍ. يُعاد قبل تصفير الردّين
        // — الإلغاء والتمديد والانتهاء يعيدونه أصلاً،
        // وبقي فك الربط وحده يبتلعه.
        restoreSavedVolume()
        onExpire = { defaultOnExpire() }
        onExpirePause = { PlaybackManager.getPlayer()?.pause() }
        onFadeVolume = { PlaybackManager.setVolume(it) }
        getCurrentVolume = { PlaybackManager.getVolume() }
        endOfTrackArmedTrackId = null
        deadlineMs = null
        nowMs = { System.currentTimeMillis() }
        timerJob?.cancel()
        timerJob = null
        _mode.value = SleepTimerMode.OFF
        _remainingSeconds.value = 0
    }

    /** يبدأ مؤقّت مدة (بالدقائق). أي مؤقّت سابق يُلغى أولاً. */
    fun start(minutes: Int, fadeOut: Boolean) {
        cancel()
        if (minutes <= 0) return
        val generation = ++timerGeneration
        _mode.value = SleepTimerMode.DURATION
        _remainingSeconds.value = minutes * 60
        _fadeOutEnabled.value = fadeOut
        // موعد انتهاء ثابت بساعة الحائط: كل استيقاظ
        // يحسب المتبقي منه، فتأخير نبضة لا يرحّل
        // الانتهاء (بند 47).
        deadlineMs = nowMs() + minutes * 60_000L
        launchCountdown(generation)
    }

    /** حلقة العدّ لجيل واحد؛ التمديد لحظة الانتهاء يعيدها للعدّ. */
    private fun launchCountdown(generation: Int) {
        val scope = countdownScope ?: fallbackScope
        // العدّاد على خيط التطبيق الرئيسي مهما كان نطاق
        // الخدمة (انظر playerDispatcher): خطوة التلاشي
        // وإيقاف الانتهاء يلمسان المشغّل من هنا.
        val dispatcher = playerDispatcher
            ?: Dispatchers.Main.immediate
        timerJob = scope.launch(dispatcher) {
            countdownLoop@ while (true) {
                if (generation != timerGeneration) {
                    return@launch
                }
                // يُقرأ الموعد كل دورة: التمديد
                // (addFiveMinutes) يحرّكه والحلقة تراه.
                val deadline = deadlineMs ?: break
                val remainingMs = deadline - nowMs()
                if (remainingMs <= 0L) {
                    // خرجنا من العدّ: درز الاختبار يحاكي
                    // نقرة +5 في هذه اللحظة بالذات.
                    beforeExpireClaimForTest?.invoke()
                    // حسم ذري: تمديد سبق الحسم حرّك
                    // الموعد للمستقبل فيستمر العدّ بدل
                    // الانتهاء؛ وإلا يُحسم الانتهاء
                    // بتصفير الموعد والوضع تحت القفل
                    // نفسه فلا تمديد لاحق يعرض كاذباً.
                    val extended = synchronized(timerLock) {
                        if (generation != timerGeneration) {
                            return@launch
                        }
                        val current = deadlineMs
                        if (current != null && current > nowMs()) {
                            true
                        } else {
                            deadlineMs = null
                            _mode.value = SleepTimerMode.OFF
                            _remainingSeconds.value = 0
                            false
                        }
                    }
                    if (extended) continue@countdownLoop
                    break
                }
                _remainingSeconds.value =
                    sleepTimerRemainingSeconds(deadline, nowMs())
                delay(minOf(1000L, remainingMs))
                if (generation != timerGeneration) {
                    return@launch
                }
                _remainingSeconds.value = sleepTimerRemainingSeconds(
                    deadlineMs ?: deadline, nowMs()
                )
                // خطوة التلاشي ذرية تحت timerLock مع إعادة
                // فحص الجيل والوضع وتفعيل التلاشي: إلغاء أو
                // تمديد أو إطفاء سبقها أعاد الصوت ورفع
                // الجيل/أطفأ التلاشي فلا تخفضه خطوة متأخرة
                // بعده (عيب 2958)، وخطوة سبقت الإلغاء
                // تكمل ثم يعيد الإلغاء الصوت بعدها.
                synchronized(timerLock) {
                    val remaining = _remainingSeconds.value
                    if (generation == timerGeneration &&
                        _mode.value == SleepTimerMode.DURATION &&
                        _fadeOutEnabled.value &&
                        remaining in 1..20
                    ) {
                        // البند 155: أول خطوة تلاشي تلتقط مستوى الصوت الحالي
                        // قبل أن يمسّه التلاشي، ثم يتدرّج التلاشي من ذلك
                        // المستوى نفسه (لا من 1.0f — فمستخدم على 50% كان
                        // يقفز صوته إلى 100% عند أول خطوة).
                        if (volumeBeforeFade == null) {
                            volumeBeforeFade = getCurrentVolume()
                        }
                        val base = volumeBeforeFade ?: 1.0f
                        onFadeVolume(
                            (base * remaining / 20f).coerceIn(0f, 1f)
                        )
                    }
                }
            }
            // الجولة 33: جيل تُجاوز (إلغاء/بدء جديد/
            // فكّ ربط) أثناء الخروج من الحلقة لا
            // ينتهي ولا يمسّ حالة خلفه (انظر الجيل).
            if (generation != timerGeneration) {
                return@launch
            }
            // انتهى الوقت وحُسم تحت القفل أعلاه:
            // أوقف التشغيل وأعد الصوت المحفوظ.
            onExpire()
            // ردّ الانتهاء نفسه قد يبدأ مؤقّتاً جديداً
            // (أو يلغيه): تصفير الحالة بعده كان يدهس
            // الجديد فيبقى عدّاده شبحاً بلا وضع معروض.
            if (generation != timerGeneration) {
                return@launch
            }
            volumeBeforeFade = null
            _mode.value = SleepTimerMode.OFF
            _remainingSeconds.value = 0
        }
    }

    /**
     * مؤقّت «نهاية المقطع»: لا عدّاد هنا؛ الخدمة توقف
     * التشغيل عند انتهاء المقطع. حارس «بلا مقطع جارٍ لا
     * يُسلَّح» في ViewModel/الحوار (تدقيق P1) حتى لا يبقى
     * مسلحاً لمقطع لاحق.
     */
    /**
     * يسلّح «نهاية المقطع» لمقطع جارٍ بعينه. بلا مقطع
     * (null/فارغ) يرفض ويعيد false — لا تسليح معلّق
     * لمقطع مستقبلي (تدقيق P1، كان الحارس في الحوار
     * فقط فأي مسار آخر يسلّح بلا مقطع).
     */
    fun setEndOfTrack(trackId: String?): Boolean {
        if (trackId.isNullOrBlank()) return false
        cancel()
        endOfTrackArmedTrackId = trackId
        _mode.value = SleepTimerMode.END_OF_TRACK
        _remainingSeconds.value = 0
        // الجولة 5: بلا هذا لا يصل STATE_ENDED مع التكرار
        // ولا وسط الطابور فيستمر الصوت طوال الليل.
        onSetPauseAtEndOfTrack(true)
        return true
    }

    /**
     * تغيّر المقطع الجاري يدوياً إلى غير المسلَّح له:
     * يُلغى المؤقّت. يعيد true إن أُلغي فعلاً.
     */
    fun onManualTrackChanged(newTrackId: String?): Boolean {
        if (_mode.value != SleepTimerMode.END_OF_TRACK) return false
        if (newTrackId != null && newTrackId == endOfTrackArmedTrackId) {
            return false
        }
        cancel()
        return true
    }

    /** يلغي أي مؤقّت ويعيد الصوت المحفوظ قبل التلاشي ويصفّر الحالة. */
    fun cancel() {
        synchronized(timerLock) { timerGeneration++ }
        timerJob?.cancel()
        timerJob = null
        deadlineMs = null
        endOfTrackArmedTrackId = null
        onSetPauseAtEndOfTrack(false)
        // البند 155: يُعاد المستوى المحفوظ فقط؛ إن لم يبدأ أي تلاشي
        // لم يُمسّ الصوت أصلاً فلا قفزة إلى 1.0f عند الإلغاء.
        restoreSavedVolume()
        _mode.value = SleepTimerMode.OFF
        _remainingSeconds.value = 0
    }

    /** يضيف 5 دقائق لمؤقّت مدة جارٍ فقط، ويعيد الصوت المحفوظ قبل التلاشي. */
    fun addFiveMinutes() {
        // ذري مع حسم الانتهاء (انظر timerLock): إما
        // يسبق الحسم فيُعاد فحص موعده ويستمر العدّ،
        // أو يليه فالوضع OFF ولا متبقي كاذب يُعرض.
        val relaunchGeneration = synchronized(timerLock) {
            if (_mode.value != SleepTimerMode.DURATION) {
                return
            }
            // التمديد يحرّك موعد الانتهاء نفسه (بند 47)
            // لا عدّاداً منفصلاً قد يخالفه. الجولة 20:
            // موعد تجاوزه نوم الجهاز بأكثر من 5 دقائق
            // كان التمديد منه يبقى ماضياً فينتهي المؤقّت
            // فوراً رغم نقرة +5 — التمديد من الآن عندها.
            deadlineMs = sleepTimerExtendedDeadlineMs(
                deadlineMs ?: nowMs(), nowMs()
            )
            _remainingSeconds.value = sleepTimerRemainingSeconds(
                deadlineMs ?: nowMs(), nowMs()
            )
            // البند 155: التمديد يخرج من نافذة التلاشي فيُعاد المستوى
            // المحفوظ، ويُلتقط من جديد عند دخول التلاشي التالي.
            restoreSavedVolume()
            // عدّاد مات (نطاقه أُلغي) والوضع ما زال
            // مدة: التمديد يحييه بدل موعد بلا عدّاد
            // ينتهي عنده أبداً.
            if (timerJob?.isActive == true) {
                null
            } else {
                timerGeneration
            }
        }
        if (relaunchGeneration != null) {
            launchCountdown(relaunchGeneration)
        }
    }

    fun setFadeOutEnabled(enabled: Boolean) {
        _fadeOutEnabled.value = enabled
        // الجولة 13 (تدقيق P1): إطفاء التلاشي وسط نافذته
        // كان يترك الصوت منخفضاً حتى انتهاء المؤقّت.
        if (!enabled) restoreSavedVolume()
    }
}
