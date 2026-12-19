/*
 * Copyright 2026 Lytso.
 * Copyright 2019-2026 Jeremy Jamet / Kunzisoft (IconPickerActivity parity).
 * GPL-3.0-or-later — Part of LytsoVault.
 * 3-tab vector icon picker: 69 standard icons + 16 category icons (Games/Movies/Series/Music/Cards...) + Custom Icons.
 */
package com.lytso.vault.ui;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.lytso.vault.R;
import com.lytso.vault.kdbx.KdbxDatabase;

import java.util.List;

public final class IconPickerDialog {
    public interface Callback {
        void onIconSelected(int standardId, String customUuid);
        void onCategoryIconSelected(byte[] pngBytes, String label);
        void onRequestImportCustomIcon();
    }

    private IconPickerDialog() {}

    public static void show(final Activity activity, final VaultTheme theme,
                            final KdbxDatabase db, int currentStandard, final String currentCustom,
                            final Callback cb) {
        if (!UiKit.isAlive(activity) || db == null || !UiKit.allowDialog()) return;
        LinearLayout root = UiKit.vbox(activity);
        int pad = UiKit.dp(activity, 14);
        root.setPadding(pad, UiKit.dp(activity, 4), pad, pad);

        LinearLayout tabs = UiKit.hbox(activity);
        final Button bStd = UiKit.primaryBtn(activity, theme, activity.getString(R.string.tab_std_icons));
        final Button bCat = UiKit.secondaryBtn(activity, theme, activity.getString(R.string.tab_cat_icons));
        final Button bCus = UiKit.secondaryBtn(activity, theme, activity.getString(R.string.tab_custom_icons));
        bStd.setTextSize(11.5f); bCat.setTextSize(11.5f); bCus.setTextSize(11.5f);
        bStd.setPadding(UiKit.dp(activity, 6), UiKit.dp(activity, 8), UiKit.dp(activity, 6), UiKit.dp(activity, 8));
        bCat.setPadding(UiKit.dp(activity, 6), UiKit.dp(activity, 8), UiKit.dp(activity, 6), UiKit.dp(activity, 8));
        bCus.setPadding(UiKit.dp(activity, 6), UiKit.dp(activity, 8), UiKit.dp(activity, 6), UiKit.dp(activity, 8));
        LinearLayout.LayoutParams t1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        t1.rightMargin = UiKit.dp(activity, 6);
        LinearLayout.LayoutParams t2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        t2.rightMargin = UiKit.dp(activity, 6);
        tabs.addView(bStd, t1);
        tabs.addView(bCat, t2);
        tabs.addView(bCus, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(tabs, UiKit.matchWrap(0, UiKit.dp(activity, 12)));

        final ScrollView scroll = new ScrollView(activity);
        final LinearLayout content = UiKit.vbox(activity);
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(activity, 340)));

        final ThemedDialog dlg = UiKit.dialog(activity, theme)
                .setTitle(R.string.title_icon_picker)
                .setView(root)
                .setNegativeButton(R.string.btn_cancel, null)
                .create();

        final Runnable resetTabs = () -> {
            bStd.setBackground(theme.secondaryBtnBg(activity, 10)); bStd.setTextColor(theme.text);
            bCat.setBackground(theme.secondaryBtnBg(activity, 10)); bCat.setTextColor(theme.text);
            bCus.setBackground(theme.secondaryBtnBg(activity, 10)); bCus.setTextColor(theme.text);
        };

