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

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class CloudSyncEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun fakeKdbx(tag: String): ByteArray {
        val header = byteArrayOf(0x03, 0xD9.toByte(), 0xA2.toByte(), 0x9A.toByte(), 0x67, 0xFB.toByte(), 0x4B, 0xB5.toByte())
        return header + tag.toByteArray(Charsets.UTF_8)
    }

    private class MemoryPersistence(var current: VaultSyncConfig) : SyncConfigPersistence {
        override fun updateConfig(config: VaultSyncConfig) {
            current = config
        }
    }

    private class FakeProvider(
        var remoteBytes: ByteArray?,
        var remoteEtag: String?,
        private val forceConflictCount: Int = 0,
        private val returnNotFoundOnPut: Boolean = false
    ) : CloudStorageProvider {
        var putCalls = 0
        val seenIfMatch = mutableListOf<String?>()
        val seenInitialCreate = mutableListOf<Boolean>()
        private var conflictsRemaining = forceConflictCount

        override suspend fun head(): Result<CloudObjectMeta?> {
            val bytes = remoteBytes ?: return Result.success(null)
            return Result.success(CloudObjectMeta(etag = remoteEtag, size = bytes.size.toLong()))
        }

        override suspend fun downloadTo(destFile: File): DownloadResult {
            val bytes = remoteBytes ?: return DownloadResult.NotFound("404")
            val sha = AtomicVaultStorage.writeBytesAtomically(destFile, bytes)
            return DownloadResult.Success(destFile, remoteEtag, sha)
        }

        override suspend fun uploadAtomic(
            sourceFile: File,
            ifMatchEtag: String?,
            isInitialCreate: Boolean
        ): UploadResult {
            putCalls++
            seenIfMatch.add(ifMatchEtag)
            seenInitialCreate.add(isInitialCreate)

            if (returnNotFoundOnPut) {
                return UploadResult.NotFound("Remote deleted (404)")
            }
            if (conflictsRemaining > 0) {
                conflictsRemaining--
                remoteEtag = "etag-conflict-$putCalls"
                remoteBytes = byteArrayOf(0x03, 0xD9.toByte(), 0xA2.toByte(), 0x9A.toByte(), 0x67, 0xFB.toByte(), 0x4B, 0xB5.toByte()) +
                    "REMOTE-$putCalls".toByteArray(Charsets.UTF_8)
                return UploadResult.Conflict(remoteEtag, "HTTP 412 Precondition Failed")
            }
            if (!isInitialCreate && ifMatchEtag != null && remoteEtag != null && ifMatchEtag != remoteEtag) {
                return UploadResult.Conflict(remoteEtag, "ETag mismatch")
            }
            if (isInitialCreate && remoteBytes != null) {
                return UploadResult.Conflict(remoteEtag, "Already exists")
            }
            remoteBytes = sourceFile.readBytes()
            remoteEtag = "etag-after-$putCalls"
            return UploadResult.Success(remoteEtag)
        }
    }

    @Test
    fun lock1_uploadSendsIfMatchWhenLocalChanged() = runBlocking {
        val dir = tempFolder.newFolder("lock1")
        val local = File(dir, "vault.kdbx").apply { writeBytes(fakeKdbx("LOCAL_V2")) }
        val snap = VaultSnapshotRingBuffer(File(dir, "snaps"), 5)
        val tmp = File(dir, "tmp")
        val conflicts = File(dir, "conflicts")
        val cfg = VaultSyncConfig(
            vaultId = "v1",
            displayName = "Test",
            localFileName = "vault.kdbx",
            lastEtag = "etag-v1",
            lastSha256 = "old-sha"
        )
        val persistence = MemoryPersistence(cfg)
        val provider = FakeProvider(remoteBytes = fakeKdbx("REMOTE_V1"), remoteEtag = "etag-v1")

        val outcome = CloudSyncEngine().sync(cfg, local, provider, snap, tmp, conflicts, persistence, null)
        assertTrue(outcome is SyncOutcome.Uploaded)
        assertEquals(listOf("etag-v1"), provider.seenIfMatch)
        assertEquals(listOf(false), provider.seenInitialCreate)
        assertEquals(SyncState.SYNCED, persistence.current.syncState)
        assertEquals("etag-after-1", persistence.current.lastEtag)
    }

    @Test
    fun lock2_silentMergeLoopResolves412WithinThreeAttempts() = runBlocking {
        val dir = tempFolder.newFolder("lock2_ok")
        val local = File(dir, "vault.kdbx").apply { writeBytes(fakeKdbx("LOCAL_EDIT")) }
        val snap = VaultSnapshotRingBuffer(File(dir, "snaps"), 5)
        val tmp = File(dir, "tmp")
        val conflicts = File(dir, "conflicts")
        val cfg = VaultSyncConfig(
            vaultId = "v2",
            displayName = "Test",
            localFileName = "vault.kdbx",
            lastEtag = "etag-v1",
            lastSha256 = "old-sha"
        )
        val persistence = MemoryPersistence(cfg)
        // First PUT returns 412; merge runs; second PUT succeeds
        val provider = FakeProvider(
            remoteBytes = fakeKdbx("REMOTE_EDIT"),
            remoteEtag = "etag-v1",
            forceConflictCount = 1
        )
        var mergeCalls = 0
        val merger = DatabaseMergerAdapter { l, r, out ->
            mergeCalls++
            val merged = fakeKdbx("MERGED_${l.readBytes().size}_${r.readBytes().size}_$mergeCalls")
            out.writeBytes(merged)
            Result.success(Unit)
        }

        val outcome = CloudSyncEngine(maxMergeAttempts = 3).sync(
            cfg, local, provider, snap, tmp, conflicts, persistence, merger
        )
        assertTrue(outcome is SyncOutcome.MergedAndUploaded)
        assertEquals(1, (outcome as SyncOutcome.MergedAndUploaded).attempts)
        assertEquals(1, mergeCalls)
        assertEquals(SyncState.MERGED, persistence.current.syncState)
        assertTrue(String(local.readBytes()).contains("MERGED_"))
        // Lock #4: previous local vault must be snapshotted before merge commit
        assertEquals(1, snap.listSnapshots().size)
    }

    @Test
    fun lock2_threeConsecutive412SavesConflictFileAndStops() = runBlocking {
        val dir = tempFolder.newFolder("lock2_fail")
        val originalLocal = fakeKdbx("LOCAL_KEEP_ME")
        val local = File(dir, "vault.kdbx").apply { writeBytes(originalLocal) }
        val snap = VaultSnapshotRingBuffer(File(dir, "snaps"), 5)
        val tmp = File(dir, "tmp")
        val conflicts = File(dir, "conflicts")
        val cfg = VaultSyncConfig(
            vaultId = "v3",
            displayName = "Test",
            localFileName = "vault.kdbx",
            lastEtag = "etag-v1",
            lastSha256 = "old-sha"
        )
        val persistence = MemoryPersistence(cfg)
        val provider = FakeProvider(
            remoteBytes = fakeKdbx("REMOTE_BASE"),
            remoteEtag = "etag-v1",
            forceConflictCount = 10
        )
        val merger = DatabaseMergerAdapter { _, _, out ->
            out.writeBytes(fakeKdbx("MERGED_TRY"))
            Result.success(Unit)
        }

        val outcome = CloudSyncEngine(maxMergeAttempts = 3).sync(
            cfg, local, provider, snap, tmp, conflicts, persistence, merger
        )
        assertTrue(outcome is SyncOutcome.ConflictSaved)
        val saved = (outcome as SyncOutcome.ConflictSaved).conflictFile
        assertTrue(saved.exists())
        assertTrue(saved.name.contains("_conflito_"))
        assertEquals(SyncState.CONFLICT_SAVED, persistence.current.syncState)
        // Active local file must remain untouched
        assertArrayEquals(originalLocal, local.readBytes())
    }

    @Test
    fun lock3And4_atomicWriteAndFiveSnapshotRingBuffer() {
        val dir = tempFolder.newFolder("lock34")
        val active = File(dir, "vault.kdbx")
        val ring = VaultSnapshotRingBuffer(File(dir, "snaps"), maxSnapshots = 5)

        active.writeBytes(fakeKdbx("GEN_0"))
        for (i in 1..7) {
            AtomicVaultStorage.writeBytesAtomically(
                targetFile = active,
                bytes = fakeKdbx("GEN_$i"),
                snapshotRingBuffer = ring,
                snapshotReason = "save-$i",
                requireKeePassHeader = true
            )
        }

        val snaps = ring.listSnapshots()
        assertEquals(5, snaps.size)
        assertEquals("save-7", snaps[0].reason)
        assertEquals("save-3", snaps[4].reason)

        // Restore oldest surviving snapshot (GEN_2) safely; GEN_7 gets backed up first
        ring.restoreSnapshot(5, active)
        assertArrayEquals(fakeKdbx("GEN_2"), active.readBytes())
        assertEquals("pre-restore", ring.listSnapshots()[0].reason)
    }

    @Test(expected = IOException::class)
    fun lock3_rejectsInvalidSha256WithoutTouchingActiveVault() {
        val dir = tempFolder.newFolder("lock3_sha")
        val active = File(dir, "vault.kdbx").apply { writeBytes(fakeKdbx("GOOD")) }
        try {
            AtomicVaultStorage.writeBytesAtomically(
                targetFile = active,
                bytes = fakeKdbx("NEW"),
                expectedSha256 = "0000000000000000000000000000000000000000000000000000000000000000",
                requireKeePassHeader = true
            )
        } finally {
            assertArrayEquals(fakeKdbx("GOOD"), active.readBytes())
            assertFalse(File(dir, "vault.kdbx.tmp").exists())
        }
    }

    @Test
    fun lock5_ghostDeletionNeverDeletesLocalAndPausesAutoSync() = runBlocking {
        val dir = tempFolder.newFolder("lock5")
        val original = fakeKdbx("SURVIVE_404")
        val local = File(dir, "vault.kdbx").apply { writeBytes(original) }
        val snap = VaultSnapshotRingBuffer(File(dir, "snaps"), 5)
        val tmp = File(dir, "tmp")
        val conflicts = File(dir, "conflicts")
        val cfg = VaultSyncConfig(
            vaultId = "v5",
            displayName = "Test",
            localFileName = "vault.kdbx",
            autoSyncEnabled = true,
            lastEtag = "etag-existed-before",
            lastSha256 = SyncHashing.sha256Hex(original)
        )
        val persistence = MemoryPersistence(cfg)
        val provider = FakeProvider(remoteBytes = null, remoteEtag = null)

        val outcome = CloudSyncEngine().sync(cfg, local, provider, snap, tmp, conflicts, persistence, null)
        assertTrue(outcome is SyncOutcome.RemoteMissing)
        assertTrue(local.exists())
        assertArrayEquals(original, local.readBytes())
        assertFalse(persistence.current.autoSyncEnabled)
        assertEquals(SyncState.REMOTE_MISSING, persistence.current.syncState)
    }

    @Test
    fun awsSigV4MatchesReferenceVector() {
        // Official AWS SigV4 example (GET /test.txt on examplebucket.s3.amazonaws.com)
        val signed = AwsSigV4.sign(
            method = "GET",
            canonicalUri = "/test.txt",
            queryParams = emptyMap(),
            headers = mapOf(
                "host" to "examplebucket.s3.amazonaws.com",
                "range" to "bytes=0-9"
            ),
            payloadSha256 = AwsSigV4.EMPTY_SHA256,
            accessKeyId = "AKIAIOSFODNN7EXAMPLE",
            secretAccessKey = "wJalrXUtnFEMI/K7MDENG/bPxRfiCYEXAMPLEKEY",
            region = "us-east-1",
            service = "s3",
            amzDate = "20130524T000000Z"
        )
        assertNotNull(signed.authorization)
        assertTrue(
            signed.authorization.contains(
                "Signature=f0e8bdb87c964420e857bd35b5d6ed310bd44f0170aba48dd91039c6036bdb41"
            )
        )
    }
}
