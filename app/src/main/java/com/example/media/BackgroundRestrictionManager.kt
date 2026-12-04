package com.example.media

import android.Manifest
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

enum class DeviceOem(val displayName: String) {
    XIAOMI("شاومي / ريدمي / بوكو (MIUI / HyperOS)"),
    SAMSUNG("سامسونج (OneUI)"),
    HUAWEI("هواوي / هونر (EMUI / MagicOS)"),
    OPPO_REALME("أوبو / ريلمي / ون بلس (ColorOS)"),
    VIVO("فيفو / iQOO (FuntouchOS)"),
    // v1.0.12 (185): ترانسشن — إنفينكس (XOS) وتكنو (HiOS)
    // وآيتل (itelOS). كانت تسقط على GENERIC بخطوات لا تطابق
    // XOS، مع أن هاتف علي نفسه إنفينكس HOT 50 (XOS 14.5).
    TRANSSION("إنفينكس / تكنو / آيتل (XOS / HiOS)"),
    GENERIC("أندرويد القياسي")
}

data class BackgroundProtectionState(
    val isBatteryOptimizationIgnored: Boolean,
    val isNotificationsEnabled: Boolean,
    val isPlaybackActive: Boolean,
    val deviceOem: DeviceOem,
    val manufacturerLabel: String,
    val oemSteps: List<String>
) {
    val isFullyProtected: Boolean
        get() = isBatteryOptimizationIgnored && isNotificationsEnabled
}

/**
 * v1.0.13 (185) — درز نقي: حزم Phone Master لترانسشن بالترتيب
 * الذي تُطلَب به. `com.transsion.phonemaster` أولاً دائماً —
 * هو تطبيق Phone Master نفسه (واجهة المستخدم) — و
 * `com.transsion.phonemanager` ثانياً فقط (خدمة خلفية بلا
 * واجهة إطلاق، إطلاقها وحده كان يسقط على إعدادات التطبيق).
 * حزمة غير مثبَّتة تُسقَط من القائمة؛ بلا حزم تُعاد قائمة
 * فارغة فيسقط المتصل على إعدادات تفاصيل التطبيق كالمعتاد.
 */
internal fun transsionLaunchPackages(
    phonemasterInstalled: Boolean,
    phonemanagerInstalled: Boolean
): List<String> = listOfNotNull(
    "com.transsion.phonemaster".takeIf { phonemasterInstalled },
    "com.transsion.phonemanager".takeIf { phonemanagerInstalled }
)

object BackgroundRestrictionManager {

    fun detectOem(): DeviceOem =
        detectOemFromManufacturer("${Build.MANUFACTURER} ${Build.BRAND}")

    /**
     * v1.0.12 (185) — درز نقي قابل للاختبار: كشف الشركة من
     * نص الصانع/العلامة (بصيغة صغيرة) بدل Build مباشرةً.
     * ترانسشن تُكشَف من infinix وtecno وitel وtranssion —
     * الصانع على أجهزة إنفينكس هو Infinix نفسها، وعلى تكنو
     * Tecno، وعلى آيتل itel. أي نص لا يطابق شركة معروفة
     * يعود GENERIC كما كان.
     */
    internal fun detectOemFromManufacturer(manufacturer: String): DeviceOem {
        val text = manufacturer.lowercase()
        return when {
            text.contains("xiaomi") ||
                text.contains("redmi") ||
                text.contains("poco") -> DeviceOem.XIAOMI
            text.contains("samsung") -> DeviceOem.SAMSUNG
            text.contains("huawei") || text.contains("honor") -> DeviceOem.HUAWEI
            text.contains("oppo") ||
                text.contains("realme") ||
                text.contains("oneplus") -> DeviceOem.OPPO_REALME
            text.contains("vivo") || text.contains("iqoo") -> DeviceOem.VIVO
            text.contains("infinix") ||
                text.contains("tecno") ||
                text.contains("itel") ||
                text.contains("transsion") -> DeviceOem.TRANSSION
            else -> DeviceOem.GENERIC
        }
    }

    fun getProtectionState(context: Context): BackgroundProtectionState {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val batteryIgnored = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            powerManager?.isIgnoringBatteryOptimizations(context.packageName) ?: false
        } else {
            true
        }

        val postNotifGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val notificationsEnabled = postNotifGranted &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()

