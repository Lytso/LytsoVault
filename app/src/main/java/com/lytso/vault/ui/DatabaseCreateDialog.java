/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * Create new KDBX database dialog with full format, cipher, KDF & credential options.
 */
package com.lytso.vault.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.text.InputType;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Toast;

import com.lytso.vault.R;
import com.lytso.vault.core.AppPrefs;
import com.lytso.vault.kdbx.KdbxConstants;
import com.lytso.vault.kdbx.KdbxDatabase;

public final class DatabaseCreateDialog {
    public interface Callback {
        void onConfigured(String fileName, KdbxDatabase db, String password);
    }

    private DatabaseCreateDialog() {}

    public static void show(final Activity activity, final VaultTheme theme, final Callback cb) {
        if (!UiKit.isAlive(activity) || !UiKit.allowDialog()) return;
        ScrollView scroll = new ScrollView(activity);
        LinearLayout body = UiKit.vbox(activity);
        int p = UiKit.dp(activity, 20);
        body.setPadding(p, UiKit.dp(activity, 12), p, p);

        body.addView(UiKit.mono(activity, activity.getString(R.string.label_db_name), 10, theme.textDim, true));
        final EditText etName = UiKit.input(activity, theme, "MyVault", false);
        etName.setText("LytsoVault");
        body.addView(etName, UiKit.matchWrap(UiKit.dp(activity, 2), UiKit.dp(activity, 8)));

        body.addView(UiKit.mono(activity, activity.getString(R.string.label_password), 10, theme.textDim, true));
        final EditText etPw = UiKit.input(activity, theme, activity.getString(R.string.hint_password), true);
        etPw.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        body.addView(etPw, UiKit.matchWrap(UiKit.dp(activity, 2), UiKit.dp(activity, 6)));

        final EditText etPw2 = UiKit.input(activity, theme, activity.getString(R.string.hint_confirm_password), true);
        etPw2.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        body.addView(etPw2, UiKit.matchWrap(0, UiKit.dp(activity, 8)));

        body.addView(UiKit.mono(activity, activity.getString(R.string.label_kdbx_format), 10, theme.textDim, true));
        final Spinner spFmt = spinner(activity, new String[]{"KDBX 4.1 (Recommended)", "KDBX 3.1 (Legacy)"});
        body.addView(spFmt, UiKit.matchWrap(UiKit.dp(activity, 2), UiKit.dp(activity, 8)));

        body.addView(UiKit.mono(activity, activity.getString(R.string.label_cipher), 10, theme.textDim, true));
        final Spinner spCipher = spinner(activity, new String[]{"AES-256-CBC", "ChaCha20", "Twofish-256"});
        body.addView(spCipher, UiKit.matchWrap(UiKit.dp(activity, 2), UiKit.dp(activity, 8)));

        body.addView(UiKit.mono(activity, activity.getString(R.string.label_kdf), 10, theme.textDim, true));
        final Spinner spKdf = spinner(activity, new String[]{"Argon2id (Recommended)", "Argon2d", "AES-KDF"});
        body.addView(spKdf, UiKit.matchWrap(UiKit.dp(activity, 2), UiKit.dp(activity, 8)));

        final LinearLayout argonWrap = UiKit.vbox(activity);
        argonWrap.addView(UiKit.mono(activity, activity.getString(R.string.label_kdf_memory_mb), 10, theme.textDim, true));
        final EditText etMem = UiKit.input(activity, theme, "32", true);
        etMem.setInputType(InputType.TYPE_CLASS_NUMBER);
        etMem.setText("32");
        argonWrap.addView(etMem, UiKit.matchWrap(UiKit.dp(activity, 2), UiKit.dp(activity, 6)));

        argonWrap.addView(UiKit.mono(activity, activity.getString(R.string.label_kdf_parallelism), 10, theme.textDim, true));
        final EditText etPar = UiKit.input(activity, theme, "2", true);
        etPar.setInputType(InputType.TYPE_CLASS_NUMBER);
        etPar.setText("2");
        argonWrap.addView(etPar, UiKit.matchWrap(UiKit.dp(activity, 2), UiKit.dp(activity, 6)));
        body.addView(argonWrap);

        body.addView(UiKit.mono(activity, activity.getString(R.string.label_kdf_rounds), 10, theme.textDim, true));
        final EditText etRounds = UiKit.input(activity, theme, "3", true);
        etRounds.setInputType(InputType.TYPE_CLASS_NUMBER);
        etRounds.setText("3");
        body.addView(etRounds);

        AdapterView.OnItemSelectedListener listener = new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                boolean kdbx4 = spFmt.getSelectedItemPosition() == 0;
                if (!kdbx4) spKdf.setSelection(2);
                boolean isAes = spKdf.getSelectedItemPosition() == 2;
                argonWrap.setVisibility(isAes ? View.GONE : View.VISIBLE);
                if (isAes && "3".equals(etRounds.getText().toString())) etRounds.setText("60000");
                if (!isAes && "60000".equals(etRounds.getText().toString())) etRounds.setText("3");
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        };
        spFmt.setOnItemSelectedListener(listener);
        spKdf.setOnItemSelectedListener(listener);

