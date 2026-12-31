package com.muse.trailwatch;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;

/** Custom slippy map view: Gaode tiles, locally rendered contour overlay, track and location. */
public class MapView extends View {
    public interface Listener {
        void onUserPan();
    }

    public static final double MIN_ZOOM = 10.0;
    public static final double MAX_ZOOM = 18.0;
    public static final double DEFAULT_LAT = 30.2470;
    public static final double DEFAULT_LON = 120.1530;

    private final TileCache tiles;
    private final ContourEngine contours;
    private TileSource src = TileSource.GAODE;

    private double centerX, centerY; // z15 world px in display (GCJ-02) space
    private double zoom = 15.0;
    private final float density;

    private boolean hasLocation;
    private double locX, locY;
    private float locAcc = 0f, locBearing = 0f;
    private boolean hasBearing;

    private Track track;

    private Listener listener;
    private final GestureDetector gesture;
    private ValueAnimator zoomAnim;
    // custom pinch state (two-finger zoom + pan)
    private boolean pinchActive;
    private boolean pinchMoved;
    private boolean suppressScroll;
    private float pinchPrevDist;
    private float pinchPrevMidX, pinchPrevMidY;

    private final Paint tilePaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint hsPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint minorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint indexPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelHalo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackOutline = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint accFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint accStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotRing = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arrowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint markerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hintBg = new Paint(Paint.ANTI_ALIAS_FLAG);

    private boolean sawTile;
    private long sourceChangedAt;
    private boolean followMode = true;
    // custom multi-finger double-tap detection (1 finger = zoom in, 2 fingers = zoom out)
    private int tapMaxPointers;
    private boolean tapMoved;
    private boolean tapScaled;
    private long tapDownTime;
    private float tapDownX, tapDownY;
    private long lastTapUpTime;
    private int lastTapPointers;
    private float lastTapX, lastTapY;
    private final int touchSlop;

    public MapView(Context c, TileCache tiles, ContourEngine contours) {
        super(c);
        this.tiles = tiles;
        this.contours = contours;
        density = getResources().getDisplayMetrics().density;

        tilePaint.setFilterBitmap(true);
        hsPaint.setFilterBitmap(true);

        minorPaint.setStyle(Paint.Style.STROKE);
        minorPaint.setColor(0xAAB07028);
        minorPaint.setStrokeCap(Paint.Cap.ROUND);

        indexPaint.setStyle(Paint.Style.STROKE);
        indexPaint.setColor(0xE08B4513);
        indexPaint.setStrokeCap(Paint.Cap.ROUND);

        labelPaint.setColor(0xFF5D2E0C);
        labelPaint.setFakeBoldText(true);
        labelPaint.setTextAlign(Paint.Align.LEFT);
        labelHalo.setColor(0xE6FFFFFF);
        labelHalo.setStyle(Paint.Style.STROKE);
        labelHalo.setStrokeJoin(Paint.Join.ROUND);
        labelHalo.setTextAlign(Paint.Align.LEFT);

        trackOutline.setStyle(Paint.Style.STROKE);
        trackOutline.setColor(0xE6FFFFFF);
        trackOutline.setStrokeCap(Paint.Cap.ROUND);
        trackOutline.setStrokeJoin(Paint.Join.ROUND);
        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setColor(0xFFE64A19);
        trackPaint.setStrokeCap(Paint.Cap.ROUND);
        trackPaint.setStrokeJoin(Paint.Join.ROUND);

        accFill.setStyle(Paint.Style.FILL);
        accFill.setColor(0x2A2196F3);
        accStroke.setStyle(Paint.Style.STROKE);
        accStroke.setColor(0x662196F3);
        dotFill.setStyle(Paint.Style.FILL);
        dotFill.setColor(0xFF1E88E5);
        dotRing.setStyle(Paint.Style.STROKE);
        dotRing.setColor(Color.WHITE);
        arrowPaint.setStyle(Paint.Style.FILL);
        arrowPaint.setColor(0xFF1565C0);

        markerPaint.setStyle(Paint.Style.FILL);

        hintPaint.setColor(Color.WHITE);
        hintPaint.setTextAlign(Paint.Align.CENTER);
        hintPaint.setFakeBoldText(true);
        hintBg.setColor(0xCC202020);

        gesture = new GestureDetector(c, new GestureListener());
        touchSlop = android.view.ViewConfiguration.get(c).getScaledTouchSlop();

        setBackgroundColor(0xFFE9E6DF);

        tiles.setCallback(new TileCache.Callback() {
            @Override public void onTileReady() {
                postInvalidate();
            }
        });
        contours.setCallback(new ContourEngine.Callback() {
            @Override public void onContourReady() {
                postInvalidate();
            }
        });

        double[] d = Geo.wgsToGcjWorld(DEFAULT_LAT, DEFAULT_LON);
        centerX = d[0];
        centerY = d[1];
        sourceChangedAt = System.currentTimeMillis();
    }

