package com.nuvio.app.features.updater

import co.touchlab.kermit.Logger
import com.nuvio.app.core.build.AppVersionConfig
import com.nuvio.app.core.network.DesktopIPv4FirstDns
import com.nuvio.app.core.storage.DesktopStorage
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.updates_download_failed
import nuvio.composeapp.generated.resources.updates_download_failed_http
import nuvio.composeapp.generated.resources.updates_downloaded_file_missing
import nuvio.composeapp.generated.resources.updates_empty_download_body
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.jetbrains.compose.resources.getString
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.security.PublicKey
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.io.path.createDirectories
import kotlin.system.exitProcess

private const val desktopUpdaterPreferencesName = "nuvio_updater"
private const val ignoredTagKey = "ignored_release_tag"
private const val updateChannelKey = "update_channel"

// The read timeout is what ends a download whose server stops sending.
private val desktopUpdaterHttpClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .dns(DesktopIPv4FirstDns())
        .connectTimeout(60, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
}

actual object AppUpdaterPlatform {
    private val currentOs: DesktopUpdaterOs = DesktopUpdaterOs.current()
    private val store = DesktopStorage.store(desktopUpdaterPreferencesName)
    private val windowsInstallStarted = AtomicBoolean()
    actual val isDebugBuild: Boolean = false
    actual val hasSingleUpdateChannel: Boolean = true

    // Linux ships four package formats and the running app is the only place
    // that can tell which one it was installed from, so the format is resolved
    // once and then drives both the asset choice and the install command.
    private val linuxInstallMethod: LinuxInstallMethod by lazy {
        if (currentOs == DesktopUpdaterOs.LINUX) detectLinuxInstallMethod() else LinuxInstallMethod.UNKNOWN
    }

    // A Flatpak cannot install anything for itself: the sandbox has no write
    // access to /app and the manifest grants no talk-name for the host Flatpak
    // service, so the update belongs to the user's store, not to this dialog.
    actual val isSupported: Boolean
        get() = currentOs != DesktopUpdaterOs.UNKNOWN && linuxInstallMethod != LinuxInstallMethod.FLATPAK

    actual val releaseSource: AppUpdateReleaseSource = AppUpdateReleaseSource(
        owner = "wGodfather",
        repo = "BOATFLIX",
        channelBranch = null,
        includePrereleases = true,
        userAgent = "BOATFLIX",
    )

    actual val assetSelector: AppUpdateAssetSelector
        get() = currentOs.assetSelector(linuxInstallMethod)

    actual val currentVersionName: String = AppVersionConfig.DESKTOP_VERSION_NAME

    actual fun getSupportedAbis(): List<String> = emptyList()

    actual fun getIgnoredTag(): String? = store.getString(ignoredTagKey)

    actual fun setIgnoredTag(tag: String?) {
        store.putString(ignoredTagKey, tag)
    }

    actual fun getUpdateChannel(): String? = store.getString(updateChannelKey)

    actual fun setUpdateChannel(channel: String) {
        store.putString(updateChannelKey, channel)
    }

    actual fun deleteDownloadedUpdate(path: String) {
        File(path).delete()
    }

    actual suspend fun downloadUpdateAsset(
        assetUrl: String,
        assetName: String,
        checksumsUrl: String?,
        checksumsSignatureUrl: String?,
        expectedSizeBytes: Long?,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            downloadVerifiedUpdate(
                client = desktopUpdaterHttpClient,
                directory = updatesDir(),
                assetUrl = assetUrl,
                assetName = assetName,
                checksumsUrl = checksumsUrl,
                checksumsSignatureUrl = checksumsSignatureUrl,
                expectedSizeBytes = expectedSizeBytes,
                publicKey = updateSigningPublicKey,
                onProgress = onProgress,
            )
        }
    }

    actual fun canInstallDownloadedUpdate(): Boolean = true

    actual fun openInstallPermissionSettings(): Boolean = false

    actual fun installDownloadedUpdate(path: String): Result<Unit> = runCatching {
        val updateFile = File(path)
        check(updateFile.exists()) { runBlocking { getString(Res.string.updates_downloaded_file_missing) } }

        if (currentOs == DesktopUpdaterOs.WINDOWS && updateFile.extension.equals("msi", ignoreCase = true)) {
            startWindowsInstall(updateFile)
        } else {
            launchInstaller(updateFile)
            scheduleAppExit()
        }
    }

    actual fun takeFailedInstallCode(): Int? =
        takeWindowsInstallFailure(File(updatesDir(), windowsInstallResultFileName))

    private fun startWindowsInstall(updateFile: File) {
        if (!windowsInstallStarted.compareAndSet(false, true)) return
        thread(name = "boatflix-updater-install") {
            val helper = runCatching {
                val launcher = System.getProperty(jpackageAppPathProperty)
                windowsUpdateHelper(updateFile, launcher, windowsAppProcessIds(launcher)).start()
            }.getOrNull()
            if (helper == null || !awaitWindowsUpdateHelper(helper)) {
                // PowerShell is missing or blocked by policy. Setup still has to run, only
                // without anything that starts BOATFLIX again afterwards.
                helper?.destroyForcibly()
                val started = runCatching { ProcessBuilder(windowsInstallerCommand(updateFile)).start() }
                started.exceptionOrNull()?.let { error ->
                    Logger.withTag("AppUpdater").e(error) { "Windows Installer could not be started" }
                    windowsInstallStarted.set(false)
                    return@thread
                }
            }
            // The helper waits for this process, so a hanging shutdown hook must not hold it up.
            thread(name = "boatflix-updater-halt", isDaemon = true) {
                Thread.sleep(10_000)
                Runtime.getRuntime().halt(0)
            }
            exitProcess(0)
        }
    }

    private fun updatesDir(): File =
        File(DesktopStorage.rootDir.resolve("updates").also { it.createDirectories() }.toUri())

    private fun launchInstaller(updateFile: File) {
        val command = when (currentOs) {
            DesktopUpdaterOs.WINDOWS -> windowsInstallerCommand(updateFile)
            DesktopUpdaterOs.MACOS -> listOf("open", updateFile.absolutePath)
            DesktopUpdaterOs.LINUX -> linuxInstallerCommand(
                method = linuxInstallMethod,
                updateFile = updateFile,
                appImagePath = System.getenv(appImageEnvName),
                currentPid = ProcessHandle.current().pid(),
            )
            DesktopUpdaterOs.UNKNOWN -> error("Desktop updates are not supported on this operating system.")
        }
        ProcessBuilder(command).start()
    }

    private fun scheduleAppExit() {
        thread(name = "nuvio-updater-exit", isDaemon = true) {
            Thread.sleep(500)
            exitProcess(0)
        }
    }
}

