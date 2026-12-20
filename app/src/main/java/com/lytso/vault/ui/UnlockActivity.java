/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * Secure vault unlock screen: modal ProgressOverlay (no shifting spinner between buttons!),
 * password + eye toggle, keyfile (XML v1/v2/raw/hex), read-only toggle, biometric/device-cred unlock.
 */
package com.lytso.vault.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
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
import com.lytso.vault.core.BiometricHelper;
import com.lytso.vault.core.RecentVaultsStore;
import com.lytso.vault.core.VaultSession;
import com.lytso.vault.crypto.Bytes;
import com.lytso.vault.crypto.KeyfileParser;
import com.lytso.vault.kdbx.KdbxCodec;
import com.lytso.vault.kdbx.KdbxDatabase;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;

public final class UnlockActivity extends Activity {
    public static final String EXTRA_LABEL = "label";
    public static final String EXTRA_KEYFILE_URI = "keyfile_uri";
    private static final int REQ_KEYFILE = 201;

    private VaultTheme theme;
    private Uri vaultUri;
    private String vaultLabel;
    private File managedFile;
    private byte[] keyfile32;
    private String keyfileUriStr = "";
    private TextView tvKeyfile;
    private EditText etPw;
    private CheckBox cbBio;
    private CheckBox cbReadOnly;
    private Button btnUnlock;
    private UiKit.ProgressOverlay overlay;
    private boolean pwVisible = false;
    private boolean autoBioTried = false;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(UiKit.wrapLocale(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        vaultUri = getIntent().getData();
        vaultLabel = getIntent().getStringExtra(EXTRA_LABEL);
        if (vaultUri == null) { finish(); return; }
        if (vaultLabel == null || vaultLabel.isEmpty() || RecentVaultsStore.isRawDocumentLabel(vaultLabel)) {
            RecentVaultsStore.Entry existing = RecentVaultsStore.find(this, vaultUri.toString());
            if (existing != null && !RecentVaultsStore.isRawDocumentLabel(existing.label)) {
                vaultLabel = existing.label;
            } else {
                vaultLabel = RecentVaultsStore.resolveDisplayName(this, vaultUri, "vault.kdbx");
            }
        }
        String passedKf = getIntent().getStringExtra(EXTRA_KEYFILE_URI);
        if (passedKf != null && !passedKf.isEmpty()) loadKeyfileUri(Uri.parse(passedKf), false);
        else {
            RecentVaultsStore.Entry rec = RecentVaultsStore.find(this, vaultUri.toString());
            if (rec != null && !rec.keyfileUri.isEmpty()) loadKeyfileUri(Uri.parse(rec.keyfileUri), false);
        }
        if ("file".equals(vaultUri.getScheme()) && vaultUri.getPath() != null) {
            File f = new File(vaultUri.getPath());
            if (CloudSyncManager.getInstance(this).findConfigForFile(f) != null) managedFile = f;
        }
        buildUi(false);
        // Probe BiometricManager asynchronously (800ms timeout) so a stalled vendor HAL can NEVER freeze UnlockActivity!
        if (AppPrefs.isBioUnlockEnabled(this) && BiometricHelper.hasStored(this, vaultUri.toString())) {
            BiometricHelper.checkSupportedAsync(this, new BiometricHelper.SupportCallback() {
                @Override public void onResult(boolean supported) {
                    if (!UiKit.isAlive(UnlockActivity.this)) return;
                    if (supported) {
                        buildUi(true);
                        if (!autoBioTried && AppPrefs.isBioAutoOpenPrompt(UnlockActivity.this)) {
                            autoBioTried = true;
                            triggerBiometricUnlock();
                        }
                    }
                }
            });
        } else if (AppPrefs.isBioUnlockEnabled(this)) {
            BiometricHelper.checkSupportedAsync(this, new BiometricHelper.SupportCallback() {
                @Override public void onResult(boolean supported) {
                    if (!UiKit.isAlive(UnlockActivity.this)) return;
                    if (supported && cbBio != null) cbBio.setVisibility(View.VISIBLE);
                }
            });
        }
    }

    private void buildUi(boolean bioReady) {
        String typedPw = etPw != null ? etPw.getText().toString() : "";
        theme = VaultTheme.apply(this);
        FrameLayout outer = new FrameLayout(this);
        LinearLayout root = UiKit.vbox(this);
        root.addView(UiKit.topBar(this, theme, vaultLabel, true, null));
        root.addView(UiKit.divider(this, theme));

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = UiKit.vbox(this);
        body.setPadding(UiKit.dp(this, 20), UiKit.dp(this, 26), UiKit.dp(this, 20), UiKit.dp(this, 28));

        LinearLayout iconWrap = UiKit.hbox(this);
        iconWrap.setGravity(Gravity.CENTER);
        VectorIconView shield = new VectorIconView(this, VectorIconView.ICON_SHIELD, theme.accent);
        iconWrap.addView(shield, new LinearLayout.LayoutParams(UiKit.dp(this, 56), UiKit.dp(this, 56)));
        body.addView(iconWrap, UiKit.matchWrap(0, UiKit.dp(this, 20)));

        LinearLayout card = UiKit.card(this, theme, false);
        card.addView(UiKit.mono(this, getString(R.string.label_password), 11, theme.accent, true),
                UiKit.matchWrap(0, UiKit.dp(this, 8)));

        LinearLayout pwRow = UiKit.hbox(this);
        etPw = UiKit.input(this, theme, getString(R.string.hint_password), true);
        etPw.setInputType(pwVisible
                ? (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)
                : (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD));
        if (!typedPw.isEmpty()) { etPw.setText(typedPw); etPw.setSelection(typedPw.length()); }
        pwRow.addView(etPw, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final VectorIconView eyeIcon = new VectorIconView(this,
                pwVisible ? VectorIconView.ICON_EYE_OFF : VectorIconView.ICON_EYE, theme.textDim);
        FrameLayout eyeBox = new FrameLayout(this);
        int pad = UiKit.dp(this, 10);
        eyeIcon.setPadding(pad, pad, pad, pad);
        eyeBox.addView(eyeIcon, new FrameLayout.LayoutParams(UiKit.dp(this, 44), UiKit.dp(this, 44), Gravity.CENTER));
        eyeBox.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                pwVisible = !pwVisible;
                etPw.setInputType(pwVisible
                        ? (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)
                        : (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD));
                eyeIcon.setIcon(pwVisible ? VectorIconView.ICON_EYE_OFF : VectorIconView.ICON_EYE);
                etPw.setSelection(etPw.getText().length());
            }
        });
        LinearLayout.LayoutParams eyeLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        eyeLp.leftMargin = UiKit.dp(this, 6);
        pwRow.addView(eyeBox, eyeLp);
        card.addView(pwRow, UiKit.matchWrap(0, UiKit.dp(this, 14)));

