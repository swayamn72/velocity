package com.swayamn72.velocity

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.swayamn72.velocity.app.RootScreen
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.VelocityTheme
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner

/**
 * Opens the screens with made-up data, in light and dark mode, and saves a picture of each in
 * app/build/screens.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
class ScreenTest(private val mode: String) {
    @get:Rule
    val compose = createComposeRule()

    private fun open(server: FakeServer) {
        val session = Session(server.api)
        compose.setContent { VelocityTheme(dark = mode == "dark") { RootScreen(session) } }
    }

    private fun waitFor(text: String) = compose.waitUntil(5_000) {
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }

    private fun capture(name: String) {
        val picture = compose.onRoot().captureToImage().asAndroidBitmap()
        val file = File(System.getProperty("screens")!!, "$name-$mode.png")
        file.parentFile!!.mkdirs()
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun login() {
        open(FakeServer(loggedIn = false))
        waitFor("Continue with Google")
        capture("1-login")
    }

    @Test
    fun setupNeedsAnAdult() {
        open(FakeServer(isNew = true))
        waitFor("Welcome")
        compose.onNodeWithText("Continue").assertIsNotEnabled()
        compose.onNodeWithText("I am 18 or older").performClick()
        compose.onNodeWithText("Continue").assertIsEnabled()
        capture("2-setup")
        compose.onNodeWithText("Continue").performClick()
        waitFor("Hi, Asha")
    }

    @Test
    fun withoutInternet() {
        val server = FakeServer().apply { isOffline = true }
        open(server)
        waitFor("Can't connect")
        capture("8-offline")
        server.isOffline = false
        compose.onNodeWithText("Try again").performClick()
        waitFor("Hi, Asha")
    }

    @Test
    fun ridesAndProfile() {
        open(FakeServer())
        waitFor("Sunday coffee run")
        capture("3-rides")
        compose.onNodeWithText("Sunday coffee run").performClick()
        waitFor("12 Hill Road")
        capture("4-ride")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Meera"))
        capture("5-ride-riders")
        compose.onNodeWithContentDescription("Back").performClick()

        waitFor("Hi, Asha")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Lavasa loop"))
        capture("6-rides-below")
        compose.onNodeWithText("Profile").performClick()
        waitFor("@asharides")
        capture("7-profile")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Log out"))
        compose.onNodeWithText("Log out").performClick()
        waitFor("Continue with Google")
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun modes() = listOf("light", "dark")
    }
}
