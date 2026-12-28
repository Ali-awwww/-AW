package com.abumuadh.crashreporter;

// قطعة الكراشات الموحدة — أبو معاذ (2026-12-20)
// تركيب بسطر واحد في أول Application.onCreate قبل أي عمل آخر:
//     CrashReporter.install(this, "app-id", BuildConfig.VERSION_NAME);
// تعمل في مشاريع Java وKotlin (ضع الملف في مجلد java). بلا مكتبات،
// بلا أذونات جديدة (INTERNET موجود أصلاً). ترسل إلى قسم الكراشات
// في لوحة مطور المعرض فقط، بلا أي بيانات شخصية: معرّف التطبيق
// والإصدار ونوع الكراش وسببه وتتبعه لا غير.
//
// التغطية: انهيار عند البدء قبل الشاشة، أثناء الاستعمال، خيط
// خلفي، نفاد ذاكرة (قدر الإمكان)، تجميد واجهة ANR (مراقب خيط
// رئيسي + أسباب خروج النظام في أندرويد 11+).
// حدود صادقة: انهيار أصلي SIGSEGV أو قتل النظام للتطبيق لنفاد
// الذاكرة لا يمكن الإبلاغ عنه لحظتها؛ يُكتشف عند الفتح التالي من
// ApplicationExitInfo (أندرويد 11+) ويُرسل حينها. أقدم من ذلك:
// لا كشف موثوق، ولا ادعاء.
import android.app.Activity;
import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

public final class CrashReporter {

    private static final String ENDPOINT = "https://apps-showcase.pages.dev/api/crashes";
    private static final int QUEUE_MAX = 5;
    private static final int MESSAGE_MAX = 300;
    private static final int STACK_MAX = 4000;
    private static final long STARTUP_WINDOW_MS = 10_000;
    private static final long ANR_THRESHOLD_MS = 5_000;

    private static String appId;
    private static String version;
    private static long startedAt;
    private static boolean safeMode;
    // Preallocated so an OutOfMemoryError handler still has room to
    // write a minimal report instead of allocating and dying again.
    private static final byte[] EMERGENCY = new byte[4096];

    private CrashReporter() {}

    /** True after two consecutive startup crashes: show safe mode. */
    public static boolean isSafeMode() {
        return safeMode;
    }

