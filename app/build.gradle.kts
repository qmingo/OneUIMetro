plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.oneui.metro"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.oneui.metro"
        minSdk = 31
        targetSdk = 35
        versionCode = 3
        versionName = "1.1.0"
    }

    signingConfigs {
        create("release") {
            storeFile = file("../keystore/oneui_metro_release.jks")
            storePassword = System.getenv("METRO_STORE_PASS") ?: "oneuimetro2026"
            keyAlias = System.getenv("METRO_KEY_ALIAS") ?: "oneui_metro"
            keyPassword = System.getenv("METRO_KEY_PASS") ?: "oneuimetro2026"
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    compileOnly("de.robv.android.xposed:api:82")
}
