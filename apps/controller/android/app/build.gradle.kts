import java.io.File
import java.util.Properties

plugins {
    id("com.android.application")
    id("kotlin-android")
    // The Flutter Gradle Plugin must be applied after the Android and Kotlin Gradle plugins.
    id("dev.flutter.flutter-gradle-plugin")
}

val signingPropertiesExplicitPath =
    System.getenv("SWIPERAPP_ANDROID_KEYSTORE_PROPERTIES")?.trim().orEmpty()
val signingPropertiesFile =
    when {
        signingPropertiesExplicitPath.isNotEmpty() ->
            file(signingPropertiesExplicitPath).also { propertiesFile ->
                if (!propertiesFile.isFile) {
                    throw GradleException(
                        "SWIPERAPP_ANDROID_KEYSTORE_PROPERTIES does not point to a file: " +
                            signingPropertiesExplicitPath,
                    )
                }
            }
        else -> rootProject.file("keystore.properties").takeIf { it.isFile }
    }
val signingProperties =
    Properties().apply {
        signingPropertiesFile?.inputStream()?.use { load(it) }
    }

fun signingValue(environmentName: String, propertyName: String): String? =
    System.getenv(environmentName)?.takeIf { it.isNotBlank() }
        ?: signingProperties.getProperty(propertyName)?.takeIf { it.isNotBlank() }

val releaseKeystorePath =
    signingValue("SWIPERAPP_ANDROID_KEYSTORE_PATH", "storeFile")?.let { rawPath ->
        val path = File(rawPath)
        if (path.isAbsolute) {
            path.absolutePath
        } else {
            requireNotNull(signingPropertiesFile) {
                "Relative storeFile requires a keystore.properties file"
            }.parentFile.resolve(rawPath).absolutePath
        }
    }
val releaseStorePassword = signingValue("SWIPERAPP_ANDROID_STORE_PASSWORD", "storePassword")
val releaseKeyAlias = signingValue("SWIPERAPP_ANDROID_KEY_ALIAS", "keyAlias")
val releaseKeyPassword = signingValue("SWIPERAPP_ANDROID_KEY_PASSWORD", "keyPassword")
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
