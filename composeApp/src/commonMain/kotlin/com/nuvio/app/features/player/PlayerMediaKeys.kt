package com.nuvio.app.features.player

import androidx.compose.ui.input.key.Key

/** What a dedicated media key on a remote or keyboard asks the player to do. */
internal enum class PlayerMediaKeyAction {
    TogglePlayback,
    Play,
    Pause,
    Stop,
    FastForward,
    Rewind,
}

internal fun playerMediaKeyAction(key: Key): PlayerMediaKeyAction? = when (key) {
    Key.MediaPlayPause -> PlayerMediaKeyAction.TogglePlayback
    Key.MediaPlay -> PlayerMediaKeyAction.Play
    Key.MediaPause -> PlayerMediaKeyAction.Pause
    Key.MediaStop -> PlayerMediaKeyAction.Stop
    Key.MediaFastForward -> PlayerMediaKeyAction.FastForward
    Key.MediaRewind -> PlayerMediaKeyAction.Rewind
    else -> null
}

/**
 * Play state the key asks for, given the current one; null for the seek keys. Stop only pauses (like the
 * media session's stop), so the position is kept and play resumes from it.
 */
internal fun PlayerMediaKeyAction.targetIsPlaying(isPlaying: Boolean): Boolean? = when (this) {
    PlayerMediaKeyAction.TogglePlayback -> !isPlaying
    PlayerMediaKeyAction.Play -> true
    PlayerMediaKeyAction.Pause, PlayerMediaKeyAction.Stop -> false
    PlayerMediaKeyAction.FastForward, PlayerMediaKeyAction.Rewind -> null
}

/** Seek offset of one FF/RW key event, growing while the key is held like the D-pad seek; null for other keys. */
internal fun PlayerMediaKeyAction.seekOffsetMs(repeatCount: Int): Long? = when (this) {
    PlayerMediaKeyAction.FastForward -> remoteSeekStepMs(repeatCount)
    PlayerMediaKeyAction.Rewind -> -remoteSeekStepMs(repeatCount)
    else -> null
}
