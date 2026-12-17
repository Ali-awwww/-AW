package com.example.util

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

class UpdateCheckerTest {

    @Test
    fun isNewerVersionReturnsTrueForPatchBump() {
        assertTrue(UpdateChecker.isNewerVersion("1.0.10", "1.0.9"))
    }

    @Test
    fun isNewerVersionReturnsFalseForEqualVersions() {
        assertFalse(UpdateChecker.isNewerVersion("1.0.8", "1.0.8"))
    }

    @Test
    fun isNewerVersionIgnoresLeadingV() {
        assertTrue(UpdateChecker.isNewerVersion("v1.0.9", "1.0.8"))
        assertFalse(UpdateChecker.isNewerVersion("v1.0.8", "1.0.8"))
    }

    @Test
    fun isNewerVersionComparesNumericallyNotLexically() {
        assertFalse(UpdateChecker.isNewerVersion("1.0.9", "1.0.10"))
        assertTrue(UpdateChecker.isNewerVersion("1.0.10", "1.0.9"))
    }

    @Test
    fun isNewerVersionReturnsTrueForMajorBump() {
        assertTrue(UpdateChecker.isNewerVersion("2.0.0", "1.9.9"))
    }

    @Test
    fun isNewerVersionHandlesShorterVersions() {
        assertTrue(UpdateChecker.isNewerVersion("1.1", "1.0.9"))
        assertFalse(UpdateChecker.isNewerVersion("1.0", "1.0.0"))
    }

    @Test
    fun isNewerVersionIgnoresNonNumericParts() {
        assertTrue(UpdateChecker.isNewerVersion("1.0.9-beta", "1.0.8"))
        assertEquals(listOf(1, 0), UpdateChecker.normalizeVersion("1.0.x"))
    }

    // --- الجولة 12 (P0-7): تحقق مضيف apkUrl والوسم ---

    @Test
    fun trustedApkUrlAcceptsOnlyThisRepoGitHubRelease() {
        assertTrue(
            UpdateChecker.isTrustedApkUrl(
                "https://github.com/Ali-awwww/-AW/releases/download/v1.0.44/app-release.apk"
            )
        )
        // مضيف آخر، أو مستودع آخر، أو مسار غير إصدار.
        assertFalse(
            UpdateChecker.isTrustedApkUrl(
                "https://example.com/Ali-awwww/-AW/releases/download/v1.0.44/app.apk"
            )
        )
        assertFalse(
            UpdateChecker.isTrustedApkUrl(
                "https://github.com/evil/-AW/releases/download/v1.0.44/app.apk"
            )
        )
        assertFalse(
            UpdateChecker.isTrustedApkUrl(
                "https://github.com/Ali-awwww/-AW/releases/download/v1.0.44/app.zip"
            )
        )
        assertFalse(
            UpdateChecker.isTrustedApkUrl(
                "https://github.com/Ali-awwww/-AW/raw/main/app.apk"
            )
        )
    }

    @Test
    fun trustedApkUrlRejectsDowngradeAndSpoofing() {
        // خفض https إلى http مرفوض.
        assertFalse(
            UpdateChecker.isTrustedApkUrl(
                "http://github.com/Ali-awwww/-AW/releases/download/v1.0.44/app.apk"
            )
        )
        // نطاق فرعي منتحل وuserinfo يخفي المضيف الحقيقي.
        assertFalse(
            UpdateChecker.isTrustedApkUrl(
                "https://github.com.evil.com/Ali-awwww/-AW/releases/download/v1.0.44/app.apk"
            )
        )
        assertFalse(
            UpdateChecker.isTrustedApkUrl(
                "https://github.com@evil.com/Ali-awwww/-AW/releases/download/v1.0.44/app.apk"
            )
        )
        assertFalse(UpdateChecker.isTrustedApkUrl("not a url"))
        assertFalse(UpdateChecker.isTrustedApkUrl(""))
    }

