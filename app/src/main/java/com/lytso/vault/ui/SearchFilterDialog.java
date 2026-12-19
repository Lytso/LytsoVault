/*
 * Copyright 2026 Lytso.
 * Copyright 2019-2026 Jeremy Jamet / Kunzisoft (SearchParameters parity).
 * GPL-3.0-or-later — Part of LytsoVault.
 */
package com.lytso.vault.ui;

import android.app.Activity;
import android.content.DialogInterface;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import com.lytso.vault.R;
import com.lytso.vault.core.AppPrefs;
import com.lytso.vault.kdbx.KdbxDatabase;

public final class SearchFilterDialog {
    public interface Callback {
        void onFiltersApplied(KdbxDatabase.SearchParameters params);
    }

    private SearchFilterDialog() {}

    public static void show(final Activity activity, VaultTheme theme,
                            final KdbxDatabase.SearchParameters current, final Callback cb) {
        if (!UiKit.isAlive(activity) || !UiKit.allowDialog()) return;
        ScrollView scroll = new ScrollView(activity);
        LinearLayout body = UiKit.vbox(activity);
        int p = UiKit.dp(activity, 20);
        body.setPadding(p, UiKit.dp(activity, 12), p, p);

        final CheckBox cbCase = box(activity, theme, R.string.srch_case, current.caseSensitive);
        final CheckBox cbRegex = box(activity, theme, R.string.srch_regex, current.isRegex);
        final CheckBox cbTitles = box(activity, theme, R.string.label_title, current.searchInTitles);
        final CheckBox cbUsers = box(activity, theme, R.string.label_username, current.searchInUsernames);
        final CheckBox cbPass = box(activity, theme, R.string.label_password, current.searchInPasswords);
        final CheckBox cbUrls = box(activity, theme, R.string.label_url, current.searchInUrls);
        final CheckBox cbNotes = box(activity, theme, R.string.label_notes, current.searchInNotes);
        final CheckBox cbTags = box(activity, theme, R.string.label_tags, current.searchInTags);
        final CheckBox cbOtp = box(activity, theme, R.string.label_totp, current.searchInOtp);
        final CheckBox cbOther = box(activity, theme, R.string.label_custom_fields, current.searchInOther);
        final CheckBox cbUuid = box(activity, theme, R.string.srch_uuids, current.searchInUuids);
        final CheckBox cbExp = box(activity, theme, R.string.srch_expired, current.searchInExpired);
        final CheckBox cbCur = box(activity, theme, R.string.srch_current_group, current.searchInCurrentGroup);
        final CheckBox cbSearchable = box(activity, theme, R.string.srch_searchable, current.searchInSearchableGroup);
        final CheckBox cbRecycle = box(activity, theme, R.string.srch_recycle_bin, current.searchInRecycleBin);
        final CheckBox cbTemplates = box(activity, theme, R.string.srch_templates, current.searchInTemplates);

        CheckBox[] all = {
            cbCase, cbRegex, cbTitles, cbUsers, cbPass, cbUrls, cbNotes, cbTags,
            cbOtp, cbOther, cbUuid, cbExp, cbCur, cbSearchable, cbRecycle, cbTemplates
        };
        for (CheckBox c : all) body.addView(c);
        scroll.addView(body);

        UiKit.safeShow(activity, UiKit.dialog(activity, theme)
                .setTitle(R.string.title_search_filters)
                .setView(scroll)
                .setPositiveButton(R.string.btn_save, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        KdbxDatabase.SearchParameters p2 = current.copy();
                        p2.caseSensitive = cbCase.isChecked();
                        p2.isRegex = cbRegex.isChecked();
                        p2.searchInTitles = cbTitles.isChecked();
                        p2.searchInUsernames = cbUsers.isChecked();
                        p2.searchInPasswords = cbPass.isChecked();
                        p2.searchInUrls = cbUrls.isChecked();
                        p2.searchInNotes = cbNotes.isChecked();
                        p2.searchInTags = cbTags.isChecked();
                        p2.searchInOtp = cbOtp.isChecked();
                        p2.searchInOther = cbOther.isChecked();
                        p2.searchInUuids = cbUuid.isChecked();
                        p2.searchInExpired = cbExp.isChecked();
                        p2.searchInCurrentGroup = cbCur.isChecked();
                        p2.searchInSearchableGroup = cbSearchable.isChecked();
                        p2.searchInRecycleBin = cbRecycle.isChecked();
                        p2.searchInTemplates = cbTemplates.isChecked();
                        AppPrefs.setSearchDefaults(activity, p2);
                        cb.onFiltersApplied(p2);
                    }
                })
                .setNegativeButton(R.string.btn_cancel, null));
    }

    private static CheckBox box(Activity a, VaultTheme t, int resId, boolean checked) {
        CheckBox c = new CheckBox(a);
        c.setText(resId);
        c.setTextColor(t.text);
        c.setMinHeight(UiKit.dp(a, 44));
        c.setChecked(checked);
        return c;
    }
}
