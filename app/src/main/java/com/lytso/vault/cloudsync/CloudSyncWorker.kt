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

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

class CloudSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val vaultId = inputData.getString(KEY_VAULT_ID) ?: return Result.failure()
        val manager = CloudSyncManager.getInstance(applicationContext)
        val config = manager.configStore.getById(vaultId) ?: return Result.success()
        if (!config.autoSyncEnabled) {
            return Result.success()
        }
        return when (manager.syncVault(vaultId, openDatabase = null)) {
            is SyncOutcome.UpToDate,
            is SyncOutcome.Uploaded,
            is SyncOutcome.Downloaded,
            is SyncOutcome.MergedAndUploaded,
            is SyncOutcome.ConflictSaved,
            is SyncOutcome.RemoteMissing -> Result.success()
            is SyncOutcome.Error -> {
                if (runAttemptCount < 3) Result.retry() else Result.failure()
            }
        }
    }

    companion object {
        private const val KEY_VAULT_ID = "vault_id"

        fun enqueue(context: Context, vaultId: String) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val req = OneTimeWorkRequestBuilder<CloudSyncWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
                .setInputData(workDataOf(KEY_VAULT_ID to vaultId))
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(
                    "lytsovault_sync_$vaultId",
                    ExistingWorkPolicy.REPLACE,
                    req
                )
        }
    }
}
