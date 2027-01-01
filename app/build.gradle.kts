// SPDX-License-Identifier: GPL-3.0-or-later

import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// Release signing is read from keystore.properties (git-ignored) when it
// exists. Without it, assembleRelease still works and produces an unsigned APK.
// Expected keys: storeFile, storePassword, keyAlias, keyPassword.
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}

android {
    namespace = "org.appfiler"
    // Compose 1.13 needs a minor API level: compile against Android 37.2.
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "org.appfiler"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (keystorePropertiesFile.exists()) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        // connectedDebugAndroidTest uninstalls the app it tested. A separate
        // app ID keeps the debug build beside the real install, so a test run
        // never deletes the real AppFiler or its tags.
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            if (keystorePropertiesFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // The migration test builds an old database from its exported schema.
    sourceSets {
        getByName("androidTest").assets.directories.add("$projectDir/schemas")
    }

    buildFeatures {
        compose = true
    }

    // Don't embed the dependency metadata block in the APK or bundle. It's
    // encrypted with a Google key, so only Google can read it, and an app
    // that sends nothing anywhere has no reason to carry it.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    lint {
        // These checks look things up online (newer library versions, the
        // Google Play SDK Index). Builds must not fetch anything.
        disable += setOf(
            "GradleDependency",
            "NewerVersionAvailable",
            "AndroidGradlePluginVersion",
            "PlaySdkIndexNonCompliant",
            "PlaySdkIndexVulnerability",
            "PlaySdkIndexGenericIssues",
            "PlaySdkIndexDeprecated",
            "RiskyLibrary",
            "OutdatedLibrary",
        )
    }
}

// Room writes each schema version here. The files are committed, so every
// future migration can be tested against the exact schema it starts from.
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.room.runtime)
    // Build time only: generates Room's database and DAO code.
    ksp(libs.androidx.room.compiler)

    // Tests only: never in the APK (see docs/plans/milestone-2.md, section 7).
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}
