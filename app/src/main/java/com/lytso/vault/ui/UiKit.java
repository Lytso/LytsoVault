/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * Lightweight UI factory helpers, modal ProgressOverlay, themed dialogs & locale helper.
 */
package com.lytso.vault.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.Switch;
import android.widget.TextView;

import com.lytso.vault.R;
import com.lytso.vault.core.AppPrefs;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

public final class UiKit {
    private UiKit() {}

    public interface TextCallback { void onText(String value); }
    public interface NumberCallback { void onNumber(long value); }
    public interface ChoiceCallback { void onChoice(int index); }
    public interface BoolCallback { void onChanged(boolean value); }
    public interface SetCallback { void onSaved(Set<String> items); }

    public static Context wrapLocale(Context base) {
        try {
            String lang = AppPrefs.getLanguage(base);
            if (lang == null || lang.isEmpty() || "system".equals(lang)) return base;
            Locale loc = "pt-rBR".equals(lang) ? new Locale("pt", "BR") : new Locale(lang);
            Locale.setDefault(loc);
            Configuration cfg = new Configuration(base.getResources().getConfiguration());
            cfg.setLocale(loc);
            return base.createConfigurationContext(cfg);
        } catch (Throwable e) {
            return base;
        }
    }

    public static int dp(Context ctx, float v) {
        return Math.round(VaultTheme.dp(ctx, v));
    }

