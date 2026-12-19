/*
 * Copyright 2026 Lytso.
 *
 * This file is part of LytsoVault.
 *
 * LytsoVault is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package com.lytso.vault.cloudsync

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Adapter that merges [remoteFile] into [localFile] by UUID/LastModificationTime/History/DeletedObjects
 * and writes the merged KDBX payload to [mergedOutputFile].
 */
fun interface DatabaseMergerAdapter {
    fun merge(localFile: File, remoteFile: File, mergedOutputFile: File): Result<Unit>
}

interface SyncConfigPersistence {
    fun updateConfig(config: VaultSyncConfig)
}

/**
 * Core synchronization engine enforcing all 5 mandatory LytsoVault safety locks:
 * 1. Never blind upload (If-Match / If-None-Match: * mandatory)
 * 2. Silent merge loop on HTTP 412 (max 3 attempts; saves cofre_conflito_<ts>.kdbx on exhaustion)
 * 3. Atomic disk write (.tmp -> fsync -> SHA-256 verification -> atomic rename)
 * 4. Rolling ring buffer of 5 invisible local snapshots before any overwrite
 * 5. Ghost-deletion lock on 404/trashed (never deletes local; pauses auto-sync and alerts)
 */
class CloudSyncEngine(
    private val maxMergeAttempts: Int = 3,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val vaultMutexes = ConcurrentHashMap<String, Mutex>()

    private fun mutexFor(vaultId: String): Mutex =
        vaultMutexes.getOrPut(vaultId) { Mutex() }

    suspend fun sync(
        initialConfig: VaultSyncConfig,
        activeLocalFile: File,
        provider: CloudStorageProvider,
        snapshotRingBuffer: VaultSnapshotRingBuffer,
        tmpDir: File,
        conflictsDir: File,
        persistence: SyncConfigPersistence,
        merger: DatabaseMergerAdapter?
    ): SyncOutcome = mutexFor(initialConfig.vaultId).withLock {
        if (!tmpDir.exists()) tmpDir.mkdirs()
        if (!conflictsDir.exists()) conflictsDir.mkdirs()

        var config = initialConfig.copy(syncState = SyncState.SYNCING, lastError = null)
        persistence.updateConfig(config)

        if (!activeLocalFile.exists() || activeLocalFile.length() == 0L) {
            // Pull initial vault from cloud if local doesn't exist yet
            val remoteTmp = File(tmpDir, "${config.vaultId}_initial.kdbx.tmp")
            return@withLock when (val dl = provider.downloadTo(remoteTmp)) {
                is DownloadResult.Success -> {
                    if (!SyncHashing.isLikelyKeePassFile(remoteTmp)) {
                        remoteTmp.delete()
                        val msg = "Downloaded file is not a valid KeePass database"
                        persistence.updateConfig(config.copy(syncState = SyncState.ERROR, lastError = msg))
                        return@withLock SyncOutcome.Error(msg)
                    }
                    val committedSha = AtomicVaultStorage.copyFileAtomically(
                        sourceFile = remoteTmp,
                        targetFile = activeLocalFile,
                        snapshotRingBuffer = snapshotRingBuffer,
                        snapshotReason = "pre-initial-pull",
                        requireKeePassHeader = true
                    )
                    remoteTmp.delete()
                    persistence.updateConfig(
                        config.copy(
                            syncState = SyncState.SYNCED,
                            lastEtag = dl.etag,
                            lastSha256 = committedSha,
                            lastSyncedAt = clockMs(),
                            lastError = null
                        )
                    )
                    SyncOutcome.Downloaded(dl.etag, committedSha)
                }
                is DownloadResult.NotFound -> {
                    val msg = "Remote vault not found (404)"
                    persistence.updateConfig(config.copy(syncState = SyncState.REMOTE_MISSING, lastError = msg))
                    SyncOutcome.RemoteMissing(msg)
                }
                is DownloadResult.Error -> {
                    persistence.updateConfig(config.copy(syncState = SyncState.ERROR, lastError = dl.message))
                    SyncOutcome.Error(dl.message)
                }
            }
        }

        val localSha = SyncHashing.sha256Hex(activeLocalFile)
        val remoteMetaResult = provider.head()
        val remoteMeta = remoteMetaResult.getOrElse { err ->
            val msg = err.message ?: "Failed to query remote metadata"
            persistence.updateConfig(config.copy(syncState = SyncState.ERROR, lastError = msg))
            return@withLock SyncOutcome.Error(msg)
        }

        // Safety Lock #5: remote vanished after previously existing -> NEVER delete local!
        if (remoteMeta == null) {
            if (config.lastEtag != null) {
                val msg = "Remote vault missing (404/trashed). Auto-sync paused; local vault kept intact."
                config = config.copy(
                    autoSyncEnabled = false,
                    syncState = SyncState.REMOTE_MISSING,
                    lastError = msg
                )
                persistence.updateConfig(config)
                return@withLock SyncOutcome.RemoteMissing(msg)
            }

            // First-ever upload (If-None-Match: * so we never overwrite an unexpected remote file)
            return@withLock when (val up = provider.uploadAtomic(activeLocalFile, null, isInitialCreate = true)) {
                is UploadResult.Success -> {
                    persistence.updateConfig(
                        config.copy(
                            syncState = SyncState.SYNCED,
                            lastEtag = up.newEtag,
                            lastSha256 = localSha,
                            lastSyncedAt = clockMs(),
                            lastError = null,
                            lastMergeAttempts = 0
                        )
                    )
                    SyncOutcome.Uploaded(up.newEtag)
                }
                is UploadResult.Conflict -> {
                    runSilentMergeLoop(
                        config = config,
                        activeLocalFile = activeLocalFile,
                        provider = provider,
                        snapshotRingBuffer = snapshotRingBuffer,
                        tmpDir = tmpDir,
                        conflictsDir = conflictsDir,
                        persistence = persistence,
                        merger = merger
                    )
                }
                is UploadResult.NotFound -> {
                    val msg = up.message
                    persistence.updateConfig(
                        config.copy(autoSyncEnabled = false, syncState = SyncState.REMOTE_MISSING, lastError = msg)
                    )
                    SyncOutcome.RemoteMissing(msg)
                }
                is UploadResult.Error -> {
                    persistence.updateConfig(config.copy(syncState = SyncState.ERROR, lastError = up.message))
                    SyncOutcome.Error(up.message)
                }
            }
        }

        val remoteEtag = remoteMeta.etag
        val remoteChanged = config.lastEtag != null && remoteEtag != null && remoteEtag != config.lastEtag
        val localChanged = config.lastSha256 == null || !localSha.equals(config.lastSha256, ignoreCase = true)

        // Nothing changed on either side
        if (!remoteChanged && !localChanged) {
            persistence.updateConfig(
                config.copy(
                    syncState = SyncState.SYNCED,
                    lastSyncedAt = clockMs(),
                    lastError = null,
                    lastMergeAttempts = 0
                )
            )
            return@withLock SyncOutcome.UpToDate
        }

        // Only remote changed -> pull atomically after taking local snapshot
        if (remoteChanged && !localChanged) {
            val remoteTmp = File(tmpDir, "${config.vaultId}_pull.kdbx.tmp")
            return@withLock when (val dl = provider.downloadTo(remoteTmp)) {
                is DownloadResult.Success -> {
                    if (!SyncHashing.isLikelyKeePassFile(remoteTmp)) {
                        remoteTmp.delete()
                        val msg = "Downloaded file failed KeePass header check"
                        persistence.updateConfig(config.copy(syncState = SyncState.ERROR, lastError = msg))
                        return@withLock SyncOutcome.Error(msg)
                    }
                    val committedSha = AtomicVaultStorage.copyFileAtomically(
                        sourceFile = remoteTmp,
                        targetFile = activeLocalFile,
                        snapshotRingBuffer = snapshotRingBuffer,
                        snapshotReason = "pre-pull",
                        requireKeePassHeader = true
                    )
                    remoteTmp.delete()
                    persistence.updateConfig(
                        config.copy(
                            syncState = SyncState.SYNCED,
                            lastEtag = dl.etag ?: remoteEtag,
                            lastSha256 = committedSha,
                            lastSyncedAt = clockMs(),
                            lastError = null,
                            lastMergeAttempts = 0
                        )
                    )
                    SyncOutcome.Downloaded(dl.etag ?: remoteEtag, committedSha)
                }
                is DownloadResult.NotFound -> {
                    val msg = "Remote vault disappeared during download (404)"
                    persistence.updateConfig(
                        config.copy(autoSyncEnabled = false, syncState = SyncState.REMOTE_MISSING, lastError = msg)
                    )
                    SyncOutcome.RemoteMissing(msg)
                }
                is DownloadResult.Error -> {
                    persistence.updateConfig(config.copy(syncState = SyncState.ERROR, lastError = dl.message))
                    SyncOutcome.Error(dl.message)
                }
            }
        }

        // Local changed (and maybe remote too) -> Safety Lock #1 + #2
        if (!remoteChanged && localChanged && config.lastEtag != null) {
            val targetEtag = config.lastEtag
            when (val up = provider.uploadAtomic(activeLocalFile, targetEtag, isInitialCreate = false)) {
                is UploadResult.Success -> {
                    persistence.updateConfig(
                        config.copy(
                            syncState = SyncState.SYNCED,
                            lastEtag = up.newEtag ?: targetEtag,
                            lastSha256 = localSha,
                            lastSyncedAt = clockMs(),
                            lastError = null,
                            lastMergeAttempts = 0
                        )
                    )
                    return@withLock SyncOutcome.Uploaded(up.newEtag ?: targetEtag)
                }
                is UploadResult.NotFound -> {
                    val msg = "Remote vault deleted before upload (404). Auto-sync paused; local vault safe."
                    persistence.updateConfig(
                        config.copy(autoSyncEnabled = false, syncState = SyncState.REMOTE_MISSING, lastError = msg)
                    )
                    return@withLock SyncOutcome.RemoteMissing(msg)
                }
                is UploadResult.Conflict -> {
                    // Fall through to silent merge loop below
                }
                is UploadResult.Error -> {
                    persistence.updateConfig(config.copy(syncState = SyncState.ERROR, lastError = up.message))
                    return@withLock SyncOutcome.Error(up.message)
                }
            }
        }

        // Both sides changed OR initial 412 conflict -> Safety Lock #2 silent merge loop
        return@withLock runSilentMergeLoop(
            config = config,
            activeLocalFile = activeLocalFile,
            provider = provider,
            snapshotRingBuffer = snapshotRingBuffer,
            tmpDir = tmpDir,
            conflictsDir = conflictsDir,
            persistence = persistence,
            merger = merger
        )
    }

    /**
     * Explicit user action after Safety Lock #5 (REMOTE_MISSING): re-upload local vault
     * using If-None-Match: * and re-enable auto-sync only upon success.
     */
    suspend fun reuploadAfterRemoteMissing(
        config: VaultSyncConfig,
        activeLocalFile: File,
        provider: CloudStorageProvider,
        persistence: SyncConfigPersistence
    ): SyncOutcome = mutexFor(config.vaultId).withLock {
        if (!activeLocalFile.exists() || !SyncHashing.isLikelyKeePassFile(activeLocalFile)) {
            return@withLock SyncOutcome.Error("Local vault missing or invalid")
        }
        val localSha = SyncHashing.sha256Hex(activeLocalFile)
        return@withLock when (val up = provider.uploadAtomic(activeLocalFile, null, isInitialCreate = true)) {
            is UploadResult.Success -> {
                persistence.updateConfig(
                    config.copy(
                        autoSyncEnabled = true,
                        syncState = SyncState.SYNCED,
                        lastEtag = up.newEtag,
                        lastSha256 = localSha,
                        lastSyncedAt = clockMs(),
                        lastError = null,
                        lastMergeAttempts = 0
                    )
                )
                SyncOutcome.Uploaded(up.newEtag)
            }
            is UploadResult.Conflict -> {
                val msg = "A file already exists remotely at that path; run Sync Now to merge safely."
                persistence.updateConfig(config.copy(syncState = SyncState.ERROR, lastError = msg))
                SyncOutcome.Error(msg)
            }
            is UploadResult.NotFound -> SyncOutcome.RemoteMissing(up.message)
            is UploadResult.Error -> {
                persistence.updateConfig(config.copy(syncState = SyncState.ERROR, lastError = up.message))
                SyncOutcome.Error(up.message)
            }
        }
    }

    private suspend fun runSilentMergeLoop(
        config: VaultSyncConfig,
        activeLocalFile: File,
        provider: CloudStorageProvider,
        snapshotRingBuffer: VaultSnapshotRingBuffer,
        tmpDir: File,
        conflictsDir: File,
        persistence: SyncConfigPersistence,
        merger: DatabaseMergerAdapter?
    ): SyncOutcome {
        val remoteTmp = File(tmpDir, "${config.vaultId}_remote.kdbx.tmp")
        val mergedTmp = File(tmpDir, "${config.vaultId}_merged.kdbx.tmp")
        var lastDownloadedRemote = false

        try {
            for (attempt in 1..maxMergeAttempts) {
                if (remoteTmp.exists()) remoteTmp.delete()
                if (mergedTmp.exists()) mergedTmp.delete()

                val dl = when (val res = provider.downloadTo(remoteTmp)) {
                    is DownloadResult.Success -> {
                        lastDownloadedRemote = true
                        res
                    }
                    is DownloadResult.NotFound -> {
                        val msg = "Remote vault disappeared during merge (404). Auto-sync paused."
                        persistence.updateConfig(
                            config.copy(autoSyncEnabled = false, syncState = SyncState.REMOTE_MISSING, lastError = msg)
                        )
                        return SyncOutcome.RemoteMissing(msg)
                    }
                    is DownloadResult.Error -> {
                        persistence.updateConfig(config.copy(syncState = SyncState.ERROR, lastError = dlErrorMsg(res)))
                        return SyncOutcome.Error(dlErrorMsg(res))
                    }
                }

                if (!SyncHashing.isLikelyKeePassFile(remoteTmp)) {
                    val msg = "Remote file failed KeePass header check during merge"
                    persistence.updateConfig(config.copy(syncState = SyncState.ERROR, lastError = msg))
                    return SyncOutcome.Error(msg)
                }

                // If vault is locked (no in-memory merger key), save remote conflict copy safely
                if (merger == null) {
                    val conflictFile = AtomicVaultStorage.saveConflictCopy(
                        remoteFile = remoteTmp,
                        conflictsDir = conflictsDir,
                        vaultBaseName = config.localFileName,
                        nowMs = clockMs()
                    )
                    val msg = "Vault locked during conflict; remote copy saved for merge on unlock"
                    persistence.updateConfig(
                        config.copy(
                            syncState = SyncState.CONFLICT_SAVED,
                            lastError = msg,
                            lastMergeAttempts = attempt
                        )
                    )
                    return SyncOutcome.ConflictSaved(conflictFile, attempt, msg)
                }

                val mergeResult = merger.merge(activeLocalFile, remoteTmp, mergedTmp)
                if (mergeResult.isFailure || !SyncHashing.isLikelyKeePassFile(mergedTmp)) {
                    val conflictFile = AtomicVaultStorage.saveConflictCopy(
                        remoteFile = remoteTmp,
                        conflictsDir = conflictsDir,
                        vaultBaseName = config.localFileName,
                        nowMs = clockMs()
                    )
                    val reason = mergeResult.exceptionOrNull()?.message ?: "Merge failed"
                    val msg = "Auto-merge failed ($reason); remote saved to ${conflictFile.name}"
                    persistence.updateConfig(
                        config.copy(
                            syncState = SyncState.CONFLICT_SAVED,
                            lastError = msg,
                            lastMergeAttempts = attempt
                        )
                    )
                    return SyncOutcome.ConflictSaved(conflictFile, attempt, msg)
                }

                val targetEtag = dl.etag
                when (val up = provider.uploadAtomic(mergedTmp, targetEtag, isInitialCreate = targetEtag == null)) {
                    is UploadResult.Success -> {
                        val committedSha = AtomicVaultStorage.copyFileAtomically(
                            sourceFile = mergedTmp,
                            targetFile = activeLocalFile,
                            snapshotRingBuffer = snapshotRingBuffer,
                            snapshotReason = "pre-merge-commit",
                            requireKeePassHeader = true
                        )
                        persistence.updateConfig(
                            config.copy(
                                syncState = SyncState.MERGED,
                                lastEtag = up.newEtag ?: targetEtag,
                                lastSha256 = committedSha,
                                lastSyncedAt = clockMs(),
                                lastError = null,
                                lastMergeAttempts = attempt
                            )
                        )
                        return SyncOutcome.MergedAndUploaded(attempt, up.newEtag ?: targetEtag)
                    }
                    is UploadResult.Conflict -> {
                        // Retry loop until maxMergeAttempts
                        continue
                    }
                    is UploadResult.NotFound -> {
                        val msg = "Remote vault disappeared during merged upload (404). Auto-sync paused."
                        persistence.updateConfig(
                            config.copy(autoSyncEnabled = false, syncState = SyncState.REMOTE_MISSING, lastError = msg)
                        )
                        return SyncOutcome.RemoteMissing(msg)
                    }
                    is UploadResult.Error -> {
                        persistence.updateConfig(config.copy(syncState = SyncState.ERROR, lastError = up.message))
                        return SyncOutcome.Error(up.message)
                    }
                }
            }

            // Exhausted all 3 silent merge retries -> save remote conflict file and alert user
            val conflictFile = if (lastDownloadedRemote && remoteTmp.exists()) {
                AtomicVaultStorage.saveConflictCopy(
                    remoteFile = remoteTmp,
                    conflictsDir = conflictsDir,
                    vaultBaseName = config.localFileName,
                    nowMs = clockMs()
                )
            } else {
                File(conflictsDir, "${config.vaultId}_conflict_unavailable.kdbx")
            }
            val msg = "Sync conflict persisted after $maxMergeAttempts attempts; saved ${conflictFile.name}"
            persistence.updateConfig(
                config.copy(
                    syncState = SyncState.CONFLICT_SAVED,
                    lastError = msg,
                    lastMergeAttempts = maxMergeAttempts
                )
            )
            return SyncOutcome.ConflictSaved(conflictFile, maxMergeAttempts, msg)
        } finally {
            if (remoteTmp.exists()) remoteTmp.delete()
            if (mergedTmp.exists()) mergedTmp.delete()
        }
    }

    private fun dlErrorMsg(res: DownloadResult.Error): String = res.message
}
