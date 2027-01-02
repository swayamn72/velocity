package com.swayamn72.velocity.app

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.swayamn72.velocity.R
import com.swayamn72.velocity.core.Loading
import com.swayamn72.velocity.core.Profile
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.crew.ClubFormScreen
import com.swayamn72.velocity.crew.ClubScreen
import com.swayamn72.velocity.crew.CrewScreen
import com.swayamn72.velocity.crew.FollowersScreen
import com.swayamn72.velocity.crew.RiderScreen
import com.swayamn72.velocity.design.AsyncGoButton
import com.swayamn72.velocity.design.LocalTabs
import com.swayamn72.velocity.design.Nothing
import com.swayamn72.velocity.design.Tab
import com.swayamn72.velocity.design.Tabs
import com.swayamn72.velocity.design.Theme
import com.swayamn72.velocity.design.Waiting
import com.swayamn72.velocity.explore.ExploreScreen
import com.swayamn72.velocity.garage.BadgesScreen
import com.swayamn72.velocity.garage.BikeScreen
import com.swayamn72.velocity.garage.ContactFormScreen
import com.swayamn72.velocity.garage.ContactsScreen
import com.swayamn72.velocity.garage.EditProfileScreen
import com.swayamn72.velocity.garage.GarageScreen
import com.swayamn72.velocity.garage.LevelScreen
import com.swayamn72.velocity.garage.NewBikeScreen
import com.swayamn72.velocity.garage.SettingsScreen
import com.swayamn72.velocity.home.HomeScreen
import com.swayamn72.velocity.home.MyRidesScreen
import com.swayamn72.velocity.live.CrashCheck
import com.swayamn72.velocity.live.LiveScreen
import com.swayamn72.velocity.live.RiderContactsScreen
import com.swayamn72.velocity.login.LoginScreen
import com.swayamn72.velocity.login.SetupScreen
import com.swayamn72.velocity.login.changesServerWhenHeld
import com.swayamn72.velocity.posts.LocalPhotos
import com.swayamn72.velocity.posts.NewPostScreen
import com.swayamn72.velocity.posts.Photos
import com.swayamn72.velocity.posts.PostScreen
import com.swayamn72.velocity.rides.AnswersScreen
import com.swayamn72.velocity.rides.CostsScreen
import com.swayamn72.velocity.rides.EditRideScreen
import com.swayamn72.velocity.rides.InviteCode
import com.swayamn72.velocity.rides.InviteQrScreen
import com.swayamn72.velocity.rides.InviteRidersScreen
import com.swayamn72.velocity.rides.JoinWithCodeScreen
import com.swayamn72.velocity.rides.NewCostScreen
import com.swayamn72.velocity.rides.PlanScreen
import com.swayamn72.velocity.rides.RecapScreen
import com.swayamn72.velocity.rides.RequestsScreen
import com.swayamn72.velocity.rides.RideScreen
import com.swayamn72.velocity.rides.RidersScreen
import com.swayamn72.velocity.safety.BlockedRidersScreen
import com.swayamn72.velocity.safety.ModerationScreen
import com.swayamn72.velocity.safety.ReportScreen

/** Decides which part of the app to show. */
@Composable
fun RootScreen(session: Session) {
    LaunchedEffect(session) {
        if (session.state == Session.State.Loading) session.start()
        if (session.profile != null) session.sendDistances()
    }
    val photos = remember(session) { Photos(session.api) }
    CompositionLocalProvider(LocalPhotos provides photos) {
        when (val state = session.state) {
            Session.State.Loading -> Box(
                Modifier.fillMaxSize().background(Theme.colours.page), contentAlignment = Alignment.Center,
            ) { Waiting() }
            Session.State.Offline -> OfflineScreen(session)
            Session.State.LoggedOut -> LoginScreen(session)
            is Session.State.LoggedIn ->
                if (state.profile.isComplete) MainScreen(session) else SetupScreen(session)
        }
    }
}

@Composable
private fun OfflineScreen(session: Session) {
    Box(
        Modifier.fillMaxSize().background(Theme.colours.page).padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.changesServerWhenHeld(session)) {
            Nothing(R.drawable.ic_wifi_off, "Can't connect", "Check your internet connection.") {
                AsyncGoButton("Try again") { session.start() }
            }
        }
    }
}

/** The four tabs, and every page that can open on top of them. */
@Composable
private fun MainScreen(session: Session) {
    val navigation = rememberNavController()
    val back: () -> Unit = { navigation.popBackStack() }
    val open: (Address) -> Unit = { navigation.navigate(it) }
    session.inviteToOpen?.let { code ->
        LaunchedEffect(code) {
            session.inviteToOpen = null
            open(RidePage(code = code.text))
        }
    }
    NavHost(
        navigation,
        startDestination = HomeTab,
        enterTransition = { fadeIn(tween(180)) },
        exitTransition = { fadeOut(tween(180)) },
    ) {
        tabs(session, navigation, open)
        ridePages(session, navigation, open, back)
        livePages(session, open, back)
        crewPages(session, navigation, open, back)
        garagePages(session, open, back)
    }
    CrashCheck(session.live)
}

