package com.nuvio.app.features.downloads

import android.app.Application
import android.content.Intent
import android.os.Looper
import androidx.work.testing.WorkManagerTestInitHelper
import com.nuvio.app.features.profiles.ProfileRepository
import java.io.File
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [ReplacingRenameAtomicFile::class])
class AndroidDownloadPauseResumeTest {
    private lateinit var context: Application
    private lateinit var scheduler: AndroidDownloadScheduler
    private val ends = mutableListOf<String>()

    @BeforeTest
    fun initialize() {
        context = RuntimeEnvironment.getApplication()
        DownloadsStorage.initialize(context)
        scheduler = DownloadsPlatformDownloader.scheduler(context)
    }

    // The repository and the scheduler live as long as the process, so every test uses its own download.
    private fun item(id: String) = downloadItem(id = id).copy(fileName = "$id.mkv", status = DownloadStatus.Paused)

    private fun start(item: DownloadItem): DownloadsTaskHandle = DownloadsPlatformDownloader.start(
        request = DownloadPlatformRequest(item),
        onProgress = { _, _ -> },
        onSuccess = { uri, _ -> ends += "success $uri" },
        onFailure = { ends += "failure $it" },
        onPaused = { ends += "paused" },
    )

    private fun loadIntoRepository(item: DownloadItem) {
        DownloadsStorage.savePayload(ProfileRepository.activeProfileId, """{"items":[${Json.encodeToString(item)}]}""")
        DownloadsRepository.onProfileChanged()
    }

    private fun row(id: String): DownloadItem? = DownloadsRepository.uiState.value.items.firstOrNull { it.id == id }

    private fun transfer(item: DownloadItem): AndroidDownloadTransfer = assertNotNull(scheduler.store.get(item.fileName))

    private fun complete(item: DownloadItem): String {
        val uri = File(scheduler.directory, item.fileName).toURI().toString()
        scheduler.store.update(item.fileName, transfer(item).generation) {
            it.copy(item = it.item.copy(status = DownloadStatus.Completed, localFileUri = uri, totalBytes = 5L))
        }
        return uri
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Test
    fun resumingStraightAfterAPauseStartsANewTransfer() {
        val item = item("pause-resume")
        loadIntoRepository(item)
        DownloadsRepository.resumeDownload(item.id)
        idle()
        val first = transfer(item)
        assertEquals(DownloadStatus.Downloading, first.item.status)

        DownloadsRepository.pauseDownload(item.id)
        assertEquals(DownloadStatus.Paused, row(item.id)?.status)
        assertEquals(DownloadStatus.Paused, transfer(item).item.status)
        DownloadsRepository.resumeDownload(item.id)

        val second = transfer(item)
        assertEquals(DownloadStatus.Downloading, second.item.status)
        assertNotEquals(first.generation, second.generation)
        // Nothing the paused attempt still has queued may touch the resumed row.
        idle()
        assertEquals(DownloadStatus.Downloading, row(item.id)?.status)
        scheduler.store.update(item.fileName, second.generation) { it.copy(item = it.item.copy(downloadedBytes = 42L)) }
        idle()
        assertEquals(42L, row(item.id)?.downloadedBytes)
    }

    @Test
    fun aPausedDownloadStaysPausedAfterItsAttemptEnded() {
        val item = item("pause-only")
        loadIntoRepository(item)
        DownloadsRepository.resumeDownload(item.id)
        idle()
        DownloadsRepository.pauseDownload(item.id)
        idle()
        assertEquals(DownloadStatus.Paused, row(item.id)?.status)
        assertEquals(DownloadStatus.Paused, transfer(item).item.status)
    }

    // Before Android 14 the transfer is WorkManager work; the job scheduler shadow of 34 does not keep
    // jobs of a namespace, so restoreItem would find the resumed transfer missing there.
    @Test
    @Config(sdk = [26])
    fun resumingFromTheNotificationAttachesToTheNewTransfer() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        val item = item("notification-resume")
        loadIntoRepository(item)
        DownloadsRepository.resumeDownload(item.id)
        idle()
        val first = transfer(item)

        // Both taps arrive before the app saw the pause.
        listOf(DownloadsNotificationActionReceiver.actionPause, DownloadsNotificationActionReceiver.actionResume).forEach {
            DownloadsNotificationActionReceiver().onReceive(context, Intent(it)
                .putExtra(DownloadsNotificationActionReceiver.extraDownloadId, item.id)
                .putExtra(AndroidDownloadScheduler.FILE_NAME, item.fileName))
        }
        idle()

        val second = transfer(item)
        assertNotEquals(first.generation, second.generation)
        assertEquals(DownloadStatus.Downloading, second.item.status)
        assertEquals(DownloadStatus.Downloading, row(item.id)?.status)
        scheduler.store.update(item.fileName, second.generation) { it.copy(item = it.item.copy(downloadedBytes = 42L)) }
        idle()
        assertEquals(42L, row(item.id)?.downloadedBytes)
    }

    @Test
    fun cancellingReportsOnePauseAndPausesTheTransfer() {
        val item = item("cancel-once")
        val handle = start(item)
        idle()

        handle.cancel()
        assertEquals(listOf("paused"), ends)
        handle.cancel()
        idle()

        assertEquals(listOf("paused"), ends)
        assertEquals(DownloadStatus.Paused, transfer(item).item.status)
    }

    @Test
    fun cancellingAfterTheEntryWasRemovedStillReportsTheEnd() {
        val item = item("cancel-removed")
        val handle = start(item)
        scheduler.remove(item.fileName)
        handle.cancel()
        idle()
        assertEquals(listOf("paused"), ends)
        assertNull(scheduler.store.get(item.fileName))
    }

    @Test
    fun cancellingAnOldAttemptReportsTheEndAndLeavesTheNewerTransferRunning() {
        val item = item("cancel-replaced")
        val handle = start(item)
        val first = transfer(item)
        scheduler.pause(item.fileName)
        val second = scheduler.enqueue(item)
        assertNotEquals(first.generation, second.generation)

        handle.cancel()
        idle()

        assertEquals(listOf("paused"), ends)
        assertEquals(second.generation, transfer(item).generation)
        assertEquals(DownloadStatus.Downloading, transfer(item).item.status)
    }

    @Test
    fun anEntryRemovedUnderARunningAttemptReportsTheEnd() {
        val item = item("removed-running")
        start(item)
        idle()
        scheduler.remove(item.fileName)
        idle()
        assertEquals(listOf("paused"), ends)
    }

    @Test
    fun cancellingATransferThatJustFinishedReportsItsSuccess() {
        val item = item("cancel-finished")
        val handle = start(item)
        val uri = complete(item)
        handle.cancel()
        idle()
        assertEquals(listOf("success $uri"), ends)
        assertEquals(DownloadStatus.Completed, transfer(item).item.status)
    }

    @Test
    fun removingADownloadThatJustFinishedDeletesItsVideo() {
        val item = item("remove-finished")
        loadIntoRepository(item)
        DownloadsRepository.resumeDownload(item.id)
        val video = File(scheduler.directory.apply { mkdirs() }, item.fileName).apply { writeText("video") }
        assertTrue(video.isFile)
        complete(item)

        DownloadsRepository.cancelDownload(item.id)
        idle()

        assertFalse(video.exists())
        assertNull(row(item.id))
        assertNull(scheduler.store.get(item.fileName))
    }
}
