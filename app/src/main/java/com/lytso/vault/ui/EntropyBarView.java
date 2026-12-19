/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * Segmented Swiss-Terminal entropy meter drawn via Canvas.
 */
package com.lytso.vault.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

public final class EntropyBarView extends View {
    private static final int SEGMENTS = 12;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final VaultTheme theme;
    private int bits = 0;

    public EntropyBarView(Context ctx, VaultTheme theme) {
        super(ctx);
        this.theme = theme;
    }

    public void setBits(int bits) {
        this.bits = bits;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        float gap = VaultTheme.dp(getContext(), 4f);
        float segW = (w - gap * (SEGMENTS - 1)) / SEGMENTS;
        int filled = Math.min(SEGMENTS, Math.max(0, (int) Math.ceil(bits / 10.0)));
        int fillColor = bits >= 80 ? theme.secondary : bits >= 50 ? theme.accent : bits >= 30 ? theme.warn : theme.danger;
        for (int i = 0; i < SEGMENTS; i++) {
            paint.setColor(i < filled ? fillColor : theme.border);
            float x = i * (segW + gap);
            rect.set(x, 0, x + segW, h);
            c.drawRoundRect(rect, h / 2f, h / 2f, paint);
        }
    }
}
