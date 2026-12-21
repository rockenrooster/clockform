// AGP 9 compiles Kotlin itself (built-in Kotlin); this pins the Kotlin the project uses (libs.versions.toml "kotlin").
// Do not apply org.jetbrains.kotlin.android.
buildscript {
    repositories { mavenCentral() }
    dependencies { classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.21") }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
}
