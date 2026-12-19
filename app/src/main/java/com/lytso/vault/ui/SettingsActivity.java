/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * Unified single-Activity Settings with native horizontal sliding panels:
 * Root -> Cloud Sync / Appearance / Security / Snapshots / Conflicts / About.
 */
package com.lytso.vault.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.lytso.vault.R;
import com.lytso.vault.cloudsync.CloudSyncManager;
import com.lytso.vault.cloudsync.GoogleDriveProvider;
import com.lytso.vault.cloudsync.SyncModels;
import com.lytso.vault.cloudsync.VaultSecretStore;
import com.lytso.vault.core.AppPrefs;
import com.lytso.vault.core.VaultSession;

import java.io.File;
import java.text.DateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public final class SettingsActivity extends Activity {
    public static final String EXTRA_PANEL = "panel";
    public static final int PANEL_ROOT = 0;
    public static final int PANEL_CLOUD = 1;
    public static final int PANEL_APPEARANCE = 2;
    public static final int PANEL_SECURITY = 3;
    public static final int PANEL_ABOUT = 4;

    private static final int REQ_IMPORT_KDBX = 401;

    private VaultTheme theme;
    private FrameLayout panelHost;
    private TextView titleTv;
    private int currentPanel = PANEL_ROOT;
    private CloudSyncManager cs;
    private String lastVersioningMsg;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        cs = CloudSyncManager.getInstance(this);
        currentPanel = getIntent().getIntExtra(EXTRA_PANEL, PANEL_ROOT);
        buildShell();
        showPanel(currentPanel, false, false);
        handleOAuth(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent.hasExtra(EXTRA_PANEL)) {
            showPanel(intent.getIntExtra(EXTRA_PANEL, PANEL_ROOT), true, false);
        }
        handleOAuth(intent);
    }

    private void handleOAuth(Intent intent) {
        final Uri data = intent != null ? intent.getData() : null;
        if (data == null || !"com.lytso.vault".equals(data.getScheme()) || !"oauth2redirect".equals(data.getHost())) return;
        intent.setData(null);
        final SyncModels.VaultSyncConfig cfg = cs.getOrCreatePrimaryConfig();
        if (cfg.driveClientId == null || cfg.driveClientId.trim().isEmpty()) return;
        showPanel(PANEL_CLOUD, false, false);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    cs.driveOAuth.handleRedirect(cfg.vaultId, cfg.driveClientId, data);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(SettingsActivity.this, R.string.cs_drive_connected, Toast.LENGTH_SHORT).show();
                            showPanel(PANEL_CLOUD, false, false);
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(SettingsActivity.this, String.valueOf(e.getMessage()), Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        }).start();
    }

    private void buildShell() {
        theme = VaultTheme.apply(this);
        LinearLayout root = UiKit.vbox(this);

        LinearLayout bar = UiKit.hbox(this);
        bar.setPadding(UiKit.dp(this, 8), UiKit.dp(this, 10), UiKit.dp(this, 16), UiKit.dp(this, 10));
        VectorIconView back = new VectorIconView(this, VectorIconView.ICON_BACK, theme.text);
        back.setPadding(UiKit.dp(this, 8), UiKit.dp(this, 8), UiKit.dp(this, 8), UiKit.dp(this, 8));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(UiKit.dp(this, 40), UiKit.dp(this, 40));
        bp.rightMargin = UiKit.dp(this, 4);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onBackPressed(); }
        });
        bar.addView(back, bp);
        titleTv = UiKit.text(this, getString(R.string.settings_title), 19, theme.text, true);
        bar.addView(titleTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(bar);
        root.addView(UiKit.divider(this, theme));

        panelHost = new FrameLayout(this);
        root.addView(panelHost, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        UiKit.attachRoot(this, root, theme);
    }

    private void showPanel(int panel, boolean animate, boolean back) {
        currentPanel = panel;
        switch (panel) {
            case PANEL_CLOUD: titleTv.setText(R.string.set_cloud_sync); break;
            case PANEL_APPEARANCE: titleTv.setText(R.string.set_appearance); break;
            case PANEL_SECURITY: titleTv.setText(R.string.set_security); break;
            case PANEL_ABOUT: titleTv.setText(R.string.set_about); break;
            default: titleTv.setText(R.string.settings_title); break;
        }
        final View next = buildPanel(panel);
        if (!animate || panelHost.getChildCount() == 0) {
            panelHost.removeAllViews();
            panelHost.addView(next, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            return;
        }
        final View prev = panelHost.getChildAt(0);
        float width = panelHost.getWidth() > 0 ? panelHost.getWidth() : getResources().getDisplayMetrics().widthPixels;
        next.setTranslationX(back ? -width * 0.35f : width);
        panelHost.addView(next, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        next.animate().translationX(0f).setDuration(200).start();
        prev.animate().translationX(back ? width : -width * 0.35f).setDuration(200).withEndAction(new Runnable() {
            @Override
            public void run() { panelHost.removeView(prev); }
        }).start();
    }

    private View buildPanel(int panel) {
        ScrollView scroll = new ScrollView(this);
        LinearLayout body = UiKit.vbox(this);
        body.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 10), UiKit.dp(this, 16), UiKit.dp(this, 28));
        if (panel == PANEL_CLOUD) buildCloudPanel(body);
        else if (panel == PANEL_APPEARANCE) buildAppearancePanel(body);
        else if (panel == PANEL_SECURITY) buildSecurityPanel(body);
        else if (panel == PANEL_ABOUT) buildAboutPanel(body);
        else buildRootPanel(body);
        scroll.addView(body);
        return scroll;
    }

    private void buildRootPanel(LinearLayout body) {
        SyncModels.VaultSyncConfig cfg = cs.getOrCreatePrimaryConfig();
        body.addView(navRow(VectorIconView.ICON_CLOUD, getString(R.string.set_cloud_sync),
                stateText(cfg.syncState), theme.accent, new View.OnClickListener() {
                    @Override public void onClick(View v) { showPanel(PANEL_CLOUD, true, false); }
                }));
        body.addView(navRow(VectorIconView.ICON_EDIT, getString(R.string.set_appearance),
                getString(VaultTheme.THEME_NAME_RES[Math.max(0, Math.min(4, AppPrefs.getThemeIndex(this)))]),
                theme.secondary, new View.OnClickListener() {
                    @Override public void onClick(View v) { showPanel(PANEL_APPEARANCE, true, false); }
                }));
        body.addView(navRow(VectorIconView.ICON_SHIELD, getString(R.string.set_security),
                AppPrefs.isFlagSecure(this) ? "FLAG_SECURE • " + getString(R.string.set_auto_save) : getString(R.string.set_auto_save),
                theme.accent, new View.OnClickListener() {
                    @Override public void onClick(View v) { showPanel(PANEL_SECURITY, true, false); }
                }));
        body.addView(navRow(VectorIconView.ICON_LOCK, getString(R.string.set_about),
                "LytsoVault 2.0.0", theme.textDim, new View.OnClickListener() {
                    @Override public void onClick(View v) { showPanel(PANEL_ABOUT, true, false); }
                }));
    }

    private View navRow(int icon, String title, String sub, int iconColor, View.OnClickListener onClick) {
        LinearLayout card = UiKit.card(this, theme, true);
        LinearLayout row = UiKit.hbox(this);
        VectorIconView iv = new VectorIconView(this, icon, iconColor);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(UiKit.dp(this, 22), UiKit.dp(this, 22));
        lp.rightMargin = UiKit.dp(this, 12);
        row.addView(iv, lp);
        LinearLayout txt = UiKit.vbox(this);
        txt.addView(UiKit.text(this, title, 15.5f, theme.text, true));
        txt.addView(UiKit.mono(this, sub, 11f, theme.textDim, false));
        row.addView(txt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        VectorIconView ch = new VectorIconView(this, VectorIconView.ICON_CHEVRON, theme.textDim);
        row.addView(ch, new LinearLayout.LayoutParams(UiKit.dp(this, 16), UiKit.dp(this, 16)));
        card.addView(row);
        card.setOnClickListener(onClick);
        card.setLayoutParams(UiKit.matchWrap(0, UiKit.dp(this, 10)));
        return card;
    }

    private void buildAppearancePanel(LinearLayout body) {
        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.set_theme)));
        for (int i = 0; i < VaultTheme.THEME_NAME_RES.length; i++) {
            final int idx = i;
            boolean sel = AppPrefs.getThemeIndex(this) == i;
            LinearLayout card = UiKit.card(this, theme, true);
            LinearLayout row = UiKit.hbox(this);
            row.addView(UiKit.text(this, getString(VaultTheme.THEME_NAME_RES[i]), 14.5f,
                    sel ? theme.accent : theme.text, sel),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (sel) {
                row.addView(new VectorIconView(this, VectorIconView.ICON_CHECK, theme.accent),
                        new LinearLayout.LayoutParams(UiKit.dp(this, 20), UiKit.dp(this, 20)));
            }
            card.addView(row);
            card.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    AppPrefs.setThemeIndex(SettingsActivity.this, idx);
                    recreateWithPanel(PANEL_APPEARANCE);
                }
            });
            body.addView(card, UiKit.matchWrap(0, UiKit.dp(this, 8)));
        }

        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.set_brightness)));
        int[] bLabels = { R.string.set_bright_system, R.string.set_bright_dark, R.string.set_bright_light };
        for (int i = 0; i < bLabels.length; i++) {
            final int b = i;
            boolean sel = AppPrefs.getBrightness(this) == i;
            LinearLayout card = UiKit.card(this, theme, true);
            LinearLayout row = UiKit.hbox(this);
            row.addView(UiKit.text(this, getString(bLabels[i]), 14.5f, sel ? theme.accent : theme.text, sel),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (sel) row.addView(new VectorIconView(this, VectorIconView.ICON_CHECK, theme.accent),
                    new LinearLayout.LayoutParams(UiKit.dp(this, 20), UiKit.dp(this, 20)));
            card.addView(row);
            card.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    AppPrefs.setBrightness(SettingsActivity.this, b);
                    recreateWithPanel(PANEL_APPEARANCE);
                }
            });
            body.addView(card, UiKit.matchWrap(0, UiKit.dp(this, 8)));
        }
    }

    private void buildSecurityPanel(LinearLayout body) {
        body.addView(switchCard(getString(R.string.set_auto_save), AppPrefs.isAutoSave(this),
                new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(CompoundButton b, boolean v) { AppPrefs.setAutoSave(SettingsActivity.this, v); }
                }));
        body.addView(switchCard(getString(R.string.set_flag_secure), AppPrefs.isFlagSecure(this),
                new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                        AppPrefs.setFlagSecure(SettingsActivity.this, v);
                        VaultTheme.apply(SettingsActivity.this);
                    }
                }));

        final int[] lockOpts = { 60, 300, 900, 1800, 0 };
        final String[] lockLabels = {
            getString(R.string.set_minutes, 1), getString(R.string.set_minutes, 5),
            getString(R.string.set_minutes, 15), getString(R.string.set_minutes, 30), getString(R.string.set_never)
        };
        body.addView(choiceCard(getString(R.string.set_lock_timeout),
                formatSeconds(AppPrefs.getLockTimeoutSec(this)), lockLabels, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        AppPrefs.setLockTimeoutSec(SettingsActivity.this, lockOpts[w]);
                        showPanel(PANEL_SECURITY, false, false);
                    }
                }));

        final int[] clipOpts = { 15, 30, 60, 120, 0 };
        final String[] clipLabels = {
            getString(R.string.set_seconds, 15), getString(R.string.set_seconds, 30),
            getString(R.string.set_seconds, 60), getString(R.string.set_minutes, 2), getString(R.string.set_never)
        };
        body.addView(choiceCard(getString(R.string.set_clip_timeout),
                formatSeconds(AppPrefs.getClipboardClearSec(this)), clipLabels, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        AppPrefs.setClipboardClearSec(SettingsActivity.this, clipOpts[w]);
                        showPanel(PANEL_SECURITY, false, false);
                    }
                }));
    }

    private void buildAboutPanel(LinearLayout body) {
        LinearLayout card = UiKit.card(this, theme, false);
        card.addView(UiKit.text(this, getString(R.string.set_about_body, "2.0.0"), 14f, theme.text, false));
        body.addView(card, UiKit.matchWrap(0, 0));
    }

    private void buildCloudPanel(LinearLayout body) {
        final SyncModels.VaultSyncConfig cfg = cs.getOrCreatePrimaryConfig();
        final File local = cs.managedVaultFile(cfg);
        final int snapCount = cs.snapshotsFor(cfg.vaultId).listSnapshots().size();
        final File[] conflicts = cs.listConflictFiles();

        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.cs_cat_status)));
        LinearLayout status = UiKit.card(this, theme, false);
        status.addView(UiKit.mono(this, "● " + stateText(cfg.syncState), 13.5f,
                cfg.syncState == SyncModels.SyncState.SYNCED || cfg.syncState == SyncModels.SyncState.MERGED
                        ? theme.secondary : cfg.syncState == SyncModels.SyncState.ERROR ? theme.danger : theme.accent, true));
        String last = cfg.lastSyncedAt > 0
                ? DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM, Locale.getDefault()).format(new Date(cfg.lastSyncedAt))
                : getString(R.string.cs_none);
        status.addView(UiKit.mono(this, getString(R.string.cs_last_sync, last), 11, theme.textDim, false));
        String etag = cfg.lastEtag != null ? cfg.lastEtag.substring(0, Math.min(12, cfg.lastEtag.length())) : getString(R.string.cs_none);
        String sha = cfg.lastSha256 != null ? cfg.lastSha256.substring(0, Math.min(12, cfg.lastSha256.length())) : getString(R.string.cs_none);
        status.addView(UiKit.mono(this, getString(R.string.cs_integrity, etag, sha), 10.5f, theme.textDim, false));
        if (cfg.lastError != null && !cfg.lastError.isEmpty()) {
            status.addView(UiKit.mono(this, getString(R.string.cs_note, cfg.lastError), 10.5f, theme.warn, false));
        }
        status.addView(UiKit.mono(this, local.exists()
                ? getString(R.string.cs_local_info, local.getName(), local.length())
                : getString(R.string.cs_no_local), 10.5f, theme.textDim, false),
                UiKit.matchWrap(UiKit.dp(this, 6), 0));
        body.addView(status, UiKit.matchWrap(0, UiKit.dp(this, 10)));

        // Action buttons
        LinearLayout actions = UiKit.hbox(this);
        Button btnSync = UiKit.primaryBtn(this, theme, getString(R.string.btn_sync_now));
        LinearLayout.LayoutParams a1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        a1.rightMargin = UiKit.dp(this, 8);
        btnSync.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { runSync(cfg); }
        });
        Button btnImp = UiKit.secondaryBtn(this, theme, getString(R.string.btn_import_vault));
        btnImp.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                startActivityForResult(i, REQ_IMPORT_KDBX);
            }
        });
        actions.addView(btnSync, a1);
        actions.addView(btnImp, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        body.addView(actions, UiKit.matchWrap(0, UiKit.dp(this, 8)));

        Button btnSnaps = UiKit.secondaryBtn(this, theme, getString(R.string.cs_snaps_btn, snapCount));
        btnSnaps.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showSnapshots(cfg); }
        });
        body.addView(btnSnaps, UiKit.matchWrap(0, UiKit.dp(this, 8)));

        if (conflicts.length > 0) {
            Button btnConf = UiKit.secondaryBtn(this, theme, getString(R.string.cs_conflicts_btn, conflicts.length));
            btnConf.setTextColor(theme.warn);
            btnConf.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { showConflicts(conflicts); }
            });
            body.addView(btnConf, UiKit.matchWrap(0, UiKit.dp(this, 8)));
        }

        if (cfg.syncState == SyncModels.SyncState.REMOTE_MISSING) {
            Button btnRe = UiKit.primaryBtn(this, theme, getString(R.string.btn_reupload));
            btnRe.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { confirmReupload(cfg); }
            });
            body.addView(btnRe, UiKit.matchWrap(0, UiKit.dp(this, 8)));
        }

        // Provider setup
        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.cs_cat_provider)));
        final String[] provLabels = { "S3 / Cloudflare R2 / MinIO", "WebDAV (Nextcloud / NAS)", "Google Drive (drive.file)" };
        body.addView(choiceCard(getString(R.string.cs_provider), provLabels[cfg.provider.ordinal()], provLabels,
                new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        cfg.provider = SyncModels.ProviderType.values()[w];
                        cs.configStore.updateConfig(cfg);
                        showPanel(PANEL_CLOUD, false, false);
                    }
                }));
        body.addView(textFieldCard(getString(R.string.cs_label), cfg.displayName, false, new TextCommit() {
            @Override public void onCommit(String val) { cfg.displayName = val.isEmpty() ? "Primary" : val; cs.configStore.updateConfig(cfg); }
        }));
        body.addView(textFieldCard(getString(R.string.cs_remote_path), cfg.remotePath, false, new TextCommit() {
            @Override public void onCommit(String val) { cfg.remotePath = val.isEmpty() ? "vault.kdbx" : val; cs.configStore.updateConfig(cfg); }
        }));

        if (cfg.provider == SyncModels.ProviderType.S3_COMPATIBLE) {
            final SyncModels.S3Preset[] presets = SyncModels.S3Preset.values();
            final String[] pNames = new String[presets.length];
            for (int i = 0; i < presets.length; i++) pNames[i] = presets[i].displayName;
            body.addView(choiceCard(getString(R.string.cs_s3_preset), cfg.s3Preset.displayName, pNames,
                    new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d, int w) {
                            cfg.s3Preset = presets[w];
                            cfg.s3Region = presets[w].defaultRegion;
                            cfg.s3ForcePathStyle = presets[w].defaultForcePathStyle;
                            cs.configStore.updateConfig(cfg);
                            showPanel(PANEL_CLOUD, false, false);
                        }
                    }));
            body.addView(textFieldCard(getString(R.string.cs_s3_endpoint), cfg.s3Endpoint, false, new TextCommit() {
                @Override public void onCommit(String v) { cfg.s3Endpoint = v; cs.configStore.updateConfig(cfg); }
            }));
            body.addView(textFieldCard(getString(R.string.cs_s3_region), cfg.s3Region, false, new TextCommit() {
                @Override public void onCommit(String v) { cfg.s3Region = v.isEmpty() ? cfg.s3Preset.defaultRegion : v; cs.configStore.updateConfig(cfg); }
            }));
            body.addView(textFieldCard(getString(R.string.cs_s3_bucket), cfg.s3Bucket, false, new TextCommit() {
                @Override public void onCommit(String v) { cfg.s3Bucket = v; cs.configStore.updateConfig(cfg); }
            }));
            body.addView(textFieldCard(getString(R.string.cs_s3_access),
                    cs.secretStore.getSecret(cfg.vaultId, VaultSecretStore.KEY_S3_ACCESS_KEY), false, new TextCommit() {
                        @Override public void onCommit(String v) { cs.secretStore.putSecret(cfg.vaultId, VaultSecretStore.KEY_S3_ACCESS_KEY, v); }
                    }));
            body.addView(textFieldCard(getString(R.string.cs_s3_secret),
                    cs.secretStore.getSecret(cfg.vaultId, VaultSecretStore.KEY_S3_SECRET_KEY), true, new TextCommit() {
                        @Override public void onCommit(String v) { cs.secretStore.putSecret(cfg.vaultId, VaultSecretStore.KEY_S3_SECRET_KEY, v); }
                    }));
            body.addView(switchCard(getString(R.string.cs_s3_path_style), cfg.s3ForcePathStyle,
                    new CompoundButton.OnCheckedChangeListener() {
                        @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                            cfg.s3ForcePathStyle = v;
                            cs.configStore.updateConfig(cfg);
                        }
                    }));
            Button btnVer = UiKit.secondaryBtn(this, theme, getString(R.string.btn_check_versioning));
            btnVer.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { checkVersioning(cfg); }
            });
            body.addView(btnVer, UiKit.matchWrap(0, UiKit.dp(this, 6)));
            if (lastVersioningMsg != null) {
                body.addView(UiKit.mono(this, lastVersioningMsg, 11f, theme.accent, false),
                        UiKit.matchWrap(0, UiKit.dp(this, 8)));
            }
        } else if (cfg.provider == SyncModels.ProviderType.WEBDAV) {
            body.addView(textFieldCard(getString(R.string.cs_dav_url), cfg.webdavBaseUrl, false, new TextCommit() {
                @Override public void onCommit(String v) { cfg.webdavBaseUrl = v; cs.configStore.updateConfig(cfg); }
            }));
            body.addView(textFieldCard(getString(R.string.cs_dav_user),
                    cs.secretStore.getSecret(cfg.vaultId, VaultSecretStore.KEY_WEBDAV_USER), false, new TextCommit() {
                        @Override public void onCommit(String v) { cs.secretStore.putSecret(cfg.vaultId, VaultSecretStore.KEY_WEBDAV_USER, v); }
                    }));
            body.addView(textFieldCard(getString(R.string.cs_dav_pass),
                    cs.secretStore.getSecret(cfg.vaultId, VaultSecretStore.KEY_WEBDAV_PASSWORD), true, new TextCommit() {
                        @Override public void onCommit(String v) { cs.secretStore.putSecret(cfg.vaultId, VaultSecretStore.KEY_WEBDAV_PASSWORD, v); }
                    }));
        } else {
            body.addView(textFieldCard(getString(R.string.cs_drive_client_id), cfg.driveClientId, false, new TextCommit() {
                @Override public void onCommit(String v) { cfg.driveClientId = v; cs.configStore.updateConfig(cfg); }
            }));
            Button btnConn = UiKit.primaryBtn(this, theme, cs.driveOAuth.isConnected(cfg.vaultId)
                    ? getString(R.string.cs_drive_connected) : getString(R.string.btn_drive_connect));
            btnConn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (cfg.driveClientId == null || cfg.driveClientId.trim().isEmpty()) {
                        Toast.makeText(SettingsActivity.this, R.string.cs_drive_missing_id, Toast.LENGTH_LONG).show();
                        return;
                    }
                    try { cs.driveOAuth.launchAuthorization(SettingsActivity.this, cfg.vaultId, cfg.driveClientId); }
                    catch (Exception e) { Toast.makeText(SettingsActivity.this, String.valueOf(e.getMessage()), Toast.LENGTH_LONG).show(); }
                }
            });
            body.addView(btnConn, UiKit.matchWrap(0, UiKit.dp(this, 8)));
            Button btnFolder = UiKit.secondaryBtn(this, theme, getString(R.string.btn_drive_folder) + ": " + cfg.driveFolderId);
            btnFolder.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { pickDriveFolder(cfg); }
            });
            body.addView(btnFolder, UiKit.matchWrap(0, UiKit.dp(this, 8)));
            body.addView(textFieldCard(getString(R.string.cs_drive_file_id), cfg.driveFileId, false, new TextCommit() {
                @Override public void onCommit(String v) { cfg.driveFileId = v; cs.configStore.updateConfig(cfg); }
            }));
        }

        // Safety switches
        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.cs_cat_safety)));
        body.addView(switchCard(getString(R.string.cs_auto_sync), cfg.autoSyncEnabled,
                new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(CompoundButton b, boolean v) { cfg.autoSyncEnabled = v; cs.configStore.updateConfig(cfg); }
                }));
        body.addView(switchCard(getString(R.string.cs_auto_pull), cfg.autoPullOnOpen,
                new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(CompoundButton b, boolean v) { cfg.autoPullOnOpen = v; cs.configStore.updateConfig(cfg); }
                }));
        if (cfg.provider != SyncModels.ProviderType.GOOGLE_DRIVE) {
            body.addView(switchCard(getString(R.string.cs_allow_http), cfg.allowInsecureHttp,
                    new CompoundButton.OnCheckedChangeListener() {
                        @Override public void onCheckedChanged(CompoundButton b, boolean v) { cfg.allowInsecureHttp = v; cs.configStore.updateConfig(cfg); }
                    }));
        }
    }

    private interface TextCommit { void onCommit(String value); }

    private View textFieldCard(final String label, final String current, final boolean secret, final TextCommit commit) {
        LinearLayout card = UiKit.card(this, theme, true);
        card.addView(UiKit.mono(this, label, 10.5f, theme.accent, true));
        String display = (current == null || current.isEmpty()) ? getString(R.string.cs_not_set)
                : secret ? getString(R.string.cs_secret_set) : current;
        card.addView(UiKit.mono(this, display, 12.5f, (current == null || current.isEmpty()) ? theme.textDim : theme.text, false));
        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final EditText et = UiKit.input(SettingsActivity.this, theme, label, true);
                if (secret) et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
                et.setText(current == null ? "" : current);
                LinearLayout w = UiKit.vbox(SettingsActivity.this);
                int p = UiKit.dp(SettingsActivity.this, 18);
                w.setPadding(p, UiKit.dp(SettingsActivity.this, 8), p, 0);
                w.addView(et);
                new AlertDialog.Builder(SettingsActivity.this, theme.isDark ? android.R.style.Theme_DeviceDefault_Dialog_Alert : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                        .setTitle(label)
                        .setView(w)
                        .setPositiveButton(R.string.btn_save, new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int w2) {
                                commit.onCommit(et.getText().toString().trim());
                                showPanel(PANEL_CLOUD, false, false);
                            }
                        })
                        .setNegativeButton(R.string.btn_cancel, null)
                        .show();
            }
        });
        card.setLayoutParams(UiKit.matchWrap(0, UiKit.dp(this, 8)));
        return card;
    }

    private View choiceCard(final String title, String value, final String[] options, final DialogInterface.OnClickListener onPick) {
        LinearLayout card = UiKit.card(this, theme, true);
        card.addView(UiKit.mono(this, title, 10.5f, theme.accent, true));
        card.addView(UiKit.text(this, value, 14f, theme.text, false));
        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                new AlertDialog.Builder(SettingsActivity.this, theme.isDark ? android.R.style.Theme_DeviceDefault_Dialog_Alert : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                        .setTitle(title)
                        .setItems(options, onPick)
                        .show();
            }
        });
        card.setLayoutParams(UiKit.matchWrap(0, UiKit.dp(this, 8)));
        return card;
    }

    private View switchCard(String label, boolean checked, CompoundButton.OnCheckedChangeListener listener) {
        LinearLayout card = UiKit.card(this, theme, false);
        CheckBox cb = new CheckBox(this);
        cb.setText(label);
        cb.setTextColor(theme.text);
        cb.setChecked(checked);
        cb.setOnCheckedChangeListener(listener);
        card.addView(cb);
        card.setLayoutParams(UiKit.matchWrap(0, UiKit.dp(this, 8)));
        return card;
    }

    private void runSync(final SyncModels.VaultSyncConfig cfg) {
        Toast.makeText(this, R.string.cs_state_syncing, Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override
            public void run() {
                byte[] pw = VaultSession.passwordCopy();
                byte[] kf = VaultSession.keyfileCopy();
                final SyncModels.SyncOutcome out = cs.syncVault(cfg.vaultId, pw, kf);
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        Toast.makeText(SettingsActivity.this, formatOutcome(out), Toast.LENGTH_LONG).show();
                        showPanel(PANEL_CLOUD, false, false);
                    }
                });
            }
        }).start();
    }

    private void checkVersioning(final SyncModels.VaultSyncConfig cfg) {
        lastVersioningMsg = getString(R.string.cs_ver_checking);
        showPanel(PANEL_CLOUD, false, false);
        new Thread(new Runnable() {
            @Override
            public void run() {
                final SyncModels.VersioningStatus st = cs.buildProvider(cfg).checkVersioning();
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (st == SyncModels.VersioningStatus.ENABLED) lastVersioningMsg = getString(R.string.cs_ver_on);
                        else if (st == SyncModels.VersioningStatus.DISABLED_OR_SUSPENDED) lastVersioningMsg = getString(R.string.cs_ver_off);
                        else lastVersioningMsg = getString(R.string.cs_ver_unknown);
                        showPanel(PANEL_CLOUD, false, false);
                    }
                });
            }
        }).start();
    }

    private void confirmReupload(final SyncModels.VaultSyncConfig cfg) {
        new AlertDialog.Builder(this, theme.isDark ? android.R.style.Theme_DeviceDefault_Dialog_Alert : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                .setMessage(R.string.cs_reupload_confirm)
                .setPositiveButton(R.string.btn_reupload, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        new Thread(new Runnable() {
                            @Override public void run() {
                                final SyncModels.SyncOutcome out = cs.reupload(cfg.vaultId);
                                runOnUiThread(new Runnable() {
                                    @Override public void run() {
                                        Toast.makeText(SettingsActivity.this, formatOutcome(out), Toast.LENGTH_LONG).show();
                                        showPanel(PANEL_CLOUD, false, false);
                                    }
                                });
                            }
                        }).start();
                    }
                })
                .setNegativeButton(R.string.btn_cancel, null)
                .show();
    }

    private void showSnapshots(final SyncModels.VaultSyncConfig cfg) {
        final List<SyncModels.SnapshotMeta> snaps = cs.snapshotsFor(cfg.vaultId).listSnapshots();
        if (snaps.isEmpty()) {
            Toast.makeText(this, R.string.cs_no_snaps, Toast.LENGTH_SHORT).show();
            return;
        }
        DateFormat df = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM, Locale.getDefault());
        String[] labels = new String[snaps.size()];
        for (int i = 0; i < snaps.size(); i++) {
            SyncModels.SnapshotMeta m = snaps.get(i);
            labels[i] = "#" + m.index + " • " + df.format(new Date(m.timestampMs)) + " • " + m.sizeBytes + " B (" + m.reason + ")";
        }
        new AlertDialog.Builder(this, theme.isDark ? android.R.style.Theme_DeviceDefault_Dialog_Alert : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                .setTitle(R.string.set_snapshots)
                .setItems(labels, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        final SyncModels.SnapshotMeta sel = snaps.get(w);
                        new AlertDialog.Builder(SettingsActivity.this, theme.isDark ? android.R.style.Theme_DeviceDefault_Dialog_Alert : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                                .setMessage(getString(R.string.cs_restore_confirm, sel.index))
                                .setPositiveButton(R.string.btn_restore, new DialogInterface.OnClickListener() {
                                    @Override public void onClick(DialogInterface d2, int w2) {
                                        try {
                                            cs.snapshotsFor(cfg.vaultId).restoreSnapshot(sel.index, cs.managedVaultFile(cfg));
                                            Toast.makeText(SettingsActivity.this, R.string.cs_restored, Toast.LENGTH_SHORT).show();
                                            showPanel(PANEL_CLOUD, false, false);
                                        } catch (Exception e) {
                                            Toast.makeText(SettingsActivity.this, String.valueOf(e.getMessage()), Toast.LENGTH_LONG).show();
                                        }
                                    }
                                })
                                .setNegativeButton(R.string.btn_cancel, null)
                                .show();
                    }
                }).show();
    }

    private void showConflicts(final File[] conflicts) {
        String[] labels = new String[conflicts.length];
        for (int i = 0; i < conflicts.length; i++) {
            labels[i] = conflicts[i].getName() + " (" + conflicts[i].length() + " B)";
        }
        new AlertDialog.Builder(this, theme.isDark ? android.R.style.Theme_DeviceDefault_Dialog_Alert : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                .setTitle(R.string.set_conflicts)
                .setItems(labels, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        Intent i = new Intent(SettingsActivity.this, UnlockActivity.class);
                        i.setData(Uri.fromFile(conflicts[w]));
                        startActivity(i);
                        UiKit.slideForward(SettingsActivity.this);
                    }
                }).show();
    }

    private void pickDriveFolder(final SyncModels.VaultSyncConfig cfg) {
        if (!cs.driveOAuth.isConnected(cfg.vaultId)) {
            Toast.makeText(this, R.string.cs_drive_disconnected, Toast.LENGTH_SHORT).show();
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    GoogleDriveProvider p = (GoogleDriveProvider) cs.buildProvider(cfg);
                    final List<GoogleDriveProvider.FolderItem> folders = p.listVisibleFolders();
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            String[] names = new String[folders.size()];
                            for (int i = 0; i < folders.size(); i++) names[i] = folders.get(i).name;
                            new AlertDialog.Builder(SettingsActivity.this, theme.isDark ? android.R.style.Theme_DeviceDefault_Dialog_Alert : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                                    .setTitle(R.string.btn_drive_folder)
                                    .setItems(names, new DialogInterface.OnClickListener() {
                                        @Override public void onClick(DialogInterface d, int w) {
                                            cfg.driveFolderId = folders.get(w).id;
                                            cs.configStore.updateConfig(cfg);
                                            showPanel(PANEL_CLOUD, false, false);
                                        }
                                    }).show();
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override public void run() { Toast.makeText(SettingsActivity.this, String.valueOf(e.getMessage()), Toast.LENGTH_LONG).show(); }
                    });
                }
            }
        }).start();
    }

    @Override
    protected void onActivityResult(int reqCode, int resCode, Intent data) {
        super.onActivityResult(reqCode, resCode, data);
        if (reqCode == REQ_IMPORT_KDBX && resCode == RESULT_OK && data != null && data.getData() != null) {
            final Uri uri = data.getData();
            final SyncModels.VaultSyncConfig cfg = cs.getOrCreatePrimaryConfig();
            new Thread(new Runnable() {
                @Override public void run() {
                    try {
                        final File f = cs.importVault(uri, cfg);
                        runOnUiThread(new Runnable() {
                            @Override public void run() {
                                Toast.makeText(SettingsActivity.this, getString(R.string.cs_imported, f.getName()), Toast.LENGTH_LONG).show();
                                showPanel(PANEL_CLOUD, false, false);
                            }
                        });
                    } catch (final Exception e) {
                        runOnUiThread(new Runnable() {
                            @Override public void run() { Toast.makeText(SettingsActivity.this, String.valueOf(e.getMessage()), Toast.LENGTH_LONG).show(); }
                        });
                    }
                }
            }).start();
        }
    }

    private void recreateWithPanel(int panel) {
        Intent i = new Intent(this, SettingsActivity.class);
        i.putExtra(EXTRA_PANEL, panel);
        finish();
        overridePendingTransition(0, 0);
        startActivity(i);
        overridePendingTransition(0, 0);
    }

    private String formatSeconds(int sec) {
        if (sec <= 0) return getString(R.string.set_never);
        if (sec >= 60) return getString(R.string.set_minutes, sec / 60);
        return getString(R.string.set_seconds, sec);
    }

    private String stateText(SyncModels.SyncState s) {
        switch (s) {
            case SYNCING: return getString(R.string.cs_state_syncing);
            case SYNCED: return getString(R.string.cs_state_synced);
            case MERGED: return getString(R.string.cs_state_merged);
            case CONFLICT_SAVED: return getString(R.string.cs_state_conflict);
            case REMOTE_MISSING: return getString(R.string.cs_state_missing);
            case ERROR: return getString(R.string.cs_state_error);
            default: return getString(R.string.cs_state_idle);
        }
    }

    private String formatOutcome(SyncModels.SyncOutcome o) {
        switch (o.kind) {
            case UP_TO_DATE: return getString(R.string.cs_msg_uptodate);
            case UPLOADED: return getString(R.string.cs_msg_uploaded);
            case DOWNLOADED: return getString(R.string.cs_msg_downloaded);
            case MERGED: return getString(R.string.cs_msg_merged, o.attempts);
            case CONFLICT_SAVED: return getString(R.string.cs_msg_conflict, o.conflictFile != null ? o.conflictFile.getName() : "");
            case REMOTE_MISSING: return getString(R.string.cs_msg_missing);
            default: return getString(R.string.cs_msg_error, o.message == null ? "" : o.message);
        }
    }

    @Override
    public void onBackPressed() {
        if (currentPanel != PANEL_ROOT) {
            showPanel(PANEL_ROOT, true, true);
        } else {
            finish();
            UiKit.slideBack(this);
        }
    }
}
