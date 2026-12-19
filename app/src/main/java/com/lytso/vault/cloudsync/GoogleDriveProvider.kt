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

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * Google Drive REST v3 provider using the minimal visible `drive.file` scope.
 * Vaults live in a user-chosen visible folder so desktop KeePassXC opens the same .kdbx.
 *
 * Note on concurrency: Google Drive REST v3 does not enforce atomic server-side If-Match
 * on files.update. This provider tracks headRevisionId and performs a strict pre-flight
 * metadata check immediately before PATCH (and attaches If-Match as defense-in-depth).
 */
class GoogleDriveProvider(
    private val config: VaultSyncConfig,
    private val accessTokenProvider: suspend () -> String,
    private val onFileCreated: (String) -> Unit = {},
    private val client: OkHttpClient = CloudHttpClient.shared
) : CloudStorageProvider {

    private val octetStream = "application/octet-stream".toMediaType()
    private val jsonMedia = "application/json; charset=UTF-8".toMediaType()

    private suspend fun authHeader(): String = "Bearer ${accessTokenProvider()}"

    override suspend fun head(): Result<CloudObjectMeta?> = withContext(Dispatchers.IO) {
        runCatching {
            val fileId = config.driveFileId.trim()
            if (fileId.isEmpty()) return@runCatching null
            val url = "https://www.googleapis.com/drive/v3/files/$fileId".toHttpUrl().newBuilder()
                .addQueryParameter("fields", "id,name,headRevisionId,md5Checksum,size,trashed")
                .build()
            val req = Request.Builder()
                .url(url)
                .get()
                .header("Authorization", authHeader())
                .build()
            client.newCall(req).execute().use { resp ->
                when (resp.code) {
                    200 -> {
                        val json = JSONObject(resp.body?.string().orEmpty())
                        if (json.optBoolean("trashed", false)) {
                            return@use null
                        }
                        val rev = json.optString("headRevisionId").ifBlank {
                            json.optString("md5Checksum").ifBlank { null }
                        }
                        CloudObjectMeta(
                            etag = rev,
                            size = json.optString("size").toLongOrNull(),
                            trashed = false
                        )
                    }
                    404 -> null
                    else -> throw IOException("Google Drive metadata failed with HTTP ${resp.code}")
                }
            }
        }
    }

    override suspend fun downloadTo(destFile: File): DownloadResult = withContext(Dispatchers.IO) {
        try {
            val meta = head().getOrElse {
                return@withContext DownloadResult.Error(it.message ?: "Drive HEAD error", it)
            } ?: return@withContext DownloadResult.NotFound("Drive file missing or trashed")

            val fileId = config.driveFileId.trim()
            val url = "https://www.googleapis.com/drive/v3/files/$fileId".toHttpUrl().newBuilder()
                .addQueryParameter("alt", "media")
                .build()
            val req = Request.Builder()
                .url(url)
                .get()
                .header("Authorization", authHeader())
                .build()
            client.newCall(req).execute().use { resp ->
                when (resp.code) {
                    200 -> {
                        val body = resp.body ?: return@withContext DownloadResult.Error("Empty Drive response body")
                        val sha = AtomicVaultStorage.writeAtomically(
                            targetFile = destFile,
                            input = body.byteStream(),
                            snapshotRingBuffer = null,
                            requireKeePassHeader = false
                        )
                        DownloadResult.Success(destFile, meta.etag, sha)
                    }
                    404 -> DownloadResult.NotFound("Drive file not found (HTTP 404)")
                    else -> DownloadResult.Error("Drive download failed with HTTP ${resp.code}")
                }
            }
        } catch (e: Exception) {
            DownloadResult.Error(e.message ?: "Drive download error", e)
        }
    }

    override suspend fun uploadAtomic(
        sourceFile: File,
        ifMatchEtag: String?,
        isInitialCreate: Boolean
    ): UploadResult = withContext(Dispatchers.IO) {
        try {
            val fileId = config.driveFileId.trim()
            if (isInitialCreate || fileId.isEmpty()) {
                return@withContext createFile(sourceFile)
            }

            // Strict pre-flight headRevisionId check before PATCH
            val remote = head().getOrElse {
                return@withContext UploadResult.Error(it.message ?: "Drive pre-flight check failed", it)
            } ?: return@withContext UploadResult.NotFound("Drive file was deleted or trashed")

            if (!ifMatchEtag.isNullOrBlank() && remote.etag != null && remote.etag != ifMatchEtag) {
                return@withContext UploadResult.Conflict(
                    remoteEtag = remote.etag,
                    message = "Google Drive headRevisionId changed remotely"
                )
            }

            val url = "https://www.googleapis.com/upload/drive/v3/files/$fileId".toHttpUrl().newBuilder()
                .addQueryParameter("uploadType", "media")
                .addQueryParameter("fields", "id,headRevisionId,md5Checksum")
                .build()
            val reqBuilder = Request.Builder()
                .url(url)
                .patch(sourceFile.asRequestBody(octetStream))
                .header("Authorization", authHeader())
                .header("Content-Type", "application/octet-stream")
            if (!remote.etag.isNullOrBlank()) {
                reqBuilder.header("If-Match", SyncHashing.formatIfMatchHeader(remote.etag))
            }
            client.newCall(reqBuilder.build()).execute().use { resp ->
                when (resp.code) {
                    200 -> {
                        val json = JSONObject(resp.body?.string().orEmpty())
                        val newRev = json.optString("headRevisionId").ifBlank {
                            json.optString("md5Checksum").ifBlank { null }
                        }
                        UploadResult.Success(newRev)
                    }
                    412 -> UploadResult.Conflict(null, "Google Drive returned HTTP 412")
                    404 -> UploadResult.NotFound("Google Drive file not found (HTTP 404)")
                    else -> UploadResult.Error("Drive upload failed with HTTP ${resp.code}")
                }
            }
        } catch (e: Exception) {
            UploadResult.Error(e.message ?: "Drive upload error", e)
        }
    }

    private suspend fun createFile(sourceFile: File): UploadResult {
        val folderId = config.driveFolderId.trim().ifEmpty { "root" }
        val remoteName = config.remotePath.trim().substringAfterLast('/').ifEmpty { "vault.kdbx" }
        val metadata = JSONObject().apply {
            put("name", remoteName)
            put("parents", JSONArray().put(folderId))
        }
        val body = MultipartBody.Builder()
            .setType("multipart/related".toMediaType())
            .addPart(metadata.toString().toRequestBody(jsonMedia))
            .addPart(sourceFile.asRequestBody(octetStream))
            .build()
        val url = "https://www.googleapis.com/upload/drive/v3/files".toHttpUrl().newBuilder()
            .addQueryParameter("uploadType", "multipart")
            .addQueryParameter("fields", "id,headRevisionId,md5Checksum")
            .build()
        val req = Request.Builder()
            .url(url)
            .post(body)
            .header("Authorization", authHeader())
            .build()
        return client.newCall(req).execute().use { resp ->
            if (resp.code !in 200..201) {
                return@use UploadResult.Error("Drive create failed with HTTP ${resp.code}")
            }
            val json = JSONObject(resp.body?.string().orEmpty())
            val newId = json.optString("id")
            if (newId.isNotEmpty()) {
                onFileCreated(newId)
            }
            val rev = json.optString("headRevisionId").ifBlank {
                json.optString("md5Checksum").ifBlank { null }
            }
            UploadResult.Success(rev)
        }
    }

    suspend fun listVisibleFolders(): Result<List<Pair<String, String>>> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "https://www.googleapis.com/drive/v3/files".toHttpUrl().newBuilder()
                .addQueryParameter("q", "mimeType='application/vnd.google-apps.folder' and trashed=false")
                .addQueryParameter("fields", "files(id,name)")
                .addQueryParameter("pageSize", "50")
                .build()
            val req = Request.Builder()
                .url(url)
                .get()
                .header("Authorization", authHeader())
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.code != 200) throw IOException("Drive folder listing failed with HTTP ${resp.code}")
                val files = JSONObject(resp.body?.string().orEmpty()).optJSONArray("files") ?: JSONArray()
                buildList {
                    add("root" to "My Drive (Root)")
                    for (i in 0 until files.length()) {
                        val f = files.getJSONObject(i)
                        add(f.getString("id") to f.getString("name"))
                    }
                }
            }
        }
    }

    companion object {
        const val SCOPE_DRIVE_FILE = "https://www.googleapis.com/auth/drive.file"
        const val REDIRECT_URI = "com.lytso.vault:/oauth2redirect"
    }
}
