package com.example.media

import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine

private const val TAG = "AppCheckInit"

/**
 * 3070: حالة تهيئة Firebase كما تصل واجهة الفرز الذكي/المنظّم.
 * الفشل لا يبقى سجلاً فقط — يحمل رسالة مفسَّرة للمستخدم بلا أي
 * تفاصيل مفاتيح أو استثناءات خام.
 */
sealed interface FirebaseInitState {
    data object Unknown : FirebaseInitState
    data object Ready : FirebaseInitState
    data class Failed(val userMessage: String) : FirebaseInitState
}

object FirebaseInitStatus {
    private val _state = MutableStateFlow<FirebaseInitState>(FirebaseInitState.Unknown)
    val state: StateFlow<FirebaseInitState> = _state.asStateFlow()

    internal fun markReady() {
        _state.value = FirebaseInitState.Ready
    }

    internal fun markFailed(userMessage: String) {
        _state.value = FirebaseInitState.Failed(userMessage)
    }

    /** للاختبارات فقط: إعادة الحالة إلى ما قبل أي تهيئة. */
    internal fun resetForTest() {
        _state.value = FirebaseInitState.Unknown
    }
}

internal const val FIREBASE_INIT_FAILED_MESSAGE =
    "تعذّرت تهيئة Firebase، لذلك الفرز الذكي والمنظّم غير متاحين الآن. " +
        "أعد تشغيل التطبيق وتحقّق من اتصال الإنترنت؛ إن استمرت المشكلة " +
        "فإعدادات Firebase في هذا الإصدار تحتاج إصلاحاً من المطوّر."

/**
 * Configures Firebase App Check before any UI or Firebase AI Logic operation.
 * Must be called from MainActivity.onCreate() with the launch intent so debug
 * environments can supply FIREBASE_APPCHECK_DEBUG_TOKEN.
 *
 * 3071: تركيب المزوّد نفسه مفصول مصدرياً — `src/debug` يركّب مزوّد
 * التصحيح و`src/release` يركّب Play Integrity، فلا يترجم release
 * أصلاً بمزوّد تصحيحي ولا يعتمد على فحص BuildConfig.DEBUG.
 */
fun configureAppCheck(context: Context, intent: Intent?) {
    try {
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
                ?: throw IllegalStateException("FirebaseApp.initializeApp returned null")
        }
        installVariantAppCheckProvider(context, intent)
        FirebaseInitStatus.markReady()
    } catch (e: Exception) {
        Log.e(TAG, "Failed to initialize Firebase App Check", e)
        FirebaseInitStatus.markFailed(FIREBASE_INIT_FAILED_MESSAGE)
    }
}

/**
 * تجديد قسري لتوكن App Check (getAppCheckToken(true) يتجاوز
 * الكاش ويطلب توكناً جديداً من المزوّد المركّب). يُستدعى مرة
 * واحدة عند رفض طلب Firebase AI Logic بتوكن غير صالح قبل
 * إعادة المحاولة — انظر [runWithAppCheckTokenRefreshOnce].
 * الفشل يمر استثناءً ولا يُبتلع، ولا يُسجَّل التوكن نفسه أبداً.
 */
internal suspend fun forceRefreshAppCheckToken() {
    suspendCancellableCoroutine<Unit> { continuation ->
        FirebaseAppCheck.getInstance().getAppCheckToken(true)
            .addOnSuccessListener {
                Log.d(TAG, "App Check token force-refreshed.")
                if (continuation.isActive) continuation.resume(Unit)
            }
            .addOnFailureListener { error ->
                Log.w(TAG, "App Check token force-refresh failed", error)
                if (continuation.isActive) {
                    continuation.resumeWithException(error)
                }
            }
    }
}
