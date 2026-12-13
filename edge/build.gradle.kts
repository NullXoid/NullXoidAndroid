import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application") version "9.1.1"
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.0"
}

android {
    namespace = "com.nullxoid.android.edge"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.nullxoid.android.edge.prototype"
        minSdk = 31
        targetSdk = 36
        versionCode = 1
        versionName = "0.1-prototype"
        ndk { abiFilters += "arm64-v8a" }
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // Share the nightly UI theme without linking its server, auth or application module.
    sourceSets.named("main") {
        kotlin.directories += "src/main/java"
        kotlin.directories += "../app/src/main/java/com/nullxoid/android/ui/theme"
    }
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.05.00"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.material3:material3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.20.1") {
        // File-based CPU inference does not use Play AI packs or their exported service.
        exclude(group = "com.google.android.play", module = "ai-delivery")
    }
}