    public void setListener(Listener l) {
        listener = l;
    }

    public void setFollowMode(boolean follow) {
        followMode = follow;
    }

    public void setSource(TileSource s) {
        if (s == null) s = TileSource.GAODE;
        src = s;
        sawTile = false;
        sourceChangedAt = System.currentTimeMillis();
        invalidate();
    }

    public TileSource getSource() {
        return src;
    }

    private double scale() {
        return density * Math.pow(2.0, zoom - 15.0);
    }

    private void clampCenter() {
        centerX = Geo.clamp(centerX, 0, Geo.WORLD);
        centerY = Geo.clamp(centerY, 0, Geo.WORLD);
    }

    public void setCenterWorld(double wx, double wy) {
        centerX = wx;
        centerY = wy;
        clampCenter();
        invalidate();
    }

    public double[] getCenterWorld() {
        return new double[]{centerX, centerY};
    }

    public double getZoom() {
        return zoom;
    }

    public void setZoom(double z) {
        zoom = Geo.clamp(z, MIN_ZOOM, MAX_ZOOM);
        invalidate();
    }

    public void setView(double wx, double wy, double z) {
        centerX = wx;
        centerY = wy;
        zoom = Geo.clamp(z, MIN_ZOOM, MAX_ZOOM);
        clampCenter();
        invalidate();
    }

    public void setLocation(double wx, double wy, float accM, float bearing, boolean bearingValid) {
        locX = wx;
        locY = wy;
        locAcc = accM;
        locBearing = bearing;
        hasBearing = bearingValid;
        hasLocation = true;
        invalidate();
    }

    public void clearLocation() {
        hasLocation = false;
        invalidate();
    }

    public void setTrack(Track t) {
        track = t;
        invalidate();
    }

    /** Zooms/pans so the track fits between the top and bottom padding. */
    public void fitTrack(Track t, int padTop, int padBottom, int padSide) {
        if (t == null || t.points.size() == 0 || getWidth() == 0) return;
        double bw = Math.max(t.maxX - t.minX, 1.0);
        double bh = Math.max(t.maxY - t.minY, 1.0);
        double availW = Math.max(40, getWidth() - 2 * padSide);
        double availH = Math.max(40, getHeight() - padTop - padBottom);
        double s = Math.min(availW / bw, availH / bh);
        double z = 15.0 + Math.log(s / density) / Math.log(2.0);
        z = Geo.clamp(z, MIN_ZOOM, 17.0);
        centerX = (t.minX + t.maxX) / 2.0;
        centerY = (t.minY + t.maxY) / 2.0 - (padBottom - padTop) / (2.0 * scaleAt(z));
        zoom = z;
        clampCenter();
        invalidate();
    }

    private double scaleAt(double z) {
        return density * Math.pow(2.0, z - 15.0);
    }

