/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * All 69 standard IconIDs (0..68) + 16 category icons rendered strictly as clean,
 * borderless 24x24 procedural Canvas/Path vectors (ZERO neon box tiles, ZERO duplicates).
 * Category icons export as clean transparent PNGs into KDBX Meta/CustomIcons for full
 * cross-app compatibility.
 */
package com.lytso.vault.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.LruCache;
import android.view.View;

import com.lytso.vault.kdbx.KdbxDatabase;

import java.io.ByteArrayOutputStream;

public final class KeePassIcons {
    public static final int COUNT = 69;
    public static final int CATEGORY_COUNT = 16;
    private static final LruCache<String, Bitmap> CUSTOM_CACHE = new LruCache<String, Bitmap>(64);

    // Calm, refined palettes — crisp legibility without neon glare on dark or matte light surfaces
    private static final int[] DARK_HUES = {
        0xFF7CA7C9, 0xFF6DA6BA, 0xFFD4A15C, 0xFF8C97BF, 0xFF98A6B5, 0xFF69AE94, 0xFF63ABA3, 0xFFC9B063,
        0xFF739EC9, 0xFF998DC2, 0xFF9AA8B7, 0xFFBF869D, 0xFF6DA8B8, 0xFF7AA3B8, 0xFFB089BA, 0xFF8C9BAE,
        0xFF72AD93, 0xFF789DC2, 0xFF8E9DB0, 0xFFC28A9E, 0xFF9AA6B5, 0xFF68AD8E, 0xFF71A5C2, 0xFF789EC4,
        0xFF988CC2, 0xFFC29763, 0xFF64A6B8, 0xFF6BA892, 0xFFC77D8A, 0xFF74A2C7, 0xFF6CA88B, 0xFF8F9FB0,
        0xFFBA86A0, 0xFF769FC4, 0xFF978BC0, 0xFFC99D61, 0xFFC4A762, 0xFF6E9FC4, 0xFF62A388, 0xFFC99A5D,
        0xFF6AA6B8, 0xFF958AC4, 0xFFD1A45A, 0xFFC47A84, 0xFFC7AC61, 0xFFC77A7A, 0xFF759EC2, 0xFFBA9163,
        0xFF74A2C7, 0xFF7DA4C9, 0xFF6BA894, 0xFF65A69E, 0xFF8390C4, 0xFFC78F63, 0xFF6DA88E, 0xFF90A0B2,
        0xFFC9AE61, 0xFF73A3C2, 0xFF8F9FB0, 0xFFC29660, 0xFF6CA890, 0xFFC9AA5D, 0xFF8492BA, 0xFF8C9DAE,
        0xFF789EC4, 0xFF69A4B5, 0xFF61A184, 0xFF66A69D, 0xFF8899AB
    };

    private static final int[] LIGHT_HUES = {
        0xFF366080, 0xFF2D657A, 0xFF966324, 0xFF47527D, 0xFF4E5D6D, 0xFF2D6E56, 0xFF2A6C65, 0xFF8A7026,
        0xFF345D85, 0xFF5A4E82, 0xFF4F5E6E, 0xFF854761, 0xFF2C6778, 0xFF3A6278, 0xFF754D80, 0xFF4A5A6C,
        0xFF2F6E54, 0xFF375C80, 0xFF4B5A6C, 0xFF854B60, 0xFF505D6B, 0xFF2B6B4F, 0xFF32627E, 0xFF355C80,
        0xFF584C80, 0xFF875E2B, 0xFF2A6475, 0xFF2F6954, 0xFF8C414E, 0xFF335F82, 0xFF2D694D, 0xFF4C5C6E,
        0xFF804966, 0xFF365E80, 0xFF564B7F, 0xFF8F6226, 0xFF876C28, 0xFF315E80, 0xFF28664C, 0xFF8E6024,
        0xFF2C6578, 0xFF554A82, 0xFF946822, 0xFF8A3E48, 0xFF886E25, 0xFF8E3D3D, 0xFF355E80, 0xFF80592D,
        0xFF346082, 0xFF3B6185, 0xFF2F6956, 0xFF296760, 0xFF445180, 0xFF8C562C, 0xFF2E6950, 0xFF4D5D6E,
        0xFF8A6E24, 0xFF33617E, 0xFF4C5C6E, 0xFF875D29, 0xFF2E6953, 0xFF8C6C22, 0xFF445175, 0xFF49596A,
        0xFF355C80, 0xFF2D6475, 0xFF266649, 0xFF2B675E, 0xFF475769
    };

    private static final String[] NAMES = {
        "Key", "World", "Warning", "Server", "Clipboard", "Message", "Certificate", "Notepad",
        "Network", "Identity", "Document", "Camera", "Wi-Fi", "Keystore", "Palette", "Scanner",
        "Seal", "Drive", "Disk", "E-Mail", "Settings", "Check", "Chat", "Monitor",
        "Audio", "Archive", "Shield", "User", "Pin", "Lock", "Terminal", "Printer",
        "Image", "Search", "Sliders", "Package", "Zip", "Credit Card", "Bank", "Clock",
        "Study", "Games", "Flash", "Recycle Bin", "Note", "Cancel", "Help", "Box",
        "Folder", "Folder Open", "Database", "Unlock", "Refresh", "Template", "Shell", "History",
        "Star Folder", "List", "Tools", "Build", "Home", "Star", "Penguin", "Vault Folder",
        "Nodes", "CPU", "Money", "Key Card", "Safe"
    };

    public static final String[] CATEGORY_NAMES = {
        "Games", "Movies", "Series / TV", "Music",
        "Headphones", "Streaming", "Cards", "Identity",
        "Shopping", "Crypto", "Social", "Travel",
        "Car", "Health", "Books", "Food"
    };

    private static final int[] DARK_CAT_HUES = {
        0xFF968CC2, 0xFFC77C7C, 0xFF72A4C4, 0xFFC286A0,
        0xFF8590C2, 0xFFC47C8B, 0xFF6B9EC2, 0xFF63A89F,
        0xFFC99B5E, 0xFFC7AB5E, 0xFFC48292, 0xFF68A5B8,
        0xFF8E9FB0, 0xFF67AB8E, 0xFFBC8E60, 0xFFC48A5E
    };

    private static final int[] LIGHT_CAT_HUES = {
        0xFF564B80, 0xFF8E3F3F, 0xFF316180, 0xFF854762,
        0xFF455080, 0xFF8A4150, 0xFF2D5D7E, 0xFF27665E,
        0xFF8E6024, 0xFF8A6F22, 0xFF8A4757, 0xFF2A6578,
        0xFF4B5B6C, 0xFF29694E, 0xFF80562B, 0xFF8A542B
    };

    // Universal mid-value colors for exported transparent PNGs (readable on both light & dark apps)
    public static final int[] EXPORT_CAT_HUES = {
        0xFF6E5FA8, 0xFFB04F4F, 0xFF3E7DA3, 0xFFAD587C,
        0xFF5864A3, 0xFFAE4E63, 0xFF3876A3, 0xFF358A7F,
        0xFFB57C32, 0xFFB09030, 0xFFB35B6E, 0xFF37849C,
        0xFF5F7082, 0xFF368A66, 0xFFA36E38, 0xFFB06E38
    };

    private KeePassIcons() {}

    public static String nameOf(int id) {
        return (id >= 0 && id < NAMES.length) ? NAMES[id] : "Key";
    }

    public static String nameOf(Context ctx, int id) {
        try {
            String[] arr = ctx.getResources().getStringArray(com.lytso.vault.R.array.icon_names);
            if (id >= 0 && id < arr.length) return arr[id];
        } catch (Throwable ignored) {}
        return nameOf(id);
    }

    public static String categoryNameOf(Context ctx, int catIdx) {
        try {
            String[] arr = ctx.getResources().getStringArray(com.lytso.vault.R.array.category_names);
            if (catIdx >= 0 && catIdx < arr.length) return arr[catIdx];
        } catch (Throwable ignored) {}
        return (catIdx >= 0 && catIdx < CATEGORY_NAMES.length) ? CATEGORY_NAMES[catIdx] : "";
    }

    public static int hueOf(int id, boolean isDark) {
        int[] table = isDark ? DARK_HUES : LIGHT_HUES;
        return (id >= 0 && id < table.length) ? table[id] : table[0];
    }

    public static int hueOf(int id) {
        return hueOf(id, true);
    }

    public static void clearCache() {
        CUSTOM_CACHE.evictAll();
    }

    public static Bitmap getCustomBitmap(KdbxDatabase db, String customIconUuid) {
        if (db == null || customIconUuid == null || customIconUuid.isEmpty() || KdbxDatabase.isZeroUuid(customIconUuid)) {
            return null;
        }
        Bitmap cached = CUSTOM_CACHE.get(customIconUuid);
        if (cached != null) return cached;
        byte[] data = db.getCustomIconBytes(customIconUuid);
        if (data == null || data.length == 0) return null;
        try {
            Bitmap bm = BitmapFactory.decodeByteArray(data, 0, data.length);
            if (bm != null) CUSTOM_CACHE.put(customIconUuid, bm);
            return bm;
        } catch (Throwable e) {
            return null;
        }
    }

    /**
     * Renders a clean, borderless transparent PNG for any category vector so it stores cleanly
     * inside KDBX Meta/CustomIcons and displays nicely in other KeePass clients too.
     */
    public static byte[] renderCategoryPng(int catIndex, int sizePx) {
        int s = Math.max(48, Math.min(128, sizePx));
        Bitmap bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Path path = new Path();
        RectF r = new RectF();
        int idx = Math.max(0, Math.min(CATEGORY_COUNT - 1, catIndex));
        int col = EXPORT_CAT_HUES[idx];
        float pad = s * 0.10f;
        float u = (s - pad * 2f) / 24f;
        drawCategoryVector(c, p, path, r, idx, pad, pad, u, col, 36);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
        bmp.recycle();
        return out.toByteArray();
    }

