/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * Core 5-lock synchronization engine (pure Java, zero coroutines/OkHttp):
 * 1. Never blind upload (If-Match / If-None-Match: *)
 * 2. Silent merge loop on 412 (max 3 attempts; saves cofre_conflito_<ts>.kdbx on exhaustion)
 * 3. Atomic disk write (.tmp -> fsync -> SHA-256 verify -> rename)
 * 4. Rolling 5-snapshot local ring buffer before any overwrite
 * 5. Ghost-deletion lock on 404/trashed (never deletes local; pauses auto-sync)
 */
package com.lytso.vault.cloudsync;

import java.io.File;
import java.util.concurrent.ConcurrentHashMap;

public final class CloudSyncEngine {
    public interface DatabaseMerger {
        void merge(File localFile, File remoteFile, File mergedOutput) throws Exception;
    }

    public interface ConfigPersistence {
        void updateConfig(SyncModels.VaultSyncConfig config);
    }

    private final int maxMergeAttempts;
    private final ConcurrentHashMap<String, Object> locks = new ConcurrentHashMap<String, Object>();

    public CloudSyncEngine(int maxMergeAttempts) {
        this.maxMergeAttempts = Math.max(1, maxMergeAttempts);
    }

    private Object lockFor(String vaultId) {
        Object lock = locks.get(vaultId);
        if (lock == null) {
            Object created = new Object();
            Object prev = locks.putIfAbsent(vaultId, created);
            lock = prev != null ? prev : created;
        }
        return lock;
    }

