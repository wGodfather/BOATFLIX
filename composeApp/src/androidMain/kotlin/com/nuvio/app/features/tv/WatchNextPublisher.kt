package com.nuvio.app.features.tv

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.tv.TvContract
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import com.nuvio.app.BoatflixTvActivity
import com.nuvio.app.core.deeplink.buildMetaDeepLinkUrl
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import com.nuvio.app.features.watchprogress.WatchProgressUiState
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private const val TAG = "WatchNext"

/**
 * Mirrors the continue-watching list into the system "Watch Next" row on Android TV / Google TV.
 * Does nothing on phones and tablets. Selecting a row opens the title's details page through the
 * existing boatflix://meta deep link.
 */
internal object WatchNextPublisher {
    private const val DEBOUNCE_MS = 3_000L

    private val started = AtomicBoolean(false)

    fun start(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val appContext = context.applicationContext
        val isTv = runCatching {
            appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        }.getOrDefault(false)
        if (!isTv || !started.compareAndSet(false, true)) return
        startCollecting(appContext)
    }

    @OptIn(FlowPreview::class)
    @RequiresApi(26)
    private fun startCollecting(appContext: Context) {
        val handler = CoroutineExceptionHandler { _, error -> Log.w(TAG, "Watch Next stopped", error) }
        CoroutineScope(SupervisorJob() + Dispatchers.IO + handler).launch {
            val writer = WatchNextWriter(appContext)
            val emptyState = WatchProgressUiState()
            WatchProgressRepository.uiState
                // Skip the pre-load default, and an empty list that is only empty because the remote
                // progress has not arrived yet, so a cold start does not wipe the published rows.
                .dropWhile { it == emptyState || (it.entries.isEmpty() && !it.hasLoadedRemoteProgress) }
                .map { state ->
                    val entries = state.continueWatchingEntries.filterNot { entry ->
                        entry.parentMetaId in state.hiddenContentIds ||
                            WatchProgressRepository.isDroppedShow(entry.parentMetaId)
                    }
                    WatchNextPolicy.select(entries) to entries.mapNotNullTo(HashSet(), WatchNextPolicy::providerIdFor)
                }
                .distinctUntilChanged()
                .debounce(DEBOUNCE_MS)
                .collect { (programs, keepIds) ->
                    try {
                        writer.sync(programs, keepIds)
                    } catch (error: Throwable) {
                        Log.w(TAG, "Watch Next sync failed", error)
                    }
                }
        }
    }
}

@RequiresApi(26)
private class WatchNextWriter(private val context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lastSent = mutableMapOf<String, WatchNextProgram>()

    fun sync(programs: List<WatchNextProgram>, keepIds: Set<String>) {
        val published = prefs.all.mapNotNull { (key, value) -> (value as? Long)?.let { key to it } }.toMap()
        val plan = WatchNextPolicy.plan(programs, published, lastSent, keepIds)
        val currentIds = programs.mapTo(HashSet(), WatchNextProgram::providerId)
        lastSent.keys.retainAll(currentIds)
        if (plan.isEmpty) return

        val resolver = context.contentResolver
        val edits = prefs.edit()

        plan.deletes.forEach { (providerId, rowId) ->
            try {
                resolver.delete(TvContract.buildWatchNextProgramUri(rowId), null, null)
            } catch (error: Throwable) {
                Log.w(TAG, "Watch Next delete failed", error)
            }
            // Forget it either way; a stale row id is useless.
            edits.remove(providerId)
        }

        plan.updates.forEach { (rowId, program) ->
            val updated = try {
                resolver.update(TvContract.buildWatchNextProgramUri(rowId), program.toContentValues(), null, null) > 0
            } catch (error: Throwable) {
                Log.w(TAG, "Watch Next update failed", error)
                false
            }
            // A missing row was removed outside the app; re-insert only when the title changes.
            if (!updated) edits.remove(program.providerId)
            lastSent[program.providerId] = program
        }

        plan.inserts.forEach { program ->
            val uri: Uri? = try {
                resolver.insert(TvContract.WatchNextPrograms.CONTENT_URI, program.toContentValues())
            } catch (error: Throwable) {
                Log.w(TAG, "Watch Next insert failed", error)
                null
            }
            val rowId = uri?.let { runCatching { ContentUris.parseId(it) }.getOrNull() }
            if (rowId != null && rowId >= 0L) {
                edits.putLong(program.providerId, rowId)
                lastSent[program.providerId] = program
            }
        }

        edits.apply()
    }

    private fun WatchNextProgram.toContentValues(): ContentValues = ContentValues().apply {
        put(
            TvContract.WatchNextPrograms.COLUMN_TYPE,
            if (isEpisode) TvContract.WatchNextPrograms.TYPE_TV_EPISODE else TvContract.WatchNextPrograms.TYPE_MOVIE,
        )
        put(TvContract.WatchNextPrograms.COLUMN_WATCH_NEXT_TYPE, TvContract.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE)
        put(TvContract.WatchNextPrograms.COLUMN_TITLE, title)
        if (isEpisode) {
            put(TvContract.WatchNextPrograms.COLUMN_EPISODE_TITLE, episodeTitle)
            put(TvContract.WatchNextPrograms.COLUMN_SEASON_DISPLAY_NUMBER, seasonNumber?.toString())
            put(TvContract.WatchNextPrograms.COLUMN_EPISODE_DISPLAY_NUMBER, episodeNumber?.toString())
        }
        put(TvContract.WatchNextPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS, positionMs)
        if (durationMs > 0L) {
            put(TvContract.WatchNextPrograms.COLUMN_DURATION_MILLIS, durationMs)
        }
        put(TvContract.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS, lastEngagementMs)
        if (posterUri != null) {
            put(TvContract.WatchNextPrograms.COLUMN_POSTER_ART_URI, posterUri)
            put(TvContract.WatchNextPrograms.COLUMN_POSTER_ART_ASPECT_RATIO, TvContract.WatchNextPrograms.ASPECT_RATIO_2_3)
        }
        put(TvContract.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID, providerId)
        put(TvContract.WatchNextPrograms.COLUMN_INTENT_URI, launchIntentUri())
    }

    private fun WatchNextProgram.launchIntentUri(): String =
        Intent(Intent.ACTION_VIEW, Uri.parse(buildMetaDeepLinkUrl(deepLinkType, deepLinkId)))
            .setClassName(context, BoatflixTvActivity::class.java.name)
            // Reuse a running app instance (delivered to onNewIntent) instead of stacking a second one.
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .toUri(Intent.URI_INTENT_SCHEME)

    private companion object {
        const val PREFS_NAME = "tv_watch_next"
    }
}
