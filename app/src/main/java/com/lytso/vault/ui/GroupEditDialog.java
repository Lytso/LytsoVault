/*
 * Copyright 2026 Lytso.
 * Copyright 2019-2026 Jeremy Jamet / Kunzisoft (GroupEditDialogFragment parity).
 * GPL-3.0-or-later — Part of LytsoVault.
 * Full group editor: name, notes, icon (69 std + 16 category vectors + custom), tags,
 * expiration, searchable, auto-type — 100% theme-native selectors & draft-safe staging.
 */
package com.lytso.vault.ui;

import android.app.Activity;
import android.content.DialogInterface;
import android.graphics.BitmapFactory;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import com.lytso.vault.R;
import com.lytso.vault.kdbx.KdbxDatabase;
import com.lytso.vault.kdbx.XmlNode;

import java.text.DateFormat;
import java.util.Calendar;
import java.util.Date;

public final class GroupEditDialog {
    public interface Callback {
        void onSaved(XmlNode group);
        void onRequestImportCustomIcon();
    }

    private GroupEditDialog() {}

    public static void show(final Activity activity, final VaultTheme theme,
                            final KdbxDatabase db, final XmlNode parentGroup,
                            final XmlNode existingGroup, final Callback cb) {
        if (!UiKit.isAlive(activity) || db == null || !UiKit.allowDialog()) return;
        ScrollView scroll = new ScrollView(activity);
        LinearLayout body = UiKit.vbox(activity);
        int p = UiKit.dp(activity, 20);
        body.setPadding(p, UiKit.dp(activity, 12), p, p);

        final int[] iconId = { existingGroup != null ? KdbxDatabase.getNodeIconId(existingGroup, 48) : 48 };
        final String[] customIcon = { existingGroup != null ? existingGroup.childText("CustomIconUUID", "") : "" };
        final byte[][] stagedCategoryPng = { null };
        final String[] stagedCategoryName = { "" };

        LinearLayout topRow = UiKit.hbox(activity);
        final KeePassIcons.IconView iv = new KeePassIcons.IconView(activity);
        iv.bind(db, iconId[0], customIcon[0], theme.accent);
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(UiKit.dp(activity, 48), UiKit.dp(activity, 48));
        ip.rightMargin = UiKit.dp(activity, 10);
        iv.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                IconPickerDialog.show(activity, theme, db, iconId[0], customIcon[0], new IconPickerDialog.Callback() {
                    @Override public void onIconSelected(int standardId, String cu) {
                        iconId[0] = standardId;
                        customIcon[0] = cu;
                        stagedCategoryPng[0] = null;
                        iv.bind(db, iconId[0], customIcon[0], theme.accent);
                    }
                    @Override public void onCategoryIconSelected(byte[] pngBytes, String label) {
                        stagedCategoryPng[0] = pngBytes;
                        stagedCategoryName[0] = label;
                        customIcon[0] = "";
                        iv.bindBitmap(BitmapFactory.decodeByteArray(pngBytes, 0, pngBytes.length), theme.accent);
                    }
                    @Override public void onRequestImportCustomIcon() {
                        cb.onRequestImportCustomIcon();
                    }
                });
            }
        });
        topRow.addView(iv, ip);

        final EditText etName = UiKit.input(activity, theme, activity.getString(R.string.hint_group_name), false);
        if (existingGroup != null) etName.setText(existingGroup.childText("Name", ""));
        topRow.addView(etName, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        body.addView(topRow, UiKit.matchWrap(0, UiKit.dp(activity, 10)));

        body.addView(UiKit.mono(activity, activity.getString(R.string.label_notes), 10.5f, theme.textDim, true));
        final UiKit.MultilineBox notesBox = UiKit.multilineField(activity, theme,
                activity.getString(R.string.hint_notes), 3, 5, false);
        final EditText etNotes = notesBox.editText();
        if (existingGroup != null) etNotes.setText(existingGroup.childText("Notes", ""));
        body.addView(notesBox, UiKit.matchWrap(UiKit.dp(activity, 4), UiKit.dp(activity, 10)));

        body.addView(UiKit.mono(activity, activity.getString(R.string.label_tags), 10.5f, theme.textDim, true));
        final EditText etTags = UiKit.input(activity, theme, activity.getString(R.string.hint_tags), false);
        if (existingGroup != null) etTags.setText(existingGroup.childText("Tags", ""));
        body.addView(etTags, UiKit.matchWrap(UiKit.dp(activity, 4), UiKit.dp(activity, 8)));

        final long[] expiryMs = { existingGroup != null ? db.getTimeEpochMs(existingGroup, "ExpiryTime") : 0L };
        boolean expiresInit = existingGroup != null && "True".equalsIgnoreCase(
                existingGroup.getOrCreateChild("Times").childText("Expires", "False"));
        final CheckBox cbExpires = UiKit.checkBox(activity, theme, R.string.label_expires, expiresInit);
        body.addView(cbExpires);

        final Button btnExpDate = UiKit.secondaryBtn(activity, theme,
                UiKit.isSaneExpiry(expiryMs[0]) ? DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(new Date(expiryMs[0]))
                        : activity.getString(R.string.btn_pick_date));
        btnExpDate.setOnClickListener(v -> {
            final Calendar cal = UiKit.safeExpiryCalendar(expiryMs[0]);
            UiKit.showDatePicker(activity, theme, cal, (view, y, m, d) -> {
                cal.set(y, m, d);
                UiKit.showTimePicker(activity, theme, cal, (tp, h, min) -> {
                    cal.set(Calendar.HOUR_OF_DAY, h);
                    cal.set(Calendar.MINUTE, min);
                    cal.set(Calendar.SECOND, 0);
                    expiryMs[0] = cal.getTimeInMillis();
                    cbExpires.setChecked(true);
                    btnExpDate.setText(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(new Date(expiryMs[0])));
                });
            });
        });
        body.addView(btnExpDate, UiKit.matchWrap(UiKit.dp(activity, 4), UiKit.dp(activity, 10)));

        String[] inheritOpts = {
            activity.getString(R.string.label_inherit),
            activity.getString(R.string.label_yes),
            activity.getString(R.string.label_no)
        };
        body.addView(UiKit.mono(activity, activity.getString(R.string.label_searchable), 10.5f, theme.textDim, true));
        final UiKit.SelectorField spSearch = UiKit.selectorField(activity, theme,
                activity.getString(R.string.label_searchable), inheritOpts,
                inheritIndex(existingGroup != null ? existingGroup.childText("EnableSearching", "null") : "null"), null);
        body.addView(spSearch, UiKit.matchWrap(UiKit.dp(activity, 4), UiKit.dp(activity, 10)));

        body.addView(UiKit.mono(activity, activity.getString(R.string.label_autotype), 10.5f, theme.textDim, true));
        final UiKit.SelectorField spAuto = UiKit.selectorField(activity, theme,
                activity.getString(R.string.label_autotype), inheritOpts,
                inheritIndex(existingGroup != null ? existingGroup.childText("EnableAutoType", "null") : "null"), null);
        body.addView(spAuto, UiKit.matchWrap(UiKit.dp(activity, 4), UiKit.dp(activity, 10)));

        body.addView(UiKit.mono(activity, activity.getString(R.string.label_autotype_seq), 10.5f, theme.textDim, true));
        final EditText etSeq = UiKit.input(activity, theme, "{USERNAME}{TAB}{PASSWORD}{ENTER}", true);
        if (existingGroup != null) etSeq.setText(existingGroup.childText("DefaultAutoTypeSequence", ""));
        body.addView(etSeq, UiKit.matchWrap(UiKit.dp(activity, 4), 0));

        scroll.addView(body);
        UiKit.safeShow(activity, UiKit.dialog(activity, theme)
                .setTitle(existingGroup != null ? R.string.btn_edit_group : R.string.btn_add_group)
                .setView(scroll)
                .setPositiveButton(R.string.btn_save, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        String name = etName.getText().toString().trim();
                        if (name.isEmpty()) return;
                        String finalCustom = customIcon[0];
                        if (stagedCategoryPng[0] != null) {
                            finalCustom = db.addCustomIcon(stagedCategoryPng[0], stagedCategoryName[0]);
                            KeePassIcons.clearCache();
                        }
                        XmlNode g = existingGroup != null ? existingGroup : db.createGroup(parentGroup, name);
                        g.setChildText("Name", name);
                        g.setChildText("Notes", etNotes.getText().toString());
                        g.setChildText("Tags", etTags.getText().toString().trim());
                        g.setChildText("IconID", String.valueOf(iconId[0]));
                        if (!finalCustom.isEmpty()) g.setChildText("CustomIconUUID", finalCustom);
                        else g.removeChildrenNamed("CustomIconUUID");
                        g.setChildText("EnableSearching", inheritValue(spSearch.getSelectedIndex()));
                        g.setChildText("EnableAutoType", inheritValue(spAuto.getSelectedIndex()));
                        g.setChildText("DefaultAutoTypeSequence", etSeq.getText().toString());
                        XmlNode times = g.getOrCreateChild("Times");
                        times.setChildText("Expires", cbExpires.isChecked() ? "True" : "False");
                        if (expiryMs[0] > 0) db.setTimeEpochMs(g, "ExpiryTime", expiryMs[0]);
                        db.setTimeNow(g, "LastModificationTime");
                        db.dirty = true;
                        cb.onSaved(g);
                    }
                })
                .setNegativeButton(R.string.btn_cancel, null));
    }

    private static int inheritIndex(String v) {
        if ("True".equalsIgnoreCase(v)) return 1;
        if ("False".equalsIgnoreCase(v)) return 2;
        return 0;
    }

    private static String inheritValue(int idx) {
        return idx == 1 ? "True" : (idx == 2 ? "False" : "null");
    }
}
