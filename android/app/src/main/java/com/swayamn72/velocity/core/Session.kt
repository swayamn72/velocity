package com.swayamn72.velocity.core

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.swayamn72.velocity.live.DistanceLog
import com.swayamn72.velocity.live.LiveRide
import com.swayamn72.velocity.live.LiveSocket
import com.swayamn72.velocity.live.PhoneSocket
import com.swayamn72.velocity.live.RidePhone
import com.swayamn72.velocity.places.LocationFinder
import com.swayamn72.velocity.places.NoLocation
import com.swayamn72.velocity.rides.InviteCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.Request

/** Who is logged in. Screens read it, and update by themselves when it changes. */
class Session(
    val api: ApiClient,
    private val server: ServerAddress? = null,
    val location: LocationFinder = NoLocation,
    val choices: Choices = Choices(),
    /** Makes what a live ride needs from the phone. */
    private val phone: () -> RidePhone,
    private val openSocket: (Request) -> LiveSocket = ::PhoneSocket,
    alarms: Reminders.Alarms = Reminders.Alarms { _, _ -> },
) {
    val reminders = Reminders(choices, alarms)

    sealed interface State {
        data object Loading : State

        /** There is a saved login, but the backend can't be reached. */
        data object Offline : State
        data object LoggedOut : State
        data class LoggedIn(val profile: Profile) : State
    }

    var state by mutableStateOf<State>(State.Loading)
        private set

    val profile get() = (state as? State.LoggedIn)?.profile

    /** The live ride this phone is connected to, if any. */
    var live by mutableStateOf<LiveRide?>(null)
        private set

    /** For work that goes on when its page is closed. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** From a QR code that was opened outside the app. */
    var inviteToOpen by mutableStateOf<InviteCode?>(null)

    init {
        api.onLoggedOut = ::showLogin
    }

    private fun showLogin() {
        live?.stop()
        live = null
        // Another rider may log in on this phone.
        choices.myPhone = null
        choices[DistanceLog.KEY] = null
        reminders.clear()
        state = State.LoggedOut
    }

    /** Continues where the rider left off. */
    suspend fun start() {
        state = State.Loading
        if (!api.hasLogin()) {
            state = State.LoggedOut
            return
        }
        try {
            reload()
        } catch (error: ApiError) {
            state = if (error == ApiError.NotLoggedIn) State.LoggedOut else State.Offline
        }
    }

    suspend fun logIn(googleIdToken: String) {
        api.logIn(googleIdToken)
        reload()
    }

    suspend fun logOut() {
        live?.stop()
        api.logOut()
        showLogin()
    }

    suspend fun reload() {
        state = State.LoggedIn(api.get("/me"))
    }

    /** Opens the live map of a ride. Going back to the same one doesn't start again. */
    fun goLive(ride: String) {
        val me = profile ?: return
        if (live?.rideId == ride && live?.isOver == false) return
        live?.stop()
        live = LiveRide(ride, me.id, api, choices, phone(), scope, openSocket = openSocket)
            .also { it.start() }
    }

    /** Sends the distance of rides that ended without signal. */
    fun sendDistances() {
        scope.launch { DistanceLog(choices).sendAll(api) }
    }

    suspend fun save(name: String, confirmAge: Boolean = false) {
        change(ProfileChanges(name, ageConfirmed = if (confirmAge) true else null))
    }

    /** Without a username the old one stays. */
    suspend fun save(name: String, username: String?) = change(ProfileChanges(name, username))

    private suspend fun change(changes: ProfileChanges) {
        state = State.LoggedIn(api.send("PATCH", "/me", changes))
    }

    /** Empty brings back the helmet. */
    suspend fun setPhoto(id: String?) {
        if (id == null) api.run("DELETE", "/me/photo")
        else api.request("PUT", "/me/photo", api.encode(mapOf("photo_id" to id)))
        reload()
    }

    suspend fun addBike(make: String, model: String, engineCc: Int?) {
        api.request("POST", "/me/bikes", api.encode(NewBike(make, model, engineCc)))
        reload()
    }

    suspend fun removeBike(bike: Bike) {
        api.run("DELETE", "/me/bikes/${bike.id}")
        reload()
    }

    suspend fun setContact(slot: Int, name: String, phone: String) {
        // People write numbers with spaces and dashes. The backend wants only + and digits.
        val digits = phone.filter { it == '+' || it.isDigit() }
        api.request(
            "PUT", "/me/contacts/$slot", api.encode(mapOf("name" to name, "phone" to digits)),
        )
        reload()
    }

    suspend fun removeContact(contact: Contact) {
        api.run("DELETE", "/me/contacts/${contact.slot}")
        reload()
    }

    suspend fun deleteAccount() {
        api.run("DELETE", "/me")
        api.forget()
        showLogin()
    }

    /** Only for test versions of the app. */
    suspend fun changeServer(address: String) {
        server?.save(address)
        api.baseUrl = address
        start()
    }
}
