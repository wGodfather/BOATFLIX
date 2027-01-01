package com.nuvio.app.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager

/**
 * TV only: a Slider takes UP/DOWN as value changes; send them to focus navigation so the remote can leave it.
 * Every slider a TV can reach needs this, or the controls below it cannot be reached. LEFT/RIGHT change the value.
 */
@Composable
internal fun Modifier.tvSliderVerticalNavigation(): Modifier {
    if (!TvMode.isTv) return this
    val focusManager = LocalFocusManager.current
    return onPreviewKeyEvent { event ->
        when (event.key) {
            Key.DirectionUp -> {
                if (event.type == KeyEventType.KeyDown) focusManager.moveFocus(FocusDirection.Up)
                true
            }
            Key.DirectionDown -> {
                if (event.type == KeyEventType.KeyDown) focusManager.moveFocus(FocusDirection.Down)
                true
            }
            else -> false
        }
    }
}