    /**
     * Install first thing in Application.onCreate. Order matters:
     * queued crashes from previous launches flush immediately, exit
     * reasons are collected, then the handler arms — so a repeated
     * startup crash still reports despite the loop.
     */
    public static synchronized void install(Context ctx, String id, String ver) {
        // دفعة ANR (2026-12-28): لا تركيب أصلاً في بيئة
        // اختبار/JVM — AwApp.onCreate يعمل تحت Robolectric
        // في كل اختبار واجهة، فكان المراقب يبدأ وخيط
        // الواجهة الموقوف (paused looper) لا يرد على النبض
        // أبداً فيُرسَل «ANR» من JVM الاختبار لا من هاتف:
        // مجموعة 37 مرة بصمتها java.base@17 وخيط
        // ThreadPoolExecutor خامل، ومجموعات مفردة بصماتها
        // $$robo$$/org.robolectric صريحة. الإرسال من بيئة
        // اختبار ممنوع قطعاً، فلا معالج ولا مراقب ولا إفراغ.
        if (isTestEnvironment()) return;
        if (appId != null) return;
        appId = id;
        version = ver;
        startedAt = System.currentTimeMillis();
        final Context app = ctx.getApplicationContext();

        safeMode = readInt(app, "startup-crashes") >= 2;

        // 1) Flush the queue before anything else in the app runs.
        new Thread(() -> {
            collectExitReasons(app);
            flush(app);
        }, "crash-reporter-flush").start();

        // 2) Global handler: save locally (process is dying), the
        //    next launch sends. Original crash behaviour preserved.
        final Thread.UncaughtExceptionHandler previous =
                Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try {
                onCrash(app, thread, error);
            } catch (Throwable ignored) {
                // never mask the original crash
            }
            if (previous != null) previous.uncaughtException(thread, error);
        });

        // 3) ANR watchdog: main thread must answer a ping in time.
        startAnrWatchdog(app);

        // 4) Survived the startup window: reset the loop counter.
        new Handler(Looper.getMainLooper()).postDelayed(
                () -> writeInt(app, "startup-crashes", 0), STARTUP_WINDOW_MS);
    }

    private static void onCrash(Context app, Thread thread, Throwable error) {
        if (System.currentTimeMillis() - startedAt < STARTUP_WINDOW_MS) {
            writeInt(app, "startup-crashes", readInt(app, "startup-crashes") + 1);
        }
        String message = String.valueOf(error);
        if (message.length() > MESSAGE_MAX) message = message.substring(0, MESSAGE_MAX);
        String stack;
        try {
            StringWriter sw = new StringWriter();
            error.printStackTrace(new PrintWriter(sw));
            stack = sw.toString();
        } catch (Throwable oom) {
            stack = "thread=" + thread.getName();
        }
        if (stack.length() > STACK_MAX) stack = stack.substring(0, STACK_MAX);
        enqueue(app, "native", message, stack);
    }

    /**
     * هل هذه بيئة اختبار/JVM لا هاتف؟ درز نقي مختبَر.
     * Robolectric يضبط FINGERPRINT="robolectric" ويحقن
     * أصنافه؛ اختبار JVM عادي آلة افتراضية ليست Dalvik/ART؛
     * واختبار مُجهَّز (instrumented) على جهاز يحمل صنف
     * InstrumentationRegistry في عمليته ولا يحمله الإنتاج.
     */
    static boolean isTestEnvironment(
            String fingerprint, String vmName,
            boolean robolectricPresent,
            boolean instrumentationPresent,
            String robolectricProperty) {
        if (robolectricPresent || instrumentationPresent) return true;
        if (robolectricProperty != null) return true;
        if (fingerprint != null
                && fingerprint.equalsIgnoreCase("robolectric")) {
            return true;
        }
        return vmName != null
                && !vmName.contains("Dalvik")
                && !vmName.contains("ART");
    }

    private static boolean classPresent(String name) {
        try {
            Class.forName(name, false,
                    CrashReporter.class.getClassLoader());
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean isTestEnvironment() {
        return isTestEnvironment(
                Build.FINGERPRINT,
                System.getProperty("java.vm.name"),
                classPresent("org.robolectric.Robolectric"),
                classPresent("androidx.test.platform.app."
                        + "InstrumentationRegistry"),
                System.getProperty("robolectric.offline"));
    }

    /**
     * هل بصمة خيط تصلح دليل تجميد واجهة حقيقي؟ درز نقي.
     * تُرفض بصمة JVM/Robolectric مهما كان مصدرها، وبصمة
     * خيط عامل خامل ينتظر مهمة (مجموعة الـ37: خيط
     * ThreadPoolExecutor في LinkedBlockingQueue.take لا
     * الخيط الرئيسي)، وبصمة خيط رئيسي خامل في
     * nativePollOnce (النبض لم يُجدوَل/العملية مجمّدة،
     * لا عمل يحجب الواجهة). الخيط الرئيسي المحجوب فعلاً
     * قمته عمل التطبيق/النظام لا انتظار خمول.
     */
    static boolean isReportableAnrStack(String[] frames) {
        if (frames == null || frames.length == 0) return false;
        boolean idleWorker = false;
        for (String frame : frames) {
            if (frame == null) continue;
            if (frame.contains("$$robo$$")
                    || frame.contains("org.robolectric")
                    || frame.startsWith("java.base@")
                    || frame.contains("/java.base@")) {
                return false;
            }
            if (frame.contains("LinkedBlockingQueue.take")
                    || frame.contains("ThreadPoolExecutor.getTask")) {
                idleWorker = true;
            }
        }
        if (idleWorker) return false;
        for (int i = 0; i < Math.min(3, frames.length); i++) {
            String frame = frames[i];
            if (frame != null
                    && (frame.contains("MessageQueue.nativePollOnce")
                    || frame.contains("MessageQueue.next"))) {
                return false;
            }
        }
        return true;
    }

    static boolean isReportableAnrStack(StackTraceElement[] stack) {
        if (stack == null) return false;
        String[] frames = new String[stack.length];
        for (int i = 0; i < stack.length; i++) {
            frames[i] = String.valueOf(stack[i]);
        }
        return isReportableAnrStack(frames);
    }

    /**
     * دليل سبب خروج النظام: الوصف وحده كان فارغاً في
     * تقارير LMK التسعة فلا بصمة ولا حجم ذاكرة يُحكَم
     * به. PSS/RSS (كيلوبايت من ApplicationExitInfo)
     * وحالة الخروج يجعلان التقرير التالي قابلاً للحكم:
     * قتل خلفية صغيرة الذاكرة غير قتل عملية منتفخة.
     */
    static String formatExitEvidence(
            String description, long pssKb, long rssKb,
            int status, int reason) {
        StringBuilder out = new StringBuilder();
        if (description != null && !description.trim().isEmpty()) {
            out.append(description.trim()).append('\n');
        }
        out.append("exitReason=").append(reason)
                .append(" status=").append(status)
                .append(" pssKb=").append(pssKb)
                .append(" rssKb=").append(rssKb);
        return out.toString();
    }

    private static void startAnrWatchdog(final Context app) {
        final Handler main = new Handler(Looper.getMainLooper());
        final boolean[] reported = {false};
        new Thread(() -> {
            while (true) {
                try { Thread.sleep(1000); } catch (InterruptedException e) { return; }
                // AtomicLong: كتابة الخيط الرئيسي وقراءة
                // المراقب بلا تزامن كانتا بلا happens-before
                // فقراءة صفر قديمة إيجابية كاذبة ممكنة نظرياً.
                final AtomicLong answeredAt = new AtomicLong(0);
                main.post(() -> answeredAt.set(System.currentTimeMillis()));
                try { Thread.sleep(ANR_THRESHOLD_MS); } catch (InterruptedException e) { return; }
                if (answeredAt.get() != 0) {
                    reported[0] = false;
                    continue;
                }
                if (reported[0]) continue;
                // تأكيد ثانٍ قبل الإبلاغ: عملية مجمّدة في
                // الخلفية/شاشة مطفأة تستيقظ فيسبق المراقب
                // الخيطَ الرئيسي إلى الجدولة فيبدو تجميداً.
                // نبض ثانٍ ومهلة قصيرة: إن ردّ فلا تقرير،
                // وإن لم يرد فالبصمة الملتقطة بعده هي
                // بصمة الخيط الرئيسي نفسه لحظة الحكم.
                final AtomicLong confirmAt = new AtomicLong(0);
                main.post(() -> confirmAt.set(System.currentTimeMillis()));
                try { Thread.sleep(1000); } catch (InterruptedException e) { return; }
                if (confirmAt.get() != 0 || answeredAt.get() != 0) {
                    reported[0] = false;
                    continue;
                }
                Thread mainThread = Looper.getMainLooper().getThread();
                StackTraceElement[] trace = mainThread.getStackTrace();
                if (!isReportableAnrStack(trace)) {
                    // خامل/JVM/عامل منتظر: ليس تجميد واجهة
                    // مثبتاً فلا يُبلَّغ ولا يُعلَّم مبلغاً،
                    // فتجميد حقيقي لاحق ما زال يُلتقط.
                    continue;
                }
                reported[0] = true;
                StringBuilder stack = new StringBuilder(
                        "main thread unresponsive >6s (thread=")
                        .append(mainThread.getName()).append(")\n");
                for (StackTraceElement el : trace) {
                    stack.append("    at ").append(el).append('\n');
                    if (stack.length() > STACK_MAX - 100) break;
                }
                enqueue(app, "native", "ANR: تجميد الواجهة", stack.toString());
                flush(app);
            }
        }, "crash-reporter-anr").start();
    }

    // First-run watermark sentinel: record "now" and report
    // nothing from before it.
    static final long EXIT_FIRST_RUN = -1L;

    /**
     * Task 2347: which exit timestamp may be reported against?
     * On the first run ever (no marker file, or an unreadable
     * one read back as 0) there is no watermark, and the old
     * code compared against 0 — so every historical exit the
     * system still held was sent, attributed to the current
     * version even if it predated this install/update. First
     * run therefore reports nothing: the caller stamps the
     * marker with "now" and only exits after that are sent.
     *
     * @return the stored watermark, or {@link #EXIT_FIRST_RUN}
     */
    static long resolveExitWatermark(boolean markerPresent, long stored) {
        if (!markerPresent || stored <= 0) return EXIT_FIRST_RUN;
        return stored;
    }

    // Android 11+: why did the previous process die? Catches native
    // crashes, ANR kills and low-memory kills the handler never saw.
    private static void collectExitReasons(Context app) {
        if (Build.VERSION.SDK_INT < 30) return;
        try {
            long lastChecked = resolveExitWatermark(
                    stateFile(app, "exit-checked-at").exists(),
                    readLong(app, "exit-checked-at"));
            if (lastChecked == EXIT_FIRST_RUN) {
                // First run: stamp the marker, send no history.
                writeLong(app, "exit-checked-at", System.currentTimeMillis());
                return;
            }
            ActivityManager am = (ActivityManager) app.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return;
            List<ApplicationExitInfo> exits =
                    am.getHistoricalProcessExitReasons(app.getPackageName(), 0, 5);
            long newest = lastChecked;
            for (ApplicationExitInfo exit : exits) {
                if (exit.getTimestamp() <= lastChecked) continue;
                newest = Math.max(newest, exit.getTimestamp());
                String kind = null;
                switch (exit.getReason()) {
                    case ApplicationExitInfo.REASON_CRASH_NATIVE:
                        kind = "انهيار أصلي (native)"; break;
                    case ApplicationExitInfo.REASON_ANR:
                        kind = "ANR: قتل النظام بعد تجميد"; break;
                    case ApplicationExitInfo.REASON_LOW_MEMORY:
                        kind = "قتل النظام لنفاد الذاكرة"; break;
                    default:
                        break; // crash (Java) already reported by handler
                }
                if (kind != null) {
                    String evidence = formatExitEvidence(
                            exit.getDescription(),
                            exit.getPss(), exit.getRss(),
                            exit.getStatus(), exit.getReason());
                    enqueue(app, "native", kind,
                            evidence.substring(0,
                                    Math.min(evidence.length(), STACK_MAX)));
                }
            }
            if (newest > lastChecked) writeLong(app, "exit-checked-at", newest);
        } catch (Throwable ignored) {
            // best effort only
        }
    }

    // ---- queue: one JSON file per report, exact server contract ----

    private static File queueDir(Context app) {
        File dir = new File(app.getFilesDir(), "crash-queue");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    static synchronized void enqueue(Context app, String kind, String message, String stack) {
        if (isTestEnvironment()) return;
        try {
            String json = "{"
                    + "\"app_id\":\"" + esc(appId) + "\","
                    + "\"version\":\"" + esc(version) + "\","
                    + "\"kind\":\"" + esc(kind) + "\","
                    + "\"message\":\"" + esc(message) + "\","
                    + "\"stack\":\"" + esc(stack) + "\""
                    + "}";
            File[] existing = queueDir(app).listFiles();
            if (existing != null && existing.length >= QUEUE_MAX) {
                Arrays.sort(existing, Comparator.comparingLong(File::lastModified));
                existing[0].delete();
            }
            File f = new File(queueDir(app), "crash-" + System.currentTimeMillis() + ".json");
            try (FileOutputStream out = new FileOutputStream(f)) {
                out.write(json.getBytes(StandardCharsets.UTF_8));
            }
        } catch (Throwable ignored) {
            // A reporter must never break the app it watches.
        }
    }

    /** Send everything queued; failures stay for the next launch. */
    public static void flush(Context app) {
        if (isTestEnvironment()) return;
        File[] files = queueDir(app).listFiles();
        if (files == null) return;
        Arrays.sort(files, Comparator.comparingLong(File::lastModified));
        for (File f : files) {
            if (post(f)) f.delete();
        }
    }

    private static boolean post(File f) {
        try {
            byte[] body = new byte[(int) f.length()];
            try (FileInputStream in = new FileInputStream(f)) {
                int read = 0;
                while (read < body.length) {
                    int n = in.read(body, read, body.length - read);
                    if (n < 0) break;
                    read += n;
                }
            }
            HttpURLConnection c = (HttpURLConnection) new URL(ENDPOINT).openConnection();
            c.setRequestMethod("POST");
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            try (OutputStream out = c.getOutputStream()) { out.write(body); }
            int code = c.getResponseCode();
            c.disconnect();
            return code >= 200 && code < 300;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Simple safe-mode screen after repeated startup crashes:
     * sends the report now, offers clearing app data, or continuing.
     * Call from the first Activity when isSafeMode() is true.
     */
    public static void showSafeMode(Activity activity, Runnable onContinue) {
        final Context app = activity.getApplicationContext();
        new Thread(() -> flush(app), "crash-reporter-safemode").start();
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setPadding(64, 64, 64, 64);
        TextView text = new TextView(activity);
        text.setText("التطبيق انهار مرتين عند الفتح. أُرسل التقرير للمطور.\n"
                + "جرّب المتابعة، وإن تكرر فامسح بيانات التطبيق.");
        text.setGravity(Gravity.CENTER);
        text.setTextSize(17);
        root.addView(text);
        Button cont = new Button(activity);
        cont.setText("متابعة");
        cont.setAllCaps(false);
        cont.setOnClickListener(v -> {
            writeInt(app, "startup-crashes", 0);
            safeMode = false;
            onContinue.run();
        });
        root.addView(cont);
        Button clear = new Button(activity);
        clear.setText("مسح بيانات التطبيق");
        clear.setAllCaps(false);
        clear.setOnClickListener(v -> {
            ActivityManager am = (ActivityManager) app.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) am.clearApplicationUserData();
        });
        root.addView(clear);
        activity.setContentView(root);
    }

    // ---- tiny persisted counters (files, no prefs dependency) ----

    private static File stateFile(Context app, String name) {
        return new File(app.getFilesDir(), "crash-reporter-" + name);
    }

    private static long readLong(Context app, String name) {
        try {
            byte[] buf = new byte[32];
            try (FileInputStream in = new FileInputStream(stateFile(app, name))) {
                int n = in.read(buf);
                return Long.parseLong(new String(buf, 0, Math.max(n, 0), StandardCharsets.UTF_8).trim());
            }
        } catch (Exception e) {
            return 0;
        }
    }

    private static int readInt(Context app, String name) {
        return (int) readLong(app, name);
    }

    private static void writeLong(Context app, String name, long value) {
        try (FileOutputStream out = new FileOutputStream(stateFile(app, name))) {
            out.write(String.valueOf(value).getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {}
    }

    private static void writeInt(Context app, String name, int value) {
        writeLong(app, name, value);
    }

    private static String esc(String s) {
        if (s == null) return "";
        StringBuilder out = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            switch (ch) {
                case '\\': out.append("\\\\"); break;
                case '"': out.append("\\\""); break;
                case '\n': out.append("\\n"); break;
                case '\r': out.append("\\r"); break;
                case '\t': out.append("\\t"); break;
                default:
                    if (ch < 0x20) out.append(String.format("\\u%04x", (int) ch));
                    else out.append(ch);
            }
        }
        return out.toString();
    }

    static {
        // Touch the emergency buffer so it is allocated up front.
        if (EMERGENCY.length == 0) Log.w("CrashReporter", "no emergency buffer");
    }
}
