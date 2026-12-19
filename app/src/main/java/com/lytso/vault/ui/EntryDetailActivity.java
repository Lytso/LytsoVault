/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * Entry detail screen: colorized monospace password, live TOTP ring, custom fields, history restore.
 */
package com.lytso.vault.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.lytso.vault.R;
import com.lytso.vault.core.AppPrefs;
import com.lytso.vault.core.ClipboardGuard;
import com.lytso.vault.core.VaultSession;
import com.lytso.vault.crypto.PasswordGenerator;
import com.lytso.vault.crypto.Totp;
import com.lytso.vault.kdbx.KdbxDatabase;
import com.lytso.vault.kdbx.XmlNode;

import java.text.DateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public final class EntryDetailActivity extends Activity {
    public static final String EXTRA_UUID = "entry_uuid";

    private VaultTheme theme;
    private String entryUuid;
    private boolean showPassword = false;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView tvTotpCode;
    private TotpRingView totpRing;
    private Totp activeTotp;
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (activeTotp != null && tvTotpCode != null && totpRing != null) {
                long sec = System.currentTimeMillis() / 1000L;
                tvTotpCode.setText(formatOtp(activeTotp.generate(sec)));
                totpRing.update(activeTotp.secondsRemaining(sec), activeTotp.period);
                handler.postDelayed(this, 1000L);
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        entryUuid = getIntent().getStringExtra(EXTRA_UUID);
        if (!VaultSession.isUnlocked() || entryUuid == null) { finish(); return; }
        buildUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (VaultSession.checkTimeoutAndLock(this) || !VaultSession.isUnlocked()) { finish(); return; }
        VaultSession.touch();
        buildUi();
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(tick);
    }

    private void buildUi() {
        handler.removeCallbacks(tick);
        theme = VaultTheme.apply(this);
        final KdbxDatabase db = VaultSession.database;
        final XmlNode entry = db != null ? db.findEntryByUuid(entryUuid) : null;
        if (entry == null) { finish(); return; }

        LinearLayout root = UiKit.vbox(this);
        LinearLayout actions = UiKit.hbox(this);
        actions.addView(UiKit.iconButton(this, VectorIconView.ICON_EDIT, theme.accent, 36, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(EntryDetailActivity.this, EntryEditActivity.class);
                i.putExtra(EntryEditActivity.EXTRA_ENTRY_UUID, entryUuid);
                startActivity(i);
                UiKit.slideForward(EntryDetailActivity.this);
            }
        }));
        actions.addView(UiKit.iconButton(this, VectorIconView.ICON_TRASH, theme.danger, 36, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmDelete(db, entry);
            }
        }));
        String title = KdbxDatabase.getEntryString(entry, "Title");
        root.addView(UiKit.topBar(this, theme, title.isEmpty() ? "(untitled)" : title, true, actions));
        root.addView(UiKit.divider(this, theme));

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = UiKit.vbox(this);
        body.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 12), UiKit.dp(this, 16), UiKit.dp(this, 24));

        String user = KdbxDatabase.getEntryString(entry, "UserName");
        final String pass = KdbxDatabase.getEntryString(entry, "Password");
        final String url = KdbxDatabase.getEntryString(entry, "URL");
        String notes = KdbxDatabase.getEntryString(entry, "Notes");
        String tags = entry.childText("Tags", "");

        if (!user.isEmpty()) body.addView(fieldCard(getString(R.string.label_username), user, false, false, null));

        // Password card with colorized chars + entropy meter + show/copy
        LinearLayout pwCard = UiKit.card(this, theme, false);
        pwCard.addView(UiKit.mono(this, getString(R.string.label_password), 10f, theme.accent, true));
        LinearLayout pwRow = UiKit.hbox(this);
        final TextView tvPw = UiKit.mono(this, showPassword ? "" : mask(pass), 16, theme.text, true);
        if (showPassword) tvPw.setText(UiKit.colorizePassword(pass, theme));
        pwRow.addView(tvPw, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        pwRow.addView(UiKit.iconButton(this, VectorIconView.ICON_EYE, theme.textDim, 34, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showPassword = !showPassword;
                if (showPassword) tvPw.setText(UiKit.colorizePassword(pass, theme));
                else tvPw.setText(mask(pass));
            }
        }));
        pwRow.addView(UiKit.iconButton(this, VectorIconView.ICON_COPY, theme.accent, 34, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ClipboardGuard.copySensitive(EntryDetailActivity.this, getString(R.string.label_password), pass, true);
            }
        }));
        pwCard.addView(pwRow, UiKit.matchWrap(UiKit.dp(this, 6), UiKit.dp(this, 8)));
        int bits = PasswordGenerator.estimateEntropyBits(pass);
        EntropyBarView bar = new EntropyBarView(this, theme);
        bar.setBits(bits);
        pwCard.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 6)));
        pwCard.addView(UiKit.mono(this, getString(R.string.label_entropy, bits), 10f, theme.textDim, false),
                UiKit.matchWrap(UiKit.dp(this, 4), 0));
        body.addView(pwCard, UiKit.matchWrap(0, UiKit.dp(this, 10)));

        // Live TOTP card with Canvas countdown ring
        activeTotp = Totp.parse(KdbxDatabase.getTotpValue(entry));
        if (activeTotp != null) {
            LinearLayout otpCard = UiKit.card(this, theme, true);
            otpCard.addView(UiKit.mono(this, getString(R.string.label_totp), 10f, theme.accent, true));
            LinearLayout row = UiKit.hbox(this);
            long sec = System.currentTimeMillis() / 1000L;
            tvTotpCode = UiKit.mono(this, formatOtp(activeTotp.generate(sec)), 26, theme.text, true);
            tvTotpCode.setLetterSpacing(0.10f);
            row.addView(tvTotpCode, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            totpRing = new TotpRingView(this, theme);
            totpRing.update(activeTotp.secondsRemaining(sec), activeTotp.period);
            row.addView(totpRing, new LinearLayout.LayoutParams(UiKit.dp(this, 44), UiKit.dp(this, 44)));
            otpCard.addView(row, UiKit.matchWrap(UiKit.dp(this, 6), 0));
            otpCard.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    String code = activeTotp.generate(System.currentTimeMillis() / 1000L);
                    ClipboardGuard.copySensitive(EntryDetailActivity.this, "TOTP", code, true);
                }
            });
            body.addView(otpCard, UiKit.matchWrap(0, UiKit.dp(this, 10)));
            handler.postDelayed(tick, 1000L);
        }

        if (!url.isEmpty()) {
            body.addView(fieldCard(getString(R.string.label_url), url, false, false, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    try {
                        String u = url.startsWith("http") ? url : "https://" + url;
                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(u)));
                    } catch (Exception ignored) {}
                }
            }));
        }
        if (!notes.isEmpty()) body.addView(fieldCard(getString(R.string.label_notes), notes, false, false, null));
        if (!tags.isEmpty()) body.addView(fieldCard(getString(R.string.label_tags), tags, false, false, null));

        // Custom fields
        List<XmlNode> strings = entry.childrenNamed("String");
        boolean addedHeader = false;
        for (XmlNode s : strings) {
            String k = s.childText("Key", "");
            if ("Title".equals(k) || "UserName".equals(k) || "Password".equals(k)
                    || "URL".equals(k) || "Notes".equals(k)
                    || "otp".equals(k) || "TimeOtp-Secret-Base32".equals(k) || "TOTP Seed".equals(k)) continue;
            if (!addedHeader) {
                body.addView(UiKit.sectionLabel(this, theme, getString(R.string.label_custom_fields)));
                addedHeader = true;
            }
            XmlNode vNode = s.child("Value");
            String val = vNode != null ? vNode.text : "";
            boolean prot = vNode != null && vNode.isProtected();
            body.addView(fieldCard(k, val, prot, prot, null));
        }

        // Timestamps
        DateFormat df = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, Locale.getDefault());
        long modMs = db.getTimeEpochMs(entry, "LastModificationTime");
        long creMs = db.getTimeEpochMs(entry, "CreationTime");
        if (modMs > 0) body.addView(UiKit.mono(this, getString(R.string.label_modified, df.format(new Date(modMs))), 10.5f, theme.textDim, false));
        if (creMs > 0) body.addView(UiKit.mono(this, getString(R.string.label_created, df.format(new Date(creMs))), 10.5f, theme.textDim, false));

        // History
        XmlNode hist = entry.child("History");
        if (hist != null && !hist.childrenNamed("Entry").isEmpty()) {
            body.addView(UiKit.sectionLabel(this, theme, getString(R.string.label_history)));
            for (final XmlNode h : hist.childrenNamed("Entry")) {
                LinearLayout hCard = UiKit.card(this, theme, true);
                long hm = db.getTimeEpochMs(h, "LastModificationTime");
                hCard.addView(UiKit.mono(this, (hm > 0 ? df.format(new Date(hm)) : "—") + " • "
                        + KdbxDatabase.getEntryString(h, "Title"), 12, theme.text, false));
                hCard.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) { confirmRestoreHistory(db, entry, h); }
                });
                body.addView(hCard, UiKit.matchWrap(0, UiKit.dp(this, 6)));
            }
        }

        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        UiKit.attachRoot(this, root, theme);
    }

    private View fieldCard(final String label, final String value, final boolean masked,
                           final boolean sensitive, View.OnClickListener onTap) {
        LinearLayout card = UiKit.card(this, theme, onTap != null);
        card.addView(UiKit.mono(this, label.toUpperCase(Locale.US), 10f, theme.accent, true));
        LinearLayout row = UiKit.hbox(this);
        final TextView tv = UiKit.text(this, masked ? mask(value) : value, 14.5f, theme.text, false);
        row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (masked) {
            final boolean[] vis = {false};
            row.addView(UiKit.iconButton(this, VectorIconView.ICON_EYE, theme.textDim, 32, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    vis[0] = !vis[0];
                    tv.setText(vis[0] ? value : mask(value));
                }
            }));
        }
        row.addView(UiKit.iconButton(this, VectorIconView.ICON_COPY, theme.textDim, 32, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ClipboardGuard.copySensitive(EntryDetailActivity.this, label, value, sensitive);
            }
        }));
        card.addView(row, UiKit.matchWrap(UiKit.dp(this, 4), 0));
        if (onTap != null) card.setOnClickListener(onTap);
        card.setLayoutParams(UiKit.matchWrap(0, UiKit.dp(this, 10)));
        return card;
    }

    private void confirmDelete(final KdbxDatabase db, final XmlNode entry) {
        String title = KdbxDatabase.getEntryString(entry, "Title");
        new AlertDialog.Builder(this, theme.isDark ? android.R.style.Theme_DeviceDefault_Dialog_Alert : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                .setMessage(getString(R.string.label_delete_entry_confirm, title))
                .setPositiveButton(R.string.btn_delete, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        db.deleteEntry(entry, false);
                        if (AppPrefs.isAutoSave(EntryDetailActivity.this)) {
                            new Thread(new Runnable() {
                                @Override
                                public void run() {
                                    try { VaultSession.saveActive(EntryDetailActivity.this); } catch (Exception ignored) {}
                                }
                            }).start();
                        }
                        finish();
                        UiKit.slideBack(EntryDetailActivity.this);
                    }
                })
                .setNegativeButton(R.string.btn_cancel, null)
                .show();
    }

    private void confirmRestoreHistory(final KdbxDatabase db, final XmlNode entry, final XmlNode snapshot) {
        new AlertDialog.Builder(this, theme.isDark ? android.R.style.Theme_DeviceDefault_Dialog_Alert : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                .setMessage(R.string.label_history_restore_confirm)
                .setPositiveButton(R.string.btn_restore, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        db.pushHistory(entry);
                        XmlNode hist = entry.child("History");
                        entry.children.clear();
                        for (XmlNode c : snapshot.children) entry.children.add(c.deepCopy());
                        if (hist != null) entry.children.add(hist);
                        db.setTimeNow(entry, "LastModificationTime");
                        db.dirty = true;
                        buildUi();
                    }
                })
                .setNegativeButton(R.string.btn_cancel, null)
                .show();
    }

    private static String mask(String s) {
        if (s == null || s.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(s.length(), 18); i++) sb.append('•');
        return sb.toString();
    }

    private static String formatOtp(String code) {
        if (code.length() == 6) return code.substring(0, 3) + " " + code.substring(3);
        if (code.length() == 8) return code.substring(0, 4) + " " + code.substring(4);
        return code;
    }

    @Override
    public void onBackPressed() {
        finish();
        UiKit.slideBack(this);
    }
}
