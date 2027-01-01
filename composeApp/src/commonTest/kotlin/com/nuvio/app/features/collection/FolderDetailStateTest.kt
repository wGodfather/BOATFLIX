package com.nuvio.app.features.collection

import com.nuvio.app.features.home.MetaPreview
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FolderDetailStateTest {
    private fun titles(vararg ids: String) = ids.map { MetaPreview(id = it, type = "movie", name = it) }

    private fun tab(vararg ids: String, error: String? = null, nextSkip: Int? = null, isLoading: Boolean = false) =
        FolderTab(
            label = ids.joinToString(),
            manifestUrl = "https://example.com/manifest.json",
            supportsPagination = true,
            items = titles(*ids),
            isLoading = isLoading,
            nextSkip = nextSkip,
            error = error,
        )

    private val allTab = FolderTab(label = "All", isAllTab = true, isLoading = true)

    @Test
    fun `the all tab is built from the tabs as they are and leaves them alone`() {
        val state = FolderDetailUiState(tabs = listOf(allTab, tab("a", "b"), tab("c", "a"), tab(isLoading = true)))

        val rebuilt = state.withRebuiltAllTab()

        assertEquals(listOf("a", "c", "b"), rebuilt.tabs.first().items.map(MetaPreview::id))
        assertTrue(rebuilt.tabs.first().isLoading)
        assertEquals(state.tabs.drop(1), rebuilt.tabs.drop(1))
    }

    @Test
    fun `a source that failed is not asked again by itself but can be retried`() {
        val failed = tab("a", error = "offline", nextSkip = 100)
        val state = FolderDetailUiState(tabs = listOf(failed), showAllTab = false)

        assertFalse(state.selectedTabCanLoadMore)
        assertEquals("offline", state.selectedTabLoadMoreError)
        assertTrue(failed.canRetry)
    }

    @Test
    fun `no retry is offered for an addon that is not installed`() {
        val missing = FolderTab(label = "x", isLoading = false, error = "addon not found")
        val state = FolderDetailUiState(tabs = listOf(allTab, tab("a"), missing)).withRebuiltAllTab()

        assertFalse(missing.canRetry)
        assertNull(state.selectedTabLoadMoreError)
    }
}
