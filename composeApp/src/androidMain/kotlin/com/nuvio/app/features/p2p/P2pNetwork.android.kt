package com.nuvio.app.features.p2p

import android.content.Context
import android.net.ConnectivityManager

/** Mobile data, or Wi-Fi that the user or the system marked as metered. */
internal fun isNetworkMetered(context: Context): Boolean =
    (context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager)?.isActiveNetworkMetered == true

/** False before the engine has a context (no activity was created yet). */
internal actual fun isP2pNetworkMetered(): Boolean =
    P2pStreamingEngine.appContext?.let { isNetworkMetered(it) } == true