private fun NavGraphBuilder.tabs(
    session: Session, navigation: NavController, open: (Address) -> Unit,
) {
    fun openTab(tab: Tab) {
        val address: Address = when (tab) {
            Tab.Home -> HomeTab
            Tab.Explore -> ExploreTab
            Tab.Crew -> CrewTab
            Tab.Profile -> ProfileTab
        }
        // Each tab stays as it was. Going back always ends at the first one.
        navigation.navigate(address) {
            popUpTo(navigation.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    @Composable
    fun InTab(tab: Tab, content: @Composable () -> Unit) {
        val tabs = remember { Tabs(tab, ::openTab) { open(Plan()) } }
        CompositionLocalProvider(LocalTabs provides tabs, content)
    }
    composable<HomeTab> { InTab(Tab.Home) { HomeScreen(session, open) } }
    composable<ExploreTab> { InTab(Tab.Explore) { ExploreScreen(session, open) } }
    composable<CrewTab> { InTab(Tab.Crew) { CrewScreen(session, open) } }
    composable<ProfileTab> { InTab(Tab.Profile) { GarageScreen(session, open) } }
}

private fun NavGraphBuilder.ridePages(
    session: Session, navigation: NavController, open: (Address) -> Unit, back: () -> Unit,
) {
    composable<MyRides> { MyRidesScreen(session, open, back) }
    composable<Plan> { entry ->
        val plan = entry.toRoute<Plan>()
        PlanScreen(session, plan.club, plan.clubName, back, { open(JoinWithCode) }) { ride ->
            back()
            open(RidePage(ride.id))
        }
    }
    composable<JoinWithCode> {
        JoinWithCodeScreen(back) { code ->
            // The planner is behind it, so that goes too.
            navigation.popBackStack(navigation.graph.findStartDestination().id, inclusive = false)
            open(RidePage(code = code.text))
        }
    }
    composable<RidePage> { entry ->
        val ride = entry.toRoute<RidePage>()
        RideScreen(session, ride.id, ride.code?.let(InviteCode::parse), open, back)
    }
    composable<EditRide> { EditRideScreen(session, it.toRoute<EditRide>().id, back) }
    composable<RidersPage> { RidersScreen(session, it.toRoute<RidersPage>().ride, open, back) }
    composable<Answers> { entry ->
        val answers = entry.toRoute<Answers>()
        AnswersScreen(session, answers.ride, answers.rider, back)
    }
    composable<Requests> { RequestsScreen(session, it.toRoute<Requests>().ride, back) }
    composable<CostsPage> { CostsScreen(session, it.toRoute<CostsPage>().ride, open, back) }
    composable<NewCostForm> { NewCostScreen(session, it.toRoute<NewCostForm>().ride, back) }
    composable<RecapPage> { RecapScreen(session, it.toRoute<RecapPage>().ride, back) }
    composable<InviteRiders> { InviteRidersScreen(session, it.toRoute<InviteRiders>().ride, back) }
    composable<InviteQr> { entry ->
        val invite = entry.toRoute<InviteQr>()
        InviteCode.parse(invite.code)?.let { InviteQrScreen(invite.title, invite.text, it, back) }
    }
}

private fun NavGraphBuilder.livePages(
    session: Session, open: (Address) -> Unit, back: () -> Unit,
) {
    composable<LivePage> { LiveScreen(session, it.toRoute<LivePage>().ride, open, back) }
    composable<RiderContacts> { entry ->
        val rider = entry.toRoute<RiderContacts>()
        RiderContactsScreen(session, rider.ride, rider.rider, rider.name, back)
    }
}

private fun NavGraphBuilder.crewPages(
    session: Session, navigation: NavController, open: (Address) -> Unit, back: () -> Unit,
) {
    composable<RiderPage> { RiderScreen(session, it.toRoute<RiderPage>().id, back) }
    composable<Followers> { FollowersScreen(session, open, back) }
    composable<PostPage> { PostScreen(session, it.toRoute<PostPage>().id, open, back) }
    composable<WritePost> { NewPostScreen(session, back) }
    composable<ClubPage> { ClubScreen(session, it.toRoute<ClubPage>().id, open, back) }
    composable<ClubForm> { entry ->
        val id = entry.toRoute<ClubForm>().id
        ClubFormScreen(session, id, back) { club ->
            navigation.popBackStack()
            // After editing, the page of the club is already behind the form.
            if (id == null) open(ClubPage(club.id))
        }
    }
    composable<Report> { ReportScreen(session, it.toRoute<Report>(), back) }
}

private fun NavGraphBuilder.garagePages(
    session: Session, open: (Address) -> Unit, back: () -> Unit,
) {
    composable<EditProfile> { EditProfileScreen(session, back) }
    composable<NewBike> { NewBikeScreen(session, back) }
    composable<BikePage> { BikeScreen(session, it.toRoute<BikePage>().id, back) }
    composable<LevelPage> { LevelScreen(session, back) }
    composable<BadgesPage> { BadgesScreen(session, back) }
    composable<Contacts> { ContactsScreen(session, open, back) }
    composable<ContactForm> { ContactFormScreen(session, it.toRoute<ContactForm>().slot, back) }
    composable<Settings> { SettingsScreen(session, open, back) }
    composable<BlockedRiders> { BlockedRidersScreen(session, back) }
    composable<Moderation> { ModerationScreen(session, back) }
}
