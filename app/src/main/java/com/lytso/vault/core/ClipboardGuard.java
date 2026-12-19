/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 */
package com.lytso.vault.core;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PersistableBundle;
import android.widget.Toast;

import com.lytso.vault.R;

public final class ClipboardGuard {
    private static final Handler HANDLER = new Handler(Looper.getMainLooper());
    private static Runnable pendingClear;
    private static String lastCopied;

    private ClipboardGuard() {}

    public static void copySensitive(final Context ctx, String label, String value, boolean sensitive) {
        final Context app = ctx.getApplicationContext();
        final ClipboardManager cm = (ClipboardManager) app.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null) return;
        ClipData clip = ClipData.newPlainText(label, value == null ? "" : value);
        if (sensitive && Build.VERSION.SDK_INT >= 33) {
            PersistableBundle extras = new PersistableBundle();
            extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
            clip.getDescription().setExtras(extras);
        }
        cm.setPrimaryClip(clip);

        int delaySec = AppPrefs.getClipboardClearSec(app);
        if (sensitive && delaySec > 0) {
            lastCopied = value;
            if (pendingClear != null) HANDLER.removeCallbacks(pendingClear);
            pendingClear = new Runnable() {
                @Override
                public void run() {
                    try {
                        ClipData cur = cm.getPrimaryClip();
                        if (cur != null && cur.getItemCount() > 0) {
                            CharSequence t = cur.getItemAt(0).getText();
                            if (t != null && t.toString().equals(lastCopied)) {
                                if (Build.VERSION.SDK_INT >= 28) cm.clearPrimaryClip();
                                else cm.setPrimaryClip(ClipData.newPlainText("", ""));
                                Toast.makeText(app, R.string.label_clipboard_cleared, Toast.LENGTH_SHORT).show();
                            }
                        }
                    } catch (Exception ignored) {}
                    lastCopied = null;
                }
            };
            HANDLER.postDelayed(pendingClear, delaySec * 1000L);
            Toast.makeText(app, app.getString(R.string.label_copied, label, delaySec), Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(app, label + " ✓", Toast.LENGTH_SHORT).show();
        }
    }
}
