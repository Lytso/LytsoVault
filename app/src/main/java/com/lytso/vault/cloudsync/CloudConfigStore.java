/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 */
package com.lytso.vault.cloudsync;

import java.io.File;
import java.io.FileInputStream;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

public final class CloudConfigStore implements CloudSyncEngine.ConfigPersistence {
    private final File file;

    public CloudConfigStore(File file) {
        this.file = file;
    }

    public synchronized List<SyncModels.VaultSyncConfig> loadAll() {
        List<SyncModels.VaultSyncConfig> out = new ArrayList<SyncModels.VaultSyncConfig>();
        if (!file.exists()) return out;
        try {
            byte[] b = readAll(file);
            JSONArray arr = new JSONArray(new String(b, "UTF-8"));
            for (int i = 0; i < arr.length(); i++) {
                out.add(fromJson(arr.getJSONObject(i)));
            }
        } catch (Exception ignored) {}
        return out;
    }

    public synchronized SyncModels.VaultSyncConfig getById(String vaultId) {
        for (SyncModels.VaultSyncConfig c : loadAll()) {
            if (vaultId != null && vaultId.equals(c.vaultId)) return c;
        }
        return null;
    }

    @Override
    public synchronized void updateConfig(SyncModels.VaultSyncConfig config) {
        List<SyncModels.VaultSyncConfig> all = loadAll();
        boolean replaced = false;
        for (int i = 0; i < all.size(); i++) {
            if (config.vaultId.equals(all.get(i).vaultId)) {
                all.set(i, config.copy());
                replaced = true;
                break;
            }
        }
        if (!replaced) all.add(config.copy());
        saveAll(all);
    }

    private void saveAll(List<SyncModels.VaultSyncConfig> all) {
        try {
            JSONArray arr = new JSONArray();
            for (SyncModels.VaultSyncConfig c : all) arr.put(toJson(c));
            AtomicVaultStorage.writeBytesAtomically(file, arr.toString().getBytes("UTF-8"), null, null, false);
        } catch (Exception ignored) {}
    }

    private static JSONObject toJson(SyncModels.VaultSyncConfig c) throws Exception {
        JSONObject o = new JSONObject();
        o.put("vaultId", c.vaultId);
        o.put("displayName", c.displayName);
        o.put("localFileName", c.localFileName);
        o.put("provider", c.provider.name());
        o.put("remotePath", c.remotePath);
        o.put("s3Preset", c.s3Preset.name());
        o.put("s3Endpoint", c.s3Endpoint);
        o.put("s3Region", c.s3Region);
        o.put("s3Bucket", c.s3Bucket);
        o.put("s3ForcePathStyle", c.s3ForcePathStyle);
        o.put("webdavBaseUrl", c.webdavBaseUrl);
        o.put("allowInsecureHttp", c.allowInsecureHttp);
        o.put("driveClientId", c.driveClientId);
        o.put("driveFolderId", c.driveFolderId);
        o.put("driveFileId", c.driveFileId);
        o.put("autoSyncEnabled", c.autoSyncEnabled);
        o.put("autoPullOnOpen", c.autoPullOnOpen);
        o.put("syncState", c.syncState.name());
        if (c.lastEtag != null) o.put("lastEtag", c.lastEtag);
        if (c.lastSha256 != null) o.put("lastSha256", c.lastSha256);
        o.put("lastSyncedAt", c.lastSyncedAt);
        if (c.lastError != null) o.put("lastError", c.lastError);
        o.put("lastMergeAttempts", c.lastMergeAttempts);
        return o;
    }

    private static SyncModels.VaultSyncConfig fromJson(JSONObject o) {
        SyncModels.VaultSyncConfig c = new SyncModels.VaultSyncConfig();
        c.vaultId = o.optString("vaultId", "");
        c.displayName = o.optString("displayName", "Primary");
        c.localFileName = o.optString("localFileName", "vault.kdbx");
        try { c.provider = SyncModels.ProviderType.valueOf(o.optString("provider", "S3_COMPATIBLE")); } catch (Exception ignored) {}
        c.remotePath = o.optString("remotePath", "vault.kdbx");
        try { c.s3Preset = SyncModels.S3Preset.valueOf(o.optString("s3Preset", "CLOUDFLARE_R2")); } catch (Exception ignored) {}
        c.s3Endpoint = o.optString("s3Endpoint", "");
        c.s3Region = o.optString("s3Region", "auto");
        c.s3Bucket = o.optString("s3Bucket", "");
        c.s3ForcePathStyle = o.optBoolean("s3ForcePathStyle", true);
        c.webdavBaseUrl = o.optString("webdavBaseUrl", "");
        c.allowInsecureHttp = o.optBoolean("allowInsecureHttp", false);
        c.driveClientId = o.optString("driveClientId", "");
        c.driveFolderId = o.optString("driveFolderId", "root");
        c.driveFileId = o.optString("driveFileId", "");
        c.autoSyncEnabled = o.optBoolean("autoSyncEnabled", true);
        c.autoPullOnOpen = o.optBoolean("autoPullOnOpen", true);
        try { c.syncState = SyncModels.SyncState.valueOf(o.optString("syncState", "IDLE")); } catch (Exception ignored) {}
        c.lastEtag = o.has("lastEtag") ? o.optString("lastEtag", null) : null;
        c.lastSha256 = o.has("lastSha256") ? o.optString("lastSha256", null) : null;
        c.lastSyncedAt = o.optLong("lastSyncedAt", 0L);
        c.lastError = o.has("lastError") ? o.optString("lastError", null) : null;
        c.lastMergeAttempts = o.optInt("lastMergeAttempts", 0);
        return c;
    }

    private static byte[] readAll(File f) throws Exception {
        FileInputStream in = new FileInputStream(f);
        try {
            byte[] out = new byte[(int) f.length()];
            int off = 0, r;
            while (off < out.length && (r = in.read(out, off, out.length - off)) > 0) off += r;
            return out;
        } finally {
            in.close();
        }
    }
}
