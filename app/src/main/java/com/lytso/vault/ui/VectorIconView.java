/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * Crisp geometric Canvas stroke icons (0 KB PNG/vector-XML bloat).
 */
package com.lytso.vault.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

public final class VectorIconView extends View {
    public static final int ICON_LOCK = 1;
    public static final int ICON_KEY = 2;
    public static final int ICON_FOLDER = 3;
    public static final int ICON_CLOUD = 4;
    public static final int ICON_COPY = 5;
    public static final int ICON_EYE = 6;
    public static final int ICON_PLUS = 7;
    public static final int ICON_BACK = 8;
    public static final int ICON_SETTINGS = 9;
    public static final int ICON_TRASH = 10;
    public static final int ICON_SHIELD = 11;
    public static final int ICON_CHEVRON = 12;
    public static final int ICON_SYNC = 13;
    public static final int ICON_DICE = 14;
    public static final int ICON_EDIT = 15;
    public static final int ICON_CHECK = 16;
    public static final int ICON_SEARCH = 17;
    public static final int ICON_SORT = 18;
    public static final int ICON_FILTER = 19;
    public static final int ICON_OTP = 20;
    public static final int ICON_ATTACH = 21;
    public static final int ICON_STAR = 22;
    public static final int ICON_INFO = 23;
    public static final int ICON_MORE = 24;
    public static final int ICON_HISTORY = 25;
    public static final int ICON_PALETTE = 26;
    public static final int ICON_FINGERPRINT = 27;
    public static final int ICON_KEYBOARD = 28;
    public static final int ICON_REFRESH = 29;
    public static final int ICON_CLOSE = 30;
    public static final int ICON_EYE_OFF = 31;
    public static final int ICON_MERGE = 32;
    public static final int ICON_SAVE = 33;
    public static final int ICON_BUG = 34;
    public static final int ICON_SHARE = 35;
    public static final int ICON_CHEVRON_DOWN = 36;
    public static final int ICON_CHEVRON_UP = 37;
    public static final int ICON_MENU = 38;
    public static final int ICON_TAG_MORE = 39;
    public static final int ICON_ARROW_UP = 40;
    public static final int ICON_ARROW_DOWN = 41;
    public static final int ICON_TEMPLATE = 42;
    public static final int ICON_DRAG_HANDLE = 43;

    private int icon;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();

    public VectorIconView(Context context, int icon, int color) {
        super(context);
        this.icon = icon;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setColor(color);
    }

    public void setIcon(int icon) {
        this.icon = icon;
        invalidate();
    }

