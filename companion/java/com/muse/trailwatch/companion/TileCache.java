package com.muse.trailwatch.companion;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Layer definitions and async memory+disk cached tile downloader. */
public class TileCache {
    public static class Layer {
        public String key;
        public String title;
        public String urlTemplate;
        public boolean gcj02;
        public boolean contourOverlay;
        public int maxNativeZoom;
        public String apiKey;

        public Layer(String key, String title, String urlTemplate, boolean gcj02,
                     int maxNativeZoom, boolean contourOverlay) {
            this.key = key;
            this.title = title;
            this.urlTemplate = urlTemplate;
            this.gcj02 = gcj02;
            this.maxNativeZoom = maxNativeZoom;
            this.contourOverlay = contourOverlay;
        }

        public String url(int z, int x, int y) {
            int s = ((x + y) & 3) + 1;
            return urlTemplate.replace("{z}", String.valueOf(z))
                    .replace("{x}", String.valueOf(x))
                    .replace("{y}", String.valueOf(y))
                    .replace("{s}", String.valueOf(s))
                    .replace("{key}", apiKey == null ? "" : apiKey);
        }
    }

    public static final String ESRI_TOPO = "https://server.arcgisonline.com/ArcGIS/rest/services/World_Topo_Map/MapServer/tile/{z}/{y}/{x}";
    public static final String ESRI_SAT = "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}";
    public static final String ESRI_RELIEF = "https://server.arcgisonline.com/ArcGIS/rest/services/World_Shaded_Relief/MapServer/tile/{z}/{y}/{x}";
    public static final String GAODE_STD = "https://webrd0{s}.is.autonavi.com/appmaptile?lang=zh_cn&size=1&scale=1&style=8&x={x}&y={y}&z={z}";
    public static final String GAODE_SAT = "https://webst0{s}.is.autonavi.com/appmaptile?style=6&x={x}&y={y}&z={z}";
    public static final String GOOGLE_SAT = "https://mt{s}.google.com/vt/lyrs=s&x={x}&y={y}&z={z}";
    public static final String GOOGLE_TERRAIN = "https://mt{s}.google.com/vt/lyrs=p&x={x}&y={y}&z={z}";
    public static final String GOOGLE_HYBRID = "https://mt{s}.google.com/vt/lyrs=y&x={x}&y={y}&z={z}";
    public static final String GOOGLE_ROAD = "https://mt{s}.google.com/vt/lyrs=m&x={x}&y={y}&z={z}";
    public static final String OPENTOPOMAP = "https://{s}.tile.opentopomap.org/{z}/{x}/{y}.png";
    public static final String THUNDERFOREST_OUTDOORS = "https://api.thunderforest.com/outdoors/{z}/{x}/{y}.png?apikey={key}";
    public static final String MAPTILER_OUTDOOR = "https://api.maptiler.com/maps/outdoor/256/{z}/{x}/{y}.png?key={key}";

    public interface Callback {
        void onTileReady();
    }

    private final LruCache<String, Bitmap> mem = new LruCache<String, Bitmap>(96);
    private final Set<String> pending = Collections.synchronizedSet(new HashSet<String>());
    private final Map<String, Long> failedAt = Collections.synchronizedMap(new HashMap<String, Long>());
    private final ExecutorService pool = Executors.newFixedThreadPool(6);
    private final File dir;
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile Callback cb;

    public TileCache(File filesDir) {
        dir = new File(filesDir, "tiles");
        dir.mkdirs();
    }

    public void setCallback(Callback cb) {
        this.cb = cb;
    }

    /** Translates a canonical GCJ-02 tile index into the layer's own tile index. */
    public static int[] sourceTile(Layer layer, int z, int x, int y) {
        if (layer.gcj02) return new int[]{x, y};
        double lon = x / (double) (1 << z) * 360.0 - 180.0;
        double lat = tileLat(y, z);
        double[] w = Geo.gcj2wgs(lat, lon);
        int n = 1 << z;
        int wx = (int) Math.floor((w[1] + 180.0) / 360.0 * n);
        double lr = Math.toRadians(w[0]);
        int wy = (int) Math.floor((1.0 - Math.log(Math.tan(lr) + 1.0 / Math.cos(lr)) / Math.PI) / 2.0 * n);
        wx = (int) Geo.clamp(wx, 0, n - 1);
        wy = (int) Geo.clamp(wy, 0, n - 1);
        return new int[]{wx, wy};
    }

