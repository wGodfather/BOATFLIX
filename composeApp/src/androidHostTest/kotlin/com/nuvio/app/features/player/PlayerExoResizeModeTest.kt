package com.nuvio.app.features.player

import android.app.Application
import androidx.media3.ui.AspectRatioFrameLayout
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlayerExoResizeModeTest {
    @Test
    fun fitKeepsTheWholePicture() {
        assertEquals(AspectRatioFrameLayout.RESIZE_MODE_FIT, PlayerResizeMode.Fit.toExoResizeMode())
        assertEquals(1f, PlayerResizeMode.Fit.exoVideoSurfaceScale())
    }

    @Test
    fun fillCropsInsteadOfDistorting() {
        assertEquals(AspectRatioFrameLayout.RESIZE_MODE_ZOOM, PlayerResizeMode.Fill.toExoResizeMode())
        assertEquals(1f, PlayerResizeMode.Fill.exoVideoSurfaceScale())
    }

    @Test
    fun zoomMagnifiesTheFittedPictureByFourThirds() {
        assertEquals(AspectRatioFrameLayout.RESIZE_MODE_FIT, PlayerResizeMode.Zoom.toExoResizeMode())
        assertEquals(4f / 3f, PlayerResizeMode.Zoom.exoVideoSurfaceScale())
    }

    @Test
    fun stretchDistortsToFillWithoutScaling() {
        assertEquals(AspectRatioFrameLayout.RESIZE_MODE_FILL, PlayerResizeMode.Stretch.toExoResizeMode())
        assertEquals(1f, PlayerResizeMode.Stretch.exoVideoSurfaceScale())
    }
}
