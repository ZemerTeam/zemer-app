package com.jtech.zemer.offline

import android.content.Context
import com.jtech.zemer.constants.OfflineSubsetEnabledKey
import com.jtech.zemer.constants.OfflineSubsetLastSyncedAtKey
import com.jtech.zemer.net.ContentSignature
import com.jtech.zemer.tracking.Tracker
import com.jtech.zemer.utils.dataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import androidx.datastore.preferences.core.edit
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import timber.log.Timber

/** What one [OfflineSubsetSyncer.sync] attempt did. */
enum class SubsetSyncOutcome {
    /** Offline search is off — nothing done. */
    DISABLED,

    /** Local snapshot already matches the server manifest. */
    UP_TO_DATE,

    /** Shards were downloaded/removed and the new manifest committed. */
    UPDATED,

    /** A network/verification error occurred; the previous snapshot (if any) is left intact. */
    FAILED,
}

/**
 * Downloads and incrementally updates the on-device subset snapshot (see [SubsetManifest]).
 *
 * A single sync runs at a time ([mutex]). Each run diffs the local manifest against the server's,
 * downloads only changed shards, **verifies every shard's content hash before writing it**, removes
 * stale shards, and commits the new manifest last — so a failed or interrupted run never leaves a
 * half-updated snapshot (the previous one keeps serving). Failure is expected when offline, so it is
 * logged (not reported as a crash) and surfaces as [SubsetSyncOutcome.FAILED].
 */
@Singleton
class OfflineSubsetSyncer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val client: SubsetSyncClient,
) {
    private val store = SubsetStore(context)
    private val mutex = Mutex()

    /**
     * Brings the local snapshot up to the server manifest.
     *
     * Runs on [Dispatchers.IO]: multi-MB SHA-256 hashing and blocking file writes must never execute
     * on the caller's (often Main) dispatcher. Downloads are STAGED and promoted only after every
     * shard verified — overwriting live shards one at a time left a silently mixed-version corpus
     * whenever a later download failed.
     */
    suspend fun sync(): SubsetSyncOutcome = mutex.withLock {
        withContext(Dispatchers.IO) {
            val prefs = context.dataStore.data.first()
            val enabled = prefs[OfflineSubsetEnabledKey] ?: false
            if (!enabled) return@withContext SubsetSyncOutcome.DISABLED
            // No metered gate: enabled means the snapshot stays fresh on ANY connection (product
            // decision — the old WiFi-only default deferred cellular-only devices forever and let
            // the snapshot age to the staleness cap; incremental diffs are small).

            try {
                val local = store.localManifest()
                val remote = client.fetchManifest(firstSync = local == null)
                if (remote.schema != SUPPORTED_SUBSET_SCHEMA) {
                    // Unknown wire-format generation (cipher-schemaVersion precedent): shard rows are
                    // positional, so decoding them would silently mis-map — keep the last-good snapshot.
                    throw IOException("unsupported subset schema ${remote.schema} (supported: $SUPPORTED_SUBSET_SCHEMA)")
                }
                val plan = subsetSyncPlan(local, remote)

                store.clearStaged()
                for (shard in plan.toDownload) {
                    val bytes = client.downloadShard(shard.name)
                    val actual = subsetShardHash(bytes)
                    if (actual != shard.hash) {
                        Tracker.fetchFail(host = "search", path = "subsetShard", kind = ContentSignature.BAD_SIG)
                        throw IOException("shard ${shard.name} hash mismatch (expected ${shard.hash}, got $actual)")
                    }
                    store.stageShard(shard.name, bytes)
                }
                // Every download verified — only now touch the live set.
                plan.toDownload.forEach { store.promoteStagedShard(it.name) }
                plan.toDelete.forEach(store::deleteShard)
                store.pruneOrphans(remote.shards.mapTo(HashSet()) { it.name })
                store.commitManifest(remote)

                val now = System.currentTimeMillis()
                context.dataStore.edit { it[OfflineSubsetLastSyncedAtKey] = now }
                if (plan.isNoOp) SubsetSyncOutcome.UP_TO_DATE else SubsetSyncOutcome.UPDATED
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Offline subset sync failed")
                runCatching { store.clearStaged() }
                SubsetSyncOutcome.FAILED
            }
        }
    }

    /**
     * App-start auto-update: sync only when offline search is enabled and the last successful sync is
     * older than [AUTO_UPDATE_INTERVAL_MS] (or never). A cheap no-op otherwise. Enabled = MANDATORY
     * freshness: it runs on whatever connection exists (no metered gate — see [sync]).
     */
    suspend fun maybeSync() {
        val prefs = context.dataStore.data.first()
        if (prefs[OfflineSubsetEnabledKey] != true) return
        val last = prefs[OfflineSubsetLastSyncedAtKey] ?: 0L
        if (System.currentTimeMillis() - last < AUTO_UPDATE_INTERVAL_MS) return
        sync()
    }

    companion object {
        private const val AUTO_UPDATE_INTERVAL_MS = 24L * 60 * 60 * 1000 // daily
    }
}
