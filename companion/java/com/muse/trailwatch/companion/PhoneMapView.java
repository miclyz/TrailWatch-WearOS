package com.muse.trailwatch.companion;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

/** Interactive phone map: layer tiles, live contour overlay, GPX track and crop rectangle. */
public class PhoneMapView extends View {
    public static final double MIN_ZOOM = 3.0;
    public static final double MAX_ZOOM = 17.0;

    public interface CropListener {
        void onCropChanged(double west, double east, double south, double north);
    }

    private final TileCache tiles;
    private final ContourEngine contours;
    private TileCache.Layer layer;
    private double centerX, centerY, zoom = 12.0;
    private Track track;
    private boolean cropMode;
    private double cropX0, cropY0, cropX1, cropY1;
    private int cropTaps;
    private CropListener cropListener;

    private final GestureDetector gesture;
    private final ScaleGestureDetector scaleGesture;
    private final Paint tilePaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint hsPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint minorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint indexPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelHalo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackOutline = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cropFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cropStroke = new Paint(Paint.ANTI_ALIAS_FLAG);

    private double lastPanX, lastPanY;
    private boolean panning;
    private final float density;

    public PhoneMapView(Context c, TileCache tiles, ContourEngine contours) {
        super(c);
        this.tiles = tiles;
        this.contours = contours;
        density = c.getResources().getDisplayMetrics().density;
        minorPaint.setStyle(Paint.Style.STROKE);
        minorPaint.setColor(0x88A05210);
        indexPaint.setStyle(Paint.Style.STROKE);
        indexPaint.setColor(0xD0803A08);
        labelPaint.setColor(0xFF5D2E0C);
        labelPaint.setFakeBoldText(true);
        labelHalo.setColor(0xE6FFFFFF);
        labelHalo.setStyle(Paint.Style.STROKE);
        labelHalo.setStrokeJoin(Paint.Join.ROUND);
        trackOutline.setStyle(Paint.Style.STROKE);
        trackOutline.setColor(0xE6FFFFFF);
        trackOutline.setStrokeCap(Paint.Cap.ROUND);
        trackOutline.setStrokeJoin(Paint.Join.ROUND);
        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setColor(0xFFE64A19);
        trackPaint.setStrokeCap(Paint.Cap.ROUND);
        trackPaint.setStrokeJoin(Paint.Join.ROUND);
        cropFill.setColor(0x331E88E5);
        cropFill.setStyle(Paint.Style.FILL);
        cropStroke.setColor(0xFF1565C0);
        cropStroke.setStyle(Paint.Style.STROKE);
        cropStroke.setStrokeWidth(2f * density);

        gesture = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onSingleTapUp(MotionEvent e) {
                if (cropMode) {
                    double[] w = screenToWorld(e.getX(), e.getY());
                    if (cropTaps == 0) {
                        cropX0 = w[0]; cropY0 = w[1];
                        cropX1 = w[0]; cropY1 = w[1];
                        cropTaps = 1;
                    } else if (cropTaps == 1) {
                        cropX1 = w[0]; cropY1 = w[1];
                        cropTaps = 2;
                        fireCrop();
                    } else {
                        cropTaps = 0;
                        fireCrop();
                    }
                    invalidate();
                }
                return true;
            }
            @Override public boolean onDoubleTap(MotionEvent e) {
                zoom = Geo.clamp(zoom + 1.0, MIN_ZOOM, MAX_ZOOM);
                invalidate();
                return true;
            }
            @Override public boolean onScroll(MotionEvent e1, MotionEvent e2, float dx, float dy) {
                if (!cropMode) {
                    double s = scale();
                    centerX += dx / s;
                    centerY += dy / s;
                    clampCenter();
                    invalidate();
                }
                return true;
            }
        });
        gesture.setOnDoubleTapListener(new GestureDetector.OnDoubleTapListener() {
            @Override public boolean onDoubleTap(MotionEvent e) {
                zoom = Geo.clamp(zoom + 1.0, MIN_ZOOM, MAX_ZOOM);
                invalidate();
                return true;
            }
            @Override public boolean onDoubleTapEvent(MotionEvent e) { return false; }
            @Override public boolean onSingleTapConfirmed(MotionEvent e) {
                if (cropMode) {
                    double[] w = screenToWorld(e.getX(), e.getY());
                    if (cropTaps == 0) {
                        cropX0 = w[0]; cropY0 = w[1];
                        cropX1 = w[0]; cropY1 = w[1];
                        cropTaps = 1;
                    } else if (cropTaps == 1) {
                        cropX1 = w[0]; cropY1 = w[1];
                        cropTaps = 2;
                        fireCrop();
                    } else {
                        cropTaps = 0;
                        fireCrop();
                    }
                    invalidate();
                }
                return true;
            }
        });
        scaleGesture = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) {
                if (cropMode) return false;
                zoom = Geo.clamp(zoom + Math.log(d.getScaleFactor()) / Math.log(2.0), MIN_ZOOM, MAX_ZOOM);
                clampCenter();
                invalidate();
                return true;
            }
        });

        tiles.setCallback(new TileCache.Callback() {
            @Override public void onTileReady() { postInvalidate(); }
        });
        contours.setCallback(new ContourEngine.Callback() {
            @Override public void onContourReady() { postInvalidate(); }
        });
        double[] d = Geo.wgsToGcjWorld(30.2470, 120.1530);
        centerX = d[0];
        centerY = d[1];
        setBackgroundColor(0xFFE9E6DF);
    }

    public void setCropListener(CropListener l) { cropListener = l; }

    public void setLayer(TileCache.Layer l) {
        layer = l;
        invalidate();
    }

    public TileCache.Layer getLayer() { return layer; }

    public void setTrack(Track t) {
        track = t;
        invalidate();
    }

    public void setCropMode(boolean on) {
        cropMode = on;
        cropTaps = 0;
        if (on) {
            double[] tl = screenToWorld(getWidth() * 0.15f, getHeight() * 0.25f);
            double[] br = screenToWorld(getWidth() * 0.85f, getHeight() * 0.75f);
            cropX0 = tl[0]; cropY0 = tl[1];
            cropX1 = br[0]; cropY1 = br[1];
            cropTaps = 2;
            fireCrop();
        }
        invalidate();
    }

    public boolean isCropMode() { return cropMode; }

    public double[] cropBoundsGcj() {
        double x0 = Math.min(cropX0, cropX1), x1 = Math.max(cropX0, cropX1);
        double y0 = Math.min(cropY0, cropY1), y1 = Math.max(cropY0, cropY1);
        double west = Math.max(-180, Geo.lonOf(x0)), east = Math.min(180, Geo.lonOf(x1));
        double north = Math.min(85, Geo.latOf(y0)), south = Math.max(-85, Geo.latOf(y1));
        return new double[]{west, east, south, north};
    }

    private void fireCrop() {
        if (cropListener != null) {
            double[] b = cropBoundsGcj();
            cropListener.onCropChanged(b[0], b[1], b[2], b[3]);
        }
    }

    public double getZoom() { return zoom; }
    public void setZoom(double z) { zoom = Geo.clamp(z, MIN_ZOOM, MAX_ZOOM); invalidate(); }
    public void zoomBy(double delta) {
        zoom = Geo.clamp(zoom + delta, MIN_ZOOM, MAX_ZOOM);
        clampCenter();
        invalidate();
    }

    public double[] getCenterGcj() { return new double[]{Geo.lonOf(centerX), Geo.latOf(centerY)}; }

    public void fitTrack(Track t) {
        if (t == null || t.wx == null || t.wx.length < 2 || getWidth() == 0) return;
        double bw = Math.max(t.maxX - t.minX, 1.0);
        double bh = Math.max(t.maxY - t.minY, 1.0);
        double s = Math.min((getWidth() - 80f) / bw, (getHeight() - 180f) / bh);
        zoom = Geo.clamp(15.0 + Math.log(s / density) / Math.log(2.0), MIN_ZOOM, 16.0);
        centerX = (t.minX + t.maxX) / 2.0;
        centerY = (t.minY + t.maxY) / 2.0;
        clampCenter();
        invalidate();
    }

    private void clampCenter() {
        centerX = Geo.clamp(centerX, 0, Geo.WORLD);
        centerY = Geo.clamp(centerY, 0, Geo.WORLD);
    }

    private double scale() { return density * Math.pow(2.0, zoom - 15.0); }

    private double[] screenToWorld(float sx, float sy) {
        double s = scale();
        return new double[]{centerX + (sx - getWidth() / 2.0) / s,
                centerY + (sy - getHeight() / 2.0) / s};
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        scaleGesture.onTouchEvent(e);
        return gesture.onTouchEvent(e) || true;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0 || layer == null) return;
        double s = scale();
        double halfW = w / 2.0 / s, halfH = h / 2.0 / s;
        int z = (int) Math.round(zoom);
        z = (int) Geo.clamp(z, 3, 17);
        double tw = 256.0 * Math.pow(2.0, 15 - z);
        int maxIdx = (1 << z) - 1;
        int x0 = Math.max(0, (int) Math.floor((centerX - halfW) / tw));
        int x1 = Math.min(maxIdx, (int) Math.floor((centerX + halfW) / tw));
        int y0 = Math.max(0, (int) Math.floor((centerY - halfH) / tw));
        int y1 = Math.min(maxIdx, (int) Math.floor((centerY + halfH) / tw));
        float ts = (float) (tw * s);
        RectF r = new RectF();
        for (int ty = y0; ty <= y1; ty++) {
            for (int tx = x0; tx <= x1; tx++) {
                Bitmap b = tiles.get(layer, z, tx, ty);
                if (b == null) continue;
                float sx = (float) ((tx * tw - centerX) * s + w / 2.0);
                float sy = (float) ((ty * tw - centerY) * s + h / 2.0);
                r.set(sx, sy, sx + ts, sy + ts);
                canvas.drawBitmap(b, null, r, tilePaint);
            }
        }
        if (layer.contourOverlay) drawContours(canvas, w, h, s, halfW, halfH);
        if (track != null && track.wx != null && track.wx.length > 1) drawTrack(canvas, w, h, s);
        if (cropMode && cropTaps >= 1) {
            float x0s = (float) ((Math.min(cropX0, cropX1) - centerX) * s + w / 2.0);
            float y0s = (float) ((Math.min(cropY0, cropY1) - centerY) * s + h / 2.0);
            float x1s = (float) ((Math.max(cropX0, cropX1) - centerX) * s + w / 2.0);
            float y1s = (float) ((Math.max(cropY0, cropY1) - centerY) * s + h / 2.0);
            r.set(x0s, y0s, x1s, y1s);
            canvas.drawRect(r, cropFill);
            canvas.drawRect(r, cropStroke);
        }
    }

    private void drawContours(Canvas canvas, int w, int h, double s, double halfW, double halfH) {
        int ez = ContourEngine.elevationZoomFor(zoom);
        double ds = 256.0 * Math.pow(2.0, 15 - ez);
        int x0 = Math.max(0, (int) Math.floor((centerX - halfW - 200) / ds));
        int x1 = Math.min((1 << ez) - 1, (int) Math.floor((centerX + halfW + 200) / ds));
        int y0 = Math.max(0, (int) Math.floor((centerY - halfH - 200) / ds));
        int y1 = Math.min((1 << ez) - 1, (int) Math.floor((centerY + halfH + 200) / ds));
        RectF r = new RectF();
        float labelSize = (float) (10f * density / s);
        labelPaint.setTextSize(labelSize);
        labelHalo.setTextSize(labelSize);
        labelHalo.setStrokeWidth((float) (2.4f * density / s));
        minorPaint.setStrokeWidth((float) (1.0f * density / s));
        indexPaint.setStrokeWidth((float) (1.5f * density / s));
        boolean labels = zoom >= 12.5;
        for (int ey = y0; ey <= y1; ey++) {
            for (int ex = x0; ex <= x1; ex++) {
                ContourEngine.CTile ct = contours.get(ez, ex, ey);
                if (ct == null) continue;
                if (ct.hillshade != null && zoom >= 11) {
                    float sx = (float) ((ct.originX + ct.shiftX - centerX) * s + w / 2.0);
                    float sy = (float) ((ct.originY + ct.shiftY - centerY) * s + h / 2.0);
                    float sz = (float) (ct.size * s);
                    r.set(sx, sy, sx + sz, sy + sz);
                    canvas.drawBitmap(ct.hillshade, null, r, hsPaint);
                }
                canvas.save();
                canvas.translate((float) ((ct.originX - centerX) * s + w / 2.0),
                        (float) ((ct.originY - centerY) * s + h / 2.0));
                canvas.scale((float) s, (float) s);
                if (ct.minor != null && ct.minor.length >= 4) canvas.drawLines(ct.minor, minorPaint);
                if (ct.index != null && ct.index.length >= 4) canvas.drawLines(ct.index, indexPaint);
                if (labels && ct.labels != null) {
                    float off = 3f * density / (float) s;
                    for (int i = 0; i + 2 < ct.labels.length; i += 3) {
                        String txt = ((int) ct.labels[i + 2]) + "m";
                        canvas.drawText(txt, ct.labels[i] + off, ct.labels[i + 1] - off, labelHalo);
                        canvas.drawText(txt, ct.labels[i] + off, ct.labels[i + 1] - off, labelPaint);
                    }
                }
                canvas.restore();
            }
        }
    }

    private void drawTrack(Canvas canvas, int w, int h, double s) {
        int n = track.wx.length;
        float[] seg = new float[(n - 1) * 4];
        float px = 0, py = 0;
        int k = 0;
        for (int i = 0; i < n; i++) {
            float sx = (float) ((track.wx[i] - centerX) * s + w / 2.0);
            float sy = (float) ((track.wy[i] - centerY) * s + h / 2.0);
            if (i > 0) { seg[k++] = px; seg[k++] = py; seg[k++] = sx; seg[k++] = sy; }
            px = sx; py = sy;
        }
        trackOutline.setStrokeWidth(5f * density);
        trackPaint.setStrokeWidth(3f * density);
        canvas.drawLines(seg, trackOutline);
        canvas.drawLines(seg, trackPaint);
    }
}
