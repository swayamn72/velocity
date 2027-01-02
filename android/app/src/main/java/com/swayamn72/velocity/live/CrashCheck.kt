package com.swayamn72.velocity.live

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.swayamn72.velocity.design.Go
import com.swayamn72.velocity.design.GoButton
import com.swayamn72.velocity.design.Theme
import com.swayamn72.velocity.design.Type
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.delay

/** Covers every page after a possible crash, until the rider answers or time is up. */
@Composable
fun CrashCheck(live: LiveRide?) {
    val deadline = live?.crashDeadline ?: return
    val shake = LocalHapticFeedback.current
    var seconds by remember(deadline) { mutableLongStateOf(secondsTo(deadline)) }
    LaunchedEffect(deadline) {
        while (true) {
            shake.performHapticFeedback(HapticFeedbackType.LongPress)
            delay(1_000)
            seconds = secondsTo(deadline)
        }
    }
    Dialog(
        onDismissRequest = {},
        // Only an answer closes it. A phone in a pocket may press anything.
        DialogProperties(
            dismissOnBackPress = false, dismissOnClickOutside = false,
            usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
        ),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .background(Theme.colours.page)
                .safeDrawingPadding()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.weight(1f))
            Text("Are you OK?", style = Type.big)
            Text(
                "It looks like you crashed. The group is asked for help in",
                textAlign = TextAlign.Center,
            )
            Text("$seconds", style = Type.huge.copy(fontSize = 88.sp, lineHeight = 96.sp))
            Spacer(Modifier.weight(1f))
            // Very large, because hands may be shaking or in gloves.
            GoButton("I'm OK", { live.imOK() }, Modifier.heightIn(min = 108.dp))
            GoButton(
                "Ask for help now", { live.helpNow() }, Modifier.heightIn(min = 76.dp), Go.Help,
            )
        }
    }
}

private fun secondsTo(deadline: Instant) =
    ((Duration.between(Instant.now(), deadline).toMillis() + 999) / 1000).coerceAtLeast(0)
