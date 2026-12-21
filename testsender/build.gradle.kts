// Emulator-only helper: installs under a tracked app's package name and posts fake message notifications.
// Build with -PfakeId=com.discord. Never install on a real phone.
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "testsender"
    compileSdk = 36
    defaultConfig {
        applicationId = (findProperty("fakeId") as String?) ?: "com.discord"
        minSdk = 31
        targetSdk = 36
        versionCode = 1
        versionName = "test"
        // A plain colored circle per stand-in app, so screenshots can tell them apart without using real logos.
        val tiles = mapOf("com.discord" to "#6E7BD9", "com.Slack" to "#2E9E8F", "com.instagram.android" to "#D9894A", "com.linkedin.android" to "#5A8FC7")
        resValue("color", "tile", tiles[applicationId] ?: "#888888")
    }
    buildFeatures { resValues = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
