package com.example.media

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

    /** افتراضياً: أوقف التشغيل وأعد الصوت كاملاً عبر PlaybackManager مباشرةً. */
    private var onExpire: () -> Unit = {
        PlaybackManager.getPlayer()?.pause()
        PlaybackManager.setVolume(1.0f)
    }

    /** افتراضياً: خفض الصوت عبر PlaybackManager مباشرةً. */
    private var onFadeVolume: (Float) -> Unit = { PlaybackManager.setVolume(it) }

    private var timerJob: Job? = null

    /**
     * تربط المؤقّت بخدمة التشغيل. تستدعيها PlaybackService في onCreate،
     * وتفكّ الربط في onDestroy عبر detach(). الردّان اختياريان: إن لم
     * يُمرَّرا بقي الردّان الافتراضيان (PlaybackManager مباشرةً).
     */
    fun attach(
        scope: CoroutineScope,
        onExpire: (() -> Unit)? = null,
        onFadeVolume: ((Float) -> Unit)? = null
    ) {
        countdownScope = scope
        if (onExpire != null) this.onExpire = onExpire
        if (onFadeVolume != null) this.onFadeVolume = onFadeVolume
    }

    /**
     * تفكّ الربط عند موت الخدمة: توقف أي عدّاد جارٍ وتصفّر الحالة وتعيد
     * الردّين الافتراضيين، دون مناداة أي ردّ أثناء تفكيك الخدمة.
     */
    fun detach() {
        countdownScope = null
        onExpire = {
            PlaybackManager.getPlayer()?.pause()
            PlaybackManager.setVolume(1.0f)
        }
        onFadeVolume = { PlaybackManager.setVolume(it) }
        timerJob?.cancel()
        timerJob = null
        _mode.value = SleepTimerMode.OFF
        _remainingSeconds.value = 0
    }

    /** يبدأ مؤقّت مدة (بالدقائق). أي مؤقّت سابق يُلغى أولاً. */
    fun start(minutes: Int, fadeOut: Boolean) {
        cancel()
        if (minutes <= 0) return
        _mode.value = SleepTimerMode.DURATION
        _remainingSeconds.value = minutes * 60
        _fadeOutEnabled.value = fadeOut
        val scope = countdownScope ?: fallbackScope
        timerJob = scope.launch {
            while (_remainingSeconds.value > 0) {
                delay(1000)
                _remainingSeconds.value -= 1
                if (_fadeOutEnabled.value && _remainingSeconds.value in 1..20) {
                    onFadeVolume(_remainingSeconds.value / 20f)
                }
            }
            // انتهى الوقت: أوقف التشغيل وأعد الصوت كاملاً ثم صفّر الحالة.
            onExpire()
            _mode.value = SleepTimerMode.OFF
            _remainingSeconds.value = 0
        }
    }

    /** مؤقّت «نهاية المقطع»: لا عدّاد هنا؛ الخدمة توقف التشغيل عند انتهاء المقطع. */
    fun setEndOfTrack() {
        cancel()
        _mode.value = SleepTimerMode.END_OF_TRACK
        _remainingSeconds.value = 0
    }

    /** يلغي أي مؤقّت ويعيد الصوت كاملاً ويصفّر الحالة. */
    fun cancel() {
        timerJob?.cancel()
        timerJob = null
        onFadeVolume(1.0f)
        _mode.value = SleepTimerMode.OFF
        _remainingSeconds.value = 0
    }

    /** يضيف 5 دقائق لمؤقّت مدة جارٍ فقط، ويعيد الصوت كاملاً. */
    fun addFiveMinutes() {
        if (_mode.value == SleepTimerMode.DURATION) {
            _remainingSeconds.value += 300
            onFadeVolume(1.0f)
        }
    }

    fun setFadeOutEnabled(enabled: Boolean) {
        _fadeOutEnabled.value = enabled
    }
}
