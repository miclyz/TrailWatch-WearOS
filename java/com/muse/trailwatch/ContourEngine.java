package com.muse.trailwatch;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.util.LruCache;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;

/**
 * Builds contour lines (and a hillshade raster) for a tile from public elevation data
 * (AWS "terrarium" PNG tiles), converted to GCJ-02 so that they line up with the Gaode
 * base map. All geometry is stored in reference-zoom world pixels relative to the tile
 * origin, so drawing at any zoom is a plain affine transform.
 */
public class ContourEngine {
    public interface Callback {
        void onContourReady();
    }

    public static class CTile {
        public float[] minor;   // x1,y1,x2,y2,...
        public float[] index;
        public float[] labels;  // x, y, level
        public float shiftX, shiftY;   // (gcj - wgs) offset at tile centre, in z15 px
        public Bitmap hillshade;
        public double originX, originY; // z15 world px of tile top-left
        public double size;             // tile size in z15 px
    }

    private static final String[] DEM_HOSTS = {
            "https://s3.amazonaws.com/elevation-tiles-prod/terrarium/",
            "https://elevation-tiles-prod.s3.amazonaws.com/terrarium/"
    };

    private final LruCache<String, CTile> mem = new LruCache<String, CTile>(28);
    private final java.util.Set<String> pending =
            java.util.Collections.synchronizedSet(new java.util.HashSet<String>());
    private final java.util.Map<String, Long> failedAt =
            java.util.Collections.synchronizedMap(new java.util.HashMap<String, Long>());
    private final java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(3);
    private final File demDir;
    private final File contourDir;
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile Callback cb;

    public ContourEngine(File filesDir) {
        demDir = new File(filesDir, "dem");
        contourDir = new File(filesDir, "contours");
        demDir.mkdirs();
        contourDir.mkdirs();
    }

    public void setCallback(Callback cb) {
        this.cb = cb;
    }

    public static int intervalFor(int ez) {
        return ez >= 15 ? 25 : 50;
    }

    public static int elevationZoomFor(double displayZoom) {
        int z = (int) Math.round(displayZoom) + 1;
        if (z < 12) z = 12;
        if (z > 15) z = 15;
        return z;
    }

    public CTile get(int ez, int x, int y) {
        String key = ez + "/" + x + "/" + y;
        CTile t = mem.get(key);
        if (t != null) return t;
        if (pending.contains(key)) return null;
        Long fa = failedAt.get(key);
        if (fa != null && System.currentTimeMillis() - fa < 15000L) return null;
        pending.add(key);
        pool.execute(new Builder(ez, x, y, key));
        return null;
    }

    private class Builder implements Runnable {
        final int ez, x, y;
        final String key;

        Builder(int ez, int x, int y, String key) {
            this.ez = ez;
            this.x = x;
            this.y = y;
            this.key = key;
        }

        @Override
        public void run() {
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
            try {
                CTile t = loadFromDisk(ez, x, y);
                if (t == null) {
                    byte[] png = loadDemPng(ez, x, y);
                    if (png != null) {
                        t = compute(ez, x, y, png);
                        if (t != null) saveToDisk(ez, x, y, t);
                    }
                }
                if (t != null) {
                    mem.put(key, t);
                    failedAt.remove(key);
                    main.post(new Runnable() {
                        @Override public void run() {
                            Callback c = cb;
                            if (c != null) c.onContourReady();
                        }
                    });
                } else {
                    failedAt.put(key, System.currentTimeMillis());
                }
            } catch (Throwable e) {
                failedAt.put(key, System.currentTimeMillis());
            } finally {
                pending.remove(key);
            }
        }
    }

    // ------------------------------------------------------------------ DEM loading

