/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * 100% theme-native modal dialog engine: zero OS Holo/Material blue buttons, zero mismatched dark/light popups.
 */
package com.lytso.vault.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.lytso.vault.R;

public final class ThemedDialog extends Dialog {
    private final Button positiveBtn;
    private final Button negativeBtn;
    private final Button neutralBtn;

    private ThemedDialog(Context ctx, Button pos, Button neg, Button neu) {
        super(ctx, R.style.LytsoClassic_Dialog);
        this.positiveBtn = pos;
        this.negativeBtn = neg;
        this.neutralBtn = neu;
    }

    public Button getButton(int which) {
        if (which == DialogInterface.BUTTON_POSITIVE) return positiveBtn;
        if (which == DialogInterface.BUTTON_NEGATIVE) return negativeBtn;
        if (which == DialogInterface.BUTTON_NEUTRAL) return neutralBtn;
        return null;
    }

    public static final class Builder {
        private final Context ctx;
        private final VaultTheme theme;
        private CharSequence title;
        private CharSequence message;
        private View customView;
        private CharSequence[] items;
        private DialogInterface.OnClickListener itemsListener;
        private int checkedItem = -1;
        private boolean singleChoice = false;
        private CharSequence posText, negText, neuText;
        private DialogInterface.OnClickListener posClick, negClick, neuClick;
        private boolean cancelable = true;
        private DialogInterface.OnDismissListener dismissListener;

        public Builder(Context ctx, VaultTheme theme) {
            this.ctx = ctx;
            this.theme = theme;
        }

        public Builder setTitle(int resId) { this.title = ctx.getString(resId); return this; }
        public Builder setTitle(CharSequence t) { this.title = t; return this; }
        public Builder setMessage(int resId) { this.message = ctx.getString(resId); return this; }
        public Builder setMessage(CharSequence m) { this.message = m; return this; }
        public Builder setView(View v) { this.customView = v; return this; }
        public Builder setCancelable(boolean c) { this.cancelable = c; return this; }
        public Builder setOnDismissListener(DialogInterface.OnDismissListener l) { this.dismissListener = l; return this; }

        public Builder setItems(CharSequence[] items, DialogInterface.OnClickListener l) {
            this.items = items;
            this.itemsListener = l;
            this.singleChoice = false;
            return this;
        }

        public Builder setSingleChoiceItems(CharSequence[] items, int checked, DialogInterface.OnClickListener l) {
            this.items = items;
            this.checkedItem = checked;
            this.itemsListener = l;
            this.singleChoice = true;
            return this;
        }

        public Builder setPositiveButton(int resId, DialogInterface.OnClickListener l) {
            this.posText = ctx.getString(resId);
            this.posClick = l;
            return this;
        }
        public Builder setPositiveButton(CharSequence t, DialogInterface.OnClickListener l) {
            this.posText = t;
            this.posClick = l;
            return this;
        }
        public Builder setNegativeButton(int resId, DialogInterface.OnClickListener l) {
            this.negText = ctx.getString(resId);
            this.negClick = l;
            return this;
        }
        public Builder setNegativeButton(CharSequence t, DialogInterface.OnClickListener l) {
            this.negText = t;
            this.negClick = l;
            return this;
        }
        public Builder setNeutralButton(int resId, DialogInterface.OnClickListener l) {
            this.neuText = ctx.getString(resId);
            this.neuClick = l;
            return this;
        }
        public Builder setNeutralButton(CharSequence t, DialogInterface.OnClickListener l) {
            this.neuText = t;
            this.neuClick = l;
            return this;
        }

