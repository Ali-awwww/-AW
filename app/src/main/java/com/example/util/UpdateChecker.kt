package com.example.util

import android.content.Context
import androidx.annotation.VisibleForTesting
import com.example.BuildConfig
import kotlinx.coroutines.CancellationException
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

    // الجولة 12 (P0-7): مصدر التحديث الوحيد المقبول — إصدارات
    // GitHub لهذا المستودع حصراً. ردّ المعرض بيانات خارجية:
    // apkUrl منه لا يُوثق به بلا تحقق مضيف ومسار.
    private const val RELEASE_OWNER = "Ali-awwww"
    private const val RELEASE_HOST = "github.com"

    /**
     * هل رابط APK رابط إصدار GitHub لهذا التطبيق حصراً؟
     * https فقط (لا خفض إلى http)، بلا userinfo، المضيف
     * github.com تماماً (لا نطاق فرعي منتحل)، والمسار
     * ‎/Ali-awwww/-AW/releases/download/<وسم>/<ملف>.apk‎.
     * درز نقي قابل للاختبار.
     */
    fun isTrustedApkUrl(apkUrl: String): Boolean =
        trustedApkUrlTag(apkUrl) != null

    /**
     * وسم الإصدار داخل مسار رابط APK موثوق، أو null
     * إن لم يكن الرابط موثوقاً أصلاً. الجولة 34
     * (حزمة ج، عيب كونان): الوسم والرابط كانا
     * يُتحقق منهما كلاً على حدة، فردّ معرض بوسم
     * v1.0.69 ورابط APK لإصدار v1.0.68 يعرض بطاقة
     * 1.0.69 وينزّل ملف 1.0.68 فيرفضه تحقق APK،
     * وكل إعادة محاولة تكرر الفشل نفسه.
     */
    fun trustedApkUrlTag(apkUrl: String): String? {
        val uri = runCatching {
            java.net.URI(apkUrl.trim())
        }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true)) {
            return null
        }
        if (!uri.host.equals(RELEASE_HOST, ignoreCase = true)) {
            return null
        }
        if (uri.userInfo != null) return null
        if (uri.port != -1 && uri.port != 443) return null
        val segments = (uri.path ?: return null)
            .split('/').filter { it.isNotEmpty() }
        if (segments.size != 6) return null
        if (segments[0] != RELEASE_OWNER ||
            segments[1] != REPO_SLUG
        ) {
            return null
        }
        if (segments[2] != "releases" ||
            segments[3] != "download"
        ) {
            return null
        }
        if (!isSafeVersionTag(segments[4])) return null
        val fileName = segments[5]
        val fileOk = fileName.lowercase().endsWith(".apk") &&
            fileName.length > 4 && !fileName.contains("..")
        return if (fileOk) segments[4] else null
    }

    /**
     * رابط APK موثوق ووسم مساره يطابق وسم الإصدار
     * تماماً — الربط الذي يمنع بطاقة إصدار وتنزيل
     * ملف إصدار آخر.
     */
    fun isTrustedApkUrlForTag(apkUrl: String, tag: String): Boolean =
        isSafeVersionTag(tag) && trustedApkUrlTag(apkUrl) == tag

    /**
     * وسم إصدار آمن: ‎v?رقم(.رقم){0,3}‎ مع لاحقة اختيارية
     * ‎-أحرف/أرقام/نقاط‎ — لا شرطة مائلة ولا «..» أبداً، فلا
     * يجتاز وسم مثل ‎../../999‎ مقارنة الإصدار ولا اسم الملف.
     */
    fun isSafeVersionTag(tag: String): Boolean =
        tag.matches(Regex("""[vV]?\d+(\.\d+){0,3}(-[A-Za-z0-9.]+)?"""))

    // يقرأ نسخة التطبيق الحقيقية من BuildConfig — لا ثابت يدوي ينسى رفعه
    // مع كل إصدار (كان "1.0.3" مكتوباً يدوياً، فظهرت بطاقة تحديث كاذبة
    // للأبد بعد نشر إصدار جديد إن نُسي رفع الثابت).
    val CURRENT_VERSION: String
        get() = BuildConfig.VERSION_NAME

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
     * نتيجة فحص التحديث — تميّز تعذّر الوصول إلى المعرض عن «لا يوجد تحديث»،
     * حتى لا يدّعي الفحص اليدوي دون إنترنت أن «إصدارك هو الأحدث».
     */
    sealed interface LatestCheckResult {
        data class Available(val update: UpdateInfo) : LatestCheckResult
        data object UpToDate : LatestCheckResult
        /** تعذّر الوصول إلى المعرض (بلا إنترنت، خطأ شبكة، رد غير صالح). */
        data object Unreachable : LatestCheckResult
    }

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

    @VisibleForTesting
    internal fun saveCachedUpdate(context: Context, update: UpdateInfo) {
        prefs(context).edit()
            .putString(KEY_CACHED_VERSION, update.version)
            .putString(KEY_CACHED_TAG, update.tag)
            .putString(KEY_CACHED_APK_URL, update.apkUrl)
            .putString(KEY_CACHED_BODY, update.body)
            .apply()
    }

    private fun clearCachedUpdate(context: Context) {
        prefs(context).edit()
            .remove(KEY_CACHED_VERSION)
            .remove(KEY_CACHED_TAG)
            .remove(KEY_CACHED_APK_URL)
            .remove(KEY_CACHED_BODY)
            .apply()
    }

    /**
     * يعيد التحديث المخزّن فقط إن كان ما يزال أحدث من النسخة الحالية فعلاً؛
     * وإن ثُبّت التحديث صار المخزّن قديماً فيُمسح حتى لا تعود بطاقته
     * في اليوم نفسه.
     *
     * داخلية (internal) ليُختبَر مباشرةً — انظر UpdateCheckerTest.
     */
    @VisibleForTesting
    internal fun validCachedUpdate(context: Context): UpdateInfo? {
        val cached = getCachedUpdate(context) ?: return null
        // مخزّن من نسخة أقدم بلا تحقق مضيف: رابط غير موثوق
        // أو وسم غير آمن يُمسح ولا تُعرض بطاقته أبداً.
        if (isTrustedApkUrlForTag(cached.apkUrl, cached.tag) &&
            cached.version ==
            cached.tag.removePrefix("v").removePrefix("V") &&
            isNewerVersion(cached.version, CURRENT_VERSION)
        ) return cached
        clearCachedUpdate(context)
        return null
    }

    /** يبحث في الرد عن العنصر الذي فيه repo == "-AW" ويأخذ tag وapkUrl وbody منه.
     *
     * داخلية (internal) ليُختبَر تعيين LatestCheckResult مباشرةً — انظر
     * UpdateCheckerTest. أي رد غير صالح أو بلا إنترنت يعيد Unreachable،
     * ولا يعيد UpToDate كاذبة أبداً.
     */
    @VisibleForTesting
    internal fun parseLatestUpdate(jsonText: String): LatestCheckResult {
        return try {
            val root = JSONObject(jsonText)
            val apps = root.optJSONArray("apps") ?: return LatestCheckResult.Unreachable
            for (index in 0 until apps.length()) {
                val app = apps.optJSONObject(index) ?: continue
                if (app.optString("repo") == REPO_SLUG) {
                    val tag = app.optString("tag")
                    val apkUrl = app.optString("apkUrl")
                    val version = tag.removePrefix("v").removePrefix("V")
                    if (tag.isBlank() || apkUrl.isBlank()) return LatestCheckResult.Unreachable
                    // رابط خارج إصدارات GitHub لهذا المستودع أو
                    // وسم غير آمن: ردّ غير صالح، لا تحديث يُعرض.
                    if (!isTrustedApkUrlForTag(apkUrl, tag)) {
                        return LatestCheckResult.Unreachable
                    }
                    val update = UpdateInfo(
                        version = version,
                        tag = tag,
                        apkUrl = apkUrl,
                        body = app.optString("body")
                    )
                    // يعيد التحديث فقط إن كان أحدث من الإصدار الحالي.
                    return if (isNewerVersion(update.version, CURRENT_VERSION)) {
                        LatestCheckResult.Available(update)
                    } else {
                        LatestCheckResult.UpToDate
                    }
                }
            }
            LatestCheckResult.Unreachable
        } catch (e: Exception) {
            LatestCheckResult.Unreachable
        }
    }

    /**
     * يجلب أحدث إصدار من الواجهة بمهلة 30 ثانية.
     * يعيد Unreachable عند أي خطأ (بلا إنترنت أو غيره) بدل null،
     * حتى لا يُفسَّر الفشل على أنه «لا يوجد تحديث».
     */
    suspend fun fetchLatestUpdate(context: Context): LatestCheckResult {
        val result = try {
            withContext(Dispatchers.IO) {
                val connection = URL(LATEST_URL).openConnection() as HttpURLConnection
                connection.requestMethod = "GET"
                connection.connectTimeout = FETCH_TIMEOUT_MS
                connection.readTimeout = FETCH_TIMEOUT_MS
                connection.setRequestProperty("Accept", "application/json")
                try {
                    if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                        return@withContext LatestCheckResult.Unreachable
                    }
                    val text = BufferedReader(InputStreamReader(connection.inputStream)).use { reader ->
                        reader.readText()
                    }
                    parseLatestUpdate(text)
                } finally {
                    connection.disconnect()
                }
            }
        } catch (e: CancellationException) {
            // البند 1986: إلغاء المستدعي (مغادرة الشاشة)
            // لا يُبتلَع فيُحسَب «لا اتصال» وتُطبَّق نتيجته
            // على المخزّن رغم الإلغاء.
            throw e
        } catch (e: Exception) {
            LatestCheckResult.Unreachable
        }
        if (result is LatestCheckResult.Available) saveCachedUpdate(context, result.update)
        return result
    }

    /**
     * الفحص الصامت عند فتح التطبيق: مرة واحدة في اليوم كحد أقصى.
     * يعيد التحديث المخزّن عند الفشل حتى يبقى التنبيه ظاهراً
     * ما دام التحديث غير مثبّت — لكن بعد إعادة مقارنته بالنسخة
     * الحالية، فالمخزّن الذي ثُبّت يُمسح ولا تعود بطاقته.
     */
    suspend fun checkUpdateForLaunch(context: Context): UpdateInfo? {
        val lastCheckDate = prefs(context).getString(KEY_LAST_CHECK_DATE, null)
        val cached = validCachedUpdate(context)
        if (lastCheckDate == today()) return cached
        // الجولة 5: تاريخ اليوم يُسجَّل بعد نجاح الجلب لا
        // قبله — فشل شبكة صباحاً كان يمنع إعادة المحاولة
        // طوال اليوم.
        return applyLaunchCheckResult(
            context, fetchLatestUpdate(context), cached
        )
    }

    /**
     * تطبيق نتيجة فحص الإقلاع على الكاش والتاريخ (درز
     * قابل للاختبار): متاح → الجديد؛ «لا أحدث» → مسح
     * الكاش (إصدار مسحوب لا يبقى معروضاً — تدقيق P3)؛
     * تعذّر وصول → المخزّن يبقى ولا يُسجَّل تاريخ اليوم
     * حتى تُعاد المحاولة.
     */
    @VisibleForTesting
    internal fun applyLaunchCheckResult(
        context: Context,
        result: LatestCheckResult,
        cached: UpdateInfo?
    ): UpdateInfo? = when (result) {
        is LatestCheckResult.Available -> {
            prefs(context).edit()
                .putString(KEY_LAST_CHECK_DATE, today()).apply()
            result.update
        }
        LatestCheckResult.UpToDate -> {
            clearCachedUpdate(context)
            prefs(context).edit()
                .putString(KEY_LAST_CHECK_DATE, today()).apply()
            null
        }
        LatestCheckResult.Unreachable -> cached
    }

}