        final Runnable showStd = () -> {
            resetTabs.run();
            bStd.setBackground(theme.primaryBtnBg(activity, 10)); bStd.setTextColor(theme.onAccent);
            content.removeAllViews();
            GridLayout grid = new GridLayout(activity);
            grid.setColumnCount(5);
            int size = UiKit.dp(activity, 42);
            int m = UiKit.dp(activity, 6);
            boolean hasCustom = currentCustom != null && !currentCustom.isEmpty();
            for (int i = 0; i < KeePassIcons.COUNT; i++) {
                final int id = i;
                android.widget.FrameLayout cell = new android.widget.FrameLayout(activity);
                cell.setBackground(theme.iconCellBg(activity, !hasCustom && id == currentStandard, 10));
                int cp = UiKit.dp(activity, 5);
                KeePassIcons.IconView iv = new KeePassIcons.IconView(activity);
                iv.bindStandard(id, theme.accent);
                cell.addView(iv, new android.widget.FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));
                cell.setPadding(cp, cp, cp, cp);
                GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
                lp.width = size; lp.height = size;
                lp.setMargins(m, m, m, m);
                cell.setOnClickListener(v -> {
                    dlg.dismiss();
                    cb.onIconSelected(id, "");
                });
                cell.setOnLongClickListener(v -> {
                    Toast.makeText(activity, KeePassIcons.nameOf(activity, id), Toast.LENGTH_SHORT).show();
                    return true;
                });
                grid.addView(cell, lp);
            }
            content.addView(grid);
        };

        final Runnable showCat = () -> {
            resetTabs.run();
            bCat.setBackground(theme.primaryBtnBg(activity, 10)); bCat.setTextColor(theme.onAccent);
            content.removeAllViews();
            GridLayout grid = new GridLayout(activity);
            grid.setColumnCount(4);
            int m = UiKit.dp(activity, 6);
            for (int i = 0; i < KeePassIcons.CATEGORY_COUNT; i++) {
                final int ci = i;
                LinearLayout cell = UiKit.vbox(activity);
                cell.setGravity(Gravity.CENTER_HORIZONTAL);
                cell.setBackground(theme.iconCellBg(activity, false, 10));
                cell.setPadding(UiKit.dp(activity, 4), UiKit.dp(activity, 8), UiKit.dp(activity, 4), UiKit.dp(activity, 8));
                KeePassIcons.IconView iv = new KeePassIcons.IconView(activity);
                iv.bindCategory(ci);
                cell.addView(iv, new LinearLayout.LayoutParams(UiKit.dp(activity, 36), UiKit.dp(activity, 36)));
                TextView lbl = UiKit.text(activity, KeePassIcons.categoryNameOf(activity, ci), 10f, theme.textDim, false);
                lbl.setGravity(Gravity.CENTER);
                lbl.setMaxLines(1);
                cell.addView(lbl, UiKit.matchWrap(UiKit.dp(activity, 3), 0));
                cell.setOnClickListener(v -> {
                    dlg.dismiss();
                    byte[] png = KeePassIcons.renderCategoryPng(ci, 96);
                    cb.onCategoryIconSelected(png, KeePassIcons.categoryNameOf(activity, ci));
                });
                GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
                lp.width = 0;
                lp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
                lp.setMargins(m, m, m, m);
                grid.addView(cell, lp);
            }
            content.addView(grid);
        };

        final Runnable[] showCusHolder = new Runnable[1];
        showCusHolder[0] = () -> {
            resetTabs.run();
            bCus.setBackground(theme.primaryBtnBg(activity, 10)); bCus.setTextColor(theme.onAccent);
            content.removeAllViews();

            Button add = UiKit.secondaryBtn(activity, theme, "+ " + activity.getString(R.string.btn_import_icon));
            add.setOnClickListener(v -> {
                dlg.dismiss();
                cb.onRequestImportCustomIcon();
            });
            content.addView(add, UiKit.matchWrap(0, UiKit.dp(activity, 10)));

            List<KdbxDatabase.CustomIcon> icons = db.getCustomIcons();
            if (icons.isEmpty()) {
                TextView empty = UiKit.text(activity, activity.getString(R.string.label_no_custom_icons),
                        13, theme.textDim, false);
                empty.setGravity(Gravity.CENTER);
                content.addView(empty, UiKit.matchWrap(UiKit.dp(activity, 18), 0));
                return;
            }
            GridLayout grid = new GridLayout(activity);
            grid.setColumnCount(5);
            int size = UiKit.dp(activity, 42);
            int m = UiKit.dp(activity, 6);
            for (final KdbxDatabase.CustomIcon ci : icons) {
                android.widget.FrameLayout cell = new android.widget.FrameLayout(activity);
                cell.setBackground(theme.iconCellBg(activity, ci.uuid.equals(currentCustom), 10));
                int cp = UiKit.dp(activity, 4);
                cell.setPadding(cp, cp, cp, cp);
                KeePassIcons.IconView iv = new KeePassIcons.IconView(activity);
                iv.bind(db, 0, ci.uuid, theme.accent);
                cell.addView(iv, new android.widget.FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));
                GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
                lp.width = size; lp.height = size;
                lp.setMargins(m, m, m, m);
                cell.setOnClickListener(v -> {
                    dlg.dismiss();
                    cb.onIconSelected(currentStandard, ci.uuid);
                });
                cell.setOnLongClickListener(v -> {
                    UiKit.safeShow(activity, UiKit.dialog(activity, theme)
                            .setMessage(R.string.label_delete_custom_icon_confirm)
                            .setPositiveButton(R.string.btn_delete, (d, w) -> {
                                db.deleteCustomIcon(ci.uuid);
                                KeePassIcons.clearCache();
                                showCusHolder[0].run();
                            })
                            .setNegativeButton(R.string.btn_cancel, null));
                    return true;
                });
                grid.addView(cell, lp);
            }
            content.addView(grid);
        };

        bStd.setOnClickListener(v -> showStd.run());
        bCat.setOnClickListener(v -> showCat.run());
        bCus.setOnClickListener(v -> showCusHolder[0].run());

        if (currentCustom != null && !currentCustom.isEmpty()) showCusHolder[0].run();
        else showStd.run();

        UiKit.safeShow(activity, dlg);
    }
}
