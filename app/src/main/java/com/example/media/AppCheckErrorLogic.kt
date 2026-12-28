package com.example.media

import java.util.Locale
import kotlinx.coroutines.CancellationException

/**
 * تصنيف أخطاء Firebase App Check وإعادة المحاولة بعد تجديد
 * التوكن — منطق نقي بلا Android/Firebase ليُختبر وحدوياً.
 *
 * لقطة علي (v1.0.82): المنظّم يرد كل مرة
 * «Firebase App Check token is invalid» لأن release كان يركّب
 * مزوّد reCAPTCHA بمفتاح إرث AI Studio بدل Play Integrity،
 * فالتوكن المولّد لا يقبله Firebase AI Logic المفروض عليه
 * App Check. الإصلاح الجذري في مزوّد release؛ وهنا طبقة
 * الصدق: تجديد قسري مرة واحدة عند خطأ توكن غير صالح (يعالج
 * توكناً منتهياً/ملغياً عابراً)، وإن بقي الرفض فسبب عربي
 * محدد بدل رسالة الاستثناء الإنجليزية الخام.
 */

internal const val APP_CHECK_INVALID_TOKEN_ARABIC_MESSAGE =
    "رفض Firebase توكن التحقق من التطبيق (App Check) بوصفه غير صالح، " +
        "حتى بعد تجديده قسرياً وإعادة المحاولة مرة واحدة، فلم يُنفَّذ طلبك. " +
        "السبب الأرجح أن تسجيل Play Integrity لهذا الإصدار (بصمة شهادة " +
        "توقيع التطبيق) غير مكتمل في Firebase Console، أو أن الجهاز لم " +
        "يجتز فحص سلامة Play. أكمل إعداد الكونسول ثم أعد المحاولة؛ " +
        "المشكلة ليست في مكتبتك ولا في طلبك."

internal const val APP_CHECK_ARABIC_MESSAGE =
    "رفض Firebase الطلب بسبب تحقق App Check، فلم يُنفَّذ طلبك. " +
        "السبب الأرجح إعداد Play Integrity لهذا الإصدار في Firebase " +
        "Console أو فحص سلامة Play على الجهاز، لا مكتبتك ولا طلبك. " +
        "أعد المحاولة؛ إن تكرر فأكمل إعداد الكونسول أولاً."

private fun Throwable.messageChainLowercase(): List<String> {
    val messages = mutableListOf<String>()
    var current: Throwable? = this
    val seen = mutableSetOf<Throwable>()
    while (current != null && seen.add(current)) {
        current.message?.let { messages += it.lowercase(Locale.ROOT) }
        current = current.cause
    }
    return messages
}

private fun String.mentionsAppCheck(): Boolean =
    "app check" in this || "appcheck" in this

/** خطأ App Check أيّاً كان سببه، في الرسالة أو أي سبب متسلسل. */
internal fun isAppCheckError(error: Throwable): Boolean =
    error.messageChainLowercase().any { it.mentionsAppCheck() }

/**
 * توكن App Check غير صالح تحديداً — الحالة الوحيدة التي
 * يستحق فيها التجديد القسري وإعادة المحاولة مرة واحدة.
 * أخطاء App Check الأخرى (إعداد/صلاحية) لا تُعاد عمياءً.
 */
internal fun isAppCheckInvalidTokenError(error: Throwable): Boolean =
    error.messageChainLowercase().any { message ->
        message.mentionsAppCheck() && "invalid" in message
    }

/**
 * ينفّذ [block]؛ فإن فشل بتوكن App Check غير صالح جدّد
 * التوكن قسرياً عبر [forceRefresh] وأعاد المحاولة مرة واحدة
 * فقط. فشل المحاولة الثانية يمر كما هو (لا حلقة إعادة)،
 * والإلغاء لا يُبتلع أبداً. إن فشل التجديد نفسه مرّ الخطأ
 * الأصلي لأنه السبب الذي يفسّر الرفض للمستخدم.
 */
internal suspend fun <T> runWithAppCheckTokenRefreshOnce(
    forceRefresh: suspend () -> Unit,
    block: suspend () -> T
): T {
    try {
        return block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        if (!isAppCheckInvalidTokenError(e)) throw e
        try {
            forceRefresh()
        } catch (refreshError: CancellationException) {
            throw refreshError
        } catch (refreshError: Exception) {
            e.addSuppressed(refreshError)
            throw e
        }
    }
    return block()
}
