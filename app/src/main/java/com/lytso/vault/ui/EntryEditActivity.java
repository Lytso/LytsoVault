/*
 * Copyright 2026 Lytso.
 * Copyright 2019-2026 Jeremy Jamet / Kunzisoft (EntryEditFragment parity).
 * GPL-3.0-or-later — Part of LytsoVault.
 * Full entry editor with 100% isolated draft state:
 * - Bounded multiline Notes & custom fields with internal scroll + ▲/▼ scroll-position indicator
 * - Pure-native zero-flicker drag-and-drop field reordering (opaque Bitmap snapshot overlay +
 *   translationY neighbor sliding + smooth ScrollView edge auto-scroll) + animated ↑/↓ buttons
 * - Device-clock expiry anchored to now (+1w / +1m / +1y shortcuts read live clock)
 * - Cross-app compatible field order via Entry/CustomData (lytsovault.field_order)
 * - Custom tag-with-3-dots action menu (ICON_TAG_MORE): Edit, Protect (locked when Trash armed), 2-stage Trash
 */
package com.lytso.vault.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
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
import java.util.Locale;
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
    private static final String CUSTOM_PREFIX = "cf:";

    private static final String[] STD_FIELDS = {
        "UserName", "Password", "OTP", "URL", "OverrideURL", "Notes"
    };

    private static final class CustomFieldDraft {
        final String id = UUID.randomUUID().toString();
        String key;
        boolean prot;
        boolean pendingDelete;
        LinearLayout card;
        TextView tvKey;
        TextView tvBadges;
        UiKit.MultilineBox valBox;
        EditText etVal;
        View btnUp, btnDown;
        CustomFieldDraft(String key, boolean prot) {
            this.key = key;
            this.prot = prot;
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

    // Initial snapshot for exact unsaved-changes detection on Back press
    private int initIconId = 0;
    private String initCustomIconUuid = "";
    private String initBgColorHex = "";
    private boolean initExpires = false;
    private long initExpiryMs = 0L;
    private String initTitle = "", initUser = "", initPass = "", initUrl = "", initOverrideUrl = "", initNotes = "", initTags = "";
    private String initCustomSignature = "";
    private String initOrderSignature = "";

    private final List<DraftAttachment> draftAttachments = new ArrayList<DraftAttachment>();
    private final Set<String> originalAttachmentKeys = new HashSet<String>();
    private final Map<String, DraftIcon> pendingIcons = new HashMap<String, DraftIcon>();

    private final List<String> orderedTokens = new ArrayList<String>();
    private final Map<String, View> tokenCards = new HashMap<String, View>();
    private final Map<String, View[]> tokenArrows = new HashMap<String, View[]>();
    private final Map<String, CustomFieldDraft> customDrafts = new HashMap<String, CustomFieldDraft>();

    private FrameLayout outer;
    private ScrollView scroll;
    private KeePassIcons.IconView iconPreview;
    private EditText etTitle, etUser, etPass, etUrl, etOverrideUrl, etNotes, etTags;
    private UiKit.MultilineBox notesBox;
    private TextView tvOtpSummary, entropyTv;
    private EntropyBarView entropyBar;
    private Button btnColor, btnExpiry;
    private CheckBox cbExpires;
    private LinearLayout fieldsContainer, attContainer;
    private UiKit.ProgressOverlay overlay;

    private static final long DRAG_HOLD_MS = 220L;
    private static final int A11Y_MOVE_UP = 0x7F0A1101;
    private static final int A11Y_MOVE_DOWN = 0x7F0A1102;

    // Zero-flicker native long-press drag-and-drop state (clamped strictly inside fieldsContainer)
    private boolean dragging = false;
    private boolean settling = false;
    private int touchSlopPx = 12;
    private float holdDownRawX = 0f;
    private float holdDownRawY = 0f;
    private Runnable pendingDragRunnable = null;
    private String dragToken = null;
    private View dragView = null;
    private ImageView dragGhost = null;
    private Bitmap dragBitmap = null;
    private int dragOrigIdx = -1;
    private int dragTargetIdx = -1;
    private int dragSlotSpan = 0;
    private float dragTouchOffsetY = 0f;
    private float lastDragRawY = 0f;
    private int autoScrollSpeedPx = 0;
    private final DecelerateInterpolator easeOut = new DecelerateInterpolator(1.6f);
    private final Handler dragHandler = new Handler(Looper.getMainLooper());
    private final Runnable autoScrollTick = new Runnable() {
        @Override public void run() {
            if (!dragging || scroll == null || autoScrollSpeedPx == 0) return;
            int beforeY = scroll.getScrollY();
            scroll.scrollBy(0, autoScrollSpeedPx);
            if (scroll.getScrollY() != beforeY) {
                updateDragPosition(lastDragRawY);
            }
            dragHandler.postDelayed(this, 16L);
        }
    };

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(UiKit.wrapLocale(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!VaultSession.isUnlocked() || VaultSession.readOnly) { finish(); return; }
        touchSlopPx = ViewConfiguration.get(this).getScaledTouchSlop();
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
        } else {
            // New entries default cleanly to device clock + 1 month (unchecked)
            expiryMs = UiKit.expiryFromNow(Calendar.MONTH, 1);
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
        cleanupDragOverlay();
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

        outer = new FrameLayout(this);
        LinearLayout root = UiKit.vbox(this);
        Button saveBtn = UiKit.primaryBtn(this, theme, getString(R.string.btn_save));
        saveBtn.setMinimumHeight(UiKit.dp(this, 38));
        saveBtn.setOnClickListener(v -> saveEntry());
        root.addView(UiKit.topBar(this, theme,
                existing != null ? getString(R.string.btn_edit) : getString(R.string.btn_add_entry),
                true, saveBtn));
        root.addView(UiKit.divider(this, theme));

        scroll = new ScrollView(this);
        LinearLayout body = UiKit.vbox(this);
        body.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 12), UiKit.dp(this, 16), UiKit.dp(this, 36));

        // Pinned anchor: Icon + Title + Color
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

        // Reorder hint
        TextView orderHint = UiKit.text(this, getString(R.string.label_field_order_hint), 11.5f, theme.textDim, false);
        body.addView(orderHint, UiKit.matchWrap(UiKit.dp(this, 6), UiKit.dp(this, 10)));

        // Standard inputs (Notes uses bounded MultilineBox with live ▲/▼ scroll indicator!)
        etUser = UiKit.input(this, theme, getString(R.string.hint_username), false);
        etPass = UiKit.input(this, theme, getString(R.string.label_password), true);
        etPass.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        etUrl = UiKit.input(this, theme, getString(R.string.hint_url), false);
        etOverrideUrl = UiKit.input(this, theme, getString(R.string.label_override_url), false);
        notesBox = UiKit.multilineField(this, theme, getString(R.string.hint_notes), 3, 6, false);
        etNotes = notesBox.editText();
        etTags = UiKit.input(this, theme, getString(R.string.hint_tags), false);

        // Unified reorderable container for standard + custom fields
        fieldsContainer = UiKit.vbox(this);
        fieldsContainer.setClipChildren(false);
        body.addView(fieldsContainer);

        buildStandardFieldCards();

        // Prefill values + build custom field drafts in saved cross-app order
        orderedTokens.clear();
        customDrafts.clear();
        Map<String, String> keyToCustomToken = new HashMap<String, String>();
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
                String tok = createCustomFieldCard(k, vNode != null ? vNode.text : "",
                        vNode != null && vNode.isProtected());
                keyToCustomToken.put(k, tok);
            }
            List<String> savedOrder = KdbxDatabase.getEntryFieldOrder(existing);
            for (String key : savedOrder) {
                if (tokenCards.containsKey(key) && !orderedTokens.contains(key)) {
                    orderedTokens.add(key);
                } else {
                    String ct = keyToCustomToken.get(key);
                    if (ct != null && !orderedTokens.contains(ct)) orderedTokens.add(ct);
                }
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
        for (String std : STD_FIELDS) {
            if (!orderedTokens.contains(std)) orderedTokens.add(std);
        }
        for (String tok : customDrafts.keySet()) {
            if (!orderedTokens.contains(tok)) orderedTokens.add(tok);
        }
        renderOrderedFields(false);
        notesBox.refreshIndicator();

        Button addField = UiKit.secondaryBtn(this, theme, "+ " + getString(R.string.btn_add_field));
        addField.setOnClickListener(v -> showAddCustomFieldDialog());
        body.addView(addField, UiKit.matchWrap(UiKit.dp(this, 6), UiKit.dp(this, 8)));

        // Tags
        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.label_tags)));
        LinearLayout tagRow = UiKit.hbox(this);
        tagRow.addView(etTags, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tagRow.addView(UiKit.iconButton(this, VectorIconView.ICON_PLUS, theme.accent, 40, v -> pickExistingTag(db)));
        body.addView(tagRow);

        // Expiry date anchored to live device clock + 1-tap shortcuts (+1w / +1m / +1y)
        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.label_expires)));
        cbExpires = UiKit.checkBox(this, theme, R.string.label_expires, expires);
        body.addView(cbExpires);
        btnExpiry = UiKit.secondaryBtn(this, theme, formatExpiry());
        btnExpiry.setOnClickListener(v -> pickExpiryDateTime());
        body.addView(btnExpiry, UiKit.matchWrap(UiKit.dp(this, 4), UiKit.dp(this, 8)));

        LinearLayout shortcutRow = UiKit.hbox(this);
        shortcutRow.addView(expiryChip(R.string.label_expiry_1w, Calendar.WEEK_OF_YEAR, 1), chipLp(true));
        shortcutRow.addView(expiryChip(R.string.label_expiry_1m, Calendar.MONTH, 1), chipLp(true));
        shortcutRow.addView(expiryChip(R.string.label_expiry_1y, Calendar.YEAR, 1), chipLp(false));
        body.addView(shortcutRow, UiKit.matchWrap(0, UiKit.dp(this, 4)));
        body.addView(UiKit.text(this, getString(R.string.label_expiry_hint), 11f, theme.textDim, false));

        // Draft-staged attachments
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

        initTitle = etTitle.getText().toString();
        initUser = etUser.getText().toString();
        initPass = etPass.getText().toString();
        initUrl = etUrl.getText().toString();
        initOverrideUrl = etOverrideUrl.getText().toString();
        initNotes = etNotes.getText().toString();
        initTags = etTags.getText().toString();
        initCustomSignature = customRowsSignature();
        initOrderSignature = orderSignature();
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

    private void buildStandardFieldCards() {
        tokenCards.clear();
        tokenArrows.clear();

        registerTokenCard("UserName", wrapStandardCard("UserName", getString(R.string.label_username), etUser));

        LinearLayout pwContent = UiKit.vbox(this);
        LinearLayout pwRow = UiKit.hbox(this);
        pwRow.addView(etPass, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        pwRow.addView(UiKit.iconButton(this, VectorIconView.ICON_EYE, theme.textDim, 38, v -> {
            passVisible = !passVisible;
            etPass.setInputType(passVisible
                    ? (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)
                    : (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD));
            etPass.setSelection(etPass.getText().length());
        }));
        pwRow.addView(UiKit.iconButton(this, VectorIconView.ICON_DICE, theme.accent, 38, v -> {
            Intent i = new Intent(EntryEditActivity.this, GeneratorActivity.class);
            i.putExtra(GeneratorActivity.EXTRA_PICK_MODE, true);
            UiKit.safeStartForResult(EntryEditActivity.this, i, REQ_GEN, true);
        }));
        pwContent.addView(pwRow);
        entropyBar = new EntropyBarView(this, theme);
        LinearLayout.LayoutParams ebp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 6));
        ebp.topMargin = UiKit.dp(this, 8);
        pwContent.addView(entropyBar, ebp);
        entropyTv = UiKit.mono(this, "", 10.5f, theme.textDim, false);
        pwContent.addView(entropyTv, UiKit.matchWrap(UiKit.dp(this, 4), 0));
        etPass.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { updateEntropy(); }
            @Override public void afterTextChanged(Editable s) {}
        });
        registerTokenCard("Password", wrapStandardCard("Password", getString(R.string.label_password), pwContent));

        LinearLayout otpContent = UiKit.vbox(this);
        tvOtpSummary = UiKit.mono(this, otpSummary(), 11.5f, theme.secondary, false);
        otpContent.addView(tvOtpSummary, UiKit.matchWrap(0, UiKit.dp(this, 8)));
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
        otpContent.addView(btnOtp);
        registerTokenCard("OTP", wrapStandardCard("OTP", getString(R.string.label_totp), otpContent));

        registerTokenCard("URL", wrapStandardCard("URL", getString(R.string.label_url), etUrl));
        registerTokenCard("OverrideURL", wrapStandardCard("OverrideURL", getString(R.string.label_override_url), etOverrideUrl));
        registerTokenCard("Notes", wrapStandardCard("Notes", getString(R.string.label_notes), notesBox));
    }

    private LinearLayout wrapStandardCard(final String token, String label, View content) {
        final LinearLayout card = UiKit.card(this, theme, false);
        LinearLayout header = UiKit.hbox(this);
        header.setMinimumHeight(dp(34));
        header.setPadding(dp(2), dp(2), dp(2), dp(4));

        TextView tv = UiKit.mono(this, label.toUpperCase(Locale.getDefault()), 10.5f, theme.accent, true);
        header.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        attachHeaderLongPressDrag(token, card, header);

        card.addView(header, UiKit.matchWrap(0, dp(4)));
        card.addView(content);
        card.setLayoutParams(UiKit.matchWrap(0, dp(10)));
        return card;
    }

    /**
     * Press-and-hold (220ms) anywhere on a field header lifts & drags the card cleanly without
     * 6-dot icons or arrow clutter, while keeping TalkBack move actions accessible.
     */
    private void attachHeaderLongPressDrag(final String token, final View card, final View header) {
        header.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                int idx = orderedTokens.indexOf(token);
                if (idx > 0) {
                    info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
                            A11Y_MOVE_UP, getString(R.string.label_move_up)));
                }
                if (idx >= 0 && idx < orderedTokens.size() - 1) {
                    info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
                            A11Y_MOVE_DOWN, getString(R.string.label_move_down)));
                }
            }

            @Override
            public boolean performAccessibilityAction(View host, int action, Bundle args) {
                if (action == A11Y_MOVE_UP) { moveTokenAnimated(token, -1); return true; }
                if (action == A11Y_MOVE_DOWN) { moveTokenAnimated(token, 1); return true; }
                return super.performAccessibilityAction(host, action, args);
            }
        });

        header.setOnTouchListener((v, ev) -> {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    cancelPendingDrag();
                    if (!dragging && !settling) {
                        holdDownRawX = ev.getRawX();
                        holdDownRawY = ev.getRawY();
                        lastDragRawY = holdDownRawY;
                        pendingDragRunnable = () -> {
                            pendingDragRunnable = null;
                            if (!dragging && !settling && UiKit.isAlive(EntryEditActivity.this)) {
                                beginDrag(token, card, lastDragRawY);
                            }
                        };
                        dragHandler.postDelayed(pendingDragRunnable, DRAG_HOLD_MS);
                        return true;
                    }
                    return false;
                case MotionEvent.ACTION_MOVE:
                    lastDragRawY = ev.getRawY();
                    if (dragging && dragView == card) {
                        updateDragPosition(ev.getRawY());
                        return true;
                    }
                    if (pendingDragRunnable != null) {
                        float dx = Math.abs(ev.getRawX() - holdDownRawX);
                        float dy = Math.abs(ev.getRawY() - holdDownRawY);
                        if (dx > touchSlopPx || dy > touchSlopPx) {
                            cancelPendingDrag();
                            return false;
                        }
                        return true;
                    }
                    return false;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    cancelPendingDrag();
                    if (dragging && dragView == card) {
                        finishDrag();
                        return true;
                    }
                    return false;
            }
            return false;
        });
    }

    private void cancelPendingDrag() {
        if (pendingDragRunnable != null) {
            dragHandler.removeCallbacks(pendingDragRunnable);
            pendingDragRunnable = null;
        }
    }

    private void beginDrag(String token, View card, float rawY) {
        if (fieldsContainer == null || outer == null || scroll == null) return;
        int idx = orderedTokens.indexOf(token);
        int w = card.getWidth();
        int h = card.getHeight();
        if (idx < 0 || w <= 0 || h <= 0) return;

        // Clear any IME focus cleanly before lifting card snapshot
        View focused = getCurrentFocus();
        if (focused != null) focused.clearFocus();

        // Capture opaque snapshot (zero OS DragShadow grey tint, zero flicker!)
        Bitmap bm;
        try {
            bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bm);
            card.draw(c);
        } catch (Throwable ignored) {
            return;
        }

        int[] cardLoc = new int[2];
        int[] outerLoc = new int[2];
        card.getLocationInWindow(cardLoc);
        outer.getLocationInWindow(outerLoc);

        dragBitmap = bm;
        dragGhost = new ImageView(this);
        dragGhost.setImageBitmap(bm);
        GradientDrawable liftBorder = new GradientDrawable();
        liftBorder.setColor(theme.surface);
        liftBorder.setCornerRadius(dp(14));
        liftBorder.setStroke(Math.max(2, dp(1.5f)), theme.accent);
        dragGhost.setBackground(liftBorder);
        dragGhost.setElevation(dp(14));
        dragGhost.setScaleX(1.02f);
        dragGhost.setScaleY(1.02f);

        FrameLayout.LayoutParams glp = new FrameLayout.LayoutParams(w, h);
        glp.leftMargin = cardLoc[0] - outerLoc[0];
        dragGhost.setTranslationY(cardLoc[1] - outerLoc[1]);
        outer.addView(dragGhost, glp);

        dragging = true;
        dragToken = token;
        dragView = card;
        dragOrigIdx = idx;
        dragTargetIdx = idx;
        dragSlotSpan = slotSpan(card);
        dragTouchOffsetY = rawY - cardLoc[1];
        lastDragRawY = rawY;

        // Hide real slot in-place so ZERO requestLayout() occurs during drag!
        card.setVisibility(View.INVISIBLE);
        card.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        if (scroll.getParent() != null) scroll.getParent().requestDisallowInterceptTouchEvent(true);
        scroll.requestDisallowInterceptTouchEvent(true);
    }

    private void updateDragPosition(float rawY) {
        if (!dragging || dragGhost == null || fieldsContainer == null || outer == null || scroll == null) return;
        lastDragRawY = rawY;

        int[] outerLoc = new int[2];
        int[] scrollLoc = new int[2];
        int[] contLoc = new int[2];
        outer.getLocationInWindow(outerLoc);
        scroll.getLocationInWindow(scrollLoc);
        fieldsContainer.getLocationInWindow(contLoc);

        float rawGhostTop = (rawY - dragTouchOffsetY) - outerLoc[1];
        float containerTopInOuter = contLoc[1] - outerLoc[1];
        // Bottom edge of the last real card (exclude trailing 10dp bottomMargin so card stops flush before + Add Field!)
        float containerContentBot = containerTopInOuter + Math.max(0, fieldsContainer.getHeight() - dp(10));
        float containerMaxTop = containerContentBot - dragGhost.getHeight();
        float scrollVisTop = scrollLoc[1] - outerLoc[1];
        float scrollVisMaxTop = (scrollLoc[1] + scroll.getHeight() - outerLoc[1]) - dragGhost.getHeight();

        // Hard mechanical rail: ghost NEVER leaves fieldsContainer bounds (never drifts into + Add Field / Tags / Attachments!)
        float minTop = Math.max(containerTopInOuter, scrollVisTop);
        float maxTop = Math.min(containerMaxTop, scrollVisMaxTop);
        if (minTop > maxTop) {
            minTop = containerTopInOuter;
            maxTop = Math.max(containerTopInOuter, containerMaxTop);
        }
        float ghostTopInOuter = Math.max(minTop, Math.min(maxTop, rawGhostTop));
        dragGhost.setTranslationY(ghostTopInOuter);

        // Compute ghost center inside fieldsContainer (automatically tracks live auto-scroll!)
        float ghostCenterInContainer = (ghostTopInOuter + dragGhost.getHeight() * 0.5f) - containerTopInOuter;
        int nextIdx = computeTargetIndex(ghostCenterInContainer);
        if (nextIdx != dragTargetIdx) {
            dragTargetIdx = nextIdx;
            dragGhost.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            animateDragNeighbors();
        }

        // Bounded edge auto-scroll: ONLY scrolls while fieldsContainer itself still has cards beyond viewport edge!
        int topZone = scrollLoc[1] + dp(72);
        int botZone = scrollLoc[1] + scroll.getHeight() - dp(84);
        boolean hasFieldsAbove = containerTopInOuter < scrollVisTop - 2f;
        boolean hasFieldsBelow = containerContentBot > (scrollLoc[1] + scroll.getHeight() - outerLoc[1]) + 2f;
        int newSpeed = 0;
        if (rawY < topZone && hasFieldsAbove) {
            float factor = Math.min(1f, (topZone - rawY) / Math.max(1f, dp(72)));
            newSpeed = -Math.max(dp(4), Math.round(factor * dp(15)));
        } else if (rawY > botZone && hasFieldsBelow) {
            float factor = Math.min(1f, (rawY - botZone) / Math.max(1f, dp(84)));
            newSpeed = Math.max(dp(4), Math.round(factor * dp(15)));
        }
        if (newSpeed != autoScrollSpeedPx) {
            autoScrollSpeedPx = newSpeed;
            dragHandler.removeCallbacks(autoScrollTick);
            if (autoScrollSpeedPx != 0) dragHandler.post(autoScrollTick);
        }
    }

    private int computeTargetIndex(float centerYInContainer) {
        int count = fieldsContainer.getChildCount();
        float y = 0f;
        int slot = 0;
        for (int i = 0; i < count; i++) {
            if (i == dragOrigIdx) continue;
            int sh = slotSpan(fieldsContainer.getChildAt(i));
            if (centerYInContainer < y + sh * 0.5f) return slot;
            y += sh;
            slot++;
        }
        return Math.max(0, count - 1);
    }

    private void animateDragNeighbors() {
        int count = fieldsContainer.getChildCount();
        for (int i = 0; i < count; i++) {
            if (i == dragOrigIdx) continue;
            View child = fieldsContainer.getChildAt(i);
            float ty = 0f;
            if (dragOrigIdx < dragTargetIdx && i > dragOrigIdx && i <= dragTargetIdx) {
                ty = -dragSlotSpan;
            } else if (dragOrigIdx > dragTargetIdx && i >= dragTargetIdx && i < dragOrigIdx) {
                ty = dragSlotSpan;
            }
            child.animate().cancel();
            child.animate().translationY(ty).setDuration(140L).setInterpolator(easeOut).start();
        }
    }

    private void finishDrag() {
        if (!dragging || dragGhost == null || dragView == null) {
            cleanupDragOverlay();
            return;
        }
        dragging = false;
        settling = true;
        autoScrollSpeedPx = 0;
        dragHandler.removeCallbacks(autoScrollTick);

        final int orig = dragOrigIdx;
        final int target = dragTargetIdx;
        final String tok = dragToken;
        final View view = dragView;
        final ImageView ghost = dragGhost;

        // Calculate exact landing Y in outer coordinates so ghost settles seamlessly onto slot
        float targetTopInContainer = 0f;
        int slot = 0;
        int count = fieldsContainer.getChildCount();
        for (int i = 0; i < count; i++) {
            if (i == orig) continue;
            if (slot == target) break;
            targetTopInContainer += slotSpan(fieldsContainer.getChildAt(i));
            slot++;
        }
        int[] contLoc = new int[2];
        int[] outerLoc = new int[2];
        fieldsContainer.getLocationInWindow(contLoc);
        outer.getLocationInWindow(outerLoc);
        float settleY = (contLoc[1] - outerLoc[1]) + targetTopInContainer;

        ghost.animate()
                .translationY(settleY)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(145L)
                .setInterpolator(easeOut)
                .withEndAction(() -> {
                    // Single atomic structural reorder after animation — ZERO flicker!
                    int n = fieldsContainer.getChildCount();
                    for (int i = 0; i < n; i++) {
                        View c = fieldsContainer.getChildAt(i);
                        c.animate().cancel();
                        c.setTranslationY(0f);
                    }
                    if (orig != target && tok != null && orig >= 0 && target >= 0 && target < orderedTokens.size()) {
                        orderedTokens.remove(orig);
                        orderedTokens.add(target, tok);
                        fieldsContainer.removeView(view);
                        fieldsContainer.addView(view, target);
                    }
                    view.setVisibility(View.VISIBLE);
                    updateArrowStates();
                    cleanupDragOverlay();
                    settling = false;
                })
                .start();
    }

    private void cleanupDragOverlay() {
        cancelPendingDrag();
        autoScrollSpeedPx = 0;
        dragHandler.removeCallbacks(autoScrollTick);
        dragging = false;
        if (scroll != null) {
            scroll.requestDisallowInterceptTouchEvent(false);
            if (scroll.getParent() != null) scroll.getParent().requestDisallowInterceptTouchEvent(false);
        }
        if (dragView != null) dragView.setVisibility(View.VISIBLE);
        if (dragGhost != null && outer != null) outer.removeView(dragGhost);
        dragGhost = null;
        if (dragBitmap != null && !dragBitmap.isRecycled()) dragBitmap.recycle();
        dragBitmap = null;
        dragView = null;
        dragToken = null;
    }

    private static int slotSpan(View v) {
        int h = v.getHeight();
        ViewGroup.LayoutParams raw = v.getLayoutParams();
        if (raw instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) raw;
            return h + mlp.topMargin + mlp.bottomMargin;
        }
        return h;
    }

    private void registerTokenCard(String token, View card) {
        tokenCards.put(token, card);
    }

    private String createCustomFieldCard(String key, String value, boolean prot) {
        final CustomFieldDraft d = new CustomFieldDraft(key, prot);
        final String token = CUSTOM_PREFIX + d.id;

        final LinearLayout card = UiKit.card(this, theme, false);
        LinearLayout header = UiKit.hbox(this);
        header.setMinimumHeight(dp(34));
        header.setPadding(dp(2), dp(2), dp(2), dp(4));

        LinearLayout titleWrap = UiKit.vbox(this);
        d.tvKey = UiKit.mono(this, d.key.toUpperCase(Locale.getDefault()), 10.5f, theme.accent, true);
        d.tvBadges = UiKit.mono(this, "", 9.5f, theme.secondary, false);
        titleWrap.addView(d.tvKey);
        titleWrap.addView(d.tvBadges);
        header.addView(titleWrap, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        attachHeaderLongPressDrag(token, card, titleWrap);

        View btnActions = UiKit.iconButton(this, VectorIconView.ICON_TAG_MORE, theme.accent, 34,
                v -> showCustomFieldDialog(d, token, false));
        header.addView(btnActions);

        // Bounded multiline box with internal scroll + ▲/▼ scroll indicator!
        d.valBox = UiKit.multilineField(this, theme, getString(R.string.hint_field_value), 2, 5, prot);
        d.etVal = d.valBox.editText();
        d.etVal.setText(value == null ? "" : value);
        d.valBox.refreshIndicator();

        card.addView(header, UiKit.matchWrap(0, dp(6)));
        card.addView(d.valBox);
        card.setLayoutParams(UiKit.matchWrap(0, dp(10)));
        d.card = card;

        refreshCustomCardVisuals(d);
        customDrafts.put(token, d);
        tokenCards.put(token, card);
        return token;
    }

    private void refreshCustomCardVisuals(CustomFieldDraft d) {
        if (d.card == null) return;
        d.tvKey.setText(d.key.toUpperCase(Locale.getDefault()));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(d.pendingDelete ? VaultTheme.withAlpha(theme.danger, theme.isDark ? 26 : 16) : theme.surface);
        bg.setCornerRadius(dp(14));
        bg.setStroke(Math.max(1, dp(d.pendingDelete ? 1.5f : 1f)),
                d.pendingDelete ? theme.danger : theme.border);
        d.card.setBackground(bg);

        if (d.pendingDelete) {
            d.tvBadges.setText(getString(R.string.label_field_delete_pending_save));
            d.tvBadges.setTextColor(theme.danger);
            d.tvBadges.setVisibility(View.VISIBLE);
            d.valBox.setAlpha(0.55f);
            d.valBox.setEnabled(false);
        } else if (d.prot) {
            d.tvBadges.setText("● " + getString(R.string.label_protected));
            d.tvBadges.setTextColor(theme.secondary);
            d.tvBadges.setVisibility(View.VISIBLE);
            d.valBox.setAlpha(1f);
            d.valBox.setEnabled(true);
        } else {
            d.tvBadges.setVisibility(View.GONE);
            d.valBox.setAlpha(1f);
            d.valBox.setEnabled(true);
        }
        d.valBox.refreshIndicator();
    }

    private void showAddCustomFieldDialog() {
        final CustomFieldDraft temp = new CustomFieldDraft("", false);
        showCustomFieldDialog(temp, null, true);
    }

    private void showCustomFieldDialog(final CustomFieldDraft target, final String existingToken, final boolean isNew) {
        if (!UiKit.isAlive(this)) return;
        ScrollView dlgScroll = new ScrollView(this);
        LinearLayout body = UiKit.vbox(this);
        int p = dp(20);
        body.setPadding(p, dp(10), p, dp(8));

        body.addView(UiKit.mono(this, getString(R.string.hint_field_name).toUpperCase(Locale.getDefault()),
                10f, theme.accent, true));
        final EditText ek = UiKit.input(this, theme, getString(R.string.hint_field_name), false);
        ek.setText(target.key);
        body.addView(ek, UiKit.matchWrap(dp(4), dp(12)));

        body.addView(UiKit.mono(this, getString(R.string.hint_field_value).toUpperCase(Locale.getDefault()),
                10f, theme.accent, true));
        final UiKit.MultilineBox evBox = UiKit.multilineField(this, theme, getString(R.string.hint_field_value), 3, 6, target.prot);
        final EditText ev = evBox.editText();
        if (!isNew && target.etVal != null) ev.setText(target.etVal.getText().toString());
        evBox.refreshIndicator();
        body.addView(evBox, UiKit.matchWrap(dp(4), dp(14)));

        final boolean[] trashArmed = { !isNew && target.pendingDelete };
        final LinearLayout protCard = UiKit.card(this, theme, false);
        LinearLayout protRow = UiKit.hbox(this);
        LinearLayout protTxt = UiKit.vbox(this);
        protTxt.addView(UiKit.text(this, getString(R.string.label_protected), 14f, theme.text, true));
        final TextView protSub = UiKit.text(this, getString(R.string.label_field_protect_locked), 11.5f, theme.danger, false);
        protTxt.addView(protSub);
        protRow.addView(protTxt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final Switch swProt = new Switch(this);
        UiKit.styleSwitch(swProt, theme);
        swProt.setChecked(target.prot);
        protRow.addView(swProt);
        protCard.addView(protRow);
        body.addView(protCard, UiKit.matchWrap(0, dp(10)));

        final LinearLayout trashCard = UiKit.card(this, theme, true);
        final TextView trashTitle = UiKit.text(this, "", 13.5f, theme.danger, true);
        final TextView trashWarn = UiKit.text(this, getString(R.string.label_field_delete_armed), 11.5f, theme.textDim, false);
        final VectorIconView trashIcon = new VectorIconView(this, VectorIconView.ICON_TRASH, theme.danger);
        final Runnable refreshTrashUi = () -> {
            if (trashArmed[0]) {
                GradientDrawable dBg = new GradientDrawable();
                dBg.setColor(VaultTheme.withAlpha(theme.danger, theme.isDark ? 42 : 26));
                dBg.setCornerRadius(dp(14));
                dBg.setStroke(Math.max(1, dp(1.5f)), theme.danger);
                trashCard.setBackground(dBg);
                trashTitle.setText(R.string.label_field_delete_disarm);
                trashWarn.setVisibility(View.VISIBLE);
                swProt.setEnabled(false);
                protCard.setAlpha(0.45f);
                protSub.setVisibility(View.VISIBLE);
                ek.setEnabled(false);
                evBox.setEnabled(false);
                evBox.setAlpha(0.5f);
            } else {
                trashCard.setBackground(theme.cardBg(this, 14));
                trashTitle.setText(R.string.label_field_delete_arm);
                trashWarn.setVisibility(View.GONE);
                swProt.setEnabled(true);
                protCard.setAlpha(1f);
                protSub.setVisibility(View.GONE);
                ek.setEnabled(true);
                evBox.setEnabled(true);
                evBox.setAlpha(1f);
            }
        };

        if (!isNew) {
            LinearLayout tr = UiKit.hbox(this);
            LinearLayout.LayoutParams tip = new LinearLayout.LayoutParams(dp(22), dp(22));
            tip.rightMargin = dp(12);
            tr.addView(trashIcon, tip);
            LinearLayout tTxt = UiKit.vbox(this);
            tTxt.addView(trashTitle);
            tTxt.addView(trashWarn, UiKit.matchWrap(dp(3), 0));
            tr.addView(tTxt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            trashCard.addView(tr);
            trashCard.setOnClickListener(v -> {
                trashArmed[0] = !trashArmed[0];
                refreshTrashUi.run();
            });
            body.addView(trashCard, UiKit.matchWrap(0, dp(8)));

            LinearLayout moveRow = UiKit.hbox(this);
            Button bUp = UiKit.secondaryBtn(this, theme, "↑ " + getString(R.string.label_move_up));
            Button bDown = UiKit.secondaryBtn(this, theme, "↓ " + getString(R.string.label_move_down));
            bUp.setOnClickListener(v -> moveTokenAnimated(existingToken, -1));
            bDown.setOnClickListener(v -> moveTokenAnimated(existingToken, 1));
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            mlp.rightMargin = dp(8);
            moveRow.addView(bUp, mlp);
            moveRow.addView(bDown, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            body.addView(moveRow, UiKit.matchWrap(dp(4), 0));
        }
        refreshTrashUi.run();

        dlgScroll.addView(body);
        UiKit.safeShow(this, UiKit.dialog(this, theme)
                .setTitle(isNew ? R.string.btn_add_field : R.string.label_field_actions)
                .setView(dlgScroll)
                .setPositiveButton(R.string.btn_ok, (d, w) -> {
                    if (isNew) {
                        String newKey = ek.getText().toString().trim();
                        if (newKey.isEmpty()) {
                            Toast.makeText(this, R.string.label_field_name_required, Toast.LENGTH_SHORT).show();
                            return;
                        }
                        String tok = createCustomFieldCard(newKey, ev.getText().toString(), swProt.isChecked());
                        orderedTokens.add(tok);
                        renderOrderedFields(false);
                    } else {
                        if (trashArmed[0]) {
                            target.pendingDelete = true;
                        } else {
                            String newKey = ek.getText().toString().trim();
                            if (!newKey.isEmpty()) target.key = newKey;
                            target.pendingDelete = false;
                            target.prot = swProt.isChecked();
                            if (target.etVal != null) target.etVal.setText(ev.getText().toString());
                        }
                        refreshCustomCardVisuals(target);
                    }
                })
                .setNegativeButton(R.string.btn_cancel, null));
    }

    private int dp(float v) { return UiKit.dp(this, v); }

    /**
     * Smooth fluid swap animation for ↑/↓ buttons (eliminates visual teleportation!).
     */
    private void moveTokenAnimated(String token, int delta) {
        if (dragging || settling) return;
        int idx = orderedTokens.indexOf(token);
        if (idx < 0) return;
        int next = idx + delta;
        if (next < 0 || next >= orderedTokens.size()) return;

        final View moving = tokenCards.get(token);
        final View displaced = tokenCards.get(orderedTokens.get(next));
        if (moving == null || displaced == null) return;

        final int oldMovingTop = moving.getTop();
        final int oldDisplacedTop = displaced.getTop();

        orderedTokens.set(idx, orderedTokens.get(next));
        orderedTokens.set(next, token);
        renderOrderedFields(false);

        fieldsContainer.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                fieldsContainer.getViewTreeObserver().removeOnPreDrawListener(this);
                int dyMoving = oldMovingTop - moving.getTop();
                int dyDisplaced = oldDisplacedTop - displaced.getTop();
                moving.animate().cancel();
                displaced.animate().cancel();
                moving.setTranslationY(dyMoving);
                displaced.setTranslationY(dyDisplaced);
                moving.setElevation(dp(6));
                moving.animate()
                        .translationY(0f)
                        .setDuration(210L)
                        .setInterpolator(easeOut)
                        .withEndAction(() -> moving.setElevation(0f))
                        .start();
                displaced.animate()
                        .translationY(0f)
                        .setDuration(210L)
                        .setInterpolator(easeOut)
                        .start();
                return true;
            }
        });
    }

    private void renderOrderedFields(boolean preserveTranslations) {
        if (fieldsContainer == null) return;
        fieldsContainer.removeAllViews();
        for (int i = 0; i < orderedTokens.size(); i++) {
            String tok = orderedTokens.get(i);
            View card = tokenCards.get(tok);
            if (card == null) continue;
            if (card.getParent() instanceof ViewGroup) ((ViewGroup) card.getParent()).removeView(card);
            if (!preserveTranslations) card.setTranslationY(0f);
            fieldsContainer.addView(card);
        }
        updateArrowStates();
    }

    private void updateArrowStates() {
        for (int i = 0; i < orderedTokens.size(); i++) {
            View[] arrows = tokenArrows.get(orderedTokens.get(i));
            if (arrows != null && arrows.length == 2) {
                boolean canUp = i > 0;
                boolean canDown = i < orderedTokens.size() - 1;
                arrows[0].setEnabled(canUp);
                arrows[0].setAlpha(canUp ? 1f : 0.25f);
                arrows[1].setEnabled(canDown);
                arrows[1].setAlpha(canDown ? 1f : 0.25f);
            }
        }
    }

    private Button expiryChip(int labelRes, final int calField, final int amount) {
        Button b = UiKit.secondaryBtn(this, theme, getString(labelRes));
        b.setTextSize(12.5f);
        b.setMinimumHeight(dp(40));
        b.setPadding(dp(8), dp(6), dp(8), dp(6));
        b.setOnClickListener(v -> {
            expiryMs = UiKit.expiryFromNow(calField, amount);
            cbExpires.setChecked(true);
            btnExpiry.setText(formatExpiry());
        });
        return b;
    }

    private LinearLayout.LayoutParams chipLp(boolean rightMargin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (rightMargin) lp.rightMargin = dp(8);
        return lp;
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
            attContainer.addView(row, UiKit.matchWrap(0, dp(8)));
        }
    }

    private String customRowsSignature() {
        StringBuilder sb = new StringBuilder();
        for (String tok : orderedTokens) {
            if (!tok.startsWith(CUSTOM_PREFIX)) continue;
            CustomFieldDraft d = customDrafts.get(tok);
            if (d == null) continue;
            sb.append(d.key).append('\0')
              .append(d.etVal != null ? d.etVal.getText() : "").append('\0')
              .append(d.prot ? '1' : '0').append('\0')
              .append(d.pendingDelete ? 'D' : 'K').append('\1');
        }
        return sb.toString();
    }

    private String orderSignature() {
        StringBuilder sb = new StringBuilder();
        for (String tok : orderedTokens) {
            if (tok.startsWith(CUSTOM_PREFIX)) {
                CustomFieldDraft d = customDrafts.get(tok);
                if (d != null && !d.pendingDelete && !d.key.trim().isEmpty()) {
                    sb.append(d.key.trim()).append('\n');
                }
            } else {
                sb.append(tok).append('\n');
            }
        }
        return sb.toString();
    }

    private boolean hasUnsavedChanges() {
        if (attachmentsDirty || totpTouched || (!pendingIcons.isEmpty() && customIconUuid.startsWith(DRAFT_ICON_PREFIX))) {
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
                || !customRowsSignature().equals(initCustomSignature)
                || !orderSignature().equals(initOrderSignature);
    }

    private String otpSummary() {
        if (configuredTotp == null) return getString(R.string.otp_not_configured);
        return configuredTotp.type.name() + " • " + configuredTotp.tokenType.name()
                + " • " + configuredTotp.digits + "d • " + configuredTotp.hashAlgo.uriName;
    }

    private String formatExpiry() {
        if (!UiKit.isSaneExpiry(expiryMs)) return getString(R.string.btn_pick_date);
        return DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(new Date(expiryMs));
    }

    private void pickExpiryDateTime() {
        final Calendar cal = UiKit.safeExpiryCalendar(expiryMs);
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
        if (UiKit.isSaneExpiry(expiryMs)) db.setTimeEpochMs(entry, "ExpiryTime", expiryMs);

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

        for (int i = entry.children.size() - 1; i >= 0; i--) {
            XmlNode c = entry.children.get(i);
            if (!"String".equals(c.name)) continue;
            String k = c.childText("Key", "");
            if ("Title".equals(k) || "UserName".equals(k) || "Password".equals(k)
                    || "URL".equals(k) || "Notes".equals(k) || Totp.isOtpFieldKey(k)) continue;
            entry.children.remove(i);
        }

        List<String> finalOrder = new ArrayList<String>();
        for (String tok : orderedTokens) {
            if (tok.startsWith(CUSTOM_PREFIX)) {
                CustomFieldDraft d = customDrafts.get(tok);
                if (d == null || d.pendingDelete) continue;
                String k = d.key.trim();
                if (k.isEmpty()) continue;
                String val = d.etVal != null ? d.etVal.getText().toString() : "";
                KdbxDatabase.setEntryString(entry, k, val, d.prot);
                finalOrder.add(k);
            } else {
                finalOrder.add(tok);
            }
        }
        boolean isDefaultOrder = finalOrder.size() == STD_FIELDS.length;
        if (isDefaultOrder) {
            for (int i = 0; i < STD_FIELDS.length; i++) {
                if (!STD_FIELDS[i].equals(finalOrder.get(i))) { isDefaultOrder = false; break; }
            }
        }
        if (isDefaultOrder) KdbxDatabase.setEntryFieldOrder(entry, null);
        else KdbxDatabase.setEntryFieldOrder(entry, finalOrder);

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
                    if (bytes.length > 512 * 1024) throw new IllegalArgumentException(getString(R.string.label_icon_too_large));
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
        if (dragging || settling) {
            finishDrag();
            return;
        }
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
