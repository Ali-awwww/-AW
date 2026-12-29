package com.example.util

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.annotation.VisibleForTesting
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * الجولة 9 — التحديث من داخل التطبيق (أمر علي 2026-12-12
 * 19:57): ضغط «تحديث» ينزّل APK داخل التطبيق مع شريط
 * تقدم وعدّاد، ثم يفتح مثبّت النظام — بدل الخروج إلى
 * المتصفح/المعرض. إذن تثبيت الحزم يُطلب من إعدادات
 * النظام عند الحاجة، والفشل يُقال بصدق مع إعادة محاولة.
 * لا Accept-Encoding يدوي (درس Brotli).
 *
 * الجولة 12 (P0-7) — سلامة التنزيل:
 * - لا يُنزَّل إلا رابط إصدار GitHub لهذا المستودع
 *   ([UpdateChecker.isTrustedApkUrl])، ويُعاد التحقق هنا
 *   حتى لو وصلت UpdateInfo من مخزّن قديم.
 * - التحويلات يدوية (لا followRedirects): كل قفزة https
 *   فقط — خفض https→http مرفوض — وعلى مضيفات GitHub
 *   للإصدارات حصراً، بسقف قفزات.
 * - اسم الملف من إصدار معقَّم، والمسار النهائي داخل مجلد
 *   التحديثات حتماً (فحص canonical).
 * - قبل فتح المثبّت: حجم مطابق للمعلن (إن عُرف)، وبصمة
 *   ZIP، وحزمة APK اسمها اسم التطبيق وإصدارها الإصدار
 *   المطلوب وتوقيعها توقيع النسخة المثبتة نفسه — وإلا
 *   رفض صادق وحذف الملف، لا مثبّت على ملف مشبوه.
 *
 * الجولة 21 (حزمة F، قاعدة علي 2026-12-13): كان
 * التنزيل كوروتيناً في نطاق الشاشة فيموت بمغادرتها أو
 * الخروج من التطبيق. الآن [enqueueDownload] يدرجه عملاً
 * معجَّلاً بخدمة أمامية وإشعار تقدم
 * ([UpdateDownloadWorker])، والجزئي `.part` يُستأنف
 * بـRange بعد موت العملية، والاكتمال يُعلَن بإشعار
 * «اضغط للتثبيت» بدل فتح المثبّت فوق تطبيق آخر.
 */
object UpdateDownloader {

    /**
     * البند 3022 (أمني): إشعار اكتمال التحديث يفتح
     * التطبيق بهاتين الإضافتين (إصدار + مسار ملف) لا
     * المثبّت مباشرة — المعالج في MainActivity ينادي
     * [installFromNotification] فيعيد [verifyApk]
     * وفحص [canInstall] لحظة الضغط، فملف بُدِّل بين
     * الاكتمال والضغط لا يصل المثبّت أبداً.
     */
    const val EXTRA_INSTALL_VERSION = "extra_install_update_version"
    const val EXTRA_INSTALL_FILE = "extra_install_update_file"

    sealed interface State {
        data object Idle : State

        /**
         * تقدم التنزيل: بايتات منزَّلة وإجمالي (-1 مجهول).
         * الجولة 25 (حزمة E): كل حالة تحمل إصدارها —
         * حالة إصدار سابق كانت تُعرض تحت بطاقة إصدار
         * أحدث فيُثبَّت ملف أقدم مما تقوله البطاقة.
         */
        data class Downloading(
            val doneBytes: Long,
            val totalBytes: Long,
            val version: String = ""
        ) : State

        /** اكتمل التنزيل وينتظر إذن التثبيت أو فتح المثبّت. */
        data class ReadyToInstall(
            val apkFile: File,
            val version: String = ""
        ) : State

        data class Failed(
            val message: String,
            val version: String = ""
        ) : State
    }

    /** هل الحالة لإصدار بعينه؟ (درز نقي للواجهة/العامل) */
    fun isStateForVersion(state: State, version: String): Boolean =
        when (state) {
            is State.Downloading -> state.version == version
            is State.ReadyToInstall -> state.version == version
            is State.Failed -> state.version == version
            State.Idle -> false
        }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    /** سقف حجم APK التحديث — ملف أكبر منه ليس تحديثنا. */
    private const val MAX_APK_BYTES: Long = 300L * 1024 * 1024
    private const val MAX_REDIRECTS = 5

