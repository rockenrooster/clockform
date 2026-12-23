plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// The GitHub release's build number (the release workflow sets CF_BUILD_NUMBER to the commit count; the in-app
// updater compares it with the latest release's tag build-<n>). Local builds have 0 and never ask GitHub.
val buildNumber = providers.environmentVariable("CF_BUILD_NUMBER").orNull?.toIntOrNull() ?: 0
val buildCommit = providers.environmentVariable("CF_COMMIT").orNull ?: ""
// Release signing: the keystore CF_KEYSTORE names (scripts\release-key.ps1 puts it in the repository's secrets);
// without it, the debug key.
val releaseKeystore = providers.environmentVariable("CF_KEYSTORE").orNull

android {
    namespace = "dev.clockform.clock"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "dev.clockform.clock"
        minSdk = 30
        targetSdk = 36
        versionCode = if (buildNumber > 0) buildNumber else 1
        versionName = "2.0.0"
        buildConfigField("int", "BUILD_NUMBER", "$buildNumber")
        buildConfigField("String", "COMMIT", "\"$buildCommit\"")
        buildConfigField("String", "REPO", "\"rockenrooster/clockform\"")
        // Remote control and shader hot reload (dev/DevReceiver): debug and staging builds only.
        buildConfigField("boolean", "DEV", "false")
        manifestPlaceholders["devTools"] = "false"
    }

    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = providers.environmentVariable("CF_KEYSTORE_PASSWORD").orNull
                keyAlias = providers.environmentVariable("CF_KEY_ALIAS").orNull
                keyPassword = providers.environmentVariable("CF_KEY_PASSWORD").orNull
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            buildConfigField("boolean", "DEV", "true")
            manifestPlaceholders["devTools"] = "true"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName(if (releaseKeystore != null) "release" else "debug")
        }
        // Built like a release (R8, not debuggable) but with the debug id and key: judge smoothness with this.
        create("staging") {
            initWith(getByName("release"))
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-staging"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
            buildConfigField("boolean", "DEV", "true")
            manifestPlaceholders["devTools"] = "true"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true   // android.util.Log in the updater's JVM tests
    }

    androidResources {
        noCompress += listOf("glsl", "frag", "vert")
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.org.json)   // Android's org.json is a stub in JVM tests
}
