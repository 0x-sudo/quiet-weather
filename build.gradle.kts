buildscript {
    dependencies {
        // Upgrade AGP's built-in Kotlin to the latest KGP.
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.5.0")
    }
}

plugins {
    id("com.android.application") version "9.5.3" apply false
    id("com.android.test") version "9.5.3" apply false
    id("androidx.baselineprofile") version "1.6.0-alpha03" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.5.0" apply false
}
