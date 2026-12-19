/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * All 69 standard KeePass IconIDs (0..68) + 16 category icons rendered strictly as crisp
 * 24x24 procedural Canvas/Path vectors (ZERO text-label badges, ZERO external PNG bloat).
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

    private static final int[] HUES = {
        0xFF0EA5E9, 0xFF38BDF8, 0xFFF59E0B, 0xFF818CF8, 0xFF94A3B8, 0xFF10B981, 0xFF14B8A6, 0xFFEAB308,
        0xFF3B82F6, 0xFF8B5CF6, 0xFF94A3B8, 0xFFEC4899, 0xFF0EA5E9, 0xFF06B6D4, 0xFFD946EF, 0xFF64748B,
        0xFF10B981, 0xFF3B82F6, 0xFF64748B, 0xFFEC4899, 0xFF94A3B8, 0xFF10B981, 0xFF0EA5E9, 0xFF3B82F6,
        0xFF8B5CF6, 0xFFD97706, 0xFF06B6D4, 0xFF10B981, 0xFFF43F5E, 0xFF0EA5E9, 0xFF10B981, 0xFF64748B,
        0xFFEC4899, 0xFF3B82F6, 0xFF8B5CF6, 0xFFF59E0B, 0xFFEAB308, 0xFF0EA5E9, 0xFF059669, 0xFFF59E0B,
        0xFF06B6D4, 0xFF8B5CF6, 0xFFF59E0B, 0xFFF43F5E, 0xFFEAB308, 0xFFEF4444, 0xFF3B82F6, 0xFFD97706,
        0xFF0EA5E9, 0xFF3B82F6, 0xFF10B981, 0xFF14B8A6, 0xFF6366F1, 0xFFF97316, 0xFF10B981, 0xFF64748B,
        0xFFEAB308, 0xFF0EA5E9, 0xFF64748B, 0xFFF59E0B, 0xFF10B981, 0xFFEAB308, 0xFF6366F1, 0xFF64748B,
        0xFF3B82F6, 0xFF06B6D4, 0xFF059669, 0xFF14B8A6, 0xFF475569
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

    public static final int[] CATEGORY_HUES = {
        0xFF8B5CF6, 0xFFEF4444, 0xFF0EA5E9, 0xFFEC4899,
        0xFF6366F1, 0xFFF43F5E, 0xFF0284C7, 0xFF14B8A6,
        0xFFF59E0B, 0xFFEAB308, 0xFFFB7185, 0xFF06B6D4,
        0xFF64748B, 0xFF10B981, 0xFFD97706, 0xFFF97316
    };

    private KeePassIcons() {}

    public static String nameOf(int id) {
        return (id >= 0 && id < NAMES.length) ? NAMES[id] : "Key";
    }

    public static int hueOf(int id) {
        return (id >= 0 && id < HUES.length) ? HUES[id] : 0xFF0EA5E9;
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
     * Renders a crisp transparent PNG for any bonus category vector so it stores cleanly inside KDBX CustomIcons.
     */
    public static byte[] renderCategoryPng(int catIndex, int sizePx) {
        int s = Math.max(48, Math.min(128, sizePx));
        Bitmap bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Path path = new Path();
        RectF r = new RectF();
        int col = CATEGORY_HUES[Math.max(0, Math.min(CATEGORY_COUNT - 1, catIndex))];
        drawTile(c, p, r, 0, 0, s, col);
        float pad = s * 0.19f;
        float u = (s - pad * 2f) / 24f;
        drawCategoryVector(c, p, path, r, catIndex, pad, pad, u, col);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
        bmp.recycle();
        return out.toByteArray();
    }

    private static void drawTile(Canvas c, Paint p, RectF rect, float ox, float oy, float s, int color) {
        float rad = s * 0.27f;
        rect.set(ox + 1.2f, oy + 1.2f, ox + s - 1.2f, oy + s - 1.2f);
        p.setStyle(Paint.Style.FILL);
        p.setColor(VaultTheme.withAlpha(color, 34));
        c.drawRoundRect(rect, rad, rad, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1.2f, s * 0.036f));
        p.setColor(VaultTheme.withAlpha(color, 130));
        c.drawRoundRect(rect, rad, rad, p);
    }

    private static void prepStroke(Paint p, int color, float u) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeWidth(Math.max(1.65f, 1.9f * u));
        p.setColor(color);
    }

    private static void drawStandardVector(Canvas c, Paint p, Path path, RectF r, int id,
                                           float ox, float oy, float u, int col) {
        path.reset();
        prepStroke(p, col, u);
        int fillSoft = VaultTheme.withAlpha(col, 48);

        switch (id) {
            case 0: // Key
                r.set(ox + 3.5f * u, oy + 9.5f * u, ox + 12.5f * u, oy + 18.5f * u);
                p.setStyle(Paint.Style.FILL); p.setColor(fillSoft); c.drawOval(r, p);
                prepStroke(p, col, u); c.drawOval(r, p);
                c.drawCircle(ox + 7.4f * u, oy + 14.5f * u, 1.1f * u, p);
                c.drawLine(ox + 11.2f * u, oy + 10.8f * u, ox + 20.5f * u, oy + 3.8f * u, p);
                c.drawLine(ox + 16.5f * u, oy + 6.8f * u, ox + 19.2f * u, oy + 9.5f * u, p);
                c.drawLine(ox + 19 * u, oy + 4.9f * u, ox + 21.4f * u, oy + 7.3f * u, p);
                break;
            case 1: // World / Globe
                p.setStyle(Paint.Style.FILL); p.setColor(fillSoft); c.drawCircle(ox + 12 * u, oy + 12 * u, 8.5f * u, p);
                prepStroke(p, col, u);
                c.drawCircle(ox + 12 * u, oy + 12 * u, 8.5f * u, p);
                r.set(ox + 8 * u, oy + 3.5f * u, ox + 16 * u, oy + 20.5f * u);
                c.drawOval(r, p);
                c.drawLine(ox + 3.8f * u, oy + 12 * u, ox + 20.2f * u, oy + 12 * u, p);
                c.drawLine(ox + 5.2f * u, oy + 7.5f * u, ox + 18.8f * u, oy + 7.5f * u, p);
                c.drawLine(ox + 5.2f * u, oy + 16.5f * u, ox + 18.8f * u, oy + 16.5f * u, p);
                break;
            case 2: // Warning Triangle
                path.moveTo(ox + 12 * u, oy + 3.8f * u);
                path.lineTo(ox + 21 * u, oy + 19.5f * u);
                path.lineTo(ox + 3 * u, oy + 19.5f * u);
                path.close();
                p.setStyle(Paint.Style.FILL); p.setColor(fillSoft); c.drawPath(path, p);
                prepStroke(p, col, u); c.drawPath(path, p);
                c.drawLine(ox + 12 * u, oy + 9.5f * u, ox + 12 * u, oy + 14f * u, p);
                p.setStyle(Paint.Style.FILL); c.drawCircle(ox + 12 * u, oy + 16.8f * u, 1.0f * u, p);
                break;
            case 3: // Server rack
                r.set(ox + 4 * u, oy + 4 * u, ox + 20 * u, oy + 10.5f * u);
                c.drawRoundRect(r, 2 * u, 2 * u, p);
                r.set(ox + 4 * u, oy + 13.5f * u, ox + 20 * u, oy + 20 * u);
                c.drawRoundRect(r, 2 * u, 2 * u, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(ox + 8 * u, oy + 7.25f * u, 1.1f * u, p);
                c.drawCircle(ox + 8 * u, oy + 16.75f * u, 1.1f * u, p);
                prepStroke(p, col, u);
                c.drawLine(ox + 12 * u, oy + 7.25f * u, ox + 17 * u, oy + 7.25f * u, p);
                c.drawLine(ox + 12 * u, oy + 16.75f * u, ox + 17 * u, oy + 16.75f * u, p);
                break;
            case 4: // Clipboard
                r.set(ox + 5 * u, oy + 5.5f * u, ox + 19 * u, oy + 20.5f * u);
                c.drawRoundRect(r, 2 * u, 2 * u, p);
                r.set(ox + 8.5f * u, oy + 3 * u, ox + 15.5f * u, oy + 7 * u);
                p.setStyle(Paint.Style.FILL); p.setColor(fillSoft); c.drawRoundRect(r, 1.2f * u, 1.2f * u, p);
                prepStroke(p, col, u); c.drawRoundRect(r, 1.2f * u, 1.2f * u, p);
                c.drawLine(ox + 8.5f * u, oy + 11.5f * u, ox + 15.5f * u, oy + 11.5f * u, p);
                c.drawLine(ox + 8.5f * u, oy + 15.5f * u, ox + 13.5f * u, oy + 15.5f * u, p);
                break;
            case 5: // Message / Paper Plane
                path.moveTo(ox + 3.5f * u, oy + 11.5f * u);
                path.lineTo(ox + 20.5f * u, oy + 4 * u);
                path.lineTo(ox + 16 * u, oy + 20 * u);
                path.lineTo(ox + 11.5f * u, oy + 13.5f * u);
                path.close();
                p.setStyle(Paint.Style.FILL); p.setColor(fillSoft); c.drawPath(path, p);
                prepStroke(p, col, u); c.drawPath(path, p);
                c.drawLine(ox + 11.5f * u, oy + 13.5f * u, ox + 20.5f * u, oy + 4 * u, p);
                break;
            case 6: // Certificate ribbon
            case 16:
                c.drawCircle(ox + 12 * u, oy + 9.5f * u, 5.5f * u, p);
                path.moveTo(ox + 9 * u, oy + 14.5f * u);
                path.lineTo(ox + 7.5f * u, oy + 20.5f * u);
                path.lineTo(ox + 12 * u, oy + 18.2f * u);
                path.lineTo(ox + 16.5f * u, oy + 20.5f * u);
                path.lineTo(ox + 15 * u, oy + 14.5f * u);
                c.drawPath(path, p);
                c.drawLine(ox + 9.8f * u, oy + 9.5f * u, ox + 11.4f * u, oy + 11.2f * u, p);
                c.drawLine(ox + 11.4f * u, oy + 11.2f * u, ox + 14.6f * u, oy + 7.8f * u, p);
                break;
            case 7: // Notepad
            case 44:
                r.set(ox + 5 * u, oy + 3.5f * u, ox + 19 * u, oy + 20.5f * u);
                p.setStyle(Paint.Style.FILL); p.setColor(fillSoft); c.drawRoundRect(r, 2 * u, 2 * u, p);
                prepStroke(p, col, u); c.drawRoundRect(r, 2 * u, 2 * u, p);
                c.drawLine(ox + 8.5f * u, oy + 8.5f * u, ox + 15.5f * u, oy + 8.5f * u, p);
                c.drawLine(ox + 8.5f * u, oy + 12.2f * u, ox + 15.5f * u, oy + 12.2f * u, p);
                c.drawLine(ox + 8.5f * u, oy + 16f * u, ox + 12.8f * u, oy + 16f * u, p);
                break;
            case 8: // Network / Socket
                c.drawCircle(ox + 12 * u, oy + 5.5f * u, 2.2f * u, p);
                c.drawCircle(ox + 6 * u, oy + 18 * u, 2.2f * u, p);
                c.drawCircle(ox + 18 * u, oy + 18 * u, 2.2f * u, p);
                c.drawLine(ox + 12 * u, oy + 7.7f * u, ox + 12 * u, oy + 12.5f * u, p);
                c.drawLine(ox + 6 * u, oy + 12.5f * u, ox + 18 * u, oy + 12.5f * u, p);
                c.drawLine(ox + 6 * u, oy + 12.5f * u, ox + 6 * u, oy + 15.8f * u, p);
                c.drawLine(ox + 18 * u, oy + 12.5f * u, ox + 18 * u, oy + 15.8f * u, p);
                break;
            case 9: // Identity badge
            case 67:
                r.set(ox + 3 * u, oy + 6 * u, ox + 21 * u, oy + 18.5f * u);
                c.drawRoundRect(r, 2.2f * u, 2.2f * u, p);
                c.drawCircle(ox + 8.5f * u, oy + 10.6f * u, 2.0f * u, p);
                r.set(ox + 5.8f * u, oy + 13.5f * u, ox + 11.2f * u, oy + 17.5f * u);
                c.drawArc(r, 180, 180, false, p);
                c.drawLine(ox + 13.5f * u, oy + 10.2f * u, ox + 18.2f * u, oy + 10.2f * u, p);
                c.drawLine(ox + 13.5f * u, oy + 13.8f * u, ox + 17.2f * u, oy + 13.8f * u, p);
                break;
            case 10: // Document / Paper
                path.moveTo(ox + 6 * u, oy + 3.5f * u);
                path.lineTo(ox + 14.5f * u, oy + 3.5f * u);
                path.lineTo(ox + 18.5f * u, oy + 7.5f * u);
                path.lineTo(ox + 18.5f * u, oy + 20.5f * u);
                path.lineTo(ox + 6 * u, oy + 20.5f * u);
                path.close();
                c.drawPath(path, p);
                path.reset();
                path.moveTo(ox + 14 * u, oy + 3.5f * u);
                path.lineTo(ox + 14 * u, oy + 8 * u);
                path.lineTo(ox + 18.5f * u, oy + 8 * u);
                c.drawPath(path, p);
                c.drawLine(ox + 9 * u, oy + 12.5f * u, ox + 15.5f * u, oy + 12.5f * u, p);
                c.drawLine(ox + 9 * u, oy + 16 * u, ox + 15.5f * u, oy + 16 * u, p);
                break;
            case 11: // Camera
                r.set(ox + 3.5f * u, oy + 7.5f * u, ox + 20.5f * u, oy + 18.8f * u);
                c.drawRoundRect(r, 2.2f * u, 2.2f * u, p);
                path.moveTo(ox + 8 * u, oy + 7.5f * u);
                path.lineTo(ox + 9.5f * u, oy + 4.8f * u);
                path.lineTo(ox + 14.5f * u, oy + 4.8f * u);
                path.lineTo(ox + 16 * u, oy + 7.5f * u);
                c.drawPath(path, p);
                c.drawCircle(ox + 12 * u, oy + 13.1f * u, 3.1f * u, p);
                break;
            case 12: // Wi-Fi
                r.set(ox + 3 * u, oy + 5.5f * u, ox + 21 * u, oy + 23.5f * u);
                c.drawArc(r, 225, 90, false, p);
                r.set(ox + 6.5f * u, oy + 9 * u, ox + 17.5f * u, oy + 20 * u);
                c.drawArc(r, 225, 90, false, p);
                r.set(ox + 9.6f * u, oy + 12.5f * u, ox + 14.4f * u, oy + 17.3f * u);
                c.drawArc(r, 225, 90, false, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(ox + 12 * u, oy + 18.2f * u, 1.35f * u, p);
                break;
            case 13: // Keystore
                c.drawCircle(ox + 12 * u, oy + 12 * u, 8.2f * u, p);
                c.drawCircle(ox + 12 * u, oy + 10.2f * u, 2.3f * u, p);
                c.drawLine(ox + 12 * u, oy + 12.5f * u, ox + 12 * u, oy + 17.2f * u, p);
                c.drawLine(ox + 12 * u, oy + 15.5f * u, ox + 14.3f * u, oy + 15.5f * u, p);
                break;
            case 14: // Color Palette
                c.drawCircle(ox + 12 * u, oy + 12 * u, 8.5f * u, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(ox + 8.8f * u, oy + 9.2f * u, 1.4f * u, p);
                c.drawCircle(ox + 14.6f * u, oy + 8.5f * u, 1.4f * u, p);
                c.drawCircle(ox + 8.2f * u, oy + 14.3f * u, 1.4f * u, p);
                c.drawCircle(ox + 14.8f * u, oy + 14.6f * u, 1.9f * u, p);
                break;
            case 15: // Scanner / QR
                path.moveTo(ox + 4 * u, oy + 8.5f * u); path.lineTo(ox + 4 * u, oy + 4 * u); path.lineTo(ox + 8.5f * u, oy + 4 * u);
                path.moveTo(ox + 15.5f * u, oy + 4 * u); path.lineTo(ox + 20 * u, oy + 4 * u); path.lineTo(ox + 20 * u, oy + 8.5f * u);
                path.moveTo(ox + 4 * u, oy + 15.5f * u); path.lineTo(ox + 4 * u, oy + 20 * u); path.lineTo(ox + 8.5f * u, oy + 20 * u);
                path.moveTo(ox + 15.5f * u, oy + 20 * u); path.lineTo(ox + 20 * u, oy + 20 * u); path.lineTo(ox + 20 * u, oy + 15.5f * u);
                c.drawPath(path, p);
                c.drawLine(ox + 5.5f * u, oy + 12 * u, ox + 18.5f * u, oy + 12 * u, p);
                break;
            case 17: // Drive / HDD
                r.set(ox + 3.5f * u, oy + 7.5f * u, ox + 20.5f * u, oy + 18.5f * u);
                c.drawRoundRect(r, 2.5f * u, 2.5f * u, p);
                c.drawLine(ox + 4 * u, oy + 13.5f * u, ox + 20 * u, oy + 13.5f * u, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(ox + 16.8f * u, oy + 16 * u, 1.0f * u, p);
                break;
            case 18: // Disk / Floppy
                path.moveTo(ox + 4.5f * u, oy + 4 * u);
                path.lineTo(ox + 16.5f * u, oy + 4 * u);
                path.lineTo(ox + 19.5f * u, oy + 7 * u);
                path.lineTo(ox + 19.5f * u, oy + 20 * u);
                path.lineTo(ox + 4.5f * u, oy + 20 * u);
                path.close();
                c.drawPath(path, p);
                r.set(ox + 8 * u, oy + 4 * u, ox + 15 * u, oy + 9.5f * u); c.drawRect(r, p);
                r.set(ox + 7.5f * u, oy + 13 * u, ox + 16.5f * u, oy + 20 * u); c.drawRect(r, p);
                break;
            case 19: // E-Mail envelope
                r.set(ox + 3.2f * u, oy + 6 * u, ox + 20.8f * u, oy + 18.5f * u);
                p.setStyle(Paint.Style.FILL); p.setColor(fillSoft); c.drawRoundRect(r, 2 * u, 2 * u, p);
                prepStroke(p, col, u); c.drawRoundRect(r, 2 * u, 2 * u, p);
                path.moveTo(ox + 4 * u, oy + 7 * u);
                path.lineTo(ox + 12 * u, oy + 13 * u);
                path.lineTo(ox + 20 * u, oy + 7 * u);
                c.drawPath(path, p);
                break;
            case 20: // Settings gear
                c.drawCircle(ox + 12 * u, oy + 12 * u, 3.6f * u, p);
                for (int i = 0; i < 8; i++) {
                    double a = i * Math.PI / 4.0;
                    c.drawLine(ox + (float) (12 + Math.cos(a) * 6.2) * u, oy + (float) (12 + Math.sin(a) * 6.2) * u,
                            ox + (float) (12 + Math.cos(a) * 9.1) * u, oy + (float) (12 + Math.sin(a) * 9.1) * u, p);
                }
                break;
            case 21: // Check circle
                p.setStyle(Paint.Style.FILL); p.setColor(fillSoft); c.drawCircle(ox + 12 * u, oy + 12 * u, 8.5f * u, p);
                prepStroke(p, col, u); c.drawCircle(ox + 12 * u, oy + 12 * u, 8.5f * u, p);
                path.moveTo(ox + 8 * u, oy + 12.4f * u);
                path.lineTo(ox + 10.9f * u, oy + 15.3f * u);
                path.lineTo(ox + 16.5f * u, oy + 9 * u);
                c.drawPath(path, p);
                break;
            case 22: // Chat bubble
                path.moveTo(ox + 4 * u, oy + 5.5f * u);
                path.lineTo(ox + 20 * u, oy + 5.5f * u);
                path.lineTo(ox + 20 * u, oy + 16 * u);
                path.lineTo(ox + 10 * u, oy + 16 * u);
                path.lineTo(ox + 5.5f * u, oy + 20 * u);
                path.lineTo(ox + 5.5f * u, oy + 16 * u);
                path.lineTo(ox + 4 * u, oy + 16 * u);
                path.close();
                c.drawPath(path, p);
                c.drawLine(ox + 8 * u, oy + 9.5f * u, ox + 16 * u, oy + 9.5f * u, p);
                c.drawLine(ox + 8 * u, oy + 12.6f * u, ox + 13.5f * u, oy + 12.6f * u, p);
                break;
            case 23: // Monitor
                r.set(ox + 3 * u, oy + 4.5f * u, ox + 21 * u, oy + 15.8f * u);
                c.drawRoundRect(r, 2 * u, 2 * u, p);
                c.drawLine(ox + 12 * u, oy + 15.8f * u, ox + 12 * u, oy + 19.5f * u, p);
                c.drawLine(ox + 7.5f * u, oy + 19.5f * u, ox + 16.5f * u, oy + 19.5f * u, p);
                break;
            case 24: // Sound / Speaker
                path.moveTo(ox + 4.5f * u, oy + 9.5f * u);
                path.lineTo(ox + 8.5f * u, oy + 9.5f * u);
                path.lineTo(ox + 13 * u, oy + 5.5f * u);
                path.lineTo(ox + 13 * u, oy + 18.5f * u);
                path.lineTo(ox + 8.5f * u, oy + 14.5f * u);
                path.lineTo(ox + 4.5f * u, oy + 14.5f * u);
                path.close();
                c.drawPath(path, p);
                r.set(ox + 13 * u, oy + 8.5f * u, ox + 17.8f * u, oy + 15.5f * u);
                c.drawArc(r, -60, 120, false, p);
                r.set(ox + 14 * u, oy + 5.8f * u, ox + 21 * u, oy + 18.2f * u);
                c.drawArc(r, -60, 120, false, p);
                break;
            case 25: // Archive box
            case 47:
                r.set(ox + 3.5f * u, oy + 4.5f * u, ox + 20.5f * u, oy + 8.5f * u);
                c.drawRoundRect(r, 1.3f * u, 1.3f * u, p);
                r.set(ox + 4.8f * u, oy + 8.5f * u, ox + 19.2f * u, oy + 19.5f * u);
                c.drawRect(r, p);
                c.drawLine(ox + 9.5f * u, oy + 12.8f * u, ox + 14.5f * u, oy + 12.8f * u, p);
                break;
            case 26: // Shield
                path.moveTo(ox + 12 * u, oy + 3.2f * u);
                path.lineTo(ox + 20 * u, oy + 6.5f * u);
                path.lineTo(ox + 19 * u, oy + 14 * u);
                path.quadTo(ox + 16 * u, oy + 18.8f * u, ox + 12 * u, oy + 21.2f * u);
                path.quadTo(ox + 8 * u, oy + 18.8f * u, ox + 5 * u, oy + 14 * u);
                path.lineTo(ox + 4 * u, oy + 6.5f * u);
                path.close();
                p.setStyle(Paint.Style.FILL); p.setColor(fillSoft); c.drawPath(path, p);
                prepStroke(p, col, u); c.drawPath(path, p);
                c.drawLine(ox + 9.5f * u, oy + 12.2f * u, ox + 11.4f * u, oy + 14.2f * u, p);
                c.drawLine(ox + 11.4f * u, oy + 14.2f * u, ox + 15.2f * u, oy + 10 * u, p);
                break;
            case 27: // User
                c.drawCircle(ox + 12 * u, oy + 8 * u, 3.8f * u, p);
                r.set(ox + 4.5f * u, oy + 13.8f * u, ox + 19.5f * u, oy + 24.5f * u);
                c.drawArc(r, 180, 180, false, p);
                break;
            case 28: // Map Pin
                path.moveTo(ox + 12 * u, oy + 21 * u);
                path.quadTo(ox + 5.2f * u, oy + 14.2f * u, ox + 5.2f * u, oy + 9.8f * u);
                r.set(ox + 5.2f * u, oy + 3 * u, ox + 18.8f * u, oy + 16.6f * u);
                path.arcTo(r, 180, 180, false);
                path.quadTo(ox + 18.8f * u, oy + 14.2f * u, ox + 12 * u, oy + 21 * u);
                p.setStyle(Paint.Style.FILL); p.setColor(fillSoft); c.drawPath(path, p);
                prepStroke(p, col, u); c.drawPath(path, p);
                c.drawCircle(ox + 12 * u, oy + 9.8f * u, 2.3f * u, p);
                break;
            case 29: // Lock
                r.set(ox + 5 * u, oy + 11 * u, ox + 19 * u, oy + 20.8f * u);
                p.setStyle(Paint.Style.FILL); p.setColor(fillSoft); c.drawRoundRect(r, 2.5f * u, 2.5f * u, p);
                prepStroke(p, col, u); c.drawRoundRect(r, 2.5f * u, 2.5f * u, p);
                r.set(ox + 8 * u, oy + 4 * u, ox + 16 * u, oy + 13.5f * u);
                c.drawArc(r, 180, 180, false, p);
                c.drawLine(ox + 8 * u, oy + 8.8f * u, ox + 8 * u, oy + 11 * u, p);
                c.drawLine(ox + 16 * u, oy + 8.8f * u, ox + 16 * u, oy + 11 * u, p);
                p.setStyle(Paint.Style.FILL); c.drawCircle(ox + 12 * u, oy + 15.8f * u, 1.3f * u, p);
                break;
            case 30: // Terminal
            case 54:
                r.set(ox + 3.2f * u, oy + 5 * u, ox + 20.8f * u, oy + 19 * u);
                c.drawRoundRect(r, 2.3f * u, 2.3f * u, p);
                path.moveTo(ox + 7 * u, oy + 9 * u);
                path.lineTo(ox + 10.5f * u, oy + 12 * u);
                path.lineTo(ox + 7 * u, oy + 15 * u);
                c.drawPath(path, p);
                c.drawLine(ox + 12.2f * u, oy + 15 * u, ox + 17 * u, oy + 15 * u, p);
                break;
            case 31: // Printer
                r.set(ox + 4 * u, oy + 9 * u, ox + 20 * u, oy + 16.5f * u);
                c.drawRoundRect(r, 2 * u, 2 * u, p);
                r.set(ox + 7 * u, oy + 4 * u, ox + 17 * u, oy + 9 * u); c.drawRect(r, p);
                r.set(ox + 7 * u, oy + 14 * u, ox + 17 * u, oy + 20 * u);
                p.setStyle(Paint.Style.FILL); p.setColor(fillSoft); c.drawRect(r, p);
                prepStroke(p, col, u); c.drawRect(r, p);
                break;
            case 32: // Image
                r.set(ox + 3.5f * u, oy + 5 * u, ox + 20.5f * u, oy + 19 * u);
                c.drawRoundRect(r, 2.2f * u, 2.2f * u, p);
                c.drawCircle(ox + 8.5f * u, oy + 9.5f * u, 1.5f * u, p);
                path.moveTo(ox + 4.5f * u, oy + 17.5f * u);
                path.lineTo(ox + 9.5f * u, oy + 12.5f * u);
                path.lineTo(ox + 13.5f * u, oy + 16f * u);
                path.lineTo(ox + 16.5f * u, oy + 13 * u);
                path.lineTo(ox + 19.5f * u, oy + 17 * u);
                c.drawPath(path, p);
                break;
            case 33: // Search
                c.drawCircle(ox + 10.5f * u, oy + 10.5f * u, 6.2f * u, p);
                c.drawLine(ox + 15 * u, oy + 15 * u, ox + 20.2f * u, oy + 20.2f * u, p);
                break;
            case 34: // Sliders / Config
                c.drawLine(ox + 4 * u, oy + 7.5f * u, ox + 20 * u, oy + 7.5f * u, p);
                c.drawLine(ox + 4 * u, oy + 12 * u, ox + 20 * u, oy + 12 * u, p);
                c.drawLine(ox + 4 * u, oy + 16.5f * u, ox + 20 * u, oy + 16.5f * u, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(ox + 9 * u, oy + 7.5f * u, 2.0f * u, p);
                c.drawCircle(ox + 15.5f * u, oy + 12 * u, 2.0f * u, p);
                c.drawCircle(ox + 11 * u, oy + 16.5f * u, 2.0f * u, p);
                break;
            case 35: // Package Cube
                path.moveTo(ox + 12 * u, oy + 3.5f * u);
                path.lineTo(ox + 20 * u, oy + 7.5f * u);
                path.lineTo(ox + 20 * u, oy + 16.5f * u);
                path.lineTo(ox + 12 * u, oy + 20.5f * u);
                path.lineTo(ox + 4 * u, oy + 16.5f * u);
                path.lineTo(ox + 4 * u, oy + 7.5f * u);
                path.close();
                p.setStyle(Paint.Style.FILL); p.setColor(fillSoft); c.drawPath(path, p);
                prepStroke(p, col, u); c.drawPath(path, p);
                c.drawLine(ox + 4 * u, oy + 7.5f * u, ox + 12 * u, oy + 11.5f * u, p);
                c.drawLine(ox + 20 * u, oy + 7.5f * u, ox + 12 * u, oy + 11.5f * u, p);
                c.drawLine(ox + 12 * u, oy + 11.5f * u, ox + 12 * u, oy + 20.5f * u, p);
                break;
            case 36: // Zip Archive
                r.set(ox + 5 * u, oy + 3.5f * u, ox + 19 * u, oy + 20.5f * u);
                c.drawRoundRect(r, 2.2f * u, 2.2f * u, p);
                for (int i = 0; i < 4; i++) {
                    float y = oy + (6.5f + i * 2.4f) * u;
                    c.drawLine(ox + (i % 2 == 0 ? 10 : 12) * u, y, ox + (i % 2 == 0 ? 12 : 14) * u, y, p);
                }
                r.set(ox + 10 * u, oy + 15.5f * u, ox + 14 * u, oy + 18.8f * u);
                c.drawRoundRect(r, 1f * u, 1f * u, p);
                break;
            case 37: // Credit Card
                r.set(ox + 3 * u, oy + 6 * u, ox + 21 * u, oy + 18.5f * u);
                p.setStyle(Paint.Style.FILL); p.setColor(fillSoft); c.drawRoundRect(r, 2.5f * u, 2.5f * u, p);
                prepStroke(p, col, u); c.drawRoundRect(r, 2.5f * u, 2.5f * u, p);
                c.drawLine(ox + 3.2f * u, oy + 10 * u, ox + 20.8f * u, oy + 10 * u, p);
                c.drawLine(ox + 6.5f * u, oy + 14.8f * u, ox + 11.5f * u, oy + 14.8f * u, p);
                break;
            case 38: // Bank
                path.moveTo(ox + 3 * u, oy + 9 * u);
                path.lineTo(ox + 12 * u, oy + 3.8f * u);
                path.lineTo(ox + 21 * u, oy + 9 * u);
                path.close();
                p.setStyle(Paint.Style.FILL); p.setColor(fillSoft); c.drawPath(path, p);
                prepStroke(p, col, u); c.drawPath(path, p);
                c.drawLine(ox + 6 * u, oy + 9 * u, ox + 6 * u, oy + 17.5f * u, p);
                c.drawLine(ox + 10 * u, oy + 9 * u, ox + 10 * u, oy + 17.5f * u, p);
                c.drawLine(ox + 14 * u, oy + 9 * u, ox + 14 * u, oy + 17.5f * u, p);
                c.drawLine(ox + 18 * u, oy + 9 * u, ox + 18 * u, oy + 17.5f * u, p);
                c.drawLine(ox + 3.5f * u, oy + 19.2f * u, ox + 20.5f * u, oy + 19.2f * u, p);
                break;
            case 39: // Clock
            case 55:
                c.drawCircle(ox + 12 * u, oy + 12 * u, 8.5f * u, p);
                c.drawLine(ox + 12 * u, oy + 7.2f * u, ox + 12 * u, oy + 12 * u, p);
                c.drawLine(ox + 12 * u, oy + 12 * u, ox + 16 * u, oy + 14.2f * u, p);
                break;
            case 40: // Graduation Cap (Study)
                path.moveTo(ox + 2.5f * u, oy + 10 * u);
                path.lineTo(ox + 12 * u, oy + 5 * u);
                path.lineTo(ox + 21.5f * u, oy + 10 * u);
                path.lineTo(ox + 12 * u, oy + 15 * u);
                path.close();
                p.setStyle(Paint.Style.FILL); p.setColor(fillSoft); c.drawPath(path, p);
                prepStroke(p, col, u); c.drawPath(path, p);
                path.reset();
                path.moveTo(ox + 6.5f * u, oy + 12.5f * u);
                path.lineTo(ox + 6.5f * u, oy + 17f * u);
                path.quadTo(ox + 12 * u, oy + 20.2f * u, ox + 17.5f * u, oy + 17f * u);
                path.lineTo(ox + 17.5f * u, oy + 12.5f * u);
                c.drawPath(path, p);
                c.drawLine(ox + 20.5f * u, oy + 10.5f * u, ox + 20.5f * u, oy + 17.5f * u, p);
                break;
            case 41: // Gamepad
                drawCategoryVector(c, p, path, r, 0, ox, oy, u, col);
                break;
            case 42: // Lightning Flash
                path.moveTo(ox + 13.5f * u, oy + 3.2f * u);
                path.lineTo(ox + 5.5f * u, oy + 13 * u);
                path.lineTo(ox + 11.5f * u, oy + 13 * u);
                path.lineTo(ox + 10.2f * u, oy + 20.8f * u);
                path.lineTo(ox + 18.5f * u, oy + 10.8f * u);
                path.lineTo(ox + 12.5f * u, oy + 10.8f * u);
                path.close();
                p.setStyle(Paint.Style.FILL); p.setColor(fillSoft); c.drawPath(path, p);
                prepStroke(p, col, u); c.drawPath(path, p);
                break;
            case 43: // Recycle Bin
                c.drawLine(ox + 5 * u, oy + 7.2f * u, ox + 19 * u, oy + 7.2f * u, p);
                c.drawLine(ox + 9.2f * u, oy + 4.5f * u, ox + 14.8f * u, oy + 4.5f * u, p);
                path.moveTo(ox + 6.8f * u, oy + 7.2f * u);
                path.lineTo(ox + 8 * u, oy + 20 * u);
                path.lineTo(ox + 16 * u, oy + 20 * u);
                path.lineTo(ox + 17.2f * u, oy + 7.2f * u);
                c.drawPath(path, p);
                c.drawLine(ox + 10.5f * u, oy + 11 * u, ox + 10.5f * u, oy + 16.8f * u, p);
                c.drawLine(ox + 13.5f * u, oy + 11 * u, ox + 13.5f * u, oy + 16.8f * u, p);
                break;
            case 45: // Cancel X
                c.drawCircle(ox + 12 * u, oy + 12 * u, 8.5f * u, p);
                c.drawLine(ox + 8.5f * u, oy + 8.5f * u, ox + 15.5f * u, oy + 15.5f * u, p);
                c.drawLine(ox + 15.5f * u, oy + 8.5f * u, ox + 8.5f * u, oy + 15.5f * u, p);
                break;
            case 46: // Help Question
                c.drawCircle(ox + 12 * u, oy + 12 * u, 8.5f * u, p);
                r.set(ox + 9.2f * u, oy + 6.8f * u, ox + 14.8f * u, oy + 11.8f * u);
                c.drawArc(r, 190, 225, false, p);
                c.drawLine(ox + 12 * u, oy + 11.8f * u, ox + 12 * u, oy + 13.8f * u, p);
                p.setStyle(Paint.Style.FILL); c.drawCircle(ox + 12 * u, oy + 16.8f * u, 1.05f * u, p);
                break;
            case 48: // Folder
            case 63:
                path.moveTo(ox + 3 * u, oy + 6.5f * u);
                path.lineTo(ox + 9.5f * u, oy + 6.5f * u);
                path.lineTo(ox + 12 * u, oy + 9.2f * u);
                path.lineTo(ox + 21 * u, oy + 9.2f * u);
                path.lineTo(ox + 21 * u, oy + 18.8f * u);
                path.lineTo(ox + 3 * u, oy + 18.8f * u);
                path.close();
                p.setStyle(Paint.Style.FILL); p.setColor(fillSoft); c.drawPath(path, p);
                prepStroke(p, col, u); c.drawPath(path, p);
                break;
            case 49: // Folder Open
                path.moveTo(ox + 3.2f * u, oy + 18.5f * u);
                path.lineTo(ox + 3.2f * u, oy + 6.5f * u);
                path.lineTo(ox + 9.5f * u, oy + 6.5f * u);
                path.lineTo(ox + 11.5f * u, oy + 9 * u);
                path.lineTo(ox + 19.5f * u, oy + 9 * u);
                c.drawPath(path, p);
                path.reset();
                path.moveTo(ox + 3.2f * u, oy + 18.5f * u);
                path.lineTo(ox + 6 * u, oy + 11.8f * u);
                path.lineTo(ox + 21 * u, oy + 11.8f * u);
                path.lineTo(ox + 18.5f * u, oy + 18.5f * u);
                path.close();
                p.setStyle(Paint.Style.FILL); p.setColor(fillSoft); c.drawPath(path, p);
                prepStroke(p, col, u); c.drawPath(path, p);
                break;
            case 50: // Database cylinders
                r.set(ox + 4.5f * u, oy + 4 * u, ox + 19.5f * u, oy + 9 * u);
                p.setStyle(Paint.Style.FILL); p.setColor(fillSoft); c.drawOval(r, p);
                prepStroke(p, col, u); c.drawOval(r, p);
                c.drawLine(ox + 4.5f * u, oy + 6.5f * u, ox + 4.5f * u, oy + 17.5f * u, p);
                c.drawLine(ox + 19.5f * u, oy + 6.5f * u, ox + 19.5f * u, oy + 17.5f * u, p);
                r.set(ox + 4.5f * u, oy + 9.5f * u, ox + 19.5f * u, oy + 14.5f * u); c.drawArc(r, 0, 180, false, p);
                r.set(ox + 4.5f * u, oy + 15 * u, ox + 19.5f * u, oy + 20 * u); c.drawArc(r, 0, 180, false, p);
                break;
            case 51: // Unlock
                r.set(ox + 5 * u, oy + 11 * u, ox + 19 * u, oy + 20.5f * u);
                c.drawRoundRect(r, 2.5f * u, 2.5f * u, p);
                r.set(ox + 8 * u, oy + 3.5f * u, ox + 16 * u, oy + 13f * u);
                c.drawArc(r, 180, 150, false, p);
                c.drawLine(ox + 8 * u, oy + 8.5f * u, ox + 8 * u, oy + 11 * u, p);
                break;
            case 52: // Refresh
                r.set(ox + 4.5f * u, oy + 4.5f * u, ox + 19.5f * u, oy + 19.5f * u);
                c.drawArc(r, -65, 145, false, p);
                c.drawArc(r, 115, 145, false, p);
                c.drawLine(ox + 15.5f * u, oy + 5 * u, ox + 19 * u, oy + 6 * u, p);
                c.drawLine(ox + 19 * u, oy + 6 * u, ox + 18 * u, oy + 2.8f * u, p);
                c.drawLine(ox + 8.5f * u, oy + 19 * u, ox + 5 * u, oy + 18 * u, p);
                c.drawLine(ox + 5 * u, oy + 18 * u, ox + 6 * u, oy + 21.2f * u, p);
                break;
            case 53: // Template Grid
                r.set(ox + 4 * u, oy + 4 * u, ox + 10.5f * u, oy + 10.5f * u); c.drawRoundRect(r, 1.5f * u, 1.5f * u, p);
                r.set(ox + 13.5f * u, oy + 4 * u, ox + 20 * u, oy + 10.5f * u); c.drawRoundRect(r, 1.5f * u, 1.5f * u, p);
                r.set(ox + 4 * u, oy + 13.5f * u, ox + 10.5f * u, oy + 20 * u); c.drawRoundRect(r, 1.5f * u, 1.5f * u, p);
                r.set(ox + 13.5f * u, oy + 13.5f * u, ox + 20 * u, oy + 20 * u);
                p.setStyle(Paint.Style.FILL); p.setColor(fillSoft); c.drawRoundRect(r, 1.5f * u, 1.5f * u, p);
                prepStroke(p, col, u); c.drawRoundRect(r, 1.5f * u, 1.5f * u, p);
                break;
            case 56: // Star Folder
                path.moveTo(ox + 3 * u, oy + 6.5f * u);
                path.lineTo(ox + 9.5f * u, oy + 6.5f * u);
                path.lineTo(ox + 12 * u, oy + 9.2f * u);
                path.lineTo(ox + 21 * u, oy + 9.2f * u);
                path.lineTo(ox + 21 * u, oy + 19 * u);
                path.lineTo(ox + 3 * u, oy + 19 * u);
                path.close();
                c.drawPath(path, p);
                drawStar(c, p, path, ox + 12 * u, oy + 14 * u, 3.6f * u, 1.6f * u, true, col);
                break;
            case 57: // List
                for (int i = 0; i < 3; i++) {
                    float y = oy + (7 + i * 5) * u;
                    p.setStyle(Paint.Style.FILL); c.drawCircle(ox + 6 * u, y, 1.2f * u, p);
                    prepStroke(p, col, u); c.drawLine(ox + 10 * u, y, ox + 19.5f * u, y, p);
                }
                break;
            case 58: // Wrench Tools
            case 59:
                c.drawLine(ox + 6 * u, oy + 18 * u, ox + 16 * u, oy + 8 * u, p);
                r.set(ox + 13.5f * u, oy + 3.5f * u, ox + 20.5f * u, oy + 10.5f * u);
                c.drawArc(r, 140, 260, false, p);
                c.drawCircle(ox + 6.5f * u, oy + 17.5f * u, 2.2f * u, p);
                break;
            case 60: // Home
                path.moveTo(ox + 3.5f * u, oy + 11.5f * u);
                path.lineTo(ox + 12 * u, oy + 4 * u);
                path.lineTo(ox + 20.5f * u, oy + 11.5f * u);
                c.drawPath(path, p);
                path.reset();
                path.moveTo(ox + 6 * u, oy + 10.5f * u);
                path.lineTo(ox + 6 * u, oy + 19.8f * u);
                path.lineTo(ox + 18 * u, oy + 19.8f * u);
                path.lineTo(ox + 18 * u, oy + 10.5f * u);
                c.drawPath(path, p);
                r.set(ox + 10 * u, oy + 13.5f * u, ox + 14 * u, oy + 19.8f * u);
                c.drawRect(r, p);
                break;
            case 61: // Star
                drawStar(c, p, path, ox + 12 * u, oy + 12 * u, 8.5f * u, 3.8f * u, true, col);
                break;
            case 62: // Penguin / Tux mascot silhouette
                r.set(ox + 6.2f * u, oy + 3.5f * u, ox + 17.8f * u, oy + 19.5f * u);
                p.setStyle(Paint.Style.FILL); p.setColor(fillSoft); c.drawOval(r, p);
                prepStroke(p, col, u); c.drawOval(r, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(ox + 10 * u, oy + 8.5f * u, 1.0f * u, p);
                c.drawCircle(ox + 14 * u, oy + 8.5f * u, 1.0f * u, p);
                prepStroke(p, col, u);
                path.moveTo(ox + 10.5f * u, oy + 11 * u);
                path.lineTo(ox + 12 * u, oy + 12.8f * u);
                path.lineTo(ox + 13.5f * u, oy + 11 * u);
                c.drawPath(path, p);
                c.drawLine(ox + 7.5f * u, oy + 20 * u, ox + 10.2f * u, oy + 20 * u, p);
                c.drawLine(ox + 13.8f * u, oy + 20 * u, ox + 16.5f * u, oy + 20 * u, p);
                break;
            case 64: // Dual Nodes
                c.drawCircle(ox + 8.5f * u, oy + 12 * u, 4.5f * u, p);
                c.drawCircle(ox + 15.5f * u, oy + 12 * u, 4.5f * u, p);
                break;
            case 65: // CPU Chip
                r.set(ox + 7 * u, oy + 7 * u, ox + 17 * u, oy + 17 * u);
                p.setStyle(Paint.Style.FILL); p.setColor(fillSoft); c.drawRoundRect(r, 1.8f * u, 1.8f * u, p);
                prepStroke(p, col, u); c.drawRoundRect(r, 1.8f * u, 1.8f * u, p);
                r.set(ox + 10 * u, oy + 10 * u, ox + 14 * u, oy + 14 * u); c.drawRect(r, p);
                for (int i = 0; i < 3; i++) {
                    float d = (9 + i * 3) * u;
                    c.drawLine(ox + d, oy + 4 * u, ox + d, oy + 7 * u, p);
                    c.drawLine(ox + d, oy + 17 * u, ox + d, oy + 20 * u, p);
                    c.drawLine(ox + 4 * u, oy + d, ox + 7 * u, oy + d, p);
                    c.drawLine(ox + 17 * u, oy + d, ox + 20 * u, oy + d, p);
                }
                break;
            case 66: // Money / Coin
                p.setStyle(Paint.Style.FILL); p.setColor(fillSoft); c.drawCircle(ox + 12 * u, oy + 12 * u, 8.5f * u, p);
                prepStroke(p, col, u); c.drawCircle(ox + 12 * u, oy + 12 * u, 8.5f * u, p);
                c.drawLine(ox + 12 * u, oy + 6.5f * u, ox + 12 * u, oy + 17.5f * u, p);
                path.moveTo(ox + 14.8f * u, oy + 8.8f * u);
                path.quadTo(ox + 9.5f * u, oy + 7.6f * u, ox + 9.5f * u, oy + 10.5f * u);
                path.quadTo(ox + 14.8f * u, oy + 12.2f * u, ox + 14.8f * u, oy + 14.2f * u);
                path.quadTo(ox + 12 * u, oy + 16.4f * u, ox + 9.2f * u, oy + 15.1f * u);
                c.drawPath(path, p);
                break;
            case 68: // Vault Safe
            default:
                r.set(ox + 4 * u, oy + 4 * u, ox + 20 * u, oy + 20 * u);
                p.setStyle(Paint.Style.FILL); p.setColor(fillSoft); c.drawRoundRect(r, 3 * u, 3 * u, p);
                prepStroke(p, col, u); c.drawRoundRect(r, 3 * u, 3 * u, p);
                c.drawCircle(ox + 12 * u, oy + 12 * u, 4.2f * u, p);
                for (int i = 0; i < 4; i++) {
                    double a = i * Math.PI / 2.0 + Math.PI / 4.0;
                    c.drawLine(ox + (float) (12 + Math.cos(a) * 1.4) * u, oy + (float) (12 + Math.sin(a) * 1.4) * u,
                            ox + (float) (12 + Math.cos(a) * 4.2) * u, oy + (float) (12 + Math.sin(a) * 4.2) * u, p);
                }
                break;
        }
    }

    private static void drawCategoryVector(Canvas c, Paint p, Path path, RectF r, int cat,
                                           float ox, float oy, float u, int col) {
        path.reset();
        prepStroke(p, col, u);
        int fillSoft = VaultTheme.withAlpha(col, 48);
        switch (cat) {
            case 0: // Games (Controller)
                r.set(ox + 2.5f * u, oy + 7.5f * u, ox + 21.5f * u, oy + 17.8f * u);
                p.setStyle(Paint.Style.FILL); p.setColor(fillSoft); c.drawRoundRect(r, 5 * u, 5 * u, p);
                prepStroke(p, col, u); c.drawRoundRect(r, 5 * u, 5 * u, p);
                c.drawLine(ox + 6.5f * u, oy + 12.6f * u, ox + 10.5f * u, oy + 12.6f * u, p);
                c.drawLine(ox + 8.5f * u, oy + 10.6f * u, ox + 8.5f * u, oy + 14.6f * u, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(ox + 15.2f * u, oy + 11.4f * u, 1.05f * u, p);
                c.drawCircle(ox + 17.4f * u, oy + 13.6f * u, 1.05f * u, p);
                break;
            case 1: // Movies (Clapperboard)
                r.set(ox + 3.5f * u, oy + 9.5f * u, ox + 20.5f * u, oy + 19.5f * u);
                c.drawRoundRect(r, 2 * u, 2 * u, p);
                path.moveTo(ox + 3.5f * u, oy + 9.5f * u);
                path.lineTo(ox + 4.8f * u, oy + 5 * u);
                path.lineTo(ox + 19.8f * u, oy + 5 * u);
                path.lineTo(ox + 20.5f * u, oy + 9.5f * u);
                c.drawPath(path, p);
                c.drawLine(ox + 8 * u, oy + 5 * u, ox + 10 * u, oy + 9.5f * u, p);
                c.drawLine(ox + 13.5f * u, oy + 5 * u, ox + 15.5f * u, oy + 9.5f * u, p);
                break;
            case 2: // Series / TV
                r.set(ox + 3 * u, oy + 7.5f * u, ox + 21 * u, oy + 19 * u);
                p.setStyle(Paint.Style.FILL); p.setColor(fillSoft); c.drawRoundRect(r, 2.2f * u, 2.2f * u, p);
                prepStroke(p, col, u); c.drawRoundRect(r, 2.2f * u, 2.2f * u, p);
                c.drawLine(ox + 8.5f * u, oy + 4 * u, ox + 12 * u, oy + 7.5f * u, p);
                c.drawLine(ox + 15.5f * u, oy + 4 * u, ox + 12 * u, oy + 7.5f * u, p);
                break;
            case 3: // Music note
                c.drawCircle(ox + 8 * u, oy + 17.5f * u, 2.6f * u, p);
                c.drawCircle(ox + 17 * u, oy + 15.5f * u, 2.6f * u, p);
                path.moveTo(ox + 10.6f * u, oy + 17.5f * u);
                path.lineTo(ox + 10.6f * u, oy + 6.5f * u);
                path.lineTo(ox + 19.6f * u, oy + 4.5f * u);
                path.lineTo(ox + 19.6f * u, oy + 15.5f * u);
                c.drawPath(path, p);
                break;
            case 4: // Headphones
                r.set(ox + 4.5f * u, oy + 4.5f * u, ox + 19.5f * u, oy + 19.5f * u);
                c.drawArc(r, 180, 180, false, p);
                r.set(ox + 4 * u, oy + 12.5f * u, ox + 7.8f * u, oy + 19.5f * u); c.drawRoundRect(r, 1.8f * u, 1.8f * u, p);
                r.set(ox + 16.2f * u, oy + 12.5f * u, ox + 20 * u, oy + 19.5f * u); c.drawRoundRect(r, 1.8f * u, 1.8f * u, p);
                break;
            case 5: // Streaming Play
                p.setStyle(Paint.Style.FILL); p.setColor(fillSoft); c.drawCircle(ox + 12 * u, oy + 12 * u, 8.5f * u, p);
                prepStroke(p, col, u); c.drawCircle(ox + 12 * u, oy + 12 * u, 8.5f * u, p);
                path.moveTo(ox + 10 * u, oy + 8.2f * u);
                path.lineTo(ox + 16.2f * u, oy + 12 * u);
                path.lineTo(ox + 10 * u, oy + 15.8f * u);
                path.close();
                p.setStyle(Paint.Style.FILL); c.drawPath(path, p);
                break;
            case 6: // Bank Card
                drawStandardVector(c, p, path, r, 37, ox, oy, u, col);
                break;
            case 7: // Identity
                drawStandardVector(c, p, path, r, 9, ox, oy, u, col);
                break;
            case 8: // Shopping Bag
                r.set(ox + 5 * u, oy + 8.5f * u, ox + 19 * u, oy + 20 * u);
                p.setStyle(Paint.Style.FILL); p.setColor(fillSoft); c.drawRoundRect(r, 2 * u, 2 * u, p);
                prepStroke(p, col, u); c.drawRoundRect(r, 2 * u, 2 * u, p);
                r.set(ox + 8.5f * u, oy + 4.2f * u, ox + 15.5f * u, oy + 12.5f * u);
                c.drawArc(r, 180, 180, false, p);
                break;
            case 9: // Crypto diamond/coin
                path.moveTo(ox + 12 * u, oy + 3.5f * u);
                path.lineTo(ox + 19.5f * u, oy + 12 * u);
                path.lineTo(ox + 12 * u, oy + 20.5f * u);
                path.lineTo(ox + 4.5f * u, oy + 12 * u);
                path.close();
                p.setStyle(Paint.Style.FILL); p.setColor(fillSoft); c.drawPath(path, p);
                prepStroke(p, col, u); c.drawPath(path, p);
                c.drawLine(ox + 4.5f * u, oy + 12 * u, ox + 19.5f * u, oy + 12 * u, p);
                break;
            case 10: // Social Heart
                path.moveTo(ox + 12 * u, oy + 19.8f * u);
                path.cubicTo(ox + 4.5f * u, oy + 14.5f * u, ox + 2.8f * u, oy + 8.8f * u, ox + 6.8f * u, oy + 5.8f * u);
                path.cubicTo(ox + 9.4f * u, oy + 4.2f * u, ox + 11.4f * u, oy + 6.2f * u, ox + 12 * u, oy + 8f * u);
                path.cubicTo(ox + 12.6f * u, oy + 6.2f * u, ox + 14.6f * u, oy + 4.2f * u, ox + 17.2f * u, oy + 5.8f * u);
                path.cubicTo(ox + 21.2f * u, oy + 8.8f * u, ox + 19.5f * u, oy + 14.5f * u, ox + 12 * u, oy + 19.8f * u);
                p.setStyle(Paint.Style.FILL); p.setColor(fillSoft); c.drawPath(path, p);
                prepStroke(p, col, u); c.drawPath(path, p);
                break;
            case 11: // Travel Airplane
                c.drawLine(ox + 5 * u, oy + 19 * u, ox + 19.5f * u, oy + 4.5f * u, p);
                path.moveTo(ox + 19.5f * u, oy + 4.5f * u);
                path.lineTo(ox + 14.5f * u, oy + 17.5f * u);
                path.lineTo(ox + 11.5f * u, oy + 12.5f * u);
                path.lineTo(ox + 6.5f * u, oy + 9.5f * u);
                path.close();
                p.setStyle(Paint.Style.FILL); p.setColor(fillSoft); c.drawPath(path, p);
                prepStroke(p, col, u); c.drawPath(path, p);
                break;
            case 12: // Car
                path.moveTo(ox + 4.5f * u, oy + 12.5f * u);
                path.lineTo(ox + 6.8f * u, oy + 6.8f * u);
                path.lineTo(ox + 17.2f * u, oy + 6.8f * u);
                path.lineTo(ox + 19.5f * u, oy + 12.5f * u);
                c.drawPath(path, p);
                r.set(ox + 3.2f * u, oy + 12 * u, ox + 20.8f * u, oy + 17.5f * u);
                c.drawRoundRect(r, 2 * u, 2 * u, p);
                c.drawCircle(ox + 7.5f * u, oy + 18.2f * u, 1.8f * u, p);
                c.drawCircle(ox + 16.5f * u, oy + 18.2f * u, 1.8f * u, p);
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
                p.setStyle(Paint.Style.FILL); p.setColor(fillSoft); c.drawPath(path, p);
                prepStroke(p, col, u); c.drawPath(path, p);
                break;
            case 14: // Books
                path.moveTo(ox + 4.5f * u, oy + 5.5f * u);
                path.lineTo(ox + 11.5f * u, oy + 5.5f * u);
                path.lineTo(ox + 12 * u, oy + 18.5f * u);
                path.lineTo(ox + 4.5f * u, oy + 18.5f * u);
                path.close();
                c.drawPath(path, p);
                path.reset();
                path.moveTo(ox + 19.5f * u, oy + 5.5f * u);
                path.lineTo(ox + 12.5f * u, oy + 5.5f * u);
                path.lineTo(ox + 12 * u, oy + 18.5f * u);
                path.lineTo(ox + 19.5f * u, oy + 18.5f * u);
                path.close();
                c.drawPath(path, p);
                break;
            case 15: // Food / Coffee cup
            default:
                r.set(ox + 4.5f * u, oy + 9 * u, ox + 16.5f * u, oy + 18.5f * u);
                p.setStyle(Paint.Style.FILL); p.setColor(fillSoft); c.drawRoundRect(r, 2.8f * u, 2.8f * u, p);
                prepStroke(p, col, u); c.drawRoundRect(r, 2.8f * u, 2.8f * u, p);
                r.set(ox + 15.5f * u, oy + 10.5f * u, ox + 19.8f * u, oy + 15.5f * u);
                c.drawArc(r, -90, 180, false, p);
                c.drawLine(ox + 8 * u, oy + 5 * u, ox + 8 * u, oy + 7.2f * u, p);
                c.drawLine(ox + 12 * u, oy + 4.2f * u, ox + 12 * u, oy + 7.2f * u, p);
                c.drawLine(ox + 4 * u, oy + 20.5f * u, ox + 17.5f * u, oy + 20.5f * u, p);
                break;
        }
    }

    private static void drawStar(Canvas c, Paint p, Path path, float cx, float cy,
                                 float outerR, float innerR, boolean fill, int col) {
        path.reset();
        for (int i = 0; i < 10; i++) {
            float rad = (i % 2 == 0) ? outerR : innerR;
            double a = Math.toRadians(i * 36 - 90);
            float px = cx + (float) (Math.cos(a) * rad);
            float py = cy + (float) (Math.sin(a) * rad);
            if (i == 0) path.moveTo(px, py); else path.lineTo(px, py);
        }
        path.close();
        if (fill) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(VaultTheme.withAlpha(col, 48));
            c.drawPath(path, p);
        }
        p.setStyle(Paint.Style.STROKE);
        p.setColor(col);
        c.drawPath(path, p);
    }

    public static final class IconView extends View {
        private int iconId;
        private int categoryId = -1;
        private Bitmap customBmp;
        private int tintOverride;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF rect = new RectF();

        public IconView(Context ctx) {
            super(ctx);
        }

        public void bind(KdbxDatabase db, int standardId, String customUuid, int fallbackColor) {
            this.iconId = (standardId >= 0 && standardId < COUNT) ? standardId : 0;
            this.categoryId = -1;
            this.customBmp = getCustomBitmap(db, customUuid);
            this.tintOverride = fallbackColor;
            invalidate();
        }

        public void bindBitmap(Bitmap bmp, int fallbackColor) {
            this.iconId = 0;
            this.categoryId = -1;
            this.customBmp = bmp;
            this.tintOverride = fallbackColor;
            invalidate();
        }

        public void bindStandard(int standardId, int tint) {
            this.iconId = (standardId >= 0 && standardId < COUNT) ? standardId : 0;
            this.categoryId = -1;
            this.customBmp = null;
            this.tintOverride = tint;
            invalidate();
        }

        public void bindCategory(int catIdx) {
            this.categoryId = Math.max(0, Math.min(CATEGORY_COUNT - 1, catIdx));
            this.customBmp = null;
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
                rect.set(ox + 1f, oy + 1f, ox + s - 1f, oy + s - 1f);
                c.drawBitmap(customBmp, null, rect, paint);
                return;
            }
            if (categoryId >= 0) {
                int col = CATEGORY_HUES[categoryId];
                drawTile(c, paint, rect, ox, oy, s, col);
                float pad = s * 0.19f;
                float u = (s - pad * 2f) / 24f;
                drawCategoryVector(c, paint, path, rect, categoryId, ox + pad, oy + pad, u, col);
                return;
            }
            int col = (iconId >= 0 && iconId < HUES.length) ? HUES[iconId] : tintOverride;
            drawTile(c, paint, rect, ox, oy, s, col);
            float pad = s * 0.19f;
            float u = (s - pad * 2f) / 24f;
            drawStandardVector(c, paint, path, rect, iconId, ox + pad, oy + pad, u, col);
        }
    }
}
