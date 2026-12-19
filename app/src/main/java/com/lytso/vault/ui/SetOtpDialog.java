/*
 * Copyright 2026 Lytso.
 * Copyright 2019-2026 Jeremy Jamet / Kunzisoft (SetOTPDialogFragment parity).
 * GPL-3.0-or-later — Part of LytsoVault.
 * Guided OTP setup dialog: TOTP/HOTP, RFC6238/Steam/RFC4226, Base32/Hex/Base64/UTF-8,
 * otpauth:// paste auto-parse, SHA1/256/512, digits, period/counter, live preview + ring.
 */
package com.lytso.vault.ui;

import android.app.Activity;
import android.content.DialogInterface;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.lytso.vault.R;
import com.lytso.vault.crypto.Bytes;
import com.lytso.vault.crypto.Totp;

import java.nio.charset.StandardCharsets;

public final class SetOtpDialog {
    public interface Callback {
        void onOtpConfigured(Totp totp, boolean useOfficialFields);
        void onOtpCleared();
    }

    private SetOtpDialog() {}

    public static void show(final Activity activity, final VaultTheme theme,
                            final Totp existing, final String entryTitle, final String entryUser,
                            final Callback cb) {
        if (!UiKit.isAlive(activity) || !UiKit.allowDialog()) return;
        ScrollView scroll = new ScrollView(activity);
        LinearLayout body = UiKit.vbox(activity);
        int p = UiKit.dp(activity, 20);
        body.setPadding(p, UiKit.dp(activity, 12), p, p);

        // Live preview card
        LinearLayout prevCard = UiKit.card(activity, theme, false);
        LinearLayout prevRow = UiKit.hbox(activity);
        final TextView tvPreview = UiKit.mono(activity, "--- ---", 22, theme.accent, true);
        prevRow.addView(tvPreview, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final TotpRingView ring = new TotpRingView(activity, theme);
        prevRow.addView(ring, new LinearLayout.LayoutParams(UiKit.dp(activity, 36), UiKit.dp(activity, 36)));
        prevCard.addView(prevRow);
        body.addView(prevCard, UiKit.matchWrap(0, UiKit.dp(activity, 10)));

        // Type & TokenType selectors (100% theme-native, zero OS Spinner bugs!)
        body.addView(UiKit.mono(activity, activity.getString(R.string.otp_type), 10.5f, theme.textDim, true));
        final UiKit.SelectorField spType = UiKit.selectorField(activity, theme,
                new String[]{"TOTP (Time)", "HOTP (Counter)"}, 0, null);
        body.addView(spType, UiKit.matchWrap(UiKit.dp(activity, 4), UiKit.dp(activity, 10)));

        body.addView(UiKit.mono(activity, activity.getString(R.string.otp_token_type), 10.5f, theme.textDim, true));
        final UiKit.SelectorField spToken = UiKit.selectorField(activity, theme,
                new String[]{"RFC 6238 (Standard)", "Steam Guard (5 chars)", "RFC 4226 (HOTP)"}, 0, null);
        body.addView(spToken, UiKit.matchWrap(UiKit.dp(activity, 4), UiKit.dp(activity, 10)));

        body.addView(UiKit.mono(activity, activity.getString(R.string.otp_secret_encoding), 10.5f, theme.textDim, true));
        final UiKit.SelectorField spEnc = UiKit.selectorField(activity, theme,
                new String[]{"Base32 / otpauth://", "Hex", "Base64", "UTF-8"}, 0, null);
        body.addView(spEnc, UiKit.matchWrap(UiKit.dp(activity, 4), UiKit.dp(activity, 10)));

        body.addView(UiKit.mono(activity, activity.getString(R.string.otp_secret), 10.5f, theme.textDim, true));
        final EditText etSecret = UiKit.input(activity, theme, "JBSWY3DPEHPK3PXP / otpauth://...", true);
        body.addView(etSecret, UiKit.matchWrap(UiKit.dp(activity, 4), UiKit.dp(activity, 10)));

        body.addView(UiKit.mono(activity, activity.getString(R.string.otp_algorithm), 10.5f, theme.textDim, true));
        final UiKit.SelectorField spAlgo = UiKit.selectorField(activity, theme,
                new String[]{"SHA1", "SHA256", "SHA512"}, 0, null);
        body.addView(spAlgo, UiKit.matchWrap(UiKit.dp(activity, 4), UiKit.dp(activity, 10)));

        LinearLayout numRow = UiKit.hbox(activity);
        LinearLayout dCol = UiKit.vbox(activity);
        dCol.addView(UiKit.mono(activity, activity.getString(R.string.otp_digits), 10.5f, theme.textDim, true));
        final EditText etDigits = UiKit.input(activity, theme, "6", true);
        etDigits.setInputType(InputType.TYPE_CLASS_NUMBER);
        dCol.addView(etDigits, UiKit.matchWrap(UiKit.dp(activity, 4), 0));
        numRow.addView(dCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        numRow.addView(new View(activity), new LinearLayout.LayoutParams(UiKit.dp(activity, 10), 1));
        LinearLayout pCol = UiKit.vbox(activity);
        final TextView tvPeriodLbl = UiKit.mono(activity, activity.getString(R.string.otp_period), 10.5f, theme.textDim, true);
        pCol.addView(tvPeriodLbl);
        final EditText etPeriod = UiKit.input(activity, theme, "30", true);
        etPeriod.setInputType(InputType.TYPE_CLASS_NUMBER);
        pCol.addView(etPeriod, UiKit.matchWrap(UiKit.dp(activity, 4), 0));
        numRow.addView(pCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        body.addView(numRow, UiKit.matchWrap(0, UiKit.dp(activity, 8)));

        final CheckBox cbOfficial = UiKit.checkBox(activity, theme, R.string.otp_official_fields, false);
        body.addView(cbOfficial, UiKit.matchWrap(UiKit.dp(activity, 6), 0));

        // Prefill existing
        if (existing != null) {
            spType.setSelection(existing.type == Totp.Type.HOTP ? 1 : 0, false);
            spToken.setSelection(existing.tokenType == Totp.TokenType.STEAM ? 1
                    : (existing.tokenType == Totp.TokenType.RFC4226 ? 2 : 0), false);
            etSecret.setText(existing.secretBase32);
            spAlgo.setSelection(existing.hashAlgo == Totp.HashAlgo.SHA512 ? 2
                    : (existing.hashAlgo == Totp.HashAlgo.SHA256 ? 1 : 0), false);
            etDigits.setText(String.valueOf(existing.digits));
            etPeriod.setText(String.valueOf(existing.type == Totp.Type.HOTP ? existing.counter : existing.period));
            tvPeriodLbl.setText(activity.getString(existing.type == Totp.Type.HOTP ? R.string.otp_counter : R.string.otp_period));
        } else {
            etDigits.setText("6");
            etPeriod.setText("30");
        }

        final Handler handler = new Handler(Looper.getMainLooper());
        final boolean[] autoUpdating = {false};

        final Runnable updatePreview = new Runnable() {
            @Override public void run() {
                Totp t = buildFromInputs(spType, spToken, spEnc, etSecret, spAlgo, etDigits, etPeriod, entryTitle, entryUser);
                if (t == null) {
                    tvPreview.setText("--- ---");
                    ring.update(0, 30);
                } else {
                    long sec = System.currentTimeMillis() / 1000L;
                    tvPreview.setText(t.formatCode(t.safeGenerate(sec)));
                    ring.update(t.secondsRemaining(sec), t.period);
                }
            }
        };

        final Runnable tick = new Runnable() {
            @Override public void run() {
                updatePreview.run();
                handler.postDelayed(this, 1000L);
            }
        };

        TextWatcher watcher = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (autoUpdating[0]) return;
                String raw = etSecret.getText().toString().trim();
                if (raw.toLowerCase().startsWith("otpauth://")) {
                    Totp parsed = Totp.parse(raw);
                    if (parsed != null) {
                        autoUpdating[0] = true;
                        spType.setSelection(parsed.type == Totp.Type.HOTP ? 1 : 0, false);
                        spToken.setSelection(parsed.tokenType == Totp.TokenType.STEAM ? 1
                                : (parsed.tokenType == Totp.TokenType.RFC4226 ? 2 : 0), false);
                        spEnc.setSelection(0, false);
                        etSecret.setText(parsed.secretBase32);
                        spAlgo.setSelection(parsed.hashAlgo == Totp.HashAlgo.SHA512 ? 2
                                : (parsed.hashAlgo == Totp.HashAlgo.SHA256 ? 1 : 0), false);
                        etDigits.setText(String.valueOf(parsed.digits));
                        etPeriod.setText(String.valueOf(parsed.type == Totp.Type.HOTP ? parsed.counter : parsed.period));
                        tvPeriodLbl.setText(activity.getString(parsed.type == Totp.Type.HOTP ? R.string.otp_counter : R.string.otp_period));
                        autoUpdating[0] = false;
                    }
                }
                updatePreview.run();
            }
            @Override public void afterTextChanged(Editable s) {}
        };
        etSecret.addTextChangedListener(watcher);
        etDigits.addTextChangedListener(watcher);
        etPeriod.addTextChangedListener(watcher);

        spType.setOnChoiceListener(pos -> {
            boolean hotp = pos == 1;
            tvPeriodLbl.setText(activity.getString(hotp ? R.string.otp_counter : R.string.otp_period));
            if (hotp && spToken.getSelectedIndex() != 2) spToken.setSelection(2, false);
            if (!hotp && spToken.getSelectedIndex() == 2) spToken.setSelection(0, false);
            updatePreview.run();
        });
        spToken.setOnChoiceListener(pos -> {
            if (!autoUpdating[0]) {
                if (pos == 1) { etDigits.setText("5"); etPeriod.setText("30"); spType.setSelection(0, false); tvPeriodLbl.setText(activity.getString(R.string.otp_period)); }
                else if (pos == 2) { spType.setSelection(1, false); etPeriod.setText("1"); tvPeriodLbl.setText(activity.getString(R.string.otp_counter)); }
                else { spType.setSelection(0, false); tvPeriodLbl.setText(activity.getString(R.string.otp_period)); if ("5".equals(etDigits.getText().toString())) etDigits.setText("6"); }
            }
            updatePreview.run();
        });
        spEnc.setOnChoiceListener(pos -> updatePreview.run());
        spAlgo.setOnChoiceListener(pos -> updatePreview.run());

        scroll.addView(body);
        final ThemedDialog dlg = UiKit.dialog(activity, theme)
                .setTitle(R.string.title_set_otp)
                .setView(scroll)
                .setPositiveButton(R.string.btn_save, null)
                .setNeutralButton(R.string.btn_clear, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { cb.onOtpCleared(); }
                })
                .setNegativeButton(R.string.btn_cancel, null)
                .create();
        dlg.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override public void onDismiss(DialogInterface d) { handler.removeCallbacks(tick); }
        });
        if (!UiKit.safeShow(activity, dlg)) return;
        android.widget.Button pos = dlg.getButton(DialogInterface.BUTTON_POSITIVE);
        if (pos != null) pos.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Totp built = buildFromInputs(spType, spToken, spEnc, etSecret, spAlgo, etDigits, etPeriod, entryTitle, entryUser);
                if (built == null) {
                    Toast.makeText(activity, R.string.otp_invalid_secret, Toast.LENGTH_SHORT).show();
                    return;
                }
                dlg.dismiss();
                cb.onOtpConfigured(built, cbOfficial.isChecked());
            }
        });
        handler.postDelayed(tick, 500L);
    }

    private static Totp buildFromInputs(UiKit.SelectorField spType, UiKit.SelectorField spToken, UiKit.SelectorField spEnc,
                                        EditText etSecret, UiKit.SelectorField spAlgo,
                                        EditText etDigits, EditText etPeriod,
                                        String issuer, String name) {
        String raw = etSecret.getText().toString().trim();
        if (raw.isEmpty()) return null;
        if (raw.toLowerCase().startsWith("otpauth://")) {
            return Totp.parse(raw);
        }
        int enc = spEnc.getSelectedIndex();
        byte[] key;
        if (enc == 1) key = Totp.safeDecodeHex(raw);
        else if (enc == 2) {
            try { key = Bytes.fromBase64(raw); } catch (Throwable e) { return null; }
        } else if (enc == 3) key = raw.getBytes(StandardCharsets.UTF_8);
        else key = Totp.safeDecodeBase32(raw);
        if (key == null || key.length == 0) return null;

        Totp.Type type = spType.getSelectedIndex() == 1 ? Totp.Type.HOTP : Totp.Type.TOTP;
        int tp = spToken.getSelectedIndex();
        Totp.TokenType tt = tp == 1 ? Totp.TokenType.STEAM : (tp == 2 ? Totp.TokenType.RFC4226 : Totp.TokenType.RFC6238);
        int ap = spAlgo.getSelectedIndex();
        Totp.HashAlgo algo = ap == 2 ? Totp.HashAlgo.SHA512 : (ap == 1 ? Totp.HashAlgo.SHA256 : Totp.HashAlgo.SHA1);
        int digits = tt == Totp.TokenType.STEAM ? Totp.STEAM_DIGITS : Totp.DEFAULT_DIGITS;
        try { digits = Integer.parseInt(etDigits.getText().toString().trim()); } catch (Throwable ignored) {}
        long pv = type == Totp.Type.HOTP ? Totp.DEFAULT_COUNTER : Totp.DEFAULT_PERIOD;
        try { pv = Long.parseLong(etPeriod.getText().toString().trim()); } catch (Throwable ignored) {}
        int period = type == Totp.Type.TOTP ? (int) pv : Totp.DEFAULT_PERIOD;
        long counter = type == Totp.Type.HOTP ? pv : Totp.DEFAULT_COUNTER;
        return new Totp(type, tt, key, algo, digits, period, counter, issuer, name);
    }
}
