package com.example.media

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.WorkManager

/**
 * الجولة 14 (تدقيق P1): زر إشعار تقدم التحميل كان
 * «إلغاء» عبر `createCancelPendingIntent` وحده — بلا
 * علم إيقاف، فمراقب CANCELLED بلا علم كان يترك
 * العنصر عالقاً «يُحمَّل» (أُصلح المراقب في الجولة 12)
 * والتسمية نفسها غير صادقة: لا حذف ولا إيقاف معلن.
 * الآن الزر «إيقاف مؤقت» صراحة: يُضبَط علم الإيقاف
 * نفسه الذي يضبطه زر الواجهة أولاً، ثم يُلغى العمل
 * الفريد — فيخرج العامل بـ PAUSED، والجزئي محفوظ
 * للاستئناف، وكل مسار (مراقب/إعادة ربط/استئناف)
 * يرى إيقافاً صريحاً لا إلغاءً مجهولاً.
 */
class DownloadPauseReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val downloadId = intent.getStringExtra(
            DownloadWorker.EXTRA_DOWNLOAD_ID
        )?.takeIf { it.isNotBlank() } ?: return
        pauseDownloadFromNotification(context, downloadId)
    }
}

/** علم الإيقاف المؤقت لتنزيل — المفتاح نفسه في كل المسارات. */
internal fun downloadPausedFlagKey(downloadId: String): String =
    "${DownloadWorker.PAUSED_FLAG_PREFIX}$downloadId"

/** اسم العمل الفريد لتنزيل في WorkManager. */
internal fun downloadUniqueWorkName(downloadId: String): String =
    "dl_$downloadId"

/**
 * إيقاف تنزيل من إشعار التقدم: علم الإيقاف أولاً ثم
 * إلغاء العمل — الترتيب مهم، فعامل يخرج قبل ضبط
 * العلم يبدو توقفاً مجهولاً لا إيقافاً صريحاً.
 */
internal fun pauseDownloadFromNotification(
    context: Context,
    downloadId: String
) {
    markDownloadPaused(
        context.getSharedPreferences(
            DownloadWorker.PREFS_DOWNLOADS, Context.MODE_PRIVATE
        ),
        downloadId
    )
    WorkManager.getInstance(context)
        .cancelUniqueWork(downloadUniqueWorkName(downloadId))
}

/** ضبط علم الإيقاف الصريح — قبل إلغاء العمل دائماً. */
internal fun markDownloadPaused(
    prefs: android.content.SharedPreferences,
    downloadId: String
) {
    prefs.edit()
        .putBoolean(downloadPausedFlagKey(downloadId), true)
        .apply()
}
