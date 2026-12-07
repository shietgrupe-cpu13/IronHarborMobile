// The stand-alone engine APK: a thin application over :vera-activity, which
// holds the activity, the resources and the native libraries. This module owns
// what only an installable app has: the application id and version, the
// launcher-icon aliases, signing and the ABI list.
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

dependencies {
    implementation(project(":vera-activity"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("androidx.test:core:1.6.1")
    testImplementation("org.robolectric:robolectric:4.18.1")
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

// versionName reads the Cargo package version, so the APK and the binary inside
// it cannot drift apart (they did once: a 0.2.7 bump changed Cargo.toml while
// this file still said 0.2.6). versionCode is a monotonically rising integer
// that Play and sideload both compare, so it cannot be derived from the version
// string and has to be bumped by hand on every upload.
val veraVersionName: String = rootProject.file("../Cargo.toml")
    .readLines()
    .first { it.trimStart().startsWith("version = ") }
    .substringAfter('"')
    .substringBefore('"')
val veraVersionCode = 302
val veraBuildLabel = "B95-UPSTREAM-PERF-REDESIGN"
val ironHarborPerf = providers.gradleProperty("ironHarborPerf").orNull == "true"

android {
    // Not org.vera20k: the library owns that namespace (and its R class).
    namespace = "org.vera20k.app"
    compileSdk = 36
    // Pinned to the installed version: AGP otherwise downloads the build-tools
    // release it prefers, which fails on a machine without network access to
    // dl.google.com in the middle of a build.
    buildToolsVersion = "36.1.0"
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "org.ironharbor.mobile"
        minSdk = 26
        targetSdk = 36
        versionCode = veraVersionCode
        versionName = veraVersionName
        resValue("string", "app_build_label", veraBuildLabel)
        resValue("string", "app_source_sha", System.getenv("SOURCE_SHA") ?: "unknown")

        // arm64 is the Play requirement and the only ABI worth a real device
        // build; x86_64 exists for the emulator. armeabi-v7a is deliberately
        // absent — 32-bit address space cannot hold a 20k-unit game.
        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }

        // The stand-alone APK is one process: the game activity runs in the
        // application's own process (its name is the application id). A launcher
        // that embeds :vera-activity sets ":game" here instead.
        manifestPlaceholders["veraGameProcess"] = ":game"
    }

    // The debug keystore AGP generates lives in the checkout, not in
    // %USERPROFILE%\.android. That folder is not writable in a sandboxed shell
    // or most CI containers, and validateSigningDebug then fails on
    // `debug.keystore.lock` after every other task has already succeeded.
    signingConfigs {
        getByName("debug") {
            storeFile = rootProject.file(".android/debug.keystore")
        }
        create("ironHarborRelease") {
            storeFile = System.getenv("ANDROID_RELEASE_STORE_FILE")?.let(rootProject::file)
            storePassword = System.getenv("ANDROID_RELEASE_STORE_PASSWORD")
            keyAlias = System.getenv("ANDROID_RELEASE_KEY_ALIAS")
            keyPassword = System.getenv("ANDROID_RELEASE_KEY_PASSWORD")
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
            applicationIdSuffix = if (ironHarborPerf) ".perf" else ".debug"
        }
        release {
            // Keep JVM entry points named for the native JNI callbacks.
            // The shipping Cargo command strips native symbols separately.
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("ironHarborRelease")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    packaging {
        // Keep the .so uncompressed and mapped from the APK
        // (extractNativeLibs="false" in the manifest).
        jniLibs.useLegacyPackaging = false
    }
}
