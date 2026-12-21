// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.designsystem

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderColors
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions

/** An icon from FIVOLA's icon set, tinted with the current content colour. */
@Composable
fun FivolaIcon(@DrawableRes icon: Int, contentDescription: String?, modifier: Modifier = Modifier) {
    Icon(painter = painterResource(icon), contentDescription = contentDescription, modifier = modifier)
}

/**
 * Slider for a value that is owned elsewhere (settings, speaker volume). While the user drags,
 * the slider follows the finger; otherwise it shows [value]. Pass [colors] when it sits on a
 * coloured surface, e.g. [onContainerSliderColors].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ValueSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    steps: Int = 0,
    onValueChangeFinished: () -> Unit = {},
    colors: SliderColors = SliderDefaults.colors(),
) {
    val state = remember(valueRange, steps) { SliderState(value, steps, valueRange) }
    var dragging by remember { mutableStateOf(false) }
    SideEffect { if (!dragging) state.value = value.coerceIn(valueRange) }
    Slider(
        state = state,
        onValueChange = {
            dragging = true
            state.value = it
            onValueChange(it)
        },
        onValueChangeFinished = {
            dragging = false
            onValueChangeFinished()
        },
        modifier = modifier,
        colors = colors,
    )
}

/**
 * Slider colours for a slider on a container whose content colour is [onContainer], e.g. a
 * card in primaryContainer: the default primary track almost disappears there. Track and thumb
 * take the content colour, the empty part of the track a faint version of it, so the contrast
 * follows the container in light, dark and Dynamic Color themes alike.
 */
@Composable
fun onContainerSliderColors(onContainer: Color): SliderColors = SliderDefaults.colors(
    thumbColor = onContainer,
    activeTrackColor = onContainer,
    activeTickColor = onContainer.copy(alpha = INACTIVE_TRACK_ALPHA),
    inactiveTrackColor = onContainer.copy(alpha = INACTIVE_TRACK_ALPHA),
    inactiveTickColor = onContainer,
)

private const val INACTIVE_TRACK_ALPHA = 0.24f

/** Round badge with an icon, used at the top of status cards and setup pages. */
@Composable
fun IconBadge(
    @DrawableRes icon: Int,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    size: Int = 40,
) {
    Box(
        modifier = modifier
            .size(size.dp)
            .background(containerColor, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size((size * 0.55f).dp),
        )
    }
}

/** Top app bar with a back arrow and a title. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackTopBar(title: String, onBack: () -> Unit) {
    TopAppBar(
        title = { Text(title) },
        navigationIcon = {
            IconButton(onClick = onBack) {
                FivolaIcon(R.drawable.ic_arrow_back, stringResource(R.string.back))
            }
        },
    )
}

/** One row of a settings-like list: a title, an optional line below and an optional control at the end. */
@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    text: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    ListItem(
        modifier = modifier,
        supportingContent = text?.let { { Text(it) } },
        trailingContent = trailing,
    ) {
        Text(title)
    }
}

/** Section header inside a settings-like list. */
@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier
            .padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp)
            .semantics { heading() },
    )
}

/** One line of a list of things that are there or done, e.g. speakers found, with a check icon. */
@Composable
fun CheckLine(text: String, modifier: Modifier = Modifier) =
    IconLine(text, R.drawable.ic_check, MaterialTheme.colorScheme.primary, modifier)

/**
 * One line of a "FIVOLA never …" list. The neutral "block" icon makes clear that the line names
 * something FIVOLA does not do; a check mark would read as the opposite.
 */
@Composable
fun NeverLine(text: String, modifier: Modifier = Modifier) =
    IconLine(text, R.drawable.ic_block, MaterialTheme.colorScheme.onSurfaceVariant, modifier)

@Composable
private fun IconLine(text: String, @DrawableRes icon: Int, tint: Color, modifier: Modifier) {
    Row(modifier = modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

/**
 * Dialog for entering the IP address of a HEOS speaker by hand.
 *
 * @param isValid checks the text; the save button stays disabled until it returns true.
 */
@Composable
fun ManualHostDialog(
    initial: String,
    isValid: (String) -> Boolean,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(initial) }
    val valid = isValid(text.trim())
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.manual_host_title)) },
        text = {
            Column {
                Text(stringResource(R.string.manual_host_text), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.size(16.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(stringResource(R.string.manual_host_label)) },
                    placeholder = { Text(stringResource(R.string.manual_host_placeholder)) },
                    isError = text.isNotBlank() && !valid,
                    supportingText = if (text.isNotBlank() && !valid) {
                        { Text(stringResource(R.string.manual_host_invalid)) }
                    } else {
                        null
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(text.trim()) }, enabled = valid) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}
