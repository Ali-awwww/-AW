import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.android)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
  alias(libs.plugins.google.services)
}

android {
  namespace = "com.example"
  compileSdk = 35

  defaultConfig {
    applicationId = "com.aistudio.awplayer.kxmpzq"
    minSdk = 24
    targetSdk = 35
    versionCode = 83
    versionName = "1.0.83"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

    // الجولة 13 (حزمة A) — بصمة صوت المتحدث: مكتبتا
    // sherpa-onnx/ONNX Runtime الأصليتان لمعماريتين فقط
    // (arm64-v8a + armeabi-v7a) في jniLibs؛ جهاز بمعمارية
    // أخرى يبقى على الفرز النصي بصدق معروض لا انهيار.
    // قياس خطوة 0: .so مضغوطة ≈10.7MB (arm64) + 9.8MB
    // (v7a) ونموذج CAM++ fp16 مضغوط ≈12.9MB.
    ndk {
      abiFilters += listOf("arm64-v8a", "armeabi-v7a")
    }
  }

  packaging {
    jniLibs {
      // ضغط .so داخل APK واستخراجها عند التثبيت: بلا هذا
      // تُخزَّن غير مضغوطة (49.6MB خاماً للمعماريتين)
      // فيتجاوز APK سقف 55MB المقاس في خطوة 0.
      useLegacyPackaging = true
    }
  }

  // Do not remove or modify these signingConfigs. They are necessary for building, installing,
  // and updating Android apps in AI Studio.
  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = "upload"
      keyPassword = System.getenv("KEY_PASSWORD")
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("debugConfig")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  kotlinOptions {
    jvmTarget = "11"
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }

// اختبارات الوحدة تتعامل مع أسماء ملفات عربية حقيقية
// (درس.mp3 في سلة المنظّم): بلا UTF-8 صريح يفسدها
// ترميز JVM الافتراضي في بيئات بلا locale (POSIX)
// فيفشل الاختبار لسبب بيئة لا لسبب منطق. أندرويد
// نفسه UTF-8 دائماً.
tasks.withType<Test>().configureEach {
  jvmArgs("-Dfile.encoding=UTF-8")
  environment("LANG", "C.UTF-8")
  environment("LC_ALL", "C.UTF-8")
}
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

// v1.0.8 (item 139): Room schema export location — with exportSchema=true in
// LibraryDatabase, KSP writes the v1 schema JSON to app/schemas/ on every
// build; commit it so every future schema change ships with a Migration.
ksp {
  arg("room.schemaLocation", "$projectDir/schemas")
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files
// to match the convention used in Web projects.
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
}

// 3070: غياب google-services.json فشل بناء صريح — لا تحذير يمرّ بإصدار بلا Firebase.
googleServices { missingGoogleServicesStrategy = MissingGoogleServicesStrategy.ERROR }

// Some unused dependencies are commented out below instead of being removed.
// This makes it easy to add them back in the future if needed.
dependencies {
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.work.runtime.ktx)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.coil.compose)
  implementation(libs.androidx.media3.exoplayer)
  implementation(libs.androidx.media3.ui)
  implementation(libs.androidx.media3.session)
  implementation(platform(libs.firebase.bom))
  implementation(libs.firebase.ai)
  // App Check: الأساس لكل النسخ (تجديد التوكن قسرياً من main)،
  // وPlay Integrity لrelease وحده، والتصحيحي لdebug وحده (3071).
  // reCAPTCHA أُزيل: كان إرث AI Studio ورفض Firebase AI Logic
  // توكناته بـ«token is invalid» على الجهاز الحقيقي.
  implementation(libs.firebase.appcheck)
  releaseImplementation(libs.firebase.appcheck.playintegrity)
  debugImplementation(libs.firebase.appcheck.debug)

  // Uncomment ALL THREE of the following dependencies together to use Google
  // Sign-In via Credential Manager:
  // implementation(libs.androidx.credentials)
  // implementation(libs.androidx.credentials.play.services)
  // implementation(libs.googleid)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.kotlinx.serialization.json)
  implementation(libs.okhttp)
  // implementation(libs.play.services.location)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  // إصلاح hotfix3 (CI run #78): اختبارات التحليل المتحمّل في
  // MediaStoreScannerTest تستدعي org.json مباشرة، وandroid.jar
  // في اختبارات الوحدة العادية لا يحمل إلا جذاذات (stub) ترمي
  // RuntimeException — فيفشل التحليل كله بصمت (قائمة فارغة) رغم
  // صحة منطق الإنتاج (يعمل على الجهاز وتحت Robolectric حيث
  // org.json حقيقي). هذا الاعتماد للاختبار فقط، ولا يمسّ الإنتاج.
  testImplementation("org.json:json:20240303")
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  "ksp"(libs.androidx.room.compiler)
}
