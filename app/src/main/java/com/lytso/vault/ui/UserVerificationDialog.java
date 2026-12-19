/*
 * Copyright 2026 Lytso.
 * Copyright 2026 Jeremy Jamet / Kunzisoft (CheckDeviceCredential / CheckDatabaseCredential parity).
 * GPL-3.0-or-later — Part of LytsoVault.
 * Unified user verification gate: asks fingerprint/PIN/Pattern first, falling back to
 * configurable partial master password (first N / last N chars, minimum 4) or full password.
 */
package com.lytso.vault.ui;

import android.app.Activity;
import android.content.DialogInterface;
import android.text.InputFilter;
import android.text.InputType;
import android.view.KeyEvent;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.lytso.vault.R;
import com.lytso.vault.core.AppPrefs;
import com.lytso.vault.core.BiometricHelper;
import com.lytso.vault.core.VaultSession;
import com.lytso.vault.crypto.Bytes;

public final class UserVerificationDialog {
    public interface Callback {
        void onVerified();
    }

    private UserVerificationDialog() {}

    public static void ensureVerified(final Activity activity, final VaultTheme theme,
                                      final String reason, final Callback onOk) {
        if (!UiKit.isAlive(activity)) return;
        if (!VaultSession.needsUserVerification(activity)) {
            onOk.onVerified();
            return;
        }
        BiometricHelper.verifyUser(activity, reason, new BiometricHelper.VerifyCallback() {
            @Override public void onVerified() {
                if (UiKit.isAlive(activity)) onOk.onVerified();
            }
            @Override public void onFallbackPassword() {
                if (UiKit.isAlive(activity)) promptDatabasePassword(activity, theme, reason, onOk);
            }
            @Override public void onError(String message) {
                if (UiKit.isAlive(activity) && message != null
                        && !message.equalsIgnoreCase("Canceled")
                        && !message.toLowerCase().contains("cancel")) {
                    Toast.makeText(activity, message, Toast.LENGTH_SHORT).show();
                }
            }
        });
    }

    public static void promptDatabasePassword(final Activity activity, final VaultTheme theme,
                                              String reason, final Callback onOk) {
        if (!UiKit.isAlive(activity)) return;
        if (!VaultSession.hasPassword()) {
            // Keyfile-only database: confirm directly without blocking on an empty password.
            VaultSession.markUserVerified();
            onOk.onVerified();
            return;
        }
        final int mode = AppPrefs.getUvPasswordMode(activity);
        final int count = AppPrefs.getUvPasswordChars(activity);
        final boolean isPartial = (mode == AppPrefs.UV_PW_FIRST || mode == AppPrefs.UV_PW_LAST);

        String hint;
        String helper;
        if (mode == AppPrefs.UV_PW_FIRST) {
            hint = activity.getString(R.string.hint_uv_first_n, count);
            helper = activity.getString(R.string.label_uv_first_n, count);
        } else if (mode == AppPrefs.UV_PW_LAST) {
            hint = activity.getString(R.string.hint_uv_last_n, count);
            helper = activity.getString(R.string.label_uv_last_n, count);
        } else {
            hint = activity.getString(R.string.hint_password);
            helper = activity.getString(R.string.label_uv_full_pw);
        }

        final EditText et = UiKit.input(activity, theme, hint, true);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        et.setImeOptions(EditorInfo.IME_ACTION_DONE);
        if (isPartial) {
            et.setFilters(new InputFilter[]{ new InputFilter.LengthFilter(count) });
        }

        LinearLayout wrap = UiKit.vbox(activity);
        int p = UiKit.dp(activity, 20);
        wrap.setPadding(p, UiKit.dp(activity, 12), p, UiKit.dp(activity, 4));
        if (reason != null && !reason.isEmpty()) {
            wrap.addView(UiKit.text(activity, reason, 13f, theme.textDim, false),
                    UiKit.matchWrap(0, UiKit.dp(activity, 6)));
        }
        wrap.addView(UiKit.text(activity, helper, 12f, theme.accent, true),
                UiKit.matchWrap(0, UiKit.dp(activity, 10)));
        wrap.addView(et);

        final ThemedDialog[] holder = new ThemedDialog[1];
        final Runnable validate = new Runnable() {
            @Override public void run() {
                int len = et.length();
                char[] entered = new char[len];
                et.getText().getChars(0, len, entered, 0);
                et.getText().clear();

                boolean ok;
                if (isPartial) {
                    ok = VaultSession.matchesPartialPassword(entered, mode == AppPrefs.UV_PW_LAST, count);
                    Bytes.wipe(entered);
                } else {
                    String tmp = new String(entered);
                    Bytes.wipe(entered);
                    byte[] pw = Bytes.utf8(tmp);
                    ok = VaultSession.matchesCurrentCredentials(pw, VaultSession.keyfileCopy());
                    Bytes.wipe(pw);
                }
                if (holder[0] != null) holder[0].dismiss();
                if (ok) {
                    VaultSession.markUserVerified();
                    if (UiKit.isAlive(activity)) onOk.onVerified();
                } else if (UiKit.isAlive(activity)) {
                    Toast.makeText(activity,
                            isPartial ? R.string.label_uv_wrong_partial : R.string.label_uv_wrong_password,
                            Toast.LENGTH_SHORT).show();
                }
            }
        };

        et.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_ACTION_GO
                        || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                        && event.getAction() == KeyEvent.ACTION_DOWN)) {
                    validate.run();
                    return true;
                }
                return false;
            }
        });

        ThemedDialog dlg = UiKit.dialog(activity, theme)
                .setTitle(R.string.label_uv_title)
                .setView(wrap)
                .setPositiveButton(R.string.btn_unlock, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        validate.run();
                    }
                })
                .setNegativeButton(R.string.btn_cancel, null)
                .create();
        holder[0] = dlg;
        UiKit.safeShow(activity, dlg);
    }
}