        scroll.addView(body);
        final AlertDialog dlg = UiKit.dialog(activity, theme)
                .setTitle(R.string.btn_new_vault)
                .setView(scroll)
                .setPositiveButton(R.string.btn_create, null)
                .setNegativeButton(R.string.btn_cancel, null)
                .create();
        if (!UiKit.safeShow(activity, dlg)) return;
        android.widget.Button pos = dlg.getButton(AlertDialog.BUTTON_POSITIVE);
        if (pos != null) pos.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String name = etName.getText().toString().trim();
                if (name.isEmpty()) name = "LytsoVault";
                String pw = etPw.getText().toString();
                String pw2 = etPw2.getText().toString();
                if (!pw.equals(pw2)) {
                    Toast.makeText(activity, R.string.label_pw_mismatch, Toast.LENGTH_SHORT).show();
                    return;
                }
                if (pw.isEmpty() && !AppPrefs.isAllowNoPassword(activity)) {
                    Toast.makeText(activity, R.string.label_pw_empty_blocked, Toast.LENGTH_SHORT).show();
                    return;
                }
                boolean kdbx4 = spFmt.getSelectedItemPosition() == 0;
                int cp = spCipher.getSelectedItemPosition();
                byte[] cipher = cp == 1 ? KdbxConstants.CIPHER_CHACHA20
                        : (cp == 2 ? KdbxConstants.CIPHER_TWOFISH : KdbxConstants.CIPHER_AES);
                int kp = spKdf.getSelectedItemPosition();
                KdbxDatabase.KdfType kdf = !kdbx4 || kp == 2 ? KdbxDatabase.KdfType.AES_KDF
                        : (kp == 1 ? KdbxDatabase.KdfType.ARGON2D : KdbxDatabase.KdfType.ARGON2ID);
                long rounds = parseLong(etRounds.getText().toString(), kdf == KdbxDatabase.KdfType.AES_KDF ? 60000L : 3L);
                long memMb = Math.max(1L, Math.min(512L, parseLong(etMem.getText().toString(), 32L)));
                int par = (int) Math.max(1L, Math.min(16L, parseLong(etPar.getText().toString(), 2L)));
                KdbxDatabase db = KdbxDatabase.createNewAdvanced(name, kdbx4, cipher, kdf, rounds, memMb * 1024L * 1024L, par);
                String fname = name.toLowerCase().endsWith(".kdbx") ? name : name + ".kdbx";
                dlg.dismiss();
                cb.onConfigured(fname, db, pw);
            }
        });
    }

    private static Spinner spinner(Activity a, String[] items) {
        Spinner s = new Spinner(a);
        s.setMinimumHeight(UiKit.dp(a, 44));
        ArrayAdapter<String> ad = new ArrayAdapter<String>(a, android.R.layout.simple_spinner_item, items);
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        s.setAdapter(ad);
        return s;
    }

    private static long parseLong(String s, long def) {
        try { return Long.parseLong(s.trim()); } catch (Throwable e) { return def; }
    }
}
