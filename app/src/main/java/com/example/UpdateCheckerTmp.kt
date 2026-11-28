package com.example.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * فحص التحديث داخل التطبيق عبر واجهة معرض التطبيقات:
 * GET https://apps-showcase.pages.dev/api/latest
 * ويُقارن الإصدار الأحدث مع الإصدار الحالي رقمياً جزءاً بجزء.
 */
object UpdateChecker {
    private const val LATEST_URL = "https://apps-showcase.pages.dev/api/latest"
    private const val REPO_SLUG = "-AW"

    // يجب رفعه مع كل إصدار جديد (ومعه versionName في app/build.gradle.kts).
    const val CURRENT_VERSION = "1.0.3"

    // مهلة الجلب 30 ثانية للفحص اليدوي والتلقائي معاً — اتصال بطيء 2G + VPN
    // (مهلة 8 ثوانٍ كانت تفشل في تطبيق آخر).
    private const val FETCH_TIMEOUT_MS = 30000

    private const val PREFS_NAME = "app_update_check"
    private const val KEY_LAST_CHECK_DATE = "last_check_date"
    private const val KEY_DISMISSED_DATE = "dismissed_date"
    private const val KEY_DISMISSED_VERSION = "dismissed_version"
    private const val KEY_CACHED_VERSION = "cached_version"
    private const val KEY_CACHED_TAG = "cached_tag"
    private const val KEY_CACHED_APK_URL = "cached_apk_url"
    private const val KEY_CACHED_BODY = "cached_body"

    data class UpdateInfo(
        val version: String,
        val tag: String,
        val apkUrl: String,
        val body: String
    )

    /**
     * يقسّم رقم الإصدار إلى أجزاء رقمية بعد تجاهل 'v' في البداية
     * وأي لاحقة غير رقمية (مثل "-beta").
     * أمثلة: "v1.0.10" -> [1, 0, 10] ، "1.0.9" -> [1, 0, 9].
     */
    fun normalizeVersion(version: String): List<Int> {
        val clean = version
            .trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore("-")
        return clean.split(".").mapNotNull { it.toIntOrNull() }
    }

    /**
     * مقارنة رقمية جزءاً بجزء — لا مقارنة نصية أبداً،
     * لذلك 1.0.10 أكبر من 1.0.9.
     */
    fun isNewerVersion(latest: String, current: String): Boolean {
        val latestParts = normalizeVersion(latest)
        val currentParts = normalizeVersion(current)
        val maxLength = maxOf(latestParts.size, currentParts.size)
        for (index in 0 until maxLength) {
            val latestPart = latestParts.getOrNull(index) ?: 0
            val currentPart = currentParts.getOrNull(index) ?: 0
            if (latestPart > currentPart) return true
            if (latestPart < currentPart) return false
        }
        return false
    }

    /** يعيد أول سطر غير فارغ من نص الجديد (الـ body). */
    fun firstNewsLine(body: String?): String {
        return body
            ?.lines()
            ?.firstOrNull { it.isNotBlank() }
            ?.trim()
            ?.removePrefix("#")
            ?.trim()
            .orEmpty()
    }

