package com.nuvio.app.core.diagnostics

import kotlin.test.Test
import kotlin.test.assertEquals

class AndroidLogRedactionTest {
    @Test
    fun `the app data directory becomes a tilde and names of watched files are removed`() {
        val files = "/data/user/0/com.example.app/files"
        assertEquals("open ~/databases/app.db", redactAndroidLogLine("open /data/data/com.example.app/databases/app.db"))
        assertEquals(
            "Cannot open file '<file>.mkv': No such file",
            redactAndroidLogLine("Cannot open file '$files/downloads/The Sub Movie (2024).mkv': No such file"),
        )
        assertEquals(
            "<file>.mkv: open failed: ENOENT",
            redactAndroidLogLine("/storage/emulated/0/Movies/Ocean's Movie: Part 2.mkv: open failed: ENOENT"),
        )
        assertEquals("load <file>.mp4", redactAndroidLogLine("load file:///storage/emulated/0/Movies/My%20Film.mp4"))
    }

    @Test
    fun `a shortened file name without its extension is removed too`() {
        assertEquals("loading <path>", redactAndroidLogLine("loading /storage/emulated/0/Movies/A Long Movie Tit"))
        assertEquals(
            "ERROR Player: loading <path>| at com.example.Player.load(Player.kt:1)",
            redactAndroidLogLine(
                "ERROR Player: loading /data/user/0/com.example.app/files/downloads/A Long Mov | at com.example.Player.load(Player.kt:1)",
            ),
        )
    }

    @Test
    fun `library paths and codec names stay readable`() {
        val library = "dlopen failed: /data/app/~~aB1==/com.example.app-x/lib/arm64/libmpv.so not found"
        assertEquals(library, redactAndroidLogLine(library))
        val decoders = "decoders mime=video/hevc codecs=hvc1.2.4.L153.90 count=1 [OMX.vendor.hevc.decoder type=hardware profile=false]"
        assertEquals(decoders, redactAndroidLogLine(decoders))
    }

    @Test
    fun `urls of every scheme keep only scheme and host`() {
        assertEquals("open https://cdn.example.com", redactAndroidLogLine("open https://u:p@cdn.example.com/Movie.mkv?token=x"))
        assertEquals("open rtmp://live.example.com now", redactAndroidLogLine("open rtmp://u:p@live.example.com/key now"))
        assertEquals("open content://media", redactAndroidLogLine("open content://media/external/video/12"))
        assertEquals("link boatflix://auth", redactAndroidLogLine("link boatflix://auth/trakt?code=abc"))
        assertEquals("stream http://127.0.0.1:8090", redactAndroidLogLine("stream http://127.0.0.1:8090/stream/x?link=abc"))
        assertEquals("peer <ip>:6881", redactAndroidLogLine("peer 203.0.113.7:6881"))
    }
}
