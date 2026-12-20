/*
 * Copyright 2026 Lytso.
 * Copyright 2019-2026 Jeremy Jamet / Kunzisoft (GroupActivity / SearchFragment parity).
 * GPL-3.0-or-later — Part of LytsoVault.
 * Fast ListView + ViewHolder browser, bespoke floating rounded rail-card sidebar (☰ + left-edge drag),
 * opposite contextual overflow (⋮), exact background-on-Back behavior, localized group/entry info,
 * streamlined Templates flow, in-place TOTP ticker, sort, filters, tags, recycle bin, merge & copy export.
 */
package com.lytso.vault.ui;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.lytso.vault.R;
import com.lytso.vault.cloudsync.CloudSyncManager;
import com.lytso.vault.cloudsync.SyncModels;
import com.lytso.vault.core.AppPrefs;
import com.lytso.vault.core.BiometricHelper;
import com.lytso.vault.core.ClipboardGuard;
import com.lytso.vault.core.KeyboardEntryHolder;
import com.lytso.vault.core.RecentVaultsStore;
import com.lytso.vault.core.VaultSession;
import com.lytso.vault.crypto.Bytes;
import com.lytso.vault.crypto.Totp;
import com.lytso.vault.kdbx.KdbxCodec;
import com.lytso.vault.kdbx.KdbxDatabase;
import com.lytso.vault.kdbx.KdbxMerger;
import com.lytso.vault.kdbx.XmlNode;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public final class VaultActivity extends Activity {
    private static final int REQ_MERGE_KDBX = 401;
    private static final int REQ_IMPORT_ICON = 402;
    private static final int REQ_SAVE_COPY = 403;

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

    /**
     * FrameLayout container adding smooth left-edge drag + scrim dim + subtle content parallax
     * for the floating rounded sidebar card without needing androidx.drawerlayout.
     */
    private final class SidebarHostLayout extends FrameLayout {
        private final int edgeZonePx;
        private final int touchSlop;
        private float downX, downY;
        private float startProgress;
        private boolean trackingEdge = false;
        private boolean dragging = false;
        private VelocityTracker vt;

        SidebarHostLayout(Context ctx) {
            super(ctx);
            edgeZonePx = UiKit.dp(ctx, 28);
            touchSlop = ViewConfiguration.get(ctx).getScaledTouchSlop();
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            if (sidebarPanel == null || sidebarWidthPx <= 0) return false;
            if (overlay != null && overlay.view().getVisibility() == View.VISIBLE) return false;
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = ev.getX();
                    downY = ev.getY();
                    startProgress = drawerProgress;
                    dragging = false;
                    trackingEdge = drawerOpen || downX <= edgeZonePx;
                    if (vt != null) vt.recycle();
                    vt = VelocityTracker.obtain();
                    vt.addMovement(ev);
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (!trackingEdge) return false;
                    if (vt != null) vt.addMovement(ev);
                    float dx = ev.getX() - downX;
                    float dy = ev.getY() - downY;
                    if (!drawerOpen && dx > touchSlop && Math.abs(dx) > Math.abs(dy) * 1.25f) {
                        dragging = true;
                        cancelDrawerAnim();
                        return true;
                    }
                    if (drawerOpen && Math.abs(dx) > touchSlop && Math.abs(dx) > Math.abs(dy) * 1.25f
                            && (downX > sidebarWidthPx || dx < 0)) {
                        dragging = true;
                        cancelDrawerAnim();
                        return true;
                    }
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    trackingEdge = false;
                    dragging = false;
                    if (vt != null) { vt.recycle(); vt = null; }
                    break;
            }
            return false;
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            if (!dragging && !trackingEdge) return super.onTouchEvent(ev);
            if (vt == null) vt = VelocityTracker.obtain();
            vt.addMovement(ev);
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_MOVE: {
                    float dx = ev.getX() - downX;
                    float p = startProgress + (dx / Math.max(1f, sidebarWidthPx));
                    setDrawerProgress(Math.max(0f, Math.min(1f, p)));
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    vt.computeCurrentVelocity(1000);
                    float vx = vt.getXVelocity();
                    vt.recycle();
                    vt = null;
                    boolean shouldOpen;
                    if (Math.abs(vx) > 480f) shouldOpen = vx > 0f;
                    else shouldOpen = drawerProgress >= 0.42f;
                    trackingEdge = false;
                    dragging = false;
                    setSidebarOpen(shouldOpen, true);
                    return true;
                }
            }
            return true;
        }
    }

    private VaultTheme theme;
    private final List<String> groupUuidStack = new ArrayList<String>();
    private final List<RowItem> items = new ArrayList<RowItem>();
    private KdbxDatabase.SearchParameters searchParams;
    private KdbxDatabase.SortOptions sortOpts;
    private String searchQuery = "";
    private String tagFilter = "";

    private LinearLayout mainContent;
    private ListView listView;
    private NodeAdapter adapter;
    private LinearLayout breadcrumbBar;
    private HorizontalScrollView tagStripScroll;
    private LinearLayout tagStrip;
    private EditText etSearch;
    private TextView tvMeta;
    private TextView tvBanner;
    private UiKit.ProgressOverlay overlay;
    private View sidebarScrim;
    private View overflowBtn;
    private PopupWindow overflowPopup;
    private LinearLayout sidebarPanel;
    private View sidebarStatusDot;
    private TextView sidebarStatusText;
    private int sidebarWidthPx;
    private float drawerProgress = 0f;
    private boolean drawerOpen = false;
    private ValueAnimator drawerAnim;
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
        drawerOpen = false;
        drawerProgress = 0f;
        buildUi();
        if (hasTotpVisible && AppPrefs.showOtpInList(this)) {
            totpHandler.postDelayed(totpTick, 1000L);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        totpHandler.removeCallbacks(totpTick);
        dismissOverflowPopup();
        cancelDrawerAnim();
    }

    @Override
    protected void onDestroy() {
        totpHandler.removeCallbacks(totpTick);
        dismissOverflowPopup();
        cancelDrawerAnim();
        BiometricHelper.onActivityDestroyed(this);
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
        cancelDrawerAnim();
        theme = VaultTheme.apply(this);
        final KdbxDatabase db = VaultSession.database;
        if (db == null) { finish(); return; }

        int screenW = getResources().getDisplayMetrics().widthPixels;
        sidebarWidthPx = Math.min(UiKit.dp(this, 304), Math.round(screenW * 0.80f));

        SidebarHostLayout outer = new SidebarHostLayout(this);
        mainContent = UiKit.vbox(this);
        mainContent.setBackgroundColor(theme.bg);

        // Leading hamburger (☰) — opposite ⋮ overflow on right
        View menuBtn = UiKit.iconButton(this, VectorIconView.ICON_MENU, theme.text, 40, v -> {
            VaultSession.touch();
            setSidebarOpen(!drawerOpen, true);
        });

        // Trailing: Save (when editable) + Sort + ⋮ (NO lock button near Save, NO Settings gear inside DB toolbar!)
        LinearLayout actions = UiKit.hbox(this);
        if (!VaultSession.readOnly) {
            actions.addView(UiKit.iconButton(this, VectorIconView.ICON_SAVE,
                    db.dirty ? theme.warn : theme.secondary, 36, v -> saveNow()));
        }
        actions.addView(UiKit.iconButton(this, VectorIconView.ICON_SORT, theme.textDim, 36, v -> {
            if (!UiKit.allowNav()) return;
            SortDialog.show(VaultActivity.this, theme, sortOpts, opts -> {
                sortOpts = opts;
                refreshData();
            });
        }));
        overflowBtn = UiKit.iconButton(this, VectorIconView.ICON_MORE, theme.text, 36, v -> {
            if (UiKit.allowNav()) showOverflowMenu();
        });
        actions.addView(overflowBtn);

        String title = VaultSession.vaultLabel.isEmpty() ? db.getDatabaseName() : VaultSession.vaultLabel;
        mainContent.addView(UiKit.topBarWithLeading(this, theme, title, menuBtn, actions));

        // Subtle metadata strip (format • cipher • KDF • count + Cloud badge)
        LinearLayout metaRow = UiKit.hbox(this);
        metaRow.setPadding(UiKit.dp(this, 16), 0, UiKit.dp(this, 16), UiKit.dp(this, 6));
        tvMeta = UiKit.mono(this, "", 10f, VaultSession.readOnly ? theme.warn : theme.textDim, false);
        metaRow.addView(tvMeta, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (VaultSession.managedFile != null) {
            SyncModels.VaultSyncConfig cfg = CloudSyncManager.getInstance(this).findConfigForFile(VaultSession.managedFile);
            if (cfg != null) {
                TextView badge = UiKit.mono(this, "● " + localizedSyncState(cfg.syncState), 9.5f,
                        cfg.syncState == SyncModels.SyncState.SYNCED || cfg.syncState == SyncModels.SyncState.MERGED
                                ? theme.secondary : theme.warn, true);
                badge.setOnClickListener(v -> {
                    Intent i = new Intent(VaultActivity.this, SettingsActivity.class);
                    i.putExtra(SettingsActivity.EXTRA_PANEL, SettingsActivity.PANEL_CLOUD);
                    UiKit.safeStart(VaultActivity.this, i, true);
                });
                metaRow.addView(badge);
            }
        }
        mainContent.addView(metaRow);
        mainContent.addView(UiKit.divider(this, theme));

        // Search row + filter button
        LinearLayout searchWrap = UiKit.vbox(this);
        searchWrap.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 8), UiKit.dp(this, 12), UiKit.dp(this, 4));
        LinearLayout searchRow = UiKit.hbox(this);
        etSearch = UiKit.input(this, theme, getString(R.string.hint_search), false);
        etSearch.setText(searchQuery);
        etSearch.setSelection(searchQuery.length());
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
        searchRow.addView(UiKit.iconButton(this, VectorIconView.ICON_FILTER, theme.accent, 38,
                v -> SearchFilterDialog.show(VaultActivity.this, theme, searchParams, p -> {
                    searchParams = p;
                    refreshData();
                })));
        searchWrap.addView(searchRow);

        // Discreet horizontal tag chips (shown ONLY when tags exist and showTags pref is on)
        tagStripScroll = new HorizontalScrollView(this);
        tagStripScroll.setHorizontalScrollBarEnabled(false);
        tagStrip = UiKit.hbox(this);
        tagStrip.setPadding(UiKit.dp(this, 2), UiKit.dp(this, 6), UiKit.dp(this, 2), 0);
        tagStripScroll.addView(tagStrip);
        tagStripScroll.setVisibility(View.GONE);
        searchWrap.addView(tagStripScroll);

        // Clickable breadcrumb bar
        HorizontalScrollView bcScroll = new HorizontalScrollView(this);
        bcScroll.setHorizontalScrollBarEnabled(false);
        breadcrumbBar = UiKit.hbox(this);
        breadcrumbBar.setPadding(UiKit.dp(this, 2), UiKit.dp(this, 6), UiKit.dp(this, 2), UiKit.dp(this, 4));
        bcScroll.addView(breadcrumbBar);
        searchWrap.addView(bcScroll);
        mainContent.addView(searchWrap);

        // Special banner (Recycle Bin)
        tvBanner = UiKit.mono(this, "", 11, theme.warn, true);
        tvBanner.setPadding(UiKit.dp(this, 14), UiKit.dp(this, 8), UiKit.dp(this, 14), UiKit.dp(this, 8));
        tvBanner.setBackgroundColor(theme.surfaceAlt);
        tvBanner.setVisibility(View.GONE);
        mainContent.addView(tvBanner);

        // Recycled ListView (fast for large vaults)
        listView = new ListView(this);
        listView.setDivider(null);
        listView.setDividerHeight(UiKit.dp(this, 10));
        listView.setPadding(UiKit.dp(this, 14), UiKit.dp(this, 6), UiKit.dp(this, 14), UiKit.dp(this, 96));
        listView.setClipToPadding(false);
        adapter = new NodeAdapter();
        listView.setAdapter(adapter);
        mainContent.addView(listView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        FrameLayout contentWrap = new FrameLayout(this);
        contentWrap.addView(mainContent, new FrameLayout.LayoutParams(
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
            fab.setElevation(UiKit.dp(this, 5));
            fab.setOnClickListener(v -> showAddDialog());
            contentWrap.addView(fab, fp);
        }

        outer.addView(contentWrap, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Dim scrim behind floating sidebar
        sidebarScrim = new View(this);
        sidebarScrim.setBackgroundColor(Color.argb(theme.isDark ? 165 : 110, 0, 0, 0));
        sidebarScrim.setAlpha(0f);
        sidebarScrim.setVisibility(View.GONE);
        sidebarScrim.setOnClickListener(v -> setSidebarOpen(false, true));
        outer.addView(sidebarScrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Bespoke floating rounded rail-card sidebar (inset top/bottom, 22dp right corners)
        sidebarPanel = buildSidebarPanel(db);
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(
                sidebarWidthPx, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START);
        int inset = UiKit.dp(this, 10);
        slp.topMargin = inset;
        slp.bottomMargin = inset;
        sidebarPanel.setTranslationX(-sidebarWidthPx - UiKit.dp(this, 16));
        sidebarPanel.setVisibility(View.INVISIBLE);
        outer.addView(sidebarPanel, slp);

        overlay = new UiKit.ProgressOverlay(this, theme);
        outer.addView(overlay.view(), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setDrawerProgress(drawerOpen ? 1f : 0f);
        refreshData();
        UiKit.attachRoot(this, outer, theme);
    }

    private LinearLayout buildSidebarPanel(final KdbxDatabase db) {
        LinearLayout panel = UiKit.vbox(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(theme.surface);
        float r = UiKit.dp(this, 22);
        bg.setCornerRadii(new float[]{ 0f, 0f, r, r, r, r, 0f, 0f });
        bg.setStroke(Math.max(1, UiKit.dp(this, 1)), theme.border);
        panel.setBackground(bg);
        panel.setElevation(UiKit.dp(this, 14));
        panel.setClickable(true);

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout topZone = UiKit.vbox(this);
        topZone.setPadding(UiKit.dp(this, 18), UiKit.dp(this, 20), UiKit.dp(this, 16), UiKit.dp(this, 12));

        // Top identity header: emblem + format pill + vault name + location + live status dot
        LinearLayout brandRow = UiKit.hbox(this);
        FrameLayout emblem = new FrameLayout(this);
        GradientDrawable emBg = new GradientDrawable();
        emBg.setColor(theme.accentSoft);
        emBg.setCornerRadius(UiKit.dp(this, 14));
        emBg.setStroke(Math.max(1, UiKit.dp(this, 1)), VaultTheme.withAlpha(theme.accent, 90));
        emblem.setBackground(emBg);
        emblem.addView(new VectorIconView(this, VectorIconView.ICON_SHIELD, theme.accent),
                new FrameLayout.LayoutParams(UiKit.dp(this, 24), UiKit.dp(this, 24), Gravity.CENTER));
        brandRow.addView(emblem, new LinearLayout.LayoutParams(UiKit.dp(this, 46), UiKit.dp(this, 46)));

        View spacer = new View(this);
        brandRow.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        TextView fmtPill = UiKit.mono(this, "KDBX " + db.versionLabel(), 9.5f, theme.accent, true);
        fmtPill.setBackground(theme.pillBadgeBg(this, theme.accentSoft));
        fmtPill.setPadding(UiKit.dp(this, 9), UiKit.dp(this, 4), UiKit.dp(this, 9), UiKit.dp(this, 4));
        brandRow.addView(fmtPill);
        topZone.addView(brandRow, UiKit.matchWrap(0, UiKit.dp(this, 14)));

        String name = db.getDatabaseName();
        if (name.isEmpty()) name = VaultSession.vaultLabel;
        TextView tvName = UiKit.text(this, name, 19f, theme.text, true);
        tvName.setMaxLines(2);
        tvName.setEllipsize(TextUtils.TruncateAt.END);
        topZone.addView(tvName);

        String subSpec = db.cipherLabel() + " • " + db.kdfLabel();
        topZone.addView(UiKit.mono(this, subSpec, 10f, theme.textDim, false),
                UiKit.matchWrap(UiKit.dp(this, 3), UiKit.dp(this, 6)));

        String loc = VaultSession.managedFile != null ? VaultSession.managedFile.getName()
                : (VaultSession.sourceUri != null
                        ? RecentVaultsStore.resolveDisplayName(this, VaultSession.sourceUri, VaultSession.vaultLabel)
                        : "");
        if (loc != null && !loc.isEmpty()) {
            TextView tvLoc = UiKit.text(this, loc, 11.5f, theme.textDim, false);
            tvLoc.setMaxLines(1);
            tvLoc.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            topZone.addView(tvLoc, UiKit.matchWrap(0, UiKit.dp(this, 8)));
        }

        // Live save-state pill
        LinearLayout statusRow = UiKit.hbox(this);
        sidebarStatusDot = new View(this);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(UiKit.dp(this, 7), UiKit.dp(this, 7));
        dlp.rightMargin = UiKit.dp(this, 7);
        statusRow.addView(sidebarStatusDot, dlp);
        sidebarStatusText = UiKit.mono(this, "", 10f, theme.textDim, true);
        statusRow.addView(sidebarStatusText);
        topZone.addView(statusRow, UiKit.matchWrap(0, UiKit.dp(this, 16)));
        refreshSidebarStatus();

        topZone.addView(UiKit.divider(this, theme));

        // Group 1: Vault actions
        topZone.addView(UiKit.sectionLabel(this, theme, getString(R.string.sidebar_section_vault)));
        topZone.addView(sidebarItem(VectorIconView.ICON_MERGE, getString(R.string.menu_merge_from),
                theme.accent, false, () -> {
                    setSidebarOpen(false, false);
                    launchMergePicker();
                }));
        topZone.addView(sidebarItem(VectorIconView.ICON_SAVE, getString(R.string.menu_save_copy_to),
                theme.secondary, false, () -> {
                    setSidebarOpen(false, false);
                    launchSaveCopyPicker();
                }));

        // Group 2: App (Settings lives in sidebar while inside DB!)
        topZone.addView(UiKit.sectionLabel(this, theme, getString(R.string.sidebar_section_app)));
        topZone.addView(sidebarItem(VectorIconView.ICON_SETTINGS, getString(R.string.btn_settings),
                theme.text, false, () -> {
                    setSidebarOpen(false, false);
                    UiKit.safeStart(VaultActivity.this, new Intent(VaultActivity.this, SettingsActivity.class), true);
                }));
        topZone.addView(sidebarItem(VectorIconView.ICON_INFO, getString(R.string.set_about),
                theme.textDim, false, () -> {
                    setSidebarOpen(false, false);
                    Intent i = new Intent(VaultActivity.this, SettingsActivity.class);
                    i.putExtra(SettingsActivity.EXTRA_PANEL, SettingsActivity.PANEL_ABOUT);
                    UiKit.safeStart(VaultActivity.this, i, true);
                }));

        scroll.addView(topZone);
        panel.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Bottom thumb-safe danger zone: Lock separated far from Save to prevent accidental locks!
        LinearLayout bottomZone = UiKit.vbox(this);
        bottomZone.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 8), UiKit.dp(this, 16), UiKit.dp(this, 14));
        bottomZone.addView(UiKit.divider(this, theme));
        View lockItem = sidebarItem(VectorIconView.ICON_LOCK, getString(R.string.btn_lock),
                theme.danger, true, () -> {
                    setSidebarOpen(false, false);
                    lockAndExit();
                });
        LinearLayout.LayoutParams llp = UiKit.matchWrap(UiKit.dp(this, 10), 0);
        bottomZone.addView(lockItem, llp);
        panel.addView(bottomZone);
        return panel;
    }

    private View sidebarItem(int icon, String label, int tint, boolean dangerBg, final Runnable onClick) {
        LinearLayout row = UiKit.hbox(this);
        row.setMinimumHeight(UiKit.dp(this, 50));
        row.setPadding(UiKit.dp(this, 14), UiKit.dp(this, 10), UiKit.dp(this, 14), UiKit.dp(this, 10));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(dangerBg ? VaultTheme.withAlpha(theme.danger, theme.isDark ? 34 : 22) : Color.TRANSPARENT);
        gd.setCornerRadius(UiKit.dp(this, 14));
        if (dangerBg) gd.setStroke(Math.max(1, UiKit.dp(this, 1)), VaultTheme.withAlpha(theme.danger, 95));
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(UiKit.dp(this, 14));
        row.setBackground(new RippleDrawable(
                ColorStateList.valueOf(VaultTheme.withAlpha(dangerBg ? theme.danger : theme.accent, 42)), gd, mask));

        VectorIconView iv = new VectorIconView(this, icon, tint);
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(UiKit.dp(this, 21), UiKit.dp(this, 21));
        ip.rightMargin = UiKit.dp(this, 14);
        row.addView(iv, ip);

        TextView tv = UiKit.text(this, label, 14.5f, dangerBg ? theme.danger : theme.text, true);
        tv.setMaxLines(1);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.setOnClickListener(v -> onClick.run());
        row.setLayoutParams(UiKit.matchWrap(UiKit.dp(this, 2), UiKit.dp(this, 2)));
        return row;
    }

    private void refreshSidebarStatus() {
        KdbxDatabase db = VaultSession.database;
        if (db == null || sidebarStatusDot == null || sidebarStatusText == null) return;
        int col;
        String label;
        if (VaultSession.readOnly) {
            col = theme.warn;
            label = getString(R.string.label_readonly_short);
        } else if (db.dirty) {
            col = theme.warn;
            label = getString(R.string.label_unsaved_short);
        } else {
            col = theme.secondary;
            label = getString(R.string.label_saved_short);
        }
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(col);
        sidebarStatusDot.setBackground(dot);
        sidebarStatusText.setText(label);
        sidebarStatusText.setTextColor(col);
    }

    private void cancelDrawerAnim() {
        if (drawerAnim != null) {
            drawerAnim.cancel();
            drawerAnim = null;
        }
    }

    private void setDrawerProgress(float p) {
        drawerProgress = Math.max(0f, Math.min(1f, p));
        if (sidebarPanel != null) {
            float closedX = -sidebarWidthPx - UiKit.dp(this, 16);
            sidebarPanel.setTranslationX(closedX + (0f - closedX) * drawerProgress);
            sidebarPanel.setVisibility(drawerProgress > 0.005f ? View.VISIBLE : View.INVISIBLE);
        }
        if (sidebarScrim != null) {
            sidebarScrim.setAlpha(drawerProgress);
            sidebarScrim.setVisibility(drawerProgress > 0.005f ? View.VISIBLE : View.GONE);
        }
        if (mainContent != null) {
            // Subtle calm parallax push on content
            mainContent.setTranslationX(drawerProgress * UiKit.dp(this, 16));
            float scale = 1f - drawerProgress * 0.018f;
            mainContent.setScaleX(scale);
            mainContent.setScaleY(scale);
        }
    }

    private void setSidebarOpen(final boolean open, boolean animate) {
        cancelDrawerAnim();
        drawerOpen = open;
        if (open) refreshSidebarStatus();
        float target = open ? 1f : 0f;
        if (!animate || Math.abs(drawerProgress - target) < 0.01f) {
            setDrawerProgress(target);
            return;
        }
        drawerAnim = ValueAnimator.ofFloat(drawerProgress, target);
        drawerAnim.setDuration(220L);
        drawerAnim.setInterpolator(new DecelerateInterpolator(1.7f));
        drawerAnim.addUpdateListener(anim -> setDrawerProgress((Float) anim.getAnimatedValue()));
        drawerAnim.start();
    }

    private String localizedSyncState(SyncModels.SyncState s) {
        switch (s) {
            case SYNCING: return getString(R.string.cs_state_syncing);
            case SYNCED: return getString(R.string.label_saved_short);
            case MERGED: return getString(R.string.cs_state_merged);
            case CONFLICT_SAVED: return getString(R.string.cs_state_conflict);
            case REMOTE_MISSING: return getString(R.string.cs_state_missing);
            case ERROR: return getString(R.string.cs_state_error);
            default: return getString(R.string.label_saved_short);
        }
    }

    private void refreshData() {
        KdbxDatabase db = VaultSession.database;
        if (db == null) return;
        items.clear();
        hasTotpVisible = false;

        // Discreet horizontal tag chips when tags exist
        if (tagStrip != null && tagStripScroll != null) {
            tagStrip.removeAllViews();
            List<String> allTags = AppPrefs.showTags(this) ? db.getAllTags() : new ArrayList<String>();
            if (allTags.isEmpty()) {
                tagStripScroll.setVisibility(View.GONE);
            } else {
                tagStripScroll.setVisibility(View.VISIBLE);
                for (final String tag : allTags) {
                    boolean active = tag.equalsIgnoreCase(tagFilter);
                    TextView chip = UiKit.mono(this, "# " + tag, 10.5f,
                            active ? theme.onAccent : theme.textDim, active);
                    GradientDrawable gd = new GradientDrawable();
                    gd.setColor(active ? theme.accent : theme.surfaceAlt);
                    gd.setCornerRadius(UiKit.dp(this, 99));
                    gd.setStroke(Math.max(1, UiKit.dp(this, 1)), active ? theme.accent : theme.border);
                    chip.setBackground(gd);
                    chip.setPadding(UiKit.dp(this, 10), UiKit.dp(this, 5), UiKit.dp(this, 10), UiKit.dp(this, 5));
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    lp.rightMargin = UiKit.dp(this, 6);
                    chip.setOnClickListener(v -> {
                        tagFilter = active ? "" : tag;
                        refreshData();
                    });
                    tagStrip.addView(chip, lp);
                }
            }
        }

        // Breadcrumbs (100% localized!)
        breadcrumbBar.removeAllViews();
        String qTrim = searchQuery.trim();
        if (!qTrim.isEmpty() || !tagFilter.isEmpty()) {
            String lbl = !qTrim.isEmpty()
                    ? getString(R.string.label_search_badge, qTrim)
                    : getString(R.string.label_tag_badge, tagFilter);
            breadcrumbBar.addView(UiKit.mono(this, lbl, 11, theme.accent, true));
            TextView clr = UiKit.mono(this, "  [×]", 11, theme.danger, true);
            clr.setOnClickListener(v -> {
                searchQuery = "";
                tagFilter = "";
                if (etSearch != null) etSearch.setText("");
                refreshData();
            });
            breadcrumbBar.addView(clr);
        } else {
            for (int i = 0; i < groupUuidStack.size(); i++) {
                final int idx = i;
                XmlNode g = db.findGroupByUuid(groupUuidStack.get(i));
                if (g == null) continue;
                if (i > 0) breadcrumbBar.addView(UiKit.mono(this, " / ", 11, theme.textDim, false));
                String name = UiKit.displayGroupName(this, db, g);
                TextView tv = UiKit.mono(this, name, 11, i == groupUuidStack.size() - 1 ? theme.accent : theme.textDim, true);
                tv.setOnClickListener(v -> {
                    while (groupUuidStack.size() > idx + 1) groupUuidStack.remove(groupUuidStack.size() - 1);
                    refreshData();
                });
                breadcrumbBar.addView(tv);
            }
        }

        XmlNode cur = currentGroup();
        boolean inRecycle = cur != null && db.isInRecycleBin(cur);
        if (inRecycle) {
            int rbEntries = KdbxDatabase.countEntriesRec(cur);
            int rbGroups = KdbxDatabase.countSubgroupsRec(cur);
            int rbTotal = rbEntries + rbGroups;
            String rbTitle = UiKit.displayGroupName(this, db, cur).toUpperCase(Locale.getDefault());
            if (rbTotal == 0) {
                tvBanner.setText(getString(R.string.label_recycle_banner_empty, rbTitle));
                tvBanner.setTextColor(theme.textDim);
                tvBanner.setOnClickListener(null);
                tvBanner.setClickable(false);
            } else {
                String totalStr = getResources().getQuantityString(R.plurals.items_count, rbTotal, rbTotal);
                String entriesStr = getResources().getQuantityString(R.plurals.entries_count, rbEntries, rbEntries);
                String groupsStr = getResources().getQuantityString(R.plurals.groups_count, rbGroups, rbGroups);
                tvBanner.setText(getString(R.string.label_recycle_banner_stats,
                        rbTitle, totalStr, entriesStr, groupsStr));
                tvBanner.setTextColor(theme.warn);
                tvBanner.setClickable(true);
                tvBanner.setOnClickListener(v -> {
                    if (!VaultSession.readOnly) confirmEmptyRecycleBin();
                });
            }
            tvBanner.setVisibility(View.VISIBLE);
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
                addEntryRow(e);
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
            int total = db.countEntries();
            String stateTail = VaultSession.readOnly ? " • " + getString(R.string.label_readonly_short)
                    : (db.dirty ? " • " + getString(R.string.label_unsaved_short) : "");
            tvMeta.setText(db.versionLabel() + " • " + db.cipherLabel() + " • " + db.kdfLabel()
                    + " • " + getResources().getQuantityString(R.plurals.entries_count, total, total)
                    + stateTail);
        }
        refreshSidebarStatus();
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
                h.tvOtp.setText(h.boundTotp.formatCode(code)
                        + (h.boundTotp.type == Totp.Type.HOTP ? " (HOTP)" : "  (" + rem + "s)"));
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
                LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(
                        UiKit.dp(VaultActivity.this, 32), UiKit.dp(VaultActivity.this, 32));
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
                h.tvTitle.setText(UiKit.displayGroupName(VaultActivity.this, db, item.node));
                h.tvTitle.setTextColor(expired ? theme.danger : theme.text);
                if (AppPrefs.showGroupEntryCount(VaultActivity.this)) {
                    int cnt = AppPrefs.recursiveEntryCount(VaultActivity.this)
                            ? KdbxDatabase.countEntriesRec(item.node)
                            : item.node.childrenNamed("Entry").size();
                    h.tvSub.setText(getResources().getQuantityString(R.plurals.entries_count, cnt, cnt));
                    h.tvSub.setVisibility(View.VISIBLE);
                } else {
                    h.tvSub.setVisibility(View.GONE);
                }
                h.tvOtp.setVisibility(View.GONE);
                h.btnCopy.setVisibility(View.GONE);
            } else {
                String title = UiKit.displayEntryTitle(VaultActivity.this, item.node);
                String user = KdbxDatabase.getEntryString(item.node, "UserName");
                h.tvTitle.setText(expired ? title + " • " + getString(R.string.label_expired_badge) : title);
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
                    h.tvOtp.setText(item.totp.formatCode(code)
                            + (item.totp.type == Totp.Type.HOTP ? " (HOTP)" : "  (" + rem + "s)"));
                    h.tvOtp.setTextColor((item.totp.type == Totp.Type.TOTP && rem <= 5) ? theme.warn : theme.accent);
                    h.tvOtp.setVisibility(code.isEmpty() ? View.GONE : View.VISIBLE);
                    h.tvOtp.setOnClickListener(v -> ClipboardGuard.copySensitive(VaultActivity.this, "OTP",
                            item.totp.safeGenerate(System.currentTimeMillis() / 1000L), true));
                } else {
                    h.tvOtp.setVisibility(View.GONE);
                }
                h.btnCopy.setVisibility(View.VISIBLE);
                h.btnCopy.setOnClickListener(v -> {
                    VaultSession.touch();
                    UserVerificationDialog.ensureVerified(VaultActivity.this, theme,
                            getString(R.string.label_uv_copy_pw), () -> ClipboardGuard.copySensitive(
                                    VaultActivity.this, getString(R.string.label_password),
                                    KdbxDatabase.getEntryString(item.node, "Password"), true));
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

            h.card.setOnClickListener(v -> {
                VaultSession.touch();
                if (item.isGroup) {
                    groupUuidStack.add(item.node.childText("UUID", ""));
                    refreshData();
                } else {
                    Intent i = new Intent(VaultActivity.this, EntryDetailActivity.class);
                    i.putExtra(EntryDetailActivity.EXTRA_UUID, item.node.childText("UUID", ""));
                    UiKit.safeStart(VaultActivity.this, i, true);
                }
            });
            h.card.setOnLongClickListener(v -> {
                if (item.isGroup) showGroupMenu(item.node);
                else showEntryMenu(item.node);
                return true;
            });
            return convertView;
        }
    }

    /**
     * Clean opposite-side ⋮ menu: Merge data & Reload data at top, subtle divider, then inspection & Recycle Bin action.
     */
    private void dismissOverflowPopup() {
        if (overflowPopup != null) {
            try { overflowPopup.dismiss(); } catch (Throwable ignored) {}
            overflowPopup = null;
        }
    }

    /**
     * Compact PopupWindow anchored right beneath the ⋮ button (never eats the whole screen!).
     */
    private void showOverflowMenu() {
        final KdbxDatabase db = VaultSession.database;
        final XmlNode cur = currentGroup();
        if (db == null || overflowBtn == null || !overflowBtn.isAttachedToWindow()) return;
        dismissOverflowPopup();
        final boolean inRecycle = cur != null && db.isInRecycleBin(cur);
        final boolean rbHasItems = inRecycle && (KdbxDatabase.countEntriesRec(cur) + KdbxDatabase.countSubgroupsRec(cur)) > 0;

        LinearLayout card = UiKit.vbox(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(theme.surface);
        bg.setCornerRadius(UiKit.dp(this, 16));
        bg.setStroke(Math.max(1, UiKit.dp(this, 1)), theme.border);
        card.setBackground(bg);
        card.setElevation(UiKit.dp(this, 10));
        card.setPadding(UiKit.dp(this, 8), UiKit.dp(this, 8), UiKit.dp(this, 8), UiKit.dp(this, 8));

        card.addView(menuRow(VectorIconView.ICON_MERGE, getString(R.string.menu_merge_data), theme.accent, () -> {
            dismissOverflowPopup();
            launchMergePicker();
        }));
        card.addView(menuRow(VectorIconView.ICON_REFRESH, getString(R.string.menu_reload_data), theme.secondary, () -> {
            dismissOverflowPopup();
            reloadNow();
        }));

        View sep = UiKit.divider(this, theme);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, UiKit.dp(this, 1)));
        sp.topMargin = UiKit.dp(this, 5);
        sp.bottomMargin = UiKit.dp(this, 5);
        card.addView(sep, sp);

        card.addView(menuRow(VectorIconView.ICON_FOLDER, getString(R.string.menu_category_info), theme.text, () -> {
            dismissOverflowPopup();
            if (cur != null) showGroupInfo(cur);
        }));
        card.addView(menuRow(VectorIconView.ICON_INFO, getString(R.string.menu_db_info), theme.text, () -> {
            dismissOverflowPopup();
            showDbInfo();
        }));
        if (rbHasItems && !VaultSession.readOnly) {
            View sep2 = UiKit.divider(this, theme);
            LinearLayout.LayoutParams sp2 = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, UiKit.dp(this, 1)));
            sp2.topMargin = UiKit.dp(this, 5);
            sp2.bottomMargin = UiKit.dp(this, 5);
            card.addView(sep2, sp2);
            card.addView(menuRow(VectorIconView.ICON_TRASH, getString(R.string.menu_empty_recycle), theme.danger, () -> {
                dismissOverflowPopup();
                confirmEmptyRecycleBin();
            }));
        }

        int popW = Math.min(UiKit.dp(this, 248), Math.round(getResources().getDisplayMetrics().widthPixels * 0.72f));
        card.measure(
                View.MeasureSpec.makeMeasureSpec(popW, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int popH = card.getMeasuredHeight();
        final PopupWindow pw = new PopupWindow(card, popW, popH, true);
        pw.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        pw.setOutsideTouchable(true);
        pw.setElevation(UiKit.dp(this, 10));
        pw.setOnDismissListener(() -> { if (overflowPopup == pw) overflowPopup = null; });
        overflowPopup = pw;

        card.setAlpha(0f);
        card.setScaleX(0.92f);
        card.setScaleY(0.92f);
        card.setPivotX(popW);
        card.setPivotY(0f);
        int xOff = overflowBtn.getWidth() - popW;
        pw.showAsDropDown(overflowBtn, xOff, UiKit.dp(this, 6));
        card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(140L).start();
    }

    private View menuRow(int icon, String label, int tint, final Runnable action) {
        LinearLayout row = UiKit.hbox(this);
        row.setMinimumHeight(UiKit.dp(this, 44));
        row.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 9), UiKit.dp(this, 12), UiKit.dp(this, 9));
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(UiKit.dp(this, 12));
        row.setBackground(new RippleDrawable(
                ColorStateList.valueOf(VaultTheme.withAlpha(tint, 40)), null, mask));
        VectorIconView iv = new VectorIconView(this, icon, tint);
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(UiKit.dp(this, 19), UiKit.dp(this, 19));
        ip.rightMargin = UiKit.dp(this, 12);
        row.addView(iv, ip);
        row.addView(UiKit.text(this, label, 14f, tint == theme.danger ? theme.danger : theme.text, false));
        row.setOnClickListener(v -> action.run());
        return row;
    }

    private void showGroupInfo(final XmlNode group) {
        final KdbxDatabase db = VaultSession.database;
        if (db == null || group == null) return;
        DateFormat df = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, Locale.getDefault());
        long creMs = db.getTimeEpochMs(group, "CreationTime");
        long modMs = db.getTimeEpochMs(group, "LastModificationTime");
        long accMs = db.getTimeEpochMs(group, "LastAccessTime");
        long expMs = db.getTimeEpochMs(group, "ExpiryTime");
        boolean hasExp = "True".equalsIgnoreCase(group.getOrCreateChild("Times").childText("Expires", "False"));

        String searchRaw = group.childText("EnableSearching", "null");
        boolean searchEff = db.resolveEffectiveGroupBool(group, "EnableSearching", true);
        String searchText = formatInheritLabel(searchRaw, searchEff);

        String autoRaw = group.childText("EnableAutoType", "null");
        boolean autoEff = db.resolveEffectiveGroupBool(group, "EnableAutoType", true);
        String autoText = formatInheritLabel(autoRaw, autoEff);

        String tags = group.childText("Tags", "");
        String notes = group.childText("Notes", "");
        String uuid = group.childText("UUID", "");

        StringBuilder sb = new StringBuilder();
        sb.append(getString(R.string.label_expires)).append(": ");
        if (hasExp && UiKit.isSaneExpiry(expMs)) {
            sb.append(df.format(new Date(expMs)));
            if (db.isExpired(group)) sb.append(" (").append(getString(R.string.label_expired_badge)).append(')');
        } else {
            sb.append(getString(R.string.label_expires_never));
        }
        if (creMs > 0) sb.append('\n').append(getString(R.string.label_created, df.format(new Date(creMs))));
        if (modMs > 0) sb.append('\n').append(getString(R.string.label_modified, df.format(new Date(modMs))));
        if (accMs > 0) sb.append('\n').append(getString(R.string.label_last_access, df.format(new Date(accMs))));
        sb.append('\n').append(getString(R.string.label_searchable)).append(": ").append(searchText);
        sb.append('\n').append(getString(R.string.label_autotype)).append(": ").append(autoText);
        sb.append('\n').append(getString(R.string.label_direct_entries, group.childrenNamed("Entry").size()));
        sb.append('\n').append(getString(R.string.label_recursive_entries, KdbxDatabase.countEntriesRec(group)));
        sb.append('\n').append(getString(R.string.label_subgroups_count, KdbxDatabase.countSubgroupsRec(group)));
        if (!tags.isEmpty()) sb.append('\n').append(getString(R.string.info_tags, tags));
        if (!notes.isEmpty()) sb.append('\n').append(getString(R.string.info_notes, notes));
        sb.append("\nUUID: ").append(uuid);

        UiKit.safeShow(this, UiKit.dialog(this, theme)
                .setTitle(UiKit.displayGroupName(this, db, group))
                .setMessage(sb.toString())
                .setNeutralButton(R.string.btn_copy_uuid, (d, w) -> copyUuid(uuid))
                .setPositiveButton(android.R.string.ok, null));
    }

    private String formatInheritLabel(String raw, boolean effective) {
        String effWord = getString(effective ? R.string.label_yes : R.string.label_no);
        if ("True".equalsIgnoreCase(raw)) return getString(R.string.label_yes);
        if ("False".equalsIgnoreCase(raw)) return getString(R.string.label_no);
        return getString(R.string.label_inherit_effective, effWord);
    }

    private void copyUuid(String uuid) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null && uuid != null) {
            cm.setPrimaryClip(ClipData.newPlainText("UUID", uuid));
            Toast.makeText(this, R.string.label_uuid_copied, Toast.LENGTH_SHORT).show();
        }
    }

    private void showDbInfo() {
        KdbxDatabase db = VaultSession.database;
        if (db == null) return;
        String kdfLine = db.getKdfMemoryBytes() > 0
                ? getString(R.string.info_kdf_params, db.kdfLabel(), db.getKdfRounds(),
                        db.getKdfMemoryBytes() / (1024L * 1024L), db.getKdfParallelism())
                : getString(R.string.info_kdf_rounds_only, db.kdfLabel(), db.getKdfRounds());
        String msg = getString(R.string.label_db_name) + ": " + db.getDatabaseName()
                + "\n" + getString(R.string.info_format, db.versionLabel())
                + "\n" + getString(R.string.info_cipher, db.cipherLabel())
                + "\n" + kdfLine
                + "\n" + getString(R.string.info_compression,
                        getString(db.isCompressed() ? R.string.label_comp_gzip : R.string.label_comp_none))
                + "\n" + getString(R.string.info_entries, db.countEntries())
                + "\n" + getString(R.string.info_groups, db.getAllGroups().size())
                + "\n" + getString(R.string.info_custom_icons, db.getCustomIcons().size())
                + "\n" + getString(R.string.info_binaries, db.innerBinaries.size())
                + "\n" + getString(R.string.info_mode,
                        getString(VaultSession.readOnly ? R.string.label_mode_ro : R.string.label_mode_rw));
        UiKit.safeShow(this, UiKit.dialog(this, theme)
                .setTitle(R.string.menu_db_info)
                .setMessage(msg)
                .setPositiveButton(android.R.string.ok, null));
    }

    private void openTemplatesGroup() {
        if (VaultSession.database == null) return;
        XmlNode g = VaultSession.database.ensureTemplatesGroup();
        groupUuidStack.clear();
        groupUuidStack.add(VaultSession.database.getRootGroup().childText("UUID", ""));
        groupUuidStack.add(g.childText("UUID", ""));
        refreshData();
    }

    private void showAddDialog() {
        String[] opts = {
            getString(R.string.btn_add_entry),
            getString(R.string.btn_add_group),
            getString(R.string.btn_add_from_template),
            getString(R.string.title_generator)
        };
        UiKit.safeShow(this, UiKit.dialog(this, theme).setItems(opts, (d, w) -> {
            if (VaultSession.database == null) return;
            if (w == 0) {
                Intent i = new Intent(VaultActivity.this, EntryEditActivity.class);
                i.putExtra(EntryEditActivity.EXTRA_GROUP_UUID, currentGroup().childText("UUID", ""));
                UiKit.safeStart(VaultActivity.this, i, true);
            } else if (w == 1) {
                GroupEditDialog.show(VaultActivity.this, theme, VaultSession.database,
                        currentGroup(), null, new GroupEditDialog.Callback() {
                            @Override public void onSaved(XmlNode group) {
                                if (AppPrefs.isAutoSave(VaultActivity.this)) saveNow();
                                refreshData();
                            }
                            @Override public void onRequestImportCustomIcon() { requestIconImport(); }
                        });
            } else if (w == 2) {
                pickTemplateToCreate();
            } else {
                UiKit.safeStart(VaultActivity.this, new Intent(VaultActivity.this, GeneratorActivity.class), true);
            }
        }));
    }

    private void pickTemplateToCreate() {
        final KdbxDatabase db = VaultSession.database;
        if (db == null) return;
        final List<XmlNode> tpls = db.getTemplates();
        if (tpls.isEmpty()) {
            UiKit.safeShow(this, UiKit.dialog(this, theme)
                    .setTitle(R.string.label_templates)
                    .setMessage(R.string.label_templates_empty_explain)
                    .setPositiveButton(R.string.btn_create_first_template, (d, w) -> {
                        if (VaultSession.database == null) return;
                        XmlNode tg = VaultSession.database.ensureTemplatesGroup();
                        Intent i = new Intent(VaultActivity.this, EntryEditActivity.class);
                        i.putExtra(EntryEditActivity.EXTRA_GROUP_UUID, tg.childText("UUID", ""));
                        UiKit.safeStart(VaultActivity.this, i, true);
                    })
                    .setNegativeButton(R.string.btn_cancel, null));
            return;
        }
        String[] names = new String[tpls.size()];
        for (int i = 0; i < tpls.size(); i++) names[i] = UiKit.displayEntryTitle(this, tpls.get(i));
        UiKit.safeShow(this, UiKit.dialog(this, theme)
                .setTitle(R.string.btn_add_from_template)
                .setItems(names, (d, w) -> {
                    if (VaultSession.database == null) return;
                    XmlNode created = VaultSession.database.createEntryFromTemplate(currentGroup(), tpls.get(w));
                    Intent i = new Intent(VaultActivity.this, EntryEditActivity.class);
                    i.putExtra(EntryEditActivity.EXTRA_ENTRY_UUID, created.childText("UUID", ""));
                    UiKit.safeStart(VaultActivity.this, i, true);
                })
                .setNeutralButton(R.string.btn_manage_templates, (d, w) -> openTemplatesGroup())
                .setNegativeButton(R.string.btn_cancel, null));
    }

    private void showGroupMenu(final XmlNode group) {
        final KdbxDatabase db = VaultSession.database;
        if (db == null || group == null) return;
        final boolean inRb = db.isInRecycleBin(group);
        final String displayName = UiKit.displayGroupName(this, db, group);
        if (inRb) {
            showRecycleBinSheet(displayName,
                    () -> confirmRestoreGroup(group, displayName),
                    () -> confirmDeleteGroupForever(group));
            return;
        }
        String[] opts = {
            getString(R.string.btn_open_vault),
            getString(R.string.menu_category_info),
            getString(R.string.btn_edit_group),
            getString(R.string.btn_move),
            getString(R.string.btn_delete)
        };
        UiKit.safeShow(this, UiKit.dialog(this, theme)
                .setTitle(displayName)
                .setItems(opts, (d, w) -> {
                    if (VaultSession.database == null) return;
                    if (w == 0) { groupUuidStack.add(group.childText("UUID", "")); refreshData(); }
                    else if (w == 1) showGroupInfo(group);
                    else if (w == 2) {
                        GroupEditDialog.show(VaultActivity.this, theme, db, currentGroup(), group, new GroupEditDialog.Callback() {
                            @Override public void onSaved(XmlNode g) {
                                if (AppPrefs.isAutoSave(VaultActivity.this)) saveNow();
                                refreshData();
                            }
                            @Override public void onRequestImportCustomIcon() { requestIconImport(); }
                        });
                    } else if (w == 3) pickGroupTarget(target -> {
                        if (VaultSession.database == null) return;
                        db.moveGroup(group, target);
                        if (AppPrefs.isAutoSave(VaultActivity.this)) saveNow();
                        refreshData();
                    });
                    else {
                        boolean rbOn = db.isRecycleBinEnabled();
                        UiKit.safeShow(this, UiKit.dialog(this, theme)
                                .setMessage(getString(rbOn ? R.string.label_delete_group_move_recycle_confirm
                                        : R.string.label_delete_group_confirm, displayName))
                                .setPositiveButton(R.string.btn_delete, (d2, w2) -> {
                                    if (VaultSession.database == null) return;
                                    db.deleteGroup(group, false);
                                    if (AppPrefs.isAutoSave(VaultActivity.this)) saveNow();
                                    refreshData();
                                })
                                .setNegativeButton(R.string.btn_cancel, null));
                    }
                }));
    }

    private void showEntryMenu(final XmlNode entry) {
        final KdbxDatabase db = VaultSession.database;
        if (db == null || entry == null) return;
        final boolean inRb = db.isInRecycleBin(entry);
        final String displayName = UiKit.displayEntryTitle(this, entry);
        if (inRb) {
            showRecycleBinSheet(displayName,
                    () -> confirmRestoreEntry(entry, displayName),
                    () -> confirmDeleteEntryForever(entry, displayName));
            return;
        }
        String[] opts = {
            getString(R.string.btn_copy_user),
            getString(R.string.btn_copy_pass),
            getString(R.string.btn_send_magikeyboard),
            getString(R.string.btn_duplicate),
            getString(R.string.btn_save_as_template),
            getString(R.string.btn_move),
            getString(R.string.btn_copy_to_group),
            getString(R.string.btn_delete)
        };
        UiKit.safeShow(this, UiKit.dialog(this, theme)
                .setTitle(displayName)
                .setItems(opts, (d, w) -> {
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
                    } else if (w == 4) {
                        XmlNode tg = db.ensureTemplatesGroup();
                        db.copyEntryToGroup(entry, tg);
                        if (AppPrefs.isAutoSave(VaultActivity.this)) saveNow();
                        Toast.makeText(VaultActivity.this, R.string.label_saved_template, Toast.LENGTH_SHORT).show();
                    } else if (w == 5) pickGroupTarget(target -> {
                        if (VaultSession.database == null) return;
                        db.moveEntry(entry, target);
                        if (AppPrefs.isAutoSave(VaultActivity.this)) saveNow();
                        refreshData();
                    });
                    else if (w == 6) pickGroupTarget(target -> {
                        if (VaultSession.database == null) return;
                        db.copyEntryToGroup(entry, target);
                        if (AppPrefs.isAutoSave(VaultActivity.this)) saveNow();
                        refreshData();
                    });
                    else {
                        boolean rbOn = db.isRecycleBinEnabled();
                        UiKit.safeShow(this, UiKit.dialog(this, theme)
                                .setMessage(getString(rbOn ? R.string.label_delete_move_recycle_confirm
                                        : R.string.label_delete_entry_confirm, displayName))
                                .setPositiveButton(R.string.btn_delete, (d2, w2) -> {
                                    if (VaultSession.database == null) return;
                                    db.deleteEntry(entry, false);
                                    if (AppPrefs.isAutoSave(VaultActivity.this)) saveNow();
                                    refreshData();
                                })
                                .setNegativeButton(R.string.btn_cancel, null));
                    }
                }));
    }

    /**
     * Dedicated Recycle Bin action sheet separating safe Restore from destructive Delete permanently
     * with generous vertical space so thumbs never mis-tap!
     */
    private void showRecycleBinSheet(String title, final Runnable onRestore, final Runnable onDeleteForever) {
        LinearLayout box = UiKit.vbox(this);
        box.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 4), UiKit.dp(this, 16), UiKit.dp(this, 14));

        TextView note = UiKit.text(this, getString(R.string.label_recycle_actions_note), 12.5f, theme.textDim, false);
        box.addView(note, UiKit.matchWrap(0, UiKit.dp(this, 14)));

        final ThemedDialog[] hold = new ThemedDialog[1];

        LinearLayout restoreRow = UiKit.hbox(this);
        restoreRow.setMinimumHeight(UiKit.dp(this, 54));
        restoreRow.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 12), UiKit.dp(this, 16), UiKit.dp(this, 12));
        GradientDrawable rBg = new GradientDrawable();
        rBg.setColor(theme.accentSoft);
        rBg.setCornerRadius(UiKit.dp(this, 14));
        rBg.setStroke(Math.max(1, UiKit.dp(this, 1)), VaultTheme.withAlpha(theme.accent, 110));
        restoreRow.setBackground(new RippleDrawable(
                ColorStateList.valueOf(VaultTheme.withAlpha(theme.accent, 45)), rBg, rBg));
        VectorIconView rIc = new VectorIconView(this, VectorIconView.ICON_REFRESH, theme.accent);
        LinearLayout.LayoutParams rip = new LinearLayout.LayoutParams(UiKit.dp(this, 21), UiKit.dp(this, 21));
        rip.rightMargin = UiKit.dp(this, 14);
        restoreRow.addView(rIc, rip);
        restoreRow.addView(UiKit.text(this, getString(R.string.btn_restore), 15f, theme.accent, true));
        restoreRow.setOnClickListener(v -> {
            if (hold[0] != null) hold[0].dismiss();
            onRestore.run();
        });
        box.addView(restoreRow, UiKit.matchWrap(0, UiKit.dp(this, 16)));

        box.addView(UiKit.divider(this, theme));

        LinearLayout delRow = UiKit.hbox(this);
        delRow.setMinimumHeight(UiKit.dp(this, 52));
        delRow.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 12), UiKit.dp(this, 16), UiKit.dp(this, 12));
        GradientDrawable dBg = new GradientDrawable();
        dBg.setColor(VaultTheme.withAlpha(theme.danger, theme.isDark ? 34 : 20));
        dBg.setCornerRadius(UiKit.dp(this, 14));
        dBg.setStroke(Math.max(1, UiKit.dp(this, 1)), VaultTheme.withAlpha(theme.danger, 110));
        delRow.setBackground(new RippleDrawable(
                ColorStateList.valueOf(VaultTheme.withAlpha(theme.danger, 45)), dBg, dBg));
        VectorIconView dIc = new VectorIconView(this, VectorIconView.ICON_TRASH, theme.danger);
        LinearLayout.LayoutParams dip = new LinearLayout.LayoutParams(UiKit.dp(this, 21), UiKit.dp(this, 21));
        dip.rightMargin = UiKit.dp(this, 14);
        delRow.addView(dIc, dip);
        delRow.addView(UiKit.text(this, getString(R.string.btn_delete_forever), 14.5f, theme.danger, true));
        delRow.setOnClickListener(v -> {
            if (hold[0] != null) hold[0].dismiss();
            onDeleteForever.run();
        });
        box.addView(delRow, UiKit.matchWrap(UiKit.dp(this, 16), 0));

        hold[0] = UiKit.safeShow(this, UiKit.dialog(this, theme)
                .setTitle(title)
                .setView(box)
                .setNegativeButton(R.string.btn_cancel, null));
    }

    private void confirmRestoreGroup(final XmlNode group, String displayName) {
        UiKit.safeShow(this, UiKit.dialog(this, theme)
                .setTitle(R.string.btn_restore)
                .setMessage(getString(R.string.label_restore_group_confirm, displayName))
                .setPositiveButton(R.string.btn_restore, (d, w) -> {
                    if (VaultSession.database == null) return;
                    VaultSession.database.restoreFromRecycleBin(group);
                    if (AppPrefs.isAutoSave(VaultActivity.this)) saveNow();
                    refreshData();
                })
                .setNegativeButton(R.string.btn_cancel, null));
    }

    private void confirmRestoreEntry(final XmlNode entry, String displayName) {
        UiKit.safeShow(this, UiKit.dialog(this, theme)
                .setTitle(R.string.btn_restore)
                .setMessage(getString(R.string.label_restore_entry_confirm, displayName))
                .setPositiveButton(R.string.btn_restore, (d, w) -> {
                    if (VaultSession.database == null) return;
                    VaultSession.database.restoreFromRecycleBin(entry);
                    if (AppPrefs.isAutoSave(VaultActivity.this)) saveNow();
                    refreshData();
                })
                .setNegativeButton(R.string.btn_cancel, null));
    }

    private void confirmDeleteEntryForever(final XmlNode entry, String displayName) {
        UiKit.safeShow(this, UiKit.dialog(this, theme)
                .setTitle(R.string.btn_delete_forever)
                .setMessage(getString(R.string.label_delete_forever_entry_confirm, displayName))
                .setPositiveButton(R.string.btn_delete_forever, (d, w) -> {
                    if (VaultSession.database == null) return;
                    VaultSession.database.deleteEntry(entry, true);
                    if (AppPrefs.isAutoSave(VaultActivity.this)) saveNow();
                    refreshData();
                })
                .setNegativeButton(R.string.btn_cancel, null));
    }

    private interface GroupPickCb { void onPicked(XmlNode target); }

    private void pickGroupTarget(final GroupPickCb cb) {
        final KdbxDatabase db = VaultSession.database;
        if (db == null) return;
        final List<XmlNode> groups = db.getAllGroups();
        String[] names = new String[groups.size()];
        for (int i = 0; i < groups.size(); i++) {
            XmlNode target = groups.get(i);
            List<String> parts = new ArrayList<String>();
            XmlNode cur = target;
            int guard = 0;
            while (cur != null && guard++ < 64) {
                parts.add(0, UiKit.displayGroupName(this, db, cur));
                if (cur == db.getRootGroup()) break;
                cur = db.findParentOfGroup(cur);
            }
            StringBuilder sb = new StringBuilder();
            for (int j = 0; j < parts.size(); j++) {
                if (j > 0) sb.append(" / ");
                sb.append(parts.get(j));
            }
            names[i] = sb.toString();
        }
        UiKit.safeShow(this, UiKit.dialog(this, theme)
                .setTitle(R.string.title_pick_group)
                .setItems(names, (d, w) -> cb.onPicked(groups.get(w))));
    }

    private void confirmDeleteGroupForever(final XmlNode g) {
        UiKit.safeShow(this, UiKit.dialog(this, theme)
                .setTitle(R.string.btn_delete_forever)
                .setMessage(getString(R.string.label_delete_forever_group_confirm,
                        UiKit.displayGroupName(this, VaultSession.database, g)))
                .setPositiveButton(R.string.btn_delete_forever, (d, w) -> {
                    if (VaultSession.database == null) return;
                    VaultSession.database.deleteGroup(g, true);
                    if (AppPrefs.isAutoSave(VaultActivity.this)) saveNow();
                    refreshData();
                })
                .setNegativeButton(R.string.btn_cancel, null));
    }

    private void confirmEmptyRecycleBin() {
        UiKit.safeShow(this, UiKit.dialog(this, theme)
                .setMessage(R.string.label_empty_recycle_confirm)
                .setPositiveButton(R.string.btn_delete, (d, w) -> {
                    if (VaultSession.database == null) return;
                    VaultSession.database.emptyRecycleBin();
                    if (AppPrefs.isAutoSave(VaultActivity.this)) saveNow();
                    refreshData();
                })
                .setNegativeButton(R.string.btn_cancel, null));
    }

    private void launchMergePicker() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        UiKit.safeStartForResult(VaultActivity.this, i, REQ_MERGE_KDBX, false);
    }

    private void launchSaveCopyPicker() {
        KdbxDatabase db = VaultSession.database;
        String base = (db != null && !db.getDatabaseName().isEmpty()) ? db.getDatabaseName() : "LytsoVault";
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/octet-stream");
        i.putExtra(Intent.EXTRA_TITLE, base.endsWith(".kdbx") ? base : base + "-copy.kdbx");
        UiKit.safeStartForResult(VaultActivity.this, i, REQ_SAVE_COPY, false);
    }

    private void requestIconImport() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("image/*");
        UiKit.launchForResultNow(this, i, REQ_IMPORT_ICON, false);
    }

    private void saveNow() {
        saveNow(null);
    }

    private void saveNow(final Runnable afterSuccess) {
        if (VaultSession.readOnly) {
            Toast.makeText(this, R.string.label_readonly_warn, Toast.LENGTH_SHORT).show();
            return;
        }
        overlay.show(getString(R.string.label_saving), VaultSession.vaultLabel);
        new Thread(() -> {
            try {
                VaultSession.saveActive(VaultActivity.this);
                runOnUiThread(() -> {
                    if (!UiKit.isAlive(VaultActivity.this)) return;
                    overlay.hide();
                    if (AppPrefs.showActionMessages(VaultActivity.this)) {
                        Toast.makeText(VaultActivity.this, R.string.label_saved, Toast.LENGTH_SHORT).show();
                    }
                    refreshData();
                    if (afterSuccess != null) afterSuccess.run();
                });
            } catch (final Exception e) {
                runOnUiThread(() -> {
                    if (!UiKit.isAlive(VaultActivity.this)) return;
                    overlay.hide();
                    Toast.makeText(VaultActivity.this,
                            getString(R.string.label_save_failed, e.getMessage()), Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }

    private void reloadNow() {
        overlay.show(getString(R.string.label_reloading), VaultSession.vaultLabel);
        new Thread(() -> {
            try {
                VaultSession.reloadActive(VaultActivity.this);
                runOnUiThread(() -> {
                    if (!UiKit.isAlive(VaultActivity.this)) return;
                    overlay.hide();
                    Toast.makeText(VaultActivity.this, R.string.label_reloaded, Toast.LENGTH_SHORT).show();
                    refreshData();
                });
            } catch (final Exception e) {
                runOnUiThread(() -> {
                    if (!UiKit.isAlive(VaultActivity.this)) return;
                    overlay.hide();
                    Toast.makeText(VaultActivity.this, String.valueOf(e.getMessage()), Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }

    @Override
    protected void onActivityResult(int reqCode, int resCode, Intent data) {
        super.onActivityResult(reqCode, resCode, data);
        if (BiometricHelper.handleLegacyVerifyResult(reqCode, resCode)) return;
        if (resCode != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        if (reqCode == REQ_IMPORT_ICON) {
            overlay.show(getString(R.string.btn_import_icon), "");
            new Thread(() -> {
                try {
                    byte[] bytes = VaultSession.readUri(VaultActivity.this, uri);
                    if (bytes.length > 512 * 1024) throw new IllegalArgumentException(getString(R.string.label_icon_too_large));
                    if (VaultSession.database == null) throw new IllegalStateException(getString(R.string.label_vault_locked_err));
                    VaultSession.database.addCustomIcon(bytes, RecentVaultsStore.resolveDisplayName(VaultActivity.this, uri, "icon.png"));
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
            }).start();
        } else if (reqCode == REQ_SAVE_COPY) {
            overlay.show(getString(R.string.label_saving), "");
            new Thread(() -> {
                try {
                    VaultSession.saveCopyToUri(VaultActivity.this, uri);
                    runOnUiThread(() -> {
                        if (!UiKit.isAlive(VaultActivity.this)) return;
                        overlay.hide();
                        Toast.makeText(VaultActivity.this, R.string.label_copy_saved, Toast.LENGTH_SHORT).show();
                    });
                } catch (final Exception e) {
                    runOnUiThread(() -> {
                        if (!UiKit.isAlive(VaultActivity.this)) return;
                        overlay.hide();
                        Toast.makeText(VaultActivity.this,
                                getString(R.string.label_copy_failed, e.getMessage()), Toast.LENGTH_LONG).show();
                    });
                }
            }).start();
        } else if (reqCode == REQ_MERGE_KDBX) {
            UiKit.textDialog(this, theme, getString(R.string.menu_merge_from), "", false, true, pw -> {
                overlay.show(getString(R.string.label_merging), "");
                new Thread(() -> {
                    try {
                        byte[] raw = VaultSession.readUri(VaultActivity.this, uri);
                        byte[] pwB = Bytes.utf8(pw);
                        KdbxDatabase other = KdbxCodec.read(raw, pwB, null);
                        Bytes.wipe(raw);
                        Bytes.wipe(pwB);
                        if (VaultSession.database == null) throw new IllegalStateException(getString(R.string.label_vault_locked_err));
                        KdbxMerger.mergeInto(VaultSession.database, other);
                        VaultSession.database.dirty = true;
                        runOnUiThread(() -> {
                            if (!UiKit.isAlive(VaultActivity.this)) return;
                            overlay.hide();
                            Toast.makeText(VaultActivity.this, R.string.label_merged_ok, Toast.LENGTH_SHORT).show();
                            refreshData();
                        });
                    } catch (final Exception e) {
                        runOnUiThread(() -> {
                            if (!UiKit.isAlive(VaultActivity.this)) return;
                            overlay.hide();
                            Toast.makeText(VaultActivity.this, String.valueOf(e.getMessage()), Toast.LENGTH_LONG).show();
                        });
                    }
                }).start();
            });
        }
    }

    private void lockAndExit() {
        KdbxDatabase db = VaultSession.database;
        if (db != null && db.dirty && !VaultSession.readOnly) {
            UiKit.safeShow(this, UiKit.dialog(this, theme)
                    .setTitle(R.string.label_unsaved)
                    .setMessage(R.string.label_lock_unsaved_confirm)
                    .setPositiveButton(R.string.btn_save_and_lock, (d, w) -> saveNow(this::doLockNow))
                    .setNeutralButton(R.string.btn_lock_discard, (d, w) -> doLockNow())
                    .setNegativeButton(R.string.btn_cancel, null));
            return;
        }
        doLockNow();
    }

    private void doLockNow() {
        VaultSession.lock();
        Toast.makeText(this, R.string.label_locked, Toast.LENGTH_SHORT).show();
        finish();
        UiKit.slideBack(this);
    }

    @Override
    public void onBackPressed() {
        if (drawerOpen) {
            setSidebarOpen(false, true);
        } else if (!searchQuery.isEmpty() || !tagFilter.isEmpty()) {
            searchQuery = "";
            tagFilter = "";
            if (etSearch != null) etSearch.setText("");
            refreshData();
        } else if (groupUuidStack.size() > 1) {
            groupUuidStack.remove(groupUuidStack.size() - 1);
            refreshData();
        } else if (AppPrefs.isLockOnBackRoot(this)) {
            lockAndExit();
        } else {
            // Exact KeePassDX default: move task to background without closing or locking!
            moveTaskToBack(true);
        }
    }
}
