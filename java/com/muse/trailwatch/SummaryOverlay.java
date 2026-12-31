package com.muse.trailwatch;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

import java.util.Locale;

/**
 * Post-workout summary shown when recording stops, styled after a Garmin lap summary:
 * green hiker icon, mini track silhouette, distance, time, ascent and a clear close button.
 */
public class SummaryOverlay extends View {
    private final Paint bg = new Paint();
    private final Paint green = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint greenSoft = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint big = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint num = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint unit = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint btnBg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint btnStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint btnText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final float d;
    private Track track;
    private RectF closeRect = new RectF();
    private OnClose onClose;

    public interface OnClose {
        void onClose();
    }

    public SummaryOverlay(Context c) {
        super(c);
        d = getResources().getDisplayMetrics().density;
        bg.setColor(0xFF000000);
        green.setColor(0xFF2FD44E);
        greenSoft.setColor(0x552FD44E);
        big.setColor(0xFFF2EEF8);
        big.setTextAlign(Paint.Align.LEFT);
        big.setTextSize(25f * d);
        big.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        num.setColor(0xFFF2EEF8);
        num.setTextAlign(Paint.Align.LEFT);
        num.setTextSize(15.5f * d);
        num.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        unit.setColor(0xFFBDB8C8);
        unit.setTextAlign(Paint.Align.LEFT);
        unit.setTextSize(10f * d);
        label.setColor(0xFFB8B4C0);
        label.setTextAlign(Paint.Align.LEFT);
        label.setTextSize(9.5f * d);
        btnBg.setColor(0xFF1E3D26);
        btnStroke.setColor(0xFF43D863);
        btnStroke.setStyle(Paint.Style.STROKE);
        btnStroke.setStrokeWidth(1.2f * d);
        btnText.setColor(0xFFFFFFFF);
        btnText.setTextAlign(Paint.Align.CENTER);
        btnText.setTextSize(11f * d);
        btnText.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        dot.setColor(0xFFFFFFFF);
        dot.setStyle(Paint.Style.FILL);
        setVisibility(GONE);
        setClickable(true);
    }

    public boolean isOpen() {
        return getVisibility() == VISIBLE;
    }

    public void show(Track t, OnClose cb) {
        this.track = t;
        this.onClose = cb;
        setVisibility(VISIBLE);
        bringToFront();
        invalidate();
    }

    public void hide() {
        setVisibility(GONE);
        track = null;
        OnClose cb = onClose;
        onClose = null;
        if (cb != null) cb.onClose();
    }

    private static float base(Paint p, float top, float height) {
        return top + height / 2f - (p.descent() + p.ascent()) / 2f;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        canvas.drawRect(0, 0, w, h, bg);
        Track t = track;
        if (t == null) return;

        float cx = w / 2f;
        drawHiker(canvas, cx, 22f * d);

        // Mini track silhouette, fitted into a box on the left.
        float bx = 21f * d, by = 45f * d, bw = 64f * d, bh = 56f * d;
        drawMiniTrack(canvas, t, bx, by, bw, bh);

        // Distance (km) on the right of the silhouette.
        String dist = String.format(Locale.US, "%.2f", t.distanceM / 1000.0);
        float distX = 93f * d;
        canvas.drawText(dist, distX, base(big, 55f * d, 34f * d), big);
        canvas.drawText("km", distX + 2f * d, base(unit, 86f * d, 12f * d), unit);

        // Time and cumulative ascent.
        String timeTxt = GpxUtils.formatDuration(t.durationMs);
        String ascTxt = Double.isNaN(t.ascentM) ? "--" : String.format(Locale.US, "%.0f", t.ascentM);
        float row1 = 105f * d, row2 = 120f * d;
        canvas.drawText("时间", 35f * d, base(label, row1, 13f * d), label);
        canvas.drawText("累计爬升", 108f * d, base(label, row1, 13f * d), label);
        canvas.drawText(timeTxt, 35f * d, base(num, row2, 20f * d), num);
        canvas.drawText(ascTxt, 108f * d, base(num, row2, 20f * d), num);
        if (!Double.isNaN(t.ascentM)) {
            float ascW = num.measureText(ascTxt);
            canvas.drawText("m", 108f * d + ascW + 2f * d, base(unit, row2 + 5f * d, 15f * d), unit);
        }

        // Average speed.
        String speedTxt = "--";
        if (t.durationMs > 1000L) {
            double kmh = t.distanceM / (t.durationMs / 1000.0) * 3.6;
            speedTxt = String.format(Locale.US, "均速 %.1f km/h", kmh);
        }
        canvas.drawText(speedTxt, cx - label.measureText(speedTxt) / 2f, base(label, 141f * d, 12f * d), label);

        // Explicit close button, comfortably inside the round display.
        float bwBtn = 66f * d, bhBtn = 24f * d;
        closeRect.set(cx - bwBtn / 2f, 155f * d, cx + bwBtn / 2f, 155f * d + bhBtn);
        canvas.drawRoundRect(closeRect, bhBtn / 2f, bhBtn / 2f, btnBg);
        canvas.drawRoundRect(closeRect, bhBtn / 2f, bhBtn / 2f, btnStroke);
        canvas.drawText("关闭", cx, base(btnText, closeRect.top, closeRect.height()), btnText);
    }

