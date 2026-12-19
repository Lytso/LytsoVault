/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * Holds active unlocked vault + wiped-on-lock credentials in RAM only.
 */
package com.lytso.vault.core;

import android.content.Context;
import android.net.Uri;
import android.os.SystemClock;

import com.lytso.vault.cloudsync.AtomicVaultStorage;
import com.lytso.vault.cloudsync.CloudSyncJobService;
import com.lytso.vault.cloudsync.CloudSyncManager;
import com.lytso.vault.cloudsync.SyncModels;
import com.lytso.vault.crypto.Bytes;
import com.lytso.vault.kdbx.KdbxCodec;
import com.lytso.vault.kdbx.KdbxDatabase;

import java.io.File;
import java.io.OutputStream;
import java.util.Arrays;

public final class VaultSession {
    public static KdbxDatabase database;
    public static Uri sourceUri;
    public static File managedFile;
    public static String vaultLabel = "";
    private static byte[] passwordUtf8;
    private static byte[] keyfile32;
    private static long lastActivityElapsedMs;

    private VaultSession() {}

    public static synchronized void open(KdbxDatabase db, Uri uri, File managed,
                                         String label, byte[] pw, byte[] kf) {
        lock();
        database = db;
        sourceUri = uri;
        managedFile = managed;
        vaultLabel = label == null ? "" : label;
        passwordUtf8 = pw != null ? Arrays.copyOf(pw, pw.length) : null;
        keyfile32 = kf != null ? Arrays.copyOf(kf, kf.length) : null;
        touch();
    }

    public static synchronized boolean isUnlocked() {
        return database != null;
    }

    public static synchronized void touch() {
        lastActivityElapsedMs = SystemClock.elapsedRealtime();
    }

    public static synchronized boolean checkTimeoutAndLock(Context ctx) {
        if (database == null) return true;
        int timeoutSec = AppPrefs.getLockTimeoutSec(ctx);
        if (timeoutSec > 0 && SystemClock.elapsedRealtime() - lastActivityElapsedMs > timeoutSec * 1000L) {
            lock();
            return true;
        }
        return false;
    }

    public static synchronized byte[] passwordCopy() {
        return passwordUtf8 == null ? null : Arrays.copyOf(passwordUtf8, passwordUtf8.length);
    }

    public static synchronized byte[] keyfileCopy() {
        return keyfile32 == null ? null : Arrays.copyOf(keyfile32, keyfile32.length);
    }

    public static synchronized void lock() {
        database = null;
        sourceUri = null;
        managedFile = null;
        vaultLabel = "";
        Bytes.wipe(passwordUtf8);
        Bytes.wipe(keyfile32);
        passwordUtf8 = null;
        keyfile32 = null;
    }

    public static synchronized void saveActive(Context ctx) throws Exception {
        if (database == null) throw new IllegalStateException("Vault is locked");
        final byte[] encoded = KdbxCodec.write(database, passwordUtf8, keyfile32);
        if (managedFile != null) {
            CloudSyncManager mgr = CloudSyncManager.getInstance(ctx);
            SyncModels.VaultSyncConfig cfg = mgr.findConfigForFile(managedFile);
            AtomicVaultStorage.SnapshotRingBuffer ring = cfg != null ? mgr.snapshotsFor(cfg.vaultId) : null;
            AtomicVaultStorage.writeBytesAtomically(managedFile, encoded, ring, "pre-save", true);
            database.dirty = false;
            if (cfg != null && cfg.autoSyncEnabled) {
                final String vid = cfg.vaultId;
                final byte[] pwCopy = passwordCopy();
                final byte[] kfCopy = keyfileCopy();
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            SyncModels.SyncOutcome res = mgr.syncVault(vid, pwCopy, kfCopy);
                            if (res.kind == SyncModels.SyncOutcome.Kind.ERROR) {
                                CloudSyncJobService.schedule(ctx.getApplicationContext(), vid);
                            }
                        } finally {
                            Bytes.wipe(pwCopy);
                            Bytes.wipe(kfCopy);
                        }
                    }
                }).start();
            }
        } else if (sourceUri != null) {
            if ("file".equals(sourceUri.getScheme()) && sourceUri.getPath() != null) {
                File f = new File(sourceUri.getPath());
                AtomicVaultStorage.writeBytesAtomically(f, encoded, null, null, true);
            } else {
                OutputStream os = ctx.getContentResolver().openOutputStream(sourceUri, "wt");
                if (os == null) throw new IllegalStateException("Cannot open vault for writing");
                try {
                    os.write(encoded);
                    os.flush();
                } finally {
                    os.close();
                }
            }
            database.dirty = false;
        }
        Bytes.wipe(encoded);
    }
}
