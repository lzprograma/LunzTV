plugins {
    alias(libs.plugins.android.application) apply false
    // AGP 9+ provides built-in Kotlin support; do not resolve the legacy kotlin-android plugin.
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.hilt.android) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}