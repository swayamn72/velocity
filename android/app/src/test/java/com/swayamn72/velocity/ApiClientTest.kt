package com.swayamn72.velocity

import com.swayamn72.velocity.core.ApiClient
import com.swayamn72.velocity.core.ApiError
import com.swayamn72.velocity.core.Profile
import com.swayamn72.velocity.core.Reply
import com.swayamn72.velocity.core.ServerAddress
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.asDistance
import com.swayamn72.velocity.design.asRideTime
import com.swayamn72.velocity.design.asSpeed
import com.swayamn72.velocity.design.pictureNumber
import com.swayamn72.velocity.rides.myRides
import com.swayamn72.velocity.rides.ride
import java.io.IOException
import java.time.Duration
import java.util.Locale
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ApiClientTest {
    private val refused = Reply(401, """{"error": "not_logged_in"}""")

    @Test
    fun manyRequestsShareOneNewToken() = runTest {
        var refreshes = 0
        val tokens = MemoryTokenStore("old")
        val api = ApiClient("https://test.invalid", tokens, { request ->
            delay(10)
            when {
                request.url.encodedPath == "/auth/refresh" -> {
                    refreshes += 1
                    assertEquals("""{"refresh_token":"${tokens.token}"}""", request.text)
                    Reply(200, """{"access_token": "$refreshes", "refresh_token": "new$refreshes"}""")
                }
                // The first token stops working at once.
                request.header("Authorization") == "Bearer 1" -> refused
                else -> Reply(200, "[]")
            }
        })
        List(5) { async { api.myRides() } }.awaitAll()
        assertEquals(2, refreshes)
        assertEquals("new2", tokens.token)
    }

    @Test
    fun aLoginThatEndedGoesBackToTheLoginPage() = runTest {
        val tokens = MemoryTokenStore("old")
        val session = Session(ApiClient("https://test.invalid", tokens, { refused }), phone = ::FakePhone)
        session.start()
        assertEquals(Session.State.LoggedOut, session.state)
        assertNull(tokens.token)
    }

    @Test
    fun withoutInternetTheLoginIsKept() = runTest {
        val tokens = MemoryTokenStore("old")
        val session =
            Session(
                ApiClient("https://test.invalid", tokens, { throw IOException("no signal") }),
                phone = ::FakePhone,
            )
        session.start()
        assertEquals(Session.State.Offline, session.state)
        assertEquals("old", tokens.token)
        session.logOut()
        assertNull(tokens.token)
    }

    @Test
    fun strangeRepliesAreNotShownToRiders() = runTest {
        val api = ApiClient("https://test.invalid", MemoryTokenStore("old"), { request ->
            if (request.url.encodedPath == "/auth/refresh") {
                Reply(200, """{"access_token": "a", "refresh_token": "b"}""")
            } else {
                Reply(502, "<html>")
            }
        })
        val error = runCatching { api.get<Profile>("/me") }.exceptionOrNull()
        assertEquals(ApiError.Unavailable, error)
    }

    @Test
    fun loggingInSaysThatThisIsAnAndroidPhone() = runTest {
        val server = FakeServer(loggedIn = false)
        val session = Session(server.api, phone = ::FakePhone)
        session.logIn("google")
        assertEquals("""{"id_token":"google","platform":"android"}""", server.requests[0].text)
        assertTrue(session.profile!!.isComplete)
        assertEquals("b", server.tokens.token)
    }

    @Test
    fun exactPlacesAreOnlyForRidersInTheRide() = runTest {
        val api = FakeServer().api
        val mine = api.ride(FakeServer.HOSTED)
        assertEquals("12 Hill Road", mine.details!!.start.name)
        assertTrue(mine.startsAt.toString().endsWith("T00:30:00.123456Z"))
        val other = api.ride(FakeServer.INVITED)
        assertNull(other.details)
        assertEquals("You're invited", other.statusLabel)
    }

    @Test
    fun onlySafeServerAddressesAreAccepted() {
        assertEquals("https://a.example.com", ServerAddress.parse(" a.example.com/x?y "))
        assertEquals("https://a.example.com:8443", ServerAddress.parse("https://a.example.com:8443"))
        for (bad in listOf("", "http://a.example.com", "nothing", "ftp://a.example.com")) {
            assertNull(bad, ServerAddress.parse(bad))
        }
    }

    @Test
    fun numbersAreWrittenForTheRidersCountry() {
        assertEquals("128 km", 128_400.asDistance(Locale.UK.withCountry("IN")))
        assertEquals("1.4 km", 1_380.asDistance(Locale.UK.withCountry("IN")))
        assertEquals("80 mi", 128_400.asDistance(Locale.US))
        assertEquals("30 km/h", (128_700.0 / 15_300).asSpeed(Locale.UK.withCountry("IN")))
        assertEquals("640 m", 640.asDistance(Locale.UK.withCountry("IN")))
        assertEquals("4 hr 15 min", Duration.ofMinutes(255).asRideTime())
        assertEquals("50 min", Duration.ofMinutes(50).asRideTime())
    }

    @Test
    fun iPhoneAndAndroidChooseTheSamePicture() {
        val id = "6F9619FF-8B86-4D01-B42D-00CF4FC964FF"
        assertEquals(pictureNumber(id, 6), pictureNumber(id.lowercase(), 6))
        // The same number as in the test of the iPhone app.
        assertEquals(1, pictureNumber(id, 6))
    }

    private fun Locale.withCountry(country: String) =
        Locale.Builder().setLocale(this).setRegion(country).build()
}