        public ThemedDialog create() {
            LinearLayout card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(theme.surface);
            bg.setCornerRadius(UiKit.dp(ctx, 20));
            bg.setStroke(Math.max(1, UiKit.dp(ctx, 1)), theme.border);
            card.setBackground(bg);
            card.setClipToOutline(true);

            final boolean hasButtons = posText != null || negText != null || neuText != null;
            final Button[] btnHold = new Button[3];
            final ThemedDialog[] dlgHold = new ThemedDialog[1];

            if (title != null && title.length() > 0) {
                TextView tv = UiKit.text(ctx, title.toString(), 17.5f, theme.text, true);
                tv.setPadding(UiKit.dp(ctx, 22), UiKit.dp(ctx, 20), UiKit.dp(ctx, 22),
                        (message == null && customView == null && items == null) ? UiKit.dp(ctx, 12) : UiKit.dp(ctx, 10));
                card.addView(tv);
            }

            if (message != null && message.length() > 0) {
                ScrollView sv = new ScrollView(ctx);
                TextView tv = UiKit.text(ctx, message.toString(), 14f, theme.textDim, false);
                tv.setPadding(UiKit.dp(ctx, 22), title == null ? UiKit.dp(ctx, 20) : UiKit.dp(ctx, 2),
                        UiKit.dp(ctx, 22), UiKit.dp(ctx, hasButtons ? 14 : 20));
                sv.addView(tv);
                card.addView(sv, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }

            if (items != null && items.length > 0) {
                boolean hasHeader = (title != null && title.length() > 0) || (message != null && message.length() > 0);
                DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
                final int maxListHeight = Math.round(dm.heightPixels * 0.62f);
                // Measure tightly to content height; ONLY cap and scroll when truly taller than 62% of screen!
                ScrollView sv = new ScrollView(ctx) {
                    @Override
                    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                        int capped = MeasureSpec.makeMeasureSpec(maxListHeight, MeasureSpec.AT_MOST);
                        super.onMeasure(widthMeasureSpec, capped);
                    }
                };
                sv.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
                LinearLayout list = UiKit.vbox(ctx);
                // Generous top/bottom/side inset when headerless so rounded corners never crowd the first item!
                list.setPadding(
                        UiKit.dp(ctx, 14),
                        UiKit.dp(ctx, hasHeader ? 4 : 16),
                        UiKit.dp(ctx, 14),
                        UiKit.dp(ctx, hasButtons ? 10 : 16)
                );
                for (int i = 0; i < items.length; i++) {
                    final int idx = i;
                    LinearLayout row = UiKit.hbox(ctx);
                    row.setMinimumHeight(UiKit.dp(ctx, 48));
                    row.setPadding(UiKit.dp(ctx, 16), UiKit.dp(ctx, 11), UiKit.dp(ctx, 16), UiKit.dp(ctx, 11));
                    boolean isSel = singleChoice && i == checkedItem;
                    GradientDrawable rowBg = new GradientDrawable();
                    rowBg.setColor(isSel ? theme.accentSoft : 0x00000000);
                    rowBg.setCornerRadius(UiKit.dp(ctx, 14));
                    GradientDrawable mask = new GradientDrawable();
                    mask.setColor(0xFFFFFFFF);
                    mask.setCornerRadius(UiKit.dp(ctx, 14));
                    row.setBackground(new RippleDrawable(
                            ColorStateList.valueOf(VaultTheme.withAlpha(theme.accent, 45)), rowBg, mask));

                    if (singleChoice) {
                        View dot = makeRadioDot(ctx, theme, isSel);
                        LinearLayout.LayoutParams dp = new LinearLayout.LayoutParams(UiKit.dp(ctx, 20), UiKit.dp(ctx, 20));
                        dp.rightMargin = UiKit.dp(ctx, 14);
                        row.addView(dot, dp);
                    }
                    TextView label = UiKit.text(ctx, String.valueOf(items[i]), 14.5f,
                            isSel ? theme.accent : theme.text, isSel);
                    row.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                    row.setOnClickListener(v -> {
                        ThemedDialog d = dlgHold[0];
                        if (itemsListener != null && d != null) itemsListener.onClick(d, idx);
                    });
                    list.addView(row, UiKit.matchWrap(UiKit.dp(ctx, 2), UiKit.dp(ctx, 2)));
                }
                sv.addView(list);
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                card.addView(sv, slp);
            }

            if (customView != null) {
                ViewGroup parent = (ViewGroup) customView.getParent();
                if (parent != null) parent.removeView(customView);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                card.addView(customView, clp);
            }

            if (hasButtons) {
                LinearLayout foot = UiKit.hbox(ctx);
                foot.setPadding(UiKit.dp(ctx, 14), UiKit.dp(ctx, 12), UiKit.dp(ctx, 16), UiKit.dp(ctx, 14));
                if (neuText != null) {
                    Button b = makeTextBtn(ctx, theme, neuText, theme.textDim);
                    b.setOnClickListener(v -> {
                        ThemedDialog d = dlgHold[0];
                        if (neuClick != null) neuClick.onClick(d, DialogInterface.BUTTON_NEUTRAL);
                        else if (d != null) d.dismiss();
                    });
                    btnHold[2] = b;
                    foot.addView(b);
                }
                View spacer = new View(ctx);
                foot.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
                if (negText != null) {
                    Button b = makeTextBtn(ctx, theme, negText, theme.textDim);
                    b.setOnClickListener(v -> {
                        ThemedDialog d = dlgHold[0];
                        if (negClick != null) negClick.onClick(d, DialogInterface.BUTTON_NEGATIVE);
                        else if (d != null) d.dismiss();
                    });
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    lp.rightMargin = UiKit.dp(ctx, 8);
                    btnHold[1] = b;
                    foot.addView(b, lp);
                }
                if (posText != null) {
                    Button b = makePillBtn(ctx, theme, posText);
                    b.setOnClickListener(v -> {
                        ThemedDialog d = dlgHold[0];
                        if (posClick != null) {
                            posClick.onClick(d, DialogInterface.BUTTON_POSITIVE);
                            if (d != null && d.isShowing()) d.dismiss();
                        } else if (d != null) d.dismiss();
                    });
                    btnHold[0] = b;
                    foot.addView(b);
                }
                card.addView(foot);
            }

            ThemedDialog dlg = new ThemedDialog(ctx, btnHold[0], btnHold[1], btnHold[2]);
            dlgHold[0] = dlg;
            dlg.setCancelable(cancelable);
            dlg.setCanceledOnTouchOutside(cancelable);
            if (dismissListener != null) dlg.setOnDismissListener(dismissListener);

            FrameLayout wrapper = new FrameLayout(ctx);
            int m = UiKit.dp(ctx, 18);
            wrapper.setPadding(m, m, m, m);
            wrapper.addView(card, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
            dlg.setContentView(wrapper);

            Window w = dlg.getWindow();
            if (w != null) {
                w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                w.setGravity(Gravity.CENTER);
                w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
                w.setBackgroundDrawableResource(android.R.color.transparent);
            }
            return dlg;
        }

        public ThemedDialog show() {
            if (ctx instanceof Activity && !UiKit.isAlive((Activity) ctx)) return null;
            ThemedDialog d = create();
            try { d.show(); } catch (Throwable ignored) {}
            return d;
        }
    }

