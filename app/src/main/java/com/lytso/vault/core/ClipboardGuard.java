/*
 * Copyright 2026 Lytso.
 * Copyright 2019-2026 Jeremy Jamet / Kunzisoft (clipboard & OTP notification parity).
 * GPL-3.0-or-later — Part of LytsoVault.
 * Sensitive clipboard copy (API 33+ EXTRA_IS_SENSITIVE), timed clear, allow-copy gate,
 * and optional entry/OTP notification quick-copy actions.
 */
package com.lytso.vault.core;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PersistableBundle;
import android.widget.Toast;

import com.lytso.vault.R;

public final class ClipboardGuard {
    public static final String CHANNEL_OTP = "lytsovault_otp";
    public static final String ACTION_COPY_FIELD = "com.lytso.vault.ACTION_COPY_FIELD";
    public static final String EXTRA_LABEL = "label";
    public static final String EXTRA_VALUE = "value";
    public static final String EXTRA_SENSITIVE = "sensitive";

    private static final Handler HANDLER = new Handler(Looper.getMainLooper());
    private static Runnable pendingClear;
    private static final int NOTIF_ID = 4401;

    public static final class CopyReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || !ACTION_COPY_FIELD.equals(intent.getAction())) return;
            String label = intent.getStringExtra(EXTRA_LABEL);
            String value = intent.getStringExtra(EXTRA_VALUE);
            boolean sens = intent.getBooleanExtra(EXTRA_SENSITIVE, true);
            if (value != null && !value.isEmpty()) copySensitive(context, label == null ? "Field" : label, value, sens);
        }
    }

    private ClipboardGuard() {}

    public static boolean copySensitive(Context ctx, String label, String value, boolean sensitive) {
        if (sensitive && !AppPrefs.isAllowCopyPassword(ctx)) {
            Toast.makeText(ctx, R.string.label_copy_disabled, Toast.LENGTH_SHORT).show();
            return false;
        }
        ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null) return false;
        final String safeVal = value == null ? "" : value;
        ClipData clip = ClipData.newPlainText(label, safeVal);
        if (sensitive && Build.VERSION.SDK_INT >= 33) {
            PersistableBundle extras = new PersistableBundle();
            extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
            clip.getDescription().setExtras(extras);
        }
        cm.setPrimaryClip(clip);
        if (AppPrefs.showActionMessages(ctx)) {
            Toast.makeText(ctx, ctx.getString(R.string.label_copied, label), Toast.LENGTH_SHORT).show();
        }

        if (pendingClear != null) HANDLER.removeCallbacks(pendingClear);
        final int delaySec = AppPrefs.getClipboardClearSec(ctx);
        if (sensitive && delaySec > 0) {
            final Context appCtx = ctx.getApplicationContext();
            pendingClear = new Runnable() {
                @Override
                public void run() {
                    clearClipboard(appCtx);
                }
            };
            HANDLER.postDelayed(pendingClear, delaySec * 1000L);
        }
        return true;
    }

    public static void clearClipboard(Context ctx) {
        try {
            ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null) return;
            if (Build.VERSION.SDK_INT >= 28) cm.clearPrimaryClip();
            else cm.setPrimaryClip(ClipData.newPlainText("", ""));
        } catch (Throwable ignored) {}
    }

    public static void postEntryNotification(Context ctx, String title, String user, String pass, String otp) {
        if (!AppPrefs.isClipboardOtpNotif(ctx)) return;
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel ch = new NotificationChannel(CHANNEL_OTP,
                        ctx.getString(R.string.app_name) + " OTP", NotificationManager.IMPORTANCE_LOW);
                ch.setShowBadge(false);
                nm.createNotificationChannel(ch);
            }
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(ctx, CHANNEL_OTP)
                    : new Notification.Builder(ctx);
            b.setSmallIcon(android.R.drawable.ic_lock_idle_lock)
                    .setContentTitle(title == null || title.isEmpty() ? ctx.getString(R.string.app_name) : title)
                    .setContentText(user == null || user.isEmpty() ? ctx.getString(R.string.label_tap_copy) : user)
                    .setAutoCancel(true)
                    .setVisibility(Notification.VISIBILITY_SECRET);

            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
            if (user != null && !user.isEmpty()) {
                Intent iu = new Intent(ctx, CopyReceiver.class).setAction(ACTION_COPY_FIELD)
                        .putExtra(EXTRA_LABEL, "User").putExtra(EXTRA_VALUE, user).putExtra(EXTRA_SENSITIVE, false);
                b.addAction(new Notification.Action.Builder(0, ctx.getString(R.string.label_username),
                        PendingIntent.getBroadcast(ctx, 1, iu, flags)).build());
            }
            if (pass != null && !pass.isEmpty() && AppPrefs.isAllowCopyPassword(ctx)) {
                Intent ip = new Intent(ctx, CopyReceiver.class).setAction(ACTION_COPY_FIELD)
                        .putExtra(EXTRA_LABEL, "Pass").putExtra(EXTRA_VALUE, pass).putExtra(EXTRA_SENSITIVE, true);
                b.addAction(new Notification.Action.Builder(0, ctx.getString(R.string.label_password),
                        PendingIntent.getBroadcast(ctx, 2, ip, flags)).build());
            }
            if (otp != null && !otp.isEmpty()) {
                Intent io = new Intent(ctx, CopyReceiver.class).setAction(ACTION_COPY_FIELD)
                        .putExtra(EXTRA_LABEL, "OTP").putExtra(EXTRA_VALUE, otp).putExtra(EXTRA_SENSITIVE, true);
                b.addAction(new Notification.Action.Builder(0, "OTP",
                        PendingIntent.getBroadcast(ctx, 3, io, flags)).build());
            }
            nm.notify(NOTIF_ID, b.build());
        } catch (Throwable ignored) {}
    }

    public static void cancelNotifications(Context ctx) {
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(NOTIF_ID);
        } catch (Throwable ignored) {}
    }
}
