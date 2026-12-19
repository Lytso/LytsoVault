/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 */
package com.lytso.vault.cloudsync;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;

import com.lytso.vault.R;
import com.lytso.vault.kdbx.KdbxCodec;
import com.lytso.vault.kdbx.KdbxDatabase;
import com.lytso.vault.kdbx.KdbxMerger;
import com.lytso.vault.ui.SettingsActivity;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Comparator;
import java.util.UUID;

public final class CloudSyncManager {
    private static final String CHANNEL_ID = "lytsovault_sync";
    private static volatile CloudSyncManager instance;

    private final Context appContext;
    public final File rootDir;
    public final File vaultsDir;
    public final File snapshotsDir;
    public final File conflictsDir;
    public final File tmpDir;
    public final CloudConfigStore configStore;
    public final VaultSecretStore secretStore;
    public final GoogleDriveOAuth driveOAuth;
    public final CloudSyncEngine engine = new CloudSyncEngine(3);

    private CloudSyncManager(Context ctx) {
        this.appContext = ctx.getApplicationContext();
        this.rootDir = new File(appContext.getFilesDir(), "cloudsync");
        this.vaultsDir = new File(rootDir, "vaults");
        this.snapshotsDir = new File(rootDir, "snapshots");
        this.conflictsDir = new File(rootDir, "conflicts");
        this.tmpDir = new File(rootDir, "tmp");
        rootDir.mkdirs();
        vaultsDir.mkdirs();
        snapshotsDir.mkdirs();
        conflictsDir.mkdirs();
        tmpDir.mkdirs();
        this.configStore = new CloudConfigStore(new File(rootDir, "configs.json"));
        this.secretStore = new VaultSecretStore(appContext);
        this.driveOAuth = new GoogleDriveOAuth(secretStore);
        ensureChannel();
    }

    public static CloudSyncManager getInstance(Context ctx) {
        if (instance == null) {
            synchronized (CloudSyncManager.class) {
                if (instance == null) instance = new CloudSyncManager(ctx);
            }
        }
        return instance;
    }

    public SyncModels.VaultSyncConfig getOrCreatePrimaryConfig() {
        for (SyncModels.VaultSyncConfig c : configStore.loadAll()) return c;
        SyncModels.VaultSyncConfig c = new SyncModels.VaultSyncConfig();
        c.vaultId = UUID.randomUUID().toString();
        c.displayName = "Primary";
        c.localFileName = "vault.kdbx";
        configStore.updateConfig(c);
        return c;
    }

    public File managedVaultFile(SyncModels.VaultSyncConfig cfg) {
        String clean = cfg.localFileName.replaceAll("[^a-zA-Z0-9._-]", "_");
        if (clean.isEmpty()) clean = "vault.kdbx";
        File dir = new File(vaultsDir, cfg.vaultId);
        if (!dir.exists()) dir.mkdirs();
        return new File(dir, clean);
    }

    public AtomicVaultStorage.SnapshotRingBuffer snapshotsFor(String vaultId) {
        return new AtomicVaultStorage.SnapshotRingBuffer(new File(snapshotsDir, vaultId), 5);
    }

    public SyncModels.VaultSyncConfig findConfigForFile(File f) {
        if (f == null) return null;
        try {
            String target = f.getCanonicalPath();
            for (SyncModels.VaultSyncConfig c : configStore.loadAll()) {
                if (managedVaultFile(c).getCanonicalPath().equals(target)) return c;
            }
        } catch (Exception ignored) {}
        return null;
    }

    public File importVault(Uri uri, SyncModels.VaultSyncConfig cfg) throws IOException {
        File dest = managedVaultFile(cfg);
        InputStream in = appContext.getContentResolver().openInputStream(uri);
        if (in == null) throw new IOException("Cannot open selected URI");
        try {
            String sha = AtomicVaultStorage.writeAtomically(dest, in, snapshotsFor(cfg.vaultId), "pre-import", true);
            cfg.lastSha256 = sha;
            configStore.updateConfig(cfg);
            return dest;
        } finally {
            in.close();
        }
    }

    public CloudStorageProvider buildProvider(final SyncModels.VaultSyncConfig cfg) {
        if (cfg.provider == SyncModels.ProviderType.S3_COMPATIBLE) {
            return new S3CompatibleProvider(
                    cfg,
                    secretStore.getSecret(cfg.vaultId, VaultSecretStore.KEY_S3_ACCESS_KEY),
                    secretStore.getSecret(cfg.vaultId, VaultSecretStore.KEY_S3_SECRET_KEY)
            );
        }
        if (cfg.provider == SyncModels.ProviderType.WEBDAV) {
            return new WebDavProvider(
                    cfg,
                    secretStore.getSecret(cfg.vaultId, VaultSecretStore.KEY_WEBDAV_USER),
                    secretStore.getSecret(cfg.vaultId, VaultSecretStore.KEY_WEBDAV_PASSWORD)
            );
        }
        return new GoogleDriveProvider(
                cfg,
                new GoogleDriveProvider.TokenProvider() {
                    @Override
                    public String getAccessToken() throws Exception {
                        return driveOAuth.getValidAccessToken(cfg.vaultId, cfg.driveClientId);
                    }
                },
                new GoogleDriveProvider.FileIdListener() {
                    @Override
                    public void onFileCreated(String fileId) {
                        SyncModels.VaultSyncConfig latest = configStore.getById(cfg.vaultId);
                        if (latest != null) {
                            latest.driveFileId = fileId;
                            configStore.updateConfig(latest);
                        }
                    }
                }
        );
    }