    private static Button makeTextBtn(Context ctx, VaultTheme t, CharSequence label, int color) {
        Button b = new Button(ctx);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(color);
        b.setMinimumHeight(UiKit.dp(ctx, 40));
        b.setMinWidth(UiKit.dp(ctx, 56));
        b.setPadding(UiKit.dp(ctx, 14), UiKit.dp(ctx, 8), UiKit.dp(ctx, 14), UiKit.dp(ctx, 8));
        b.setStateListAnimator(null);
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(0xFFFFFFFF);
        mask.setCornerRadius(UiKit.dp(ctx, 10));
        b.setBackground(new RippleDrawable(
                ColorStateList.valueOf(VaultTheme.withAlpha(t.accent, 38)), null, mask));
        return b;
    }

    private static Button makePillBtn(Context ctx, VaultTheme t, CharSequence label) {
        Button b = new Button(ctx);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(t.onAccent);
        b.setMinimumHeight(UiKit.dp(ctx, 40));
        b.setMinWidth(UiKit.dp(ctx, 68));
        b.setPadding(UiKit.dp(ctx, 18), UiKit.dp(ctx, 8), UiKit.dp(ctx, 18), UiKit.dp(ctx, 8));
        b.setStateListAnimator(null);
        b.setBackground(t.primaryBtnBg(ctx, 10));
        return b;
    }

    private static View makeRadioDot(Context ctx, VaultTheme t, boolean selected) {
        FrameLayout ring = new FrameLayout(ctx);
        GradientDrawable outer = new GradientDrawable();
        outer.setShape(GradientDrawable.OVAL);
        outer.setColor(0x00000000);
        outer.setStroke(Math.max(2, UiKit.dp(ctx, 1.8f)), selected ? t.accent : t.textDim);
        ring.setBackground(outer);
        if (selected) {
            View inner = new View(ctx);
            GradientDrawable fill = new GradientDrawable();
            fill.setShape(GradientDrawable.OVAL);
            fill.setColor(t.accent);
            inner.setBackground(fill);
            ring.addView(inner, new FrameLayout.LayoutParams(
                    UiKit.dp(ctx, 10), UiKit.dp(ctx, 10), Gravity.CENTER));
        }
        return ring;
    }
}
