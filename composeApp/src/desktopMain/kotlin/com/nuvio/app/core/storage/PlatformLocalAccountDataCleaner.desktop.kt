package com.nuvio.app.core.storage

internal actual object PlatformLocalAccountDataCleaner {
    actual fun wipe() {
        DesktopStorage.wipeAccountData()
    }

    actual fun removeProfile(profileId: Int) {
        DesktopStorage.removeProfileData(profileId)
    }
}
