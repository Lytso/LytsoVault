/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * WebDAV provider (Nextcloud / OwnCloud / NAS) over native HttpsURLConnection.
 */
package com.lytso.vault.cloudsync;

import com.lytso.vault.crypto.Bytes;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;

public final class WebDavProvider implements CloudStorageProvider {
    private final SyncModels.VaultSyncConfig config;
    private final String username;
    private final String password;

    public WebDavProvider(SyncModels.VaultSyncConfig config, String username, String password) {
        this.config = config;
        this.username = username == null ? "" : username;
        this.password = password == null ? "" : password;
    }

    private URL buildUrl() throws Exception {
        String base = config.webdavBaseUrl.trim();
        while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        if (base.isEmpty()) throw new IllegalStateException("WebDAV URL not configured");
        if (!config.allowInsecureHttp && base.toLowerCase(Locale.US).startsWith("http://")) {
            throw new IllegalStateException("HTTPS required for WebDAV");
        }
        return new URL(base + AwsSigV4.encodePath(config.remotePath));
    }

    private HttpURLConnection open(String method) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) buildUrl().openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setUseCaches(false);
        // Avoid HTTP gzip/brotli proxies downgrading strong ETags on already-encrypted KDBX blobs.
        conn.setRequestProperty("Accept-Encoding", "identity");
        if (!username.isEmpty() || !password.isEmpty()) {
            String auth = Bytes.toBase64(Bytes.utf8(username + ":" + password));
            conn.setRequestProperty("Authorization", "Basic " + auth);
        }
        return conn;
    }

    @Override
    public SyncModels.CloudObjectMeta head() throws Exception {
        HttpURLConnection conn = open("HEAD");
        try {
            int code = conn.getResponseCode();
            if (code == 404) return null;
            if (code < 200 || code >= 300) throw new IllegalStateException("WebDAV HEAD HTTP " + code);
            String rawEtag = conn.getHeaderField("ETag");
            String etag = SyncModels.normalizeEtag(rawEtag);
            long len = conn.getContentLengthLong();
            return new SyncModels.CloudObjectMeta(etag, len >= 0 ? len : null, false, SyncModels.isWeakEtag(rawEtag));
        } finally {
            closeErrorStream(conn);
            conn.disconnect();
        }
    }

    @Override
    public SyncModels.DownloadResult downloadTo(File destination) {
        HttpURLConnection conn = null;
        try {
            conn = open("GET");
            int code = conn.getResponseCode();
            if (code == 404) return SyncModels.DownloadResult.notFound("HTTP 404");
            if (code < 200 || code >= 300) return SyncModels.DownloadResult.error("WebDAV GET HTTP " + code);
            String rawEtag = conn.getHeaderField("ETag");
            String etag = SyncModels.normalizeEtag(rawEtag);
            InputStream in = conn.getInputStream();
            FileOutputStream out = new FileOutputStream(destination);
            try {
                byte[] buf = new byte[16384];
                int r;
                while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
                out.flush();
                out.getFD().sync();
            } finally {
                out.close();
                in.close();
            }
            return SyncModels.DownloadResult.success(destination, etag, SyncModels.sha256File(destination),
                    SyncModels.isWeakEtag(rawEtag));
        } catch (Exception e) {
            return SyncModels.DownloadResult.error(e.getMessage() == null ? "WebDAV download failed" : e.getMessage());
        } finally {
            if (conn != null) { closeErrorStream(conn); conn.disconnect(); }
        }
    }

    @Override
    public SyncModels.UploadResult uploadAtomic(File sourceFile, String expectedEtag, boolean isInitialCreate) {
        HttpURLConnection conn = null;
        try {
            if (isInitialCreate) {
                conn = open("PUT");
                conn.setRequestProperty("If-None-Match", "*");
            } else if (expectedEtag != null && !expectedEtag.isEmpty()) {
                conn = open("PUT");
                conn.setRequestProperty("If-Match", SyncModels.formatIfMatch(expectedEtag));
            } else {
                return SyncModels.UploadResult.error("Refusing blind upload without ETag");
            }
            conn.setRequestProperty("Content-Type", "application/octet-stream");
            conn.setDoOutput(true);
            conn.setFixedLengthStreamingMode(sourceFile.length());
            FileInputStream in = new FileInputStream(sourceFile);
            OutputStream out = conn.getOutputStream();
            try {
                byte[] buf = new byte[16384];
                int r;
                while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
                out.flush();
            } finally {
                out.close();
                in.close();
            }
            int code = conn.getResponseCode();
            if (code == 412 || code == 409) {
                String rawEtag = conn.getHeaderField("ETag");
                return SyncModels.UploadResult.conflict(SyncModels.normalizeEtag(rawEtag), "HTTP " + code,
                        SyncModels.isWeakEtag(rawEtag));
            }
            if (code == 404) return SyncModels.UploadResult.notFound("HTTP 404");
            if (code < 200 || code >= 300) return SyncModels.UploadResult.error("WebDAV PUT HTTP " + code);
            String rawEtag = conn.getHeaderField("ETag");
            return SyncModels.UploadResult.success(SyncModels.normalizeEtag(rawEtag), SyncModels.isWeakEtag(rawEtag));
        } catch (Exception e) {
            return SyncModels.UploadResult.error(e.getMessage() == null ? "WebDAV upload failed" : e.getMessage());
        } finally {
            if (conn != null) { closeErrorStream(conn); conn.disconnect(); }
        }
    }

    @Override
    public SyncModels.VersioningStatus checkVersioning() {
        return SyncModels.VersioningStatus.UNKNOWN;
    }

    private static void closeErrorStream(HttpURLConnection conn) {
        try {
            InputStream err = conn.getErrorStream();
            if (err != null) {
                byte[] buf = new byte[512];
                while (err.read(buf) > 0) {}
                err.close();
            }
        } catch (Throwable ignored) {}
    }
}