    private fun today(): String {
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isDismissedToday(context: Context, version: String): Boolean {
        val prefs = prefs(context)
        return prefs.getString(KEY_DISMISSED_DATE, null) == today() &&
            prefs.getString(KEY_DISMISSED_VERSION, null) == version
    }

    /** "لا تذكرني اليوم": يخفي بطاقة التحديث حتى اليوم التالي فقط. */
    fun dismissUpdateForToday(context: Context, version: String) {
        prefs(context).edit()
            .putString(KEY_DISMISSED_DATE, today())
            .putString(KEY_DISMISSED_VERSION, version)
            .apply()
    }

    fun getCachedUpdate(context: Context): UpdateInfo? {
        val prefs = prefs(context)
        val version = prefs.getString(KEY_CACHED_VERSION, null) ?: return null
        return UpdateInfo(
            version = version,
            tag = prefs.getString(KEY_CACHED_TAG, null).orEmpty(),
            apkUrl = prefs.getString(KEY_CACHED_APK_URL, null).orEmpty(),
            body = prefs.getString(KEY_CACHED_BODY, null).orEmpty()
        )
    }

    private fun saveCachedUpdate(context: Context, update: UpdateInfo) {
        prefs(context).edit()
            .putString(KEY_CACHED_VERSION, update.version)
            .putString(KEY_CACHED_TAG, update.tag)
            .putString(KEY_CACHED_APK_URL, update.apkUrl)
            .putString(KEY_CACHED_BODY, update.body)
            .apply()
    }

    /** يبحث في الرد عن العنصر الذي فيه repo == "-AW" ويأخذ tag وapkUrl وbody منه. */
    private fun parseLatestUpdate(jsonText: String): UpdateInfo? {
        return try {
            val root = JSONObject(jsonText)
            val apps = root.optJSONArray("apps") ?: return null
            for (index in 0 until apps.length()) {
                val app = apps.optJSONObject(index) ?: continue
                if (app.optString("repo") == REPO_SLUG) {
                    val tag = app.optString("tag")
                    val apkUrl = app.optString("apkUrl")
                    val version = tag.removePrefix("v").removePrefix("V")
                    if (tag.isBlank() || apkUrl.isBlank()) return null
                    val update = UpdateInfo(
                        version = version,
                        tag = tag,
                        apkUrl = apkUrl,
                        body = app.optString("body")
                    )
                    // يعيد التحديث فقط إن كان أحدث من الإصدار الحالي.
                    return if (isNewerVersion(update.version, CURRENT_VERSION)) update else null
                }
            }
            null
        } catch (e: Exception) {
            null
        }
    }

    /**
     * يجلب أحدث إصدار من الواجهة بمهلة 30 ثانية.
     * أي خطأ (بلا إنترنت أو غيره) يعيد null بصمت دون إيقاف التشغيل.
     */
    suspend fun fetchLatestUpdate(context: Context): UpdateInfo? {
        val fetched = try {
            withContext(Dispatchers.IO) {
                val connection = URL(LATEST_URL).openConnection() as HttpURLConnection
                connection.requestMethod = "GET"
                connection.connectTimeout = FETCH_TIMEOUT_MS
                connection.readTimeout = FETCH_TIMEOUT_MS
                connection.setRequestProperty("Accept", "application/json")
                try {
                    if (connection.responseCode != HttpURLConnection.HTTP_OK) return@withContext null
                    val text = BufferedReader(InputStreamReader(connection.inputStream)).use { reader ->
                        reader.readText()
                    }
                    parseLatestUpdate(text)
                } finally {
                    connection.disconnect()
                }
            }
        } catch (e: Exception) {
            null
        }
        if (fetched != null) saveCachedUpdate(context, fetched)
        return fetched
    }

    /**
     * الفحص الصامت عند فتح التطبيق: مرة واحدة في اليوم كحد أقصى.
     * يعيد التحديث المخزّن عند الفشل حتى يبقى التنبيه ظاهراً
     * ما دام التحديث غير مثبّت.
     */
    suspend fun checkUpdateForLaunch(context: Context): UpdateInfo? {
        val lastCheckDate = prefs(context).getString(KEY_LAST_CHECK_DATE, null)
        val cached = getCachedUpdate(context)
        if (lastCheckDate == today()) return cached
        prefs(context).edit().putString(KEY_LAST_CHECK_DATE, today()).apply()
        val fetched = fetchLatestUpdate(context)
        if (fetched != null) return fetched
        return cached
    }

    /** يفتح رابط APK في المتصفح لتنزيل التحديث. */
    fun openUpdate(context: Context, update: UpdateInfo) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(update.apkUrl))
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}
