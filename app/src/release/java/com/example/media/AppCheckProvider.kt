package com.example.media

import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory

private const val TAG = "AppCheckInit"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

/**
 * 3071 (release فقط): مزوّد reCAPTCHA وحده — بلا أي مزوّد تصحيحي.
 * 3070: غياب مفتاح الموقع أو فراغه فشل صريح يصل الواجهة حالةً
 * مفسَّرة عبر [configureAppCheck]، لا سجلاً فقط كما كان.
 */
internal fun installVariantAppCheckProvider(context: Context, @Suppress("UNUSED_PARAMETER") intent: Intent?) {
    val resId = context.resources.getIdentifier(
        RECAPTCHA_SITE_KEY_RES,
        "string",
        context.packageName
    )
    check(resId != 0) { "recaptcha_site_key string resource not found in package." }
    val siteKey = context.getString(resId)
    check(siteKey.isNotBlank()) { "recaptcha_site_key resource string is blank." }
    FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
        RecaptchaAppCheckProviderFactory.getInstance(siteKey)
    )
    Log.d(TAG, "RecaptchaAppCheckProviderFactory installed.")
}
