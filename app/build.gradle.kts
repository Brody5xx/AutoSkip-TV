plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Número de construcción: lo pone GitHub Actions solo (1, 2, 3...)
val buildNumber = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()

android {
    namespace = "com.luisell.autoskiptv"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.luisell.autoskiptv"
        minSdk = 26
        targetSdk = 34
        versionCode = buildNumber
        versionName = "0.1 (build $buildNumber)"
    }

    // Firma fija: cada APK nuevo se instala ENCIMA del anterior
    signingConfigs {
        create("fija") {
            storeFile = rootProject.file("app-keystore.jks")
            storePassword = "autoskiptv"
            keyAlias = "autoskiptv"
            keyPassword = "autoskiptv"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("fija")
        }
        debug {
            signingConfig = signingConfigs.getByName("fija")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    // Sin librerías extra: la app es pequeña y rápida
}
