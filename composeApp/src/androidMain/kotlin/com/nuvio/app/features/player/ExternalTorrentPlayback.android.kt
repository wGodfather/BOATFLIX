package com.nuvio.app.features.player

import android.app.Notification
import android.os.Build
import com.nuvio.app.R
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.features.p2p.P2pStreamingEngine

/**
 * The same foreground service as playback in this app: without it the system may freeze the process, and with it
 * the torrent, shortly after the other player covers the app. Builds without that service serve as long as the
 * system lets them.
 */
internal actual fun startExternalTorrentKeepAlive(title: String, text: String) {
    if (!AppFeaturePolicy.mediaPlaybackForegroundServiceEnabled) return
    val context = P2pStreamingEngine.appContext ?: return
    createNotificationChannel(context)
    val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        Notification.Builder(context, NOW_PLAYING_CHANNEL_ID)
    } else {
        @Suppress("DEPRECATION")
        Notification.Builder(context)
    }
    PlayerNowPlayingService.publish(
        context,
        builder
            .setSmallIcon(R.drawable.ic_notification_small)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(buildContentIntent(context))
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setShowWhen(false)
            .build(),
    )
}

internal actual fun stopExternalTorrentKeepAlive() {
    P2pStreamingEngine.appContext?.let { PlayerNowPlayingService.hide(it) }
}
