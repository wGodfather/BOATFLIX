package com.nuvio.app.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalUriHandler
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.v151_set_link_failed
import org.jetbrains.compose.resources.getString

/**
 * Opens a web page. Where nothing can open one, such as a TV without a browser, the platform call throws and would
 * close the app: show the address instead, so it can be opened on another device.
 */
@Composable
internal fun rememberLinkOpener(): (String) -> Unit {
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    return remember(uriHandler, scope) {
        fun open(url: String) {
            if (runCatching { uriHandler.openUri(url) }.isSuccess) return
            scope.launch {
                NuvioToastController.show(getString(Res.string.v151_set_link_failed, url), durationMillis = 8_000L)
            }
        }
        ::open
    }
}
