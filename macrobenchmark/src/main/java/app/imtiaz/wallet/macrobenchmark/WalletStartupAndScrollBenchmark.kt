package app.imtiaz.wallet.macrobenchmark

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Reproducible Macrobenchmark suite for Wallet 3.0.
 * Strictly asserts that target populated screens and controls are reached — fails if missing.
 */
@RunWith(AndroidJUnit4::class)
class WalletStartupAndScrollBenchmark {

    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    private val targetPackage = "app.imtiaz.wallet.v2"

    @Test
    fun coldStartup() = benchmarkRule.measureRepeated(
        packageName = targetPackage,
        metrics = listOf(StartupTimingMetric()),
        iterations = 5,
        startupMode = StartupMode.COLD,
        compilationMode = CompilationMode.Partial()
    ) {
        pressHome()
        startActivityAndWait()
        val addBtn = device.wait(Until.findObject(By.desc("Add transaction")), 5_000)
        assertNotNull("Expected Home dashboard with Add transaction FAB after cold start", addBtn)
    }

    @Test
    fun scrollActivityHistory() = benchmarkRule.measureRepeated(
        packageName = targetPackage,
        metrics = listOf(FrameTimingMetric()),
        iterations = 5,
        startupMode = StartupMode.WARM,
        compilationMode = CompilationMode.Partial(),
        setupBlock = {
            pressHome()
            startActivityAndWait()
            val activityTab = device.wait(Until.findObject(By.desc("Activity")), 5_000)
            assertNotNull("Activity navigation tab must be visible", activityTab)
            activityTab.click()
            assertTrue("Activity screen title must load", device.wait(Until.hasObject(By.text("Activity")), 5_000))
        }
    ) {
        val list = device.wait(Until.findObject(By.scrollable(true)), 3_000)
        assertNotNull("Expected scrollable Activity list", list)
        list.setGestureMargin(device.displayWidth / 5)
        repeat(3) { list.fling(Direction.DOWN) }
        repeat(2) { list.fling(Direction.UP) }
    }

    @Test
    fun homeAnalyticsAndTransactionEditor() = benchmarkRule.measureRepeated(
        packageName = targetPackage,
        metrics = listOf(FrameTimingMetric()),
        iterations = 3,
        startupMode = StartupMode.WARM,
        compilationMode = CompilationMode.Partial(),
        setupBlock = {
            pressHome()
            startActivityAndWait()
            assertNotNull(device.wait(Until.findObject(By.desc("Analytics")), 5_000))
        }
    ) {
        val analyticsTab = device.findObject(By.desc("Analytics"))
        assertNotNull("Analytics tab must exist", analyticsTab)
        analyticsTab.click()
        assertTrue("Analytics screen must render", device.wait(Until.hasObject(By.text("Analytics")), 5_000))

        val addBtn = device.findObject(By.desc("Add transaction"))
        assertNotNull("Central + Add transaction button must exist", addBtn)
        addBtn.click()
        assertTrue("Transaction editor sheet must open", device.wait(Until.hasObject(By.text("New Transaction")), 5_000))
        device.pressBack()
    }
}
