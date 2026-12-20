/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 */
package com.lytso.vault.cloudsync;

import com.lytso.vault.crypto.Bytes;

import java.io.File;
import java.io.FileInputStream;
import java.security.MessageDigest;
import java.util.Locale;

public final class SyncModels {
    private SyncModels() {}

    public enum ProviderType { S3_COMPATIBLE, WEBDAV, GOOGLE_DRIVE }

    public enum S3Preset {
        CLOUDFLARE_R2("Cloudflare R2", "auto", true),
        AWS_S3("AWS S3", "us-east-1", false),
        MINIO("MinIO", "us-east-1", true),
        CUSTOM("Custom S3", "us-east-1", true);

        public final String displayName;
        public final String defaultRegion;
        public final boolean defaultForcePathStyle;

        S3Preset(String displayName, String defaultRegion, boolean defaultForcePathStyle) {
            this.displayName = displayName;
            this.defaultRegion = defaultRegion;
            this.defaultForcePathStyle = defaultForcePathStyle;
        }
    }

    public enum SyncState {
        IDLE, SYNCING, SYNCED, MERGED, CONFLICT_SAVED, REMOTE_MISSING, ERROR
    }

    public enum VersioningStatus { ENABLED, DISABLED_OR_SUSPENDED, UNKNOWN }

    public static final class VaultSyncConfig {
        public String vaultId;
        public String displayName = "Primary";
        public String localFileName = "vault.kdbx";
        public ProviderType provider = ProviderType.S3_COMPATIBLE;
        public String remotePath = "vault.kdbx";
        public S3Preset s3Preset = S3Preset.CLOUDFLARE_R2;
        public String s3Endpoint = "";
        public String s3Region = "auto";
        public String s3Bucket = "";
        public boolean s3ForcePathStyle = true;
        public String webdavBaseUrl = "";
        public boolean allowInsecureHttp = false;
        public String driveClientId = "";
        public String driveFolderId = "root";
        public String driveFileId = "";
        public boolean autoSyncEnabled = true;
        public boolean autoPullOnOpen = true;
        public SyncState syncState = SyncState.IDLE;
        public String lastEtag;
        public String lastSha256;
        public long lastSyncedAt = 0L;
        public String lastError;
        public int lastMergeAttempts = 0;

        public VaultSyncConfig copy() {
            VaultSyncConfig c = new VaultSyncConfig();
            c.vaultId = vaultId;
            c.displayName = displayName;
            c.localFileName = localFileName;
            c.provider = provider;
            c.remotePath = remotePath;
            c.s3Preset = s3Preset;
            c.s3Endpoint = s3Endpoint;
            c.s3Region = s3Region;
            c.s3Bucket = s3Bucket;
            c.s3ForcePathStyle = s3ForcePathStyle;
            c.webdavBaseUrl = webdavBaseUrl;
            c.allowInsecureHttp = allowInsecureHttp;
            c.driveClientId = driveClientId;
            c.driveFolderId = driveFolderId;
            c.driveFileId = driveFileId;
            c.autoSyncEnabled = autoSyncEnabled;
            c.autoPullOnOpen = autoPullOnOpen;
            c.syncState = syncState;
            c.lastEtag = lastEtag;
            c.lastSha256 = lastSha256;
            c.lastSyncedAt = lastSyncedAt;
            c.lastError = lastError;
            c.lastMergeAttempts = lastMergeAttempts;
            return c;
        }
    }

    public static final class CloudObjectMeta {
        public final String etag;
        public final Long size;
        public final boolean trashed;
        public final boolean etagWeak;
        public CloudObjectMeta(String etag, Long size, boolean trashed) {
            this(etag, size, trashed, false);
        }
        public CloudObjectMeta(String etag, Long size, boolean trashed, boolean etagWeak) {
            this.etag = etag;
            this.size = size;
            this.trashed = trashed;
            this.etagWeak = etagWeak;
        }
    }

    public static final class UploadResult {
        public enum Kind { SUCCESS, CONFLICT, NOT_FOUND, ERROR }
        public final Kind kind;
        public final String etag;
        public final String message;
        public final boolean etagWeak;
        private UploadResult(Kind kind, String etag, String message, boolean etagWeak) {
            this.kind = kind;
            this.etag = etag;
            this.message = message;
            this.etagWeak = etagWeak;
        }
        public static UploadResult success(String etag) { return new UploadResult(Kind.SUCCESS, etag, null, false); }
        public static UploadResult success(String etag, boolean etagWeak) { return new UploadResult(Kind.SUCCESS, etag, null, etagWeak); }
        public static UploadResult conflict(String etag, String msg) { return new UploadResult(Kind.CONFLICT, etag, msg, false); }
        public static UploadResult conflict(String etag, String msg, boolean etagWeak) { return new UploadResult(Kind.CONFLICT, etag, msg, etagWeak); }
        public static UploadResult notFound(String msg) { return new UploadResult(Kind.NOT_FOUND, null, msg, false); }
        public static UploadResult error(String msg) { return new UploadResult(Kind.ERROR, null, msg, false); }
    }

