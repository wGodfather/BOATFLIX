package com.nuvio.app

import android.app.Application
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.TvMode
import com.nuvio.app.core.ui.tvFocusDown
import org.junit.After
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A control floating over a full-size scroll container cannot move DOWN into it with the D-pad, because the
 * container is a focus group judged by its own bounds. tvFocusDown routes DOWN explicitly on TV.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp")
class TvFocusDownTest {
    @get:Rule
    val compose = createComposeRule()

    @After
    fun resetTvMode() {
        TvMode.isTv = false
    }

    private fun pressDownFromOverlay(routeDown: Boolean): Boolean {
        TvMode.isTv = true
        val overlay = FocusRequester()
        val list = FocusRequester()
        var itemFocused = false
        lateinit var focusManager: FocusManager
        compose.setContent {
            focusManager = LocalFocusManager.current
            Box(Modifier.fillMaxSize()) {
                LazyColumn(Modifier.fillMaxSize().focusRequester(list)) {
                    item {
                        Column {
                            Spacer(Modifier.height(300.dp))
                            Box(Modifier.size(200.dp, 50.dp).onFocusChanged { itemFocused = it.isFocused }.focusable())
                        }
                    }
                }
                Box(
                    Modifier.padding(8.dp).size(40.dp)
                        .then(if (routeDown) Modifier.tvFocusDown(list) else Modifier)
                        .focusRequester(overlay)
                        .focusable(),
                )
            }
        }
        compose.runOnIdle { overlay.requestFocus() }
        compose.waitForIdle()
        compose.runOnIdle { focusManager.moveFocus(FocusDirection.Down) }
        compose.waitForIdle()
        return itemFocused
    }

    @Test
    fun downFromOverlayDoesNotReachTheListWithoutRouting() {
        assertFalse(pressDownFromOverlay(routeDown = false))
    }

    @Test
    fun tvFocusDownMovesFocusIntoTheList() {
        assertTrue(pressDownFromOverlay(routeDown = true))
    }
}
