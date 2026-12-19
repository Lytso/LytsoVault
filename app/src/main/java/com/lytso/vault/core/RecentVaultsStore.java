/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * Stores recent vaults with custom labels, remembered keyfile URI, hardware-key flag, and broken detection.
 */
package com.lytso.vault.core;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

public final class RecentVaultsStore {
    public static final class Entry {
        public final String uri;
        public final String label;
        public final String keyfileUri;
        public final boolean useHardwareKey;
        public final long lastOpened;

        public Entry(String uri, String label, String keyfileUri, boolean useHardwareKey, long lastOpened) {
            this.uri = uri;
            this.label = label;
            this.keyfileUri = keyfileUri == null ? "" : keyfileUri;
            this.useHardwareKey = useHardwareKey;
            this.lastOpened = lastOpened;
        }
    }

    private static final String PREFS = "lytsovault_recents";
    private static final String KEY = "list";
    private static final int MAX = 16;

    private RecentVaultsStore() {}

    public static void add(Context ctx, String uri, String label) {
        add(ctx, uri, label, "", false);
    }

    public static void add(Context ctx, String uri, String label, String keyfileUri, boolean hwKey) {
        if (!AppPrefs.rememberDbLocations(ctx)) return;
        List<Entry> list = list(ctx);
        for (int i = list.size() - 1; i >= 0; i--) {
            if (uri.equals(list.get(i).uri)) list.remove(i);
        }
        String kf = AppPrefs.rememberKeyfileLocations(ctx) ? (keyfileUri == null ? "" : keyfileUri) : "";
        boolean hw = AppPrefs.rememberHardwareKey(ctx) && hwKey;
        list.add(0, new Entry(uri, label, kf, hw, System.currentTimeMillis()));
        while (list.size() > MAX) list.remove(list.size() - 1);
        save(ctx, list);
    }

    public static void rename(Context ctx, String uri, String newLabel) {
        List<Entry> list = list(ctx);
        for (int i = 0; i < list.size(); i++) {
            Entry e = list.get(i);
            if (e.uri.equals(uri)) {
                list.set(i, new Entry(e.uri, newLabel, e.keyfileUri, e.useHardwareKey, e.lastOpened));
                break;
            }
        }
        save(ctx, list);
    }

    public static void remove(Context ctx, String uri) {
        List<Entry> list = list(ctx);
        for (int i = list.size() - 1; i >= 0; i--) {
            if (uri.equals(list.get(i).uri)) list.remove(i);
        }
        save(ctx, list);
    }

    public static Entry find(Context ctx, String uri) {
        for (Entry e : list(ctx)) {
            if (e.uri.equals(uri)) return e;
        }
        return null;
    }

    public static boolean isAccessible(Context ctx, String uriStr) {
        try {
            Uri u = Uri.parse(uriStr);
            if ("file".equals(u.getScheme()) && u.getPath() != null) {
                return new File(u.getPath()).exists();
            }
            InputStream in = ctx.getContentResolver().openInputStream(u);
            if (in != null) {
                in.close();
                return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    public static List<Entry> list(Context ctx) {
        List<Entry> out = new ArrayList<Entry>();
        try {
            SharedPreferences p = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            JSONArray arr = new JSONArray(p.getString(KEY, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                out.add(new Entry(
                        o.getString("uri"),
                        o.optString("label", "vault.kdbx"),
                        o.optString("kf", ""),
                        o.optBoolean("hw", false),
                        o.optLong("ts", 0L)));
            }
        } catch (Exception ignored) {}
        return out;
    }

    private static void save(Context ctx, List<Entry> list) {
        try {
            JSONArray arr = new JSONArray();
            for (Entry e : list) {
                JSONObject o = new JSONObject();
                o.put("uri", e.uri);
                o.put("label", e.label);
                o.put("kf", e.keyfileUri);
                o.put("hw", e.useHardwareKey);
                o.put("ts", e.lastOpened);
                arr.put(o);
            }
            ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putString(KEY, arr.toString()).apply();
        } catch (Exception ignored) {}
    }
}