internal suspend fun downloadVerifiedUpdate(
    client: OkHttpClient,
    directory: File,
    assetUrl: String,
    assetName: String,
    checksumsUrl: String?,
    checksumsSignatureUrl: String?,
    expectedSizeBytes: Long?,
    publicKey: PublicKey,
    onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
): String {
    clearDir(directory)
    val safeName = assetName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
    val destination = File(directory, safeName)
    val tempFile = File(directory, "$safeName.part")

    // The installer is only ever launched from a file whose digest matched the
    // release's SHA256SUMS.txt, so a release without one is refused up front.
    // The checksums themselves count only once their signature verifies over
    // the exact bytes downloaded here.
    val checksums = checksumsUrl
        ?.let { client.fetchBytes(it) }
        ?: error(updateIntegrityErrorMessage(UpdateIntegrityResult.CHECKSUM_MISSING))
    val signatureCheck = verifyChecksumsSignature(
        checksums = checksums,
        signature = checksumsSignatureUrl?.let { client.fetchBytes(it) },
        publicKey = publicKey,
    )
    if (!signatureCheck.allowsInstall) error(updateIntegrityErrorMessage(signatureCheck))
    val expectedSha256 = findSha256ForAsset(checksums.decodeToString(), assetName)
        ?: error(updateIntegrityErrorMessage(UpdateIntegrityResult.CHECKSUM_MISSING))
    val digest = MessageDigest.getInstance("SHA-256")
    var downloadedBytes = 0L

    try {
        client.executeCancellable(assetUrl) { response ->
            if (!response.isSuccessful) {
                error(getString(Res.string.updates_download_failed_http, response.code))
            }
            val body = response.body ?: error(getString(Res.string.updates_empty_download_body))
            val totalBytes = body.contentLength().takeIf { it > 0L }
            body.byteStream().use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        downloadedBytes += read.toLong()
                        onProgress(downloadedBytes, totalBytes)
                    }
                    output.flush()
                }
            }
            if (totalBytes != null && downloadedBytes != totalBytes) {
                error(getString(Res.string.updates_download_failed))
            }
        }

        val integrity = checkDownloadedUpdate(
            expectedSha256 = expectedSha256,
            actualSha256 = digest.digest().toLowerHex(),
            expectedSizeBytes = expectedSizeBytes,
            actualSizeBytes = downloadedBytes,
        )
        if (!integrity.allowsInstall) error(updateIntegrityErrorMessage(integrity))

        if (!tempFile.renameTo(destination)) {
            tempFile.copyTo(destination, overwrite = true)
            tempFile.delete()
        }
        return destination.absolutePath
    } catch (t: Throwable) {
        if (tempFile.exists()) tempFile.delete()
        if (destination.exists()) destination.delete()
        throw t
    }
}

