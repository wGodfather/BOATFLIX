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
    fun ipv6_addresses_are_masked_but_loopback_and_unspecified_are_kept() {
        assertEquals(
            "Local IPs: [<ip> <ip> <ip>]",
            redactLogLine("Local IPs: [192.168.1.20 2001:db8:85a3::8a2e:370:7334 fd12:3456:789a:1::1]"),
        )
        assertEquals("peer [<ip>]:51413", redactLogLine("peer [2001:db8:0:1:2:3:4:5]:51413"))
        assertEquals("bind <ip>%eth0", redactLogLine("bind fe80::1c2d:3e4f%eth0"))
        assertEquals("open http://[<ip>]:6969", redactLogLine("open http://[2001:db8::1]:6969/announce"))
        assertEquals("mapped ::ffff:<ip>", redactLogLine("mapped ::ffff:203.0.113.7"))
        listOf("listen [::]:8092", "api [::1]:8092").forEach { assertEquals(it, redactLogLine(it)) }
    }

    @Test
    fun times_names_and_positions_with_colons_are_not_addresses() {
        listOf(
            "2026/12/05 21:51:59 System DNS check passed",
            "[2026-12-05 21:51:59 +0300 NIL github.com/anacrolix/torrent bep14.go:197]",
            "position 01:02:03.456 of 02:10:00",
            "at com.example.Player.load(Player.kt:12) | at a::b | std::string",
            "mac aa:bb:cc:dd:ee:0f",
        ).forEach { assertEquals(it, redactLogLine(it)) }
    }

    @Test
    fun torrent_names_and_full_hashes_in_torrserver_lines_are_removed() {
        val hash = "ABCDEF0123456789abcdef0123456789ABCDEF01"
        val created = redactLogLine("2026/12/05 21:51:59 Create cache for: Some Movie (2024) [1080p].mkv $hash")
        assertEquals("2026/12/05 21:51:59 Create cache for: <name> abcdef01…", created)
        assertEquals("Close cache for: <name>", redactLogLine("Close cache for: Some Show S01E02"))
        assertEquals("error add torrent: abcdef01… closed", redactLogLine("error add torrent: $hash closed"))
        assertEquals("v2 abcdef01…", redactLogLine("v2 $hash${"0".repeat(24)}"))
        assertEquals("id 0123456789abcdef", redactLogLine("id 0123456789abcdef"))
        // The export redacts lines that were already redacted when they were written.
        assertEquals(created, redactLogLine(created))
    }

    @Test
    fun names_of_removed_partial_downloads_are_removed() {
        assertEquals(
            "Removed leftover partial download <file> (1024 bytes)",
            redactLogLine("Removed leftover partial download Some Movie (2024)_mh2x0k1e_5.mkv.part (1024 bytes)"),
        )
        val skipped = "Leftover partial download sweep skipped: the downloads list could not be read"
        assertEquals(skipped, redactLogLine(skipped))
    }

    @Test
    fun credentials_outside_urls_are_removed() {
        assertEquals(
            "headers {Authorization=<redacted>, User-Agent=VLC}",
            redactLogLine("headers {Authorization=Bearer abc.def, User-Agent=VLC}"),
        )
        assertEquals("Cookie: <redacted>", redactLogLine("Cookie: session=abc; other=def"))
        assertEquals("GET /v1?api_key=<redacted>&page=2", redactLogLine("GET /v1?api_key=0123abc&page=2"))
        assertEquals(
            """{"access_token":"<redacted>","expires_in":3600}""",
            redactLogLine("""{"access_token":"s3cr3t-value","expires_in":3600}"""),
        )
        assertEquals("sent <redacted> twice", redactLogLine("sent Bearer 0123456789abcdef0123 twice"))
        assertEquals("jwt <redacted>", redactLogLine("jwt eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.c2lnbmF0dXJl"))
        assertEquals("Unexpected JSON token at offset 0", redactLogLine("Unexpected JSON token at offset 0"))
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
