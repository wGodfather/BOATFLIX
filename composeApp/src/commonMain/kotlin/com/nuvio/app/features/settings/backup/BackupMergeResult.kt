package com.nuvio.app.features.settings.backup

/** What merging one part of a backup changed, and how to take exactly those changes back. */
internal class BackupMergeResult(
    /** Items added, plus existing items replaced by a newer version. */
    val changedCount: Int,
    val undo: () -> Unit,
) {
    companion object {
        val Unchanged = BackupMergeResult(changedCount = 0, undo = {})
    }
}
