/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * 6 exclusive paired Light/Dark Swiss-Terminal & OLED Vault palettes + programmatic drawables (0 KB XML bloat).
 */
package com.lytso.vault.ui;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;

import com.lytso.vault.R;
import com.lytso.vault.core.AppPrefs;

public final class VaultTheme {
    public final boolean isDark;
    public final int bg;
    public final int surface;
    public final int surfaceAlt;
    public final int border;
    public final int text;
    public final int textDim;
    public final int accent;
    public final int onAccent;
    public final int accentSoft;
    public final int secondary;
    public final int warn;
    public final int danger;

    private VaultTheme(boolean isDark, String bg, String surface, String surfaceAlt, String border,
                       String text, String textDim, String accent, String onAccent,
                       String accentSoft, String secondary, String warn, String danger) {
        this.isDark = isDark;
        this.bg = Color.parseColor(bg);
        this.surface = Color.parseColor(surface);
        this.surfaceAlt = Color.parseColor(surfaceAlt);
        this.border = Color.parseColor(border);
        this.text = Color.parseColor(text);
        this.textDim = Color.parseColor(textDim);
        this.accent = Color.parseColor(accent);
        this.onAccent = Color.parseColor(onAccent);
        this.accentSoft = Color.parseColor(accentSoft);
        this.secondary = Color.parseColor(secondary);
        this.warn = Color.parseColor(warn);
        this.danger = Color.parseColor(danger);
    }

    public static final int[] THEME_NAME_RES = {
        R.string.theme_obsidian,
        R.string.theme_violet,
        R.string.theme_emerald,
        R.string.theme_crimson,
        R.string.theme_amber,
        R.string.theme_oled
    };

    private static final VaultTheme[] DARK_THEMES = {
        new VaultTheme(true, "#090D16", "#101725", "#172133", "#22304A", "#E6EDF7", "#8FA3BF", "#22D3EE", "#042028", "#103242", "#34D399", "#F59E0B", "#FB7185"),
        new VaultTheme(true, "#0B0714", "#130E22", "#1C1531", "#312550", "#EFEAF9", "#A395C2", "#A78BFA", "#1C0B42", "#261A46", "#F472B6", "#F59E0B", "#FB7185"),
        new VaultTheme(true, "#06110E", "#0C1D18", "#132922", "#214238", "#E6F4EF", "#84AA9D", "#10B981", "#032419", "#0D3528", "#38BDF8", "#F59E0B", "#FB7185"),
        new VaultTheme(true, "#0E080A", "#180F12", "#23161B", "#3E2830", "#F5E9EC", "#B4959E", "#F43F5E", "#35040E", "#38141D", "#FB923C", "#F59E0B", "#FCA5A5"),
        new VaultTheme(true, "#0D0B08", "#17140E", "#221D15", "#3C3325", "#F5EFE4", "#B2A590", "#F59E0B", "#261702", "#35260C", "#38BDF8", "#FBBF24", "#FB7185"),
        new VaultTheme(true, "#000000", "#0A0A0C", "#141418", "#24242A", "#EBEFF5", "#8B95A5", "#5EB5C4", "#04181D", "#0E252A", "#4FC29A", "#E5A93C", "#EB6B7B")
    };

    private static final VaultTheme[] LIGHT_THEMES = {
        new VaultTheme(false, "#E2E8EE", "#ECEFF3", "#D6DFE7", "#B4C2CF", "#182230", "#4C5E74", "#0E7490", "#F2F7FA", "#CBE1EA", "#0F766E", "#B45309", "#BE123C"),
        new VaultTheme(false, "#E5E1EE", "#EDEAF3", "#DAD3E7", "#BDB2D2", "#1F1830", "#584B74", "#6D28D9", "#F4F1FA", "#DCD0F2", "#BE185D", "#B45309", "#BE123C"),
        new VaultTheme(false, "#DFE9E5", "#E9F0ED", "#D2E0DA", "#AFC4BC", "#142620", "#466358", "#047857", "#EFF7F4", "#C6E3D7", "#0369A1", "#B45309", "#BE123C"),
        new VaultTheme(false, "#EBE1E3", "#F1EAEC", "#E0D2D5", "#C7B0B5", "#28141A", "#684952", "#BE123C", "#F8EFF1", "#F0CCD4", "#B45309", "#B45309", "#9F1239"),
        new VaultTheme(false, "#EAE4D8", "#F1ECE3", "#DDD4C4", "#C4B6A0", "#251E15", "#635542", "#B45309", "#F9F4EA", "#EDE0C2", "#0369A1", "#9A3412", "#B91C1C"),
        new VaultTheme(false, "#E6E5E0", "#EFECE6", "#DCD9D0", "#BEB9AC", "#1F2328", "#555B64", "#1E6A78", "#F2F7F8", "#CEE1E4", "#1F6F56", "#9E5F0A", "#A6263A")
    };

