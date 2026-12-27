package com.example.ui.screens

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.media.detectExternalPlatform
import com.example.media.upgradeKnownPlatformToHttps
import com.example.media.isCanonicalVideoUrl
import com.example.media.hasRegisteredExtractor
import com.example.media.isFacebookCookieHost

/**
 * v1.0.24 — متصفح التطبيق الداخلي (خطة SnapTube §8 خطوة 9):
 * WebView يعرض صفحة المنصة داخل التطبيق بدل فتح متصفح
 * خارجي؛ يكتشف روابط الفيديو القانونية أثناء التصفح
 * (SnapTube: اعتراض روابط يوتيوب + كشف الروابط في
 * المتصفح الداخلي)، ويسلّم كوكيز الجلسة إلى استخراج
 * فيسبوك فتُفتَح روابط عامة كانت تردّ بجدار تسجيل على
 * طلب بلا جلسة.
 *
 * لا تسجيل دخول هنا أبداً: المستخدم إن سجّل دخوله بنفسه
 * في المتصفح فجلسته جلسته — التطبيق لا يطلب كلمة مرور
 * ولا يخزّنها. كوكيز WebView نفسها يخزّنها أندرويد
 * على القرص أثناء التصفح (سلوك النظام الافتراضي،
 * وكان ادعاء «في الذاكرة فقط» غير صحيح — تدقيق P1)؛
 * الجولة 14 تمسحها من القرص عند إغلاق المتصفح،
 * و116 يمسح معها التخزين المحلي والكاش والسجلّ،
 * والنسخة الملتقطة لاستخراج فيسبوك تعيش في ذاكرة
 * العملية فقط ولا يكتبها التطبيق في أي مكان، وبيانات
 * WebView مستثناة من النسخ الاحتياطي. كشف الروابط
 * يقتصر على روابط فيديو
 * قانونية للمواقع المدعومة (فيسبوك/إنستغرام/تيك توك)؛
 * وما عداها يُتجاهَل.
 */

/**
 * وجهة تنقّل متصفح التطبيق: روابط http/https كما هي؛
 * وروابط فيسبوك الداخلية `fb://fullscreen_video/<id>`
 * وأمثالها تُحوَّل إلى رابط ويب قانوني (بدونها يعرض
 * WebView خطأ `ERR_UNKNOWN_URL_SCHEME`)؛ وأي مخطط مجهول
 * آخر يُحجَب (null = ابقَ في الصفحة الحالية).
 */
fun resolveInAppBrowserNavigation(url: String): String? {
    val trimmed = url.trim()
    if (trimmed.startsWith("https://") || trimmed.startsWith("http://")) {
        // الجولة 8: منصة معروفة بصيغة http تُفتح https؛
        // موقع http آخر يختاره المستخدم يبقى كما هو.
        return upgradeKnownPlatformToHttps(trimmed)
    }
    if (trimmed.startsWith("fb://")) {
        val rest = trimmed.removePrefix("fb://")
        val segments = rest.split('/').filter { it.isNotEmpty() }
        val id = segments.lastOrNull()?.substringBefore('?')?.takeIf { it.all { c -> c.isDigit() } }
            ?: return null
        return when (segments.firstOrNull()) {
            "fullscreen_video", "video", "videos", "reel", "watch" ->
                "https://www.facebook.com/reel/$id/"
            else -> null
        }
    }
    return null
}

/**
 * مسح كوكيز WebView من القرص عند إغلاق المتصفح
 * الداخلي (الجولة 14، تدقيق P1): ادعاء «في الذاكرة
 * فقط» كان غير صحيح لأن CookieManager يخزّن على
 * القرص افتراضياً — الآن تُمسَح فعلاً عند الإغلاق،
 * والنسخة الملتقطة في ذاكرة العملية وحدها تبقى
 * لاستخراج فيسبوك في الجلسة نفسها.
 */
internal fun clearWebViewCookies(manager: CookieManager) {
    manager.removeAllCookies(null)
    manager.flush()
}

/**
 * مسح بيانات جلسة المتصفح الداخلي كلها عند الإغلاق
 * (116 خصوصية): الكوكيز وحدها لا تكفي — التخزين
 * المحلي/قواعد البيانات (WebStorage، وdomStorage
 * مفعّل هنا) وكاش الصفحات وسجلّ التنقّل وبيانات
 * النماذج كانت تبقى على القرص بعد الإغلاق فيتعرّف
 * الموقع على الجلسة عند الفتح التالي. يُستدعى قبل
 * تدمير WebView (الكاش/السجل على النسخة نفسها)،
 * وكل خطوة محروسة وحدها ففشل واحدة لا يمنع الباقي
 * ولا يُسقط الإغلاق. النسخة الملتقطة في ذاكرة
 * العملية لاستخراج فيسبوك لا تُمسّ — كما كانت.
 */
