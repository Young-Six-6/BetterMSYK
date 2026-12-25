plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.youngsix6.bettermsyk"
    compileSdk {
        version = release(36)
    }

    defaultConfig {
        applicationId = "com.youngsix6.bettermsyk"
        minSdk = 31
        targetSdk = 36
        versionCode = 2
        versionName = "1.2.1"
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
}

dependencies {
    // Xposed API — compileOnly，不打包进 APK，由 LSPosed 框架在运行时提供
    compileOnly("de.robv.android.xposed:api:82")
    implementation("androidx.webkit:webkit:1.18.0")
}
