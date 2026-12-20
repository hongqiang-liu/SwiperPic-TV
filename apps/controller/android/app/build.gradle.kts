plugins {
    id("com.android.application")
    id("kotlin-android")
    // The Flutter Gradle Plugin must be applied after the Android and Kotlin Gradle plugins.
    id("dev.flutter.flutter-gradle-plugin")
}

val releaseKeystorePath = System.getenv("SWIPERAPP_ANDROID_KEYSTORE_PATH")
val releaseStorePassword = System.getenv("SWIPERAPP_ANDROID_STORE_PASSWORD")
val releaseKeyAlias = System.getenv("SWIPERAPP_ANDROID_KEY_ALIAS")
val releaseKeyPassword = System.getenv("SWIPERAPP_ANDROID_KEY_PASSWORD")
val releaseSigningValues =
    listOf(
        releaseKeystorePath,
        releaseStorePassword,
        releaseKeyAlias,
        releaseKeyPassword,
    )
val releaseSigningValueCount = releaseSigningValues.count { !it.isNullOrBlank() }
if (releaseSigningValueCount != 0 && releaseSigningValueCount != releaseSigningValues.size) {
    throw GradleException("All SWIPERAPP_ANDROID_* signing variables must be provided together")
}

android {
    namespace = "com.swiperapp.controller"
    compileSdk = 36
    ndkVersion = flutter.ndkVersion

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = JavaVersion.VERSION_17.toString()
    }

    defaultConfig {
        applicationId = "com.swiperapp.controller"
        minSdk = 24
        targetSdk = 36
        versionCode = flutter.versionCode
        versionName = flutter.versionName
    }

    val releaseSigningConfig =
        if (releaseSigningValueCount == releaseSigningValues.size) {
            signingConfigs.create("release") {
                storeFile = file(requireNotNull(releaseKeystorePath))
                storePassword = requireNotNull(releaseStorePassword)
                keyAlias = requireNotNull(releaseKeyAlias)
                keyPassword = requireNotNull(releaseKeyPassword)
            }
        } else {
            null
        }

    buildTypes {
        release {
            // Local builds retain Flutter's convenient fallback. The GitHub
            // release workflow always supplies the stable signing key.
            signingConfig = releaseSigningConfig ?: signingConfigs.getByName("debug")
        }
    }
}

flutter {
    source = "../.."
}
