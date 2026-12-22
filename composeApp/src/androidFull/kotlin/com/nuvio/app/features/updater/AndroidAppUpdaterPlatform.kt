package com.nuvio.app.features.updater

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import nuvio.composeapp.generated.resources.Res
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
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

object AndroidAppUpdaterPlatform {
    private const val preferencesName = "nuvio_updater"
    private const val ignoredTagKey = "ignored_release_tag"
    private const val updateChannelKey = "update_channel"

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(60, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private var appContext: Context? = null

    fun initialize(context: Context) {
        val app = context.applicationContext
        appContext = app
        thread(name = "boatflix-update-cleanup", isDaemon = true) {
            runCatching {
                // Anything downloaded before the running version was installed is that update or an
                // older one. A newer file may be the one the system installer is reading right now.
                val installedAt = app.packageManager.getPackageInfo(app.packageName, 0).lastUpdateTime
                deleteUpdatesOlderThan(updatesDir(app), installedAt)
            }
        }
    }

    private fun updatesDir(context: Context): File = File(context.cacheDir, "updates")

    fun getSupportedAbis(): List<String> = Build.SUPPORTED_ABIS?.toList().orEmpty()

    fun isDebugBuild(): Boolean {
        val context = appContext ?: return false
        return context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    }

    fun getIgnoredTag(): String? =
        preferences().getString(ignoredTagKey, null)

    fun setIgnoredTag(tag: String?) {
        preferences().edit().apply {
            if (tag == null) remove(ignoredTagKey) else putString(ignoredTagKey, tag)
        }.apply()
    }

    fun getUpdateChannel(): String? = preferences().getString(updateChannelKey, null)

    fun setUpdateChannel(channel: String) {
        preferences().edit().putString(updateChannelKey, channel).apply()
    }

    fun deleteDownloadedUpdate(path: String) {
        File(path).delete()
    }

    suspend fun downloadUpdateAsset(
        assetUrl: String,
        assetName: String,
        checksumsUrl: String?,
        expectedSizeBytes: Long?,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val context = requireContext()
            val safeName = assetName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val updatesDir = updatesDir(context)
            val destination = File(updatesDir, safeName)
            val tempFile = File(updatesDir, "$safeName.part")
            updatesDir.mkdirs()
            updatesDir.listFiles()?.forEach { it.delete() }

            // Only a file whose digest matched the release's SHA256SUMS.txt is ever
            // moved to the name the installer is handed.
            val expectedSha256 = checksumsUrl
                ?.let { fetchChecksums(it) }
                ?.let { findSha256ForAsset(it, assetName) }
                ?: error(updateIntegrityErrorMessage(UpdateIntegrityResult.CHECKSUM_MISSING))
            val digest = MessageDigest.getInstance("SHA-256")
            var downloadedBytes = 0L

            try {
                httpClient.executeCancellable(assetUrl) { response ->
                    if (!response.isSuccessful) {
                        error(runBlocking { getString(Res.string.updates_download_failed_http, response.code) })
                    }

                    val body = response.body ?: error(runBlocking { getString(Res.string.updates_empty_download_body) })
                    val totalBytes = body.contentLength().takeIf { it > 0L }
                    body.byteStream().use { input ->
                        FileOutputStream(tempFile).use { output ->
                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val read = input.read(buffer)
                                currentCoroutineContext().ensureActive()
                                if (read <= 0) break
                                output.write(buffer, 0, read)
                                digest.update(buffer, 0, read)
                                downloadedBytes += read
                                onProgress(downloadedBytes, totalBytes)
                            }
                            output.flush()
                        }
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
            } catch (t: Throwable) {
                if (tempFile.exists()) tempFile.delete()
                if (destination.exists()) destination.delete()
                throw t
            }

            destination.absolutePath
        }
    }

    private suspend fun fetchChecksums(url: String): String? =
        httpClient.executeCancellable(url) { response ->
            response.body?.string()?.takeIf { response.isSuccessful }
        }

    fun canRequestPackageInstalls(): Boolean {
        val context = appContext ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                context.packageManager.canRequestPackageInstalls()
            } catch (_: SecurityException) {
            
                true
            }
        } else {
            true
        }
    }

    /** False when the device has none of the screens where the permission can be given. */
    fun openUnknownSourcesSettings(): Boolean {
        val context = appContext ?: return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        // Some TV firmware has no screen for a single app, or none at all.
        return listOf(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")),
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES),
            Intent(Settings.ACTION_SECURITY_SETTINGS),
        ).any { intent ->
            runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        }
    }

    fun installDownloadedUpdate(path: String): Result<Unit> = runCatching {
        val context = requireContext()
        val apkFile = File(path)
        check(apkFile.exists()) { runBlocking { getString(Res.string.updates_downloaded_file_missing) } }

        val apkUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile,
        )

        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(apkUri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        context.startActivity(intent)
    }

    private fun preferences() = requireContext().getSharedPreferences(preferencesName, Context.MODE_PRIVATE)

    private fun requireContext(): Context =
        requireNotNull(appContext) { "AndroidAppUpdaterPlatform.initialize must be called before use." }
}

internal fun deleteUpdatesOlderThan(directory: File, timeMillis: Long) {
    directory.listFiles()?.forEach { file ->
        if (file.lastModified() < timeMillis) file.delete()
    }
}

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
