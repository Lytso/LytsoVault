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

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Atomically persists non-secret VaultSyncConfig metadata (ETag, SHA-256, provider endpoint,
 * paths, sync state) inside internal app storage.
 */
class CloudStorageConfigStore(private val configsFile: File) : SyncConfigPersistence {

    @Synchronized
    fun loadAll(): List<VaultSyncConfig> {
        if (!configsFile.exists()) return emptyList()
        return try {
            val arr = JSONArray(configsFile.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    add(fromJson(arr.getJSONObject(i)))
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    @Synchronized
    fun getById(vaultId: String): VaultSyncConfig? =
        loadAll().firstOrNull { it.vaultId == vaultId }

    @Synchronized
    override fun updateConfig(config: VaultSyncConfig) {
        val current = loadAll().toMutableList()
        val idx = current.indexOfFirst { it.vaultId == config.vaultId }
        if (idx >= 0) {
            current[idx] = config
        } else {
            current.add(config)
        }
        saveAll(current)
    }

    @Synchronized
    fun delete(vaultId: String) {
        saveAll(loadAll().filterNot { it.vaultId == vaultId })
    }

    private fun saveAll(configs: List<VaultSyncConfig>) {
        val arr = JSONArray()
        configs.forEach { arr.put(toJson(it)) }
        AtomicVaultStorage.writeBytesAtomically(
            targetFile = configsFile,
            bytes = arr.toString(2).toByteArray(Charsets.UTF_8),
            snapshotRingBuffer = null
        )
    }

    private fun toJson(c: VaultSyncConfig): JSONObject = JSONObject().apply {
        put("vaultId", c.vaultId)
        put("displayName", c.displayName)
        put("localFileName", c.localFileName)
        put("provider", c.provider.name)
        put("remotePath", c.remotePath)
        put("s3Preset", c.s3Preset.name)
        put("s3Endpoint", c.s3Endpoint)
        put("s3Region", c.s3Region)
        put("s3Bucket", c.s3Bucket)
        put("s3ForcePathStyle", c.s3ForcePathStyle)
        put("webdavBaseUrl", c.webdavBaseUrl)
        put("allowInsecureHttp", c.allowInsecureHttp)
        put("driveClientId", c.driveClientId)
        put("driveFolderId", c.driveFolderId)
        put("driveFileId", c.driveFileId)
        put("autoSyncEnabled", c.autoSyncEnabled)
        put("autoPullOnOpen", c.autoPullOnOpen)
        put("syncState", c.syncState.name)
        put("lastEtag", c.lastEtag ?: JSONObject.NULL)
        put("lastSha256", c.lastSha256 ?: JSONObject.NULL)
        put("lastSyncedAt", c.lastSyncedAt)
        put("lastError", c.lastError ?: JSONObject.NULL)
        put("lastMergeAttempts", c.lastMergeAttempts)
    }

    private fun fromJson(o: JSONObject): VaultSyncConfig = VaultSyncConfig(
        vaultId = o.getString("vaultId"),
        displayName = o.optString("displayName", "Vault"),
        localFileName = o.optString("localFileName", "vault.kdbx"),
        provider = runCatching { ProviderType.valueOf(o.getString("provider")) }
            .getOrDefault(ProviderType.S3_COMPATIBLE),
        remotePath = o.optString("remotePath", "vault.kdbx"),
        s3Preset = runCatching { S3Preset.valueOf(o.optString("s3Preset")) }
            .getOrDefault(S3Preset.CLOUDFLARE_R2),
        s3Endpoint = o.optString("s3Endpoint", ""),
        s3Region = o.optString("s3Region", "auto"),
        s3Bucket = o.optString("s3Bucket", ""),
        s3ForcePathStyle = o.optBoolean("s3ForcePathStyle", true),
        webdavBaseUrl = o.optString("webdavBaseUrl", ""),
        allowInsecureHttp = o.optBoolean("allowInsecureHttp", false),
        driveClientId = o.optString("driveClientId", ""),
        driveFolderId = o.optString("driveFolderId", "root"),
        driveFileId = o.optString("driveFileId", ""),
        autoSyncEnabled = o.optBoolean("autoSyncEnabled", true),
        autoPullOnOpen = o.optBoolean("autoPullOnOpen", true),
        syncState = runCatching { SyncState.valueOf(o.optString("syncState")) }
            .getOrDefault(SyncState.IDLE),
        lastEtag = o.optString("lastEtag").takeIf { !o.isNull("lastEtag") && it.isNotBlank() },
        lastSha256 = o.optString("lastSha256").takeIf { !o.isNull("lastSha256") && it.isNotBlank() },
        lastSyncedAt = o.optLong("lastSyncedAt", 0L),
        lastError = o.optString("lastError").takeIf { !o.isNull("lastError") && it.isNotBlank() },
        lastMergeAttempts = o.optInt("lastMergeAttempts", 0)
    )
}
