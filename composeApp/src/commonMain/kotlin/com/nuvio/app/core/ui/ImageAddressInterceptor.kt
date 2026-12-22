package com.nuvio.app.core.ui

import coil3.Uri
import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import coil3.request.ImageResult

private val imageSchemes = setOf("http", "https", "data")

/** Whether the app itself stored the image behind this local address. */
internal expect fun isAppImageFile(address: String): Boolean

internal fun isAllowedImageAddress(
    address: String,
    isAppImageFile: (String) -> Boolean = ::isAppImageFile,
): Boolean {
    val trimmed = address.trim()
    return trimmed.substringBefore(':', missingDelimiterValue = "").lowercase() in imageSchemes ||
        isAppImageFile(trimmed)
}

/**
 * Image addresses come from addons and catalogs. A file or share address among them must not be opened:
 * on Windows a share address signs in to a foreign file server just by showing a poster.
 */
internal class ImageAddressInterceptor : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val data = chain.request.data
        if ((data is String || data is Uri) && !isAllowedImageAddress(data.toString())) {
            return ErrorResult(null, chain.request, IllegalArgumentException("Image address is not allowed"))
        }
        return chain.proceed()
    }
}
