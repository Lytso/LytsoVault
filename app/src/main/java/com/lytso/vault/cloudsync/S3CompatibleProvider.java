/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * S3 / Cloudflare R2 / MinIO provider over native HttpsURLConnection (0 KB external deps).
 */
package com.lytso.vault.cloudsync;

import com.lytso.vault.crypto.Bytes;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

public final class S3CompatibleProvider implements CloudStorageProvider {
    private static final String EMPTY_SHA256 = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";

    private final SyncModels.VaultSyncConfig config;
    private final String accessKey;
    private final String secretKey;

    public S3CompatibleProvider(SyncModels.VaultSyncConfig config, String accessKey, String secretKey) {
        this.config = config;
        this.accessKey = accessKey == null ? "" : accessKey.trim();
        this.secretKey = secretKey == null ? "" : secretKey.trim();
    }

    private URL buildUrl(String key, String query) throws Exception {
        String endpoint = config.s3Endpoint.trim();
        while (endpoint.endsWith("/")) endpoint = endpoint.substring(0, endpoint.length() - 1);
        if (!config.allowInsecureHttp && endpoint.toLowerCase(Locale.US).startsWith("http://")) {
            throw new IllegalStateException("HTTPS required for S3 endpoint");
        }
        URL base = new URL(endpoint);
        String bucket = config.s3Bucket.trim();
        String host;
        String path;
        if (config.s3ForcePathStyle || bucket.isEmpty()) {
            host = base.getAuthority();
            path = AwsSigV4.encodePath(bucket + (key == null || key.isEmpty() ? "" : "/" + key));
        } else {
            host = bucket + "." + base.getAuthority();
            path = AwsSigV4.encodePath(key == null ? "" : key);
        }
        String q = (query == null || query.isEmpty()) ? "" : "?" + query;
        return new URL(base.getProtocol() + "://" + host + path + q);
    }

    private HttpURLConnection openSigned(String method, String key, String query,
                                         String payloadSha, Map<String, String> extraHeaders) throws Exception {
        if (accessKey.isEmpty() || secretKey.isEmpty() || config.s3Endpoint.trim().isEmpty() || config.s3Bucket.trim().isEmpty()) {
            throw new IllegalStateException("Incomplete S3 configuration");
        }
        URL url = buildUrl(key, query);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setUseCaches(false);

        long now = System.currentTimeMillis();
        String amzDate = AwsSigV4.amzDate(now);
        String dateStamp = AwsSigV4.dateStamp(now);
        String region = config.s3Region.trim().isEmpty() ? config.s3Preset.defaultRegion : config.s3Region.trim();

        LinkedHashMap<String, String> signed = new LinkedHashMap<String, String>();
        signed.put("host", url.getAuthority());
        signed.put("x-amz-content-sha256", payloadSha);
        signed.put("x-amz-date", amzDate);
        if (extraHeaders != null) {
            for (Map.Entry<String, String> e : extraHeaders.entrySet()) {
                signed.put(e.getKey().toLowerCase(Locale.US), e.getValue());
                conn.setRequestProperty(e.getKey(), e.getValue());
            }
        }
        String auth = AwsSigV4.authorizationHeader(
                method, url.getPath(), query == null ? "" : query,
                signed, payloadSha, accessKey, secretKey, region, "s3", amzDate, dateStamp
        );
        conn.setRequestProperty("x-amz-content-sha256", payloadSha);
        conn.setRequestProperty("x-amz-date", amzDate);
        conn.setRequestProperty("Authorization", auth);
        return conn;
    }

    @Override
    public SyncModels.CloudObjectMeta head() throws Exception {
        HttpURLConnection conn = openSigned("HEAD", config.remotePath, "", EMPTY_SHA256, null);
        try {
            int code = conn.getResponseCode();
            if (code == 404) return null;
            if (code < 200 || code >= 300) throw new IllegalStateException("S3 HEAD HTTP " + code);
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
            conn = openSigned("GET", config.remotePath, "", EMPTY_SHA256, null);
            int code = conn.getResponseCode();
            if (code == 404) return SyncModels.DownloadResult.notFound("HTTP 404");
            if (code < 200 || code >= 300) return SyncModels.DownloadResult.error("S3 GET HTTP " + code);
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
            return SyncModels.DownloadResult.error(e.getMessage() == null ? "S3 download failed" : e.getMessage());
        } finally {
            if (conn != null) { closeErrorStream(conn); conn.disconnect(); }
        }
    }

    @Override
    public SyncModels.UploadResult uploadAtomic(File sourceFile, String expectedEtag, boolean isInitialCreate) {
        HttpURLConnection conn = null;
        try {
            byte[] data = readAll(sourceFile);
            String sha = Bytes.toHex(Bytes.sha256(data));
            LinkedHashMap<String, String> extra = new LinkedHashMap<String, String>();
            extra.put("content-type", "application/octet-stream");
            if (isInitialCreate) {
                extra.put("if-none-match", "*");
            } else if (expectedEtag != null && !expectedEtag.isEmpty()) {
                extra.put("if-match", SyncModels.formatIfMatch(expectedEtag));
            } else {
                return SyncModels.UploadResult.error("Refusing blind upload without ETag");
            }
            conn = openSigned("PUT", config.remotePath, "", sha, extra);
            conn.setDoOutput(true);
            conn.setFixedLengthStreamingMode(data.length);
            OutputStream os = conn.getOutputStream();
            os.write(data);
            os.flush();
            os.close();
            int code = conn.getResponseCode();
            if (code == 412 || code == 409) {
                String rawEtag = conn.getHeaderField("ETag");
                return SyncModels.UploadResult.conflict(SyncModels.normalizeEtag(rawEtag), "HTTP " + code,
                        SyncModels.isWeakEtag(rawEtag));
            }
            if (code == 404) return SyncModels.UploadResult.notFound("HTTP 404");
            if (code < 200 || code >= 300) return SyncModels.UploadResult.error("S3 PUT HTTP " + code);
            String rawEtag = conn.getHeaderField("ETag");
            return SyncModels.UploadResult.success(SyncModels.normalizeEtag(rawEtag), SyncModels.isWeakEtag(rawEtag));
        } catch (Exception e) {
            return SyncModels.UploadResult.error(e.getMessage() == null ? "S3 upload failed" : e.getMessage());
        } finally {
            if (conn != null) { closeErrorStream(conn); conn.disconnect(); }
        }
    }

    @Override
    public SyncModels.VersioningStatus checkVersioning() {
        HttpURLConnection conn = null;
        try {
            conn = openSigned("GET", "", "versioning=", EMPTY_SHA256, null);
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) return SyncModels.VersioningStatus.UNKNOWN;
            String body = readStream(conn.getInputStream());
            if (body.contains("<Status>Enabled</Status>")) return SyncModels.VersioningStatus.ENABLED;
            return SyncModels.VersioningStatus.DISABLED_OR_SUSPENDED;
        } catch (Exception e) {
            return SyncModels.VersioningStatus.UNKNOWN;
        } finally {
            if (conn != null) { closeErrorStream(conn); conn.disconnect(); }
        }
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

    private static byte[] readAll(File f) throws Exception {
        FileInputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream((int) f.length());
            byte[] buf = new byte[16384];
            int r;
            while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    private static String readStream(InputStream in) throws Exception {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int r;
            while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
            return out.toString("UTF-8");
        } finally {
            in.close();
        }
    }
}
