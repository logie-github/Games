// DuckStation's Android frontend (GPLv3), from the last open-source revision (6e49adb5~1, June 2021).
// The native library and data assets come from tools/build-duckstation.sh.
plugins { id("com.android.library") }

android {
    namespace = "com.github.stenzek.duckstation"
    compileSdk = 35
    defaultConfig { minSdk = 26 }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    lint { abortOnError = false }
}

dependencies {
    api("androidx.appcompat:appcompat:1.3.0")
    implementation("androidx.constraintlayout:constraintlayout:2.0.4")
    implementation("com.google.android.material:material:1.3.0")
    api("androidx.preference:preference:1.1.1")
    implementation("androidx.legacy:legacy-support-v4:1.0.0")
    implementation("androidx.viewpager2:viewpager2:1.0.0")
}
