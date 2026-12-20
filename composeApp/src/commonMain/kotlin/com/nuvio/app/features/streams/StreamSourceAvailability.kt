package com.nuvio.app.features.streams

/** Providers that finished with an error and listed nothing; one that answered with an empty list is not included. */
internal fun List<AddonStreamGroup>.failedAddonNames(): List<String> =
    filter { !it.isLoading && !it.error.isNullOrBlank() && it.streams.isEmpty() }
        .map { it.addonName }
        .filter { it.isNotBlank() }
        .distinct()

/** How many sources of [this] provider the list would show (the section builder applies the same policy). */
private fun AddonStreamGroup.listedCount(thresholds: StreamListingThresholds): Int =
    streams.count { StreamListingPolicy.rejectionAfterVerification(it, thresholds) == null }

/**
 * True when the provider chip chosen automatically ([preselectedFilter], from the title's saved progress) is still
 * selected, loading has finished, it lists nothing, and another provider does list sources: the screen would
 * otherwise say "no streams" although sources exist. A chip the user picked is a different value and stays.
 */
internal fun shouldFallBackToAllProviders(
    groups: List<AddonStreamGroup>,
    selectedFilter: String?,
    preselectedFilter: String?,
    isAnyLoading: Boolean,
    thresholds: StreamListingThresholds,
): Boolean {
    if (isAnyLoading || selectedFilter == null || selectedFilter != preselectedFilter) return false
    if (groups.any { it.isLoading }) return false
    val selectedListed = groups.filter { it.addonId == selectedFilter }.sumOf { it.listedCount(thresholds) }
    if (selectedListed > 0) return false
    return groups.any { it.addonId != selectedFilter && it.listedCount(thresholds) > 0 }
}
