package com.swayamn72.velocity

import android.Manifest
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ApplicationProvider
import com.swayamn72.velocity.app.RootScreen
import com.swayamn72.velocity.core.ApiClient
import com.swayamn72.velocity.core.Choices
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.VelocityTheme
import com.swayamn72.velocity.live.CrashRule
import com.swayamn72.velocity.live.Fix
import com.swayamn72.velocity.map.LocalRealMap
import com.swayamn72.velocity.places.Point
import com.swayamn72.velocity.rides.JoinForm
import com.swayamn72.velocity.rides.RideRequest
import com.swayamn72.velocity.rides.Visibility
import java.io.File
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * Opens the pages with made-up data, in light and dark mode, and saves a picture of each in
 * app/build/screens.
 */
@RunWith(RobolectricTestRunner::class)
abstract class ScreenTest(private val mode: String) {
    @get:Rule
    val compose = createComposeRule()

    private val server = FakeServer()
    private val phone = FakePhone()

    private fun open(
        server: FakeServer = this.server, choices: Choices = Choices(), needsHelp: Boolean = false,
    ) {
        shadowOf(ApplicationProvider.getApplicationContext<Application>()).grantPermissions(
            Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.RECORD_AUDIO,
        )
        val session = Session(
            server.api, location = InBandra, choices = choices, phone = { phone },
            openSocket = { DemoSocket(needsHelp) },
        )
        compose.setContent {
            CompositionLocalProvider(LocalRealMap provides false) {
                VelocityTheme(dark = mode == "dark") { RootScreen(session) }
            }
        }
    }

    private fun shows(text: String) =
        hasText(text, substring = true) or hasContentDescription(text, substring = true)

    private fun exists(what: SemanticsMatcher) =
        compose.onAllNodes(what).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(text: String) {
        try {
            compose.waitUntil(8_000) { exists(shows(text)) }
        } catch (error: Throwable) {
            capture("0-stuck")
            throw AssertionError("$text isn't there", error)
        }
    }

    /** Waits for a button with this text or name, scrolls to it and taps it. */
    private fun tap(text: String) = button(text).performClick()

    private fun button(text: String): SemanticsNodeInteraction {
        val button = hasClickAction() and shows(text)
        val start = System.currentTimeMillis()
        while (!exists(button)) {
            // Long pages only make what is on the screen.
            val lists = compose.onAllNodes(hasScrollToNodeAction())
            val count = lists.fetchSemanticsNodes().size
            repeat(count) { ifPossible { lists[it].performScrollToNode(button) } }
            if (System.currentTimeMillis() - start > 8_000) {
                capture("0-stuck")
                throw AssertionError("no button $text")
            }
            compose.mainClock.advanceTimeBy(100)
            Thread.sleep(20)
        }
        val found = compose.onAllNodes(button).onLast()
        ifPossible { found.performScrollTo() }
        moveOffTabs(found)
        return found
    }

    /** The tabs float over the page, so a rider scrolls a bit further to what is behind them. */
    private fun moveOffTabs(button: SemanticsNodeInteraction) {
        val tabs = compose.onAllNodes(hasTestTag("tabs")).fetchSemanticsNodes().firstOrNull()
        val node = button.fetchSemanticsNode()
        val isTab = generateSequence(node) { it.parent }.any { it.id == tabs?.id }
        if (tabs == null || isTab) return
        val hidden = node.boundsInRoot.center.y - tabs.boundsInRoot.top
        if (hidden <= 0) return
        compose.onAllNodes(hasScrollToNodeAction()).onFirst().performTouchInput {
            swipe(center, center - Offset(0f, hidden + 150f), 600)
        }
    }

    /** Not every button is in something that scrolls. */
    private fun ifPossible(work: () -> Unit) = try {
        work()
    } catch (_: AssertionError) {
    }

    private fun type(hint: String, text: String) {
        waitFor(hint)
        compose.onAllNodes(hasSetTextAction() and shows(hint)).onFirst().performTextInput(text)
    }

    private fun back() = tap("Back")

