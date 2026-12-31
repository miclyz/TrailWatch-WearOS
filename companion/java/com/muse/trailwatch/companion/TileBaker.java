package com.muse.trailwatch.companion;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;

import java.io.ByteArrayOutputStream;

/** Renders one 256x256 offline tile: layer base + optional locally generated contour lines. */
public final class TileBaker {
    private static final Paint HS = new Paint(Paint.FILTER_BITMAP_FLAG);
    private static final Paint MINOR = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint INDEX = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint LABEL = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint HALO = new Paint(Paint.ANTI_ALIAS_FLAG);

    static {
        MINOR.setStyle(Paint.Style.STROKE);
        MINOR.setColor(0xAA9C5A1E);
        MINOR.setStrokeWidth(1.0f);
        INDEX.setStyle(Paint.Style.STROKE);
        INDEX.setColor(0xE0853A08);
        INDEX.setStrokeWidth(1.6f);
        LABEL.setColor(0xFF5D2E0C);
        LABEL.setFakeBoldText(true);
        LABEL.setTextSize(9f);
        HALO.setColor(0xE6FFFFFF);
        HALO.setStyle(Paint.Style.STROKE);
        HALO.setStrokeJoin(Paint.Join.ROUND);
        HALO.setStrokeWidth(2.4f);
        HALO.setTextSize(9f);
    }

    private TileBaker() {}

    public static byte[] bake(TileCache.Layer layer, ContourEngine contours, int z, int x, int y) {
        byte[] base = TileCache.fetch(layer, z, x, y);
        Bitmap bmp = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888);
        bmp.eraseColor(0xFFE9E6DF);
        Canvas c = new Canvas(bmp);
        if (base != null) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap src = BitmapFactory.decodeByteArray(base, 0, base.length, o);
            if (src != null) {
                c.drawBitmap(src, null, new RectF(0, 0, 256, 256), HS);
                src.recycle();
            }
        }
        if (layer.contourOverlay) {
            drawContours(c, contours, z, x, y);
        }
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream(32768);
            bmp.compress(Bitmap.CompressFormat.PNG, 90, bo);
            return bo.toByteArray();
        } finally {
            bmp.recycle();
        }
    }

    private static void drawContours(Canvas c, ContourEngine contours, int z, int x, int y) {
        double tw = 256.0 * Math.pow(2.0, 15 - z);
        double outX = x * tw, outY = y * tw;
        double kOut = 256.0 / tw;
        int ez = ContourEngine.elevationZoomFor(z);
        double ds = 256.0 * Math.pow(2.0, 15 - ez);
        int max = (1 << ez) - 1;
        int ex0 = Math.max(0, (int) Math.floor((outX - 700) / ds));
        int ex1 = Math.min(max, (int) Math.floor((outX + tw + 700) / ds));
        int ey0 = Math.max(0, (int) Math.floor((outY - 700) / ds));
        int ey1 = Math.min(max, (int) Math.floor((outY + tw + 700) / ds));
        RectF r = new RectF();
        boolean labels = z >= 13;
        for (int ey = ey0; ey <= ey1; ey++) {
            for (int ex = ex0; ex <= ex1; ex++) {
                ContourEngine.CTile ct = contours.computeNow(ez, ex, ey);
                if (ct == null) continue;
                if (ct.hillshade != null) {
                    float sx = (float) ((ct.originX + ct.shiftX - outX) * kOut);
                    float sy = (float) ((ct.originY + ct.shiftY - outY) * kOut);
                    float sz = (float) (ct.size * kOut);
                    r.set(sx, sy, sx + sz, sy + sz);
                    c.drawBitmap(ct.hillshade, null, r, HS);
                }
                c.save();
                c.translate((float) ((ct.originX - outX) * kOut), (float) ((ct.originY - outY) * kOut));
                c.scale((float) kOut, (float) kOut);
                if (ct.minor != null && ct.minor.length >= 4) c.drawLines(ct.minor, MINOR);
                if (ct.index != null && ct.index.length >= 4) c.drawLines(ct.index, INDEX);
                if (labels && ct.labels != null) {
                    for (int i = 0; i + 2 < ct.labels.length; i += 3) {
                        String txt = ((int) ct.labels[i + 2]) + "m";
                        c.drawText(txt, ct.labels[i] + 3f, ct.labels[i + 1] - 3f, HALO);
                        c.drawText(txt, ct.labels[i] + 3f, ct.labels[i + 1] - 3f, LABEL);
                    }
                }
                c.restore();
            }
        }
    }
}