    @Test
    fun safeVersionTagRejectsTraversal() {
        assertTrue(UpdateChecker.isSafeVersionTag("v1.0.44"))
        assertTrue(UpdateChecker.isSafeVersionTag("1.0"))
        assertFalse(UpdateChecker.isSafeVersionTag("../../999"))
        assertFalse(UpdateChecker.isSafeVersionTag("v1.0.44/../../x"))
        assertFalse(UpdateChecker.isSafeVersionTag(""))
        assertFalse(UpdateChecker.isSafeVersionTag("vX"))
    }

    @Test
    fun redirectUrlMustStayHttpsOnGitHubHosts() {
        assertTrue(
            UpdateDownloader.isTrustedRedirectUrl(
                "https://release-assets.githubusercontent.com/github-production-release-asset/x?sig=1"
            )
        )
        assertTrue(UpdateDownloader.isTrustedRedirectUrl("https://github.com/x"))
        // خفض إلى http أو مضيف غريب = رفض.
        assertFalse(
            UpdateDownloader.isTrustedRedirectUrl(
                "http://release-assets.githubusercontent.com/x"
            )
        )
        assertFalse(UpdateDownloader.isTrustedRedirectUrl("https://evil.com/x"))
        assertFalse(
            UpdateDownloader.isTrustedRedirectUrl("https://github.com@evil.com/x")
        )
    }

    @Test
    fun sanitizeVersionForFileNameNeutralizesTraversal() {
        assertEquals(
            "1.0.44",
            UpdateDownloader.sanitizeVersionForFileName("1.0.44")
        )
        val cleaned = UpdateDownloader.sanitizeVersionForFileName("../../999")
        assertFalse(cleaned.contains("/"))
        assertFalse(cleaned.startsWith("."))
        assertEquals("update", UpdateDownloader.sanitizeVersionForFileName("..."))
        assertEquals("update", UpdateDownloader.sanitizeVersionForFileName(""))
    }

    @Test
    fun signaturesMatchRequiresEqualNonEmptySets() {
        assertTrue(UpdateDownloader.signaturesMatch(setOf("aa"), setOf("aa")))
        assertFalse(UpdateDownloader.signaturesMatch(setOf("aa"), setOf("bb")))
        assertFalse(UpdateDownloader.signaturesMatch(emptySet(), emptySet()))
        assertFalse(UpdateDownloader.signaturesMatch(setOf("aa"), emptySet()))
    }

    @Test
    fun firstNewsLineReturnsFirstNonEmptyLine() {
        assertEquals(
            "v1.0.8",
            UpdateChecker.firstNewsLine("v1.0.8\n\n- أول سطر\n- ثاني سطر")
        )
        assertEquals("", UpdateChecker.firstNewsLine(null))
        assertEquals("", UpdateChecker.firstNewsLine("  \n  "))
    }
}

