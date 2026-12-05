package com.nuvio.app.core.diagnostics

import kotlin.test.Test
import kotlin.test.assertEquals

class LogRedactionTest {
    @Test
    fun magnet_link_keeps_only_the_start_of_the_info_hash() {
        val magnet = "magnet:?xt=urn:btih:ABCDEF0123456789ABCDEF0123456789ABCDEF01" +
            "&dn=Some.Movie.2024&tr=udp%3A%2F%2Ftracker.example.org%3A1337%2Fannounce"
        assertEquals("Starting stream: magnet:abcdef01…", redactLogLine("Starting stream: $magnet"))
        assertEquals("add magnet:… failed", redactLogLine("add magnet:?dn=no-hash failed"))
    }

    @Test
    fun http_url_keeps_scheme_host_and_port_only() {
        assertEquals(
            "Stream URL: http://127.0.0.1:8092",
            redactLogLine("Stream URL: http://127.0.0.1:8092/stream/file.mkv?link=abcdef&index=1&play"),
        )
        assertEquals(
            "Fetch bridge error for GET https://cdn.example.com",
            redactLogLine("Fetch bridge error for GET https://user:secret@cdn.example.com/path/v.m3u8?token=xyz#frag"),
        )
        assertEquals("open HTTPS://example.org:8443 now", redactLogLine("open HTTPS://example.org:8443/a/b now"))
    }

    @Test
    fun public_and_private_ipv4_addresses_are_masked_but_loopback_and_unspecified_are_kept() {
        assertEquals(
            "peer <ip>:51413 local <ip> lan <ip> listen 0.0.0.0:8092 api 127.0.0.1:8092",
            redactLogLine("peer 203.0.113.7:51413 local 192.168.1.20 lan 10.0.0.5 listen 0.0.0.0:8092 api 127.0.0.1:8092"),
        )
        assertEquals("tracker http://<ip>:6969", redactLogLine("tracker http://198.51.100.23:6969/announce"))
    }

    @Test
    fun things_that_only_look_like_addresses_are_kept() {
        assertEquals("version 1.2.3.4.5 and 300.1.1.1", redactLogLine("version 1.2.3.4.5 and 300.1.1.1"))
    }

    @Test
    fun home_directory_prefix_becomes_tilde() {
        val home = "C:\\Users\\Example User"
        assertEquals(
            "open ~\\AppData\\Roaming\\BOATFLIX\\torrserver\\config.db",
            redactLogLine("open C:\\Users\\Example User\\AppData\\Roaming\\BOATFLIX\\torrserver\\config.db", home),
        )
        assertEquals("path c:/users/example user/x.log -> ~/x.log", redactLogLine("path c:/users/example user/x.log -> ~/x.log", null))
        assertEquals("path ~/x.log", redactLogLine("path c:/users/example user/x.log", home))
        assertEquals("home is ~", redactLogLine("home is C:\\Users\\Example User", "$home\\"))
        assertEquals(
            "other C:\\Users\\Example Username\\x",
            redactLogLine("other C:\\Users\\Example Username\\x", home),
        )
        assertEquals("/home/sample/file", redactLogLine("/home/sample/file", "/"))
        assertEquals("~/.config/boatflix", redactLogLine("/home/sample/.config/boatflix", "/home/sample"))
    }

    @Test
    fun lines_without_personal_data_pass_through_unchanged() {
        listOf(
            "",
            "TorrServer started successfully",
            "[server] Settings: cache 256 MB, peers 100",
            "error mpv=-13 current=true",
            "ftp://example.org/path is not touched",
        ).forEach { line -> assertEquals(line, redactLogLine(line, "C:\\Users\\Example User")) }
    }
}
