pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
        google()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
        google()
    }
}

rootProject.name = "fishing-app"

include(":core")
include(":bench")

// The Android app is only included when an Android SDK is available, so that
// :core and :bench can be built and tested on machines without one (ADR-004).
val sdkFromLocalProps = file("local.properties").takeIf { it.exists() }
    ?.readLines()?.any { it.trim().startsWith("sdk.dir=") } == true
if (System.getenv("ANDROID_HOME") != null || System.getenv("ANDROID_SDK_ROOT") != null || sdkFromLocalProps) {
    include(":androidApp")
}
