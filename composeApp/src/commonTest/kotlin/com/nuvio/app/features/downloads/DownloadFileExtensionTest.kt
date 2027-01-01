package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals

class DownloadFileExtensionTest {
    private fun extension(
        hint: String? = null,
        url: String = "https://cdn.example/video",
        isTorrent: Boolean = false,
        isHls: Boolean = false,
    ) = downloadFileExtension(hint, url, isTorrent, isHls)

    @Test fun aProgramExtensionIsNeverTakenFromTheAddon() {
        val names = listOf(
            "Movie.exe", "Movie.mkv.exe", "Movie.mkv.bat", "Movie.lnk", "Movie.scr", "Movie.msi", "Movie.js", "Movie.vbs",
            "Movie.ps1", "Movie.hta", "Movie.url", "Movie.iso", "Movie.html", "Movie.sh", "Movie.apk", "Movie.EXE ",
        )
        for (name in names) {
            assertEquals("mkv", extension(hint = name, url = "magnet:?xt=urn:btih:abc", isTorrent = true), name)
            assertEquals("mp4", extension(hint = name), name)
            assertEquals("mp4", extension(url = "https://cdn.example/$name"), name)
        }
        assertEquals("mp4", extension(url = "https://cdn.example/a.exe?name=x.mkv"))
        assertEquals("mp4", extension(url = "https://cdn.example/a.exe#x.mkv"))
        assertEquals("mp4", extension(hint = "Movie.exe", isHls = true))
    }

    @Test fun videoExtensionsAreKept() {
        for (known in listOf("mkv", "mp4", "avi", "ts", "m2ts", "webm", "mov", "wmv", "flv", "m4v", "mpg", "mpeg", "3gp")) {
            assertEquals(known, extension(hint = "Show/Season 1/Episode.01.$known", isTorrent = true))
            assertEquals(known, extension(url = "https://cdn.example/a/b.$known?token=1.2"))
        }
        assertEquals("mkv", extension(hint = "Movie.MKV"))
    }

    @Test fun theHintGoesBeforeTheAddress() {
        assertEquals("avi", extension(hint = "Movie.avi", url = "https://cdn.example/video.mkv"))
        assertEquals("mkv", extension(hint = "Movie.exe", url = "https://cdn.example/video.mkv"))
    }

    @Test fun namesWithoutAnExtensionGetTheUsualOne() {
        assertEquals("mkv", extension(isTorrent = true))
        assertEquals("mp4", extension(isHls = true))
        assertEquals("mp4", extension(url = "https://cdn.example/play"))
        assertEquals("mp4", extension(hint = "Movie"))
        assertEquals("mp4", extension(hint = ""))
    }
}
