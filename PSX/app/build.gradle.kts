import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.logie.psx"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.logie.psx"
        minSdk = 26
        targetSdk = 35
        versionCode = 7
        versionName = "0.7"
        // -Px86 adds x86_64 so the app can run in an emulator.
        ndk { abiFilters += if (project.hasProperty("x86")) listOf("arm64-v8a", "x86_64") else listOf("arm64-v8a") }
    }
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }
    buildFeatures { buildConfig = true }
    buildTypes { release { isMinifyEnabled = false } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

dependencies {
    implementation(project(":duck"))
    implementation("androidx.activity:activity-ktx:1.10.1")
    implementation("androidx.window:window:1.4.0")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
}
