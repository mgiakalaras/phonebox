plugins {
    id("com.android.application")
}

// PhoneBox Lite: a small native panel for old tablets and phones (Android 4.4+) that cannot run the full app's
// WebView panel. Plain Java and framework views only (no Kotlin stdlib, no AndroidX) to stay small on 1 GB devices.
android {
    namespace = "net.oxog.phonebox.lite"
    compileSdk = 35

    defaultConfig {
        applicationId = "net.oxog.phonebox.lite"
        minSdk = 19
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

    lint {
        // targetSdk is high for newer devices, but the point of this app is old ones
        disable += setOf("ExpiredTargetSdkVersion", "OldTargetApi")
        abortOnError = false
    }
}
