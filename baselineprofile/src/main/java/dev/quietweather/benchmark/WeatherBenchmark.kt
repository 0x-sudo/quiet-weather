package dev.quietweather.benchmark

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import org.junit.Rule
import org.junit.Test

class WeatherBenchmark : WeatherJourneys() {
    @get:Rule val benchmark = MacrobenchmarkRule()

    private val partial = CompilationMode.Partial(baselineProfileMode = BaselineProfileMode.Require)

    @Test fun coldNone() = cold(CompilationMode.None())
    @Test fun coldProfile() = cold(partial)

    private fun cold(mode: CompilationMode) = benchmark.measureRepeated(
        TARGET, listOf(StartupTimingMetric()), mode, StartupMode.COLD,
        iterations = 10, setupBlock = { pressHome() },
    ) { launchCachedHome() }

    @Test fun scroll() = benchmark.measureRepeated(
        TARGET, listOf(FrameTimingMetric()), partial, StartupMode.WARM,
        iterations = 5, setupBlock = { launchCachedHome(waitForFullyDrawn = false) },
    ) { device.scrollHome() }
}
