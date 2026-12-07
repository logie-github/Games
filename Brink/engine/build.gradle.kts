import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins { id("org.jetbrains.kotlin.jvm") }

java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

dependencies { testImplementation(kotlin("test")) }
tasks.test {
    useJUnitPlatform()
    // The tests read the shipped scene data; rerun them whenever it changes.
    inputs.file("../app/src/main/assets/feeds/world.json")
}