    private void drawMiniTrack(Canvas canvas, Track t, float bx, float by, float bw, float bh) {
        if (t.wx == null || t.wx.length < 2) return;
        float pad = 4f * d;
        double spanX = t.maxX - t.minX, spanY = t.maxY - t.minY;
        double scale = Math.min((bw - 2 * pad) / Math.max(spanX, 1e-4),
                (bh - 2 * pad) / Math.max(spanY, 1e-4));
        float ox = bx + (float) ((bw - spanX * scale) / 2.0 - t.minX * scale);
        float oy = by + (float) ((bh - spanY * scale) / 2.0 - t.minY * scale);

        Path path = new Path();
        for (int i = 0; i < t.wx.length; i++) {
            float x = (float) (t.wx[i] * scale) + ox;
            float y = (float) (t.wy[i] * scale) + oy;
            if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
        }
        Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        line.setColor(0xFF2FD44E);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(2.2f * d);
        line.setStrokeJoin(Paint.Join.ROUND);
        line.setStrokeCap(Paint.Cap.ROUND);
        canvas.drawPath(path, line);

        float sx = (float) (t.wx[0] * scale) + ox;
        float sy = (float) (t.wy[0] * scale) + oy;
        canvas.drawCircle(sx, sy, 2.6f * d, dot);
        float ex = (float) (t.wx[t.wx.length - 1] * scale) + ox;
        float ey = (float) (t.wy[t.wy.length - 1] * scale) + oy;
        Paint end = new Paint(Paint.ANTI_ALIAS_FLAG);
        end.setColor(0xFFFF8A3D);
        end.setStyle(Paint.Style.FILL);
        canvas.drawCircle(ex, ey, 2.6f * d, end);
    }

    /** Simple green hiker pictogram, matching the reference summary screen. */
    private void drawHiker(Canvas canvas, float cx, float cy) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xFF2FD44E);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.8f * d);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setColor(0xFF2FD44E);
        fill.setStyle(Paint.Style.FILL);

        canvas.drawCircle(cx + 0.5f * d, cy - 9f * d, 2.4f * d, fill);
        // backpack
        RectF pack = new RectF(cx - 5.5f * d, cy - 5.5f * d, cx - 1.5f * d, cy + 1f * d);
        canvas.drawRoundRect(pack, 1f * d, 1f * d, fill);
        // torso, arms, legs
        canvas.drawLine(cx - 0.5f * d, cy - 5f * d, cx + 1f * d, cy + 2f * d, p);
        canvas.drawLine(cx + 0f * d, cy - 4f * d, cx + 5f * d, cy - 1f * d, p);
        canvas.drawLine(cx + 1f * d, cy + 2f * d, cx - 3.5f * d, cy + 8.5f * d, p);
        canvas.drawLine(cx + 1f * d, cy + 2f * d, cx + 5f * d, cy + 8.5f * d, p);
        // trekking poles
        canvas.drawLine(cx + 5f * d, cy - 1f * d, cx + 7.5f * d, cy + 9.5f * d, p);
        canvas.drawLine(cx - 3.5f * d, cy + 1f * d, cx - 7.5f * d, cy + 9.5f * d, p);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_UP) {
            RectF hit = new RectF(closeRect.left - 8f * d, closeRect.top - 8f * d,
                    closeRect.right + 8f * d, closeRect.bottom + 8f * d);
            if (hit.contains(e.getX(), e.getY())) {
                hide();
            }
        }
        return true;
    }
}
