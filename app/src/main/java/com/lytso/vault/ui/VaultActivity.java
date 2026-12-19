/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * Vault browser: group stack navigation, live search, inline TOTP codes, quick copy, FAB menu.
 */
package com.lytso.vault.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.lytso.vault.R;
import com.lytso.vault.cloudsync.CloudSyncManager;
import com.lytso.vault.cloudsync.SyncModels;
import com.lytso.vault.core.AppPrefs;
import com.lytso.vault.core.ClipboardGuard;
import com.lytso.vault.core.VaultSession;
import com.lytso.vault.crypto.Totp;
import com.lytso.vault.kdbx.KdbxDatabase;
import com.lytso.vault.kdbx.XmlNode;

import java.util.ArrayList;
import java.util.List;

public final class VaultActivity extends Activity {
    private VaultTheme theme;
    private final List<String> groupUuidStack = new ArrayList<String>();
    private String searchQuery = "";
    private LinearLayout listContainer;
    private TextView breadcrumbTv;
    private final Handler totpHandler = new Handler(Looper.getMainLooper());
    private final Runnable totpTick = new Runnable() {
        @Override
        public void run() {
            refreshList();
            totpHandler.postDelayed(this, 1000L);
        }
    };
    private boolean hasTotpOnScreen = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!VaultSession.isUnlocked()) {
            finish();
            return;
        }
        groupUuidStack.add(VaultSession.database.getRootGroup().childText("UUID", ""));
        buildUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (VaultSession.checkTimeoutAndLock(this) || !VaultSession.isUnlocked()) {
            Toast.makeText(this, R.string.label_locked, Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        VaultSession.touch();
        buildUi();
        if (hasTotpOnScreen) totpHandler.postDelayed(totpTick, 1000L);
    }

    @Override
    protected void onPause() {
        super.onPause();
        totpHandler.removeCallbacks(totpTick);
    }

    private XmlNode currentGroup() {
        KdbxDatabase db = VaultSession.database;
        if (db == null) return null;
        if (groupUuidStack.isEmpty()) return db.getRootGroup();
        XmlNode g = db.findGroupByUuid(groupUuidStack.get(groupUuidStack.size() - 1));
        return g != null ? g : db.getRootGroup();
    }

    private void buildUi() {
        totpHandler.removeCallbacks(totpTick);
        theme = VaultTheme.apply(this);
        KdbxDatabase db = VaultSession.database;
        if (db == null) { finish(); return; }

        FrameLayout outer = new FrameLayout(this);
        LinearLayout root = UiKit.vbox(this);

        // Trailing action icons: Save, Generator, Settings, Lock
        LinearLayout actions = UiKit.hbox(this);
        actions.addView(UiKit.iconButton(this, VectorIconView.ICON_CHECK, db.dirty ? theme.warn : theme.secondary, 34,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) { saveNow(); }
                }));
        actions.addView(UiKit.iconButton(this, VectorIconView.ICON_DICE, theme.textDim, 34,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        startActivity(new Intent(VaultActivity.this, GeneratorActivity.class));
                        UiKit.slideForward(VaultActivity.this);
                    }
                }));
        actions.addView(UiKit.iconButton(this, VectorIconView.ICON_SETTINGS, theme.textDim, 34,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        startActivity(new Intent(VaultActivity.this, SettingsActivity.class));
                        UiKit.slideForward(VaultActivity.this);
                    }
                }));
        actions.addView(UiKit.iconButton(this, VectorIconView.ICON_LOCK, theme.danger, 34,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        VaultSession.lock();
                        Toast.makeText(VaultActivity.this, R.string.label_locked, Toast.LENGTH_SHORT).show();
                        finish();
                        UiKit.slideBack(VaultActivity.this);
                    }
                }));

        String title = VaultSession.vaultLabel.isEmpty() ? db.getDatabaseName() : VaultSession.vaultLabel;
        root.addView(UiKit.topBar(this, theme, title, false, actions));

        // Format badge strip
        LinearLayout metaRow = UiKit.hbox(this);
        metaRow.setPadding(UiKit.dp(this, 18), 0, UiKit.dp(this, 18), UiKit.dp(this, 8));
        String fmt = getString(R.string.label_vault_format, db.versionLabel(), db.cipherLabel(), db.kdfLabel());
        metaRow.addView(UiKit.mono(this, fmt, 10f, theme.textDim, false),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (VaultSession.managedFile != null) {
            SyncModels.VaultSyncConfig cfg = CloudSyncManager.getInstance(this).findConfigForFile(VaultSession.managedFile);
            if (cfg != null) {
                TextView badge = UiKit.mono(this, "● " + cfg.syncState.name(), 9.5f,
                        cfg.syncState == SyncModels.SyncState.SYNCED || cfg.syncState == SyncModels.SyncState.MERGED
                                ? theme.secondary : theme.warn, true);
                badge.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        Intent i = new Intent(VaultActivity.this, SettingsActivity.class);
                        i.putExtra(SettingsActivity.EXTRA_PANEL, SettingsActivity.PANEL_CLOUD);
                        startActivity(i);
                        UiKit.slideForward(VaultActivity.this);
                    }
                });
                metaRow.addView(badge);
            }
        }
        root.addView(metaRow);
        root.addView(UiKit.divider(this, theme));

        // Search input
        LinearLayout searchWrap = UiKit.vbox(this);
        searchWrap.setPadding(UiKit.dp(this, 14), UiKit.dp(this, 10), UiKit.dp(this, 14), UiKit.dp(this, 6));
        EditText etSearch = UiKit.input(this, theme, getString(R.string.hint_search), false);
        etSearch.setText(searchQuery);
        etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                searchQuery = s == null ? "" : s.toString();
                refreshList();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        searchWrap.addView(etSearch, UiKit.matchWrap(0, UiKit.dp(this, 6)));

        breadcrumbTv = UiKit.mono(this, "", 11f, theme.accent, true);
        searchWrap.addView(breadcrumbTv);
        root.addView(searchWrap);

        ScrollView scroll = new ScrollView(this);
        listContainer = UiKit.vbox(this);
        listContainer.setPadding(UiKit.dp(this, 14), UiKit.dp(this, 4), UiKit.dp(this, 14), UiKit.dp(this, 88));
        scroll.addView(listContainer);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        outer.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Crisp circular + FAB
        FrameLayout fab = new FrameLayout(this);
        fab.setBackground(theme.primaryBtnBg(this, 99));
        VectorIconView plus = new VectorIconView(this, VectorIconView.ICON_PLUS, theme.onAccent);
        fab.addView(plus, new FrameLayout.LayoutParams(UiKit.dp(this, 26), UiKit.dp(this, 26), Gravity.CENTER));
        FrameLayout.LayoutParams fp = new FrameLayout.LayoutParams(UiKit.dp(this, 56), UiKit.dp(this, 56),
                Gravity.BOTTOM | Gravity.END);
        fp.rightMargin = UiKit.dp(this, 18);
        fp.bottomMargin = UiKit.dp(this, 18);
        fab.setElevation(UiKit.dp(this, 4));
        fab.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { showAddDialog(); }
        });
        outer.addView(fab, fp);

        refreshList();
        UiKit.attachRoot(this, outer, theme);
    }

    private void refreshList() {
        KdbxDatabase db = VaultSession.database;
        if (db == null || listContainer == null) return;
        listContainer.removeAllViews();
        hasTotpOnScreen = false;

        XmlNode group = currentGroup();
        // Breadcrumb
        StringBuilder bc = new StringBuilder();
        for (int i = 0; i < groupUuidStack.size(); i++) {
            XmlNode g = db.findGroupByUuid(groupUuidStack.get(i));
            if (g == null) continue;
            if (bc.length() > 0) bc.append(" / ");
            bc.append(i == 0 ? getString(R.string.label_root) : g.childText("Name", "Group"));
        }
        breadcrumbTv.setText(searchQuery.trim().isEmpty() ? bc.toString() : "SEARCH: \"" + searchQuery.trim() + "\"");

        List<XmlNode> groups = searchQuery.trim().isEmpty() ? group.childrenNamed("Group") : new ArrayList<XmlNode>();
        List<XmlNode> entries = searchQuery.trim().isEmpty() ? group.childrenNamed("Entry") : db.searchEntries(searchQuery);

        for (final XmlNode sub : groups) {
            LinearLayout card = UiKit.card(this, theme, true);
            LinearLayout row = UiKit.hbox(this);
            VectorIconView ic = new VectorIconView(this, VectorIconView.ICON_FOLDER, theme.accent);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(UiKit.dp(this, 22), UiKit.dp(this, 22));
            lp.rightMargin = UiKit.dp(this, 12);
            row.addView(ic, lp);
            LinearLayout txt = UiKit.vbox(this);
            txt.addView(UiKit.text(this, sub.childText("Name", "Group"), 15, theme.text, true));
            txt.addView(UiKit.mono(this, getString(R.string.label_entries_count, sub.childrenNamed("Entry").size()),
                    10.5f, theme.textDim, false));
            row.addView(txt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            VectorIconView ch = new VectorIconView(this, VectorIconView.ICON_CHEVRON, theme.textDim);
            row.addView(ch, new LinearLayout.LayoutParams(UiKit.dp(this, 16), UiKit.dp(this, 16)));
            card.addView(row);
            card.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    VaultSession.touch();
                    groupUuidStack.add(sub.childText("UUID", ""));
                    refreshList();
                }
            });
            card.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    confirmDeleteGroup(sub);
                    return true;
                }
            });
            listContainer.addView(card, UiKit.matchWrap(0, UiKit.dp(this, 8)));
        }

        long nowSec = System.currentTimeMillis() / 1000L;
        for (final XmlNode entry : entries) {
            LinearLayout card = UiKit.card(this, theme, true);
            LinearLayout row = UiKit.hbox(this);
            VectorIconView ic = new VectorIconView(this, VectorIconView.ICON_KEY, theme.secondary);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(UiKit.dp(this, 22), UiKit.dp(this, 22));
            lp.rightMargin = UiKit.dp(this, 12);
            row.addView(ic, lp);

            LinearLayout txt = UiKit.vbox(this);
            String title = KdbxDatabase.getEntryString(entry, "Title");
            String user = KdbxDatabase.getEntryString(entry, "UserName");
            txt.addView(UiKit.text(this, title.isEmpty() ? "(untitled)" : title, 15, theme.text, true));
            if (!user.isEmpty()) txt.addView(UiKit.text(this, user, 12.5f, theme.textDim, false));
            String totpRaw = KdbxDatabase.getTotpValue(entry);
            final Totp totp = Totp.parse(totpRaw);
            if (totp != null) {
                hasTotpOnScreen = true;
                final String code = totp.generate(nowSec);
                int rem = totp.secondsRemaining(nowSec);
                TextView tvOtp = UiKit.mono(this, code + "  (" + rem + "s)", 12f,
                        rem <= 5 ? theme.warn : theme.accent, true);
                tvOtp.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        ClipboardGuard.copySensitive(VaultActivity.this, "TOTP", code, true);
                    }
                });
                txt.addView(tvOtp);
            }
            row.addView(txt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            final String pw = KdbxDatabase.getEntryString(entry, "Password");
            row.addView(UiKit.iconButton(this, VectorIconView.ICON_COPY, theme.textDim, 34, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    VaultSession.touch();
                    ClipboardGuard.copySensitive(VaultActivity.this, getString(R.string.label_password), pw, true);
                }
            }));
            card.addView(row);
            card.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    VaultSession.touch();
                    Intent i = new Intent(VaultActivity.this, EntryDetailActivity.class);
                    i.putExtra(EntryDetailActivity.EXTRA_UUID, entry.childText("UUID", ""));
                    startActivity(i);
                    UiKit.slideForward(VaultActivity.this);
                }
            });
            listContainer.addView(card, UiKit.matchWrap(0, UiKit.dp(this, 8)));
        }

        if (groups.isEmpty() && entries.isEmpty()) {
            LinearLayout empty = UiKit.card(this, theme, false);
            empty.addView(UiKit.text(this, getString(R.string.label_empty_group), 13.5f, theme.textDim, false));
            listContainer.addView(empty, UiKit.matchWrap(UiKit.dp(this, 10), 0));
        }
    }

    private void showAddDialog() {
        String[] items = { getString(R.string.btn_add_entry), getString(R.string.btn_add_group) };
        new AlertDialog.Builder(this, theme.isDark ? android.R.style.Theme_DeviceDefault_Dialog_Alert : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) {
                            Intent i = new Intent(VaultActivity.this, EntryEditActivity.class);
                            i.putExtra(EntryEditActivity.EXTRA_GROUP_UUID, currentGroup().childText("UUID", ""));
                            startActivity(i);
                            UiKit.slideForward(VaultActivity.this);
                        } else {
                            promptNewGroup();
                        }
                    }
                }).show();
    }

    private void promptNewGroup() {
        final EditText et = UiKit.input(this, theme, getString(R.string.hint_group_name), false);
        LinearLayout wrap = UiKit.vbox(this);
        int p = UiKit.dp(this, 18);
        wrap.setPadding(p, UiKit.dp(this, 8), p, 0);
        wrap.addView(et);
        new AlertDialog.Builder(this, theme.isDark ? android.R.style.Theme_DeviceDefault_Dialog_Alert : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                .setTitle(R.string.btn_add_group)
                .setView(wrap)
                .setPositiveButton(R.string.btn_save, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String name = et.getText().toString().trim();
                        if (name.isEmpty()) return;
                        VaultSession.database.createGroup(currentGroup(), name);
                        if (AppPrefs.isAutoSave(VaultActivity.this)) saveNow();
                        refreshList();
                    }
                })
                .setNegativeButton(R.string.btn_cancel, null)
                .show();
    }

    private void confirmDeleteGroup(final XmlNode group) {
        String name = group.childText("Name", "Group");
        new AlertDialog.Builder(this, theme.isDark ? android.R.style.Theme_DeviceDefault_Dialog_Alert : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                .setMessage(getString(R.string.label_delete_group_confirm, name))
                .setPositiveButton(R.string.btn_delete, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        VaultSession.database.deleteGroup(group);
                        if (AppPrefs.isAutoSave(VaultActivity.this)) saveNow();
                        refreshList();
                    }
                })
                .setNegativeButton(R.string.btn_cancel, null)
                .show();
    }

    private void saveNow() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    VaultSession.saveActive(VaultActivity.this);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(VaultActivity.this, R.string.label_saved, Toast.LENGTH_SHORT).show();
                            buildUi();
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(VaultActivity.this,
                                    getString(R.string.label_save_failed, e.getMessage()), Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        }).start();
    }

    @Override
    public void onBackPressed() {
        if (groupUuidStack.size() > 1) {
            groupUuidStack.remove(groupUuidStack.size() - 1);
            refreshList();
        } else {
            VaultSession.lock();
            finish();
            UiKit.slideBack(this);
        }
    }
}
