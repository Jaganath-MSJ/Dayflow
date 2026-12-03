package com.dayflow.baselineprofile

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val APP = "com.dayflow.app"

/** Start the app; on a fresh install skip the welcome, then visit every tab and scroll Today. */
private fun MacrobenchmarkScope.journey() {
    pressHome(); startActivityAndWait()
    device.wait(Until.hasObject(By.text("Get started")), 2_000)
    device.findObject(By.text("Get started"))?.let {
        it.click(); device.wait(Until.hasObject(By.textStartsWith("Skip")), 2_000)
        device.findObject(By.textStartsWith("Skip"))?.click()
    }
    device.wait(Until.hasObject(By.text("Plan")), 3_000)
    listOf("Plan", "Routines", "Progress", "Today").forEach { tab ->
        device.findObject(By.text(tab))?.click(); device.waitForIdle()
    }
    device.findObject(By.scrollable(true))?.let { it.fling(androidx.test.uiautomator.Direction.DOWN); device.waitForIdle() }
}

/** Writes the app's baseline profile (startup and the main screens). */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule val rule = BaselineProfileRule()
    @Test fun generate() = rule.collect(APP, includeInStartupProfile = true) { journey() }
}

/** Cold start without any profile, and with the app's baseline profile. */
@RunWith(AndroidJUnit4::class)
class StartupBenchmark {
    @get:Rule val rule = MacrobenchmarkRule()
    @Test fun startupWithoutProfile() = startup(CompilationMode.None())
    @Test fun startupWithBaselineProfile() = startup(CompilationMode.Partial(BaselineProfileMode.Require))

    private fun startup(mode: CompilationMode) = rule.measureRepeated(APP, listOf(StartupTimingMetric()), mode,
        StartupMode.COLD, iterations = 10, setupBlock = { pressHome() }) { startActivityAndWait() }
}
