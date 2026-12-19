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
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import java.io.IOException

/**
 * S3-compatible provider supporting Cloudflare R2 (preset), AWS S3, and MinIO.
 * Enforces Safety Lock #1 strictly using HTTP If-Match / If-None-Match: *.
 */
class S3CompatibleProvider(
    private val config: VaultSyncConfig,
    private val accessKeyId: String,
    private val secretAccessKey: String,
    private val client: OkHttpClient = CloudHttpClient.shared,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) : CloudStorageProvider {

    private val octetStream = "application/octet-stream".toMediaType()

    private fun resolveTarget(objectKey: String?, queryParams: Map<String, String> = emptyMap()): Pair<HttpUrl, String> {
        val rawEndpoint = config.s3Endpoint.trim().trimEnd('/')
        require(rawEndpoint.isNotEmpty()) { "S3 endpoint is required" }
        val endpointUrl = rawEndpoint.toHttpUrlOrNull()
            ?: throw IllegalArgumentException("Invalid S3 endpoint URL")
        if (!config.allowInsecureHttp && !endpointUrl.isHttps) {
            throw SecurityException("HTTPS is required for S3 endpoint")
        }
        val bucket = config.s3Bucket.trim().trim('/')
        require(bucket.isNotEmpty()) { "S3 bucket is required" }

        val cleanKey = objectKey?.trimStart('/')
        val baseSegments = endpointUrl.pathSegments.filter { it.isNotEmpty() }

        val urlBuilder = endpointUrl.newBuilder()
        val hostHeader: String
        val canonicalPath: String

        if (config.s3ForcePathStyle) {
            hostHeader = hostPortHeader(endpointUrl)
            val segments = buildList {
                addAll(baseSegments)
                add(bucket)
                if (!cleanKey.isNullOrEmpty()) {
                    addAll(cleanKey.split('/').filter { it.isNotEmpty() })
                }
            }
            canonicalPath = "/" + segments.joinToString("/") { AwsSigV4.uriEncode(it, true) }
            urlBuilder.encodedPath(canonicalPath)
        } else {
            val virtualHost = "$bucket.${endpointUrl.host}"
            urlBuilder.host(virtualHost)
            hostHeader = if ((endpointUrl.isHttps && endpointUrl.port == 443) ||
                (!endpointUrl.isHttps && endpointUrl.port == 80)
            ) {
                virtualHost
            } else {
                "$virtualHost:${endpointUrl.port}"
            }
            val segments = buildList {
                addAll(baseSegments)
                if (!cleanKey.isNullOrEmpty()) {
                    addAll(cleanKey.split('/').filter { it.isNotEmpty() })
                }
            }
            canonicalPath = "/" + segments.joinToString("/") { AwsSigV4.uriEncode(it, true) }
            urlBuilder.encodedPath(canonicalPath)
        }

        queryParams.forEach { (k, v) ->
            urlBuilder.addQueryParameter(k, v)
        }
        return urlBuilder.build() to hostHeader
    }

    private fun hostPortHeader(url: HttpUrl): String {
        return if ((url.isHttps && url.port == 443) || (!url.isHttps && url.port == 80)) {
            url.host
        } else {
            "${url.host}:${url.port}"
        }
    }

    private fun signRequest(
        builder: Request.Builder,
        method: String,
        url: HttpUrl,
        hostHeader: String,
        payloadSha256: String,
        queryParams: Map<String, String> = emptyMap(),
        extraHeaders: Map<String, String> = emptyMap()
    ): Request {
        val headersToSign = LinkedHashMap<String, String>()
        headersToSign["host"] = hostHeader
        headersToSign.putAll(extraHeaders)

        val signed = AwsSigV4.sign(
            method = method,
            canonicalUri = url.encodedPath,
            queryParams = queryParams,
            headers = headersToSign,
            payloadSha256 = payloadSha256,
            accessKeyId = accessKeyId,
            secretAccessKey = secretAccessKey,
            region = config.s3Region.ifBlank { "auto" },
            service = "s3",
            amzDate = AwsSigV4.formatAmzDate(clockMs())
        )

        builder.url(url)
            .header("Host", hostHeader)
            .header("x-amz-date", signed.amzDate)
            .header("x-amz-content-sha256", signed.contentSha256)
            .header("Authorization", signed.authorization)
        extraHeaders.forEach { (k, v) -> builder.header(k, v) }
        return builder.build()
    }

    override suspend fun head(): Result<CloudObjectMeta?> = withContext(Dispatchers.IO) {
        runCatching {
            val (url, host) = resolveTarget(config.remotePath)
            val req = signRequest(Request.Builder().head(), "HEAD", url, host, AwsSigV4.EMPTY_SHA256)
            client.newCall(req).execute().use { resp ->
                when (resp.code) {
                    200 -> CloudObjectMeta(
                        etag = SyncHashing.normalizeEtag(resp.header("ETag")),
                        size = resp.header("Content-Length")?.toLongOrNull()
                    )
                    404 -> null
                    else -> throw IOException("S3 HEAD failed with HTTP ${resp.code}")
                }
            }
        }
    }

    override suspend fun downloadTo(destFile: File): DownloadResult = withContext(Dispatchers.IO) {
        try {
            val (url, host) = resolveTarget(config.remotePath)
            val req = signRequest(Request.Builder().get(), "GET", url, host, AwsSigV4.EMPTY_SHA256)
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
                    404 -> DownloadResult.NotFound("Remote object not found (HTTP 404)")
                    else -> DownloadResult.Error("S3 GET failed with HTTP ${resp.code}")
                }
            }
        } catch (e: Exception) {
            DownloadResult.Error(e.message ?: "S3 download error", e)
        }
    }

    override suspend fun uploadAtomic(
        sourceFile: File,
        ifMatchEtag: String?,
        isInitialCreate: Boolean
    ): UploadResult = withContext(Dispatchers.IO) {
        try {
            val (url, host) = resolveTarget(config.remotePath)
            val payloadSha = SyncHashing.sha256Hex(sourceFile)
            val extra = LinkedHashMap<String, String>()
            extra["content-type"] = "application/octet-stream"
            when {
                isInitialCreate || ifMatchEtag.isNullOrBlank() -> extra["if-none-match"] = "*"
                else -> extra["if-match"] = SyncHashing.formatIfMatchHeader(ifMatchEtag)
            }
            val req = signRequest(
                builder = Request.Builder().put(sourceFile.asRequestBody(octetStream)),
                method = "PUT",
                url = url,
                hostHeader = host,
                payloadSha256 = payloadSha,
                extraHeaders = extra
            )
            client.newCall(req).execute().use { resp ->
                when (resp.code) {
                    200, 201, 204 -> UploadResult.Success(
                        SyncHashing.normalizeEtag(resp.header("ETag"))
                    )
                    412 -> UploadResult.Conflict(
                        remoteEtag = SyncHashing.normalizeEtag(resp.header("ETag")),
                        message = "Remote object changed (HTTP 412 Precondition Failed)"
                    )
                    404 -> UploadResult.NotFound("Remote object missing (HTTP 404)")
                    else -> UploadResult.Error("S3 PUT failed with HTTP ${resp.code}")
                }
            }
        } catch (e: Exception) {
            UploadResult.Error(e.message ?: "S3 upload error", e)
        }
    }

    override suspend fun checkVersioning(): VersioningStatus = withContext(Dispatchers.IO) {
        try {
            val query = mapOf("versioning" to "")
            val (url, host) = resolveTarget(null, query)
            val req = signRequest(
                builder = Request.Builder().get(),
                method = "GET",
                url = url,
                hostHeader = host,
                payloadSha256 = AwsSigV4.EMPTY_SHA256,
                queryParams = query
            )
            client.newCall(req).execute().use { resp ->
                if (resp.code != 200) return@withContext VersioningStatus.UNKNOWN
                val xml = resp.body?.string().orEmpty()
                when {
                    xml.contains("<Status>Enabled</Status>", ignoreCase = true) -> VersioningStatus.ENABLED
                    xml.contains("<Status>Suspended</Status>", ignoreCase = true) -> VersioningStatus.DISABLED_OR_SUSPENDED
                    else -> VersioningStatus.DISABLED_OR_SUSPENDED
                }
            }
        } catch (_: Exception) {
            VersioningStatus.UNKNOWN
        }
    }
}
