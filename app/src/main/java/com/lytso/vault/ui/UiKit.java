/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * Lightweight UI factory helpers, modal ProgressOverlay, anti-double-tap navigation guard,
 * safe dialog wrappers, comfortable spacing & locale helper.
 */
package com.lytso.vault.ui;

import android.app.Activity;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.SystemClock;
import android.text.Editable;
import android.text.InputType;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.Switch;
import android.widget.TextView;

import com.lytso.vault.R;
import com.lytso.vault.core.AppPrefs;
import com.lytso.vault.kdbx.KdbxDatabase;
import com.lytso.vault.kdbx.XmlNode;

import java.util.Calendar;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

public final class UiKit {
    private static long lastNavElapsedMs = 0L;
    private static long lastDialogElapsedMs = 0L;
    private static final long NAV_DEBOUNCE_MS = 450L;
    private static final long DIALOG_DEBOUNCE_MS = 300L;

    private UiKit() {}

    public interface TextCallback { void onText(String value); }
    public interface NumberCallback { void onNumber(long value); }
    public interface ChoiceCallback { void onChoice(int index); }
    public interface BoolCallback { void onChanged(boolean value); }
    public interface SetCallback { void onSaved(Set<String> items); }

    public static boolean isAlive(Activity a) {
        return a != null && !a.isFinishing() && !a.isDestroyed();
    }

    /**
     * Prevents duplicate Activity launches when tapping buttons rapidly.
     */
    public static boolean allowNav() {
        long now = SystemClock.elapsedRealtime();
        if (now - lastNavElapsedMs < NAV_DEBOUNCE_MS) return false;
        lastNavElapsedMs = now;
        return true;
    }

    public static boolean allowDialog() {
        long now = SystemClock.elapsedRealtime();
        if (now - lastDialogElapsedMs < DIALOG_DEBOUNCE_MS) return false;
        lastDialogElapsedMs = now;
        return true;
    }

    /**
     * Launches immediately after an already-debounced/async gate (e.g. biometric callback or decrypt).
     */
    public static void launchNow(Activity a, Intent intent, boolean slide) {
        if (!isAlive(a)) return;
        lastNavElapsedMs = SystemClock.elapsedRealtime();
        try {
            a.startActivity(intent);
            if (slide) slideForward(a);
        } catch (Throwable ignored) {}
    }

    public static void safeStart(Activity a, Intent intent, boolean slide) {
        if (!isAlive(a) || !allowNav()) return;
        try {
            a.startActivity(intent);
            if (slide) slideForward(a);
        } catch (Throwable ignored) {}
    }

    public static void safeStartForResult(Activity a, Intent intent, int reqCode, boolean slide) {
        if (!isAlive(a) || !allowNav()) return;
        try {
            a.startActivityForResult(intent, reqCode);
            if (slide) slideForward(a);
        } catch (Throwable ignored) {}
    }

    public static void launchForResultNow(Activity a, Intent intent, int reqCode, boolean slide) {
        if (!isAlive(a)) return;
        lastNavElapsedMs = SystemClock.elapsedRealtime();
        try {
            a.startActivityForResult(intent, reqCode);
            if (slide) slideForward(a);
        } catch (Throwable ignored) {}
    }

