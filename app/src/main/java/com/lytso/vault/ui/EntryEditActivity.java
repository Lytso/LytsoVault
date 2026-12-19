/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * Create / edit KDBX entry with live entropy meter, inline generator, TOTP, custom fields.
 */
package com.lytso.vault.ui;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.lytso.vault.R;
import com.lytso.vault.core.AppPrefs;
import com.lytso.vault.core.VaultSession;
import com.lytso.vault.crypto.PasswordGenerator;
import com.lytso.vault.kdbx.KdbxDatabase;
import com.lytso.vault.kdbx.XmlNode;

import java.util.ArrayList;
import java.util.List;

public final class EntryEditActivity extends Activity {
    public static final String EXTRA_ENTRY_UUID = "entry_uuid";
    public static final String EXTRA_GROUP_UUID = "group_uuid";
    private static final int REQ_GEN = 301;

    private static final class CustomFieldRow {
        final EditText key;
        final EditText val;
        final CheckBox prot;
        final View root;
        CustomFieldRow(EditText k, EditText v, CheckBox p, View r) {
            this.key = k; this.val = v; this.prot = p; this.root = r;
        }
    }

    private VaultTheme theme;
    private String entryUuid;
    private String groupUuid;
    private EditText etTitle, etUser, etPass, etUrl, etNotes, etTags, etTotp;
    private EntropyBarView entropyBar;
    private TextView entropyTv;
    private LinearLayout customContainer;
    private final List<CustomFieldRow> customRows = new ArrayList<CustomFieldRow>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!VaultSession.isUnlocked()) { finish(); return; }
        entryUuid = getIntent().getStringExtra(EXTRA_ENTRY_UUID);
        groupUuid = getIntent().getStringExtra(EXTRA_GROUP_UUID);
        buildUi();
    }

    private void buildUi() {
        theme = VaultTheme.apply(this);
        KdbxDatabase db = VaultSession.database;
        XmlNode existing = entryUuid != null ? db.findEntryByUuid(entryUuid) : null;

        LinearLayout root = UiKit.vbox(this);
        Button saveBtn = UiKit.primaryBtn(this, theme, getString(R.string.btn_save));
        saveBtn.setMinimumHeight(UiKit.dp(this, 36));
        saveBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { saveEntry(); }
        });
        root.addView(UiKit.topBar(this, theme,
                existing != null ? getString(R.string.btn_edit) : getString(R.string.btn_add_entry),
                true, saveBtn));
        root.addView(UiKit.divider(this, theme));

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = UiKit.vbox(this);
        body.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 10), UiKit.dp(this, 16), UiKit.dp(this, 28));

        etTitle = UiKit.input(this, theme, getString(R.string.hint_title), false);
        etUser = UiKit.input(this, theme, getString(R.string.hint_username), false);
        etPass = UiKit.input(this, theme, getString(R.string.label_password), true);
        etUrl = UiKit.input(this, theme, getString(R.string.hint_url), false);
        etTotp = UiKit.input(this, theme, getString(R.string.hint_totp), true);
        etTags = UiKit.input(this, theme, getString(R.string.hint_tags), false);
        etNotes = UiKit.input(this, theme, getString(R.string.hint_notes), false);
        etNotes.setSingleLine(false);
        etNotes.setMinLines(3);
        etNotes.setGravity(Gravity.TOP | Gravity.START);

        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.label_title)));
        body.addView(etTitle);
        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.label_username)));
        body.addView(etUser);
        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.label_password)));

        LinearLayout pwRow = UiKit.hbox(this);
        pwRow.addView(etPass, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        pwRow.addView(UiKit.iconButton(this, VectorIconView.ICON_DICE, theme.accent, 40, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(EntryEditActivity.this, GeneratorActivity.class);
                i.putExtra(GeneratorActivity.EXTRA_PICK_MODE, true);
                startActivityForResult(i, REQ_GEN);
                UiKit.slideForward(EntryEditActivity.this);
            }
        }));
        body.addView(pwRow);

        entropyBar = new EntropyBarView(this, theme);
        body.addView(entropyBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 6)) {{
            topMargin = UiKit.dp(EntryEditActivity.this, 8);
        }});
        entropyTv = UiKit.mono(this, "", 10.5f, theme.textDim, false);
        body.addView(entropyTv, UiKit.matchWrap(UiKit.dp(this, 3), UiKit.dp(this, 4)));
        etPass.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { updateEntropy(); }
            @Override public void afterTextChanged(Editable s) {}
        });

        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.label_totp)));
        body.addView(etTotp);
        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.label_url)));
        body.addView(etUrl);
        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.label_tags)));
        body.addView(etTags);
        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.label_notes)));
        body.addView(etNotes);

        body.addView(UiKit.sectionLabel(this, theme, getString(R.string.label_custom_fields)));
        customContainer = UiKit.vbox(this);
        body.addView(customContainer);
        Button addField = UiKit.secondaryBtn(this, theme, "+ " + getString(R.string.btn_add_field));
        addField.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { addCustomRow("", "", false); }
        });
        body.addView(addField, UiKit.matchWrap(UiKit.dp(this, 8), 0));

        if (existing != null) {
            etTitle.setText(KdbxDatabase.getEntryString(existing, "Title"));
            etUser.setText(KdbxDatabase.getEntryString(existing, "UserName"));
            etPass.setText(KdbxDatabase.getEntryString(existing, "Password"));
            etUrl.setText(KdbxDatabase.getEntryString(existing, "URL"));
            etNotes.setText(KdbxDatabase.getEntryString(existing, "Notes"));
            etTags.setText(existing.childText("Tags", ""));
            etTotp.setText(KdbxDatabase.getTotpValue(existing));
            for (XmlNode s : existing.childrenNamed("String")) {
                String k = s.childText("Key", "");
                if ("Title".equals(k) || "UserName".equals(k) || "Password".equals(k)
                        || "URL".equals(k) || "Notes".equals(k)
                        || "otp".equals(k) || "TimeOtp-Secret-Base32".equals(k) || "TOTP Seed".equals(k)) continue;
                XmlNode vNode = s.child("Value");
                addCustomRow(k, vNode != null ? vNode.text : "", vNode != null && vNode.isProtected());
            }
        }
        updateEntropy();

        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        UiKit.attachRoot(this, root, theme);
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
            @Override
            public void onClick(View view) {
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
            KdbxDatabase.setEntryString(entry, "Title", etTitle.getText().toString(), false);
            KdbxDatabase.setEntryString(entry, "UserName", etUser.getText().toString(), false);
            KdbxDatabase.setEntryString(entry, "Password", etPass.getText().toString(), true);
            KdbxDatabase.setEntryString(entry, "URL", etUrl.getText().toString(), false);
            KdbxDatabase.setEntryString(entry, "Notes", etNotes.getText().toString(), false);
            entry.setChildText("Tags", etTags.getText().toString().trim());
            String totp = etTotp.getText().toString().trim();
            if (!totp.isEmpty()) KdbxDatabase.setEntryString(entry, "otp", totp, true);
            else KdbxDatabase.removeEntryString(entry, "otp");
            // Remove old custom fields (preserving standard + TOTP keys)
            for (int i = entry.children.size() - 1; i >= 0; i--) {
                XmlNode c = entry.children.get(i);
                if (!"String".equals(c.name)) continue;
                String k = c.childText("Key", "");
                if ("Title".equals(k) || "UserName".equals(k) || "Password".equals(k)
                        || "URL".equals(k) || "Notes".equals(k)
                        || "otp".equals(k) || "TimeOtp-Secret-Base32".equals(k) || "TOTP Seed".equals(k)) continue;
                entry.children.remove(i);
            }
            for (CustomFieldRow r : customRows) {
                String k = r.key.getText().toString().trim();
                if (!k.isEmpty()) KdbxDatabase.setEntryString(entry, k, r.val.getText().toString(), r.prot.isChecked());
            }
            db.setTimeNow(entry, "LastModificationTime");
            db.dirty = true;
        } else {
            XmlNode parent = db.findGroupByUuid(groupUuid);
            if (parent == null) parent = db.getRootGroup();
            XmlNode created = db.createEntry(
                    parent,
                    etTitle.getText().toString(),
                    etUser.getText().toString(),
                    etPass.getText().toString(),
                    etUrl.getText().toString(),
                    etNotes.getText().toString(),
                    etTags.getText().toString().trim(),
                    etTotp.getText().toString().trim()
            );
            for (CustomFieldRow r : customRows) {
                String k = r.key.getText().toString().trim();
                if (!k.isEmpty()) KdbxDatabase.setEntryString(created, k, r.val.getText().toString(), r.prot.isChecked());
            }
        }
        if (AppPrefs.isAutoSave(this)) {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        VaultSession.saveActive(EntryEditActivity.this);
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                Toast.makeText(EntryEditActivity.this, R.string.label_saved, Toast.LENGTH_SHORT).show();
                                finish();
                                UiKit.slideBack(EntryEditActivity.this);
                            }
                        });
                    } catch (final Exception e) {
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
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
        if (reqCode == REQ_GEN && resCode == RESULT_OK && data != null) {
            String pw = data.getStringExtra(GeneratorActivity.EXTRA_RESULT);
            if (pw != null) etPass.setText(pw);
        }
    }

    @Override
    public void onBackPressed() {
        finish();
        UiKit.slideBack(this);
    }
}
