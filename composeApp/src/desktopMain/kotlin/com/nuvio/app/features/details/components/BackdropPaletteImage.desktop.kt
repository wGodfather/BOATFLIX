package com.nuvio.app.features.details.components

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import coil3.BitmapImage
import coil3.request.SuccessResult

// The decoded picture itself: without it the palette would copy the full-size picture on the UI thread.
internal actual fun loadedBackdropImageBitmap(result: SuccessResult): ImageBitmap? =
    (result.image as? BitmapImage)?.bitmap?.asComposeImageBitmap()
