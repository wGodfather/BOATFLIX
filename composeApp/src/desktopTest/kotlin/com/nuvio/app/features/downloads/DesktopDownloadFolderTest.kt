package com.nuvio.app.features.downloads

import java.io.File
import java.util.Properties
import kotlinx.serialization.json.Json
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DesktopDownloadFolderTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun record(fileName: String, directory: String? = null) = DownloadItem(
        id = fileName, contentType = "movie", parentMetaId = "tt1", parentMetaType = "movie", videoId = "tt1",
        title = "Film", streamTitle = "Film.2160p", providerName = "BOAT", sourceUrl = "https://example.invalid/f.mkv",
        fileName = fileName, status = DownloadStatus.Paused, createdAtEpochMs = 1, updatedAtEpochMs = 1,
        downloadDirectory = directory,
    )

    @Test fun onlyAnExistingWritableFolderIsUsable() {
        val folder = temporary.newFolder()
        assertTrue(isUsableDownloadFolder(folder))
        assertFalse(isUsableDownloadFolder(File(folder, "missing")), "a folder that is gone")
        assertFalse(isUsableDownloadFolder(File(folder, "file.txt").apply { writeText("x") }), "a file is not a folder")
        assertTrue(folder.deleteRecursively())
        assertFalse(isUsableDownloadFolder(folder), "removed after it was chosen")
    }

    @Test fun partialFilesAreRemovedFromTheFolderTheDownloadWasSavedTo() {
        val chosen = temporary.newFolder()
        val other = temporary.newFolder()
        val name = "Film 2160p_mh2x0k1a_1.mkv"
        val partial = File(chosen, "$name.part").apply { writeText("bytes") }
        val unrelated = File(other, "$name.part").apply { writeText("bytes") }
        assertTrue(removeDownloadPartialFiles(chosen, name))
        assertFalse(partial.exists())
        assertTrue(unrelated.exists(), "a file of the same name elsewhere is not touched")
        // A chosen folder that is gone has nothing left to remove.
        assertTrue(removeDownloadPartialFiles(File(chosen, "missing"), name))
    }

    @Test fun theStoredSettingsAreNeverReadAsADownloadList() {
        val file = File(temporary.newFolder(), "nuvio_downloads.properties")
        val properties = Properties()
        val item = record("A_mh2x_1.mkv", directory = "D:\\Filmler")
        properties.setProperty("downloads_1", """{"items":[${Json.encodeToString(DownloadItem.serializer(), item)}]}""")
        // The key DownloadsStorage keeps the settings under, in the same store.
        properties.setProperty("download_settings", encodeDownloadsSettings(DownloadsSettings(3, "D:\\Filmler")))
        file.outputStream().use { properties.store(it, "test") }

        val (load, records) = loadAllProfileDownloadRecords(file)
        assertEquals(DownloadRecordsLoad.Loaded, load)
        assertEquals(listOf("D:\\Filmler"), records.map { it.downloadDirectory })
    }
}
