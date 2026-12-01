pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "penpot-android"

// `core` is plain Kotlin (no Android): the API client, the models and every port of the
// iOS app's logic that needs no screen, tested on the JVM. `app` is the Android app.
include(":core")

// The app needs the Android SDK; without one (a fresh machine, CI for `core` only) the
// build still configures and tests `core`.
val hasAndroidSdk = System.getenv("ANDROID_HOME") != null ||
    file("local.properties").takeIf { it.exists() }?.readText()?.contains("sdk.dir") == true
if (hasAndroidSdk) include(":app")