    public static ThemedDialog safeShow(Activity a, ThemedDialog.Builder builder) {
        if (!isAlive(a) || builder == null) return null;
        try {
            return builder.show();
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static boolean safeShow(Activity a, ThemedDialog dlg) {
        if (!isAlive(a) || dlg == null) return false;
        try {
            dlg.show();
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static CheckBox checkBox(Context ctx, VaultTheme t, int resId, boolean checked) {
        return checkBox(ctx, t, ctx.getString(resId), checked);
    }

    public static CheckBox checkBox(Context ctx, VaultTheme t, String label, boolean checked) {
        CheckBox cb = new CheckBox(ctx);
        cb.setText(label);
        cb.setTextColor(t.text);
        cb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        cb.setMinHeight(dp(ctx, 44));
        cb.setPadding(dp(ctx, 8), dp(ctx, 4), dp(ctx, 4), dp(ctx, 4));
        cb.setButtonTintList(new ColorStateList(
                new int[][]{
                        new int[]{android.R.attr.state_checked},
                        new int[]{}
                },
                new int[]{t.accent, t.textDim}
        ));
        cb.setChecked(checked);
        return cb;
    }

    public static RadioButton radioButton(Context ctx, VaultTheme t, int id, int resId) {
        RadioButton rb = new RadioButton(ctx);
        rb.setId(id);
        rb.setText(resId);
        rb.setTextColor(t.text);
        rb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        rb.setMinHeight(dp(ctx, 44));
        rb.setPadding(dp(ctx, 8), dp(ctx, 4), dp(ctx, 4), dp(ctx, 4));
        rb.setButtonTintList(new ColorStateList(
                new int[][]{
                        new int[]{android.R.attr.state_checked},
                        new int[]{}
                },
                new int[]{t.accent, t.textDim}
        ));
        return rb;
    }

    /**
     * Reusable themed dropdown selector replacing Android Spinner (fixes invisible light text & black popups).
     */
    public static final class SelectorField extends LinearLayout {
        private final String[] options;
        private final TextView tvValue;
        private int selectedIndex;
        private ChoiceCallback listener;

        public SelectorField(final Activity a, final VaultTheme t, final String[] options,
                             int initial, final ChoiceCallback cb) {
            this(a, t, "", options, initial, cb);
        }

        public SelectorField(final Activity a, final VaultTheme t, final String dialogTitle,
                             final String[] options, int initial, final ChoiceCallback cb) {
            super(a);
            this.options = options;
            this.selectedIndex = (initial >= 0 && initial < options.length) ? initial : 0;
            this.listener = cb;
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setMinimumHeight(dp(a, 48));
            setPadding(dp(a, 14), dp(a, 11), dp(a, 12), dp(a, 11));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(t.surfaceAlt);
            bg.setCornerRadius(dp(a, 12));
            bg.setStroke(Math.max(1, dp(a, 1)), t.border);
            setBackground(new RippleDrawable(
                    ColorStateList.valueOf(VaultTheme.withAlpha(t.accent, 42)), bg, bg));

            tvValue = text(a, options.length > 0 ? options[selectedIndex] : "", 14f, t.text, false);
            tvValue.setSingleLine(true);
            tvValue.setEllipsize(TextUtils.TruncateAt.END);
            addView(tvValue, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            VectorIconView chev = new VectorIconView(a, VectorIconView.ICON_CHEVRON_DOWN, t.accent);
            LayoutParams clp = new LayoutParams(dp(a, 18), dp(a, 18));
            clp.leftMargin = dp(a, 8);
            addView(chev, clp);

            setOnClickListener(v -> {
                if (!isAlive(a)) return;
                choiceDialog(a, t, dialogTitle == null ? "" : dialogTitle, options, selectedIndex, idx -> {
                    setSelection(idx, true);
                });
            });
        }

        public int getSelectedIndex() { return selectedIndex; }

        public void setSelection(int idx, boolean notify) {
            if (idx < 0 || idx >= options.length) return;
            boolean changed = idx != selectedIndex;
            selectedIndex = idx;
            tvValue.setText(options[idx]);
            if (notify && changed && listener != null) listener.onChoice(idx);
        }

        public void setOnChoiceListener(ChoiceCallback cb) { this.listener = cb; }
    }

    public static SelectorField selectorField(Activity a, VaultTheme t, String[] options,
                                              int initial, ChoiceCallback cb) {
        return new SelectorField(a, t, "", options, initial, cb);
    }

    public static SelectorField selectorField(Activity a, VaultTheme t, String dialogTitle,
                                              String[] options, int initial, ChoiceCallback cb) {
        return new SelectorField(a, t, dialogTitle, options, initial, cb);
    }

    public static void tintPickerDialog(final android.app.AlertDialog dlg, final VaultTheme t) {
        dlg.setOnShowListener(d -> {
            Button pos = dlg.getButton(DialogInterface.BUTTON_POSITIVE);
            Button neg = dlg.getButton(DialogInterface.BUTTON_NEGATIVE);
            Button neu = dlg.getButton(DialogInterface.BUTTON_NEUTRAL);
            if (pos != null) pos.setTextColor(t.accent);
            if (neg != null) neg.setTextColor(t.textDim);
            if (neu != null) neu.setTextColor(t.textDim);
        });
    }

    public static void styleSwitch(Switch sw, VaultTheme t) {
        sw.setThumbTintList(new ColorStateList(
                new int[][]{
                        new int[]{android.R.attr.state_checked},
                        new int[]{}
                },
                new int[]{t.accent, t.isDark ? 0xFF94A3B8 : 0xFF6B7B8E}
        ));
        sw.setTrackTintList(new ColorStateList(
                new int[][]{
                        new int[]{android.R.attr.state_checked},
                        new int[]{}
                },
                new int[]{VaultTheme.withAlpha(t.accent, 110), t.border}
        ));
    }

    public static Context wrapLocale(Context base) {
        try {
            String lang = AppPrefs.getLanguage(base);
            Locale loc;
            if (lang == null || lang.isEmpty() || "system".equals(lang)) {
                Configuration sysCfg = Resources.getSystem().getConfiguration();
                loc = Build.VERSION.SDK_INT >= 24 ? sysCfg.getLocales().get(0) : sysCfg.locale;
                if (loc == null) loc = Locale.getDefault();
            } else {
                loc = "pt-rBR".equals(lang) ? new Locale("pt", "BR") : new Locale(lang);
            }
            Locale.setDefault(loc);
            Configuration cfg = new Configuration(base.getResources().getConfiguration());
            cfg.setLocale(loc);
            return base.createConfigurationContext(cfg);
        } catch (Throwable e) {
            return base;
        }
    }

    public static String displayGroupName(Context ctx, KdbxDatabase db, XmlNode group) {
        if (group == null) return ctx.getString(R.string.label_group_fallback);
        if (db != null) {
            if (group == db.getRootGroup()) return ctx.getString(R.string.label_root);
            String uuid = group.childText("UUID", "");
            String rawName = group.childText("Name", "");
            String rbUuid = db.getRecycleBinUuid();
            if ((rbUuid != null && rbUuid.equals(uuid))
                    || "Recycle Bin".equalsIgnoreCase(rawName)
                    || "Lixeira".equalsIgnoreCase(rawName)) {
                return ctx.getString(R.string.label_recycle_bin);
            }
            String tplUuid = db.getTemplatesGroupUuid();
            if ((tplUuid != null && tplUuid.equals(uuid))
                    || "Templates".equalsIgnoreCase(rawName)
                    || "Modelos".equalsIgnoreCase(rawName)) {
                return ctx.getString(R.string.label_templates);
            }
            if (!rawName.isEmpty()) return rawName;
        } else {
            String rawName = group.childText("Name", "");
            if (!rawName.isEmpty()) return rawName;
        }
        return ctx.getString(R.string.label_group_fallback);
    }

    public static String displayEntryTitle(Context ctx, XmlNode entry) {
        String t = entry != null ? KdbxDatabase.getEntryString(entry, "Title") : "";
        return t.isEmpty() ? ctx.getString(R.string.label_untitled) : t;
    }

    /**
     * Always reads the live device clock so date/hour/minute match right now.
     */
    public static long expiryFromNow(int calendarField, int amount) {
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        cal.add(calendarField, amount);
        return cal.getTimeInMillis();
    }

    /**
     * Guards against corrupt/placeholder 1999/2099/2999 timestamps when opening pickers.
     */
    public static Calendar safeExpiryCalendar(long epochMs) {
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        if (epochMs > 0L) {
            Calendar probe = Calendar.getInstance();
            probe.setTimeInMillis(epochMs);
            int year = probe.get(Calendar.YEAR);
            if (year >= 2000 && year <= 2090) {
                return probe;
            }
        }
        cal.add(Calendar.MONTH, 1);
        return cal;
    }

    public static boolean isSaneExpiry(long epochMs) {
        if (epochMs <= 0L) return false;
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(epochMs);
        int year = c.get(Calendar.YEAR);
        return year >= 2000 && year <= 2090;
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
        View leading = null;
        if (showBack) {
            VectorIconView back = new VectorIconView(activity, VectorIconView.ICON_BACK, t.text);
            back.setPadding(dp(activity, 9), dp(activity, 9), dp(activity, 9), dp(activity, 9));
            back.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (isAlive(activity)) activity.onBackPressed();
                }
            });
            leading = back;
        }
        return topBarWithLeading(activity, t, title, leading, trailing);
    }

    public static LinearLayout topBarWithLeading(final Activity activity, VaultTheme t, String title,
                                                 View leading, View trailing) {
        LinearLayout bar = hbox(activity);
        bar.setMinimumHeight(dp(activity, 58));
        bar.setPadding(dp(activity, leading != null ? 8 : 18), dp(activity, 10), dp(activity, 10), dp(activity, 10));
        bar.setBackgroundColor(t.bg);
        if (leading != null) {
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(dp(activity, 44), dp(activity, 44));
            bp.rightMargin = dp(activity, 4);
            bar.addView(leading, bp);
        }
        TextView tv = text(activity, title, 18.5f, t.text, true);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tp.rightMargin = dp(activity, 6);
        bar.addView(tv, tp);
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
        tv.setLineSpacing(dp(ctx, 2), 1.15f);
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }

    public static TextView mono(Context ctx, String s, float sp, int color, boolean bold) {
        TextView tv = text(ctx, s, sp, color, bold);
        tv.setTypeface(Typeface.create(Typeface.MONOSPACE, bold ? Typeface.BOLD : Typeface.NORMAL));
        return tv;
    }

    public static TextView sectionLabel(Context ctx, VaultTheme t, String label) {
        TextView tv = mono(ctx, label.toUpperCase(Locale.US), 11, t.accent, true);
        tv.setLetterSpacing(0.10f);
        tv.setPadding(dp(ctx, 4), dp(ctx, 20), dp(ctx, 4), dp(ctx, 8));
        return tv;
    }

    public static EditText input(Context ctx, VaultTheme t, String hint, boolean monoFont) {
        EditText et = new EditText(ctx);
        et.setHint(hint);
        et.setHintTextColor(t.textDim);
        et.setTextColor(t.text);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        et.setBackground(t.inputBg(ctx, 12));
        et.setMinimumHeight(dp(ctx, 48));
        et.setPadding(dp(ctx, 14), dp(ctx, 12), dp(ctx, 14), dp(ctx, 12));
        et.setSingleLine(true);
        if (monoFont) et.setTypeface(Typeface.MONOSPACE);
        return et;
    }

    /**
     * Bounded multiline EditText (never grows past maxLines) with smart inner scroll inside ScrollView
     * plus a live right-edge scrollbar track & ▲/▼ position arrow indicator.
     */
    public static final class MultilineBox extends FrameLayout {
        private final EditText et;
        private final ScrollIndicatorView indicator;
        private float lastDownY = 0f;

        public MultilineBox(Context ctx, VaultTheme t, String hint, int minLines, int maxLines, boolean monoFont) {
            super(ctx);
            int safeMin = Math.max(1, minLines);
            int safeMax = Math.max(safeMin, maxLines);

            setBackground(t.inputBg(ctx, 12));
            setClipToOutline(true);

            et = new EditText(ctx);
            et.setHint(hint);
            et.setHintTextColor(t.textDim);
            et.setTextColor(t.text);
            et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
            et.setBackground(null);
            et.setPadding(dp(ctx, 14), dp(ctx, 12), dp(ctx, 26), dp(ctx, 12));
            et.setSingleLine(false);
            et.setHorizontallyScrolling(false);
            et.setMinLines(safeMin);
            et.setMaxLines(safeMax);
            et.setGravity(Gravity.TOP | Gravity.START);
            et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    | (monoFont ? InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS : InputType.TYPE_TEXT_FLAG_CAP_SENTENCES));
            et.setImeOptions(EditorInfo.IME_FLAG_NO_ENTER_ACTION);
            et.setVerticalScrollBarEnabled(false); // Replaced by custom crisp track + ▲/▼ arrow indicator
            et.setOverScrollMode(View.OVER_SCROLL_ALWAYS);
            if (monoFont) et.setTypeface(Typeface.MONOSPACE);

            addView(et, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            indicator = new ScrollIndicatorView(ctx, t, et);
            LayoutParams ilp = new LayoutParams(dp(ctx, 20), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END);
            ilp.topMargin = dp(ctx, 6);
            ilp.bottomMargin = dp(ctx, 6);
            ilp.rightMargin = dp(ctx, 3);
            indicator.setVisibility(View.GONE);
            addView(indicator, ilp);

            et.setOnTouchListener((v, ev) -> {
                boolean canUp = et.canScrollVertically(-1);
                boolean canDown = et.canScrollVertically(1);
                if (!canUp && !canDown) return false;
                switch (ev.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        lastDownY = ev.getY();
                        disallowAncestors(v, true);
                        break;
                    case MotionEvent.ACTION_MOVE: {
                        float dy = ev.getY() - lastDownY;
                        lastDownY = ev.getY();
                        boolean atEdgeLeaving = (dy > 2f && !canUp) || (dy < -2f && !canDown);
                        disallowAncestors(v, !atEdgeLeaving);
                        break;
                    }
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        disallowAncestors(v, false);
                        break;
                }
                return false;
            });

            et.setOnScrollChangeListener((v, scrollX, scrollY, oldScrollX, oldScrollY) -> indicator.sync());
            et.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
                @Override public void afterTextChanged(Editable s) { post(indicator::sync); }
            });
            et.addOnLayoutChangeListener((v, l, top, r, b, ol, ot, or, ob) -> indicator.sync());
        }

        public EditText editText() { return et; }

        @Override
        public void setEnabled(boolean enabled) {
            super.setEnabled(enabled);
            et.setEnabled(enabled);
            indicator.setEnabled(enabled);
        }

        public void refreshIndicator() {
            post(indicator::sync);
        }

        private static void disallowAncestors(View v, boolean disallow) {
            ViewParent p = v.getParent();
            int depth = 0;
            while (p != null && depth++ < 4) {
                p.requestDisallowInterceptTouchEvent(disallow);
                p = p.getParent();
            }
        }
    }