        tvKeyfile = UiKit.mono(this,
                keyfile32 != null ? getString(R.string.label_keyfile_selected,
                        RecentVaultsStore.resolveDisplayName(this, Uri.parse(keyfileUriStr), "keyfile"))
                        : getString(R.string.label_no_keyfile),
                11, keyfile32 != null ? theme.secondary : theme.textDim, false);
        card.addView(tvKeyfile, UiKit.matchWrap(0, UiKit.dp(this, 8)));

        LinearLayout kfRow = UiKit.hbox(this);
        Button btnKf = UiKit.secondaryBtn(this, theme, getString(R.string.btn_keyfile));
        btnKf.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                UiKit.safeStartForResult(UnlockActivity.this, i, REQ_KEYFILE, false);
            }
        });
        kfRow.addView(btnKf, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (keyfile32 != null) {
            View clr = UiKit.iconButton(this, VectorIconView.ICON_CLOSE, theme.danger, 40, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Bytes.wipe(keyfile32);
                    keyfile32 = null;
                    keyfileUriStr = "";
                    tvKeyfile.setText(R.string.label_no_keyfile);
                    tvKeyfile.setTextColor(theme.textDim);
                }
            });
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cp.leftMargin = UiKit.dp(this, 6);
            kfRow.addView(clr, cp);
        }
        card.addView(kfRow, UiKit.matchWrap(0, UiKit.dp(this, 14)));

        cbReadOnly = UiKit.checkBox(this, theme, R.string.label_open_readonly, AppPrefs.isReadOnlyDefault(this));
        card.addView(cbReadOnly, UiKit.matchWrap(0, UiKit.dp(this, 4)));

        cbBio = UiKit.checkBox(this, theme, R.string.label_bio_enable_opt,
                BiometricHelper.hasStored(this, vaultUri.toString()));
        cbBio.setVisibility((bioReady || BiometricHelper.isSupportedCached()) && AppPrefs.isBioUnlockEnabled(this)
                ? View.VISIBLE : View.GONE);
        card.addView(cbBio, UiKit.matchWrap(0, UiKit.dp(this, 14)));

        // Fixed button stack — loading NEVER shifts buttons around!
        btnUnlock = UiKit.primaryBtn(this, theme, getString(R.string.btn_unlock));
        btnUnlock.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!UiKit.allowNav()) return;
                String pwStr = etPw.getText().toString();
                if (pwStr.isEmpty() && keyfile32 == null && !AppPrefs.isAllowNoPassword(UnlockActivity.this)) {
                    Toast.makeText(UnlockActivity.this, R.string.label_pw_empty_blocked, Toast.LENGTH_SHORT).show();
                    return;
                }
                attemptUnlock(Bytes.utf8(pwStr), keyfile32,
                        cbBio != null && cbBio.getVisibility() == View.VISIBLE && cbBio.isChecked());
            }
        });
        card.addView(btnUnlock, UiKit.matchWrap(UiKit.dp(this, 4), 0));

        if (bioReady && AppPrefs.isBioUnlockEnabled(this)
                && BiometricHelper.hasStored(this, vaultUri.toString())) {
            Button btnBio = UiKit.secondaryBtn(this, theme, getString(R.string.btn_biometric));
            btnBio.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { triggerBiometricUnlock(); }
            });
            card.addView(btnBio, UiKit.matchWrap(UiKit.dp(this, 10), 0));
        }

        body.addView(card, UiKit.matchWrap(0, 0));
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        outer.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        overlay = new UiKit.ProgressOverlay(this, theme);
        outer.addView(overlay.view(), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        UiKit.attachRoot(this, outer, theme);
    }

    private void triggerBiometricUnlock() {
        BiometricHelper.unlockBundle(this, vaultUri.toString(), new BiometricHelper.UnlockBundleCallback() {
            @Override public void onSuccess(byte[] pw, byte[] kf) {
                attemptUnlock(pw, kf != null ? kf : keyfile32, false);
            }
            @Override public void onError(String message) {
                if (message != null && !message.toLowerCase().contains("cancel")) {
                    Toast.makeText(UnlockActivity.this, message, Toast.LENGTH_SHORT).show();
                }
            }
        });
    }

    private void attemptUnlock(final byte[] pwUtf8, final byte[] kfBytes, final boolean enrollBio) {
        final boolean ro = cbReadOnly != null && cbReadOnly.isChecked();
        btnUnlock.setEnabled(false);
        overlay.show(getString(R.string.label_unlocking), getString(R.string.label_stage_reading));

        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    if (managedFile != null) {
                        CloudSyncManager mgr = CloudSyncManager.getInstance(UnlockActivity.this);
                        SyncModels.VaultSyncConfig cfg = mgr.findConfigForFile(managedFile);
                        if (cfg != null && cfg.autoPullOnOpen && cfg.lastEtag != null) {
                            runOnUiThread(new Runnable() {
                                @Override public void run() { overlay.update(getString(R.string.label_stage_sync)); }
                            });
                            mgr.syncVault(cfg.vaultId, pwUtf8, kfBytes);
                        }
                    }
                    final byte[] raw = readVaultBytes();
                    final byte[] sha = Bytes.sha256(raw);
                    runOnUiThread(new Runnable() {
                        @Override public void run() { overlay.update(getString(R.string.label_stage_decrypting)); }
                    });
                    final KdbxDatabase db = KdbxCodec.read(raw, pwUtf8, kfBytes);
                    Bytes.wipe(raw);
                    if (managedFile == null) {
                        RecentVaultsStore.add(UnlockActivity.this, vaultUri.toString(), vaultLabel, keyfileUriStr, false);
                    }
                    VaultSession.open(db, vaultUri, managedFile, vaultLabel, pwUtf8, kfBytes, ro, sha);
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (!UiKit.isAlive(UnlockActivity.this)) return;
                            overlay.hide();
                            btnUnlock.setEnabled(true);
                            if (AppPrefs.isDeleteEnteredPassword(UnlockActivity.this)) etPw.setText("");
                            if (enrollBio && BiometricHelper.isSupportedCached()
                                    && !BiometricHelper.hasStored(UnlockActivity.this, vaultUri.toString())) {
                                BiometricHelper.enrollAndSaveBundle(UnlockActivity.this, vaultUri.toString(),
                                        pwUtf8, kfBytes, new BiometricHelper.Callback() {
                                            @Override public void onSuccess(byte[] d) { openVaultBrowser(); }
                                            @Override public void onError(String message) { openVaultBrowser(); }
                                        });
                            } else {
                                openVaultBrowser();
                            }
                        }
                    });
                } catch (final Exception e) {
                    Bytes.wipe(pwUtf8);
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (!UiKit.isAlive(UnlockActivity.this)) return;
                            overlay.hide();
                            btnUnlock.setEnabled(true);
                            if (AppPrefs.isDeleteEnteredPassword(UnlockActivity.this)) etPw.setText("");
                            Toast.makeText(UnlockActivity.this,
                                    getString(R.string.label_unlock_failed, e.getMessage()),
                                    Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        }).start();
    }

    private void openVaultBrowser() {
        etPw.setText("");
        UiKit.launchNow(this, new Intent(this, VaultActivity.class), true);
        finish();
    }

    private byte[] readVaultBytes() throws Exception {
        InputStream in;
        if ("file".equals(vaultUri.getScheme()) && vaultUri.getPath() != null) {
            in = new FileInputStream(new File(vaultUri.getPath()));
        } else {
            in = getContentResolver().openInputStream(vaultUri);
        }
        if (in == null) throw new IllegalStateException(getString(R.string.label_read_error));
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int r;
            while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    private void loadKeyfileUri(Uri kfUri, boolean notify) {
        try {
            InputStream in = getContentResolver().openInputStream(kfUri);
            if (in == null) return;
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int r;
            while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
            in.close();
            keyfile32 = KeyfileParser.parse(out.toByteArray());
            keyfileUriStr = kfUri.toString();
            if (notify && tvKeyfile != null) {
                tvKeyfile.setText(getString(R.string.label_keyfile_selected,
                        RecentVaultsStore.resolveDisplayName(this, kfUri, "keyfile")));
                tvKeyfile.setTextColor(theme.secondary);
            }
        } catch (Exception e) {
            keyfile32 = null;
            if (notify) Toast.makeText(this, String.valueOf(e.getMessage()), Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int reqCode, int resCode, Intent data) {
        super.onActivityResult(reqCode, resCode, data);
        if (reqCode == REQ_KEYFILE && resCode == RESULT_OK && data != null && data.getData() != null) {
            try {
                getContentResolver().takePersistableUriPermission(data.getData(), Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Throwable ignored) {}
            loadKeyfileUri(data.getData(), true);
        }
    }

    @Override
    protected void onDestroy() {
        BiometricHelper.onActivityDestroyed(this);
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        finish();
        UiKit.slideBack(this);
    }
}
