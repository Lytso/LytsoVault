/*
 * Copyright 2026 Lytso.
 * Copyright 2019-2022 Jeremy Jamet / Kunzisoft (PasswordGenerator & PassphraseGenerator parity).
 * GPL-3.0-or-later — Part of LytsoVault.
 * Full password & passphrase generator matching every KeePassDX option.
 */
package com.lytso.vault.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;

import com.lytso.vault.R;
import com.lytso.vault.core.AppPrefs;
import com.lytso.vault.core.ClipboardGuard;
import com.lytso.vault.crypto.PasswordGenerator;

public final class GeneratorActivity extends Activity {
    public static final String EXTRA_PICK_MODE = "pick_mode";
    public static final String EXTRA_RESULT = "result";

    private VaultTheme theme;
    private boolean pickMode;
    private boolean phraseTab = false;
    private String currentOutput = "";

    private TextView tvOut, tvEntropy;
    private EntropyBarView entropyBar;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(UiKit.wrapLocale(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        pickMode = getIntent().getBooleanExtra(EXTRA_PICK_MODE, false);
        buildUi();
    }

    private void buildUi() {
        theme = VaultTheme.apply(this);
        LinearLayout root = UiKit.vbox(this);
        root.addView(UiKit.topBar(this, theme, getString(R.string.title_generator), true, null));
        root.addView(UiKit.divider(this, theme));

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = UiKit.vbox(this);
        body.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 12), UiKit.dp(this, 16), UiKit.dp(this, 24));

