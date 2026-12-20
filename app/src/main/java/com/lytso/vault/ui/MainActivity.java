/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * Entry screen: open vault, create new vault (full format/cipher/KDF picker),
 * manage recent vaults (pin default, rename label, remove, broken detection), shortcuts.
 */
package com.lytso.vault.ui;

import android.app.Activity;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.lytso.vault.R;
import com.lytso.vault.cloudsync.CloudSyncManager;
import com.lytso.vault.cloudsync.SyncModels;
import com.lytso.vault.core.AppPrefs;
import com.lytso.vault.core.RecentVaultsStore;
import com.lytso.vault.core.VaultSession;
import com.lytso.vault.crypto.Bytes;
import com.lytso.vault.kdbx.KdbxCodec;
import com.lytso.vault.kdbx.KdbxDatabase;

import java.io.File;
import java.io.OutputStream;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class MainActivity extends Activity {
    private static final int REQ_OPEN_KDBX = 101;
    private static final int REQ_CREATE_KDBX = 102;

    private VaultTheme theme;
    private UiKit.ProgressOverlay overlay;
    private KdbxDatabase pendingNewDb;
    private String pendingNewPw;
    private String pendingNewName;
    private final Set<String> attemptedHealUris = new HashSet<String>();

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(UiKit.wrapLocale(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (VaultSession.isUnlocked() && !VaultSession.checkTimeoutAndLock(this)) {
            UiKit.safeStart(this, new Intent(this, VaultActivity.class), true);
            return;
        }
        buildUi();
    }

    private void buildUi() {
        theme = VaultTheme.apply(this);
        FrameLayout outer = new FrameLayout(this);
        LinearLayout root = UiKit.vbox(this);

        LinearLayout trailing = UiKit.hbox(this);
        trailing.addView(UiKit.iconButton(this, VectorIconView.ICON_DICE, theme.textDim, 38, new View.OnClickListener() {
            @Override public void onClick(View v) {
                UiKit.safeStart(MainActivity.this, new Intent(MainActivity.this, GeneratorActivity.class), true);
            }
        }));
        View setBtn = UiKit.iconButton(this, VectorIconView.ICON_SETTINGS, theme.textDim, 38, new View.OnClickListener() {
            @Override public void onClick(View v) {
                UiKit.safeStart(MainActivity.this, new Intent(MainActivity.this, SettingsActivity.class), true);
            }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.leftMargin = UiKit.dp(this, 4);
        trailing.addView(setBtn, slp);
        root.addView(UiKit.topBar(this, theme, getString(R.string.app_name), false, trailing));
        root.addView(UiKit.divider(this, theme));

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = UiKit.vbox(this);
        body.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 14), UiKit.dp(this, 16), UiKit.dp(this, 24));

        // Hero card
        LinearLayout hero = UiKit.card(this, theme, false);
        LinearLayout heroRow = UiKit.hbox(this);
        VectorIconView shield = new VectorIconView(this, VectorIconView.ICON_SHIELD, theme.accent);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(UiKit.dp(this, 36), UiKit.dp(this, 36));
        sp.rightMargin = UiKit.dp(this, 12);
        heroRow.addView(shield, sp);
        LinearLayout ht = UiKit.vbox(this);
        ht.addView(UiKit.text(this, getString(R.string.hero_title), 17, theme.text, true));
        ht.addView(UiKit.mono(this, getString(R.string.hero_subtitle), 10.5f, theme.textDim, false));
        heroRow.addView(ht, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        hero.addView(heroRow);

        LinearLayout btnRow = UiKit.hbox(this);
        Button btnOpen = UiKit.primaryBtn(this, theme, getString(R.string.btn_open_vault));
        LinearLayout.LayoutParams p1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        p1.rightMargin = UiKit.dp(this, 10);
        btnOpen.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                UiKit.safeStartForResult(MainActivity.this, i, REQ_OPEN_KDBX, false);
            }
        });
        Button btnNew = UiKit.secondaryBtn(this, theme, getString(R.string.btn_new_vault));
        btnNew.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { startCreateFlow(); }
        });
        btnRow.addView(btnOpen, p1);
        btnRow.addView(btnNew, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        hero.addView(btnRow, UiKit.matchWrap(UiKit.dp(this, 14), 0));
        body.addView(hero, UiKit.matchWrap(0, UiKit.dp(this, 10)));

        // Cloud managed vault quick open
        try {
            CloudSyncManager cs = CloudSyncManager.getInstance(this);
            final SyncModels.VaultSyncConfig cfg = cs.getOrCreatePrimaryConfig();
            final File local = cs.managedVaultFile(cfg);
            if (local.exists()) {
                body.addView(UiKit.sectionLabel(this, theme, getString(R.string.cs_cat_status)));
                String label = cfg.displayName != null && !cfg.displayName.isEmpty() ? cfg.displayName : local.getName();
                String sub = cfg.syncState.name() + " • " + (local.length() / 1024) + " KB";
                body.addView(UiKit.actionRow(this, theme, VectorIconView.ICON_CLOUD, label, sub, theme.secondary,
                        new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                openUnlock(Uri.fromFile(local), label, "");
                            }
                        }));
            }
        } catch (Throwable ignored) {}

        // Quick tools
        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.label_tools)));
        LinearLayout tools = UiKit.hbox(this);
        Button bCloud = UiKit.secondaryBtn(this, theme, getString(R.string.nav_cloud_sync));
        LinearLayout.LayoutParams t1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        t1.rightMargin = UiKit.dp(this, 10);
        bCloud.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Intent i = new Intent(MainActivity.this, SettingsActivity.class);
                i.putExtra(SettingsActivity.EXTRA_PANEL, SettingsActivity.PANEL_CLOUD);
                UiKit.safeStart(MainActivity.this, i, true);
            }
        });
        Button bGen = UiKit.secondaryBtn(this, theme, getString(R.string.title_generator));
        bGen.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                UiKit.safeStart(MainActivity.this, new Intent(MainActivity.this, GeneratorActivity.class), true);
            }
        });
        tools.addView(bCloud, t1);
        tools.addView(bGen, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        body.addView(tools, UiKit.matchWrap(0, UiKit.dp(this, 10)));

        // Recent vaults (never open content:// streams synchronously on UI thread!)
        if (AppPrefs.showRecentFiles(this)) {
            List<RecentVaultsStore.Entry> recents = RecentVaultsStore.list(this);
            String defaultUri = AppPrefs.getDefaultDbUri(this);
            if (!recents.isEmpty()) {
                body.addView(UiKit.sectionLabel(this, theme, getString(R.string.label_recent_vaults)));
                DateFormat df = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, Locale.getDefault());
                final List<RecentVaultsStore.Entry> toHeal = new ArrayList<RecentVaultsStore.Entry>();
                for (final RecentVaultsStore.Entry r : recents) {
                    boolean fastExists = r.uri.startsWith("file://")
                            ? RecentVaultsStore.isAccessible(this, r.uri) : true;
                    boolean isDefault = r.uri.equals(defaultUri);
                    String displayLabel = r.label;
                    if (RecentVaultsStore.isRawDocumentLabel(displayLabel)) {
                        displayLabel = RecentVaultsStore.cleanRawSegment(displayLabel, "vault.kdbx");
                        if (attemptedHealUris.add(r.uri)) toHeal.add(r);
                    }
                    final String finalLabel = displayLabel;
                    String title = (isDefault ? "★ " : "") + finalLabel;
                    String sub = (fastExists ? df.format(new Date(r.lastOpened)) : getString(R.string.label_file_missing))
                            + (r.keyfileUri.isEmpty() ? "" : " • " + getString(R.string.label_keyfile_badge));
                    LinearLayout row = UiKit.actionRow(this, theme,
                            isDefault ? VectorIconView.ICON_STAR : VectorIconView.ICON_KEY,
                            title, sub, fastExists ? (isDefault ? theme.warn : theme.accent) : theme.danger,
                            new View.OnClickListener() {
                                @Override public void onClick(View v) {
                                    openUnlock(Uri.parse(r.uri), finalLabel, r.keyfileUri);
                                }
                            });
                    row.setOnLongClickListener(new View.OnLongClickListener() {
                        @Override public boolean onLongClick(View v) {
                            showRecentMenu(r);
                            return true;
                        }
                    });
                    body.addView(row);
                }
                if (!toHeal.isEmpty()) {
                    healRawRecentLabelsAsync(toHeal);
                }
            }
        }

        // Default footer info
        TextView foot = UiKit.mono(this, getString(R.string.label_main_footer),
                9.5f, theme.textDim, false);
        foot.setPadding(UiKit.dp(this, 2), UiKit.dp(this, 16), 0, 0);
        body.addView(foot);

        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        outer.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        overlay = new UiKit.ProgressOverlay(this, theme);
        outer.addView(overlay.view(), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        UiKit.attachRoot(this, outer, theme);
    }

    private void healRawRecentLabelsAsync(final List<RecentVaultsStore.Entry> entries) {
        final Context appCtx = getApplicationContext();
        new Thread(new Runnable() {
            @Override public void run() {
                boolean changed = false;
                for (RecentVaultsStore.Entry e : entries) {
                    try {
                        String resolved = RecentVaultsStore.resolveDisplayName(appCtx, Uri.parse(e.uri), "");
                        if (!resolved.isEmpty() && !RecentVaultsStore.isRawDocumentLabel(resolved)
                                && !resolved.equals(e.label)) {
                            RecentVaultsStore.rename(appCtx, e.uri, resolved);
                            changed = true;
                        }
                    } catch (Throwable ignored) {}
                }
                if (changed) {
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (UiKit.isAlive(MainActivity.this)) buildUi();
                        }
                    });
                }
            }
        }).start();
    }

    private void showRecentMenu(final RecentVaultsStore.Entry r) {
        boolean isDef = r.uri.equals(AppPrefs.getDefaultDbUri(this));
        String[] opts = {
            getString(R.string.btn_open_vault),
            getString(isDef ? R.string.btn_unpin_default : R.string.btn_pin_default),
            getString(R.string.btn_rename),
            getString(R.string.label_info),
            getString(R.string.btn_remove_recent)
        };
        UiKit.dialog(this, theme).setTitle(r.label).setItems(opts, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int w) {
                if (w == 0) openUnlock(Uri.parse(r.uri), r.label, r.keyfileUri);
                else if (w == 1) {
                    AppPrefs.setDefaultDbUri(MainActivity.this, isDef ? "" : r.uri);
                    buildUi();
                } else if (w == 2) {
                    UiKit.textDialog(MainActivity.this, theme, getString(R.string.btn_rename), r.label,
                            false, false, new UiKit.TextCallback() {
                                @Override public void onText(String value) {
                                    if (!value.trim().isEmpty()) {
                                        RecentVaultsStore.rename(MainActivity.this, r.uri, value.trim());
                                        buildUi();
                                    }
                                }
                            });
                } else if (w == 3) {
                    UiKit.dialog(MainActivity.this, theme)
                            .setTitle(r.label)
                            .setMessage("URI:\n" + r.uri + (r.keyfileUri.isEmpty() ? "" : "\n\nKeyfile:\n" + r.keyfileUri))
                            .setPositiveButton(android.R.string.ok, null).show();
                } else {
                    RecentVaultsStore.remove(MainActivity.this, r.uri);
                    buildUi();
                }
            }
        }).show();
    }

    private void startCreateFlow() {
        DatabaseCreateDialog.show(this, theme, new DatabaseCreateDialog.Callback() {
            @Override public void onConfigured(String fileName, KdbxDatabase db, String password) {
                pendingNewDb = db;
                pendingNewPw = password;
                pendingNewName = fileName;
                Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("application/octet-stream");
                i.putExtra(Intent.EXTRA_TITLE, fileName);
                UiKit.launchForResultNow(MainActivity.this, i, REQ_CREATE_KDBX, false);
            }
        });
    }

    private void openUnlock(Uri uri, String label, String keyfileUri) {
        Intent i = new Intent(this, UnlockActivity.class);
        i.setData(uri);
        i.putExtra(UnlockActivity.EXTRA_LABEL, label);
        if (keyfileUri != null && !keyfileUri.isEmpty()) {
            i.putExtra(UnlockActivity.EXTRA_KEYFILE_URI, keyfileUri);
        }
        UiKit.safeStart(this, i, true);
    }

    @Override
    protected void onActivityResult(int reqCode, int resCode, Intent data) {
        super.onActivityResult(reqCode, resCode, data);
        if (resCode != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        try {
            getContentResolver().takePersistableUriPermission(uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        } catch (Throwable ignored) {}

        if (reqCode == REQ_OPEN_KDBX) {
            String label = RecentVaultsStore.resolveDisplayName(this, uri, "vault.kdbx");
            openUnlock(uri, label, "");
        } else if (reqCode == REQ_CREATE_KDBX && pendingNewDb != null) {
            final KdbxDatabase db = pendingNewDb;
            final String pw = pendingNewPw == null ? "" : pendingNewPw;
            final String name = pendingNewName == null ? "vault.kdbx" : pendingNewName;
            pendingNewDb = null;
            pendingNewPw = null;
            overlay.show(getString(R.string.label_creating_vault), db.cipherLabel() + " • " + db.kdfLabel());
            new Thread(new Runnable() {
                @Override public void run() {
                    byte[] pwBytes = Bytes.utf8(pw);
                    try {
                        byte[] encoded = KdbxCodec.write(db, pwBytes, null);
                        OutputStream os = getContentResolver().openOutputStream(uri, "wt");
                        if (os == null) throw new IllegalStateException(getString(R.string.label_open_dst_err));
                        os.write(encoded);
                        os.flush();
                        os.close();
                        byte[] sha = Bytes.sha256(encoded);
                        Bytes.wipe(encoded);
                        RecentVaultsStore.add(MainActivity.this, uri.toString(), name);
                        VaultSession.open(db, uri, null, name, pwBytes, null, false, sha);
                        Bytes.wipe(pwBytes);
                        runOnUiThread(new Runnable() {
                            @Override public void run() {
                                if (!UiKit.isAlive(MainActivity.this)) return;
                                overlay.hide();
                                UiKit.launchNow(MainActivity.this, new Intent(MainActivity.this, VaultActivity.class), true);
                            }
                        });
                    } catch (final Exception e) {
                        Bytes.wipe(pwBytes);
                        runOnUiThread(new Runnable() {
                            @Override public void run() {
                                if (!UiKit.isAlive(MainActivity.this)) return;
                                overlay.hide();
                                Toast.makeText(MainActivity.this,
                                        getString(R.string.label_save_failed, e.getMessage()),
                                        Toast.LENGTH_LONG).show();
                            }
                        });
                    }
                }
            }).start();
        }
    }
}
