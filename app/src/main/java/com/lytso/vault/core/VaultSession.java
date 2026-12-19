/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * Holds active unlocked vault + wiped-on-lock credentials in RAM only.
 * Lock-free split between STATE_LOCK and IO_LOCK prevents UI/onBackPressed ANR deadlocks!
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

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public final class VaultSession {
    private static final Object STATE_LOCK = new Object();
    private static final Object IO_LOCK = new Object();

    public static volatile KdbxDatabase database;
    public static volatile Uri sourceUri;
    public static volatile File managedFile;
    public static volatile String vaultLabel = "";
    public static volatile boolean readOnly = false;
    public static volatile byte[] lastFileSha256;
    private static byte[] passwordUtf8;
    private static byte[] keyfile32;
    private static volatile long lastActivityElapsedMs;
    private static volatile long lastVerifiedElapsedMs;
    private static volatile boolean savingNow = false;

    private VaultSession() {}

    public static void open(KdbxDatabase db, Uri uri, File managed,
                            String label, byte[] pw, byte[] kf) {
        open(db, uri, managed, label, pw, kf, false, null);
    }

    public static void open(KdbxDatabase db, Uri uri, File managed,
                            String label, byte[] pw, byte[] kf,
                            boolean isReadOnly, byte[] fileSha256) {
        synchronized (STATE_LOCK) {
            clearSecretsLocked();
            database = db;
            sourceUri = uri;
            managedFile = managed;
            vaultLabel = label == null ? "" : label;
            readOnly = isReadOnly;
            lastFileSha256 = fileSha256 != null ? Arrays.copyOf(fileSha256, fileSha256.length) : null;
            passwordUtf8 = pw != null ? Arrays.copyOf(pw, pw.length) : null;
            keyfile32 = kf != null ? Arrays.copyOf(kf, kf.length) : null;
            long now = SystemClock.elapsedRealtime();
            lastActivityElapsedMs = now;
            lastVerifiedElapsedMs = 0L;
        }
    }

    public static boolean isUnlocked() {
        return database != null;
    }

    public static boolean isSaving() {
        return savingNow;
    }

    public static void touch() {
        lastActivityElapsedMs = SystemClock.elapsedRealtime();
    }

    public static void markUserVerified() {
        lastVerifiedElapsedMs = SystemClock.elapsedRealtime();
    }

    public static boolean needsUserVerification(Context ctx) {
        if (!AppPrefs.isUserVerificationEnabled(ctx)) return false;
        int graceSec = AppPrefs.getUserVerificationGraceSec(ctx);
        if (graceSec <= 0) return true;
        if (lastVerifiedElapsedMs <= 0L) return true;
        return (SystemClock.elapsedRealtime() - lastVerifiedElapsedMs) > (graceSec * 1000L);
    }

    public static boolean checkTimeoutAndLock(Context ctx) {
        if (database == null) return true;
        int timeoutSec = AppPrefs.getLockTimeoutSec(ctx);
        if (timeoutSec > 0 && SystemClock.elapsedRealtime() - lastActivityElapsedMs > timeoutSec * 1000L) {
            lock();
            return true;
        }
        return false;
    }

    public static byte[] passwordCopy() {
        synchronized (STATE_LOCK) {
            return passwordUtf8 == null ? null : Arrays.copyOf(passwordUtf8, passwordUtf8.length);
        }
    }

    public static byte[] keyfileCopy() {
        synchronized (STATE_LOCK) {
            return keyfile32 == null ? null : Arrays.copyOf(keyfile32, keyfile32.length);
        }
    }

    public static boolean matchesCurrentCredentials(byte[] pwUtf8, byte[] kf32) {
        synchronized (STATE_LOCK) {
            byte[] p1 = passwordUtf8 == null ? new byte[0] : passwordUtf8;
            byte[] p2 = pwUtf8 == null ? new byte[0] : pwUtf8;
            if (!Bytes.constantTimeEquals(p1, p2)) return false;
            if (keyfile32 == null && kf32 == null) return true;
            if (keyfile32 == null || kf32 == null) return false;
            return Bytes.constantTimeEquals(keyfile32, kf32);
        }
    }

    public static boolean hasPassword() {
        synchronized (STATE_LOCK) {
            return passwordUtf8 != null && passwordUtf8.length > 0;
        }
    }

    public static boolean matchesPartialPassword(char[] input, boolean fromEnd, int charCount) {
        synchronized (STATE_LOCK) {
            if (database == null) return false;
            return matchesPartialUtf8(passwordUtf8, input, fromEnd, charCount);
        }
    }

    public static boolean matchesPartialUtf8(byte[] fullUtf8, char[] input, boolean fromEnd, int charCount) {
        if (fullUtf8 == null || fullUtf8.length == 0) {
            return input == null || input.length == 0;
        }
        if (input == null || input.length == 0) return false;
        int minChars = Math.max(AppPrefs.UV_PW_MIN_CHARS, charCount);
        CharBuffer decoded = StandardCharsets.UTF_8.decode(ByteBuffer.wrap(fullUtf8));
        char[] fullChars = new char[decoded.remaining()];
        decoded.get(fullChars);
        if (decoded.hasArray()) Bytes.wipe(decoded.array());

        int len = fullChars.length;
        int take = Math.min(len, minChars);
        int start = fromEnd ? (len - take) : 0;
        char[] expectedSlice = Arrays.copyOfRange(fullChars, start, start + take);
        Bytes.wipe(fullChars);

        ByteBuffer expBytesBuf = StandardCharsets.UTF_8.encode(CharBuffer.wrap(expectedSlice));
        byte[] expBytes = new byte[expBytesBuf.remaining()];
        expBytesBuf.get(expBytes);
        if (expBytesBuf.hasArray()) Bytes.wipe(expBytesBuf.array());
        Bytes.wipe(expectedSlice);

        ByteBuffer usrBytesBuf = StandardCharsets.UTF_8.encode(CharBuffer.wrap(input));
        byte[] usrBytes = new byte[usrBytesBuf.remaining()];
        usrBytesBuf.get(usrBytes);
        if (usrBytesBuf.hasArray()) Bytes.wipe(usrBytesBuf.array());

        boolean ok = Bytes.constantTimeEquals(expBytes, usrBytes);
        Bytes.wipe(expBytes);
        Bytes.wipe(usrBytes);
        return ok;
    }

    public static void setCredentials(byte[] newPwUtf8, byte[] newKf32) {
        synchronized (STATE_LOCK) {
            Bytes.wipe(passwordUtf8);
            Bytes.wipe(keyfile32);
            passwordUtf8 = newPwUtf8 != null ? Arrays.copyOf(newPwUtf8, newPwUtf8.length) : null;
            keyfile32 = newKf32 != null ? Arrays.copyOf(newKf32, newKf32.length) : null;
            if (database != null) {
                database.regenerateKdfSalt();
                database.markMasterKeyChangedNow();
            }
        }
    }

    public static void lock() {
        synchronized (STATE_LOCK) {
            clearSecretsLocked();
            database = null;
            sourceUri = null;
            managedFile = null;
            vaultLabel = "";
            readOnly = false;
            lastFileSha256 = null;
            lastVerifiedElapsedMs = 0L;
        }
        KeyboardEntryHolder.clear();
    }

    private static void clearSecretsLocked() {
        Bytes.wipe(passwordUtf8);
        Bytes.wipe(keyfile32);
        passwordUtf8 = null;
        keyfile32 = null;
    }

    public static void saveActive(final Context ctx) throws Exception {
        synchronized (IO_LOCK) {
            final KdbxDatabase db;
            final Uri uri;
            final File managed;
            final byte[] pw;
            final byte[] kf;
            final boolean ro;
            synchronized (STATE_LOCK) {
                db = database;
                uri = sourceUri;
                managed = managedFile;
                ro = readOnly;
                pw = passwordUtf8 != null ? Arrays.copyOf(passwordUtf8, passwordUtf8.length) : null;
                kf = keyfile32 != null ? Arrays.copyOf(keyfile32, keyfile32.length) : null;
            }
            if (db == null) throw new IllegalStateException("Vault is locked");
            if (ro) throw new IllegalStateException("Vault is open in read-only mode");

            savingNow = true;
            final byte[] encoded;
            try {
                encoded = KdbxCodec.write(db, pw, kf);
            } finally {
                // Keep pw/kf only for optional post-save cloud sync below
            }
            try {
                if (managed != null) {
                    CloudSyncManager mgr = CloudSyncManager.getInstance(ctx);
                    SyncModels.VaultSyncConfig cfg = mgr.findConfigForFile(managed);
                    AtomicVaultStorage.SnapshotRingBuffer ring = cfg != null ? mgr.snapshotsFor(cfg.vaultId) : null;
                    AtomicVaultStorage.writeBytesAtomically(managed, encoded, ring, "pre-save", true);
                    db.dirty = false;
                    synchronized (STATE_LOCK) {
                        lastFileSha256 = Bytes.sha256(encoded);
                    }
                    if (cfg != null && cfg.autoSyncEnabled) {
                        final String vid = cfg.vaultId;
                        final byte[] pwCopy = pw != null ? Arrays.copyOf(pw, pw.length) : null;
                        final byte[] kfCopy = kf != null ? Arrays.copyOf(kf, kf.length) : null;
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
                } else if (uri != null) {
                    writeToUri(ctx, uri, encoded);
                    db.dirty = false;
                    synchronized (STATE_LOCK) {
                        lastFileSha256 = Bytes.sha256(encoded);
                    }
                }
            } finally {
                Bytes.wipe(encoded);
                Bytes.wipe(pw);
                Bytes.wipe(kf);
                savingNow = false;
            }
        }
    }

    public static void saveCopyToUri(Context ctx, Uri targetUri) throws Exception {
        synchronized (IO_LOCK) {
            KdbxDatabase db;
            byte[] pw;
            byte[] kf;
            synchronized (STATE_LOCK) {
                db = database;
                pw = passwordUtf8 != null ? Arrays.copyOf(passwordUtf8, passwordUtf8.length) : null;
                kf = keyfile32 != null ? Arrays.copyOf(keyfile32, keyfile32.length) : null;
            }
            if (db == null) throw new IllegalStateException("Vault is locked");
            byte[] encoded = KdbxCodec.write(db, pw, kf);
            Bytes.wipe(pw);
            Bytes.wipe(kf);
            try {
                writeToUri(ctx, targetUri, encoded);
            } finally {
                Bytes.wipe(encoded);
            }
        }
    }

    public static void saveAs(Context ctx, Uri targetUri, String newLabel) throws Exception {
        synchronized (IO_LOCK) {
            KdbxDatabase db;
            byte[] pw;
            byte[] kf;
            synchronized (STATE_LOCK) {
                db = database;
                pw = passwordUtf8 != null ? Arrays.copyOf(passwordUtf8, passwordUtf8.length) : null;
                kf = keyfile32 != null ? Arrays.copyOf(keyfile32, keyfile32.length) : null;
            }
            if (db == null) throw new IllegalStateException("Vault is locked");
            byte[] encoded = KdbxCodec.write(db, pw, kf);
            Bytes.wipe(pw);
            Bytes.wipe(kf);
            try {
                writeToUri(ctx, targetUri, encoded);
                synchronized (STATE_LOCK) {
                    sourceUri = targetUri;
                    managedFile = ("file".equals(targetUri.getScheme()) && targetUri.getPath() != null)
                            ? new File(targetUri.getPath()) : null;
                    if (newLabel != null && !newLabel.isEmpty()) vaultLabel = newLabel;
                    readOnly = false;
                    lastFileSha256 = Bytes.sha256(encoded);
                    db.dirty = false;
                }
            } finally {
                Bytes.wipe(encoded);
            }
        }
    }

    public static void reloadActive(Context ctx) throws Exception {
        synchronized (IO_LOCK) {
            Uri uri;
            File managed;
            byte[] pw;
            byte[] kf;
            synchronized (STATE_LOCK) {
                uri = sourceUri;
                managed = managedFile;
                pw = passwordCopy();
                kf = keyfileCopy();
            }
            if (uri == null && managed == null) throw new IllegalStateException("No active vault");
            byte[] raw = managed != null ? readFile(managed) : readUri(ctx, uri);
            try {
                KdbxDatabase reloaded = KdbxCodec.read(raw, pw, kf);
                synchronized (STATE_LOCK) {
                    database = reloaded;
                    lastFileSha256 = Bytes.sha256(raw);
                    touch();
                }
            } finally {
                Bytes.wipe(raw);
                Bytes.wipe(pw);
                Bytes.wipe(kf);
            }
        }
    }

    public static boolean hasExternalModification(Context ctx) {
        try {
            Uri uri;
            File managed;
            byte[] prev;
            synchronized (STATE_LOCK) {
                uri = sourceUri;
                managed = managedFile;
                prev = lastFileSha256;
            }
            if (prev == null) return false;
            byte[] raw = managed != null ? readFile(managed) : (uri != null ? readUri(ctx, uri) : null);
            if (raw == null) return false;
            byte[] cur = Bytes.sha256(raw);
            Bytes.wipe(raw);
            return !Arrays.equals(prev, cur);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static byte[] readUri(Context ctx, Uri uri) throws Exception {
        InputStream in;
        if ("file".equals(uri.getScheme()) && uri.getPath() != null) {
            in = new FileInputStream(new File(uri.getPath()));
        } else {
            in = ctx.getContentResolver().openInputStream(uri);
        }
        if (in == null) throw new IllegalStateException("Cannot open vault stream");
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int r;
            while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    private static byte[] readFile(File f) throws Exception {
        FileInputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int r;
            while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    private static void writeToUri(Context ctx, Uri uri, byte[] data) throws Exception {
        if ("file".equals(uri.getScheme()) && uri.getPath() != null) {
            AtomicVaultStorage.writeBytesAtomically(new File(uri.getPath()), data, null, null, true);
        } else {
            OutputStream os = ctx.getContentResolver().openOutputStream(uri, "wt");
            if (os == null) throw new IllegalStateException("Cannot open vault for writing");
            try {
                os.write(data);
                os.flush();
            } finally {
                os.close();
            }
        }
    }
}