        // Tab switcher: Password | Passphrase
        LinearLayout tabs = UiKit.hbox(this);
        final Button bPw = phraseTab ? UiKit.secondaryBtn(this, theme, getString(R.string.tab_password))
                : UiKit.primaryBtn(this, theme, getString(R.string.tab_password));
        final Button bPh = phraseTab ? UiKit.primaryBtn(this, theme, getString(R.string.tab_passphrase))
                : UiKit.secondaryBtn(this, theme, getString(R.string.tab_passphrase));
        LinearLayout.LayoutParams t1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        t1.rightMargin = UiKit.dp(this, 10);
        bPw.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { if (phraseTab && UiKit.allowNav()) { phraseTab = false; buildUi(); } }
        });
        bPh.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { if (!phraseTab && UiKit.allowNav()) { phraseTab = true; buildUi(); } }
        });
        tabs.addView(bPw, t1);
        tabs.addView(bPh, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        body.addView(tabs, UiKit.matchWrap(0, UiKit.dp(this, 14)));

        // Output card
        LinearLayout outCard = UiKit.card(this, theme, false);
        tvOut = UiKit.mono(this, "", 17, theme.text, true);
        tvOut.setTextIsSelectable(true);
        outCard.addView(tvOut, UiKit.matchWrap(0, UiKit.dp(this, 10)));
        entropyBar = new EntropyBarView(this, theme);
        outCard.addView(entropyBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 6)));
        tvEntropy = UiKit.mono(this, "", 10.5f, theme.textDim, false);
        outCard.addView(tvEntropy, UiKit.matchWrap(UiKit.dp(this, 4), UiKit.dp(this, 10)));

        final LinearLayout actions = UiKit.hbox(this);
        Button btnRegen = UiKit.secondaryBtn(this, theme, getString(R.string.btn_regenerate));
        LinearLayout.LayoutParams r1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        r1.rightMargin = UiKit.dp(this, 10);
        Button btnAct = UiKit.primaryBtn(this, theme, getString(pickMode ? R.string.btn_use : R.string.btn_copy));
        btnAct.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (pickMode) {
                    setResult(RESULT_OK, new Intent().putExtra(EXTRA_RESULT, currentOutput));
                    finish();
                    UiKit.slideBack(GeneratorActivity.this);
                } else {
                    ClipboardGuard.copySensitive(GeneratorActivity.this, getString(R.string.label_password), currentOutput, true);
                }
            }
        });
        actions.addView(btnRegen, r1);
        actions.addView(btnAct, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        outCard.addView(actions);
        body.addView(outCard, UiKit.matchWrap(0, UiKit.dp(this, 12)));

        if (!phraseTab) {
            final PasswordGenerator.Options opts = AppPrefs.getPasswordGenOptions(this);
            final Runnable regen = new Runnable() {
                @Override public void run() {
                    try {
                        currentOutput = PasswordGenerator.generate(opts);
                        tvOut.setText(UiKit.colorizePassword(GeneratorActivity.this, currentOutput, theme));
                        int bits = PasswordGenerator.estimateEntropyBits(currentOutput);
                        entropyBar.setBits(bits);
                        tvEntropy.setText(getString(R.string.label_entropy, bits) + " • " + currentOutput.length() + " chars");
                        AppPrefs.setPasswordGenOptions(GeneratorActivity.this, opts);
                    } catch (Throwable e) {
                        currentOutput = "";
                        tvOut.setText(String.valueOf(e.getMessage()));
                    }
                }
            };
            btnRegen.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { regen.run(); }
            });

            LinearLayout ctrl = UiKit.card(this, theme, false);
            final TextView tvLen = UiKit.mono(this, getString(R.string.gen_length, opts.length), 12, theme.accent, true);
            ctrl.addView(tvLen);
            SeekBar sb = new SeekBar(this);
            sb.setMax(60);
            sb.setProgress(Math.max(0, Math.min(60, opts.length - 4)));
            sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar s, int p, boolean user) {
                    opts.length = 4 + p;
                    tvLen.setText(getString(R.string.gen_length, opts.length));
                    if (user) regen.run();
                }
                @Override public void onStartTrackingTouch(SeekBar s) {}
                @Override public void onStopTrackingTouch(SeekBar s) {}
            });
            ctrl.addView(sb, UiKit.matchWrap(UiKit.dp(this, 4), UiKit.dp(this, 10)));

            ctrl.addView(optBox(R.string.gen_upper, opts.upper, v -> { opts.upper = v; regen.run(); }));
            ctrl.addView(optBox(R.string.gen_lower, opts.lower, v -> { opts.lower = v; regen.run(); }));
            ctrl.addView(optBox(R.string.gen_digits, opts.digits, v -> { opts.digits = v; regen.run(); }));
            ctrl.addView(optBox(R.string.gen_minus, opts.minus, v -> { opts.minus = v; regen.run(); }));
            ctrl.addView(optBox(R.string.gen_underline, opts.underline, v -> { opts.underline = v; regen.run(); }));
            ctrl.addView(optBox(R.string.gen_space, opts.space, v -> { opts.space = v; regen.run(); }));
            ctrl.addView(optBox(R.string.gen_specials, opts.specials, v -> { opts.specials = v; regen.run(); }));
            ctrl.addView(optBox(R.string.gen_brackets, opts.brackets, v -> { opts.brackets = v; regen.run(); }));
            ctrl.addView(optBox(R.string.gen_extended, opts.extended, v -> { opts.extended = v; regen.run(); }));
            ctrl.addView(optBox(R.string.gen_at_least_one, opts.atLeastOneFromEach, v -> { opts.atLeastOneFromEach = v; regen.run(); }));
            ctrl.addView(optBox(R.string.gen_exclude_ambiguous, opts.excludeAmbiguous, v -> { opts.excludeAmbiguous = v; regen.run(); }));

            ctrl.addView(UiKit.mono(this, getString(R.string.gen_consider), 11f, theme.textDim, true),
                    UiKit.matchWrap(UiKit.dp(this, 12), UiKit.dp(this, 4)));
            final EditText etConsider = UiKit.input(this, theme, "", true);
            etConsider.setText(opts.considerChars);
            etConsider.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int st, int c, int a) {}
                @Override public void onTextChanged(CharSequence s, int st, int b, int c) {
                    opts.considerChars = s.toString();
                    regen.run();
                }
                @Override public void afterTextChanged(Editable s) {}
            });
            ctrl.addView(etConsider, UiKit.matchWrap(0, UiKit.dp(this, 10)));

            ctrl.addView(UiKit.mono(this, getString(R.string.gen_ignore), 11f, theme.textDim, true),
                    UiKit.matchWrap(0, UiKit.dp(this, 4)));
            final EditText etIgnore = UiKit.input(this, theme, "", true);
            etIgnore.setText(opts.ignoreChars);
            etIgnore.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int st, int c, int a) {}
                @Override public void onTextChanged(CharSequence s, int st, int b, int c) {
                    opts.ignoreChars = s.toString();
                    regen.run();
                }
                @Override public void afterTextChanged(Editable s) {}
            });
            ctrl.addView(etIgnore);
            body.addView(ctrl);
            regen.run();
        } else {
            final int[] words = { AppPrefs.getPhraseWords(this) };
            final String[] sep = { AppPrefs.getPhraseSep(this) };
            final int[] wCase = { AppPrefs.getPhraseCase(this) };
            final String[] dict = PasswordGenerator.loadWords(this);

            final Runnable regen = new Runnable() {
                @Override public void run() {
                    currentOutput = PasswordGenerator.generatePassphrase(dict, words[0], sep[0], wCase[0]);
                    tvOut.setText(currentOutput);
                    int bits = PasswordGenerator.estimatePassphraseBits(words[0], dict.length);
                    entropyBar.setBits(bits);
                    tvEntropy.setText(getString(R.string.label_entropy, bits) + " • " + dict.length + " words");
                    AppPrefs.setPhraseOptions(GeneratorActivity.this, words[0], sep[0], wCase[0]);
                }
            };
            btnRegen.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { regen.run(); }
            });

            LinearLayout ctrl = UiKit.card(this, theme, false);
            final TextView tvCount = UiKit.mono(this, getString(R.string.gen_word_count, words[0]), 12, theme.accent, true);
            ctrl.addView(tvCount);
            SeekBar sb = new SeekBar(this);
            sb.setMax(14);
            sb.setProgress(Math.max(0, Math.min(14, words[0] - 2)));
            sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar s, int p, boolean user) {
                    words[0] = 2 + p;
                    tvCount.setText(getString(R.string.gen_word_count, words[0]));
                    if (user) regen.run();
                }
                @Override public void onStartTrackingTouch(SeekBar s) {}
                @Override public void onStopTrackingTouch(SeekBar s) {}
            });
            ctrl.addView(sb, UiKit.matchWrap(UiKit.dp(this, 4), UiKit.dp(this, 10)));

            ctrl.addView(UiKit.mono(this, getString(R.string.gen_separator), 10, theme.textDim, true));
            EditText etSep = UiKit.input(this, theme, "-", true);
            etSep.setText(sep[0]);
            etSep.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int st, int c, int a) {}
                @Override public void onTextChanged(CharSequence s, int st, int b, int c) {
                    sep[0] = s.toString();
                    regen.run();
                }
                @Override public void afterTextChanged(Editable s) {}
            });
            ctrl.addView(etSep, UiKit.matchWrap(UiKit.dp(this, 2), UiKit.dp(this, 10)));

            ctrl.addView(UiKit.mono(this, getString(R.string.gen_word_case), 10, theme.textDim, true));
            Spinner spCase = new Spinner(this);
            ArrayAdapter<String> ad = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item,
                    new String[]{"lowercase", "UPPERCASE", "Title Case"});
            ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            spCase.setAdapter(ad);
            spCase.setSelection(wCase[0]);
            spCase.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                    if (wCase[0] != pos) { wCase[0] = pos; regen.run(); }
                }
                @Override public void onNothingSelected(AdapterView<?> parent) {}
            });
            ctrl.addView(spCase);
            body.addView(ctrl);
            regen.run();
        }

        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        UiKit.attachRoot(this, root, theme);
    }

    private interface Cb { void onToggle(boolean checked); }

    private CheckBox optBox(int resId, boolean checked, final Cb cb) {
        CheckBox c = new CheckBox(this);
        c.setText(resId);
        c.setTextColor(theme.text);
        c.setMinHeight(UiKit.dp(this, 44));
        c.setPadding(UiKit.dp(this, 6), UiKit.dp(this, 4), 0, UiKit.dp(this, 4));
        c.setChecked(checked);
        c.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean isChecked) { cb.onToggle(isChecked); }
        });
        return c;
    }

    @Override
    public void onBackPressed() {
        finish();
        UiKit.slideBack(this);
    }
}
