package com.nuvio.app.features.library

import com.nuvio.app.features.library.sync.toLibrarySyncKey
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class LibraryBackupMergeTest {

    private fun item(id: String, savedAt: Long) =
        LibraryItem(id = id, type = "movie", name = id, savedAtEpochMs = savedAt)

    private fun loadedState(vararg items: LibraryItem, deleted: List<LibraryItem> = emptyList()): LibraryLocalState {
        val state = LibraryLocalState()
        val token = state.beginProfileLoad(profileId = 1).snapshot.token
        assertNotNull(
            state.completeProfileLoad(
                token = token,
                activeProfileId = 1,
                items = items.toList(),
                pendingDeleteKeys = deleted.map { it.toLibrarySyncKey() },
            ),
        )
        return state
    }

    @Test
    fun mergedItemsWaitForTheNextPushAndASecondMergeChangesNothing() {
        val state = loadedState(item("local", 10L))
        val imported = listOf(item("local", 5L), item("new", 5L))

        val application = state.applyBackup(imported)

        assertEquals(setOf("movie:new"), application.applied.keys)
        assertEquals(setOf("local", "new"), application.snapshot.items.map { it.id }.toSet())
        assertEquals(listOf("new"), application.snapshot.pendingUpsertKeys.map { it.contentId })
        assertTrue(state.applyBackup(imported).applied.isEmpty())
    }

    @Test
    fun undoRestoresItemsAndPendingKeysButKeepsLaterChanges() {
        val state = loadedState(item("old", 10L), deleted = listOf(item("deleted", 1L)))
        val before = state.snapshot()

        val application = state.applyBackup(listOf(item("old", 20L), item("deleted", 5L), item("new", 5L)))
        assertEquals(3, application.applied.size)
        assertTrue(application.snapshot.pendingDeleteKeys.isEmpty())
        state.toggle(item("later", 30L))
        val undone = state.undoBackup(application)

        assertEquals(setOf(item("old", 10L), item("later", 30L)), undone.items.toSet())
        assertEquals(before.pendingDeleteKeys, undone.pendingDeleteKeys)
        assertEquals(listOf("later"), undone.pendingUpsertKeys.map { it.contentId })
    }
}
