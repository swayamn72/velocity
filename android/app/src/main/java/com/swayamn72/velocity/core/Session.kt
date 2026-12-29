package com.swayamn72.velocity.core

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.swayamn72.velocity.places.NoPlaces
import com.swayamn72.velocity.places.PlaceFinder
import com.swayamn72.velocity.rides.InviteCode

/** Who is logged in. Screens read it, and update by themselves when it changes. */
class Session(
    val api: ApiClient,
    private val server: ServerAddress? = null,
    val places: PlaceFinder = NoPlaces,
    val choices: Choices = Choices(),
) {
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

    /** From a QR code that was opened outside the app. */
    var inviteToOpen by mutableStateOf<InviteCode?>(null)

    init {
        api.onLoggedOut = ::showLogin
    }

    private fun showLogin() {
        // Another rider may log in on this phone.
        choices.myPhone = null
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
        api.logOut()
        showLogin()
    }

    suspend fun reload() {
        state = State.LoggedIn(api.get("/me"))
    }

    suspend fun save(name: String, confirmAge: Boolean = false) {
        val changes = ProfileChanges(name, ageConfirmed = if (confirmAge) true else null)
        state = State.LoggedIn(api.send("PATCH", "/me", changes))
    }

    /** Only for test versions of the app. */
    suspend fun changeServer(address: String) {
        server?.save(address)
        api.baseUrl = address
        start()
    }
}
