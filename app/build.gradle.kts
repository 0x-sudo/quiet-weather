plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("androidx.baselineprofile")
}

android {
    namespace = "dev.quietweather"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "dev.quietweather"
        minSdk = 26
        targetSdk = 37
        versionCode = 3
        versionName = "0.1.2"
        ndk { abiFilters += "arm64-v8a" }
    }

    buildFeatures {
        compose = true
    }

    androidResources {
        localeFilters += "en"
        // Both maps supply their own overlay; the release DEX never loads the library logo.
        ignoreAssetsPatterns += "maplibre_logo.xml"
    }

    val releaseKeystore = providers.environmentVariable("ANDROID_KEYSTORE_PATH")
    val distributionSigning = releaseKeystore.orNull?.let { path ->
        signingConfigs.create("distribution") {
            storeFile = file(path)
            storePassword = providers.environmentVariable("ANDROID_KEYSTORE_PASSWORD").get()
            keyAlias = providers.environmentVariable("ANDROID_KEY_ALIAS").get()
            keyPassword = providers.environmentVariable("ANDROID_KEY_PASSWORD").get()
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            vcsInfo.include = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = distributionSigning ?: signingConfigs.getByName("debug")
        }
    }

    packaging {
        // Compress native libs in the APK (MapLibre core: 12 MB raw → ~5 MB). Smaller download for APK distribution.
        jniLibs { useLegacyPackaging = true }
        resources {
            excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/*.version", "DebugProbesKt.bin", "kotlin-tooling-metadata.json")
            excludes += "kotlin/**.kotlin_builtins"
            // These artifacts contain only the Apache terms already bundled in assets/licenses.
            // Keep the separate BSD notice from glance-appwidget-external-protobuf.
            excludes += setOf(
                "/META-INF/androidx/annotation/annotation/LICENSE.txt",
                "/META-INF/androidx/collection/{collection,collection-ktx}/LICENSE.txt",
                "/META-INF/androidx/compose/remote/{remote-core,remote-creation-core}/LICENSE.txt",
                "/META-INF/androidx/glance/glance-appwidget-proto/LICENSE.txt",
                "/META-INF/androidx/lifecycle/{lifecycle-common,lifecycle-common-java8}/LICENSE.txt",
                "/META-INF/androidx/room/room-common/LICENSE.txt",
                "/META-INF/org/jetbrains/androidx/lifecycle/lifecycle-common/LICENSE.txt",
            )
        }
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

baselineProfile {
    mergeIntoMain = true
    dexLayoutOptimization = true
}

tasks.matching { it.name == "copyBaselineProfileIntoSrc" }.configureEach {
    doFirst {
        // A failed device installation can leave the upstream test task green with no profiles.
        val generated = inputs.files.asFileTree.files.filter { it.length() > 0 }.map { it.name }
        check("baseline-prof.txt" in generated && "startup-prof.txt" in generated) {
            "Missing baseline or startup rules. Keeping the existing source profiles."
        }
    }
}

androidComponents.onVariants { variant ->
    if (variant.buildType in setOf("nonMinifiedRelease", "benchmarkRelease")) {
        variant.applicationId.set("dev.quietweather.profiletarget")
        variant.sources.manifests.addStaticManifestFile("../baselineprofile/fixture/AndroidManifest.xml")
        variant.sources.kotlin?.addStaticSourceDirectory("../baselineprofile/fixture/kotlin")
    }
}

kotlin {
    compilerOptions {
        optIn.addAll(
            "androidx.compose.material3.ExperimentalMaterial3Api",
            "androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
            "androidx.compose.foundation.ExperimentalFoundationApi",
        )
    }
}

dependencies {
    baselineProfile(project(":baselineprofile"))
    implementation(platform("androidx.compose:compose-bom-alpha:2026.12.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.14.0-alpha03")
    implementation("androidx.core:core-ktx:1.20.0-rc01")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.12.0-alpha07")
    implementation("androidx.glance:glance-appwidget:1.3.0-alpha02")
    implementation("androidx.glance:glance-material3:1.3.0-alpha02")
    implementation("androidx.work:work-runtime:2.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("org.maplibre.compose:maplibre-compose:0.21.0")
    // maplibre-compose ships no renderer: the native core must be added explicitly.
    implementation("org.maplibre.nativeffi:maplibre-native-ffi-runtime-opengl:0.202611.0")
}
