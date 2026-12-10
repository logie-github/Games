import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    // Renders the screens to PNG on the JVM, no device needed (see the README).
    id("app.cash.paparazzi")
}

android {
    namespace = "com.logie.brink"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.logie.brink"
        minSdk = 24
        targetSdk = 35
        // CI passes its run number, so every published build is newer than the last (see Updater.kt).
        val build = (project.findProperty("buildNumber") as String?)?.toInt() ?: 1
        versionCode = build
        versionName = "0.1.$build"
    }
    // A fixed debug key kept in the repo, so every CI build installs over the previous one.
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }
    buildTypes { release { isMinifyEnabled = false } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    // Background plates are already compressed; keep them byte-exact for crisp pixels.
    androidResources { noCompress += listOf("png", "mp3") }
    // The play-through test (PlayThroughTest) runs the real activity under Robolectric and reads the shipped assets.
    testOptions { unitTests.isIncludeAndroidResources = true }
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

dependencies {
    implementation(project(":engine"))
    testImplementation("junit:junit:4.13.2")
    // PlayThroughTest draws with Robolectric's legacy (shadow) graphics, so the native graphics runtime is left out.
    testImplementation("org.robolectric:robolectric:4.14.1") { exclude(group = "org.robolectric", module = "nativeruntime-dist-compat") }
}
