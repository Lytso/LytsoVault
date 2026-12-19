/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * 5 exclusive paired Light/Dark Swiss-Terminal Vault palettes + programmatic drawables (0 KB XML bloat).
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
        R.string.theme_amber
    };

    private static final VaultTheme[] DARK_THEMES = {
        new VaultTheme(true, "#090D16", "#101725", "#172133", "#22304A", "#E6EDF7", "#8FA3BF", "#22D3EE", "#042028", "#103242", "#34D399", "#F59E0B", "#FB7185"),
        new VaultTheme(true, "#0B0714", "#130E22", "#1C1531", "#312550", "#EFEAF9", "#A395C2", "#A78BFA", "#1C0B42", "#261A46", "#F472B6", "#F59E0B", "#FB7185"),
        new VaultTheme(true, "#06110E", "#0C1D18", "#132922", "#214238", "#E6F4EF", "#84AA9D", "#10B981", "#032419", "#0D3528", "#38BDF8", "#F59E0B", "#FB7185"),
        new VaultTheme(true, "#0E080A", "#180F12", "#23161B", "#3E2830", "#F5E9EC", "#B4959E", "#F43F5E", "#35040E", "#38141D", "#FB923C", "#F59E0B", "#FCA5A5"),
        new VaultTheme(true, "#0D0B08", "#17140E", "#221D15", "#3C3325", "#F5EFE4", "#B2A590", "#F59E0B", "#261702", "#35260C", "#38BDF8", "#FBBF24", "#FB7185")
    };

    private static final VaultTheme[] LIGHT_THEMES = {
        new VaultTheme(false, "#F4F8FB", "#FFFFFF", "#E8F0F6", "#CBD8E4", "#0F172A", "#4F627A", "#0284C7", "#FFFFFF", "#D8EEFA", "#0D9488", "#D97706", "#E11D48"),
        new VaultTheme(false, "#F8F6FC", "#FFFFFF", "#EFEAF7", "#D4C9E6", "#1B142B", "#625580", "#6D28D9", "#FFFFFF", "#EAE0FF", "#DB2777", "#D97706", "#E11D48"),
        new VaultTheme(false, "#F3FAF7", "#FFFFFF", "#E5F3EC", "#C1DBD0", "#0C211A", "#4A6C5F", "#047857", "#FFFFFF", "#D2F2E5", "#0369A1", "#D97706", "#E11D48"),
        new VaultTheme(false, "#FCF6F7", "#FFFFFF", "#F5E9EC", "#DEC5CC", "#251217", "#6E4F58", "#BE123C", "#FFFFFF", "#FDE0E7", "#C2410C", "#D97706", "#DC2626"),
        new VaultTheme(false, "#FCF9F2", "#FFFFFF", "#F3ECDF", "#D8CCB6", "#231D14", "#695C46", "#B45309", "#FFFFFF", "#FCECC8", "#0284C7", "#D97706", "#DC2626")
    };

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

    public static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
    }

    public static float dp(Context ctx, float v) {
        return v * ctx.getResources().getDisplayMetrics().density;
    }
}