    public SyncModels.SyncOutcome sync(
            SyncModels.VaultSyncConfig initial,
            File activeLocal,
            CloudStorageProvider provider,
            AtomicVaultStorage.SnapshotRingBuffer ring,
            File tmpDir,
            File conflictsDir,
            ConfigPersistence persistence,
            DatabaseMerger merger
    ) {
        synchronized (lockFor(initial.vaultId)) {
            if (!tmpDir.exists()) tmpDir.mkdirs();
            if (!conflictsDir.exists()) conflictsDir.mkdirs();

            SyncModels.VaultSyncConfig cfg = initial.copy();
            cfg.syncState = SyncModels.SyncState.SYNCING;
            cfg.lastError = null;
            persistence.updateConfig(cfg.copy());

            // No local file yet -> initial pull
            if (!activeLocal.exists() || activeLocal.length() == 0L) {
                File tmp = new File(tmpDir, cfg.vaultId + "_init.kdbx.tmp");
                try {
                    SyncModels.DownloadResult dl = provider.downloadTo(tmp);
                    if (dl.kind == SyncModels.DownloadResult.Kind.SUCCESS) {
                        if (!SyncModels.isLikelyKeePassFile(tmp)) {
                            tmp.delete();
                            cfg.syncState = SyncModels.SyncState.ERROR;
                            cfg.lastError = "Not a valid KDBX file";
                            persistence.updateConfig(cfg.copy());
                            return SyncModels.SyncOutcome.error(cfg.lastError);
                        }
                        String sha = AtomicVaultStorage.copyFileAtomically(tmp, activeLocal, ring, "pre-initial-pull", true);
                        tmp.delete();
                        cfg.syncState = SyncModels.SyncState.SYNCED;
                        cfg.lastEtag = dl.etag;
                        cfg.lastSha256 = sha;
                        cfg.lastSyncedAt = System.currentTimeMillis();
                        cfg.lastError = null;
                        persistence.updateConfig(cfg.copy());
                        return SyncModels.SyncOutcome.downloaded(dl.etag);
                    } else if (dl.kind == SyncModels.DownloadResult.Kind.NOT_FOUND) {
                        cfg.syncState = SyncModels.SyncState.REMOTE_MISSING;
                        cfg.lastError = "Remote vault not found (404)";
                        persistence.updateConfig(cfg.copy());
                        return SyncModels.SyncOutcome.remoteMissing(cfg.lastError);
                    } else {
                        cfg.syncState = SyncModels.SyncState.ERROR;
                        cfg.lastError = dl.message;
                        persistence.updateConfig(cfg.copy());
                        return SyncModels.SyncOutcome.error(dl.message);
                    }
                } catch (Exception e) {
                    tmp.delete();
                    cfg.syncState = SyncModels.SyncState.ERROR;
                    cfg.lastError = e.getMessage();
                    persistence.updateConfig(cfg.copy());
                    return SyncModels.SyncOutcome.error(cfg.lastError);
                }
            }

            String localSha;
            SyncModels.CloudObjectMeta remoteMeta;
            try {
                localSha = SyncModels.sha256File(activeLocal);
                remoteMeta = provider.head();
            } catch (Exception e) {
                cfg.syncState = SyncModels.SyncState.ERROR;
                cfg.lastError = e.getMessage();
                persistence.updateConfig(cfg.copy());
                return SyncModels.SyncOutcome.error(cfg.lastError);
            }

            // Lock #5: remote vanished after previously existing -> NEVER delete local!
            if (remoteMeta == null) {
                if (cfg.lastEtag != null) {
                    cfg.autoSyncEnabled = false;
                    cfg.syncState = SyncModels.SyncState.REMOTE_MISSING;
                    cfg.lastError = "Remote missing (404/trashed); auto-sync paused.";
                    persistence.updateConfig(cfg.copy());
                    return SyncModels.SyncOutcome.remoteMissing(cfg.lastError);
                }
                // First upload with If-None-Match: *
                SyncModels.UploadResult up = provider.uploadAtomic(activeLocal, null, true);
                if (up.kind == SyncModels.UploadResult.Kind.SUCCESS) {
                    cfg.syncState = SyncModels.SyncState.SYNCED;
                    cfg.lastEtag = up.etag;
                    cfg.lastSha256 = localSha;
                    cfg.lastSyncedAt = System.currentTimeMillis();
                    cfg.lastMergeAttempts = 0;
                    persistence.updateConfig(cfg.copy());
                    return SyncModels.SyncOutcome.uploaded(up.etag);
                } else if (up.kind == SyncModels.UploadResult.Kind.CONFLICT) {
                    return runMergeLoop(cfg, activeLocal, provider, ring, tmpDir, conflictsDir, persistence, merger, up.etagWeak);
                } else if (up.kind == SyncModels.UploadResult.Kind.NOT_FOUND) {
                    cfg.autoSyncEnabled = false;
                    cfg.syncState = SyncModels.SyncState.REMOTE_MISSING;
                    cfg.lastError = up.message;
                    persistence.updateConfig(cfg.copy());
                    return SyncModels.SyncOutcome.remoteMissing(up.message);
                } else {
                    cfg.syncState = SyncModels.SyncState.ERROR;
                    cfg.lastError = up.message;
                    persistence.updateConfig(cfg.copy());
                    return SyncModels.SyncOutcome.error(up.message);
                }
            }

            boolean remoteChanged = cfg.lastEtag != null && remoteMeta.etag != null && !remoteMeta.etag.equals(cfg.lastEtag);
            boolean localChanged = cfg.lastSha256 == null || !localSha.equalsIgnoreCase(cfg.lastSha256);

            if (!remoteChanged && !localChanged) {
                cfg.syncState = SyncModels.SyncState.SYNCED;
                cfg.lastSyncedAt = System.currentTimeMillis();
                cfg.lastMergeAttempts = 0;
                persistence.updateConfig(cfg.copy());
                return SyncModels.SyncOutcome.upToDate();
            }

            if (remoteChanged && !localChanged) {
                File tmp = new File(tmpDir, cfg.vaultId + "_pull.kdbx.tmp");
                try {
                    SyncModels.DownloadResult dl = provider.downloadTo(tmp);
                    if (dl.kind == SyncModels.DownloadResult.Kind.SUCCESS) {
                        if (!SyncModels.isLikelyKeePassFile(tmp)) {
                            tmp.delete();
                            cfg.syncState = SyncModels.SyncState.ERROR;
                            cfg.lastError = "Remote file failed KDBX header check";
                            persistence.updateConfig(cfg.copy());
                            return SyncModels.SyncOutcome.error(cfg.lastError);
                        }
                        String sha = AtomicVaultStorage.copyFileAtomically(tmp, activeLocal, ring, "pre-pull", true);
                        tmp.delete();
                        cfg.syncState = SyncModels.SyncState.SYNCED;
                        cfg.lastEtag = dl.etag != null ? dl.etag : remoteMeta.etag;
                        cfg.lastSha256 = sha;
                        cfg.lastSyncedAt = System.currentTimeMillis();
                        cfg.lastMergeAttempts = 0;
                        persistence.updateConfig(cfg.copy());
                        return SyncModels.SyncOutcome.downloaded(cfg.lastEtag);
                    } else if (dl.kind == SyncModels.DownloadResult.Kind.NOT_FOUND) {
                        cfg.autoSyncEnabled = false;
                        cfg.syncState = SyncModels.SyncState.REMOTE_MISSING;
                        cfg.lastError = "Remote missing during download (404)";
                        persistence.updateConfig(cfg.copy());
                        return SyncModels.SyncOutcome.remoteMissing(cfg.lastError);
                    } else {
                        cfg.syncState = SyncModels.SyncState.ERROR;
                        cfg.lastError = dl.message;
                        persistence.updateConfig(cfg.copy());
                        return SyncModels.SyncOutcome.error(dl.message);
                    }
                } catch (Exception e) {
                    tmp.delete();
                    cfg.syncState = SyncModels.SyncState.ERROR;
                    cfg.lastError = e.getMessage();
                    persistence.updateConfig(cfg.copy());
                    return SyncModels.SyncOutcome.error(cfg.lastError);
                }
            }

            boolean sawWeakEtag = remoteMeta.etagWeak;
            if (!remoteChanged && localChanged && cfg.lastEtag != null) {
                SyncModels.UploadResult up = provider.uploadAtomic(activeLocal, cfg.lastEtag, false);
                if (up.kind == SyncModels.UploadResult.Kind.SUCCESS) {
                    cfg.syncState = SyncModels.SyncState.SYNCED;
                    cfg.lastEtag = up.etag != null ? up.etag : cfg.lastEtag;
                    cfg.lastSha256 = localSha;
                    cfg.lastSyncedAt = System.currentTimeMillis();
                    cfg.lastMergeAttempts = 0;
                    persistence.updateConfig(cfg.copy());
                    return SyncModels.SyncOutcome.uploaded(cfg.lastEtag);
                } else if (up.kind == SyncModels.UploadResult.Kind.NOT_FOUND) {
                    cfg.autoSyncEnabled = false;
                    cfg.syncState = SyncModels.SyncState.REMOTE_MISSING;
                    cfg.lastError = "Remote deleted before upload (404)";
                    persistence.updateConfig(cfg.copy());
                    return SyncModels.SyncOutcome.remoteMissing(cfg.lastError);
                } else if (up.kind == SyncModels.UploadResult.Kind.ERROR) {
                    cfg.syncState = SyncModels.SyncState.ERROR;
                    cfg.lastError = up.message;
                    persistence.updateConfig(cfg.copy());
                    return SyncModels.SyncOutcome.error(up.message);
                }
                sawWeakEtag |= up.etagWeak;
                // CONFLICT falls through to silent merge loop
            }

            return runMergeLoop(cfg, activeLocal, provider, ring, tmpDir, conflictsDir, persistence, merger, sawWeakEtag);
        }
    }

