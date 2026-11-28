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
        versionCode = 6
        versionName = "0.4.0"
    }

    // A fixed signing key (GitHub secrets LITE_KEYSTORE_B64 / LITE_KEYSTORE_PASSWORD, decoded by the workflow), so
    // every new APK installs over the previous one and keeps the pairing. Without it each CI run would sign with a
    // fresh debug key and Android would refuse the update.
    val liteKeystore = System.getenv("LITE_KEYSTORE")
    signingConfigs {
        create("lite") {
            if (liteKeystore != null) {
                storeFile = file(liteKeystore)
                storeType = "PKCS12"
                storePassword = System.getenv("LITE_KEYSTORE_PASSWORD")
                keyAlias = "lite"
                keyPassword = System.getenv("LITE_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            if (liteKeystore != null) signingConfig = signingConfigs.getByName("lite")
        }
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

dependencies {
    // QR decoding for the in-app pairing scanner. 3.3.x: later versions use Java 8 APIs missing before Android 7.
    implementation("com.google.zxing:core:3.3.3")
}
