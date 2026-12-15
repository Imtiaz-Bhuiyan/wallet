package app.imtiaz.wallet

import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

@RunWith(AndroidJUnit4::class)
class WalletInstrumentedUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun navigateMajorScreensInDarkAndLightModesAndCaptureScreenshots() {
        waitForContentDescription("Add transaction")
        captureDeviceScreenshot("01_home_dark")

        // Open Add Transaction bottom sheet
        composeRule.onNodeWithContentDescription("Add transaction").performClick()
        waitForText("New Transaction")
        captureDeviceScreenshot("02_add_transaction_dark")

        // Close sheet via back press
        composeRule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitForContentDescription("Activity")

        // Activity screen
        composeRule.onNodeWithContentDescription("Activity").performClick()
        waitForText("Activity")
        captureDeviceScreenshot("03_activity_dark")

        // Analytics screen
        composeRule.onNodeWithContentDescription("Analytics").performClick()
        waitForText("Analytics")
        captureDeviceScreenshot("04_analytics_dark")

        // More hub
        composeRule.onNodeWithContentDescription("More").performClick()
        waitForText("Auto Capture")
        captureDeviceScreenshot("05_more_dark")

        // Open Auto Capture
        composeRule.onNodeWithText("Auto Capture").performClick()
        waitForText("Parser Lab")
        captureDeviceScreenshot("06_autocapture_dark")

        // Return to More -> Appearance -> Switch to Light Mode
        composeRule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitForText("Appearance")
        composeRule.onNodeWithText("Appearance").performClick()
        waitForText("THEME MODE")
        composeRule.onNodeWithText("Light").performClick()
        composeRule.waitForIdle()
        captureDeviceScreenshot("07_appearance_light")

        // Return to Home in Light Mode
        composeRule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitForContentDescription("Home")
        composeRule.onNodeWithContentDescription("Home").performClick()
        composeRule.waitForIdle()
        captureDeviceScreenshot("08_home_light")
    }

    private fun waitForContentDescription(desc: String) {
        composeRule.waitUntil(timeoutMillis = 15_000L) {
            runCatching {
                composeRule.onAllNodesWithContentDescription(desc).fetchSemanticsNodes().isNotEmpty()
            }.getOrDefault(false)
        }
        composeRule.waitForIdle()
    }

    private fun waitForText(text: String) {
        composeRule.waitUntil(timeoutMillis = 15_000L) {
            runCatching {
                composeRule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
            }.getOrDefault(false)
        }
        composeRule.waitForIdle()
    }

    private fun captureDeviceScreenshot(name: String) {
        Thread.sleep(450)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val bmp = instrumentation.uiAutomation.takeScreenshot()
        assertThat(bmp).isNotNull()
        val dir = File(instrumentation.targetContext.getExternalFilesDir(null), "screenshots").apply { mkdirs() }
        val file = File(dir, "$name.png")
        FileOutputStream(file).use { out ->
            bmp!!.compress(Bitmap.CompressFormat.PNG, 92, out)
        }
        assertThat(file.length()).isGreaterThan(0L)
    }
}
