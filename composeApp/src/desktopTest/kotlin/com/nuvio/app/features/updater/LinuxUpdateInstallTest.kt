package com.nuvio.app.features.updater

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LinuxUpdateInstallTest {

    // The asset names of a real release, in the order the GitHub API returns them.
    private val releaseAssets = listOf(
        asset("Nuvio-Linux-x86_64-0.1.22-alpha.AppImage"),
        asset("Nuvio-Linux-x86_64-0.1.22-alpha.AppImage.zsync"),
        asset("Nuvio-Linux-x86_64-0.1.22-alpha.deb"),
        asset("Nuvio-Linux-x86_64-0.1.22-alpha.flatpak"),
        asset("Nuvio-Linux-x86_64-0.1.22-alpha.rpm"),
        asset("Nuvio-macOS-arm64-0.1.22-alpha.dmg"),
        asset("Nuvio-macOS-x86_64-0.1.22-alpha.dmg"),
        asset("Nuvio-Windows-x64-0.1.22-alpha.msi"),
    )

    @Test
    fun `rpm install is offered the rpm asset`() {
        assertEquals(
            "Nuvio-Linux-x86_64-0.1.22-alpha.rpm",
            selectFor(LinuxInstallMethod.RPM)?.name,
        )
    }

    @Test
    fun `deb install is offered the deb asset`() {
        assertEquals(
            "Nuvio-Linux-x86_64-0.1.22-alpha.deb",
            selectFor(LinuxInstallMethod.DEB)?.name,
        )
    }

    @Test
    fun `app image install is offered the image itself and never its zsync file`() {
        assertEquals(
            "Nuvio-Linux-x86_64-0.1.22-alpha.AppImage",
            selectFor(LinuxInstallMethod.APP_IMAGE)?.name,
        )
    }

    @Test
    fun `app image env wins over every other marker`() {
        val method = resolveLinuxInstallMethod(
            appImagePath = "/home/user/Apps/Nuvio.AppImage",
            appImageExists = true,
            flatpakId = "com.nuvio.media.desktop",
            flatpakInfoExists = true,
            launcherPath = "/opt/Nuvio/bin/Nuvio",
            isOwnedByRpm = { true },
            isOwnedByDpkg = { true },
        )

        assertEquals(LinuxInstallMethod.APP_IMAGE, method)
    }

    @Test
    fun `a stale app image path does not claim the install`() {
        val method = resolveLinuxInstallMethod(
            appImagePath = "/home/user/Apps/deleted.AppImage",
            appImageExists = false,
            flatpakId = null,
            flatpakInfoExists = false,
            launcherPath = "/opt/Nuvio/bin/Nuvio",
            isOwnedByRpm = { true },
            isOwnedByDpkg = { false },
        )

        assertEquals(LinuxInstallMethod.RPM, method)
    }

    @Test
    fun `flatpak is recognised from its sandbox marker file alone`() {
        val method = resolveLinuxInstallMethod(
            appImagePath = null,
            appImageExists = false,
            flatpakId = null,
            flatpakInfoExists = true,
            launcherPath = "/app/opt/Nuvio/bin/Nuvio",
            isOwnedByRpm = { false },
            isOwnedByDpkg = { false },
        )

        assertEquals(LinuxInstallMethod.FLATPAK, method)
    }

    @Test
    fun `dpkg ownership is only consulted when rpm does not claim the launcher`() {
        var rpmQueried = false
        var dpkgQueried = false

        val method = resolveLinuxInstallMethod(
            appImagePath = null,
            appImageExists = false,
            flatpakId = null,
            flatpakInfoExists = false,
            launcherPath = "/opt/Nuvio/bin/Nuvio",
            isOwnedByRpm = { rpmQueried = true; false },
            isOwnedByDpkg = { dpkgQueried = true; true },
        )

        assertEquals(LinuxInstallMethod.DEB, method)
        assertTrue(rpmQueried)
        assertTrue(dpkgQueried)
    }

    @Test
    fun `an unknown launcher is never handed to a package manager`() {
        var queried = false

        val method = resolveLinuxInstallMethod(
            appImagePath = null,
            appImageExists = false,
            flatpakId = null,
            flatpakInfoExists = false,
            launcherPath = null,
            isOwnedByRpm = { queried = true; true },
            isOwnedByDpkg = { queried = true; true },
        )

        assertEquals(LinuxInstallMethod.UNKNOWN, method)
        assertFalse(queried)
    }

    @Test
    fun `the jpackage launcher is preferred over the process command`() {
        assertEquals(
            "/opt/nuvio/bin/Nuvio",
            linuxLauncherPathFrom(
                jpackageAppPath = "/opt/nuvio/bin/Nuvio",
                processCommand = "/usr/lib/jvm/java-17-openjdk/bin/java",
            ),
        )
    }

    // rpm -qf answers for the distribution's own java package, so trusting the
    // JVM path would report a source run as a packaged install.
    @Test
    fun `a jvm process command is not treated as the installed launcher`() {
        assertNull(
            linuxLauncherPathFrom(
                jpackageAppPath = null,
                processCommand = "/usr/lib/jvm/java-17-openjdk/bin/java",
            ),
        )
    }

    @Test
    fun `a real launcher process command is still used when jpackage is silent`() {
        assertEquals(
            "/opt/nuvio/bin/Nuvio",
            linuxLauncherPathFrom(
                jpackageAppPath = "   ",
                processCommand = "/opt/nuvio/bin/Nuvio",
            ),
        )
    }

    @Test
    fun `an unresolved install keeps the previous asset list`() {
        assertEquals(
            listOf(".deb", ".AppImage"),
            linuxUpdateFileExtensions(LinuxInstallMethod.UNKNOWN),
        )
    }

    // The installer command takes the downloaded file's absolute path, which on a
    // Windows test run turns "/tmp/..." into "C:\tmp\...", so the expected path is
    // resolved the same way; on Linux it is exactly "/tmp/updates/...".
    @Test
    fun `a package install is handed to the desktop package handler`() {
        val updateFile = File("/tmp/updates/Nuvio.rpm")
        val command = linuxInstallerCommand(
            method = LinuxInstallMethod.RPM,
            updateFile = updateFile,
            appImagePath = null,
            currentPid = 4242L,
        )

        assertEquals(listOf("xdg-open", updateFile.absolutePath), command)
    }

    @Test
    fun `an app image replaces itself once this process is gone`() {
        val updateFile = File("/tmp/updates/Nuvio.AppImage")
        val command = linuxInstallerCommand(
            method = LinuxInstallMethod.APP_IMAGE,
            updateFile = updateFile,
            appImagePath = "/home/user/Apps/Nuvio.AppImage",
            currentPid = 4242L,
        )

        assertEquals("sh", command[0])
        assertEquals("-c", command[1])
        val script = command[2]
        val downloaded = updateFile.absolutePath
        assertTrue(script.contains("kill -0 4242"))
        assertTrue(script.contains("cp -f -- '$downloaded' '/home/user/Apps/Nuvio.AppImage'"))
        assertTrue(script.contains("exec '/home/user/Apps/Nuvio.AppImage'"))
        assertTrue(script.contains("else xdg-open '$downloaded'"))
    }

    @Test
    fun `an app image with no known path falls back to the desktop handler`() {
        val updateFile = File("/tmp/updates/Nuvio.AppImage")
        val command = linuxInstallerCommand(
            method = LinuxInstallMethod.APP_IMAGE,
            updateFile = updateFile,
            appImagePath = null,
            currentPid = 4242L,
        )

        assertEquals(listOf("xdg-open", updateFile.absolutePath), command)
    }

    @Test
    fun `a quote in the app image path cannot break out of the script`() {
        val script = appImageReplaceScript(
            downloadedPath = "/tmp/updates/Nuvio.AppImage",
            appImagePath = "/home/user/Ar'jun/Nuvio.AppImage",
            currentPid = 7L,
        )

        assertTrue(script.contains("'/home/user/Ar'\\''jun/Nuvio.AppImage'"))
        assertFalse(script.contains("Ar'jun"))
    }

    @Test
    fun `linux installs verify against the signed linux checksum pair`() {
        LinuxInstallMethod.entries.forEach { method ->
            val selector = linuxUpdateAssetSelector(method, listOf("x64", "x86_64", "amd64"))
            assertEquals("SHA256SUMS-Linux.txt", selector.checksumsAssetName)
            assertEquals("SHA256SUMS-Linux.txt.sig", selector.checksumsSignatureAssetName)
            assertEquals(linuxUpdateFileExtensions(method), selector.fileExtensions)
        }
    }

    @Test
    fun `a release without the linux signature is refused on linux`() {
        val response = """[
            {"tag_name": "1.46", "prerelease": true, "assets": [
                {"name": "BOATFLIX-Linux-x86_64-1.46.deb", "browser_download_url": "https://example.test/BOATFLIX-Linux-x86_64-1.46.deb"},
                {"name": "SHA256SUMS.txt", "browser_download_url": "https://example.test/SHA256SUMS.txt"},
                {"name": "SHA256SUMS.txt.sig", "browser_download_url": "https://example.test/SHA256SUMS.txt.sig"},
                {"name": "SHA256SUMS-Linux.txt", "browser_download_url": "https://example.test/SHA256SUMS-Linux.txt"}]}
        ]"""
        val update = AppUpdaterRepository.selectUpdate(
            responseBody = response,
            channel = UpdateChannel.ALL_RELEASES,
            supportedAbis = emptyList(),
            selector = linuxUpdateAssetSelector(LinuxInstallMethod.DEB, listOf("x86_64")),
        )

        assertNull(update?.checksumsSignatureUrl)
        // downloadUpdateAsset passes the missing signature on as null, which is refused.
        assertEquals(
            UpdateIntegrityResult.SIGNATURE_MISSING,
            verifyChecksumsSignature("checksums".encodeToByteArray(), null, updateSigningPublicKey),
        )
    }

    @Test
    fun `non linux selectors keep the main checksum pair`() {
        val selector = AppUpdateAssetSelector(fileExtensions = listOf(".msi", ".exe"))
        assertEquals("SHA256SUMS.txt", selector.checksumsAssetName)
        assertEquals("SHA256SUMS.txt.sig", selector.checksumsSignatureAssetName)
    }

    private fun selectFor(method: LinuxInstallMethod): AppUpdateAssetCandidate? =
        selectBestUpdateAsset(
            assets = releaseAssets,
            selector = AppUpdateAssetSelector(
                fileExtensions = linuxUpdateFileExtensions(method),
                preferredNameFragments = listOf("x64", "x86_64", "amd64", "linux"),
                fallbackNameFragments = listOf("universal", "all"),
            ),
        )

    private fun asset(name: String): AppUpdateAssetCandidate =
        AppUpdateAssetCandidate(
            name = name,
            downloadUrl = "https://example.test/$name",
        )
}
