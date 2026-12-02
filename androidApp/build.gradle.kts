plugins {
    id("com.android.application")
    kotlin("android")
    kotlin("plugin.compose")
}

/** versionCode = number of commits, so every new build can install over the old one. */
fun commitCount(): Int = try {
    ProcessBuilder("git", "rev-list", "--count", "HEAD").directory(rootDir).start()
        .inputStream.bufferedReader().readText().trim().toInt()
} catch (e: Exception) {
    1
}

android {
    namespace = "fishapp.android"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.e4903180.fishingapp"
        minSdk = 26
        targetSdk = 35
        versionCode = commitCount()
        versionName = "0.1.0"
    }

    buildTypes {
        release {
            // R8 stays off for the first releases (lessons §5).
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
}

dependencies {
    implementation(project(":core"))
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
}