    /** A row whose words depend on who is in the ride. */
    private fun tapRow(tag: String) {
        compose.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasTestTag(tag))
        compose.onNodeWithTag(tag).performClick()
    }

    private fun capture(name: String) {
        compose.waitForIdle()
        val windows = compose.onAllNodes(isRoot())
        val picture = windows[0].captureToImage().asAndroidBitmap()
            .copy(Bitmap.Config.ARGB_8888, true)
        // A question is a window of its own, on top. The test tool can only draw the first one.
        for (window in windows.fetchSemanticsNodes().drop(1)) {
            val view = (window.root as ViewRootForTest).view.rootView
            // Questions are at the bottom, and the crash check fills the screen.
            val top = (picture.height - view.height).toFloat()
            Canvas(picture).run {
                drawColor(Color.argb(90, 0, 0, 0))
                translate(0f, top)
                compose.runOnUiThread { view.draw(this) }
            }
        }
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
        button("Continue").assertIsNotEnabled()
        tap("I am 18 or older")
        button("Continue").assertIsEnabled()
        capture("2-setup")
        tap("Continue")
        waitFor("Hi, Asha")
    }

    @Test
    fun withoutInternet() {
        server.isOffline = true
        open()
        waitFor("Can't connect")
        capture("3-offline")
        server.isOffline = false
        tap("Try again")
        waitFor("Hi, Asha")
    }

    @Test
    fun planning() {
        open()
        waitFor("Lonavala")
        capture("4-home")
        tap("Plan or join a ride")
        waitFor("Create ride")
        button("Create ride").assertIsNotEnabled()
        waitFor("12 Hill Road")
        capture("5-plan")

        tap("Where to?")
        waitFor("Use this place")
        waitFor("12 Hill Road")
        val pin = compose.onNodeWithTag("pin", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val spot = compose.onNodeWithTag("spot", useUnmergedTree = true).getUnclippedBoundsInRoot()
        // The tip of the pin must touch the spot that is saved.
        assertEquals((spot.left + spot.right).value / 2, (pin.left + pin.right).value / 2, 2f)
        assertEquals((spot.top + spot.bottom).value / 2, pin.bottom.value, 2f)
        type("Where to?", "Lonavala")
        waitFor("Pune District")
        capture("6-place-search")
        tap("Pune District")
        waitFor("Use this place")
        capture("7-place")
        tap("Use this place")

        waitFor("88 km")
        capture("8-plan-road")
        tap("Leave at")
        waitFor("When do you leave?")
        capture("9-plan-time")
        tap("Done")
        tap("More riders")
        waitFor("You'd reach Lonavala")
        tap("Who can join")
        tap("Everyone nearby")
        capture("10-who-can-join")
        tap("What you ask riders")
        tap("Phone number")
        capture("11-join-form")
        tap("Done")
        waitFor("Good for")
        tap("Done")
        waitFor("Everyone nearby")
        tap("Create ride")
        waitFor("Invite riders")

        val ride = ApiClient.json.decodeFromString<RideRequest>(server.sent("POST", "/rides")!!)
        assertEquals("Lonavala", ride.title)
        assertEquals("12 Hill Road", ride.start?.name)
        assertEquals("Lonavala", ride.end?.name)
        assertEquals(Visibility.Everyone, ride.visibility)
        assertEquals(11, ride.maxRiders)
        assertEquals(JoinForm(phone = true), ride.joinForm)
    }

    @Test
    fun hosting() {
        open()
        tap("Lonavala")
        waitFor("Start ride")
        capture("13-ride")
        compose.onAllNodes(hasScrollToNodeAction()).onFirst().performTouchInput { swipeUp() }
        capture("61-ride-below")
        tap("want to join")
        waitFor("Approve")
        capture("14-requests")
        tap("Approve")
        compose.waitUntil(8_000) { sentTo(ZOYA) == """{"status":"approved"}""" }
        back()

        tap("Invite riders")
        waitFor("Invited")
        capture("15-invite-riders")
        tap("Invite Rohan")
        compose.waitUntil(8_000) {
            server.sent("POST", "/invites") == """{"user_id":"$ROHAN"}"""
        }
        back()

        tapRow("riders")
        waitFor("Meera")
        capture("16-riders")
        tap("Kabir")
        capture("17-rider-choices")
        tap("Make lead")
        compose.waitUntil(8_000) { sentTo(KABIR) == """{"role":"lead"}""" }
        back()

        tap("Share invite")
        waitFor("K7M2Q")
        capture("18-qr-code")
        tap("Close")
        tap("Start ride")
        capture("19-start")
    }

    private fun sentTo(rider: String) = server.sent("PATCH", "/members/$rider")

    @Test
    fun explore() {
        open()
        tap("Explore")
        waitFor("Alibaug")
        capture("20-explore")
        tap("Filter")
        waitFor("Which rides?")
        capture("21-filter")
        tap("Show rides")
        tap("Fuel, food and repair")
        waitFor("Hill Road Fuel")
        capture("22-nearby")
        tap("Close")

        tap("41 km away")
        waitFor("Hosted by Meera")
        capture("23-ride-outside")
        tap("Ask to join")
        tap("Royal Enfield Himalayan")
        waitFor("Phone with country code")
        button("Send").assertIsNotEnabled()
        type("Phone with country code", "98765 43210")
        tap("I have a valid licence")
        type("Your answer", "Panvel")
        capture("24-join-request")
        tap("Send")
        waitFor("Take back request")
        assertEquals(
            """{"bike_id":"6F9619FF-8B86-4D01-B42D-00CF4FC964F1","answers":{"phone":"+919876543210","has_licence":true,"questions":""" +
                """[{"question":"Where will you meet us?","answer":"Panvel"}]}}""",
            server.sent("POST", "/join"),
        )
    }

    @Test
    fun invitations() {
        open()
        tap("1 invitation")
        waitFor("Kabir invites you")
        capture("60-invitations")
        tap("Breakfast at Karjat")
        waitFor("Join ride")
        capture("25-invited")
        tap("Join ride")
        capture("26-which-bike")
        tap("Not decided")
        compose.waitUntil(8_000) { server.sent("POST", "/join") != null }
        waitFor("Thane station")
        back()

        tap("Plan or join a ride")
        tap("I have a code")
        waitFor("Scan a QR code")
        button("Find ride").assertIsNotEnabled()
        type("Invite code", "k7m2q-x9rtp")
        capture("27-code")
        tap("Find ride")
        waitFor("I can't come")
        back()
        waitFor("Hi, Asha")
    }

    @Test
    fun myRides() {
        open()
        tap("All my rides")
        waitFor("Matheran")
        capture("28-my-rides")
        tap("Lavasa loop")
        waitFor("you rode")
        capture("29-finished")

        tap("Share your ride")
        waitFor("Add a photo")
        capture("45-share")
        back()
        tap("Split the costs")
        waitFor("You pay Kabir")
        capture("46-costs")
        tap("Add what you paid")
        waitFor("Kabir")
        button("Save").assertIsNotEnabled()
        type("Such as breakfast", "Chai")
        type("0", "120.50")
        tap("Kabir")
        capture("47-new-cost")
        tap("Save")
        waitFor("To get even")
        assertEquals(
            """{"title":"Chai","amount":12050,"split_between":["$ASHA"]}""",
            server.sent("POST", "/expenses"),
        )
    }

    /** Opens the live map of the ride to Lonavala. */
    private fun ride(needsHelp: Boolean = false, choices: Choices = Choices()): FakeServer {
        val server = FakeServer(isLive = true)
        open(server, choices, needsHelp)
        tap("Lonavala")
        tap("Open live map")
        waitFor("Turn left")
        return server
    }

    @Test
    fun riding() {
        ride()
        waitFor("Meera is")
        capture("48-live")
        compose.onNodeWithTag("group").performClick()
        waitFor("ahead of you")
        capture("49-group")
        tap("Close")

        tap("Walkie-talkie")
        waitFor("Hold to talk")
        capture("50-walkie")
        // A short tap keeps the microphone on, and the next one turns it off.
        tap("Hold to talk")
        waitFor("You're talking")
        capture("51-talking")
        tap("You're talking")
        waitFor("Hold to talk")
        tap("Turn off walkie-talkie")

        tap("More")
        waitFor("End the ride")
        capture("52-live-more")
        tap("Back to the map")
        tap("Close the map")
        waitFor("Open live map")
    }

    @Test
    fun help() {
        val server = ride(needsHelp = true)
        waitFor("Meera needs help")
        capture("53-someone-needs-help")
        tap("Contacts")
        waitFor("Father")
        capture("54-their-contacts")
        tap("Close")

        tap("Help")
        waitFor("Send help")
        capture("55-help")
        tap("Send help")
        waitFor("Help is asked for")
        waitFor("Nearest hospital")
        capture("56-help-asked")
        tap("I'm OK now")
        waitFor("Turn left")
        assertEquals(true, server.requests.any { it.method == "DELETE" })
    }

    @Test
    fun crash() {
        val server = ride(choices = Choices().also { it[CrashRule.SETTING] = "on" })
        compose.waitUntil(8_000) { phone.onHit != null && phone.onFix != null }
        val now = Instant.now()
        fun ride(speed: Double, second: Long) = compose.runOnUiThread {
            phone.onFix!!(
                Fix(Point(18.85293, 73.27667), 5.0, speed, 162.0, now.plusSeconds(second)),
            )
        }
        ride(12.0, 0)
        compose.runOnUiThread { phone.onHit!!(6.0) }
        for (second in 1L..12L) ride(0.0, second)
        waitFor("Are you OK?")
        capture("57-crash")
        tap("I'm OK")
        waitFor("Turn left")
        assertEquals(null, server.sent("POST", "/signals"))
    }

    @Test
    fun moderation() {
        val server = FakeServer(isModerator = true)
        open(server)
        tap("Profile")
        tap("Settings")
        tap("Review reports")
        waitFor("Kept overtaking")
        capture("58-reports")
        tap("Decide")
        tap("Suspend this rider")
        waitFor("They are logged out")
        capture("59-suspend")
        tap("Suspend")
        compose.waitUntil(8_000) {
            server.sent("POST", "/close") == """{"suspend":true,"delete_post":false}"""
        }
    }

    @Test
    fun crew() {
        open()
        tap("Crew")
        waitFor("Rain all the way up")
        capture("30-crew")
        tap("Like, 42 likes")
        waitFor("Unlike, 43 likes")
        tap("Comments, 2")
        waitFor("That last bend, though!")
        capture("31-comments")
        back()
        tap("New post")
        waitFor("How was the ride?")
        button("Post").assertIsNotEnabled()
        type("How was the ride?", "Chai at Khopoli")
        capture("32-new-post")
        tap("Post")
        compose.waitUntil(8_000) { server.sent("POST", "/posts") != null }

        tap("Friends")
        waitFor("@rohan")
        capture("33-friends")
        tap("Kabir")
        waitFor("390 Adventure")
        capture("34-rider")
        tap("Follow")
        back()

        tap("Clubs")
        waitFor("Mumbai Coast Riders")
        capture("35-clubs")
        tap("Mumbai Coast Riders")
        waitFor("Plan a club ride")
        capture("36-club")
    }

    @Test
    fun profile() {
        open()
        tap("Profile")
        waitFor("Royal Enfield")
        waitFor("XP to level 8")
        capture("37-profile")
        for ((name, text, picture) in listOf(
            Triple("Level", "How you earn XP", "38-level"),
            Triple("Badges", "1,000 km", "39-badges"),
            Triple("Himalayan", "Due dates", "40-bike"),
            Triple("Edit profile", "Username", "41-edit-profile"),
            Triple("Emergency contacts", "Mother", "42-contacts"),
            Triple("Add a bike", "Engine size in cc", "43-add-bike"),
        )) {
            tap(name)
            waitFor(text)
            capture(picture)
            tap(if (exists(hasClickAction() and hasContentDescription("Back"))) "Back" else "Close")
            waitFor("Royal Enfield")
        }
        tap("Settings")
        waitFor("Blocked riders")
        capture("44-settings")
        tap("Log out")
        tap("Log out")
        waitFor("Continue with Google")
    }

    companion object {
        private const val ASHA = "6F9619FF-8B86-4D01-B42D-00CF4FC964FF"
        private const val KABIR = "6F9619FF-8B86-4D01-B42D-00CF4FC964E1"
        private const val ROHAN = "6F9619FF-8B86-4D01-B42D-00CF4FC964E3"
        private const val ZOYA = "6F9619FF-8B86-4D01-B42D-00CF4FC964E4"
    }
}

// Two classes, so that Gradle can run them at the same time.

class LightScreenTest : ScreenTest("light")

class DarkScreenTest : ScreenTest("dark")
