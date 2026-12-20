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
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
