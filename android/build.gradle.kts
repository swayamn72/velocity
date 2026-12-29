buildscript {
    dependencies {
        // The Android plugin brings its own, older Kotlin. This makes it use ours.
        classpath(libs.kotlin.gradle)
    }
}

plugins {
    alias(libs.plugins.android) apply false
    alias(libs.plugins.compose) apply false
    alias(libs.plugins.serialization) apply false
}
