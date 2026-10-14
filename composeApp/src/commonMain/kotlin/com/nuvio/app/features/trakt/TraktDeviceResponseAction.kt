package com.nuvio.app.features.trakt

internal enum class TraktDeviceResponseAction { PENDING, SLOW_DOWN, EXPIRED, DENIED, FAILED }

// Trakt documents an empty HTTP 400 as pending. Named OAuth errors also
// occur on newer responses and must not all be treated as waiting forever.
internal fun traktDeviceResponseAction(status: Int, error: String?): TraktDeviceResponseAction = when {
    error == "authorization_pending" -> TraktDeviceResponseAction.PENDING
    error == "slow_down" -> TraktDeviceResponseAction.SLOW_DOWN
    error == "expired_token" -> TraktDeviceResponseAction.EXPIRED
    error == "access_denied" -> TraktDeviceResponseAction.DENIED
    !error.isNullOrBlank() -> TraktDeviceResponseAction.FAILED
    status == 400 -> TraktDeviceResponseAction.PENDING
    status == 429 -> TraktDeviceResponseAction.SLOW_DOWN
    status == 410 -> TraktDeviceResponseAction.EXPIRED
    status == 418 -> TraktDeviceResponseAction.DENIED
    else -> TraktDeviceResponseAction.FAILED
}