    private static void prepStroke(Paint p, int color, float u) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeWidth(Math.max(1.45f, 1.75f * u));
        p.setColor(color);
    }

    private static void fillAndStroke(Canvas c, Paint p, Path path, int col, float u, int fillAlpha) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(VaultTheme.withAlpha(col, fillAlpha));
        c.drawPath(path, p);
        prepStroke(p, col, u);
        c.drawPath(path, p);
    }

    private static void fillAndStrokeRoundRect(Canvas c, Paint p, RectF r, float rx, float ry,
                                               int col, float u, int fillAlpha) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(VaultTheme.withAlpha(col, fillAlpha));
        c.drawRoundRect(r, rx, ry, p);
        prepStroke(p, col, u);
        c.drawRoundRect(r, rx, ry, p);
    }

    private static void drawStandardVector(Canvas c, Paint p, Path path, RectF r, int id,
                                           float ox, float oy, float u, int col, int fillAlpha) {
        path.reset();
        prepStroke(p, col, u);

        switch (id) {
            case 0: // Key
                p.setStyle(Paint.Style.FILL); p.setColor(VaultTheme.withAlpha(col, fillAlpha));
                c.drawCircle(ox + 8f * u, oy + 14.5f * u, 4.4f * u, p);
                prepStroke(p, col, u);
                c.drawCircle(ox + 8f * u, oy + 14.5f * u, 4.4f * u, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(ox + 7.2f * u, oy + 15.2f * u, 1.0f * u, p);
                prepStroke(p, col, u);
                c.drawLine(ox + 11.2f * u, oy + 11.3f * u, ox + 20.2f * u, oy + 4.0f * u, p);
                c.drawLine(ox + 16.4f * u, oy + 7.0f * u, ox + 19.0f * u, oy + 9.6f * u, p);
                c.drawLine(ox + 18.8f * u, oy + 5.1f * u, ox + 21.0f * u, oy + 7.3f * u, p);
                break;
            case 1: // World / Globe
                p.setStyle(Paint.Style.FILL); p.setColor(VaultTheme.withAlpha(col, fillAlpha));
                c.drawCircle(ox + 12 * u, oy + 12 * u, 8.6f * u, p);
                prepStroke(p, col, u);
                c.drawCircle(ox + 12 * u, oy + 12 * u, 8.6f * u, p);
                r.set(ox + 8.0f * u, oy + 3.4f * u, ox + 16.0f * u, oy + 20.6f * u);
                c.drawOval(r, p);
                c.drawLine(ox + 3.6f * u, oy + 12 * u, ox + 20.4f * u, oy + 12 * u, p);
                c.drawLine(ox + 5.1f * u, oy + 7.4f * u, ox + 18.9f * u, oy + 7.4f * u, p);
                c.drawLine(ox + 5.1f * u, oy + 16.6f * u, ox + 18.9f * u, oy + 16.6f * u, p);
                break;
            case 2: // Warning Triangle
                path.moveTo(ox + 12 * u, oy + 3.6f * u);
                path.lineTo(ox + 21 * u, oy + 19.6f * u);
                path.lineTo(ox + 3 * u, oy + 19.6f * u);
                path.close();
                fillAndStroke(c, p, path, col, u, fillAlpha);
                c.drawLine(ox + 12 * u, oy + 9.4f * u, ox + 12 * u, oy + 14.2f * u, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(ox + 12 * u, oy + 17.0f * u, 1.0f * u, p);
                break;
            case 3: // Server Rack
                r.set(ox + 4 * u, oy + 3.8f * u, ox + 20 * u, oy + 10.6f * u);
                fillAndStrokeRoundRect(c, p, r, 2 * u, 2 * u, col, u, fillAlpha);
                r.set(ox + 4 * u, oy + 13.4f * u, ox + 20 * u, oy + 20.2f * u);
                fillAndStrokeRoundRect(c, p, r, 2 * u, 2 * u, col, u, fillAlpha);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(ox + 7.8f * u, oy + 7.2f * u, 1.1f * u, p);
                c.drawCircle(ox + 7.8f * u, oy + 16.8f * u, 1.1f * u, p);
                prepStroke(p, col, u);
                c.drawLine(ox + 11.8f * u, oy + 7.2f * u, ox + 16.8f * u, oy + 7.2f * u, p);
                c.drawLine(ox + 11.8f * u, oy + 16.8f * u, ox + 16.8f * u, oy + 16.8f * u, p);
                break;
            case 4: // Clipboard
                r.set(ox + 5 * u, oy + 5.6f * u, ox + 19 * u, oy + 20.6f * u);
                fillAndStrokeRoundRect(c, p, r, 2 * u, 2 * u, col, u, fillAlpha);
                r.set(ox + 8.6f * u, oy + 3.2f * u, ox + 15.4f * u, oy + 6.8f * u);
                fillAndStrokeRoundRect(c, p, r, 1.2f * u, 1.2f * u, col, u, fillAlpha + 12);
                c.drawLine(ox + 8.5f * u, oy + 11.4f * u, ox + 15.5f * u, oy + 11.4f * u, p);
                c.drawLine(ox + 8.5f * u, oy + 15.6f * u, ox + 13.8f * u, oy + 15.6f * u, p);
                break;
            case 5: // Message / Paper Plane
                path.moveTo(ox + 3.4f * u, oy + 11.2f * u);
                path.lineTo(ox + 20.6f * u, oy + 4.0f * u);
                path.lineTo(ox + 15.8f * u, oy + 20.2f * u);
                path.lineTo(ox + 11.4f * u, oy + 13.6f * u);
                path.close();
                fillAndStroke(c, p, path, col, u, fillAlpha);
                c.drawLine(ox + 11.4f * u, oy + 13.6f * u, ox + 20.6f * u, oy + 4.0f * u, p);
                break;
            case 6: // Certificate (Diploma Scroll)
                r.set(ox + 4 * u, oy + 4.5f * u, ox + 20 * u, oy + 16.5f * u);
                fillAndStrokeRoundRect(c, p, r, 2 * u, 2 * u, col, u, fillAlpha);
                c.drawLine(ox + 7.5f * u, oy + 8.5f * u, ox + 16.5f * u, oy + 8.5f * u, p);
                c.drawLine(ox + 7.5f * u, oy + 12f * u, ox + 12.2f * u, oy + 12f * u, p);
                p.setStyle(Paint.Style.FILL); p.setColor(VaultTheme.withAlpha(col, fillAlpha + 20));
                c.drawCircle(ox + 15.8f * u, oy + 14.5f * u, 2.8f * u, p);
                prepStroke(p, col, u);
                c.drawCircle(ox + 15.8f * u, oy + 14.5f * u, 2.8f * u, p);
                path.moveTo(ox + 14.2f * u, oy + 16.9f * u);
                path.lineTo(ox + 13.6f * u, oy + 20.8f * u);
                path.lineTo(ox + 15.8f * u, oy + 19.3f * u);
                path.lineTo(ox + 18.0f * u, oy + 20.8f * u);
                path.lineTo(ox + 17.4f * u, oy + 16.9f * u);
                c.drawPath(path, p);
                break;
            case 7: // Spiral Notepad
                r.set(ox + 5.2f * u, oy + 5.2f * u, ox + 18.8f * u, oy + 20.6f * u);
                fillAndStrokeRoundRect(c, p, r, 1.8f * u, 1.8f * u, col, u, fillAlpha);
                c.drawLine(ox + 8.5f * u, oy + 3.0f * u, ox + 8.5f * u, oy + 6.8f * u, p);
                c.drawLine(ox + 12.0f * u, oy + 3.0f * u, ox + 12.0f * u, oy + 6.8f * u, p);
                c.drawLine(ox + 15.5f * u, oy + 3.0f * u, ox + 15.5f * u, oy + 6.8f * u, p);
                c.drawLine(ox + 8.5f * u, oy + 10.6f * u, ox + 15.5f * u, oy + 10.6f * u, p);
                c.drawLine(ox + 8.5f * u, oy + 14.0f * u, ox + 15.5f * u, oy + 14.0f * u, p);
                c.drawLine(ox + 8.5f * u, oy + 17.4f * u, ox + 12.5f * u, oy + 17.4f * u, p);
                break;
            case 8: // Network Tree
                c.drawCircle(ox + 12 * u, oy + 5.6f * u, 2.3f * u, p);
                c.drawCircle(ox + 6 * u, oy + 18.2f * u, 2.3f * u, p);
                c.drawCircle(ox + 18 * u, oy + 18.2f * u, 2.3f * u, p);
                c.drawLine(ox + 12 * u, oy + 7.9f * u, ox + 12 * u, oy + 12.4f * u, p);
                c.drawLine(ox + 6 * u, oy + 12.4f * u, ox + 18 * u, oy + 12.4f * u, p);
                c.drawLine(ox + 6 * u, oy + 12.4f * u, ox + 6 * u, oy + 15.9f * u, p);
                c.drawLine(ox + 18 * u, oy + 12.4f * u, ox + 18 * u, oy + 15.9f * u, p);
                break;
            case 9: // Identity Badge
                r.set(ox + 3.2f * u, oy + 6.0f * u, ox + 20.8f * u, oy + 18.4f * u);
                fillAndStrokeRoundRect(c, p, r, 2.2f * u, 2.2f * u, col, u, fillAlpha);
                c.drawCircle(ox + 8.2f * u, oy + 10.6f * u, 1.9f * u, p);
                r.set(ox + 5.4f * u, oy + 13.4f * u, ox + 11.0f * u, oy + 17.8f * u);
                c.drawArc(r, 180, 180, false, p);
                c.drawLine(ox + 13.2f * u, oy + 10.2f * u, ox + 18.0f * u, oy + 10.2f * u, p);
                c.drawLine(ox + 13.2f * u, oy + 13.8f * u, ox + 16.8f * u, oy + 13.8f * u, p);
                break;
            case 10: // Document
                path.moveTo(ox + 6 * u, oy + 3.4f * u);
                path.lineTo(ox + 14.5f * u, oy + 3.4f * u);
                path.lineTo(ox + 18.6f * u, oy + 7.5f * u);
                path.lineTo(ox + 18.6f * u, oy + 20.6f * u);
                path.lineTo(ox + 6 * u, oy + 20.6f * u);
                path.close();
                fillAndStroke(c, p, path, col, u, fillAlpha);
                path.reset();
                path.moveTo(ox + 14.2f * u, oy + 3.4f * u);
                path.lineTo(ox + 14.2f * u, oy + 7.8f * u);
                path.lineTo(ox + 18.6f * u, oy + 7.8f * u);
                c.drawPath(path, p);
                c.drawLine(ox + 9 * u, oy + 12.2f * u, ox + 15.5f * u, oy + 12.2f * u, p);
                c.drawLine(ox + 9 * u, oy + 15.8f * u, ox + 15.5f * u, oy + 15.8f * u, p);
                break;
            case 11: // Camera
                r.set(ox + 3.4f * u, oy + 7.6f * u, ox + 20.6f * u, oy + 18.8f * u);
                fillAndStrokeRoundRect(c, p, r, 2.2f * u, 2.2f * u, col, u, fillAlpha);
                path.moveTo(ox + 8.0f * u, oy + 7.6f * u);
                path.lineTo(ox + 9.5f * u, oy + 4.8f * u);
                path.lineTo(ox + 14.5f * u, oy + 4.8f * u);
                path.lineTo(ox + 16.0f * u, oy + 7.6f * u);
                c.drawPath(path, p);
                c.drawCircle(ox + 12 * u, oy + 13.2f * u, 3.1f * u, p);
                break;
            case 12: // Wi-Fi
                r.set(ox + 2.2f * u, oy + 5.8f * u, ox + 21.8f * u, oy + 25.4f * u);
                c.drawArc(r, 228, 84, false, p);
                r.set(ox + 5.8f * u, oy + 9.6f * u, ox + 18.2f * u, oy + 22.0f * u);
                c.drawArc(r, 228, 84, false, p);
                r.set(ox + 9.2f * u, oy + 13.2f * u, ox + 14.8f * u, oy + 18.8f * u);
                c.drawArc(r, 228, 84, false, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(ox + 12 * u, oy + 18.6f * u, 1.35f * u, p);
                break;
            case 13: // Keystore (Keyhole Shield)
                path.moveTo(ox + 12 * u, oy + 3.2f * u);
                path.lineTo(ox + 19.6f * u, oy + 6.4f * u);
                path.lineTo(ox + 18.8f * u, oy + 13.4f * u);
                path.quadTo(ox + 16.2f * u, oy + 18.5f * u, ox + 12 * u, oy + 20.8f * u);
                path.quadTo(ox + 7.8f * u, oy + 18.5f * u, ox + 5.2f * u, oy + 13.4f * u);
                path.lineTo(ox + 4.4f * u, oy + 6.4f * u);
                path.close();
                fillAndStroke(c, p, path, col, u, fillAlpha);
                c.drawCircle(ox + 12 * u, oy + 10.6f * u, 2.0f * u, p);
                c.drawLine(ox + 12 * u, oy + 12.6f * u, ox + 12 * u, oy + 16.0f * u, p);
                break;
            case 14: // Palette
                p.setStyle(Paint.Style.FILL); p.setColor(VaultTheme.withAlpha(col, fillAlpha));
                c.drawCircle(ox + 12 * u, oy + 12 * u, 8.6f * u, p);
                prepStroke(p, col, u);
                c.drawCircle(ox + 12 * u, oy + 12 * u, 8.6f * u, p);
                c.drawCircle(ox + 15.2f * u, oy + 15.0f * u, 2.0f * u, p);
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xFFC77C7C); c.drawCircle(ox + 8.6f * u, oy + 9.2f * u, 1.35f * u, p);
                p.setColor(0xFFD4A15C); c.drawCircle(ox + 13.2f * u, oy + 7.6f * u, 1.35f * u, p);
                p.setColor(0xFF67AB8E); c.drawCircle(ox + 7.8f * u, oy + 14.0f * u, 1.35f * u, p);
                p.setColor(0xFF72A4C4); c.drawCircle(ox + 16.2f * u, oy + 10.6f * u, 1.25f * u, p);
                break;
            case 15: // Scanner / QR Code
                path.moveTo(ox + 4 * u, oy + 8.2f * u); path.lineTo(ox + 4 * u, oy + 4 * u); path.lineTo(ox + 8.2f * u, oy + 4 * u);
                path.moveTo(ox + 15.8f * u, oy + 4 * u); path.lineTo(ox + 20 * u, oy + 4 * u); path.lineTo(ox + 20 * u, oy + 8.2f * u);
                path.moveTo(ox + 4 * u, oy + 15.8f * u); path.lineTo(ox + 4 * u, oy + 20 * u); path.lineTo(ox + 8.2f * u, oy + 20 * u);
                path.moveTo(ox + 15.8f * u, oy + 20 * u); path.lineTo(ox + 20 * u, oy + 20 * u); path.lineTo(ox + 20 * u, oy + 15.8f * u);
                c.drawPath(path, p);
                r.set(ox + 7.6f * u, oy + 7.6f * u, ox + 11.2f * u, oy + 11.2f * u); c.drawRect(r, p);
                r.set(ox + 12.8f * u, oy + 7.6f * u, ox + 16.4f * u, oy + 11.2f * u); c.drawRect(r, p);
                r.set(ox + 7.6f * u, oy + 12.8f * u, ox + 11.2f * u, oy + 16.4f * u); c.drawRect(r, p);
                p.setStyle(Paint.Style.FILL);
                c.drawRect(ox + 13.0f * u, oy + 13.0f * u, ox + 16.4f * u, oy + 16.4f * u, p);
                break;
            case 16: // Seal (Starburst Ribbon Medallion)
                drawStarShape(path, ox + 12 * u, oy + 9.4f * u, 6.0f * u, 4.4f * u, 16);
                fillAndStroke(c, p, path, col, u, fillAlpha);
                path.reset();
                path.moveTo(ox + 9.2f * u, oy + 14.6f * u);
                path.lineTo(ox + 7.6f * u, oy + 20.6f * u);
                path.lineTo(ox + 12 * u, oy + 18.2f * u);
                path.lineTo(ox + 16.4f * u, oy + 20.6f * u);
                path.lineTo(ox + 14.8f * u, oy + 14.6f * u);
                c.drawPath(path, p);
                c.drawLine(ox + 9.8f * u, oy + 9.4f * u, ox + 11.4f * u, oy + 11.0f * u, p);
                c.drawLine(ox + 11.4f * u, oy + 11.0f * u, ox + 14.4f * u, oy + 7.8f * u, p);
                break;
            case 17: // Drive / HDD
                r.set(ox + 3.4f * u, oy + 7.2f * u, ox + 20.6f * u, oy + 18.8f * u);
                fillAndStrokeRoundRect(c, p, r, 2.4f * u, 2.4f * u, col, u, fillAlpha);
                c.drawLine(ox + 3.8f * u, oy + 13.4f * u, ox + 20.2f * u, oy + 13.4f * u, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(ox + 16.8f * u, oy + 16.1f * u, 1.05f * u, p);
                break;
            case 18: // Disk / Floppy
                path.moveTo(ox + 4.4f * u, oy + 4.0f * u);
                path.lineTo(ox + 16.4f * u, oy + 4.0f * u);
                path.lineTo(ox + 19.6f * u, oy + 7.2f * u);
                path.lineTo(ox + 19.6f * u, oy + 20.0f * u);
                path.lineTo(ox + 4.4f * u, oy + 20.0f * u);
                path.close();
                fillAndStroke(c, p, path, col, u, fillAlpha);
                r.set(ox + 8.0f * u, oy + 4.0f * u, ox + 14.8f * u, oy + 9.2f * u); c.drawRect(r, p);
                r.set(ox + 7.4f * u, oy + 13.0f * u, ox + 16.6f * u, oy + 20.0f * u); c.drawRect(r, p);
                break;
            case 19: // E-Mail Envelope
                r.set(ox + 3.2f * u, oy + 5.8f * u, ox + 20.8f * u, oy + 18.4f * u);
                fillAndStrokeRoundRect(c, p, r, 2 * u, 2 * u, col, u, fillAlpha);
                path.moveTo(ox + 4.0f * u, oy + 6.8f * u);
                path.lineTo(ox + 12 * u, oy + 13.0f * u);
                path.lineTo(ox + 20.0f * u, oy + 6.8f * u);
                c.drawPath(path, p);
                break;
            case 20: // Settings Gear (properly connected outer teeth)
                p.setStyle(Paint.Style.FILL); p.setColor(VaultTheme.withAlpha(col, fillAlpha));
                c.drawCircle(ox + 12 * u, oy + 12 * u, 6.2f * u, p);
                prepStroke(p, col, u);
                c.drawCircle(ox + 12 * u, oy + 12 * u, 6.2f * u, p);
                c.drawCircle(ox + 12 * u, oy + 12 * u, 2.7f * u, p);
                for (int i = 0; i < 8; i++) {
                    double a = i * Math.PI / 4.0;
                    c.drawLine(ox + (float) (12 + Math.cos(a) * 6.3) * u, oy + (float) (12 + Math.sin(a) * 6.3) * u,
                            ox + (float) (12 + Math.cos(a) * 9.0) * u, oy + (float) (12 + Math.sin(a) * 9.0) * u, p);
                }
                break;
            case 21: // Check Circle
                p.setStyle(Paint.Style.FILL); p.setColor(VaultTheme.withAlpha(col, fillAlpha));
                c.drawCircle(ox + 12 * u, oy + 12 * u, 8.6f * u, p);
                prepStroke(p, col, u);
                c.drawCircle(ox + 12 * u, oy + 12 * u, 8.6f * u, p);
                path.moveTo(ox + 8.0f * u, oy + 12.4f * u);
                path.lineTo(ox + 10.9f * u, oy + 15.3f * u);
                path.lineTo(ox + 16.4f * u, oy + 9.0f * u);
                c.drawPath(path, p);
                break;
            case 22: // Chat Bubble
                path.moveTo(ox + 4 * u, oy + 5.2f * u);
                path.lineTo(ox + 20 * u, oy + 5.2f * u);
                path.lineTo(ox + 20 * u, oy + 16.0f * u);
                path.lineTo(ox + 10 * u, oy + 16.0f * u);
                path.lineTo(ox + 5.4f * u, oy + 20.0f * u);
                path.lineTo(ox + 5.4f * u, oy + 16.0f * u);
                path.lineTo(ox + 4 * u, oy + 16.0f * u);
                path.close();
                fillAndStroke(c, p, path, col, u, fillAlpha);
                c.drawLine(ox + 8 * u, oy + 9.2f * u, ox + 16 * u, oy + 9.2f * u, p);
                c.drawLine(ox + 8 * u, oy + 12.5f * u, ox + 13.5f * u, oy + 12.5f * u, p);
                break;
            case 23: // Monitor
                r.set(ox + 3.2f * u, oy + 4.4f * u, ox + 20.8f * u, oy + 15.8f * u);
                fillAndStrokeRoundRect(c, p, r, 2 * u, 2 * u, col, u, fillAlpha);
                c.drawLine(ox + 12 * u, oy + 15.8f * u, ox + 12 * u, oy + 19.6f * u, p);
                c.drawLine(ox + 7.5f * u, oy + 19.6f * u, ox + 16.5f * u, oy + 19.6f * u, p);
                break;
            case 24: // Sound / Speaker
                path.moveTo(ox + 4.2f * u, oy + 9.4f * u);
                path.lineTo(ox + 8.4f * u, oy + 9.4f * u);
                path.lineTo(ox + 13.0f * u, oy + 5.4f * u);
                path.lineTo(ox + 13.0f * u, oy + 18.6f * u);
                path.lineTo(ox + 8.4f * u, oy + 14.6f * u);
                path.lineTo(ox + 4.2f * u, oy + 14.6f * u);
                path.close();
                fillAndStroke(c, p, path, col, u, fillAlpha);
                r.set(ox + 13.0f * u, oy + 8.6f * u, ox + 17.6f * u, oy + 15.4f * u);
                c.drawArc(r, -55, 110, false, p);
                r.set(ox + 13.6f * u, oy + 5.8f * u, ox + 21.0f * u, oy + 18.2f * u);
                c.drawArc(r, -55, 110, false, p);
                break;
            case 25: // Archive Box (with lid & slot handle)
                r.set(ox + 3.4f * u, oy + 4.6f * u, ox + 20.6f * u, oy + 8.6f * u);
                fillAndStrokeRoundRect(c, p, r, 1.3f * u, 1.3f * u, col, u, fillAlpha + 10);
                r.set(ox + 4.8f * u, oy + 8.6f * u, ox + 19.2f * u, oy + 19.6f * u);
                c.drawRect(r, p);
                c.drawLine(ox + 9.5f * u, oy + 13.0f * u, ox + 14.5f * u, oy + 13.0f * u, p);
                break;
            case 26: // Shield
                path.moveTo(ox + 12 * u, oy + 3.2f * u);
                path.lineTo(ox + 20 * u, oy + 6.5f * u);
                path.lineTo(ox + 19 * u, oy + 14 * u);
                path.quadTo(ox + 16 * u, oy + 18.8f * u, ox + 12 * u, oy + 21.0f * u);
                path.quadTo(ox + 8 * u, oy + 18.8f * u, ox + 5 * u, oy + 14 * u);
                path.lineTo(ox + 4 * u, oy + 6.5f * u);
                path.close();
                fillAndStroke(c, p, path, col, u, fillAlpha);
                c.drawLine(ox + 9.4f * u, oy + 12.2f * u, ox + 11.4f * u, oy + 14.2f * u, p);
                c.drawLine(ox + 11.4f * u, oy + 14.2f * u, ox + 15.2f * u, oy + 10.0f * u, p);
                break;
            case 27: // User (cleanly bounded within 4..20)
                p.setStyle(Paint.Style.FILL); p.setColor(VaultTheme.withAlpha(col, fillAlpha));
                c.drawCircle(ox + 12 * u, oy + 7.8f * u, 3.6f * u, p);
                prepStroke(p, col, u);
                c.drawCircle(ox + 12 * u, oy + 7.8f * u, 3.6f * u, p);
                path.moveTo(ox + 5.0f * u, oy + 19.6f * u);
                path.quadTo(ox + 5.0f * u, oy + 13.8f * u, ox + 12.0f * u, oy + 13.8f * u);
                path.quadTo(ox + 19.0f * u, oy + 13.8f * u, ox + 19.0f * u, oy + 19.6f * u);
                c.drawPath(path, p);
                break;
            case 28: // Map Pin
                path.moveTo(ox + 12 * u, oy + 20.8f * u);
                path.quadTo(ox + 5.2f * u, oy + 14.2f * u, ox + 5.2f * u, oy + 9.8f * u);
                r.set(ox + 5.2f * u, oy + 3.0f * u, ox + 18.8f * u, oy + 16.6f * u);
                path.arcTo(r, 180, 180, false);
                path.quadTo(ox + 18.8f * u, oy + 14.2f * u, ox + 12 * u, oy + 20.8f * u);
                fillAndStroke(c, p, path, col, u, fillAlpha);
                c.drawCircle(ox + 12 * u, oy + 9.8f * u, 2.3f * u, p);
                break;
            case 29: // Lock
                r.set(ox + 5 * u, oy + 10.8f * u, ox + 19 * u, oy + 20.6f * u);
                fillAndStrokeRoundRect(c, p, r, 2.4f * u, 2.4f * u, col, u, fillAlpha);
                r.set(ox + 8 * u, oy + 3.8f * u, ox + 16 * u, oy + 13.2f * u);
                c.drawArc(r, 180, 180, false, p);
                c.drawLine(ox + 8 * u, oy + 8.5f * u, ox + 8 * u, oy + 10.8f * u, p);
                c.drawLine(ox + 16 * u, oy + 8.5f * u, ox + 16 * u, oy + 10.8f * u, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(ox + 12 * u, oy + 15.6f * u, 1.3f * u, p);
                break;
            case 30: // Terminal Window
                r.set(ox + 3.2f * u, oy + 4.8f * u, ox + 20.8f * u, oy + 19.2f * u);
                fillAndStrokeRoundRect(c, p, r, 2.2f * u, 2.2f * u, col, u, fillAlpha);
                path.moveTo(ox + 6.8f * u, oy + 9.0f * u);
                path.lineTo(ox + 10.4f * u, oy + 12.0f * u);
                path.lineTo(ox + 6.8f * u, oy + 15.0f * u);
                c.drawPath(path, p);
                c.drawLine(ox + 12.2f * u, oy + 15.0f * u, ox + 17.0f * u, oy + 15.0f * u, p);
                break;
            case 31: // Printer
                r.set(ox + 4 * u, oy + 9 * u, ox + 20 * u, oy + 16.5f * u);
                c.drawRoundRect(r, 2 * u, 2 * u, p);
                r.set(ox + 7 * u, oy + 4 * u, ox + 17 * u, oy + 9 * u); c.drawRect(r, p);
                r.set(ox + 7 * u, oy + 14 * u, ox + 17 * u, oy + 20 * u);
                fillAndStrokeRoundRect(c, p, r, 0.8f * u, 0.8f * u, col, u, fillAlpha);
                break;
            case 32: // Image
                r.set(ox + 3.4f * u, oy + 4.8f * u, ox + 20.6f * u, oy + 19.2f * u);
                c.drawRoundRect(r, 2.2f * u, 2.2f * u, p);
                c.drawCircle(ox + 8.5f * u, oy + 9.4f * u, 1.5f * u, p);
                path.moveTo(ox + 4.6f * u, oy + 17.5f * u);
                path.lineTo(ox + 9.6f * u, oy + 12.4f * u);
                path.lineTo(ox + 13.5f * u, oy + 16.0f * u);
                path.lineTo(ox + 16.4f * u, oy + 13.0f * u);
                path.lineTo(ox + 19.4f * u, oy + 17.0f * u);
                c.drawPath(path, p);
                break;
            case 33: // Search
                c.drawCircle(ox + 10.4f * u, oy + 10.4f * u, 6.2f * u, p);
                c.drawLine(ox + 15.0f * u, oy + 15.0f * u, ox + 20.2f * u, oy + 20.2f * u, p);
                break;
            case 34: // Sliders / Faders (clean gapped lines around hollow knobs)
                c.drawLine(ox + 4 * u, oy + 7.2f * u, ox + 7.0f * u, oy + 7.2f * u, p);
                c.drawCircle(ox + 9.0f * u, oy + 7.2f * u, 2.0f * u, p);
                c.drawLine(ox + 11.0f * u, oy + 7.2f * u, ox + 20 * u, oy + 7.2f * u, p);

                c.drawLine(ox + 4 * u, oy + 12.0f * u, ox + 13.2f * u, oy + 12.0f * u, p);
                c.drawCircle(ox + 15.2f * u, oy + 12.0f * u, 2.0f * u, p);
                c.drawLine(ox + 17.2f * u, oy + 12.0f * u, ox + 20 * u, oy + 12.0f * u, p);

                c.drawLine(ox + 4 * u, oy + 16.8f * u, ox + 8.6f * u, oy + 16.8f * u, p);
                c.drawCircle(ox + 10.6f * u, oy + 16.8f * u, 2.0f * u, p);
                c.drawLine(ox + 12.6f * u, oy + 16.8f * u, ox + 20 * u, oy + 16.8f * u, p);
                break;
            case 35: // Package Cube
                path.moveTo(ox + 12 * u, oy + 3.4f * u);
                path.lineTo(ox + 20 * u, oy + 7.5f * u);
                path.lineTo(ox + 20 * u, oy + 16.5f * u);
                path.lineTo(ox + 12 * u, oy + 20.6f * u);
                path.lineTo(ox + 4 * u, oy + 16.5f * u);
                path.lineTo(ox + 4 * u, oy + 7.5f * u);
                path.close();
                fillAndStroke(c, p, path, col, u, fillAlpha);
                c.drawLine(ox + 4 * u, oy + 7.5f * u, ox + 12 * u, oy + 11.5f * u, p);
                c.drawLine(ox + 20 * u, oy + 7.5f * u, ox + 12 * u, oy + 11.5f * u, p);
                c.drawLine(ox + 12 * u, oy + 11.5f * u, ox + 12 * u, oy + 20.6f * u, p);
                break;
            case 36: // Zip Archive
                r.set(ox + 5 * u, oy + 3.6f * u, ox + 19 * u, oy + 20.4f * u);
                fillAndStrokeRoundRect(c, p, r, 2.2f * u, 2.2f * u, col, u, fillAlpha);
                for (int i = 0; i < 4; i++) {
                    float y = oy + (6.6f + i * 2.2f) * u;
                    c.drawLine(ox + (i % 2 == 0 ? 10 : 12) * u, y, ox + (i % 2 == 0 ? 12 : 14) * u, y, p);
                }
                r.set(ox + 10 * u, oy + 15.2f * u, ox + 14 * u, oy + 18.6f * u);
                c.drawRoundRect(r, 1f * u, 1f * u, p);
                break;
            case 37: // Credit Card
                r.set(ox + 3.2f * u, oy + 6.0f * u, ox + 20.8f * u, oy + 18.4f * u);
                fillAndStrokeRoundRect(c, p, r, 2.4f * u, 2.4f * u, col, u, fillAlpha);
                c.drawLine(ox + 3.4f * u, oy + 10.0f * u, ox + 20.6f * u, oy + 10.0f * u, p);
                c.drawLine(ox + 6.4f * u, oy + 14.8f * u, ox + 11.2f * u, oy + 14.8f * u, p);
                break;
            case 38: // Bank
                path.moveTo(ox + 3.2f * u, oy + 9.2f * u);
                path.lineTo(ox + 12 * u, oy + 3.8f * u);
                path.lineTo(ox + 20.8f * u, oy + 9.2f * u);
                path.close();
                fillAndStroke(c, p, path, col, u, fillAlpha);
                c.drawLine(ox + 6.4f * u, oy + 9.6f * u, ox + 6.4f * u, oy + 17.4f * u, p);
                c.drawLine(ox + 12.0f * u, oy + 9.6f * u, ox + 12.0f * u, oy + 17.4f * u, p);
                c.drawLine(ox + 17.6f * u, oy + 9.6f * u, ox + 17.6f * u, oy + 17.4f * u, p);
                c.drawLine(ox + 3.6f * u, oy + 19.2f * u, ox + 20.4f * u, oy + 19.2f * u, p);
                break;
            case 39: // Analog Clock
                p.setStyle(Paint.Style.FILL); p.setColor(VaultTheme.withAlpha(col, fillAlpha));
                c.drawCircle(ox + 12 * u, oy + 12 * u, 8.6f * u, p);
                prepStroke(p, col, u);
                c.drawCircle(ox + 12 * u, oy + 12 * u, 8.6f * u, p);
                c.drawLine(ox + 12 * u, oy + 6.8f * u, ox + 12 * u, oy + 12 * u, p);
                c.drawLine(ox + 12 * u, oy + 12 * u, ox + 16.0f * u, oy + 14.4f * u, p);
                c.drawLine(ox + 12 * u, oy + 3.4f * u, ox + 12 * u, oy + 4.8f * u, p);
                c.drawLine(ox + 12 * u, oy + 19.2f * u, ox + 12 * u, oy + 20.6f * u, p);
                break;
            case 40: // Study / Graduation Cap
                path.moveTo(ox + 2.6f * u, oy + 10.0f * u);
                path.lineTo(ox + 12 * u, oy + 5.0f * u);
                path.lineTo(ox + 21.4f * u, oy + 10.0f * u);
                path.lineTo(ox + 12 * u, oy + 15.0f * u);
                path.close();
                fillAndStroke(c, p, path, col, u, fillAlpha);
                path.reset();
                path.moveTo(ox + 6.6f * u, oy + 12.6f * u);
                path.lineTo(ox + 6.6f * u, oy + 17.0f * u);
                path.quadTo(ox + 12 * u, oy + 20.0f * u, ox + 17.4f * u, oy + 17.0f * u);
                path.lineTo(ox + 17.4f * u, oy + 12.6f * u);
                c.drawPath(path, p);
                c.drawLine(ox + 20.4f * u, oy + 10.5f * u, ox + 20.4f * u, oy + 17.4f * u, p);
                break;
            case 41: // Retro Gamepad (distinct from modern Category 0 controller)
                r.set(ox + 3.0f * u, oy + 7.2f * u, ox + 21.0f * u, oy + 17.2f * u);
                fillAndStrokeRoundRect(c, p, r, 4.8f * u, 4.8f * u, col, u, fillAlpha);
                c.drawLine(ox + 6.6f * u, oy + 12.2f * u, ox + 10.2f * u, oy + 12.2f * u, p);
                c.drawLine(ox + 8.4f * u, oy + 10.4f * u, ox + 8.4f * u, oy + 14.0f * u, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(ox + 15.0f * u, oy + 11.2f * u, 1.0f * u, p);
                c.drawCircle(ox + 17.4f * u, oy + 13.4f * u, 1.0f * u, p);
                break;
            case 42: // Lightning Flash
                path.moveTo(ox + 13.5f * u, oy + 3.2f * u);
                path.lineTo(ox + 5.5f * u, oy + 13.0f * u);
                path.lineTo(ox + 11.5f * u, oy + 13.0f * u);
                path.lineTo(ox + 10.2f * u, oy + 20.8f * u);
                path.lineTo(ox + 18.5f * u, oy + 10.8f * u);
                path.lineTo(ox + 12.5f * u, oy + 10.8f * u);
                path.close();
                fillAndStroke(c, p, path, col, u, fillAlpha);
                break;
            case 43: // Recycle Bin
                c.drawLine(ox + 5 * u, oy + 7.2f * u, ox + 19 * u, oy + 7.2f * u, p);
                c.drawLine(ox + 9.2f * u, oy + 4.5f * u, ox + 14.8f * u, oy + 4.5f * u, p);
                path.moveTo(ox + 6.8f * u, oy + 7.2f * u);
                path.lineTo(ox + 8.0f * u, oy + 20.0f * u);
                path.lineTo(ox + 16.0f * u, oy + 20.0f * u);
                path.lineTo(ox + 17.2f * u, oy + 7.2f * u);
                c.drawPath(path, p);
                c.drawLine(ox + 10.5f * u, oy + 11.0f * u, ox + 10.5f * u, oy + 16.8f * u, p);
                c.drawLine(ox + 13.5f * u, oy + 11.0f * u, ox + 13.5f * u, oy + 16.8f * u, p);
                break;
            case 44: // Sticky Note (with folded corner)
                path.moveTo(ox + 4.5f * u, oy + 4.5f * u);
                path.lineTo(ox + 19.5f * u, oy + 4.5f * u);
                path.lineTo(ox + 19.5f * u, oy + 14.5f * u);
                path.lineTo(ox + 14.5f * u, oy + 19.5f * u);
                path.lineTo(ox + 4.5f * u, oy + 19.5f * u);
                path.close();
                fillAndStroke(c, p, path, col, u, fillAlpha);
                path.reset();
                path.moveTo(ox + 14.5f * u, oy + 19.5f * u);
                path.lineTo(ox + 14.5f * u, oy + 14.5f * u);
                path.lineTo(ox + 19.5f * u, oy + 14.5f * u);
                c.drawPath(path, p);
                c.drawLine(ox + 8.0f * u, oy + 9.2f * u, ox + 16.0f * u, oy + 9.2f * u, p);
                c.drawLine(ox + 8.0f * u, oy + 12.8f * u, ox + 12.0f * u, oy + 12.8f * u, p);
                break;
            case 45: // Cancel X
                c.drawCircle(ox + 12 * u, oy + 12 * u, 8.6f * u, p);
                c.drawLine(ox + 8.6f * u, oy + 8.6f * u, ox + 15.4f * u, oy + 15.4f * u, p);
                c.drawLine(ox + 15.4f * u, oy + 8.6f * u, ox + 8.6f * u, oy + 15.4f * u, p);
                break;
            case 46: // Help Question
                c.drawCircle(ox + 12 * u, oy + 12 * u, 8.6f * u, p);
                r.set(ox + 9.2f * u, oy + 6.8f * u, ox + 14.8f * u, oy + 11.8f * u);
                c.drawArc(r, 190, 225, false, p);
                c.drawLine(ox + 12 * u, oy + 11.8f * u, ox + 12 * u, oy + 13.8f * u, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(ox + 12 * u, oy + 16.8f * u, 1.05f * u, p);
                break;
            case 47: // Open Shipping Box (distinct from Archive)
                path.moveTo(ox + 4.5f * u, oy + 9.8f * u);
                path.lineTo(ox + 19.5f * u, oy + 9.8f * u);
                path.lineTo(ox + 19.5f * u, oy + 19.8f * u);
                path.lineTo(ox + 4.5f * u, oy + 19.8f * u);
                path.close();
                fillAndStroke(c, p, path, col, u, fillAlpha);
                path.reset();
                path.moveTo(ox + 4.5f * u, oy + 9.8f * u);
                path.lineTo(ox + 2.8f * u, oy + 6.0f * u);
                path.lineTo(ox + 10.6f * u, oy + 6.0f * u);
                path.lineTo(ox + 12.0f * u, oy + 9.8f * u);
                path.moveTo(ox + 19.5f * u, oy + 9.8f * u);
                path.lineTo(ox + 21.2f * u, oy + 6.0f * u);
                path.lineTo(ox + 13.4f * u, oy + 6.0f * u);
                path.lineTo(ox + 12.0f * u, oy + 9.8f * u);
                c.drawPath(path, p);
                break;
            case 48: // Folder
                path.moveTo(ox + 3.2f * u, oy + 6.4f * u);
                path.lineTo(ox + 9.5f * u, oy + 6.4f * u);
                path.lineTo(ox + 12.0f * u, oy + 9.2f * u);
                path.lineTo(ox + 20.8f * u, oy + 9.2f * u);
                path.lineTo(ox + 20.8f * u, oy + 18.8f * u);
                path.lineTo(ox + 3.2f * u, oy + 18.8f * u);
                path.close();
                fillAndStroke(c, p, path, col, u, fillAlpha);
                break;
            case 49: // Folder Open
                path.moveTo(ox + 3.2f * u, oy + 18.6f * u);
                path.lineTo(ox + 3.2f * u, oy + 6.4f * u);
                path.lineTo(ox + 9.5f * u, oy + 6.4f * u);
                path.lineTo(ox + 11.5f * u, oy + 9.0f * u);
                path.lineTo(ox + 19.5f * u, oy + 9.0f * u);
                c.drawPath(path, p);
                path.reset();
                path.moveTo(ox + 3.2f * u, oy + 18.6f * u);
                path.lineTo(ox + 6.0f * u, oy + 11.8f * u);
                path.lineTo(ox + 21.0f * u, oy + 11.8f * u);
                path.lineTo(ox + 18.5f * u, oy + 18.6f * u);
                path.close();
                fillAndStroke(c, p, path, col, u, fillAlpha);
                break;
            case 50: // Database Cylinders
                r.set(ox + 4.6f * u, oy + 4.0f * u, ox + 19.4f * u, oy + 8.8f * u);
                p.setStyle(Paint.Style.FILL); p.setColor(VaultTheme.withAlpha(col, fillAlpha)); c.drawOval(r, p);
                prepStroke(p, col, u); c.drawOval(r, p);
                c.drawLine(ox + 4.6f * u, oy + 6.4f * u, ox + 4.6f * u, oy + 17.6f * u, p);
                c.drawLine(ox + 19.4f * u, oy + 6.4f * u, ox + 19.4f * u, oy + 17.6f * u, p);
                r.set(ox + 4.6f * u, oy + 9.6f * u, ox + 19.4f * u, oy + 14.4f * u); c.drawArc(r, 0, 180, false, p);
                r.set(ox + 4.6f * u, oy + 15.2f * u, ox + 19.4f * u, oy + 20.0f * u); c.drawArc(r, 0, 180, false, p);
                break;
            case 51: // Unlock (clearly open shackle lifted up)
                r.set(ox + 4.8f * u, oy + 11.2f * u, ox + 17.6f * u, oy + 20.4f * u);
                fillAndStrokeRoundRect(c, p, r, 2.3f * u, 2.3f * u, col, u, fillAlpha);
                r.set(ox + 10.6f * u, oy + 3.6f * u, ox + 18.6f * u, oy + 11.6f * u);
                c.drawArc(r, 180, 180, false, p);
                c.drawLine(ox + 10.6f * u, oy + 7.6f * u, ox + 10.6f * u, oy + 11.2f * u, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(ox + 11.2f * u, oy + 15.8f * u, 1.25f * u, p);
                break;
            case 52: // Refresh (clean circular arrows with tangential filled arrowheads)
                r.set(ox + 4.8f * u, oy + 4.8f * u, ox + 19.2f * u, oy + 19.2f * u);
                c.drawArc(r, -55, 130, false, p);
                c.drawArc(r, 125, 130, false, p);
                p.setStyle(Paint.Style.FILL);
                path.moveTo(ox + 18.8f * u, oy + 6.6f * u);
                path.lineTo(ox + 14.8f * u, oy + 6.9f * u);
                path.lineTo(ox + 17.6f * u, oy + 3.1f * u);
                path.close();
                c.drawPath(path, p);
                path.reset();
                path.moveTo(ox + 5.2f * u, oy + 17.4f * u);
                path.lineTo(ox + 9.2f * u, oy + 17.1f * u);
                path.lineTo(ox + 6.4f * u, oy + 20.9f * u);
                path.close();
                c.drawPath(path, p);
                break;
            case 53: // Template Grid
                r.set(ox + 4 * u, oy + 4 * u, ox + 10.5f * u, oy + 10.5f * u); c.drawRoundRect(r, 1.5f * u, 1.5f * u, p);
                r.set(ox + 13.5f * u, oy + 4 * u, ox + 20 * u, oy + 10.5f * u); c.drawRoundRect(r, 1.5f * u, 1.5f * u, p);
                r.set(ox + 4 * u, oy + 13.5f * u, ox + 10.5f * u, oy + 20 * u); c.drawRoundRect(r, 1.5f * u, 1.5f * u, p);
                r.set(ox + 13.5f * u, oy + 13.5f * u, ox + 20 * u, oy + 20 * u);
                fillAndStrokeRoundRect(c, p, r, 1.5f * u, 1.5f * u, col, u, fillAlpha + 12);
                break;
            case 54: // Shell Prompt (distinct bare >>_ glyph without window box)
                path.moveTo(ox + 4.0f * u, oy + 7.2f * u);
                path.lineTo(ox + 8.8f * u, oy + 12.0f * u);
                path.lineTo(ox + 4.0f * u, oy + 16.8f * u);
                path.moveTo(ox + 9.8f * u, oy + 7.2f * u);
                path.lineTo(ox + 14.6f * u, oy + 12.0f * u);
                path.lineTo(ox + 9.8f * u, oy + 16.8f * u);
                c.drawPath(path, p);
                c.drawLine(ox + 15.6f * u, oy + 16.8f * u, ox + 20.4f * u, oy + 16.8f * u, p);
                break;
            case 55: // History (rewind arrow wrapping clock hands)
                r.set(ox + 4.8f * u, oy + 4.8f * u, ox + 19.6f * u, oy + 19.6f * u);
                c.drawArc(r, -145, 290, false, p);
                p.setStyle(Paint.Style.FILL);
                path.moveTo(ox + 5.6f * u, oy + 9.8f * u);
                path.lineTo(ox + 4.0f * u, oy + 5.6f * u);
                path.lineTo(ox + 8.6f * u, oy + 6.4f * u);
                path.close();
                c.drawPath(path, p);
                prepStroke(p, col, u);
                c.drawLine(ox + 12.2f * u, oy + 8.0f * u, ox + 12.2f * u, oy + 12.2f * u, p);
                c.drawLine(ox + 12.2f * u, oy + 12.2f * u, ox + 15.6f * u, oy + 14.2f * u, p);
                break;
            case 56: // Star Folder
                path.moveTo(ox + 3.2f * u, oy + 6.4f * u);
                path.lineTo(ox + 9.5f * u, oy + 6.4f * u);
                path.lineTo(ox + 12.0f * u, oy + 9.2f * u);
                path.lineTo(ox + 20.8f * u, oy + 9.2f * u);
                path.lineTo(ox + 20.8f * u, oy + 18.8f * u);
                path.lineTo(ox + 3.2f * u, oy + 18.8f * u);
                path.close();
                c.drawPath(path, p);
                drawStarShape(path, ox + 12 * u, oy + 14.0f * u, 3.4f * u, 1.5f * u, 10);
                fillAndStroke(c, p, path, col, u, fillAlpha + 10);
                break;
            case 57: // List
                for (int i = 0; i < 3; i++) {
                    float y = oy + (7 + i * 5) * u;
                    p.setStyle(Paint.Style.FILL);
                    c.drawCircle(ox + 6 * u, y, 1.25f * u, p);
                    prepStroke(p, col, u);
                    c.drawLine(ox + 10 * u, y, ox + 19.5f * u, y, p);
                }
                break;
            case 58: // Tools (Wrench)
                path.moveTo(ox + 14.6f * u, oy + 4.4f * u);
                path.lineTo(ox + 13.0f * u, oy + 8.0f * u);
                path.lineTo(ox + 16.0f * u, oy + 11.0f * u);
                path.lineTo(ox + 19.6f * u, oy + 9.4f * u);
                c.drawPath(path, p);
                c.drawLine(ox + 6.2f * u, oy + 18.4f * u, ox + 14.2f * u, oy + 10.4f * u, p);
                c.drawCircle(ox + 5.8f * u, oy + 18.6f * u, 1.8f * u, p);
                break;
            case 59: // Build (Hammer — distinct from Wrench)
                path.moveTo(ox + 11.5f * u, oy + 4.5f * u);
                path.lineTo(ox + 17.8f * u, oy + 4.5f * u);
                path.lineTo(ox + 20.2f * u, oy + 7.2f * u);
                path.lineTo(ox + 17.8f * u, oy + 9.8f * u);
                path.lineTo(ox + 11.5f * u, oy + 9.8f * u);
                path.close();
                fillAndStroke(c, p, path, col, u, fillAlpha);
                c.drawLine(ox + 12.8f * u, oy + 9.8f * u, ox + 5.6f * u, oy + 19.6f * u, p);
                break;
            case 60: // Home
                path.moveTo(ox + 3.4f * u, oy + 11.4f * u);
                path.lineTo(ox + 12 * u, oy + 3.8f * u);
                path.lineTo(ox + 20.6f * u, oy + 11.4f * u);
                c.drawPath(path, p);
                path.reset();
                path.moveTo(ox + 5.8f * u, oy + 10.2f * u);
                path.lineTo(ox + 5.8f * u, oy + 19.8f * u);
                path.lineTo(ox + 18.2f * u, oy + 19.8f * u);
                path.lineTo(ox + 18.2f * u, oy + 10.2f * u);
                c.drawPath(path, p);
                r.set(ox + 9.8f * u, oy + 13.6f * u, ox + 14.2f * u, oy + 19.8f * u);
                fillAndStrokeRoundRect(c, p, r, 0.8f * u, 0.8f * u, col, u, fillAlpha);
                break;
            case 61: // Star
                drawStarShape(path, ox + 12 * u, oy + 12 * u, 8.6f * u, 3.8f * u, 10);
                fillAndStroke(c, p, path, col, u, fillAlpha);
                break;
            case 62: // Penguin (Tux with flippers, belly, eyes, beak & feet)
                r.set(ox + 7.2f * u, oy + 3.6f * u, ox + 16.8f * u, oy + 19.2f * u);
                fillAndStrokeRoundRect(c, p, r, 4.8f * u, 5.2f * u, col, u, fillAlpha);
                // Side flippers
                c.drawLine(ox + 7.0f * u, oy + 11.2f * u, ox + 4.4f * u, oy + 15.6f * u, p);
                c.drawLine(ox + 17.0f * u, oy + 11.2f * u, ox + 19.6f * u, oy + 15.6f * u, p);
                // Inner belly arc
                r.set(ox + 9.2f * u, oy + 11.8f * u, ox + 14.8f * u, oy + 18.2f * u);
                c.drawOval(r, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(ox + 10.2f * u, oy + 7.8f * u, 0.9f * u, p);
                c.drawCircle(ox + 13.8f * u, oy + 7.8f * u, 0.9f * u, p);
                prepStroke(p, col, u);
                path.moveTo(ox + 10.6f * u, oy + 9.8f * u);
                path.lineTo(ox + 12 * u, oy + 11.2f * u);
                path.lineTo(ox + 13.4f * u, oy + 9.8f * u);
                c.drawPath(path, p);
                c.drawLine(ox + 7.6f * u, oy + 20.2f * u, ox + 10.5f * u, oy + 20.2f * u, p);
                c.drawLine(ox + 13.5f * u, oy + 20.2f * u, ox + 16.4f * u, oy + 20.2f * u, p);
                break;
            case 63: // Vault Folder (folder with padlock emblem inside)
                path.moveTo(ox + 3.2f * u, oy + 6.4f * u);
                path.lineTo(ox + 9.5f * u, oy + 6.4f * u);
                path.lineTo(ox + 12.0f * u, oy + 9.2f * u);
                path.lineTo(ox + 20.8f * u, oy + 9.2f * u);
                path.lineTo(ox + 20.8f * u, oy + 18.8f * u);
                path.lineTo(ox + 3.2f * u, oy + 18.8f * u);
                path.close();
                c.drawPath(path, p);
                r.set(ox + 9.4f * u, oy + 13.2f * u, ox + 14.6f * u, oy + 17.0f * u);
                fillAndStrokeRoundRect(c, p, r, 1.0f * u, 1.0f * u, col, u, fillAlpha + 14);
                r.set(ox + 10.5f * u, oy + 10.8f * u, ox + 13.5f * u, oy + 14.0f * u);
                c.drawArc(r, 180, 180, false, p);
                break;
            case 64: // Nodes (3-node connected graph mesh)
                c.drawLine(ox + 7.2f * u, oy + 7.2f * u, ox + 17.2f * u, oy + 9.2f * u, p);
                c.drawLine(ox + 7.2f * u, oy + 7.2f * u, ox + 9.6f * u, oy + 17.6f * u, p);
                c.drawLine(ox + 17.2f * u, oy + 9.2f * u, ox + 9.6f * u, oy + 17.6f * u, p);
                p.setStyle(Paint.Style.FILL); p.setColor(VaultTheme.withAlpha(col, fillAlpha + 20));
                c.drawCircle(ox + 7.2f * u, oy + 7.2f * u, 2.5f * u, p);
                c.drawCircle(ox + 17.2f * u, oy + 9.2f * u, 2.5f * u, p);
                c.drawCircle(ox + 9.6f * u, oy + 17.6f * u, 2.5f * u, p);
                prepStroke(p, col, u);
                c.drawCircle(ox + 7.2f * u, oy + 7.2f * u, 2.5f * u, p);
                c.drawCircle(ox + 17.2f * u, oy + 9.2f * u, 2.5f * u, p);
                c.drawCircle(ox + 9.6f * u, oy + 17.6f * u, 2.5f * u, p);
                break;
            case 65: // CPU Chip
                r.set(ox + 7 * u, oy + 7 * u, ox + 17 * u, oy + 17 * u);
                fillAndStrokeRoundRect(c, p, r, 1.8f * u, 1.8f * u, col, u, fillAlpha);
                r.set(ox + 10 * u, oy + 10 * u, ox + 14 * u, oy + 14 * u);
                c.drawRect(r, p);
                for (int i = 0; i < 3; i++) {
                    float d = (9 + i * 3) * u;
                    c.drawLine(ox + d, oy + 4 * u, ox + d, oy + 7 * u, p);
                    c.drawLine(ox + d, oy + 17 * u, ox + d, oy + 20 * u, p);
                    c.drawLine(ox + 4 * u, oy + d, ox + 7 * u, oy + d, p);
                    c.drawLine(ox + 17 * u, oy + d, ox + 20 * u, oy + d, p);
                }
                break;
            case 66: // Money Coin
                p.setStyle(Paint.Style.FILL); p.setColor(VaultTheme.withAlpha(col, fillAlpha));
                c.drawCircle(ox + 12 * u, oy + 12 * u, 8.6f * u, p);
                prepStroke(p, col, u);
                c.drawCircle(ox + 12 * u, oy + 12 * u, 8.6f * u, p);
                c.drawLine(ox + 12 * u, oy + 6.4f * u, ox + 12 * u, oy + 17.6f * u, p);
                path.moveTo(ox + 14.8f * u, oy + 8.8f * u);
                path.quadTo(ox + 9.4f * u, oy + 7.6f * u, ox + 9.4f * u, oy + 10.6f * u);
                path.quadTo(ox + 14.8f * u, oy + 12.2f * u, ox + 14.8f * u, oy + 14.4f * u);
                path.quadTo(ox + 12 * u, oy + 16.5f * u, ox + 9.2f * u, oy + 15.0f * u);
                c.drawPath(path, p);
                break;
            case 67: // Key Card (vertical access pass with lanyard slot & NFC waves)
                r.set(ox + 6.0f * u, oy + 3.4f * u, ox + 18.0f * u, oy + 20.6f * u);
                fillAndStrokeRoundRect(c, p, r, 2.2f * u, 2.2f * u, col, u, fillAlpha);
                c.drawLine(ox + 10.0f * u, oy + 6.0f * u, ox + 14.0f * u, oy + 6.0f * u, p);
                r.set(ox + 9.2f * u, oy + 10.2f * u, ox + 14.8f * u, oy + 14.4f * u);
                c.drawRoundRect(r, 1.0f * u, 1.0f * u, p);
                c.drawLine(ox + 9.2f * u, oy + 17.2f * u, ox + 14.8f * u, oy + 17.2f * u, p);
                break;
            case 68: // Vault Safe Door (with left hinges + spoke wheel)
            default:
                r.set(ox + 4.0f * u, oy + 4.0f * u, ox + 20.0f * u, oy + 20.0f * u);
                fillAndStrokeRoundRect(c, p, r, 2.8f * u, 2.8f * u, col, u, fillAlpha);
                c.drawCircle(ox + 12.8f * u, oy + 12.0f * u, 3.8f * u, p);
                for (int i = 0; i < 4; i++) {
                    double a = i * Math.PI / 2.0 + Math.PI / 4.0;
                    c.drawLine(ox + (float) (12.8 + Math.cos(a) * 1.4) * u, oy + (float) (12.0 + Math.sin(a) * 1.4) * u,
                            ox + (float) (12.8 + Math.cos(a) * 3.8) * u, oy + (float) (12.0 + Math.sin(a) * 3.8) * u, p);
                }
                c.drawLine(ox + 4.0f * u, oy + 8.0f * u, ox + 6.2f * u, oy + 8.0f * u, p);
                c.drawLine(ox + 4.0f * u, oy + 16.0f * u, ox + 6.2f * u, oy + 16.0f * u, p);
                break;
        }
    }

    private static void drawCategoryVector(Canvas c, Paint p, Path path, RectF r, int cat,
                                           float ox, float oy, float u, int col, int fillAlpha) {
        path.reset();
        prepStroke(p, col, u);
        switch (cat) {
            case 0: // Games (Modern Dual-Grip Controller)
                path.moveTo(ox + 7.2f * u, oy + 7.8f * u);
                path.lineTo(ox + 16.8f * u, oy + 7.8f * u);
                path.quadTo(ox + 20.2f * u, oy + 7.8f * u, ox + 20.8f * u, oy + 12.0f * u);
                path.lineTo(ox + 21.4f * u, oy + 17.2f * u);
                path.quadTo(ox + 20.8f * u, oy + 20.2f * u, ox + 17.8f * u, oy + 18.8f * u);
                path.lineTo(ox + 15.6f * u, oy + 15.6f * u);
                path.lineTo(ox + 8.4f * u, oy + 15.6f * u);
                path.lineTo(ox + 6.2f * u, oy + 18.8f * u);
                path.quadTo(ox + 3.2f * u, oy + 20.2f * u, ox + 2.6f * u, oy + 17.2f * u);
                path.lineTo(ox + 3.2f * u, oy + 12.0f * u);
                path.quadTo(ox + 3.8f * u, oy + 7.8f * u, ox + 7.2f * u, oy + 7.8f * u);
                path.close();
                fillAndStroke(c, p, path, col, u, fillAlpha);
                c.drawLine(ox + 6.4f * u, oy + 11.8f * u, ox + 9.6f * u, oy + 11.8f * u, p);
                c.drawLine(ox + 8.0f * u, oy + 10.2f * u, ox + 8.0f * u, oy + 13.4f * u, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(ox + 15.0f * u, oy + 11.0f * u, 0.95f * u, p);
                c.drawCircle(ox + 17.2f * u, oy + 12.8f * u, 0.95f * u, p);
                break;
            case 1: // Movies (Clapperboard)
                r.set(ox + 3.4f * u, oy + 9.6f * u, ox + 20.6f * u, oy + 19.6f * u);
                fillAndStrokeRoundRect(c, p, r, 2 * u, 2 * u, col, u, fillAlpha);
                path.moveTo(ox + 3.4f * u, oy + 9.6f * u);
                path.lineTo(ox + 4.8f * u, oy + 5.0f * u);
                path.lineTo(ox + 19.6f * u, oy + 5.0f * u);
                path.lineTo(ox + 20.6f * u, oy + 9.6f * u);
                c.drawPath(path, p);
                c.drawLine(ox + 8.2f * u, oy + 5.0f * u, ox + 10.2f * u, oy + 9.6f * u, p);
                c.drawLine(ox + 13.8f * u, oy + 5.0f * u, ox + 15.8f * u, oy + 9.6f * u, p);
                break;
            case 2: // Series / TV
                r.set(ox + 3.0f * u, oy + 7.6f * u, ox + 21.0f * u, oy + 19.2f * u);
                fillAndStrokeRoundRect(c, p, r, 2.2f * u, 2.2f * u, col, u, fillAlpha);
                c.drawLine(ox + 8.4f * u, oy + 4.0f * u, ox + 12.0f * u, oy + 7.6f * u, p);
                c.drawLine(ox + 15.6f * u, oy + 4.0f * u, ox + 12.0f * u, oy + 7.6f * u, p);
                c.drawLine(ox + 8.0f * u, oy + 11.4f * u, ox + 12.6f * u, oy + 11.4f * u, p);
                break;
            case 3: // Music Note
                p.setStyle(Paint.Style.FILL); p.setColor(VaultTheme.withAlpha(col, fillAlpha + 20));
                c.drawCircle(ox + 7.8f * u, oy + 17.6f * u, 2.5f * u, p);
                c.drawCircle(ox + 16.8f * u, oy + 15.6f * u, 2.5f * u, p);
                prepStroke(p, col, u);
                c.drawCircle(ox + 7.8f * u, oy + 17.6f * u, 2.5f * u, p);
                c.drawCircle(ox + 16.8f * u, oy + 15.6f * u, 2.5f * u, p);
                path.moveTo(ox + 10.3f * u, oy + 17.6f * u);
                path.lineTo(ox + 10.3f * u, oy + 6.4f * u);
                path.lineTo(ox + 19.3f * u, oy + 4.4f * u);
                path.lineTo(ox + 19.3f * u, oy + 15.6f * u);
                c.drawPath(path, p);
                break;
            case 4: // Headphones
                r.set(ox + 4.6f * u, oy + 4.4f * u, ox + 19.4f * u, oy + 19.2f * u);
                c.drawArc(r, 180, 180, false, p);
                r.set(ox + 4.0f * u, oy + 12.4f * u, ox + 7.8f * u, oy + 19.6f * u);
                fillAndStrokeRoundRect(c, p, r, 1.8f * u, 1.8f * u, col, u, fillAlpha);
                r.set(ox + 16.2f * u, oy + 12.4f * u, ox + 20.0f * u, oy + 19.6f * u);
                fillAndStrokeRoundRect(c, p, r, 1.8f * u, 1.8f * u, col, u, fillAlpha);
                break;
            case 5: // Streaming Play
                p.setStyle(Paint.Style.FILL); p.setColor(VaultTheme.withAlpha(col, fillAlpha));
                c.drawCircle(ox + 12 * u, oy + 12 * u, 8.6f * u, p);
                prepStroke(p, col, u);
                c.drawCircle(ox + 12 * u, oy + 12 * u, 8.6f * u, p);
                path.moveTo(ox + 10.0f * u, oy + 8.2f * u);
                path.lineTo(ox + 16.2f * u, oy + 12.0f * u);
                path.lineTo(ox + 10.0f * u, oy + 15.8f * u);
                path.close();
                p.setStyle(Paint.Style.FILL);
                c.drawPath(path, p);
                break;
            case 6: // Stacked Cards (distinct from std #37 Credit Card)
                r.set(ox + 5.6f * u, oy + 4.8f * u, ox + 20.8f * u, oy + 14.2f * u);
                c.drawRoundRect(r, 2.0f * u, 2.0f * u, p);
                r.set(ox + 3.2f * u, oy + 8.8f * u, ox + 18.6f * u, oy + 18.8f * u);
                fillAndStrokeRoundRect(c, p, r, 2.0f * u, 2.0f * u, col, u, fillAlpha);
                c.drawLine(ox + 3.4f * u, oy + 12.6f * u, ox + 18.4f * u, oy + 12.6f * u, p);
                break;
            case 7: // Passport Booklet (distinct from std #9 Identity Badge)
                r.set(ox + 5.6f * u, oy + 3.4f * u, ox + 18.4f * u, oy + 20.6f * u);
                fillAndStrokeRoundRect(c, p, r, 2.0f * u, 2.0f * u, col, u, fillAlpha);
                c.drawCircle(ox + 12 * u, oy + 10.6f * u, 3.3f * u, p);
                c.drawLine(ox + 8.7f * u, oy + 10.6f * u, ox + 15.3f * u, oy + 10.6f * u, p);
                c.drawLine(ox + 9.2f * u, oy + 16.8f * u, ox + 14.8f * u, oy + 16.8f * u, p);
                break;
            case 8: // Shopping Bag
                r.set(ox + 5.0f * u, oy + 8.6f * u, ox + 19.0f * u, oy + 20.2f * u);
                fillAndStrokeRoundRect(c, p, r, 2 * u, 2 * u, col, u, fillAlpha);
                r.set(ox + 8.5f * u, oy + 4.2f * u, ox + 15.5f * u, oy + 12.4f * u);
                c.drawArc(r, 180, 180, false, p);
                break;
            case 9: // Crypto Diamond
                path.moveTo(ox + 12 * u, oy + 3.4f * u);
                path.lineTo(ox + 19.4f * u, oy + 12.0f * u);
                path.lineTo(ox + 12 * u, oy + 20.6f * u);
                path.lineTo(ox + 4.6f * u, oy + 12.0f * u);
                path.close();
                fillAndStroke(c, p, path, col, u, fillAlpha);
                c.drawLine(ox + 4.6f * u, oy + 12.0f * u, ox + 12 * u, oy + 14.4f * u, p);
                c.drawLine(ox + 19.4f * u, oy + 12.0f * u, ox + 12 * u, oy + 14.4f * u, p);
                break;
            case 10: // Social Heart
                path.moveTo(ox + 12 * u, oy + 19.8f * u);
                path.cubicTo(ox + 4.5f * u, oy + 14.5f * u, ox + 2.8f * u, oy + 8.8f * u, ox + 6.8f * u, oy + 5.8f * u);
                path.cubicTo(ox + 9.4f * u, oy + 4.2f * u, ox + 11.4f * u, oy + 6.2f * u, ox + 12 * u, oy + 8f * u);
                path.cubicTo(ox + 12.6f * u, oy + 6.2f * u, ox + 14.6f * u, oy + 4.2f * u, ox + 17.2f * u, oy + 5.8f * u);
                path.cubicTo(ox + 21.2f * u, oy + 8.8f * u, ox + 19.5f * u, oy + 14.5f * u, ox + 12 * u, oy + 19.8f * u);
                fillAndStroke(c, p, path, col, u, fillAlpha);
                break;
            case 11: // Travel Airplane
                path.moveTo(ox + 20.0f * u, oy + 4.0f * u);
                path.lineTo(ox + 14.6f * u, oy + 18.2f * u);
                path.lineTo(ox + 11.6f * u, oy + 12.4f * u);
                path.lineTo(ox + 5.8f * u, oy + 9.4f * u);
                path.close();
                fillAndStroke(c, p, path, col, u, fillAlpha);
                c.drawLine(ox + 4.6f * u, oy + 19.4f * u, ox + 11.6f * u, oy + 12.4f * u, p);
                break;
            case 12: // Car
                path.moveTo(ox + 4.8f * u, oy + 12.4f * u);
                path.lineTo(ox + 7.0f * u, oy + 6.8f * u);
                path.lineTo(ox + 17.0f * u, oy + 6.8f * u);
                path.lineTo(ox + 19.2f * u, oy + 12.4f * u);
                c.drawPath(path, p);
                r.set(ox + 3.2f * u, oy + 12.0f * u, ox + 20.8f * u, oy + 17.4f * u);
                fillAndStrokeRoundRect(c, p, r, 2 * u, 2 * u, col, u, fillAlpha);
                c.drawCircle(ox + 7.5f * u, oy + 18.4f * u, 1.8f * u, p);
                c.drawCircle(ox + 16.5f * u, oy + 18.4f * u, 1.8f * u, p);
                break;
            case 13: // Health Cross
                path.moveTo(ox + 9.5f * u, oy + 4 * u);
                path.lineTo(ox + 14.5f * u, oy + 4 * u);
                path.lineTo(ox + 14.5f * u, oy + 9.5f * u);
                path.lineTo(ox + 20 * u, oy + 9.5f * u);
                path.lineTo(ox + 20 * u, oy + 14.5f * u);
                path.lineTo(ox + 14.5f * u, oy + 14.5f * u);
                path.lineTo(ox + 14.5f * u, oy + 20 * u);
                path.lineTo(ox + 9.5f * u, oy + 20 * u);
                path.lineTo(ox + 9.5f * u, oy + 14.5f * u);
                path.lineTo(ox + 4 * u, oy + 14.5f * u);
                path.lineTo(ox + 4 * u, oy + 9.5f * u);
                path.lineTo(ox + 9.5f * u, oy + 9.5f * u);
                path.close();
                fillAndStroke(c, p, path, col, u, fillAlpha);
                break;
            case 14: // Open Book
                path.moveTo(ox + 4.4f * u, oy + 5.6f * u);
                path.lineTo(ox + 11.4f * u, oy + 5.6f * u);
                path.lineTo(ox + 12.0f * u, oy + 18.6f * u);
                path.lineTo(ox + 4.4f * u, oy + 18.6f * u);
                path.close();
                fillAndStroke(c, p, path, col, u, fillAlpha);
                path.reset();
                path.moveTo(ox + 19.6f * u, oy + 5.6f * u);
                path.lineTo(ox + 12.6f * u, oy + 5.6f * u);
                path.lineTo(ox + 12.0f * u, oy + 18.6f * u);
                path.lineTo(ox + 19.6f * u, oy + 18.6f * u);
                path.close();
                fillAndStroke(c, p, path, col, u, fillAlpha);
                break;
            case 15: // Food / Coffee Cup
            default:
                r.set(ox + 4.6f * u, oy + 9.0f * u, ox + 16.4f * u, oy + 18.4f * u);
                fillAndStrokeRoundRect(c, p, r, 2.8f * u, 2.8f * u, col, u, fillAlpha);
                r.set(ox + 15.2f * u, oy + 10.6f * u, ox + 19.6f * u, oy + 15.4f * u);
                c.drawArc(r, -90, 180, false, p);
                c.drawLine(ox + 8.0f * u, oy + 4.8f * u, ox + 8.0f * u, oy + 7.2f * u, p);
                c.drawLine(ox + 12.0f * u, oy + 4.0f * u, ox + 12.0f * u, oy + 7.2f * u, p);
                c.drawLine(ox + 4.0f * u, oy + 20.4f * u, ox + 17.6f * u, oy + 20.4f * u, p);
                break;
        }
    }

    private static void drawStarShape(Path path, float cx, float cy,
                                      float outerR, float innerR, int vertices) {
        path.reset();
        double step = Math.PI * 2.0 / vertices;
        for (int i = 0; i < vertices; i++) {
            float rad = (i % 2 == 0) ? outerR : innerR;
            double a = i * step - Math.PI / 2.0;
            float px = cx + (float) (Math.cos(a) * rad);
            float py = cy + (float) (Math.sin(a) * rad);
            if (i == 0) path.moveTo(px, py); else path.lineTo(px, py);
        }
        path.close();
    }

    public static final class IconView extends View {
        private int iconId;
        private int categoryId = -1;
        private Bitmap customBmp;
        private int tintOverride;
        private boolean isDarkTheme;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF rect = new RectF();

        public IconView(Context ctx) {
            super(ctx);
            this.isDarkTheme = VaultTheme.of(ctx).isDark;
        }

        public void bind(KdbxDatabase db, int standardId, String customUuid, int fallbackColor) {
            this.iconId = (standardId >= 0 && standardId < COUNT) ? standardId : 0;
            this.categoryId = -1;
            this.customBmp = getCustomBitmap(db, customUuid);
            this.tintOverride = fallbackColor;
            this.isDarkTheme = VaultTheme.of(getContext()).isDark;
            invalidate();
        }

        public void bindBitmap(Bitmap bmp, int fallbackColor) {
            this.iconId = 0;
            this.categoryId = -1;
            this.customBmp = bmp;
            this.tintOverride = fallbackColor;
            this.isDarkTheme = VaultTheme.of(getContext()).isDark;
            invalidate();
        }

        public void bindStandard(int standardId, int tint) {
            this.iconId = (standardId >= 0 && standardId < COUNT) ? standardId : 0;
            this.categoryId = -1;
            this.customBmp = null;
            this.tintOverride = tint;
            this.isDarkTheme = VaultTheme.of(getContext()).isDark;
            invalidate();
        }

        public void bindCategory(int catIdx) {
            this.categoryId = Math.max(0, Math.min(CATEGORY_COUNT - 1, catIdx));
            this.customBmp = null;
            this.isDarkTheme = VaultTheme.of(getContext()).isDark;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth();
            float h = getHeight();
            float s = Math.min(w, h);
            if (s <= 0) return;
            float ox = (w - s) / 2f;
            float oy = (h - s) / 2f;
            if (customBmp != null) {
                float bp = s * 0.06f;
                rect.set(ox + bp, oy + bp, ox + s - bp, oy + s - bp);
                paint.setFilterBitmap(true);
                c.drawBitmap(customBmp, null, rect, paint);
                return;
            }
            int fillAlpha = isDarkTheme ? 28 : 22;
            float pad = s * 0.11f;
            float u = (s - pad * 2f) / 24f;
            if (categoryId >= 0) {
                int[] catTable = isDarkTheme ? DARK_CAT_HUES : LIGHT_CAT_HUES;
                int col = catTable[categoryId];
                drawCategoryVector(c, paint, path, rect, categoryId, ox + pad, oy + pad, u, col, fillAlpha);
                return;
            }
            int col = (iconId >= 0 && iconId < COUNT) ? hueOf(iconId, isDarkTheme) : tintOverride;
            drawStandardVector(c, paint, path, rect, iconId, ox + pad, oy + pad, u, col, fillAlpha);
        }
    }
}