        val oem = detectOem()
        val oemSteps = when (oem) {
            DeviceOem.XIAOMI -> listOf(
                "افتح إعدادات التشغيل التلقائي (Autostart) وفعّله للتطبيق.",
                "من موفر البطارية للتطبيق اختر «بلا قيود» (No restrictions).",
                "في قائمة التطبيقات الحديثة اسحب التطبيق للأسفل واضغط علامة القفل (Lock)."
            )
            DeviceOem.SAMSUNG -> listOf(
                "افتح البطارية داخل معلومات التطبيق واختر «غير مقيد» (Unrestricted).",
                "تأكد أن التطبيق ليس ضمن «التطبيقات في وضع السكون» في Device Care."
            )
            DeviceOem.HUAWEI -> listOf(
                "افتح تشغيل التطبيقات (App launch) وألغِ الإدارة التلقائية للتطبيق.",
                "فعّل التشغيل التلقائي والتشغيل في الخلفية يدوياً."
            )
            DeviceOem.OPPO_REALME -> listOf(
                "اسمح بالنشاط في الخلفية (Allow background activity) من إعدادات البطارية.",
                "فعّل التشغيل التلقائي (Auto-launch) واقفل التطبيق في تعدد المهام."
            )
            DeviceOem.VIVO -> listOf(
                "من استخدام البطارية اختر «السماح باستهلاك الطاقة العالي في الخلفية».",
                "أضف التطبيق لقائمة البدء التلقائي (Autostart)."
            )
            // v1.0.12 (185): خطوات XOS/HiOS — من أدلة مستقلة
            // حديثة (llcloud، تشرين الثاني 2026؛ وأدلة إشعارات
            // إنفينكس/تكنو) متفقة على المسارات نفسها، مع تنبيه
            // صادق: أسماء القوائم تتحرك بين إصدارات XOS، فكل
            // خطوة تذكر البديل الأقرب. لم تُتحقَّق هذه الخطوات
            // على جهاز XOS 14.5 نفسه بعد — يبقى ذلك اختباراً
            // على هاتف علي (انظر ملاحظات الإصدار).
            DeviceOem.TRANSSION -> listOf(
                "افتح تطبيق Phone Master (أو XManager في بعض أجهزة إنفينكس)، ثم «إدارة التشغيل التلقائي» (Auto-start management) وفعّل التطبيق — تجدها في Toolbox أو Accelerate أو Permission Manager حسب الإصدار.",
                "من الإعدادات ← إدارة التطبيقات ← قائمة التطبيقات ← التطبيق ← البطارية: فعّل «السماح بالنشاط في الخلفية» وأوقف «إيقاف التطبيق عند الخمول».",
                "من الإعدادات ← Battery Lab ← إعدادات توفير البطارية: أوقف «إدارة توفير الطاقة للتطبيقات» (Power Saving Management).",
                "في التطبيقات الحديثة اضغط السهم بجانب اسم التطبيق واختر القفل (Lock) حتى لا يمسحه التنظيف عند مسح الكل."
            )
            DeviceOem.GENERIC -> listOf(
                "اضبط استخدام البطارية للتطبيق على «غير مقيد» (Unrestricted).",
                "أبقِ الإشعارات مفعلة لاستمرار خدمة التشغيل والتحميل بالخلفية."
            )
        }

