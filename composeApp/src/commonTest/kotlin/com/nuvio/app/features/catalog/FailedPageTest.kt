package com.nuvio.app.features.catalog

import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.search.DiscoverEmptyStateReason
import com.nuvio.app.features.search.DiscoverUiState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FailedPageTest {
    private val items = listOf(MetaPreview(id = "tt1", type = "movie", name = "Film"))

    @Test
    fun `a catalog keeps its titles and its place when a later page fails`() {
        val failed = CatalogUiState(items = items, isLoading = true, nextSkip = 100)
            .afterFailedPage(reset = false, message = "offline")

        assertEquals(items, failed.items)
        assertEquals(100, failed.nextSkip)
        assertEquals("offline", failed.loadMoreError)
        assertNull(failed.errorMessage)
        assertFalse(failed.isLoading)
        // It waits for the viewer: loading again by itself would go round and round while offline.
        assertFalse(failed.canLoadMore)
    }

    @Test
    fun `a failed first page still is an error page`() {
        val failed = CatalogUiState(isLoading = true).afterFailedPage(reset = true, message = "offline")

        assertTrue(failed.items.isEmpty())
        assertEquals("offline", failed.errorMessage)
        assertNull(failed.loadMoreError)
    }

    @Test
    fun `discover behaves the same`() {
        val later = DiscoverUiState(items = items, isLoading = true, nextSkip = 20)
            .afterFailedPage(reset = false, message = null)
        val first = DiscoverUiState(isLoading = true).afterFailedPage(reset = true, message = "offline")

        assertEquals(items, later.items)
        assertEquals(20, later.nextSkip)
        assertFalse(later.canLoadMore)
        assertNull(later.emptyStateReason)
        assertEquals(DiscoverEmptyStateReason.RequestFailed, first.emptyStateReason)
    }
}