    private byte[] loadDemPng(int ez, int x, int y) {
        File f = new File(demDir, ez + "/" + x + "/" + y + ".png");
        try {
            if (f.exists() && f.length() > 0) {
                byte[] d = TileCache.readAll(new FileInputStream(f));
                if (d != null && d.length > 0) return d;
            }
        } catch (Throwable ignored) {
        }
        for (String host : DEM_HOSTS) {
            for (int attempt = 0; attempt < 2; attempt++) {
                java.net.HttpURLConnection c = null;
                try {
                    java.net.URL u = new java.net.URL(host + ez + "/" + x + "/" + y + ".png");
                    c = (java.net.HttpURLConnection) u.openConnection();
                    c.setConnectTimeout(5000);
                    c.setReadTimeout(9000);
                    c.setRequestProperty("User-Agent", "TrailWatch/2.0 (Android)");
                    if (c.getResponseCode() == 200) {
                        java.io.InputStream in = c.getInputStream();
                        byte[] data = TileCache.readAll(in);
                        in.close();
                        if (data != null && data.length > 100) {
                            TileCache.writeAll(f, data);
                            return data;
                        }
                    }
                } catch (Throwable ignored) {
                } finally {
                    if (c != null) c.disconnect();
                }
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ computation

    private CTile compute(int ez, int x, int y, byte[] png) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap bmp = BitmapFactory.decodeByteArray(png, 0, png.length, o);
        if (bmp == null) return null;
        if (bmp.getWidth() != 256 || bmp.getHeight() != 256) {
            Bitmap s = Bitmap.createScaledBitmap(bmp, 256, 256, false);
            if (s != bmp) bmp.recycle();
            bmp = s;
        }
        int[] px = new int[256 * 256];
        bmp.getPixels(px, 0, 256, 0, 0, 256, 256);
        bmp.recycle();

        float[] E = new float[256 * 256];
        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            E[i] = ((c >> 16) & 0xff) * 256f + ((c >> 8) & 0xff) + (c & 0xff) / 256f - 32768f;
        }

        final int k = 1 << (15 - ez);
        final double size = 256.0 * k;
        final double originX = x * size;
        final double originY = y * size;
        final double tileLon0 = Geo.lonOf(originX);
        final double lonPerPx = 360.0 / (256.0 * (1 << ez));

        // Pre-convert the 129x129 sampling grid to GCJ-02 world px (relative to tile origin).
        final int step = 2;
        final int nx = 256 / step + 1; // 129
        float[] gx = new float[nx * nx];
        float[] gy = new float[nx * nx];
        float[] eg = new float[nx * nx];
        for (int j = 0; j < nx; j++) {
            int py = Math.min(255, j * step);
            double lat = Geo.latOf(originY + py * k);
            for (int i = 0; i < nx; i++) {
                int pxi = Math.min(255, i * step);
                eg[j * nx + i] = E[py * 256 + pxi];
                double lon = tileLon0 + pxi * lonPerPx;
                double[] g = Geo.wgs2gcj(lat, lon);
                gx[j * nx + i] = (float) (Geo.worldX(g[1]) - originX);
                gy[j * nx + i] = (float) (Geo.worldY(g[0]) - originY);
            }
        }

        float eMin = Float.MAX_VALUE, eMax = -Float.MAX_VALUE;
        for (int i = 0; i < eg.length; i++) {
            if (eg[i] < eMin) eMin = eg[i];
            if (eg[i] > eMax) eMax = eg[i];
        }
        if (eMax < 1f || eMax - eMin < 1f) return null; // flat / ocean tile: nothing to draw

        final int interval = intervalFor(ez);
        FloatBuf minor = new FloatBuf(2048);
        FloatBuf index = new FloatBuf(1024);
        FloatBuf labels = new FloatBuf(16);
        float[] bestD2 = new float[64];
        float[] bestX = new float[64];
        float[] bestY = new float[64];
        for (int i = 0; i < bestD2.length; i++) bestD2[i] = Float.MAX_VALUE;

        double first = Math.ceil(Math.max(eMin, 0.0) / interval) * interval;
        if (first < interval) first = interval;
        final int midIdx = (nx / 2) * nx + (nx / 2);

        for (double level = first; level <= eMax; level += interval) {
            boolean isIndex = (((int) Math.round(level)) % 100 == 0);
            FloatBuf dst = isIndex ? index : minor;
            int slot = isIndex ? (int) (Math.round(level) / 100) : -1;
            if (slot < 0 || slot >= bestD2.length) slot = -1;
            float lv = (float) level;
            for (int j = 0; j < nx - 1; j++) {
                int row = j * nx;
                for (int i = 0; i < nx - 1; i++) {
                    int a = row + i;
                    float v0 = eg[a];          // NW
                    float v1 = eg[a + 1];      // NE
                    float v2 = eg[a + nx + 1]; // SE
                    float v3 = eg[a + nx];     // SW
                    int idx = (v0 > lv ? 8 : 0) | (v1 > lv ? 4 : 0) | (v2 > lv ? 2 : 0) | (v3 > lv ? 1 : 0);
                    if (idx == 0 || idx == 15) continue;

                    float topT = (v1 != v0) ? (lv - v0) / (v1 - v0) : 0.5f;        // NW -> NE
                    float rightT = (v2 != v1) ? (lv - v1) / (v2 - v1) : 0.5f;      // NE -> SE
                    float bottomT = (v2 != v3) ? (lv - v3) / (v2 - v3) : 0.5f;     // SW -> SE
                    float leftT = (v3 != v0) ? (lv - v0) / (v3 - v0) : 0.5f;       // NW -> SW

                    switch (idx) {
                        case 1:  seg(dst, gx, gy, nx, i, j, 0, 3, leftT, 3, 2, bottomT, isIndex, slot, midIdx, bestD2, bestX, bestY); break;
                        case 2:  seg(dst, gx, gy, nx, i, j, 3, 2, bottomT, 1, 2, rightT, isIndex, slot, midIdx, bestD2, bestX, bestY); break;
                        case 3:  seg(dst, gx, gy, nx, i, j, 0, 3, leftT, 1, 2, rightT, isIndex, slot, midIdx, bestD2, bestX, bestY); break;
                        case 4:  seg(dst, gx, gy, nx, i, j, 0, 1, topT, 1, 2, rightT, isIndex, slot, midIdx, bestD2, bestX, bestY); break;
                        case 5:
                            seg(dst, gx, gy, nx, i, j, 0, 1, topT, 0, 3, leftT, isIndex, slot, midIdx, bestD2, bestX, bestY);
                            seg(dst, gx, gy, nx, i, j, 3, 2, bottomT, 1, 2, rightT, isIndex, slot, midIdx, bestD2, bestX, bestY);
                            break;
                        case 6:  seg(dst, gx, gy, nx, i, j, 0, 1, topT, 3, 2, bottomT, isIndex, slot, midIdx, bestD2, bestX, bestY); break;
                        case 7:  seg(dst, gx, gy, nx, i, j, 0, 1, topT, 0, 3, leftT, isIndex, slot, midIdx, bestD2, bestX, bestY); break;
                        case 8:  seg(dst, gx, gy, nx, i, j, 0, 1, topT, 0, 3, leftT, isIndex, slot, midIdx, bestD2, bestX, bestY); break;
                        case 9:  seg(dst, gx, gy, nx, i, j, 0, 1, topT, 3, 2, bottomT, isIndex, slot, midIdx, bestD2, bestX, bestY); break;
                        case 10:
                            seg(dst, gx, gy, nx, i, j, 0, 1, topT, 1, 2, rightT, isIndex, slot, midIdx, bestD2, bestX, bestY);
                            seg(dst, gx, gy, nx, i, j, 0, 3, leftT, 3, 2, bottomT, isIndex, slot, midIdx, bestD2, bestX, bestY);
                            break;
                        case 11: seg(dst, gx, gy, nx, i, j, 0, 1, topT, 1, 2, rightT, isIndex, slot, midIdx, bestD2, bestX, bestY); break;
                        case 12: seg(dst, gx, gy, nx, i, j, 0, 3, leftT, 1, 2, rightT, isIndex, slot, midIdx, bestD2, bestX, bestY); break;
                        case 13: seg(dst, gx, gy, nx, i, j, 3, 2, bottomT, 1, 2, rightT, isIndex, slot, midIdx, bestD2, bestX, bestY); break;
                        case 14: seg(dst, gx, gy, nx, i, j, 0, 3, leftT, 3, 2, bottomT, isIndex, slot, midIdx, bestD2, bestX, bestY); break;
                        default: break;
                    }
                }
            }
        }

        for (int slot = 0; slot < bestD2.length; slot++) {
            if (bestD2[slot] < Float.MAX_VALUE) {
                labels.add(bestX[slot]);
                labels.add(bestY[slot]);
                labels.add(slot * 100f);
            }
        }

        CTile t = new CTile();
        t.minor = minor.toArray();
        t.index = index.toArray();
        t.labels = labels.toArray();
        t.originX = originX;
        t.originY = originY;
        t.size = size;

        double[] cw = Geo.wgsToGcjWorld(Geo.latOf(originY + size / 2), tileLon0 + lonPerPx * 128);
        t.shiftX = (float) (cw[0] - (originX + size / 2));
        t.shiftY = (float) (cw[1] - (originY + size / 2));

        t.hillshade = buildHillshade(E, ez, Geo.latOf(originY + size / 2));
        return t;
    }

    /**
     * Adds one contour segment. Each endpoint is interpolated between two corners of cell (i,j):
     * corner 0 = NW, 1 = NE, 2 = SE, 3 = SW.
     */
    private static void seg(FloatBuf dst, float[] gx, float[] gy, int nx, int i, int j,
                            int a0, int a1, float ta, int b0, int b1, float tb,
                            boolean isIndex, int slot, int midIdx,
                            float[] bestD2, float[] bestX, float[] bestY) {
        int ia0 = corner(i, j, nx, a0), ia1 = corner(i, j, nx, a1);
        int ib0 = corner(i, j, nx, b0), ib1 = corner(i, j, nx, b1);
        float ax = gx[ia0] + ta * (gx[ia1] - gx[ia0]);
        float ay = gy[ia0] + ta * (gy[ia1] - gy[ia0]);
        float bx = gx[ib0] + tb * (gx[ib1] - gx[ib0]);
        float by = gy[ib0] + tb * (gy[ib1] - gy[ib0]);
        dst.add(ax);
        dst.add(ay);
        dst.add(bx);
        dst.add(by);
        if (isIndex && slot >= 0) {
            float mx = (ax + bx) * 0.5f, my = (ay + by) * 0.5f;
            float dx = mx - gx[midIdx], dy = my - gy[midIdx];
            float d2 = dx * dx + dy * dy;
            if (d2 < bestD2[slot]) {
                bestD2[slot] = d2;
                bestX[slot] = mx;
                bestY[slot] = my;
            }
        }
    }

    private static int corner(int i, int j, int nx, int c) {
        switch (c) {
            case 0: return j * nx + i;            // NW
            case 1: return j * nx + i + 1;        // NE
            case 2: return (j + 1) * nx + i + 1;  // SE
            default: return (j + 1) * nx + i;     // SW
        }
    }

    private static Bitmap buildHillshade(float[] E, int ez, double latCenter) {
        double tileMeters = 40075016.686 * Math.cos(Math.toRadians(latCenter)) / (1 << ez);
        double cell = tileMeters / 256.0;
        double exag = 1.15;
        double lx = -0.5, ly = 0.5, lz = 0.70710678;
        double flat = 0.70710678;
        int[] out = new int[256 * 256];
        for (int j = 0; j < 256; j++) {
            int jm = j > 2 ? j - 2 : 0, jp = j < 253 ? j + 2 : 255;
            int row = j * 256, rowm = jm * 256, rowp = jp * 256;
            for (int i = 0; i < 256; i++) {
                int im = i > 2 ? i - 2 : 0, ip = i < 253 ? i + 2 : 255;
                double dzdx = (E[row + ip] - E[row + im]) / (4 * cell) * exag;   // east
                double dzdy = (E[rowm + i] - E[rowp + i]) / (4 * cell) * exag;   // north
                double nx = -dzdx, ny = -dzdy;
                double len = Math.sqrt(nx * nx + ny * ny + 1.0);
                double shade = (nx * lx + ny * ly + lz) / len;
                if (shade < flat) {
                    double al = (flat - shade) * 1.15;
                    if (al > 0.30) al = 0.30;
                    out[row + i] = ((int) (al * 255)) << 24;
                } else {
                    double al = (shade - flat) * 0.9;
                    if (al > 0.10) al = 0.10;
                    out[row + i] = ((int) (al * 255)) << 24 | 0x00FFFFFF;
                }
            }
        }
        return Bitmap.createBitmap(out, 256, 256, Bitmap.Config.ARGB_8888);
    }

    // ------------------------------------------------------------------ disk cache

    private File contourFile(int ez, int x, int y) {
        return new File(contourDir, ez + "/" + intervalFor(ez) + "/" + x + "/" + y + ".bin");
    }

    private File hsFile(int ez, int x, int y) {
        return new File(contourDir, ez + "/" + intervalFor(ez) + "/" + x + "/" + y + "_hs.png");
    }

    private void saveToDisk(int ez, int x, int y, CTile t) {
        try {
            File f = contourFile(ez, x, y);
            File p = f.getParentFile();
            if (p != null && !p.exists()) p.mkdirs();
            DataOutputStream d = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(f)));
            d.writeInt(2);
            d.writeFloat(t.shiftX);
            d.writeFloat(t.shiftY);
            writeFloats(d, t.minor);
            writeFloats(d, t.index);
            writeFloats(d, t.labels);
            d.close();
            if (t.hillshade != null) {
                FileOutputStream fo = new FileOutputStream(hsFile(ez, x, y));
                t.hillshade.compress(Bitmap.CompressFormat.PNG, 100, fo);
                fo.close();
            }
        } catch (Throwable ignored) {
        }
    }

    private CTile loadFromDisk(int ez, int x, int y) {
        try {
            File f = contourFile(ez, x, y);
            if (!f.exists() || f.length() < 16) return null;
            DataInputStream d = new DataInputStream(new BufferedInputStream(new FileInputStream(f)));
            int ver = d.readInt();
            if (ver != 2) {
                d.close();
                return null;
            }
            CTile t = new CTile();
            t.shiftX = d.readFloat();
            t.shiftY = d.readFloat();
            t.minor = readFloats(d);
            t.index = readFloats(d);
            t.labels = readFloats(d);
            d.close();
            int k = 1 << (15 - ez);
            t.size = 256.0 * k;
            t.originX = x * t.size;
            t.originY = y * t.size;
            File hf = hsFile(ez, x, y);
            if (hf.exists()) {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inPreferredConfig = Bitmap.Config.ARGB_8888;
                t.hillshade = BitmapFactory.decodeFile(hf.getAbsolutePath(), o);
            }
            return t;
        } catch (Throwable e) {
            return null;
        }
    }

    private static void writeFloats(DataOutputStream d, float[] a) throws Exception {
        d.writeInt(a.length);
        for (int i = 0; i < a.length; i++) d.writeFloat(a[i]);
    }

    private static float[] readFloats(DataInputStream d) throws Exception {
        int n = d.readInt();
        if (n < 0 || n > 4000000) throw new Exception("bad length");
        float[] a = new float[n];
        for (int i = 0; i < n; i++) a[i] = d.readFloat();
        return a;
    }

    // ------------------------------------------------------------------ growable float buffer

    static class FloatBuf {
        private float[] a;
        private int n;

        FloatBuf(int cap) {
            a = new float[cap];
        }

        void add(float v) {
            if (n == a.length) {
                float[] b = new float[a.length * 2];
                System.arraycopy(a, 0, b, 0, n);
                a = b;
            }
            a[n++] = v;
        }

        float[] toArray() {
            float[] r = new float[n];
            System.arraycopy(a, 0, r, 0, n);
            return r;
        }
    }
}