        return BackgroundProtectionState(
            isBatteryOptimizationIgnored = batteryIgnored,
            isNotificationsEnabled = notificationsEnabled,
            isPlaybackActive = PlaybackManager.hasActivePlayback(),
            deviceOem = oem,
            manufacturerLabel = Build.MANUFACTURER.replaceFirstChar { it.uppercase() },
            oemSteps = oemSteps
        )
    }

    @SuppressLint("BatteryLife")
    fun requestIgnoreBatteryOptimization(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val directIntent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (tryStartActivity(context, directIntent)) {
                return true
            }
            val listIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (tryStartActivity(context, listIntent)) {
                return true
            }
        }
        return openAppDetailsSettings(context)
    }

    fun openOemBackgroundSettings(context: Context, oem: DeviceOem): Boolean {
        val pkg = context.packageName
        val appLabel = runCatching {
            context.applicationInfo.loadLabel(context.packageManager).toString()
        }.getOrDefault("مشغل الوسائط")

        val candidates: List<Intent> = when (oem) {
            DeviceOem.XIAOMI -> listOf(
                Intent().setComponent(
                    ComponentName(
                        "com.miui.securitycenter",
                        "com.miui.permcenter.autostart.AutoStartManagementActivity"
                    )
                ),
                Intent().setComponent(
                    ComponentName(
                        "com.miui.powerkeeper",
                        "com.miui.powerkeeper.ui.HiddenAppsConfigActivity"
                    )
                ).apply {
                    putExtra("package_name", pkg)
                    putExtra("package_label", appLabel)
                }
            )
            DeviceOem.SAMSUNG -> listOf(
                Intent().setComponent(
                    ComponentName(
                        "com.samsung.android.lool",
                        "com.samsung.android.sm.battery.ui.BatteryActivity"
                    )
                ),
                Intent().setComponent(
                    ComponentName(
                        "com.samsung.android.sm_cn",
                        "com.samsung.android.sm.ui.battery.BatteryActivity"
                    )
                )
            )
            DeviceOem.HUAWEI -> listOf(
                Intent().setComponent(
                    ComponentName(
                        "com.huawei.systemmanager",
                        "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"
                    )
                ),
                Intent().setComponent(
                    ComponentName(
                        "com.huawei.systemmanager",
                        "com.huawei.systemmanager.optimize.process.ProtectActivity"
                    )
                )
            )
            DeviceOem.OPPO_REALME -> listOf(
                Intent().setComponent(
                    ComponentName(
                        "com.coloros.safecenter",
                        "com.coloros.safecenter.permission.startup.StartupAppListActivity"
                    )
                ),
                Intent().setComponent(
                    ComponentName(
                        "com.oplus.battery",
                        "com.oplus.powermanager.fuelgaue.PowerUsageModelActivity"
                    )
                )
            )
            DeviceOem.VIVO -> listOf(
                Intent().setComponent(
                    ComponentName(
                        "com.iqoo.secure",
                        "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"
                    )
                ),
                Intent().setComponent(
                    ComponentName(
                        "com.vivo.permissionmanager",
                        "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"
                    )
                )
            )
            // v1.0.12 (185) + إصلاح جولة المراجعة: لا اسم نشاط
            // (Activity) موثَّق لـ Auto-start management في
            // Phone Master — كل الأدلة تذكر فتح التطبيق نفسه
            // والتنقل داخله، لا رابطاً عميقاً. لذا يُفتَح
            // التطبيق بنيّة إطلاق حزمته ويُترَك التنقل
            // للمستخدم حسب الخطوات أعلاه؛ وإن لم توجد الحزمة
            // سقط الروتين على إعدادات تفاصيل التطبيق كالمعتاد.
            // الترتيب مهم: com.transsion.phonemaster هو تطبيق
            // Phone Master نفسه (واجهة المستخدم)، أما
            // com.transsion.phonemanager فحزمة «PhoneMaster
            // Services» (خدمة خلفية بلا واجهة إطلاق) فهي
            // محاولة ثانية فقط — إطلاقها وحده كان يسقط على
            // إعدادات التطبيق لأن نيّة إطلاقها لا تُحلّ.
            // الترتيب نفسه في transsionLaunchPackages (درز
            // نقي مختبَر، v1.0.13)؛ الفحص المزدوج هنا مقصود:
            // نية الإطلاق تُؤخَذ من الحزمة نفسها لا من نسخة
            // محفوظة، فيبقى الترتيب المختبر هو الترتيب المنفَّذ.
            DeviceOem.TRANSSION -> transsionLaunchPackages(
                phonemasterInstalled = context.packageManager.getLaunchIntentForPackage("com.transsion.phonemaster") != null,
                phonemanagerInstalled = context.packageManager.getLaunchIntentForPackage("com.transsion.phonemanager") != null
            ).mapNotNull { context.packageManager.getLaunchIntentForPackage(it) }
            DeviceOem.GENERIC -> emptyList()
        }

        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (tryStartActivity(context, intent)) {
                return true
            }
        }
        return openAppDetailsSettings(context)
    }

    fun openAppDetailsSettings(context: Context): Boolean {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return tryStartActivity(context, intent)
    }

    private fun tryStartActivity(context: Context, intent: Intent): Boolean {
        return try {
            val resolved = context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
            if (resolved != null) {
                context.startActivity(intent)
                true
            } else {
                false
            }
        } catch (_: Exception) {
            false
        }
    }
}