    public SyncModels.SyncOutcome reuploadAfterRemoteMissing(
            SyncModels.VaultSyncConfig initial,
            File activeLocal,
            CloudStorageProvider provider,
            ConfigPersistence persistence
    ) {
        synchronized (lockFor(initial.vaultId)) {
            if (!SyncModels.isLikelyKeePassFile(activeLocal)) {
                return SyncModels.SyncOutcome.error("Local vault missing or invalid");
            }
            String localSha;
            try { localSha = SyncModels.sha256File(activeLocal); } catch (Exception e) { return SyncModels.SyncOutcome.error(e.getMessage()); }
            SyncModels.VaultSyncConfig cfg = initial.copy();
            SyncModels.UploadResult up = provider.uploadAtomic(activeLocal, null, true);
            if (up.kind == SyncModels.UploadResult.Kind.SUCCESS) {
                cfg.autoSyncEnabled = true;
                cfg.syncState = SyncModels.SyncState.SYNCED;
                cfg.lastEtag = up.etag;
                cfg.lastSha256 = localSha;
                cfg.lastSyncedAt = System.currentTimeMillis();
                cfg.lastError = null;
                cfg.lastMergeAttempts = 0;
                persistence.updateConfig(cfg.copy());
                return SyncModels.SyncOutcome.uploaded(up.etag);
            }
            cfg.syncState = SyncModels.SyncState.ERROR;
            cfg.lastError = up.message != null ? up.message : "Re-upload rejected";
            persistence.updateConfig(cfg.copy());
            return SyncModels.SyncOutcome.error(cfg.lastError);
        }
    }

