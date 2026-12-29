package com.swayamn72.velocity

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.swayamn72.velocity.app.RootScreen
import com.swayamn72.velocity.core.ApiClient
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.VelocityTheme
import com.swayamn72.velocity.rides.JoinForm
import com.swayamn72.velocity.rides.RideRequest
import java.io.File
import org.junit.Assert.assertEquals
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
        val session = Session(server.api, places = TestPlaces)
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
    fun newRide() {
        val server = FakeServer()
        open(server)
        waitFor("New ride")
        compose.onNodeWithText("New ride").performClick()
        compose.onNodeWithText("Save").assertIsNotEnabled()
        compose.onNodeWithText("Title, such as Sunday coffee run").performTextInput("Coffee")

        compose.onNodeWithText("Start").performClick()
        capture("9-place")
        compose.onNodeWithText("Search for a place").performTextInput("Tiger")
        compose.onNodeWithText("Tiger").performImeAction()
        waitFor("Tiger Hill")
        capture("10-place-results")
        compose.onNodeWithText("Tiger Hill").performClick()
        for (place in listOf("Add a stop", "Destination")) {
            compose.onNodeWithText(place).performClick()
            compose.onNodeWithText("Search for a place").performTextInput("Tiger")
            compose.onNodeWithText("Tiger").performImeAction()
            waitFor("Tiger Point Cafe")
            compose.onNodeWithText("Tiger Point Cafe").performClick()
        }
        capture("11-new-ride")
        compose.onNodeWithText("Starts").performClick()
        waitFor("Next")
        compose.onNodeWithText("Next").performClick()
        waitFor("OK")
        compose.onNodeWithText("OK").performClick()

        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Join form"))
        compose.onNodeWithText("Join form").performClick()
        compose.onNodeWithText("Phone number").performClick()
        capture("12-join-form")
        compose.onNodeWithContentDescription("Back").performClick()
        waitFor("Phone")
        compose.onNodeWithText("Save").performClick()

        waitFor("12 Hill Road")
        val sent = server.requests.single { it.method == "POST" && it.url.encodedPath == "/rides" }
        val ride = ApiClient.json.decodeFromString<RideRequest>(sent.text)
        assertEquals("Coffee", ride.title)
        assertEquals("Tiger Hill", ride.start?.name)
        assertEquals(listOf("Tiger Point Cafe"), ride.stops?.map { it.name })
        assertEquals("Tiger Point Cafe", ride.end?.name)
        assertEquals(JoinForm(phone = true), ride.joinForm)
    }

    @Test
    fun findAndAskToJoin() {
        val server = FakeServer()
        open(server)
        waitFor("Find")
        compose.onNodeWithText("Find").performClick()
        waitFor("Matheran morning")
        capture("13-find")
        compose.onNodeWithText("Matheran morning").performClick()
        waitFor("Hosted by Meera")
        capture("14-ride-outside")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Ask to join"))
        compose.onNodeWithText("Ask to join").performClick()
        compose.onNodeWithText("Send").assertIsNotEnabled()
        compose.onNodeWithText("Phone with country code").performTextReplacement("+91 98765 43210")
        compose.onNodeWithText("I have a valid licence").performClick()
        compose.onNodeWithText("Your answer").performTextInput("Panvel")
        capture("15-join-request")
        compose.onNodeWithText("Send").performClick()
        waitFor("Waiting for the host to answer")
        // The ride was opened from Find, so that tab stays the chosen one.
        compose.onNodeWithText("Find").assertIsSelected()
        val sent = server.requests.last { it.url.encodedPath == "/rides/found/join" }
        assertEquals(
            """{"answers":{"phone":"+919876543210","has_licence":true,"questions":""" +
                """[{"question":"Where will you meet us?","answer":"Panvel"}]}}""",
            sent.text,
        )
    }

    @Test
    fun hosting() {
        val server = FakeServer()
        open(server)
        waitFor("Sunday coffee run")
        compose.onNodeWithText("Sunday coffee run").performClick()
        waitFor("Start ride")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Requests to join"))
        compose.onNodeWithText("Requests to join").performClick()
        waitFor("Approve")
        capture("16-requests")
        compose.onNodeWithText("Approve").performClick()
        waitFor("Nobody is waiting.")
        assertEquals("""{"status":"approved"}""", server.requests.last().text)
        compose.onNodeWithContentDescription("Back").performClick()

        waitFor("Invite riders")
        compose.onNodeWithText("Invite riders").performClick()
        waitFor("Zoya")
        capture("17-invite-riders")
        compose.onNodeWithText("Invite").performClick()
        compose.waitUntil { server.requests.any { it.text == ROHAN } }
        compose.onNodeWithContentDescription("Back").performClick()

        waitFor("Show QR code")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Show QR code"))
        compose.onNodeWithText("Show QR code").performClick()
        waitFor("K7M2QX9RTP")
        capture("18-qr-code")
        compose.onNodeWithContentDescription("Back").performClick()

        waitFor("Show QR code")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Cancel ride"))
        capture("19-host-tools")
        compose.onNodeWithContentDescription("Options for Kabir").performClick()
        compose.onNodeWithText("Remove from ride").assertExists()
        compose.onNodeWithText("Make lead").performClick()
        compose.waitUntil { server.requests.any { it.text == """{"role":"lead"}""" } }
    }

    @Test
    fun joinWithACode() {
        open(FakeServer())
        waitFor("Join")
        compose.onNodeWithText("Join").performClick()
        compose.onNodeWithText("Type a code").performClick()
        compose.onNodeWithText("Find ride").assertIsNotEnabled()
        compose.onNodeWithText("Invite code").performTextInput("k7m2q-x9rtp")
        compose.onNodeWithText("Find ride").performClick()
        waitFor("Kabir invites you to this ride.")
        compose.onNodeWithText("I can't come").assertExists()
        capture("20-invited")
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
        private const val ROHAN = """{"user_id":"6F9619FF-8B86-4D01-B42D-00CF4FC964E3"}"""

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun modes() = listOf("light", "dark")
    }
}
