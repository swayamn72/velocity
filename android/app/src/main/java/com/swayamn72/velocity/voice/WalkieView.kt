package com.swayamn72.velocity.voice

import android.Manifest.permission.RECORD_AUDIO
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.swayamn72.velocity.R
import com.swayamn72.velocity.design.Go
import com.swayamn72.velocity.design.GoButton
import com.swayamn72.velocity.design.Note
import com.swayamn72.velocity.design.RoundButton
import com.swayamn72.velocity.design.Symbol
import com.swayamn72.velocity.design.Theme
import com.swayamn72.velocity.design.Type
import com.swayamn72.velocity.design.press
import com.swayamn72.velocity.live.LiveRide
import kotlinx.coroutines.launch

/** The walkie-talkie on the live map. */
@Composable
fun WalkieView(live: LiveRide) {
    val walkie = live.walkie
    val shake = LocalHapticFeedback.current
    // Asked now, so the question doesn't come while the rider wants to say something. Listening
    // also works without the microphone.
    val launcher = rememberLauncherForActivityResult(RequestPermission()) {}
    LaunchedEffect(walkie.mic == Walkie.Mic.On) {
        if (walkie.mic == Walkie.Mic.On) shake.performHapticFeedback(HapticFeedbackType.Confirm)
    }
    LaunchedEffect(walkie.problem) {
        if (walkie.problem != null) shake.performHapticFeedback(HapticFeedbackType.Reject)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        walkie.problem?.let {
            Note(live.textFor(it), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        if (walkie.isOn) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (live.canUseClosedChannel) ChannelButton(walkie)
                TalkButton(walkie, live::name, Modifier.weight(1f))
                RoundButton(
                    R.drawable.ic_x, "Turn off walkie-talkie", walkie::turnOff, size = 58.dp,
                )
            }
        } else {
            GoButton(
                "Walkie-talkie",
                {
                    walkie.turnOn()
                    launcher.launch(RECORD_AUDIO)
                },
                kind = Go.Quiet, icon = R.drawable.ic_radio,
            )
        }
    }
}

private fun LiveRide.textFor(problem: Walkie.Problem) = when (problem) {
    is Walkie.Problem.Busy -> "${name(problem.rider)} is talking. Try again in a moment."
    Walkie.Problem.NotInChannel -> "You're not in the closed channel."
    Walkie.Problem.NoMicrophone -> "Allow the microphone in Settings to talk."
    Walkie.Problem.NoConnection -> "No connection. Try again."
    Walkie.Problem.TooLong -> "Your turn is over. Press again to say more."
    Walkie.Problem.NoSound -> "The sound can't start now. Try again after your call."
}

private val talkShape = RoundedCornerShape(24.dp)

@Composable
private fun ChannelButton(walkie: Walkie) {
    val isGroup = walkie.channel == VoiceChannel.Group
    Column(
        Modifier
            .press(
                name = if (isGroup) "Talking to everyone. Change to the closed channel"
                else "Talking to the closed channel. Change to everyone",
            ) { walkie.choose(if (isGroup) VoiceChannel.Closed else VoiceChannel.Group) }
            .background(Theme.colours.box, talkShape)
            .heightIn(min = 60.dp)
            .padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Symbol(if (isGroup) R.drawable.ic_users else R.drawable.ic_lock, size = 21.dp)
        Text(if (isGroup) "Everyone" else "Closed", style = Type.tab)
    }
}

/** A touch shorter than this is a tap. Milliseconds. */
private const val TAP = 350L

/**
 * Hold it to talk. A short tap keeps the microphone on until the next tap, which is easier with
 * gloves.
 */
@Composable
private fun TalkButton(walkie: Walkie, name: (String) -> String, modifier: Modifier) {
    val colours = Theme.colours
    val isTalking = walkie.mic == Walkie.Mic.On
    val speaker = walkie.speakers[walkie.channel] ?: walkie.speakers.values.firstOrNull()
    val label = when {
        isTalking -> "You're talking"
        walkie.mic == Walkie.Mic.Asking -> "Wait…"
        speaker != null -> "${name(speaker)} is talking"
        else -> "Hold to talk"
    }
    CompositionLocalProvider(
        LocalContentColor provides if (isTalking) colours.page else colours.onGradient,
    ) {
        Row(
            modifier
                .clearAndSetSemantics {
                    contentDescription = label
                    role = Role.Button
                    onClick {
                        if (walkie.mic == Walkie.Mic.Off) walkie.startTalking() else walkie.release()
                        true
                    }
                }
                .holdToTalk(walkie)
                .background(if (isTalking) SolidColor(colours.ink) else colours.gradient, talkShape)
                .heightIn(min = 60.dp)
                .padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(
                10.dp, Alignment.CenterHorizontally,
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Symbol(if (isTalking) R.drawable.ic_radio else R.drawable.ic_mic)
            Text(
                label, style = Type.button.copy(fontWeight = FontWeight.ExtraBold), maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun Modifier.holdToTalk(walkie: Walkie) = pointerInput(walkie) {
    awaitEachGesture {
        val down = awaitFirstDown()
        // Otherwise the card would scroll while the rider talks.
        down.consume()
        val wasOn = walkie.mic != Walkie.Mic.Off
        if (wasOn) walkie.release() else walkie.startTalking()
        var staysOn = false
        try {
            while (true) {
                val finger = awaitPointerEvent().changes.find { it.id == down.id } ?: break
                if (!finger.pressed) {
                    // Android can also take the touch away. Then the microphone must not stay on.
                    val wasLifted = !finger.isConsumed
                    // The time of the touch itself. A busy phone may tell us late, and then a
                    // tap would look like a long press.
                    staysOn = wasLifted && finger.uptimeMillis - down.uptimeMillis < TAP
                    finger.consume()
                    break
                }
                finger.consume()
            }
        } finally {
            if (!wasOn && !staysOn) walkie.release()
        }
    }
}
