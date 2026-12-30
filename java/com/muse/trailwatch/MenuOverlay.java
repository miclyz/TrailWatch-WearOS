package com.muse.trailwatch;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/** Round-friendly full-screen menu: a dark scrim with a centred, scrollable list of pill buttons. */
public class MenuOverlay extends View {
    public interface OnPick {
        void onPick(int index);
    }

    public interface OnClose {
        void onClose();
    }

    private String[] items = new String[0];
    private int checked = -1;
    private OnPick pick;
    private OnClose close;

    private final Paint scrim = new Paint();
    private final Paint pill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pillSel = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pillPressed = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint chevron = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private final float itemH;
    private final float gap;
    private final float topPad;
    private final float bottomPad;
    private final int touchSlop;

    private float scrollY = 0f;
    private float maxScroll = 0f;
    private float downY = 0f;
    private float downScroll = 0f;
    private boolean dragging = false;
    private int pressedIndex = -1;

    public MenuOverlay(Context c) {
        super(c);
        density = getResources().getDisplayMetrics().density;
        itemH = 31f * density;
        gap = 4f * density;
        topPad = 15f * density;
        bottomPad = 18f * density;
        touchSlop = ViewConfiguration.get(c).getScaledTouchSlop();
        scrim.setColor(0xC8000000);
        pill.setColor(0xE6252525);
        pillSel.setColor(0xE6196FD2);
        pillPressed.setColor(0xE6454545);
        text.setColor(0xFFFFFFFF);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(12.5f * density);
        text.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        chevron.setColor(0x99FFFFFF);
        chevron.setStyle(Paint.Style.FILL);
        setVisibility(GONE);
        setClickable(true);
    }

    public boolean isOpen() {
        return getVisibility() == VISIBLE;
    }

    public void show(String[] items, int checked, OnPick p, OnClose c) {
        this.items = items == null ? new String[0] : items;
        this.checked = checked;
        this.pick = p;
        this.close = c;
        this.scrollY = 0f;
        this.pressedIndex = -1;
        this.dragging = false;
        setVisibility(VISIBLE);
        bringToFront();
        invalidate();
    }

    public void hide() {
        setVisibility(GONE);
        pick = null;
        close = null;
        pressedIndex = -1;
    }

    private float listW() {
        float w = getWidth() - 56f * density;
        return Math.min(140f * density, Math.max(80f * density, w));
    }

    private float totalHeight() {
        int n = items.length;
        return n == 0 ? 0 : n * itemH + (n - 1) * gap;
    }

    private float x0() {
        return (getWidth() - listW()) / 2f;
    }

    private int indexAt(float x, float y) {
        float lx0 = x0();
        if (x < lx0 - 12f * density || x > lx0 + listW() + 12f * density) return -1;
        float local = y + scrollY - topPad;
        if (local < 0) return -1;
        float step = itemH + gap;
        int idx = (int) (local / step);
        if (idx < 0 || idx >= items.length) return -1;
        float off = local - idx * step;
        if (off > itemH) return -1;
        return idx;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        canvas.drawRect(0, 0, w, h, scrim);
        float avail = h - topPad - bottomPad;
        maxScroll = Math.max(0f, totalHeight() - avail);
        if (scrollY > maxScroll) scrollY = maxScroll;
        if (scrollY < 0) scrollY = 0;

        float lw = listW();
        float lx = x0();
        RectF r = new RectF();
        float step = itemH + gap;
        for (int i = 0; i < items.length; i++) {
            float top = topPad + i * step - scrollY;
            float bottom = top + itemH;
            if (bottom < -2 || top > h + 2) continue;
            Paint bg = (i == checked) ? pillSel : (i == pressedIndex ? pillPressed : pill);
            r.set(lx, top, lx + lw, bottom);
            canvas.drawRoundRect(r, itemH / 2f, itemH / 2f, bg);
            String label = TextUtils.ellipsize(items[i], text, lw - 20f * density, TextUtils.TruncateAt.END).toString();
            float ty = top + itemH / 2f - (text.descent() + text.ascent()) / 2f;
            canvas.drawText(label, w / 2f, ty, text);
        }

        // scroll hints
        if (maxScroll > 0) {
            if (scrollY > 1f) {
                Path p = new Path();
                float cx = w / 2f, cy = 10f * density;
                p.moveTo(cx, cy - 3.5f * density);
                p.lineTo(cx - 5f * density, cy + 2.5f * density);
                p.lineTo(cx + 5f * density, cy + 2.5f * density);
                p.close();
                canvas.drawPath(p, chevron);
            }
            if (scrollY < maxScroll - 1f) {
                Path p = new Path();
                float cx = w / 2f, cy = h - 11f * density;
                p.moveTo(cx, cy + 3.5f * density);
                p.lineTo(cx - 5f * density, cy - 2.5f * density);
                p.lineTo(cx + 5f * density, cy - 2.5f * density);
                p.close();
                canvas.drawPath(p, chevron);
            }
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downY = y;
                downScroll = scrollY;
                dragging = false;
                pressedIndex = indexAt(x, y);
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (Math.abs(y - downY) > touchSlop) {
                    if (!dragging) {
                        dragging = true;
                        pressedIndex = -1;
                    }
                    scrollY = Math.max(0f, Math.min(maxScroll, downScroll - (y - downY)));
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (!dragging) {
                    int idx = indexAt(x, y);
                    pressedIndex = -1;
                    invalidate();
                    if (idx >= 0 && idx < items.length) {
                        OnPick p = pick;
                        if (p != null) p.onPick(idx);
                    } else {
                        float lx0 = x0();
                        if (x < lx0 - 12f * density || x > lx0 + listW() + 12f * density) {
                            OnClose c = close;
                            if (c != null) c.onClose();
                        }
                    }
                }
                dragging = false;
                return true;
            case MotionEvent.ACTION_CANCEL:
                pressedIndex = -1;
                dragging = false;
                invalidate();
                return true;
            default:
                return super.onTouchEvent(e);
        }
    }
}
