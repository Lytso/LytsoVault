/*
 * Copyright 2026 Lytso.
 * Copyright 2019-2026 Jeremy Jamet / Kunzisoft (EntryFragment & EntryHistoryFragment parity).
 * GPL-3.0-or-later — Part of LytsoVault.
 * Full entry detail screen: User Verification (Biometric/PIN/Pattern) on reveal/copy/edit,
 * live TOTP/HOTP/Steam + counter + SetOtpDialog, attachments + ImageViewer, history, passkey metadata.
 */
package com.lytso.vault.ui;

import android.app.Activity;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.lytso.vault.R;
import com.lytso.vault.core.AppPrefs;
import com.lytso.vault.core.BiometricHelper;
import com.lytso.vault.core.ClipboardGuard;
import com.lytso.vault.core.KeyboardEntryHolder;
import com.lytso.vault.core.VaultSession;
import com.lytso.vault.crypto.PasswordGenerator;
import com.lytso.vault.crypto.Totp;
import com.lytso.vault.kdbx.KdbxDatabase;
import com.lytso.vault.kdbx.XmlNode;

import java.io.OutputStream;
import java.text.DateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public final class EntryDetailActivity extends Activity {
    public static final String EXTRA_UUID = "entry_uuid";
    private static final int REQ_EXPORT_ATT = 501;

    private VaultTheme theme;
    private String entryUuid;
    private boolean showPassword = false;
    private String pendingExportAtt;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView tvTotpCode;
    private TotpRingView totpRing;
    private Totp activeTotp;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (activeTotp != null && activeTotp.type == Totp.Type.TOTP && tvTotpCode != null && totpRing != null) {
                long sec = System.currentTimeMillis() / 1000L;
                tvTotpCode.setText(activeTotp.formatCode(activeTotp.safeGenerate(sec)));
                totpRing.update(activeTotp.secondsRemaining(sec), activeTotp.period);
                handler.postDelayed(this, 1000L);
            }
        }
    };

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(UiKit.wrapLocale(newBase));
    }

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

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(tick);
        BiometricHelper.onActivityDestroyed(this);
        super.onDestroy();
    }

    private void buildUi() {
        handler.removeCallbacks(tick);
        theme = VaultTheme.apply(this);
        final KdbxDatabase db = VaultSession.database;
        final XmlNode entry = db != null ? db.findEntryByUuid(entryUuid) : null;
        if (entry == null) { finish(); return; }

        FrameLayout outer = new FrameLayout(this);
        LinearLayout root = UiKit.vbox(this);

        LinearLayout actions = UiKit.hbox(this);
        actions.addView(UiKit.iconButton(this, VectorIconView.ICON_KEYBOARD, theme.secondary, 34,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        KeyboardEntryHolder.setFromEntry(EntryDetailActivity.this, entry);
                        Toast.makeText(EntryDetailActivity.this, R.string.label_sent_magikeyboard, Toast.LENGTH_SHORT).show();
                    }
                }));
        if (!VaultSession.readOnly) {
            actions.addView(UiKit.iconButton(this, VectorIconView.ICON_EDIT, theme.accent, 38,
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            if (!UiKit.allowNav()) return;
                            UserVerificationDialog.ensureVerified(EntryDetailActivity.this, theme,
                                    getString(R.string.label_uv_edit), new UserVerificationDialog.Callback() {
                                        @Override public void onVerified() {
                                            Intent i = new Intent(EntryDetailActivity.this, EntryEditActivity.class);
                                            i.putExtra(EntryEditActivity.EXTRA_ENTRY_UUID, entryUuid);
                                            UiKit.launchNow(EntryDetailActivity.this, i, true);
                                        }
                                    });
                        }
                    }));
            actions.addView(UiKit.iconButton(this, VectorIconView.ICON_MORE, theme.textDim, 38,
                    new View.OnClickListener() {
                        @Override public void onClick(View v) { if (UiKit.allowNav()) showActionsMenu(db, entry); }
                    }));
        }

        String title = KdbxDatabase.getEntryString(entry, "Title");
        root.addView(UiKit.topBar(this, theme, title.isEmpty() ? "(untitled)" : title, true, actions));
        root.addView(UiKit.divider(this, theme));

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = UiKit.vbox(this);
        body.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 12), UiKit.dp(this, 16), UiKit.dp(this, 28));

        // Header banner with icon + color + expiration status
        LinearLayout headerCard = UiKit.card(this, theme, false);
        String bgHex = entry.childText("BackgroundColor", "");
        if (AppPrefs.showEntryColors(this) && !bgHex.trim().isEmpty()) {
            try {
                int c = Color.parseColor(bgHex.trim().startsWith("#") ? bgHex.trim() : "#" + bgHex.trim());
                headerCard.setBackgroundColor(VaultTheme.withAlpha(c, 55));
            } catch (Throwable ignored) {}
        }
        LinearLayout hRow = UiKit.hbox(this);
        KeePassIcons.IconView iv = new KeePassIcons.IconView(this);
        iv.bind(db, KdbxDatabase.getNodeIconId(entry, 0), entry.childText("CustomIconUUID", ""), theme.accent);
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(UiKit.dp(this, 42), UiKit.dp(this, 42));
        ip.rightMargin = UiKit.dp(this, 12);
        hRow.addView(iv, ip);
        LinearLayout hTxt = UiKit.vbox(this);
        hTxt.addView(UiKit.text(this, title.isEmpty() ? "(untitled)" : title, 17, theme.text, true));
        if (db.isExpired(entry)) {
            hTxt.addView(UiKit.mono(this, getString(R.string.label_expired_badge), 10.5f, theme.danger, true));
        }
        String tags = entry.childText("Tags", "");
        if (!tags.isEmpty()) hTxt.addView(UiKit.mono(this, "# " + tags, 10.5f, theme.secondary, false));
        hRow.addView(hTxt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        headerCard.addView(hRow);
        body.addView(headerCard, UiKit.matchWrap(0, UiKit.dp(this, 10)));

        String user = KdbxDatabase.getEntryString(entry, "UserName");
        final String pass = KdbxDatabase.getEntryString(entry, "Password");
        final String url = KdbxDatabase.getEntryString(entry, "URL");
        String overrideUrl = entry.childText("OverrideURL", "");
        String notes = KdbxDatabase.getEntryString(entry, "Notes");

        if (!user.isEmpty()) body.addView(fieldCard(getString(R.string.label_username), user, false, false, null));

        // Password card WITH User Verification gate on Eye & Copy!
        LinearLayout pwCard = UiKit.card(this, theme, false);
        pwCard.addView(UiKit.mono(this, getString(R.string.label_password), 10f, theme.accent, true));
        LinearLayout pwRow = UiKit.hbox(this);
        final TextView tvPw = AppPrefs.isMonospaceFields(this)
                ? UiKit.mono(this, showPassword ? "" : mask(pass), 16, theme.text, true)
                : UiKit.text(this, showPassword ? "" : mask(pass), 16, theme.text, true);
        if (showPassword) tvPw.setText(UiKit.colorizePassword(this, pass, theme));
        tvPw.setTextIsSelectable(showPassword);
        pwRow.addView(tvPw, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        pwRow.addView(UiKit.iconButton(this, showPassword ? VectorIconView.ICON_EYE_OFF : VectorIconView.ICON_EYE,
                theme.textDim, 34, new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (showPassword) {
                            showPassword = false;
                            buildUi();
                        } else {
                            UserVerificationDialog.ensureVerified(EntryDetailActivity.this, theme,
                                    getString(R.string.label_uv_reveal_pw), new UserVerificationDialog.Callback() {
                                        @Override public void onVerified() {
                                            showPassword = true;
                                            buildUi();
                                        }
                                    });
                        }
                    }
                }));
        pwRow.addView(UiKit.iconButton(this, VectorIconView.ICON_COPY, theme.accent, 34, new View.OnClickListener() {
            @Override public void onClick(View v) {
                UserVerificationDialog.ensureVerified(EntryDetailActivity.this, theme,
                        getString(R.string.label_uv_copy_pw), new UserVerificationDialog.Callback() {
                            @Override public void onVerified() {
                                ClipboardGuard.copySensitive(EntryDetailActivity.this,
                                        getString(R.string.label_password), pass, true);
                            }
                        });
            }
        }));
        pwCard.addView(pwRow, UiKit.matchWrap(UiKit.dp(this, 6), UiKit.dp(this, 8)));
        int bits = PasswordGenerator.estimateEntropyBits(pass);
        EntropyBarView bar = new EntropyBarView(this, theme);
        bar.setBits(bits);
        pwCard.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 6)));
        pwCard.addView(UiKit.mono(this, getString(R.string.label_entropy, bits), 10f, theme.textDim, false),
                UiKit.matchWrap(UiKit.dp(this, 4), 0));
        body.addView(pwCard, UiKit.matchWrap(0, UiKit.dp(this, 12)));

        // Live OTP card (TOTP / HOTP / Steam) + quick Setup/Edit button
        activeTotp = Totp.parseFromEntry(entry);
        if (activeTotp != null) {
            LinearLayout otpCard = UiKit.card(this, theme, true);
            String otpTitle = activeTotp.tokenType == Totp.TokenType.STEAM ? "STEAM GUARD"
                    : (activeTotp.type == Totp.Type.HOTP ? "HOTP #" + activeTotp.counter : getString(R.string.label_totp));
            otpCard.addView(UiKit.mono(this, otpTitle + " • " + activeTotp.hashAlgo.uriName, 10f, theme.accent, true));
            LinearLayout row = UiKit.hbox(this);
            long sec = System.currentTimeMillis() / 1000L;
            tvTotpCode = UiKit.mono(this, activeTotp.formatCode(activeTotp.safeGenerate(sec)), 26, theme.text, true);
            tvTotpCode.setLetterSpacing(0.10f);
            row.addView(tvTotpCode, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (activeTotp.type == Totp.Type.TOTP) {
                totpRing = new TotpRingView(this, theme);
                totpRing.update(activeTotp.secondsRemaining(sec), activeTotp.period);
                row.addView(totpRing, new LinearLayout.LayoutParams(UiKit.dp(this, 44), UiKit.dp(this, 44)));
                handler.postDelayed(tick, 1000L);
            } else if (!VaultSession.readOnly) {
                Button btnNext = UiKit.secondaryBtn(this, theme, "+1");
                btnNext.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        Totp.incrementHotpCounter(entry);
                        db.dirty = true;
                        buildUi();
                    }
                });
                row.addView(btnNext);
            }
            otpCard.addView(row, UiKit.matchWrap(UiKit.dp(this, 6), 0));
            otpCard.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    String code = activeTotp.safeGenerate(System.currentTimeMillis() / 1000L);
                    if (!code.isEmpty()) ClipboardGuard.copySensitive(EntryDetailActivity.this, "OTP", code, true);
                }
            });
            body.addView(otpCard, UiKit.matchWrap(0, UiKit.dp(this, 10)));
        } else if (!VaultSession.readOnly) {
            Button btnAddOtp = UiKit.secondaryBtn(this, theme, "+ " + getString(R.string.title_set_otp));
            btnAddOtp.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { openOtpDialog(db, entry); }
            });
            body.addView(btnAddOtp, UiKit.matchWrap(0, UiKit.dp(this, 10)));
        }

        if (!url.isEmpty()) {
            body.addView(fieldCard(getString(R.string.label_url), url, false, false, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    try {
                        String u = url.contains("://") ? url : "https://" + url;
                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(u)));
                    } catch (Exception ignored) {}
                }
            }));
        }
        if (!overrideUrl.isEmpty()) body.addView(fieldCard("Override URL", overrideUrl, false, false, null));
        if (!notes.isEmpty()) body.addView(fieldCard(getString(R.string.label_notes), notes, false, false, null));

        // Custom Fields (with User Verification for protected ones)
        boolean addedHeader = false;
        boolean hasPasskey = false;
        for (XmlNode s : entry.childrenNamed("String")) {
            String k = s.childText("Key", "");
            if ("Title".equals(k) || "UserName".equals(k) || "Password".equals(k)
                    || "URL".equals(k) || "Notes".equals(k) || Totp.isOtpFieldKey(k)) continue;
            if (k.startsWith("KPEX_PASSKEY_")) hasPasskey = true;
            if (!addedHeader) {
                body.addView(UiKit.sectionLabel(this, theme, getString(R.string.label_custom_fields)));
                addedHeader = true;
            }
            XmlNode vNode = s.child("Value");
            String val = vNode != null ? vNode.text : "";
            boolean prot = vNode != null && vNode.isProtected();
            body.addView(fieldCard(k, val, prot, prot, null));
        }
        if (hasPasskey) {
            body.addView(UiKit.mono(this, "● " + getString(R.string.label_passkey_present), 10.5f, theme.secondary, true),
                    UiKit.matchWrap(UiKit.dp(this, 2), UiKit.dp(this, 8)));
        }

        // Attachments
        List<KdbxDatabase.AttachmentRef> atts = db.getEntryAttachments(entry);
        if (!atts.isEmpty()) {
            body.addView(UiKit.sectionLabel(this, theme, getString(R.string.label_attachments)));
            for (final KdbxDatabase.AttachmentRef att : atts) {
                String sz = att.sizeBytes >= 1024 ? (att.sizeBytes / 1024) + " KB" : att.sizeBytes + " B";
                body.addView(UiKit.actionRow(this, theme, VectorIconView.ICON_ATTACH, att.key, sz, theme.accent,
                        new View.OnClickListener() {
                            @Override public void onClick(View v) { showAttachmentOptions(db, entry, att.key); }
                        }));
            }
        }

        // Metadata timestamps + UUID
        DateFormat df = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, Locale.getDefault());
        long modMs = db.getTimeEpochMs(entry, "LastModificationTime");
        long creMs = db.getTimeEpochMs(entry, "CreationTime");
        long expMs = db.getTimeEpochMs(entry, "ExpiryTime");
        boolean hasExp = "True".equalsIgnoreCase(entry.getOrCreateChild("Times").childText("Expires", "False"));
        if (hasExp && expMs > 0) body.addView(UiKit.mono(this, getString(R.string.label_expires) + ": " + df.format(new Date(expMs)),
                10.5f, db.isExpired(entry) ? theme.danger : theme.warn, true));
        if (modMs > 0) body.addView(UiKit.mono(this, getString(R.string.label_modified, df.format(new Date(modMs))), 10.5f, theme.textDim, false));
        if (creMs > 0) body.addView(UiKit.mono(this, getString(R.string.label_created, df.format(new Date(creMs))), 10.5f, theme.textDim, false));
        body.addView(UiKit.mono(this, "UUID: " + entry.childText("UUID", ""), 9.5f, theme.textDim, false));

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
                    @Override public void onClick(View v) { showHistoryOptions(db, entry, h); }
                });
                body.addView(hCard, UiKit.matchWrap(0, UiKit.dp(this, 6)));
            }
            if (!VaultSession.readOnly) {
                Button btnClear = UiKit.secondaryBtn(this, theme, getString(R.string.btn_clear_history));
                btnClear.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        db.clearEntryHistory(entry);
                        buildUi();
                    }
                });
                body.addView(btnClear, UiKit.matchWrap(UiKit.dp(this, 6), 0));
            }
        }

        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        outer.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        UiKit.attachRoot(this, outer, theme);
    }

    private void showActionsMenu(final KdbxDatabase db, final XmlNode entry) {
        String[] opts = {
            getString(R.string.title_set_otp),
            getString(R.string.btn_duplicate),
            getString(R.string.btn_save_as_template),
            getString(R.string.btn_delete),
            getString(R.string.btn_delete_forever)
        };
        UiKit.safeShow(this, UiKit.dialog(this, theme).setItems(opts, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int w) {
                if (VaultSession.database == null) return;
                if (w == 0) openOtpDialog(db, entry);
                else if (w == 1) {
                    XmlNode dup = db.duplicateEntry(entry);
                    entryUuid = dup.childText("UUID", entryUuid);
                    autoSaveQuiet();
                    buildUi();
                } else if (w == 2) {
                    XmlNode tg = db.ensureTemplatesGroup();
                    db.copyEntryToGroup(entry, tg);
                    autoSaveQuiet();
                    Toast.makeText(EntryDetailActivity.this, R.string.label_saved_template, Toast.LENGTH_SHORT).show();
                } else if (w == 3) confirmDelete(db, entry, false);
                else confirmDelete(db, entry, true);
            }
        }));
    }

    private void openOtpDialog(final KdbxDatabase db, final XmlNode entry) {
        SetOtpDialog.show(this, theme, activeTotp,
                KdbxDatabase.getEntryString(entry, "Title"),
                KdbxDatabase.getEntryString(entry, "UserName"),
                new SetOtpDialog.Callback() {
                    @Override public void onOtpConfigured(Totp totp, boolean official) {
                        db.pushHistory(entry);
                        totp.applyToEntry(entry,
                                KdbxDatabase.getEntryString(entry, "Title"),
                                KdbxDatabase.getEntryString(entry, "UserName"),
                                official);
                        db.setTimeNow(entry, "LastModificationTime");
                        db.dirty = true;
                        autoSaveQuiet();
                        buildUi();
                    }
                    @Override public void onOtpCleared() {
                        Totp.clearOtpFields(entry);
                        db.dirty = true;
                        autoSaveQuiet();
                        buildUi();
                    }
                });
    }

    private void showAttachmentOptions(final KdbxDatabase db, final XmlNode entry, final String key) {
        boolean isImg = key.toLowerCase(Locale.US).matches(".*\\.(png|jpg|jpeg|webp|gif)$");
        String[] opts = isImg
                ? new String[]{getString(R.string.btn_view_image), getString(R.string.btn_export), getString(R.string.btn_delete)}
                : new String[]{getString(R.string.btn_export), getString(R.string.btn_delete)};
        UiKit.safeShow(this, UiKit.dialog(this, theme).setTitle(key).setItems(opts, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int w) {
                if (VaultSession.database == null) return;
                if (isImg && w == 0) {
                    Intent i = new Intent(EntryDetailActivity.this, ImageViewerActivity.class);
                    i.putExtra(ImageViewerActivity.EXTRA_ENTRY_UUID, entryUuid);
                    i.putExtra(ImageViewerActivity.EXTRA_ATTACHMENT, key);
                    UiKit.launchNow(EntryDetailActivity.this, i, true);
                } else if ((isImg && w == 1) || (!isImg && w == 0)) {
                    pendingExportAtt = key;
                    Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType("*/*");
                    i.putExtra(Intent.EXTRA_TITLE, key);
                    UiKit.launchForResultNow(EntryDetailActivity.this, i, REQ_EXPORT_ATT, false);
                } else if (!VaultSession.readOnly) {
                    db.removeAttachment(entry, key);
                    autoSaveQuiet();
                    buildUi();
                }
            }
        }));
    }

    private void showHistoryOptions(final KdbxDatabase db, final XmlNode entry, final XmlNode snap) {
        String info = getString(R.string.label_username) + ": " + KdbxDatabase.getEntryString(snap, "UserName")
                + "\n" + getString(R.string.label_url) + ": " + KdbxDatabase.getEntryString(snap, "URL");
        UiKit.safeShow(this, UiKit.dialog(this, theme).setTitle(KdbxDatabase.getEntryString(snap, "Title"))
                .setMessage(info)
                .setPositiveButton(R.string.btn_restore, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        if (VaultSession.readOnly || VaultSession.database == null) return;
                        db.pushHistory(entry);
                        XmlNode hist = entry.child("History");
                        entry.children.clear();
                        for (XmlNode c : snap.children) entry.children.add(c.deepCopy());
                        if (hist != null) entry.children.add(hist);
                        db.setTimeNow(entry, "LastModificationTime");
                        db.dirty = true;
                        autoSaveQuiet();
                        buildUi();
                    }
                })
                .setNeutralButton(R.string.btn_delete, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        if (VaultSession.readOnly || VaultSession.database == null) return;
                        db.deleteHistoryItem(entry, snap);
                        buildUi();
                    }
                })
                .setNegativeButton(R.string.btn_cancel, null));
    }

    private View fieldCard(final String label, final String value, final boolean masked,
                           final boolean sensitive, View.OnClickListener onTap) {
        LinearLayout card = UiKit.card(this, theme, onTap != null);
        card.addView(UiKit.mono(this, label.toUpperCase(Locale.US), 10f, theme.accent, true));
        LinearLayout row = UiKit.hbox(this);
        final TextView tv = AppPrefs.isMonospaceFields(this) && sensitive
                ? UiKit.mono(this, masked ? mask(value) : value, 14.5f, theme.text, false)
                : UiKit.text(this, masked ? mask(value) : value, 14.5f, theme.text, false);
        row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (masked) {
            final boolean[] vis = {false};
            row.addView(UiKit.iconButton(this, VectorIconView.ICON_EYE, theme.textDim, 32, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (vis[0]) {
                        vis[0] = false;
                        tv.setText(mask(value));
                    } else {
                        UserVerificationDialog.ensureVerified(EntryDetailActivity.this, theme,
                                getString(R.string.label_uv_reveal_pw), new UserVerificationDialog.Callback() {
                                    @Override public void onVerified() {
                                        vis[0] = true;
                                        tv.setText(value);
                                    }
                                });
                    }
                }
            }));
        }
        row.addView(UiKit.iconButton(this, VectorIconView.ICON_COPY, theme.textDim, 32, new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (sensitive) {
                    UserVerificationDialog.ensureVerified(EntryDetailActivity.this, theme,
                            getString(R.string.label_uv_copy_pw), new UserVerificationDialog.Callback() {
                                @Override public void onVerified() {
                                    ClipboardGuard.copySensitive(EntryDetailActivity.this, label, value, true);
                                }
                            });
                } else {
                    ClipboardGuard.copySensitive(EntryDetailActivity.this, label, value, false);
                }
            }
        }));
        card.addView(row, UiKit.matchWrap(UiKit.dp(this, 6), 0));
        if (onTap != null) card.setOnClickListener(onTap);
        card.setLayoutParams(UiKit.matchWrap(0, UiKit.dp(this, 12)));
        return card;
    }

    private void confirmDelete(final KdbxDatabase db, final XmlNode entry, final boolean permanent) {
        String title = KdbxDatabase.getEntryString(entry, "Title");
        UiKit.safeShow(this, UiKit.dialog(this, theme)
                .setMessage(getString(R.string.label_delete_entry_confirm, title))
                .setPositiveButton(R.string.btn_delete, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        if (VaultSession.database == null) return;
                        db.deleteEntry(entry, permanent);
                        autoSaveQuiet();
                        finish();
                        UiKit.slideBack(EntryDetailActivity.this);
                    }
                })
                .setNegativeButton(R.string.btn_cancel, null));
    }

    private void autoSaveQuiet() {
        if (!AppPrefs.isAutoSave(this) || VaultSession.readOnly) return;
        new Thread(new Runnable() {
            @Override public void run() {
                try { VaultSession.saveActive(EntryDetailActivity.this); } catch (Exception ignored) {}
            }
        }).start();
    }

    @Override
    protected void onActivityResult(int reqCode, int resCode, Intent data) {
        super.onActivityResult(reqCode, resCode, data);
        if (BiometricHelper.handleLegacyVerifyResult(reqCode, resCode)) return;
        if (reqCode == REQ_EXPORT_ATT && resCode == RESULT_OK && data != null && data.getData() != null && pendingExportAtt != null) {
            final Uri dst = data.getData();
            final String attName = pendingExportAtt;
            pendingExportAtt = null;
            new Thread(new Runnable() {
                @Override public void run() {
                    try {
                        KdbxDatabase db = VaultSession.database;
                        XmlNode entry = db != null ? db.findEntryByUuid(entryUuid) : null;
                        byte[] bytes = entry != null ? db.getAttachmentBytes(entry, attName) : null;
                        OutputStream os = getContentResolver().openOutputStream(dst, "wt");
                        if (os != null && bytes != null) {
                            os.write(bytes);
                            os.flush();
                            os.close();
                            runOnUiThread(() -> {
                                if (UiKit.isAlive(EntryDetailActivity.this))
                                    Toast.makeText(EntryDetailActivity.this, R.string.label_saved, Toast.LENGTH_SHORT).show();
                            });
                        }
                    } catch (final Exception e) {
                        runOnUiThread(() -> {
                            if (UiKit.isAlive(EntryDetailActivity.this))
                                Toast.makeText(EntryDetailActivity.this, String.valueOf(e.getMessage()), Toast.LENGTH_SHORT).show();
                        });
                    }
                }
            }).start();
        }
    }

    private static String mask(String s) {
        if (s == null || s.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(s.length(), 18); i++) sb.append('•');
        return sb.toString();
    }

    @Override
    public void onBackPressed() {
        finish();
        UiKit.slideBack(this);
    }
}
