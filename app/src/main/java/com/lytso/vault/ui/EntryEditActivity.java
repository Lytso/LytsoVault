/*
 * Copyright 2026 Lytso.
 * Copyright 2019-2026 Jeremy Jamet / Kunzisoft (EntryEditFragment parity).
 * GPL-3.0-or-later — Part of LytsoVault.
 * Full entry editor with 100% isolated draft state:
 * nothing (attachments, custom icons, category icons, fields, OTP, tags, expiry)
 * mutates the live KdbxDatabase until Save is explicitly pressed!
 */
package com.lytso.vault.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.lytso.vault.R;
import com.lytso.vault.core.AppPrefs;
import com.lytso.vault.core.VaultSession;
import com.lytso.vault.crypto.Bytes;
import com.lytso.vault.crypto.PasswordGenerator;
import com.lytso.vault.crypto.Totp;
import com.lytso.vault.kdbx.KdbxDatabase;
import com.lytso.vault.kdbx.XmlNode;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class EntryEditActivity extends Activity {
    public static final String EXTRA_ENTRY_UUID = "entry_uuid";
    public static final String EXTRA_GROUP_UUID = "group_uuid";
    public static final String EXTRA_PREFILL_TITLE = "prefill_title";
    public static final String EXTRA_PREFILL_USER = "prefill_user";
    public static final String EXTRA_PREFILL_PASS = "prefill_pass";
    public static final String EXTRA_PREFILL_URL = "prefill_url";

    private static final int REQ_GEN = 301;
    private static final int REQ_ADD_ATT = 302;
    private static final int REQ_IMPORT_ICON = 303;
    private static final String DRAFT_ICON_PREFIX = "draft:";

    private static final class CustomFieldRow {
        final EditText key, val;
        final CheckBox prot;
        final View root;
        CustomFieldRow(EditText k, EditText v, CheckBox p, View r) {
            this.key = k; this.val = v; this.prot = p; this.root = r;
        }
    }

    private static final class DraftAttachment {
        final String key;
        final long sizeBytes;
        final boolean isNew;
        final byte[] newBytes;
        DraftAttachment(String key, long sizeBytes, boolean isNew, byte[] newBytes) {
            this.key = key;
            this.sizeBytes = sizeBytes;
            this.isNew = isNew;
            this.newBytes = newBytes;
        }
    }

    private static final class DraftIcon {
        final byte[] bytes;
        final String name;
        final Bitmap preview;
        DraftIcon(byte[] bytes, String name) {
            this.bytes = bytes;
            this.name = name;
            Bitmap bm;
            try { bm = BitmapFactory.decodeByteArray(bytes, 0, bytes.length); }
            catch (Throwable ignored) { bm = null; }
            this.preview = bm;
        }
        void recycle() {
            if (preview != null && !preview.isRecycled()) preview.recycle();
            Bytes.wipe(bytes);
        }
    }

    private VaultTheme theme;
    private String entryUuid, groupUuid;
    private int iconId = 0;
    private String customIconUuid = "";
    private String bgColorHex = "";
    private boolean expires = false;
    private long expiryMs = 0L;
    private Totp configuredTotp;
    private boolean configuredTotpOfficial = false;
    private boolean totpTouched = false;
    private boolean passVisible = false;
    private boolean attachmentsDirty = false;

    // Initial snapshot for accurate unsaved-changes detection on Back press.
    private int initIconId = 0;
    private String initCustomIconUuid = "";
    private String initBgColorHex = "";
    private boolean initExpires = false;
    private long initExpiryMs = 0L;
    private String initTitle = "", initUser = "", initPass = "", initUrl = "", initOverrideUrl = "", initNotes = "", initTags = "";
    private String initCustomSignature = "";

    private final List<DraftAttachment> draftAttachments = new ArrayList<DraftAttachment>();
    private final Set<String> originalAttachmentKeys = new HashSet<String>();
    private final Map<String, DraftIcon> pendingIcons = new HashMap<String, DraftIcon>();

    private KeePassIcons.IconView iconPreview;
    private EditText etTitle, etUser, etPass, etUrl, etOverrideUrl, etNotes, etTags;
    private TextView tvOtpSummary, entropyTv;
    private EntropyBarView entropyBar;
    private Button btnColor, btnExpiry;
    private CheckBox cbExpires;
    private LinearLayout customContainer, attContainer;
    private UiKit.ProgressOverlay overlay;
    private final List<CustomFieldRow> customRows = new ArrayList<CustomFieldRow>();

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(UiKit.wrapLocale(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!VaultSession.isUnlocked() || VaultSession.readOnly) { finish(); return; }
        entryUuid = getIntent().getStringExtra(EXTRA_ENTRY_UUID);
        groupUuid = getIntent().getStringExtra(EXTRA_GROUP_UUID);
        KdbxDatabase db = VaultSession.database;
        XmlNode existing = entryUuid != null ? db.findEntryByUuid(entryUuid) : null;
        if (existing != null) {
            iconId = KdbxDatabase.getNodeIconId(existing, 0);
            customIconUuid = existing.childText("CustomIconUUID", "");
            bgColorHex = existing.childText("BackgroundColor", "");
            expires = "True".equalsIgnoreCase(existing.getOrCreateChild("Times").childText("Expires", "False"));
            expiryMs = db.getTimeEpochMs(existing, "ExpiryTime");
            configuredTotp = Totp.parseFromEntry(existing);
            for (KdbxDatabase.AttachmentRef att : db.getEntryAttachments(existing)) {
                originalAttachmentKeys.add(att.key);
                draftAttachments.add(new DraftAttachment(att.key, att.sizeBytes, false, null));
            }
        }
        initIconId = iconId;
        initCustomIconUuid = customIconUuid;
        initBgColorHex = bgColorHex;
        initExpires = expires;
        initExpiryMs = expiryMs;
        buildUi();
    }

    @Override
    protected void onDestroy() {
        discardDraftBytes();
        super.onDestroy();
    }

    private void discardDraftBytes() {
        for (DraftAttachment a : draftAttachments) {
            if (a.newBytes != null) Bytes.wipe(a.newBytes);
        }
        draftAttachments.clear();
        for (DraftIcon di : pendingIcons.values()) di.recycle();
        pendingIcons.clear();
    }

    private void bindIconPreview(KdbxDatabase db) {
        if (iconPreview == null) return;
        if (customIconUuid != null && customIconUuid.startsWith(DRAFT_ICON_PREFIX)) {
            DraftIcon di = pendingIcons.get(customIconUuid);
            if (di != null && di.preview != null) {
                iconPreview.bindBitmap(di.preview, theme.accent);
                return;
            }
        }
        iconPreview.bind(db, iconId, customIconUuid, theme.accent);
    }

    private void buildUi() {
        theme = VaultTheme.apply(this);
        final KdbxDatabase db = VaultSession.database;
        final XmlNode existing = entryUuid != null ? db.findEntryByUuid(entryUuid) : null;

        FrameLayout outer = new FrameLayout(this);
        LinearLayout root = UiKit.vbox(this);
        Button saveBtn = UiKit.primaryBtn(this, theme, getString(R.string.btn_save));
        saveBtn.setMinimumHeight(UiKit.dp(this, 38));
        saveBtn.setOnClickListener(v -> saveEntry());
        root.addView(UiKit.topBar(this, theme,
                existing != null ? getString(R.string.btn_edit) : getString(R.string.btn_add_entry),
                true, saveBtn));
        root.addView(UiKit.divider(this, theme));

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = UiKit.vbox(this);
        body.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 12), UiKit.dp(this, 16), UiKit.dp(this, 32));

        // Icon + Title row
        LinearLayout topRow = UiKit.hbox(this);
        iconPreview = new KeePassIcons.IconView(this);
        bindIconPreview(db);
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48));
        ip.rightMargin = UiKit.dp(this, 12);
        iconPreview.setOnClickListener(v -> IconPickerDialog.show(
                EntryEditActivity.this, theme, db, iconId,
                customIconUuid.startsWith(DRAFT_ICON_PREFIX) ? "" : customIconUuid,
                new IconPickerDialog.Callback() {
                    @Override public void onIconSelected(int std, String cu) {
                        iconId = std;
                        customIconUuid = cu;
                        bindIconPreview(db);
                    }
                    @Override public void onCategoryIconSelected(byte[] pngBytes, String label) {
                        stageDraftIcon(pngBytes, label);
                    }
                    @Override public void onRequestImportCustomIcon() {
                        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                        i.addCategory(Intent.CATEGORY_OPENABLE);
                        i.setType("image/*");
                        UiKit.launchForResultNow(EntryEditActivity.this, i, REQ_IMPORT_ICON, false);
                    }
                }));
        topRow.addView(iconPreview, ip);

        etTitle = UiKit.input(this, theme, getString(R.string.hint_title), false);
        topRow.addView(etTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        body.addView(topRow, UiKit.matchWrap(UiKit.dp(this, 4), UiKit.dp(this, 10)));

        btnColor = UiKit.secondaryBtn(this, theme,
                bgColorHex.isEmpty() ? getString(R.string.btn_pick_color) : getString(R.string.label_color) + ": " + bgColorHex);
        btnColor.setOnClickListener(v -> ColorPickerDialog.show(EntryEditActivity.this, theme,
                getString(R.string.label_color), bgColorHex, hex -> {
                    bgColorHex = hex;
                    btnColor.setText(hex.isEmpty() ? getString(R.string.btn_pick_color)
                            : getString(R.string.label_color) + ": " + hex);
                }));
        body.addView(btnColor, UiKit.matchWrap(0, UiKit.dp(this, 6)));

        etUser = UiKit.input(this, theme, getString(R.string.hint_username), false);
        etPass = UiKit.input(this, theme, getString(R.string.label_password), true);
        etPass.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        etUrl = UiKit.input(this, theme, getString(R.string.hint_url), false);
        etOverrideUrl = UiKit.input(this, theme, "Override URL", false);
        etTags = UiKit.input(this, theme, getString(R.string.hint_tags), false);
        etNotes = UiKit.input(this, theme, getString(R.string.hint_notes), false);
        etNotes.setSingleLine(false);
        etNotes.setMinLines(3);
        etNotes.setGravity(Gravity.TOP | Gravity.START);

        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.label_username)));
        body.addView(etUser);

        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.label_password)));
        LinearLayout pwRow = UiKit.hbox(this);
        pwRow.addView(etPass, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        pwRow.addView(UiKit.iconButton(this, VectorIconView.ICON_EYE, theme.textDim, 40, v -> {
            passVisible = !passVisible;
            etPass.setInputType(passVisible
                    ? (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)
                    : (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD));
            etPass.setSelection(etPass.getText().length());
        }));
        pwRow.addView(UiKit.iconButton(this, VectorIconView.ICON_DICE, theme.accent, 40, v -> {
            Intent i = new Intent(EntryEditActivity.this, GeneratorActivity.class);
            i.putExtra(GeneratorActivity.EXTRA_PICK_MODE, true);
            UiKit.safeStartForResult(EntryEditActivity.this, i, REQ_GEN, true);
        }));
        body.addView(pwRow);

        entropyBar = new EntropyBarView(this, theme);
        LinearLayout.LayoutParams ebp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 6));
        ebp.topMargin = UiKit.dp(this, 8);
        body.addView(entropyBar, ebp);
        entropyTv = UiKit.mono(this, "", 10.5f, theme.textDim, false);
        body.addView(entropyTv, UiKit.matchWrap(UiKit.dp(this, 4), UiKit.dp(this, 4)));
        etPass.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { updateEntropy(); }
            @Override public void afterTextChanged(Editable s) {}
        });

        // Guided OTP setup
        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.label_totp)));
        tvOtpSummary = UiKit.mono(this, otpSummary(), 11.5f, theme.secondary, false);
        body.addView(tvOtpSummary, UiKit.matchWrap(0, UiKit.dp(this, 6)));
        Button btnOtp = UiKit.secondaryBtn(this, theme, getString(R.string.title_set_otp));
        btnOtp.setOnClickListener(v -> SetOtpDialog.show(EntryEditActivity.this, theme, configuredTotp,
                etTitle.getText().toString(), etUser.getText().toString(),
                new SetOtpDialog.Callback() {
                    @Override public void onOtpConfigured(Totp totp, boolean official) {
                        configuredTotp = totp;
                        configuredTotpOfficial = official;
                        totpTouched = true;
                        tvOtpSummary.setText(otpSummary());
                    }
                    @Override public void onOtpCleared() {
                        configuredTotp = null;
                        totpTouched = true;
                        tvOtpSummary.setText(otpSummary());
                    }
                }));
        body.addView(btnOtp);

        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.label_url)));
        body.addView(etUrl);
        body.addView(UiKit.sectionLabel(this, theme, "Override URL"));
        body.addView(etOverrideUrl);

        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.label_tags)));
        LinearLayout tagRow = UiKit.hbox(this);
        tagRow.addView(etTags, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tagRow.addView(UiKit.iconButton(this, VectorIconView.ICON_PLUS, theme.accent, 40, v -> pickExistingTag(db)));
        body.addView(tagRow);

        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.label_expires)));
        cbExpires = UiKit.checkBox(this, theme, R.string.label_expires, expires);
        body.addView(cbExpires);
        btnExpiry = UiKit.secondaryBtn(this, theme, formatExpiry());
        btnExpiry.setOnClickListener(v -> pickExpiryDateTime());
        body.addView(btnExpiry, UiKit.matchWrap(UiKit.dp(this, 4), UiKit.dp(this, 6)));

        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.label_notes)));
        body.addView(etNotes);

        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.label_custom_fields)));
        customContainer = UiKit.vbox(this);
        body.addView(customContainer);
        Button addField = UiKit.secondaryBtn(this, theme, "+ " + getString(R.string.btn_add_field));
        addField.setOnClickListener(v -> addCustomRow("", "", false));
        body.addView(addField, UiKit.matchWrap(UiKit.dp(this, 8), 0));

        // Draft-staged attachments (works on both existing and brand-new entries!)
        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.label_attachments)));
        attContainer = UiKit.vbox(this);
        body.addView(attContainer);
        refreshDraftAttachments();
        Button addAtt = UiKit.secondaryBtn(this, theme, "+ " + getString(R.string.btn_add_attachment));
        addAtt.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            UiKit.safeStartForResult(EntryEditActivity.this, i, REQ_ADD_ATT, false);
        });
        body.addView(addAtt, UiKit.matchWrap(UiKit.dp(this, 8), 0));

        // Prefill fields & snapshot initial state
        if (existing != null) {
            etTitle.setText(KdbxDatabase.getEntryString(existing, "Title"));
            etUser.setText(KdbxDatabase.getEntryString(existing, "UserName"));
            etPass.setText(KdbxDatabase.getEntryString(existing, "Password"));
            etUrl.setText(KdbxDatabase.getEntryString(existing, "URL"));
            etOverrideUrl.setText(existing.childText("OverrideURL", ""));
            etNotes.setText(KdbxDatabase.getEntryString(existing, "Notes"));
            etTags.setText(existing.childText("Tags", ""));
            for (XmlNode s : existing.childrenNamed("String")) {
                String k = s.childText("Key", "");
                if ("Title".equals(k) || "UserName".equals(k) || "Password".equals(k)
                        || "URL".equals(k) || "Notes".equals(k) || Totp.isOtpFieldKey(k)) continue;
                XmlNode vNode = s.child("Value");
                addCustomRow(k, vNode != null ? vNode.text : "", vNode != null && vNode.isProtected());
            }
        } else {
            String preTitle = getIntent().getStringExtra(EXTRA_PREFILL_TITLE);
            String preUser = getIntent().getStringExtra(EXTRA_PREFILL_USER);
            String prePass = getIntent().getStringExtra(EXTRA_PREFILL_PASS);
            String preUrl = getIntent().getStringExtra(EXTRA_PREFILL_URL);
            if (preTitle != null) etTitle.setText(preTitle);
            etUser.setText(preUser != null ? preUser : db.getDefaultUsername());
            if (prePass != null) etPass.setText(prePass);
            if (preUrl != null) etUrl.setText(preUrl);
        }
        initTitle = etTitle.getText().toString();
        initUser = etUser.getText().toString();
        initPass = etPass.getText().toString();
        initUrl = etUrl.getText().toString();
        initOverrideUrl = etOverrideUrl.getText().toString();
        initNotes = etNotes.getText().toString();
        initTags = etTags.getText().toString();
        initCustomSignature = customRowsSignature();
        updateEntropy();

        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        outer.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        overlay = new UiKit.ProgressOverlay(this, theme);
        outer.addView(overlay.view(), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        UiKit.attachRoot(this, outer, theme);
    }

    private void stageDraftIcon(byte[] bytes, String name) {
        String key = DRAFT_ICON_PREFIX + UUID.randomUUID().toString();
        pendingIcons.put(key, new DraftIcon(bytes, name));
        customIconUuid = key;
        if (VaultSession.database != null) bindIconPreview(VaultSession.database);
    }

    private void refreshDraftAttachments() {
        if (attContainer == null) return;
        attContainer.removeAllViews();
        for (int i = 0; i < draftAttachments.size(); i++) {
            final DraftAttachment att = draftAttachments.get(i);
            String sz = att.sizeBytes >= 1024 ? (att.sizeBytes / 1024) + " KB" : att.sizeBytes + " B";
            String tag = att.isNew ? " • *" : "";
            LinearLayout row = UiKit.card(this, theme, false);
            LinearLayout inner = UiKit.hbox(this);
            inner.addView(UiKit.mono(this, att.key + "  (" + sz + ")" + tag, 12f,
                    att.isNew ? theme.accent : theme.text, false),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            inner.addView(UiKit.iconButton(this, VectorIconView.ICON_TRASH, theme.danger, 36, v -> {
                if (att.newBytes != null) Bytes.wipe(att.newBytes);
                draftAttachments.remove(att);
                attachmentsDirty = true;
                refreshDraftAttachments();
            }));
            row.addView(inner);
            attContainer.addView(row, UiKit.matchWrap(0, UiKit.dp(this, 8)));
        }
    }

    private String customRowsSignature() {
        StringBuilder sb = new StringBuilder();
        for (CustomFieldRow r : customRows) {
            sb.append(r.key.getText()).append('\0')
              .append(r.val.getText()).append('\0')
              .append(r.prot.isChecked() ? '1' : '0').append('\1');
        }
        return sb.toString();
    }

    private boolean hasUnsavedChanges() {
        if (attachmentsDirty || totpTouched || !pendingIcons.isEmpty() && customIconUuid.startsWith(DRAFT_ICON_PREFIX)) {
            return true;
        }
        return iconId != initIconId
                || !customIconUuid.equals(initCustomIconUuid)
                || !bgColorHex.equals(initBgColorHex)
                || cbExpires.isChecked() != initExpires
                || expiryMs != initExpiryMs
                || !etTitle.getText().toString().equals(initTitle)
                || !etUser.getText().toString().equals(initUser)
                || !etPass.getText().toString().equals(initPass)
                || !etUrl.getText().toString().equals(initUrl)
                || !etOverrideUrl.getText().toString().equals(initOverrideUrl)
                || !etNotes.getText().toString().equals(initNotes)
                || !etTags.getText().toString().equals(initTags)
                || !customRowsSignature().equals(initCustomSignature);
    }

    private String otpSummary() {
        if (configuredTotp == null) return getString(R.string.otp_not_configured);
        return configuredTotp.type.name() + " • " + configuredTotp.tokenType.name()
                + " • " + configuredTotp.digits + "d • " + configuredTotp.hashAlgo.uriName;
    }

    private String formatExpiry() {
        if (expiryMs <= 0) return getString(R.string.btn_pick_date);
        return DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(new Date(expiryMs));
    }

    private void pickExpiryDateTime() {
        final Calendar cal = Calendar.getInstance();
        if (expiryMs > 0) cal.setTimeInMillis(expiryMs);
        UiKit.showDatePicker(this, theme, cal, (view, y, m, d) -> {
            cal.set(y, m, d);
            UiKit.showTimePicker(EntryEditActivity.this, theme, cal, (tp, h, min) -> {
                cal.set(Calendar.HOUR_OF_DAY, h);
                cal.set(Calendar.MINUTE, min);
                cal.set(Calendar.SECOND, 0);
                expiryMs = cal.getTimeInMillis();
                cbExpires.setChecked(true);
                btnExpiry.setText(formatExpiry());
            });
        });
    }

    private void pickExistingTag(KdbxDatabase db) {
        final List<String> tags = db.getAllTags();
        if (tags.isEmpty()) {
            Toast.makeText(this, R.string.label_no_tags, Toast.LENGTH_SHORT).show();
            return;
        }
        UiKit.safeShow(this, UiKit.dialog(this, theme).setTitle(R.string.menu_tags)
                .setItems(tags.toArray(new String[0]), (d, w) -> {
                    String cur = etTags.getText().toString().trim();
                    String pick = tags.get(w);
                    if (cur.isEmpty()) etTags.setText(pick);
                    else if (!cur.contains(pick)) etTags.setText(cur + ", " + pick);
                }));
    }

    private void addCustomRow(String k, String v, boolean prot) {
        final LinearLayout card = UiKit.card(this, theme, false);
        final EditText ek = UiKit.input(this, theme, getString(R.string.hint_field_name), false);
        ek.setText(k);
        final EditText ev = UiKit.input(this, theme, getString(R.string.hint_field_value), prot);
        ev.setText(v);
        LinearLayout bottom = UiKit.hbox(this);
        final CheckBox cb = UiKit.checkBox(this, theme, R.string.label_protected, prot);
        bottom.addView(cb, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final CustomFieldRow row = new CustomFieldRow(ek, ev, cb, card);
        bottom.addView(UiKit.iconButton(this, VectorIconView.ICON_TRASH, theme.danger, 36, view -> {
            customRows.remove(row);
            customContainer.removeView(card);
        }));
        card.addView(ek, UiKit.matchWrap(0, UiKit.dp(this, 8)));
        card.addView(ev, UiKit.matchWrap(0, UiKit.dp(this, 6)));
        card.addView(bottom);
        customRows.add(row);
        customContainer.addView(card, UiKit.matchWrap(0, UiKit.dp(this, 10)));
    }

    private void updateEntropy() {
        int bits = PasswordGenerator.estimateEntropyBits(etPass.getText().toString());
        entropyBar.setBits(bits);
        entropyTv.setText(getString(R.string.label_entropy, bits));
    }

    private void saveEntry() {
        final KdbxDatabase db = VaultSession.database;
        if (db == null) return;
        XmlNode entry = entryUuid != null ? db.findEntryByUuid(entryUuid) : null;
        if (entry != null) {
            db.pushHistory(entry);
        } else {
            XmlNode parent = db.findGroupByUuid(groupUuid);
            if (parent == null) parent = db.getRootGroup();
            entry = db.createEntry(parent, "", "", "", "", "", "", "");
            entryUuid = entry.childText("UUID", "");
        }

        // Commit staged custom / category icon ONLY now!
        String finalCustomIcon = customIconUuid;
        if (customIconUuid != null && customIconUuid.startsWith(DRAFT_ICON_PREFIX)) {
            DraftIcon di = pendingIcons.get(customIconUuid);
            if (di != null) {
                finalCustomIcon = db.addCustomIcon(di.bytes, di.name);
                KeePassIcons.clearCache();
            } else {
                finalCustomIcon = "";
            }
        }

        entry.setChildText("IconID", String.valueOf(iconId));
        if (!finalCustomIcon.isEmpty()) entry.setChildText("CustomIconUUID", finalCustomIcon);
        else entry.removeChildrenNamed("CustomIconUUID");
        if (!bgColorHex.isEmpty()) entry.setChildText("BackgroundColor", bgColorHex);
        else entry.removeChildrenNamed("BackgroundColor");

        String ovUrl = etOverrideUrl.getText().toString().trim();
        if (!ovUrl.isEmpty()) entry.setChildText("OverrideURL", ovUrl);
        else entry.removeChildrenNamed("OverrideURL");

        XmlNode times = entry.getOrCreateChild("Times");
        times.setChildText("Expires", cbExpires.isChecked() ? "True" : "False");
        if (expiryMs > 0) db.setTimeEpochMs(entry, "ExpiryTime", expiryMs);

        KdbxDatabase.setEntryString(entry, "Title", etTitle.getText().toString(), false);
        KdbxDatabase.setEntryString(entry, "UserName", etUser.getText().toString(), false);
        KdbxDatabase.setEntryString(entry, "Password", etPass.getText().toString(), true);
        KdbxDatabase.setEntryString(entry, "URL", etUrl.getText().toString(), false);
        KdbxDatabase.setEntryString(entry, "Notes", etNotes.getText().toString(), false);
        entry.setChildText("Tags", etTags.getText().toString().trim());

        if (totpTouched) {
            if (configuredTotp != null) {
                configuredTotp.applyToEntry(entry, etTitle.getText().toString(), etUser.getText().toString(), configuredTotpOfficial);
            } else {
                Totp.clearOtpFields(entry);
            }
        }

        // Replace custom fields ONLY (preserve standard + all OTP fields!)
        for (int i = entry.children.size() - 1; i >= 0; i--) {
            XmlNode c = entry.children.get(i);
            if (!"String".equals(c.name)) continue;
            String k = c.childText("Key", "");
            if ("Title".equals(k) || "UserName".equals(k) || "Password".equals(k)
                    || "URL".equals(k) || "Notes".equals(k) || Totp.isOtpFieldKey(k)) continue;
            entry.children.remove(i);
        }
        for (CustomFieldRow r : customRows) {
            String k = r.key.getText().toString().trim();
            if (!k.isEmpty()) KdbxDatabase.setEntryString(entry, k, r.val.getText().toString(), r.prot.isChecked());
        }

        // Commit staged attachment additions & deletions ONLY now!
        if (attachmentsDirty) {
            Set<String> keptOrig = new HashSet<String>();
            for (DraftAttachment a : draftAttachments) {
                if (!a.isNew) keptOrig.add(a.key);
            }
            for (String oldKey : originalAttachmentKeys) {
                if (!keptOrig.contains(oldKey)) db.removeAttachment(entry, oldKey);
            }
            for (DraftAttachment a : draftAttachments) {
                if (a.isNew && a.newBytes != null) {
                    db.addAttachment(entry, a.key, a.newBytes, true);
                }
            }
        }

        db.setTimeNow(entry, "LastModificationTime");
        db.dirty = true;
        attachmentsDirty = false;
        discardDraftBytes();

        if (AppPrefs.isAutoSave(this)) {
            overlay.show(getString(R.string.label_saving), VaultSession.vaultLabel);
            new Thread(() -> {
                try {
                    VaultSession.saveActive(EntryEditActivity.this);
                    runOnUiThread(() -> {
                        if (!UiKit.isAlive(EntryEditActivity.this)) return;
                        overlay.hide();
                        Toast.makeText(EntryEditActivity.this, R.string.label_saved, Toast.LENGTH_SHORT).show();
                        finish();
                        UiKit.slideBack(EntryEditActivity.this);
                    });
                } catch (final Exception e) {
                    runOnUiThread(() -> {
                        if (!UiKit.isAlive(EntryEditActivity.this)) return;
                        overlay.hide();
                        Toast.makeText(EntryEditActivity.this,
                                getString(R.string.label_save_failed, e.getMessage()), Toast.LENGTH_LONG).show();
                    });
                }
            }).start();
        } else {
            finish();
            UiKit.slideBack(this);
        }
    }

    @Override
    protected void onActivityResult(int reqCode, int resCode, Intent data) {
        super.onActivityResult(reqCode, resCode, data);
        if (resCode != RESULT_OK || data == null) return;
        if (reqCode == REQ_GEN) {
            String pw = data.getStringExtra(GeneratorActivity.EXTRA_RESULT);
            if (pw != null) etPass.setText(pw);
        } else if (reqCode == REQ_IMPORT_ICON && data.getData() != null) {
            final Uri uri = data.getData();
            overlay.show(getString(R.string.label_saving), "");
            new Thread(() -> {
                try {
                    final byte[] bytes = VaultSession.readUri(this, uri);
                    if (bytes.length > 512 * 1024) throw new IllegalArgumentException("Icon > 512 KB");
                    final String name = uri.getLastPathSegment();
                    runOnUiThread(() -> {
                        if (!UiKit.isAlive(this)) return;
                        overlay.hide();
                        stageDraftIcon(bytes, name);
                    });
                } catch (final Exception e) {
                    runOnUiThread(() -> {
                        if (!UiKit.isAlive(this)) return;
                        overlay.hide();
                        Toast.makeText(this, String.valueOf(e.getMessage()), Toast.LENGTH_SHORT).show();
                    });
                }
            }).start();
        } else if (reqCode == REQ_ADD_ATT && data.getData() != null) {
            final Uri uri = data.getData();
            overlay.show(getString(R.string.label_saving), "");
            new Thread(() -> {
                try {
                    final byte[] bytes = VaultSession.readUri(this, uri);
                    String name = uri.getLastPathSegment();
                    if (name == null || name.isEmpty()) name = "attachment.bin";
                    int sl = name.lastIndexOf('/');
                    if (sl >= 0) name = name.substring(sl + 1);
                    final String finalName = uniqueDraftName(name);
                    runOnUiThread(() -> {
                        if (!UiKit.isAlive(this)) return;
                        overlay.hide();
                        draftAttachments.add(new DraftAttachment(finalName, bytes.length, true, bytes));
                        attachmentsDirty = true;
                        refreshDraftAttachments();
                    });
                } catch (final Exception e) {
                    runOnUiThread(() -> {
                        if (!UiKit.isAlive(this)) return;
                        overlay.hide();
                        Toast.makeText(this, String.valueOf(e.getMessage()), Toast.LENGTH_SHORT).show();
                    });
                }
            }).start();
        }
    }

    private String uniqueDraftName(String base) {
        String candidate = base;
        int n = 1;
        while (hasDraftAttachment(candidate)) {
            int dot = base.lastIndexOf('.');
            if (dot > 0) candidate = base.substring(0, dot) + "_" + n + base.substring(dot);
            else candidate = base + "_" + n;
            n++;
        }
        return candidate;
    }

    private boolean hasDraftAttachment(String key) {
        for (DraftAttachment a : draftAttachments) {
            if (a.key.equals(key)) return true;
        }
        return false;
    }

    @Override
    public void onBackPressed() {
        if (!hasUnsavedChanges()) {
            finish();
            UiKit.slideBack(this);
            return;
        }
        UiKit.safeShow(this, UiKit.dialog(this, theme)
                .setTitle(R.string.label_discard_title)
                .setMessage(R.string.label_discard_confirm)
                .setPositiveButton(R.string.btn_discard, (d, w) -> {
                    discardDraftBytes();
                    finish();
                    UiKit.slideBack(EntryEditActivity.this);
                })
                .setNegativeButton(R.string.btn_cancel, null));
    }
}
