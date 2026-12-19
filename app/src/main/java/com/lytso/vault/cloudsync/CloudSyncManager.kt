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

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import com.kunzisoft.keepass.R
import com.kunzisoft.keepass.database.ContextualDatabase
import com.kunzisoft.keepass.hardware.HardwareKey
import com.kunzisoft.keepass.settings.SettingsActivity
import com.kunzisoft.keepass.utils.AppUtil.getLimits
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * Coordinates managed vault storage, secret encryption, snapshots, background sync workers,
 * notifications, and isolated KDBX merges using KeePassDX's unlocked key in memory.
 */
class CloudSyncManager private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val rootDir = File(appContext.filesDir, "cloudsync")
    val vaultsDir = File(rootDir, "vaults")
    val snapshotsRootDir = File(rootDir, "snapshots")
    val conflictsDir = File(rootDir, "conflicts")
    val tmpDir = File(rootDir, "tmp")

    val configStore = CloudStorageConfigStore(File(rootDir, "configs.json"))
    val secretStore = VaultSecretStore(appContext)
    val driveOAuthHelper = GoogleDriveOAuthHelper(secretStore)
    val engine = CloudSyncEngine(maxMergeAttempts = 3)

    init {
        listOf(rootDir, vaultsDir, snapshotsRootDir, conflictsDir, tmpDir).forEach { dir ->
            if (!dir.exists()) dir.mkdirs()
        }
        ensureNotificationChannel()
    }

    fun managedVaultFile(vaultId: String, fileName: String = "vault.kdbx"): File {
        val cleanName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "vault.kdbx" }
        val dir = File(vaultsDir, vaultId)
        if (!dir.exists()) dir.mkdirs()
        return File(dir, cleanName)
    }

    fun managedVaultUri(config: VaultSyncConfig): Uri =
        Uri.fromFile(managedVaultFile(config.vaultId, config.localFileName))

    fun snapshotsFor(vaultId: String): VaultSnapshotRingBuffer =
        VaultSnapshotRingBuffer(File(snapshotsRootDir, vaultId), maxSnapshots = 5)

    fun findConfigForUri(uri: Uri?): VaultSyncConfig? {
        if (uri == null || uri.scheme != "file") return null
        val path = uri.path ?: return null
        val target = File(path).canonicalPath
        return configStore.loadAll().firstOrNull { cfg ->
            runCatching { managedVaultFile(cfg.vaultId, cfg.localFileName).canonicalPath == target }
                .getOrDefault(false)
        }
    }

    fun resolveManagedVaultFile(uri: Uri?): File? {
        val cfg = findConfigForUri(uri) ?: return null
        return managedVaultFile(cfg.vaultId, cfg.localFileName)
    }

    fun createOrUpdateVaultConfig(
        existingId: String? = null,
        displayName: String,
        localFileName: String = "vault.kdbx",
        mutate: (VaultSyncConfig) -> VaultSyncConfig
    ): VaultSyncConfig {
        val vaultId = existingId ?: UUID.randomUUID().toString()
        val base = configStore.getById(vaultId) ?: VaultSyncConfig(
            vaultId = vaultId,
            displayName = displayName,
            localFileName = localFileName
        )
        val updated = mutate(base)
        configStore.updateConfig(updated)
        return updated
    }

    /**
     * Copies an existing vault URI (e.g. from Download or SAF) into LytsoVault's private
     * managed storage so deleting the original in Download/ can never wipe the vault.
     */
    fun importVaultIntoManagedStorage(sourceUri: Uri, config: VaultSyncConfig): File {
        val dest = managedVaultFile(config.vaultId, config.localFileName)
        val stream = appContext.contentResolver.openInputStream(sourceUri)
            ?: throw IOException("Unable to open selected vault URI")
        stream.use { input ->
            val sha = AtomicVaultStorage.writeAtomically(
                targetFile = dest,
                input = input,
                snapshotRingBuffer = snapshotsFor(config.vaultId),
                snapshotReason = "pre-import",
                requireKeePassHeader = true
            )
            configStore.updateConfig(config.copy(lastSha256 = sha))
        }
        return dest
    }

    fun buildProvider(config: VaultSyncConfig): CloudStorageProvider {
        return when (config.provider) {
            ProviderType.S3_COMPATIBLE -> S3CompatibleProvider(
                config = config,
                accessKeyId = secretStore.getSecret(config.vaultId, VaultSecretStore.KEY_S3_ACCESS_KEY),
                secretAccessKey = secretStore.getSecret(config.vaultId, VaultSecretStore.KEY_S3_SECRET_KEY)
            )
            ProviderType.WEBDAV -> WebDavProvider(
                config = config,
                username = secretStore.getSecret(config.vaultId, VaultSecretStore.KEY_WEBDAV_USER),
                password = secretStore.getSecret(config.vaultId, VaultSecretStore.KEY_WEBDAV_PASSWORD)
            )
            ProviderType.GOOGLE_DRIVE -> GoogleDriveProvider(
                config = config,
                accessTokenProvider = {
                    driveOAuthHelper.getValidAccessToken(config.vaultId, config.driveClientId)
                },
                onFileCreated = { newFileId ->
                    configStore.getById(config.vaultId)?.let { latest ->
                        configStore.updateConfig(latest.copy(driveFileId = newFileId))
                    }
                }
            )
        }
    }

    fun onDatabaseSaved(
        fileUri: Uri?,
        database: ContextualDatabase?,
        challengeResponseRetriever: (HardwareKey, ByteArray?) -> ByteArray = { _, _ -> ByteArray(0) }
    ) {
        val config = findConfigForUri(fileUri) ?: return
        if (!config.autoSyncEnabled) return
        scope.launch {
            val outcome = syncVault(config.vaultId, database, challengeResponseRetriever)
            if (outcome is SyncOutcome.Error) {
                // Schedule resilient WorkManager retry when network returns
                CloudSyncWorker.enqueue(appContext, config.vaultId)
            }
        }
    }

    suspend fun syncVault(
        vaultId: String,
        openDatabase: ContextualDatabase?,
        challengeResponseRetriever: (HardwareKey, ByteArray?) -> ByteArray = { _, _ -> ByteArray(0) }
    ): SyncOutcome {
        val config = configStore.getById(vaultId)
            ?: return SyncOutcome.Error(appContext.getString(R.string.cloud_sync_error_config_missing))
        val localFile = managedVaultFile(config.vaultId, config.localFileName)
        val provider = try {
            buildProvider(config)
        } catch (e: Exception) {
            val msg = e.message ?: appContext.getString(R.string.cloud_sync_error_invalid_provider)
            configStore.updateConfig(config.copy(syncState = SyncState.ERROR, lastError = msg))
            return SyncOutcome.Error(msg)
        }

        val merger: DatabaseMergerAdapter? = if (openDatabase != null && openDatabase.loaded) {
            DatabaseMergerAdapter { local, remote, mergedOut ->
                openDatabase.mergeFilesUsingCurrentKey(
                    localFile = local,
                    remoteFile = remote,
                    outputFile = mergedOut,
                    challengeResponseRetriever = challengeResponseRetriever,
                    limits = appContext.getLimits()
                )
            }
        } else {
            null
        }

        val outcome = engine.sync(
            initialConfig = config,
            activeLocalFile = localFile,
            provider = provider,
            snapshotRingBuffer = snapshotsFor(vaultId),
            tmpDir = tmpDir,
            conflictsDir = conflictsDir,
            persistence = configStore,
            merger = merger
        )

        handleOutcomeNotification(config, outcome)
        return outcome
    }

    suspend fun reuploadAfterRemoteMissing(vaultId: String): SyncOutcome {
        val config = configStore.getById(vaultId)
            ?: return SyncOutcome.Error(appContext.getString(R.string.cloud_sync_error_config_missing))
        val localFile = managedVaultFile(config.vaultId, config.localFileName)
        val provider = buildProvider(config)
        val outcome = engine.reuploadAfterRemoteMissing(config, localFile, provider, configStore)
        handleOutcomeNotification(config, outcome)
        return outcome
    }

    fun listConflictFiles(): List<File> =
        conflictsDir.listFiles { f -> f.isFile && f.name.endsWith(".kdbx", ignoreCase = true) }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()

    private fun handleOutcomeNotification(config: VaultSyncConfig, outcome: SyncOutcome) {
        when (outcome) {
            is SyncOutcome.RemoteMissing -> {
                Log.w(TAG, "Ghost-deletion lock triggered for ${config.vaultId}")
                notifyAlert(
                    id = config.vaultId.hashCode() and 0x7FFF,
                    title = appContext.getString(R.string.cloud_sync_notif_missing_title),
                    text = appContext.getString(R.string.cloud_sync_notif_missing_text, config.displayName)
                )
            }
            is SyncOutcome.ConflictSaved -> {
                Log.w(TAG, "Conflict copy saved for ${config.vaultId}: ${outcome.conflictFile.name}")
                notifyAlert(
                    id = (config.vaultId.hashCode() + 1) and 0x7FFF,
                    title = appContext.getString(R.string.cloud_sync_notif_conflict_title),
                    text = appContext.getString(R.string.cloud_sync_notif_conflict_text, outcome.conflictFile.name)
                )
            }
            is SyncOutcome.MergedAndUploaded -> {
                Log.i(TAG, "Silent merge succeeded for ${config.vaultId} in ${outcome.attempts} attempt(s)")
            }
            else -> Unit
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                appContext.getString(R.string.cloud_sync_channel_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = appContext.getString(R.string.cloud_sync_channel_desc)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun notifyAlert(id: Int, title: String, text: String) {
        try {
            val intent = SettingsActivity.createCloudSyncIntent(appContext)
            val pi = PendingIntent.getActivity(
                appContext,
                id,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notif = NotificationCompat.Builder(appContext, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_lock_white_24dp)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build()
            val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(id, notif)
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS not granted yet on Android 13+; state remains visible in UI
        }
    }

    companion object {
        private const val TAG = "LytsoCloudSync"
        private const val CHANNEL_ID = "lytsovault_cloudsync"

        @Volatile
        private var instance: CloudSyncManager? = null

        fun getInstance(context: Context): CloudSyncManager =
            instance ?: synchronized(this) {
                instance ?: CloudSyncManager(context.applicationContext).also { instance = it }
            }
    }
}
