import java.io.File
import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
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
    namespace = "com.swiperapp.tv"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.swiperapp.tv"
        minSdk = 19
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"

        testInstrumentationRunner = "android.test.InstrumentationTestRunner"
        buildConfigField("int", "PROTOCOL_MIN", "1")
        buildConfigField("int", "PROTOCOL_MAX", "1")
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
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            buildConfigField("boolean", "ENABLE_DIAGNOSTIC_LOGS", "true")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            releaseSigningConfig?.let { signingConfig = it }
            buildConfigField("boolean", "ENABLE_DIAGNOSTIC_LOGS", "false")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        allWarningsAsErrors.set(true)
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
