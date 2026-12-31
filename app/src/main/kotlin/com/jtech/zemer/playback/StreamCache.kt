package com.jtech.zemer.playback

import androidx.media3.common.C.LENGTH_UNSET
import androidx.media3.common.ParserException
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.ContentMetadata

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
                        val key = spec.key
                        if (key == null || spec.uri.toString() != key) return@Factory spec
                        resolveUncached.resolveDataSpec(spec).also { stream ->
                            // Another size is another format (the automatic pick follows the network): its bytes must
                            // not follow the cached ones. A parse error is not retried in place but fetched afresh.
                            val cachedSize = ContentMetadata.getContentLength(playerCache.getContentMetadata(key))
                            val streamSize = stream.uri.getQueryParameter("clen")?.toLongOrNull()
                            if (cachedSize != LENGTH_UNSET.toLong() && streamSize != null && streamSize != cachedSize) {
                                playerCache.removeResource(key)
                                throw ParserException.createForMalformedContainer("$key is cached in another format", null)
                            }
                        }
                    },
                ),
        ).setCacheWriteDataSinkFactory(null)
        .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
