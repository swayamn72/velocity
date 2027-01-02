package com.swayamn72.velocity.design

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.maxLengthTrim
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.swayamn72.velocity.R

private val fieldShape = RoundedCornerShape(26.dp)

/** What the rider types into. */
@Composable
fun Field(
    value: String,
    onChange: (String) -> Unit,
    /** Shown while it is empty, and read to riders who can't see the screen. */
    hint: String,
    modifier: Modifier = Modifier,
    lines: IntRange = 1..1,
    /** How many letters fit. */
    limit: Int = 100,
    keyboard: KeyboardOptions = KeyboardOptions.Default,
    /** The button on the keyboard, such as Search. */
    onEnter: (() -> Unit)? = null,
    @DrawableRes icon: Int? = null,
    /** Shows a button that makes it empty again. */
    canClear: Boolean = false,
) {
    val colours = Theme.colours
    val state = remember { TextFieldState(value) }
    val change by rememberUpdatedState(onChange)
    // The keyboard changes `state`, and the page keeps `value`. This keeps them the same.
    var typed by remember { mutableStateOf(value) }
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect { text ->
            if (text != typed) {
                typed = text
                change(text)
            }
        }
    }
    LaunchedEffect(value) {
        if (value != typed) {
            typed = value
            state.setTextAndPlaceCursorAtEnd(value)
        }
    }
    val isOneLine = lines.last == 1
    BasicTextField(
        state,
        modifier.fillMaxWidth().semantics { contentDescription = hint },
        inputTransformation = InputTransformation.maxLengthTrim(limit),
        textStyle = Type.strong.copy(color = colours.ink),
        keyboardOptions = keyboard,
        onKeyboardAction = onEnter?.let { action -> KeyboardActionHandler { action() } },
        lineLimits =
            if (isOneLine) TextFieldLineLimits.SingleLine
            else TextFieldLineLimits.MultiLine(lines.first, lines.last),
        cursorBrush = SolidColor(colours.ink),
        decorator = { text ->
            Row(
                Modifier
                    .background(Theme.box, fieldShape)
                    .heightIn(min = 60.dp)
                    .padding(horizontal = 20.dp, vertical = if (canClear) 5.dp else 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = if (isOneLine) Alignment.CenterVertically else Alignment.Top,
            ) {
                if (icon != null) Symbol(icon, size = 22.dp)
                Box(Modifier.weight(1f)) {
                    if (state.text.isEmpty()) Text(hint, color = colours.dim)
                    text()
                }
                if (canClear && state.text.isNotEmpty()) {
                    Box(
                        Modifier.press(name = "Clear") { state.clearText() }.size(48.dp),
                        contentAlignment = Alignment.CenterEnd,
                    ) { Symbol(R.drawable.ic_x, size = 20.dp) }
                }
            }
        },
    )
}

/** Fields below each other, for a page whose content is a list. */
@Composable
fun FieldColumn(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(13.dp),
        content = content,
    )
}

/** Says what a field or a choice is for. It stays when the rider has typed something. */
@Composable
fun Named(name: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Note(name, Modifier.padding(start = 4.dp))
        content()
    }
}

/** Choose one of a few things. They wrap to the next line when they don't fit. */
@Composable
fun <T> ChipPicker(selected: T, choices: List<T>, name: (T) -> String, onPick: (T) -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        choices.forEach { choice ->
            val isOn = choice == selected
            Chip(isOn, { onPick(choice) }, Modifier.semantics { this.selected = isOn }) {
                Text(name(choice))
            }
        }
    }
}

/** The same without boxes, for what is below another choice. */
@Composable
fun <T> WordPicker(selected: T, choices: List<T>, name: (T) -> String, onPick: (T) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
        choices.forEach { choice ->
            val isOn = choice == selected
            Text(
                name(choice),
                Modifier
                    .press(role = Role.RadioButton) { onPick(choice) }
                    .semantics { this.selected = isOn }
                    .padding(end = 20.dp, top = 12.dp, bottom = 12.dp),
                color = if (isOn) Theme.colours.ink else Theme.colours.dim,
                style = if (isOn) Type.strong else Type.chip.copy(fontSize = Type.strong.fontSize),
            )
        }
    }
}

/** On or off. */
@Composable
fun SwitchRow(
    text: String,
    isOn: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colours = Theme.colours
    val place by animateDpAsState(if (isOn) 26.dp else 4.dp, label = "switch")
    Row(
        modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f)
            .toggleable(isOn, enabled, Role.Switch, onValueChange = onChange)
            .heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, Modifier.weight(1f), style = Type.strong)
        val fill = if (isOn) colours.main else colours.dim.copy(alpha = 0.4f)
        Box(Modifier.size(56.dp, 34.dp).clip(CircleShape).background(fill)) {
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .offset { IntOffset(place.roundToPx(), 0) }
                    .size(26.dp)
                    .background(if (isOn) colours.onMain else Color.White, CircleShape),
            )
        }
    }
}

/** Two buttons that change a number. */
@Composable
fun MoreOrLess(what: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    RoundButton(
        R.drawable.ic_minus, "Fewer $what", { onChange((value - 1).coerceIn(range)) },
        Modifier.alpha(if (value > range.first) 1f else 0.4f), 42.dp,
    )
    RoundButton(
        R.drawable.ic_plus, "More $what", { onChange((value + 1).coerceIn(range)) },
        Modifier.alpha(if (value < range.last) 1f else 0.4f), 42.dp,
    )
}
