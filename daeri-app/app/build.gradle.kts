plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.daeri.navi"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.daeri.navi"
        minSdk = 26
        targetSdk = 34
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "115").toInt()
        versionName = "1.15." + (System.getenv("GITHUB_RUN_NUMBER") ?: "0")
    }

    // 항상 같은 키로 서명해야 새 버전을 덮어서 설치할 수 있다
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    testOptions { unitTests { isIncludeAndroidResources = true } }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    // 화면 캡처 확인용 (SCREENSHOTS=1 일 때만 실행)
    testImplementation("org.robolectric:robolectric:4.13")
}
