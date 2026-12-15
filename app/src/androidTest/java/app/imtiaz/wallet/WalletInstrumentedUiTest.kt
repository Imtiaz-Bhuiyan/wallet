package app.imtiaz.wallet

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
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
    fun navigateMajorScreensAndCaptureScreenshots() {
        composeRule.waitForIdle()
        captureScreenshot("01_home_dark")

        // Open Add Transaction bottom sheet
        composeRule.onNodeWithContentDescription("Add transaction").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("New Transaction").assertIsDisplayed()
        captureScreenshot("02_add_transaction_dark")

        // Close sheet via back press
        composeRule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()

        // Activity screen
        composeRule.onNodeWithContentDescription("Activity").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Activity").assertIsDisplayed()
        captureScreenshot("03_activity_dark")

        // Analytics screen
        composeRule.onNodeWithContentDescription("Analytics").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Analytics").assertIsDisplayed()
        captureScreenshot("04_analytics_dark")

        // More hub
        composeRule.onNodeWithContentDescription("More").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Auto Capture").assertIsDisplayed()
        captureScreenshot("05_more_dark")

        // Open Auto Capture
        composeRule.onNodeWithText("Auto Capture").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Parser Lab").assertIsDisplayed()
        captureScreenshot("06_autocapture_dark")
    }

    private fun captureScreenshot(name: String) {
        runCatching {
            val bmp = composeRule.onRoot().captureToImage().asAndroidBitmap()
            val dir = File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null), "screenshots").apply { mkdirs() }
            FileOutputStream(File(dir, "$name.png")).use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 95, out)
            }
            assertThat(File(dir, "$name.png").length()).isGreaterThan(0L)
        }
    }
}