// ---------------------------------------------------------------------------
// البند 88 (متابعة مراجع v1.0.4): اختبارات منطق التحديث الجديد في v1.0.4.
// تعمل تحت Robolectric لأن parseLatestUpdate يستخدم org.json (وهي stub
// في اختبارات JVM العادية)، ولأن validCachedUpdate وisDismissedToday
// يحتاجان SharedPreferences حقيقية.
// ---------------------------------------------------------------------------
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class UpdateCheckerRobolectricTest {

    private lateinit var app: Application

    @Before
    fun setup() {
        app = ApplicationProvider.getApplicationContext()
        // عزل كل اختبار: امسح تفضيلات فحص التحديث قبل كل اختبار.
        app.getSharedPreferences("app_update_check", Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    private fun updateJson(tag: String, apkUrl: String): String {
        return "{\"apps\":[{\"repo\":\"-AW\",\"tag\":\"$tag\",\"apkUrl\":\"$apkUrl\",\"body\":\"notes\"}]}"
    }

    // --- تعيين LatestCheckResult (parseLatestUpdate) ---

    @Test
    fun `parse returns Available for a newer tag`() {
        val result = UpdateChecker.parseLatestUpdate(
            updateJson("v9.9.9", "https://github.com/Ali-awwww/-AW/releases/download/v9.9.9/app.apk")
        )
        assertTrue(result is UpdateChecker.LatestCheckResult.Available)
        val update = (result as UpdateChecker.LatestCheckResult.Available).update
        assertEquals("9.9.9", update.version)
        assertEquals("v9.9.9", update.tag)
        assertEquals("https://github.com/Ali-awwww/-AW/releases/download/v9.9.9/app.apk", update.apkUrl)
    }

    @Test
    fun `parse returns UpToDate when the tag equals the current version`() {
        val result = UpdateChecker.parseLatestUpdate(
            updateJson("v${UpdateChecker.CURRENT_VERSION}", "https://github.com/Ali-awwww/-AW/releases/download/v${UpdateChecker.CURRENT_VERSION}/app.apk")
        )
        assertEquals(UpdateChecker.LatestCheckResult.UpToDate, result)
    }

    @Test
    fun `parse returns UpToDate when the tag is older than the current version`() {
        val result = UpdateChecker.parseLatestUpdate(
            updateJson("v1.0.0", "https://github.com/Ali-awwww/-AW/releases/download/v1.0.0/app.apk")
        )
        assertEquals(UpdateChecker.LatestCheckResult.UpToDate, result)
    }

    @Test
    fun `parse returns Unreachable for malformed json`() {
        assertEquals(
            UpdateChecker.LatestCheckResult.Unreachable,
            UpdateChecker.parseLatestUpdate("this is not json")
        )
        assertEquals(
            UpdateChecker.LatestCheckResult.Unreachable,
            UpdateChecker.parseLatestUpdate("")
        )
    }

    @Test
    fun `parse returns Unreachable when the app entry is missing`() {
        assertEquals(
            UpdateChecker.LatestCheckResult.Unreachable,
            UpdateChecker.parseLatestUpdate("{\"apps\":[{\"repo\":\"other\",\"tag\":\"v9.9.9\",\"apkUrl\":\"https://github.com/Ali-awwww/-AW/releases/download/v9.9.9/app.apk\"}]}")
        )
        assertEquals(
            UpdateChecker.LatestCheckResult.Unreachable,
            UpdateChecker.parseLatestUpdate("{\"apps\":[]}")
        )
        assertEquals(
            UpdateChecker.LatestCheckResult.Unreachable,
            UpdateChecker.parseLatestUpdate("{}")
        )
    }

    @Test
    fun `parse returns Unreachable when tag or apkUrl is blank`() {
        assertEquals(
            UpdateChecker.LatestCheckResult.Unreachable,
            UpdateChecker.parseLatestUpdate(updateJson("", "https://github.com/Ali-awwww/-AW/releases/download/v9.9.9/app.apk"))
        )
        assertEquals(
            UpdateChecker.LatestCheckResult.Unreachable,
            UpdateChecker.parseLatestUpdate(updateJson("v9.9.9", ""))
        )
    }

    @Test
    fun `parse never returns false UpToDate for an unparseable reply`() {
        // الرد غير الصالح يجب أن يكون Unreachable لا UpToDate، حتى لا يدّعي
        // الفحص اليدوي دون إنترنت أن «إصدارك هو الأحدث».
        val result = UpdateChecker.parseLatestUpdate("{\"apps\":null}")
        assertEquals(UpdateChecker.LatestCheckResult.Unreachable, result)
    }

    @Test
    fun `parse rejects apkUrl outside GitHub releases`() {
        // الجولة 12 (P0-7): رد معرض مخترق/مبدَّل لا يعرض
        // تحديثاً من مضيف غريب أو عبر http.
        assertEquals(
            UpdateChecker.LatestCheckResult.Unreachable,
            UpdateChecker.parseLatestUpdate(
                updateJson("v9.9.9", "https://evil.example.com/app.apk")
            )
        )
        assertEquals(
            UpdateChecker.LatestCheckResult.Unreachable,
            UpdateChecker.parseLatestUpdate(
                updateJson(
                    "v9.9.9",
                    "http://github.com/Ali-awwww/-AW/releases/download/v9.9.9/app.apk"
                )
            )
        )
    }

    @Test
    fun `parse rejects traversal tag`() {
        assertEquals(
            UpdateChecker.LatestCheckResult.Unreachable,
            UpdateChecker.parseLatestUpdate(
                updateJson(
                    "../../999",
                    "https://github.com/Ali-awwww/-AW/releases/download/v9.9.9/app.apk"
                )
            )
        )
    }

    // --- validCachedUpdate: المخزّن القديم يُمسح ولا تعود بطاقته ---

    @Test
    fun `validCachedUpdate clears cached update with untrusted apkUrl`() {
        UpdateChecker.saveCachedUpdate(
            app,
            UpdateChecker.UpdateInfo("9.9.9", "v9.9.9", "https://evil.example.com/app.apk", "notes")
        )
        assertNull(UpdateChecker.validCachedUpdate(app))
        assertNull(UpdateChecker.getCachedUpdate(app))
    }

    @Test
    fun `validCachedUpdate returns a cached update newer than current`() {
        UpdateChecker.saveCachedUpdate(
            app,
            UpdateChecker.UpdateInfo("9.9.9", "v9.9.9", "https://github.com/Ali-awwww/-AW/releases/download/v9.9.9/app.apk", "notes")
        )
        val cached = UpdateChecker.validCachedUpdate(app)
        assertNotNull(cached)
        assertEquals("9.9.9", cached!!.version)
        // وبقاؤه مخزّناً: لم يُمسح لأنه ما يزال أحدث.
        assertNotNull(UpdateChecker.getCachedUpdate(app))
    }

    @Test
    fun `validCachedUpdate clears a cached update equal to the installed version`() {
        // يحاكي تثبيت التحديث ثم إعادة الفتح في اليوم نفسه: المخزّن صار
        // قديماً فيُمسح حتى لا تعود بطاقة التحديث.
        UpdateChecker.saveCachedUpdate(
            app,
            UpdateChecker.UpdateInfo(
                UpdateChecker.CURRENT_VERSION,
                "v${UpdateChecker.CURRENT_VERSION}",
                "https://github.com/Ali-awwww/-AW/releases/download/v9.9.9/app.apk",
                "notes"
            )
        )
        assertNull(UpdateChecker.validCachedUpdate(app))
        assertNull(UpdateChecker.getCachedUpdate(app))
    }

    @Test
    fun `validCachedUpdate clears a cached update older than the installed version`() {
        UpdateChecker.saveCachedUpdate(
            app,
            UpdateChecker.UpdateInfo("1.0.0", "v1.0.0", "https://github.com/Ali-awwww/-AW/releases/download/v9.9.9/app.apk", "notes")
        )
        assertNull(UpdateChecker.validCachedUpdate(app))
        assertNull(UpdateChecker.getCachedUpdate(app))
    }

    // الجولة 34 (حزمة ج): وسم الرابط مربوط بوسم الرد/المخزّن.
    @Test
    fun `parse rejects apkUrl whose tag differs from reply tag`() {
        assertEquals(
            UpdateChecker.LatestCheckResult.Unreachable,
            UpdateChecker.parseLatestUpdate(
                updateJson(
                    "v9.9.9",
                    "https://github.com/Ali-awwww/-AW/releases/download/v9.9.8/app.apk"
                )
            )
        )
    }

    @Test
    fun `validCachedUpdate clears cached update with mismatched apk tag`() {
        UpdateChecker.saveCachedUpdate(
            app,
            UpdateChecker.UpdateInfo(
                "9.9.9", "v9.9.9",
                "https://github.com/Ali-awwww/-AW/releases/download/v9.9.8/app.apk",
                "notes"
            )
        )
        assertNull(UpdateChecker.validCachedUpdate(app))
        assertNull(UpdateChecker.getCachedUpdate(app))
    }

    @Test
    fun `validCachedUpdate returns null when nothing is cached`() {
        assertNull(UpdateChecker.validCachedUpdate(app))
    }

    // --- isDismissedToday: بوابة الإخفاء «لا تذكرني اليوم» ---

    @Test
    fun `dismissed update is hidden only today and only for that version`() {
        val version = UpdateChecker.CURRENT_VERSION
        assertFalse(UpdateChecker.isDismissedToday(app, version))

        UpdateChecker.dismissUpdateForToday(app, version)
        assertTrue(UpdateChecker.isDismissedToday(app, version))

        // إصدار آخر لا يُخفى بإخفاء هذا الإصدار.
        assertFalse(UpdateChecker.isDismissedToday(app, "9.9.9"))
    }
}