    public static double tileLat(int y, int z) {
        double n = Math.PI - 2.0 * Math.PI * y / (1 << z);
        return Math.toDegrees(Math.atan(Math.sinh(n)));
    }

    /** Effective zoom level: never request beyond a layer's real coverage (avoids "Map data not yet available"). */
    public static int effectiveZoom(Layer layer, int z) {
        return Math.min(z, layer.maxNativeZoom);
    }

    /** Synchronous download for a canonical (GCJ) tile of the given layer. */
    public static byte[] fetch(Layer layer, int z, int x, int y) {
        int ez = effectiveZoom(layer, z);
        int shift = z - ez;
        int[] t = sourceTile(layer, ez, x >> shift, y >> shift);
        return download(layer.url(ez, t[0], t[1]));
    }

    public Bitmap get(Layer layer, int z, int x, int y) {
        int ez = effectiveZoom(layer, z);
        int shift = z - ez;
        x >>= shift;
        y >>= shift;
        String key = layer.key + "/" + ez + "/" + x + "/" + y;
        Bitmap b = mem.get(key);
        if (b != null) return b;
        if (pending.contains(key)) return null;
        Long fa = failedAt.get(key);
        if (fa != null && System.currentTimeMillis() - fa < 12000L) return null;
        pending.add(key);
        pool.execute(new Loader(layer, ez, x, y, key));
        return null;
    }

    private class Loader implements Runnable {
        final Layer layer;
        final int z, x, y;
        final String key;

        Loader(Layer layer, int z, int x, int y, String key) {
            this.layer = layer;
            this.z = z;
            this.x = x;
            this.y = y;
            this.key = key;
        }

        @Override
        public void run() {
            try {
                Bitmap b = null;
                File f = new File(dir, layer.key + "/" + z + "/" + x + "/" + y + ".img");
                if (f.exists() && f.length() > 0) {
                    b = decode(readAll(new FileInputStream(f)));
                    if (b == null) f.delete();
                }
                if (b == null) {
                    byte[] data = fetch(layer, z, x, y);
                    if (data != null) {
                        b = decode(data);
                        if (b != null) writeAll(f, data);
                    }
                }
                if (b != null) {
                    mem.put(key, b);
                    failedAt.remove(key);
                    Callback c = cb;
                    if (c != null) main.post(new Runnable() {
                        @Override public void run() {
                            Callback c2 = cb;
                            if (c2 != null) c2.onTileReady();
                        }
                    });
                } else {
                    failedAt.put(key, System.currentTimeMillis());
                }
            } catch (Throwable t) {
                failedAt.put(key, System.currentTimeMillis());
            } finally {
                pending.remove(key);
            }
        }
    }

    public static byte[] download(String url) {
        for (int attempt = 0; attempt < 3; attempt++) {
            HttpURLConnection c = null;
            try {
                URL u = new URL(url);
                c = (HttpURLConnection) u.openConnection();
                c.setConnectTimeout(5000);
                c.setReadTimeout(9000);
                c.setInstanceFollowRedirects(true);
                c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 12) TrailWatchCompanion/1.0");
                c.setRequestProperty("Accept", "image/*,*/*;q=0.8");
                if (c.getResponseCode() == 200) {
                    InputStream in = c.getInputStream();
                    byte[] data = readAll(in);
                    in.close();
                    // Reject placeholder tiles: Esri's "Map data not yet available" is 2521 B,
                    // Gaode's empty tile at z17+ is 179 B. Real map tiles are always larger.
                    if (data != null && data.length > 3500) return data;
                }
            } catch (Throwable ignored) {
            } finally {
                if (c != null) c.disconnect();
            }
        }
        return null;
    }

    static Bitmap decode(byte[] data) {
        if (data == null || data.length == 0) return null;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inPreferredConfig = Bitmap.Config.RGB_565;
            return BitmapFactory.decodeByteArray(data, 0, data.length, o);
        } catch (Throwable t) {
            return null;
        }
    }

    public static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream(32768);
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        return bo.toByteArray();
    }

    public static void writeAll(File f, byte[] data) {
        try {
            File p = f.getParentFile();
            if (p != null && !p.exists()) p.mkdirs();
            FileOutputStream fo = new FileOutputStream(f);
            fo.write(data);
            fo.close();
        } catch (Throwable ignored) {
        }
    }
}
