package com.muse.trailwatch;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** Small circular floating button with a vector icon drawn in code. */
public class CircleButton extends View {
    public static final int ICON_LOCATE = 0;
    public static final int ICON_RECORD = 1;
    public static final int ICON_STOP = 2;
    public static final int ICON_MENU = 3;

    private int icon = ICON_MENU;
    private int bgColor = 0xCC1B1B1B;
    private int iconColor = 0xFFFFFFFF;
    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;

    public CircleButton(Context c) {
        super(c);
        density = getResources().getDisplayMetrics().density;
        bg.setStyle(Paint.Style.FILL);
        fg.setStyle(Paint.Style.FILL);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        setClickable(true);
        setFocusable(true);
    }

    public void setIcon(int icon) {
        this.icon = icon;
        invalidate();
    }

    public int getIcon() {
        return icon;
    }

    public void setBgColor(int color) {
        if (bgColor != color) {
            bgColor = color;
            invalidate();
        }
    }

    public void setIconColor(int color) {
        if (iconColor != color) {
            iconColor = color;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        float cx = w / 2f, cy = h / 2f;
        float r = Math.min(w, h) / 2f - 1.5f * density;
        bg.setColor(bgColor);
        int alpha = isPressed() ? 150 : 255;
        bg.setAlpha(alpha);
        canvas.drawCircle(cx, cy, r, bg);

        fg.setColor(iconColor);
        fg.setAlpha(alpha);
        stroke.setColor(iconColor);
        stroke.setAlpha(alpha);
        float d = density;
        switch (icon) {
            case ICON_LOCATE: {
                stroke.setStrokeWidth(1.7f * d);
                canvas.drawCircle(cx, cy, 5.6f * d, stroke);
                canvas.drawCircle(cx, cy, 2.1f * d, fg);
                for (int i = 0; i < 4; i++) {
                    canvas.save();
                    canvas.rotate(i * 90f, cx, cy);
                    canvas.drawLine(cx, cy - 6.4f * d, cx, cy - 9.2f * d, stroke);
                    canvas.restore();
                }
                break;
            }
            case ICON_RECORD: {
                fg.setColor(0xFFFF4D4D);
                fg.setAlpha(alpha);
                canvas.drawCircle(cx, cy, 5.8f * d, fg);
                break;
            }
            case ICON_STOP: {
                RectF rr = new RectF(cx - 5.2f * d, cy - 5.2f * d, cx + 5.2f * d, cy + 5.2f * d);
                canvas.drawRoundRect(rr, 1.6f * d, 1.6f * d, fg);
                break;
            }
            case ICON_MENU:
            default: {
                stroke.setStrokeWidth(1.8f * d);
                canvas.drawLine(cx - 5.5f * d, cy - 4.2f * d, cx + 5.5f * d, cy - 4.2f * d, stroke);
                canvas.drawLine(cx - 5.5f * d, cy, cx + 5.5f * d, cy, stroke);
                canvas.drawLine(cx - 5.5f * d, cy + 4.2f * d, cx + 5.5f * d, cy + 4.2f * d, stroke);
                break;
            }
        }
    }

    @Override
    public void setPressed(boolean pressed) {
        super.setPressed(pressed);
        invalidate();
    }
}
