plugins {
    // AGP 9 compiles Kotlin itself ("built-in Kotlin"), so there is no separate kotlin-android plugin.
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp) // annotation processing for Room and Hilt
    alias(libs.plugins.hilt)
    alias(libs.plugins.room)
}

android {
    namespace = "app.slabless"
    // compileSdk = which Android APIs we can call; targetSdk = which runtime behaviours we opt in to;
    // minSdk 26 = Android 8.0, the oldest device we install on.
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "app.slabless"
        minSdk = 26
        targetSdk = 37
        versionCode = 5
        versionName = "0.4.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        // Test builds are signed with a key kept in the repo, so a build made on any machine updates the copy on a
        // phone: Android refuses an update signed with a different key (the only fix is uninstalling, which deletes
        // the collection). It's the standard debug key, not a secret; release builds will need their own private key.
        getByName("debug") {
            storeFile = file("debug.keystore")
        }
        // The Play upload key: never in the repo. Its file and passwords come from the owner's own Gradle settings
        // (%USERPROFILE%\.gradle\gradle.properties; see docs/play-store/release-signing.md). Without them, release
        // builds come out unsigned (fine for checking that the build works, not for Play).
        val upload = listOf("slablessUploadStoreFile", "slablessUploadStorePassword", "slablessUploadKeyAlias", "slablessUploadKeyPassword")
            .map { providers.gradleProperty(it).orNull }
        if (upload.all { !it.isNullOrBlank() }) {
            create("upload") {
                storeFile = file(upload[0]!!)
                storePassword = upload[1]
                keyAlias = upload[2]
                keyPassword = upload[3]
            }
        }
    }
    buildTypes {
        debug {
            // `-PphoneOnly`: a debug build to hand to a tester, with native code (OpenCV, ML Kit) for 64-bit ARM
            // phones only: every recent Android phone, about a fifth of the size of the all-ABI build.
            if (providers.gradleProperty("phoneOnly").isPresent) ndk { abiFilters += "arm64-v8a" }
            // The commit a test build was made from ("-dirty" with uncommitted changes), written at the top of each
            // debug video note, so a recording says which analysis code it ran on.
            val commit = runCatching {
                providers.exec {
                    commandLine("git", "describe", "--always", "--dirty")
                    isIgnoreExitValue = true
                }.standardOutput.asText.get().trim()
            }.getOrNull().orEmpty().ifEmpty { "unknown" }
            buildConfigField("String", "GIT_COMMIT", "\"$commit\"")
        }
        release {
            // Phones are ARM and Intel Chromebooks are x86_64; 32-bit x86 only exists in old
            // emulators. Dropping it saves ~55 MB of native code (OpenCV + ML Kit) in universal
            // APKs. Through Google Play each device only downloads its own ABI anyway.
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
            buildConfigField("String", "GIT_COMMIT", "\"\"") // release builds keep no debug notes
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // `-PdebugSignedRelease`: a release build signed with the test key, to try the shrunk release code on a
            // phone before uploading (R8 problems show up at run time). Otherwise the upload key when it's set up.
            signingConfig = when {
                providers.gradleProperty("debugSignedRelease").isPresent -> signingConfigs.getByName("debug")
                else -> signingConfigs.findByName("upload")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true // generates BuildConfig.VERSION_NAME, used in the HTTP User-Agent
    }

    testOptions {
        // Lets Robolectric tests see assets/resources (e.g. themes.json).
        unitTests.isIncludeAndroidResources = true
        // `./gradlew testDebugUnitTest -Pscreenshots` renders theme screenshots to
        // app/build/outputs/roborazzi (JVM-rendered via Robolectric, no emulator needed).
        val recordScreenshots = providers.gradleProperty("screenshots").isPresent
        unitTests.all { it.systemProperty("roborazzi.test.record", recordScreenshots.toString()) }
    }
}

// Lets migration tests read the exported schema JSON. Robolectric only sees the app's merged
// assets (not test assets), so the schemas are added to debug builds only; release is unaffected.
android.sourceSets.getByName("debug").assets.directories.add("$projectDir/schemas")

// Unit tests run on the JVM, where the Android OpenCV natives can't load. Use only the desktop
// build there (same Java API, natives for the build machine).
configurations.configureEach {
    if (name.endsWith("UnitTestRuntimeClasspath")) exclude(group = "org.opencv", module = "opencv")
}

room {
    // Exported schema JSON is committed so future migrations can be verified.
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.kotlinx.serialization)
    implementation(libs.okhttp)

    // WorkManager runs deferred background jobs (e.g. "when online, resolve pending scans")
    // even if the app was closed; HiltWorker lets workers use constructor injection.
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)

    // Camera + on-device text recognition for scanning.
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.compose)
    implementation(libs.androidx.camera.video)
    // Image processing for pre-grading (card detection, perspective warp, measurements).
    implementation(libs.opencv)
    implementation(libs.mlkit.text.recognition)
    implementation(libs.mlkit.text.recognition.japanese)

    // the floating bar's frosted glass: blurs the screen behind it (Android 12+)
    implementation(libs.haze)
    implementation(libs.haze.blur)
    // asks Google Play whether a newer version is out (copies installed from Play only)
    implementation(libs.play.app.update)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    // on-phone checks (the scanner over card pictures: ML Kit only runs on a device)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.truth)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.junit)
    testImplementation(libs.truth)
    testImplementation(libs.turbine)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.androidx.room.testing)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    testImplementation(libs.mockwebserver)
    testImplementation(libs.opencv.desktop)
    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi.junit.rule)
}
