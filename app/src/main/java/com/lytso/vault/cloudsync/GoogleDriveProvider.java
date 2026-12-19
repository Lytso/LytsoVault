/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * Google Drive REST v3 (drive.file) over native HttpsURLConnection.
 * Tracks headRevisionId with honest pre-flight check (Drive v3 lacks atomic If-Match).
 */
package com.lytso.vault.cloudsync;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

public final class GoogleDriveProvider implements CloudStorageProvider {
    public interface TokenProvider { String getAccessToken() throws Exception; }
    public interface FileIdListener { void onFileCreated(String fileId); }
    public static final class FolderItem {
        public final String id;
        public final String name;
        public FolderItem(String id, String name) { this.id = id; this.name = name; }
    }

    private final SyncModels.VaultSyncConfig config;
    private final TokenProvider tokenProvider;
    private final FileIdListener fileIdListener;

    public GoogleDriveProvider(SyncModels.VaultSyncConfig config, TokenProvider tokenProvider, FileIdListener listener) {
        this.config = config;
        this.tokenProvider = tokenProvider;
        this.fileIdListener = listener;
    }

    private HttpURLConnection openAuth(String urlStr, String method) throws Exception {
        String token = tokenProvider.getAccessToken();
        if (token == null || token.isEmpty()) throw new IllegalStateException("Google Drive not connected");
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setRequestProperty("Authorization", "Bearer " + token);
        return conn;
    }

    @Override
    public SyncModels.CloudObjectMeta head() throws Exception {
        String fileId = config.driveFileId == null ? "" : config.driveFileId.trim();
        if (fileId.isEmpty()) return null;
        String url = "https://www.googleapis.com/drive/v3/files/" + fileId
                + "?fields=id,size,trashed,headRevisionId,md5Checksum";
        HttpURLConnection conn = openAuth(url, "GET");
        try {
            int code = conn.getResponseCode();
            if (code == 404) return null;
            if (code < 200 || code >= 300) throw new IllegalStateException("Drive meta HTTP " + code);
            JSONObject obj = new JSONObject(readUtf8(conn.getInputStream()));
            if (obj.optBoolean("trashed", false)) return null;
            String rev = obj.optString("headRevisionId", obj.optString("md5Checksum", ""));
            long size = obj.has("size") ? Long.parseLong(obj.optString("size", "0")) : -1L;
            return new SyncModels.CloudObjectMeta(rev.isEmpty() ? null : rev, size >= 0 ? size : null, false);
        } finally {
            conn.disconnect();
        }
    }

