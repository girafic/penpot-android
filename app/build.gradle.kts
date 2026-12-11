import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Signing keys, each named by a properties file at this project's root (git-ignored; storeFile,
// storePassword, keyAlias, keyPassword). The keys themselves live outside the repo. Without
// the file, the builds it signs are unsigned.
fun signingProperties(name: String) = Properties().apply {
    rootProject.file(name).takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

// The upload key: signs the bundle for Google Play (`bundleRelease`).
val keystoreProperties = signingProperties("keystore.properties")

// The app signing key: signs the APK on GitHub (`assembleGithub`). Play signs the app it
// delivers with the same key (uploaded as Play App Signing's key), so one installs over the
// other and a tester can move from the APK to Play keeping accounts and offline files.
val apkSigningProperties = signingProperties("apk-signing.properties")

android {
    namespace = "io.github.girafic.viewerforpenpot"
    // Compose 1.13 needs Android 17's minor release 37.1 or later to compile against.
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        // The same identifier as the iOS app's bundle ID; never `app.penpot.*` (Kaleidos'
        // trademark, see README).
        applicationId = "io.github.girafic.viewerforpenpot"
        minSdk = 28
        targetSdk = 37
        // The iOS app's version with the same features; the code counts every upload.
        versionCode = 3
        versionName = "1.4.0"
    }

    signingConfigs {
        for ((name, properties) in listOf("release" to keystoreProperties, "github" to apkSigningProperties)) {
            if (properties.isEmpty) continue
            create(name) {
                storeFile = file(properties.getProperty("storeFile"))
                storePassword = properties.getProperty("storePassword")
                keyAlias = properties.getProperty("keyAlias")
                keyPassword = properties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
        // The release build as an APK for GitHub, signed with the app signing key.
        create("github") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.findByName("github")
            matchingFallbacks += "release"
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
}

dependencies {
    implementation(project(":core"))
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.browser)
    implementation(libs.androidx.webkit)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
}