    public SyncModels.SyncOutcome syncVault(String vaultId, final byte[] passwordUtf8, final byte[] keyfile32) {
        SyncModels.VaultSyncConfig cfg = configStore.getById(vaultId);
        if (cfg == null) return SyncModels.SyncOutcome.error("Config not found");
        CloudStorageProvider provider;
        try {
            provider = buildProvider(cfg);
        } catch (Exception e) {
            cfg.syncState = SyncModels.SyncState.ERROR;
            cfg.lastError = e.getMessage();
            configStore.updateConfig(cfg);
            return SyncModels.SyncOutcome.error(e.getMessage());
        }
        CloudSyncEngine.DatabaseMerger merger = null;
        if (passwordUtf8 != null || keyfile32 != null) {
            merger = new CloudSyncEngine.DatabaseMerger() {
                @Override
                public void merge(File localFile, File remoteFile, File mergedOut) throws Exception {
                    KdbxDatabase loc = KdbxCodec.read(readAll(localFile), passwordUtf8, keyfile32);
                    KdbxDatabase rem = KdbxCodec.read(readAll(remoteFile), passwordUtf8, keyfile32);
                    KdbxMerger.mergeInto(loc, rem);
                    byte[] bytes = KdbxCodec.write(loc, passwordUtf8, keyfile32);
                    AtomicVaultStorage.writeBytesAtomically(mergedOut, bytes, null, null, true);
                }
            };
        }
        SyncModels.SyncOutcome outcome = engine.sync(
                cfg, managedVaultFile(cfg), provider, snapshotsFor(vaultId),
                tmpDir, conflictsDir, configStore, merger
        );
        notifyIfAlert(cfg, outcome);
        return outcome;
    }

    public SyncModels.SyncOutcome reupload(String vaultId) {
        SyncModels.VaultSyncConfig cfg = configStore.getById(vaultId);
        if (cfg == null) return SyncModels.SyncOutcome.error("Config not found");
        SyncModels.SyncOutcome outcome = engine.reuploadAfterRemoteMissing(
                cfg, managedVaultFile(cfg), buildProvider(cfg), configStore
        );
        notifyIfAlert(cfg, outcome);
        return outcome;
    }

    public File[] listConflictFiles() {
        File[] files = conflictsDir.listFiles();
        if (files == null) return new File[0];
        java.util.List<File> out = new java.util.ArrayList<File>();
        for (File f : files) {
            if (f.isFile() && f.getName().toLowerCase().endsWith(".kdbx")) out.add(f);
        }
        File[] arr = out.toArray(new File[0]);
        Arrays.sort(arr, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return Long.compare(b.lastModified(), a.lastModified());
            }
        });
        return arr;
    }

    public void notifyIfAlert(SyncModels.VaultSyncConfig cfg, SyncModels.SyncOutcome outcome) {
        if (outcome.kind == SyncModels.SyncOutcome.Kind.REMOTE_MISSING) {
            sendNotif(101,
                    appContext.getString(R.string.cs_notif_missing_t),
                    appContext.getString(R.string.cs_notif_missing_b, cfg.displayName));
        } else if (outcome.kind == SyncModels.SyncOutcome.Kind.CONFLICT_SAVED && outcome.conflictFile != null) {
            sendNotif(102,
                    appContext.getString(R.string.cs_notif_conflict_t),
                    appContext.getString(R.string.cs_notif_conflict_b, outcome.conflictFile.getName()));
        }
    }

    private void ensureChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) appContext.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                NotificationChannel ch = new NotificationChannel(
                        CHANNEL_ID, appContext.getString(R.string.cs_notif_channel), NotificationManager.IMPORTANCE_HIGH);
                nm.createNotificationChannel(ch);
            }
        }
    }

    private void sendNotif(int id, String title, String body) {
        try {
            NotificationManager nm = (NotificationManager) appContext.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            Intent intent = new Intent(appContext, SettingsActivity.class);
            intent.putExtra(SettingsActivity.EXTRA_PANEL, SettingsActivity.PANEL_CLOUD);
            intent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
            PendingIntent pi = PendingIntent.getActivity(appContext, id, intent, flags);

            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(appContext, CHANNEL_ID)
                    : new Notification.Builder(appContext);
            b.setSmallIcon(R.drawable.ic_launcher)
                    .setContentTitle(title)
                    .setContentText(body)
                    .setStyle(new Notification.BigTextStyle().bigText(body))
                    .setAutoCancel(true)
                    .setContentIntent(pi);
            nm.notify(id, b.build());
        } catch (SecurityException ignored) {}
    }

    private static byte[] readAll(File f) throws IOException {
        FileInputStream in = new FileInputStream(f);
        try {
            byte[] out = new byte[(int) f.length()];
            int off = 0, r;
            while (off < out.length && (r = in.read(out, off, out.length - off)) > 0) off += r;
            return out;
        } finally {
            in.close();
        }
    }
}
