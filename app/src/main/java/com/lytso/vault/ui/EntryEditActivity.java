/*
 * Copyright 2026 Lytso.
 * Copyright 2019-2026 Jeremy Jamet / Kunzisoft (EntryEditFragment parity).
 * GPL-3.0-or-later — Part of LytsoVault.
 * Full entry editor: icon picker (69 std + custom), background color picker, SetOtpDialog,
 * expiration date/time, tags picker, custom fields preserving unknown keys, attachments, discard confirm.
 */
package com.lytso.vault.ui;

import android.app.Activity;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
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
import android.widget.DatePicker;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.TimePicker;
import android.widget.Toast;

import com.lytso.vault.R;
import com.lytso.vault.core.AppPrefs;
import com.lytso.vault.core.VaultSession;
import com.lytso.vault.crypto.PasswordGenerator;
import com.lytso.vault.crypto.Totp;
import com.lytso.vault.kdbx.KdbxDatabase;
import com.lytso.vault.kdbx.XmlNode;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;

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

    private static final class CustomFieldRow {
        final EditText key, val;
        final CheckBox prot;
        final View root;
        CustomFieldRow(EditText k, EditText v, CheckBox p, View r) {
            this.key = k; this.val = v; this.prot = p; this.root = r;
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
        }
        buildUi();
    }

    private void buildUi() {
        theme = VaultTheme.apply(this);
        final KdbxDatabase db = VaultSession.database;
        final XmlNode existing = entryUuid != null ? db.findEntryByUuid(entryUuid) : null;

        FrameLayout outer = new FrameLayout(this);
        LinearLayout root = UiKit.vbox(this);
        Button saveBtn = UiKit.primaryBtn(this, theme, getString(R.string.btn_save));
        saveBtn.setMinimumHeight(UiKit.dp(this, 36));
        saveBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { saveEntry(); }
        });
        root.addView(UiKit.topBar(this, theme,
                existing != null ? getString(R.string.btn_edit) : getString(R.string.btn_add_entry),
                true, saveBtn));
        root.addView(UiKit.divider(this, theme));

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = UiKit.vbox(this);
        body.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 10), UiKit.dp(this, 16), UiKit.dp(this, 30));

        // Icon + Color + Title row
        LinearLayout topRow = UiKit.hbox(this);
        iconPreview = new KeePassIcons.IconView(this);
        iconPreview.bind(db, iconId, customIconUuid, theme.accent);
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48));
        ip.rightMargin = UiKit.dp(this, 10);
        iconPreview.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                IconPickerDialog.show(EntryEditActivity.this, theme, db, iconId, customIconUuid,
                        new IconPickerDialog.Callback() {
                            @Override public void onIconSelected(int std, String cu) {
                                iconId = std;
                                customIconUuid = cu;
                                iconPreview.bind(db, iconId, customIconUuid, theme.accent);
                            }
                            @Override public void onRequestImportCustomIcon() {
                                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                                i.addCategory(Intent.CATEGORY_OPENABLE);
                                i.setType("image/*");
                                UiKit.launchForResultNow(EntryEditActivity.this, i, REQ_IMPORT_ICON, false);
                            }
                        });
            }
        });
        topRow.addView(iconPreview, ip);

        etTitle = UiKit.input(this, theme, getString(R.string.hint_title), false);
        topRow.addView(etTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        body.addView(topRow, UiKit.matchWrap(UiKit.dp(this, 4), UiKit.dp(this, 8)));

        btnColor = UiKit.secondaryBtn(this, theme,
                bgColorHex.isEmpty() ? getString(R.string.btn_pick_color) : getString(R.string.label_color) + ": " + bgColorHex);
        btnColor.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                ColorPickerDialog.show(EntryEditActivity.this, theme, getString(R.string.label_color), bgColorHex,
                        new ColorPickerDialog.Callback() {
                            @Override public void onColorPicked(String hex) {
                                bgColorHex = hex;
                                btnColor.setText(hex.isEmpty() ? getString(R.string.btn_pick_color)
                                        : getString(R.string.label_color) + ": " + hex);
                            }
                        });
            }
        });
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
        pwRow.addView(UiKit.iconButton(this, VectorIconView.ICON_EYE, theme.textDim, 40, new View.OnClickListener() {
            @Override public void onClick(View v) {
                passVisible = !passVisible;
                etPass.setInputType(passVisible
                        ? (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)
                        : (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD));
                etPass.setSelection(etPass.getText().length());
            }
        }));
        pwRow.addView(UiKit.iconButton(this, VectorIconView.ICON_DICE, theme.accent, 40, new View.OnClickListener() {
            @Override public void onClick(View v) {
                Intent i = new Intent(EntryEditActivity.this, GeneratorActivity.class);
                i.putExtra(GeneratorActivity.EXTRA_PICK_MODE, true);
                UiKit.safeStartForResult(EntryEditActivity.this, i, REQ_GEN, true);
            }
        }));
        body.addView(pwRow);

        entropyBar = new EntropyBarView(this, theme);
        LinearLayout.LayoutParams ebp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 6));
        ebp.topMargin = UiKit.dp(this, 8);
        body.addView(entropyBar, ebp);
        entropyTv = UiKit.mono(this, "", 10.5f, theme.textDim, false);
        body.addView(entropyTv, UiKit.matchWrap(UiKit.dp(this, 3), UiKit.dp(this, 4)));
        etPass.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { updateEntropy(); }
            @Override public void afterTextChanged(Editable s) {}
        });

        // Guided OTP setup button!
        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.label_totp)));
        tvOtpSummary = UiKit.mono(this, otpSummary(), 11.5f, theme.secondary, false);
        body.addView(tvOtpSummary, UiKit.matchWrap(0, UiKit.dp(this, 6)));
        Button btnOtp = UiKit.secondaryBtn(this, theme, getString(R.string.title_set_otp));
        btnOtp.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                SetOtpDialog.show(EntryEditActivity.this, theme, configuredTotp,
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
                        });
            }
        });
        body.addView(btnOtp);

        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.label_url)));
        body.addView(etUrl);
        body.addView(UiKit.sectionLabel(this, theme, "Override URL"));
        body.addView(etOverrideUrl);

        // Tags with picker
        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.label_tags)));
        LinearLayout tagRow = UiKit.hbox(this);
        tagRow.addView(etTags, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tagRow.addView(UiKit.iconButton(this, VectorIconView.ICON_PLUS, theme.accent, 40, new View.OnClickListener() {
            @Override public void onClick(View v) { pickExistingTag(db); }
        }));
        body.addView(tagRow);

        // Expiration
        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.label_expires)));
        cbExpires = new CheckBox(this);
        cbExpires.setText(R.string.label_expires);
        cbExpires.setTextColor(theme.text);
        cbExpires.setMinHeight(UiKit.dp(this, 44));
        cbExpires.setChecked(expires);
        body.addView(cbExpires);
        btnExpiry = UiKit.secondaryBtn(this, theme, formatExpiry());
        btnExpiry.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { pickExpiryDateTime(); }
        });
        body.addView(btnExpiry, UiKit.matchWrap(UiKit.dp(this, 4), UiKit.dp(this, 6)));

        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.label_notes)));
        body.addView(etNotes);

        // Custom fields
        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.label_custom_fields)));
        customContainer = UiKit.vbox(this);
        body.addView(customContainer);
        Button addField = UiKit.secondaryBtn(this, theme, "+ " + getString(R.string.btn_add_field));
        addField.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { addCustomRow("", "", false); }
        });
        body.addView(addField, UiKit.matchWrap(UiKit.dp(this, 8), 0));

        // Attachments (existing entry only or after save)
        if (existing != null) {
            body.addView(UiKit.sectionLabel(this, theme, getString(R.string.label_attachments)));
            attContainer = UiKit.vbox(this);
            body.addView(attContainer);
            refreshAttachments(db, existing);
            Button addAtt = UiKit.secondaryBtn(this, theme, "+ " + getString(R.string.btn_add_attachment));
            addAtt.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType("*/*");
                    UiKit.safeStartForResult(EntryEditActivity.this, i, REQ_ADD_ATT, false);
                }
            });
            body.addView(addAtt, UiKit.matchWrap(UiKit.dp(this, 8), 0));
        }

        // Prefill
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

    private void refreshAttachments(final KdbxDatabase db, final XmlNode entry) {
        if (attContainer == null) return;
        attContainer.removeAllViews();
        for (final KdbxDatabase.AttachmentRef att : db.getEntryAttachments(entry)) {
            String sz = att.sizeBytes >= 1024 ? (att.sizeBytes / 1024) + " KB" : att.sizeBytes + " B";
            LinearLayout row = UiKit.card(this, theme, false);
            LinearLayout inner = UiKit.hbox(this);
            inner.addView(UiKit.mono(this, att.key + "  (" + sz + ")", 12, theme.text, false),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            inner.addView(UiKit.iconButton(this, VectorIconView.ICON_TRASH, theme.danger, 30, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    db.removeAttachment(entry, att.key);
                    refreshAttachments(db, entry);
                }
            }));
            row.addView(inner);
            attContainer.addView(row, UiKit.matchWrap(0, UiKit.dp(this, 6)));
        }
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
        new DatePickerDialog(this, theme.dialogTheme(), new DatePickerDialog.OnDateSetListener() {
            @Override public void onDateSet(DatePicker view, int y, int m, int d) {
                cal.set(y, m, d);
                new TimePickerDialog(EntryEditActivity.this, theme.dialogTheme(), new TimePickerDialog.OnTimeSetListener() {
                    @Override public void onTimeSet(TimePicker tp, int h, int min) {
                        cal.set(Calendar.HOUR_OF_DAY, h);
                        cal.set(Calendar.MINUTE, min);
                        cal.set(Calendar.SECOND, 0);
                        expiryMs = cal.getTimeInMillis();
                        cbExpires.setChecked(true);
                        btnExpiry.setText(formatExpiry());
                    }
                }, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), true).show();
            }
        }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show();
    }

    private void pickExistingTag(KdbxDatabase db) {
        final List<String> tags = db.getAllTags();
        if (tags.isEmpty()) {
            Toast.makeText(this, R.string.label_no_tags, Toast.LENGTH_SHORT).show();
            return;
        }
        UiKit.dialog(this, theme).setTitle(R.string.menu_tags)
                .setItems(tags.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        String cur = etTags.getText().toString().trim();
                        String pick = tags.get(w);
                        if (cur.isEmpty()) etTags.setText(pick);
                        else if (!cur.contains(pick)) etTags.setText(cur + ", " + pick);
                    }
                }).show();
    }

    private void addCustomRow(String k, String v, boolean prot) {
        final LinearLayout card = UiKit.card(this, theme, false);
        final EditText ek = UiKit.input(this, theme, getString(R.string.hint_field_name), false);
        ek.setText(k);
        final EditText ev = UiKit.input(this, theme, getString(R.string.hint_field_value), prot);
        ev.setText(v);
        LinearLayout bottom = UiKit.hbox(this);
        final CheckBox cb = new CheckBox(this);
        cb.setText(R.string.label_protected);
        cb.setTextColor(theme.textDim);
        cb.setChecked(prot);
        bottom.addView(cb, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final CustomFieldRow row = new CustomFieldRow(ek, ev, cb, card);
        bottom.addView(UiKit.iconButton(this, VectorIconView.ICON_TRASH, theme.danger, 32, new View.OnClickListener() {
            @Override public void onClick(View view) {
                customRows.remove(row);
                customContainer.removeView(card);
            }
        }));
        card.addView(ek, UiKit.matchWrap(0, UiKit.dp(this, 6)));
        card.addView(ev, UiKit.matchWrap(0, UiKit.dp(this, 4)));
        card.addView(bottom);
        customRows.add(row);
        customContainer.addView(card, UiKit.matchWrap(0, UiKit.dp(this, 8)));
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

        entry.setChildText("IconID", String.valueOf(iconId));
        if (!customIconUuid.isEmpty()) entry.setChildText("CustomIconUUID", customIconUuid);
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
        db.setTimeNow(entry, "LastModificationTime");
        db.dirty = true;

        if (AppPrefs.isAutoSave(this)) {
            overlay.show(getString(R.string.label_saving), VaultSession.vaultLabel);
            new Thread(new Runnable() {
                @Override public void run() {
                    try {
                        VaultSession.saveActive(EntryEditActivity.this);
                        runOnUiThread(new Runnable() {
                            @Override public void run() {
                                if (!UiKit.isAlive(EntryEditActivity.this)) return;
                                overlay.hide();
                                Toast.makeText(EntryEditActivity.this, R.string.label_saved, Toast.LENGTH_SHORT).show();
                                finish();
                                UiKit.slideBack(EntryEditActivity.this);
                            }
                        });
                    } catch (final Exception e) {
                        runOnUiThread(new Runnable() {
                            @Override public void run() {
                                if (!UiKit.isAlive(EntryEditActivity.this)) return;
                                overlay.hide();
                                Toast.makeText(EntryEditActivity.this,
                                        getString(R.string.label_save_failed, e.getMessage()), Toast.LENGTH_LONG).show();
                            }
                        });
                    }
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
                    byte[] bytes = VaultSession.readUri(this, uri);
                    if (bytes.length > 512 * 1024) throw new IllegalArgumentException("Icon > 512 KB");
                    final String cid = VaultSession.database.addCustomIcon(bytes, uri.getLastPathSegment());
                    KeePassIcons.clearCache();
                    runOnUiThread(() -> {
                        if (!UiKit.isAlive(this)) return;
                        overlay.hide();
                        customIconUuid = cid;
                        if (VaultSession.database != null) iconPreview.bind(VaultSession.database, iconId, customIconUuid, theme.accent);
                    });
                } catch (final Exception e) {
                    runOnUiThread(() -> {
                        if (!UiKit.isAlive(this)) return;
                        overlay.hide();
                        Toast.makeText(this, String.valueOf(e.getMessage()), Toast.LENGTH_SHORT).show();
                    });
                }
            }).start();
        } else if (reqCode == REQ_ADD_ATT && data.getData() != null && entryUuid != null) {
            final Uri uri = data.getData();
            overlay.show(getString(R.string.label_saving), "");
            new Thread(() -> {
                try {
                    byte[] bytes = VaultSession.readUri(this, uri);
                    String name = uri.getLastPathSegment();
                    if (name == null || name.isEmpty()) name = "attachment.bin";
                    int sl = name.lastIndexOf('/');
                    if (sl >= 0) name = name.substring(sl + 1);
                    final String finalName = name;
                    final KdbxDatabase db = VaultSession.database;
                    final XmlNode entry = db != null ? db.findEntryByUuid(entryUuid) : null;
                    if (entry != null) db.addAttachment(entry, finalName, bytes, true);
                    runOnUiThread(() -> {
                        if (!UiKit.isAlive(this)) return;
                        overlay.hide();
                        if (entry != null) refreshAttachments(db, entry);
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

    @Override
    public void onBackPressed() {
        UiKit.dialog(this, theme)
                .setMessage(R.string.label_discard_confirm)
                .setPositiveButton(R.string.btn_discard, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        finish();
                        UiKit.slideBack(EntryEditActivity.this);
                    }
                })
                .setNegativeButton(R.string.btn_cancel, null).show();
    }
}
