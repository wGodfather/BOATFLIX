package com.nuvio.app.features.downloads

import com.nuvio.app.core.storage.DesktopStorage
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.features.profiles.ProfileRepository
import java.io.File
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class MissingDownloadFileTest {
    @get:Rule val temporary = TemporaryFolder()

    // Writes the stored download list, so it only runs on the test data directory.
    private val usesTestData = System.getProperty(DesktopStorage.DATA_DIR_PROPERTY) != null

    @BeforeTest fun requireTestData() = assumeTrue(usesTestData)

    @AfterTest fun clearList() {
        if (!usesTestData) return
        DesktopStorage.store("nuvio_downloads").remove("downloads_${ProfileRepository.activeProfileId}")
        DownloadsRepository.onProfileChanged()
        NuvioToastController.dismiss()
    }

    private fun load(folder: File): DownloadItem {
        val item = DownloadItem(
            id = "missing", contentType = "movie", parentMetaId = "tt1", parentMetaType = "movie", videoId = "tt1",
            title = "Film", streamTitle = "Film.2160p", providerName = "BOAT", sourceUrl = "https://example.invalid/f.mkv",
            fileName = "Film_missing.mkv", status = DownloadStatus.Completed, createdAtEpochMs = 1, updatedAtEpochMs = 1,
            localFileUri = File(folder, "Film_missing.mkv").toURI().toString(), downloadedBytes = 9, totalBytes = 9,
            downloadDirectory = folder.path,
        )
        DownloadsStorage.savePayload(ProfileRepository.activeProfileId, """{"items":[${Json.encodeToString(item)}]}""")
        DownloadsRepository.onProfileChanged()
        return DownloadsRepository.uiState.value.items.single()
    }

    @Test fun aDeletedFileIsExplainedAndCanBeDownloadedAgain() {
        val item = load(temporary.newFolder())

        assertNull(DownloadsRepository.playableLocalFileUriOrExplain(item))

        val changed = DownloadsRepository.uiState.value.items.single()
        assertEquals(DownloadStatus.Failed, changed.status, "a failed download has a retry button")
        assertEquals(changed.errorMessage, assertNotNull(NuvioToastController.currentToast.value).message)
    }

    @Test fun aDriveThatIsNotConnectedChangesNothing() {
        val folder = temporary.newFolder()
        val item = load(folder)
        folder.deleteRecursively()

        assertNull(DownloadsRepository.playableLocalFileUriOrExplain(item))

        assertEquals(DownloadStatus.Completed, DownloadsRepository.uiState.value.items.single().status)
        assertNotNull(NuvioToastController.currentToast.value)
    }

    @Test fun aFileThatIsThereIsSimplyPlayed() {
        val folder = temporary.newFolder()
        File(folder, "Film_missing.mkv").writeText("film")
        val item = load(folder)
        NuvioToastController.dismiss()

        assertEquals(item.localFileUri, DownloadsRepository.playableLocalFileUriOrExplain(item))
        assertNull(NuvioToastController.currentToast.value)
    }
}
