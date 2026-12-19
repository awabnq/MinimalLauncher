plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.awab.launcher"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.awab.launcher"
        minSdk = 22
        targetSdk = 30 // Fire OS 8 is Android 11 (API 30); fine as a baseline on any Android TV too
        versionCode = 2
        versionName = "2.0"
    }

    // Two builds from one codebase. Everything (UI, animations, Watch Next, performance work) is
    // shared; only the default pinned-app package names differ, because Amazon ships Fire TV with
    // different package names for Prime Video/YouTube/Apple TV than stock Android TV/Google TV
    // does. See app/src/firetv/.../FlavorDefaults.kt and app/src/androidtv/.../FlavorDefaults.kt.
    flavorDimensions += "platform"
    productFlavors {
        create("firetv") {
            dimension = "platform"
            // No suffix: this is the one that's been on the stick, so it keeps updating in place.
        }
        create("androidtv") {
            dimension = "platform"
            applicationIdSuffix = ".androidtv"
            versionNameSuffix = "-androidtv"
        }
    }

    buildTypes {
        // Install THIS one on the stick. A debug build is "debuggable", which makes Android turn
        // off most compiler optimisations — noticeably janky on a Fire TV's Cortex-A55 cores.
        // Signed with the debug key so it installs over the debug build without uninstalling.
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    lint {
        // targetSdk 30 is deliberate (it matches Fire OS 8); don't let Play-store-only lint
        // checks block a sideloaded release build.
        checkReleaseBuilds = false
        abortOnError = false
    }
}

// No third-party dependencies on purpose: plain framework views keep it light and fast.