    /**
     * مضيفات قفزات تنزيل إصدار GitHub: github.com يحوّل إلى
     * نطاق أصول الإصدارات الموقّع. أي مضيف آخر = رفض.
     */
    private val REDIRECT_HOSTS = setOf(
        "github.com",
        "release-assets.githubusercontent.com",
        "objects.githubusercontent.com"
    )

    /** نسبة التقدم 0..1 أو null إن كان الحجم مجهولاً (درز نقي). */
    fun progressFraction(doneBytes: Long, totalBytes: Long): Float? =
        if (totalBytes > 0) {
            (doneBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
        } else {
            null
        }

    /** قرار استئناف جزئي قائم بحسب رد الخادم (درز نقي). */
    enum class ResumeDecision {
        /** 206: الخادم أكمل من حيث توقفنا — إلحاق بالجزئي. */
        APPEND,
        /** 200: الخادم تجاهل Range — بداية نظيفة من الصفر. */
        RESTART,
        /** غير ذلك: لا كتابة فوق الجزئي. */
        FAIL
    }

    fun resumeDecision(partBytes: Long, responseCode: Int): ResumeDecision =
        when {
            partBytes <= 0L ->
                if (responseCode in 200..299) {
                    ResumeDecision.RESTART
                } else {
                    ResumeDecision.FAIL
                }
            responseCode == 206 -> ResumeDecision.APPEND
            responseCode == 200 -> ResumeDecision.RESTART
            else -> ResumeDecision.FAIL
        }

    /** ترويسة Range لجزئي قائم، أو null لبداية نظيفة. */
    fun rangeHeader(partBytes: Long): String? =
        if (partBytes > 0L) "bytes=$partBytes-" else null

    /**
     * إدراج تنزيل التحديث عملاً خلفياً معجَّلاً: ينجو من
     * مغادرة الشاشة والخروج من التطبيق وإطفاء الشاشة،
     * وبإشعار تقدم. تنزيل جارٍ لا يُكرَّر (حارس الحالة هنا، وREPLACE
     * في العامل للبدء الفوري بعد إيقاف — البند 1611).
     */
    fun enqueueDownload(context: Context, update: UpdateChecker.UpdateInfo) {
        if (_state.value is State.Downloading) return
        _state.value = State.Downloading(0L, -1L, update.version)
        UpdateDownloadWorker.enqueue(context, update)
    }

    /**
     * إعادة الحالة إلى الخمول — تُستدعى عند إلغاء تنزيل
     * جارٍ (مغادرة الشاشة تلغي نطاق الواجهة) حتى لا تعلق
     * الحالة على Downloading فتمنع أي محاولة لاحقة حتى
     * موت العملية (تدقيق P3، الجولة 16 حزمة C).
     */
    fun reset() {
        _state.value = State.Idle
    }

    /**
     * الجولة 27 (حزمة E): إيقاف تنزيل تحديث جارٍ بطلب
     * المستخدم — كان طريقاً مسدوداً: لا زر إيقاف في أي
     * شاشة، وتنزيل إصدار سابق عالق يمنع بدء الأحدث حتى
     * ينتهي أو يفشل. يلغي العمل الفريد ويعيد الخمول
     * فوراً؛ الجزئي `.part` يبقى فيُستأنف إن عاد.
     */
    fun cancelDownload(context: Context) {
        runCatching {
            androidx.work.WorkManager.getInstance(context)
                .cancelUniqueWork(UpdateDownloadWorker.UNIQUE_WORK)
        }
        reset()
    }

    /**
     * تعقيم الإصدار لاسم ملف: أحرف آمنة فقط، بلا نقاط
     * قيادية، وبديل صادق عند الفراغ — «../../999» تصير
     * اسماً عادياً داخل المجلد لا مساراً خارجه (درز نقي).
     */
    fun sanitizeVersionForFileName(version: String): String {
        val cleaned = version
            .map { ch ->
                if (ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' ||
                    ch == '.' || ch == '_' || ch == '-'
                ) ch else '_'
            }
            .joinToString("")
            .trim('.')
            .take(32)
        return cleaned.ifBlank { "update" }
    }

    /**
     * هل قفزة تحويل مقبولة؟ https فقط (لا خفض أبداً)، بلا
     * userinfo، وعلى مضيف إصدارات GitHub حصراً (درز نقي).
     */
    fun isTrustedRedirectUrl(url: String): Boolean {
        val uri = runCatching { java.net.URI(url.trim()) }.getOrNull() ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        if (uri.userInfo != null) return false
        if (uri.port != -1 && uri.port != 443) return false
        return uri.host?.lowercase() in REDIRECT_HOSTS
    }

    /** هل مجموعتا بصمات توقيع متطابقتان وغير فارغتين؟ (درز نقي) */
    fun signaturesMatch(installed: Set<String>, archive: Set<String>): Boolean =
        installed.isNotEmpty() && archive.isNotEmpty() && installed == archive

    private fun updatesDir(context: Context): File =
        File(context.cacheDir, "updates").apply { mkdirs() }

    /** اسم ملف APK التحديث لإصدار بعينه داخل مجلد التحديثات. */
    fun updateApkFileName(version: String): String =
        "aw-player-${sanitizeVersionForFileName(version)}.apk"

    /**
     * ينزّل APK التحديث إلى ذاكرة التطبيق مع تحديث التقدم،
     * ثم يفتح المثبّت إن كان الإذن ممنوحاً، وإلا يبقى
     * ReadyToInstall لتطلب الواجهة الإذن ثم تستدعي
     * [install]. الفشل حالة صادقة لا صمت.
     */
    suspend fun download(
        context: Context,
        update: UpdateChecker.UpdateInfo,
        onProgress: (suspend (doneBytes: Long, totalBytes: Long) -> Unit)? = null
    ) {
        runDownloadCatchingCancellation(update.version) {
            downloadInternal(context, update, onProgress)
        }
    }

    /**
     * البند 1986 — غلاف إلغاء التنزيل (درز اختبار): إلغاء
     * وسط التنزيل يعيد الحالة للخمول ثم يعيد رمي
     * CancellationException كما يقتضي التعاون، فلا يتحول
     * إيقاف المستخدم إلى Failed ولا إشعار فشل. إن بدأ
     * تنزيل إصدار آخر فور الإيقاف فإلغاء القديم لا يدهس
     * حالته الجديدة (الجولة 27).
     */
    @VisibleForTesting
    internal suspend fun runDownloadCatchingCancellation(
        version: String,
        block: suspend () -> Unit
    ) {
        try {
            block()
        } catch (e: CancellationException) {
            if (isStateForVersion(_state.value, version)) {
                reset()
            }
            throw e
        }
    }

    /**
     * البند 1986 — تصنيف نتيجة كتلة تنزيل IO (درز
     * اختبار): CancellationException تُعاد رمياً قبل
     * الالتقاط العام — كانت تُبتلَع (هي وارثة Exception)
     * حين يرميها ردّ التقدم بعد إيقاف المستخدم فيتحول
     * الإلغاء إلى Failed ويُعلَن بإشعار فشل. غيرها من
     * الاستثناءات (اتصال/خادم/تخزين) فشل صادق.
     */
    @VisibleForTesting
    internal suspend fun downloadIoResult(
        block: suspend () -> State
    ): State =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            State.Failed(
                "تعذّر تنزيل التحديث الآن — قد يكون الاتصال " +
                    "أو الخادم أو مساحة التخزين، حاول مجدداً"
            )
        }

