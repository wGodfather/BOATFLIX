package com.nuvio.app.core.diagnostics

import java.io.File
import java.nio.file.Files
import java.time.LocalDateTime
import java.util.zip.ZipFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DesktopDiagnosticsExportTest {
    @Test
    fun the_zip_holds_info_and_every_log_generation_with_personal_data_removed() {
        val directory = Files.createTempDirectory("diagnostics-export").toFile()
        try {
            val home = File(directory, "home/alice").absolutePath
            val logs = File(directory, "data/logs").apply { mkdirs() }
            File(logs, "app.log").writeText(
                "2026-12-06T10:00:00Z WARN P2p: add failed magnet:?xt=urn:btih:ABCDEF0123456789ABCDEF0123456789ABCDEF01&dn=Secret.Movie\n" +
                    "2026-12-06T10:00:01Z ERROR Net: peer 203.0.113.77 refused, loopback 127.0.0.1 ok\n",
            )
            File(logs, "app.log.1").writeText("old line in $home${File.separator}Downloads${File.separator}film.mkv\n")
            File(logs, "playback.log").writeText("open https://cdn.example.com/path/video.m3u8?sig=xyz\r\nsecond\n")
            File(logs, "nested").mkdirs()
            File(logs, "nested/inner.log").writeText("must not be read\n")
            File(directory, "data/nuvio_auth.properties").writeText("token=must-not-be-read\n")
            val target = File(directory, "out/diagnostics.zip")

            val entries = writeDiagnosticsZip(logs, target, "app.version: 1.0\nos.name: Test OS", home)

            val expected = listOf("info.txt", "logs/app.log", "logs/app.log.1", "logs/playback.log")
            assertEquals(expected, entries)
            val contents = ZipFile(target).use { zip ->
                zip.entries().toList().associate { entry ->
                    entry.name to zip.getInputStream(entry).readBytes().toString(Charsets.UTF_8)
                }
            }
            assertEquals(expected.toSet(), contents.keys)
            assertEquals("app.version: 1.0\nos.name: Test OS\n", contents.getValue("info.txt"))

            val all = contents.values.joinToString("\n")
            assertFalse(all.contains("magnet:?"))
            assertFalse(all.contains("Secret.Movie"))
            assertTrue(contents.getValue("logs/app.log").contains("magnet:abcdef01…"))
            assertFalse(all.contains("203.0.113.77"))
            assertTrue(contents.getValue("logs/app.log").contains("peer <ip> refused, loopback 127.0.0.1 ok"))
            assertFalse(all.contains(home))
            assertFalse(all.contains("alice"))
            assertTrue(contents.getValue("logs/app.log.1").contains("~${File.separator}Downloads"))
            assertEquals("open https://cdn.example.com\nsecond\n", contents.getValue("logs/playback.log"))
            assertFalse(all.contains("must not be read"))
            assertFalse(all.contains("must-not-be-read"))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun a_missing_logs_folder_gives_only_info_and_a_target_inside_the_folder_is_not_zipped_into_itself() {
        val directory = Files.createTempDirectory("diagnostics-export-edge").toFile()
        try {
            val missing = File(directory, "no-logs")
            val first = File(directory, "first.zip")
            assertEquals(listOf("info.txt"), writeDiagnosticsZip(missing, first, "x: 1", null))
            assertTrue(first.isFile)

            val logs = File(directory, "logs").apply { mkdirs() }
            File(logs, "app.log").writeText("line\n")
            val inside = File(logs, "export.zip")
            assertEquals(listOf("info.txt", "logs/app.log"), writeDiagnosticsZip(logs, inside, "x: 1", null))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun the_engine_file_is_described_or_reported_missing() {
        val bin = java.nio.file.Files.createTempDirectory("diagnostics-engine").toFile()
        try {
            assertEquals("missing", engineFileInfo(File(bin, "never-created")))
            assertEquals("missing", engineFileInfo(bin))
            val engine = File(bin, "windows-amd64/TorrServer.exe").apply { parentFile.mkdirs(); writeBytes(ByteArray(2048)) }
            engine.setLastModified(1_800_000_000_000L)
            assertEquals("windows-amd64/TorrServer.exe 2048 bytes 2027-01-15T08:00:00Z", engineFileInfo(bin))
        } finally {
            bin.deleteRecursively()
        }
    }

    @Test
    fun the_suggested_file_name_is_a_dated_zip() {
        assertEquals(
            "boatflix-diagnostics-20261206-150405.zip",
            defaultDiagnosticsFileName(LocalDateTime.of(2026, 12, 6, 15, 4, 5)),
        )
    }
}
