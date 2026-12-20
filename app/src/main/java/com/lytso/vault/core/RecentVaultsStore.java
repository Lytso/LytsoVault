/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * Stores recent vaults with custom labels, remembered keyfile URI, hardware-key flag, and broken detection.
 */
package com.lytso.vault.core;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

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
    private static final Pattern RAW_ID_PATTERN = Pattern.compile(
            "^(?:(?:msf|document|image|video|audio):\\d+|\\d+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern STORAGE_PREFIX_PATTERN = Pattern.compile(
            "^(?:raw:|primary:|home:|[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}:)", Pattern.CASE_INSENSITIVE);

    private RecentVaultsStore() {}

    /**
     * Returns true when a stored label looks like an unresolved SAF document identifier
     * (e.g. {@code msf:204263}, {@code primary:Alarms/db.kdbx}, {@code raw:/...}, {@code content://...}).
     */
    public static boolean isRawDocumentLabel(String label) {
        if (label == null) return true;
        String s = label.trim();
        if (s.isEmpty()) return true;
        String lower = s.toLowerCase(Locale.US);
        if (lower.startsWith("content://") || lower.startsWith("raw:")) return true;
        if (RAW_ID_PATTERN.matcher(s).matches()) return true;
        if (STORAGE_PREFIX_PATTERN.matcher(s).find()) return true;
        return false;
    }

    /**
     * Extracts a human-friendly filename from a raw URI segment (pure Java, JVM-testable).
     */
    public static String cleanRawSegment(String seg, String fallback) {
        String fb = fallback == null ? "" : fallback;
        if (seg == null) return fb;
        String s = seg.trim();
        if (s.isEmpty()) return fb;
        if (s.toLowerCase(Locale.US).startsWith("raw:")) s = s.substring(4).trim();
        int sl = s.lastIndexOf('/');
        if (sl >= 0 && sl < s.length() - 1) s = s.substring(sl + 1).trim();
        if (RAW_ID_PATTERN.matcher(s).matches()) return fb;
        if (STORAGE_PREFIX_PATTERN.matcher(s).find()) {
            s = STORAGE_PREFIX_PATTERN.matcher(s).replaceFirst("").trim();
            int sl2 = s.lastIndexOf('/');
            if (sl2 >= 0 && sl2 < s.length() - 1) s = s.substring(sl2 + 1).trim();
        }
        if (s.isEmpty() || RAW_ID_PATTERN.matcher(s).matches()) return fb;
        if (s.toLowerCase(Locale.US).startsWith("content://")) return fb;
        return s;
    }

    /**
     * Resolves the real filename for {@code content://} SAF URIs via {@link OpenableColumns#DISPLAY_NAME}
     * (metadata query only — never opens the file stream), falling back cleanly on {@code file://} or sanitized segment.
     */
    public static String resolveDisplayName(Context ctx, Uri uri, String fallback) {
        String fb = fallback == null ? "" : fallback;
        if (uri == null) return fb;
        String scheme = uri.getScheme();
        if ("file".equalsIgnoreCase(scheme)) {
            String path = uri.getPath();
            if (path != null && !path.isEmpty()) {
                String name = new File(path).getName();
                if (!name.isEmpty()) return name;
            }
            return fb;
        }
        if (ctx != null && "content".equalsIgnoreCase(scheme)) {
            Cursor c = null;
            try {
                c = ctx.getContentResolver().query(
                        uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
                if (c != null && c.moveToFirst()) {
                    int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                    if (idx >= 0 && !c.isNull(idx)) {
                        String raw = c.getString(idx);
                        String cleaned = cleanRawSegment(raw, "");
                        if (!cleaned.isEmpty()) return cleaned;
                    }
                }
            } catch (SecurityException ignored) {
                // Persisted SAF read permission revoked by system — fall back cleanly without breaking Recent Vaults.
            } catch (Throwable ignored) {
            } finally {
                if (c != null) try { c.close(); } catch (Throwable ignored) {}
            }
        }
        String seg = uri.getLastPathSegment();
        try {
            if (seg != null) seg = Uri.decode(seg);
        } catch (Throwable ignored) {}
        return cleanRawSegment(seg, fb);
    }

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
