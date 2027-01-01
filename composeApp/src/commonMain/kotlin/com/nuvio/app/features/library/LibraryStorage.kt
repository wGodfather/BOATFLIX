package com.nuvio.app.features.library

internal expect object LibraryStorage {
    fun loadPayload(profileId: Int): String?
    fun savePayload(profileId: Int, payload: String)

    /** Sets aside a payload that cannot be decoded, before it is overwritten; the first one is kept. */
    fun keepDamagedPayload(profileId: Int, payload: String)
}
