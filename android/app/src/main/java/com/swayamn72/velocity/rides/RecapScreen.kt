package com.swayamn72.velocity.rides

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.swayamn72.velocity.R
import com.swayamn72.velocity.core.Loading
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.AsyncGoButton
import com.swayamn72.velocity.design.ErrorCard
import com.swayamn72.velocity.design.Go
import com.swayamn72.velocity.design.GoButton
import com.swayamn72.velocity.design.Page
import com.swayamn72.velocity.design.Scenery
import com.swayamn72.velocity.design.Type
import com.swayamn72.velocity.design.Waiting
import com.swayamn72.velocity.design.WordButton
import com.swayamn72.velocity.design.asDistance
import com.swayamn72.velocity.design.asRideTime
import com.swayamn72.velocity.design.format
import com.swayamn72.velocity.design.sceneryOf
import com.swayamn72.velocity.posts.rememberPhotoPicker
import java.io.File
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Makes a picture of a finished ride to share. It is made on the phone, and the photo is never
 * uploaded. It has no exact places, because anyone may see it.
 */
@Composable
fun RecapScreen(session: Session, ride: String, onBack: () -> Unit) {
    val model = viewModel { Loading { session.api.ride(ride) } }
    LaunchedEffect(Unit) { model.load() }
    ErrorCard(model.error) { model.error = null }
    val picker = rememberPhotoPicker()
    ErrorCard(picker.error) { picker.error = null }
    val context = LocalContext.current
    val card = rememberGraphicsLayer()
    val now = model.result
    Page(
        "Share your ride", onBack,
        footer = if (now == null) null else ({
            AsyncGoButton("Share", icon = R.drawable.ic_share_2) {
                context.sharePicture(card.toImageBitmap())
            }
        }),
    ) {
        if (now == null) {
            if (model.isLoading) item { Waiting() }
            return@Page
        }
        item {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(Modifier.clip(RoundedCornerShape(26.dp))) {
                    val mine = now.details?.members?.find { it.userId == session.profile?.id }
                    RecapCard(
                        now, mine?.distanceM, picker.photo?.picture,
                        // Draws it a second time into the picture that is shared.
                        Modifier.drawWithContent {
                            card.record { this@drawWithContent.drawContent() }
                            drawLayer(card)
                        },
                    )
                }
            }
        }
        item {
            GoButton(
                if (picker.photo == null) "Add a photo" else "Change photo", picker.pick,
                kind = Go.Quiet, icon = R.drawable.ic_image_plus, isWorking = picker.isLoading,
            )
        }
        if (picker.photo != null) {
            item {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    WordButton("Remove photo", picker::clear)
                }
            }
        }
    }
}

/** What the card says. Never the speed. */
fun RideFacts.recap(myDistance: Int?): List<Pair<String, String>> = listOfNotNull(
    myDistance?.let { "Distance" to it.asDistance() },
    duration?.let { "Time" to it.asRideTime() },
    "Riders" to "$riderCount",
)

/** Always the same size and colours, so it looks the same for everyone. */
@Composable
private fun RecapCard(
    ride: RideFacts, myDistance: Int?, photo: ImageBitmap?, modifier: Modifier = Modifier,
) {
    CompositionLocalProvider(
        LocalContentColor provides Color.White,
        LocalDensity provides Density(LocalDensity.current.density, fontScale = 1f),
    ) {
        Box(modifier.size(340.dp, 425.dp).semantics(mergeDescendants = true) {}) {
            if (photo == null) {
                val hour = ride.startsAt.atZone(ZoneId.systemDefault()).hour
                Scenery(sceneryOf(ride.id, hour), Modifier.fillMaxSize())
            } else {
                Image(photo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            Column(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(0.35f, 0.1f, 0.8f).map { Color.Black.copy(alpha = it) },
                        ),
                    )
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("Velocity", style = Type.number)
                Spacer(Modifier.weight(1f))
                Text(
                    ride.title, style = Type.big, maxLines = 3, overflow = TextOverflow.Ellipsis,
                )
                ride.areas?.let { Text(it, style = Type.strong, maxLines = 2) }
                Text(ride.startsAt.format("dMMMMyyyy"))
                Row(
                    Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    ride.recap(myDistance).forEach { (label, value) ->
                        Column {
                            Text(value, style = Type.number)
                            Text(label, style = Type.small)
                        }
                    }
                }
            }
        }
    }
}

/** Other apps may read only this one picture, and only when the rider picks them. */
private suspend fun Context.sharePicture(picture: ImageBitmap) {
    val file = File(cacheDir, "shared/ride.png")
    withContext(Dispatchers.IO) {
        file.parentFile?.mkdirs()
        file.outputStream().use {
            // Android keeps drawn pictures on the graphics chip, where they can't be saved.
            picture.asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)
                .compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
    val address = FileProvider.getUriForFile(this, "$packageName.files", file)
    val message = Intent(Intent.ACTION_SEND)
        .setType("image/png")
        .putExtra(Intent.EXTRA_STREAM, address)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    message.clipData = ClipData.newRawUri(null, address)
    startActivity(Intent.createChooser(message, null))
}
