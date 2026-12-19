/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 */
package com.lytso.vault.core;

import android.content.Context;
import android.content.SharedPreferences;

public final class AppPrefs {
    private static final String PREFS = "lytsovault_prefs";
    public static final int BRIGHT_SYSTEM = 0;
    public static final int BRIGHT_DARK = 1;
    public static final int BRIGHT_LIGHT = 2;

    private AppPrefs() {}

    private static SharedPreferences p(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static int getThemeIndex(Context ctx) { return p(ctx).getInt("theme_idx", 0); }
    public static void setThemeIndex(Context ctx, int idx) { p(ctx).edit().putInt("theme_idx", idx).apply(); }

    public static int getBrightness(Context ctx) { return p(ctx).getInt("brightness", BRIGHT_SYSTEM); }
    public static void setBrightness(Context ctx, int b) { p(ctx).edit().putInt("brightness", b).apply(); }

    public static boolean isAutoSave(Context ctx) { return p(ctx).getBoolean("auto_save", true); }
    public static void setAutoSave(Context ctx, boolean v) { p(ctx).edit().putBoolean("auto_save", v).apply(); }

    public static int getLockTimeoutSec(Context ctx) { return p(ctx).getInt("lock_timeout_sec", 300); }
    public static void setLockTimeoutSec(Context ctx, int sec) { p(ctx).edit().putInt("lock_timeout_sec", sec).apply(); }

    public static int getClipboardClearSec(Context ctx) { return p(ctx).getInt("clip_clear_sec", 30); }
    public static void setClipboardClearSec(Context ctx, int sec) { p(ctx).edit().putInt("clip_clear_sec", sec).apply(); }

    public static boolean isFlagSecure(Context ctx) { return p(ctx).getBoolean("flag_secure", true); }
    public static void setFlagSecure(Context ctx, boolean v) { p(ctx).edit().putBoolean("flag_secure", v).apply(); }
}
