/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 */
package com.lytso.vault.core;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

public final class RecentVaultsStore {
    public static final class Item {
        public final String uri;
        public final String name;
        public final long lastOpened;
        public Item(String uri, String name, long lastOpened) {
            this.uri = uri;
            this.name = name;
            this.lastOpened = lastOpened;
        }
    }

    private static final String PREFS = "lytsovault_recents";
    private static final String KEY = "list";

    private RecentVaultsStore() {}

    public static List<Item> load(Context ctx) {
        List<Item> out = new ArrayList<Item>();
        String raw = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "[]");
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                out.add(new Item(o.getString("uri"), o.getString("name"), o.optLong("ts", 0L)));
            }
        } catch (Exception ignored) {}
        return out;
    }

    public static void add(Context ctx, String uri, String name) {
        List<Item> all = load(ctx);
        List<Item> next = new ArrayList<Item>();
        next.add(new Item(uri, name, System.currentTimeMillis()));
        for (Item it : all) {
            if (!it.uri.equals(uri) && next.size() < 12) next.add(it);
        }
        save(ctx, next);
    }

    public static void remove(Context ctx, String uri) {
        List<Item> next = new ArrayList<Item>();
        for (Item it : load(ctx)) {
            if (!it.uri.equals(uri)) next.add(it);
        }
        save(ctx, next);
    }

    private static void save(Context ctx, List<Item> items) {
        try {
            JSONArray arr = new JSONArray();
            for (Item it : items) {
                JSONObject o = new JSONObject();
                o.put("uri", it.uri);
                o.put("name", it.name);
                o.put("ts", it.lastOpened);
                arr.put(o);
            }
            SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            sp.edit().putString(KEY, arr.toString()).apply();
        } catch (Exception ignored) {}
    }
}
