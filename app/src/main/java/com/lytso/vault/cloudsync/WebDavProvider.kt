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
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import java.io.IOException

/**
 * WebDAV provider (Nextcloud, ownCloud, Synology/NAS, nginx/Apache WebDAV).
 * Enforces Safety Lock #1 strictly using HTTP If-Match / If-None-Match: *.
 */
class WebDavProvider(
    private val config: VaultSyncConfig,
    private val username: String,
    private val password: String,
    private val client: OkHttpClient = CloudHttpClient.shared
) : CloudStorageProvider {

    private val octetStream = "application/octet-stream".toMediaType()
    private val authHeader = Credentials.basic(username, password, Charsets.UTF_8)

    private fun resolveUrl(): HttpUrl {
        val base = config.webdavBaseUrl.trim().trimEnd('/')
        require(base.isNotEmpty()) { "WebDAV URL is required" }
        val baseUrl = base.toHttpUrlOrNull()
            ?: throw IllegalArgumentException("Invalid WebDAV URL")
        if (!config.allowInsecureHttp && !baseUrl.isHttps) {
            throw SecurityException("HTTPS is required for WebDAV")
        }
        val builder = baseUrl.newBuilder()
        config.remotePath.trimStart('/').split('/').filter { it.isNotEmpty() }.forEach { seg ->
            builder.addPathSegment(seg)
        }
        return builder.build()
    }

    override suspend fun head(): Result<CloudObjectMeta?> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url(resolveUrl())
                .head()
                .header("Authorization", authHeader)
                .build()
            client.newCall(req).execute().use { resp ->
                when (resp.code) {
                    200 -> CloudObjectMeta(
                        etag = SyncHashing.normalizeEtag(resp.header("ETag")),
                        size = resp.header("Content-Length")?.toLongOrNull()
                    )
                    404 -> null
                    else -> throw IOException("WebDAV HEAD failed with HTTP ${resp.code}")
                }
            }
        }
    }

    override suspend fun downloadTo(destFile: File): DownloadResult = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url(resolveUrl())
                .get()
                .header("Authorization", authHeader)
                .build()
            client.newCall(req).execute().use { resp ->
                when (resp.code) {
                    200 -> {
                        val body = resp.body ?: return@withContext DownloadResult.Error("Empty response body")
                        val etag = SyncHashing.normalizeEtag(resp.header("ETag"))
                        val sha = AtomicVaultStorage.writeAtomically(
                            targetFile = destFile,
                            input = body.byteStream(),
                            snapshotRingBuffer = null,
                            requireKeePassHeader = false
                        )
                        DownloadResult.Success(destFile, etag, sha)
                    }
                    404 -> DownloadResult.NotFound("Remote WebDAV file not found (HTTP 404)")
                    else -> DownloadResult.Error("WebDAV GET failed with HTTP ${resp.code}")
                }
            }
        } catch (e: Exception) {
            DownloadResult.Error(e.message ?: "WebDAV download error", e)
        }
    }

    override suspend fun uploadAtomic(
        sourceFile: File,
        ifMatchEtag: String?,
        isInitialCreate: Boolean
    ): UploadResult = withContext(Dispatchers.IO) {
        try {
            val builder = Request.Builder()
                .url(resolveUrl())
                .put(sourceFile.asRequestBody(octetStream))
                .header("Authorization", authHeader)
                .header("Content-Type", "application/octet-stream")
            when {
                isInitialCreate || ifMatchEtag.isNullOrBlank() -> builder.header("If-None-Match", "*")
                else -> builder.header("If-Match", SyncHashing.formatIfMatchHeader(ifMatchEtag))
            }
            client.newCall(builder.build()).execute().use { resp ->
                when (resp.code) {
                    200, 201, 204 -> UploadResult.Success(
                        SyncHashing.normalizeEtag(resp.header("ETag"))
                    )
                    412 -> UploadResult.Conflict(
                        remoteEtag = SyncHashing.normalizeEtag(resp.header("ETag")),
                        message = "Remote WebDAV file changed (HTTP 412 Precondition Failed)"
                    )
                    404 -> UploadResult.NotFound("Remote WebDAV path missing (HTTP 404)")
                    else -> UploadResult.Error("WebDAV PUT failed with HTTP ${resp.code}")
                }
            }
        } catch (e: Exception) {
            UploadResult.Error(e.message ?: "WebDAV upload error", e)
        }
    }
}
