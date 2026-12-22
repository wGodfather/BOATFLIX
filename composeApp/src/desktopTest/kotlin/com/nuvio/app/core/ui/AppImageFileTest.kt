package com.nuvio.app.core.ui

import com.nuvio.app.core.storage.DesktopStorage
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AppImageFileTest {
    @Test
    fun onlyFilesInTheAppsCacheAreAppImages() {
        val avatar = DesktopStorage.cacheDir.resolve("member_profile_avatars").resolve("avatar 1")
        assertTrue(isAppImageFile(avatar.toFile().toURI().toString()))
        listOf(
            DesktopStorage.cacheDir.resolve("..").resolve("nuvio_auth.properties").toFile().toURI().toString(),
            "file://server/share/poster.png",
            "file:////server/share/poster.png",
            "file:/%5C%5Cserver%5Cshare%5Cposter.png",
            "\\\\server\\share\\poster.png",
            "C:\\poster.png",
        ).forEach { assertFalse(isAppImageFile(it), it) }
    }
}
