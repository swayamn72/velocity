package com.swayamn72.velocity.design

import android.view.Gravity
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.swayamn72.velocity.core.riderMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Something the app asks or tells the rider, on a card at the bottom of the screen: a menu,
 * "are you sure?" or an error. All of them look and work the same.
 */
class Question(
    val title: String,
    val text: String? = null,
    val choices: List<Choice> = emptyList(),
    val cancel: String = "Cancel",
) {
    class Choice(
        val name: String,
        @param:DrawableRes val icon: Int? = null,
        val kind: Go = Go.Quiet,
        /** The card closes first, because this opens another one or another page. */
        val opens: Boolean = false,
        /** The card stays until it is done, so that it can show an error. */
        val work: suspend () -> Unit,
    )
}

@Composable
fun Ask(question: Question?, onDone: () -> Unit) {
    if (question == null) return
    BottomCard(onDone) {
        Text(
            question.title,
            Modifier.fillMaxWidth().semantics { heading() },
            style = Type.heading,
            textAlign = TextAlign.Center,
        )
        if (question.text != null) {
            Text(
                question.text,
                Modifier.fillMaxWidth().padding(bottom = 4.dp),
                color = Theme.colours.dim,
                textAlign = TextAlign.Center,
            )
        }
        question.choices.forEach { choice ->
            AsyncGoButton(choice.name, kind = choice.kind, icon = choice.icon) {
                if (choice.opens) onDone()
                choice.work()
                if (!choice.opens) onDone()
            }
        }
        GoButton(
            question.cancel, onDone,
            kind = if (question.choices.isEmpty()) Go.Main else Go.Quiet,
        )
    }
}

/** A card at the bottom of the screen, over the page. */
@Composable
fun BottomCard(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Dialog(
        onDismiss,
        DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        (LocalView.current.parent as? DialogWindowProvider)?.window?.setGravity(Gravity.BOTTOM)
        Column(
            Modifier
                .navigationBarsPadding()
                .padding(10.dp)
                .fillMaxWidth()
                .cardSurface()
                .verticalScroll(rememberScrollState())
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) { InCard(content) }
    }
}

/** Shows an error. */
@Composable
fun ErrorCard(error: Throwable?, onDone: () -> Unit) {
    Ask(error?.let { Question("That didn't work", it.riderMessage, cancel = "OK") }, onDone)
}

class AsyncAction(val isWorking: Boolean, val start: () -> Unit)

/** Runs something slow after a tap. It can't be started twice, and shows errors. */
@Composable
fun rememberAsync(action: suspend () -> Unit): AsyncAction {
    val scope = rememberCoroutineScope()
    val newest by rememberUpdatedState(action)
    var isWorking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Throwable?>(null) }
    ErrorCard(error) { error = null }
    return AsyncAction(isWorking) {
        if (!isWorking) {
            isWorking = true
            scope.launch {
                try {
                    newest()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (problem: Exception) {
                    error = problem
                } finally {
                    isWorking = false
                }
            }
        }
    }
}
