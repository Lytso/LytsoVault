/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * Live TOTP countdown ring drawn via Canvas.
 */
package com.lytso.vault.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

public final class TotpRingView extends View {
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bounds = new RectF();
    private int remaining = 30;
    private int period = 30;
    private final int normalColor;
    private final int warnColor;
    private final int dangerColor;

    public TotpRingView(Context ctx, VaultTheme t) {
        super(ctx);
        this.normalColor = t.accent;
        this.warnColor = t.warn;
        this.dangerColor = t.danger;
        track.setStyle(Paint.Style.STROKE);
        track.setColor(t.border);
        arc.setStyle(Paint.Style.STROKE);
        arc.setStrokeCap(Paint.Cap.ROUND);
        text.setColor(t.text);
        text.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        text.setTextAlign(Paint.Align.CENTER);
    }

    public void update(int remaining, int period) {
        this.remaining = remaining;
        this.period = Math.max(1, period);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        float stroke = Math.max(4f, Math.min(w, h) * 0.10f);
        track.setStrokeWidth(stroke);
        arc.setStrokeWidth(stroke);
        arc.setColor(remaining <= 3 ? dangerColor : remaining <= 7 ? warnColor : normalColor);
        bounds.set(stroke, stroke, w - stroke, h - stroke);
        c.drawArc(bounds, 0, 360, false, track);
        float sweep = 360f * (remaining / (float) period);
        c.drawArc(bounds, -90f, sweep, false, arc);
        text.setTextSize(Math.min(w, h) * 0.34f);
        Paint.FontMetrics fm = text.getFontMetrics();
        float y = h / 2f - (fm.ascent + fm.descent) / 2f;
        c.drawText(String.valueOf(remaining), w / 2f, y, text);
    }
}
