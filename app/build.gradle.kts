import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// ── Secret injection ────────────────────────────────────────────────────────
// API keys are injected at build time from local.properties (git-ignored) or,
// as a fallback, from environment variables. No secret is hard-coded in the
// repository. See local.properties.example for the list of required keys.
val secretsProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun secret(key: String): String =
    secretsProps.getProperty(key) ?: System.getenv(key) ?: ""

android {
    namespace = "com.example.pet_android"
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.example.pet_android"
        minSdk = 31
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // JPush configuration (AppKey injected from local.properties / env)
        manifestPlaceholders["JPUSH_PKGNAME"] = applicationId!!
        manifestPlaceholders["JPUSH_APPKEY"] = secret("JPUSH_APPKEY")
        manifestPlaceholders["JPUSH_CHANNEL"] = "default"

        // Injected API keys (from local.properties / env, never committed).
        // Accessed in code via BuildConfig.<NAME>.
        buildConfigField("String", "DASHSCOPE_API_KEY", "\"${secret("DASHSCOPE_API_KEY")}\"")
        buildConfigField("String", "BAIDU_API_KEY", "\"${secret("BAIDU_API_KEY")}\"")
        buildConfigField("String", "BAIDU_SECRET_KEY", "\"${secret("BAIDU_SECRET_KEY")}\"")

        // Ship only 64-bit ARM native libraries.
        // minSdk=31 (Android 12) guarantees every real user device supports
        // arm64-v8a, so dropping armeabi-v7a / x86 / x86_64 shrinks the APK
        // by ~15-25 MB (mainly JPush/JCore .so files) without any
        // compatibility loss. We debug on real devices only, so applying
        // this in defaultConfig (covering both debug and release) is fine —
        // x86_64 emulators are intentionally not supported.
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    // Prevent AAPT from compressing Live2D binary assets
    androidResources {
        noCompress += listOf("moc", "mtn", "exp", "physics")
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    // Extended Material icon set (Alarm, CloudUpload, Forum, History, Image,
    // Mic, PhotoLibrary, Psychology, ErrorOutline, etc.). The core icon
    // module only ships a tiny default set, so anything beyond the basics
    // requires this companion artifact. Version is governed by the Compose
    // BOM declared above.
    implementation(libs.androidx.compose.material.icons.extended)

    // WebSocket
    implementation(libs.okhttp)

    // Navigation
    implementation(libs.androidx.navigation.compose)

    // DataStore Preferences
    implementation(libs.androidx.datastore.preferences)

    // ViewModel Compose
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    // JSON parsing
    implementation(libs.gson)

    // Image loading
    implementation(libs.coil.compose)

    // WebView asset loader
    implementation(libs.androidx.webkit)

    // Room (chat history persistence)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    // JPush (push notification)
    implementation(libs.jpush)
    implementation(libs.jcore)

    // Glance (Compose-based App Widget)
    implementation(libs.glance.appwidget)
    implementation(libs.glance.material3)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