    public void setIconColor(int color) {
        paint.setColor(color);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth();
        float h = getHeight();
        float s = Math.min(w, h);
        float pad = s * 0.14f;
        float u = (s - pad * 2f) / 24f;
        float ox = (w - (s - pad * 2f)) / 2f;
        float oy = (h - (s - pad * 2f)) / 2f;
        paint.setStrokeWidth(Math.max(1.8f * u, 2f));
        paint.setStyle(Paint.Style.STROKE);
        path.reset();

        switch (icon) {
            case ICON_LOCK:
                rect.set(ox + 5 * u, oy + 11 * u, ox + 19 * u, oy + 21 * u);
                c.drawRoundRect(rect, 2.5f * u, 2.5f * u, paint);
                rect.set(ox + 8 * u, oy + 4 * u, ox + 16 * u, oy + 14 * u);
                c.drawArc(rect, 180, 180, false, paint);
                c.drawLine(ox + 8 * u, oy + 9 * u, ox + 8 * u, oy + 11 * u, paint);
                c.drawLine(ox + 16 * u, oy + 9 * u, ox + 16 * u, oy + 11 * u, paint);
                break;
            case ICON_KEY:
                c.drawCircle(ox + 8.5f * u, oy + 14.5f * u, 4.3f * u, paint);
                c.drawLine(ox + 11.6f * u, oy + 11.4f * u, ox + 19.5f * u, oy + 4.5f * u, paint);
                c.drawLine(ox + 16.2f * u, oy + 7.4f * u, ox + 18.6f * u, oy + 9.8f * u, paint);
                c.drawLine(ox + 18.6f * u, oy + 5.4f * u, ox + 20.8f * u, oy + 7.6f * u, paint);
                break;
            case ICON_FOLDER:
                path.moveTo(ox + 3.5f * u, oy + 6.5f * u);
                path.lineTo(ox + 9.5f * u, oy + 6.5f * u);
                path.lineTo(ox + 12 * u, oy + 9 * u);
                path.lineTo(ox + 20.5f * u, oy + 9 * u);
                path.lineTo(ox + 20.5f * u, oy + 18.5f * u);
                path.lineTo(ox + 3.5f * u, oy + 18.5f * u);
                path.close();
                c.drawPath(path, paint);
                break;
            case ICON_CLOUD:
                path.moveTo(ox + 7 * u, oy + 18 * u);
                path.lineTo(ox + 18 * u, oy + 18 * u);
                rect.set(ox + 14 * u, oy + 11 * u, ox + 21.5f * u, oy + 18 * u);
                path.arcTo(rect, 90, -180, false);
                rect.set(ox + 7 * u, oy + 6 * u, ox + 17 * u, oy + 15 * u);
                path.arcTo(rect, 0, -165, false);
                rect.set(ox + 2.5f * u, oy + 10.5f * u, ox + 10 * u, oy + 18 * u);
                path.arcTo(rect, -100, -170, false);
                c.drawPath(path, paint);
                break;
            case ICON_COPY:
                rect.set(ox + 9 * u, oy + 9 * u, ox + 20 * u, oy + 20 * u);
                c.drawRoundRect(rect, 2 * u, 2 * u, paint);
                path.moveTo(ox + 6 * u, oy + 15 * u);
                path.lineTo(ox + 5 * u, oy + 15 * u);
                path.lineTo(ox + 5 * u, oy + 5 * u);
                path.lineTo(ox + 15 * u, oy + 5 * u);
                path.lineTo(ox + 15 * u, oy + 6 * u);
                c.drawPath(path, paint);
                break;
            case ICON_EYE:
                path.moveTo(ox + 2 * u, oy + 12 * u);
                path.quadTo(ox + 12 * u, oy + 4 * u, ox + 22 * u, oy + 12 * u);
                path.quadTo(ox + 12 * u, oy + 20 * u, ox + 2 * u, oy + 12 * u);
                c.drawPath(path, paint);
                c.drawCircle(ox + 12 * u, oy + 12 * u, 3 * u, paint);
                break;
            case ICON_EYE_OFF:
                path.moveTo(ox + 2 * u, oy + 12 * u);
                path.quadTo(ox + 12 * u, oy + 4 * u, ox + 22 * u, oy + 12 * u);
                path.quadTo(ox + 12 * u, oy + 20 * u, ox + 2 * u, oy + 12 * u);
                c.drawPath(path, paint);
                c.drawLine(ox + 4 * u, oy + 20 * u, ox + 20 * u, oy + 4 * u, paint);
                break;
            case ICON_PLUS:
                c.drawLine(ox + 12 * u, oy + 5 * u, ox + 12 * u, oy + 19 * u, paint);
                c.drawLine(ox + 5 * u, oy + 12 * u, ox + 19 * u, oy + 12 * u, paint);
                break;
            case ICON_CLOSE:
                c.drawLine(ox + 6 * u, oy + 6 * u, ox + 18 * u, oy + 18 * u, paint);
                c.drawLine(ox + 18 * u, oy + 6 * u, ox + 6 * u, oy + 18 * u, paint);
                break;
            case ICON_BACK:
                path.moveTo(ox + 14.5f * u, oy + 5.5f * u);
                path.lineTo(ox + 8 * u, oy + 12 * u);
                path.lineTo(ox + 14.5f * u, oy + 18.5f * u);
                c.drawPath(path, paint);
                break;
            case ICON_CHEVRON:
                path.moveTo(ox + 9.5f * u, oy + 6 * u);
                path.lineTo(ox + 15.5f * u, oy + 12 * u);
                path.lineTo(ox + 9.5f * u, oy + 18 * u);
                c.drawPath(path, paint);
                break;
            case ICON_SETTINGS: {
                // Optically balanced 8-tooth geometric gear ring matching peer 17u icons
                int teeth = 8;
                double outerR = 8.6;
                double rootR = 6.3;
                double halfTip = Math.PI / 18.0;
                double halfRoot = Math.PI / 11.5;
                for (int i = 0; i < teeth; i++) {
                    double base = i * (2.0 * Math.PI / teeth) - Math.PI / 2.0;
                    double[] angs = { base - halfRoot, base - halfTip, base + halfTip, base + halfRoot };
                    double[] rads = { rootR, outerR, outerR, rootR };
                    for (int k = 0; k < 4; k++) {
                        float px = ox + (float) (12.0 + Math.cos(angs[k]) * rads[k]) * u;
                        float py = oy + (float) (12.0 + Math.sin(angs[k]) * rads[k]) * u;
                        if (i == 0 && k == 0) path.moveTo(px, py);
                        else path.lineTo(px, py);
                    }
                }
                path.close();
                c.drawPath(path, paint);
                c.drawCircle(ox + 12 * u, oy + 12 * u, 2.7f * u, paint);
                break;
            }
            case ICON_TRASH:
                c.drawLine(ox + 5 * u, oy + 7 * u, ox + 19 * u, oy + 7 * u, paint);
                c.drawLine(ox + 9 * u, oy + 4.5f * u, ox + 15 * u, oy + 4.5f * u, paint);
                path.moveTo(ox + 7 * u, oy + 7 * u);
                path.lineTo(ox + 8 * u, oy + 20 * u);
                path.lineTo(ox + 16 * u, oy + 20 * u);
                path.lineTo(ox + 17 * u, oy + 7 * u);
                c.drawPath(path, paint);
                break;
            case ICON_SHIELD:
                path.moveTo(ox + 12 * u, oy + 3.8f * u);
                path.lineTo(ox + 19 * u, oy + 6.8f * u);
                path.lineTo(ox + 18.3f * u, oy + 13.5f * u);
                path.quadTo(ox + 15.8f * u, oy + 18.2f * u, ox + 12 * u, oy + 20.2f * u);
                path.quadTo(ox + 8.2f * u, oy + 18.2f * u, ox + 5.7f * u, oy + 13.5f * u);
                path.lineTo(ox + 5 * u, oy + 6.8f * u);
                path.close();
                c.drawPath(path, paint);
                break;
            case ICON_SYNC:
            case ICON_REFRESH:
                rect.set(ox + 4.8f * u, oy + 4.8f * u, ox + 19.2f * u, oy + 19.2f * u);
                c.drawArc(rect, -55, 130, false, paint);
                c.drawArc(rect, 125, 130, false, paint);
                paint.setStyle(Paint.Style.FILL);
                // Top-right tangential arrowhead
                path.moveTo(ox + 18.8f * u, oy + 6.6f * u);
                path.lineTo(ox + 14.8f * u, oy + 6.9f * u);
                path.lineTo(ox + 17.6f * u, oy + 3.1f * u);
                path.close();
                c.drawPath(path, paint);
                // Bottom-left tangential arrowhead
                path.reset();
                path.moveTo(ox + 5.2f * u, oy + 17.4f * u);
                path.lineTo(ox + 9.2f * u, oy + 17.1f * u);
                path.lineTo(ox + 6.4f * u, oy + 20.9f * u);
                path.close();
                c.drawPath(path, paint);
                paint.setStyle(Paint.Style.STROKE);
                break;
            case ICON_DICE:
                rect.set(ox + 4 * u, oy + 4 * u, ox + 20 * u, oy + 20 * u);
                c.drawRoundRect(rect, 3 * u, 3 * u, paint);
                paint.setStyle(Paint.Style.FILL);
                c.drawCircle(ox + 8.5f * u, oy + 8.5f * u, 1.3f * u, paint);
                c.drawCircle(ox + 15.5f * u, oy + 15.5f * u, 1.3f * u, paint);
                c.drawCircle(ox + 12 * u, oy + 12 * u, 1.3f * u, paint);
                break;
            case ICON_EDIT:
                path.moveTo(ox + 4 * u, oy + 20 * u);
                path.lineTo(ox + 8 * u, oy + 19 * u);
                path.lineTo(ox + 19 * u, oy + 8 * u);
                path.lineTo(ox + 16 * u, oy + 5 * u);
                path.lineTo(ox + 5 * u, oy + 16 * u);
                path.close();
                c.drawPath(path, paint);
                break;
            case ICON_CHECK:
                path.moveTo(ox + 5 * u, oy + 12.5f * u);
                path.lineTo(ox + 10 * u, oy + 17.5f * u);
                path.lineTo(ox + 19 * u, oy + 7 * u);
                c.drawPath(path, paint);
                break;
            case ICON_SEARCH:
                c.drawCircle(ox + 10.5f * u, oy + 10.5f * u, 6 * u, paint);
                c.drawLine(ox + 15 * u, oy + 15 * u, ox + 20 * u, oy + 20 * u, paint);
                break;
            case ICON_SORT:
                c.drawLine(ox + 4 * u, oy + 7 * u, ox + 20 * u, oy + 7 * u, paint);
                c.drawLine(ox + 4 * u, oy + 12 * u, ox + 15 * u, oy + 12 * u, paint);
                c.drawLine(ox + 4 * u, oy + 17 * u, ox + 10 * u, oy + 17 * u, paint);
                break;
            case ICON_FILTER:
                path.moveTo(ox + 3 * u, oy + 5 * u);
                path.lineTo(ox + 21 * u, oy + 5 * u);
                path.lineTo(ox + 14 * u, oy + 13 * u);
                path.lineTo(ox + 14 * u, oy + 19 * u);
                path.lineTo(ox + 10 * u, oy + 21 * u);
                path.lineTo(ox + 10 * u, oy + 13 * u);
                path.close();
                c.drawPath(path, paint);
                break;
            case ICON_OTP:
            case ICON_HISTORY:
                c.drawCircle(ox + 12 * u, oy + 12 * u, 8.5f * u, paint);
                c.drawLine(ox + 12 * u, oy + 7 * u, ox + 12 * u, oy + 12 * u, paint);
                c.drawLine(ox + 12 * u, oy + 12 * u, ox + 16 * u, oy + 14 * u, paint);
                break;
            case ICON_ATTACH:
                path.moveTo(ox + 16.5f * u, oy + 6.5f * u);
                path.lineTo(ox + 8.5f * u, oy + 14.5f * u);
                rect.set(ox + 6 * u, oy + 12 * u, ox + 12 * u, oy + 18 * u);
                path.arcTo(rect, 45, 180, false);
                path.lineTo(ox + 15.5f * u, oy + 5.5f * u);
                rect.set(ox + 12 * u, oy + 2.5f * u, ox + 19 * u, oy + 9.5f * u);
                path.arcTo(rect, -135, 180, false);
                path.lineTo(ox + 10 * u, oy + 18.5f * u);
                c.drawPath(path, paint);
                break;
            case ICON_STAR:
                for (int i = 0; i < 10; i++) {
                    double r = (i % 2 == 0) ? 8.5 : 3.8;
                    double a = Math.toRadians(i * 36 - 90);
                    float px = ox + (float) (12 + Math.cos(a) * r) * u;
                    float py = oy + (float) (12 + Math.sin(a) * r) * u;
                    if (i == 0) path.moveTo(px, py); else path.lineTo(px, py);
                }
                path.close();
                c.drawPath(path, paint);
                break;
            case ICON_INFO:
                c.drawCircle(ox + 12 * u, oy + 12 * u, 8.5f * u, paint);
                c.drawLine(ox + 12 * u, oy + 11 * u, ox + 12 * u, oy + 17 * u, paint);
                paint.setStyle(Paint.Style.FILL);
                c.drawCircle(ox + 12 * u, oy + 7.5f * u, 1.1f * u, paint);
                break;
            case ICON_MORE:
                paint.setStyle(Paint.Style.FILL);
                c.drawCircle(ox + 12 * u, oy + 5.5f * u, 1.7f * u, paint);
                c.drawCircle(ox + 12 * u, oy + 12 * u, 1.7f * u, paint);
                c.drawCircle(ox + 12 * u, oy + 18.5f * u, 1.7f * u, paint);
                break;
            case ICON_PALETTE:
                c.drawCircle(ox + 12 * u, oy + 12 * u, 8.5f * u, paint);
                paint.setStyle(Paint.Style.FILL);
                c.drawCircle(ox + 9 * u, oy + 9 * u, 1.4f * u, paint);
                c.drawCircle(ox + 14.5f * u, oy + 8.5f * u, 1.4f * u, paint);
                c.drawCircle(ox + 8.5f * u, oy + 14 * u, 1.4f * u, paint);
                c.drawCircle(ox + 15 * u, oy + 14.5f * u, 1.8f * u, paint);
                break;
            case ICON_FINGERPRINT:
                rect.set(ox + 4.8f * u, oy + 4.2f * u, ox + 19.2f * u, oy + 19.8f * u);
                c.drawArc(rect, 200, 140, false, paint);
                rect.set(ox + 7.4f * u, oy + 7.4f * u, ox + 16.6f * u, oy + 19.6f * u);
                c.drawArc(rect, 190, 160, false, paint);
                rect.set(ox + 9.9f * u, oy + 10.6f * u, ox + 14.1f * u, oy + 18.8f * u);
                c.drawArc(rect, 190, 150, false, paint);
                c.drawLine(ox + 12 * u, oy + 11.2f * u, ox + 12 * u, oy + 19.6f * u, paint);
                break;
            case ICON_KEYBOARD:
                rect.set(ox + 3.2f * u, oy + 6 * u, ox + 20.8f * u, oy + 18 * u);
                c.drawRoundRect(rect, 2 * u, 2 * u, paint);
                c.drawLine(ox + 7.5f * u, oy + 14.5f * u, ox + 16.5f * u, oy + 14.5f * u, paint);
                paint.setStyle(Paint.Style.FILL);
                c.drawCircle(ox + 7.5f * u, oy + 10 * u, 1.0f * u, paint);
                c.drawCircle(ox + 12 * u, oy + 10 * u, 1.0f * u, paint);
                c.drawCircle(ox + 16.5f * u, oy + 10 * u, 1.0f * u, paint);
                break;
            case ICON_SAVE:
                path.moveTo(ox + 5 * u, oy + 4 * u);
                path.lineTo(ox + 16 * u, oy + 4 * u);
                path.lineTo(ox + 20 * u, oy + 8 * u);
                path.lineTo(ox + 20 * u, oy + 20 * u);
                path.lineTo(ox + 5 * u, oy + 20 * u);
                path.close();
                c.drawPath(path, paint);
                rect.set(ox + 8 * u, oy + 13 * u, ox + 17 * u, oy + 20 * u);
                c.drawRect(rect, paint);
                break;
            case ICON_MERGE:
                c.drawCircle(ox + 7 * u, oy + 6 * u, 2.2f * u, paint);
                c.drawCircle(ox + 17 * u, oy + 6 * u, 2.2f * u, paint);
                c.drawCircle(ox + 12 * u, oy + 18 * u, 2.2f * u, paint);
                c.drawLine(ox + 7 * u, oy + 8.2f * u, ox + 12 * u, oy + 15.8f * u, paint);
                c.drawLine(ox + 17 * u, oy + 8.2f * u, ox + 12 * u, oy + 15.8f * u, paint);
                break;
            case ICON_BUG:
                rect.set(ox + 7.5f * u, oy + 8.5f * u, ox + 16.5f * u, oy + 19.5f * u);
                c.drawRoundRect(rect, 4.5f * u, 4.5f * u, paint);
                rect.set(ox + 9.2f * u, oy + 5.2f * u, ox + 14.8f * u, oy + 10.2f * u);
                c.drawArc(rect, 180, 180, false, paint);
                c.drawLine(ox + 12 * u, oy + 10.5f * u, ox + 12 * u, oy + 19.2f * u, paint);
                c.drawLine(ox + 4 * u, oy + 11 * u, ox + 7.5f * u, oy + 12 * u, paint);
                c.drawLine(ox + 16.5f * u, oy + 12 * u, ox + 20 * u, oy + 11 * u, paint);
                c.drawLine(ox + 3.5f * u, oy + 15 * u, ox + 7.5f * u, oy + 15 * u, paint);
                c.drawLine(ox + 16.5f * u, oy + 15 * u, ox + 20.5f * u, oy + 15 * u, paint);
                c.drawLine(ox + 5 * u, oy + 19 * u, ox + 8 * u, oy + 17.5f * u, paint);
                c.drawLine(ox + 16 * u, oy + 17.5f * u, ox + 19 * u, oy + 19 * u, paint);
                c.drawLine(ox + 9.5f * u, oy + 4 * u, ox + 10.5f * u, oy + 6 * u, paint);
                c.drawLine(ox + 14.5f * u, oy + 4 * u, ox + 13.5f * u, oy + 6 * u, paint);
                break;
            case ICON_SHARE:
                c.drawCircle(ox + 18 * u, oy + 5.5f * u, 2.4f * u, paint);
                c.drawCircle(ox + 6 * u, oy + 12 * u, 2.4f * u, paint);
                c.drawCircle(ox + 18 * u, oy + 18.5f * u, 2.4f * u, paint);
                c.drawLine(ox + 8.2f * u, oy + 10.8f * u, ox + 15.8f * u, oy + 6.7f * u, paint);
                c.drawLine(ox + 8.2f * u, oy + 13.2f * u, ox + 15.8f * u, oy + 17.3f * u, paint);
                break;
            case ICON_CHEVRON_DOWN:
                path.moveTo(ox + 6 * u, oy + 9.5f * u);
                path.lineTo(ox + 12 * u, oy + 15.5f * u);
                path.lineTo(ox + 18 * u, oy + 9.5f * u);
                c.drawPath(path, paint);
                break;
            case ICON_CHEVRON_UP:
                path.moveTo(ox + 6 * u, oy + 14.5f * u);
                path.lineTo(ox + 12 * u, oy + 8.5f * u);
                path.lineTo(ox + 18 * u, oy + 14.5f * u);
                c.drawPath(path, paint);
                break;
            case ICON_MENU:
                // Asymmetric Swiss 3-bar drawer mark
                c.drawLine(ox + 4 * u, oy + 6.5f * u, ox + 20 * u, oy + 6.5f * u, paint);
                c.drawLine(ox + 4 * u, oy + 12 * u, ox + 14.5f * u, oy + 12 * u, paint);
                c.drawLine(ox + 4 * u, oy + 17.5f * u, ox + 18 * u, oy + 17.5f * u, paint);
                break;
            case ICON_TAG_MORE:
                // Custom tag/label badge silhouette with 3 dots inside
                path.moveTo(ox + 3.5f * u, oy + 8.2f * u);
                path.quadTo(ox + 3.5f * u, oy + 6.2f * u, ox + 5.5f * u, oy + 6.2f * u);
                path.lineTo(ox + 15.6f * u, oy + 6.2f * u);
                path.quadTo(ox + 16.6f * u, oy + 6.2f * u, ox + 17.3f * u, oy + 7.0f * u);
                path.lineTo(ox + 21.1f * u, oy + 11.3f * u);
                path.quadTo(ox + 21.7f * u, oy + 12.0f * u, ox + 21.1f * u, oy + 12.7f * u);
                path.lineTo(ox + 17.3f * u, oy + 17.0f * u);
                path.quadTo(ox + 16.6f * u, oy + 17.8f * u, ox + 15.6f * u, oy + 17.8f * u);
                path.lineTo(ox + 5.5f * u, oy + 17.8f * u);
                path.quadTo(ox + 3.5f * u, oy + 17.8f * u, ox + 3.5f * u, oy + 15.8f * u);
                path.close();
                c.drawPath(path, paint);
                paint.setStyle(Paint.Style.FILL);
                c.drawCircle(ox + 7.6f * u, oy + 12 * u, 1.25f * u, paint);
                c.drawCircle(ox + 11.4f * u, oy + 12 * u, 1.25f * u, paint);
                c.drawCircle(ox + 15.2f * u, oy + 12 * u, 1.25f * u, paint);
                break;
            case ICON_ARROW_UP:
                c.drawLine(ox + 12 * u, oy + 19 * u, ox + 12 * u, oy + 5.5f * u, paint);
                path.moveTo(ox + 6.5f * u, oy + 11 * u);
                path.lineTo(ox + 12 * u, oy + 5.5f * u);
                path.lineTo(ox + 17.5f * u, oy + 11 * u);
                c.drawPath(path, paint);
                break;
            case ICON_ARROW_DOWN:
                c.drawLine(ox + 12 * u, oy + 5 * u, ox + 12 * u, oy + 18.5f * u, paint);
                path.moveTo(ox + 6.5f * u, oy + 13 * u);
                path.lineTo(ox + 12 * u, oy + 18.5f * u);
                path.lineTo(ox + 17.5f * u, oy + 13 * u);
                c.drawPath(path, paint);
                break;
            case ICON_TEMPLATE:
                rect.set(ox + 4 * u, oy + 4 * u, ox + 20 * u, oy + 20 * u);
                c.drawRoundRect(rect, 2.5f * u, 2.5f * u, paint);
                c.drawLine(ox + 4 * u, oy + 9.5f * u, ox + 20 * u, oy + 9.5f * u, paint);
                c.drawLine(ox + 10 * u, oy + 9.5f * u, ox + 10 * u, oy + 20 * u, paint);
                break;
            case ICON_DRAG_HANDLE:
                // Clean 6-dot tactile grip handle for zero-flicker drag reordering
                paint.setStyle(Paint.Style.FILL);
                for (int r = 0; r < 3; r++) {
                    float cy = oy + (6.5f + r * 5.5f) * u;
                    c.drawCircle(ox + 9f * u, cy, 1.55f * u, paint);
                    c.drawCircle(ox + 15f * u, cy, 1.55f * u, paint);
                }
                break;
            default:
                break;
        }
    }
}
