package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopExternalPlayerLaunchTest {

    private fun windows(env: Map<String, String>, path: List<String> = emptyList(), existing: Set<String>) =
        detectDesktopPlayers(true, false, env, path) { it in existing }

    @Test
    fun windowsPrefersVlcOverOthers() {
        val vlc = "C:\\Program Files\\VideoLAN\\VLC\\vlc.exe"
        val result = windows(
            env = mapOf("ProgramFiles" to "C:\\Program Files"),
            path = listOf("C:\\tools"),
            existing = setOf(vlc, "C:\\tools\\mpv.exe"),
        )
        assertEquals(listOf("VLC", "mpv"), result.map { it.name })
        assertEquals(vlc, result.first().path)
    }

    @Test
    fun windowsChecksX86FolderAndScoop() {
        val vlc = "C:\\Program Files (x86)\\VideoLAN\\VLC\\vlc.exe"
        val mpv = "C:\\Users\\a\\scoop\\shims\\mpv.exe"
        val result = windows(
            env = mapOf("ProgramFiles(x86)" to "C:\\Program Files (x86)", "USERPROFILE" to "C:\\Users\\a"),
            existing = setOf(vlc, mpv),
        )
        assertEquals(listOf(vlc, mpv), result.map { it.path })
    }

    @Test
    fun windowsFindsMpcAndPotPlayer() {
        val env = mapOf("ProgramFiles" to "C:\\Program Files")
        val result = windows(
            env = env,
            existing = setOf(
                "C:\\Program Files\\MPC-HC\\mpc-hc64.exe",
                "C:\\Program Files\\DAUM\\PotPlayer\\PotPlayerMini64.exe",
            ),
        )
        assertEquals(listOf("MPC-HC", "PotPlayer"), result.map { it.name })
    }

    @Test
    fun noPlayersFoundGivesEmptyList() {
        assertEquals(emptyList(), windows(emptyMap(), listOf("C:\\x"), emptySet()))
    }

    @Test
    fun linuxUsesPathAndMacAddsAppBundles() {
        val linux = detectDesktopPlayers(false, false, emptyMap(), listOf("/usr/bin", "/bin")) {
            it == "/usr/bin/mpv"
        }
        assertEquals(listOf("/usr/bin/mpv"), linux.map { it.path })

        val mac = detectDesktopPlayers(false, true, emptyMap(), emptyList()) {
            it == "/Applications/VLC.app/Contents/MacOS/VLC"
        }
        assertEquals(DesktopPlayerKind.Vlc, mac.single().kind)
    }

    @Test
    fun targetAcceptsOnlyHttpAndFile() {
        assertEquals("https://h.example/a.mkv?x=1", desktopPlayerTarget("https://h.example/a.mkv?x=1"))
        assertNull(desktopPlayerTarget("javascript:alert(1)"))
        assertNull(desktopPlayerTarget("ftp://h/a"))
        assertNull(desktopPlayerTarget("not a url"))
        assertNull(desktopPlayerTarget("http:///nohost"))
    }

    @Test
    fun urlIsPassedAsSingleLastArgument() {
        val player = DesktopPlayerExecutable(DesktopPlayerKind.Other, "MPC-HC", "mpc")
        val args = buildDesktopPlayerArguments(player, "https://h.example/a.mkv?x=1&y=2")
        assertEquals(listOf("mpc", "https://h.example/a.mkv?x=1&y=2"), args)
    }

    @Test
    fun vlcGetsReferrerAndUserAgentOnly() {
        val player = DesktopPlayerExecutable(DesktopPlayerKind.Vlc, "VLC", "vlc")
        val args = buildDesktopPlayerArguments(
            player,
            "https://h/a",
            headers = mapOf("referer" to "https://r/", "User-Agent" to "UA", "Cookie" to "c=1"),
        )
        assertEquals(listOf("vlc", "--http-referrer=https://r/", "--http-user-agent=UA", "https://h/a"), args)
    }

    @Test
    fun mpvGetsHeaderFieldsAndSkipsUnsafeOnes() {
        val player = DesktopPlayerExecutable(DesktopPlayerKind.Mpv, "mpv", "mpv")
        val args = buildDesktopPlayerArguments(
            player,
            "https://h/a",
            headers = mapOf("Referer" to "https://r/", "X-A" to "1,2", "User-Agent" to "UA"),
        )
        assertEquals(
            listOf("mpv", "--user-agent=UA", "--http-header-fields=Referer: https://r/", "https://h/a"),
            args,
        )
    }

    @Test
    fun quotesAndBackslashesNeverReachTheCommandLine() {
        val player = DesktopPlayerExecutable(DesktopPlayerKind.Mpv, "mpv", "mpv")
        val args = buildDesktopPlayerArguments(
            player,
            "https://h/a",
            headers = mapOf(
                "User-Agent" to "UA\" --script=x",
                "Referer" to "https://r/\\",
                "X Bad" to "1",
                "X-Ok" to "1",
            ),
            title = "Film\" --script=x",
        )
        assertEquals(listOf("mpv", "--http-header-fields=X-Ok: 1", "https://h/a"), args)
    }

    @Test
    fun onlyStreamsAndLocalMediaGoToTheSystemHandler() {
        assertTrue(isSystemOpenableTarget("https://h/a.mkv"))
        assertTrue(isSystemOpenableTarget("magnet:?xt=urn:btih:abc"))
        assertTrue(isSystemOpenableTarget("file:///C:/Videos/film.MKV"))
        assertFalse(isSystemOpenableTarget("file:///C:/Windows/System32/calc.exe"))
        assertFalse(isSystemOpenableTarget("file:///C:/Videos/noextension"))
        assertFalse(isSystemOpenableTarget("ms-settings:display"))
        assertFalse(isSystemOpenableTarget("not a url"))
    }

    @Test
    fun badSourceYieldsNoArguments() {
        val player = DesktopPlayerExecutable(DesktopPlayerKind.Vlc, "VLC", "vlc")
        assertNull(buildDesktopPlayerArguments(player, "magnet:?xt=abc"))
    }
}
