package com.nuvio.app.features.catalog

import com.nuvio.app.features.home.MetaPreview

data class CatalogUiState(
    val items: List<MetaPreview> = emptyList(),
    val isLoading: Boolean = false,
    val nextSkip: Int? = null,
    val consecutiveDuplicatePages: Int = 0,
    val errorMessage: String? = null,
    /** Why the next page is missing. The list waits for the viewer then instead of asking again by itself. */
    val loadMoreError: String? = null,
) {
    val canLoadMore: Boolean
        get() = nextSkip != null && loadMoreError == null

    /** A failed first page leaves an error page; a failed later one leaves the list as it was, ready for a retry. */
    fun afterFailedPage(reset: Boolean, message: String?): CatalogUiState =
        if (reset) {
            copy(items = emptyList(), isLoading = false, nextSkip = null, errorMessage = message, loadMoreError = null)
        } else {
            copy(isLoading = false, loadMoreError = message.orEmpty())
        }
}

data class CatalogScrollPosition(
    val firstVisibleItemIndex: Int = 0,
    val firstVisibleItemScrollOffset: Int = 0,
)
