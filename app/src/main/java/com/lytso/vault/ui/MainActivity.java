/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * Home screen: Swiss-Terminal wordmark, protected managed vault status card, recents, quick actions.
 */
package com.lytso.vault.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.lytso.vault.R;
import com.lytso.vault.cloudsync.CloudSyncManager;
import com.lytso.vault.cloudsync.SyncModels;
import com.lytso.vault.core.RecentVaultsStore;
import com.lytso.vault.core.VaultSession;
import com.lytso.vault.crypto.Bytes;
import com.lytso.vault.kdbx.KdbxCodec;
import com.lytso.vault.kdbx.KdbxDatabase;

import java.io.File;
import java.io.OutputStream;
import java.util.List;

public final class MainActivity extends Activity {
    private static final int REQ_OPEN_KDBX = 101;
    private static final int REQ_CREATE_KDBX = 102;

    private VaultTheme theme;
    private String pendingCreateName;
    private byte[] pendingCreatePw;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (VaultSession.isUnlocked() && !VaultSession.checkTimeoutAndLock(this)) {
            startActivity(new Intent(this, VaultActivity.class));
            return;
        }
        buildUi();
    }

    private void buildUi() {
        theme = VaultTheme.apply(this);
        LinearLayout root = UiKit.vbox(this);

        // Header row with Swiss-Terminal brand + Generator + Settings icons
        LinearLayout header = UiKit.hbox(this);
        header.setPadding(UiKit.dp(this, 18), UiKit.dp(this, 18), UiKit.dp(this, 10), UiKit.dp(this, 8));
        LinearLayout brand = UiKit.vbox(this);
        LinearLayout wordmark = UiKit.hbox(this);
        TextView p1 = UiKit.text(this, "LYTSO", 22, theme.text, true);
        p1.setLetterSpacing(0.06f);
        TextView p2 = UiKit.text(this, "VAULT", 22, theme.accent, true);
        p2.setLetterSpacing(0.06f);
        wordmark.addView(p1);
        wordmark.addView(p2);
        brand.addView(wordmark);
        TextView tag = UiKit.mono(this, getString(R.string.tagline), 9.5f, theme.textDim, false);
        tag.setLetterSpacing(0.12f);
        brand.addView(tag);
        header.addView(brand, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(UiKit.iconButton(this, VectorIconView.ICON_DICE, theme.textDim, 38, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, GeneratorActivity.class));
                UiKit.slideForward(MainActivity.this);
            }
        }));
        header.addView(UiKit.iconButton(this, VectorIconView.ICON_SETTINGS, theme.text, 38, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, SettingsActivity.class));
                UiKit.slideForward(MainActivity.this);
            }
        }));
        root.addView(header);
        root.addView(UiKit.divider(this, theme));

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = UiKit.vbox(this);
        body.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 10), UiKit.dp(this, 16), UiKit.dp(this, 24));

        // Managed Cloud Vault hero card
        final CloudSyncManager cs = CloudSyncManager.getInstance(this);
        final SyncModels.VaultSyncConfig cfg = cs.getOrCreatePrimaryConfig();
        final File managed = cs.managedVaultFile(cfg);

        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.managed_vault)));
        LinearLayout hero = UiKit.card(this, theme, true);
        LinearLayout heroRow = UiKit.hbox(this);
        VectorIconView cloudIcon = new VectorIconView(this, VectorIconView.ICON_CLOUD, theme.accent);
        LinearLayout.LayoutParams cip = new LinearLayout.LayoutParams(UiKit.dp(this, 26), UiKit.dp(this, 26));
        cip.rightMargin = UiKit.dp(this, 12);
        heroRow.addView(cloudIcon, cip);

        LinearLayout heroTxt = UiKit.vbox(this);
        heroTxt.addView(UiKit.text(this, cfg.displayName, 16, theme.text, true));
        int statusColor = statusColor(cfg.syncState);
        String statusText = statusText(cfg.syncState);
        heroTxt.addView(UiKit.mono(this, "● " + statusText, 11.5f, statusColor, false));
        if (managed.exists()) {
            heroTxt.addView(UiKit.mono(this, managed.getName() + " • " + managed.length() + " B", 10.5f, theme.textDim, false));
        } else {
            heroTxt.addView(UiKit.text(this, getString(R.string.cs_no_local), 11.5f, theme.textDim, false));
        }
        heroRow.addView(heroTxt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        VectorIconView chev = new VectorIconView(this, VectorIconView.ICON_CHEVRON, theme.textDim);
        heroRow.addView(chev, new LinearLayout.LayoutParams(UiKit.dp(this, 18), UiKit.dp(this, 18)));
        hero.addView(heroRow);
        hero.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (managed.exists()) {
                    Intent i = new Intent(MainActivity.this, UnlockActivity.class);
                    i.setData(Uri.fromFile(managed));
                    i.putExtra(UnlockActivity.EXTRA_LABEL, cfg.displayName);
                    startActivity(i);
                    UiKit.slideForward(MainActivity.this);
                } else {
                    Intent i = new Intent(MainActivity.this, SettingsActivity.class);
                    i.putExtra(SettingsActivity.EXTRA_PANEL, SettingsActivity.PANEL_CLOUD);
                    startActivity(i);
                    UiKit.slideForward(MainActivity.this);
                }
            }
        });
        body.addView(hero, UiKit.matchWrap(0, UiKit.dp(this, 6)));

        // Recents
        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.recent_vaults)));
        List<RecentVaultsStore.Item> recents = RecentVaultsStore.load(this);
        if (recents.isEmpty()) {
            LinearLayout empty = UiKit.card(this, theme, false);
            empty.addView(UiKit.text(this, getString(R.string.no_recent), 13.5f, theme.textDim, false));
            body.addView(empty, UiKit.matchWrap(0, UiKit.dp(this, 6)));
        } else {
            for (final RecentVaultsStore.Item item : recents) {
                LinearLayout row = UiKit.card(this, theme, true);
                LinearLayout line = UiKit.hbox(this);
                VectorIconView ic = new VectorIconView(this, VectorIconView.ICON_LOCK, theme.secondary);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(UiKit.dp(this, 22), UiKit.dp(this, 22));
                lp.rightMargin = UiKit.dp(this, 12);
                line.addView(ic, lp);
                LinearLayout txt = UiKit.vbox(this);
                txt.addView(UiKit.text(this, item.name, 15, theme.text, true));
                String shortUri = item.uri.length() > 46 ? "…" + item.uri.substring(item.uri.length() - 44) : item.uri;
                txt.addView(UiKit.mono(this, shortUri, 10f, theme.textDim, false));
                line.addView(txt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                line.addView(UiKit.iconButton(this, VectorIconView.ICON_TRASH, theme.textDim, 32, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        RecentVaultsStore.remove(MainActivity.this, item.uri);
                        buildUi();
                    }
                }));
                row.addView(line);
                row.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        Intent i = new Intent(MainActivity.this, UnlockActivity.class);
                        i.setData(Uri.parse(item.uri));
                        i.putExtra(UnlockActivity.EXTRA_LABEL, item.name);
                        startActivity(i);
                        UiKit.slideForward(MainActivity.this);
                    }
                });
                body.addView(row, UiKit.matchWrap(0, UiKit.dp(this, 8)));
            }
        }

        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Bottom action bar
        root.addView(UiKit.divider(this, theme));
        LinearLayout bottom = UiKit.hbox(this);
        bottom.setPadding(UiKit.dp(this, 14), UiKit.dp(this, 10), UiKit.dp(this, 14), UiKit.dp(this, 12));
        bottom.setBackgroundColor(theme.surface);
        Button btnNew = UiKit.secondaryBtn(this, theme, getString(R.string.btn_new_vault));
        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        b1.rightMargin = UiKit.dp(this, 8);
        btnNew.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                promptNewVault();
            }
        });
        Button btnOpen = UiKit.primaryBtn(this, theme, getString(R.string.btn_open_vault));
        LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        btnOpen.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                startActivityForResult(i, REQ_OPEN_KDBX);
            }
        });
        bottom.addView(btnNew, b1);
        bottom.addView(btnOpen, b2);
        root.addView(bottom);

        UiKit.attachRoot(this, root, theme);
    }

    private void promptNewVault() {
        LinearLayout box = UiKit.vbox(this);
        int pad = UiKit.dp(this, 18);
        box.setPadding(pad, UiKit.dp(this, 8), pad, UiKit.dp(this, 4));
        final EditText etName = UiKit.input(this, theme, getString(R.string.hint_vault_name), false);
        etName.setText("LytsoVault");
        final EditText etPw = UiKit.input(this, theme, getString(R.string.hint_password), true);
        etPw.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        final EditText etConfirm = UiKit.input(this, theme, getString(R.string.hint_password_confirm), true);
        etConfirm.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        box.addView(etName, UiKit.matchWrap(0, UiKit.dp(this, 8)));
        box.addView(etPw, UiKit.matchWrap(0, UiKit.dp(this, 8)));
        box.addView(etConfirm, UiKit.matchWrap(0, 0));

        new AlertDialog.Builder(this, theme.isDark ? android.R.style.Theme_DeviceDefault_Dialog_Alert : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                .setTitle(R.string.label_create_vault_title)
                .setView(box)
                .setPositiveButton(R.string.btn_save, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String pw1 = etPw.getText().toString();
                        String pw2 = etConfirm.getText().toString();
                        if (!pw1.equals(pw2) || pw1.isEmpty()) {
                            Toast.makeText(MainActivity.this, R.string.label_password_mismatch, Toast.LENGTH_SHORT).show();
                            return;
                        }
                        pendingCreateName = etName.getText().toString().trim();
                        if (pendingCreateName.isEmpty()) pendingCreateName = "LytsoVault";
                        pendingCreatePw = Bytes.utf8(pw1);
                        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                        i.addCategory(Intent.CATEGORY_OPENABLE);
                        i.setType("application/octet-stream");
                        i.putExtra(Intent.EXTRA_TITLE, pendingCreateName.replaceAll("[^a-zA-Z0-9_-]", "_") + ".kdbx");
                        startActivityForResult(i, REQ_CREATE_KDBX);
                    }
                })
                .setNegativeButton(R.string.btn_cancel, null)
                .show();
    }

    @Override
    protected void onActivityResult(int reqCode, int resCode, Intent data) {
        super.onActivityResult(reqCode, resCode, data);
        if (resCode != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        if (reqCode == REQ_OPEN_KDBX) {
            try {
                getContentResolver().takePersistableUriPermission(
                        uri, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            } catch (Exception ignored) {}
            String name = uri.getLastPathSegment();
            if (name == null || name.isEmpty()) name = "vault.kdbx";
            int slash = name.lastIndexOf('/');
            if (slash >= 0) name = name.substring(slash + 1);
            RecentVaultsStore.add(this, uri.toString(), name);
            Intent i = new Intent(this, UnlockActivity.class);
            i.setData(uri);
            i.putExtra(UnlockActivity.EXTRA_LABEL, name);
            startActivity(i);
            UiKit.slideForward(this);
        } else if (reqCode == REQ_CREATE_KDBX && pendingCreatePw != null) {
            final byte[] pw = pendingCreatePw;
            final String name = pendingCreateName;
            pendingCreatePw = null;
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        KdbxDatabase db = KdbxDatabase.createNew(name, true);
                        byte[] encoded = KdbxCodec.write(db, pw, null);
                        OutputStream os = getContentResolver().openOutputStream(uri, "wt");
                        if (os == null) throw new IllegalStateException("Cannot write file");
                        os.write(encoded);
                        os.flush();
                        os.close();
                        try {
                            getContentResolver().takePersistableUriPermission(
                                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                        } catch (Exception ignored) {}
                        RecentVaultsStore.add(MainActivity.this, uri.toString(), name);
                        VaultSession.open(db, uri, null, name, pw, null);
                        Bytes.wipe(pw);
                        Bytes.wipe(encoded);
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                Toast.makeText(MainActivity.this, R.string.label_create_vault_ok, Toast.LENGTH_SHORT).show();
                                startActivity(new Intent(MainActivity.this, VaultActivity.class));
                                UiKit.slideForward(MainActivity.this);
                            }
                        });
                    } catch (final Exception e) {
                        Bytes.wipe(pw);
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                Toast.makeText(MainActivity.this, String.valueOf(e.getMessage()), Toast.LENGTH_LONG).show();
                            }
                        });
                    }
                }
            }).start();
        }
    }

    private int statusColor(SyncModels.SyncState s) {
        switch (s) {
            case SYNCED:
            case MERGED:
                return theme.secondary;
            case SYNCING:
                return theme.accent;
            case CONFLICT_SAVED:
            case REMOTE_MISSING:
                return theme.warn;
            case ERROR:
                return theme.danger;
            default:
                return theme.textDim;
        }
    }

    private String statusText(SyncModels.SyncState s) {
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
}
