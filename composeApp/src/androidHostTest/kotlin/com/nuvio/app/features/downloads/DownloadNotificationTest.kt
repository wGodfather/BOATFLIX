package com.nuvio.app.features.downloads

import android.app.Notification
import android.app.NotificationManager
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class DownloadNotificationTest {
    private val context = RuntimeEnvironment.getApplication()
    private val posted get() = shadowOf(context.getSystemService(NotificationManager::class.java))

    private fun activeId(id: String) = DownloadsLiveStatusPlatform.notificationId(id)
    private fun inactiveId(id: String) = DownloadsLiveStatusPlatform.notificationId("inactive:$id")

    @Test
    fun aFinishedDownloadLeavesANoteThatGoesAwayWhenItIsOpened() {
        DownloadsLiveStatusPlatform.initialize(context)
        val item = downloadItem(id = "notice")
        DownloadsLiveStatusPlatform.notifyTransfer(item)
        val running = assertNotNull(posted.getNotification(activeId(item.id)))
        assertTrue(running.extras.getCharSequence(Notification.EXTRA_TEXT).toString().contains(item.title))

        DownloadsLiveStatusPlatform.notifyTransfer(item.copy(status = DownloadStatus.Completed))

        assertNull(posted.getNotification(activeId(item.id)))
        val finished = assertNotNull(posted.getNotification(inactiveId(item.id)))
        assertEquals(item.title, finished.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertTrue(finished.actions.isNullOrEmpty(), "there is nothing left to resume")
        assertTrue(finished.flags and Notification.FLAG_AUTO_CANCEL != 0)

        DownloadsLiveStatusPlatform.removeNotification(item.id)
        assertNull(posted.getNotification(inactiveId(item.id)))
    }
}
