/*
 * Copyright 2026 Lytso.
 * Copyright 2019-2026 Jeremy Jamet / Kunzisoft (GroupActivity / SearchFragment parity).
 * GPL-3.0-or-later — Part of LytsoVault.
 * Fast ListView + ViewHolder browser, in-place TOTP ticker (zero ScrollView rebuilds, zero crashes),
 * sort, full SearchParameters filters, tags filter, recycle bin, templates, move/copy/duplicate, merge.
 */
package com.lytso.vault.ui;

import android.app.Activity;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import com.lytso.vault.R;
import com.lytso.vault.cloudsync.CloudSyncManager;
import com.lytso.vault.cloudsync.SyncModels;
import com.lytso.vault.core.AppPrefs;
import com.lytso.vault.core.ClipboardGuard;
import com.lytso.vault.core.KeyboardEntryHolder;
import com.lytso.vault.core.VaultSession;
import com.lytso.vault.crypto.Bytes;
import com.lytso.vault.crypto.KeyfileParser;
import com.lytso.vault.crypto.Totp;
import com.lytso.vault.kdbx.KdbxCodec;
import com.lytso.vault.kdbx.KdbxDatabase;
import com.lytso.vault.kdbx.KdbxMerger;
import com.lytso.vault.kdbx.XmlNode;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

public final class VaultActivity extends Activity {
    private static final int REQ_MERGE_KDBX = 401;
    private static final int REQ_IMPORT_ICON = 402;

    private static final class RowItem {
        final boolean isGroup;
        final XmlNode node;
        final Totp totp;
        RowItem(boolean isGroup, XmlNode node, Totp totp) {
            this.isGroup = isGroup;
            this.node = node;
            this.totp = totp;
        }
    }

    private VaultTheme theme;
    private final List<String> groupUuidStack = new ArrayList<String>();
    private final List<RowItem> items = new ArrayList<RowItem>();
    private KdbxDatabase.SearchParameters searchParams;
    private KdbxDatabase.SortOptions sortOpts;
    private String searchQuery = "";
    private String tagFilter = "";

    private ListView listView;
    private NodeAdapter adapter;
    private LinearLayout breadcrumbBar;
    private TextView tvMeta;
    private TextView tvBanner;
    private UiKit.ProgressOverlay overlay;
    private boolean hasTotpVisible = false;

