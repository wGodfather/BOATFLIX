package com.nuvio.app.features.player

import androidx.compose.runtime.Composable

@Composable
internal actual fun rememberSubtitleFilePicker(onPicked: (PickedSubtitleFile) -> Unit): (() -> Unit)? = null
