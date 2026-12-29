package com.swayamn72.velocity.places

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.swayamn72.velocity.R
import com.swayamn72.velocity.core.RiderError
import com.swayamn72.velocity.design.Footnote
import com.swayamn72.velocity.design.GlassField
import com.swayamn72.velocity.design.GlassRows
import com.swayamn72.velocity.design.GlowScreen
import com.swayamn72.velocity.design.IconTile
import com.swayamn72.velocity.design.LoadingRow
import com.swayamn72.velocity.design.QuietText
import com.swayamn72.velocity.design.rememberAsync

/** Choose a place by its name, or the place where the rider is now. */
@Composable
fun PlacePicker(title: String, finder: PlaceFinder, onBack: () -> Unit, onPick: (Place) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf(emptyList<Place>()) }
    var wasAsked by rememberSaveable { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    BackHandler(onBack = onBack)

    val search = rememberAsync {
        if (query.isNotBlank()) {
            results = finder.find(query.trim())
            if (results.isEmpty()) {
                throw RiderError("No places found. Try another name, or add the town.")
            }
        }
    }
    val useHere = rememberAsync {
        val here = finder.here() ?: throw RiderError(
            "Can't find where you are. Allow location for Velocity in Settings, "
                + "or search for a place.",
        )
        onPick(finder.describe(here))
    }
    val askFirst = rememberLocationRequest(isExact = true) { useHere.start() }

    GlowScreen(title, onBack = onBack) {
        item {
            GlassRows({
                GlassField(
                    query,
                    { query = it },
                    "Search for a place",
                    keyboard = KeyboardOptions(imeAction = ImeAction.Search),
                    actions = KeyboardActions(onSearch = {
                        keyboard?.hide()
                        search.start()
                    }),
                )
            })
        }
        item {
            GlassRows({
                PlaceRow(R.drawable.ic_location, "Use my location", null) {
                    if (wasAsked) {
                        useHere.start()
                    } else {
                        wasAsked = true
                        askFirst()
                    }
                }
            })
        }
        if (search.isWorking || useHere.isWorking) item { LoadingRow() }
        if (results.isNotEmpty()) {
            item {
                GlassRows(
                    *results.map { place ->
                        @Composable {
                            PlaceRow(R.drawable.ic_map_pin, place.name, place.area) { onPick(place) }
                        }
                    }.toTypedArray(),
                )
            }
        } else {
            item { Footnote("Such as: Tiger Point, Lonavala. Adding the town helps.") }
        }
    }
}

@Composable
private fun PlaceRow(icon: Int, name: String, area: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(icon)
        Column {
            Text(name, style = MaterialTheme.typography.titleMedium)
            area?.let { QuietText(it) }
        }
    }
}

/**
 * Android's question whether the app may use the location. It goes on with `onAnswer` whatever
 * the rider says. If they answered before, Android doesn't show it again.
 */
@Composable
fun rememberLocationRequest(isExact: Boolean, onAnswer: () -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(RequestMultiplePermissions()) { onAnswer() }
    val wanted =
        if (isExact) arrayOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION)
        else arrayOf(ACCESS_COARSE_LOCATION)
    return { launcher.launch(wanted) }
}
