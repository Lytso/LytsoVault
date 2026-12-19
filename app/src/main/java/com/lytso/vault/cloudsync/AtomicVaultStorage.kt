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
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Implements Safety Lock #3 (atomic write with fsync + SHA-256 verification + rename)
 * and Safety Lock #4 (invisible rolling ring buffer of 5 local snapshots).
 */
object AtomicVaultStorage {

    fun writeAtomically(
        targetFile: File,
        input: InputStream,
        expectedSha256: String? = null,
        snapshotRingBuffer: VaultSnapshotRingBuffer? = null,
        snapshotReason: String = "pre-write",
        requireKeePassHeader: Boolean = false
    ): String {
        val parent = targetFile.parentFile
            ?: throw IOException("Target file has no parent directory: ${targetFile.absolutePath}")
        if (!parent.exists() && !parent.mkdirs()) {
            throw IOException("Unable to create parent directory: ${parent.absolutePath}")
        }

        val tmpFile = File(parent, "${targetFile.name}.tmp")
        if (tmpFile.exists()) {
            tmpFile.delete()
        }

        val streamSha = try {
            val md = MessageDigest.getInstance("SHA-256")
            FileOutputStream(tmpFile).use { fos ->
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    md.update(buffer, 0, read)
                    fos.write(buffer, 0, read)
                }
                fos.flush()
                fos.fd.sync()
            }
            val digestHex = md.digest().joinToString("") { "%02x".format(it.toInt() and 0xFF) }

            val diskSha = SyncHashing.sha256Hex(tmpFile)
            if (!diskSha.equals(digestHex, ignoreCase = true)) {
                throw IOException("Disk verification SHA-256 mismatch after fsync")
            }
            if (expectedSha256 != null && !diskSha.equals(expectedSha256, ignoreCase = true)) {
                throw IOException("Expected SHA-256 mismatch (expected=$expectedSha256 actual=$diskSha)")
            }
            if (requireKeePassHeader && !SyncHashing.isLikelyKeePassFile(tmpFile)) {
                throw IOException("Refusing to commit invalid KeePass header to vault")
            }

            // Safety Lock #4: capture snapshot of existing active vault BEFORE rename
            if (snapshotRingBuffer != null && targetFile.exists() && targetFile.length() > 0L) {
                snapshotRingBuffer.recordSnapshot(targetFile, snapshotReason)
            }

            atomicReplace(tmpFile, targetFile)
            diskSha
        } catch (e: Exception) {
            if (tmpFile.exists()) {
                tmpFile.delete()
            }
            throw e
        }
        return streamSha
    }

    fun writeBytesAtomically(
        targetFile: File,
        bytes: ByteArray,
        expectedSha256: String? = null,
        snapshotRingBuffer: VaultSnapshotRingBuffer? = null,
        snapshotReason: String = "pre-write",
        requireKeePassHeader: Boolean = false
    ): String = ByteArrayInputStream(bytes).use { stream ->
        writeAtomically(
            targetFile = targetFile,
            input = stream,
            expectedSha256 = expectedSha256,
            snapshotRingBuffer = snapshotRingBuffer,
            snapshotReason = snapshotReason,
            requireKeePassHeader = requireKeePassHeader
        )
    }

    fun copyFileAtomically(
        sourceFile: File,
        targetFile: File,
        snapshotRingBuffer: VaultSnapshotRingBuffer? = null,
        snapshotReason: String = "pre-copy",
        requireKeePassHeader: Boolean = false
    ): String {
        val expected = SyncHashing.sha256Hex(sourceFile)
        return FileInputStream(sourceFile).use { input ->
            writeAtomically(
                targetFile = targetFile,
                input = input,
                expectedSha256 = expected,
                snapshotRingBuffer = snapshotRingBuffer,
                snapshotReason = snapshotReason,
                requireKeePassHeader = requireKeePassHeader
            )
        }
    }

    fun saveConflictCopy(
        remoteFile: File,
        conflictsDir: File,
        vaultBaseName: String,
        nowMs: Long = System.currentTimeMillis()
    ): File {
        if (!conflictsDir.exists() && !conflictsDir.mkdirs()) {
            throw IOException("Unable to create conflicts directory: ${conflictsDir.absolutePath}")
        }
        val cleanBase = vaultBaseName.removeSuffix(".kdbx").removeSuffix(".kdb")
            .replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .ifBlank { "cofre" }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(nowMs))
        var dest = File(conflictsDir, "${cleanBase}_conflito_${stamp}.kdbx")
        var counter = 1
        while (dest.exists()) {
            dest = File(conflictsDir, "${cleanBase}_conflito_${stamp}_${counter}.kdbx")
            counter++
        }
        copyFileAtomically(remoteFile, dest, snapshotRingBuffer = null)
        return dest
    }

    internal fun atomicReplace(tmpFile: File, targetFile: File) {
        try {
            Files.move(
                tmpFile.toPath(),
                targetFile.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(
                tmpFile.toPath(),
                targetFile.toPath(),
                StandardCopyOption.REPLACE_EXISTING
            )
        } catch (_: NoClassDefFoundError) {
            // Fallback for older runtimes below API 26
            if (!tmpFile.renameTo(targetFile)) {
                if (targetFile.exists()) {
                    targetFile.delete()
                }
                if (!tmpFile.renameTo(targetFile)) {
                    throw IOException("Atomic rename failed: ${tmpFile.absolutePath} -> ${targetFile.absolutePath}")
                }
            }
        } catch (_: NoSuchMethodError) {
            if (!tmpFile.renameTo(targetFile)) {
                if (targetFile.exists()) {
                    targetFile.delete()
                }
                if (!tmpFile.renameTo(targetFile)) {
                    throw IOException("Atomic rename failed: ${tmpFile.absolutePath} -> ${targetFile.absolutePath}")
                }
            }
        }
    }
}

