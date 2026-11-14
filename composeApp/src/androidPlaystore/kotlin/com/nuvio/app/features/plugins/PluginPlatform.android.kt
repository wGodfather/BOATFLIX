package com.nuvio.app.features.plugins

import android.content.Context
import com.nuvio.app.core.network.IPv4FirstDns
import okhttp3.Dns

internal object PluginStorage {
    fun initialize(context: Context) = Unit
}

/** Play Store builds have no plugin runtime, so the plugin fetch client keeps the default DNS. */
internal val PluginFetchDns: Dns = IPv4FirstDns()
