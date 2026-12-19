/*
 * Copyright 2026 Lytso.
 * Copyright 2019-2026 Jeremy Jamet / Kunzisoft (EntryFragment & EntryHistoryFragment parity).
 * GPL-3.0-or-later — Part of LytsoVault.
 * Full entry detail screen: User Verification on reveal/copy/edit, cross-app compatible field ordering
 * via Entry/CustomData (lytsovault.field_order), Entry Info inspection, Save as Template,
 * live TOTP/HOTP/Steam, attachments + ImageViewer, and didactic inline History preview with diff.
 */
package com.lytso.vault.ui;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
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
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class EntryDetailActivity extends Activity {
    public static final String EXTRA_UUID = "entry_uuid";
    private static final int REQ_EXPORT_ATT = 501;

    private VaultTheme theme;
    private String entryUuid;
    private boolean showPassword = false;
    private String pendingExportAtt;

    // Inline didactic history preview state (null = viewing live current version)
    private XmlNode viewingHistorySnap = null;
    private int viewingHistoryNumber = 0;
    private int viewingHistoryTotal = 0;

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
        final XmlNode liveEntry = db != null ? db.findEntryByUuid(entryUuid) : null;
        if (liveEntry == null) { finish(); return; }

        final boolean previewingHistory = viewingHistorySnap != null;
        final XmlNode entry = previewingHistory ? viewingHistorySnap : liveEntry;

        FrameLayout outer = new FrameLayout(this);
        LinearLayout root = UiKit.vbox(this);

        LinearLayout actions = UiKit.hbox(this);
        if (!previewingHistory) {
            actions.addView(UiKit.iconButton(this, VectorIconView.ICON_KEYBOARD, theme.secondary, 34, v -> {
                KeyboardEntryHolder.setFromEntry(EntryDetailActivity.this, liveEntry);
                Toast.makeText(EntryDetailActivity.this, R.string.label_sent_magikeyboard, Toast.LENGTH_SHORT).show();
            }));
            if (!VaultSession.readOnly) {
                actions.addView(UiKit.iconButton(this, VectorIconView.ICON_EDIT, theme.accent, 36, v -> {
                    if (!UiKit.allowNav()) return;
                    UserVerificationDialog.ensureVerified(EntryDetailActivity.this, theme,
                            getString(R.string.label_uv_edit), () -> {
                                Intent i = new Intent(EntryDetailActivity.this, EntryEditActivity.class);
                                i.putExtra(EntryEditActivity.EXTRA_ENTRY_UUID, entryUuid);
                                UiKit.launchNow(EntryDetailActivity.this, i, true);
                            });
                }));
            }
        }
        actions.addView(UiKit.iconButton(this, VectorIconView.ICON_MORE, theme.textDim, 36, v -> {
            if (UiKit.allowNav()) showActionsMenu(db, liveEntry, previewingHistory);
        }));

        String barTitle = previewingHistory
                ? getString(R.string.label_history_title_prefix, viewingHistoryNumber)
                : UiKit.displayEntryTitle(this, entry);
        root.addView(UiKit.topBar(this, theme, barTitle, true, actions));
        root.addView(UiKit.divider(this, theme));

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = UiKit.vbox(this);
        body.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 12), UiKit.dp(this, 16), UiKit.dp(this, 32));

        DateFormat df = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, Locale.getDefault());

        // Explicit didactic banner when viewing a historical snapshot
        if (previewingHistory) {
            LinearLayout banner = UiKit.vbox(this);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(VaultTheme.withAlpha(theme.warn, theme.isDark ? 34 : 24));
            bg.setCornerRadius(UiKit.dp(this, 14));
            bg.setStroke(Math.max(1, UiKit.dp(this, 1.5f)), theme.warn);
            banner.setBackground(bg);
            banner.setPadding(UiKit.dp(this, 14), UiKit.dp(this, 12), UiKit.dp(this, 14), UiKit.dp(this, 12));
            banner.addView(UiKit.mono(this,
                    getString(R.string.label_history_banner_title, viewingHistoryNumber),
                    11f, theme.warn, true));
            long hm = db.getTimeEpochMs(viewingHistorySnap, "LastModificationTime");
            banner.addView(UiKit.text(this,
                    getString(R.string.label_history_banner_body, hm > 0 ? df.format(new Date(hm)) : "—"),
                    13.5f, theme.text, true), UiKit.matchWrap(UiKit.dp(this, 4), UiKit.dp(this, 4)));
            String diff = summarizeDiff(viewingHistorySnap, liveEntry);
            banner.addView(UiKit.mono(this, getString(R.string.label_changed_fields, diff),
                    10.5f, theme.textDim, false), UiKit.matchWrap(0, UiKit.dp(this, 10)));

            LinearLayout btnRow = UiKit.hbox(this);
            if (!VaultSession.readOnly) {
                Button bRestore = UiKit.primaryBtn(this, theme, getString(R.string.btn_restore_version));
                bRestore.setOnClickListener(v -> restoreSnapshot(db, liveEntry, viewingHistorySnap));
                LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                lp1.rightMargin = UiKit.dp(this, 8);
                btnRow.addView(bRestore, lp1);
            }
            Button bBack = UiKit.secondaryBtn(this, theme, getString(R.string.label_back_to_current));
            bBack.setOnClickListener(v -> {
                viewingHistorySnap = null;
                showPassword = false;
                buildUi();
            });
            btnRow.addView(bBack, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            banner.addView(btnRow);

            if (!VaultSession.readOnly) {
                Button bDel = UiKit.secondaryBtn(this, theme, getString(R.string.btn_delete_snapshot));
                bDel.setTextColor(theme.danger);
                bDel.setOnClickListener(v -> {
                    db.deleteHistoryItem(liveEntry, viewingHistorySnap);
                    viewingHistorySnap = null;
                    showPassword = false;
                    autoSaveQuiet();
                    buildUi();
                });
                banner.addView(bDel, UiKit.matchWrap(UiKit.dp(this, 8), 0));
            }
            body.addView(banner, UiKit.matchWrap(0, UiKit.dp(this, 12)));
        }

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
        String title = UiKit.displayEntryTitle(this, entry);
        hTxt.addView(UiKit.text(this, title, 17, theme.text, true));
        if (db.isExpired(entry)) {
            hTxt.addView(UiKit.mono(this, getString(R.string.label_expired_badge), 10.5f, theme.danger, true));
        }
        String tags = entry.childText("Tags", "");
        if (!tags.isEmpty()) {
            hTxt.addView(UiKit.mono(this, "# " + tags, 10.5f, theme.secondary, false));
        }
        hRow.addView(hTxt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        headerCard.addView(hRow);
        body.addView(headerCard, UiKit.matchWrap(0, UiKit.dp(this, 10)));

        // Build field cards keyed by KDBX name so custom field order applies losslessly!
        String user = KdbxDatabase.getEntryString(entry, "UserName");
        final String pass = KdbxDatabase.getEntryString(entry, "Password");
        final String url = KdbxDatabase.getEntryString(entry, "URL");
        String overrideUrl = entry.childText("OverrideURL", "");
        String notes = KdbxDatabase.getEntryString(entry, "Notes");
        activeTotp = Totp.parseFromEntry(entry);

        Map<String, View> cards = new LinkedHashMap<String, View>();
        if (!user.isEmpty()) cards.put("UserName", fieldCard(getString(R.string.label_username), user, false, false, null));
        cards.put("Password", buildPasswordCard(pass));

        if (activeTotp != null) {
            cards.put("OTP", buildOtpCard(db, liveEntry, previewingHistory));
        } else if (!previewingHistory && !VaultSession.readOnly) {
            Button btnAddOtp = UiKit.secondaryBtn(this, theme, "+ " + getString(R.string.title_set_otp));
            btnAddOtp.setOnClickListener(v -> openOtpDialog(db, liveEntry));
            btnAddOtp.setLayoutParams(UiKit.matchWrap(0, UiKit.dp(this, 10)));
            cards.put("OTP", btnAddOtp);
        }

        if (!url.isEmpty()) {
            cards.put("URL", fieldCard(getString(R.string.label_url), url, false, false, v -> {
                try {
                    String u = url.contains("://") ? url : "https://" + url;
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(u)));
                } catch (Exception ignored) {}
            }));
        }
        if (!overrideUrl.isEmpty()) {
            cards.put("OverrideURL", fieldCard(getString(R.string.label_override_url), overrideUrl, false, false, null));
        }
        if (!notes.isEmpty()) {
            cards.put("Notes", fieldCard(getString(R.string.label_notes), notes, false, false, null));
        }

        boolean hasPasskey = false;
        Map<String, View> customCards = new LinkedHashMap<String, View>();
        for (XmlNode s : entry.childrenNamed("String")) {
            String k = s.childText("Key", "");
            if ("Title".equals(k) || "UserName".equals(k) || "Password".equals(k)
                    || "URL".equals(k) || "Notes".equals(k) || Totp.isOtpFieldKey(k)) continue;
            if (k.startsWith("KPEX_PASSKEY_")) hasPasskey = true;
            XmlNode vNode = s.child("Value");
            String val = vNode != null ? vNode.text : "";
            boolean prot = vNode != null && vNode.isProtected();
            View fc = fieldCard(k, val, prot, prot, null);
            customCards.put(k, fc);
            cards.put(k, fc);
        }

        // Render according to Entry/CustomData lytsovault.field_order (unknown deleted skipped, new appended!)
        List<String> order = KdbxDatabase.getEntryFieldOrder(entry);
        List<String> emitted = new ArrayList<String>();
        for (String key : order) {
            View v = cards.get(key);
            if (v != null && !emitted.contains(key)) {
                body.addView(v);
                emitted.add(key);
            }
        }
        // Standard defaults for any fields not in saved order
        String[] stdDefaults = { "UserName", "Password", "OTP", "URL", "OverrideURL", "Notes" };
        for (String k : stdDefaults) {
            if (!emitted.contains(k) && cards.containsKey(k)) {
                body.addView(cards.get(k));
                emitted.add(k);
            }
        }
        // Remaining custom fields appended cleanly
        boolean addedCustomHeader = false;
        for (Map.Entry<String, View> e : customCards.entrySet()) {
            if (!emitted.contains(e.getKey())) {
                if (!addedCustomHeader && order.isEmpty()) {
                    body.addView(UiKit.sectionLabel(this, theme, getString(R.string.label_custom_fields)));
                    addedCustomHeader = true;
                }
                body.addView(e.getValue());
                emitted.add(e.getKey());
            }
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
                        v -> showAttachmentOptions(db, liveEntry, att.key, previewingHistory)));
            }
        }

        // Metadata timestamps + UUID
        long modMs = db.getTimeEpochMs(entry, "LastModificationTime");
        long creMs = db.getTimeEpochMs(entry, "CreationTime");
        long expMs = db.getTimeEpochMs(entry, "ExpiryTime");
        boolean hasExp = "True".equalsIgnoreCase(entry.getOrCreateChild("Times").childText("Expires", "False"));
        if (hasExp && UiKit.isSaneExpiry(expMs)) {
            body.addView(UiKit.mono(this, getString(R.string.label_expires) + ": " + df.format(new Date(expMs)),
                    10.5f, db.isExpired(entry) ? theme.danger : theme.warn, true));
        }
        if (modMs > 0) body.addView(UiKit.mono(this, getString(R.string.label_modified, df.format(new Date(modMs))), 10.5f, theme.textDim, false));
        if (creMs > 0) body.addView(UiKit.mono(this, getString(R.string.label_created, df.format(new Date(creMs))), 10.5f, theme.textDim, false));
        body.addView(UiKit.mono(this, "UUID: " + entry.childText("UUID", ""), 9.5f, theme.textDim, false));

        // Didactic numbered History timeline (newest first!)
        if (!previewingHistory) {
            XmlNode hist = liveEntry.child("History");
            List<XmlNode> snaps = hist != null ? hist.childrenNamed("Entry") : new ArrayList<XmlNode>();
            if (!snaps.isEmpty()) {
                body.addView(UiKit.sectionLabel(this, theme,
                        getString(R.string.label_history) + " • "
                                + getResources().getQuantityString(R.plurals.history_versions_count, snaps.size(), snaps.size())));
                for (int i = snaps.size() - 1; i >= 0; i--) {
                    final XmlNode h = snaps.get(i);
                    final int number = snaps.size() - i;
                    final int total = snaps.size();
                    LinearLayout hCard = UiKit.card(this, theme, true);
                    long hm = db.getTimeEpochMs(h, "LastModificationTime");
                    String ts = hm > 0 ? df.format(new Date(hm)) : "—";
                    hCard.addView(UiKit.text(this,
                            getString(R.string.label_history_item_title, number, ts),
                            13.5f, theme.text, true));
                    String diff = summarizeDiff(h, liveEntry);
                    hCard.addView(UiKit.mono(this, diff, 10.5f, theme.accent, false),
                            UiKit.matchWrap(UiKit.dp(this, 3), 0));
                    hCard.setOnClickListener(v -> {
                        viewingHistorySnap = h;
                        viewingHistoryNumber = number;
                        viewingHistoryTotal = total;
                        showPassword = false;
                        buildUi();
                    });
                    body.addView(hCard, UiKit.matchWrap(0, UiKit.dp(this, 8)));
                }
                if (!VaultSession.readOnly) {
                    Button btnClear = UiKit.secondaryBtn(this, theme, getString(R.string.btn_clear_history));
                    btnClear.setOnClickListener(v -> {
                        db.clearEntryHistory(liveEntry);
                        autoSaveQuiet();
                        buildUi();
                    });
                    body.addView(btnClear, UiKit.matchWrap(UiKit.dp(this, 4), 0));
                }
            }
        }

        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        outer.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        UiKit.attachRoot(this, outer, theme);
    }

    private View buildPasswordCard(final String pass) {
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
                theme.textDim, 34, v -> {
                    if (showPassword) {
                        showPassword = false;
                        buildUi();
                    } else {
                        UserVerificationDialog.ensureVerified(EntryDetailActivity.this, theme,
                                getString(R.string.label_uv_reveal_pw), () -> {
                                    showPassword = true;
                                    buildUi();
                                });
                    }
                }));
        pwRow.addView(UiKit.iconButton(this, VectorIconView.ICON_COPY, theme.accent, 34, v ->
                UserVerificationDialog.ensureVerified(EntryDetailActivity.this, theme,
                        getString(R.string.label_uv_copy_pw), () -> ClipboardGuard.copySensitive(
                                EntryDetailActivity.this, getString(R.string.label_password), pass, true))));
        pwCard.addView(pwRow, UiKit.matchWrap(UiKit.dp(this, 6), UiKit.dp(this, 8)));
        int bits = PasswordGenerator.estimateEntropyBits(pass);
        EntropyBarView bar = new EntropyBarView(this, theme);
        bar.setBits(bits);
        pwCard.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 6)));
        pwCard.addView(UiKit.mono(this, getString(R.string.label_entropy, bits), 10f, theme.textDim, false),
                UiKit.matchWrap(UiKit.dp(this, 4), 0));
        pwCard.setLayoutParams(UiKit.matchWrap(0, UiKit.dp(this, 12)));
        return pwCard;
    }

    private View buildOtpCard(final KdbxDatabase db, final XmlNode liveEntry, final boolean readOnlyPreview) {
        LinearLayout otpCard = UiKit.card(this, theme, true);
        String otpTitle = activeTotp.tokenType == Totp.TokenType.STEAM ? getString(R.string.label_steam_guard)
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
        } else if (!readOnlyPreview && !VaultSession.readOnly) {
            Button btnNext = UiKit.secondaryBtn(this, theme, "+1");
            btnNext.setOnClickListener(v -> {
                Totp.incrementHotpCounter(liveEntry);
                db.dirty = true;
                buildUi();
            });
            row.addView(btnNext);
        }
        otpCard.addView(row, UiKit.matchWrap(UiKit.dp(this, 6), 0));
        otpCard.setOnClickListener(v -> {
            String code = activeTotp.safeGenerate(System.currentTimeMillis() / 1000L);
            if (!code.isEmpty()) ClipboardGuard.copySensitive(EntryDetailActivity.this, "OTP", code, true);
        });
        otpCard.setLayoutParams(UiKit.matchWrap(0, UiKit.dp(this, 10)));
        return otpCard;
    }

    private String summarizeDiff(XmlNode snap, XmlNode current) {
        List<String> changed = new ArrayList<String>();
        if (!KdbxDatabase.getEntryString(snap, "Title").equals(KdbxDatabase.getEntryString(current, "Title"))) {
            changed.add(getString(R.string.label_history_changed_title));
        }
        if (!KdbxDatabase.getEntryString(snap, "UserName").equals(KdbxDatabase.getEntryString(current, "UserName"))) {
            changed.add(getString(R.string.label_history_changed_user));
        }
        if (!KdbxDatabase.getEntryString(snap, "Password").equals(KdbxDatabase.getEntryString(current, "Password"))) {
            changed.add(getString(R.string.label_history_changed_pass));
        }
        if (!KdbxDatabase.getEntryString(snap, "URL").equals(KdbxDatabase.getEntryString(current, "URL"))) {
            changed.add(getString(R.string.label_history_changed_url));
        }
        if (!KdbxDatabase.getEntryString(snap, "Notes").equals(KdbxDatabase.getEntryString(current, "Notes"))) {
            changed.add(getString(R.string.label_history_changed_notes));
        }
        if (!KdbxDatabase.getTotpValue(snap).equals(KdbxDatabase.getTotpValue(current))) {
            changed.add(getString(R.string.label_history_changed_otp));
        }
        if (!snap.childText("Tags", "").equals(current.childText("Tags", ""))) {
            changed.add(getString(R.string.label_history_changed_tags));
        }
        if (!customFieldMap(snap).equals(customFieldMap(current))) {
            changed.add(getString(R.string.label_history_changed_other));
        }
        if (changed.isEmpty()) return getString(R.string.label_history_no_diff);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < changed.size(); i++) {
            if (i > 0) sb.append(" • ");
            sb.append(changed.get(i));
        }
        return sb.toString();
    }

    private static Map<String, String> customFieldMap(XmlNode e) {
        Map<String, String> m = new HashMap<String, String>();
        for (XmlNode s : e.childrenNamed("String")) {
            String k = s.childText("Key", "");
            if ("Title".equals(k) || "UserName".equals(k) || "Password".equals(k)
                    || "URL".equals(k) || "Notes".equals(k) || Totp.isOtpFieldKey(k)) continue;
            XmlNode v = s.child("Value");
            m.put(k, v != null && v.text != null ? v.text : "");
        }
        return m;
    }

    private void showActionsMenu(final KdbxDatabase db, final XmlNode liveEntry, final boolean previewingHistory) {
        final boolean inRb = db.isInRecycleBin(liveEntry);
        List<String> opts = new ArrayList<String>();
        final List<Runnable> handlers = new ArrayList<Runnable>();

        opts.add(getString(R.string.menu_entry_info));
        handlers.add(() -> showEntryInfo(db, liveEntry, previewingHistory));

        if (!previewingHistory && !VaultSession.readOnly) {
            if (inRb) {
                // Inside Recycle Bin: separate safe Restore from destructive Delete permanently
                opts.add(getString(R.string.btn_restore));
                handlers.add(() -> confirmRestore(db, liveEntry));
                opts.add(getString(R.string.btn_delete_forever));
                handlers.add(() -> confirmDelete(db, liveEntry, true));
            } else {
                opts.add(getString(R.string.title_set_otp));
                handlers.add(() -> openOtpDialog(db, liveEntry));

                opts.add(getString(R.string.btn_duplicate));
                handlers.add(() -> {
                    XmlNode dup = db.duplicateEntry(liveEntry);
                    entryUuid = dup.childText("UUID", entryUuid);
                    autoSaveQuiet();
                    buildUi();
                });

                opts.add(getString(R.string.btn_save_as_template));
                handlers.add(() -> {
                    XmlNode tg = db.ensureTemplatesGroup();
                    db.copyEntryToGroup(liveEntry, tg);
                    autoSaveQuiet();
                    Toast.makeText(EntryDetailActivity.this, R.string.label_saved_template, Toast.LENGTH_SHORT).show();
                });

                // Outside Recycle Bin: ONLY move to Recycle Bin (Delete permanently lives strictly in Recycle Bin!)
                opts.add(getString(R.string.btn_delete));
                handlers.add(() -> confirmDelete(db, liveEntry, false));
            }
        }

        if (inRb && !previewingHistory && !VaultSession.readOnly) {
            // Render spacious separated action sheet for Recycle Bin safety
            LinearLayout box = UiKit.vbox(this);
            box.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 14), UiKit.dp(this, 16), UiKit.dp(this, 14));
            final ThemedDialog[] hold = new ThemedDialog[1];
            box.addView(sheetRow(VectorIconView.ICON_INFO, getString(R.string.menu_entry_info), theme.text, false, () -> {
                if (hold[0] != null) hold[0].dismiss();
                showEntryInfo(db, liveEntry, false);
            }), UiKit.matchWrap(0, UiKit.dp(this, 10)));
            box.addView(sheetRow(VectorIconView.ICON_REFRESH, getString(R.string.btn_restore), theme.accent, false, () -> {
                if (hold[0] != null) hold[0].dismiss();
                confirmRestore(db, liveEntry);
            }), UiKit.matchWrap(0, UiKit.dp(this, 16)));
            box.addView(UiKit.divider(this, theme));
            box.addView(sheetRow(VectorIconView.ICON_TRASH, getString(R.string.btn_delete_forever), theme.danger, true, () -> {
                if (hold[0] != null) hold[0].dismiss();
                confirmDelete(db, liveEntry, true);
            }), UiKit.matchWrap(UiKit.dp(this, 16), 0));
            hold[0] = UiKit.safeShow(this, UiKit.dialog(this, theme)
                    .setTitle(UiKit.displayEntryTitle(this, liveEntry))
                    .setView(box)
                    .setNegativeButton(R.string.btn_cancel, null));
            return;
        }

        UiKit.safeShow(this, UiKit.dialog(this, theme)
                .setItems(opts.toArray(new String[0]), (d, w) -> {
                    if (VaultSession.database == null) return;
                    handlers.get(w).run();
                }));
    }

    private View sheetRow(int icon, String label, int tint, boolean dangerBox, final Runnable action) {
        LinearLayout row = UiKit.hbox(this);
        row.setMinimumHeight(UiKit.dp(this, 52));
        row.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 12), UiKit.dp(this, 16), UiKit.dp(this, 12));
        GradientDrawable gd = new GradientDrawable();
        if (dangerBox) {
            gd.setColor(VaultTheme.withAlpha(theme.danger, theme.isDark ? 34 : 20));
            gd.setStroke(Math.max(1, UiKit.dp(this, 1)), VaultTheme.withAlpha(theme.danger, 110));
        } else if (tint == theme.accent) {
            gd.setColor(theme.accentSoft);
            gd.setStroke(Math.max(1, UiKit.dp(this, 1)), VaultTheme.withAlpha(theme.accent, 110));
        } else {
            gd.setColor(theme.surfaceAlt);
        }
        gd.setCornerRadius(UiKit.dp(this, 14));
        row.setBackground(gd);
        VectorIconView iv = new VectorIconView(this, icon, tint);
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(UiKit.dp(this, 20), UiKit.dp(this, 20));
        ip.rightMargin = UiKit.dp(this, 14);
        row.addView(iv, ip);
        row.addView(UiKit.text(this, label, 14.5f, dangerBox ? theme.danger : tint, true));
        row.setOnClickListener(v -> action.run());
        return row;
    }

    private void confirmRestore(final KdbxDatabase db, final XmlNode entry) {
        String title = UiKit.displayEntryTitle(this, entry);
        UiKit.safeShow(this, UiKit.dialog(this, theme)
                .setTitle(R.string.btn_restore)
                .setMessage(getString(R.string.label_restore_entry_confirm, title))
                .setPositiveButton(R.string.btn_restore, (d, w) -> {
                    if (VaultSession.database == null) return;
                    db.restoreFromRecycleBin(entry);
                    autoSaveQuiet();
                    finish();
                    UiKit.slideBack(EntryDetailActivity.this);
                })
                .setNegativeButton(R.string.btn_cancel, null));
    }

    private void showEntryInfo(KdbxDatabase db, XmlNode liveEntry, boolean previewingHistory) {
        XmlNode target = previewingHistory ? viewingHistorySnap : liveEntry;
        DateFormat df = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, Locale.getDefault());
        long creMs = db.getTimeEpochMs(target, "CreationTime");
        long modMs = db.getTimeEpochMs(target, "LastModificationTime");
        long accMs = db.getTimeEpochMs(target, "LastAccessTime");
        long expMs = db.getTimeEpochMs(target, "ExpiryTime");
        boolean hasExp = "True".equalsIgnoreCase(target.getOrCreateChild("Times").childText("Expires", "False"));
        int usage = 0;
        try { usage = Integer.parseInt(target.getOrCreateChild("Times").childText("UsageCount", "0")); }
        catch (Throwable ignored) {}
        String versionStr = previewingHistory
                ? getString(R.string.label_version_history_n, viewingHistoryNumber, viewingHistoryTotal)
                : getString(R.string.label_version_current);

        List<KdbxDatabase.AttachmentRef> atts = db.getEntryAttachments(target);
        long attBytes = 0;
        for (KdbxDatabase.AttachmentRef a : atts) attBytes += a.sizeBytes;
        int customCount = customFieldMap(target).size();
        String tags = target.childText("Tags", "");
        String uuid = liveEntry.childText("UUID", "");

        StringBuilder sb = new StringBuilder();
        sb.append(getString(R.string.label_active_version)).append(": ").append(versionStr);
        if (creMs > 0) sb.append('\n').append(getString(R.string.label_created, df.format(new Date(creMs))));
        if (modMs > 0) sb.append('\n').append(getString(R.string.label_modified, df.format(new Date(modMs))));
        if (accMs > 0) sb.append('\n').append(getString(R.string.label_last_access, df.format(new Date(accMs))));
        sb.append('\n').append(getString(R.string.label_expires)).append(": ");
        if (hasExp && UiKit.isSaneExpiry(expMs)) {
            sb.append(df.format(new Date(expMs)));
            if (db.isExpired(target)) sb.append(" (").append(getString(R.string.label_expired_badge)).append(')');
        } else {
            sb.append(getString(R.string.label_expires_never));
        }
        sb.append('\n').append(getString(R.string.label_usage_count, usage));
        sb.append('\n').append(getString(R.string.info_attachments, atts.size(), Math.max(0, attBytes / 1024)));
        sb.append('\n').append(getString(R.string.info_custom_fields, customCount));
        if (!tags.isEmpty()) sb.append('\n').append(getString(R.string.info_tags, tags));
        sb.append("\nUUID: ").append(uuid);

        UiKit.safeShow(this, UiKit.dialog(this, theme)
                .setTitle(R.string.title_entry_info)
                .setMessage(sb.toString())
                .setNeutralButton(R.string.btn_copy_uuid, (d, w) -> {
                    ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText("UUID", uuid));
                        Toast.makeText(this, R.string.label_uuid_copied, Toast.LENGTH_SHORT).show();
                    }
                })
                .setPositiveButton(android.R.string.ok, null));
    }

    private void restoreSnapshot(final KdbxDatabase db, final XmlNode liveEntry, final XmlNode snap) {
        if (VaultSession.readOnly || db == null || snap == null) return;
        db.pushHistory(liveEntry);
        XmlNode hist = liveEntry.child("History");
        liveEntry.children.clear();
        for (XmlNode c : snap.children) liveEntry.children.add(c.deepCopy());
        if (hist != null) liveEntry.children.add(hist);
        db.setTimeNow(liveEntry, "LastModificationTime");
        db.dirty = true;
        viewingHistorySnap = null;
        showPassword = false;
        autoSaveQuiet();
        Toast.makeText(this, R.string.label_history_restored, Toast.LENGTH_SHORT).show();
        buildUi();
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

    private void showAttachmentOptions(final KdbxDatabase db, final XmlNode entry, final String key,
                                       final boolean readOnlyPreview) {
        boolean isImg = key.toLowerCase(Locale.US).matches(".*\\.(png|jpg|jpeg|webp|gif)$");
        List<String> opts = new ArrayList<String>();
        final List<Runnable> acts = new ArrayList<Runnable>();
        if (isImg) {
            opts.add(getString(R.string.btn_view_image));
            acts.add(() -> {
                Intent i = new Intent(EntryDetailActivity.this, ImageViewerActivity.class);
                i.putExtra(ImageViewerActivity.EXTRA_ENTRY_UUID, entryUuid);
                i.putExtra(ImageViewerActivity.EXTRA_ATTACHMENT, key);
                UiKit.launchNow(EntryDetailActivity.this, i, true);
            });
        }
        opts.add(getString(R.string.btn_export));
        acts.add(() -> {
            pendingExportAtt = key;
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            i.putExtra(Intent.EXTRA_TITLE, key);
            UiKit.launchForResultNow(EntryDetailActivity.this, i, REQ_EXPORT_ATT, false);
        });
        if (!readOnlyPreview && !VaultSession.readOnly) {
            opts.add(getString(R.string.btn_delete));
            acts.add(() -> {
                db.removeAttachment(entry, key);
                autoSaveQuiet();
                buildUi();
            });
        }
        UiKit.safeShow(this, UiKit.dialog(this, theme).setTitle(key)
                .setItems(opts.toArray(new String[0]), (d, w) -> {
                    if (VaultSession.database == null) return;
                    acts.get(w).run();
                }));
    }

    private View fieldCard(final String label, final String value, final boolean masked,
                           final boolean sensitive, View.OnClickListener onTap) {
        LinearLayout card = UiKit.card(this, theme, onTap != null);
        card.addView(UiKit.mono(this, label.toUpperCase(Locale.getDefault()), 10f, theme.accent, true));
        LinearLayout row = UiKit.hbox(this);
        final TextView tv = AppPrefs.isMonospaceFields(this) && sensitive
                ? UiKit.mono(this, masked ? mask(value) : value, 14.5f, theme.text, false)
                : UiKit.text(this, masked ? mask(value) : value, 14.5f, theme.text, false);
        tv.setTextIsSelectable(!masked);
        row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (masked) {
            final boolean[] vis = {false};
            row.addView(UiKit.iconButton(this, VectorIconView.ICON_EYE, theme.textDim, 32, v -> {
                if (vis[0]) {
                    vis[0] = false;
                    tv.setText(mask(value));
                    tv.setTextIsSelectable(false);
                } else {
                    UserVerificationDialog.ensureVerified(EntryDetailActivity.this, theme,
                            getString(R.string.label_uv_reveal_pw), () -> {
                                vis[0] = true;
                                tv.setText(value);
                                tv.setTextIsSelectable(true);
                            });
                }
            }));
        }
        row.addView(UiKit.iconButton(this, VectorIconView.ICON_COPY, theme.textDim, 32, v -> {
            if (sensitive) {
                UserVerificationDialog.ensureVerified(EntryDetailActivity.this, theme,
                        getString(R.string.label_uv_copy_pw), () -> ClipboardGuard.copySensitive(
                                EntryDetailActivity.this, label, value, true));
            } else {
                ClipboardGuard.copySensitive(EntryDetailActivity.this, label, value, false);
            }
        }));
        card.addView(row, UiKit.matchWrap(UiKit.dp(this, 6), 0));
        if (onTap != null) card.setOnClickListener(onTap);
        card.setLayoutParams(UiKit.matchWrap(0, UiKit.dp(this, 12)));
        return card;
    }

    private void confirmDelete(final KdbxDatabase db, final XmlNode entry, final boolean permanent) {
        String title = UiKit.displayEntryTitle(this, entry);
        boolean rbOn = db.isRecycleBinEnabled();
        int msgRes = permanent ? R.string.label_delete_forever_entry_confirm
                : (rbOn ? R.string.label_delete_move_recycle_confirm : R.string.label_delete_entry_confirm);
        UiKit.safeShow(this, UiKit.dialog(this, theme)
                .setTitle(permanent ? R.string.btn_delete_forever : R.string.btn_delete)
                .setMessage(getString(msgRes, title))
                .setPositiveButton(permanent ? R.string.btn_delete_forever : R.string.btn_delete, (d, w) -> {
                    if (VaultSession.database == null) return;
                    db.deleteEntry(entry, permanent);
                    autoSaveQuiet();
                    finish();
                    UiKit.slideBack(EntryDetailActivity.this);
                })
                .setNegativeButton(R.string.btn_cancel, null));
    }

    private void autoSaveQuiet() {
        if (!AppPrefs.isAutoSave(this) || VaultSession.readOnly) return;
        new Thread(() -> {
            try { VaultSession.saveActive(EntryDetailActivity.this); } catch (Exception ignored) {}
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
            new Thread(() -> {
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
                            if (UiKit.isAlive(EntryDetailActivity.this)) {
                                Toast.makeText(EntryDetailActivity.this, R.string.label_saved, Toast.LENGTH_SHORT).show();
                            }
                        });
                    }
                } catch (final Exception e) {
                    runOnUiThread(() -> {
                        if (UiKit.isAlive(EntryDetailActivity.this)) {
                            Toast.makeText(EntryDetailActivity.this, String.valueOf(e.getMessage()), Toast.LENGTH_SHORT).show();
                        }
                    });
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
        if (viewingHistorySnap != null) {
            viewingHistorySnap = null;
            showPassword = false;
            buildUi();
            return;
        }
        finish();
        UiKit.slideBack(this);
    }
}
