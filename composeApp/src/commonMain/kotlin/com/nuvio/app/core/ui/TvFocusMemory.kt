package com.nuvio.app.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.currentCompositeKeyHash
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import kotlinx.coroutines.delay

/** How long a screen that came back waits for its remembered card to show up before it gives up. */
private const val RESTORE_WINDOW_MS = 800L

/**
 * TV only: which card of a screen had the remote focus. A screen leaves composition while a details page or the
 * player is open; when it comes back nothing is focused, and the remote would start at the first control of the
 * window again. The fields are plain on purpose: a card reads them once, when it is composed, so moving the focus
 * from card to card recomposes nothing.
 */
internal class TvFocusMemory(initialId: Int) {
    /** The card that was focused last on this screen; 0 when there was none. */
    var lastId: Int = initialId

    /** True from the moment the screen comes back until the remembered card took the focus (or did not show up). */
    var restorePending: Boolean = initialId != 0

    /** True when the remembered card did take the focus; otherwise the screen's usual initial focus applies. */
    var restored: Boolean = false

    val requester = FocusRequester()
}

internal val LocalTvFocusMemory = staticCompositionLocalOf<TvFocusMemory?> { null }

private val TvFocusMemorySaver = Saver<TvFocusMemory, Int>(
    save = { it.lastId },
    restore = { TvFocusMemory(it) },
)

/** Gives [content] a [TvFocusMemory] that lives as long as the screen's saved state. Does nothing off TV. */
@Composable
internal fun TvFocusMemoryHost(content: @Composable () -> Unit) {
    if (!TvMode.isTv) {
        content()
        return
    }
    val memory = rememberSaveable(saver = TvFocusMemorySaver) { TvFocusMemory(0) }
    LaunchedEffect(memory) {
        // The remembered card may be gone (the list changed): the usual initial focus applies again after this.
        delay(RESTORE_WINDOW_MS)
        memory.restorePending = false
    }
    CompositionLocalProvider(LocalTvFocusMemory provides memory, content = content)
}

/**
 * TV only: remembers this element when it takes the remote focus and, when its screen comes back and it was the one
 * remembered, takes the focus again. Put it before the element's clickable. Does nothing off TV or without a
 * [TvFocusMemoryHost] above it.
 */
@Composable
internal fun Modifier.tvFocusMemory(): Modifier {
    if (!TvMode.isTv) return this
    val memory = LocalTvFocusMemory.current ?: return this
    // The identity saved state uses as well: the same for this element when its screen is composed again.
    @Suppress("DEPRECATION")
    val id = currentCompositeKeyHash
    val restoresHere = remember(memory) { memory.restorePending && memory.lastId == id }
    if (restoresHere) {
        LaunchedEffect(memory) {
            withFrameNanos { } // wait until the element is laid out
            if (memory.restorePending) {
                memory.restorePending = false
                runCatching { memory.requester.requestFocus() }
            }
        }
    }
    return this
        .then(if (restoresHere) Modifier.focusRequester(memory.requester) else Modifier)
        .onFocusChanged { state ->
            if (state.isFocused) {
                memory.lastId = id
                memory.restored = true
            }
        }
}
