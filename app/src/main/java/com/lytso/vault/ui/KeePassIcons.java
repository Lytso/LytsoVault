/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * All 69 standard KeePass IconIDs (0..68) rendered procedurally via Canvas + CustomIcon Bitmap cache.
 */
package com.lytso.vault.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.LruCache;
import android.view.View;

import com.lytso.vault.kdbx.KdbxDatabase;

public final class KeePassIcons {
    public static final int COUNT = 69;
    private static final LruCache<String, Bitmap> CUSTOM_CACHE = new LruCache<String, Bitmap>(64);

    // Distinct short glyphs/codes paired with semantic hues for crisp instant recognition across all 69 IDs
    private static final String[] LABELS = {
        "KEY", "GLB", "WRN", "SRV", "CLP", "MSG", "PKI", "NT",
        "NET", "ID",  "DOC", "CAM", "WIF", "KS",  "COL", "SCN",
        "CRT", "DRV", "HDD", "EML", "SET", "CHK", "MSG", "MON",
        "SND", "ENV", "SEC", "USR", "PIN", "LCK", "CMD", "PRN",
        "IMG", "QRY", "CFG", "PKG", "ZIP", "CRD", "BNK", "CLK",
        "SCH", "GM",  "FLS", "TRH", "NOT", "X",   "HLP", "PCK",
        "FLD", "OPN", "DB",  "UNL", "ROT", "TMP", "TRM", "HST",
        "STR", "LST", "TLS", "BLD", "HOM", "★",   "PNG", "BLK",
        "RDT", "CPU", "$",   "CRT", "BLK"
    };

    private static final int[] HUES = {
        0xFF22D3EE, 0xFF38BDF8, 0xFFF59E0B, 0xFF818CF8, 0xFF94A3B8, 0xFF34D399, 0xFF2DD4BF, 0xFFFBBF24,
        0xFF60A5FA, 0xFFA78BFA, 0xFFCBD5E1, 0xFFF472B6, 0xFF38BDF8, 0xFF22D3EE, 0xFFE879F9, 0xFF94A3B8,
        0xFF34D399, 0xFF60A5FA, 0xFF94A3B8, 0xFFF472B6, 0xFF94A3B8, 0xFF34D399, 0xFF38BDF8, 0xFF60A5FA,
        0xFFA78BFA, 0xFFFBBF24, 0xFF22D3EE, 0xFF34D399, 0xFFFB7185, 0xFF22D3EE, 0xFF10B981, 0xFF94A3B8,
        0xFFF472B6, 0xFF60A5FA, 0xFFA78BFA, 0xFFF59E0B, 0xFFFBBF24, 0xFF38BDF8, 0xFF10B981, 0xFFF59E0B,
        0xFF22D3EE, 0xFFA78BFA, 0xFFFBBF24, 0xFFFB7185, 0xFFFDE047, 0xFFFB7185, 0xFF60A5FA, 0xFFF59E0B,
        0xFF38BDF8, 0xFF60A5FA, 0xFF10B981, 0xFF34D399, 0xFF818CF8, 0xFFFB923C, 0xFF10B981, 0xFF94A3B8,
        0xFFFBBF24, 0xFF38BDF8, 0xFF94A3B8, 0xFFF59E0B, 0xFF34D399, 0xFFFBBF24, 0xFFF472B6, 0xFF64748B,
        0xFF60A5FA, 0xFF22D3EE, 0xFF10B981, 0xFF2DD4BF, 0xFF475569
    };

    private static final String[] NAMES = {
        "Key", "World", "Warning", "Network", "Marked Dir", "Message", "Certificate", "Notepad",
        "Socket", "Identity", "Paper", "Camera", "Wireless", "Keystore", "Color", "Scanner",
        "Certificate 2", "Drive", "Disk", "E-Mail", "Settings", "Check", "Chat", "Display",
        "Sound", "Archive", "Shield", "User", "Pin", "Lock", "Terminal", "Printer",
        "Image", "Search", "Config", "Package", "Zip", "Credit Card", "Bank", "Clock",
        "School", "Game", "Flash", "Recycle Bin", "Note", "Cancel", "Help", "Package 2",
        "Folder", "Folder Open", "Database", "Unlock", "Refresh", "Template", "Shell", "History",
        "Star Folder", "List", "Tools", "Build", "Home", "Star", "Penguin", "Folder Black",
        "Red/Blue", "Server CPU", "Money", "Key Card", "Vault"
    };

    private KeePassIcons() {}

    public static String nameOf(int id) {
        return (id >= 0 && id < NAMES.length) ? NAMES[id] : "Key";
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

    public static final class IconView extends View {
        private int iconId;
        private Bitmap customBmp;
        private int tintOverride;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();

        public IconView(Context ctx) {
            super(ctx);
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setFakeBoldText(true);
        }

        public void bind(KdbxDatabase db, int standardId, String customUuid, int fallbackColor) {
            this.iconId = (standardId >= 0 && standardId < COUNT) ? standardId : 0;
            this.customBmp = getCustomBitmap(db, customUuid);
            this.tintOverride = fallbackColor;
            invalidate();
        }

        public void bindStandard(int standardId, int tint) {
            this.iconId = (standardId >= 0 && standardId < COUNT) ? standardId : 0;
            this.customBmp = null;
            this.tintOverride = tint;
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
            rect.set(ox + 1f, oy + 1f, ox + s - 1f, oy + s - 1f);

            if (customBmp != null) {
                c.drawBitmap(customBmp, null, rect, paint);
                return;
            }
            int color = (iconId >= 0 && iconId < HUES.length) ? HUES[iconId] : tintOverride;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(VaultTheme.withAlpha(color, 36));
            float r = s * 0.28f;
            c.drawRoundRect(rect, r, r, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1.2f, s * 0.045f));
            paint.setColor(VaultTheme.withAlpha(color, 175));
            c.drawRoundRect(rect, r, r, paint);

            String label = (iconId >= 0 && iconId < LABELS.length) ? LABELS[iconId] : "KEY";
            textPaint.setColor(color);
            textPaint.setTextSize(label.length() <= 1 ? s * 0.50f : (label.length() == 2 ? s * 0.36f : s * 0.28f));
            Paint.FontMetrics fm = textPaint.getFontMetrics();
            float cy = (oy + s / 2f) - (fm.ascent + fm.descent) / 2f;
            c.drawText(label, ox + s / 2f, cy, textPaint);
        }
    }
}
