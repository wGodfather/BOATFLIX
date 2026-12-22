package com.nuvio.app.features.updater

import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

internal const val windowsInstallResultFileName = "install-result.txt"
private const val windowsHelperReadyLine = "ready"
private const val windowsHelperReadyTimeoutSeconds = 20L

// Done, and the two codes for "done, Windows wants a restart".
private val windowsInstallSuccessCodes = setOf(0, 1641, 3010)

// Runs after the app has exited: files are not replaced under a running app, and a declined
// permission prompt or a failed setup ends with BOATFLIX open again instead of just gone.
// Every value arrives in an environment variable, so no path is ever quoted into the script.
// It holds no double quotes because it is itself one command line argument.
internal val windowsUpdateHelperScript: String = $$"""
    $waitFor = @($env:BOATFLIX_UPDATE_WAIT_PIDS -split ',')
    [Console]::Out.WriteLine('ready')
    Wait-Process -Id $waitFor -ErrorAction SilentlyContinue
    $code = 1
    try {
        $package = [char]34 + $env:BOATFLIX_UPDATE_PACKAGE + [char]34
        $installer = Join-Path $env:SystemRoot 'System32\msiexec.exe'
        $code = (Start-Process -FilePath $installer -ArgumentList '/i', $package -Wait -PassThru -ErrorAction Stop).ExitCode
    } catch { }
    Set-Content -LiteralPath $env:BOATFLIX_UPDATE_RESULT -Value $code -Encoding ASCII
    if (0, 1641, 3010 -contains $code) { Remove-Item -LiteralPath $env:BOATFLIX_UPDATE_PACKAGE -ErrorAction SilentlyContinue }
    if ($env:BOATFLIX_UPDATE_LAUNCHER) { Start-Process -FilePath $env:BOATFLIX_UPDATE_LAUNCHER -WorkingDirectory (Split-Path -LiteralPath $env:BOATFLIX_UPDATE_LAUNCHER) }
""".trimIndent()

internal fun windowsUpdateHelper(
    updateFile: File,
    launcherPath: String?,
    appProcessIds: List<Long>,
): ProcessBuilder {
    val builder = ProcessBuilder(
        // By full path: a bare name is looked up in the working directory first.
        "${System.getenv("SystemRoot")}\\System32\\WindowsPowerShell\\v1.0\\powershell.exe", "-WindowStyle", "Hidden", "-NoProfile", "-NonInteractive",
        "-Command", windowsUpdateHelperScript,
    )
    // Not the install directory, which a working directory would keep in use during setup.
    builder.directory(updateFile.absoluteFile.parentFile)
    builder.redirectError(ProcessBuilder.Redirect.DISCARD)
    builder.environment().putAll(
        mapOf(
            "BOATFLIX_UPDATE_PACKAGE" to updateFile.absolutePath,
            "BOATFLIX_UPDATE_RESULT" to File(updateFile.absoluteFile.parentFile, windowsInstallResultFileName).path,
            "BOATFLIX_UPDATE_LAUNCHER" to launcherPath.orEmpty(),
            "BOATFLIX_UPDATE_WAIT_PIDS" to appProcessIds.joinToString(","),
        ),
    )
    return builder
}

/** False when the script did not start, for example because PowerShell is blocked by policy. */
internal fun awaitWindowsUpdateHelper(helper: Process): Boolean = runCatching {
    helper.outputStream.close()
    CompletableFuture.supplyAsync { helper.inputStream.bufferedReader().readLine() }
        .get(windowsHelperReadyTimeoutSeconds, TimeUnit.SECONDS)
        ?.trim() == windowsHelperReadyLine
}.getOrDefault(false)

// The packaged launcher keeps a parent process of the same program open next to the JVM.
internal fun windowsAppProcessIds(launcherPath: String?): List<Long> {
    val current = ProcessHandle.current()
    val launcher = current.parent().orElse(null)?.takeIf { parent ->
        launcherPath != null && parent.info().command().orElse(null).equals(launcherPath, ignoreCase = true)
    }
    return listOfNotNull(current.pid(), launcher?.pid())
}

/** Reads the exit code the helper left behind, once; null when setup succeeded or never ran. */
internal fun takeWindowsInstallFailure(resultFile: File): Int? {
    if (!resultFile.isFile) return null
    val code = runCatching { resultFile.readText() }.getOrNull()?.trim()?.toIntOrNull()
    resultFile.delete()
    return code?.takeUnless { it in windowsInstallSuccessCodes }
}
