plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.lumiere.android"
    compileSdk { version = release(37) { minorApiLevel = 1 } }

    defaultConfig {
        applicationId = "app.lumiere.android"
        minSdk = 26
        targetSdk = 36
        // Minutes since 2026, so every build is newer than the last, whichever copy of the code it is made from.
        val minutes = ((System.currentTimeMillis() / 1000 - 1767225600L) / 60).toInt()
        versionCode = minutes
        // Lumiere's own, the same as the Mac's: release-tools/publish.sh refuses to release them apart.
        versionName = rootProject.file("version.txt").readText().trim()
    }
    signingConfigs {
        // The key the first installs were signed with, so that an update keeps the sign-in, settings and downloads.
        create("home") {
            storeFile = file(System.getProperty("user.home") + "/.android/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }
    // Three apps, each its own install that knows what it is. The TV's keeps the first ID: a projector can only update in place.
    flavorDimensions += "device"
    productFlavors {
        create("phone") {
            dimension = "device"
            applicationIdSuffix = ".phone"
            manifestPlaceholders["appLabel"] = "Lumiere"
            buildConfigField("String", "DEVICE", "\"phone\"")
        }
        create("tv") {
            dimension = "device"
            manifestPlaceholders["appLabel"] = "Lumiere TV"
            buildConfigField("String", "DEVICE", "\"tv\"")
        }
        create("quest") {
            dimension = "device"
            applicationIdSuffix = ".quest"
            manifestPlaceholders["appLabel"] = "Lumiere"
            buildConfigField("String", "DEVICE", "\"quest\"")
            // The Spatial SDK needs Horizon OS's Android 14, and the Quest 3 and 3S are arm64.
            minSdk = 34
            ndk { abiFilters += "arm64-v8a" }
            proguardFile("proguard-quest.pro")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("home")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
    // A new lint finding fails the gate (Scripts/check.sh). The baseline holds the older ones, and is never added to.
    lint {
        baseline = file("lint-baseline.xml")
        abortOnError = true
        warningsAsErrors = false
        checkDependencies = false
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(composeBom)
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("io.coil-kt:coil-compose:2.7.0")
    val media3 = "1.11.2"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-ui:$media3")
    implementation("androidx.media3:media3-datasource-okhttp:$media3")
    implementation("androidx.media3:media3-session:$media3")
    implementation("androidx.tvprovider:tvprovider:1.1.0")
    implementation("androidx.tv:tv-material:1.1.0")
    implementation("io.github.peerless2012:ass-media:0.6.0-rc01")
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")

    // The theater (Meta Spatial SDK), in the Quest's app alone. See docs/QUEST_PLAN.md section 0.
    val spatial = "0.14.0"
    "questImplementation"("com.meta.spatial:meta-spatial-sdk:$spatial")
    "questImplementation"("com.meta.spatial:meta-spatial-sdk-toolkit:$spatial")
    "questImplementation"("com.meta.spatial:meta-spatial-sdk-vr:$spatial")
    "questImplementation"("com.meta.spatial:meta-spatial-sdk-compose:$spatial")
    "questImplementation"("com.meta.spatial:meta-spatial-sdk-isdk:$spatial")
    // Your room's walls from Space Setup, for the screen on your wall.
    "questImplementation"("com.meta.spatial:meta-spatial-sdk-mruk:$spatial")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20261213")
}

// Each app's unit tests.
tasks.register("testDebugUnitTest") {
    dependsOn("testPhoneDebugUnitTest", "testTvDebugUnitTest", "testQuestDebugUnitTest")
}
