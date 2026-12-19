/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * Classic native HSV + hex + preset color picker matching KeePassDX ColorPickerDialogFragment.
 */
package com.lytso.vault.ui;

import android.app.Activity;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;

import com.lytso.vault.R;

public final class ColorPickerDialog {
    public interface Callback {
        void onColorPicked(String hexOrEmpty);
    }

    private static final String[] PRESETS = {
        "#EF4444", "#F97316", "#F59E0B", "#EAB308", "#84CC16", "#10B981",
        "#14B8A6", "#06B6D4", "#0EA5E9", "#3B82F6", "#6366F1", "#8B5CF6",
        "#A855F7", "#D946EF", "#EC4899", "#F43F5E", "#64748B", "#1E293B"
    };

    private ColorPickerDialog() {}

    public static void show(Activity activity, final VaultTheme theme, String title,
                            String initialHex, final Callback cb) {
        if (!UiKit.isAlive(activity) || !UiKit.allowDialog()) return;
        final float[] hsv = {200f, 0.8f, 0.9f};
        boolean enabled = false;
        if (initialHex != null && !initialHex.trim().isEmpty()) {
            try {
                int c = Color.parseColor(initialHex.trim().startsWith("#") ? initialHex.trim() : "#" + initialHex.trim());
                Color.colorToHSV(c, hsv);
                enabled = true;
            } catch (Throwable ignored) {}
        }

        ScrollView scroll = new ScrollView(activity);
        LinearLayout body = UiKit.vbox(activity);
        int p = UiKit.dp(activity, 20);
        body.setPadding(p, UiKit.dp(activity, 12), p, p);

        final CheckBox cbEnable = UiKit.checkBox(activity, theme, R.string.label_color_enable, enabled);
        body.addView(cbEnable, UiKit.matchWrap(0, UiKit.dp(activity, 8)));

        final View preview = new View(activity);
        final GradientDrawable previewBg = new GradientDrawable();
        previewBg.setCornerRadius(UiKit.dp(activity, 10));
        previewBg.setStroke(Math.max(1, UiKit.dp(activity, 1)), theme.border);
        previewBg.setColor(Color.HSVToColor(hsv));
        preview.setBackground(previewBg);
        body.addView(preview, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(activity, 42)));

        final EditText etHex = UiKit.input(activity, theme, "#22D3EE", true);
        final boolean[] suppress = {false};
        etHex.setText(toHex(Color.HSVToColor(hsv)));
        body.addView(etHex, UiKit.matchWrap(UiKit.dp(activity, 10), UiKit.dp(activity, 8)));

        final SeekBar sbH = new SeekBar(activity); sbH.setMax(360); sbH.setProgress((int) hsv[0]);
        final SeekBar sbS = new SeekBar(activity); sbS.setMax(100); sbS.setProgress((int) (hsv[1] * 100));
        final SeekBar sbV = new SeekBar(activity); sbV.setMax(100); sbV.setProgress((int) (hsv[2] * 100));
        android.content.res.ColorStateList tint = android.content.res.ColorStateList.valueOf(theme.accent);
        sbH.setThumbTintList(tint); sbH.setProgressTintList(tint);
        sbS.setThumbTintList(tint); sbS.setProgressTintList(tint);
        sbV.setThumbTintList(tint); sbV.setProgressTintList(tint);

        final Runnable refresh = new Runnable() {
            @Override public void run() {
                int c = Color.HSVToColor(hsv);
                previewBg.setColor(c);
                suppress[0] = true;
                etHex.setText(toHex(c));
                suppress[0] = false;
                cbEnable.setChecked(true);
            }
        };

        SeekBar.OnSeekBarChangeListener listener = new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int prog, boolean fromUser) {
                if (!fromUser) return;
                if (sb == sbH) hsv[0] = prog;
                else if (sb == sbS) hsv[1] = prog / 100f;
                else hsv[2] = prog / 100f;
                refresh.run();
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        };
        sbH.setOnSeekBarChangeListener(listener);
        sbS.setOnSeekBarChangeListener(listener);
        sbV.setOnSeekBarChangeListener(listener);

        body.addView(UiKit.mono(activity, activity.getString(R.string.label_color_hue), 10, theme.textDim, true));
        body.addView(sbH);
        body.addView(UiKit.mono(activity, activity.getString(R.string.label_color_sat), 10, theme.textDim, true));
        body.addView(sbS);
        body.addView(UiKit.mono(activity, activity.getString(R.string.label_color_val), 10, theme.textDim, true));
        body.addView(sbV);

        etHex.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (suppress[0] || s == null) return;
                String v = s.toString().trim();
                if (v.length() == 7 && v.startsWith("#")) {
                    try {
                        int c = Color.parseColor(v);
                        Color.colorToHSV(c, hsv);
                        previewBg.setColor(c);
                        sbH.setProgress((int) hsv[0]);
                        sbS.setProgress((int) (hsv[1] * 100));
                        sbV.setProgress((int) (hsv[2] * 100));
                        cbEnable.setChecked(true);
                    } catch (Throwable ignored) {}
                }
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        GridLayout grid = new GridLayout(activity);
        grid.setColumnCount(6);
        int swSize = UiKit.dp(activity, 34);
        int m = UiKit.dp(activity, 4);
        for (final String hex : PRESETS) {
            View sw = new View(activity);
            GradientDrawable gd = new GradientDrawable();
            gd.setColor(Color.parseColor(hex));
            gd.setCornerRadius(UiKit.dp(activity, 6));
            sw.setBackground(gd);
            GridLayout.LayoutParams glp = new GridLayout.LayoutParams();
            glp.width = swSize;
            glp.height = swSize;
            glp.setMargins(m, m, m, m);
            sw.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    int c = Color.parseColor(hex);
                    Color.colorToHSV(c, hsv);
                    sbH.setProgress((int) hsv[0]);
                    sbS.setProgress((int) (hsv[1] * 100));
                    sbV.setProgress((int) (hsv[2] * 100));
                    refresh.run();
                }
            });
            grid.addView(sw, glp);
        }
        body.addView(grid, UiKit.matchWrap(UiKit.dp(activity, 12), 0));
        scroll.addView(body);

        UiKit.safeShow(activity, UiKit.dialog(activity, theme)
                .setTitle(title)
                .setView(scroll)
                .setPositiveButton(R.string.btn_save, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        cb.onColorPicked(cbEnable.isChecked() ? toHex(Color.HSVToColor(hsv)) : "");
                    }
                })
                .setNeutralButton(R.string.btn_clear, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { cb.onColorPicked(""); }
                })
                .setNegativeButton(R.string.btn_cancel, null));
    }

    private static String toHex(int color) {
        return String.format("#%06X", (0xFFFFFF & color));
    }
}
