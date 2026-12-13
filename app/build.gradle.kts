plugins {
    id("com.android.application")
}

android {
    namespace = "io.github.blackeagle1903.fingra"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.blackeagle1903.fingra"
        minSdk = 26 // Android 8.0
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }

    // A fixed, *public* signing key for personal sideloaded builds.
    // Why: every CI run would otherwise generate a new random debug key, and Android refuses to
    // install an update signed with a different key (the user would have to uninstall first).
    // This key is NOT secret and must NOT be used for Google Play. See README ("Signing").
    signingConfigs {
        create("fingra") {
            storeFile = file("fingra-debug.keystore")
            storePassword = "android"
            keyAlias = "fingra"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("fingra")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.getByName("fingra")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
}

// Intentionally NO dependencies: the app uses only the Android framework (plus the Kotlin
// standard library that AGP adds automatically). This keeps the APK tiny and fast on old tablets.
