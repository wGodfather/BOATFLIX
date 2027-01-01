package com.nuvio.app.core.diagnostics

import android.content.Intent
import android.content.pm.ProviderInfo
import android.net.Uri
import android.os.Bundle
import androidx.core.content.FileProvider
import com.nuvio.app.R
import com.nuvio.app.core.ui.TvMode
import com.nuvio.app.features.downloads.PortableFileProviderRoots
import com.nuvio.app.features.downloads.forgetFileProviderRoots
import java.io.File
import java.util.zip.ZipFile
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [PortableFileProviderRoots::class])
class AndroidDiagnosticsExporterTest {
    @get:Rule val temporary = TemporaryFolder()

    @After
    fun leaveTvMode() {
        TvMode.isTv = false
    }

    @Test
    @Config(sdk = [28])
    fun aTvSavesTheArchiveInsteadOfOpeningAnEmptyShareSheet(): Unit = runBlocking {
        TvMode.isTv = true
        val application = RuntimeEnvironment.getApplication()
        val exporter = AndroidDiagnosticsExporter(application, DiagnosticsFileLog(File(temporary.root, "logs")))
        assertFalse(exporter.opensShareSheet)

        val path = exporter.export(exporter.chooseTarget("Export diagnostics"))

        assertNull(shadowOf(application).nextStartedActivity)
        assertEquals(application.getExternalFilesDir(null), File(path).parentFile)
        ZipFile(path).use { zip -> assertNotNull(zip.getEntry("info.txt")) }
    }

    @Test
    fun exportOpensTheShareSheetWithAReadableArchiveOfTheLog(): Unit = runBlocking {
        val application = RuntimeEnvironment.getApplication()
        shadowOf(application.packageManager).addOrUpdateProvider(
            ProviderInfo().apply {
                authority = "${application.packageName}.fileprovider"
                name = FileProvider::class.java.name
                packageName = application.packageName
                applicationInfo = application.applicationInfo
                grantUriPermissions = true
                metaData = Bundle().apply { putInt("android.support.FILE_PROVIDER_PATHS", R.xml.file_paths) }
            },
        )
        forgetFileProviderRoots()
        val log = DiagnosticsFileLog(File(temporary.root, "logs"))
        log.append { "ERROR NuvioPlayerDiag: no picture" }
        val exporter = AndroidDiagnosticsExporter(application, log)

        val path = exporter.export(exporter.chooseTarget("Export diagnostics"))

        val chooser = assertNotNull(shadowOf(application).nextStartedActivity)
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        val send = assertNotNull(chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java))
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals("application/zip", send.type)
        assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        val uri = assertNotNull(send.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
        assertEquals("${application.packageName}.fileprovider", uri.authority)
        assertEquals(File(path).name, uri.lastPathSegment)
        ZipFile(path).use { zip ->
            val text = zip.getInputStream(zip.getEntry("logs/app.log")).readBytes().toString(Charsets.UTF_8)
            assertTrue(text.contains("ERROR NuvioPlayerDiag: no picture"))
            val info = zip.getInputStream(zip.getEntry("info.txt")).readBytes().toString(Charsets.UTF_8)
            assertTrue(info.contains("android: ") && info.contains("abis: ") && info.contains("ram.total.mb: "))
        }
    }
}
