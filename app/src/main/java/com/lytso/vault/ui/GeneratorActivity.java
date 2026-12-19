/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * Password & passphrase generator with live Canvas entropy bar.
 */
package com.lytso.vault.ui;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import com.lytso.vault.R;
import com.lytso.vault.core.ClipboardGuard;
import com.lytso.vault.crypto.PasswordGenerator;

public final class GeneratorActivity extends Activity {
    public static final String EXTRA_PICK_MODE = "pick_mode";
    public static final String EXTRA_RESULT = "result_pw";

    private VaultTheme theme;
    private boolean pickMode;
    private boolean passphraseMode = false;
    private int length = 20;
    private int words = 5;
    private CheckBox cbUpper, cbLower, cbDigits, cbSymbols, cbNoAmbig;
    private TextView outputTv, labelLen, entropyTv;
    private EntropyBarView entropyBar;
    private String current = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        pickMode = getIntent().getBooleanExtra(EXTRA_PICK_MODE, false);
        buildUi();
    }

    private void buildUi() {
        theme = VaultTheme.apply(this);
        LinearLayout root = UiKit.vbox(this);
        root.addView(UiKit.topBar(this, theme, getString(R.string.gen_title), true, null));
        root.addView(UiKit.divider(this, theme));

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = UiKit.vbox(this);
        body.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 14), UiKit.dp(this, 16), UiKit.dp(this, 24));

        // Output card
        LinearLayout outCard = UiKit.card(this, theme, false);
        outputTv = UiKit.mono(this, "", 19, theme.text, true);
        outCard.addView(outputTv, UiKit.matchWrap(0, UiKit.dp(this, 12)));
        entropyBar = new EntropyBarView(this, theme);
        outCard.addView(entropyBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 8)));
        entropyTv = UiKit.mono(this, "", 11, theme.textDim, false);
        outCard.addView(entropyTv, UiKit.matchWrap(UiKit.dp(this, 6), 0));
        body.addView(outCard, UiKit.matchWrap(0, UiKit.dp(this, 12)));

        // Action row
        LinearLayout actRow = UiKit.hbox(this);
        Button btnRegen = UiKit.secondaryBtn(this, theme, getString(R.string.btn_generate));
        btnRegen.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { regenerate(); }
        });
        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        b1.rightMargin = UiKit.dp(this, 8);
        Button btnCopy = UiKit.primaryBtn(this, theme, pickMode ? getString(R.string.gen_use) : getString(R.string.btn_copy));
        btnCopy.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (pickMode) {
                    Intent res = new Intent();
                    res.putExtra(EXTRA_RESULT, current);
                    setResult(RESULT_OK, res);
                    finish();
                    UiKit.slideBack(GeneratorActivity.this);
                } else {
                    ClipboardGuard.copySensitive(GeneratorActivity.this, getString(R.string.label_password), current, true);
                }
            }
        });
        actRow.addView(btnRegen, b1);
        actRow.addView(btnCopy, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        body.addView(actRow, UiKit.matchWrap(0, UiKit.dp(this, 14)));

        // Mode toggles
        LinearLayout modeRow = UiKit.hbox(this);
        final Button bChars = UiKit.secondaryBtn(this, theme, getString(R.string.gen_mode_chars));
        final Button bWords = UiKit.secondaryBtn(this, theme, getString(R.string.gen_mode_words));
        bChars.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { passphraseMode = false; buildUi(); }
        });
        bWords.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { passphraseMode = true; buildUi(); }
        });
        LinearLayout.LayoutParams m1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        m1.rightMargin = UiKit.dp(this, 8);
        if (!passphraseMode) {
            bChars.setBackground(theme.primaryBtnBg(this, 12));
            bChars.setTextColor(theme.onAccent);
        } else {
            bWords.setBackground(theme.primaryBtnBg(this, 12));
            bWords.setTextColor(theme.onAccent);
        }
        modeRow.addView(bChars, m1);
        modeRow.addView(bWords, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        body.addView(modeRow, UiKit.matchWrap(0, UiKit.dp(this, 14)));

        // Controls card
        LinearLayout ctrl = UiKit.card(this, theme, false);
        labelLen = UiKit.mono(this, passphraseMode
                ? getString(R.string.gen_words, words)
                : getString(R.string.gen_length, length), 12, theme.accent, true);
        ctrl.addView(labelLen);
        SeekBar sb = new SeekBar(this);
        sb.setMax(passphraseMode ? 9 : 56);
        sb.setProgress(passphraseMode ? (words - 3) : (length - 8));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int p, boolean fromUser) {
                if (passphraseMode) {
                    words = 3 + p;
                    labelLen.setText(getString(R.string.gen_words, words));
                } else {
                    length = 8 + p;
                    labelLen.setText(getString(R.string.gen_length, length));
                }
                regenerate();
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        ctrl.addView(sb, UiKit.matchWrap(UiKit.dp(this, 6), UiKit.dp(this, 8)));

        if (!passphraseMode) {
            cbUpper = mkCheck(R.string.gen_upper, true);
            cbLower = mkCheck(R.string.gen_lower, true);
            cbDigits = mkCheck(R.string.gen_digits, true);
            cbSymbols = mkCheck(R.string.gen_symbols, true);
            cbNoAmbig = mkCheck(R.string.gen_no_ambig, true);
            ctrl.addView(cbUpper);
            ctrl.addView(cbLower);
            ctrl.addView(cbDigits);
            ctrl.addView(cbSymbols);
            ctrl.addView(cbNoAmbig);
        }
        body.addView(ctrl, UiKit.matchWrap(0, 0));

        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        UiKit.attachRoot(this, root, theme);
        regenerate();
    }

    private CheckBox mkCheck(int resId, boolean def) {
        CheckBox cb = new CheckBox(this);
        cb.setText(resId);
        cb.setTextColor(theme.text);
        cb.setChecked(def);
        cb.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean isChecked) { regenerate(); }
        });
        return cb;
    }

    private void regenerate() {
        current = passphraseMode
                ? PasswordGenerator.generatePassphrase(words, "-")
                : PasswordGenerator.generateChars(length,
                        cbUpper == null || cbUpper.isChecked(),
                        cbLower == null || cbLower.isChecked(),
                        cbDigits == null || cbDigits.isChecked(),
                        cbSymbols == null || cbSymbols.isChecked(),
                        cbNoAmbig != null && cbNoAmbig.isChecked());
        outputTv.setText(UiKit.colorizePassword(current, theme));
        int bits = passphraseMode ? (words * 8) : PasswordGenerator.estimateEntropyBits(current);
        entropyBar.setBits(bits);
        entropyTv.setText(getString(R.string.label_entropy, bits));
    }

    @Override
    public void onBackPressed() {
        finish();
        UiKit.slideBack(this);
    }
}
