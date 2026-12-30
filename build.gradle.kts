// The Android Gradle Plugin goes on the root classpath (so the Kotlin Android plugin can see it),
// but only when an Android SDK exists, keeping :core and :bench buildable without one (ADR-004).
buildscript {
    val hasAndroidSdk = System.getenv("ANDROID_HOME") != null || System.getenv("ANDROID_SDK_ROOT") != null ||
        rootProject.file("local.properties").let { f -> f.exists() && f.readLines().any { it.trim().startsWith("sdk.dir=") } }
    repositories {
        google()
        mavenCentral()
    }
    dependencies {
        if (hasAndroidSdk) classpath("com.android.tools.build:gradle:8.13.0")
    }
}

plugins {
    kotlin("multiplatform") version "2.0.21" apply false
    kotlin("jvm") version "2.0.21" apply false
    kotlin("android") version "2.0.21" apply false
    kotlin("plugin.serialization") version "2.0.21" apply false
    kotlin("plugin.compose") version "2.0.21" apply false
    id("app.cash.licensee") version "1.14.1" apply false
}