    public static VaultTheme preview(int idx, boolean dark) {
        if (idx < 0 || idx >= DARK_THEMES.length) idx = 0;
        return dark ? DARK_THEMES[idx] : LIGHT_THEMES[idx];
    }

    public static VaultTheme of(Context ctx) {
        int idx = AppPrefs.getThemeIndex(ctx);
        if (idx < 0 || idx >= DARK_THEMES.length) idx = 0;
        int br = AppPrefs.getBrightness(ctx);
        boolean dark;
        if (br == AppPrefs.BRIGHT_DARK) dark = true;
        else if (br == AppPrefs.BRIGHT_LIGHT) dark = false;
        else dark = (ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        return dark ? DARK_THEMES[idx] : LIGHT_THEMES[idx];
    }

    public static VaultTheme resolve(Context ctx) {
        return of(ctx);
    }

    public int dialogTheme() {
        return isDark ? android.R.style.Theme_DeviceDefault_Dialog_Alert
                : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert;
    }

    public static VaultTheme apply(Activity activity) {
        VaultTheme t = of(activity);
        Window w = activity.getWindow();
        if (AppPrefs.isFlagSecure(activity)) {
            w.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        } else {
            w.clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }
        if (AppPrefs.isKeepScreenOn(activity)) {
            w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            w.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        w.setStatusBarColor(t.bg);
        w.setNavigationBarColor(t.bg);
        w.getDecorView().setBackgroundColor(t.bg);
        if (Build.VERSION.SDK_INT >= 23) {
            int flags = w.getDecorView().getSystemUiVisibility();
            if (!t.isDark) flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            else flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= 26) {
                if (!t.isDark) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                else flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
            w.getDecorView().setSystemUiVisibility(flags);
        }
        return t;
    }

    public Drawable cardBg(Context ctx, float radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(surface);
        gd.setCornerRadius(dp(ctx, radiusDp));
        gd.setStroke(Math.max(1, (int) dp(ctx, 1f)), border);
        return new RippleDrawable(ColorStateList.valueOf(withAlpha(accent, 42)), gd, gd);
    }

    public Drawable staticCardBg(Context ctx, float radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(surface);
        gd.setCornerRadius(dp(ctx, radiusDp));
        gd.setStroke(Math.max(1, (int) dp(ctx, 1f)), border);
        return gd;
    }

    public Drawable inputBg(Context ctx, float radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(surfaceAlt);
        gd.setCornerRadius(dp(ctx, radiusDp));
        gd.setStroke(Math.max(1, (int) dp(ctx, 1f)), border);
        return gd;
    }

    public Drawable primaryBtnBg(Context ctx, float radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(accent);
        gd.setCornerRadius(dp(ctx, radiusDp));
        return new RippleDrawable(ColorStateList.valueOf(withAlpha(onAccent, 55)), gd, gd);
    }

    public Drawable secondaryBtnBg(Context ctx, float radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(surfaceAlt);
        gd.setCornerRadius(dp(ctx, radiusDp));
        gd.setStroke(Math.max(1, (int) dp(ctx, 1f)), border);
        return new RippleDrawable(ColorStateList.valueOf(withAlpha(accent, 48)), gd, gd);
    }

    public Drawable pillBadgeBg(Context ctx, int fillColor) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fillColor);
        gd.setCornerRadius(dp(ctx, 99f));
        return gd;
    }

    public Drawable iconCellBg(Context ctx, boolean selected, float radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        if (selected) {
            gd.setColor(withAlpha(accent, isDark ? 34 : 24));
            gd.setStroke(Math.max(1, (int) dp(ctx, 1.25f)), accent);
        } else {
            gd.setColor(Color.TRANSPARENT);
        }
        gd.setCornerRadius(dp(ctx, radiusDp));
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(ctx, radiusDp));
        return new RippleDrawable(ColorStateList.valueOf(withAlpha(accent, 42)), gd, mask);
    }

    public static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
    }

    public static float dp(Context ctx, float v) {
        return v * ctx.getResources().getDisplayMetrics().density;
    }
}
