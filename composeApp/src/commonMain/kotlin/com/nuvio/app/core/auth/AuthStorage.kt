package com.nuvio.app.core.auth

internal expect object AuthStorage {
    fun loadAnonymousUserId(): String?
    fun saveAnonymousUserId(userId: String)
    fun clearAnonymousUserId()
    fun loadAccountDataOwnerId(): String?
    fun saveAccountDataOwnerId(userId: String)
}
