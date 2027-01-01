package com.nuvio.app

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.awt.SwingWindow
import androidx.compose.ui.configureSwingGlobalsForCompose
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.painterResource
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import androidx.compose.ui.window.LocalWindowExceptionHandlerFactory
import androidx.compose.ui.window.WindowExceptionHandler
import androidx.compose.ui.window.WindowExceptionHandlerFactory
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.deeplink.handleAppUrl
import com.nuvio.app.core.diagnostics.DesktopDiagnostics
import com.nuvio.app.core.diagnostics.SentryInitializer
import com.nuvio.app.core.storage.DesktopStorage
import com.nuvio.app.core.ui.DesktopIntroSoundPreload
import com.nuvio.app.core.ui.LocalNuvioSystemFontScale
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.core.ui.installInterfaceScaleShortcuts
import com.nuvio.app.features.discordrpc.DiscordPresenceManager
import com.nuvio.app.features.downloads.CloseWhileDownloading
import com.nuvio.app.features.p2p.P2pStreamingEngine
import com.nuvio.app.features.plugins.configureDesktopQuickJsLibrary
import com.nuvio.app.features.player.PlatformPlayerSurface
import com.nuvio.app.features.player.desktop.DesktopAppFullscreenController
import com.nuvio.app.features.player.desktop.DesktopHostOs
import com.nuvio.app.features.player.desktop.DesktopWindowGeometry
import com.nuvio.app.features.player.desktop.DesktopWindowModeStorage
import com.nuvio.app.features.player.desktop.DesktopWindowPlacementSaver
import com.nuvio.app.features.player.desktop.NativePlayerBridge
import com.nuvio.app.features.player.desktop.applyNativeDesktopWindowChrome
import com.nuvio.app.features.player.desktop.configureMacosWindowBeforePeer
import com.nuvio.app.features.player.desktop.desktopScreenAreas
import com.nuvio.app.features.player.desktop.installDesktopAppFullscreenShortcuts
import com.nuvio.app.features.player.desktop.preloadNativePlayerBridgeAsync
import com.nuvio.app.features.player.desktop.registerDesktopAppFullscreenToggle
import com.nuvio.app.features.player.desktop.trackMaximizedBoundsForCurrentScreen
import com.nuvio.app.features.player.desktop.visibleWindowGeometry
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.settings.AppIconRepository
import com.nuvio.app.features.settings.applyDesktopRendererPreference
import com.nuvio.app.features.settings.transparentPreviewResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.awt.Frame
import java.io.File
import java.time.Instant
import javax.imageio.ImageIO
import java.awt.Color as AwtColor
import javax.swing.JComponent
import kotlin.concurrent.thread

private val NuvioDesktopNativeBackground = AwtColor(0x0D, 0x0D, 0x0D)
private const val MacosDarkAquaAppearance = "NSAppearanceNameDarkAqua"
private const val WindowPlacementSaveDelayMillis = 500L

// Below the time a new start waits for the lock (DesktopSingleInstance).
private const val ClosingProcessLimitMillis = 8_000L

