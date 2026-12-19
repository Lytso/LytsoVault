/*
 * Copyright 2026 Lytso.
 * Copyright 2019-2026 Jeremy Jamet / Kunzisoft (IconPickerActivity parity).
 * GPL-3.0-or-later — Part of LytsoVault.
 * Tabbed icon picker: all 69 standard KeePass icons + Custom Icons (Meta/CustomIcons) import/delete.
 */
package com.lytso.vault.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.lytso.vault.R;
import com.lytso.vault.kdbx.KdbxDatabase;

import java.util.List;

public final class IconPickerDialog {
    public interface Callback {
        void onIconSelected(int standardId, String customUuid);
        void onRequestImportCustomIcon();
    }

    private IconPickerDialog() {}

    public static void show(final Activity activity, final VaultTheme theme,
                            final KdbxDatabase db, int currentStandard, final String currentCustom,
                            final Callback cb) {
        if (!UiKit.isAlive(activity) || db == null || !UiKit.allowDialog()) return;
        LinearLayout root = UiKit.vbox(activity);
        int pad = UiKit.dp(activity, 16);
        root.setPadding(pad, pad, pad, pad);

        LinearLayout tabs = UiKit.hbox(activity);
        final Button bStd = UiKit.primaryBtn(activity, theme, activity.getString(R.string.tab_std_icons));
        final Button bCus = UiKit.secondaryBtn(activity, theme, activity.getString(R.string.tab_custom_icons));
        tabs.addView(bStd, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        View spacer = new View(activity);
        tabs.addView(spacer, new LinearLayout.LayoutParams(UiKit.dp(activity, 8), 1));
        tabs.addView(bCus, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(tabs, UiKit.matchWrap(0, UiKit.dp(activity, 10)));

        final ScrollView scroll = new ScrollView(activity);
        final LinearLayout content = UiKit.vbox(activity);
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(activity, 360)));

        final AlertDialog dlg = UiKit.dialog(activity, theme)
                .setTitle(R.string.title_icon_picker)
                .setView(root)
                .setNegativeButton(R.string.btn_cancel, null)
                .create();

        final Runnable showStd = new Runnable() {
            @Override public void run() {
                bStd.setBackground(theme.primaryBtnBg(activity, 10));
                bStd.setTextColor(theme.onAccent);
                bCus.setBackground(theme.secondaryBtnBg(activity, 10));
                bCus.setTextColor(theme.text);
                content.removeAllViews();
                GridLayout grid = new GridLayout(activity);
                grid.setColumnCount(5);
                int size = UiKit.dp(activity, 44);
                int m = UiKit.dp(activity, 5);
                for (int i = 0; i < KeePassIcons.COUNT; i++) {
                    final int id = i;
                    KeePassIcons.IconView iv = new KeePassIcons.IconView(activity);
                    iv.bindStandard(id, theme.accent);
                    GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
                    lp.width = size;
                    lp.height = size;
                    lp.setMargins(m, m, m, m);
                    iv.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            dlg.dismiss();
                            cb.onIconSelected(id, "");
                        }
                    });
                    grid.addView(iv, lp);
                }
                content.addView(grid);
            }
        };

        final Runnable[] showCusHolder = new Runnable[1];
        showCusHolder[0] = new Runnable() {
            @Override public void run() {
                bCus.setBackground(theme.primaryBtnBg(activity, 10));
                bCus.setTextColor(theme.onAccent);
                bStd.setBackground(theme.secondaryBtnBg(activity, 10));
                bStd.setTextColor(theme.text);
                content.removeAllViews();

                Button add = UiKit.secondaryBtn(activity, theme, "+ " + activity.getString(R.string.btn_import_icon));
                add.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        dlg.dismiss();
                        cb.onRequestImportCustomIcon();
                    }
                });
                content.addView(add, UiKit.matchWrap(0, UiKit.dp(activity, 10)));

                List<KdbxDatabase.CustomIcon> icons = db.getCustomIcons();
                if (icons.isEmpty()) {
                    TextView empty = UiKit.text(activity, activity.getString(R.string.label_no_custom_icons),
                            13, theme.textDim, false);
                    empty.setGravity(Gravity.CENTER);
                    content.addView(empty, UiKit.matchWrap(UiKit.dp(activity, 16), 0));
                    return;
                }
                GridLayout grid = new GridLayout(activity);
                grid.setColumnCount(5);
                int size = UiKit.dp(activity, 46);
                int m = UiKit.dp(activity, 5);
                for (final KdbxDatabase.CustomIcon ci : icons) {
                    KeePassIcons.IconView iv = new KeePassIcons.IconView(activity);
                    iv.bind(db, 0, ci.uuid, theme.accent);
                    GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
                    lp.width = size;
                    lp.height = size;
                    lp.setMargins(m, m, m, m);
                    iv.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            dlg.dismiss();
                            cb.onIconSelected(currentStandard, ci.uuid);
                        }
                    });
                    iv.setOnLongClickListener(new View.OnLongClickListener() {
                        @Override public boolean onLongClick(View v) {
                            UiKit.safeShow(activity, UiKit.dialog(activity, theme)
                                    .setMessage(R.string.label_delete_custom_icon_confirm)
                                    .setPositiveButton(R.string.btn_delete, new DialogInterface.OnClickListener() {
                                        @Override public void onClick(DialogInterface d, int w) {
                                            db.deleteCustomIcon(ci.uuid);
                                            KeePassIcons.clearCache();
                                            showCusHolder[0].run();
                                        }
                                    })
                                    .setNegativeButton(R.string.btn_cancel, null));
                            return true;
                        }
                    });
                    grid.addView(iv, lp);
                }
                content.addView(grid);
            }
        };

        bStd.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showStd.run(); }
        });
        bCus.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showCusHolder[0].run(); }
        });

        if (currentCustom != null && !currentCustom.isEmpty()) showCusHolder[0].run();
        else showStd.run();

        UiKit.safeShow(activity, dlg);
    }
}
