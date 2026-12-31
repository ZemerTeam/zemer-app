package com.jtech.zemer.playback

import androidx.media3.datasource.DataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource

/**
 * The DIRECT stream source: [downloadCache] over [playerCache] over [network].
 *
 * An item whose next bytes are cached is opened by its cache key instead of a URL, but the read covers the rest of
 * the item. Where the cached bytes run out (or cannot be read), the key itself would reach [network], which cannot
 * open it, so [resolveUncached] gives the stream URL there and the same read carries on.
 */
internal fun streamCacheFactory(
    downloadCache: Cache,
    playerCache: Cache,
    network: DataSource.Factory,
    resolveUncached: ResolvingDataSource.Resolver,
): CacheDataSource.Factory =
    CacheDataSource
        .Factory()
        .setCache(downloadCache)
        .setUpstreamDataSourceFactory(
            CacheDataSource
                .Factory()
                .setCache(playerCache)
                .setUpstreamDataSourceFactory(
                    ResolvingDataSource.Factory(network) { spec ->
                        if (spec.uri.toString() == spec.key) resolveUncached.resolveDataSpec(spec) else spec
                    },
                ),
        ).setCacheWriteDataSinkFactory(null)
        .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
