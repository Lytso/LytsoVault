/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * Pure native pinch-zoom & pan viewer for image attachments (zero Loupe dependency).
 */
package com.lytso.vault.ui;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;

import com.lytso.vault.core.VaultSession;
import com.lytso.vault.kdbx.XmlNode;

public final class ImageViewerActivity extends Activity {
    public static final String EXTRA_ENTRY_UUID = "entry_uuid";
    public static final String EXTRA_ATTACHMENT = "attachment";

    private final Matrix matrix = new Matrix();
    private float scale = 1f;
    private float lastX, lastY;
    private ScaleGestureDetector scaleDet;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(UiKit.wrapLocale(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        VaultTheme theme = VaultTheme.apply(this);
        String uuid = getIntent().getStringExtra(EXTRA_ENTRY_UUID);
        String att = getIntent().getStringExtra(EXTRA_ATTACHMENT);
        if (!VaultSession.isUnlocked() || uuid == null || att == null) { finish(); return; }
        XmlNode entry = VaultSession.database.findEntryByUuid(uuid);
        if (entry == null) { finish(); return; }
        byte[] data = VaultSession.database.getAttachmentBytes(entry, att);
        if (data == null || data.length == 0) { finish(); return; }
        Bitmap bm;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
            int sample = 1;
            int maxDim = Math.max(bounds.outWidth, bounds.outHeight);
            while (maxDim / sample > 2048) sample *= 2;
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            bm = BitmapFactory.decodeByteArray(data, 0, data.length, opts);
        } catch (Throwable ignored) {
            bm = null;
        }
        if (bm == null) { finish(); return; }

        LinearLayout root = UiKit.vbox(this);
        root.addView(UiKit.topBar(this, theme, att, true, null));
        final ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.MATRIX);
        iv.setImageBitmap(bm);
        scaleDet = new ScaleGestureDetector(this, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) {
                float factor = d.getScaleFactor();
                float next = Math.max(0.5f, Math.min(8f, scale * factor));
                float adj = next / scale;
                scale = next;
                matrix.postScale(adj, adj, d.getFocusX(), d.getFocusY());
                iv.setImageMatrix(matrix);
                return true;
            }
        });
        iv.setOnTouchListener(new android.view.View.OnTouchListener() {
            @Override public boolean onTouch(android.view.View v, MotionEvent ev) {
                scaleDet.onTouchEvent(ev);
                if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    lastX = ev.getX();
                    lastY = ev.getY();
                } else if (ev.getActionMasked() == MotionEvent.ACTION_MOVE && !scaleDet.isInProgress()) {
                    matrix.postTranslate(ev.getX() - lastX, ev.getY() - lastY);
                    iv.setImageMatrix(matrix);
                    lastX = ev.getX();
                    lastY = ev.getY();
                }
                return true;
            }
        });
        root.addView(iv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        UiKit.attachRoot(this, root, theme);
    }

    @Override
    public void onBackPressed() {
        finish();
        UiKit.slideBack(this);
    }
}
