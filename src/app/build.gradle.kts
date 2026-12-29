import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.isFile) {
        keystorePropsFile.inputStream().use { load(it) }
    }
}
val releaseStorePath = keystoreProps.getProperty("storeFile")
    ?: System.getenv("PILOT_KEYSTORE_PATH")
    ?: System.getenv("COPILOT_KEYSTORE_PATH")
val hasCustomReleaseKeystore = !releaseStorePath.isNullOrBlank() &&
    rootProject.file(releaseStorePath).isFile

android {
    namespace = "io.github.rinceyuan.pilot"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "io.github.rinceyuan.pilot"
        minSdk = 26
        targetSdk = 36
        versionCode = 5
        versionName = "1.0.4"
    }

    signingConfigs {
        if (hasCustomReleaseKeystore) {
            create("release") {
                storeFile = rootProject.file(releaseStorePath!!)
                storePassword = keystoreProps.getProperty("storePassword")
                    ?: System.getenv("PILOT_KEYSTORE_PASSWORD")
                    ?: System.getenv("COPILOT_KEYSTORE_PASSWORD")
                keyAlias = keystoreProps.getProperty("keyAlias")
                    ?: System.getenv("PILOT_KEY_ALIAS")
                    ?: System.getenv("COPILOT_KEY_ALIAS")
                keyPassword = keystoreProps.getProperty("keyPassword")
                    ?: System.getenv("PILOT_KEY_PASSWORD")
                    ?: System.getenv("COPILOT_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = if (hasCustomReleaseKeystore) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
                "proguard-release.pro"
            )
        }
        // Debug (debuggable, debug-signed, installs over a debug build keeping its data) shrunk by R8:
        // ~3 MB instead of ~35 MB, for installs over slow links such as the remote adb tunnel.
        create("lite") {
            initWith(getByName("debug"))
            isMinifyEnabled = true
            isShrinkResources = true
            matchingFallbacks += "debug"
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // Lets JVM tests drive code paths that log via android.util.Log (stubs return defaults).
    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

// Incremental packaging rewrites the APK in place and leaves replaced entries behind as dead bytes
// (8.5 MB of content grew to 11.8 MB); lite exists to be small, so always package it from scratch.
// The APK must be gone before packageLite starts: Gradle then sees its output changed and packages
// non-incrementally. Deleting it inside packageLite itself leaves an APK holding only the changed entries.
val deleteLiteApk = tasks.register<Delete>("deleteLiteApk") {
    delete(layout.buildDirectory.dir("outputs/apk/lite"))
}
tasks.matching { it.name == "packageLite" }.configureEach { dependsOn(deleteLiteApk) }

dependencies {
    // Xiaomi wearable SDK (band app <-> phone messaging through Mi Fitness), from Xiaomi's public
    // interconnect demo: https://cdn.cnbj3-fusion.fds.api.mi-img.com/quickapp-vela/interconnect_dev_test_demo.zip
    implementation(files("libs/xms-wearable-lib_1.4_release.aar"))
    val composeBom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")

    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("com.google.crypto.tink:tink-android:1.24.0")
    implementation("androidx.work:work-runtime-ktx:2.10.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:5.5.1")
}