    private SyncModels.SyncOutcome runMergeLoop(
            SyncModels.VaultSyncConfig cfg,
            File activeLocal,
            CloudStorageProvider provider,
            AtomicVaultStorage.SnapshotRingBuffer ring,
            File tmpDir,
            File conflictsDir,
            ConfigPersistence persistence,
            DatabaseMerger merger,
            boolean initialWeakEtag
    ) {
        File remoteTmp = new File(tmpDir, cfg.vaultId + "_remote.kdbx.tmp");
        File mergedTmp = new File(tmpDir, cfg.vaultId + "_merged.kdbx.tmp");
        boolean downloadedRemote = false;
        boolean sawWeakEtag = initialWeakEtag;

        try {
            for (int attempt = 1; attempt <= maxMergeAttempts; attempt++) {
                if (remoteTmp.exists()) remoteTmp.delete();
                if (mergedTmp.exists()) mergedTmp.delete();

                SyncModels.DownloadResult dl = provider.downloadTo(remoteTmp);
                if (dl.kind == SyncModels.DownloadResult.Kind.NOT_FOUND) {
                    cfg.autoSyncEnabled = false;
                    cfg.syncState = SyncModels.SyncState.REMOTE_MISSING;
                    cfg.lastError = "Remote disappeared during merge (404)";
                    persistence.updateConfig(cfg.copy());
                    return SyncModels.SyncOutcome.remoteMissing(cfg.lastError);
                } else if (dl.kind == SyncModels.DownloadResult.Kind.ERROR) {
                    cfg.syncState = SyncModels.SyncState.ERROR;
                    cfg.lastError = dl.message;
                    persistence.updateConfig(cfg.copy());
                    return SyncModels.SyncOutcome.error(dl.message);
                }
                downloadedRemote = true;
                sawWeakEtag |= dl.etagWeak;

                if (!SyncModels.isLikelyKeePassFile(remoteTmp)) {
                    cfg.syncState = SyncModels.SyncState.ERROR;
                    cfg.lastError = "Remote file failed KDBX check during merge";
                    persistence.updateConfig(cfg.copy());
                    return SyncModels.SyncOutcome.error(cfg.lastError);
                }

                if (merger == null) {
                    File conflict = AtomicVaultStorage.saveConflictCopy(remoteTmp, conflictsDir, cfg.localFileName, System.currentTimeMillis());
                    cfg.syncState = SyncModels.SyncState.CONFLICT_SAVED;
                    cfg.lastError = "Locked during conflict; saved " + conflict.getName();
                    cfg.lastMergeAttempts = attempt;
                    persistence.updateConfig(cfg.copy());
                    return SyncModels.SyncOutcome.conflict(conflict, attempt, cfg.lastError);
                }

                try {
                    merger.merge(activeLocal, remoteTmp, mergedTmp);
                } catch (Exception e) {
                    File conflict = AtomicVaultStorage.saveConflictCopy(remoteTmp, conflictsDir, cfg.localFileName, System.currentTimeMillis());
                    cfg.syncState = SyncModels.SyncState.CONFLICT_SAVED;
                    cfg.lastError = "Merge failed; saved " + conflict.getName();
                    cfg.lastMergeAttempts = attempt;
                    persistence.updateConfig(cfg.copy());
                    return SyncModels.SyncOutcome.conflict(conflict, attempt, cfg.lastError);
                }

                if (!SyncModels.isLikelyKeePassFile(mergedTmp)) {
                    File conflict = AtomicVaultStorage.saveConflictCopy(remoteTmp, conflictsDir, cfg.localFileName, System.currentTimeMillis());
                    cfg.syncState = SyncModels.SyncState.CONFLICT_SAVED;
                    cfg.lastError = "Merged output invalid; saved " + conflict.getName();
                    cfg.lastMergeAttempts = attempt;
                    persistence.updateConfig(cfg.copy());
                    return SyncModels.SyncOutcome.conflict(conflict, attempt, cfg.lastError);
                }

                SyncModels.UploadResult up = provider.uploadAtomic(mergedTmp, dl.etag, dl.etag == null);
                if (up.kind == SyncModels.UploadResult.Kind.SUCCESS) {
                    String sha = AtomicVaultStorage.copyFileAtomically(mergedTmp, activeLocal, ring, "pre-merge-commit", true);
                    cfg.syncState = SyncModels.SyncState.MERGED;
                    cfg.lastEtag = up.etag != null ? up.etag : dl.etag;
                    cfg.lastSha256 = sha;
                    cfg.lastSyncedAt = System.currentTimeMillis();
                    cfg.lastError = null;
                    cfg.lastMergeAttempts = attempt;
                    persistence.updateConfig(cfg.copy());
                    return SyncModels.SyncOutcome.merged(attempt, cfg.lastEtag);
                } else if (up.kind == SyncModels.UploadResult.Kind.NOT_FOUND) {
                    cfg.autoSyncEnabled = false;
                    cfg.syncState = SyncModels.SyncState.REMOTE_MISSING;
                    cfg.lastError = "Remote disappeared during merged upload (404)";
                    persistence.updateConfig(cfg.copy());
                    return SyncModels.SyncOutcome.remoteMissing(cfg.lastError);
                } else if (up.kind == SyncModels.UploadResult.Kind.ERROR) {
                    cfg.syncState = SyncModels.SyncState.ERROR;
                    cfg.lastError = up.message;
                    persistence.updateConfig(cfg.copy());
                    return SyncModels.SyncOutcome.error(up.message);
                }
                sawWeakEtag |= up.etagWeak;
                // CONFLICT -> loop retries up to maxMergeAttempts
            }

            File conflict = downloadedRemote && remoteTmp.exists()
                    ? AtomicVaultStorage.saveConflictCopy(remoteTmp, conflictsDir, cfg.localFileName, System.currentTimeMillis())
                    : new File(conflictsDir, cfg.vaultId + "_conflict_unavailable.kdbx");
            cfg.syncState = SyncModels.SyncState.CONFLICT_SAVED;
            cfg.lastError = "Conflict persisted after " + maxMergeAttempts + " attempts"
                    + (sawWeakEtag ? " — server returned weak ETag (W/\"...\"); check reverse-proxy gzip/brotli compression." : "");
            cfg.lastMergeAttempts = maxMergeAttempts;
            persistence.updateConfig(cfg.copy());
            return SyncModels.SyncOutcome.conflict(conflict, maxMergeAttempts, cfg.lastError);
        } catch (Exception e) {
            cfg.syncState = SyncModels.SyncState.ERROR;
            cfg.lastError = e.getMessage();
            persistence.updateConfig(cfg.copy());
            return SyncModels.SyncOutcome.error(cfg.lastError);
        } finally {
            if (remoteTmp.exists()) remoteTmp.delete();
            if (mergedTmp.exists()) mergedTmp.delete();
        }
    }
}
