/*
 * Copyright 2026 Lytso.
 * Copyright 2017-2026 Jeremy Jamet / Kunzisoft (complete KeePassDX preferences parity).
 * GPL-3.0-or-later — Part of LytsoVault.
 * Unified single-Activity Settings with native horizontal sliding panels covering ALL 12
 * KeePassDX preference screens + Cloud Sync (all 5 safety locks) + OAuth redirect.
 */
package com.lytso.vault.ui;

import android.app.Activity;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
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
import com.lytso.vault.core.BiometricHelper;
import com.lytso.vault.core.VaultSession;
import com.lytso.vault.crypto.Bytes;
import com.lytso.vault.crypto.KeyfileParser;
import com.lytso.vault.kdbx.KdbxCodec;
import com.lytso.vault.kdbx.KdbxConstants;
import com.lytso.vault.kdbx.KdbxDatabase;
import com.lytso.vault.kdbx.KdbxMerger;
import com.lytso.vault.kdbx.XmlNode;

import java.io.File;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class SettingsActivity extends Activity {
    public static final String EXTRA_PANEL = "panel";
    public static final int PANEL_ROOT = 0;
    public static final int PANEL_CLOUD = 1;
    public static final int PANEL_APPEARANCE = 2;
    public static final int PANEL_APP = 3;
    public static final int PANEL_ABOUT = 4;
    public static final int PANEL_FORM = 5;
    public static final int PANEL_AUTOFILL = 6;
    public static final int PANEL_KEYBOARD = 7;
    public static final int PANEL_PASSKEYS = 8;
    public static final int PANEL_DEVICE_UNLOCK = 9;
    public static final int PANEL_DB = 10;
    public static final int PANEL_DB_SECURITY = 11;
    public static final int PANEL_DB_MASTER_KEY = 12;

    private static final int REQ_IMPORT_KDBX = 401;
    private static final int REQ_EXPORT_PREFS = 402;
    private static final int REQ_IMPORT_PREFS = 403;
    private static final int REQ_SAVE_AS = 404;
    private static final int REQ_MERGE = 405;
    private static final int REQ_NEW_KEYFILE = 406;

    private VaultTheme theme;
    private FrameLayout panelHost;
    private TextView titleTv;
    private UiKit.ProgressOverlay overlay;
    private final List<Integer> panelStack = new ArrayList<Integer>();
    private int currentPanel = PANEL_ROOT;
    private CloudSyncManager cs;
    private String lastVersioningMsg;
    private byte[] pendingNewKeyfile;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(UiKit.wrapLocale(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        cs = CloudSyncManager.getInstance(this);
        currentPanel = getIntent().getIntExtra(EXTRA_PANEL, PANEL_ROOT);
        buildShell();
        showPanel(currentPanel, false, false, false);
        handleOAuth(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent.hasExtra(EXTRA_PANEL)) {
            showPanel(intent.getIntExtra(EXTRA_PANEL, PANEL_ROOT), true, false, true);
        }
        handleOAuth(intent);
    }

    private void handleOAuth(Intent intent) {
        final Uri data = intent != null ? intent.getData() : null;
        if (data == null || !"com.lytso.vault".equals(data.getScheme()) || !"oauth2redirect".equals(data.getHost())) return;
        intent.setData(null);
        final SyncModels.VaultSyncConfig cfg = cs.getOrCreatePrimaryConfig();
        if (cfg.driveClientId == null || cfg.driveClientId.trim().isEmpty()) return;
        showPanel(PANEL_CLOUD, false, false, false);
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    cs.driveOAuth.handleRedirect(cfg.vaultId, cfg.driveClientId, data);
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (!UiKit.isAlive(SettingsActivity.this)) return;
                            Toast.makeText(SettingsActivity.this, R.string.cs_drive_connected, Toast.LENGTH_SHORT).show();
                            showPanel(PANEL_CLOUD, false, false, false);
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (!UiKit.isAlive(SettingsActivity.this)) return;
                            Toast.makeText(SettingsActivity.this, String.valueOf(e.getMessage()), Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        }).start();
    }

    private void buildShell() {
        theme = VaultTheme.apply(this);
        FrameLayout outer = new FrameLayout(this);
        LinearLayout root = UiKit.vbox(this);

        LinearLayout bar = UiKit.hbox(this);
        bar.setMinimumHeight(UiKit.dp(this, 58));
        bar.setPadding(UiKit.dp(this, 8), UiKit.dp(this, 10), UiKit.dp(this, 16), UiKit.dp(this, 10));
        VectorIconView back = new VectorIconView(this, VectorIconView.ICON_BACK, theme.text);
        back.setPadding(UiKit.dp(this, 9), UiKit.dp(this, 9), UiKit.dp(this, 9), UiKit.dp(this, 9));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(UiKit.dp(this, 42), UiKit.dp(this, 42));
        bp.rightMargin = UiKit.dp(this, 8);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onBackPressed(); }
        });
        bar.addView(back, bp);
        titleTv = UiKit.text(this, getString(R.string.settings_title), 19, theme.text, true);
        titleTv.setSingleLine(true);
        titleTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bar.addView(titleTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(bar);
        root.addView(UiKit.divider(this, theme));

        panelHost = new FrameLayout(this);
        root.addView(panelHost, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        outer.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        overlay = new UiKit.ProgressOverlay(this, theme);
        outer.addView(overlay.view(), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        UiKit.attachRoot(this, outer, theme);
    }

    private boolean isTransitioning = false;
    private int transitionSeq = 0;
    private android.view.View activeScrim;
    private static final android.view.animation.Interpolator SLIDE_EASE =
            new android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f);

    private void navigateTo(int panel) {
        if (isTransitioning || panel == currentPanel) return;
        showPanel(panel, true, false, true);
    }

    private void refreshCurrentPanel() {
        showPanel(currentPanel, false, false, false);
    }

    private void showPanel(int panel, boolean animate, boolean back, boolean pushStack) {
        if (pushStack && panel != currentPanel) panelStack.add(currentPanel);
        currentPanel = panel;
        switch (panel) {
            case PANEL_CLOUD: titleTv.setText(R.string.set_cloud_sync); break;
            case PANEL_APPEARANCE: titleTv.setText(R.string.set_appearance); break;
            case PANEL_APP: titleTv.setText(R.string.set_app); break;
            case PANEL_FORM: titleTv.setText(R.string.set_form_filling); break;
            case PANEL_AUTOFILL: titleTv.setText(R.string.set_autofill); break;
            case PANEL_KEYBOARD: titleTv.setText(R.string.set_magikeyboard); break;
            case PANEL_PASSKEYS: titleTv.setText(R.string.set_passkeys); break;
            case PANEL_DEVICE_UNLOCK: titleTv.setText(R.string.set_device_unlock); break;
            case PANEL_DB: titleTv.setText(R.string.set_database); break;
            case PANEL_DB_SECURITY: titleTv.setText(R.string.set_db_security); break;
            case PANEL_DB_MASTER_KEY: titleTv.setText(R.string.set_master_key); break;
            case PANEL_ABOUT: titleTv.setText(R.string.set_about); break;
            default: titleTv.setText(R.string.settings_title); break;
        }
        panelHost.setClipChildren(true);
        panelHost.setClipToPadding(true);

        // Cancel any in-flight animators cleanly and drop extra ghost views so rapid taps never stack panels!
        for (int i = 0; i < panelHost.getChildCount(); i++) {
            panelHost.getChildAt(i).animate().cancel();
        }
        if (activeScrim != null) {
            panelHost.removeView(activeScrim);
            activeScrim = null;
        }
        while (panelHost.getChildCount() > 1) {
            panelHost.removeViewAt(0);
        }

        final View next = buildPanel(panel);
        next.setBackgroundColor(theme.bg);
        if (!animate || panelHost.getChildCount() == 0) {
            isTransitioning = false;
            panelHost.removeAllViews();
            panelHost.addView(next, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            return;
        }

        isTransitioning = true;
        final int seq = ++transitionSeq;
        final View prev = panelHost.getChildAt(0);
        float width = panelHost.getWidth() > 0 ? panelHost.getWidth() : getResources().getDisplayMetrics().widthPixels;

        final View scrim = new View(this);
        scrim.setBackgroundColor(android.graphics.Color.BLACK);
        activeScrim = scrim;

        if (!back) {
            // Forward: outgoing shifts subtly left & dims; incoming glides cleanly over top from right with elevation
            scrim.setAlpha(0f);
            panelHost.addView(scrim, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            next.setTranslationX(width);
            next.setElevation(UiKit.dp(this, 8));
            panelHost.addView(next, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            prev.animate().translationX(-width * 0.24f).setDuration(260).setInterpolator(SLIDE_EASE).withLayer().start();
            scrim.animate().alpha(0.32f).setDuration(260).setInterpolator(SLIDE_EASE).start();
            next.animate().translationX(0f).setDuration(260).setInterpolator(SLIDE_EASE).withLayer()
                    .withEndAction(new Runnable() {
                        @Override public void run() {
                            next.setElevation(0f);
                            panelHost.removeView(prev);
                            panelHost.removeView(scrim);
                            if (activeScrim == scrim) activeScrim = null;
                            if (transitionSeq == seq) isTransitioning = false;
                        }
                    }).start();
            panelHost.postDelayed(() -> { if (transitionSeq == seq) isTransitioning = false; }, 340L);
        } else {
            // Back: previous sits underneath shifted left & dimmed; current glides cleanly off right revealing it
            next.setTranslationX(-width * 0.24f);
            scrim.setAlpha(0.32f);
            panelHost.addView(next, 0, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            panelHost.addView(scrim, 1, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            prev.setElevation(UiKit.dp(this, 8));
            next.animate().translationX(0f).setDuration(240).setInterpolator(SLIDE_EASE).withLayer().start();
            scrim.animate().alpha(0f).setDuration(240).setInterpolator(SLIDE_EASE).start();
            prev.animate().translationX(width).setDuration(240).setInterpolator(SLIDE_EASE).withLayer()
                    .withEndAction(new Runnable() {
                        @Override public void run() {
                            panelHost.removeView(prev);
                            panelHost.removeView(scrim);
                            if (activeScrim == scrim) activeScrim = null;
                            if (transitionSeq == seq) isTransitioning = false;
                        }
                    }).start();
            panelHost.postDelayed(() -> { if (transitionSeq == seq) isTransitioning = false; }, 320L);
        }
    }

    private View buildPanel(int panel) {
        ScrollView scroll = new ScrollView(this);
        LinearLayout body = UiKit.vbox(this);
        body.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 10), UiKit.dp(this, 16), UiKit.dp(this, 28));
        switch (panel) {
            case PANEL_CLOUD: buildCloudPanel(body); break;
            case PANEL_APPEARANCE: buildAppearancePanel(body); break;
            case PANEL_APP: buildAppPanel(body); break;
            case PANEL_FORM: buildFormPanel(body); break;
            case PANEL_AUTOFILL: buildAutofillPanel(body); break;
            case PANEL_KEYBOARD: buildKeyboardPanel(body); break;
            case PANEL_PASSKEYS: buildPasskeysPanel(body); break;
            case PANEL_DEVICE_UNLOCK: buildDeviceUnlockPanel(body); break;
            case PANEL_DB: buildDatabasePanel(body); break;
            case PANEL_DB_SECURITY: buildDbSecurityPanel(body); break;
            case PANEL_DB_MASTER_KEY: buildMasterKeyPanel(body); break;
            case PANEL_ABOUT: buildAboutPanel(body); break;
            default: buildRootPanel(body); break;
        }
        UiKit.groupConsecutiveRows(body, theme);
        scroll.addView(body);
        return scroll;
    }

    // ---------- ROOT ----------
    private void buildRootPanel(LinearLayout body) {
        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.cat_application)));
        body.addView(UiKit.actionRow(this, theme, VectorIconView.ICON_CLOUD,
                getString(R.string.set_cloud_sync), getString(R.string.set_cloud_sync_sub), theme.accent,
                v -> navigateTo(PANEL_CLOUD)));
        body.addView(UiKit.actionRow(this, theme, VectorIconView.ICON_SETTINGS,
                getString(R.string.set_app), getString(R.string.set_app_sub), theme.accent,
                v -> navigateTo(PANEL_APP)));
        body.addView(UiKit.actionRow(this, theme, VectorIconView.ICON_KEYBOARD,
                getString(R.string.set_form_filling), getString(R.string.set_form_filling_sub), theme.secondary,
                v -> navigateTo(PANEL_FORM)));
        body.addView(UiKit.actionRow(this, theme, VectorIconView.ICON_FINGERPRINT,
                getString(R.string.set_device_unlock), getString(R.string.set_device_unlock_sub), theme.accent,
                v -> navigateTo(PANEL_DEVICE_UNLOCK)));
        body.addView(UiKit.actionRow(this, theme, VectorIconView.ICON_PALETTE,
                getString(R.string.set_appearance),
                getString(VaultTheme.THEME_NAME_RES[Math.max(0, AppPrefs.getThemeIndex(this)) % VaultTheme.THEME_NAME_RES.length]),
                theme.secondary, v -> navigateTo(PANEL_APPEARANCE)));

        boolean unlocked = VaultSession.isUnlocked() && VaultSession.database != null;
        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.cat_database)));
        String lockHint = unlocked ? "" : getString(R.string.label_unlock_db_first);
        body.addView(UiKit.actionRow(this, theme, VectorIconView.ICON_FOLDER,
                getString(R.string.set_database),
                unlocked ? VaultSession.database.getDatabaseName() + " • KDBX " + VaultSession.database.versionLabel() : lockHint,
                unlocked ? theme.accent : theme.textDim, v -> {
                    if (unlocked) navigateTo(PANEL_DB);
                    else Toast.makeText(this, R.string.label_unlock_db_first, Toast.LENGTH_SHORT).show();
                }));
        body.addView(UiKit.actionRow(this, theme, VectorIconView.ICON_SHIELD,
                getString(R.string.set_db_security),
                unlocked ? VaultSession.database.cipherLabel() + " • " + VaultSession.database.kdfLabel() : lockHint,
                unlocked ? theme.secondary : theme.textDim, v -> {
                    if (unlocked) navigateTo(PANEL_DB_SECURITY);
                    else Toast.makeText(this, R.string.label_unlock_db_first, Toast.LENGTH_SHORT).show();
                }));
        body.addView(UiKit.actionRow(this, theme, VectorIconView.ICON_KEY,
                getString(R.string.set_master_key),
                unlocked ? getString(R.string.set_master_key_sub) : lockHint,
                unlocked ? theme.warn : theme.textDim, v -> {
                    if (unlocked) navigateTo(PANEL_DB_MASTER_KEY);
                    else Toast.makeText(this, R.string.label_unlock_db_first, Toast.LENGTH_SHORT).show();
                }));

        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.cat_other)));
        body.addView(UiKit.actionRow(this, theme, VectorIconView.ICON_INFO,
                getString(R.string.set_about), getString(R.string.label_version_label), theme.textDim,
                v -> navigateTo(PANEL_ABOUT)));
    }

    // ---------- APP SETTINGS (preferences_application.xml) ----------
    private void buildAppPanel(LinearLayout body) {
        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.cat_general)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_allow_no_pw), "",
                AppPrefs.isAllowNoPassword(this), v -> AppPrefs.setAllowNoPassword(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_del_entered_pw), "",
                AppPrefs.isDeleteEnteredPassword(this), v -> AppPrefs.setDeleteEnteredPassword(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_auto_save), "",
                AppPrefs.isAutoSave(this), v -> AppPrefs.setAutoSave(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_action_msgs), "",
                AppPrefs.showActionMessages(this), v -> AppPrefs.setShowActionMessages(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_auto_focus_search), "",
                AppPrefs.autoFocusSearch(this), v -> AppPrefs.setAutoFocusSearch(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_keep_screen_on), "",
                AppPrefs.isKeepScreenOn(this), v -> { AppPrefs.setKeepScreenOn(this, v); recreateWithPanel(PANEL_APP); }));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_flag_secure), getString(R.string.pref_flag_secure_sub),
                AppPrefs.isFlagSecure(this), v -> { AppPrefs.setFlagSecure(this, v); recreateWithPanel(PANEL_APP); }));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_readonly_default), "",
                AppPrefs.isReadOnlyDefault(this), v -> AppPrefs.setReadOnlyDefault(this, v)));

        final String[] langs = { getString(R.string.lang_system), "English", "Português (BR)" };
        final String[] langVals = { "system", "en", "pt-rBR" };
        int curLang = 0;
        for (int i = 0; i < langVals.length; i++) if (langVals[i].equals(AppPrefs.getLanguage(this))) curLang = i;
        body.addView(UiKit.actionRow(this, theme, 0, getString(R.string.pref_language), langs[curLang], 0,
                v -> UiKit.choiceDialog(this, theme, getString(R.string.pref_language), langs,
                        Arrays.asList(langVals).indexOf(AppPrefs.getLanguage(this)), idx -> {
                            AppPrefs.setLanguage(this, langVals[idx]);
                            recreateWithPanel(PANEL_APP);
                        })));

        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.cat_user_verification)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_uv_enabled), getString(R.string.pref_uv_enabled_sub),
                AppPrefs.isUserVerificationEnabled(this), v -> AppPrefs.setUserVerificationEnabled(this, v)));
        final String[] uvModes = {
            getString(R.string.uv_mode_first),
            getString(R.string.uv_mode_last),
            getString(R.string.uv_mode_full)
        };
        int curUvMode = AppPrefs.getUvPasswordMode(this);
        body.addView(UiKit.actionRow(this, theme, 0, getString(R.string.pref_uv_pw_mode),
                uvModes[curUvMode], 0,
                v -> UiKit.choiceDialog(this, theme, getString(R.string.pref_uv_pw_mode), uvModes,
                        AppPrefs.getUvPasswordMode(this), idx -> {
                            AppPrefs.setUvPasswordMode(this, idx);
                            refreshCurrentPanel();
                        })));
        if (curUvMode != AppPrefs.UV_PW_FULL) {
            final int[] charVals = { 4, 5, 6 };
            final String[] charOpts = {
                getString(R.string.uv_chars_option, 4),
                getString(R.string.uv_chars_option, 5),
                getString(R.string.uv_chars_option, 6)
            };
            int curChars = AppPrefs.getUvPasswordChars(this);
            int curCharIdx = curChars == 5 ? 1 : (curChars >= 6 ? 2 : 0);
            body.addView(UiKit.actionRow(this, theme, 0, getString(R.string.pref_uv_pw_chars),
                    getString(R.string.uv_chars_option, curChars), 0,
                    v -> UiKit.choiceDialog(this, theme, getString(R.string.pref_uv_pw_chars), charOpts,
                            curCharIdx, idx -> {
                                AppPrefs.setUvPasswordChars(this, charVals[idx]);
                                refreshCurrentPanel();
                            })));
        }
        body.addView(UiKit.actionRow(this, theme, 0, getString(R.string.pref_uv_grace),
                UiKit.formatDuration(this, AppPrefs.getUserVerificationGraceSec(this)), 0,
                v -> UiKit.durationDialog(this, theme, getString(R.string.pref_uv_grace),
                        AppPrefs.getUserVerificationGraceSec(this), val -> {
                            AppPrefs.setUserVerificationGraceSec(this, (int) val);
                            refreshCurrentPanel();
                        })));

        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.cat_lock)));
        body.addView(UiKit.actionRow(this, theme, 0, getString(R.string.pref_lock_timeout),
                UiKit.formatDuration(this, AppPrefs.getLockTimeoutSec(this)), 0,
                v -> UiKit.durationDialog(this, theme, getString(R.string.pref_lock_timeout),
                        AppPrefs.getLockTimeoutSec(this), val -> {
                            AppPrefs.setLockTimeoutSec(this, (int) val);
                            refreshCurrentPanel();
                        })));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_lock_screen_off), "",
                AppPrefs.isLockOnScreenOff(this), v -> AppPrefs.setLockOnScreenOff(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_lock_back_root), "",
                AppPrefs.isLockOnBackRoot(this), v -> AppPrefs.setLockOnBackRoot(this, v)));

        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.cat_history)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_remember_db), "",
                AppPrefs.rememberDbLocations(this), v -> AppPrefs.setRememberDbLocations(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_remember_kf), "",
                AppPrefs.rememberKeyfileLocations(this), v -> AppPrefs.setRememberKeyfileLocations(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_remember_hw), "",
                AppPrefs.rememberHardwareKey(this), v -> AppPrefs.setRememberHardwareKey(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_show_recents), "",
                AppPrefs.showRecentFiles(this), v -> AppPrefs.setShowRecentFiles(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_hide_broken), "",
                AppPrefs.hideBrokenLocations(this), v -> AppPrefs.setHideBrokenLocations(this, v)));

        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.cat_properties)));
        body.addView(UiKit.actionRow(this, theme, VectorIconView.ICON_SAVE, getString(R.string.pref_export_props), "",
                theme.accent, v -> {
                    Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType("application/json");
                    i.putExtra(Intent.EXTRA_TITLE, "lytsovault-settings.json");
                    UiKit.safeStartForResult(this, i, REQ_EXPORT_PREFS, false);
                }));
        body.addView(UiKit.actionRow(this, theme, VectorIconView.ICON_FOLDER, getString(R.string.pref_import_props), "",
                theme.secondary, v -> {
                    Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType("application/json");
                    UiKit.safeStartForResult(this, i, REQ_IMPORT_PREFS, false);
                }));
    }

    // ---------- FORM FILLING (preferences_form_filling.xml) ----------
    private void buildFormPanel(LinearLayout body) {
        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.cat_credential_provider)));
        body.addView(UiKit.actionRow(this, theme, VectorIconView.ICON_SHIELD,
                getString(R.string.set_autofill), getString(R.string.set_autofill_sub), theme.accent,
                v -> navigateTo(PANEL_AUTOFILL)));
        body.addView(UiKit.actionRow(this, theme, VectorIconView.ICON_KEY,
                getString(R.string.set_passkeys), getString(R.string.set_passkeys_sub), theme.secondary,
                v -> navigateTo(PANEL_PASSKEYS)));
        body.addView(UiKit.actionRow(this, theme, VectorIconView.ICON_KEYBOARD,
                getString(R.string.set_magikeyboard), getString(R.string.set_magikeyboard_sub), theme.accent,
                v -> navigateTo(PANEL_KEYBOARD)));

        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.cat_filter)));
        body.addView(UiKit.actionRow(this, theme, 0, getString(R.string.pref_blocklist_apps),
                AppPrefs.getAppIdBlocklist(this).size() + " items", 0,
                v -> UiKit.blocklistDialog(this, theme, getString(R.string.pref_blocklist_apps), "",
                        AppPrefs.getAppIdBlocklist(this), set -> {
                            AppPrefs.setAppIdBlocklist(this, set);
                            refreshCurrentPanel();
                        })));
        body.addView(UiKit.actionRow(this, theme, 0, getString(R.string.pref_blocklist_domains),
                AppPrefs.getWebDomainBlocklist(this).size() + " items", 0,
                v -> UiKit.blocklistDialog(this, theme, getString(R.string.pref_blocklist_domains), "",
                        AppPrefs.getWebDomainBlocklist(this), set -> {
                            AppPrefs.setWebDomainBlocklist(this, set);
                            refreshCurrentPanel();
                        })));

        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.cat_general)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_subdomain_search), "",
                AppPrefs.isSubdomainSearch(this), v -> AppPrefs.setSubdomainSearch(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_clip_otp_notif), "",
                AppPrefs.isClipboardOtpNotif(this), v -> AppPrefs.setClipboardOtpNotif(this, v)));

        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.cat_clipboard)));
        body.addView(UiKit.actionRow(this, theme, 0, getString(R.string.pref_clip_timeout),
                UiKit.formatDuration(this, AppPrefs.getClipboardClearSec(this)), 0,
                v -> UiKit.durationDialog(this, theme, getString(R.string.pref_clip_timeout),
                        AppPrefs.getClipboardClearSec(this), val -> {
                            AppPrefs.setClipboardClearSec(this, (int) val);
                            refreshCurrentPanel();
                        })));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_allow_copy_pw), "",
                AppPrefs.isAllowCopyPassword(this), v -> AppPrefs.setAllowCopyPassword(this, v)));
    }

    // ---------- AUTOFILL (preferences_autofill.xml) ----------
    private void buildAutofillPanel(LinearLayout body) {
        if (Build.VERSION.SDK_INT >= 26) {
            body.addView(UiKit.actionRow(this, theme, VectorIconView.ICON_SETTINGS,
                    getString(R.string.pref_open_autofill_sys), "", theme.accent, v -> {
                        try {
                            Intent i = new Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE);
                            i.setData(Uri.parse("package:" + getPackageName()));
                            UiKit.safeStart(this, i, false);
                        } catch (Throwable e) {
                            Toast.makeText(this, String.valueOf(e.getMessage()), Toast.LENGTH_SHORT).show();
                        }
                    }));
        }
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_af_suggestions), "",
                AppPrefs.isAutofillEnabled(this), v -> AppPrefs.setAutofillEnabled(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_af_inline), "",
                AppPrefs.isAutofillInline(this), v -> AppPrefs.setAutofillInline(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_af_close_db), "",
                AppPrefs.isAutofillCloseDb(this), v -> AppPrefs.setAutofillCloseDb(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_af_manual), "",
                AppPrefs.isAutofillManualSelection(this), v -> AppPrefs.setAutofillManualSelection(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_af_save_search), "",
                AppPrefs.isAutofillSaveSearchInfo(this), v -> AppPrefs.setAutofillSaveSearchInfo(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_af_ask_save), "",
                AppPrefs.isAutofillAskToSave(this), v -> AppPrefs.setAutofillAskToSave(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_af_share_kb), "",
                AppPrefs.isAutofillShareMagikeyboard(this), v -> AppPrefs.setAutofillShareMagikeyboard(this, v)));
    }

    // ---------- MAGIKEYBOARD (preferences_keyboard.xml) ----------
    private void buildKeyboardPanel(LinearLayout body) {
        body.addView(UiKit.actionRow(this, theme, VectorIconView.ICON_KEYBOARD,
                getString(R.string.pref_kb_enable_sys), "", theme.accent, v -> {
                    try { UiKit.safeStart(this, new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS), false); }
                    catch (Throwable ignored) {}
                }));
        body.addView(UiKit.actionRow(this, theme, VectorIconView.ICON_REFRESH,
                getString(R.string.pref_kb_picker), "", theme.secondary, v -> {
                    InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                    if (imm != null) imm.showInputMethodPicker();
                }));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_kb_notif), "",
                AppPrefs.isKbNotifEntry(this), v -> AppPrefs.setKbNotifEntry(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_kb_clear_close), "",
                AppPrefs.isKbClearOnClose(this), v -> AppPrefs.setKbClearOnClose(this, v)));
        body.addView(UiKit.actionRow(this, theme, 0, getString(R.string.pref_kb_timeout),
                UiKit.formatDuration(this, AppPrefs.getKbEntryTimeoutSec(this)), 0,
                v -> UiKit.durationDialog(this, theme, getString(R.string.pref_kb_timeout),
                        AppPrefs.getKbEntryTimeoutSec(this), val -> {
                            AppPrefs.setKbEntryTimeoutSec(this, (int) val);
                            refreshCurrentPanel();
                        })));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_kb_save_search), "",
                AppPrefs.isKbSaveSearchInfo(this), v -> AppPrefs.setKbSaveSearchInfo(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_kb_auto_go), "",
                AppPrefs.isKbAutoGo(this), v -> AppPrefs.setKbAutoGo(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_kb_vibrate), "",
                AppPrefs.isKbVibrate(this), v -> AppPrefs.setKbVibrate(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_kb_sound), "",
                AppPrefs.isKbSound(this), v -> AppPrefs.setKbSound(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_kb_auto_switch), "",
                AppPrefs.isKbAutoSwitch(this), v -> AppPrefs.setKbAutoSwitch(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_kb_prev_creds), "",
                AppPrefs.isKbPrevCreds(this), v -> AppPrefs.setKbPrevCreds(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_kb_prev_search), "",
                AppPrefs.isKbPrevSearch(this), v -> AppPrefs.setKbPrevSearch(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_kb_prev_fill), "",
                AppPrefs.isKbPrevFillIn(this), v -> AppPrefs.setKbPrevFillIn(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_kb_prev_lock), "",
                AppPrefs.isKbPrevLock(this), v -> AppPrefs.setKbPrevLock(this, v)));
    }

    // ---------- PASSKEYS (preferences_passkeys.xml) ----------
    private void buildPasskeysPanel(LinearLayout body) {
        LinearLayout info = UiKit.card(this, theme, false);
        info.addView(UiKit.text(this, getString(R.string.pref_pk_note), 12.5f, theme.textDim, false));
        body.addView(info, UiKit.matchWrap(0, UiKit.dp(this, 10)));

        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_pk_close_db), "",
                AppPrefs.isPasskeysCloseDb(this), v -> AppPrefs.setPasskeysCloseDb(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_pk_auto_select), "",
                AppPrefs.isPasskeysAutoSelect(this), v -> AppPrefs.setPasskeysAutoSelect(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_pk_uv_pref), "",
                AppPrefs.isPasskeysUvPreferred(this), v -> AppPrefs.setPasskeysUvPreferred(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_pk_be), "",
                AppPrefs.isPasskeysBackupEligibility(this), v -> AppPrefs.setPasskeysBackupEligibility(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_pk_bs), "",
                AppPrefs.isPasskeysBackupState(this), v -> AppPrefs.setPasskeysBackupState(this, v)));
    }

    // ---------- DEVICE UNLOCK (preferences_device_unlock.xml) ----------
    private void buildDeviceUnlockPanel(LinearLayout body) {
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_bio_unlock), "",
                AppPrefs.isBioUnlockEnabled(this), v -> AppPrefs.setBioUnlockEnabled(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_dev_cred_unlock), "",
                AppPrefs.isDeviceCredUnlockEnabled(this), v -> AppPrefs.setDeviceCredUnlockEnabled(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_bio_auto_open), "",
                AppPrefs.isBioAutoOpenPrompt(this), v -> AppPrefs.setBioAutoOpenPrompt(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_temp_unlock), "",
                AppPrefs.isTempDeviceUnlock(this), v -> AppPrefs.setTempDeviceUnlock(this, v)));
        body.addView(UiKit.actionRow(this, theme, 0, getString(R.string.pref_temp_unlock_timeout),
                UiKit.formatDuration(this, AppPrefs.getTempDeviceUnlockTimeoutSec(this)), 0,
                v -> UiKit.durationDialog(this, theme, getString(R.string.pref_temp_unlock_timeout),
                        AppPrefs.getTempDeviceUnlockTimeoutSec(this), val -> {
                            AppPrefs.setTempDeviceUnlockTimeoutSec(this, (int) val);
                            refreshCurrentPanel();
                        })));
        body.addView(UiKit.actionRow(this, theme, VectorIconView.ICON_TRASH,
                getString(R.string.pref_bio_delete_all), "", theme.danger, v -> {
                    UiKit.dialog(this, theme).setMessage(R.string.pref_bio_delete_confirm)
                            .setPositiveButton(R.string.btn_delete, (d, w) -> {
                                BiometricHelper.clearAll(this);
                                Toast.makeText(this, R.string.pref_bio_deleted, Toast.LENGTH_SHORT).show();
                            }).setNegativeButton(R.string.btn_cancel, null).show();
                }));
    }

    // ---------- APPEARANCE (preferences_appearance.xml) ----------
    private void buildAppearancePanel(LinearLayout body) {
        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.cat_theme)));
        int curIdx = AppPrefs.getThemeIndex(this);
        if (curIdx < 0 || curIdx >= VaultTheme.THEME_NAME_RES.length) curIdx = 0;

        LinearLayout themeRow = UiKit.card(this, theme, true);
        themeRow.setTag(UiKit.GROUPABLE_ICON_ROW_TAG);
        themeRow.setMinimumHeight(UiKit.dp(this, 60));
        themeRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        LinearLayout tr = UiKit.hbox(this);
        View pBadge = UiKit.iconBadge(this, theme, VectorIconView.ICON_PALETTE, theme.accent);
        LinearLayout.LayoutParams pip = new LinearLayout.LayoutParams(UiKit.dp(this, 36), UiKit.dp(this, 36));
        pip.rightMargin = UiKit.dp(this, 14);
        tr.addView(pBadge, pip);
        LinearLayout ttxt = UiKit.vbox(this);
        ttxt.addView(UiKit.text(this, getString(R.string.cat_theme), 14.5f, theme.text, true));
        TextView tSub = UiKit.text(this, getString(VaultTheme.THEME_NAME_RES[curIdx]), 12f, theme.textDim, false);
        tSub.setPadding(0, UiKit.dp(this, 3), 0, 0);
        ttxt.addView(tSub);
        tr.addView(ttxt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        View sw = UiKit.swatchPreview(this, theme, 16);
        LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        swLp.rightMargin = UiKit.dp(this, 10);
        tr.addView(sw, swLp);
        tr.addView(new VectorIconView(this, VectorIconView.ICON_CHEVRON, theme.textDim),
                new LinearLayout.LayoutParams(UiKit.dp(this, 16), UiKit.dp(this, 16)));
        themeRow.addView(tr);
        themeRow.setOnClickListener(v -> UiKit.themePickerDialog(this, theme, idx -> {
            AppPrefs.setThemeIndex(this, idx);
            recreateWithPanel(PANEL_APPEARANCE);
        }));
        body.addView(themeRow, UiKit.matchWrap(0, UiKit.dp(this, 10)));
        String[] brightOpts = {
            getString(R.string.set_bright_system),
            getString(R.string.set_bright_dark),
            getString(R.string.set_bright_light)
        };
        body.addView(UiKit.actionRow(this, theme, 0, getString(R.string.pref_brightness),
                brightOpts[AppPrefs.getBrightness(this) % 3], 0,
                v -> UiKit.choiceDialog(this, theme, getString(R.string.pref_brightness), brightOpts,
                        AppPrefs.getBrightness(this), idx -> {
                            AppPrefs.setBrightness(this, idx);
                            recreateWithPanel(PANEL_APPEARANCE);
                        })));

        String[] sizeOpts = {
            getString(R.string.size_small),
            getString(R.string.size_medium),
            getString(R.string.size_large)
        };
        body.addView(UiKit.actionRow(this, theme, 0, getString(R.string.pref_list_size),
                sizeOpts[AppPrefs.getListTextSize(this) % 3], 0,
                v -> UiKit.choiceDialog(this, theme, getString(R.string.pref_list_size), sizeOpts,
                        AppPrefs.getListTextSize(this), idx -> {
                            AppPrefs.setListTextSize(this, idx);
                            refreshCurrentPanel();
                        })));

        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_show_colors), "",
                AppPrefs.showEntryColors(this), v -> AppPrefs.setShowEntryColors(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_colorize_pw), "",
                AppPrefs.colorizePassword(this), v -> AppPrefs.setColorizePassword(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_hide_expired), "",
                AppPrefs.hideExpired(this), v -> AppPrefs.setHideExpired(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_hide_templates), "",
                AppPrefs.hideTemplates(this), v -> AppPrefs.setHideTemplates(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_show_user_list), "",
                AppPrefs.showUsernameInList(this), v -> AppPrefs.setShowUsernameInList(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_show_group_count), "",
                AppPrefs.showGroupEntryCount(this), v -> AppPrefs.setShowGroupEntryCount(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_recursive_count), "",
                AppPrefs.recursiveEntryCount(this), v -> AppPrefs.setRecursiveEntryCount(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_show_tags), "",
                AppPrefs.showTags(this), v -> AppPrefs.setShowTags(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_show_otp_list), "",
                AppPrefs.showOtpInList(this), v -> AppPrefs.setShowOtpInList(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_show_uuid), "",
                AppPrefs.showUuid(this), v -> AppPrefs.setShowUuid(this, v)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_mono_fields), "",
                AppPrefs.isMonospaceFields(this), v -> AppPrefs.setMonospaceFields(this, v)));
    }

    // ---------- DATABASE SETTINGS (preferences_database.xml) ----------
    private void buildDatabasePanel(LinearLayout body) {
        final KdbxDatabase db = VaultSession.database;
        if (db == null) { body.addView(UiKit.text(this, getString(R.string.label_unlock_db_first), 14, theme.textDim, false)); return; }

        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.cat_general)));
        body.addView(UiKit.actionRow(this, theme, VectorIconView.ICON_EDIT, getString(R.string.label_db_name),
                db.getDatabaseName(), theme.accent, v -> UiKit.textDialog(this, theme, getString(R.string.label_db_name),
                        db.getDatabaseName(), false, false, val -> {
                            db.setDatabaseName(val);
                            saveDbAndRefresh();
                        })));
        body.addView(UiKit.actionRow(this, theme, 0, getString(R.string.pref_db_desc),
                db.getDatabaseDescription(), 0, v -> UiKit.textDialog(this, theme, getString(R.string.pref_db_desc),
                        db.getDatabaseDescription(), true, false, val -> {
                            db.setDatabaseDescription(val);
                            saveDbAndRefresh();
                        })));
        body.addView(UiKit.actionRow(this, theme, 0, getString(R.string.pref_db_def_user),
                db.getDefaultUsername(), 0, v -> UiKit.textDialog(this, theme, getString(R.string.pref_db_def_user),
                        db.getDefaultUsername(), false, false, val -> {
                            db.setDefaultUsername(val);
                            saveDbAndRefresh();
                        })));
        body.addView(UiKit.actionRow(this, theme, VectorIconView.ICON_PALETTE, getString(R.string.pref_db_color),
                db.getColorHex().isEmpty() ? getString(R.string.cs_not_set) : db.getColorHex(), theme.secondary,
                v -> ColorPickerDialog.show(this, theme, getString(R.string.pref_db_color), db.getColorHex(), hex -> {
                    db.setColorHex(hex);
                    saveDbAndRefresh();
                })));
        body.addView(UiKit.actionRow(this, theme, VectorIconView.ICON_SAVE, getString(R.string.pref_save_as_rename),
                VaultSession.vaultLabel, theme.accent, v -> {
                    Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType("application/octet-stream");
                    i.putExtra(Intent.EXTRA_TITLE, VaultSession.vaultLabel.isEmpty() ? "vault.kdbx" : VaultSession.vaultLabel);
                    UiKit.safeStartForResult(this, i, REQ_SAVE_AS, false);
                }));
        body.addView(UiKit.actionRow(this, theme, VectorIconView.ICON_MERGE, getString(R.string.menu_merge), "", theme.secondary,
                v -> {
                    Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType("*/*");
                    UiKit.safeStartForResult(this, i, REQ_MERGE, false);
                }));
        body.addView(UiKit.actionRow(this, theme, 0, getString(R.string.pref_db_version),
                "KDBX " + db.versionLabel() + (db.isKdbx4() ? "" : " (Tap to upgrade → 4.1)"), 0, v -> {
                    if (!db.isKdbx4()) {
                        UiKit.dialog(this, theme).setMessage(R.string.pref_upgrade_kdbx_confirm)
                                .setPositiveButton(R.string.btn_save, (d, w) -> {
                                    db.upgradeToKdbx41();
                                    saveDbAndRefresh();
                                }).setNegativeButton(R.string.btn_cancel, null).show();
                    }
                }));

        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.cat_data)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_db_compression), "GZip",
                db.isCompressed(), v -> { db.setCompressed(v); saveDbAndRefresh(); }));
        body.addView(UiKit.actionRow(this, theme, VectorIconView.ICON_TRASH, getString(R.string.pref_db_remove_unlinked),
                db.innerBinaries.size() + " binaries", theme.warn, v -> {
                    int n = db.removeUnlinkedBinaries();
                    Toast.makeText(this, getString(R.string.pref_removed_unlinked, n), Toast.LENGTH_SHORT).show();
                    if (n > 0) saveDbAndRefresh();
                }));

        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.cat_recycle_bin)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_recycle_enable), "",
                db.isRecycleBinEnabled(), v -> { db.setRecycleBinEnabled(v); saveDbAndRefresh(); }));
        body.addView(UiKit.actionRow(this, theme, 0, getString(R.string.pref_recycle_group),
                groupNameOrNone(db, db.getRecycleBinUuidRaw()), 0,
                v -> pickMetaGroup(db, g -> { db.setRecycleBinUuid(g.childText("UUID", "")); saveDbAndRefresh(); })));

        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.cat_templates)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.pref_templates_enable), "",
                db.isTemplatesEnabled(), v -> {
                    if (v) db.ensureTemplatesGroup();
                    else db.setTemplatesGroupUuid("");
                    saveDbAndRefresh();
                }));
        body.addView(UiKit.actionRow(this, theme, 0, getString(R.string.pref_templates_group),
                groupNameOrNone(db, db.getTemplatesGroupUuid()), 0,
                v -> pickMetaGroup(db, g -> { db.setTemplatesGroupUuid(g.childText("UUID", "")); saveDbAndRefresh(); })));

        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.cat_entry_history)));
        body.addView(UiKit.actionRow(this, theme, 0, getString(R.string.pref_history_max_items),
                String.valueOf(db.getHistoryMaxItems()), 0,
                v -> UiKit.numberDialog(this, theme, getString(R.string.pref_history_max_items), "10",
                        db.getHistoryMaxItems(), n -> { db.setHistoryMaxItems((int) n); saveDbAndRefresh(); })));
        body.addView(UiKit.actionRow(this, theme, 0, getString(R.string.pref_history_max_size),
                (db.getHistoryMaxSizeBytes() / 1024) + " KB", 0,
                v -> UiKit.numberDialog(this, theme, getString(R.string.pref_history_max_size) + " (KB)", "6144",
                        db.getHistoryMaxSizeBytes() / 1024, n -> { db.setHistoryMaxSizeBytes(n * 1024L); saveDbAndRefresh(); })));
    }

    // ---------- DATABASE SECURITY (preferences_database_security.xml) ----------
    private void buildDbSecurityPanel(LinearLayout body) {
        final KdbxDatabase db = VaultSession.database;
        if (db == null) { body.addView(UiKit.text(this, getString(R.string.label_unlock_db_first), 14, theme.textDim, false)); return; }

        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.label_cipher)));
        String[] ciphers = { "AES-256-CBC", "ChaCha20", "Twofish-256" };
        int cSel = Arrays.equals(db.cipherId, KdbxConstants.CIPHER_CHACHA20) ? 1
                : (Arrays.equals(db.cipherId, KdbxConstants.CIPHER_TWOFISH) ? 2 : 0);
        body.addView(UiKit.actionRow(this, theme, VectorIconView.ICON_SHIELD,
                getString(R.string.label_cipher), ciphers[cSel], theme.accent,
                v -> UiKit.choiceDialog(this, theme, getString(R.string.label_cipher), ciphers, cSel, idx -> {
                    byte[] id = idx == 1 ? KdbxConstants.CIPHER_CHACHA20
                            : (idx == 2 ? KdbxConstants.CIPHER_TWOFISH : KdbxConstants.CIPHER_AES);
                    db.setCipher(id);
                    saveDbAndRefresh();
                })));

        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.label_kdf)));
        String[] kdfs = { "AES-KDF", "Argon2d", "Argon2id (Recommended)" };
        KdbxDatabase.KdfType curKdf = db.getKdfType();
        body.addView(UiKit.actionRow(this, theme, VectorIconView.ICON_KEY,
                getString(R.string.label_kdf), kdfs[curKdf.ordinal()], theme.secondary,
                v -> UiKit.choiceDialog(this, theme, getString(R.string.label_kdf), kdfs, curKdf.ordinal(), idx -> {
                    db.setKdfType(KdbxDatabase.KdfType.values()[idx]);
                    saveDbAndRefresh();
                })));

        body.addView(UiKit.actionRow(this, theme, 0, getString(R.string.label_kdf_rounds),
                String.valueOf(db.getKdfRounds()), 0,
                v -> UiKit.numberDialog(this, theme, getString(R.string.label_kdf_rounds), "",
                        db.getKdfRounds(), n -> { db.setKdfRounds(n); saveDbAndRefresh(); })));

        if (curKdf != KdbxDatabase.KdfType.AES_KDF) {
            long mb = db.getKdfMemoryBytes() / (1024L * 1024L);
            body.addView(UiKit.actionRow(this, theme, 0, getString(R.string.label_kdf_memory_mb),
                    mb + " MiB", 0,
                    v -> UiKit.numberDialog(this, theme, getString(R.string.label_kdf_memory_mb), "32",
                            mb, n -> { db.setKdfMemoryBytes(n * 1024L * 1024L); saveDbAndRefresh(); })));
            body.addView(UiKit.actionRow(this, theme, 0, getString(R.string.label_kdf_parallelism),
                    String.valueOf(db.getKdfParallelism()), 0,
                    v -> UiKit.numberDialog(this, theme, getString(R.string.label_kdf_parallelism), "2",
                            db.getKdfParallelism(), n -> { db.setKdfParallelism((int) n); saveDbAndRefresh(); })));
        }

        Button btnBench = UiKit.primaryBtn(this, theme, getString(R.string.btn_kdf_benchmark));
        btnBench.setOnClickListener(v -> runBenchmark(db));
        body.addView(btnBench, UiKit.matchWrap(UiKit.dp(this, 10), 0));
    }

    private void runBenchmark(final KdbxDatabase db) {
        overlay.show(getString(R.string.btn_kdf_benchmark), db.kdfLabel());
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    final KdbxDatabase.BenchmarkResult r = db.benchmarkKdf(1000L);
                    runOnUiThread(() -> {
                        if (!UiKit.isAlive(SettingsActivity.this)) return;
                        overlay.hide();
                        String msg = db.kdfLabel() + " (" + r.elapsedMs + " ms probe)\n"
                                + getString(R.string.label_kdf_rounds) + ": " + r.rounds
                                + (r.memoryBytes > 0 ? "\nMemory: " + (r.memoryBytes / (1024 * 1024)) + " MiB\nParallelism: " + r.parallelism : "");
                        UiKit.safeShow(SettingsActivity.this, UiKit.dialog(SettingsActivity.this, theme).setTitle(R.string.btn_kdf_benchmark)
                                .setMessage(msg)
                                .setPositiveButton(R.string.btn_apply, (d, w) -> {
                                    db.setKdfRounds(r.rounds);
                                    if (r.memoryBytes > 0) {
                                        db.setKdfMemoryBytes(r.memoryBytes);
                                        db.setKdfParallelism(r.parallelism);
                                    }
                                    saveDbAndRefresh();
                                }).setNegativeButton(R.string.btn_cancel, null));
                    });
                } catch (final Exception e) {
                    runOnUiThread(() -> {
                        if (!UiKit.isAlive(SettingsActivity.this)) return;
                        overlay.hide();
                        Toast.makeText(SettingsActivity.this, String.valueOf(e.getMessage()), Toast.LENGTH_LONG).show();
                    });
                }
            }
        }).start();
    }

    // ---------- MASTER KEY (preferences_database_master_key.xml) ----------
    private void buildMasterKeyPanel(LinearLayout body) {
        final KdbxDatabase db = VaultSession.database;
        if (db == null) { body.addView(UiKit.text(this, getString(R.string.label_unlock_db_first), 14, theme.textDim, false)); return; }

        Button btnChange = UiKit.primaryBtn(this, theme, getString(R.string.btn_change_master_key));
        btnChange.setOnClickListener(v -> showChangeMasterKeyDialog());
        body.addView(btnChange, UiKit.matchWrap(0, UiKit.dp(this, 12)));

        Button btnKf = UiKit.secondaryBtn(this, theme,
                pendingNewKeyfile != null ? getString(R.string.label_keyfile_selected, "pending") : getString(R.string.btn_pick_new_keyfile));
        btnKf.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            UiKit.safeStartForResult(this, i, REQ_NEW_KEYFILE, false);
        });
        body.addView(btnKf, UiKit.matchWrap(0, UiKit.dp(this, 12)));

        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.set_master_key)));
        body.addView(UiKit.actionRow(this, theme, 0, getString(R.string.pref_mk_rec),
                String.valueOf(db.getMasterKeyChangeRec()), 0, null));
        body.addView(UiKit.actionRow(this, theme, 0, getString(R.string.pref_mk_force),
                String.valueOf(db.getMasterKeyChangeForce()), 0, null));
        body.addView(UiKit.actionRow(this, theme, 0, getString(R.string.pref_mk_force_once),
                String.valueOf(db.isMasterKeyChangeForceOnce()), 0, null));
    }

    private void showChangeMasterKeyDialog() {
        LinearLayout wrap = UiKit.vbox(this);
        int p = UiKit.dp(this, 18);
        wrap.setPadding(p, UiKit.dp(this, 10), p, 0);
        final EditText etCur = UiKit.input(this, theme, getString(R.string.hint_current_password), true);
        etCur.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        final EditText etNew = UiKit.input(this, theme, getString(R.string.hint_new_password), true);
        etNew.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        final EditText etNew2 = UiKit.input(this, theme, getString(R.string.hint_confirm_password), true);
        etNew2.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        wrap.addView(etCur, UiKit.matchWrap(0, UiKit.dp(this, 8)));
        wrap.addView(etNew, UiKit.matchWrap(0, UiKit.dp(this, 8)));
        wrap.addView(etNew2);

        UiKit.dialog(this, theme).setTitle(R.string.btn_change_master_key).setView(wrap)
                .setPositiveButton(R.string.btn_save, (d, w) -> {
                    byte[] cur = Bytes.utf8(etCur.getText().toString());
                    boolean ok = VaultSession.matchesCurrentCredentials(cur, VaultSession.keyfileCopy());
                    Bytes.wipe(cur);
                    if (!ok) {
                        Toast.makeText(this, R.string.label_uv_wrong_password, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    String n1 = etNew.getText().toString();
                    String n2 = etNew2.getText().toString();
                    if (!n1.equals(n2)) {
                        Toast.makeText(this, R.string.label_pw_mismatch, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (n1.isEmpty() && pendingNewKeyfile == null && !AppPrefs.isAllowNoPassword(this)) {
                        Toast.makeText(this, R.string.label_pw_empty_blocked, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    byte[] newPw = Bytes.utf8(n1);
                    VaultSession.setCredentials(newPw, pendingNewKeyfile);
                    Bytes.wipe(newPw);
                    pendingNewKeyfile = null;
                    saveDbAndRefresh();
                }).setNegativeButton(R.string.btn_cancel, null).show();
    }

    private void saveDbAndRefresh() {
        if (VaultSession.readOnly) {
            Toast.makeText(this, R.string.label_readonly_warn, Toast.LENGTH_SHORT).show();
            refreshCurrentPanel();
            return;
        }
        overlay.show(getString(R.string.label_saving), VaultSession.vaultLabel);
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    VaultSession.saveActive(SettingsActivity.this);
                    runOnUiThread(() -> {
                        if (!UiKit.isAlive(SettingsActivity.this)) return;
                        overlay.hide();
                        Toast.makeText(SettingsActivity.this, R.string.label_saved, Toast.LENGTH_SHORT).show();
                        refreshCurrentPanel();
                    });
                } catch (final Exception e) {
                    runOnUiThread(() -> {
                        if (!UiKit.isAlive(SettingsActivity.this)) return;
                        overlay.hide();
                        Toast.makeText(SettingsActivity.this,
                                getString(R.string.label_save_failed, e.getMessage()), Toast.LENGTH_LONG).show();
                        refreshCurrentPanel();
                    });
                }
            }
        }).start();
    }

    private String groupNameOrNone(KdbxDatabase db, String uuid) {
        if (uuid == null || uuid.isEmpty() || KdbxDatabase.isZeroUuid(uuid)) return getString(R.string.cs_none);
        XmlNode g = db.findGroupByUuid(uuid);
        return g != null ? UiKit.displayGroupName(this, db, g) : getString(R.string.cs_none);
    }

    private interface GroupCb { void onPick(XmlNode g); }
    private void pickMetaGroup(KdbxDatabase db, final GroupCb cb) {
        final List<XmlNode> groups = db.getAllGroups();
        String[] names = new String[groups.size()];
        for (int i = 0; i < groups.size(); i++) names[i] = UiKit.displayGroupName(this, db, groups.get(i));
        UiKit.dialog(this, theme).setTitle(R.string.title_pick_group).setItems(names,
                (d, w) -> cb.onPick(groups.get(w))).show();
    }

    // ---------- ABOUT ----------
    private void buildAboutPanel(LinearLayout body) {
        LinearLayout card = UiKit.card(this, theme, false);
        card.addView(UiKit.text(this, getString(R.string.label_version_label), 20, theme.text, true));
        card.addView(UiKit.mono(this, getString(R.string.label_about_subtitle), 11.5f, theme.accent, true),
                UiKit.matchWrap(UiKit.dp(this, 6), UiKit.dp(this, 12)));
        card.addView(UiKit.text(this, getString(R.string.about_body), 13.5f, theme.textDim, false));
        body.addView(card, UiKit.matchWrap(0, UiKit.dp(this, 12)));
        body.addView(UiKit.actionRow(this, theme, VectorIconView.ICON_INFO, "GitHub",
                "https://github.com/Lytso/LytsoVault", theme.accent, v -> {
                    try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/Lytso/LytsoVault"))); }
                    catch (Throwable ignored) {}
                }));
    }

    // ---------- CLOUD SYNC (preserved verbatim with all 5 safety locks) ----------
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

        LinearLayout actions = UiKit.hbox(this);
        Button btnSync = UiKit.primaryBtn(this, theme, getString(R.string.btn_sync_now));
        LinearLayout.LayoutParams a1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        a1.rightMargin = UiKit.dp(this, 8);
        btnSync.setOnClickListener(v -> runSync(cfg));
        Button btnImp = UiKit.secondaryBtn(this, theme, getString(R.string.btn_import_vault));
        btnImp.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            UiKit.safeStartForResult(this, i, REQ_IMPORT_KDBX, false);
        });
        actions.addView(btnSync, a1);
        actions.addView(btnImp, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        body.addView(actions, UiKit.matchWrap(0, UiKit.dp(this, 8)));

        Button btnSnaps = UiKit.secondaryBtn(this, theme, getString(R.string.cs_snaps_btn, snapCount));
        btnSnaps.setOnClickListener(v -> showSnapshots(cfg));
        body.addView(btnSnaps, UiKit.matchWrap(0, UiKit.dp(this, 8)));

        if (conflicts.length > 0) {
            Button btnConf = UiKit.secondaryBtn(this, theme, getString(R.string.cs_conflicts_btn, conflicts.length));
            btnConf.setTextColor(theme.warn);
            btnConf.setOnClickListener(v -> showConflicts(conflicts));
            body.addView(btnConf, UiKit.matchWrap(0, UiKit.dp(this, 8)));
        }
        if (cfg.syncState == SyncModels.SyncState.REMOTE_MISSING) {
            Button btnRe = UiKit.primaryBtn(this, theme, getString(R.string.btn_reupload));
            btnRe.setOnClickListener(v -> confirmReupload(cfg));
            body.addView(btnRe, UiKit.matchWrap(0, UiKit.dp(this, 8)));
        }

        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.cs_cat_provider)));
        final String[] provLabels = { "S3 / Cloudflare R2 / MinIO", "WebDAV (Nextcloud / NAS)", "Google Drive (drive.file)" };
        body.addView(UiKit.actionRow(this, theme, 0, getString(R.string.cs_provider), provLabels[cfg.provider.ordinal()], 0,
                v -> UiKit.choiceDialog(this, theme, getString(R.string.cs_provider), provLabels, cfg.provider.ordinal(), w -> {
                    cfg.provider = SyncModels.ProviderType.values()[w];
                    cs.configStore.updateConfig(cfg);
                    refreshCurrentPanel();
                })));
        body.addView(cloudText(getString(R.string.cs_label), cfg.displayName, false, val -> {
            cfg.displayName = val.isEmpty() ? getString(R.string.label_default_profile) : val; cs.configStore.updateConfig(cfg);
        }));
        body.addView(cloudText(getString(R.string.cs_remote_path), cfg.remotePath, false, val -> {
            cfg.remotePath = val.isEmpty() ? "vault.kdbx" : val; cs.configStore.updateConfig(cfg);
        }));

        if (cfg.provider == SyncModels.ProviderType.S3_COMPATIBLE) {
            final SyncModels.S3Preset[] presets = SyncModels.S3Preset.values();
            final String[] pNames = new String[presets.length];
            for (int i = 0; i < presets.length; i++) pNames[i] = presets[i].displayName;
            body.addView(UiKit.actionRow(this, theme, 0, getString(R.string.cs_s3_preset), cfg.s3Preset.displayName, 0,
                    v -> UiKit.choiceDialog(this, theme, getString(R.string.cs_s3_preset), pNames, cfg.s3Preset.ordinal(), w -> {
                        cfg.s3Preset = presets[w];
                        cfg.s3Region = presets[w].defaultRegion;
                        cfg.s3ForcePathStyle = presets[w].defaultForcePathStyle;
                        cs.configStore.updateConfig(cfg);
                        refreshCurrentPanel();
                    })));
            body.addView(cloudText(getString(R.string.cs_s3_endpoint), cfg.s3Endpoint, false, v -> { cfg.s3Endpoint = v; cs.configStore.updateConfig(cfg); }));
            body.addView(cloudText(getString(R.string.cs_s3_region), cfg.s3Region, false, v -> { cfg.s3Region = v.isEmpty() ? cfg.s3Preset.defaultRegion : v; cs.configStore.updateConfig(cfg); }));
            body.addView(cloudText(getString(R.string.cs_s3_bucket), cfg.s3Bucket, false, v -> { cfg.s3Bucket = v; cs.configStore.updateConfig(cfg); }));
            body.addView(cloudText(getString(R.string.cs_s3_access), cs.secretStore.getSecret(cfg.vaultId, VaultSecretStore.KEY_S3_ACCESS_KEY), false, v -> cs.secretStore.putSecret(cfg.vaultId, VaultSecretStore.KEY_S3_ACCESS_KEY, v)));
            body.addView(cloudText(getString(R.string.cs_s3_secret), cs.secretStore.getSecret(cfg.vaultId, VaultSecretStore.KEY_S3_SECRET_KEY), true, v -> cs.secretStore.putSecret(cfg.vaultId, VaultSecretStore.KEY_S3_SECRET_KEY, v)));
            body.addView(UiKit.switchRow(this, theme, getString(R.string.cs_s3_path_style), "", cfg.s3ForcePathStyle,
                    v -> { cfg.s3ForcePathStyle = v; cs.configStore.updateConfig(cfg); }));
            Button btnVer = UiKit.secondaryBtn(this, theme, getString(R.string.btn_check_versioning));
            btnVer.setOnClickListener(v -> checkVersioning(cfg));
            body.addView(btnVer, UiKit.matchWrap(0, UiKit.dp(this, 6)));
            if (lastVersioningMsg != null) body.addView(UiKit.mono(this, lastVersioningMsg, 11f, theme.accent, false));
        } else if (cfg.provider == SyncModels.ProviderType.WEBDAV) {
            body.addView(cloudText(getString(R.string.cs_dav_url), cfg.webdavBaseUrl, false, v -> { cfg.webdavBaseUrl = v; cs.configStore.updateConfig(cfg); }));
            body.addView(cloudText(getString(R.string.cs_dav_user), cs.secretStore.getSecret(cfg.vaultId, VaultSecretStore.KEY_WEBDAV_USER), false, v -> cs.secretStore.putSecret(cfg.vaultId, VaultSecretStore.KEY_WEBDAV_USER, v)));
            body.addView(cloudText(getString(R.string.cs_dav_pass), cs.secretStore.getSecret(cfg.vaultId, VaultSecretStore.KEY_WEBDAV_PASSWORD), true, v -> cs.secretStore.putSecret(cfg.vaultId, VaultSecretStore.KEY_WEBDAV_PASSWORD, v)));
        } else {
            body.addView(cloudText(getString(R.string.cs_drive_client_id), cfg.driveClientId, false, v -> { cfg.driveClientId = v; cs.configStore.updateConfig(cfg); }));
            Button btnConn = UiKit.primaryBtn(this, theme, cs.driveOAuth.isConnected(cfg.vaultId)
                    ? getString(R.string.cs_drive_connected) : getString(R.string.btn_drive_connect));
            btnConn.setOnClickListener(v -> {
                if (cfg.driveClientId == null || cfg.driveClientId.trim().isEmpty()) {
                    Toast.makeText(this, R.string.cs_drive_missing_id, Toast.LENGTH_LONG).show();
                    return;
                }
                try { cs.driveOAuth.launchAuthorization(this, cfg.vaultId, cfg.driveClientId); }
                catch (Exception e) { Toast.makeText(this, String.valueOf(e.getMessage()), Toast.LENGTH_LONG).show(); }
            });
            body.addView(btnConn, UiKit.matchWrap(0, UiKit.dp(this, 8)));
            Button btnFolder = UiKit.secondaryBtn(this, theme, getString(R.string.btn_drive_folder) + ": " + cfg.driveFolderId);
            btnFolder.setOnClickListener(v -> pickDriveFolder(cfg));
            body.addView(btnFolder, UiKit.matchWrap(0, UiKit.dp(this, 8)));
            body.addView(cloudText(getString(R.string.cs_drive_file_id), cfg.driveFileId, false, v -> { cfg.driveFileId = v; cs.configStore.updateConfig(cfg); }));
        }

        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.cs_cat_safety)));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.cs_auto_sync), "", cfg.autoSyncEnabled,
                v -> { cfg.autoSyncEnabled = v; cs.configStore.updateConfig(cfg); }));
        body.addView(UiKit.switchRow(this, theme, getString(R.string.cs_auto_pull), "", cfg.autoPullOnOpen,
                v -> { cfg.autoPullOnOpen = v; cs.configStore.updateConfig(cfg); }));
        if (cfg.provider != SyncModels.ProviderType.GOOGLE_DRIVE) {
            body.addView(UiKit.switchRow(this, theme, getString(R.string.cs_allow_http), "", cfg.allowInsecureHttp,
                    v -> { cfg.allowInsecureHttp = v; cs.configStore.updateConfig(cfg); }));
        }
    }

    private View cloudText(String label, String current, boolean secret, UiKit.TextCallback cb) {
        String disp = (current == null || current.isEmpty()) ? getString(R.string.cs_not_set)
                : (secret ? getString(R.string.cs_secret_set) : current);
        return UiKit.actionRow(this, theme, 0, label, disp, 0,
                v -> UiKit.textDialog(this, theme, label, current == null ? "" : current, false, secret, val -> {
                    cb.onText(val.trim());
                    refreshCurrentPanel();
                }));
    }

    private void runSync(final SyncModels.VaultSyncConfig cfg) {
        overlay.show(getString(R.string.cs_state_syncing), cfg.remotePath);
        new Thread(() -> {
            byte[] pw = VaultSession.passwordCopy();
            byte[] kf = VaultSession.keyfileCopy();
            final SyncModels.SyncOutcome out = cs.syncVault(cfg.vaultId, pw, kf);
            runOnUiThread(() -> {
                if (!UiKit.isAlive(SettingsActivity.this)) return;
                overlay.hide();
                Toast.makeText(this, formatOutcome(out), Toast.LENGTH_LONG).show();
                refreshCurrentPanel();
            });
        }).start();
    }

    private void checkVersioning(final SyncModels.VaultSyncConfig cfg) {
        lastVersioningMsg = getString(R.string.cs_ver_checking);
        refreshCurrentPanel();
        new Thread(() -> {
            final SyncModels.VersioningStatus st = cs.buildProvider(cfg).checkVersioning();
            runOnUiThread(() -> {
                if (!UiKit.isAlive(SettingsActivity.this)) return;
                if (st == SyncModels.VersioningStatus.ENABLED) lastVersioningMsg = getString(R.string.cs_ver_on);
                else if (st == SyncModels.VersioningStatus.DISABLED_OR_SUSPENDED) lastVersioningMsg = getString(R.string.cs_ver_off);
                else lastVersioningMsg = getString(R.string.cs_ver_unknown);
                refreshCurrentPanel();
            });
        }).start();
    }

    private void confirmReupload(final SyncModels.VaultSyncConfig cfg) {
        UiKit.safeShow(this, UiKit.dialog(this, theme).setMessage(R.string.cs_reupload_confirm)
                .setPositiveButton(R.string.btn_reupload, (d, w) -> {
                    overlay.show(getString(R.string.cs_state_syncing), "");
                    new Thread(() -> {
                        final SyncModels.SyncOutcome out = cs.reupload(cfg.vaultId);
                        runOnUiThread(() -> {
                            if (!UiKit.isAlive(SettingsActivity.this)) return;
                            overlay.hide();
                            Toast.makeText(this, formatOutcome(out), Toast.LENGTH_LONG).show();
                            refreshCurrentPanel();
                        });
                    }).start();
                }).setNegativeButton(R.string.btn_cancel, null));
    }

    private void showSnapshots(final SyncModels.VaultSyncConfig cfg) {
        final List<SyncModels.SnapshotMeta> snaps = cs.snapshotsFor(cfg.vaultId).listSnapshots();
        if (snaps.isEmpty()) { Toast.makeText(this, R.string.cs_no_snaps, Toast.LENGTH_SHORT).show(); return; }
        DateFormat df = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM, Locale.getDefault());
        String[] labels = new String[snaps.size()];
        for (int i = 0; i < snaps.size(); i++) {
            SyncModels.SnapshotMeta m = snaps.get(i);
            labels[i] = "#" + m.index + " • " + df.format(new Date(m.timestampMs)) + " • " + m.sizeBytes + " B (" + m.reason + ")";
        }
        UiKit.dialog(this, theme).setTitle(R.string.set_snapshots).setItems(labels, (d, w) -> {
            final SyncModels.SnapshotMeta sel = snaps.get(w);
            UiKit.dialog(this, theme).setMessage(getString(R.string.cs_restore_confirm, sel.index))
                    .setPositiveButton(R.string.btn_restore, (d2, w2) -> {
                        try {
                            cs.snapshotsFor(cfg.vaultId).restoreSnapshot(sel.index, cs.managedVaultFile(cfg));
                            Toast.makeText(this, R.string.cs_restored, Toast.LENGTH_SHORT).show();
                            refreshCurrentPanel();
                        } catch (Exception e) { Toast.makeText(this, String.valueOf(e.getMessage()), Toast.LENGTH_LONG).show(); }
                    }).setNegativeButton(R.string.btn_cancel, null).show();
        }).show();
    }

    private void showConflicts(final File[] conflicts) {
        String[] labels = new String[conflicts.length];
        for (int i = 0; i < conflicts.length; i++) labels[i] = conflicts[i].getName() + " (" + conflicts[i].length() + " B)";
        UiKit.dialog(this, theme).setTitle(R.string.set_conflicts).setItems(labels, (d, w) -> {
            Intent i = new Intent(this, UnlockActivity.class);
            i.setData(Uri.fromFile(conflicts[w]));
            UiKit.safeStart(this, i, true);
        }).show();
    }

    private void pickDriveFolder(final SyncModels.VaultSyncConfig cfg) {
        if (!cs.driveOAuth.isConnected(cfg.vaultId)) {
            Toast.makeText(this, R.string.cs_drive_disconnected, Toast.LENGTH_SHORT).show();
            return;
        }
        new Thread(() -> {
            try {
                GoogleDriveProvider p = (GoogleDriveProvider) cs.buildProvider(cfg);
                final List<GoogleDriveProvider.FolderItem> folders = p.listVisibleFolders();
                runOnUiThread(() -> {
                    if (!UiKit.isAlive(SettingsActivity.this)) return;
                    String[] names = new String[folders.size()];
                    for (int i = 0; i < folders.size(); i++) names[i] = folders.get(i).name;
                    UiKit.safeShow(SettingsActivity.this, UiKit.dialog(this, theme).setTitle(R.string.btn_drive_folder).setItems(names, (d, w) -> {
                        cfg.driveFolderId = folders.get(w).id;
                        cs.configStore.updateConfig(cfg);
                        refreshCurrentPanel();
                    }));
                });
            } catch (final Exception e) {
                runOnUiThread(() -> {
                    if (!UiKit.isAlive(SettingsActivity.this)) return;
                    Toast.makeText(this, String.valueOf(e.getMessage()), Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }

    @Override
    protected void onActivityResult(int reqCode, int resCode, Intent data) {
        super.onActivityResult(reqCode, resCode, data);
        if (resCode != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        if (reqCode == REQ_IMPORT_KDBX) {
            final SyncModels.VaultSyncConfig cfg = cs.getOrCreatePrimaryConfig();
            new Thread(() -> {
                try {
                    final File f = cs.importVault(uri, cfg);
                    runOnUiThread(() -> {
                        if (!UiKit.isAlive(SettingsActivity.this)) return;
                        Toast.makeText(this, getString(R.string.cs_imported, f.getName()), Toast.LENGTH_LONG).show();
                        refreshCurrentPanel();
                    });
                } catch (final Exception e) {
                    runOnUiThread(() -> {
                        if (!UiKit.isAlive(SettingsActivity.this)) return;
                        Toast.makeText(this, String.valueOf(e.getMessage()), Toast.LENGTH_LONG).show();
                    });
                }
            }).start();
        } else if (reqCode == REQ_EXPORT_PREFS) {
            try {
                String json = AppPrefs.exportJson(this);
                OutputStream os = getContentResolver().openOutputStream(uri, "wt");
                if (os != null) {
                    os.write(json.getBytes(StandardCharsets.UTF_8));
                    os.flush();
                    os.close();
                    Toast.makeText(this, R.string.label_saved, Toast.LENGTH_SHORT).show();
                }
            } catch (Exception e) { Toast.makeText(this, String.valueOf(e.getMessage()), Toast.LENGTH_LONG).show(); }
        } else if (reqCode == REQ_IMPORT_PREFS) {
            overlay.show(getString(R.string.pref_import_props), "");
            new Thread(() -> {
                try {
                    byte[] b = VaultSession.readUri(this, uri);
                    if (b.length > 512 * 1024) throw new IllegalArgumentException("Settings file too large (>512 KB)");
                    final int n = AppPrefs.importJson(this, new String(b, StandardCharsets.UTF_8));
                    runOnUiThread(() -> {
                        if (!UiKit.isAlive(SettingsActivity.this)) return;
                        overlay.hide();
                        Toast.makeText(this, getString(R.string.pref_imported_count, n), Toast.LENGTH_SHORT).show();
                        recreateWithPanel(PANEL_APP);
                    });
                } catch (final Exception e) {
                    runOnUiThread(() -> {
                        if (!UiKit.isAlive(SettingsActivity.this)) return;
                        overlay.hide();
                        Toast.makeText(this, String.valueOf(e.getMessage()), Toast.LENGTH_LONG).show();
                    });
                }
            }).start();
        } else if (reqCode == REQ_SAVE_AS) {
            overlay.show(getString(R.string.label_saving), "");
            new Thread(() -> {
                try {
                    String seg = uri.getLastPathSegment();
                    String name = (seg == null || seg.isEmpty()) ? "vault.kdbx" : seg;
                    int sl = name.lastIndexOf('/');
                    if (sl >= 0) name = name.substring(sl + 1);
                    VaultSession.saveAs(this, uri, name);
                    runOnUiThread(() -> {
                        if (!UiKit.isAlive(SettingsActivity.this)) return;
                        overlay.hide();
                        Toast.makeText(this, R.string.label_saved, Toast.LENGTH_SHORT).show();
                        refreshCurrentPanel();
                    });
                } catch (final Exception e) {
                    runOnUiThread(() -> {
                        if (!UiKit.isAlive(SettingsActivity.this)) return;
                        overlay.hide();
                        Toast.makeText(this, String.valueOf(e.getMessage()), Toast.LENGTH_LONG).show();
                    });
                }
            }).start();
        } else if (reqCode == REQ_MERGE) {
            UiKit.textDialog(this, theme, getString(R.string.menu_merge), "", false, true, pw -> {
                overlay.show(getString(R.string.label_merging), "");
                new Thread(() -> {
                    try {
                        byte[] raw = VaultSession.readUri(this, uri);
                        byte[] pwB = Bytes.utf8(pw);
                        KdbxDatabase other = KdbxCodec.read(raw, pwB, null);
                        Bytes.wipe(raw);
                        Bytes.wipe(pwB);
                        if (VaultSession.database == null) throw new IllegalStateException(getString(R.string.label_vault_locked_err));
                        KdbxMerger.mergeInto(VaultSession.database, other);
                        VaultSession.database.dirty = true;
                        runOnUiThread(() -> {
                            if (!UiKit.isAlive(SettingsActivity.this)) return;
                            overlay.hide();
                            Toast.makeText(this, R.string.label_merged_ok, Toast.LENGTH_SHORT).show();
                            saveDbAndRefresh();
                        });
                    } catch (final Exception e) {
                        runOnUiThread(() -> {
                            if (!UiKit.isAlive(SettingsActivity.this)) return;
                            overlay.hide();
                            Toast.makeText(this, String.valueOf(e.getMessage()), Toast.LENGTH_LONG).show();
                        });
                    }
                }).start();
            });
        } else if (reqCode == REQ_NEW_KEYFILE) {
            new Thread(() -> {
                try {
                    byte[] kb = VaultSession.readUri(this, uri);
                    if (kb.length > 256 * 1024) throw new IllegalArgumentException("Keyfile too large (>256 KB)");
                    final byte[] parsed = KeyfileParser.parse(kb);
                    runOnUiThread(() -> {
                        if (!UiKit.isAlive(SettingsActivity.this)) return;
                        pendingNewKeyfile = parsed;
                        Toast.makeText(this, getString(R.string.label_keyfile_selected, uri.getLastPathSegment()), Toast.LENGTH_SHORT).show();
                        refreshCurrentPanel();
                    });
                } catch (final Exception e) {
                    runOnUiThread(() -> {
                        if (!UiKit.isAlive(SettingsActivity.this)) return;
                        Toast.makeText(this, String.valueOf(e.getMessage()), Toast.LENGTH_SHORT).show();
                    });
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
        if (isTransitioning) return;
        if (!panelStack.isEmpty()) {
            int prev = panelStack.remove(panelStack.size() - 1);
            showPanel(prev, true, true, false);
        } else if (currentPanel != PANEL_ROOT) {
            showPanel(PANEL_ROOT, true, true, false);
        } else {
            finish();
            UiKit.slideBack(this);
        }
    }
}
