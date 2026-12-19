/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * RAM-only holder sharing the selected entry with MagikeyboardService, wiped on lock/timeout.
 */
package com.lytso.vault.core;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.lytso.vault.crypto.Totp;
import com.lytso.vault.kdbx.KdbxDatabase;
import com.lytso.vault.kdbx.XmlNode;

import java.util.ArrayList;
import java.util.List;

public final class KeyboardEntryHolder {
    public static final class FieldItem {
        public final String label;
        public final String value;
        public final boolean secret;
        public FieldItem(String label, String value, boolean secret) {
            this.label = label;
            this.value = value;
            this.secret = secret;
        }
    }

    public static volatile String activeTitle = "";
    public static volatile List<FieldItem> activeFields = new ArrayList<FieldItem>();
    private static final Handler HANDLER = new Handler(Looper.getMainLooper());
    private static Runnable pendingClear;

    private KeyboardEntryHolder() {}

    public static synchronized void setFromEntry(Context ctx, XmlNode entry) {
        if (entry == null) return;
        activeTitle = KdbxDatabase.getEntryString(entry, "Title");
        List<FieldItem> items = new ArrayList<FieldItem>();
        String user = KdbxDatabase.getEntryString(entry, "UserName");
        if (!user.isEmpty()) items.add(new FieldItem("USER", user, false));
        String pass = KdbxDatabase.getEntryString(entry, "Password");
        if (!pass.isEmpty()) items.add(new FieldItem("PASS", pass, true));
        Totp totp = Totp.parseFromEntry(entry);
        if (totp != null) {
            String code = totp.safeGenerate(System.currentTimeMillis() / 1000L);
            if (!code.isEmpty()) items.add(new FieldItem("OTP", code, true));
        }
        String url = KdbxDatabase.getEntryString(entry, "URL");
        if (!url.isEmpty()) items.add(new FieldItem("URL", url, false));
        for (XmlNode s : entry.childrenNamed("String")) {
            String k = s.childText("Key", "");
            if ("Title".equals(k) || "UserName".equals(k) || "Password".equals(k)
                    || "URL".equals(k) || "Notes".equals(k) || Totp.isOtpFieldKey(k)) continue;
            XmlNode v = s.child("Value");
            if (v != null && v.text != null && !v.text.isEmpty()) {
                items.add(new FieldItem(k.toUpperCase(), v.text, v.isProtected()));
            }
        }
        activeFields = items;

        if (pendingClear != null) HANDLER.removeCallbacks(pendingClear);
        if (AppPrefs.isKbClearOnClose(ctx)) {
            int sec = Math.max(5, AppPrefs.getKbEntryTimeoutSec(ctx));
            pendingClear = new Runnable() {
                @Override public void run() { clear(); }
            };
            HANDLER.postDelayed(pendingClear, sec * 1000L);
        }
        ClipboardGuard.postEntryNotification(ctx, activeTitle, user, pass,
                totp != null ? totp.safeGenerate(System.currentTimeMillis() / 1000L) : "");
    }

    public static synchronized void clear() {
        activeTitle = "";
        activeFields = new ArrayList<FieldItem>();
        if (pendingClear != null) {
            HANDLER.removeCallbacks(pendingClear);
            pendingClear = null;
        }
    }
}
