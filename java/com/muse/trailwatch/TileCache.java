package com.muse.trailwatch;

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

/** Memory + disk cached tile loader for the base map. */
public class TileCache {
    public interface Callback {
        void onTileReady();
    }

    private final LruCache<String, Bitmap> mem = new LruCache<String, Bitmap>(32);
    private final Set<String> pending = Collections.synchronizedSet(new HashSet<String>());
    private final Map<String, Long> failedAt = Collections.synchronizedMap(new HashMap<String, Long>());
    private final ExecutorService pool = Executors.newFixedThreadPool(4);
    private final File dir;
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile Callback cb;
    private volatile OfflineMap offline;

    public TileCache(File filesDir) {
        dir = new File(filesDir, "tiles");
        if (!dir.exists()) dir.mkdirs();
    }

    public void setCallback(Callback cb) {
        this.cb = cb;
    }

    public void setOffline(OfflineMap offline) {
        this.offline = offline;
        mem.evictAll();
    }

    public int offlineZoom(double displayZoom) {
        OfflineMap om = offline;
        return om != null ? om.bestZoom(displayZoom) : (int) Math.round(displayZoom);
    }

    /** Returns a cached bitmap, or null and schedules a background load. Never blocks. */
    public Bitmap get(TileSource src, int z, int x, int y) {
        String key = src.key + "/" + z + "/" + x + "/" + y;
        Bitmap b = mem.get(key);
        if (b != null) return b;
        if (pending.contains(key)) return null;
        Long fa = failedAt.get(key);
        if (fa != null && System.currentTimeMillis() - fa < 12000L) return null;
        pending.add(key);
        pool.execute(new Loader(src, z, x, y, key));
        return null;
    }

    private class Loader implements Runnable {
        final TileSource src;
        final int z, x, y;
        final String key;

        Loader(TileSource src, int z, int x, int y, String key) {
            this.src = src;
            this.z = z;
            this.x = x;
            this.y = y;
            this.key = key;
        }

        @Override
        public void run() {
            try {
                Bitmap b = null;
                OfflineMap om = offline;
                if (src.kind == TileSource.KIND_OFFLINE) {
                    if (om != null) b = om.get(z, x, y);
                } else {
                    File f = new File(dir, src.key + "/" + z + "/" + x + "/" + y + ".img");
                    if (f.exists() && f.length() > 0) {
                        b = decode(readAll(new FileInputStream(f)));
                        if (b == null) f.delete();
                    }
                    if (b == null) {
                        byte[] data = download(src, z, x, y);
                        if (data != null) {
                            b = decode(data);
                            if (b != null) writeAll(f, data);
                        }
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
                } else if (src.kind != TileSource.KIND_OFFLINE) {
                    failedAt.put(key, System.currentTimeMillis());
                }
            } catch (Throwable t) {
                failedAt.put(key, System.currentTimeMillis());
            } finally {
                pending.remove(key);
            }
        }
    }

    private static Bitmap decode(byte[] data) {
        if (data == null || data.length == 0) return null;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inPreferredConfig = Bitmap.Config.RGB_565;
            o.inDither = false;
            return BitmapFactory.decodeByteArray(data, 0, data.length, o);
        } catch (Throwable t) {
            return null;
        }
    }

    static byte[] download(TileSource src, int z, int x, int y) {
        for (int attempt = 0; attempt < 6; attempt++) {
            HttpURLConnection c = null;
            try {
                URL u = new URL(src.url(x, y, z, attempt));
                c = (HttpURLConnection) u.openConnection();
                c.setConnectTimeout(4000);
                c.setReadTimeout(7000);
                c.setInstanceFollowRedirects(true);
                c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 8.0.0; LEO-DLXX) TrailWatch/2.0");
                c.setRequestProperty("Accept", "image/*,*/*;q=0.8");
                int code = c.getResponseCode();
                if (code == 200) {
                    InputStream in = c.getInputStream();
                    byte[] data = readAll(in);
                    in.close();
                    // Reject blank/placeholder tiles (Gaode z17+ returns a 179 B empty image).
                    if (data != null && data.length > 3500) return data;
                }
            } catch (Throwable ignored) {
            } finally {
                if (c != null) c.disconnect();
            }
            try {
                Thread.sleep(150);
            } catch (InterruptedException ignored) {
            }
        }
        return null;
    }

    static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream(32768);
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        return bo.toByteArray();
    }

    static void writeAll(File f, byte[] data) {
        try {
            File p = f.getParentFile();
            if (p != null && !p.exists()) p.mkdirs();
            File tmp = new File(f.getAbsolutePath() + ".tmp");
            FileOutputStream fo = new FileOutputStream(tmp);
            fo.write(data);
            fo.close();
            if (!tmp.renameTo(f)) {
                tmp.delete();
                FileOutputStream fo2 = new FileOutputStream(f);
                fo2.write(data);
                fo2.close();
            }
        } catch (Throwable ignored) {
        }
    }
}
