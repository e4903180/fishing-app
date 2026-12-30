import java.util.Properties

plugins {
    id("com.android.application")
    kotlin("android")
    kotlin("plugin.compose")
    id("app.cash.licensee")
}

fun git(vararg args: String): String? = try {
    ProcessBuilder("git", *args).directory(rootDir).start()
        .inputStream.bufferedReader().readText().trim().ifEmpty { null }
} catch (e: Exception) {
    null
}

/**
 * versionCode = number of commits, so every new build from main can install over the old one (ADR-010).
 * Null when the history is missing or shallow: the count would be too low and block later updates.
 */
val commitCount: Int? =
    if (git("rev-parse", "--is-shallow-repository") == "false") git("rev-list", "--count", "HEAD")?.toIntOrNull() else null

/** Signing values come from keystore.properties (git-ignored) or, on CI, from the environment (ADR-010). */
val keystoreProperties = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
fun signingValue(property: String, env: String): String? =
    (keystoreProperties.getProperty(property) ?: System.getenv(env))?.ifBlank { null }

val releaseStoreFile = signingValue("storeFile", "ANDROID_KEYSTORE_FILE")

android {
    namespace = "fishapp.android"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.e4903180.fishingapp"
        minSdk = 26
        targetSdk = 36
        versionCode = commitCount ?: 1
        versionName = providers.gradleProperty("app.versionName").get()
    }

    signingConfigs {
        if (releaseStoreFile != null) {
            create("release") {
                storeFile = rootProject.file(releaseStoreFile)
                storePassword = signingValue("storePassword", "ANDROID_KEYSTORE_PASSWORD")
                keyAlias = signingValue("keyAlias", "ANDROID_KEY_ALIAS")
                // PKCS12 keystores use one password for the store and the key.
                keyPassword = signingValue("keyPassword", "ANDROID_KEY_PASSWORD") ?: storePassword
            }
        }
    }

    buildTypes {
        debug {
            // Debug and release are signed with different keys; the suffix lets both be installed.
            applicationIdSuffix = ".debug"
        }
        release {
            // Without a key the build still works and produces app-release-unsigned.apk.
            signingConfig = signingConfigs.findByName("release")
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

// A release with a wrong versionCode can never be updated properly, so stop before building one.
tasks.matching { it.name == "preReleaseBuild" }.configureEach {
    val known = commitCount != null
    doFirst { check(known) { "Release builds need the full git history (git fetch --unshallow): versionCode = commit count." } }
}

// Fails the build on any other licence (no AGPL, see CLAUDE.md) and bundles the list for the About screen.
licensee {
    allow("Apache-2.0")
    allow("MIT")
    allow("BSD-2-Clause")
    allow("BSD-3-Clause")
    bundleAndroidAsset = true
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
