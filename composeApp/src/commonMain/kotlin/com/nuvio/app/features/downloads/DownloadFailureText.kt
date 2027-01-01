package com.nuvio.app.features.downloads

import com.nuvio.app.core.network.UserErrorCategory
import com.nuvio.app.core.network.classifyUserError
import com.nuvio.app.core.network.toUserMessage
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.download_failed
import nuvio.composeapp.generated.resources.v151_dwn_source_refused
import nuvio.composeapp.generated.resources.v151_dwn_source_unreachable
import org.jetbrains.compose.resources.getString

/**
 * What a failed download tells the viewer. The texts of the shared classifier fit most errors; a source
 * that refuses its file or cannot be reached needs another source, not a sign-in or another network.
 */
internal suspend fun downloadFailureMessage(error: Throwable): String = when (classifyUserError(error)) {
    UserErrorCategory.Unauthorized, UserErrorCategory.NotFound -> getString(Res.string.v151_dwn_source_refused)
    UserErrorCategory.NoConnection -> getString(Res.string.v151_dwn_source_unreachable)
    else -> error.toUserMessage(Res.string.download_failed) ?: getString(Res.string.download_failed)
}
