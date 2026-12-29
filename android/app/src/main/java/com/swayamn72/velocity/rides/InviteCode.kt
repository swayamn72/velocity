package com.swayamn72.velocity.rides

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.swayamn72.velocity.core.RiderError
import com.swayamn72.velocity.design.Footnote
import com.swayamn72.velocity.design.GlassField
import com.swayamn72.velocity.design.GlassRows
import com.swayamn72.velocity.design.GlowScreen
import com.swayamn72.velocity.design.PillButton
import com.swayamn72.velocity.design.QuietText
import com.swayamn72.velocity.design.asRideDate
import com.swayamn72.velocity.design.cardShape
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.floor
import kotlinx.coroutines.suspendCancellableCoroutine

/** The code behind an invite. Riders may type it with spaces, dashes or small letters. */
@JvmInline
value class InviteCode private constructor(val text: String) {
    /**
     * What the QR code contains, the same as on iPhone. The host still approves everyone, so it
     * doesn't matter if a stranger takes a picture of it.
     */
    val link get() = LINK_START + text

    companion object {
        private const val LINK_START = "velocity://join/"

        fun parse(typed: String): InviteCode? {
            val text = typed.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }
            return if (text.length == 10) InviteCode(text) else null
        }

        /** Other links and QR codes give nothing. */
        fun fromLink(link: String?): InviteCode? = link
            ?.takeIf { it.startsWith(LINK_START, ignoreCase = true) }
            ?.let { parse(it.drop(LINK_START.length)) }
    }
}

/** Google's scanner reads the code, so Velocity doesn't need to use the camera. */
suspend fun scanInvite(context: Context): InviteCode? = suspendCancellableCoroutine { waiting ->
    val options = GmsBarcodeScannerOptions.Builder()
        .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
        .build()
    GmsBarcodeScanning.getClient(context, options).startScan()
        .addOnSuccessListener { found ->
            val code = InviteCode.fromLink(found.rawValue)
            if (code != null) {
                waiting.resume(code)
            } else {
                waiting.resumeWithException(RiderError("This isn't the QR code of a ride."))
            }
        }
        .addOnCanceledListener { waiting.resume(null) }
        .addOnFailureListener {
            waiting.resumeWithException(
                RiderError("The scanner isn't ready. Try again in a minute, or type the code."),
            )
        }
}

/** Opens the phone's own list of apps to send the invitation with. */
fun Context.shareInvite(ride: Ride, code: InviteCode) {
    val text = "Join my ride \"${ride.title}\" on ${ride.startsAt.asRideDate()}. " +
        "Open Velocity, choose Join, then Type a code, and enter ${code.text}."
    val message = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    startActivity(Intent.createChooser(message, null))
}

/** For riders who got the code in a message. */
@Composable
fun TypeCodeScreen(onBack: () -> Unit, onFound: (InviteCode) -> Unit) {
    var typed by rememberSaveable { mutableStateOf("") }
    val code = InviteCode.parse(typed)
    GlowScreen("Join with a code", onBack = onBack) {
        item {
            GlassRows({
                GlassField(
                    typed,
                    { typed = it.take(30) },
                    "Invite code",
                    keyboard = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        autoCorrectEnabled = false,
                    ),
                )
            })
        }
        item { Footnote("It has 10 letters and numbers. The host gets it with their ride.") }
        item { PillButton("Find ride", { code?.let(onFound) }, enabled = code != null) }
    }
}

/** The host holds this up, and the others scan it. */
@Composable
fun InviteQrScreen(title: String, code: InviteCode, onBack: () -> Unit) {
    GlowScreen("Invite", onBack = onBack) {
        item {
            Column(
                Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
                QrPicture(code)
                Text(
                    code.text,
                    style = MaterialTheme.typography.headlineSmall,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                )
                QuietText("Scan it in Velocity, under Join. You still approve everyone.")
            }
        }
    }
}

/** Black on white, because cameras read that best. */
@Composable
private fun QrPicture(code: InviteCode) {
    val dots = remember(code) {
        val noEdge = mapOf(EncodeHintType.MARGIN to 0)
        QRCodeWriter().encode(code.link, BarcodeFormat.QR_CODE, 0, 0, noEdge)
    }
    Canvas(
        Modifier
            .widthIn(max = 320.dp)
            .fillMaxWidth()
            .aspectRatio(1f)
            .background(Color.White, cardShape)
            .padding(24.dp)
            .semantics { contentDescription = "QR code for this ride" },
    ) {
        // Whole pixels, so there are no thin lines between the dots.
        val dot = floor(size.width / dots.width)
        val edge = floor((size.width - dot * dots.width) / 2)
        for (x in 0 until dots.width) {
            for (y in 0 until dots.height) {
                if (dots[x, y]) {
                    drawRect(Color.Black, Offset(edge + x * dot, edge + y * dot), Size(dot, dot))
                }
            }
        }
    }
}
