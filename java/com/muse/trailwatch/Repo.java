package com.muse.trailwatch;

import android.content.Context;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Track file locations and helpers. */
public final class Repo {
    private Repo() {}

    public static File rootDir() {
        File ext = new File("/sdcard/TrailWatch");
        try {
            if (ext.exists() || ext.mkdirs()) return ext;
        } catch (Exception ignored) {}
        return null;
    }

    public static File exportDir(Context c) {
        File r = rootDir();
        if (r != null) {
            File d = new File(r, "export");
            if (d.exists() || d.mkdirs()) return d;
        }
        File d = new File(c.getFilesDir(), "export");
        d.mkdirs();
        return d;
    }

    public static File importDir() {
        File r = rootDir();
        if (r == null) return null;
        File d = new File(r, "import");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    /** Lists .gpx files in a directory, newest first. */
    public static List<File> listGpx(File dir) {
        List<File> out = new ArrayList<File>();
        if (dir == null) return out;
        File[] fs = dir.listFiles();
        if (fs == null) return out;
        Arrays.sort(fs, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return Long.compare(b.lastModified(), a.lastModified());
            }
        });
        for (File f : fs) {
            if (f.isFile() && f.getName().toLowerCase(Locale.US).endsWith(".gpx")) out.add(f);
        }
        return out;
    }

    public static Track load(File f) throws Exception {
        List<TrackPoint> pts = GpxUtils.parse(f);
        Track t = new Track();
        t.file = f;
        t.name = f.getName();
        if (t.name.toLowerCase(Locale.US).endsWith(".gpx")) t.name = t.name.substring(0, t.name.length() - 4);
        t.points = pts;
        t.computeStats();
        t.project();
        return t;
    }

    public static File save(Context c, List<TrackPoint> pts, String name) throws Exception {
        File dir = exportDir(c);
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        File f = new File(dir, "TrailWatch_" + stamp + ".gpx");
        GpxUtils.write(f, pts, name);
        return f;
    }
}
