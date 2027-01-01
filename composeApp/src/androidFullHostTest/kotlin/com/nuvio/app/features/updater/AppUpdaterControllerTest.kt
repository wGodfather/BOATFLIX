package com.nuvio.app.features.updater

import android.app.Application
import android.content.Context
import android.content.pm.ApplicationInfo
import com.nuvio.app.core.build.AppVersionConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withContext
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AppUpdaterControllerTest {
    private lateinit var scope: CoroutineScope
    private lateinit var preferences: UpdatePreferences

    @BeforeTest
    fun initialize() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("nuvio_updater", Context.MODE_PRIVATE).edit().clear().commit()
        context.applicationInfo.flags = context.applicationInfo.flags or ApplicationInfo.FLAG_DEBUGGABLE
        AndroidAppUpdaterPlatform.initialize(context)
        preferences = UpdatePreferences("1.1.0")
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    }

    @AfterTest
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun forcedChecksDoNotOfferEqualOrOlderVersions() {
        listOf(AppVersionConfig.VERSION_NAME, "0.0.0").forEach { tag ->
            val controller = controller { Result.success(update(tag)) }
            controller.checkForUpdates(force = true, showNoUpdateFeedback = false)

            assertFalse(controller.uiState.value.isUpdateAvailable)
            assertFalse(controller.uiState.value.showDialog)
            assertNull(controller.uiState.value.update)
        }
    }

    @Test
    fun manualChecksCanShowAnIgnoredNewerRelease() {
        AppUpdaterPlatform.setIgnoredTag("999.0.0")
        val controller = controller { Result.success(update("999.0.0")) }

        controller.checkForUpdates(force = false, showNoUpdateFeedback = false)
        assertFalse(controller.uiState.value.showDialog)
        controller.checkForUpdates(force = true, showNoUpdateFeedback = false)
        assertTrue(controller.uiState.value.showDialog)
        assertTrue(controller.uiState.value.isUpdateAvailable)
    }

    // This build has a single update channel (see UpdatePreferencesTest), so picking
    // another channel changes nothing and must not throw away an offered update.
    @Test
    fun selectingAChannelKeepsThePendingUpdate() {
        val controller = controller { Result.success(update("999.0.0")) }
        controller.checkForUpdates(force = true, showNoUpdateFeedback = false)
        val offered = controller.uiState.value
        assertTrue(offered.showDialog)
        assertEquals(UpdateChannel.ALL_RELEASES, offered.updateChannel)

        preferences.setChannel(UpdateChannel.BETA)

        assertEquals(offered, controller.uiState.value)
    }

    @Test
    fun aNewerCheckIgnoresTheLateResultOfTheOneItReplaced() {
        val oldResult = CompletableDeferred<Result<AppUpdate>>()
        val requestedChannels = mutableListOf<UpdateChannel>()
        val controller = controller { channel ->
            requestedChannels += channel
            if (requestedChannels.size == 1) {
                withContext(NonCancellable) { oldResult.await() }
            } else {
                Result.success(update("999.0.0"))
            }
        }
        controller.checkForUpdates(force = false, showNoUpdateFeedback = false)
        controller.checkForUpdates(force = true, showNoUpdateFeedback = false)
        oldResult.complete(Result.success(update("998.0.0")))

        assertEquals(listOf(UpdateChannel.ALL_RELEASES, UpdateChannel.ALL_RELEASES), requestedChannels)
        assertEquals("999.0.0", controller.uiState.value.update?.tag)
        assertTrue(controller.uiState.value.showDialog)
        assertFalse(controller.uiState.value.isChecking)
    }

    @Test
    fun noEligibleReleaseDoesNotOpenErrorDialog() {
        val controller = controller { Result.failure(NoChannelReleaseException()) }
        controller.checkForUpdates(force = true, showNoUpdateFeedback = false)

        assertFalse(controller.uiState.value.showDialog)
        assertFalse(controller.uiState.value.isChecking)
        assertNull(controller.uiState.value.errorMessage)
    }

    @Test
    fun selectingAChannelLeavesARunningDownloadAlone() {
        val requestedChannels = mutableListOf<UpdateChannel>()
        val controller = controller { channel ->
            requestedChannels += channel
            Result.success(update("999.0.0"))
        }
        controller.showDebugTestUpdate()
        controller.downloadUpdate()
        assertTrue(controller.uiState.value.isDownloading)

        preferences.setChannel(UpdateChannel.BETA)

        // The debug download keeps advancing on its own, so only what a channel
        // change would have reset is compared.
        val state = controller.uiState.value
        assertTrue(state.isDownloading)
        assertTrue(state.isDebugTest)
        assertEquals("9.9.9", state.update?.tag)
        assertEquals(UpdateChannel.ALL_RELEASES, state.updateChannel)
        assertTrue(requestedChannels.isEmpty())
    }

    @Test
    fun aCancelledDownloadCanBeStartedAgain() {
        val controller = controller { Result.success(update("999.0.0")) }
        controller.showDebugTestUpdate()
        controller.downloadUpdate()
        assertTrue(controller.uiState.value.isDownloading)

        controller.cancelDownload()

        val cancelled = controller.uiState.value
        assertFalse(cancelled.isDownloading)
        assertTrue(cancelled.showDialog)
        assertNull(cancelled.downloadProgress)
        assertNull(cancelled.downloadedUpdatePath)
        assertNull(cancelled.errorMessage)
        controller.downloadUpdate()
        assertTrue(controller.uiState.value.isDownloading)
    }

    @Test
    fun anUpdateThatArrivesDuringAFilmWaitsForTheViewer() {
        val arrived = CompletableDeferred<Result<String>>()
        val controller = AppUpdaterController(
            scope, preferences, { Result.success(update("999.0.0")) }, { _, _ -> arrived.await() },
        )
        controller.checkForUpdates(force = true, showNoUpdateFeedback = false)
        controller.downloadUpdate()
        assertTrue(controller.uiState.value.isDownloading)

        controller.playerOpen = true
        arrived.complete(Result.success("/updates/app.apk"))

        val ready = controller.uiState.value
        assertFalse(ready.isDownloading)
        assertEquals("/updates/app.apk", ready.downloadedUpdatePath)
        assertTrue(ready.showDialog, "the banner offers it after the film")
        // Either of the two is what starting the installation leaves behind in this test.
        assertFalse(ready.showInstallPermissionDialog)
        assertNull(ready.errorMessage)

        controller.playerOpen = false
        controller.installDownloadedUpdate()
        val started = controller.uiState.value
        assertTrue(started.showInstallPermissionDialog || started.errorMessage != null)
    }

    @Test
    fun aSkippedVersionIsNotOfferedAtTheNextStart() {
        val controller = controller { Result.success(update("999.0.0")) }
        controller.checkForUpdates(force = false, showNoUpdateFeedback = false)
        assertTrue(controller.uiState.value.showDialog)

        controller.ignoreThisVersion()
        assertFalse(controller.uiState.value.showDialog)

        val nextStart = controller { Result.success(update("999.0.0")) }
        nextStart.checkForUpdates(force = false, showNoUpdateFeedback = false)
        assertFalse(nextStart.uiState.value.showDialog)
    }

    @Test
    fun onlyPackagesOlderThanTheInstalledVersionAreCleanedUp() {
        val directory = Files.createTempDirectory("updates").toFile()
        val installed = File(directory, "BOATFLIX-Android-universal-1.47.apk").apply { writeText("old") }
        val pending = File(directory, "BOATFLIX-Android-universal-1.49.apk").apply { writeText("new") }
        installed.setLastModified(1_000_000L)
        pending.setLastModified(3_000_000L)

        deleteUpdatesOlderThan(directory, timeMillis = 2_000_000L)

        assertFalse(installed.exists())
        assertTrue(pending.exists())
        directory.deleteRecursively()
    }

    private fun controller(fetch: suspend (UpdateChannel) -> Result<AppUpdate>) =
        AppUpdaterController(scope, preferences, fetch)

    private fun update(tag: String) = AppUpdate(
        tag = tag,
        title = tag,
        notes = "",
        releaseUrl = null,
        assetName = "app.apk",
        assetUrl = "https://example.com/app.apk",
        assetSizeBytes = null,
    )
}
