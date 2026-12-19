/*
 * Copyright 2026 Lytso.
 * Copyright 2019-2026 Jeremy Jamet / Kunzisoft (SortDialogFragment parity).
 * GPL-3.0-or-later — Part of LytsoVault.
 */
package com.lytso.vault.ui;

import android.app.Activity;
import android.content.DialogInterface;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;

import com.lytso.vault.R;
import com.lytso.vault.core.AppPrefs;
import com.lytso.vault.kdbx.KdbxDatabase;

public final class SortDialog {
    public interface Callback {
        void onSortChanged(KdbxDatabase.SortOptions opts);
    }

    private SortDialog() {}

    public static void show(final Activity activity, VaultTheme theme,
                            final KdbxDatabase.SortOptions current, final Callback cb) {
        if (!UiKit.isAlive(activity) || !UiKit.allowDialog()) return;
        ScrollView scroll = new ScrollView(activity);
        LinearLayout body = UiKit.vbox(activity);
        int p = UiKit.dp(activity, 20);
        body.setPadding(p, UiKit.dp(activity, 12), p, p);

        final RadioGroup rg = new RadioGroup(activity);
        final KdbxDatabase.SortMode[] modes = KdbxDatabase.SortMode.values();
        int[] labels = {
            R.string.sort_db_order,
            R.string.sort_title,
            R.string.sort_username,
            R.string.sort_creation,
            R.string.sort_modified,
            R.string.sort_access,
            R.string.sort_expiry
        };
        for (int i = 0; i < modes.length; i++) {
            RadioButton rb = new RadioButton(activity);
            rb.setId(100 + i);
            rb.setText(labels[i]);
            rb.setTextColor(theme.text);
            rb.setMinHeight(UiKit.dp(activity, 44));
            rg.addView(rb);
            if (modes[i] == current.mode) rg.check(100 + i);
        }
        body.addView(rg, UiKit.matchWrap(0, UiKit.dp(activity, 10)));

        final CheckBox cbAsc = new CheckBox(activity);
        cbAsc.setText(R.string.sort_ascending);
        cbAsc.setTextColor(theme.text);
        cbAsc.setMinHeight(UiKit.dp(activity, 44));
        cbAsc.setChecked(current.ascending);
        body.addView(cbAsc);

        final CheckBox cbGroups = new CheckBox(activity);
        cbGroups.setText(R.string.sort_groups_before);
        cbGroups.setTextColor(theme.text);
        cbGroups.setMinHeight(UiKit.dp(activity, 44));
        cbGroups.setChecked(current.groupsBefore);
        body.addView(cbGroups);

        final CheckBox cbRb = new CheckBox(activity);
        cbRb.setText(R.string.sort_recycle_bottom);
        cbRb.setTextColor(theme.text);
        cbRb.setMinHeight(UiKit.dp(activity, 44));
        cbRb.setChecked(current.recycleBinBottom);
        body.addView(cbRb);

        scroll.addView(body);
        UiKit.safeShow(activity, UiKit.dialog(activity, theme)
                .setTitle(R.string.title_sort)
                .setView(scroll)
                .setPositiveButton(R.string.btn_save, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        KdbxDatabase.SortOptions next = new KdbxDatabase.SortOptions();
                        int id = rg.getCheckedRadioButtonId() - 100;
                        next.mode = (id >= 0 && id < modes.length) ? modes[id] : KdbxDatabase.SortMode.TITLE;
                        next.ascending = cbAsc.isChecked();
                        next.groupsBefore = cbGroups.isChecked();
                        next.recycleBinBottom = cbRb.isChecked();
                        AppPrefs.setSortOptions(activity, next);
                        cb.onSortChanged(next);
                    }
                })
                .setNegativeButton(R.string.btn_cancel, null));
    }
}