    public static void attachRoot(final Activity activity, View root, final VaultTheme theme) {
        root.setBackgroundColor(theme.bg);
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                int top, bottom, left, right;
                if (Build.VERSION.SDK_INT >= 30) {
                    android.graphics.Insets sys = insets.getInsets(
                            WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
                    top = sys.top;
                    bottom = sys.bottom;
                    left = sys.left;
                    right = sys.right;
                } else {
                    top = insets.getSystemWindowInsetTop();
                    bottom = insets.getSystemWindowInsetBottom();
                    left = insets.getSystemWindowInsetLeft();
                    right = insets.getSystemWindowInsetRight();
                }
                v.setPadding(left, top, right, bottom);
                return insets;
            }
        });
        activity.setContentView(root);
        root.requestApplyInsets();
    }

    public static LinearLayout vbox(Context ctx) {
        LinearLayout ll = new LinearLayout(ctx);
        ll.setOrientation(LinearLayout.VERTICAL);
        return ll;
    }

    public static LinearLayout hbox(Context ctx) {
        LinearLayout ll = new LinearLayout(ctx);
        ll.setOrientation(LinearLayout.HORIZONTAL);
        ll.setGravity(Gravity.CENTER_VERTICAL);
        return ll;
    }

    public static LinearLayout topBar(final Activity activity, VaultTheme t, String title, boolean showBack, View trailing) {
        LinearLayout bar = hbox(activity);
        bar.setPadding(dp(activity, showBack ? 8 : 18), dp(activity, 10), dp(activity, 12), dp(activity, 10));
        bar.setBackgroundColor(t.bg);
        if (showBack) {
            VectorIconView back = new VectorIconView(activity, VectorIconView.ICON_BACK, t.text);
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(dp(activity, 40), dp(activity, 40));
            bp.rightMargin = dp(activity, 4);
            back.setPadding(dp(activity, 8), dp(activity, 8), dp(activity, 8), dp(activity, 8));
            back.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { activity.onBackPressed(); }
            });
            bar.addView(back, bp);
        }
        TextView tv = text(activity, title, 18.5f, t.text, true);
        tv.setSingleLine(true);
        bar.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (trailing != null) bar.addView(trailing);
        return bar;
    }

    public static View divider(Context ctx, VaultTheme t) {
        View v = new View(ctx);
        v.setBackgroundColor(t.border);
        v.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(ctx, 1))));
        return v;
    }

    public static TextView text(Context ctx, String s, float sp, int color, boolean bold) {
        TextView tv = new TextView(ctx);
        tv.setText(s);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }

    public static TextView mono(Context ctx, String s, float sp, int color, boolean bold) {
        TextView tv = text(ctx, s, sp, color, bold);
        tv.setTypeface(Typeface.create(Typeface.MONOSPACE, bold ? Typeface.BOLD : Typeface.NORMAL));
        return tv;
    }

    public static TextView sectionLabel(Context ctx, VaultTheme t, String label) {
        TextView tv = mono(ctx, label.toUpperCase(), 11, t.accent, true);
        tv.setLetterSpacing(0.10f);
        tv.setPadding(dp(ctx, 2), dp(ctx, 14), dp(ctx, 2), dp(ctx, 6));
        return tv;
    }

    public static EditText input(Context ctx, VaultTheme t, String hint, boolean monoFont) {
        EditText et = new EditText(ctx);
        et.setHint(hint);
        et.setHintTextColor(t.textDim);
        et.setTextColor(t.text);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        et.setBackground(t.inputBg(ctx, 12));
        et.setPadding(dp(ctx, 13), dp(ctx, 11), dp(ctx, 13), dp(ctx, 11));
        et.setSingleLine(true);
        if (monoFont) et.setTypeface(Typeface.MONOSPACE);
        return et;
    }

    public static Button primaryBtn(Context ctx, VaultTheme t, String label) {
        Button b = new Button(ctx);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(t.onAccent);
        b.setBackground(t.primaryBtnBg(ctx, 12));
        b.setStateListAnimator(null);
        b.setMinimumHeight(dp(ctx, 48));
        b.setPadding(dp(ctx, 16), dp(ctx, 10), dp(ctx, 16), dp(ctx, 10));
        return b;
    }

    public static Button secondaryBtn(Context ctx, VaultTheme t, String label) {
        Button b = new Button(ctx);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(t.text);
        b.setBackground(t.secondaryBtnBg(ctx, 12));
        b.setStateListAnimator(null);
        b.setMinimumHeight(dp(ctx, 44));
        b.setPadding(dp(ctx, 14), dp(ctx, 9), dp(ctx, 14), dp(ctx, 9));
        return b;
    }

    public static LinearLayout card(Context ctx, VaultTheme t, boolean clickable) {
        LinearLayout ll = vbox(ctx);
        ll.setBackground(clickable ? t.cardBg(ctx, 14) : t.staticCardBg(ctx, 14));
        ll.setPadding(dp(ctx, 14), dp(ctx, 12), dp(ctx, 14), dp(ctx, 12));
        return ll;
    }

    public static View iconButton(Context ctx, int icon, int color, int sizeDp, View.OnClickListener onClick) {
        FrameLayout box = new FrameLayout(ctx);
        VectorIconView iv = new VectorIconView(ctx, icon, color);
        int pad = dp(ctx, sizeDp * 0.22f);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(ctx, sizeDp), dp(ctx, sizeDp), Gravity.CENTER);
        iv.setPadding(pad, pad, pad, pad);
        box.addView(iv, lp);
        box.setOnClickListener(onClick);
        return box;
    }

    public static LinearLayout switchRow(Context ctx, VaultTheme t, String title, String subtitle,
                                         boolean checked, final BoolCallback onChange) {
        LinearLayout card = card(ctx, t, true);
        LinearLayout row = hbox(ctx);
        LinearLayout txt = vbox(ctx);
        txt.addView(text(ctx, title, 14.5f, t.text, true));
        if (subtitle != null && !subtitle.isEmpty()) {
            txt.addView(text(ctx, subtitle, 12f, t.textDim, false));
        }
        row.addView(txt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final Switch sw = new Switch(ctx);
        sw.setChecked(checked);
        sw.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onChange.onChanged(sw.isChecked()); }
        });
        row.addView(sw);
        card.addView(row);
        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                sw.toggle();
                onChange.onChanged(sw.isChecked());
            }
        });
        card.setLayoutParams(matchWrap(0, dp(ctx, 8)));
        return card;
    }

    public static LinearLayout actionRow(Context ctx, VaultTheme t, int icon, String title,
                                         String subtitle, int tint, View.OnClickListener onClick) {
        LinearLayout card = card(ctx, t, onClick != null);
        LinearLayout row = hbox(ctx);
        if (icon > 0) {
            VectorIconView iv = new VectorIconView(ctx, icon, tint == 0 ? t.accent : tint);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(ctx, 22), dp(ctx, 22));
            lp.rightMargin = dp(ctx, 12);
            row.addView(iv, lp);
        }
        LinearLayout txt = vbox(ctx);
        txt.addView(text(ctx, title, 14.5f, t.text, true));
        if (subtitle != null && !subtitle.isEmpty()) {
            txt.addView(text(ctx, subtitle, 12f, t.textDim, false));
        }
        row.addView(txt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (onClick != null) {
            row.addView(new VectorIconView(ctx, VectorIconView.ICON_CHEVRON, t.textDim),
                    new LinearLayout.LayoutParams(dp(ctx, 16), dp(ctx, 16)));
            card.setOnClickListener(onClick);
        }
        card.addView(row);
        card.setLayoutParams(matchWrap(0, dp(ctx, 8)));
        return card;
    }

    public static CharSequence colorizePassword(Context ctx, String pw, VaultTheme t) {
        if (pw == null || pw.isEmpty()) return "";
        if (!AppPrefs.colorizePassword(ctx)) return pw;
        return colorizePassword(pw, t);
    }

    public static CharSequence colorizePassword(String pw, VaultTheme t) {
        if (pw == null || pw.isEmpty()) return "";
        SpannableStringBuilder sb = new SpannableStringBuilder(pw);
        for (int i = 0; i < pw.length(); i++) {
            char c = pw.charAt(i);
            int color;
            if (c >= '0' && c <= '9') color = t.accent;
            else if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')) color = t.text;
            else color = t.secondary;
            sb.setSpan(new ForegroundColorSpan(color), i, i + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return sb;
    }

    public static AlertDialog.Builder dialog(Context ctx, VaultTheme t) {
        return new AlertDialog.Builder(ctx, t.dialogTheme());
    }

    public static void textDialog(Context ctx, VaultTheme t, String title, String initial,
                                  boolean multiline, boolean password, final TextCallback cb) {
        final EditText et = input(ctx, t, "", !multiline && password);
        if (multiline) {
            et.setSingleLine(false);
            et.setMinLines(3);
            et.setGravity(Gravity.TOP | Gravity.START);
        } else if (password) {
            et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        }
        if (initial != null) {
            et.setText(initial);
            et.setSelection(initial.length());
        }
        LinearLayout wrap = vbox(ctx);
        int p = dp(ctx, 18);
        wrap.setPadding(p, dp(ctx, 10), p, dp(ctx, 4));
        wrap.addView(et);
        dialog(ctx, t).setTitle(title).setView(wrap)
                .setPositiveButton(R.string.btn_save, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        cb.onText(et.getText().toString());
                    }
                })
                .setNegativeButton(R.string.btn_cancel, null).show();
    }

    public static void numberDialog(Context ctx, VaultTheme t, String title, String hint,
                                    long initial, final NumberCallback cb) {
        final EditText et = input(ctx, t, hint == null ? "" : hint, true);
        et.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED);
        et.setText(String.valueOf(initial));
        et.setSelection(et.getText().length());
        LinearLayout wrap = vbox(ctx);
        int p = dp(ctx, 18);
        wrap.setPadding(p, dp(ctx, 10), p, dp(ctx, 4));
        wrap.addView(et);
        dialog(ctx, t).setTitle(title).setView(wrap)
                .setPositiveButton(R.string.btn_save, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        try { cb.onNumber(Long.parseLong(et.getText().toString().trim())); }
                        catch (Throwable ignored) {}
                    }
                })
                .setNegativeButton(R.string.btn_cancel, null).show();
    }

    public static void choiceDialog(Context ctx, VaultTheme t, String title, String[] options,
                                    int selected, final ChoiceCallback cb) {
        dialog(ctx, t).setTitle(title)
                .setSingleChoiceItems(options, selected, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        d.dismiss();
                        cb.onChoice(which);
                    }
                })
                .setNegativeButton(R.string.btn_cancel, null).show();
    }

    public static void durationDialog(Context ctx, VaultTheme t, String title, int currentSec,
                                      final NumberCallback cb) {
        final int[] secs = { 0, 15, 30, 60, 120, 300, 900, 1800, 3600, 28800 };
        final String[] labels = {
            ctx.getString(R.string.dur_never), "15s", "30s", "1 min", "2 min",
            "5 min", "15 min", "30 min", "1 h", "8 h"
        };
        int sel = 0;
        for (int i = 0; i < secs.length; i++) if (secs[i] == currentSec) sel = i;
        choiceDialog(ctx, t, title, labels, sel, new ChoiceCallback() {
            @Override public void onChoice(int index) { cb.onNumber(secs[index]); }
        });
    }

    public static void blocklistDialog(Context ctx, VaultTheme t, String title, String hint,
                                       Set<String> current, final SetCallback cb) {
        StringBuilder sb = new StringBuilder();
        for (String item : current) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(item);
        }
        textDialog(ctx, t, title, sb.toString(), true, false, new TextCallback() {
            @Override public void onText(String value) {
                Set<String> out = new HashSet<String>();
                for (String line : value.split("[\\n,;]+")) {
                    String s = line.trim();
                    if (!s.isEmpty()) out.add(s);
                }
                cb.onSaved(out);
            }
        });
    }

    public static String formatDuration(Context ctx, int sec) {
        if (sec <= 0) return ctx.getString(R.string.dur_never);
        if (sec < 60) return sec + "s";
        if (sec < 3600) return (sec / 60) + " min";
        return (sec / 3600) + " h";
    }

    public static LinearLayout.LayoutParams matchWrap(int topDp, int bottomDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = topDp;
        lp.bottomMargin = bottomDp;
        return lp;
    }

    public static void slideForward(Activity a) {
        a.overridePendingTransition(R.anim.slide_in_right, R.anim.slide_out_left);
    }

    public static void slideBack(Activity a) {
        a.overridePendingTransition(R.anim.slide_in_left, R.anim.slide_out_right);
    }

    /**
     * Clean modal overlay so loading NEVER wedges awkwardly between buttons or shifts layout!
     */
    public static final class ProgressOverlay {
        private final FrameLayout overlay;
        private final TextView tvTitle;
        private final TextView tvSub;

        public ProgressOverlay(Context ctx, VaultTheme t) {
            overlay = new FrameLayout(ctx);
            overlay.setBackgroundColor(Color.argb(175, 4, 7, 14));
            overlay.setClickable(true);
            overlay.setFocusable(true);
            overlay.setVisibility(View.GONE);

            LinearLayout box = card(ctx, t, false);
            box.setGravity(Gravity.CENTER_HORIZONTAL);
            int p = dp(ctx, 22);
            box.setPadding(p, p, p, p);

            ProgressBar pb = new ProgressBar(ctx);
            box.addView(pb, new LinearLayout.LayoutParams(dp(ctx, 36), dp(ctx, 36)));

            tvTitle = text(ctx, "", 15.5f, t.text, true);
            tvTitle.setGravity(Gravity.CENTER);
            box.addView(tvTitle, matchWrap(dp(ctx, 14), dp(ctx, 4)));

            tvSub = mono(ctx, "", 11.5f, t.textDim, false);
            tvSub.setGravity(Gravity.CENTER);
            box.addView(tvSub);

            FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(
                    dp(ctx, 260), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
            overlay.addView(box, bp);
        }

        public View view() { return overlay; }

        public void show(String title, String subtitle) {
            tvTitle.setText(title == null ? "" : title);
            tvSub.setText(subtitle == null ? "" : subtitle);
            tvSub.setVisibility((subtitle == null || subtitle.isEmpty()) ? View.GONE : View.VISIBLE);
            overlay.setVisibility(View.VISIBLE);
            overlay.bringToFront();
        }

        public void update(String subtitle) {
            tvSub.setText(subtitle == null ? "" : subtitle);
            tvSub.setVisibility((subtitle == null || subtitle.isEmpty()) ? View.GONE : View.VISIBLE);
        }

        public void hide() {
            overlay.setVisibility(View.GONE);
        }
    }
}