internal fun clearWebViewSessionData(
    webView: WebView?,
    cookieManager: CookieManager,
    webStorage: WebStorage
) {
    runCatching { webView?.clearCache(true) }
    runCatching { webView?.clearHistory() }
    runCatching { webView?.clearFormData() }
    runCatching { webStorage.deleteAllData() }
    runCatching { clearWebViewCookies(cookieManager) }
}

/**
 * هل الرابط رابط فيديو قانوني لمنصة مدعومة (يُعرَض زر
 * تنزيله)؟ الجولة 13 (تدقيق P1): كل المنصات المسجّلة
 * لا فيسبوك/إنستغرام/تيك توك فقط.
 */
fun isDownloadableVideoLink(url: String): Boolean {
    val platform = detectExternalPlatform(url) ?: return false
    return hasRegisteredExtractor(platform) &&
        isCanonicalVideoUrl(platform, url)
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun InAppBrowserScreen(
    url: String,
    onClose: () -> Unit,
    onVideoLinkFound: (String) -> Unit,
    onCookiesChanged: (String?) -> Unit,
    modifier: Modifier = Modifier
) {
    var currentUrl by remember { mutableStateOf(upgradeKnownPlatformToHttps(url)) }
    var detectedVideoUrl by remember { mutableStateOf<String?>(null) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    // 2997: ماتت عملية العرض ودُمّرت النسخة — onRelease
    // لا يدمّرها ثانية ولا يناديها بعد التدمير.
    var rendererDestroyed by remember { mutableStateOf(false) }
    // رجوع النظام: خطوة في تاريخ المتصفح أولاً، وإلا
    // إغلاقه — لا خروج من التطبيق (تدقيق P1).
    BackHandler {
        val webView = webViewRef
        if (webView != null && webView.canGoBack()) {
            webView.goBack()
        } else {
            onClose()
        }
    }
    Column(modifier = modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            IconButton(onClick = onClose, modifier = Modifier.testTag("in_app_browser_close_button")) {
                Icon(Icons.Default.Close, contentDescription = "إغلاق المتصفح")
            }
            Text(
                text = currentUrl,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = {
                    loadError = null
                    webViewRef?.reload()
                },
                modifier = Modifier.testTag("in_app_browser_reload_button")
            ) {
                Icon(Icons.Default.Refresh, contentDescription = "إعادة تحميل الصفحة")
            }
            if (detectedVideoUrl != null) {
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = { detectedVideoUrl?.let { onVideoLinkFound(it) } },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("in_app_browser_download_button")
                ) {
                    Icon(Icons.Default.Download, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("تنزيل هذا الفيديو")
                }
            }
        }
        if (isLoading) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("in_app_browser_loading")
            )
        }
        loadError?.let { error ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f)
                )
                // 2997: نسخة ميتة (لا مرجع) لا تُعاد
                // محاولتها — الزرّ إغلاق آمن بدل إعادة
                // تحميل لا تفعل شيئاً.
                Button(onClick = {
                    if (webViewRef == null) {
                        onClose()
                    } else {
                        loadError = null
                        webViewRef?.reload()
                    }
                },
modifier = Modifier.heightIn(min = 48.dp)
) {
                    Text(
                        if (webViewRef == null) "إغلاق المتصفح"
                        else "إعادة المحاولة"
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Box(modifier = Modifier.fillMaxSize()) {
            AndroidView(
                factory = { context ->
                    WebView(context).apply {
                        webViewRef = this
                        settings.javaScriptEnabled = true
                        // الجولة 8: صفحة https لا تحمّل موارد
                        // http داخلها (محتوى مختلط) أبداً.
                        settings.mixedContentMode =
                            android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        settings.domStorageEnabled = true
                        settings.userAgentString =
                            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/138.0.0.0 Mobile Safari/537.36"
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView,
                                request: WebResourceRequest
                            ): Boolean {
                                val target = request.url.toString()
                                val resolved = resolveInAppBrowserNavigation(target)
                                    ?: return true // مخطط مجهول: حجب بلا صفحة خطأ.
                                currentUrl = resolved
                                // الانتقال لصفحة غير فيديو يصفّر
                                // الزر — لا تنزيل لفيديو سابق.
                                detectedVideoUrl =
                                    resolved.takeIf {
                                        isDownloadableVideoLink(it)
                                    }
                                if (resolved != target) {
                                    view.loadUrl(resolved)
                                    return true
                                }
                                // روابط الويب تُفتَح داخل WebView نفسه.
                                return false
                            }

                            override fun onPageStarted(
                                view: WebView,
                                pageUrl: String,
                                favicon: android.graphics.Bitmap?
                            ) {
                                super.onPageStarted(view, pageUrl, favicon)
                                isLoading = true
                                loadError = null
                                currentUrl = pageUrl
                                detectedVideoUrl =
                                    pageUrl.takeIf {
                                        isDownloadableVideoLink(it)
                                    }
                            }

                            override fun onReceivedError(
                                view: WebView,
                                request: WebResourceRequest,
                                error: WebResourceError
                            ) {
                                super.onReceivedError(view, request, error)
                                if (request.isForMainFrame) {
                                    isLoading = false
                                    loadError =
                                        "تعذّر تحميل الصفحة — تحقق من الاتصال وحاول مجدداً"
                                }
                            }

                            // 2997 كراش: موت عملية عرض WebView
                            // (نفاد ذاكرة/انهيار محرّك) بلا هذا
                            // التجاوز يقتل التطبيق كله — الافتراضي
                            // في النظام إنهاء العملية. إعادة true
                            // تعني تولّينا الأمر: تُدمَّر النسخة
                            // الميتة ويُصفَّر مرجعها وتُمسَح بيانات
                            // الجلسة كالإغلاق العادي (116)، ويظهر
                            // خطأ عربي بزرّ إغلاق آمن. التشغيل
                            // (الصوت/الفيديو) لا يُمسّ إطلاقاً.
                            override fun onRenderProcessGone(
                                view: WebView,
                                detail: RenderProcessGoneDetail?
                            ): Boolean {
                                if (webViewRef === view) {
                                    webViewRef = null
                                }
                                rendererDestroyed = true
                                isLoading = false
                                detectedVideoUrl = null
                                loadError =
                                    "توقّف عرض الصفحة داخل " +
                                        "المتصفح — أغلقه وحاول " +
                                        "فتح الرابط مجدداً"
                                runCatching {
                                    clearWebViewSessionData(
                                        view,
                                        CookieManager.getInstance(),
                                        WebStorage.getInstance()
                                    )
                                }
                                runCatching {
                                    (view.parent as?
                                        android.view.ViewGroup)
                                        ?.removeView(view)
                                }
                                runCatching { view.destroy() }
                                return true
                            }

                            override fun onPageFinished(view: WebView, pageUrl: String) {
                                super.onPageFinished(view, pageUrl)
                                isLoading = false
                                currentUrl = pageUrl
                                detectedVideoUrl =
                                    pageUrl.takeIf {
                                        isDownloadableVideoLink(it)
                                    }
                                // كوكيز الجلسة الحالية (فيسبوك فقط
                                // تُستخدَم في الاستخراج) — النسخة
                                // الملتقطة في الذاكرة فقط؛ كوكيز
                                // WebView على القرص تُمسَح عند
                                // إغلاق المتصفح (onRelease).
                                // الجولة 8: الكوكيز تُجمَع من
                                // صفحات https فقط، فلا تُمرَّر
                                // جلسة التقطت من صفحة مكشوفة.
                                // أمني (الجولة 9 + إصلاح كونان):
                                // الالتقاط لمضيف facebook.com عبر
                                // https حصراً — كوكيز أي موقع آخر
                                // لا تُجمَع ولا تحلّ محلّ جلسة
                                // فيسبوك، وصفحة غير فيسبوك لا
                                // تمسّ الجلسة المحفوظة.
                                if (com.example.media.isFacebookHostUrl(pageUrl) &&
                                    isFacebookCookieHost(pageUrl)
                                ) {
                                    val cookies = try {
                                        CookieManager.getInstance().getCookie(pageUrl)
                                    } catch (_: Exception) {
                                        null
                                    }
                                    onCookiesChanged(cookies)
                                }
                            }
                        }
                        // الجولة 8: الرابط الابتدائي أيضاً يُرقَّى إن كان منصة معروفة.
                        loadUrl(upgradeKnownPlatformToHttps(url))
                    }
                },
                // الجولة 5: بلا تدمير يبقى WebView وجافاسكربت
                // الصفحة حيين بعد الإغلاق — صوت شبح وتسرب
                // ذاكرة مع كل فتح.
                onRelease = { webView ->
                    if (webViewRef === webView) webViewRef = null
                    // الجولة 14 (تدقيق P1) + 116: بيانات
                    // جلسة WebView على القرص تُمسَح عند
                    // إغلاق المتصفح — كوكيز وتخزين محلي
                    // وكاش وسجلّ، لا جلسة تبقى بعد
                    // الإغلاق. النسخة في ذاكرة العملية
                    // تبقى لاستخراج فيسبوك في هذه الجلسة
                    // وتموت بموت العملية. المسح قبل
                    // التدمير (الكاش/السجل على النسخة).
                    runCatching {
                        clearWebViewSessionData(
                            webView,
                            CookieManager.getInstance(),
                            WebStorage.getInstance()
                        )
                    }
                    // 2997: نسخة مات عرضها دُمّرت في
                    // onRenderProcessGone — لا مناداة
                    // عليها بعد التدمير ولا تدمير ثانٍ.
                    if (!rendererDestroyed) {
                        webView.stopLoading()
                        webView.onPause()
                        webView.destroy()
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}
