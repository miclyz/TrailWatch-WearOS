package com.muse.trailwatch;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

/** Compact round-screen friendly help overlay (tap anywhere to close). */
public class HelpOverlay extends View {
    private static final String[] LINES = {
            "单指拖动：移动地图",
            "单指双击：放大一级",
            "双指双击：缩小一级",
            "双指捏合：缩小/放大",
            "左下键：回到定位并跟随",
            "中间键：开始/停止记录",
            "右下键：打开菜单",
            "菜单：地图/轨迹/导出/退出",
            "滑动不退出，停止自动存GPX"
    };

    private String titleText = "操作说明";
    private String[] lines = LINES;
    private String footText = "点按任意处关闭";

    private final Paint scrim = new Paint();
    private final Paint panel = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bodyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint footPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;

    public HelpOverlay(Context c) {
        super(c);
        d = getResources().getDisplayMetrics().density;
        scrim.setColor(0xD0000000);
        panel.setColor(0xF0222222);
        titlePaint.setColor(0xFFFFFFFF);
        titlePaint.setTextAlign(Paint.Align.CENTER);
        titlePaint.setTextSize(10.5f * d);
        titlePaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        bodyPaint.setColor(0xFFEAEAEA);
        bodyPaint.setTextAlign(Paint.Align.LEFT);
        bodyPaint.setTextSize(8.3f * d);
        footPaint.setColor(0xAAFFFFFF);
        footPaint.setTextAlign(Paint.Align.CENTER);
        footPaint.setTextSize(7.5f * d);
        setVisibility(GONE);
        setClickable(true);
    }

    public boolean isOpen() {
        return getVisibility() == VISIBLE;
    }

    public void setContent(String title, String[] content, String foot) {
        titleText = title;
        lines = content != null && content.length > 0 ? content : LINES;
        footText = foot != null ? foot : "点按任意处关闭";
    }

    public void resetContent() {
        titleText = "操作说明";
        lines = LINES;
        footText = "点按任意处关闭";
    }

    public void show() {
        setVisibility(VISIBLE);
        bringToFront();
        invalidate();
    }

    public void hide() {
        setVisibility(GONE);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        canvas.drawRect(0, 0, w, h, scrim);

        float pw = Math.min(140f * d, w - 28f * d);
        float lineH = 10.5f * d;
        float padX = 9f * d;
        float topPad = 9f * d;
        float titleH = 13f * d;
        float gap = 4f * d;
        float footH = 11f * d;
        float ph = topPad + titleH + gap + lines.length * lineH + footH;

        // Fit the panel strictly inside the round watch display.
        float radius = Math.min(w, h) / 2f;
        float maxH = (float) (2.0 * Math.sqrt(Math.max(1.0, radius * radius - (pw / 2f) * (pw / 2f)))) - 14f * d;
        if (ph > maxH) {
            lineH = Math.max(8.0f * d, (maxH - topPad - titleH - gap - footH) / lines.length);
            ph = topPad + titleH + gap + lines.length * lineH + footH;
        }

        float left = (w - pw) / 2f;
        float top = (h - ph) / 2f;
        RectF r = new RectF(left, top, left + pw, top + ph);
        canvas.drawRoundRect(r, 10f * d, 10f * d, panel);

        float cx = w / 2f;
        float titleBase = top + topPad + titleH / 2f - (titlePaint.descent() + titlePaint.ascent()) / 2f;
        canvas.drawText(titleText, cx, titleBase, titlePaint);

        float y = top + topPad + titleH + gap;
        for (int i = 0; i < lines.length; i++) {
            float base = y + i * lineH + lineH / 2f - (bodyPaint.descent() + bodyPaint.ascent()) / 2f;
            canvas.drawText(lines[i], left + padX, base, bodyPaint);
        }
        canvas.drawText(footText, cx,
                top + ph - footH / 2f - (footPaint.descent() + footPaint.ascent()) / 2f, footPaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_UP) {
            hide();
        }
        return true;
    }
}
