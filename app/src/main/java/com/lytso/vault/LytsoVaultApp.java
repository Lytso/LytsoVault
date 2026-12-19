/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 */
package com.lytso.vault;

import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;

import com.lytso.vault.core.AppPrefs;
import com.lytso.vault.core.ClipboardGuard;
import com.lytso.vault.core.CrashHandler;
import com.lytso.vault.core.VaultSession;

public final class LytsoVaultApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        CrashHandler.install(this);
        if (CrashHandler.isCrashProcess(this)) return;

        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        BroadcastReceiver screenOff = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (AppPrefs.isLockOnScreenOff(context)) {
                    VaultSession.lock();
                    ClipboardGuard.cancelNotifications(context);
                }
            }
        };
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(screenOff, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(screenOff, filter);
        }
    }
}
