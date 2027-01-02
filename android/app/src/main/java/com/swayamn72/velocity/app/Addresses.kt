package com.swayamn72.velocity.app

import kotlinx.serialization.Serializable

/**
 * The addresses of the pages. A page opens another one with `open(RiderPage(id))`, and
 * [RootScreen] decides what is shown there.
 */
@Serializable
sealed interface Address

// The first page of each tab

@Serializable
data object HomeTab : Address

@Serializable
data object ExploreTab : Address

@Serializable
data object CrewTab : Address

@Serializable
data object ProfileTab : Address

// Rides

@Serializable
data object MyRides : Address

/** Planning a new ride. With a club, its members can see it. */
@Serializable
data class Plan(val club: String? = null, val clubName: String? = null) : Address

@Serializable
data object JoinWithCode : Address

/** With a code, it also works for a private ride that this rider isn't in yet. */
@Serializable
data class RidePage(val id: String? = null, val code: String? = null) : Address

@Serializable
data class EditRide(val id: String) : Address

@Serializable
data class RidersPage(val ride: String) : Address

@Serializable
data class Answers(val ride: String, val rider: String) : Address

@Serializable
data class Requests(val ride: String) : Address

@Serializable
data class InviteRiders(val ride: String) : Address

@Serializable
data class InviteQr(val title: String, val text: String, val code: String) : Address

@Serializable
data class LivePage(val ride: String) : Address

/** Who paid what on a finished ride. */
@Serializable
data class CostsPage(val ride: String) : Address

@Serializable
data class NewCostForm(val ride: String) : Address

/** A picture of a finished ride to share. */
@Serializable
data class RecapPage(val ride: String) : Address

/** Who to call for a rider who asked for help. */
@Serializable
data class RiderContacts(val ride: String, val rider: String, val name: String) : Address

// Crew

@Serializable
data class RiderPage(val id: String) : Address

@Serializable
data object Followers : Address

@Serializable
data class PostPage(val id: String) : Address

@Serializable
data object WritePost : Address

@Serializable
data class ClubPage(val id: String) : Address

/** Without an ID it is a new club. */
@Serializable
data class ClubForm(val id: String? = null) : Address

@Serializable
data class Report(
    val rider: String,
    val name: String,
    val ride: String? = null,
    val post: String? = null,
    /** What they wrote. It is added to the report, so a moderator can read it. */
    val quote: String? = null,
) : Address

// Garage

@Serializable
data object EditProfile : Address

@Serializable
data object NewBike : Address

@Serializable
data class BikePage(val id: String) : Address

@Serializable
data object LevelPage : Address

@Serializable
data object BadgesPage : Address

@Serializable
data object Contacts : Address

@Serializable
data class ContactForm(val slot: Int) : Address

@Serializable
data object Settings : Address

@Serializable
data object BlockedRiders : Address

/** Only for moderators. */
@Serializable
data object Moderation : Address
