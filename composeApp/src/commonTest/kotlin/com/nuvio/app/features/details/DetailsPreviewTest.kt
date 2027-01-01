package com.nuvio.app.features.details

import com.nuvio.app.features.home.MetaPreview
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DetailsPreviewTest {
    private val film = MetaPreview(
        id = "preview-test-film",
        type = "movie",
        name = "Kış Uykusu",
        poster = "https://example.com/poster.jpg",
        banner = "https://example.com/banner.jpg",
        description = "Bir otelde geçen kış.",
        releaseInfo = "2014",
        genres = listOf("Dram"),
    )

    @Test
    fun `the clicked title is known to the details page before anything is loaded`() {
        DetailsPreviewStore.put(film)

        val page = DetailsPreviewStore.find("movie", film.id)?.toPreviewDetails()

        assertEquals("Kış Uykusu", page?.name)
        assertEquals("https://example.com/banner.jpg", page?.background)
        assertEquals("https://example.com/poster.jpg", page?.poster)
        assertEquals("Bir otelde geçen kış.", page?.description)
        assertEquals(listOf("Dram"), page?.genres)
        assertNull(DetailsPreviewStore.find("series", film.id))
    }

    @Test
    fun `a list that only knows the name does not take the picture away`() {
        DetailsPreviewStore.put(film)
        DetailsPreviewStore.put(MetaPreview(id = film.id, type = "movie", name = "Winter Sleep"))

        assertEquals(film, DetailsPreviewStore.find("movie", film.id))
    }

    @Test
    fun `a page asks for its title at once even while the one before it is still loading`() {
        val previousTitleLoading = MetaDetailsUiState(isLoading = true, requestKey = "movie:other")

        assertTrue(shouldRequestDetails(alreadyRequested = false, hasDetails = false, state = previousTitleLoading))
        assertTrue(shouldRequestDetails(alreadyRequested = false, hasDetails = true, state = previousTitleLoading))
    }

    @Test
    fun `a page asks only once unless the loaded data was thrown away`() {
        val loading = MetaDetailsUiState(isLoading = true, requestKey = "movie:1")
        val failed = MetaDetailsUiState(errorMessage = "offline", requestKey = "movie:1")

        assertFalse(shouldRequestDetails(alreadyRequested = true, hasDetails = false, state = loading))
        assertFalse(shouldRequestDetails(alreadyRequested = true, hasDetails = false, state = failed))
        assertTrue(shouldRequestDetails(alreadyRequested = true, hasDetails = false, state = MetaDetailsUiState()))
        assertFalse(shouldRequestDetails(alreadyRequested = true, hasDetails = true, state = MetaDetailsUiState()))
    }
}
