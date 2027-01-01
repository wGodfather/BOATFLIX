package com.nuvio.app.features.streams

/**
 * What a source's labels say. Reading them takes many patterns, and the listing policy, the order and the list itself
 * ask on every change, also on the UI thread; so each fact is read once per source object, see [StreamItem.facts].
 */
internal class StreamFacts(stream: StreamItem) {
    val seedCount: Int? by lazy(LazyThreadSafetyMode.PUBLICATION) { stream.statedSeedCount() }
    val sizeBytes: Long by lazy(LazyThreadSafetyMode.PUBLICATION) { stream.statedSizeBytes() }
    val resolutionWidth: Int by lazy(LazyThreadSafetyMode.PUBLICATION) { stream.statedResolutionWidth() }
    val qualityRank: Int by lazy(LazyThreadSafetyMode.PUBLICATION) { stream.statedQualityRank() }
    val videoFormat: StreamVideoFormat? by lazy(LazyThreadSafetyMode.PUBLICATION) { stream.statedVideoFormat() }
    val languages: SourceLanguages? by lazy(LazyThreadSafetyMode.PUBLICATION) { sourceLanguages(stream, stream.torrentSourceDetails) }
}
