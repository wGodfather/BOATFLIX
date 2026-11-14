package com.nuvio.app.core.ui

import androidx.compose.runtime.Composable
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState

// Compose Desktop sends an Esc that no focused element consumed to the window's
// navigation event dispatcher, the same dispatcher NavDisplay's back handler uses.
// Registering here gives Esc the Android back order: the innermost enabled handler
// (overlay, panel, sub-page) first, then the navigation stack. A host without a
// dispatcher (a bare test scene) keeps the previous no-op.
@Composable
actual fun PlatformBackHandler(
    enabled: Boolean,
    onBack: () -> Unit,
) {
    if (LocalNavigationEventDispatcherOwner.current == null) return
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = enabled,
        onBackCompleted = onBack,
    )
}
