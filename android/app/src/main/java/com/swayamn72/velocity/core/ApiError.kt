package com.swayamn72.velocity.core

sealed class ApiError : Exception() {
    /** The backend refused, with one of the short names in docs/api.md. */
    data class Refused(val name: String) : ApiError()

    /** No connection, or it was too slow. */
    data object Offline : ApiError() {
        private fun readResolve(): Any = Offline
    }

    /** The internet works, but our server is off or being updated. */
    data object Unavailable : ApiError() {
        private fun readResolve(): Any = Unavailable
    }

    /** A reply this version of the app doesn't understand. */
    data object Unexpected : ApiError() {
        private fun readResolve(): Any = Unexpected
    }

    companion object {
        val NotLoggedIn = Refused("not_logged_in")
    }
}

/** An error whose text can be shown to the rider as it is. */
class RiderError(override val message: String) : Exception(message)

/** What the rider sees. */
val Throwable.riderMessage: String
    get() = when (this) {
        is RiderError -> message
        is ApiError.Offline -> "Can't connect. Check your internet connection."
        is ApiError.Unavailable ->
            "Velocity isn't available right now. Please try again in a few minutes."
        is ApiError.Refused -> when (name) {
            "invalid_request" -> "Something you entered can't be used. Please check it."
            "invalid_google_token" -> "Google login didn't work. Please try again."
            "not_found" -> "This isn't available any more."
            "suspended" -> "This account is suspended, because riders reported it."
            "ride_full" -> "This ride is full."
            "cannot_join" -> "Your request was declined, so you can't ask again."
            "join_form_changed" ->
                "The host changed the questions. Open the ride again, then try once more."
            "wrong_ride_state" -> "The ride has changed in the meantime. Please open it again."
            "too_many_rides" -> "You can host up to 20 rides at a time."
            "already_asked" ->
                "This rider has already asked to join. You can approve them on the page of the ride."
            "too_many_invites" ->
                "You've invited a lot of riders today. Please try again tomorrow."
            "too_many_requests" -> "That was a lot at once. Please wait a minute."
            "not_logged_in" -> "Please log in again."
            "invalid_phone" ->
                "Enter the phone number with country code, such as +91 98765 43210."
            "invalid_username" -> "A username has 3 to 20 letters, numbers or _."
            "username_taken" -> "Someone else has this username. Please try another."
            "too_many_bikes" -> "You can add up to 10 bikes."
            "no_route" -> "There is no road between these places."
            "maps_unavailable" ->
                "Places and roads aren't available right now. Please try again in a few minutes."
            "too_many_posts" -> "You've posted a lot today. Please try again tomorrow."
            "too_many_clubs" -> "You can own up to 5 clubs."
            "club_full" -> "This club is full."
            "too_many_expenses" -> "A ride can have up to 100 costs."
            "too_many_reports" -> "You've sent many reports today. Please try again tomorrow."
            else -> "Something went wrong. Please try again."
        }
        else -> "Something went wrong. Please try again."
    }