    /** Smoothly zooms to a given zoom level, keeping the focal point fixed. */
    public void animateZoom(double target, float fx, float fy) {
        target = Geo.clamp(target, MIN_ZOOM, MAX_ZOOM);
        if (zoomAnim != null) zoomAnim.cancel();
        final double s0 = scale();
        final double wx = centerX + (fx - getWidth() / 2.0) / s0;
        final double wy = centerY + (fy - getHeight() / 2.0) / s0;
        zoomAnim = ValueAnimator.ofFloat((float) zoom, (float) target);
        zoomAnim.setDuration(220);
        zoomAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) {
                zoom = (Float) a.getAnimatedValue();
                double s = scale();
                centerX = wx - (fx - getWidth() / 2.0) / s;
                centerY = wy - (fy - getHeight() / 2.0) / s;
                clampCenter();
                invalidate();
            }
        });
        zoomAnim.start();
    }

    // ------------------------------------------------------------------ drawing

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;
        final double scale = scale();
        final double halfW = w / 2.0 / scale;
        final double halfH = h / 2.0 / scale;

        // ---------- base tiles
        int tileZ = (src.kind == TileSource.KIND_OFFLINE)
                ? tiles.offlineZoom(zoom) : (int) Math.round(zoom);
        if (tileZ < src.minZ) tileZ = src.minZ;
        if (tileZ > src.maxZ) tileZ = src.maxZ;
        final double tw = 256.0 * Math.pow(2.0, 15 - tileZ);
        int maxIdx = (1 << tileZ) - 1;
        int x0 = (int) Math.floor((centerX - halfW) / tw);
        int x1 = (int) Math.floor((centerX + halfW) / tw);
        int y0 = (int) Math.floor((centerY - halfH) / tw);
        int y1 = (int) Math.floor((centerY + halfH) / tw);
        if (x0 < 0) x0 = 0;
        if (y0 < 0) y0 = 0;
        if (x1 > maxIdx) x1 = maxIdx;
        if (y1 > maxIdx) y1 = maxIdx;
        float tileScreen = (float) (tw * scale);
        TileSource base = (src.kind == TileSource.KIND_OFFLINE) ? TileSource.OFFLINE
                : ((src.kind == TileSource.KIND_SAT) ? TileSource.SAT : TileSource.GAODE);
        RectF rect = new RectF();
        for (int ty = y0; ty <= y1; ty++) {
            for (int tx = x0; tx <= x1; tx++) {
                Bitmap b = tiles.get(base, tileZ, tx, ty);
                if (b == null) continue;
                float sx = (float) ((tx * tw - centerX) * scale + w / 2.0);
                float sy = (float) ((ty * tw - centerY) * scale + h / 2.0);
                rect.set(sx, sy, sx + tileScreen, sy + tileScreen);
                canvas.drawBitmap(b, null, rect, tilePaint);
                sawTile = true;
            }
        }

        // ---------- contour overlay
        if (src.kind == TileSource.KIND_CONTOUR) {
            drawContours(canvas, w, h, scale, halfW, halfH);
        }

        // ---------- track
        if (track != null && track.wx != null && track.wx.length > 1) {
            drawTrack(canvas, w, h, scale);
        }

        // ---------- current location
        if (hasLocation) {
            drawLocation(canvas, w, h, scale);
        }

        // ---------- loading / failure hint
        long dt = System.currentTimeMillis() - sourceChangedAt;
        if (!sawTile && dt > 1200) {
            String msg = src.kind == TileSource.KIND_OFFLINE
                    ? "无离线瓦片，请切换图层"
                    : (dt > 9000 ? "地图加载失败，请检查网络" : "地图加载中…");
            hintPaint.setTextSize(12f * density);
            float tw2 = hintPaint.measureText(msg);
            float cx = w / 2f, cy = h * 0.46f;
            rect.set(cx - tw2 / 2 - 10 * density, cy - 11 * density, cx + tw2 / 2 + 10 * density, cy + 9 * density);
            canvas.drawRoundRect(rect, 12 * density, 12 * density, hintBg);
            canvas.drawText(msg, cx, cy + 4.5f * density, hintPaint);
            postInvalidateDelayed(src.kind == TileSource.KIND_OFFLINE ? 1500 : 400);
        }
    }

    private void drawContours(Canvas canvas, int w, int h, double scale, double halfW, double halfH) {
        int ez = ContourEngine.elevationZoomFor(zoom);
        final double etw = 256.0 * Math.pow(2.0, 15 - ez);
        final double margin = 160.0;
        int maxIdx = (1 << ez) - 1;
        int x0 = (int) Math.floor((centerX - halfW - margin) / etw);
        int x1 = (int) Math.floor((centerX + halfW + margin) / etw);
        int y0 = (int) Math.floor((centerY - halfH - margin) / etw);
        int y1 = (int) Math.floor((centerY + halfH + margin) / etw);
        if (x0 < 0) x0 = 0;
        if (y0 < 0) y0 = 0;
        if (x1 > maxIdx) x1 = maxIdx;
        if (y1 > maxIdx) y1 = maxIdx;

        // visible tile range (for contours, no margin needed)
        int vx0 = (int) Math.floor((centerX - halfW) / etw);
        int vx1 = (int) Math.floor((centerX + halfW) / etw);
        int vy0 = (int) Math.floor((centerY - halfH) / etw);
        int vy1 = (int) Math.floor((centerY + halfH) / etw);

        RectF r = new RectF();
        boolean labels = zoom >= 14.0;
        float labelSize = (float) (9.5 * density / scale);
        labelPaint.setTextSize(labelSize);
        labelHalo.setTextSize(labelSize);
        labelHalo.setStrokeWidth((float) (2.4 * density / scale));
        minorPaint.setStrokeWidth((float) (1.0 * density / scale));
        indexPaint.setStrokeWidth((float) (1.6 * density / scale));
        double fscale = scale;

        for (int ty = y0; ty <= y1; ty++) {
            for (int tx = x0; tx <= x1; tx++) {
                ContourEngine.CTile ct = contours.get(ez, tx, ty);
                if (ct == null) continue;

                // hillshade (shifted by the GCJ-WGS offset so it matches the base map)
                if (ct.hillshade != null && zoom >= 11.5) {
                    float sx = (float) ((ct.originX + ct.shiftX - centerX) * fscale + w / 2.0);
                    float sy = (float) ((ct.originY + ct.shiftY - centerY) * fscale + h / 2.0);
                    float size = (float) (ct.size * fscale);
                    r.set(sx, sy, sx + size, sy + size);
                    canvas.drawBitmap(ct.hillshade, null, r, hsPaint);
                }

                boolean visible = tx >= vx0 && tx <= vx1 && ty >= vy0 && ty <= vy1;
                if (!visible) continue;

                canvas.save();
                canvas.translate((float) ((ct.originX - centerX) * fscale + w / 2.0),
                        (float) ((ct.originY - centerY) * fscale + h / 2.0));
                canvas.scale((float) fscale, (float) fscale);
                if (ct.minor != null && ct.minor.length >= 4) canvas.drawLines(ct.minor, minorPaint);
                if (ct.index != null && ct.index.length >= 4) canvas.drawLines(ct.index, indexPaint);
                if (labels && ct.labels != null && ct.labels.length >= 3) {
                    float off = 3f * density / (float) fscale;
                    for (int i = 0; i + 2 < ct.labels.length; i += 3) {
                        String s = ((int) ct.labels[i + 2]) + "m";
                        float lx = ct.labels[i] + off, ly = ct.labels[i + 1] - off;
                        canvas.drawText(s, lx, ly, labelHalo);
                        canvas.drawText(s, lx, ly, labelPaint);
                    }
                }
                canvas.restore();
            }
        }
    }

    private void drawTrack(Canvas canvas, int w, int h, double scale) {
        int n = track.wx.length;
        float[] seg = new float[(n - 1) * 4];
        int k = 0;
        float px = 0, py = 0;
        for (int i = 0; i < n; i++) {
            float sx = (float) ((track.wx[i] - centerX) * scale + w / 2.0);
            float sy = (float) ((track.wy[i] - centerY) * scale + h / 2.0);
            if (i > 0) {
                seg[k++] = px;
                seg[k++] = py;
                seg[k++] = sx;
                seg[k++] = sy;
            }
            px = sx;
            py = sy;
        }
        trackOutline.setStrokeWidth(4.0f * density);
        trackPaint.setStrokeWidth(2.2f * density);
        canvas.drawLines(seg, trackOutline);
        canvas.drawLines(seg, trackPaint);

        // start / end markers
        float sx0 = (float) ((track.wx[0] - centerX) * scale + w / 2.0);
        float sy0 = (float) ((track.wy[0] - centerY) * scale + h / 2.0);
        markerPaint.setColor(0xFF2E7D32);
        canvas.drawCircle(sx0, sy0, 4.5f * density, markerPaint);
        markerPaint.setColor(Color.WHITE);
        canvas.drawCircle(sx0, sy0, 2.0f * density, markerPaint);
        float sx1 = (float) ((track.wx[n - 1] - centerX) * scale + w / 2.0);
        float sy1 = (float) ((track.wy[n - 1] - centerY) * scale + h / 2.0);
        markerPaint.setColor(0xFFD32F2F);
        canvas.drawCircle(sx1, sy1, 4.5f * density, markerPaint);
        markerPaint.setColor(Color.WHITE);
        canvas.drawCircle(sx1, sy1, 2.0f * density, markerPaint);
    }

    private void drawLocation(Canvas canvas, int w, int h, double scale) {
        float sx = (float) ((locX - centerX) * scale + w / 2.0);
        float sy = (float) ((locY - centerY) * scale + h / 2.0);
        if (locAcc > 0) {
            double lat = Geo.latOf(centerY);
            double metersPerWorldPx = Geo.metersPerWorldPx(lat);
            float rad = (float) (locAcc / metersPerWorldPx * scale);
            if (rad > 6 * density && rad < 4000 * density) {
                canvas.drawCircle(sx, sy, rad, accFill);
                accStroke.setStrokeWidth(1.2f * density);
                canvas.drawCircle(sx, sy, rad, accStroke);
            }
        }
        if (hasBearing) {
            canvas.save();
            canvas.rotate(locBearing, sx, sy);
            Path p = new Path();
            float d = density;
            p.moveTo(sx, sy - 15f * d);
            p.lineTo(sx - 5f * d, sy - 7f * d);
            p.lineTo(sx + 5f * d, sy - 7f * d);
            p.close();
            canvas.drawPath(p, arrowPaint);
            canvas.restore();
        }
        dotRing.setStrokeWidth(2.4f * density);
        canvas.drawCircle(sx, sy, 6.5f * density, dotFill);
        canvas.drawCircle(sx, sy, 6.5f * density, dotRing);
    }

    // ------------------------------------------------------------------ gestures

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                tapMaxPointers = 1;
                tapMoved = false;
                tapScaled = false;
                pinchActive = false;
                pinchMoved = false;
                suppressScroll = false;
                tapDownTime = e.getEventTime();
                tapDownX = e.getX();
                tapDownY = e.getY();
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                if (e.getPointerCount() > tapMaxPointers) tapMaxPointers = e.getPointerCount();
                if (e.getPointerCount() == 2) {
                    pinchActive = true;
                    pinchMoved = false;
                    pinchPrevDist = pointerDist(e);
                    pinchPrevMidX = (e.getX(0) + e.getX(1)) / 2f;
                    pinchPrevMidY = (e.getY(0) + e.getY(1)) / 2f;
                }
                break;
            case MotionEvent.ACTION_MOVE: {
                if (pinchActive && e.getPointerCount() >= 2) {
                    float d = pointerDist(e);
                    float mx = (e.getX(0) + e.getX(1)) / 2f;
                    float my = (e.getY(0) + e.getY(1)) / 2f;
                    if (!pinchMoved) {
                        if (Math.abs(d - pinchPrevDist) > touchSlop
                                || Math.abs(mx - pinchPrevMidX) > touchSlop
                                || Math.abs(my - pinchPrevMidY) > touchSlop) {
                            pinchMoved = true;
                            tapMoved = true;
                            tapScaled = true;
                            if (listener != null) listener.onUserPan();
                        }
                    }
                    if (pinchMoved && pinchPrevDist > 5f && d > 5f) {
                        double factor = d / pinchPrevDist;
                        double s0 = scale();
                        double wx = centerX + (pinchPrevMidX - getWidth() / 2.0) / s0;
                        double wy = centerY + (pinchPrevMidY - getHeight() / 2.0) / s0;
                        zoom = Geo.clamp(zoom + Math.log(factor) / Math.log(2.0), MIN_ZOOM, MAX_ZOOM);
                        double s1 = scale();
                        centerX = wx - (mx - getWidth() / 2.0) / s1;
                        centerY = wy - (my - getHeight() / 2.0) / s1;
                        clampCenter();
                        invalidate();
                    }
                    pinchPrevDist = d;
                    pinchPrevMidX = mx;
                    pinchPrevMidY = my;
                } else {
                    float dx = e.getX() - tapDownX, dy = e.getY() - tapDownY;
                    if (dx * dx + dy * dy > (2 * touchSlop) * (2 * touchSlop)) tapMoved = true;
                }
                break;
            }
            case MotionEvent.ACTION_POINTER_UP:
                if (e.getPointerCount() == 2) {
                    // going from two fingers to one: stop pinch and ignore the remaining finger
                    // until it lifts, so the map does not jump.
                    pinchActive = false;
                    suppressScroll = true;
                }
                break;
            case MotionEvent.ACTION_UP: {
                pinchActive = false;
                long dur = e.getEventTime() - tapDownTime;
                float dx = e.getX() - tapDownX, dy = e.getY() - tapDownY;
                // With several fingers ACTION_UP reports the last remaining pointer, so only check
                // the down/up distance for single-finger taps; tapMoved covers movement for all.
                boolean isTap = !tapMoved && !tapScaled && dur < 460
                        && (tapMaxPointers > 1 || dx * dx + dy * dy < (2 * touchSlop) * (2 * touchSlop))
                        && tapMaxPointers <= 2;
                if (isTap) {
                    long now = e.getEventTime();
                    double ddx = tapDownX - lastTapX, ddy = tapDownY - lastTapY;
                    boolean doubleTap = lastTapUpTime > 0 && now - lastTapUpTime < 560
                            && lastTapPointers == tapMaxPointers
                            && ddx * ddx + ddy * ddy < (48 * density) * (48 * density);
                    if (doubleTap) {
                        lastTapUpTime = 0;
                        if (tapMaxPointers == 1) {
                            // single-finger double tap: zoom in (around centre when following)
                            float fx = followMode ? getWidth() / 2f : tapDownX;
                            float fy = followMode ? getHeight() / 2f : tapDownY;
                            animateZoom(zoom + 1.0, fx, fy);
                        } else {
                            // two-finger double tap: zoom out
                            animateZoom(zoom - 1.0, tapDownX, tapDownY);
                        }
                    } else {
                        lastTapUpTime = now;
                        lastTapPointers = tapMaxPointers;
                        lastTapX = tapDownX;
                        lastTapY = tapDownY;
                    }
                }
                suppressScroll = false;
                break;
            }
            case MotionEvent.ACTION_CANCEL:
                tapMoved = true;
                pinchActive = false;
                suppressScroll = false;
                break;
            default:
                break;
        }
        gesture.onTouchEvent(e);
        return true;
    }

    private float pointerDist(MotionEvent e) {
        float dx = e.getX(0) - e.getX(1);
        float dy = e.getY(0) - e.getY(1);
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    private class GestureListener extends GestureDetector.SimpleOnGestureListener {
        @Override public boolean onDown(MotionEvent e) {
            return true;
        }

        @Override public boolean onScroll(MotionEvent e1, MotionEvent e2, float dx, float dy) {
            if (pinchActive || suppressScroll) return false;
            double s = scale();
            centerX += dx / s;
            centerY += dy / s;
            clampCenter();
            if (listener != null) listener.onUserPan();
            invalidate();
            return true;
        }
    }

}
