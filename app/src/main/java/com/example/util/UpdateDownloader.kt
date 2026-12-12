package com.example.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * الجولة 9 — التحديث من داخل التطبيق (أمر علي 2026-12-12
 * 19:57): ضغط «تحديث» ينزّل APK داخل التطبيق مع شريط
 * تقدم وعدّاد، ثم يفتح مثبّت النظام — بدل الخروج إلى
 * المتصفح/المعرض. إذن تثبيت الحزم يُطلب من إعدادات
 * النظام عند الحاجة، والفشل يُقال بصدق مع إعادة محاولة.
 * لا Accept-Encoding يدوي (درس Brotli).
 */
object UpdateDownloader {

    sealed interface State {
        data object Idle : State
        /** تقدم التنزيل: بايتات منزَّلة وإجمالي (-1 مجهول). */
        data class Downloading(val doneBytes: Long, val totalBytes: Long) : State
        /** اكتمل التنزيل وينتظر إذن التثبيت أو فتح المثبّت. */
        data class ReadyToInstall(val apkFile: File) : State
        data class Failed(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    /** نسبة التقدم 0..1 أو null إن كان الحجم مجهولاً (درز نقي). */
    fun progressFraction(doneBytes: Long, totalBytes: Long): Float? =
        if (totalBytes > 0) {
            (doneBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
        } else {
            null
        }

    fun reset() {
        _state.value = State.Idle
    }

    private fun updatesDir(context: Context): File =
        File(context.cacheDir, "updates").apply { mkdirs() }

    /**
     * ينزّل APK التحديث إلى ذاكرة التطبيق مع تحديث التقدم،
     * ثم يفتح المثبّت إن كان الإذن ممنوحاً، وإلا يبقى
     * ReadyToInstall لتطلب الواجهة الإذن ثم تستدعي
     * [install]. الفشل حالة صادقة لا صمت.
     */
    suspend fun download(context: Context, update: UpdateChecker.UpdateInfo) {
        if (_state.value is State.Downloading) return
        _state.value = State.Downloading(0L, -1L)
        val target = File(
            updatesDir(context),
            "aw-player-${update.version}.apk"
        )
        val result = withContext(Dispatchers.IO) {
            try {
                val client = OkHttpClient.Builder()
                    .connectTimeout(15, TimeUnit.SECONDS)
                    .readTimeout(30, TimeUnit.SECONDS)
                    .followRedirects(true)
                    .build()
                val response = client.newCall(
                    Request.Builder().url(update.apkUrl).build()
                ).execute()
                response.use { resp ->
                    if (!resp.isSuccessful) {
                        return@withContext State.Failed(
                            "رفض الخادم تنزيل التحديث (${resp.code}) — حاول مجدداً"
                        )
                    }
                    val body = resp.body ?: return@withContext State.Failed(
                        "ردّ فارغ من خادم التحديث — حاول مجدداً"
                    )
                    val total = body.contentLength()
                    val tmp = File(target.parentFile, target.name + ".part")
                    var done = 0L
                    body.byteStream().use { input ->
                        tmp.outputStream().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                                done += read
                                _state.value = State.Downloading(done, total)
                            }
                        }
                    }
                    if (total > 0 && done < total) {
                        tmp.delete()
                        return@withContext State.Failed(
                            "انقطع تنزيل التحديث قبل اكتماله — تحقق من الاتصال وحاول مجدداً"
                        )
                    }
                    if (!tmp.renameTo(target)) {
                        tmp.copyTo(target, overwrite = true)
                        tmp.delete()
                    }
                    State.ReadyToInstall(target)
                }
            } catch (_: Exception) {
                State.Failed(
                    "تعذّر تنزيل التحديث — تحقق من اتصالك بالإنترنت ثم حاول مجدداً"
                )
            }
        }
        _state.value = result
        if (result is State.ReadyToInstall && canInstall(context)) {
            install(context, result.apkFile)
        }
    }

    /** هل يسمح النظام لهذا التطبيق بتثبيت الحزم؟ */
    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            context.packageManager.canRequestPackageInstalls()

    /** يفتح إعدادات إذن تثبيت الحزم لهذا التطبيق. */
    fun requestInstallPermission(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    /** يفتح مثبّت النظام على ملف APK المنزَّل. */
    fun install(context: Context, apkFile: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.updateprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
