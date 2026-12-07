package dev.quietweather.benchmark

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Before

internal const val TARGET = "dev.quietweather.profiletarget"

abstract class WeatherJourneys {
    @Before
    fun seedCache() {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val output = device.executeShellCommand("am broadcast -f 0x20 -n $TARGET/dev.quietweather.benchmark.ForecastFixture")
        check("result=-1" in output) { output }
    }
}

internal fun UiDevice.requireNode(selector: BySelector) =
    checkNotNull(wait(Until.findObject(selector.pkg(TARGET)), 30_000)) { "Missing $selector in $TARGET" }

internal fun MacrobenchmarkScope.launchCachedHome(waitForFullyDrawn: Boolean = true) {
    val since = if (waitForFullyDrawn) device.executeShellCommand("date +%s.%N").trim() else null
    startActivityAndWait()
    device.requireNode(By.descStartsWith("Feels like"))
    device.requireNode(By.text("Lisbon"))
    if (since != null) {
        val event = "Fully drawn $TARGET/dev.quietweather.MainActivity:"
        val output = device.executeShellCommand(
            "timeout 30 logcat -T $since -m 1 -e ^Fully.drawn.$TARGET/dev.quietweather.MainActivity: -s ActivityTaskManager:I"
        )
        check(event in output) { "No Fully drawn event for this launch: $output" }
    }
}

internal fun UiDevice.scrollHome() {
    val x = displayWidth / 2
    val top = displayHeight / 4
    val bottom = displayHeight * 3 / 4
    repeat(3) { swipe(x, bottom, x, top, 20) }
    repeat(3) { swipe(x, top, x, bottom, 20) }
}
