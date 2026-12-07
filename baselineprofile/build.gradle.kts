plugins {
    id("com.android.test")
    id("androidx.baselineprofile")
}

android {
    namespace = "dev.quietweather.benchmark"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        minSdk = 33
        targetSdk = 37
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters += "arm64-v8a" }
    }
    // Trace tools also ship executables as assets, outside the ABI-filtered lib directory.
    androidResources.ignoreAssetsPatterns += listOf("x86", "x86_64", "armeabi-v7a", "*_arm", "*_x86", "*_x86_64")
    targetProjectPath = ":app"
}

dependencies {
    implementation("androidx.benchmark:benchmark-macro-junit4:1.6.0-alpha03")
    implementation("androidx.test.uiautomator:uiautomator:2.4.1")
    implementation("androidx.test.ext:junit:1.4.0-alpha04")
}
