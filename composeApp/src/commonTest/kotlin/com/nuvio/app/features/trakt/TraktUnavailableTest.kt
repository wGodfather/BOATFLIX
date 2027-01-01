package com.nuvio.app.features.trakt

import com.nuvio.app.features.library.LibraryItem
import com.nuvio.app.features.watching.sync.requireTraktSignedOut
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A token that cannot be refreshed (offline, Trakt down) must not look like an account without data. */
class TraktUnavailableTest {
    private val item = LibraryItem(id = "tt1", type = "movie", name = "Film", savedAtEpochMs = 1L)

    @Test
    fun watchedPullFailsInsteadOfReturningAnEmptyHistory() {
        assertFailsWith<IllegalStateException> { requireTraktSignedOut(isAuthenticated = true) }
        requireTraktSignedOut(isAuthenticated = false)
    }

    @Test
    fun libraryKeepsWhatItShowsAndReportsTheError() {
        val cached = TraktLibraryUiState(allItems = listOf(item), isLoading = true, hasLoaded = true)

        val kept = traktLibraryStateWithoutHeaders(cached, isAuthenticated = true, errorMessage = "not loaded")
        assertEquals(listOf(item), kept.allItems)
        assertEquals("not loaded", kept.errorMessage)
        assertFalse(kept.isLoading)

        assertEquals(
            TraktLibraryUiState(),
            traktLibraryStateWithoutHeaders(cached, isAuthenticated = false, errorMessage = "not loaded"),
        )
    }

    @Test
    fun aRefreshBelongsToTheProfileItWasStartedFor() {
        var activeProfileId = 1
        val owner = TraktLibraryRefreshOwner { activeProfileId }
        val started = owner.current()
        assertTrue(owner.isCurrent(started))

        // The active profile changes before the library is told about it.
        activeProfileId = 2
        assertFalse(owner.isCurrent(started))

        // Back on the first profile, but its library was loaded anew in between.
        owner.invalidate()
        activeProfileId = 1
        assertFalse(owner.isCurrent(started))
        assertTrue(owner.isCurrent(owner.current()))
    }
}