@OptIn(ExperimentalComposeUiApi::class)
fun main(args: Array<String>) {
    val isPlayerSmokeTest = !System.getProperty("nuvio.desktop.smokePlayerUrl").isNullOrBlank() ||
        !System.getenv("NUVIO_DESKTOP_SMOKE_PLAYER_URL").isNullOrBlank()
    // Before anything reads a store or starts a toolkit: a second start only passes its links on.
    val singleInstance = if (isPlayerSmokeTest) {
        null
    } else {
        DesktopSingleInstance.start(DesktopStorage.rootDir, desktopAppUrls(args)) ?: return
    }
    singleInstance?.let { instance ->
        Runtime.getRuntime().addShutdownHook(Thread {
            instance.stopAccepting()
            // A closing process keeps the lock, so a hanging shutdown hook would block the next start.
            thread(name = "boatflix-exit-limit", isDaemon = true) {
                Thread.sleep(ClosingProcessLimitMillis)
                Runtime.getRuntime().halt(0)
            }
        })
    }
    // On Linux, initialize GTK BEFORE AWT/Compose/Skia to prevent GdkDisplayManager
    // type registration conflict (Skiko partially loads GDK without full GTK init).
    if (System.getProperty("os.name", "").lowercase().contains("linux")) {
        runCatching { NativePlayerBridge.initGtkEarly() }
    }
    DesktopDiagnostics.install()
    applyDesktopRendererPreference()
    SentryInitializer.start()
    configureDesktopQuickJsLibrary()
    configureDesktopChrome()
    configureLinuxSwingGlobalsBeforeAwt()
    installDesktopOpenUriHandler()
    desktopAppUrls(args).forEach(::handleAppUrl)
    preloadNativePlayerBridgeAsync()
    // The intro sound device opens while the window is created, not while the intro plays.
    if (!isPlayerSmokeTest) {
        DesktopIntroSoundPreload.start()
    }
    WindowsTextScale.loadAsync()
    // Load cached profile data synchronously so the profile color is available
    // on the very first Compose frame (matching Android's SharedPreferences behavior).
    ProfileRepository.loadCachedProfiles()
    AppIconRepository.ensureLoaded()
    DiscordPresenceManager.start()

    application {
        val appIconState by AppIconRepository.state.collectAsState()
        val smokePlayerUrl = (
            System.getProperty("nuvio.desktop.smokePlayerUrl")
                ?: System.getenv("NUVIO_DESKTOP_SMOKE_PLAYER_URL")
            )
            ?.takeIf { it.isNotBlank() }
        val wasFullscreenOnLastExit = remember { DesktopWindowModeStorage.loadWasFullscreen() }
        val wasMaximizedOnLastExit = remember { DesktopWindowModeStorage.loadWasMaximized() }
        val savedGeometry = remember {
            DesktopWindowModeStorage.loadWindowedGeometry()?.let { visibleWindowGeometry(it, desktopScreenAreas()) }
        }
        val restoresMaximizedWindowPlacement = DesktopHostOs.current != DesktopHostOs.MACOS
        val initialPlacement = when {
            wasFullscreenOnLastExit && DesktopHostOs.current != DesktopHostOs.WINDOWS -> {
                WindowPlacement.Fullscreen
            }
            wasMaximizedOnLastExit == false && savedGeometry != null -> {
                WindowPlacement.Floating
            }
            restoresMaximizedWindowPlacement -> {
                WindowPlacement.Maximized
            }
            else -> WindowPlacement.Floating
        }
        val isStartingMaximizedOrFullscreen =
            initialPlacement == WindowPlacement.Maximized || initialPlacement == WindowPlacement.Fullscreen
        val maxScreenBounds = remember {
            runCatching {
                java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
            }.getOrNull()
        }
        val initialWidth = when {
            isStartingMaximizedOrFullscreen && maxScreenBounds != null -> maxScreenBounds.width.dp
            savedGeometry != null -> savedGeometry.width.dp
            else -> 1280.dp
        }
        val initialHeight = when {
            isStartingMaximizedOrFullscreen && maxScreenBounds != null -> maxScreenBounds.height.dp
            savedGeometry != null -> savedGeometry.height.dp
            else -> 820.dp
        }
        val windowState = rememberWindowState(
            width = initialWidth,
            height = initialHeight,
            position = savedGeometry?.let { WindowPosition.Absolute(x = it.x.dp, y = it.y.dp) }
                ?: WindowPosition.PlatformDefault,
            // Windows fullscreen is emulated natively (see DesktopAppFullscreenController)
            // rather than driven by WindowPlacement, so it's restored separately below.
            placement = initialPlacement,
        )
        val fullscreenController = remember { DesktopAppFullscreenController() }
        val placementSaver = remember { DesktopWindowPlacementSaver() }

        val closeWhileDownloading = remember {
            CloseWhileDownloading(
                close = {
                    singleInstance?.stopAccepting()
                    placementSaver.flush()
                    P2pStreamingEngine.shutdown()
                    DiscordPresenceManager.shutdown()
                    SentryInitializer.close()
                    exitApplication()
                },
            )
        }

        LocalReviewWindowDiagnostics {
        SwingWindow(
            onCloseRequest = closeWhileDownloading::request,
            title = if (smokePlayerUrl != null) "BOATFLIX Player Smoke"
                else if (System.getProperty("boatflix.local.review") == "true") "BOATFLIX — Yerel önizleme" else "BOATFLIX",
            state = windowState,
            icon = painterResource(appIconState.selected.transparentPreviewResource),
            init = ::configureMacosWindowBeforePeer,
        ) {
            SideEffect {
                window.background = NuvioDesktopNativeBackground
                window.rootPane.background = NuvioDesktopNativeBackground
                window.contentPane.background = NuvioDesktopNativeBackground
                (window.contentPane as? JComponent)?.isOpaque = true
            }
            LaunchedEffect(window, appIconState.selected) {
                val backgroundSuffix = "-transparent"
                val iconPath = "icons/app-icon-${appIconState.selected.key}$backgroundSuffix.png"
                Thread.currentThread().contextClassLoader.getResourceAsStream(iconPath)?.use { stream ->
                    ImageIO.read(stream)?.let { image ->
                        window.iconImages = listOf(image)
                    }
                }
            }

            LaunchedEffect(window) {
                applyNativeDesktopWindowChrome(window)
                installLinuxExtendedMouseButtons()
                // Windows fullscreen is emulated natively and isn't reflected by
                // WindowPlacement, so it must be re-applied once the window peer exists.
                fullscreenController.applyRestoredFullscreenState(window, windowState, wasFullscreenOnLastExit)
            }
            LaunchedEffect(windowState) {
                // Covers OS-driven placement changes too (e.g. the native macOS
                // green-button fullscreen toggle), not just our own shortcuts.
                if (DesktopHostOs.current != DesktopHostOs.WINDOWS) {
                    snapshotFlow { windowState.placement }
                        .collect { placement ->
                            DesktopWindowModeStorage.saveWasFullscreen(placement == WindowPlacement.Fullscreen)
                        }
                }
            }
            LaunchedEffect(windowState) {
                // Only persist geometry while windowed: fullscreen/native-Windows-fullscreen
                // coordinates aren't a meaningful "windowed position" to restore later.
                snapshotFlow { Triple(windowState.placement, windowState.position, windowState.size) }
                    .collectLatest { (placement, position, size) ->
                        val isFullscreen = fullscreenController.isFullscreen(window, windowState)
                        val isWindowed = placement == WindowPlacement.Floating && !isFullscreen
                        placementSaver.update(
                            maximized = (placement == WindowPlacement.Maximized)
                                .takeIf { !isFullscreen && restoresMaximizedWindowPlacement },
                            geometry = if (isWindowed && position.isSpecified) {
                                DesktopWindowGeometry(
                                    x = position.x.value,
                                    y = position.y.value,
                                    width = size.width.value,
                                    height = size.height.value,
                                )
                            } else {
                                null
                            },
                        )
                        delay(WindowPlacementSaveDelayMillis)
                        withContext(Dispatchers.IO) { placementSaver.flush() }
                    }
            }
            LaunchedEffect(window) {
                val handOvers = singleInstance?.handOvers ?: return@LaunchedEffect
                for (urls in handOvers) {
                    if (window.extendedState and Frame.ICONIFIED != 0) {
                        window.extendedState = window.extendedState and Frame.ICONIFIED.inv()
                    }
                    window.toFront()
                    window.requestFocus()
                    urls.filter(::isDesktopAppUrl).forEach(::handleAppUrl)
                }
            }
            DisposableEffect(window, windowState) {
                val unregisterFullscreenToggle = registerDesktopAppFullscreenToggle(
                    handler = { targetWindow ->
                        if (targetWindow == null || targetWindow === window) {
                            fullscreenController.toggle(window, windowState)
                            DesktopWindowModeStorage.saveWasFullscreen(
                                fullscreenController.isFullscreen(window, windowState),
                            )
                        }
                    },
                    isFullscreen = { targetWindow ->
                        (targetWindow == null || targetWindow === window) &&
                            fullscreenController.isFullscreen(window, windowState)
                    },
                )
                val uninstallFullscreenShortcuts = installDesktopAppFullscreenShortcuts(window)
                val uninstallInterfaceScaleShortcuts = installInterfaceScaleShortcuts(window)
                val untrackMaximizedBounds = window.trackMaximizedBoundsForCurrentScreen()
                onDispose {
                    fullscreenController.dispose(window)
                    uninstallFullscreenShortcuts()
                    uninstallInterfaceScaleShortcuts()
                    untrackMaximizedBounds()
                    unregisterFullscreenToggle()
                }
            }

            if (smokePlayerUrl == null) {
                val windowsTextScale by WindowsTextScale.scale.collectAsState()
                CompositionLocalProvider(LocalNuvioSystemFontScale provides windowsTextScale) {
                    App()
                    closeWhileDownloading.Content()
                }
            } else {
                // The player surface reads LocalNuvioPlatformDensity, which only
                // NuvioTheme provides — the bare smoke harness must supply it too.
                NuvioTheme {
                    PlatformPlayerSurface(
                        sourceUrl = smokePlayerUrl,
                        modifier = Modifier.fillMaxSize(),
                        onControllerReady = {},
                        onSnapshot = {},
                        onError = {},
                    )
                }
            }
        }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun LocalReviewWindowDiagnostics(content: @Composable () -> Unit) {
    val original = LocalWindowExceptionHandlerFactory.current
    val path = remember { System.getProperty("boatflix.local.error.log") }
    val factory = remember(original, path) {
        if (System.getProperty("boatflix.local.review") != "true" || path.isNullOrBlank()) original
        else object : WindowExceptionHandlerFactory {
            override fun exceptionHandler(window: java.awt.Window): WindowExceptionHandler {
                val delegate = original.exceptionHandler(window)
                return WindowExceptionHandler { error ->
                    runCatching {
                        File(path).appendText("\n${Instant.now()}\n${error.stackTraceToString()}\n")
                    }
                    // Record the real failure; retain the normal fatal-error behavior.
                    delegate.onException(error)
                }
            }
        }
    }
    CompositionLocalProvider(LocalWindowExceptionHandlerFactory provides factory, content = content)
}

private fun configureDesktopChrome() {
    if (System.getProperty("os.name").contains("mac", ignoreCase = true)) {
        System.setProperty("apple.awt.application.appearance", MacosDarkAquaAppearance)
    }
}

// application {} applies Compose's Swing globals, which on Linux include Skiko's
// display-scale detection (it sets sun.java2d.uiScale). AWT reads that property
// once, when its graphics environment starts, and installDesktopOpenUriHandler()
// starts it before application {} runs, which left the UI at 1x on HiDPI Linux
// desktops (#514). Apply the globals before anything touches AWT.
@OptIn(ExperimentalComposeUiApi::class)
private fun configureLinuxSwingGlobalsBeforeAwt() {
    if (DesktopHostOs.current != DesktopHostOs.LINUX) return
    if (System.getProperty("compose.application.configure.swing.globals") != "true") return
    // Skiko's detection overwrites sun.java2d.uiScale, so keep an explicitly
    // set scale (the documented #514 workaround) working by skipping it.
    configureSwingGlobalsForCompose(
        useAutoDpiOnLinux = System.getProperty("sun.java2d.uiScale") == null &&
            System.getProperty("skiko.linux.autodpi", "true") == "true",
    )
}

private fun installDesktopOpenUriHandler() {
    if (!Desktop.isDesktopSupported()) return
    val desktop = runCatching { Desktop.getDesktop() }.getOrNull() ?: return
    if (!desktop.isSupported(Desktop.Action.APP_OPEN_URI)) return

    runCatching {
        desktop.setOpenURIHandler { event ->
            event.uri
                ?.toString()
                ?.trim()
                ?.takeIf(::isDesktopAppUrl)
                ?.let(::handleAppUrl)
        }
    }
}

private fun desktopAppUrls(args: Array<String>): List<String> =
    args.map(String::trim).filter(::isDesktopAppUrl)

private fun isDesktopAppUrl(value: String): Boolean =
    value.startsWith("boatflix://", ignoreCase = true) ||
    value.startsWith("nuvio://", ignoreCase = true) ||
        value.startsWith("stremio://", ignoreCase = true)
