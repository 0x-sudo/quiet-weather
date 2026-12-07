package dev.quietweather.benchmark

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.uiautomator.By
import org.junit.Rule
import org.junit.Test

class GenerateProfiles : WeatherJourneys() {
    @get:Rule val profile = BaselineProfileRule()

    @Test fun startup() = profile.collect(TARGET, includeInStartupProfile = true) {
        pressHome()
        launchCachedHome()
    }

    @Test fun navigation() = profile.collect(TARGET) {
        launchCachedHome()
        val y = device.displayHeight / 3
        device.swipe(device.displayWidth * 4 / 5, y, device.displayWidth / 5, y, 25)
        device.requireNode(By.text("Porto"))
        device.scrollHome()
        device.requireNode(By.desc("Radar")).click()
        device.requireNode(By.textStartsWith("Layers · ")).click()
        device.requireNode(By.text("Rain forecast")).click()
        device.requireNode(By.text("Layers · Rain forecast"))
        device.requireNode(By.desc("Back")).click()
        device.requireNode(By.desc("Settings")).click()
        device.requireNode(By.text("Appearance")).click()
        device.requireNode(By.text("Theme"))
    }
}
