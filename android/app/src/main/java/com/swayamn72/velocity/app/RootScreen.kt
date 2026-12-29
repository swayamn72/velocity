package com.swayamn72.velocity.app

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.navigation
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.swayamn72.velocity.R
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.AsyncPillButton
import com.swayamn72.velocity.design.glow
import com.swayamn72.velocity.find.FindScreen
import com.swayamn72.velocity.home.HomeScreen
import com.swayamn72.velocity.login.LoginScreen
import com.swayamn72.velocity.login.SetupScreen
import com.swayamn72.velocity.login.changesServerWhenHeld
import com.swayamn72.velocity.profile.ProfileScreen
import com.swayamn72.velocity.rides.InviteCode
import com.swayamn72.velocity.rides.InviteQrScreen
import com.swayamn72.velocity.rides.InviteRidersScreen
import com.swayamn72.velocity.rides.RequestsScreen
import com.swayamn72.velocity.rides.RideFormScreen
import com.swayamn72.velocity.rides.RideLinks
import com.swayamn72.velocity.rides.RideScreen
import com.swayamn72.velocity.rides.TypeCodeScreen
import kotlinx.serialization.Serializable

/** Decides which part of the app to show. */
@Composable
fun RootScreen(session: Session) {
    LaunchedEffect(session) { if (session.state == Session.State.Loading) session.start() }
    when (val state = session.state) {
        Session.State.Loading -> Box(
            Modifier.fillMaxSize().glow(),
            contentAlignment = Alignment.Center,
        ) { CircularProgressIndicator() }
        Session.State.Offline -> OfflineScreen(session)
        Session.State.LoggedOut -> LoginScreen(session)
        is Session.State.LoggedIn ->
            if (state.profile.isComplete) MainScreen(session) else SetupScreen(session)
    }
}

@Composable
private fun OfflineScreen(session: Session) {
    Column(
        Modifier.fillMaxSize().glow().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "Can't connect",
            Modifier.changesServerWhenHeld(session),
            style = MaterialTheme.typography.headlineMedium,
        )
        Text("Check your internet connection.")
        AsyncPillButton("Try again") { session.start() }
    }
}

// The addresses of the screens. Each tab has its own list of screens to go back through.
// The navigation library has to open them, so they can't be private.

@Serializable
internal data object RidesTab

@Serializable
internal data object FindTab

@Serializable
internal data object ProfileTab

@Serializable
internal data object Home

@Serializable
internal data object Find

@Serializable
internal data object MyProfile

@Serializable
internal data class OneRide(val id: String? = null, val code: String? = null)

@Serializable
internal data object TypeCode

/** Without an ID it is a new ride. */
@Serializable
internal data class RideForm(val id: String? = null)

@Serializable
internal data class Requests(val ride: String)

@Serializable
internal data class InviteRiders(val ride: String)

@Serializable
internal data class InviteQr(val title: String, val code: String)

private enum class Tab(val label: String, @param:DrawableRes val icon: Int, val route: Any) {
    Rides("Rides", R.drawable.ic_map, RidesTab),
    Find("Find", R.drawable.ic_search, FindTab),
    Profile("Profile", R.drawable.ic_user, ProfileTab),
}

@Composable
private fun MainScreen(session: Session) {
    val navigation = rememberNavController()
    val current by navigation.currentBackStackEntryAsState()
    session.inviteToOpen?.let { code ->
        LaunchedEffect(code) {
            session.inviteToOpen = null
            navigation.navigate(OneRide(code = code.text))
        }
    }
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = current?.destination?.hierarchy
                            ?.any { it.hasRoute(tab.route::class) } == true,
                        onClick = {
                            navigation.navigate(tab.route) {
                                popUpTo(navigation.graph.findStartDestination().id) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                        label = { Text(tab.label) },
                    )
                }
            }
        },
    ) { space ->
        NavHost(
            navigation,
            startDestination = RidesTab,
            Modifier.padding(space).consumeWindowInsets(space),
        ) {
            navigation<RidesTab>(startDestination = Home) {
                composable<Home> {
                    HomeScreen(
                        session,
                        onOpenRide = { navigation.navigate(OneRide(id = it)) },
                        onOpenInvite = { navigation.navigate(OneRide(code = it.text)) },
                        onNewRide = { navigation.navigate(RideForm()) },
                        onTypeCode = { navigation.navigate(TypeCode) },
                    )
                }
                rideScreens(session, navigation)
            }
            navigation<FindTab>(startDestination = Find) {
                composable<Find> {
                    FindScreen(session, onOpenRide = { navigation.navigate(OneRide(id = it)) })
                }
                rideScreens(session, navigation)
            }
            navigation<ProfileTab>(startDestination = MyProfile) {
                composable<MyProfile> { ProfileScreen(session) }
            }
        }
    }
}

/** The pages about one ride. They can be opened from more than one tab. */
private fun NavGraphBuilder.rideScreens(session: Session, navigation: NavController) {
    val back: () -> Unit = { navigation.popBackStack() }
    composable<OneRide> { entry ->
        val route = entry.toRoute<OneRide>()
        RideScreen(
            session,
            route.id,
            route.code?.let(InviteCode::parse),
            RideLinks(
                back = back,
                edit = { navigation.navigate(RideForm(it)) },
                requests = { navigation.navigate(Requests(it)) },
                invite = { navigation.navigate(InviteRiders(it)) },
                qrCode = { ride, code -> navigation.navigate(InviteQr(ride.title, code.text)) },
            ),
        )
    }
    composable<TypeCode> {
        TypeCodeScreen(back) { code ->
            navigation.popBackStack()
            navigation.navigate(OneRide(code = code.text))
        }
    }
    composable<RideForm> { entry ->
        val id = entry.toRoute<RideForm>().id
        RideFormScreen(session, id, onBack = back) { saved ->
            navigation.popBackStack()
            // After editing, the page of the ride is already behind the form.
            if (id == null) navigation.navigate(OneRide(id = saved.id))
        }
    }
    composable<Requests> { RequestsScreen(session, it.toRoute<Requests>().ride, back) }
    composable<InviteRiders> { InviteRidersScreen(session, it.toRoute<InviteRiders>().ride, back) }
    composable<InviteQr> { entry ->
        val route = entry.toRoute<InviteQr>()
        InviteCode.parse(route.code)?.let { InviteQrScreen(route.title, it, back) }
    }
}
