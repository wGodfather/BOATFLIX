package com.nuvio.app.core.auth

import platform.Foundation.NSUserDefaults

actual object AuthStorage {
    private const val KEY_ANONYMOUS_USER_ID = "anonymous_user_id"
    private const val KEY_ACCOUNT_DATA_OWNER_ID = "account_data_owner_id"

    actual fun loadAnonymousUserId(): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(KEY_ANONYMOUS_USER_ID)

    actual fun saveAnonymousUserId(userId: String) {
        NSUserDefaults.standardUserDefaults.setObject(userId, forKey = KEY_ANONYMOUS_USER_ID)
    }

    actual fun clearAnonymousUserId() {
        NSUserDefaults.standardUserDefaults.removeObjectForKey(KEY_ANONYMOUS_USER_ID)
    }

    actual fun loadAccountDataOwnerId(): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(KEY_ACCOUNT_DATA_OWNER_ID)

    actual fun saveAccountDataOwnerId(userId: String) {
        NSUserDefaults.standardUserDefaults.setObject(userId, forKey = KEY_ACCOUNT_DATA_OWNER_ID)
    }
}
