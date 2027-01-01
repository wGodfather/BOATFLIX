package com.nuvio.app.navigation

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf

/** True when SwiftUI owns the current iOS tab and navigation stack. */
val LocalUseNativeNavigation = staticCompositionLocalOf { false }

/**
 * True for immersive routes that intentionally keep their Compose-owned exit controls. Not static: it changes when the
 * player opens or closes, and a static local would recompose every screen below it at that moment.
 */
val LocalNativeNavigationBarHidden = compositionLocalOf { false }