private fun clearDir(dirPath: File) {
    if (dirPath.exists() and dirPath.isDirectory) {
        dirPath.listFiles()?.forEach { file ->
            file.deleteRecursively()
        }
    }
}

private suspend fun OkHttpClient.fetchBytes(url: String): ByteArray? =
    executeCancellable(url) { response -> response.body?.bytes()?.takeIf { response.isSuccessful } }

// A blocked read ignores coroutine cancellation, so cancelling closes the connection under it.
// The caller still returns only after the block has cleaned up its files.
private suspend fun <T> OkHttpClient.executeCancellable(
    url: String,
    onResponse: suspend (Response) -> T,
): T = coroutineScope {
    val call = newCall(Request.Builder().url(url).build())
    val canceller = launch(start = CoroutineStart.UNDISPATCHED) {
        try {
            awaitCancellation()
        } finally {
            call.cancel()
        }
    }
    try {
        call.execute().use { onResponse(it) }
    } finally {
        canceller.cancel()
    }
}

private enum class DesktopUpdaterOs {
    WINDOWS,
    MACOS,
    LINUX,
    UNKNOWN;

    fun assetSelector(linuxInstallMethod: LinuxInstallMethod): AppUpdateAssetSelector {
        val archFragments = desktopArchitectureFragments()
        return when (this) {
            WINDOWS -> AppUpdateAssetSelector(
                fileExtensions = listOf(".msi", ".exe"),
                preferredNameFragments = archFragments + listOf("windows", "win"),
                fallbackNameFragments = listOf("universal", "all"),
            )
            MACOS -> AppUpdateAssetSelector(
                fileExtensions = listOf(".dmg", ".pkg"),
                preferredNameFragments = archFragments + listOf("macos", "mac", "darwin"),
                fallbackNameFragments = listOf("universal", "all"),
            )
            LINUX -> linuxUpdateAssetSelector(linuxInstallMethod, archFragments)
            UNKNOWN -> AppUpdateAssetSelector(fileExtensions = emptyList())
        }
    }

    companion object {
        fun current(): DesktopUpdaterOs {
            val osName = System.getProperty("os.name").orEmpty().lowercase(Locale.ROOT)
            return when {
                osName.contains("win") -> WINDOWS
                osName.contains("mac") -> MACOS
                osName.contains("linux") -> LINUX
                else -> UNKNOWN
            }
        }
    }
}

private fun desktopArchitectureFragments(): List<String> {
    val arch = System.getProperty("os.arch").orEmpty().lowercase(Locale.ROOT)
    return when {
        arch == "aarch64" || arch == "arm64" -> listOf("arm64", "aarch64")
        arch == "x86" || arch == "i386" || arch == "i686" -> listOf("x86", "i386", "i686")
        arch.contains("64") -> listOf("x64", "x86_64", "amd64")
        else -> emptyList()
    }
}

internal fun windowsInstallerCommand(updateFile: File): List<String> {
    if (!updateFile.extension.equals("msi", ignoreCase = true)) {
        return listOf(updateFile.absolutePath)
    }

    return listOf("msiexec", "/i", updateFile.absolutePath)
}

internal enum class LinuxInstallMethod {
    APP_IMAGE,
    FLATPAK,
    RPM,
    DEB,
    UNKNOWN,
}

internal const val appImageEnvName = "APPIMAGE"
private const val flatpakIdEnvName = "FLATPAK_ID"
private const val flatpakInfoPath = "/.flatpak-info"
private const val jpackageAppPathProperty = "jpackage.app-path"
private const val javaExecutableName = "java"
private const val packageQueryTimeoutSeconds = 3L
private const val appImageExitWaitTicks = 100

// A release carries every Linux format at once, so the extension list has to be
// the one the running install can actually consume. An unresolved install keeps
// the previous list, leaving source and tarball builds no worse off than before.
internal fun linuxUpdateFileExtensions(method: LinuxInstallMethod): List<String> = when (method) {
    LinuxInstallMethod.APP_IMAGE -> listOf(".AppImage")
    LinuxInstallMethod.RPM -> listOf(".rpm")
    LinuxInstallMethod.DEB -> listOf(".deb")
    LinuxInstallMethod.FLATPAK -> emptyList()
    LinuxInstallMethod.UNKNOWN -> listOf(".deb", ".AppImage")
}

// The Linux packages are not listed in the release's SHA256SUMS.txt, so a Linux
// install trusts only SHA256SUMS-Linux.txt and its own signature. A release whose
// Linux list is unsigned is refused like any unsigned release, never checked
// against the main pair instead.
internal fun linuxUpdateAssetSelector(
    method: LinuxInstallMethod,
    archFragments: List<String>,
): AppUpdateAssetSelector = AppUpdateAssetSelector(
    fileExtensions = linuxUpdateFileExtensions(method),
    preferredNameFragments = archFragments + listOf("linux"),
    fallbackNameFragments = listOf("universal", "all"),
    checksumsAssetName = linuxUpdateChecksumsAssetName,
    checksumsSignatureAssetName = linuxUpdateChecksumsSignatureAssetName,
)

