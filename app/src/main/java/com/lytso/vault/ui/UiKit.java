/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * Lightweight UI factory helpers for pure Android SDK Swiss-Terminal Vault screens.
 */
package com.lytso.vault.ui;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.os.Build;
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
import android.widget.TextView;

import com.lytso.vault.R;

public final class UiKit {
    private UiKit() {}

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
                @Override
                public void onClick(View v) {
                    activity.onBackPressed();
                }
            });
            bar.addView(back, bp);
        }
        TextView tv = text(activity, title, 19, t.text, true);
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
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        et.setBackground(t.inputBg(ctx, 12));
        et.setPadding(dp(ctx, 14), dp(ctx, 12), dp(ctx, 14), dp(ctx, 12));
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
        b.setMinimumHeight(dp(ctx, 46));
        b.setPadding(dp(ctx, 14), dp(ctx, 10), dp(ctx, 14), dp(ctx, 10));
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
}