/**
 * Rolling ring buffer storing up to [maxSnapshots] (default 5) invisible local backups:
 * snap_1.kdbx (newest) ... snap_5.kdbx (oldest).
 */
class VaultSnapshotRingBuffer(
    private val snapshotsDir: File,
    private val maxSnapshots: Int = 5
) {
    private val metadataFile = File(snapshotsDir, "snapshots.json")

    @Synchronized
    fun recordSnapshot(
        sourceFile: File,
        reason: String,
        nowMs: Long = System.currentTimeMillis()
    ): SnapshotMeta {
        require(maxSnapshots >= 1) { "maxSnapshots must be >= 1" }
        if (!sourceFile.exists() || !sourceFile.isFile) {
            throw IOException("Source vault missing for snapshot: ${sourceFile.absolutePath}")
        }
        if (!snapshotsDir.exists() && !snapshotsDir.mkdirs()) {
            throw IOException("Unable to create snapshots dir: ${snapshotsDir.absolutePath}")
        }

        val current = readMetaList().toMutableList()

        // Drop oldest slot if full
        val oldestFile = File(snapshotsDir, slotFileName(maxSnapshots))
        if (oldestFile.exists()) {
            oldestFile.delete()
        }

        // Shift snap_(i) -> snap_(i+1) from top down
        for (slot in maxSnapshots - 1 downTo 1) {
            val from = File(snapshotsDir, slotFileName(slot))
            val to = File(snapshotsDir, slotFileName(slot + 1))
            if (from.exists()) {
                AtomicVaultStorage.atomicReplace(from, to)
            }
        }

        val sha = SyncHashing.sha256Hex(sourceFile)
        val snap1 = File(snapshotsDir, slotFileName(1))
        AtomicVaultStorage.copyFileAtomically(sourceFile, snap1, snapshotRingBuffer = null)

        val newMeta = SnapshotMeta(
            index = 1,
            timestampMs = nowMs,
            sizeBytes = snap1.length(),
            sha256 = sha,
            reason = reason,
            fileName = snap1.name
        )

        val updated = buildList {
            add(newMeta)
            current.take(maxSnapshots - 1).forEachIndexed { idx, old ->
                val newIndex = idx + 2
                add(old.copy(index = newIndex, fileName = slotFileName(newIndex)))
            }
        }
        writeMetaList(updated)
        return newMeta
    }

    @Synchronized
    fun listSnapshots(): List<SnapshotMeta> {
        return readMetaList().filter { meta ->
            File(snapshotsDir, meta.fileName).exists()
        }.sortedBy { it.index }
    }

    @Synchronized
    fun restoreSnapshot(index: Int, targetFile: File): SnapshotMeta {
        val meta = listSnapshots().firstOrNull { it.index == index }
            ?: throw IOException("Snapshot #$index not found")
        val snapFile = File(snapshotsDir, meta.fileName)
        val actualSha = SyncHashing.sha256Hex(snapFile)
        if (!actualSha.equals(meta.sha256, ignoreCase = true)) {
            throw IOException("Snapshot #$index failed SHA-256 integrity check")
        }
        // Stage the chosen snapshot BEFORE rotating the ring buffer, otherwise restoring
        // slot #maxSnapshots would overwrite that slot during the pre-restore backup shift.
        val stagedFile = File(snapshotsDir, "restore_stage.tmp")
        try {
            AtomicVaultStorage.copyFileAtomically(
                sourceFile = snapFile,
                targetFile = stagedFile,
                snapshotRingBuffer = null
            )
            // Snapshot current active file first so even a restore is reversible
            if (targetFile.exists() && targetFile.length() > 0L) {
                recordSnapshot(targetFile, "pre-restore")
            }
            AtomicVaultStorage.copyFileAtomically(
                sourceFile = stagedFile,
                targetFile = targetFile,
                snapshotRingBuffer = null
            )
        } finally {
            if (stagedFile.exists()) stagedFile.delete()
        }
        return meta
    }

    private fun slotFileName(slot: Int): String = "snap_${slot}.kdbx"

    private fun readMetaList(): List<SnapshotMeta> {
        if (!metadataFile.exists()) return emptyList()
        return try {
            val arr = JSONArray(metadataFile.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    add(
                        SnapshotMeta(
                            index = obj.getInt("index"),
                            timestampMs = obj.getLong("timestampMs"),
                            sizeBytes = obj.getLong("sizeBytes"),
                            sha256 = obj.getString("sha256"),
                            reason = obj.optString("reason", "auto"),
                            fileName = obj.getString("fileName")
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun writeMetaList(list: List<SnapshotMeta>) {
        val arr = JSONArray()
        list.forEach { m ->
            arr.put(
                JSONObject().apply {
                    put("index", m.index)
                    put("timestampMs", m.timestampMs)
                    put("sizeBytes", m.sizeBytes)
                    put("sha256", m.sha256)
                    put("reason", m.reason)
                    put("fileName", m.fileName)
                }
            )
        }
        AtomicVaultStorage.writeBytesAtomically(
            targetFile = metadataFile,
            bytes = arr.toString(2).toByteArray(Charsets.UTF_8),
            snapshotRingBuffer = null
        )
    }
}
