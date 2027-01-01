package com.nuvio.app.features.player.desktop

import com.nuvio.app.core.storage.DesktopStorage
import java.awt.GraphicsEnvironment
import java.awt.Rectangle
import java.awt.Toolkit

/**
 * Persists desktop window mode/geometry across launches:
 * - whether the app was last closed in fullscreen mode
 * - the last windowed (non-fullscreen) position and size
 *
 * This is intentionally a global (non profile-scoped) preference: it reflects
 * the state of the OS window itself rather than per-user app data.
 */
internal data class DesktopWindowGeometry(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
)

internal object DesktopWindowModeStorage {
    private const val WasFullscreenKey = "was_fullscreen"
    private const val WasMaximizedKey = "was_maximized"
    private const val WindowXKey = "window_x"
    private const val WindowYKey = "window_y"
    private const val WindowWidthKey = "window_width"
    private const val WindowHeightKey = "window_height"
    private val store = DesktopStorage.store("nuvio_window_state")

    fun loadWasFullscreen(): Boolean =
        store.getBoolean(WasFullscreenKey) ?: false

    fun saveWasFullscreen(fullscreen: Boolean) {
        store.putBoolean(WasFullscreenKey, fullscreen)
    }

    fun loadWasMaximized(): Boolean? =
        store.getBoolean(WasMaximizedKey)

    fun saveWasMaximized(maximized: Boolean) {
        store.putBoolean(WasMaximizedKey, maximized)
    }

    fun loadWindowedGeometry(): DesktopWindowGeometry? {
        val x = store.getFloat(WindowXKey) ?: return null
        val y = store.getFloat(WindowYKey) ?: return null
        val width = store.getFloat(WindowWidthKey) ?: return null
        val height = store.getFloat(WindowHeightKey) ?: return null
        return DesktopWindowGeometry(x = x, y = y, width = width, height = height)
    }

    fun saveWindowedGeometry(geometry: DesktopWindowGeometry) {
        store.putFloat(WindowXKey, geometry.x)
        store.putFloat(WindowYKey, geometry.y)
        store.putFloat(WindowWidthKey, geometry.width)
        store.putFloat(WindowHeightKey, geometry.height)
    }
}

private const val ReachableTitleBarWidth = 120
private const val TitleBarHeight = 40
private const val ReachableTitleBarHeight = 20

/** The screens without their taskbars, the primary one first; empty when they cannot be read. */
internal fun desktopScreenAreas(): List<Rectangle> = runCatching {
    val environment = GraphicsEnvironment.getLocalGraphicsEnvironment()
    val primary = environment.defaultScreenDevice
    (listOf(primary) + environment.screenDevices.filter { it != primary }).map { device ->
        val configuration = device.defaultConfiguration
        val insets = Toolkit.getDefaultToolkit().getScreenInsets(configuration)
        configuration.bounds.let { screen ->
            Rectangle(
                screen.x + insets.left,
                screen.y + insets.top,
                screen.width - insets.left - insets.right,
                screen.height - insets.top - insets.bottom,
            )
        }
    }
}.getOrDefault(emptyList())

/**
 * [saved] while enough of its title bar lies on one of [screens] to drag the window. Otherwise, for example
 * after a monitor was unplugged, a window of at most the same size in the middle of the screen it mostly
 * lies on, or of the first one.
 */
internal fun visibleWindowGeometry(saved: DesktopWindowGeometry, screens: List<Rectangle>): DesktopWindowGeometry {
    val window = Rectangle(saved.x.toInt(), saved.y.toInt(), saved.width.toInt(), saved.height.toInt())
    val titleBar = Rectangle(window.x, window.y, window.width, TitleBarHeight)
    val reachable = screens.any { screen ->
        val visible = screen.intersection(titleBar)
        visible.width >= ReachableTitleBarWidth && visible.height >= ReachableTitleBarHeight
    }
    if (reachable) return saved
    val screen = screens.maxByOrNull { screen ->
        val visible = screen.intersection(window)
        visible.width.coerceAtLeast(0).toLong() * visible.height.coerceAtLeast(0)
    } ?: return saved
    val width = minOf(saved.width, screen.width.toFloat())
    val height = minOf(saved.height, screen.height.toFloat())
    return DesktopWindowGeometry(
        x = screen.x + (screen.width - width) / 2,
        y = screen.y + (screen.height - height) / 2,
        width = width,
        height = height,
    )
}

/**
 * Collects window changes until [flush] writes the last of them: dragging or resizing reports dozens
 * a second, and every store write rewrites and syncs a file.
 */
internal class DesktopWindowPlacementSaver(
    private val saveMaximized: (Boolean) -> Unit = DesktopWindowModeStorage::saveWasMaximized,
    private val saveGeometry: (DesktopWindowGeometry) -> Unit = DesktopWindowModeStorage::saveWindowedGeometry,
) {
    private val pendingLock = Any()
    private var pendingMaximized: Boolean? = null
    private var pendingGeometry: DesktopWindowGeometry? = null

    /** A null argument leaves what is already waiting to be written. */
    fun update(maximized: Boolean?, geometry: DesktopWindowGeometry?) = synchronized(pendingLock) {
        maximized?.let { pendingMaximized = it }
        geometry?.let { pendingGeometry = it }
    }

    // Synchronized so that the flush on close also waits for one that is still writing.
    @Synchronized
    fun flush() {
        val (maximized, geometry) = synchronized(pendingLock) {
            (pendingMaximized to pendingGeometry).also {
                pendingMaximized = null
                pendingGeometry = null
            }
        }
        // Losing a window position must never stop the window from closing.
        runCatching {
            maximized?.let(saveMaximized)
            geometry?.let(saveGeometry)
        }
    }
}
