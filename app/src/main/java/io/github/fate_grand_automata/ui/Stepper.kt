package io.github.fate_grand_automata.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import io.github.fate_grand_automata.ui.prefs.StatusWrapper

@Composable
private fun DeltaButton(
    currentValue: Int,
    onCurrentValueChange: (Int) -> Unit,
    onCommit: () -> Unit,
    valueRange: IntRange,
    delta: Int,
    text: String,
    enabled: Boolean,
) {
    val canDelta = (currentValue + delta) in valueRange
    val isEnabled = enabled && canDelta

    Surface(
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        shape = CircleShape,
    ) {
        StatusWrapper(enabled = isEnabled) {
            Text(
                text,
                modifier = Modifier
                    .holdRepeatClickable(
                        onRepeat = {
                            onCurrentValueChange((currentValue + delta).coerceIn(valueRange))
                        },
                        onEnd = onCommit,
                        enabled = isEnabled,
                    )
                    .padding(20.dp, 10.dp),
            )
        }
    }
}

/**
 * A value between a "-" and a "+" button. Holding a button keeps stepping.
 *
 * The value text is as wide as the wider of [valueRange]'s two ends, so the buttons don't move
 * when the number of digits changes.
 *
 * @param value the value to show; the stepper keeps its own copy while a button is held
 * @param onValueChange called once a button is released, not for every step while it is held
 * @param valueRange the value never leaves this range
 * @param enabled false disables both buttons and grays out the value
 * @param delta the step size, also applied to typed values starting at the lower bound
 * @param onInputChange reports edits before focus leaves the field, or null for incomplete input
 * @param valueRepresentation the text shown for a value, e.g. with a unit
 */
@Composable
fun Stepper(
    value: Int,
    onValueChange: (Int) -> Unit,
    valueRange: IntRange,
    enabled: Boolean = true,
    delta: Int = 1,
    onInputChange: ((Int?) -> Unit)? = null,
    valueRepresentation: (Int) -> String = { it.toString() },
) {
    var currentValue by remember(value) { mutableIntStateOf(value) }
    var isEditing by remember { mutableStateOf(false) }

    val onCommit = { onValueChange(currentValue.coerceIn(valueRange)) }
    val leaveEditor = { isEditing = false }

    Row(
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DeltaButton(
            currentValue = currentValue,
            onCurrentValueChange = {
                leaveEditor()
                currentValue = it
            },
            onCommit = onCommit,
            valueRange = valueRange,
            delta = -delta,
            text = "-",
            enabled = enabled,
        )

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .widthIn(min = 36.dp)
                .padding(horizontal = 5.dp),
        ) {
            // Invisible, only there to make the Box as wide as the widest value
            for (end in listOf(valueRange.first, valueRange.last)) {
                Text(
                    valueRepresentation(end),
                    modifier = Modifier
                        .alpha(0f)
                        .clearAndSetSemantics { },
                )
            }

            if (isEditing) {
                StepperValueEditor(
                    initial = currentValue,
                    valueRange = valueRange,
                    delta = delta,
                    onInputChange = onInputChange,
                    onSubmit = { parsed ->
                        currentValue = parsed
                        onCommit()
                        isEditing = false
                    },
                    onCancel = {
                        onInputChange?.invoke(currentValue)
                        isEditing = false
                    },
                )
            } else {
                StatusWrapper(enabled = enabled) {
                    Text(
                        valueRepresentation(currentValue),
                        textAlign = TextAlign.Center,
                        textDecoration = if (enabled) TextDecoration.Underline else null,
                        modifier = Modifier
                            .widthIn(min = 36.dp)
                            .clickable(enabled = enabled) { isEditing = true },
                    )
                }
            }
        }

        DeltaButton(
            currentValue = currentValue,
            onCurrentValueChange = {
                leaveEditor()
                currentValue = it
            },
            onCommit = onCommit,
            valueRange = valueRange,
            delta = delta,
            text = "+",
            enabled = enabled,
        )
    }
}

internal fun parseStepperInput(text: String, valueRange: IntRange, delta: Int): Int? {
    val value = text.trim().toIntOrNull() ?: return null
    if (delta == 1) return value.coerceIn(valueRange)
    return value.takeIf { it in valueRange && (it - valueRange.first) % delta == 0 }
}

@Composable
private fun StepperValueEditor(
    initial: Int,
    valueRange: IntRange,
    delta: Int,
    onInputChange: ((Int?) -> Unit)?,
    onSubmit: (Int) -> Unit,
    onCancel: () -> Unit,
) {
    var fieldValue by remember {
        mutableStateOf(
            TextFieldValue(
                text = initial.toString(),
                selection = TextRange(initial.toString().length),
            ),
        )
    }
    val focusRequester = remember { FocusRequester() }
    var hadFocus by remember { mutableStateOf(false) }

    fun submit() {
        val parsed = parseStepperInput(fieldValue.text, valueRange, delta)
        if (parsed != null) {
            onSubmit(parsed)
        } else {
            onCancel()
        }
    }

    BasicTextField(
        value = fieldValue,
        onValueChange = { next ->
            // digits only; keep empty so the user can clear before typing
            val filtered = next.text.filter { it.isDigit() }
            onInputChange?.invoke(parseStepperInput(filtered, valueRange, delta))
            fieldValue = next.copy(
                text = filtered,
                selection = TextRange(
                    next.selection.end.coerceIn(0, filtered.length),
                ),
            )
        },
        singleLine = true,
        textStyle = LocalTextStyle.current.copy(
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        ),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Number,
            imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { submit() }),
        modifier = Modifier
            .widthIn(min = 36.dp)
            .focusRequester(focusRequester)
            .onFocusChanged { state ->
                if (state.isFocused) {
                    hadFocus = true
                } else if (hadFocus) {
                    // tap outside the field: keep a valid typed value, otherwise restore
                    submit()
                }
            },
    )

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }
}
