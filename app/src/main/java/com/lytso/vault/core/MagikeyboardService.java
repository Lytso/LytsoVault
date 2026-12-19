/*
 * Copyright 2026 Lytso.
 * Copyright 2019-2026 Jeremy Jamet / Kunzisoft (Magikeyboard parity).
 * GPL-3.0-or-later — Part of LytsoVault.
 * Pure zero-bloat native InputMethodService for one-tap credential & OTP typing.
 */
package com.lytso.vault.core;

import android.content.Context;
import android.content.Intent;
import android.inputmethodservice.InputMethodService;
import android.media.AudioManager;
import android.os.Build;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lytso.vault.R;
import com.lytso.vault.ui.MainActivity;
import com.lytso.vault.ui.UiKit;
import com.lytso.vault.ui.VaultTheme;

import java.util.List;

public final class MagikeyboardService extends InputMethodService {
    private LinearLayout fieldsRow;
    private TextView headerTitle;
    private VaultTheme theme;
    private boolean showSecrets = false;

    @Override
    public View onCreateInputView() {
        theme = VaultTheme.resolve(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(theme.bg);
        int pad = UiKit.dp(this, 10);
        root.setPadding(pad, pad, pad, pad + UiKit.dp(this, 6));

        // Top action strip: Entry title | Reveal | Vault | Lock | Back to IME
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        headerTitle = UiKit.mono(this, "", 11.5f, theme.accent, true);
        top.addView(headerTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        top.addView(miniBtn(showSecrets ? "HIDE" : "SHOW", theme.textDim, new View.OnClickListener() {
            @Override public void onClick(View v) {
                feedback(v);
                showSecrets = !showSecrets;
                ((Button) v).setText(showSecrets ? "HIDE" : "SHOW");
                populateFields();
            }
        }));
        top.addView(miniBtn("VAULT", theme.accent, new View.OnClickListener() {
            @Override public void onClick(View v) {
                feedback(v);
                Intent i = new Intent(MagikeyboardService.this, MainActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
                if (AppPrefs.isKbPrevSearch(MagikeyboardService.this)) switchPrevIme();
            }
        }));
        top.addView(miniBtn("LOCK", theme.danger, new View.OnClickListener() {
            @Override public void onClick(View v) {
                feedback(v);
                VaultSession.lock();
                populateFields();
                if (AppPrefs.isKbPrevLock(MagikeyboardService.this)) switchPrevIme();
            }
        }));
        top.addView(miniBtn("ABC", theme.secondary, new View.OnClickListener() {
            @Override public void onClick(View v) {
                feedback(v);
                switchPrevIme();
            }
        }));
        root.addView(top, UiKit.matchWrap(0, UiKit.dp(this, 8)));

        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        fieldsRow = new LinearLayout(this);
        fieldsRow.setOrientation(LinearLayout.HORIZONTAL);
        hsv.addView(fieldsRow);
        root.addView(hsv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 56)));

        // Utility key row: Tab | Backspace | Clear | Enter/Go
        LinearLayout util = new LinearLayout(this);
        util.setOrientation(LinearLayout.HORIZONTAL);
        util.setPadding(0, UiKit.dp(this, 8), 0, 0);
        util.addView(flexKey("TAB", new View.OnClickListener() {
            @Override public void onClick(View v) { feedback(v); sendKey(KeyEvent.KEYCODE_TAB); }
        }));
        util.addView(flexKey("DEL", new View.OnClickListener() {
            @Override public void onClick(View v) { feedback(v); sendKey(KeyEvent.KEYCODE_DEL); }
        }));
        util.addView(flexKey("CLEAR", new View.OnClickListener() {
            @Override public void onClick(View v) {
                feedback(v);
                InputConnection ic = getCurrentInputConnection();
                if (ic != null) {
                    ic.performContextMenuAction(android.R.id.selectAll);
                    ic.commitText("", 1);
                }
            }
        }));
        util.addView(flexKey("ENTER", new View.OnClickListener() {
            @Override public void onClick(View v) { feedback(v); sendKey(KeyEvent.KEYCODE_ENTER); }
        }));
        root.addView(util);

        populateFields();
        return root;
    }

    @Override
    public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        populateFields();
    }

    private void populateFields() {
        if (fieldsRow == null || headerTitle == null) return;
        fieldsRow.removeAllViews();
        String title = KeyboardEntryHolder.activeTitle;
        List<KeyboardEntryHolder.FieldItem> fields = KeyboardEntryHolder.activeFields;
        if (title.isEmpty() || fields.isEmpty()) {
            headerTitle.setText(getString(R.string.app_name) + " • " + getString(R.string.kb_empty));
            TextView hint = UiKit.text(this, getString(R.string.kb_pick_hint), 12.5f, theme.textDim, false);
            hint.setPadding(UiKit.dp(this, 10), UiKit.dp(this, 12), UiKit.dp(this, 10), UiKit.dp(this, 12));
            fieldsRow.addView(hint);
            return;
        }
        headerTitle.setText(title);
        for (final KeyboardEntryHolder.FieldItem f : fields) {
            Button b = new Button(this);
            b.setAllCaps(false);
            String preview = (f.secret && !showSecrets) ? "••••••" :
                    (f.value.length() > 14 ? f.value.substring(0, 14) + "…" : f.value);
            b.setText(f.label + "\n" + preview);
            b.setTextSize(11f);
            b.setTextColor(f.secret ? theme.accent : theme.text);
            b.setBackground(theme.cardBg(this, 8));
            int p = UiKit.dp(this, 10);
            b.setPadding(p, UiKit.dp(this, 6), p, UiKit.dp(this, 6));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT);
            lp.rightMargin = UiKit.dp(this, 8);
            b.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    feedback(v);
                    InputConnection ic = getCurrentInputConnection();
                    if (ic != null) {
                        ic.commitText(f.value, 1);
                        if (AppPrefs.isKbAutoGo(MagikeyboardService.this) && "PASS".equals(f.label)) {
                            sendKey(KeyEvent.KEYCODE_ENTER);
                            if (AppPrefs.isKbPrevFillIn(MagikeyboardService.this)) switchPrevIme();
                        }
                    }
                }
            });
            fieldsRow.addView(b, lp);
        }
    }

    private Button miniBtn(String label, int color, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(10f);
        b.setTextColor(color);
        b.setBackground(theme.cardBg(this, 6));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setPadding(UiKit.dp(this, 8), UiKit.dp(this, 5), UiKit.dp(this, 8), UiKit.dp(this, 5));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = UiKit.dp(this, 4);
        b.setLayoutParams(lp);
        b.setOnClickListener(l);
        return b;
    }

    private Button flexKey(String label, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(11f);
        b.setTextColor(theme.text);
        b.setBackground(theme.cardBg(this, 6));
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setPadding(0, UiKit.dp(this, 10), 0, UiKit.dp(this, 10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.rightMargin = UiKit.dp(this, 6);
        b.setLayoutParams(lp);
        b.setOnClickListener(l);
        return b;
    }

    private void sendKey(int keyCode) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        ic.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, keyCode));
        ic.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, keyCode));
    }

    private void feedback(View v) {
        if (AppPrefs.isKbVibrate(this)) {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        }
        if (AppPrefs.isKbSound(this)) {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (am != null) am.playSoundEffect(AudioManager.FX_KEYPRESS_STANDARD);
        }
    }

    private void switchPrevIme() {
        try {
            if (Build.VERSION.SDK_INT >= 28) {
                if (switchToPreviousInputMethod()) return;
            }
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.showInputMethodPicker();
        } catch (Throwable ignored) {}
    }
}