    /** ضبط الحالة لاختبار الإلغاء أثناء التقدم (1986). */
    @VisibleForTesting
    internal fun setStateForTest(state: State) {
        _state.value = state
    }

    private suspend fun downloadInternal(
        context: Context,
        update: UpdateChecker.UpdateInfo,
        onProgress: (suspend (doneBytes: Long, totalBytes: Long) -> Unit)? = null
    ) {
        // العامل يضبط Downloading قبل الإدراج لمنع
        // التكرار؛ هنا لا نرفض بسببه — الرفض لتنزيل
        // جارٍ فعلاً يحرسه enqueueDownload والعمل الفريد.
        // جاهز لإصدار آخر لا يمنع تنزيل هذا الإصدار.
        val current = _state.value
        if (current is State.ReadyToInstall &&
            current.version == update.version
        ) {
            return
        }
        if (!UpdateChecker.isTrustedApkUrlForTag(
                update.apkUrl, update.tag
            )
        ) {
            _state.value = State.Failed(
                "رابط التحديث ليس من إصدارات GitHub الرسمية — رُفض التنزيل حفاظاً على جهازك",
                update.version
            )
            return
        }
        _state.value = State.Downloading(0L, -1L, update.version)
        val dir = updatesDir(context)
        val target = File(dir, updateApkFileName(update.version))
        // حارس اجتياز أخير: الهدف داخل مجلد التحديثات حتماً.
        if (target.canonicalFile.parentFile != dir.canonicalFile) {
            _state.value = State.Failed(
                "تعذّر تجهيز ملف التحديث — حاول مجدداً",
                update.version
            )
            return
        }
        // تنزيل اكتمل في عملية سابقة وماتت قبل التثبيت:
        // الملف القائم المتحقق منه جاهز فوراً بلا إعادة
        // تنزيل — الاستئناف بعد موت العملية بصدق.
        if (target.isFile && target.length() > 0L &&
            verifyApk(context, target, update.version) == null
        ) {
            _state.value =
                State.ReadyToInstall(target, update.version)
            return
        }
        val result = withContext(Dispatchers.IO) {
            downloadIoResult {
                val client = OkHttpClient.Builder()
                    .connectTimeout(15, TimeUnit.SECONDS)
                    .readTimeout(30, TimeUnit.SECONDS)
                    // قفزات يدوية: followRedirects كان يسمح
                    // بخفض https إلى http وبأي مضيف.
                    .followRedirects(false)
                    .followSslRedirects(false)
                    .build()
                val tmp = File(target.parentFile, target.name + ".part")
                // جزئي من محاولة/عملية سابقة: استئناف
                // بـRange من حيث توقف، لا من الصفر.
                val partBytes = if (tmp.isFile) tmp.length() else 0L
                var url = update.apkUrl
                var response: okhttp3.Response? = null
                var hops = 0
                while (true) {
                    val requestBuilder = Request.Builder().url(url)
                    rangeHeader(partBytes)?.let {
                        requestBuilder.header("Range", it)
                    }
                    val resp = client.newCall(requestBuilder.build()).execute()
                    if (resp.code in 301..308 && resp.code != 304) {
                        val location = resp.header("Location")
                        resp.close()
                        hops++
                        if (location.isNullOrBlank() || hops > MAX_REDIRECTS) {
                            return@downloadIoResult State.Failed(
                                "تحويلات تنزيل التحديث غير سليمة — حاول مجدداً"
                            )
                        }
                        val next = runCatching {
                            java.net.URI(url).resolve(location).toString()
                        }.getOrNull()
                        if (next == null || !isTrustedRedirectUrl(next)) {
                            return@downloadIoResult State.Failed(
                                "حوّل خادم التحديث التنزيل إلى وجهة غير موثوقة — رُفض حفاظاً على جهازك"
                            )
                        }
                        url = next
                    } else {
                        response = resp
                        break
                    }
                }
                val finalResponse = response ?: return@downloadIoResult State.Failed(
                    "تعذّر تنزيل التحديث — حاول مجدداً"
                )
                finalResponse.use { resp ->
                    val decision = resumeDecision(partBytes, resp.code)
                    if (decision == ResumeDecision.FAIL) {
                        // 416 وأشباهه: جزئي لا يطابق الخادم
                        // — يُحذف ليبدأ التالي نظيفاً، والفشل
                        // صادق الآن لا حلقة صامتة.
                        if (resp.code == 416) tmp.delete()
                        return@downloadIoResult State.Failed(
                            "رفض الخادم تنزيل التحديث (${resp.code}) — حاول مجدداً"
                        )
                    }
                    if (!resp.isSuccessful) {
                        return@downloadIoResult State.Failed(
                            "رفض الخادم تنزيل التحديث (${resp.code}) — حاول مجدداً"
                        )
                    }
                    val body = resp.body ?: return@downloadIoResult State.Failed(
                        "ردّ فارغ من خادم التحديث — حاول مجدداً"
                    )
                    val append = decision == ResumeDecision.APPEND
                    if (append) {
                        // 206 يبدأ من غير حيث توقفنا = إلحاق
                        // فاسد؛ التحقق من Content-Range قبل
                        // أي كتابة (التوقيع آخر خط دفاع).
                        val range = resp.header("Content-Range")
                        if (range == null ||
                            !range.startsWith("bytes $partBytes-")
                        ) {
                            tmp.delete()
                            return@downloadIoResult State.Failed(
                                "استئناف تنزيل التحديث غير سليم — حاول مجدداً"
                            )
                        }
                    }
                    val bodyBytes = body.contentLength()
                    val total = when {
                        bodyBytes < 0L -> -1L
                        append -> partBytes + bodyBytes
                        else -> bodyBytes
                    }
                    if (total > MAX_APK_BYTES) {
                        return@downloadIoResult State.Failed(
                            "حجم ملف التحديث غير معقول — رُفض التنزيل"
                        )
                    }
                    var done = if (append) partBytes else 0L
                    var tooBig = false
                    body.byteStream().use { input ->
                        java.io.FileOutputStream(tmp, append).use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                done += read
                                if (done > MAX_APK_BYTES) {
                                    tooBig = true
                                    break
                                }
                                output.write(buffer, 0, read)
                                _state.value = State.Downloading(
                                    done, total, update.version
                                )
                                onProgress?.invoke(done, total)
                            }
                        }
                    }
                    if (tooBig) {
                        tmp.delete()
                        return@downloadIoResult State.Failed(
                            "حجم ملف التحديث غير معقول — رُفض التنزيل"
                        )
                    }
                    if (total > 0 && done != total) {
                        tmp.delete()
                        return@downloadIoResult State.Failed(
                            "انقطع تنزيل التحديث قبل اكتماله — تحقق من الاتصال وحاول مجدداً"
                        )
                    }
                    if (!tmp.renameTo(target)) {
                        tmp.copyTo(target, overwrite = true)
                        tmp.delete()
                    }
                    // سلامة الحزمة قبل أي مثبّت: اسم/إصدار/توقيع.
                    val verdict = verifyApk(context, target, update.version)
                    if (verdict != null) {
                        target.delete()
                        return@downloadIoResult State.Failed(verdict)
                    }
                    State.ReadyToInstall(target)
                }
            }
        }
        // ختم الإصدار على نتيجة التنزيل كلها (جولة 25).
        _state.value = when (result) {
            is State.Failed -> result.copy(version = update.version)
            is State.ReadyToInstall ->
                result.copy(version = update.version)
            else -> result
        }
        // لا فتح مثبّت من الخلفية فوق تطبيق آخر: الاكتمال
        // يُعلَن بإشعار العامل وزر «تثبيت التحديث» في
        // الواجهة (الجولة 21، حزمة F).
    }

    /**
     * يتحقق من ملف APK المنزَّل: بصمة ZIP، وحزمة قابلة
     * للقراءة اسمها اسم التطبيق، وإصدارها هو المطلوب
     * (إن عُرف)، وتوقيعها توقيع النسخة المثبتة نفسه.
     * يعيد null عند السلامة، أو رسالة رفض عربية صادقة.
     */
    fun verifyApk(context: Context, apkFile: File, expectedVersion: String?): String? {
        return try {
            if (!apkFile.isFile || apkFile.length() == 0L) {
                return "ملف التحديث فارغ — حاول مجدداً"
            }
            val magic = ByteArray(4)
            apkFile.inputStream().use { input ->
                if (input.read(magic) < 4) return "ملف التحديث ناقص — حاول مجدداً"
            }
            // APK أرشيف ZIP: يبدأ بـ PK\x03\x04.
            if (magic[0] != 'P'.code.toByte() || magic[1] != 'K'.code.toByte()) {
                return "الملف المنزَّل ليس حزمة تطبيق صالحة — رُفض التثبيت"
            }
            val pm = context.packageManager
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                @Suppress("DEPRECATION")
                PackageManager.GET_SIGNATURES
            }
            val archive = pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
                ?: return "تعذّرت قراءة حزمة التحديث — رُفض التثبيت حفاظاً على جهازك"
            if (archive.packageName != context.packageName) {
                return "حزمة التحديث ليست لهذا التطبيق — رُفض التثبيت حفاظاً على جهازك"
            }
            val archiveVersion = archive.versionName
            if (!expectedVersion.isNullOrBlank() && archiveVersion != null &&
                UpdateChecker.normalizeVersion(archiveVersion) !=
                UpdateChecker.normalizeVersion(expectedVersion)
            ) {
                return "إصدار الحزمة المنزَّلة لا يطابق التحديث المعلن — رُفض التثبيت"
            }
            val installed = pm.getPackageInfo(context.packageName, flags)
            if (!signaturesMatch(
                    signingDigests(installed),
                    signingDigests(archive)
                )
            ) {
                return "توقيع حزمة التحديث لا يطابق توقيع التطبيق المثبت — رُفض التثبيت حفاظاً على جهازك"
            }
            null
        } catch (e: CancellationException) {
            // البند 1986: إلغاء أثناء التحقق (يُستدعى داخل
            // كتلة IO) لا يتحول رسالة رفض/فشل.
            throw e
        } catch (_: Exception) {
            "تعذّر التحقق من سلامة حزمة التحديث — رُفض التثبيت حفاظاً على جهازك"
        }
    }

    /** بصمات SHA-256 لشهادات توقيع حزمة (مثبتة أو أرشيف). */
    private fun signingDigests(info: android.content.pm.PackageInfo): Set<String> {
        val certs: List<ByteArray> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signing = info.signingInfo ?: return emptySet()
            // الموقّعون الحاليون فقط — تاريخ الشهادات يحوي
            // شهادات قديمة بعد تدوير مشروع فيختلف بحق.
            val signers = signing.apkContentsSigners
            signers?.map { it.toByteArray() } ?: emptyList()
        } else {
            @Suppress("DEPRECATION")
            info.signatures?.map { it.toByteArray() } ?: emptyList()
        }
        return certs.map { bytes ->
            MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString("") { "%02x".format(it) }
        }.toSet()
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
            // الجولة 26 (حزمة E): غياب شاشة الإعدادات
            // (بعض الرومات) كان ينهار بالتطبيق.
            runCatching { context.startActivity(intent) }
                .onFailure {
                    Toast.makeText(
                        context,
                        "افتح إعدادات التطبيق واسمح بتثبيت " +
                            "التطبيقات منه",
                        Toast.LENGTH_LONG
                    ).show()
                }
        }
    }

    /**
     * يفتح مثبّت النظام على ملف APK المنزَّل — بعد إعادة
     * التحقق من التوقيع/الحزمة، فملف بُدِّل بين التنزيل
     * والنقرة لا يصل إلى المثبّت.
     */
    fun install(
        context: Context,
        apkFile: File,
        expectedVersion: String? = null
    ) {
        // جولة 25: التحقق من الإصدار المتوقع أيضاً —
        // ملف بُدِّل بنسخة أقدم موقعة لا يصل المثبّت.
        val verdict = verifyApk(
            context, apkFile, expectedVersion = expectedVersion
        )
        if (verdict != null) {
            _state.value = State.Failed(
                verdict, expectedVersion.orEmpty()
            )
            return
        }
        // البند 3022: فحص إذن التثبيت هنا مركزياً لا عند
        // كل مستدعٍ — مسار الإشعار يصل install مباشرة،
        // وبلا إذن يبقى الملف المتحقق منه جاهزاً في
        // الواجهة وتُفتَح إعدادات الإذن بدل مثبّت يرفضه
        // النظام صامتاً.
        if (!canInstall(context)) {
            _state.value = State.ReadyToInstall(
                apkFile, expectedVersion.orEmpty()
            )
            requestInstallPermission(context)
            return
        }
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
        // الجولة 26 (حزمة E): بلا مثبّت حزم كان الزر
        // ينهار؛ الملف يبقى جاهزاً لإعادة المحاولة.
        runCatching { context.startActivity(intent) }
            .onFailure {
                Toast.makeText(
                    context,
                    "تعذّر فتح مثبّت النظام — التحديث " +
                        "المنزَّل ما زال جاهزاً، حاول مجدداً",
                    Toast.LENGTH_LONG
                ).show()
            }
    }

    /**
     * البند 3022 (أمني) — معالج ضغط إشعار اكتمال
     * التحديث: الإشعار يفتح التطبيق بإصدار ومسار ملف،
     * وهنا لا يُقبَل إلا ملف داخل مجلد تحديثات التطبيق
     * نفسه وباسم إصداره المتوقع حرفياً، ثم [install]
     * يعيد [verifyApk] (حزمة/إصدار/توقيع) وفحص
     * [canInstall] لحظة الضغط. ملف بُدِّل بعد الاكتمال
     * أو مسار من خارج المجلد يُرفَض بحالة صادقة ولا
     * يصل المثبّت. يعيد true إن قُبِل الطلب وسُلِّم
     * لـ[install] (فتح مثبّت أو طلب إذن)، وfalse عند
     * الرفض.
     */
    fun installFromNotification(
        context: Context,
        filePath: String?,
        version: String?
    ): Boolean {
        val expectedVersion = version.orEmpty()
        val dir = updatesDir(context)
        val candidate = filePath
            ?.takeIf { it.isNotBlank() }
            ?.let { runCatching { File(it).canonicalFile }.getOrNull() }
        if (candidate == null ||
            candidate.parentFile != dir.canonicalFile ||
            candidate.name != updateApkFileName(expectedVersion)
        ) {
            _state.value = State.Failed(
                "ملف التحديث ليس في مكانه المتوقع — رُفض التثبيت حفاظاً على جهازك",
                expectedVersion
            )
            return false
        }
        install(context, candidate, expectedVersion)
        return _state.value !is State.Failed
    }
}