    private final Handler totpHandler = new Handler(Looper.getMainLooper());
    private final Runnable totpTick = new Runnable() {
        @Override public void run() {
            updateVisibleTotpsInPlace();
            totpHandler.postDelayed(this, 1000L);
        }
    };

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(UiKit.wrapLocale(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!VaultSession.isUnlocked()) { finish(); return; }
        searchParams = AppPrefs.getSearchDefaults(this);
        sortOpts = AppPrefs.getSortOptions(this);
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
        searchParams = AppPrefs.getSearchDefaults(this);
        sortOpts = AppPrefs.getSortOptions(this);
        buildUi();
        if (hasTotpVisible && AppPrefs.showOtpInList(this)) {
            totpHandler.postDelayed(totpTick, 1000L);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        totpHandler.removeCallbacks(totpTick);
    }

    @Override
    protected void onDestroy() {
        totpHandler.removeCallbacks(totpTick);
        com.lytso.vault.core.BiometricHelper.onActivityDestroyed(this);
        super.onDestroy();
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
        final KdbxDatabase db = VaultSession.database;
        if (db == null) { finish(); return; }

        FrameLayout outer = new FrameLayout(this);
        LinearLayout root = UiKit.vbox(this);

        // Top action icons with generous spacing
        LinearLayout actions = UiKit.hbox(this);
        if (!VaultSession.readOnly) {
            actions.addView(UiKit.iconButton(this, VectorIconView.ICON_SAVE,
                    db.dirty ? theme.warn : theme.secondary, 34, new View.OnClickListener() {
                        @Override public void onClick(View v) { saveNow(); }
                    }));
        }
        actions.addView(UiKit.iconButton(this, VectorIconView.ICON_SORT, theme.textDim, 34,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (!UiKit.allowNav()) return;
                        SortDialog.show(VaultActivity.this, theme, sortOpts, new SortDialog.Callback() {
                            @Override public void onSortChanged(KdbxDatabase.SortOptions opts) {
                                sortOpts = opts;
                                refreshData();
                            }
                        });
                    }
                }));
        actions.addView(UiKit.iconButton(this, VectorIconView.ICON_SETTINGS, theme.textDim, 34,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        UiKit.safeStart(VaultActivity.this, new Intent(VaultActivity.this, SettingsActivity.class), true);
                    }
                }));
        actions.addView(UiKit.iconButton(this, VectorIconView.ICON_MORE, theme.textDim, 34,
                new View.OnClickListener() {
                    @Override public void onClick(View v) { if (UiKit.allowNav()) showOverflowMenu(); }
                }));
        if (AppPrefs.showLockButton(this)) {
            actions.addView(UiKit.iconButton(this, VectorIconView.ICON_LOCK, theme.danger, 34,
                    new View.OnClickListener() {
                        @Override public void onClick(View v) { lockAndExit(); }
                    }));
        }

        String title = VaultSession.vaultLabel.isEmpty() ? db.getDatabaseName() : VaultSession.vaultLabel;
        root.addView(UiKit.topBar(this, theme, title, false, actions));

        // Meta / Format + Cloud badge strip
        LinearLayout metaRow = UiKit.hbox(this);
        metaRow.setPadding(UiKit.dp(this, 16), 0, UiKit.dp(this, 16), UiKit.dp(this, 6));
        String fmt = db.versionLabel() + " • " + db.cipherLabel() + " • " + db.kdfLabel()
                + (VaultSession.readOnly ? " • RO" : (db.dirty ? " • *" : ""));
        tvMeta = UiKit.mono(this, fmt, 10f, VaultSession.readOnly ? theme.warn : theme.textDim, false);
        metaRow.addView(tvMeta, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (VaultSession.managedFile != null) {
            SyncModels.VaultSyncConfig cfg = CloudSyncManager.getInstance(this).findConfigForFile(VaultSession.managedFile);
            if (cfg != null) {
                TextView badge = UiKit.mono(this, "● " + cfg.syncState.name(), 9.5f,
                        cfg.syncState == SyncModels.SyncState.SYNCED || cfg.syncState == SyncModels.SyncState.MERGED
                                ? theme.secondary : theme.warn, true);
                badge.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        Intent i = new Intent(VaultActivity.this, SettingsActivity.class);
                        i.putExtra(SettingsActivity.EXTRA_PANEL, SettingsActivity.PANEL_CLOUD);
                        UiKit.safeStart(VaultActivity.this, i, true);
                    }
                });
                metaRow.addView(badge);
            }
        }
        root.addView(metaRow);
        root.addView(UiKit.divider(this, theme));

        // Search row + filter button
        LinearLayout searchWrap = UiKit.vbox(this);
        searchWrap.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 8), UiKit.dp(this, 12), UiKit.dp(this, 4));
        LinearLayout searchRow = UiKit.hbox(this);
        EditText etSearch = UiKit.input(this, theme, getString(R.string.hint_search), false);
        etSearch.setText(searchQuery);
        etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                searchQuery = s == null ? "" : s.toString();
                refreshData();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        if (AppPrefs.autoFocusSearch(this)) etSearch.requestFocus();
        searchRow.addView(etSearch, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        searchRow.addView(UiKit.iconButton(this, VectorIconView.ICON_FILTER, theme.accent, 36,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        SearchFilterDialog.show(VaultActivity.this, theme, searchParams,
                                new SearchFilterDialog.Callback() {
                                    @Override public void onFiltersApplied(KdbxDatabase.SearchParameters p) {
                                        searchParams = p;
                                        refreshData();
                                    }
                                });
                    }
                }));
        searchWrap.addView(searchRow);

        // Clickable breadcrumb bar
        HorizontalScrollView bcScroll = new HorizontalScrollView(this);
        bcScroll.setHorizontalScrollBarEnabled(false);
        breadcrumbBar = UiKit.hbox(this);
        breadcrumbBar.setPadding(UiKit.dp(this, 2), UiKit.dp(this, 6), UiKit.dp(this, 2), UiKit.dp(this, 4));
        bcScroll.addView(breadcrumbBar);
        searchWrap.addView(bcScroll);
        root.addView(searchWrap);

        // Special banner (Recycle bin / Tag filter)
        tvBanner = UiKit.mono(this, "", 11, theme.warn, true);
        tvBanner.setPadding(UiKit.dp(this, 14), UiKit.dp(this, 6), UiKit.dp(this, 14), UiKit.dp(this, 6));
        tvBanner.setBackgroundColor(theme.surfaceAlt);
        tvBanner.setVisibility(View.GONE);
        root.addView(tvBanner);

        // Recycled ListView (fast for 1,000+ entries!)
        listView = new ListView(this);
        listView.setDivider(null);
        listView.setDividerHeight(UiKit.dp(this, 10));
        listView.setPadding(UiKit.dp(this, 14), UiKit.dp(this, 6), UiKit.dp(this, 14), UiKit.dp(this, 92));
        listView.setClipToPadding(false);
        adapter = new NodeAdapter();
        listView.setAdapter(adapter);
        root.addView(listView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        outer.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // + FAB
        if (!VaultSession.readOnly) {
            FrameLayout fab = new FrameLayout(this);
            fab.setBackground(theme.primaryBtnBg(this, 99));
            fab.addView(new VectorIconView(this, VectorIconView.ICON_PLUS, theme.onAccent),
                    new FrameLayout.LayoutParams(UiKit.dp(this, 26), UiKit.dp(this, 26), Gravity.CENTER));
            FrameLayout.LayoutParams fp = new FrameLayout.LayoutParams(UiKit.dp(this, 56), UiKit.dp(this, 56),
                    Gravity.BOTTOM | Gravity.END);
            fp.rightMargin = UiKit.dp(this, 18);
            fp.bottomMargin = UiKit.dp(this, 18);
            fab.setElevation(UiKit.dp(this, 4));
            fab.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { showAddDialog(); }
            });
            outer.addView(fab, fp);
        }

        overlay = new UiKit.ProgressOverlay(this, theme);
        outer.addView(overlay.view(), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        refreshData();
        UiKit.attachRoot(this, outer, theme);
    }

    private void refreshData() {
        KdbxDatabase db = VaultSession.database;
        if (db == null) return;
        items.clear();
        hasTotpVisible = false;

        // Breadcrumbs
        breadcrumbBar.removeAllViews();
        String qTrim = searchQuery.trim();
        if (!qTrim.isEmpty() || !tagFilter.isEmpty()) {
            String lbl = !qTrim.isEmpty() ? "SEARCH: \"" + qTrim + "\"" : "TAG: " + tagFilter;
            breadcrumbBar.addView(UiKit.mono(this, lbl, 11, theme.accent, true));
            if (!tagFilter.isEmpty()) {
                TextView clr = UiKit.mono(this, "  [×]", 11, theme.danger, true);
                clr.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { tagFilter = ""; refreshData(); }
                });
                breadcrumbBar.addView(clr);
            }
        } else {
            for (int i = 0; i < groupUuidStack.size(); i++) {
                final int idx = i;
                XmlNode g = db.findGroupByUuid(groupUuidStack.get(i));
                if (g == null) continue;
                if (i > 0) breadcrumbBar.addView(UiKit.mono(this, " / ", 11, theme.textDim, false));
                String name = i == 0 ? getString(R.string.label_root) : g.childText("Name", "Group");
                TextView tv = UiKit.mono(this, name, 11, i == groupUuidStack.size() - 1 ? theme.accent : theme.textDim, true);
                tv.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        while (groupUuidStack.size() > idx + 1) groupUuidStack.remove(groupUuidStack.size() - 1);
                        refreshData();
                    }
                });
                breadcrumbBar.addView(tv);
            }
        }

        XmlNode cur = currentGroup();
        boolean inRecycle = cur != null && db.isInRecycleBin(cur);
        if (inRecycle) {
            tvBanner.setText(getString(R.string.label_recycle_bin_banner));
            tvBanner.setVisibility(View.VISIBLE);
            tvBanner.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { confirmEmptyRecycleBin(); }
            });
        } else {
            tvBanner.setVisibility(View.GONE);
        }

        boolean hideExpired = AppPrefs.hideExpired(this);
        boolean hideTpl = AppPrefs.hideTemplates(this);
        String tplUuid = db.getTemplatesGroupUuid();

        if (!qTrim.isEmpty() || !tagFilter.isEmpty()) {
            KdbxDatabase.SearchParameters p = searchParams.copy();
            p.query = qTrim;
            p.filterTag = tagFilter;
            List<XmlNode> found = db.sortEntries(db.searchEntries(p, cur), sortOpts);
            for (XmlNode e : found) {
                if (hideExpired && db.isExpired(e)) continue;
                Totp t = null;
                try { t = Totp.parseFromEntry(e); } catch (Throwable ignored) {}
                if (t != null) hasTotpVisible = true;
                items.add(new RowItem(false, e, t));
            }
        } else if (cur != null) {
            List<XmlNode> groups = new ArrayList<XmlNode>();
            for (XmlNode g : cur.childrenNamed("Group")) {
                if (hideTpl && tplUuid != null && tplUuid.equals(g.childText("UUID", ""))) continue;
                groups.add(g);
            }
            groups = db.sortGroups(groups, sortOpts);
            List<XmlNode> entries = new ArrayList<XmlNode>();
            for (XmlNode e : cur.childrenNamed("Entry")) {
                if (hideExpired && db.isExpired(e)) continue;
                entries.add(e);
            }
            entries = db.sortEntries(entries, sortOpts);

            if (sortOpts.groupsBefore) {
                for (XmlNode g : groups) items.add(new RowItem(true, g, null));
                for (XmlNode e : entries) addEntryRow(e);
            } else {
                for (XmlNode e : entries) addEntryRow(e);
                for (XmlNode g : groups) items.add(new RowItem(true, g, null));
            }
        }

        if (tvMeta != null) {
            tvMeta.setText(db.versionLabel() + " • " + db.cipherLabel() + " • " + db.kdfLabel()
                    + " • " + db.countEntries() + (VaultSession.readOnly ? " • RO" : (db.dirty ? " • *" : "")));
        }
        adapter.notifyDataSetChanged();
    }

    private void addEntryRow(XmlNode e) {
        Totp t = null;
        try { t = Totp.parseFromEntry(e); } catch (Throwable ignored) {}
        if (t != null) hasTotpVisible = true;
        items.add(new RowItem(false, e, t));
    }

    private void updateVisibleTotpsInPlace() {
        if (listView == null || !AppPrefs.showOtpInList(this)) return;
        long sec = System.currentTimeMillis() / 1000L;
        for (int i = 0; i < listView.getChildCount(); i++) {
            View row = listView.getChildAt(i);
            Object tag = row.getTag();
            if (!(tag instanceof Holder)) continue;
            Holder h = (Holder) tag;
            if (h.boundTotp != null && h.tvOtp.getVisibility() == View.VISIBLE) {
                String code = h.boundTotp.safeGenerate(sec);
                int rem = h.boundTotp.secondsRemaining(sec);
                h.tvOtp.setText(h.boundTotp.formatCode(code) + (h.boundTotp.type == Totp.Type.HOTP ? " (HOTP)" : "  (" + rem + "s)"));
                h.tvOtp.setTextColor((h.boundTotp.type == Totp.Type.TOTP && rem <= 5) ? theme.warn : theme.accent);
            }
        }
    }

    private static final class Holder {
        LinearLayout card;
        View colorBar;
        KeePassIcons.IconView icon;
        TextView tvTitle, tvSub, tvOtp, tvTags, tvUuid;
        View btnCopy;
        Totp boundTotp;
    }

    private final class NodeAdapter extends BaseAdapter {
        @Override public int getCount() { return items.size(); }
        @Override public Object getItem(int pos) { return items.get(pos); }
        @Override public long getItemId(int pos) { return pos; }

        @Override
        public View getView(int pos, View convertView, ViewGroup parent) {
            final RowItem item = items.get(pos);
            Holder h;
            if (convertView == null) {
                h = new Holder();
                h.card = UiKit.card(VaultActivity.this, theme, true);
                LinearLayout row = UiKit.hbox(VaultActivity.this);
                h.colorBar = new View(VaultActivity.this);
                LinearLayout.LayoutParams cbp = new LinearLayout.LayoutParams(UiKit.dp(VaultActivity.this, 4),
                        ViewGroup.LayoutParams.MATCH_PARENT);
                cbp.rightMargin = UiKit.dp(VaultActivity.this, 10);
                row.addView(h.colorBar, cbp);

                h.icon = new KeePassIcons.IconView(VaultActivity.this);
                LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(UiKit.dp(VaultActivity.this, 32), UiKit.dp(VaultActivity.this, 32));
                ip.rightMargin = UiKit.dp(VaultActivity.this, 12);
                row.addView(h.icon, ip);

                LinearLayout txt = UiKit.vbox(VaultActivity.this);
                float scale = AppPrefs.getListTextScale(VaultActivity.this);
                h.tvTitle = UiKit.text(VaultActivity.this, "", 15f * scale, theme.text, true);
                h.tvSub = UiKit.text(VaultActivity.this, "", 12f * scale, theme.textDim, false);
                h.tvOtp = UiKit.mono(VaultActivity.this, "", 12f * scale, theme.accent, true);
                h.tvTags = UiKit.mono(VaultActivity.this, "", 9.5f * scale, theme.secondary, false);
                h.tvUuid = UiKit.mono(VaultActivity.this, "", 8.5f * scale, theme.textDim, false);
                txt.addView(h.tvTitle);
                txt.addView(h.tvSub);
                txt.addView(h.tvOtp);
                txt.addView(h.tvTags);
                txt.addView(h.tvUuid);
                row.addView(txt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                h.btnCopy = UiKit.iconButton(VaultActivity.this, VectorIconView.ICON_COPY, theme.textDim, 34, null);
                row.addView(h.btnCopy);
                h.card.addView(row);
                h.card.setTag(h);
                convertView = h.card;
            } else {
                h = (Holder) convertView.getTag();
            }

            KdbxDatabase db = VaultSession.database;
            boolean showColors = AppPrefs.showEntryColors(VaultActivity.this);
            String bgHex = item.node.childText("BackgroundColor", "");
            int barColor = Color.TRANSPARENT;
            if (showColors && bgHex != null && !bgHex.trim().isEmpty()) {
                try { barColor = Color.parseColor(bgHex.trim().startsWith("#") ? bgHex.trim() : "#" + bgHex.trim()); }
                catch (Throwable ignored) {}
            }
            h.colorBar.setBackgroundColor(barColor);
            h.colorBar.setVisibility(barColor == Color.TRANSPARENT ? View.GONE : View.VISIBLE);

            int iconId = KdbxDatabase.getNodeIconId(item.node, item.isGroup ? 48 : 0);
            String cu = item.node.childText("CustomIconUUID", "");
            h.icon.bind(db, iconId, cu, item.isGroup ? theme.accent : theme.secondary);

            boolean expired = db != null && db.isExpired(item.node);
            if (item.isGroup) {
                h.boundTotp = null;
                h.tvTitle.setText(item.node.childText("Name", "Group"));
                h.tvTitle.setTextColor(expired ? theme.danger : theme.text);
                if (AppPrefs.showGroupEntryCount(VaultActivity.this)) {
                    int cnt = AppPrefs.recursiveEntryCount(VaultActivity.this)
                            ? KdbxDatabase.countEntriesRec(item.node)
                            : item.node.childrenNamed("Entry").size();
                    h.tvSub.setText(getString(R.string.label_entries_count, cnt));
                    h.tvSub.setVisibility(View.VISIBLE);
                } else {
                    h.tvSub.setVisibility(View.GONE);
                }
                h.tvOtp.setVisibility(View.GONE);
                h.btnCopy.setVisibility(View.GONE);
            } else {
                String title = KdbxDatabase.getEntryString(item.node, "Title");
                String user = KdbxDatabase.getEntryString(item.node, "UserName");
                h.tvTitle.setText((title.isEmpty() ? "(untitled)" : title) + (expired ? " [EXP]" : ""));
                h.tvTitle.setTextColor(expired ? theme.danger : theme.text);
                if (AppPrefs.showUsernameInList(VaultActivity.this) && !user.isEmpty()) {
                    h.tvSub.setText(user);
                    h.tvSub.setVisibility(View.VISIBLE);
                } else {
                    h.tvSub.setVisibility(View.GONE);
                }
                h.boundTotp = item.totp;
                if (item.totp != null && AppPrefs.showOtpInList(VaultActivity.this)) {
                    long sec = System.currentTimeMillis() / 1000L;
                    final String code = item.totp.safeGenerate(sec);
                    int rem = item.totp.secondsRemaining(sec);
                    h.tvOtp.setText(item.totp.formatCode(code) + (item.totp.type == Totp.Type.HOTP ? " (HOTP)" : "  (" + rem + "s)"));
                    h.tvOtp.setTextColor((item.totp.type == Totp.Type.TOTP && rem <= 5) ? theme.warn : theme.accent);
                    h.tvOtp.setVisibility(code.isEmpty() ? View.GONE : View.VISIBLE);
                    h.tvOtp.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            ClipboardGuard.copySensitive(VaultActivity.this, "OTP",
                                    item.totp.safeGenerate(System.currentTimeMillis() / 1000L), true);
                        }
                    });
                } else {
                    h.tvOtp.setVisibility(View.GONE);
                }
                h.btnCopy.setVisibility(View.VISIBLE);
                h.btnCopy.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        VaultSession.touch();
                        UserVerificationDialog.ensureVerified(VaultActivity.this, theme,
                                getString(R.string.label_uv_copy_pw), new UserVerificationDialog.Callback() {
                                    @Override public void onVerified() {
                                        ClipboardGuard.copySensitive(VaultActivity.this,
                                                getString(R.string.label_password),
                                                KdbxDatabase.getEntryString(item.node, "Password"), true);
                                    }
                                });
                    }
                });
            }

            String tags = item.node.childText("Tags", "");
            if (AppPrefs.showTags(VaultActivity.this) && !tags.isEmpty()) {
                h.tvTags.setText("# " + tags);
                h.tvTags.setVisibility(View.VISIBLE);
            } else {
                h.tvTags.setVisibility(View.GONE);
            }

            if (AppPrefs.showUuid(VaultActivity.this)) {
                h.tvUuid.setText(item.node.childText("UUID", ""));
                h.tvUuid.setVisibility(View.VISIBLE);
            } else {
                h.tvUuid.setVisibility(View.GONE);
            }

            h.card.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    VaultSession.touch();
                    if (item.isGroup) {
                        groupUuidStack.add(item.node.childText("UUID", ""));
                        refreshData();
                    } else {
                        Intent i = new Intent(VaultActivity.this, EntryDetailActivity.class);
                        i.putExtra(EntryDetailActivity.EXTRA_UUID, item.node.childText("UUID", ""));
                        UiKit.safeStart(VaultActivity.this, i, true);
                    }
                }
            });
            h.card.setOnLongClickListener(new View.OnLongClickListener() {
                @Override public boolean onLongClick(View v) {
                    if (item.isGroup) showGroupMenu(item.node);
                    else showEntryMenu(item.node);
                    return true;
                }
            });
            return convertView;
        }
    }

    private void showOverflowMenu() {
        String[] opts = {
            getString(R.string.title_generator),
            getString(R.string.menu_tags),
            getString(R.string.menu_reload),
            getString(R.string.menu_merge),
            getString(R.string.menu_db_info),
            getString(R.string.menu_templates),
            getString(R.string.menu_empty_recycle)
        };
        UiKit.safeShow(this, UiKit.dialog(this, theme).setItems(opts, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int w) {
                if (VaultSession.database == null) return;
                if (w == 0) {
                    UiKit.safeStart(VaultActivity.this, new Intent(VaultActivity.this, GeneratorActivity.class), true);
                } else if (w == 1) showTagsPicker();
                else if (w == 2) reloadNow();
                else if (w == 3) {
                    Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType("*/*");
                    UiKit.safeStartForResult(VaultActivity.this, i, REQ_MERGE_KDBX, false);
                } else if (w == 4) showDbInfo();
                else if (w == 5) openTemplatesGroup();
                else confirmEmptyRecycleBin();
            }
        }));
    }

    private void showTagsPicker() {
        if (VaultSession.database == null) return;
        final List<String> tags = VaultSession.database.getAllTags();
        if (tags.isEmpty()) {
            Toast.makeText(this, R.string.label_no_tags, Toast.LENGTH_SHORT).show();
            return;
        }
        String[] arr = tags.toArray(new String[0]);
        UiKit.safeShow(this, UiKit.dialog(this, theme).setTitle(R.string.menu_tags).setItems(arr, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int w) {
                tagFilter = tags.get(w);
                refreshData();
            }
        }));
    }

    private void openTemplatesGroup() {
        if (VaultSession.database == null) return;
        XmlNode g = VaultSession.database.ensureTemplatesGroup();
        groupUuidStack.clear();
        groupUuidStack.add(VaultSession.database.getRootGroup().childText("UUID", ""));
        groupUuidStack.add(g.childText("UUID", ""));
        refreshData();
    }

    private void showDbInfo() {
        KdbxDatabase db = VaultSession.database;
        if (db == null) return;
        String msg = getString(R.string.label_db_name) + ": " + db.getDatabaseName()
                + "\nFormat: KDBX " + db.versionLabel()
                + "\nCipher: " + db.cipherLabel()
                + "\nKDF: " + db.kdfLabel() + " (rounds=" + db.getKdfRounds()
                + (db.getKdfMemoryBytes() > 0 ? ", mem=" + (db.getKdfMemoryBytes() / (1024 * 1024)) + " MiB, p=" + db.getKdfParallelism() : "") + ")"
                + "\nCompression: " + (db.isCompressed() ? "GZip" : "None")
                + "\nEntries: " + db.countEntries()
                + "\nGroups: " + db.getAllGroups().size()
                + "\nCustom Icons: " + db.getCustomIcons().size()
                + "\nInner Binaries: " + db.innerBinaries.size()
                + "\nMode: " + (VaultSession.readOnly ? "Read-Only" : "Read-Write");
        UiKit.safeShow(this, UiKit.dialog(this, theme).setTitle(R.string.menu_db_info).setMessage(msg)
                .setPositiveButton(android.R.string.ok, null));
    }

    private void showAddDialog() {
        String[] opts = {
            getString(R.string.btn_add_entry),
            getString(R.string.btn_add_from_template),
            getString(R.string.btn_add_group)
        };
        UiKit.dialog(this, theme).setItems(opts, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int w) {
                if (VaultSession.database == null) return;
                if (w == 0) {
                    Intent i = new Intent(VaultActivity.this, EntryEditActivity.class);
                    i.putExtra(EntryEditActivity.EXTRA_GROUP_UUID, currentGroup().childText("UUID", ""));
                    UiKit.safeStart(VaultActivity.this, i, true);
                } else if (w == 1) {
                    pickTemplateToCreate();
                } else {
                    GroupEditDialog.show(VaultActivity.this, theme, VaultSession.database,
                            currentGroup(), null, new GroupEditDialog.Callback() {
                                @Override public void onSaved(XmlNode group) {
                                    if (AppPrefs.isAutoSave(VaultActivity.this)) saveNow();
                                    refreshData();
                                }
                                @Override public void onRequestImportCustomIcon() { requestIconImport(); }
                            });
                }
            }
        }).show();
    }

    private void pickTemplateToCreate() {
        if (VaultSession.database == null) return;
        final List<XmlNode> tpls = VaultSession.database.getTemplates();
        if (tpls.isEmpty()) {
            Toast.makeText(this, R.string.label_no_templates, Toast.LENGTH_SHORT).show();
            return;
        }
        String[] names = new String[tpls.size()];
        for (int i = 0; i < tpls.size(); i++) names[i] = KdbxDatabase.getEntryString(tpls.get(i), "Title");
        UiKit.safeShow(this, UiKit.dialog(this, theme).setTitle(R.string.btn_add_from_template).setItems(names, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int w) {
                if (VaultSession.database == null) return;
                XmlNode created = VaultSession.database.createEntryFromTemplate(currentGroup(), tpls.get(w));
                Intent i = new Intent(VaultActivity.this, EntryEditActivity.class);
                i.putExtra(EntryEditActivity.EXTRA_ENTRY_UUID, created.childText("UUID", ""));
                UiKit.safeStart(VaultActivity.this, i, true);
            }
        }));
    }

    private void showGroupMenu(final XmlNode group) {
        final KdbxDatabase db = VaultSession.database;
        if (db == null || group == null) return;
        boolean inRb = db.isInRecycleBin(group);
        String[] opts = {
            getString(R.string.btn_open_vault),
            getString(R.string.btn_edit_group),
            getString(R.string.btn_move),
            getString(inRb ? R.string.btn_restore : R.string.btn_delete),
            getString(R.string.btn_delete_forever)
        };
        UiKit.safeShow(this, UiKit.dialog(this, theme).setTitle(group.childText("Name", "Group")).setItems(opts, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int w) {
                if (VaultSession.database == null) return;
                if (w == 0) { groupUuidStack.add(group.childText("UUID", "")); refreshData(); }
                else if (w == 1) {
                    GroupEditDialog.show(VaultActivity.this, theme, db, currentGroup(), group, new GroupEditDialog.Callback() {
                        @Override public void onSaved(XmlNode g) {
                            if (AppPrefs.isAutoSave(VaultActivity.this)) saveNow();
                            refreshData();
                        }
                        @Override public void onRequestImportCustomIcon() { requestIconImport(); }
                    });
                } else if (w == 2) pickGroupTarget(target -> {
                    if (VaultSession.database == null) return;
                    db.moveGroup(group, target);
                    if (AppPrefs.isAutoSave(VaultActivity.this)) saveNow();
                    refreshData();
                });
                else if (w == 3) {
                    if (inRb) db.restoreFromRecycleBin(group);
                    else db.deleteGroup(group, false);
                    if (AppPrefs.isAutoSave(VaultActivity.this)) saveNow();
                    refreshData();
                } else confirmDeleteGroupForever(group);
            }
        }));
    }

    private void showEntryMenu(final XmlNode entry) {
        final KdbxDatabase db = VaultSession.database;
        if (db == null || entry == null) return;
        final boolean inRb = db.isInRecycleBin(entry);
        String[] opts = {
            getString(R.string.btn_copy_user),
            getString(R.string.btn_copy_pass),
            getString(R.string.btn_send_magikeyboard),
            getString(R.string.btn_duplicate),
            getString(R.string.btn_move),
            getString(R.string.btn_copy_to_group),
            getString(inRb ? R.string.btn_restore : R.string.btn_delete)
        };
        UiKit.safeShow(this, UiKit.dialog(this, theme).setTitle(KdbxDatabase.getEntryString(entry, "Title"))
                .setItems(opts, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        if (VaultSession.database == null) return;
                        if (w == 0) ClipboardGuard.copySensitive(VaultActivity.this,
                                getString(R.string.label_username), KdbxDatabase.getEntryString(entry, "UserName"), false);
                        else if (w == 1) UserVerificationDialog.ensureVerified(VaultActivity.this, theme,
                                getString(R.string.label_uv_copy_pw), () -> ClipboardGuard.copySensitive(
                                        VaultActivity.this, getString(R.string.label_password),
                                        KdbxDatabase.getEntryString(entry, "Password"), true));
                        else if (w == 2) {
                            KeyboardEntryHolder.setFromEntry(VaultActivity.this, entry);
                            Toast.makeText(VaultActivity.this, R.string.label_sent_magikeyboard, Toast.LENGTH_SHORT).show();
                        } else if (w == 3) {
                            db.duplicateEntry(entry);
                            if (AppPrefs.isAutoSave(VaultActivity.this)) saveNow();
                            refreshData();
                        } else if (w == 4) pickGroupTarget(target -> {
                            if (VaultSession.database == null) return;
                            db.moveEntry(entry, target);
                            if (AppPrefs.isAutoSave(VaultActivity.this)) saveNow();
                            refreshData();
                        });
                        else if (w == 5) pickGroupTarget(target -> {
                            if (VaultSession.database == null) return;
                            db.copyEntryToGroup(entry, target);
                            if (AppPrefs.isAutoSave(VaultActivity.this)) saveNow();
                            refreshData();
                        });
                        else {
                            if (inRb) db.restoreFromRecycleBin(entry);
                            else db.deleteEntry(entry, false);
                            if (AppPrefs.isAutoSave(VaultActivity.this)) saveNow();
                            refreshData();
                        }
                    }
                }));
    }

    private interface GroupPickCb { void onPicked(XmlNode target); }

    private void pickGroupTarget(final GroupPickCb cb) {
        if (VaultSession.database == null) return;
        final List<XmlNode> groups = VaultSession.database.getAllGroups();
        String[] names = new String[groups.size()];
        for (int i = 0; i < groups.size(); i++) {
            List<String> path = VaultSession.database.getGroupPath(groups.get(i));
            StringBuilder sb = new StringBuilder();
            for (int j = 0; j < path.size(); j++) {
                if (j > 0) sb.append(" / ");
                sb.append(path.get(j));
            }
            names[i] = sb.toString();
        }
        UiKit.safeShow(this, UiKit.dialog(this, theme).setTitle(R.string.title_pick_group).setItems(names, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int w) { cb.onPicked(groups.get(w)); }
        }));
    }

    private void confirmDeleteGroupForever(final XmlNode g) {
        UiKit.safeShow(this, UiKit.dialog(this, theme).setMessage(getString(R.string.label_delete_group_confirm, g.childText("Name", "Group")))
                .setPositiveButton(R.string.btn_delete, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        if (VaultSession.database == null) return;
                        VaultSession.database.deleteGroup(g, true);
                        if (AppPrefs.isAutoSave(VaultActivity.this)) saveNow();
                        refreshData();
                    }
                }).setNegativeButton(R.string.btn_cancel, null));
    }

    private void confirmEmptyRecycleBin() {
        UiKit.safeShow(this, UiKit.dialog(this, theme).setMessage(R.string.label_empty_recycle_confirm)
                .setPositiveButton(R.string.btn_delete, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        if (VaultSession.database == null) return;
                        VaultSession.database.emptyRecycleBin();
                        if (AppPrefs.isAutoSave(VaultActivity.this)) saveNow();
                        refreshData();
                    }
                }).setNegativeButton(R.string.btn_cancel, null));
    }

    private void requestIconImport() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("image/*");
        UiKit.launchForResultNow(this, i, REQ_IMPORT_ICON, false);
    }

    private void saveNow() {
        if (VaultSession.readOnly) {
            Toast.makeText(this, R.string.label_readonly_warn, Toast.LENGTH_SHORT).show();
            return;
        }
        overlay.show(getString(R.string.label_saving), VaultSession.vaultLabel);
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    VaultSession.saveActive(VaultActivity.this);
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (!UiKit.isAlive(VaultActivity.this)) return;
                            overlay.hide();
                            if (AppPrefs.showActionMessages(VaultActivity.this)) {
                                Toast.makeText(VaultActivity.this, R.string.label_saved, Toast.LENGTH_SHORT).show();
                            }
                            refreshData();
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (!UiKit.isAlive(VaultActivity.this)) return;
                            overlay.hide();
                            Toast.makeText(VaultActivity.this,
                                    getString(R.string.label_save_failed, e.getMessage()), Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        }).start();
    }

    private void reloadNow() {
        overlay.show(getString(R.string.label_reloading), VaultSession.vaultLabel);
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    VaultSession.reloadActive(VaultActivity.this);
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (!UiKit.isAlive(VaultActivity.this)) return;
                            overlay.hide();
                            Toast.makeText(VaultActivity.this, R.string.label_reloaded, Toast.LENGTH_SHORT).show();
                            refreshData();
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (!UiKit.isAlive(VaultActivity.this)) return;
                            overlay.hide();
                            Toast.makeText(VaultActivity.this, String.valueOf(e.getMessage()), Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        }).start();
    }

    @Override
    protected void onActivityResult(int reqCode, int resCode, Intent data) {
        super.onActivityResult(reqCode, resCode, data);
        if (BiometricHelperResult(reqCode, resCode)) return;
        if (resCode != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        if (reqCode == REQ_IMPORT_ICON) {
            overlay.show(getString(R.string.btn_import_icon), "");
            new Thread(new Runnable() {
                @Override public void run() {
                    try {
                        byte[] bytes = VaultSession.readUri(VaultActivity.this, uri);
                        if (bytes.length > 512 * 1024) throw new IllegalArgumentException("Icon too large (>512 KB)");
                        if (VaultSession.database == null) throw new IllegalStateException("Vault locked");
                        VaultSession.database.addCustomIcon(bytes, uri.getLastPathSegment());
                        KeePassIcons.clearCache();
                        runOnUiThread(() -> {
                            if (!UiKit.isAlive(VaultActivity.this)) return;
                            overlay.hide();
                            Toast.makeText(VaultActivity.this, R.string.label_icon_imported, Toast.LENGTH_SHORT).show();
                            refreshData();
                        });
                    } catch (final Exception e) {
                        runOnUiThread(() -> {
                            if (!UiKit.isAlive(VaultActivity.this)) return;
                            overlay.hide();
                            Toast.makeText(VaultActivity.this, String.valueOf(e.getMessage()), Toast.LENGTH_SHORT).show();
                        });
                    }
                }
            }).start();
        } else if (reqCode == REQ_MERGE_KDBX) {
            UiKit.textDialog(this, theme, getString(R.string.menu_merge), "", false, true, new UiKit.TextCallback() {
                @Override public void onText(final String pw) {
                    overlay.show(getString(R.string.label_merging), "");
                    new Thread(new Runnable() {
                        @Override public void run() {
                            try {
                                byte[] raw = VaultSession.readUri(VaultActivity.this, uri);
                                byte[] pwB = Bytes.utf8(pw);
                                KdbxDatabase other = KdbxCodec.read(raw, pwB, null);
                                Bytes.wipe(raw);
                                Bytes.wipe(pwB);
                                if (VaultSession.database == null) throw new IllegalStateException("Vault locked");
                                KdbxMerger.mergeInto(VaultSession.database, other);
                                VaultSession.database.dirty = true;
                                runOnUiThread(new Runnable() {
                                    @Override public void run() {
                                        if (!UiKit.isAlive(VaultActivity.this)) return;
                                        overlay.hide();
                                        Toast.makeText(VaultActivity.this, R.string.label_merged_ok, Toast.LENGTH_SHORT).show();
                                        refreshData();
                                    }
                                });
                            } catch (final Exception e) {
                                runOnUiThread(new Runnable() {
                                    @Override public void run() {
                                        if (!UiKit.isAlive(VaultActivity.this)) return;
                                        overlay.hide();
                                        Toast.makeText(VaultActivity.this, String.valueOf(e.getMessage()), Toast.LENGTH_LONG).show();
                                    }
                                });
                            }
                        }
                    }).start();
                }
            });
        }
    }

    private boolean BiometricHelperResult(int req, int res) {
        return com.lytso.vault.core.BiometricHelper.handleLegacyVerifyResult(req, res);
    }

    private void lockAndExit() {
        VaultSession.lock();
        Toast.makeText(this, R.string.label_locked, Toast.LENGTH_SHORT).show();
        finish();
        UiKit.slideBack(this);
    }

    @Override
    public void onBackPressed() {
        if (!searchQuery.isEmpty()) {
            searchQuery = "";
            buildUi();
        } else if (groupUuidStack.size() > 1) {
            groupUuidStack.remove(groupUuidStack.size() - 1);
            refreshData();
        } else if (AppPrefs.isLockOnBackRoot(this)) {
            lockAndExit();
        } else {
            moveTaskToBack(true);
        }
    }
}
