package com.nuvio.app.features.player

import androidx.compose.runtime.Composable

// Android hands out content:// URIs, which neither the sidecar loader nor ExoPlayer's URL path reads yet.
@Composable
internal actual fun rememberSubtitleFilePicker(onPicked: (PickedSubtitleFile) -> Unit): (() -> Unit)? = null
