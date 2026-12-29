package com.swayamn72.velocity.design

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.swayamn72.velocity.R

// The rows of forms. They go inside `GlassRows`.

@Composable
fun GlassField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    singleLine: Boolean = true,
    keyboard: KeyboardOptions = KeyboardOptions.Default,
    actions: KeyboardActions = KeyboardActions.Default,
) {
    TextField(
        value,
        onChange,
        Modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = singleLine,
        keyboardOptions = keyboard,
        keyboardActions = actions,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
    )
}

/** A name on the left, a value on the right. With an action it can be tapped. */
@Composable
fun ValueRow(label: String, value: String? = null, onClick: (() -> Unit)? = null) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick == null) Modifier else Modifier.clickable(onClick = onClick))
            .heightIn(min = 52.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label)
        Text(
            value.orEmpty(),
            Modifier.weight(1f),
            color = Theme.colours.quietText,
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (onClick != null) {
            Icon(
                painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                Modifier.size(18.dp),
                tint = Theme.colours.quietText,
            )
        }
    }
}

@Composable
fun SwitchRow(label: String, isOn: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(isOn, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f))
        Switch(isOn, onCheckedChange = null)
    }
}

/** Choose one of a few things from a small menu. */
@Composable
fun <T> ChoiceRow(
    label: String,
    options: List<T>,
    selected: T,
    name: (T) -> String,
    onPick: (T) -> Unit,
) {
    var isOpen by remember { mutableStateOf(false) }
    Box {
        ValueRow(label, name(selected)) { isOpen = true }
        Box(Modifier.align(Alignment.BottomEnd)) {
            OptionMenu(isOpen, { isOpen = false }, options, name, onPick)
        }
    }
}

/** A small round choice, such as "50 km". */
@Composable
fun <T> Chip(
    text: String,
    options: List<T>,
    name: (T) -> String,
    icon: Int? = null,
    onPick: (T) -> Unit,
) {
    var isOpen by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier
                .clip(CircleShape)
                .background(Theme.colours.glass)
                .border(1.dp, Theme.colours.text.copy(alpha = 0.12f), CircleShape)
                .clickable(role = Role.DropdownList) { isOpen = true }
                .heightIn(min = 48.dp)
                .padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            icon?.let { Icon(painterResource(it), null, Modifier.size(18.dp)) }
            Text(text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            Icon(
                painterResource(R.drawable.ic_chevron_down),
                contentDescription = null,
                Modifier.size(16.dp),
                tint = Theme.colours.quietText,
            )
        }
        OptionMenu(isOpen, { isOpen = false }, options, name, onPick)
    }
}

@Composable
fun <T> OptionMenu(
    isOpen: Boolean,
    onClose: () -> Unit,
    options: List<T>,
    name: (T) -> String,
    onPick: (T) -> Unit,
) {
    DropdownMenu(isOpen, onClose) {
        options.forEach { option ->
            DropdownMenuItem(
                text = { Text(name(option)) },
                onClick = {
                    onClose()
                    onPick(option)
                },
            )
        }
    }
}

/** Such as "Up to 10 riders", with buttons for more and fewer. */
@Composable
fun StepperRow(text: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, Modifier.weight(1f))
        IconButton({ onChange(value - 1) }, enabled = value > range.first) {
            Icon(painterResource(R.drawable.ic_minus), "Fewer")
        }
        IconButton({ onChange(value + 1) }, enabled = value < range.last) {
            Icon(painterResource(R.drawable.ic_plus), "More")
        }
    }
}

/** The button of a form, at the top right. It can't be tapped twice, and shows errors. */
@Composable
fun SaveButton(text: String, enabled: Boolean, action: suspend () -> Unit) {
    val work = rememberAsync(action)
    TextButton(work.start, enabled = enabled && !work.isWorking) {
        Text(text, fontWeight = FontWeight.Bold)
    }
}

/** Asks again before something that can't easily be undone. */
@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirm: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton({
                onDismiss()
                onConfirm()
            }) { Text(confirm) }
        },
        dismissButton = { TextButton(onDismiss) { Text("Not now") } },
    )
}
