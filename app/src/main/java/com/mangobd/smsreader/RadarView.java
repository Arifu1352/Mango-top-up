package com.mangobd.smsreader;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** Radar sweep on the home page. It only animates while it can be seen. */
public class RadarView extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix turn = new Matrix();
    public RadarView(Context c) { super(c); }

    @Override protected void onDraw(Canvas canvas) {
        float x = getWidth() / 2f, y = getHeight() / 2f, r = Math.min(x, y) - 4;
        float angle = (System.currentTimeMillis() % 3000) * 0.12f;
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xCC06231F);
        canvas.drawCircle(x, y, r, p);
        SweepGradient sweep = new SweepGradient(x, y, new int[]{0x0000E5A8, 0x0000E5A8, 0xAA00E5A8}, new float[]{0f, 0.65f, 1f});
        turn.setRotate(angle, x, y);
        sweep.setLocalMatrix(turn);
        p.setShader(sweep);
        canvas.drawCircle(x, y, r, p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2);
        p.setColor(0x8800E5A8);
        for (int i = 1; i <= 4; i++) canvas.drawCircle(x, y, r * i / 4, p);
        canvas.drawLine(x - r, y, x + r, y, p);
        canvas.drawLine(x, y - r, x, y + r, p);
        p.setStrokeWidth(5);
        p.setColor(0xFF00E5A8);
        double a = Math.toRadians(angle);
        canvas.drawLine(x, y, x + (float) Math.cos(a) * r, y + (float) Math.sin(a) * r, p);
        p.setStyle(Paint.Style.FILL);
        canvas.drawCircle(x, y, 8, p);
        if (isShown()) postInvalidateDelayed(40);
    }
}
