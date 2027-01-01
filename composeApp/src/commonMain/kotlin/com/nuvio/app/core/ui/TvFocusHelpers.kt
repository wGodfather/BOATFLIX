package com.nuvio.app.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged

/**
 * TV only: moves the remote focus to this element when it appears (and again when [key] changes).
 * Use it on the primary action of dialogs, overlays and newly opened pages, where nothing would be
 * focused otherwise and the first OK press would do nothing. No-op on other platforms.
 */
@Composable
fun Modifier.tvInitialFocus(key: Any? = Unit): Modifier {
    if (!TvMode.isTv) return this
    val requester = remember { FocusRequester() }
    val focusMemory = LocalTvFocusMemory.current
    LaunchedEffect(key) {
        withFrameNanos { } // wait until the element is laid out (dialog windows attach a frame later)
        // A screen that came back puts the focus on the card that was opened; do not take it away from there. If
        // that card is gone or not on screen, the focus has to land here after all: without it OK would do nothing.
        if (focusMemory?.restorePending == true) {
            while (focusMemory.restorePending) withFrameNanos { }
            if (focusMemory.restored) return@LaunchedEffect
        }
        runCatching { requester.requestFocus() }
    }
    return this
        .focusRequester(requester)
        // Leaving from here (Play) must bring the viewer back here, not to a card visited before.
        .onFocusChanged { state -> if (state.isFocused) focusMemory?.lastId = 0 }
}

/**
 * TV only: routes D-pad DOWN from this control into [target]. A scroll container (LazyColumn, LazyVerticalGrid,
 * verticalScroll) is a focus group that the D-pad search judges by its own bounds, so a control floating on top
 * of a full-screen list (back button, header, top bar) is never "above" the list and DOWN finds nothing. Attach
 * [target] to the container with Modifier.focusRequester(target); focus then enters its first visible item.
 * Put this before the control's clickable/focusable. No-op on other platforms.
 */
fun Modifier.tvFocusDown(target: FocusRequester): Modifier =
    if (TvMode.isTv) this.focusProperties { down = target } else this
