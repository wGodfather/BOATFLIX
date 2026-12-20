package com.nuvio.app.core.auth

import com.nuvio.app.core.network.ServerConfiguration

/**
 * True when there is an account server to sign in to. Builds made without NUVIO_SUPABASE_URL /
 * NUVIO_SUPABASE_ANON_KEY have none, so email and TV sign-in cannot work there.
 */
internal fun ServerConfiguration.hasAccountBackend(): Boolean =
    backendUrl.isNotBlank() && publishableKey.isNotBlank()
