package com.nuvio.app.features.player

/**
 * Whether the player pauses when its screen goes away (Home, another app, screen off).
 *
 * A TV has no controls for a film behind the launcher, so nothing plays on there. A torrent keeps downloading and
 * sharing as long as it plays, so it does not do that unseen either, also not in picture-in-picture with the screen
 * off. Other videos play on while picture-in-picture or the media notification can control them.
 */
internal fun pausesWhenHidden(
    isTv: Boolean,
    isTorrent: Boolean,
    isInPictureInPicture: Boolean,
    hasMediaControls: Boolean,
    isFinishing: Boolean,
): Boolean = isFinishing || isTv || isTorrent || (!isInPictureInPicture && !hasMediaControls)

/**
 * Remembers whether the app itself paused the player when its screen went away. Only then does the video continue when
 * the screen is back: what the viewer paused from the notification or a headset, or a call ended, stays paused.
 */
internal class HiddenPause {
    private var paused = false

    fun onHidden(wasPlaying: Boolean) {
        if (wasPlaying) paused = true
    }

    /** True once after [onHidden] stopped a playing video. */
    fun consume(): Boolean = paused.also { paused = false }
}
