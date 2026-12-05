plugins {
    id("com.android.application")
}

android {
    namespace = "com.doubao.subsysfix"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.doubao.subsysfix"
        minSdk = 26
        targetSdk = 34
        versionCode = 2
        versionName = "1.1"
    }

    signingConfigs {
        // 仅当 CI 传入了 keystore 环境变量时才启用正式签名；
        // 否则 release 不带签名，日常直接用 assembleDebug（debug key 已可被 LSPosed 正常加载）。
        create("ci") {
            val ksPath = System.getenv("KEYSTORE_FILE")
            if (!ksPath.isNullOrBlank() && file(ksPath).exists()) {
                storeFile = file(ksPath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfig = signingConfigs.getByName("ci")
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    // 只编译期需要，运行时由 LSPosed 提供，绝不能打进 APK
    compileOnly("de.robv.android.xposed:api:82")
}
