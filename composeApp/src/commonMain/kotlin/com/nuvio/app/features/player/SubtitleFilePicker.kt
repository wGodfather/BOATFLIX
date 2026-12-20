package com.nuvio.app.features.player

import androidx.compose.runtime.Composable

/** A subtitle file the user picked: [source] is what the player opens, [displayName] is the file name. */
internal data class PickedSubtitleFile(val source: String, val displayName: String)

/**
 * Returns an action that asks the user for a local .srt/.ass/.vtt file and reports the pick,
 * or null on platforms that have no subtitle file picker (the button is hidden there).
 */
@Composable
internal expect fun rememberSubtitleFilePicker(onPicked: (PickedSubtitleFile) -> Unit): (() -> Unit)?
