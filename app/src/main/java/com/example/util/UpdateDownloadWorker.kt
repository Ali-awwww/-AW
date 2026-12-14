package com.example.util

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.media.backgroundTaskPercent
import kotlinx.coroutines.CancellationException

/**
 * الجولة 21 (حزمة F، قاعدة علي 2026-12-13): تنزيل
 * تحديث التطبيق عمل خلفي معجَّل بخدمة أمامية وإشعار
 * تقدم — كان كوروتيناً في نطاق الشاشة يموت بمغادرتها
 * أو الخروج من التطبيق. موت العملية يعيد العامل من
 * WorkManager فيستأنف الجزئي `.part` بـRange،
 * والاكتمال إشعار «اضغط للتثبيت» لا مثبّت يقفز فوق
 * تطبيق آخر.
 */
class UpdateDownloadWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val update = UpdateChecker.UpdateInfo(
            version = inputData.getString(KEY_VERSION).orEmpty(),
            tag = inputData.getString(KEY_TAG).orEmpty(),
            apkUrl = inputData.getString(KEY_APK_URL).orEmpty(),
            body = ""
        )
        if (update.apkUrl.isBlank()) {
            return Result.failure()
        }
        promoteToForeground(doneBytes = 0L, totalBytes = -1L)
        var lastPercent = -1
        try {
            UpdateDownloader.download(applicationContext, update) { done, total ->
                val percent = backgroundTaskPercent(
                    done.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                    total.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                ) ?: -1
                if (percent != lastPercent) {
                    lastPercent = percent
                    // تحديث الإشعار عند تغيّر النسبة فقط.
                    promoteToForeground(done, total)
                    setProgress(
                        workDataOf(
                            KEY_DONE_BYTES to done,
                            KEY_TOTAL_BYTES to total
                        )
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        }
        // جولة 25 (حزمة E): حالة إصدار آخر لا تُحسب
        // نجاحاً/فشلاً لهذا العامل ولا يُعلَن بها.
        val state = UpdateDownloader.state.value
        return when {
            state is UpdateDownloader.State.ReadyToInstall &&
                UpdateDownloader.isStateForVersion(
                    state, update.version
                ) -> {
                notifyReadyToInstall(state.apkFile)
                Result.success()
            }
            state is UpdateDownloader.State.Failed &&
                UpdateDownloader.isStateForVersion(
                    state, update.version
                ) -> {
                notifyFailed(state.message)
                Result.failure(
                    workDataOf(KEY_ERROR to state.message)
                )
            }
            else -> Result.failure()
        }
    }

    private suspend fun promoteToForeground(
        doneBytes: Long,
        totalBytes: Long
    ) {
        try {
            setForeground(createForegroundInfo(doneBytes, totalBytes))
        } catch (_: Exception) {
            // رفض الترقية الأمامية لا يوقف التنزيل.
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo =
        createForegroundInfo(doneBytes = 0L, totalBytes = -1L)

    private fun createForegroundInfo(
        doneBytes: Long,
        totalBytes: Long
    ): ForegroundInfo {
        createChannel()
        val fraction = UpdateDownloader.progressFraction(
            doneBytes, totalBytes
        )
        val percent = fraction?.let { (it * 100).toInt() }
        val notification = NotificationCompat.Builder(
            applicationContext, CHANNEL_ID
        )
            .setContentTitle("تنزيل تحديث مشغل AW")
            .setContentText(
                if (percent != null) {
                    "جارٍ التنزيل في الخلفية… $percent%"
                } else {
                    "جارٍ تنزيل التحديث في الخلفية…"
                }
            )
            .setSmallIcon(com.example.R.drawable.ic_stat_download)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent())
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .apply {
                if (percent != null) {
                    setProgress(100, percent, false)
                } else {
                    setProgress(0, 0, true)
                }
            }
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private fun openAppIntent(): PendingIntent {
        val intent = Intent(
            applicationContext, com.example.MainActivity::class.java
        ).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            applicationContext,
            NOTIFICATION_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** اكتمل التنزيل: إشعار يفتح المثبّت عند ضغطه. */
    private fun notifyReadyToInstall(apkFile: java.io.File) {
        createChannel()
        val uri = runCatching {
            FileProvider.getUriForFile(
                applicationContext,
                "${applicationContext.packageName}.updateprovider",
                apkFile
            )
        }.getOrNull()
        val installIntent = if (uri != null) {
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(
                    uri, "application/vnd.android.package-archive"
                )
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            null
        }
        val pendingIntent = if (installIntent != null) {
            PendingIntent.getActivity(
                applicationContext,
                COMPLETE_NOTIFICATION_ID,
                installIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or
                    PendingIntent.FLAG_IMMUTABLE
            )
        } else {
            openAppIntent()
        }
        val notification = NotificationCompat.Builder(
            applicationContext, CHANNEL_ID
        )
            .setContentTitle("اكتمل تنزيل التحديث")
            .setContentText("اضغط لتثبيت تحديث مشغل AW")
            .setSmallIcon(com.example.R.drawable.ic_stat_download)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        notify(COMPLETE_NOTIFICATION_ID, notification)
    }

    private fun notifyFailed(message: String) {
        createChannel()
        val notification = NotificationCompat.Builder(
            applicationContext, CHANNEL_ID
        )
            .setContentTitle("تعذّر تنزيل التحديث")
            .setContentText(message)
            .setSmallIcon(com.example.R.drawable.ic_stat_download)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent())
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        notify(COMPLETE_NOTIFICATION_ID, notification)
    }

    private fun notify(id: Int, notification: android.app.Notification) {
        try {
            val manager = applicationContext.getSystemService(
                Context.NOTIFICATION_SERVICE
            ) as NotificationManager
            manager.notify(id, notification)
        } catch (_: SecurityException) {
            // إذن إشعارات مرفوض — الحالة ظاهرة في التطبيق.
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = applicationContext.getSystemService(
            Context.NOTIFICATION_SERVICE
        ) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "تحديث التطبيق",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "تقدم تنزيل تحديث مشغل AW واكتماله"
                }
            )
        }
    }

    companion object {
        const val CHANNEL_ID = "update_download_channel"
        const val NOTIFICATION_ID = 1220
        const val COMPLETE_NOTIFICATION_ID = 1221
        const val UNIQUE_WORK = "update_download"

        const val KEY_VERSION = "version"
        const val KEY_TAG = "tag"
        const val KEY_APK_URL = "apk_url"
        const val KEY_DONE_BYTES = "done_bytes"
        const val KEY_TOTAL_BYTES = "total_bytes"
        const val KEY_ERROR = "error"

        /** إدراج معجَّل فريد — تنزيل جارٍ لا يُكرَّر. */
        fun enqueue(
            context: Context,
            update: UpdateChecker.UpdateInfo
        ) {
            val request = OneTimeWorkRequestBuilder<UpdateDownloadWorker>()
                .setInputData(
                    workDataOf(
                        KEY_VERSION to update.version,
                        KEY_TAG to update.tag,
                        KEY_APK_URL to update.apkUrl
                    )
                )
                .addTag(UNIQUE_WORK)
                .setExpedited(
                    OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST
                )
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_WORK, ExistingWorkPolicy.KEEP, request
            )
        }
    }
}
