package com.nuvio.app.core.ui

import androidx.compose.foundation.focusable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager

/**
 * Text input on TV. The Android TV keyboard opens as soon as a text field gains focus and then
 * captures the D-pad, so a field must not be reachable by the remote directly: the remote stops on
 * the field's container, OK starts editing (which focuses the field and opens the keyboard), and
 * up/down leave the field again. Elsewhere the modifiers are no-ops.
 */
@Stable
class TvTextFieldGate internal constructor() {
    var editing by mutableStateOf(false)
    internal val requester = FocusRequester()
}

@Composable
fun rememberTvTextFieldGate(): TvTextFieldGate = remember { TvTextFieldGate() }

/**
 * The element the remote stops on; turns OK into "start editing". Draws the TV focus outline unless
 * the caller draws its own focus state ([showFocusOutline] = false).
 */
@Composable
fun Modifier.tvTextFieldContainer(gate: TvTextFieldGate, showFocusOutline: Boolean = true): Modifier {
    if (!TvMode.isTv) return this
    val interactionSource = remember { MutableInteractionSource() }
    return this
        .onPreviewKeyEvent { event ->
            val isOk = event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter
            if (!gate.editing && isOk && event.type == KeyEventType.KeyDown) {
                gate.editing = true
                gate.requester.requestFocus()
                true
            } else {
                false
            }
        }
        .then(if (showFocusOutline) Modifier.indication(interactionSource, TvFocusIndication) else Modifier)
        .focusable(interactionSource = interactionSource)
}

/** The text field itself: focusable only while editing; up/down move on to the neighbouring control. */
@Composable
fun Modifier.tvTextFieldInner(gate: TvTextFieldGate): Modifier {
    if (!TvMode.isTv) return this
    val focusManager = LocalFocusManager.current
    return this
        .focusRequester(gate.requester)
        .focusProperties { canFocus = gate.editing }
        .onFocusChanged { if (!it.hasFocus) gate.editing = false }
        .onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (event.key) {
                Key.DirectionDown -> focusManager.moveFocus(FocusDirection.Down)
                Key.DirectionUp -> focusManager.moveFocus(FocusDirection.Up)
                else -> false
            }
        }
}

/**
 * Both gate modifiers on one element, for a text field composable that takes a single modifier
 * (OutlinedTextField, TextField, BasicTextField). No-op off TV.
 */
@Composable
fun Modifier.tvTextField(showFocusOutline: Boolean = true): Modifier {
    if (!TvMode.isTv) return this
    val gate = rememberTvTextFieldGate()
    return this.tvTextFieldContainer(gate, showFocusOutline).tvTextFieldInner(gate)
}