    @Override
    public SyncModels.DownloadResult downloadTo(File destination) {
        HttpURLConnection conn = null;
        try {
            SyncModels.CloudObjectMeta meta = head();
            if (meta == null) return SyncModels.DownloadResult.notFound("Drive file missing or trashed");
            conn = openAuth("https://www.googleapis.com/drive/v3/files/" + config.driveFileId.trim() + "?alt=media", "GET");
            int code = conn.getResponseCode();
            if (code == 404) return SyncModels.DownloadResult.notFound("HTTP 404");
            if (code < 200 || code >= 300) return SyncModels.DownloadResult.error("Drive GET HTTP " + code);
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
            return SyncModels.DownloadResult.success(destination, meta.etag, SyncModels.sha256File(destination));
        } catch (Exception e) {
            return SyncModels.DownloadResult.error(e.getMessage() == null ? "Drive download failed" : e.getMessage());
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    @Override
    public SyncModels.UploadResult uploadAtomic(File sourceFile, String expectedEtag, boolean isInitialCreate) {
        HttpURLConnection conn = null;
        try {
            byte[] fileBytes = readAll(sourceFile);
            String fileId = config.driveFileId == null ? "" : config.driveFileId.trim();

            if (isInitialCreate || fileId.isEmpty()) {
                String name = new File(config.remotePath).getName();
                if (name.isEmpty()) name = "vault.kdbx";
                String folder = config.driveFolderId == null || config.driveFolderId.trim().isEmpty()
                        ? "root" : config.driveFolderId.trim();
                JSONObject meta = new JSONObject();
                meta.put("name", name);
                JSONArray parents = new JSONArray();
                parents.put(folder);
                meta.put("parents", parents);

                String boundary = "lytsovault-" + System.nanoTime();
                conn = openAuth("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id,headRevisionId,md5Checksum", "POST");
                conn.setRequestProperty("Content-Type", "multipart/related; boundary=" + boundary);
                conn.setDoOutput(true);
                OutputStream os = conn.getOutputStream();
                os.write(("--" + boundary + "\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n"
                        + meta.toString() + "\r\n--" + boundary
                        + "\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes("UTF-8"));
                os.write(fileBytes);
                os.write(("\r\n--" + boundary + "--\r\n").getBytes("UTF-8"));
                os.flush();
                os.close();
                int code = conn.getResponseCode();
                if (code < 200 || code >= 300) return SyncModels.UploadResult.error("Drive create HTTP " + code);
                JSONObject obj = new JSONObject(readUtf8(conn.getInputStream()));
                String newId = obj.optString("id", "");
                if (!newId.isEmpty() && fileIdListener != null) fileIdListener.onFileCreated(newId);
                String rev = obj.optString("headRevisionId", obj.optString("md5Checksum", ""));
                return SyncModels.UploadResult.success(rev.isEmpty() ? null : rev);
            }

            // Pre-flight revision check before PATCH (Drive v3 lacks atomic If-Match)
            SyncModels.CloudObjectMeta current = head();
            if (current == null) return SyncModels.UploadResult.notFound("Drive file missing or trashed");
            if (expectedEtag != null && current.etag != null && !expectedEtag.equals(current.etag)) {
                return SyncModels.UploadResult.conflict(current.etag, "Drive headRevisionId changed");
            }

            conn = openAuth("https://www.googleapis.com/upload/drive/v3/files/" + fileId
                    + "?uploadType=media&fields=id,headRevisionId,md5Checksum", "PATCH");
            conn.setRequestProperty("Content-Type", "application/octet-stream");
            conn.setDoOutput(true);
            conn.setFixedLengthStreamingMode(fileBytes.length);
            OutputStream os = conn.getOutputStream();
            os.write(fileBytes);
            os.flush();
            os.close();
            int code = conn.getResponseCode();
            if (code == 404) return SyncModels.UploadResult.notFound("HTTP 404");
            if (code < 200 || code >= 300) return SyncModels.UploadResult.error("Drive PATCH HTTP " + code);
            JSONObject obj = new JSONObject(readUtf8(conn.getInputStream()));
            String rev = obj.optString("headRevisionId", obj.optString("md5Checksum", ""));
            return SyncModels.UploadResult.success(rev.isEmpty() ? null : rev);
        } catch (Exception e) {
            return SyncModels.UploadResult.error(e.getMessage() == null ? "Drive upload failed" : e.getMessage());
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    public List<FolderItem> listVisibleFolders() throws Exception {
        String q = URLEncoder.encode("mimeType='application/vnd.google-apps.folder' and trashed=false", "UTF-8");
        HttpURLConnection conn = openAuth("https://www.googleapis.com/drive/v3/files?q=" + q + "&fields=files(id,name)&pageSize=50", "GET");
        try {
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) throw new IllegalStateException("Drive folders HTTP " + code);
            JSONObject obj = new JSONObject(readUtf8(conn.getInputStream()));
            JSONArray files = obj.optJSONArray("files");
            List<FolderItem> out = new ArrayList<FolderItem>();
            out.add(new FolderItem("root", "My Drive (root)"));
            if (files != null) {
                for (int i = 0; i < files.length(); i++) {
                    JSONObject f = files.getJSONObject(i);
                    out.add(new FolderItem(f.getString("id"), f.getString("name")));
                }
            }
            return out;
        } finally {
            conn.disconnect();
        }
    }

    @Override
    public SyncModels.VersioningStatus checkVersioning() {
        return SyncModels.VersioningStatus.UNKNOWN;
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

    private static String readUtf8(InputStream in) throws Exception {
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
