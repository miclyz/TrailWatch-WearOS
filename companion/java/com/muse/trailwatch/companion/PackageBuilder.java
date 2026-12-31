package com.muse.trailwatch.companion;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Downloads a cropped rectangular area and writes a .twmap offline package for the watch. */
public class PackageBuilder {
    public interface Progress {
        void onProgress(int done, int total, int failed);
        void onDone(File file, int tiles, int failed);
        void onError(String msg);
    }

    public static class Job {
        public String name;
        public TileCache.Layer layer;
        public ContourEngine contours;
        public double west, east, south, north; // GCJ-02 degrees
        public int minZ, maxZ;
        public File out;
        public Progress callback;
    }

    public static int countTiles(double west, double east, double south, double north, int minZ, int maxZ) {
        int n = 0;
        for (int z = minZ; z <= maxZ; z++) {
            double tw = 256.0 * Math.pow(2.0, 15 - z);
            int max = (1 << z) - 1;
            int x0 = Math.max(0, (int) Math.floor(Geo.worldX(west) / tw));
            int x1 = Math.min(max, (int) Math.floor(Geo.worldX(east) / tw));
            int y0 = Math.max(0, (int) Math.floor(Geo.worldY(north) / tw));
            int y1 = Math.min(max, (int) Math.floor(Geo.worldY(south) / tw));
            n += Math.max(0, x1 - x0 + 1) * Math.max(0, y1 - y0 + 1);
        }
        return n;
    }

    public static void build(final Job job) {
        int total = countTiles(job.west, job.east, job.south, job.north, job.minZ, job.maxZ);
        if (total <= 0 || total > 900) {
            job.callback.onError("瓦片数量 " + total + " 超出范围（1~900），请缩小范围或减少缩放级别");
            return;
        }
        final List<int[]> coords = new ArrayList<int[]>();
        for (int z = job.minZ; z <= job.maxZ; z++) {
            double tw = 256.0 * Math.pow(2.0, 15 - z);
            int max = (1 << z) - 1;
            int x0 = Math.max(0, (int) Math.floor(Geo.worldX(job.west) / tw));
            int x1 = Math.min(max, (int) Math.floor(Geo.worldX(job.east) / tw));
            int y0 = Math.max(0, (int) Math.floor(Geo.worldY(job.north) / tw));
            int y1 = Math.min(max, (int) Math.floor(Geo.worldY(job.south) / tw));
            for (int y = y0; y <= y1; y++) {
                for (int x = x0; x <= x1; x++) coords.add(new int[]{z, x, y});
            }
        }
        final int n = coords.size();
        final int[] done = {0, 0};
        final Object lock = new Object();
        final Exception[] err = {null};
        try {
            job.out.getParentFile().mkdirs();
            ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(job.out));
            JSONObject mf = new JSONObject();
            mf.put("name", job.name);
            mf.put("app", "TrailWatch");
            mf.put("version", 1);
            mf.put("minZ", job.minZ);
            mf.put("maxZ", job.maxZ);
            JSONObject b = new JSONObject();
            b.put("west", job.west);
            b.put("east", job.east);
            b.put("south", job.south);
            b.put("north", job.north);
            mf.put("bounds", b);
            mf.put("layer", job.layer.key);
            mf.put("contour", job.layer.contourOverlay);
            zos.putNextEntry(new ZipEntry("manifest.json"));
            zos.write(mf.toString().getBytes("UTF-8"));
            zos.closeEntry();

            ExecutorService pool = Executors.newFixedThreadPool(4);
            for (final int[] c : coords) {
                pool.execute(new Runnable() {
                    @Override public void run() {
                        byte[] png = null;
                        try {
                            png = TileBaker.bake(job.layer, job.contours, c[0], c[1], c[2]);
                        } catch (Throwable ignored) {
                        }
                        synchronized (lock) {
                            try {
                                if (png != null) {
                                    String path = "tiles/" + c[0] + "/" + c[1] + "/" + c[2] + ".png";
                                    zos.putNextEntry(new ZipEntry(path));
                                    zos.write(png);
                                    zos.closeEntry();
                                } else {
                                    done[1]++;
                                }
                                done[0]++;
                                job.callback.onProgress(done[0], n, done[1]);
                            } catch (Exception e) {
                                err[0] = e;
                            }
                        }
                    }
                });
            }
            pool.shutdown();
            while (!pool.isTerminated()) {
                try { Thread.sleep(100); } catch (InterruptedException ignored) {}
            }
            zos.close();
            if (err[0] != null) throw err[0];
            if (done[0] - done[1] < 1) {
                job.out.delete();
                job.callback.onError("所有瓦片下载失败，请检查所选图层或网络/代理");
                return;
            }
            job.callback.onDone(job.out, done[0] - done[1], done[1]);
        } catch (Exception e) {
            job.callback.onError("打包失败: " + e.getMessage());
        }
    }
}
