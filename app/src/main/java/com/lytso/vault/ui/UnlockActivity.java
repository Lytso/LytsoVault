/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * Secure vault unlock screen supporting password, keyfile (XML v1/v2/raw/hex), and native BiometricPrompt.
 */
package com.lytso.vault.ui;

import android.app.Activity;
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
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.lytso.vault.R;
import com.lytso.vault.cloudsync.CloudSyncManager;
import com.lytso.vault.cloudsync.SyncModels;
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
    private static final int REQ_KEYFILE = 201;

    private VaultTheme theme;
    private Uri vaultUri;
    private String vaultLabel;
    private File managedFile;
    private byte[] keyfile32;
    private TextView tvKeyfile;
    private EditText etPw;
    private CheckBox cbBio;
    private ProgressBar spinner;
    private Button btnUnlock;
    private boolean pwVisible = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        vaultUri = getIntent().getData();
        vaultLabel = getIntent().getStringExtra(EXTRA_LABEL);
        if (vaultUri == null) {
            finish();
            return;
        }
        if (vaultLabel == null || vaultLabel.isEmpty()) {
            String seg = vaultUri.getLastPathSegment();
            vaultLabel = (seg == null || seg.isEmpty()) ? "vault.kdbx" : seg;
            int slash = vaultLabel.lastIndexOf('/');
            if (slash >= 0) vaultLabel = vaultLabel.substring(slash + 1);
        }
        if ("file".equals(vaultUri.getScheme()) && vaultUri.getPath() != null) {
            File f = new File(vaultUri.getPath());
            if (CloudSyncManager.getInstance(this).findConfigForFile(f) != null) {
                managedFile = f;
            }
        }
        buildUi();
    }

    private void buildUi() {
        theme = VaultTheme.apply(this);
        LinearLayout root = UiKit.vbox(this);
        root.addView(UiKit.topBar(this, theme, vaultLabel, true, null));
        root.addView(UiKit.divider(this, theme));

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = UiKit.vbox(this);
        body.setPadding(UiKit.dp(this, 20), UiKit.dp(this, 24), UiKit.dp(this, 20), UiKit.dp(this, 24));

        LinearLayout iconWrap = UiKit.hbox(this);
        iconWrap.setGravity(Gravity.CENTER);
        VectorIconView shield = new VectorIconView(this, VectorIconView.ICON_SHIELD, theme.accent);
        iconWrap.addView(shield, new LinearLayout.LayoutParams(UiKit.dp(this, 56), UiKit.dp(this, 56)));
        body.addView(iconWrap, UiKit.matchWrap(0, UiKit.dp(this, 16)));

        LinearLayout card = UiKit.card(this, theme, false);
        card.addView(UiKit.sectionLabel(this, theme, getString(R.string.label_password)));

        LinearLayout pwRow = UiKit.hbox(this);
        etPw = UiKit.input(this, theme, getString(R.string.hint_password), true);
        etPw.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        pwRow.addView(etPw, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        pwRow.addView(UiKit.iconButton(this, VectorIconView.ICON_EYE, theme.textDim, 40, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pwVisible = !pwVisible;
                etPw.setInputType(pwVisible
                        ? (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)
                        : (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD));
                etPw.setSelection(etPw.getText().length());
            }
        }));
        card.addView(pwRow, UiKit.matchWrap(0, UiKit.dp(this, 12)));

        tvKeyfile = UiKit.mono(this, getString(R.string.label_no_keyfile), 11, theme.textDim, false);
        card.addView(tvKeyfile, UiKit.matchWrap(0, UiKit.dp(this, 6)));

        Button btnKf = UiKit.secondaryBtn(this, theme, getString(R.string.btn_keyfile));
        btnKf.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                startActivityForResult(i, REQ_KEYFILE);
            }
        });
        card.addView(btnKf, UiKit.matchWrap(0, UiKit.dp(this, 10)));

        if (BiometricHelper.isSupported(this)) {
            cbBio = new CheckBox(this);
            cbBio.setText(R.string.label_bio_enable_opt);
            cbBio.setTextColor(theme.textDim);
            cbBio.setChecked(BiometricHelper.hasStored(this, vaultUri.toString()));
            card.addView(cbBio, UiKit.matchWrap(0, UiKit.dp(this, 8)));
        }

        spinner = new ProgressBar(this);
        spinner.setVisibility(View.GONE);
        LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(
                UiKit.dp(this, 28), UiKit.dp(this, 28));
        spLp.gravity = Gravity.CENTER_HORIZONTAL;
        spLp.topMargin = UiKit.dp(this, 6);
        spLp.bottomMargin = UiKit.dp(this, 6);
        card.addView(spinner, spLp);

        btnUnlock = UiKit.primaryBtn(this, theme, getString(R.string.btn_unlock));
        btnUnlock.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                attemptUnlock(Bytes.utf8(etPw.getText().toString()), cbBio != null && cbBio.isChecked());
            }
        });
        card.addView(btnUnlock, UiKit.matchWrap(UiKit.dp(this, 4), 0));

        if (BiometricHelper.isSupported(this) && BiometricHelper.hasStored(this, vaultUri.toString())) {
            Button btnBio = UiKit.secondaryBtn(this, theme, getString(R.string.btn_biometric));
            btnBio.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    BiometricHelper.unlock(UnlockActivity.this, vaultUri.toString(), new BiometricHelper.Callback() {
                        @Override
                        public void onSuccess(byte[] pw) {
                            attemptUnlock(pw, false);
                        }
                        @Override
                        public void onError(String message) {
                            Toast.makeText(UnlockActivity.this, message, Toast.LENGTH_SHORT).show();
                        }
                    });
                }
            });
            card.addView(btnBio, UiKit.matchWrap(UiKit.dp(this, 8), 0));
        }

        body.addView(card, UiKit.matchWrap(0, 0));
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        UiKit.attachRoot(this, root, theme);
    }

    private void attemptUnlock(final byte[] pwUtf8, final boolean enrollBio) {
        btnUnlock.setEnabled(false);
        spinner.setVisibility(View.VISIBLE);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    // Optional cloud pull check before opening managed vault
                    if (managedFile != null) {
                        CloudSyncManager mgr = CloudSyncManager.getInstance(UnlockActivity.this);
                        SyncModels.VaultSyncConfig cfg = mgr.findConfigForFile(managedFile);
                        if (cfg != null && cfg.autoPullOnOpen && cfg.lastEtag != null) {
                            mgr.syncVault(cfg.vaultId, pwUtf8, keyfile32);
                        }
                    }
                    byte[] raw = readVaultBytes();
                    final KdbxDatabase db = KdbxCodec.read(raw, pwUtf8, keyfile32);
                    Bytes.wipe(raw);
                    if (managedFile == null) {
                        RecentVaultsStore.add(UnlockActivity.this, vaultUri.toString(), vaultLabel);
                    }
                    VaultSession.open(db, vaultUri, managedFile, vaultLabel, pwUtf8, keyfile32);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            spinner.setVisibility(View.GONE);
                            btnUnlock.setEnabled(true);
                            if (enrollBio && BiometricHelper.isSupported(UnlockActivity.this)
                                    && !BiometricHelper.hasStored(UnlockActivity.this, vaultUri.toString())) {
                                BiometricHelper.enrollAndSave(UnlockActivity.this, vaultUri.toString(), pwUtf8,
                                        new BiometricHelper.Callback() {
                                            @Override
                                            public void onSuccess(byte[] d) {
                                                openVaultBrowser();
                                            }
                                            @Override
                                            public void onError(String message) {
                                                openVaultBrowser();
                                            }
                                        });
                            } else {
                                openVaultBrowser();
                            }
                        }
                    });
                } catch (final Exception e) {
                    Bytes.wipe(pwUtf8);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            spinner.setVisibility(View.GONE);
                            btnUnlock.setEnabled(true);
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
        startActivity(new Intent(this, VaultActivity.class));
        UiKit.slideForward(this);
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

    @Override
    protected void onActivityResult(int reqCode, int resCode, Intent data) {
        super.onActivityResult(reqCode, resCode, data);
        if (reqCode == REQ_KEYFILE && resCode == RESULT_OK && data != null && data.getData() != null) {
            Uri kfUri = data.getData();
            try {
                InputStream in = getContentResolver().openInputStream(kfUri);
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int r;
                while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
                in.close();
                keyfile32 = KeyfileParser.parse(out.toByteArray());
                tvKeyfile.setText(getString(R.string.label_keyfile_selected, kfUri.getLastPathSegment()));
                tvKeyfile.setTextColor(theme.secondary);
            } catch (Exception e) {
                keyfile32 = null;
                Toast.makeText(this, String.valueOf(e.getMessage()), Toast.LENGTH_SHORT).show();
            }
        }
    }

    @Override
    public void onBackPressed() {
        finish();
        UiKit.slideBack(this);
    }
}