    private static final class ScrollIndicatorView extends View {
        private final VaultTheme t;
        private final EditText target;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path tri = new Path();
        private float frac = 0f;
        private float thumbRatio = 1f;
        private boolean canUp = false;
        private boolean canDown = false;

        ScrollIndicatorView(Context ctx, VaultTheme t, EditText target) {
            super(ctx);
            this.t = t;
            this.target = target;
            setClickable(true);
        }

        void sync() {
            Layout lay = target.getLayout();
            if (lay == null) {
                setVisibility(View.GONE);
                return;
            }
            int contentH = lay.getHeight();
            int viewH = target.getHeight() - target.getTotalPaddingTop() - target.getTotalPaddingBottom();
            if (viewH <= 0 || contentH <= viewH + 4) {
                setVisibility(View.GONE);
                return;
            }
            setVisibility(View.VISIBLE);
            int maxScroll = Math.max(1, contentH - viewH);
            frac = Math.max(0f, Math.min(1f, (float) target.getScrollY() / maxScroll));
            thumbRatio = Math.max(0.18f, Math.min(0.92f, (float) viewH / contentH));
            canUp = target.canScrollVertically(-1);
            canDown = target.canScrollVertically(1);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth();
            float h = getHeight();
            if (h < dp(getContext(), 28)) return;
            float cx = w * 0.5f;
            float arrowZone = dp(getContext(), 11);
            float arrowHalf = dp(getContext(), 3.4f);
            float arrowH = dp(getContext(), 3.6f);

            paint.setStyle(Paint.Style.FILL);
            // Top ▲ arrow (bright accent when scrollable up!)
            paint.setColor(canUp ? t.accent : VaultTheme.withAlpha(t.textDim, 85));
            tri.reset();
            tri.moveTo(cx, dp(getContext(), 2));
            tri.lineTo(cx - arrowHalf, dp(getContext(), 2) + arrowH);
            tri.lineTo(cx + arrowHalf, dp(getContext(), 2) + arrowH);
            tri.close();
            c.drawPath(tri, paint);

            // Bottom ▼ arrow (bright accent when scrollable down!)
            paint.setColor(canDown ? t.accent : VaultTheme.withAlpha(t.textDim, 85));
            tri.reset();
            tri.moveTo(cx, h - dp(getContext(), 2));
            tri.lineTo(cx - arrowHalf, h - dp(getContext(), 2) - arrowH);
            tri.lineTo(cx + arrowHalf, h - dp(getContext(), 2) - arrowH);
            tri.close();
            c.drawPath(tri, paint);

            // Rail track
            float trackTop = arrowZone;
            float trackBottom = h - arrowZone;
            float trackH = Math.max(dp(getContext(), 10), trackBottom - trackTop);
            float railHalf = dp(getContext(), 1.25f);
            paint.setColor(VaultTheme.withAlpha(t.border, t.isDark ? 190 : 210));
            c.drawRoundRect(cx - railHalf, trackTop, cx + railHalf, trackBottom, railHalf, railHalf, paint);

            // Live position thumb
            float thumbH = Math.max(dp(getContext(), 14), trackH * thumbRatio);
            float thumbTop = trackTop + (trackH - thumbH) * frac;
            float thumbHalf = dp(getContext(), 1.9f);
            paint.setColor(t.accent);
            c.drawRoundRect(cx - thumbHalf, thumbTop, cx + thumbHalf, thumbTop + thumbH, thumbHalf, thumbHalf, paint);
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
                Layout lay = target.getLayout();
                if (lay != null) {
                    int viewH = target.getHeight() - target.getTotalPaddingTop() - target.getTotalPaddingBottom();
                    int maxScroll = Math.max(0, lay.getHeight() - viewH);
                    int step = Math.max(dp(getContext(), 28), viewH / 2);
                    float y = ev.getY();
                    float h = getHeight();
                    if (y < h * 0.30f) {
                        target.scrollTo(0, Math.max(0, target.getScrollY() - step));
                    } else if (y > h * 0.70f) {
                        target.scrollTo(0, Math.min(maxScroll, target.getScrollY() + step));
                    } else {
                        float ratio = Math.max(0f, Math.min(1f, y / Math.max(1f, h)));
                        target.scrollTo(0, Math.round(maxScroll * ratio));
                    }
                    sync();
                }
                return true;
            }
            return super.onTouchEvent(ev);
        }
    }

    public static MultilineBox multilineField(Context ctx, VaultTheme t, String hint,
                                              int minLines, int maxLines, boolean monoFont) {
        return new MultilineBox(ctx, t, hint, minLines, maxLines, monoFont);
    }

    /**
     * Bounded multiline EditText fallback (capped height + internal scroll).
     */
    public static EditText multilineInput(Context ctx, VaultTheme t, String hint, int minLines, boolean monoFont) {
        int safeMin = Math.max(1, minLines);
        int safeMax = Math.max(safeMin + 2, 5);
        EditText et = new EditText(ctx);
        et.setHint(hint);
        et.setHintTextColor(t.textDim);
        et.setTextColor(t.text);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        et.setBackground(t.inputBg(ctx, 12));
        et.setPadding(dp(ctx, 14), dp(ctx, 12), dp(ctx, 14), dp(ctx, 12));
        et.setSingleLine(false);
        et.setHorizontallyScrolling(false);
        et.setMinLines(safeMin);
        et.setMaxLines(safeMax);
        et.setVerticalScrollBarEnabled(true);
        et.setScrollbarFadingEnabled(false);
        et.setOverScrollMode(View.OVER_SCROLL_ALWAYS);
        et.setGravity(Gravity.TOP | Gravity.START);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | (monoFont ? InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS : InputType.TYPE_TEXT_FLAG_CAP_SENTENCES));
        et.setImeOptions(EditorInfo.IME_FLAG_NO_ENTER_ACTION);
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
        b.setPadding(dp(ctx, 18), dp(ctx, 11), dp(ctx, 18), dp(ctx, 11));
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(false);
        b.setMaxLines(2);
        return b;
    }

    public static Button secondaryBtn(Context ctx, VaultTheme t, String label) {
        Button b = new Button(ctx);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(t.text);
        b.setBackground(t.secondaryBtnBg(ctx, 12));
        b.setStateListAnimator(null);
        b.setMinimumHeight(dp(ctx, 46));
        b.setPadding(dp(ctx, 14), dp(ctx, 10), dp(ctx, 14), dp(ctx, 10));
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(false);
        b.setMaxLines(2);
        return b;
    }

    public static LinearLayout card(Context ctx, VaultTheme t, boolean clickable) {
        LinearLayout ll = vbox(ctx);
        ll.setBackground(clickable ? t.cardBg(ctx, 14) : t.staticCardBg(ctx, 14));
        ll.setPadding(dp(ctx, 16), dp(ctx, 14), dp(ctx, 16), dp(ctx, 14));
        return ll;
    }

    public static View iconButton(Context ctx, int icon, int color, int sizeDp, View.OnClickListener onClick) {
        FrameLayout box = new FrameLayout(ctx);
        int hit = Math.max(sizeDp, 38);
        VectorIconView iv = new VectorIconView(ctx, icon, color);
        int pad = dp(ctx, hit * 0.23f);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(ctx, hit), dp(ctx, hit), Gravity.CENTER);
        iv.setPadding(pad, pad, pad, pad);
        box.addView(iv, lp);
        if (onClick != null) box.setOnClickListener(onClick);
        return box;
    }

    public static final String GROUPABLE_ROW_TAG = "lytso_group_row";
    public static final String GROUPABLE_ICON_ROW_TAG = "lytso_group_icon_row";

    public static View iconBadge(Context ctx, VaultTheme t, int icon, int color) {
        int c = color == 0 ? t.accent : color;
        FrameLayout badge = new FrameLayout(ctx);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(VaultTheme.withAlpha(c, t.isDark ? 36 : 24));
        bg.setCornerRadius(dp(ctx, 10));
        badge.setBackground(bg);
        VectorIconView iv = new VectorIconView(ctx, icon, c);
        badge.addView(iv, new FrameLayout.LayoutParams(dp(ctx, 19), dp(ctx, 19), Gravity.CENTER));
        return badge;
    }

    /**
     * Groups consecutive Settings rows into single calm Inset Grouped cards (Gestalt common region),
     * cutting border noise while keeping crisp inset hairline dividers aligned beneath row text.
     */
    public static void groupConsecutiveRows(LinearLayout container, VaultTheme t) {
        int i = 0;
        while (i < container.getChildCount()) {
            View child = container.getChildAt(i);
            Object tag = child.getTag();
            boolean isGroupable = GROUPABLE_ROW_TAG.equals(tag) || GROUPABLE_ICON_ROW_TAG.equals(tag);
            if (!isGroupable) {
                i++;
                continue;
            }
            int start = i;
            int end = i;
            while (end < container.getChildCount()) {
                Object t2 = container.getChildAt(end).getTag();
                if (!GROUPABLE_ROW_TAG.equals(t2) && !GROUPABLE_ICON_ROW_TAG.equals(t2)) break;
                end++;
            }
            LinearLayout group = vbox(container.getContext());
            GradientDrawable gBg = new GradientDrawable();
            gBg.setColor(t.surface);
            gBg.setCornerRadius(dp(container.getContext(), 16));
            gBg.setStroke(Math.max(1, dp(container.getContext(), 1)), t.border);
            group.setBackground(gBg);
            group.setClipToOutline(true);

            java.util.ArrayList<View> pulled = new java.util.ArrayList<View>();
            for (int k = start; k < end; k++) pulled.add(container.getChildAt(k));
            for (int k = end - 1; k >= start; k--) container.removeViewAt(k);

            for (int k = 0; k < pulled.size(); k++) {
                View r = pulled.get(k);
                boolean hasIcon = GROUPABLE_ICON_ROW_TAG.equals(r.getTag());
                if (k > 0) {
                    View div = new View(container.getContext());
                    div.setBackgroundColor(VaultTheme.withAlpha(t.border, t.isDark ? 160 : 190));
                    LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(container.getContext(), 0.75f)));
                    dlp.leftMargin = dp(container.getContext(), hasIcon ? 66 : 16);
                    group.addView(div, dlp);
                }
                // Strip individual outer card frame; keep crisp flat ripple inside grouped card
                GradientDrawable mask = new GradientDrawable();
                mask.setColor(Color.WHITE);
                r.setBackground(r.isClickable()
                        ? new RippleDrawable(ColorStateList.valueOf(VaultTheme.withAlpha(t.accent, 36)), null, mask)
                        : null);
                r.setPadding(dp(container.getContext(), 16), dp(container.getContext(), 13),
                        dp(container.getContext(), 16), dp(container.getContext(), 13));
                group.addView(r, matchWrap(0, 0));
            }
            LinearLayout.LayoutParams glp = matchWrap(0, dp(container.getContext(), 12));
            container.addView(group, start, glp);
            i = start + 1;
        }
    }

    public static LinearLayout switchRow(Context ctx, VaultTheme t, String title, String subtitle,
                                         boolean checked, final BoolCallback onChange) {
        LinearLayout card = card(ctx, t, true);
        card.setTag(GROUPABLE_ROW_TAG);
        card.setMinimumHeight(dp(ctx, 56));
        card.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout row = hbox(ctx);
        LinearLayout txt = vbox(ctx);
        txt.addView(text(ctx, title, 14.5f, t.text, true));
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView sub = text(ctx, subtitle, 12f, t.textDim, false);
            sub.setPadding(0, dp(ctx, 3), 0, 0);
            txt.addView(sub);
        }
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tp.rightMargin = dp(ctx, 12);
        row.addView(txt, tp);
        final Switch sw = new Switch(ctx);
        styleSwitch(sw, t);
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
        card.setLayoutParams(matchWrap(0, dp(ctx, 10)));
        return card;
    }

    public static LinearLayout actionRow(Context ctx, VaultTheme t, int icon, String title,
                                         String subtitle, int tint, View.OnClickListener onClick) {
        LinearLayout card = card(ctx, t, onClick != null);
        card.setTag(icon > 0 ? GROUPABLE_ICON_ROW_TAG : GROUPABLE_ROW_TAG);
        card.setMinimumHeight(dp(ctx, 58));
        card.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout row = hbox(ctx);
        if (icon > 0) {
            View badge = iconBadge(ctx, t, icon, tint);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(ctx, 36), dp(ctx, 36));
            lp.rightMargin = dp(ctx, 14);
            row.addView(badge, lp);
        }
        LinearLayout txt = vbox(ctx);
        TextView tvTitle = text(ctx, title, 14.5f, t.text, true);
        tvTitle.setEllipsize(TextUtils.TruncateAt.END);
        txt.addView(tvTitle);
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView sub = text(ctx, subtitle, 12f, t.textDim, false);
            sub.setPadding(0, dp(ctx, 2), 0, 0);
            sub.setMaxLines(2);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            txt.addView(sub);
        }
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tp.rightMargin = dp(ctx, 10);
        row.addView(txt, tp);
        if (onClick != null) {
            row.addView(new VectorIconView(ctx, VectorIconView.ICON_CHEVRON, t.textDim),
                    new LinearLayout.LayoutParams(dp(ctx, 16), dp(ctx, 16)));
            card.setOnClickListener(onClick);
        }
        card.addView(row);
        card.setLayoutParams(matchWrap(0, dp(ctx, 10)));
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

    public static ThemedDialog.Builder dialog(Context ctx, VaultTheme t) {
        return new ThemedDialog.Builder(ctx, t);
    }

    public static void textDialog(Activity a, VaultTheme t, String title, String initial,
                                  boolean multiline, boolean password, final TextCallback cb) {
        if (!isAlive(a)) return;
        final EditText et;
        View fieldView;
        if (multiline) {
            MultilineBox mb = multilineField(a, t, "", 3, 6, false);
            et = mb.editText();
            fieldView = mb;
        } else {
            et = input(a, t, "", password);
            if (password) {
                et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            }
            fieldView = et;
        }
        if (initial != null) {
            et.setText(initial);
            et.setSelection(initial.length());
        }
        LinearLayout wrap = vbox(a);
        int p = dp(a, 20);
        wrap.setPadding(p, dp(a, 14), p, dp(a, 6));
        wrap.addView(fieldView);
        safeShow(a, dialog(a, t).setTitle(title).setView(wrap)
                .setPositiveButton(R.string.btn_save, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        cb.onText(et.getText().toString());
                    }
                })
                .setNegativeButton(R.string.btn_cancel, null));
    }

    public static void numberDialog(Activity a, VaultTheme t, String title, String hint,
                                    long initial, final NumberCallback cb) {
        if (!isAlive(a)) return;
        final EditText et = input(a, t, hint == null ? "" : hint, true);
        et.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED);
        et.setText(String.valueOf(initial));
        et.setSelection(et.getText().length());
        LinearLayout wrap = vbox(a);
        int p = dp(a, 20);
        wrap.setPadding(p, dp(a, 14), p, dp(a, 6));
        wrap.addView(et);
        safeShow(a, dialog(a, t).setTitle(title).setView(wrap)
                .setPositiveButton(R.string.btn_save, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        try { cb.onNumber(Long.parseLong(et.getText().toString().trim())); }
                        catch (Throwable ignored) {}
                    }
                })
                .setNegativeButton(R.string.btn_cancel, null));
    }

    public static void choiceDialog(Activity a, VaultTheme t, String title, String[] options,
                                    int selected, final ChoiceCallback cb) {
        if (!isAlive(a)) return;
        safeShow(a, dialog(a, t).setTitle(title)
                .setSingleChoiceItems(options, selected, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        d.dismiss();
                        cb.onChoice(which);
                    }
                })
                .setNegativeButton(R.string.btn_cancel, null));
    }

    public static void durationDialog(Activity a, VaultTheme t, String title, int currentSec,
                                      final NumberCallback cb) {
        final int[] secs = { 0, 15, 30, 60, 120, 300, 900, 1800, 3600, 28800 };
        final String[] labels = {
            a.getString(R.string.dur_never), "15s", "30s", "1 min", "2 min",
            "5 min", "15 min", "30 min", "1 h", "8 h"
        };
        int sel = 0;
        for (int i = 0; i < secs.length; i++) if (secs[i] == currentSec) sel = i;
        choiceDialog(a, t, title, labels, sel, new ChoiceCallback() {
            @Override public void onChoice(int index) { cb.onNumber(secs[index]); }
        });
    }

    public static void blocklistDialog(Activity a, VaultTheme t, String title, String hint,
                                       Set<String> current, final SetCallback cb) {
        StringBuilder sb = new StringBuilder();
        for (String item : current) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(item);
        }
        textDialog(a, t, title, sb.toString(), true, false, new TextCallback() {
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

    public static View swatchPreview(Context ctx, VaultTheme previewTheme, int sizeDp) {
        LinearLayout row = hbox(ctx);
        int[] cols = { previewTheme.bg, previewTheme.surfaceAlt, previewTheme.accent };
        int sz = dp(ctx, sizeDp);
        for (int i = 0; i < cols.length; i++) {
            View dot = new View(ctx);
            GradientDrawable gd = new GradientDrawable();
            gd.setShape(GradientDrawable.OVAL);
            gd.setColor(cols[i]);
            gd.setStroke(Math.max(1, dp(ctx, 1)), previewTheme.border);
            dot.setBackground(gd);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(sz, sz);
            if (i > 0) lp.leftMargin = -dp(ctx, sizeDp * 0.25f);
            row.addView(dot, lp);
        }
        return row;
    }

    public static void themePickerDialog(final Activity a, final VaultTheme current, final ChoiceCallback cb) {
        if (!isAlive(a) || !allowDialog()) return;
        final int activeIdx = AppPrefs.getThemeIndex(a);
        LinearLayout list = vbox(a);
        int p = dp(a, 14);
        list.setPadding(p, dp(a, 4), p, dp(a, 12));
        final ThemedDialog[] hold = new ThemedDialog[1];
        for (int i = 0; i < VaultTheme.THEME_NAME_RES.length; i++) {
            final int idx = i;
            boolean sel = i == activeIdx;
            VaultTheme pt = VaultTheme.preview(i, current.isDark);
            LinearLayout row = hbox(a);
            row.setMinimumHeight(dp(a, 54));
            row.setPadding(dp(a, 14), dp(a, 10), dp(a, 14), dp(a, 10));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(sel ? current.accentSoft : current.surfaceAlt);
            bg.setCornerRadius(dp(a, 14));
            bg.setStroke(Math.max(1, dp(a, sel ? 1.5f : 1f)), sel ? current.accent : current.border);
            row.setBackground(new RippleDrawable(
                    ColorStateList.valueOf(VaultTheme.withAlpha(pt.accent, 50)), bg, bg));

            row.addView(swatchPreview(a, pt, 18));
            TextView tv = text(a, a.getString(VaultTheme.THEME_NAME_RES[i]), 14f,
                    sel ? current.accent : current.text, sel);
            tv.setPadding(dp(a, 12), 0, dp(a, 8), 0);
            row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (sel) {
                row.addView(new VectorIconView(a, VectorIconView.ICON_CHECK, current.accent),
                        new LinearLayout.LayoutParams(dp(a, 20), dp(a, 20)));
            }
            row.setOnClickListener(v -> {
                if (hold[0] != null) hold[0].dismiss();
                cb.onChoice(idx);
            });
            list.addView(row, matchWrap(0, dp(a, 8)));
        }
        hold[0] = safeShow(a, dialog(a, current)
                .setTitle(R.string.cat_theme)
                .setView(list)
                .setNegativeButton(R.string.btn_cancel, null));
    }

    public static void showDatePicker(Activity a, VaultTheme t, java.util.Calendar cal,
                                      DatePickerDialog.OnDateSetListener listener) {
        if (!isAlive(a)) return;
        DatePickerDialog dlg = new DatePickerDialog(a, t.dialogTheme(), listener,
                cal.get(java.util.Calendar.YEAR),
                cal.get(java.util.Calendar.MONTH),
                cal.get(java.util.Calendar.DAY_OF_MONTH));
        tintPickerDialog(dlg, t);
        try { dlg.show(); } catch (Throwable ignored) {}
    }

    public static void showTimePicker(Activity a, VaultTheme t, java.util.Calendar cal,
                                      TimePickerDialog.OnTimeSetListener listener) {
        if (!isAlive(a)) return;
        TimePickerDialog dlg = new TimePickerDialog(a, t.dialogTheme(), listener,
                cal.get(java.util.Calendar.HOUR_OF_DAY),
                cal.get(java.util.Calendar.MINUTE), true);
        tintPickerDialog(dlg, t);
        try { dlg.show(); } catch (Throwable ignored) {}
    }

    public static LinearLayout.LayoutParams matchWrap(int topPx, int bottomPx) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = topPx;
        lp.bottomMargin = bottomPx;
        return lp;
    }

    public static void slideForward(Activity a) {
        a.overridePendingTransition(R.anim.slide_in_right, R.anim.slide_out_left);
    }

    public static void slideBack(Activity a) {
        a.overridePendingTransition(R.anim.slide_in_left, R.anim.slide_out_right);
    }

    /**
     * Clean modal overlay so loading NEVER wedges between buttons or shifts layout!
     */
    public static final class ProgressOverlay {
        private final FrameLayout overlay;
        private final TextView tvTitle;
        private final TextView tvSub;

        public ProgressOverlay(Context ctx, VaultTheme t) {
            overlay = new FrameLayout(ctx);
            overlay.setBackgroundColor(Color.argb(180, 4, 7, 14));
            overlay.setClickable(true);
            overlay.setFocusable(true);
            overlay.setVisibility(View.GONE);

            LinearLayout box = card(ctx, t, false);
            box.setGravity(Gravity.CENTER_HORIZONTAL);
            int p = dp(ctx, 26);
            box.setPadding(p, p, p, p);

            ProgressBar pb = new ProgressBar(ctx);
            pb.setIndeterminateTintList(ColorStateList.valueOf(t.accent));
            box.addView(pb, new LinearLayout.LayoutParams(dp(ctx, 38), dp(ctx, 38)));

            tvTitle = text(ctx, "", 15.5f, t.text, true);
            tvTitle.setGravity(Gravity.CENTER);
            box.addView(tvTitle, matchWrap(dp(ctx, 16), dp(ctx, 6)));

            tvSub = mono(ctx, "", 11.5f, t.textDim, false);
            tvSub.setGravity(Gravity.CENTER);
            box.addView(tvSub);

            FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(
                    dp(ctx, 270), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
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
