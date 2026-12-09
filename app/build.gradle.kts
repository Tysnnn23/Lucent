plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val ciRunNumber = providers.environmentVariable("GITHUB_RUN_NUMBER")
val ciCommit = providers.environmentVariable("GITHUB_SHA")

android {
    namespace = "app.lucent.launcher"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "app.lucent.launcher"
        minSdk = 33
        targetSdk = 36
        // CI builds count upwards so each new APK installs over the previous one.
        versionCode = ciRunNumber.orNull?.toIntOrNull() ?: 1
        versionName = "0.1.0" + (ciCommit.orNull?.take(7)?.let { "-$it" } ?: "")
    }

    signingConfigs {
        // A fixed, public debug key checked into the repository: every CI build is signed
        // identically, so updates install in place and the home layout survives. It protects
        // nothing and must never sign a release.
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            // The build meant for the phone: optimised by R8 and not debuggable, which is what
            // makes Compose run at full speed. It is signed with the same fixed key as debug
            // builds so that either installs over the other; a store release would need a
            // private key instead.
            signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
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
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.systemProperty("robolectric.graphicsMode", "NATIVE")
                it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
                // Robolectric fetches Android runtime jars itself; see settings.gradle.kts.
                it.systemProperty(
                    "robolectric.dependency.repo.url",
                    "https://maven-central.storage-download.googleapis.com/maven2",
                )
                it.systemProperty("robolectric.dependency.repo.id", "maven-central-google-mirror")
            }
        }
    }

    androidResources {
        localeFilters += listOf("en", "fr")
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.foundation)
    implementation(libs.compose.animation)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.backdrop)
    implementation(libs.shapes)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.kotlinx.coroutines.test)
}
