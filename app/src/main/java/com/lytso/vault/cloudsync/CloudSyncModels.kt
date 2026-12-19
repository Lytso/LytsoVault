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

import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.Locale
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

enum class ProviderType {
    S3_COMPATIBLE,
    WEBDAV,
    GOOGLE_DRIVE
}

enum class S3Preset(
    val displayName: String,
    val defaultRegion: String,
    val defaultForcePathStyle: Boolean
) {
    CLOUDFLARE_R2("Cloudflare R2", "auto", true),
    AWS_S3("AWS S3", "us-east-1", false),
    MINIO("MinIO", "us-east-1", true),
    CUSTOM("Custom S3", "us-east-1", true)
}

enum class SyncState {
    IDLE,
    SYNCING,
    SYNCED,
    MERGED,
    CONFLICT_SAVED,
    REMOTE_MISSING,
    ERROR
}

enum class VersioningStatus {
    ENABLED,
    DISABLED_OR_SUSPENDED,
    UNKNOWN
}

data class VaultSyncConfig(
    val vaultId: String,
    val displayName: String,
    val localFileName: String,
    val provider: ProviderType = ProviderType.S3_COMPATIBLE,
    val remotePath: String = "vault.kdbx",
    val s3Preset: S3Preset = S3Preset.CLOUDFLARE_R2,
    val s3Endpoint: String = "",
    val s3Region: String = "auto",
    val s3Bucket: String = "",
    val s3ForcePathStyle: Boolean = true,
    val webdavBaseUrl: String = "",
    val allowInsecureHttp: Boolean = false,
    val driveClientId: String = "",
    val driveFolderId: String = "root",
    val driveFileId: String = "",
    val autoSyncEnabled: Boolean = true,
    val autoPullOnOpen: Boolean = true,
    val syncState: SyncState = SyncState.IDLE,
    val lastEtag: String? = null,
    val lastSha256: String? = null,
    val lastSyncedAt: Long = 0L,
    val lastError: String? = null,
    val lastMergeAttempts: Int = 0
)

data class CloudObjectMeta(
    val etag: String?,
    val sha256: String? = null,
    val size: Long? = null,
    val trashed: Boolean = false
)

sealed class UploadResult {
    data class Success(val newEtag: String?) : UploadResult()
    data class Conflict(val remoteEtag: String?, val message: String) : UploadResult()
    data class NotFound(val message: String) : UploadResult()
    data class Error(val message: String, val cause: Throwable? = null) : UploadResult()
}

sealed class DownloadResult {
    data class Success(val file: File, val etag: String?, val sha256: String) : DownloadResult()
    data class NotFound(val message: String) : DownloadResult()
    data class Error(val message: String, val cause: Throwable? = null) : DownloadResult()
}

data class SnapshotMeta(
    val index: Int,
    val timestampMs: Long,
    val sizeBytes: Long,
    val sha256: String,
    val reason: String,
    val fileName: String
)

sealed class SyncOutcome {
    data object UpToDate : SyncOutcome()
    data class Uploaded(val newEtag: String?) : SyncOutcome()
    data class Downloaded(val newEtag: String?, val sha256: String) : SyncOutcome()
    data class MergedAndUploaded(val attempts: Int, val newEtag: String?) : SyncOutcome()
    data class ConflictSaved(val conflictFile: File, val attempts: Int, val message: String) : SyncOutcome()
    data class RemoteMissing(val message: String) : SyncOutcome()
    data class Error(val message: String) : SyncOutcome()
}

object SyncHashing {
    private val KDBX_MAGIC_PREFIX = byteArrayOf(0x03, 0xD9.toByte(), 0xA2.toByte(), 0x9A.toByte())

    fun normalizeEtag(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        var value = raw.trim()
        if (value.startsWith("W/", ignoreCase = true)) {
            value = value.substring(2).trim()
        }
        return value.trim('"').ifEmpty { null }
    }

    fun formatIfMatchHeader(etag: String): String {
        val clean = normalizeEtag(etag) ?: etag.trim()
        return "\"$clean\""
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.toHex()
    }

    fun sha256Hex(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                md.update(buf, 0, read)
            }
        }
        return md.digest().toHex()
    }

    fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    fun isLikelyKeePassFile(file: File): Boolean {
        if (!file.exists() || !file.isFile || file.length() < 12L) return false
        val header = ByteArray(4)
        FileInputStream(file).use { input ->
            var total = 0
            while (total < 4) {
                val r = input.read(header, total, 4 - total)
                if (r <= 0) return false
                total += r
            }
        }
        return header.contentEquals(KDBX_MAGIC_PREFIX)
    }

    fun ByteArray.toHex(): String {
        val sb = StringBuilder(size * 2)
        for (b in this) {
            sb.append(String.format(Locale.US, "%02x", b.toInt() and 0xFF))
        }
        return sb.toString()
    }
}
