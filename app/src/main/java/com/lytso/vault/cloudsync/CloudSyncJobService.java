/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * Native JobScheduler retry worker (replaces WorkManager, 0 KB dependency cost).
 */
package com.lytso.vault.cloudsync;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.os.PersistableBundle;

public final class CloudSyncJobService extends JobService {
    private static final int JOB_ID_BASE = 4100;
    private static final String EXTRA_VAULT_ID = "vault_id";

    public static void schedule(Context context, String vaultId) {
        JobScheduler js = (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (js == null) return;
        PersistableBundle extras = new PersistableBundle();
        extras.putString(EXTRA_VAULT_ID, vaultId);
        JobInfo job = new JobInfo.Builder(
                JOB_ID_BASE + (vaultId.hashCode() & 0xFF),
                new ComponentName(context, CloudSyncJobService.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setBackoffCriteria(15000L, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                .setExtras(extras)
                .build();
        js.schedule(job);
    }

    @Override
    public boolean onStartJob(final JobParameters params) {
        final String vaultId = params.getExtras().getString(EXTRA_VAULT_ID, "");
        if (vaultId.isEmpty()) return false;
        new Thread(new Runnable() {
            @Override
            public void run() {
                CloudSyncManager mgr = CloudSyncManager.getInstance(getApplicationContext());
                SyncModels.SyncOutcome res = mgr.syncVault(vaultId, null, null);
                boolean retry = res.kind == SyncModels.SyncOutcome.Kind.ERROR;
                jobFinished(params, retry);
            }
        }).start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true;
    }
}