    public static final class DownloadResult {
        public enum Kind { SUCCESS, NOT_FOUND, ERROR }
        public final Kind kind;
        public final File file;
        public final String etag;
        public final String sha256;
        public final String message;
        public final boolean etagWeak;
        private DownloadResult(Kind kind, File file, String etag, String sha256, String message, boolean etagWeak) {
            this.kind = kind;
            this.file = file;
            this.etag = etag;
            this.sha256 = sha256;
            this.message = message;
            this.etagWeak = etagWeak;
        }
        public static DownloadResult success(File file, String etag, String sha256) {
            return new DownloadResult(Kind.SUCCESS, file, etag, sha256, null, false);
        }
        public static DownloadResult success(File file, String etag, String sha256, boolean etagWeak) {
            return new DownloadResult(Kind.SUCCESS, file, etag, sha256, null, etagWeak);
        }
        public static DownloadResult notFound(String msg) { return new DownloadResult(Kind.NOT_FOUND, null, null, null, msg, false); }
        public static DownloadResult error(String msg) { return new DownloadResult(Kind.ERROR, null, null, null, msg, false); }
    }

    public static final class SnapshotMeta {
        public final int index;
        public final long timestampMs;
        public final long sizeBytes;
        public final String sha256;
        public final String reason;
        public final String fileName;
        public SnapshotMeta(int index, long timestampMs, long sizeBytes, String sha256, String reason, String fileName) {
            this.index = index;
            this.timestampMs = timestampMs;
            this.sizeBytes = sizeBytes;
            this.sha256 = sha256;
            this.reason = reason;
            this.fileName = fileName;
        }
    }

    public static final class SyncOutcome {
        public enum Kind { UP_TO_DATE, UPLOADED, DOWNLOADED, MERGED, CONFLICT_SAVED, REMOTE_MISSING, ERROR }
        public final Kind kind;
        public final String etag;
        public final File conflictFile;
        public final int attempts;
        public final String message;
        private SyncOutcome(Kind kind, String etag, File conflictFile, int attempts, String message) {
            this.kind = kind;
            this.etag = etag;
            this.conflictFile = conflictFile;
            this.attempts = attempts;
            this.message = message;
        }
        public static SyncOutcome upToDate() { return new SyncOutcome(Kind.UP_TO_DATE, null, null, 0, null); }
        public static SyncOutcome uploaded(String etag) { return new SyncOutcome(Kind.UPLOADED, etag, null, 0, null); }
        public static SyncOutcome downloaded(String etag) { return new SyncOutcome(Kind.DOWNLOADED, etag, null, 0, null); }
        public static SyncOutcome merged(int attempts, String etag) { return new SyncOutcome(Kind.MERGED, etag, null, attempts, null); }
        public static SyncOutcome conflict(File f, int attempts, String msg) { return new SyncOutcome(Kind.CONFLICT_SAVED, null, f, attempts, msg); }
        public static SyncOutcome remoteMissing(String msg) { return new SyncOutcome(Kind.REMOTE_MISSING, null, null, 0, msg); }
        public static SyncOutcome error(String msg) { return new SyncOutcome(Kind.ERROR, null, null, 0, msg); }
    }

    public static boolean isWeakEtag(String raw) {
        if (raw == null) return false;
        return raw.trim().regionMatches(true, 0, "W/", 0, 2);
    }

    public static String normalizeEtag(String raw) {
        if (raw == null) return null;
        String v = raw.trim();
        if (v.isEmpty()) return null;
        if (v.toUpperCase(Locale.US).startsWith("W/")) v = v.substring(2).trim();
        while (v.startsWith("\"")) v = v.substring(1);
        while (v.endsWith("\"")) v = v.substring(0, v.length() - 1);
        return v.isEmpty() ? null : v;
    }

    /**
     * Formats a strong quoted {@code If-Match} validator. Note per RFC 9110 §13.1.1:
     * some proxies wrap strong ETags with {@code W/} while strict WebDAV/S3 servers reject
     * strong-comparison {@code If-Match} against genuinely weak validators (returning HTTP 412,
     * which safely triggers {@code CloudSyncEngine}'s conflict-copy lock instead of blind overwrite).
     */
    public static String formatIfMatch(String etag) {
        String clean = normalizeEtag(etag);
        return "\"" + (clean != null ? clean : etag.trim()) + "\"";
    }

    public static String sha256File(File file) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        FileInputStream in = new FileInputStream(file);
        try {
            byte[] buf = new byte[16384];
            int r;
            while ((r = in.read(buf)) > 0) md.update(buf, 0, r);
        } finally {
            in.close();
        }
        return Bytes.toHex(md.digest());
    }

    public static boolean isLikelyKeePassFile(File file) {
        if (file == null || !file.exists() || !file.isFile() || file.length() < 12L) return false;
        FileInputStream in = null;
        try {
            in = new FileInputStream(file);
            byte[] h = new byte[4];
            int tot = 0;
            while (tot < 4) {
                int r = in.read(h, tot, 4 - tot);
                if (r <= 0) return false;
                tot += r;
            }
            return (h[0] & 0xFF) == 0x03 && (h[1] & 0xFF) == 0xD9
                    && (h[2] & 0xFF) == 0xA2 && (h[3] & 0xFF) == 0x9A;
        } catch (Exception e) {
            return false;
        } finally {
            if (in != null) try { in.close(); } catch (Exception ignored) {}
        }
    }
}
