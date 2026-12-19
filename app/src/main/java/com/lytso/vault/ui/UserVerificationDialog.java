/*
 * Copyright 2026 Lytso.
 * Copyright 2026 Jeremy Jamet / Kunzisoft (CheckDeviceCredential / CheckDatabaseCredential parity).
 * GPL-3.0-or-later — Part of LytsoVault.
 * Unified user verification gate: asks fingerprint/PIN/Pattern first, falling back to DB master password.
 */
package com.lytso.vault.ui;

import android.app.Activity;
import android.content.DialogInterface;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import com.lytso.vault.R;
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
        final EditText et = UiKit.input(activity, theme, activity.getString(R.string.hint_password), true);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        LinearLayout wrap = UiKit.vbox(activity);
        int p = UiKit.dp(activity, 20);
        wrap.setPadding(p, UiKit.dp(activity, 12), p, UiKit.dp(activity, 4));
        if (reason != null && !reason.isEmpty()) {
            wrap.addView(UiKit.text(activity, reason, 13f, theme.textDim, false),
                    UiKit.matchWrap(0, UiKit.dp(activity, 10)));
        }
        wrap.addView(et);
        UiKit.safeShow(activity, UiKit.dialog(activity, theme)
                .setTitle(R.string.label_uv_title)
                .setView(wrap)
                .setPositiveButton(R.string.btn_unlock, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        byte[] pw = Bytes.utf8(et.getText().toString());
                        boolean ok = VaultSession.matchesCurrentCredentials(pw, VaultSession.keyfileCopy());
                        Bytes.wipe(pw);
                        if (ok) {
                            VaultSession.markUserVerified();
                            if (UiKit.isAlive(activity)) onOk.onVerified();
                        } else if (UiKit.isAlive(activity)) {
                            Toast.makeText(activity, R.string.label_uv_wrong_password, Toast.LENGTH_SHORT).show();
                        }
                    }
                })
                .setNegativeButton(R.string.btn_cancel, null));
    }
}