internal fun resolveLinuxInstallMethod(
    appImagePath: String?,
    appImageExists: Boolean,
    flatpakId: String?,
    flatpakInfoExists: Boolean,
    launcherPath: String?,
    isOwnedByRpm: (String) -> Boolean,
    isOwnedByDpkg: (String) -> Boolean,
): LinuxInstallMethod {
    if (!appImagePath.isNullOrBlank() && appImageExists) return LinuxInstallMethod.APP_IMAGE
    if (!flatpakId.isNullOrBlank() || flatpakInfoExists) return LinuxInstallMethod.FLATPAK

    val path = launcherPath?.takeIf { it.isNotBlank() } ?: return LinuxInstallMethod.UNKNOWN
    if (isOwnedByRpm(path)) return LinuxInstallMethod.RPM
    if (isOwnedByDpkg(path)) return LinuxInstallMethod.DEB
    return LinuxInstallMethod.UNKNOWN
}

private fun detectLinuxInstallMethod(): LinuxInstallMethod {
    val appImagePath = System.getenv(appImageEnvName)
    return resolveLinuxInstallMethod(
        appImagePath = appImagePath,
        appImageExists = !appImagePath.isNullOrBlank() && File(appImagePath).exists(),
        flatpakId = System.getenv(flatpakIdEnvName),
        flatpakInfoExists = File(flatpakInfoPath).exists(),
        launcherPath = linuxLauncherPath(),
        isOwnedByRpm = { path -> packageQuerySucceeds(listOf("rpm", "-qf", path)) },
        isOwnedByDpkg = { path -> packageQuerySucceeds(listOf("dpkg", "-S", path)) },
    )
}

private fun linuxLauncherPath(): String? = linuxLauncherPathFrom(
    jpackageAppPath = System.getProperty(jpackageAppPathProperty),
    processCommand = ProcessHandle.current().info().command().orElse(null),
)

// jpackage records the launcher it started, which is the only path that belongs
// to this app's package. Without it the process command is the JVM itself, and
// the JVM belongs to the distribution's own java package -- asking rpm or dpkg
// who owns that would report a packaged install that is not Nuvio, so a source
// or tarball run is left unresolved instead.
internal fun linuxLauncherPathFrom(
    jpackageAppPath: String?,
    processCommand: String?,
): String? {
    jpackageAppPath?.takeIf { it.isNotBlank() }?.let { return it }

    return processCommand?.takeIf { it.isNotBlank() && File(it).name != javaExecutableName }
}

private fun packageQuerySucceeds(command: List<String>): Boolean = runCatching {
    val process = ProcessBuilder(command)
        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
        .redirectError(ProcessBuilder.Redirect.DISCARD)
        .start()
    if (!process.waitFor(packageQueryTimeoutSeconds, TimeUnit.SECONDS)) {
        process.destroyForcibly()
        return@runCatching false
    }
    process.exitValue() == 0
}.getOrDefault(false)

internal fun linuxInstallerCommand(
    method: LinuxInstallMethod,
    updateFile: File,
    appImagePath: String?,
    currentPid: Long,
): List<String> {
    if (method == LinuxInstallMethod.APP_IMAGE && !appImagePath.isNullOrBlank()) {
        return listOf("sh", "-c", appImageReplaceScript(updateFile.absolutePath, appImagePath, currentPid))
    }

    return listOf("xdg-open", updateFile.absolutePath)
}

// An AppImage has no installer: updating one means replacing the file that is
// running. The copy waits for this process to exit first, both because the
// running image is still mounted from that file and because a half-written one
// would leave nothing to start. When the image sits somewhere this user cannot
// write, the download is handed to the desktop rather than failing in silence.
internal fun appImageReplaceScript(
    downloadedPath: String,
    appImagePath: String,
    currentPid: Long,
): String {
    val downloaded = singleQuote(downloadedPath)
    val target = singleQuote(appImagePath)
    return buildString {
        append("i=0; ")
        append("while [ \$i -lt $appImageExitWaitTicks ] && kill -0 $currentPid 2>/dev/null; do ")
        append("sleep 0.1; i=\$((i+1)); ")
        append("done; ")
        append("if cp -f -- $downloaded $target; then ")
        append("chmod +x -- $target; rm -f -- $downloaded; exec $target; ")
        append("else xdg-open $downloaded; fi")
    }
}

private fun singleQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
